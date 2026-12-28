# 00-02 — Durability protocol: WAL / redo

> WAL không phải là "một file log". Nó là một **giao thức** với đúng một quy tắc bất biến. Hiểu quy tắc đó thì suy ra được toàn bộ hành vi commit, checkpoint và recovery của cả ba engine.

!!! info "Phiên bản"
    Đã rà lại theo tài liệu PostgreSQL 19 ngày 2026-12-28. Tên cột thống kê checkpoint và WAL đã đổi ở PG17 và PG18; bài ghi cả tên cũ. Phần InnoDB đối chiếu tài liệu MySQL 8.4.

---

## 1. Khái niệm

Bài toán: thay đổi dữ liệu nằm trong RAM (buffer pool). Ghi chúng xuống đĩa ngay lập tức thì quá chậm (random IO). Không ghi thì mất khi crash.

Lời giải chung của mọi RDBMS: **tách durability khỏi việc cập nhật dữ liệu tại chỗ.**

- Ghi *mô tả thay đổi* vào một log **tuần tự** → nhanh, và đủ để tái tạo.
- Cập nhật data page trong RAM, flush xuống đĩa **sau**, theo lịch riêng, gom nhóm để tối ưu IO.

### Write-Ahead Rule (quy tắc duy nhất)

> Log record mô tả một thay đổi phải nằm trên **storage bền vững** trước khi data page chứa thay đổi đó được ghi xuống đĩa.

Đây là quy tắc *duy nhất*. Mọi thứ khác — LSN, checkpoint, group commit, recovery phase — đều là hệ quả kỹ thuật của việc thực thi quy tắc này hiệu quả.

**Tại sao quy tắc này lại theo chiều đó?** Vì nếu data page xuống đĩa trước mà log chưa xuống, và crash xảy ra ngay lúc đó: đĩa chứa thay đổi của một transaction chưa commit, nhưng không có log để biết mà rollback → dữ liệu hỏng vĩnh viễn, không phát hiện được. Chiều ngược lại (log xuống trước, page chưa xuống) chỉ cần replay log là xong.

---

## 2. Cơ chế

### 2.1 Hai bảo đảm, không phải một

Người ta hay gộp làm một, nhưng chúng khác nhau:

| Bảo đảm | Tên gọi | Điều kiện |
|---|---|---|
| **Atomicity** | không có transaction nửa vời sau crash | Log ghi đủ để undo (hoặc engine không cần undo — xem 2.5) |
| **Durability** | transaction đã báo commit thì không mất | Log record của COMMIT đã `fsync` xuống đĩa |

Write-Ahead Rule phục vụ atomicity. `fsync` khi commit phục vụ durability. Bạn có thể tắt cái sau (`synchronous_commit = off`) mà vẫn giữ cái trước — đây chính xác là lý do PostgreSQL cho phép cấu hình đó: **DB vẫn consistent, chỉ là mất vài transaction cuối.**

### 2.2 LSN — đồng hồ của log

**LSN (Log Sequence Number)** là offset đơn điệu tăng trong không gian log. Mỗi page trên đĩa lưu LSN của log record cuối cùng đã sửa nó (`pd_lsn` trong PostgreSQL, `FIL_PAGE_LSN` trong InnoDB, SCN-based trong Oracle).

Đây là cơ chế thực thi Write-Ahead Rule một cách rẻ tiền:

```
Trước khi flush page P xuống đĩa:
    if (P.lsn > durable_lsn_of_log):
        flush log tới ít nhất P.lsn      # ép log đi trước
    write(P)
```

Và nó cũng là cơ chế **idempotent recovery**:

```
Khi replay log record R lên page P:
    if (P.lsn >= R.lsn):
        skip                              # thay đổi này đã nằm trên đĩa rồi
    else:
        apply R
```

Nhờ so sánh LSN mà recovery có thể chạy lại nhiều lần (crash trong lúc đang recover) mà vẫn ra kết quả đúng. Không có LSN thì không có recovery an toàn.

Oracle dùng **SCN (System Change Number)** — vai trò tương tự nhưng phạm vi rộng hơn: SCN vừa là đồng hồ logic cho redo, vừa là mốc thời gian cho read consistency (MVCC), vừa là điểm đồng bộ giữa primary và standby. Một khái niệm gánh ba việc.

### 2.3 Commit path — nơi latency thật sự sinh ra

```
1. Transaction sửa page trong buffer pool
2. Sinh log record vào WAL buffer (in-memory)     ~ns
3. COMMIT:
     a. Ghi COMMIT record vào WAL buffer
     b. Flush WAL buffer → OS                      ~µs
     c. fsync WAL file                             ~50µs–10ms  ← NÚT CỔ CHAI
     d. Trả về client
4. Data page flush xuống đĩa sau, do checkpointer/bgwriter
```

