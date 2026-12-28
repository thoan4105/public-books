# 01-06 — WAL / redo: so sánh triển khai

> [`00-02`](../00-nen-tang/00-02-durability-wal.md) trình bày **giao thức** durability (Write-Ahead Rule, LSN, checkpoint, recovery phase). File này so sánh **cách triển khai cụ thể** của ba engine và những khác biệt vận hành phát sinh. Đọc [`00-02`](../00-nen-tang/00-02-durability-wal.md) trước.

!!! info "Phiên bản"
    Đã rà lại theo tài liệu PostgreSQL 19 ngày 2026-12-28. Thống kê checkpoint chuyển sang `pg_stat_checkpointer` từ PG17. Phần recovery của InnoDB theo tài liệu MySQL 8.4.

---

## 1. Bản đồ khái niệm tương đương

| Khái niệm | PostgreSQL | InnoDB | Oracle |
|---|---|---|---|
| Log của thay đổi | WAL | Redo log | Redo log |
| Đơn vị đánh số | LSN | LSN | SCN (và RBA trong redo) |
| File | Segment 16MB trong `pg_wal/` | Ring 2+ file cố định | Online redo log group (multiplexed) |
| Khi log đầy | Tạo segment mới (không giới hạn cứng) | **Ép checkpoint** để tái sử dụng | Log switch → archive → tái sử dụng |
| Lưu trữ dài hạn | `archive_command` / `pg_receivewal` | Binlog (mục đích khác) | ARCHIVELOG mode |
| Undo | **Không có** (nằm trong heap) | Undo log riêng | Undo tablespace |
| Chống torn page | `full_page_writes` | Doublewrite buffer | Không (dựa vào block size + checksum) |

**Khác biệt cấu trúc quan trọng nhất**: WAL của PostgreSQL và redo của InnoDB/Oracle giải quyết vấn đề khác nhau về phạm vi, vì hai bên kia còn có undo log riêng. WAL của PostgreSQL chỉ cần redo; nó không bao giờ phải mô tả "cách hoàn tác".

---

## 2. Ba cơ chế xử lý "log đầy"

Đây là chỗ ba engine hành xử khác nhau rõ nhất, và là nguồn của các sự cố khác nhau.

**PostgreSQL — WAL là chuỗi segment không giới hạn**
```
pg_wal/000000010000000000000001
       000000010000000000000002
       ...
```
`max_wal_size` chỉ là *ngưỡng mềm* kích hoạt checkpoint. Nếu checkpoint không theo kịp, WAL cứ tiếp tục sinh ra. Không có backpressure.

Hệ quả: **PostgreSQL có thể hết đĩa vì WAL.** Nguyên nhân điển hình: `archive_command` fail (không xoá được segment cũ), hoặc replication slot inactive giữ segment. Khi `pg_wal` đầy, cluster dừng hoàn toàn và việc khôi phục rất khó chịu vì không xoá file WAL thủ công được an toàn.

Phòng ngừa:
```
max_slot_wal_keep_size = '50GB'       -- PG13+, cực kỳ quan trọng
archive_command phải fail-fast và có alert
đặt pg_wal trên volume riêng
```

**InnoDB — redo log là ring cố định**
Kích thước cố định (`innodb_redo_log_capacity` từ 8.0.30, trước đó `innodb_log_file_size × innodb_log_files_in_group`). Không thể vượt.

Khi **checkpoint age** (khoảng cách LSN hiện tại tới checkpoint) tiến gần dung lượng, InnoDB tự động tăng tốc flush ("adaptive flushing"), và ở mức tới hạn thì **chặn transaction mới** để chờ flush kịp.

Hệ quả: InnoDB **không bao giờ hết đĩa vì redo**, nhưng nó **tự bóp throughput** khi tụt hậu. Triệu chứng: TPS đang cao đột nhiên sụp xuống theo chu kỳ răng cưa. Đây là "furious flushing".

Đây là đánh đổi kiến trúc thú vị: PostgreSQL chọn không có backpressure (nhanh cho tới khi chết), InnoDB chọn có backpressure (chậm nhưng không bao giờ chết vì lý do này).

**Oracle — log switch + archiver**
Nhiều redo log group xoay vòng. Khi một group đầy → log switch → ARCH process copy sang archive destination. Nếu archiver không theo kịp hoặc archive destination đầy:

```
Wait event: "log file switch (archiving needed)"
→ toàn bộ hoạt động ghi DỪNG cho tới khi có chỗ
```

Đây là một trong những sự cố Oracle kinh điển: FRA (Fast Recovery Area) đầy → database treo hoàn toàn dù CPU, RAM, IO đều rảnh.

Cả ba đều có cùng bài học: **nơi lưu log là tài nguyên phải giám sát ngang với dung lượng data.**

---

## 3. Checkpoint: ba triết lý điều khiển

