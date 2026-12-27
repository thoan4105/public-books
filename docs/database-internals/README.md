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
| Plan stability | Không có cơ chế chính thức | Optimizer hints | SQL Plan Baseline (SPM) |

## Cấu trúc thư mục

```
00-nen-tang/        Tầng 0 — nền không thuộc engine nào   [VIẾT ĐẦY ĐỦ]
01-truc-kien-truc/  Tầng 1 — sáu trục, học so sánh         [VIẾT ĐẦY ĐỦ]
02-index/           Tầng 2 — index internals               [KHUNG]
03-optimizer/       Tầng 3 — optimizer & statistics        [KHUNG]
04-van-hanh/        Tầng 4 — failure modes & observability [KHUNG]
05-phan-tan/        Tầng 5 — replication, HA, scale-out    [KHUNG]
06-application/     Tầng 6 — JDBC, pool, Spring            [KHUNG]
99-on-tap/          Câu hỏi phản biện, tiêu chí tự kiểm
```

`[KHUNG]` = có dàn ý chi tiết, câu hỏi dẫn đường và danh sách observable, nhưng nội dung sẽ được viết đầy đủ khi học tới. Viết trước tất cả sẽ tạo ra tài liệu để đọc lướt, không phải để học.

## Thứ tự học đề xuất

| # | Nội dung | Vì sao đặt ở đây |
|---|---|---|
| 1 | `00-nen-tang/*` (toàn bộ) | Không có tầng này thì mọi thứ phía trên chỉ là ghi nhớ |
| 2 | [`01-04-mvcc.md`](01-truc-kien-truc/01-04-mvcc.md) + VACUUM | Đóng vòng cung MVCC của PostgreSQL |
| 3 | InnoDB purge, đối chiếu (2) | So sánh trực tiếp hai chiến lược dọn version |
| 4 | Oracle undo, ITL, ORA-01555 | Hoàn tất trục MVCC cho cả ba engine |
| 5 | [`01-05-locking-concurrency.md`](01-truc-kien-truc/01-05-locking-concurrency.md) | Nguồn gốc phần lớn deadlock production |
| 6 | [`01-06-wal-redo-recovery.md`](01-truc-kien-truc/01-06-wal-redo-recovery.md) | Trục durability |
| 7 | [`01-07-plan-stability.md`](01-truc-kien-truc/01-07-plan-stability.md) | Trục 7; nối sang tầng optimizer |
| 8 | [`02-index/`](02-index/README.md), [`03-optimizer/`](03-optimizer/README.md) | Cần tầng 1 làm nền |
| 9 | [`04-van-hanh/`](04-van-hanh/README.md) | Biến lý thuyết thành công cụ chẩn đoán |
| 10 | [`05-phan-tan/`](05-phan-tan/README.md), [`06-application/`](06-application/README.md) | Tầng ngoài cùng |

## Cách dùng mỗi file

Mỗi file theo 7 tầng cố định:

1. Khái niệm
2. Cơ chế hoạt động
3. Ví dụ / observable
4. Trade-off
5. Best practices
6. Lỗi thường gặp trong production
7. Câu hỏi Senior/Architect

Đọc mục 7 **trước**. Nếu trả lời được hết thì bỏ qua file. Nếu không, đọc từ đầu và quay lại mục 7 để tự kiểm.

## Những thứ cố tình KHÔNG có trong bộ này

- Cú pháp DDL/admin đặc thù từng engine — tra được, không phân biệt level.
- Checklist tuning ("set X = Y cho nhanh") — vô giá trị nếu không suy ra được từ cơ chế.
- Benchmark số tuyệt đối giữa engine — gần như luôn sai vì workload khác nhau. Học *hình dạng* trade-off, không học con số.
- Exadata / RAC chi tiết — hiểu ý tưởng shared-disk là đủ nếu không vận hành nó.
- Nội dung tối ưu cho chứng chỉ.

## Tiêu chí "đã đạt"

Không đo bằng số file đã đọc. Đo bằng khả năng trả lời 4 câu trong [`99-on-tap/tieu-chi-tu-kiem.md`](99-on-tap/tieu-chi-tu-kiem.md) mà không tra cứu.