Bước (c) là toàn bộ câu chuyện commit latency. Vì thế mới có **group commit**: nhiều transaction commit gần nhau chia sẻ **một** lần `fsync`.

```
Không group commit:  1000 TPS → 1000 fsync/s → chạm trần thiết bị
Có group commit:     1000 TPS → có thể chỉ 100 fsync/s (gom 10 tx/lần)
```

Điều phản trực giác: group commit làm **latency của một transaction đơn lẻ tăng nhẹ** (phải chờ bạn đồng hành) nhưng **throughput tổng tăng mạnh**. Đây là đánh đổi latency-vs-throughput kinh điển, và nó được cấu hình khác nhau:

| Engine | Tham số | Ý nghĩa |
|---|---|---|
| PostgreSQL | `commit_delay`, `commit_siblings` | Cố tình chờ thêm N µs nếu có ≥ M tx đang active |
| InnoDB | `innodb_flush_log_at_trx_commit` (0/1/2), `binlog_group_commit_sync_delay` | 1 = an toàn, 2 = write nhưng không fsync, 0 = mỗi giây một lần |
| Oracle | LGWR tự gom; `COMMIT WRITE BATCH NOWAIT` | Có thể chỉ định per-statement |

### 2.4 Checkpoint — vì sao phải tồn tại

Nếu không bao giờ flush data page, log sẽ dài vô hạn và recovery mất vĩnh viễn. Checkpoint đặt một mốc: *"mọi thay đổi trước LSN X đã nằm trên data file"* → recovery chỉ cần replay từ X.

Hai kiểu:

- **Sharp checkpoint**: dừng mọi thứ, flush hết dirty page, ghi mốc. Đơn giản, nhưng gây khựng hệ thống. Gần như không dùng nữa.
- **Fuzzy checkpoint**: flush dần trong khi hệ thống vẫn chạy; mốc ghi lại là LSN của dirty page *cũ nhất* tại thời điểm bắt đầu. Phức tạp hơn nhưng không khựng.

Cả ba engine đều dùng fuzzy, nhưng chiến lược flush khác nhau rõ rệt:

| Engine | Chiến lược | Hệ quả |
|---|---|---|
| PostgreSQL | Checkpoint rời rạc theo `checkpoint_timeout` / `max_wal_size`, trải IO theo `checkpoint_completion_target` | IO dạng sóng; ngay sau checkpoint thì WAL phình vì full page write |
| InnoDB | **Adaptive flushing** liên tục, điều tiết theo redo log fill rate và dirty page ratio | IO mượt hơn; nhưng khó dự đoán, có thể "flush storm" khi tụt hậu |
| Oracle | Incremental checkpoint liên tục qua checkpoint queue + `FAST_START_MTTR_TARGET` | Tune trực tiếp bằng **mục tiêu RTO**, không bằng tham số IO — thiết kế đẹp nhất trong ba |

Điểm đáng học từ Oracle: tham số điều khiển là *"tôi chấp nhận recovery mất bao lâu"*, còn engine tự suy ra tốc độ flush. Đó là interface đúng tầng trừu tượng.

### 2.5 Recovery — hai pha, và vì sao PostgreSQL chỉ có một

Thuật toán chuẩn (ARIES) có ba pha:

```
1. ANALYSIS  — đọc từ checkpoint, dựng lại bảng dirty page và bảng transaction đang chạy
2. REDO      — replay MỌI thay đổi (kể cả của transaction chưa commit) → đưa DB về đúng
                trạng thái tại thời điểm crash
3. UNDO      — rollback các transaction chưa commit
```

Pha REDO replay cả thay đổi của transaction chưa commit — nghe kỳ lạ, nhưng cần thiết: chỉ khi tái tạo đúng trạng thái lúc crash thì pha UNDO mới có cái đúng để rollback (**repeating history**).

**PostgreSQL không có pha UNDO.** Vì sao? Vì MVCC của nó lưu version cũ *ngay trong page*. Một transaction bị abort chỉ để lại tuple có `xmin` thuộc transaction đó, và trạng thái transaction ghi trong `pg_xact` là ABORTED → mọi snapshot sau đó tự động coi tuple là không nhìn thấy. **Rollback là no-op.**

Đây là ví dụ mẫu về việc một quyết định kiến trúc lan toả:

```
MVCC in-page  →  rollback O(1), không cần undo phase, recovery đơn giản hơn
              →  NHƯNG tuple chết nằm lại trong page  →  cần VACUUM  →  bloat
```

InnoDB và Oracle ngược lại:

```
MVCC undo-based  →  không bloat trong data page, rollback đọc ngược undo
                 →  NHƯNG rollback tốn thời gian tỉ lệ với kích thước transaction
                 →  recovery có pha UNDO, và "rollback 3 tiếng sau khi kill query" là chuyện thật
```