| Engine | Tham số điều khiển chính | Bản chất |
|---|---|---|
| PostgreSQL | `checkpoint_timeout`, `max_wal_size`, `checkpoint_completion_target` | Điều khiển **tần suất và độ trải** |
| InnoDB | `innodb_io_capacity`, `innodb_max_dirty_pages_pct`, redo capacity | Điều khiển **tốc độ flush** |
| Oracle | `FAST_START_MTTR_TARGET` | Điều khiển **mục tiêu RTO**, engine tự suy ra phần còn lại |

Oracle ở đây có interface đúng tầng trừu tượng nhất: bạn khai báo *yêu cầu nghiệp vụ* (chấp nhận recovery bao lâu), engine tự tính. PostgreSQL và InnoDB bắt bạn tự dịch từ RTO sang tham số IO — và phép dịch đó phụ thuộc hardware, workload, và thay đổi theo thời gian.

`v$instance_recovery` cho biết ước lượng recovery time hiện tại:
```sql
SELECT recovery_estimated_ios, estimated_mttr, target_mttr
FROM   v$instance_recovery;
```
Không có tương đương trực tiếp trong PostgreSQL — ước lượng gián tiếp bằng lượng WAL từ checkpoint gần nhất chia cho tốc độ replay đo được.

**`checkpoint_completion_target` của PostgreSQL**: mặc định 0.9 (từ PG14), nghĩa là trải việc flush trong 90% khoảng `checkpoint_timeout`. Đặt thấp → IO dồn cục; đặt 1.0 → checkpoint này chưa xong đã bắt đầu cái tiếp theo. 0.9 là lựa chọn hợp lý và hiếm khi cần đổi.

---

## 4. Recovery: cái gì thực sự xảy ra

**PostgreSQL** (2 pha, không có UNDO — xem [`00-02`](../00-nen-tang/00-02-durability-wal.md) §2.5)
```
1. Đọc pg_control → tìm checkpoint gần nhất
2. REDO từ checkpoint tới cuối WAL
3. Xong. Transaction chưa commit tự vô hình nhờ pg_xact.
```
Thời gian ≈ lượng WAL sau checkpoint ÷ tốc độ replay (single-threaded!). Đây là điểm yếu: replay WAL của PostgreSQL **không song song**, nên recovery có thể chậm hơn nhiều so với tốc độ sinh WAL ban đầu (được sinh bởi hàng chục backend song song).

**InnoDB** (3 pha)
```
1. Scan redo từ checkpoint
2. REDO (song song, nhiều thread từ 8.0)
3. Mở kết nối, rồi UNDO các transaction chưa commit ở NỀN
```
Pha 3 không chặn việc mở server, nhưng transaction đang rollback vẫn **giữ khoá** các row nó đã sửa. Tài liệu MySQL ước tính rollback có thể lâu gấp 3–4 lần thời gian transaction đã chạy, và không hủy được. `innodb_force_recovery` ≥ 3 bỏ qua bước này nhưng chỉ dành cho cứu dữ liệu.

**Oracle** (instance recovery)
```
1. Roll forward từ redo (có thể song song với PARALLEL_RECOVERY)
2. Mở database (users vào được NGAY tại đây)
3. Rollback các tx chưa commit — chạy NỀN, không chặn
```
**Database mở trước khi rollback xong**, và block nào cần rollback thì rollback lúc truy cập (on-demand), nên phiên mới không phải đợi cả transaction lớn được hoàn tác.

Điểm chung đáng học: cả ba đều mở cửa ngay sau REDO. PostgreSQL không có gì để hoàn tác và trả giá sau bằng VACUUM; InnoDB và Oracle hoàn tác ở nền. Khác biệt nằm ở những row mà transaction dở dang đã chạm vào.

---

## 5. Observable

**PostgreSQL**
```sql
SELECT num_timed, num_requested, num_done, buffers_written FROM pg_stat_checkpointer;  -- PG17+
-- num_requested nhiều hơn num_timed = thường do max_wal_size nhỏ
-- PG16 trở về trước: pg_stat_bgwriter.checkpoints_timed / checkpoints_req

SELECT backend_type, context, writes, fsyncs FROM pg_stat_io      -- PG16+
WHERE  object = 'relation' AND writes > 0;
-- 'client backend' với context 'normal' cao = backend phải tự ghi page bẩn → tín hiệu xấu
-- context 'bulkread'/'bulkwrite'/'vacuum' là bình thường

SELECT pg_size_pretty(pg_wal_lsn_diff(pg_current_wal_lsn(),'0/0'));
SELECT * FROM pg_stat_archiver;   -- failed_count > 0 là khẩn cấp
```

**InnoDB**
```sql
SHOW ENGINE INNODB STATUS\G
-- LOG section:
--   Log sequence number   X
--   Last checkpoint at    Y
--   checkpoint age = X - Y   → so với innodb_redo_log_capacity
SHOW GLOBAL STATUS LIKE 'Innodb_buffer_pool_pages_dirty';
```
Quy tắc: checkpoint age vượt 75% capacity → adaptive flushing chuyển sang chế độ quyết liệt.

