# 04-01: Chẩn đoán và cảnh báo

API chậm gấp mười. CPU của database 20%, đĩa rảnh, không truy vấn nào mới. Phản xạ đầu tiên thường là tăng pool hoặc tăng máy, và cả hai đều có thể làm mọi thứ tệ hơn.

Câu hỏi đúng ở phút đầu tiên là: **các session đang chờ gì?**

!!! info "Phiên bản"
    Mọi câu SQL trong bài đã chạy trên PostgreSQL 19.0 ngày 2026-12-28. Khác biệt với PG16–18 được ghi ngay tại chỗ. Phần InnoDB và Oracle chỉ nêu công cụ tương ứng, chưa chạy lại.

---

## 1. Năm phút đầu

### Bước 1: đếm theo trạng thái và thứ đang chờ

```sql
SELECT state, wait_event_type, wait_event, count(*),
       max(now() - state_change) AS lau_nhat
FROM   pg_stat_activity
WHERE  backend_type = 'client backend'
GROUP  BY 1, 2, 3 ORDER BY 4 DESC;
```

Đọc kết quả:

| Thấy nhiều | Nghĩa là | Đi tiếp |
|---|---|---|
| `active`, `wait_event` rỗng | Đang chạy trên CPU | Truy vấn nặng hoặc plan xấu: bước 3 |
| `active`, `Lock` | Chờ khóa của transaction khác | Bước 2 |
| `active`, `LWLock` | Tranh chấp nội bộ | Tra tên: `LockManager` → [02-02](../02-index/02-02-chon-index.md); `SubtransSLRU` → [01-04](../01-truc-kien-truc/01-04-mvcc.md); `WALWrite` → tốc độ commit |
| `active`, `IO` | Chờ đĩa | Bước 3, xem `Buffers` |
| `active`, `IPC: SyncRep` | Chờ standby đồng bộ | [05-01](../05-phan-tan/05-01-replication-va-read-replica.md) |
| `idle in transaction` | Ứng dụng mở transaction rồi đi làm việc khác | Bước 2 và [06-02](../06-application/06-02-spring-va-orm.md) |
| Phần lớn `idle`, ứng dụng vẫn báo hết kết nối | Kẹt ở pool phía ứng dụng, không phải DB | [06-01](../06-application/06-01-jdbc-va-pool.md) |

`wait_event` là ảnh chụp tức thời. Chạy câu trên 5–10 lần cách nhau một giây rồi mới kết luận.

### Bước 2: tìm người đứng đầu hàng

```sql
SELECT a.pid, a.state, now() - a.xact_start AS tuoi_transaction,
       cardinality(pg_blocking_pids(a.pid)) = 0 AS la_goc,
       pg_blocking_pids(a.pid) AS bi_chan_boi, left(a.query, 60) AS query
FROM   pg_stat_activity a
WHERE  cardinality(pg_blocking_pids(a.pid)) > 0
   OR  a.pid IN (SELECT unnest(pg_blocking_pids(b.pid)) FROM pg_stat_activity b)
ORDER  BY la_goc DESC, a.xact_start;
```

Dòng `la_goc = true` là gốc. Nếu nó `idle in transaction` thì `query` là câu **đã chạy xong** gần nhất, không phải câu đang giữ khóa.

Dùng `pg_cancel_backend(pid)` trước: chỉ hủy câu lệnh đang chạy. Với session `idle in transaction` thì cancel không có gì để hủy, phải dùng `pg_terminate_backend(pid)`: ngắt kết nối và rollback. Trước khi bấm, ghi lại `pid`, `application_name`, `client_addr`, `query`; không ghi thì tuần sau sự cố quay lại mà không ai biết nguồn.

### Bước 3: truy vấn nào đang ăn thời gian

```sql
SELECT queryid, calls, round(total_exec_time) AS tong_ms,
       round(mean_exec_time::numeric, 2) AS tb_ms,
       round((100 * total_exec_time / sum(total_exec_time) OVER ())::numeric, 1) AS phan_tram,
       left(query, 60) AS query
FROM   pg_stat_statements ORDER BY total_exec_time DESC LIMIT 10;
```

Xếp theo **tổng**, không theo trung bình. Câu 2 ms chạy 50.000 lần mỗi phút nặng hơn báo cáo 30 giây chạy mỗi ngày một lần.