Câu hỏi chẩn đoán kinh điển: *"Tôi `kill` một `UPDATE` 50 triệu row trên MySQL, sao bảng vẫn bị khoá?"* → nó đang chạy pha UNDO, đọc ngược undo log để khôi phục từng row, và giữ khoá tới khi xong. Tài liệu MySQL ước tính việc này có thể lâu gấp 3–4 lần thời gian transaction đã chạy. Khởi động lại không giúp: rollback chạy tiếp ở nền sau khi server mở lại. Trên PostgreSQL cùng tình huống thì trả về gần như tức thì, nhưng để lại 50 triệu dead tuple cho VACUUM.

---

## 3. Observable

**PostgreSQL**
```sql
SELECT pg_current_wal_lsn();
SELECT * FROM pg_stat_wal;                    -- wal_records, wal_fpi, wal_bytes
SELECT num_timed, num_requested FROM pg_stat_checkpointer;      -- PG17+
SELECT backend_type, writes, fsyncs, fsync_time                 -- PG18+
FROM   pg_stat_io WHERE object = 'wal' AND fsyncs > 0;
```
Trước PG17, hai cột checkpoint nằm ở `pg_stat_bgwriter` với tên `checkpoints_timed` và `checkpoints_req`. Trước PG18, thời gian flush nằm ở `pg_stat_wal.wal_sync_time`.

Dấu hiệu xấu: `num_requested` lớn hơn `num_timed`. Checkpoint đang bị ép, thường vì `max_wal_size` quá nhỏ. Con số này cũng gồm cả checkpoint do bạn gõ lệnh hoặc do base backup.

```
log_checkpoints = on     -- bật vĩnh viễn trên production, chi phí gần bằng 0
```

**InnoDB**
```sql
SHOW ENGINE INNODB STATUS\G     -- mục LOG: Log sequence number vs Last checkpoint at
SHOW GLOBAL STATUS LIKE 'Innodb_os_log_fsyncs';
SHOW GLOBAL STATUS LIKE 'Innodb_buffer_pool_pages_dirty';
```
Khoảng cách `Log sequence number` − `Last checkpoint at` là **checkpoint age**. Tiến gần tới dung lượng redo log → InnoDB bước vào "furious flushing", throughput sụp.

**Oracle**
```sql
SELECT event, total_waits, time_waited_micro
FROM   v$system_event
WHERE  event IN ('log file sync','log file parallel write');

SELECT * FROM v$instance_recovery;   -- ước lượng recovery time hiện tại
```
`log file sync` cao mà `log file parallel write` thấp → nghẽn không phải ở đĩa mà ở CPU/scheduling của LGWR hoặc số lượng commit quá lớn (thường do commit trong vòng lặp ở tầng app).

---

## 4. Trade-off

| Quyết định | Được | Mất |
|---|---|---|
| `fsync` mỗi commit | Durability tuyệt đối | Commit latency chạm trần thiết bị |
| Group commit | Throughput tăng nhiều lần | Latency đơn lẻ tăng nhẹ; khó dự đoán p99 |
| `synchronous_commit = off` | Throughput tăng vọt, không cần đổi hardware | Mất tx trong cửa sổ tối đa khoảng 3 × `wal_writer_delay` khi crash |
| Checkpoint thưa | Ít IO ghi, ít full page write | RTO dài; log lớn |
| Checkpoint dày | RTO ngắn | IO ghi liên tục, WAL volume cao |
| Không có UNDO phase (PG) | Rollback O(1), recovery đơn giản | Bloat, cần VACUUM, XID wraparound |
| Có UNDO (InnoDB/Oracle) | Data page sạch, không bloat | Rollback tốn kém; đọc version cũ tốn kém |

---

## 5. Best practices

- Bật `log_checkpoints` (PG) ngay từ ngày đầu. Không có nó thì mọi phân tích checkpoint đều là đoán.
- Đặt `max_wal_size` đủ lớn để checkpoint chạy theo `checkpoint_timeout` chứ không bị ép — mục tiêu: `num_requested` tăng rất chậm.
- Tune Oracle bằng `FAST_START_MTTR_TARGET` (mục tiêu RTO) thay vì các tham số flush cấp thấp.
- Với InnoDB, giám sát **checkpoint age** chứ không chỉ dirty page ratio. Redo log quá nhỏ là nguyên nhân số một của flush storm.
- Đặt WAL/redo lên thiết bị riêng nếu workload write-heavy: WAL là sequential, data là random — trộn chung khiến cả hai chậm.
- `synchronous_commit` có thể đặt **per-transaction**. Bảng audit/log dùng `off`, bảng giao dịch tiền dùng `on`. Đây là mức chi tiết mà rất ít team khai thác.

---

## 6. Lỗi thường gặp trong production

