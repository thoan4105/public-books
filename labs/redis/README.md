# Lab Redis

Bảy script Docker và một chương trình Java, dùng Redis 8.10.3.

Hướng dẫn và kết quả: [docs/redis/18-lab.md](../../docs/redis/18-lab.md)

| File | Dùng để |
|---|---|
| `01-master-rong.sh` | Master khởi động lại rỗng, kéo replica rỗng theo |
| `02-khoa-khi-failover.sh` | Hai tiến trình cùng giữ một lock sau failover |
| `03-day-bo-nho.sh` | Đầy `maxmemory` với bốn chính sách |
| `04-keys-va-scan.sh` | `KEYS`, `SCAN`, `UNLINK` trên 2 triệu key |
| `05-bo-nho-hash.sh` | Cùng dữ liệu, bốn cách lưu |
| `06-rate-limit.sh` | Lách giới hạn ở mép cửa sổ; `INCREX` |
| `07-day-bo-nho-do-tre.sh` | Evict liên tục ảnh hưởng latency thế nào |
| `Stampede.java` | 200 luồng đọc một key: ba cách nạp lại (cần `docker compose up -d a` trước) |

Cần Docker và Git Bash (hoặc bash bất kỳ); `Stampede.java` cần thêm JDK 21. Hai container thuộc project riêng `public-books-redis-lab`, không lưu dữ liệu, chỉ mở cổng 127.0.0.1:16379.

Dọn dẹp: `docker compose down -v`