**Oracle**
```sql
SELECT * FROM v$instance_recovery;
SELECT group#, status, archived, bytes/1024/1024 mb FROM v$log;
SELECT event, total_waits, time_waited FROM v$system_event
WHERE  event LIKE 'log file%';
```
`log file switch (checkpoint incomplete)` = redo log quá nhỏ hoặc quá ít group.

---

## 6. Lỗi thường gặp trong production

**6.1 `pg_wal` đầy đĩa**
Ba nguyên nhân hay gặp: replication slot inactive; `archive_command` fail âm thầm; `wal_keep_size` đặt quá lớn. Hậu quả: cluster dừng. Phòng: `max_slot_wal_keep_size` + alert trên `pg_stat_archiver.failed_count`.

**6.2 Furious flushing của InnoDB**
Redo log quá nhỏ so với write rate. TPS dạng răng cưa. Sửa: tăng `innodb_redo_log_capacity` — nhưng phải tính lại recovery time.

**6.3 FRA đầy → Oracle treo**
Không có cảnh báo tiệm tiến. Database đang chạy tốt rồi dừng hẳn. Giám sát `v$recovery_file_dest` là bắt buộc.

**6.4 Recovery lâu hơn dự kiến (PostgreSQL)**
Vì replay là single-threaded. Nếu RTO quan trọng, đo thực tế bằng cách kill -9 trên môi trường giống production và bấm giờ — không suy đoán từ lượng WAL.

**6.5 Tăng redo log để "cho mượt" rồi vi phạm SLA**
Redo 8GB làm IO mượt nhưng recovery có thể 30 phút. Nếu RTO là 5 phút thì cấu hình sai. Phải quyết định từ SLA đi xuống.

**6.6 `num_requested` >> `num_timed`** (trước PG17: `checkpoints_req`, `checkpoints_timed`)
Checkpoint liên tục bị ép bởi `max_wal_size`. Mỗi checkpoint reset chu kỳ full page write → WAL phình → ép checkpoint sớm hơn. Vòng xoáy. Sửa: tăng `max_wal_size` (tốn đĩa, tăng RTO) hoặc giảm lượng ghi.

---

## 7. Case production

Các case về WAL và khôi phục nằm ở tầng 4 và 5:

- **GitLab, 31/01/2017**: WAL bị xóa trước khi secondary kịp nhận, dẫn tới một chuỗi thao tác tay và mất dữ liệu. [04-02](../04-van-hanh/04-02-backup-va-khoi-phuc.md#5-case-production).
- **GoCardless, 2017** và **GitHub, 2018**: promote standby và cái giá của WAL chưa kịp sang. [05-02](../05-phan-tan/05-02-failover.md).

**Tự đo RTO.** Thời gian recovery phụ thuộc tốc độ replay của chính máy bạn, không suy ra từ công thức được. Trên staging, lúc đang có tải ghi:

```bash
docker kill --signal=KILL ten-container && docker start ten-container
docker logs ten-container 2>&1 | grep -E 'redo (starts|done)|ready to accept'
```

Khoảng cách giữa `redo starts` và `ready to accept connections` là phần recovery. Lặp lại ngay trước khi checkpoint kế tiếp bắt đầu để có trường hợp xấu.

---

## 8. Câu hỏi Senior/Architect

1. PostgreSQL không có backpressure trên WAL, InnoDB có. Phân tích đánh đổi và chỉ ra kiểu sự cố tương ứng của mỗi bên.
2. InnoDB và Oracle đều mở database trước khi rollback xong. Phiên mới chạm vào row của transaction dở dang thì mỗi bên xử lý thế nào? Vì sao PostgreSQL không có câu hỏi này?
3. Vì sao replay WAL của PostgreSQL là single-threaded? Rào cản kỹ thuật là gì (gợi ý: thứ tự và phụ thuộc giữa các record)?
4. Cho SLA: RPO = 0, RTO = 3 phút, write rate 80 MB/s WAL. Thiết kế cấu hình durability và HA cho cả ba engine, biện luận từng lựa chọn.
5. `pg_stat_io` cho thấy `client backend` ghi rất nhiều page ở context `normal`. Nghĩa là gì, vì sao đó là tín hiệu xấu, và sửa bằng cách nào?
6. So sánh chi phí tổng của `full_page_writes` và doublewrite buffer trên workload 10k random write/s. Cái nào tệ hơn ở chiều nào?
7. Vì sao WAL của PostgreSQL không cần mô tả cách hoàn tác còn redo của Oracle thì có undo đi kèm? Truy về trục MVCC.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- PostgreSQL 19, [WAL Configuration](https://www.postgresql.org/docs/19/wal-configuration.html), [Monitoring statistics](https://www.postgresql.org/docs/19/monitoring-stats.html)
- MySQL 8.4, [InnoDB Recovery](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/innodb-recovery.html)