**6.1 Commit trong vòng lặp**
```java
for (Row r : rows) {
    jdbc.update(...);   // autocommit = true
}
```
10.000 row = 10.000 `fsync`. Trên đĩa 1ms/fsync là 10 giây. Cùng công việc trong một transaction: 1 lần `fsync`. Đây là nguyên nhân số một của `log file sync` cao trong Oracle production.

**6.2 Redo log / `max_wal_size` quá nhỏ**
Hệ thống chạy tốt lúc thấp tải, sụp khi cao tải. Nguyên nhân: checkpoint bị ép liên tục, mỗi checkpoint reset lại chu kỳ full page write → WAL phình → checkpoint bị ép sớm hơn nữa. Vòng xoáy tự khuếch đại.

**6.3 Coi `synchronous_commit = off` là "hơi mất an toàn"**
Nó không "hơi". Nó là: *transaction đã trả về thành công cho client có thể biến mất*. Nếu app đã gửi SMS xác nhận cho khách thì đó là sự cố nghiệp vụ. Phải là quyết định có chữ ký của business owner.

**6.4 Tăng `innodb_log_file_size` mà không tính lại recovery time**
Redo log 4GB làm flush mượt hơn nhiều, nhưng crash recovery có thể mất hàng chục phút. Nếu SLA là RTO 5 phút thì cấu hình này vi phạm SLA — và bạn chỉ phát hiện ra vào lần crash đầu tiên.

**6.5 Nhầm giữa "mất dữ liệu" và "dữ liệu hỏng"**
Mất vài transaction cuối = chấp nhận được trong nhiều ngữ cảnh. Data corruption = không bao giờ chấp nhận được. Tắt `full_page_writes` sai cách gây cái thứ hai; tắt `synchronous_commit` gây cái thứ nhất. Hai quyết định hoàn toàn khác tính chất, hay bị gộp chung vào mục "tuning durability".

---

## 7. Case production

Hai case minh họa trực tiếp cho bài này nằm ở bài khác:

- **`fsync` báo thành công mà dữ liệu đã mất** (PostgreSQL, 2018): [00-01 §7](00-01-storage-io-reality.md#7-case-production).
- **WAL bị xóa trước khi secondary kịp nhận** (GitLab, 2017): [04-02](../04-van-hanh/04-02-backup-va-khoi-phuc.md#5-case-production).

**Tự đo trên hệ thống của bạn.** Lab [`09-replica.sh`](https://github.com/thoan4105/public-books/blob/main/labs/database/09-replica.sh) đo độ trễ một `UPDATE` với một client: 0,08 ms khi `synchronous_commit = off`, 5,0 ms khi flush tại chỗ, 6,1 ms khi chờ thêm standby. Con số trên máy bạn sẽ khác; tỷ lệ giữa chúng mới đáng quan tâm: gần như toàn bộ thời gian của một lệnh ghi nhỏ là chờ flush.

```sql
-- bao nhiêu phần WAL là full page image
SELECT wal_records, wal_fpi, pg_size_pretty(wal_bytes) AS wal FROM pg_stat_wal;
```

---

## 8. Câu hỏi Senior/Architect

1. Chứng minh vì sao Write-Ahead Rule phải theo chiều "log trước, page sau" chứ không phải ngược lại. Dựng một kịch bản crash cụ thể cho chiều sai.
2. Vì sao pha REDO phải replay cả thay đổi của transaction chưa commit? Điều gì hỏng nếu bỏ qua chúng?
3. PostgreSQL không có UNDO phase. Truy ngược: quyết định kiến trúc nào cho phép điều đó, và nó đẩy chi phí sang đâu?
4. Group commit làm giảm số `fsync`. Vậy tại sao không gom mãi mãi? Điểm cân bằng nằm ở đâu và đo bằng gì?
5. Hệ thống có `log file sync` trung bình 12ms trong khi `log file parallel write` chỉ 1ms. Nghẽn ở đâu? Liệt kê ba giả thuyết và cách phân biệt.
6. Thiết kế cấu hình durability cho: (a) sổ cái ngân hàng, (b) bảng clickstream 200k rows/s, (c) session store. Biện luận từng lựa chọn, không copy giá trị.
7. Tại sao Oracle cho tune checkpoint bằng RTO còn PostgreSQL thì bằng tham số IO? Cách nào tốt hơn và vì sao Postgres chưa làm được như vậy?

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- PostgreSQL 19, [Write Ahead Log](https://www.postgresql.org/docs/19/runtime-config-wal.html), [Monitoring: pg_stat_checkpointer, pg_stat_io](https://www.postgresql.org/docs/19/monitoring-stats.html)
- PostgreSQL, [Release Notes 17](https://www.postgresql.org/docs/17/release-17.html), [18](https://www.postgresql.org/docs/18/release-18.html)
- MySQL 8.4, [InnoDB Recovery](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/innodb-recovery.html)
