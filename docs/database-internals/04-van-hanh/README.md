# Tầng 4: Vận hành

> Tiên quyết: tầng 1. Bài này nối từng loại sự cố về quyết định kiến trúc sinh ra nó.

| Sự cố | Engine | Gốc rễ | Đọc |
|---|---|---|---|
| Bloat, transaction dài chặn VACUUM | PostgreSQL | Version cũ nằm ngay trong bảng | [01-04](../01-truc-kien-truc/01-04-mvcc.md) |
| Cạn XID | PostgreSQL | XID 32 bit, cần freeze | [01-04](../01-truc-kien-truc/01-04-mvcc.md), case Sentry |
| Savepoint làm nghẽn replica | PostgreSQL | Subtransaction tràn cache | [01-04](../01-truc-kien-truc/01-04-mvcc.md), case GitLab 2021 |
| Cạn multixact member | PostgreSQL trước 19 | Nhiều transaction khóa chung một dòng | [01-05](../01-truc-kien-truc/01-05-locking-concurrency.md), case Metronome |
| DDL làm cả bảng đứng | PostgreSQL | Hàng đợi khóa | [01-05](../01-truc-kien-truc/01-05-locking-concurrency.md) |
| Nghẽn `lock_manager` | PostgreSQL trước 18 | Mỗi index là một khóa | [02-02](../02-index/02-02-chon-index.md), case GitLab 2023 |
| `pg_wal` đầy đĩa | PostgreSQL | Slot giữ WAL không giới hạn | [05-01](../05-phan-tan/05-01-replication-va-read-replica.md) |
| History list tăng | InnoDB | Purge bị transaction dài chặn | [01-04](../01-truc-kien-truc/01-04-mvcc.md) |
| Deadlock do gap lock | InnoDB | Next-key lock ở `REPEATABLE READ` | [01-05](../01-truc-kien-truc/01-05-locking-concurrency.md) |
| ORA-01555 | Oracle | Undo bị ghi đè | [01-04](../01-truc-kien-truc/01-04-mvcc.md) |
| Chờ ITL | Oracle | Hết ô ITL trong block | [01-05](../01-truc-kien-truc/01-05-locking-concurrency.md) |
| Plan đổi đột ngột | Cả ba | Thống kê lệch | [03-01](../03-optimizer/03-01-thong-ke-va-uoc-luong.md), case GoCardless |
| Pool cạn mà DB rảnh | Ứng dụng | Một request giữ hai kết nối | [06-01](../06-application/06-01-jdbc-va-pool.md), case Woowahan |

| Bài | Nội dung | Case production |
|---|---|---|
| [04-01 Chẩn đoán và cảnh báo](04-01-chan-doan-va-canh-bao.md) | Quy trình 5 phút đầu, wait event, bộ cảnh báo tối thiểu | Dẫn sang case ở các bài khác |
| [04-02 Backup và khôi phục](04-02-backup-va-khoi-phuc.md) | PITR, kiểm chứng backup, thao tác nguy hiểm | GitLab 31/01/2017 |
