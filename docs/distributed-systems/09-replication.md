# 09 — Replication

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
| `off` | WAL vào buffer, chưa fsync | Mất tới `wal_writer_delay` khi crash | Thấp nhất |
| `local` | WAL fsync trên primary | Mất khi mất primary | Thấp |
| `remote_write` | Standby đã nhận vào OS buffer | Mất nếu standby crash cùng lúc | +1 RTT |
| `on` (mặc định với sync standby) | Standby đã **fsync** WAL | **0** | +1 RTT + fsync |
| `remote_apply` | Standby đã **apply** — đọc từ standby thấy dữ liệu | 0, và **read-your-writes trên standby** | Cao nhất |

`remote_apply` là mức duy nhất cho phép đọc từ replica mà không vi phạm read-your-writes. Nó đắt, nhưng nếu bạn cần cả HA và scale đọc nhất quán, đây là lựa chọn.

**MariaDB semi-sync:** `rpl_semi_sync_master_wait_point`:

- `AFTER_SYNC` (mặc định, tốt hơn): primary chờ replica ack **trước khi** commit hiển thị cho client khác → không có "phantom read" khi failover
- `AFTER_COMMIT`: commit trước, chờ ack sau → có cửa sổ mà client khác thấy dữ liệu chưa được replicate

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

**Đo bằng byte, không bằng giây.** Lag theo giây (`Seconds_Behind_Master` của MariaDB) sai trong nhiều trường hợp: bằng 0 khi replica idle, bằng 0 khi IO thread đã chết (không nhận gì thì không "chậm"), và phụ thuộc clock skew.

**Nguyên nhân replay lag phổ biến ở PostgreSQL:**

- Replay là **đơn luồng** (một startup process). Primary ghi bằng 32 backend song song, replica replay tuần tự → replica không đuổi kịp dưới tải ghi cao. Đây là giới hạn kiến trúc, không phải cấu hình.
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

**Automatic failover cần quorum.** Patroni dùng etcd/Consul/ZooKeeper. Không có nó, bạn có nguy cơ split brain (bài 03, 08). Patroni cũng dùng watchdog để "tự sát" node cũ nếu không gia hạn được leader key — đây là dạng STONITH mềm.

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

Đã nêu ở bài 01. Thêm góc nhìn định lượng: replay lag p99 của một cụm PostgreSQL dưới tải ghi cao thường là 100–500 ms, và có spike lên nhiều giây khi có `VACUUM` lớn hoặc `ALTER TABLE`. Với 500 TPS, một spike 5 giây nghĩa là 2500 giao dịch có thể không hiển thị. Không có cách nào giải thích điều đó với bộ phận vận hành.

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

**8. Replay lag do đơn luồng.** Primary 16 core ghi song song, replica replay đơn luồng → lag tăng vô hạn dưới tải cao. Không có cấu hình nào chữa được ở PostgreSQL; phải giảm tải ghi hoặc chấp nhận.

**9. Không test khôi phục từ backup, chỉ dựa vào replica.** Replica sao chép cả lỗi logic (`DELETE` nhầm được replicate ngay lập tức). Replication **không phải backup**. Cần PITR (`pg_basebackup` + WAL archive) tách biệt.

---

## 7. Câu hỏi Senior / Architect

**Q1. Sync replication có làm mất dữ liệu không?**
Không mất dữ liệu đã commit (RPO=0), nhưng làm **giảm khả dụng ghi**: nếu sync standby không phản hồi, primary chặn commit. Đây là đánh đổi CAP tường minh. Câu trả lời đầy đủ nêu cách giảm nhẹ: nhiều sync standby với `ANY 1`.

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

**Tiếp theo:** [`10-partitioning.md`](./10-partitioning.md)
