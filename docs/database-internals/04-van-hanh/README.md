# Tầng 4 — Failure modes & observability

> Trạng thái: **KHUNG**. Đây là tầng biến lý thuyết thành công cụ chẩn đoán.

---

## Luận điểm trung tâm

Mỗi failure mode đặc trưng của một engine là **hệ quả trực tiếp** của một quyết định ở Tầng 1. Không truy được sự cố về trục kiến trúc nghĩa là đang chữa triệu chứng.

| Failure mode | Engine | Trục gốc | File |
|---|---|---|---|
| Bloat | PostgreSQL | MVCC in-page | [`01-04`](../01-truc-kien-truc/01-04-mvcc.md) |
| XID wraparound | PostgreSQL | XID 32-bit + freeze | [`01-04`](../01-truc-kien-truc/01-04-mvcc.md) |
| Long tx chặn VACUUM | PostgreSQL | Snapshot giữ xmin horizon | [`01-04`](../01-truc-kien-truc/01-04-mvcc.md) |
| Replication slot giữ WAL/xmin | PostgreSQL | Slot giữ `restart_lsn` + `xmin` | [`01-04`](../01-truc-kien-truc/01-04-mvcc.md), [`01-06`](../01-truc-kien-truc/01-06-wal-redo-recovery.md) |
| History list length tăng | InnoDB | Purge không kịp | [`01-04`](../01-truc-kien-truc/01-04-mvcc.md) |
| ORA-01555 | Oracle | Undo bị ghi đè | [`01-04`](../01-truc-kien-truc/01-04-mvcc.md) |
| Gap lock deadlock | InnoDB | Next-key lock ở RR | [`01-05`](../01-truc-kien-truc/01-05-locking-concurrency.md) |
| `enq: TX - allocate ITL entry` | Oracle | Hết ITL slot | [`01-05`](../01-truc-kien-truc/01-05-locking-concurrency.md) |
| Lock queue do DDL | PostgreSQL | Transactional DDL + hàng đợi lock | [`01-05`](../01-truc-kien-truc/01-05-locking-concurrency.md) |
| `log file sync` cao | Oracle | Commit rate / LGWR | [`00-02`](../00-nen-tang/00-02-durability-wal.md), [`01-06`](../01-truc-kien-truc/01-06-wal-redo-recovery.md) |
| Furious flushing | InnoDB | Redo capacity vs write rate | [`01-06`](../01-truc-kien-truc/01-06-wal-redo-recovery.md) |
| `pg_wal` đầy đĩa | PostgreSQL | Không có backpressure trên WAL | [`01-06`](../01-truc-kien-truc/01-06-wal-redo-recovery.md) |
| FRA đầy → treo | Oracle | Archiver không kịp | [`01-06`](../01-truc-kien-truc/01-06-wal-redo-recovery.md) |
| Plan regression | Cả ba | Statistics đổi, không baseline | [`01-07`](../01-truc-kien-truc/01-07-plan-stability.md) |
| Library cache contention | Oracle | Không dùng bind variable | [`01-07`](../01-truc-kien-truc/01-07-plan-stability.md) |

---

## Mô hình tư duy: wait event analysis

Không nhìn counter cao/thấp. Nhìn **thời gian đi đâu**.

```
Response time = CPU time + Wait time

Wait chia theo class:
  User I/O     → đọc/ghi data          → storage, buffer pool, plan
  System I/O   → WAL/redo, control     → cấu hình durability
  Lock         → xung đột nghiệp vụ    → thứ tự khoá, độ dài transaction
  LWLock/latch → contention nội bộ     → phân mảnh tài nguyên chia sẻ
  Concurrency  → parse, buffer busy    → pattern của application
  Idle         → chờ client            → KHÔNG phải vấn đề của DB
```

Bước đầu tiên của mọi chẩn đoán là phân loại wait vào một class. Bước này quyết định 80% hướng điều tra còn lại.

---

## Bộ công cụ theo engine

### PostgreSQL
| Cần gì | Công cụ |
|---|---|
| Query tốn nhất | `pg_stat_statements` (sắp theo `mean × calls`) |
| Plan của query chậm | `auto_explain` |
| Đang chờ gì | `pg_stat_activity.wait_event_type` / `wait_event` |
| Ai chặn ai | `pg_blocking_pids()` |
| Bloat | `pgstattuple`, `n_dead_tup` |
| Nội dung page | `pageinspect` |
| Visibility map | `pg_visibility` |
| Sampling wait theo thời gian | `pg_wait_sampling` (extension) |

Thiếu sót lớn nhất: **không có ASH tích hợp**. `pg_stat_activity` chỉ là ảnh chụp hiện tại.

### MariaDB / InnoDB
| Cần gì | Công cụ |
|---|---|
| Query tốn nhất | `performance_schema.events_statements_summary_by_digest` |
| Lock | `performance_schema.data_locks`, `sys.innodb_lock_waits` |
| Wait | `events_waits_summary_global_by_event_name` |
| Tổng quan | `sys` schema |
| InnoDB internals | `SHOW ENGINE INNODB STATUS` |

### Oracle — bộ mạnh nhất
| Cần gì | Công cụ |
|---|---|
| Wait hiện tại | `v$session`, `v$session_wait` |
| **Lịch sử wait** | **ASH** (`v$active_session_history`), sampling 1s |
| Báo cáo tổng hợp | **AWR** (so sánh hai snapshot) |
| Chẩn đoán tự động | ADDM |
| Plan thật | `DBMS_XPLAN.DISPLAY_CURSOR` |
| Sizing | `v$db_cache_advice`, `v$pga_target_advice` |

ASH/AWR là khác biệt observability lớn nhất giữa Oracle và hai engine kia: nó trả lời được "lúc 2:37 sáng hôm qua hệ thống chậm, nó đang chờ gì" — câu PostgreSQL không trả lời được nếu không cài thêm. **Đây là kỹ năng khác biệt hoá cao nhất nếu mục tiêu là Oracle.**

---

## Dàn ý cần viết

- 4.1 Wait event taxonomy — ánh xạ tên giữa ba engine
- 4.2 Bloat — đo, phân biệt heap vs index bloat, `pg_repack`, khi nào `VACUUM FULL` chấp nhận được
- 4.3 XID wraparound — monitoring, ngưỡng, quy trình khẩn cấp
- 4.4 ASH/AWR — cách đọc, top wait, top SQL, so sánh baseline
- 4.5 Runbook cho từng dòng ở bảng trên: triệu chứng → xác nhận → hành động tức thời → sửa gốc
- 4.6 Thiết kế alert: chỉ số, ngưỡng, và cách tránh alert fatigue

---

## Câu hỏi dẫn đường

1. Thiết kế bộ alert tối thiểu (≤10 chỉ số) cho PostgreSQL production. Biện luận từng cái, và nói rõ cái nào bạn cố tình bỏ.
2. Hệ thống chậm nhưng CPU 20%, IO 15%, không lock wait. Bốn giả thuyết và cách phân biệt.
3. Vì sao Oracle có ASH mà PostgreSQL không? Rào cản kiến trúc nằm ở đâu?
4. Phân biệt heap bloat và index bloat: nguyên nhân, cách đo, cách sửa đều khác nhau thế nào?
5. Cho một AWR report, mô tả thứ tự bạn đọc các mục và vì sao.
6. `pg_stat_statements` sắp theo `mean_exec_time` cho kết luận sai. Vì sao?
