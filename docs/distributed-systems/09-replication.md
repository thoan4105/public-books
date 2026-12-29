# 09 — Replication

!!! info "Phiên bản"
    Đã rà lại ngày 2026-12-29 theo các tài liệu gốc ghi ở cuối bài. Phần PostgreSQL theo bản 19. Bài này lo phần nguyên lý; thao tác cụ thể nằm ở [Database: Phân tán](../database-internals/05-phan-tan/05-01-replication-va-read-replica.md).

## 1. Khái niệm

### 1.1. Ba lý do replicate — và chúng mâu thuẫn nhau

| Lý do | Yêu cầu | Xung đột với |
|---|---|---|
| **Độ bền / HA** | Bản sao ở nơi khác, đồng bộ đủ để không mất dữ liệu | Latency ghi |
| **Scale đọc** | Nhiều bản sao phục vụ đọc | Consistency |
| **Giảm latency địa lý** | Bản sao gần người dùng | Consistency, chi phí |

Không có cấu hình nào tối ưu cả ba. Câu hỏi đầu tiên khi thiết kế replication phải là: **tôi replicate để làm gì?** Nhiều hệ thống có read replica mà không ai đọc từ đó (chỉ để HA) hoặc ngược lại — dùng standby HA để scale đọc và vô tình phá vỡ consistency.

### 1.2. Ba kiến trúc

| | Single-leader | Multi-leader | Leaderless |
|---|---|---|---|
| Ai ghi được | Một node | Nhiều node | Bất kỳ node nào |
| Xung đột ghi | Không có | **Có, phải giải quyết** | **Có, phải giải quyết** |
| Ví dụ | PostgreSQL, MariaDB, MongoDB, Kafka partition | MariaDB circular, CouchDB, Calendar sync | Cassandra, DynamoDB, Riak |
| Dùng khi | Mặc định cho hầu hết mọi thứ | Multi-DC ghi độc lập, offline-first | Cần khả dụng cực cao, dữ liệu chịu được conflict |

**Quan điểm:** với dữ liệu tài chính, single-leader gần như luôn là câu trả lời. Multi-leader đưa vào bài toán giải quyết xung đột mà **không có lời giải tự động đúng** cho tiền. Nếu ai đó đề xuất multi-leader cho ledger, hãy yêu cầu họ mô tả chính xác chuyện gì xảy ra khi hai DC cùng ghi vào một tài khoản trong lúc mạng đứt.

---

## 2. Cơ chế

### 2.1. Đồng bộ, bất đồng bộ, bán đồng bộ

```
Client ──write──▶ Primary ──┬── ghi WAL local, fsync
                            │
                            ├── gửi WAL tới Standby
                            │
        ◀── ack ────────────┘   ← Async: ack ở đây
                                ← Semi-sync: ack sau khi standby NHẬN
                                ← Sync: ack sau khi standby GHI (hoặc APPLY)
```

PostgreSQL `synchronous_commit` có 5 mức, và khác biệt giữa chúng rất quan trọng:

| Giá trị | Ack khi | RPO | Latency |
|---|---|---|---|
| `off` | WAL vào buffer, chưa fsync | Mất tối đa khoảng 3 × `wal_writer_delay` khi crash | Thấp nhất |
| `local` | WAL fsync trên primary | Mất khi mất primary | Thấp |
| `remote_write` | Standby đã nhận vào OS buffer | Mất nếu standby crash cùng lúc | +1 RTT |
| `on` (mặc định; chỉ chờ standby khi có `synchronous_standby_names`) | Standby đã **fsync** WAL | **0** nếu standby đó còn sống | +1 RTT + fsync |
| `remote_apply` | Standby đã **apply** | Như `on`, và đọc **từ chính standby đó** thấy dữ liệu | Cao nhất |

**Hai giới hạn hay bị bỏ qua:**

- `remote_apply` chỉ bảo đảm cho những standby **đã được chờ**. Với `ANY 1 (s1, s2)`, commit xong có thể mới chỉ `s1` có dữ liệu; đọc trúng `s2` vẫn thấy bản cũ. Muốn đọc nhất quán từ replica bất kỳ thì chờ theo LSN (`WAIT FOR LSN` của PostgreSQL 19) hoặc đọc primary.
- **Hủy câu lệnh trong lúc chờ không hủy được commit.** Transaction đã commit trên primary rồi mới chờ standby. Client bị timeout ở đoạn này nhận cảnh báo, còn dữ liệu thì vẫn ở đó. Đây là một trạng thái "không biết" nữa, xử lý như [bài 12](12-case-study-payment-timeout.md).