Các số này cộng dồn từ lần reset cuối. Muốn biết *lúc này* thì lấy hai lần cách nhau 60 giây rồi trừ, hoặc để hệ thống metric làm việc đó.

### Bước 4: vừa có gì thay đổi

Deploy, migration, job theo lịch, batch của khách hàng, `ANALYZE` vừa chạy. Phần lớn sự cố có một thay đổi đứng ngay trước. Dòng thời gian này nên tự động hiện trên dashboard.

## 2. Hệ thống chậm nhưng CPU và IO đều thấp

Bốn khả năng, xếp theo thứ tự dễ loại trừ:

1. **Chờ khóa.** Bước 1 cho thấy nhiều `Lock`.
2. **Kẹt ở pool phía ứng dụng.** DB toàn `idle`; metric của Hikari có `pending` lớn hơn 0.
3. **Quá nhiều lượt đi về.** Mỗi truy vấn 1 ms nhưng một request gọi 300 câu (N+1). `calls` cao bất thường so với số request.
4. **Chờ mạng hoặc client.** Nhiều `active` với `wait_event = ClientWrite`: DB đã có kết quả, ứng dụng đọc không kịp.

## 3. Lịch sử wait event

Oracle có ASH: mỗi giây lưu một mẫu các session đang hoạt động, nên trả lời được "2h37 sáng qua nó chờ gì". PostgreSQL 19 vẫn chưa có tính năng tương đương trong lõi. Cách bù:

- Dịch vụ managed: Performance Insights và các công cụ cùng loại lấy mẫu sẵn.
- Tự vận hành: extension `pg_wait_sampling`, hoặc cho collector chạy câu ở bước 1 mỗi 5–10 giây. GitLab tìm ra vụ nghẽn `lock_manager` bằng đúng cách lấy mẫu này.

Tối thiểu hãy bật log để có dấu vết sau sự cố:

```
log_lock_waits = on                  # mặc định bật từ PG19, trước đó tắt
log_temp_files = 10MB
log_autovacuum_min_duration = 1min
log_min_duration_statement = 1s      # hoặc auto_explain để có luôn plan
```

## 4. Bộ cảnh báo tối thiểu

Mỗi cảnh báo phải trả lời: ai làm gì khi nó kêu. Ngưỡng dưới đây là **điểm khởi đầu để hiệu chỉnh**, không phải chuẩn chung.

| # | Chỉ số | Gọi người dậy khi | Vì sao |
|---|---|---|---|
| 1 | Độ trễ và tỷ lệ lỗi phía người dùng | Theo SLO | Đây mới là thứ cần bảo vệ |
| 2 | Dung lượng đĩa còn lại, tính theo tốc độ đầy | Còn dưới vài giờ | PostgreSQL dừng khi `pg_wal` hết chỗ |
| 3 | Kết nối / `max_connections` | > 80% | Hết slot là không ai vào được, kể cả bạn |
| 4 | Transaction già nhất | > 15 phút với OLTP | Chặn VACUUM, giữ khóa |
| 5 | Session chờ `Lock` quá 30 giây | > vài session liên tục | Hàng đợi đang dài ra |
| 6 | Tuổi XID và multixact | > 50% của 2 tỷ | Còn nhiều tuần để xử lý, đừng chờ tới cảnh báo của server |
| 7 | WAL bị slot giữ lại | > 20% đĩa | Standby hoặc CDC đã chết mà không ai biết |
| 8 | Độ trễ replica | Theo cam kết đọc | Người dùng thấy dữ liệu cũ |
| 9 | Tuổi backup thành công gần nhất, và lần **khôi phục thử** gần nhất | > 1 chu kỳ | Xem [04-02](04-02-backup-va-khoi-phuc.md) |

Các câu SQL tương ứng:

```sql
-- 4. transaction già nhất, kể cả prepared transaction
SELECT max(now() - xact_start) FROM pg_stat_activity WHERE state <> 'idle';
SELECT gid, now() - prepared AS tuoi FROM pg_prepared_xacts ORDER BY prepared;

-- 6. tuổi XID và multixact
SELECT datname, age(datfrozenxid) AS tuoi_xid, mxid_age(datminmxid) AS tuoi_multixact
FROM   pg_database ORDER BY 2 DESC;

-- 7. WAL bị slot giữ
SELECT slot_name, active, wal_status,
       pg_size_pretty(pg_wal_lsn_diff(pg_current_wal_lsn(), restart_lsn)) AS giu_lai
FROM   pg_replication_slots;

-- 8. độ trễ replica nhìn từ primary
SELECT application_name, state, replay_lag,
       pg_wal_lsn_diff(pg_current_wal_lsn(), replay_lsn) AS byte_chua_ap
FROM   pg_stat_replication;
```

