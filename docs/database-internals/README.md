# Database Internals: PostgreSQL / MariaDB-InnoDB / Oracle

Bộ tài liệu học so sánh ba storage engine quan hệ, hướng tới level Senior → Expert/Architect.

## Nguyên tắc của bộ tài liệu này

**Không học tuần tự từng engine.** Học theo *trục quyết định kiến trúc*. Một RDBMS chỉ trả lời khoảng 6–7 câu hỏi thiết kế cốt lõi; mỗi engine là một tổ hợp câu trả lời khác nhau. Nắm trục → engine thứ tư (TiDB, CockroachDB, SQL Server) chỉ mất vài ngày thay vì vài tháng.

**Không có "engine nào tốt hơn".** Câu hỏi đúng luôn là: *quyết định này làm engine giỏi ở đâu, và tạo ra chi phí ở đâu?*

**Mọi khẳng định phải kiểm chứng được.** Mỗi file có mục `Observable` — view/công cụ để tự xác minh trên máy thật. Nếu không đo được thì đó là niềm tin, không phải kiến thức.

## Ma trận trục kiến trúc

Đây là bảng xương sống. Mọi file trong repo này đều là một ô hoặc một hàng của bảng.

| Trục | PostgreSQL | InnoDB / MariaDB | Oracle |
|---|---|---|---|
| Đơn vị thực thi | Process per connection | Thread per connection | Process (dedicated) / thread option |
| Session state | Private memory của process | Thread-local | PGA + UGA (vị trí UGA đổi theo model) |
| Version cũ nằm ở đâu | Trong chính heap page | Undo log (rollback segment) | Undo tablespace |
| Layout bảng | Heap + index tách rời | Clustered index (PK *là* bảng) | Heap mặc định, IOT tuỳ chọn |
| Dọn version chết | VACUUM (lazy, ngoài luồng) | Purge thread | Undo tự hết hạn theo retention |
| Row lock lưu ở đâu | Trong tuple header (`xmax`) | Lock manager in-memory | ITL slot trong block header |
| Plan stability | Ghim tay bằng `pg_stash_advice` (từ PG19) | Optimizer hints | SQL Plan Baseline (SPM) |

## Nội dung

| Tầng | Bài | Case production |
|---|---|---|
| 0. Nền tảng | [00-01 Storage & IO](00-nen-tang/00-01-storage-io-reality.md) | PostgreSQL và `fsync`, 2018 |
| | [00-02 Durability, WAL](00-nen-tang/00-02-durability-wal.md) | Dẫn sang bài khác |
| | [00-03 Transaction và isolation](00-nen-tang/00-03-transaction-theory.md) | Jepsen: MySQL 8.0.34, PostgreSQL 12.3 |
| | [00-04 Từ SQL tới plan](00-nen-tang/00-04-sql-to-plan.md) | Dẫn sang bài khác |
| 1. Trục kiến trúc | [01-01 Process và connection](01-truc-kien-truc/01-01-process-connection-model.md) | Dẫn sang bài khác |
| | [01-02 Memory](01-truc-kien-truc/01-02-memory-architecture.md) | Không có case công khai đủ tốt |
| | [01-03 Page, tuple, HOT](01-truc-kien-truc/01-03-page-tuple-layout.md) | Uber 2016 (qua LWN) |
| | [01-04 MVCC, VACUUM](01-truc-kien-truc/01-04-mvcc.md) | Sentry 2015, GitLab 2021 |
| | [01-05 Locking](01-truc-kien-truc/01-05-locking-concurrency.md) | Metronome 2025 |
| | [01-06 WAL/redo, recovery](01-truc-kien-truc/01-06-wal-redo-recovery.md) | Dẫn sang bài khác |
| | [01-07 Plan stability](01-truc-kien-truc/01-07-plan-stability.md) | Dẫn sang bài khác |
| 2. Index | [02-01](02-index/02-01-btree-ben-trong.md), [02-02](02-index/02-02-chon-index.md) | GitLab 2023 |
| 3. Optimizer | [03-01](03-optimizer/03-01-thong-ke-va-uoc-luong.md), [03-02](03-optimizer/03-02-chi-phi-limit-join.md) | GoCardless |
| 4. Vận hành | [04-01](04-van-hanh/04-01-chan-doan-va-canh-bao.md), [04-02](04-van-hanh/04-02-backup-va-khoi-phuc.md) | GitLab 2017 |
| 5. Phân tán | [05-01](05-phan-tan/05-01-replication-va-read-replica.md), [05-02](05-phan-tan/05-02-failover.md), [05-03](05-phan-tan/05-03-sharding.md) | OpenAI, GitHub 2018, GoCardless 2017, Notion, Figma |
| 6. Ứng dụng | [06-01](06-application/06-01-jdbc-va-pool.md), [06-02](06-application/06-02-spring-va-orm.md) | Woowahan Brothers 2020 |
| Lab | [07 Tự gây lỗi và quan sát](07-lab.md) | |

Tầng 2–6 lấy PostgreSQL làm chính, chỉ nhắc InnoDB và Oracle khi khác biệt làm đổi quyết định. Số đo đều từ PostgreSQL 19.

## Nên đọc gì trước

| Bạn đang | Đọc |
|---|---|
| Có truy vấn chậm | [04-01](04-van-hanh/04-01-chan-doan-va-canh-bao.md) → [03-02](03-optimizer/03-02-chi-phi-limit-join.md) → [02-02](02-index/02-02-chon-index.md) |
| Viết dịch vụ Spring | [06-01](06-application/06-01-jdbc-va-pool.md), [06-02](06-application/06-02-spring-va-orm.md), [00-03](00-nen-tang/00-03-transaction-theory.md) |
| Sắp chạy migration trên bảng lớn | [01-05](01-truc-kien-truc/01-05-locking-concurrency.md), rồi lab 2 |
| Nhận vận hành một cụm có sẵn | [04-02](04-van-hanh/04-02-backup-va-khoi-phuc.md), [04-01](04-van-hanh/04-01-chan-doan-va-canh-bao.md), [01-04](01-truc-kien-truc/01-04-mvcc.md) |
| Học bài bản | Theo thứ tự tầng 0 → 6. Mỗi bài đọc phần "Câu hỏi" trước; trả lời được hết thì bỏ qua bài đó |

## Những thứ cố tình KHÔNG có trong bộ này

- Cú pháp DDL/admin đặc thù từng engine — tra được, không phân biệt level.
- Checklist tuning ("set X = Y cho nhanh") — vô giá trị nếu không suy ra được từ cơ chế.
- Benchmark so sánh giữa các engine — gần như luôn sai vì workload khác nhau. Học *hình dạng* trade-off, không học con số.
- Exadata / RAC chi tiết — hiểu ý tưởng shared-disk là đủ nếu không vận hành nó.
- Nội dung tối ưu cho chứng chỉ.

## Tiêu chí "đã đạt"

Không đo bằng số file đã đọc. Đo bằng khả năng trả lời 4 câu trong [`99-on-tap/tieu-chi-tu-kiem.md`](99-on-tap/tieu-chi-tu-kiem.md) mà không tra cứu.