**MariaDB semi-sync:** `rpl_semi_sync_master_wait_point`:

- `AFTER_SYNC` (mặc định khi dùng binlog dạng file, tốt hơn): primary chờ replica ack **trước khi** commit hiển thị cho client khác → không có "phantom read" khi failover
- `AFTER_COMMIT`: commit trước, chờ ack sau → có cửa sổ mà client khác thấy dữ liệu chưa được replicate. Nếu bật binlog lưu trong InnoDB (`--binlog-storage-engine`) thì đây là lựa chọn **duy nhất**

Và điểm nguy hiểm đã nêu ở bài 08: `rpl_semi_sync_master_timeout` (mặc định 10 s) khiến primary **tự động chuyển sang async** khi replica chậm. Nó ghi vào error log nhưng ứng dụng không biết. **Phải giám sát `Rpl_semi_sync_master_status`.**

### 2.2. Replicate cái gì: statement, row, hay WAL

| Kiểu | Truyền | Ưu | Nhược |
|---|---|---|---|
| **Statement-based** | Câu SQL | Nhỏ gọn | **Không xác định** với `NOW()`, `RANDOM()`, `UUID()`, trigger, auto-increment đồng thời |
| **Row-based** (MariaDB `ROW`) | Ảnh trước/sau của từng dòng | Xác định, an toàn | Lớn (một `UPDATE` 1 triệu dòng → 1 triệu event) |
| **Physical / WAL** (PostgreSQL streaming) | Byte thay đổi ở tầng block | Nhanh nhất, chính xác | Replica phải **cùng phiên bản, cùng kiến trúc**; không lọc được bảng |
| **Logical** (PG logical replication, MariaDB binlog ROW) | Thay đổi ở tầng dòng, có schema | Chọn bảng, khác phiên bản, dùng cho CDC | Chậm hơn, cần primary key, không replicate DDL |

**Luôn dùng `binlog_format = ROW` với MariaDB.** `STATEMENT` là nguồn của các sai lệch dữ liệu không thể tái hiện.

### 2.3. Replication lag — hiểu và đo

**Ba loại lag, đừng gộp:**

1. **Write lag**: primary → standby nhận WAL
2. **Flush lag**: standby ghi WAL xuống đĩa
3. **Replay lag**: standby áp dụng WAL vào dữ liệu — **đây là cái người dùng cảm nhận**

PostgreSQL:
```sql
SELECT client_addr, state,
       pg_wal_lsn_diff(pg_current_wal_lsn(), sent_lsn)   AS sent_lag_bytes,
       pg_wal_lsn_diff(sent_lsn, replay_lsn)             AS replay_lag_bytes,
       write_lag, flush_lag, replay_lag
  FROM pg_stat_replication;
```

**Đo bằng byte trước, giây sau.** Lag theo giây (`Seconds_Behind_Master` của MariaDB) dễ đánh lừa: bằng 0 khi replica đang rảnh, và vẫn có thể bằng 0 khi mạng tới primary đã đứt mà luồng nhận chưa phát hiện ra. Số byte cho biết còn nợ bao nhiêu; số giây dễ hiểu hơn với người dùng, nên hiển thị cả hai.

**Nguyên nhân replay lag phổ biến ở PostgreSQL:**

- Replay là **đơn luồng** (một startup process). Primary ghi bằng 32 backend song song, replica replay tuần tự → replica không đuổi kịp dưới tải ghi cao. Prefetch khi replay (`recovery_prefetch`, từ PG15) giảm phần chờ đĩa, nhưng không làm nó thành đa luồng.
- Query dài trên replica chặn replay (conflict) → hoặc replay bị hoãn, hoặc query bị hủy (`max_standby_streaming_delay`).
- IO của replica chậm hơn primary (đĩa rẻ hơn cho standby là sai lầm phổ biến).

MariaDB có parallel replication (`slave_parallel_mode=optimistic`, `slave_parallel_threads`) — thường phải bật để replica theo kịp.