**Cố tình không đưa vào:** cache hit ratio (99% vẫn có thể rất chậm, 90% vẫn có thể ổn), CPU đơn lẻ, số deadlock lẻ tẻ (ứng dụng phải tự thử lại). Để trên dashboard, đừng để đánh thức người.

## 5. Bản đồ công cụ

| Cần biết | PostgreSQL | InnoDB (MySQL) | Oracle |
|---|---|---|---|
| Đang chờ gì | `pg_stat_activity` | `sys.session`, `events_waits_current` | `v$session` |
| Chờ gì trong quá khứ | Tự lấy mẫu | Tự lấy mẫu | ASH / AWR |
| Ai chặn ai | `pg_blocking_pids()` | `sys.innodb_lock_waits` | `v$session.blocking_session` |
| Truy vấn tốn nhất | `pg_stat_statements` | `events_statements_summary_by_digest` | `v$sqlstats` |
| Plan đã chạy | `auto_explain` | `EXPLAIN ANALYZE` | `DBMS_XPLAN.DISPLAY_CURSOR` |
| Dọn version cũ tới đâu | `pg_stat_user_tables`, `pg_stat_progress_vacuum` | History list trong `SHOW ENGINE INNODB STATUS` | `v$undostat` |
| Checkpoint | `pg_stat_checkpointer` (PG17+) | `SHOW ENGINE INNODB STATUS` | `v$instance_recovery` |

## 6. Case production

Bài này không kể case riêng. Hãy đọc các case đã có theo góc nhìn "lẽ ra cảnh báo nào kêu trước":

| Case | Cảnh báo cứu được | Đọc |
|---|---|---|
| Sentry 2015, cạn XID | #6 | [01-04](../01-truc-kien-truc/01-04-mvcc.md) |
| Metronome 2025, cạn multixact member | Không có trong bảng trên: #6 vẫn dưới 50% khi sự cố xảy ra | [01-05](../01-truc-kien-truc/01-05-locking-concurrency.md) |
| GitLab 2017, backup rỗng | #9 | [04-02](04-02-backup-va-khoi-phuc.md) |
| GitLab 2023, `lock_manager` | Lấy mẫu wait event | [02-02](../02-index/02-02-chon-index.md) |

Dòng thứ hai là bài học đáng giá nhất: theo dõi đúng chỉ số được khuyên mà vẫn sập, vì có một giới hạn thứ hai không ai đo.

## 7. Câu hỏi tự kiểm

1. Vì sao sắp `pg_stat_statements` theo `mean_exec_time` dễ dẫn tới kết luận sai?
2. Session gốc của chuỗi khóa đang `idle in transaction`, `query` là `SELECT 1`. Bạn kết luận được gì?
3. `pg_cancel_backend` trả về `true` nhưng khóa vẫn còn. Vì sao?
4. Bạn chỉ được giữ 3 cảnh báo trong bảng ở §4. Chọn cái nào?

??? note "Gợi ý"
    1. Nó đưa các báo cáo hiếm lên đầu, che mất câu nhanh nhưng chạy hàng triệu lần.
    2. Chỉ biết câu cuối đã chạy. Câu lấy khóa có thể ở trước đó; tìm trong log ứng dụng theo `application_name` và thời điểm `xact_start`.
    3. Cancel chỉ hủy câu lệnh đang chạy. Session đang `idle in transaction` không chạy gì, transaction vẫn mở.
    4. Không có đáp án duy nhất. Lập luận tốt sẽ gồm SLO phía người dùng, đĩa, và khôi phục thử.

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- PostgreSQL 19, [The Cumulative Statistics System](https://www.postgresql.org/docs/19/monitoring-stats.html)
- PostgreSQL 19, [Error Reporting and Logging](https://www.postgresql.org/docs/19/runtime-config-logging.html)
- PostgreSQL 19, [Release Notes](https://www.postgresql.org/docs/19/release-19.html) (`log_lock_waits`)
- GitLab, [issue về lấy mẫu wait event và `lock_manager`](https://gitlab.com/gitlab-com/gl-infra/scalability/-/issues/2301)
