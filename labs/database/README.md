# Lab Database

PostgreSQL 19 gồm một primary và một standby streaming, kèm một ứng dụng Spring Boot nhỏ, để tự gây lỗi rồi quan sát.

Hướng dẫn từng bước: [docs/database-internals/07-lab.md](../../docs/database-internals/07-lab.md)

| File | Dùng để |
|---|---|
| `docker-compose.yml` | Primary cổng 55432, standby cổng 55433, chỉ mở trên `127.0.0.1` |
| `psql.sh` | Chạy `psql` trong container; `NODE=standby` để vào standby |
| `sql/*.sql` | Index, HOT, UUID, BRIN, optimizer, phân trang |
| `07-*.sh` đến `12-*.sh` | Horizon, khóa, replica, REPACK, failover, PITR |
| `app/` | JDBC, HikariCP, JPA, isolation trong Spring |

Không dùng cấu hình này cho production: mật khẩu nằm trong file, không có TLS và backup.