### 2.4. Failover và RPO/RTO

**RPO** (Recovery Point Objective): mất bao nhiêu dữ liệu. **RTO** (Recovery Time Objective): mất bao lâu để phục hồi.

| Cấu hình | RPO | RTO | Ghi chú |
|---|---|---|---|
| Async + failover thủ công | Giây–phút | Phút–giờ | Rẻ, phổ biến |
| Async + Patroni auto-failover | Giây | ~30 s | Cần etcd/Consul để có quorum |
| Sync (`on`) + auto-failover | **0** | ~30 s | Primary chặn ghi nếu standby chết |
| Sync với ≥2 standby (`ANY 1 (s1, s2)`) | 0 | ~30 s | **Cấu hình đúng cho production** — không chặn khi một standby chết |

**`synchronous_standby_names = 'ANY 1 (s1, s2)'`** là chi tiết quan trọng: chờ *bất kỳ 1 trong 2* standby. Nếu chỉ có một sync standby và nó chết, **primary chặn mọi ghi** — bạn vừa biến HA thành SPOF.

**Automatic failover cần quorum.** Patroni dùng etcd/Consul/ZooKeeper. Không có nó, bạn có nguy cơ split brain (bài 03, 08). Có nó thì chính kho này lại thành phụ thuộc: etcd chập chờn từng làm Cloudflare failover hai database đang khỏe ([bài 06](06-leader-election.md#7-case-production)). Patroni cũng dùng watchdog để "tự sát" node cũ nếu không gia hạn được leader key — đây là dạng STONITH mềm.

**Vấn đề bị bỏ quên nhất khi failover:** replication slot và WAL. Nếu standby mới không có slot, primary có thể xóa WAL mà standby chưa nhận. Nếu có slot mà standby chết lâu, WAL tích tụ và **làm đầy đĩa primary** — sự cố này đã hạ nhiều hệ thống. Đặt `max_slot_wal_keep_size` để giới hạn.

### 2.5. CDC — replication như một tính năng tích hợp

Debezium đọc WAL/binlog và phát event vào Kafka. Đây là **replication logic dùng cho mục đích tích hợp**, không phải HA.

Giá trị lớn nhất: giải bài toán dual write (bài 03) mà **không cần ứng dụng thay đổi** — nếu nó đã ghi vào DB thì event chắc chắn được phát.

**Nhưng hai cạm bẫy:**

1. **Event là thay đổi bảng, không phải sự kiện nghiệp vụ.** `UPDATE loan SET status='DISBURSED'` cho ra một row-change event. Consumer phải tự suy ra "khoản vay đã được giải ngân" — tức là **coupling vào schema DB của service khác**. Điều này phá vỡ đóng gói của microservice.
    *Chữa:* dùng **Outbox pattern kết hợp CDC** — service ghi *sự kiện nghiệp vụ* vào bảng `outbox` (cùng transaction), Debezium đọc bảng đó. Bạn được cả atomicity của CDC lẫn ngữ nghĩa nghiệp vụ rõ ràng. Đây là mô hình tôi khuyến nghị.

2. **Replication slot không được tiêu thụ = WAL tích tụ.** Debezium dừng một ngày cuối tuần → đĩa primary đầy → DB dừng. Phải giám sát `pg_replication_slots.restart_lsn` lag và có alert.

### 2.6. Định tuyến đọc-ghi trong Spring

```java
public class RoutingDataSource extends AbstractRoutingDataSource {
    @Override
    protected Object determineCurrentLookupKey() {
        return TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                ? "replica" : "primary";
    }
}
```

**Chỉ dùng khi bạn hiểu rõ hệ quả.** `@Transactional(readOnly = true)` được dùng rất rộng trong code Java, thường chỉ vì "tối ưu hiệu năng", không phải vì tác giả đã cân nhắc replication lag. Việc bật routing tự động sẽ âm thầm gửi các luồng read-then-write sang replica.

**Cách an toàn hơn:** annotation tường minh, mặc định là primary.

```java
@ReadFromReplica          // tường minh, người viết phải chủ động chọn
@Transactional(readOnly = true)
public Page<LoanSummary> searchHistory(...) { ... }
```

Và với các luồng cần read-your-writes qua replica, truyền LSN token (bài 01).

---

## 3. Ví dụ trong domain

### 3.1. Kiến trúc PostgreSQL cho core lending

```
                    AZ-1                    AZ-2                 AZ-3
              ┌─────────────┐        ┌──────────────┐     ┌──────────────┐
              │  Primary    │───sync─│  Standby-1   │     │  Standby-2   │
              │             │───sync─┼──────────────┼─────│              │
              └──────┬──────┘        └──────────────┘     └──────────────┘
                     │ async
              ┌──────▼──────┐
              │ Reporting   │  ← replica riêng cho BI/báo cáo, lag lớn chấp nhận được
              │  replica    │
              └─────────────┘
```

- `synchronous_standby_names = 'ANY 1 (standby1, standby2)'` → RPO=0, chịu được mất 1 AZ
- Reporting replica **async**, tách riêng để query nặng không ảnh hưởng standby HA (`max_standby_streaming_delay` cao, `hot_standby_feedback=on` — nhưng chú ý điều này giữ bloat trên primary)
- Patroni + etcd (3 node, 3 AZ) cho auto-failover
- Ứng dụng: mặc định primary; chỉ endpoint báo cáo mới đi replica, tường minh

### 3.2. Vì sao KHÔNG đọc số dư từ replica

Đã nêu ở bài 01. Thêm góc nhìn định lượng: lag bình thường có thể chỉ vài mili giây, nhưng nó nhảy lên khi có job ghi lớn, `ALTER TABLE` viết lại bảng, hay một truy vấn dài trên replica chặn replay. Với 500 TPS, một lần lag 5 giây nghĩa là 2500 giao dịch chưa hiển thị. Đo p99 và **giá trị lớn nhất** của cụm bạn trước khi quyết định. Không có cách nào giải thích điều đó với bộ phận vận hành.

### 3.3. Đồng bộ sang data warehouse

Không dùng query trực tiếp vào replica (query nặng, schema coupling). Dùng CDC:

```
PostgreSQL ──WAL──▶ Debezium ──▶ Kafka ──▶ Sink ──▶ Warehouse
                                    │
                                    └──▶ Search index (OpenSearch)
                                    └──▶ Cache invalidation
```

Một nguồn thay đổi, nhiều consumer. Đây là giá trị kiến trúc thật sự của CDC: **decoupling một-tới-nhiều**.

---

## 4. Trade-off

| Quyết định | Lựa chọn A | Lựa chọn B | Đánh đổi |
|---|---|---|---|
| Sync vs async | Sync: RPO=0 | Async: latency thấp | Sync buộc bạn chọn: chặn ghi khi standby chết, hoặc có ≥2 sync standby |
| Số standby | 2 | 1 | 2 cho phép `ANY 1` — không chặn khi mất một |
| Physical vs logical | Physical: nhanh, chính xác | Logical: linh hoạt, cho CDC | Physical không lọc được bảng, buộc cùng phiên bản |
| Auto vs manual failover | Auto: RTO thấp | Manual: không split brain | Auto **bắt buộc** cần quorum ngoài |
| Đọc từ replica | Scale đọc | Đọc primary | Replica cho lag; chỉ dùng khi nghiệp vụ chịu được |
| `hot_standby_feedback` | `on`: query trên replica không bị hủy | `off`: primary không giữ bloat | `on` khiến `VACUUM` trên primary không dọn được tuple mà replica còn cần |
| CDC trên bảng nghiệp vụ | Không cần đổi code | Outbox + CDC | Bảng nghiệp vụ → coupling schema; outbox → sạch hơn, cần thêm code |

---

## 5. Best practices

1. **Xác định rõ mục đích của mỗi replica** (HA / đọc / báo cáo / CDC) và cấu hình khác nhau cho từng mục đích. Đừng dùng standby HA để chạy báo cáo.
2. **`ANY 1 (s1, s2)` thay vì một sync standby duy nhất.**
3. **Standby phải có phần cứng tương đương primary.** Standby chậm = replay lag = RPO/RTO tệ khi cần nhất.
4. **Đo lag bằng byte (LSN diff), cảnh báo theo ngưỡng byte và theo xu hướng.**
5. **`binlog_format=ROW`, `GTID` bật** với MariaDB — GTID làm failover và re-point replica đơn giản hơn nhiều so với file+position.
6. **Giám sát replication slot**: `restart_lsn` lag, và đặt `max_slot_wal_keep_size` để bảo vệ đĩa primary.
7. **Auto-failover chỉ với quorum bên ngoài** (Patroni + etcd 3 node ở 3 AZ). Không có nó thì failover thủ công.
8. **Test failover định kỳ trong production-like.** Một quy trình failover chưa từng được thực hiện là một quy trình không tồn tại.
9. **Outbox + CDC thay vì CDC trực tiếp bảng nghiệp vụ**, để giữ ngữ nghĩa nghiệp vụ và tránh coupling schema.
10. **Mặc định đọc primary; đọc replica phải tường minh và có lý do được ghi lại.**

---

## 6. Lỗi production thường gặp

**1. Một sync standby duy nhất, standby chết → primary chặn mọi ghi.** Cấu hình nhằm tăng HA lại tạo ra SPOF mới. Rất hay gặp.

**2. Semi-sync tự rơi về async, không ai biết** (bài 08). Phát hiện khi failover và mất giao dịch.

**3. Replication slot bị bỏ quên làm đầy đĩa primary.** Một consumer CDC bị tắt trong lúc bảo trì, không ai bật lại, 3 ngày sau đĩa đầy và DB dừng.

**4. `hot_standby_feedback=on` + query báo cáo chạy 2 giờ trên replica** → `VACUUM` trên primary không dọn được → table bloat → hiệu năng primary suy giảm. Đây là ví dụ điển hình của việc replica ảnh hưởng ngược lên primary, điều nhiều người nghĩ là không thể.

**5. Đọc từ replica ngay sau khi ghi.** Nêu nhiều lần vì nó là lỗi số một.

**6. `binlog_format=STATEMENT` với `NOW()` hoặc `UUID()`** → dữ liệu primary và replica khác nhau, phát hiện sau nhiều tháng qua checksum.

**7. Failover xong nhưng ứng dụng vẫn kết nối vào node cũ** vì DNS TTL, connection pool giữ kết nối cũ, hoặc pgbouncer chưa reload. RTO thực tế lớn hơn RTO của DB rất nhiều. Cần cả kế hoạch cho tầng kết nối (virtual IP, HAProxy + Patroni REST API, hoặc `target_session_attrs=read-write` trong JDBC URL với danh sách host).

**8. Replay lag do đơn luồng.** Primary 16 core ghi song song, replica replay đơn luồng → lag tăng liên tục chừng nào tải ghi còn cao. Giảm được bằng cách bớt WAL (gộp lô, bỏ index thừa), đĩa nhanh hơn cho replica, `recovery_prefetch`. Hết cách thì phải chia tải ghi.

**9. Không test khôi phục từ backup, chỉ dựa vào replica.** Replica sao chép cả lỗi logic (`DELETE` nhầm được replicate ngay lập tức). Replication **không phải backup**. Cần PITR (`pg_basebackup` + WAL archive) tách biệt.

---

## 7. Case production

Case về replication nằm ở bộ Database, vì chúng gắn với thao tác trên PostgreSQL và MySQL. Đọc theo câu hỏi bạn đang có:

| Câu hỏi | Case |
|---|---|
| Một primary gánh được tới đâu nếu thêm replica? | [OpenAI, 01/2026](../database-internals/05-phan-tan/05-01-replication-va-read-replica.md#6-case-production): một primary, gần 50 replica |
| Tự động failover có thể sai kiểu gì? | [GitHub, 2018](../database-internals/05-phan-tan/05-02-failover.md#51-github-21102018-chuyển-được-nhưng-tới-chỗ-không-dùng-được): chuyển được, nhưng tới chỗ không dùng được |
| Đủ điều kiện mà không chuyển? | [GoCardless, 2017](../database-internals/05-phan-tan/05-02-failover.md#52-gocardless-10102017-đủ-điều-kiện-chuyển-mà-không-chuyển) |
| Failover xong, vì sao vẫn chậm nhiều giờ? | [Cloudflare, 2020](06-leader-election.md#7-case-production): phải dựng lại toàn bộ replica |
| Replica đồng bộ có đọc nhất quán không? | [Jepsen, RDS PostgreSQL 17.4](01-consistency-models.md#7-case-production): không hoàn toàn |

**Điểm chung.** Không vụ nào hỏng ở bước *sao chép dữ liệu*. Chúng hỏng ở bước chuyển vai: chọn ai, chuyển lúc nào, và phần còn lại của hệ thống có theo kịp không.

**Tự kiểm.** Lần diễn tập failover tới, ghi lại bốn mốc thay vì một:

1. Primary chết lúc nào.
2. Primary mới nhận ghi lúc nào. Đây là RTO mà công cụ báo cáo.
3. Request **đầu tiên** của ứng dụng ghi thành công lúc nào. Đây là RTO mà khách hàng thấy.
4. Số replica trở lại như cũ lúc nào. Trước mốc này, bạn đang chạy không có dự phòng.

---

## 8. Câu hỏi Senior / Architect

**Q1. Sync replication có làm mất dữ liệu không?**
Không mất dữ liệu đã xác nhận với client, miễn là standby đã nhận nó còn sống và được chọn làm primary mới. Đổi lại, nó làm **giảm khả dụng ghi**: nếu sync standby không phản hồi, primary chặn commit. Đây là đánh đổi CAP tường minh. Câu trả lời đầy đủ nêu cách giảm nhẹ: nhiều sync standby với `ANY 1`.

**Q2. Đo replication lag thế nào cho đúng?**
Bằng LSN diff (byte), không bằng giây. Phân biệt sent/flush/replay lag; replay lag là cái người dùng cảm nhận. Nêu vì sao `Seconds_Behind_Master` không đáng tin.

**Q3. Vì sao replication không thay thế được backup?**
Vì nó sao chép cả lỗi logic và lỗi người dùng. `DROP TABLE` được replicate trong mili-giây. Backup + PITR cho phép quay về **thời điểm trước lỗi**; replication thì không.

**Q4. Multi-leader — khi nào dùng?**
Khi các leader ghi vào **tập dữ liệu tách rời** (mỗi region sở hữu khách hàng của mình) hoặc khi dữ liệu chịu được conflict resolution (CRDT, offline-first app). **Không** dùng khi có bất biến toàn cục. Với ledger, câu trả lời là không.

**Q5. Automatic failover có nguy hiểm không?**
Có, nếu không có quorum. Failover tự động dựa trên "tôi không thấy primary" là công thức split brain. Với quorum bên ngoài (etcd 3 node) + fencing (watchdog, virtual IP) thì an toàn và nên dùng — RTO thủ công thường tính bằng chục phút.

**Q6. CDC hay Outbox?**
Câu trả lời tốt: **cả hai** — outbox cho ngữ nghĩa nghiệp vụ và tránh coupling schema, CDC làm cơ chế vận chuyển đáng tin cậy từ bảng outbox. CDC thuần trên bảng nghiệp vụ là lối tắt hợp lý cho việc đồng bộ dữ liệu (warehouse, search) nhưng không nên dùng làm hợp đồng tích hợp giữa các service.

**Q7. Hệ thống của bạn có RPO và RTO bao nhiêu, và bạn chứng minh thế nào?**
Điểm mấu chốt là vế "chứng minh". Con số chỉ có ý nghĩa nếu đã được đo trong một bài test failover thật, bao gồm cả thời gian để ứng dụng kết nối lại — thường lớn hơn nhiều thời gian DB promote.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- PostgreSQL 19, [Log-Shipping Standby Servers](https://www.postgresql.org/docs/19/warm-standby.html) (synchronous replication), [`synchronous_commit`](https://www.postgresql.org/docs/19/runtime-config-wal.html), [Logical Replication Restrictions](https://www.postgresql.org/docs/19/logical-replication-restrictions.html)
- MariaDB, [Semisynchronous Replication](https://mariadb.com/docs/server/ha-and-performance/standard-replication/semisynchronous-replication)
- MySQL 8.4, [Checking Replication Status](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/replication-administration-status.html)
- Patroni, [Replication modes](https://patroni.readthedocs.io/en/latest/replication_modes.html), [Watchdog support](https://patroni.readthedocs.io/en/latest/watchdog.html)

---

**Tiếp theo:** [`10-partitioning.md`](./10-partitioning.md)
