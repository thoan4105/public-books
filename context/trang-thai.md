# Trạng thái công việc

Cập nhật: 2026-12-29

## Đã xong

- Tổ chức lại 9 bộ vào `docs/`, dựng MkDocs, push lên `thoan4105/public-books`.
- Rà soát 9 bộ, khảo sát nguồn, viết [kế hoạch nâng cấp](../plans/ke-hoach-nang-cap.md).

## Yêu cầu gốc của người dùng

Tài liệu phải vừa cung cấp kiến thức, vừa có ví dụ và đối chiếu với hệ thống production thật. Làm lần lượt từng chủ đề.

## Quyết định

| Quyết định | Trạng thái |
|---|---|
| Giữ cấu trúc bài hiện có, thêm "Case production" và "Nguồn tham khảo" | Đã duyệt qua bài làm thử |
| Thứ tự: Kafka → Database → Distributed → Redis → Base OS → bốn bộ còn lại | Đề xuất, chờ duyệt |
| Làm thử `kafka/04-consumer-side` và `kafka/10-observability-va-runbook` trước | Đã duyệt, đã xong |

## Còn treo

- GitHub Pages: đã bật, site chạy tại https://thoan4105.github.io/public-books/ (kiểm tra 2026-12-28).
- Bộ Database: đã push 2026-12-29, chờ người dùng góp ý.
- Database, chưa có case công khai đủ tốt: index bloat (02-01), cấu hình bộ nhớ (01-02). Bài gốc của Uber không mở được, 01-03 dựa trên LWN và ghi rõ là nguồn gián tiếp.
- Database, phần InnoDB và Oracle: chỉ đối chiếu tài liệu ở chỗ đã sửa, chưa chạy lab.
- Distributed: lab dùng Java thuần, không dùng Toxiproxy + Spring như kế hoạch.
- Redis, không tìm được case công khai đủ tốt: script Lua làm treo server (12), Redis Stream (11), mất tiền do Redis lock (09, thay bằng tranh luận Kleppmann–antirez và Jepsen etcd).
- Redis, lab 7 không tái hiện được spike do eviction của GitLab; bài ghi rõ như vậy. Mỗi lab mới chạy một lần.
- Redis, hai đoạn lệnh trong bài lấy từ tài liệu, chưa chạy thử vì Docker đã tắt: script Lua treo (12, mục 6) và `HOTKEYS` (14).
- Loại C (skipped) và share group: chưa tìm được postmortem công khai, đã ghi rõ trong bài.
- Tiered storage (KIP-405) mới nhắc ở `13`, chưa có bài. Nguồn đã đọc: bài Honeycomb về metadata của Confluent Tiered Storage (bản thương mại).
- Base OS: SYN queue đã sửa theo mã nguồn kernel. Chưa có case production cho false sharing/cache (02) và coordinated omission (06), đã ghi rõ trong bài.
- Base OS: bài gốc của Netflix (virtual thread) và Uber (cpuset) không mở được, chỉ nhắc tên, không trích số. `Pinning.java` chưa chạy trên JDK 24+.
- Base OS: lab chỉ dùng JDK trên Windows vì Docker tắt. Chưa có lab cgroup thật, accept queue, THP trên Linux; bảng 38 đề ở `07` vẫn là đề bài.
- RabbitMQ: lab chạy trên bản cài Windows của 4.4.2 (Erlang 28.5), chưa chạy qua `docker-compose.yml`. Mẫu bảng job PostgreSQL và đặt replica theo vùng (4.4) chưa chạy thử, bài ghi rõ.
- RabbitMQ, chưa có case công khai đủ tốt: 06, 07, 08, 11, 12, 13, 14. Bài DoorDash chặn đọc tự động nên không kể (10).
- Event-Driven DDD, chưa có case công khai đủ tốt: 03, 08, 09; các chương 01, 02, 05, 06, 11 dẫn sang case ở chương khác. Netflix, DoorDash, Wix chặn đọc tự động nên không kể.
- Event-Driven DDD: case Knight Capital (13) dựa trên hai nguồn thứ cấp vì sec.gov trả 403. Cần đọc bản gốc Release 34-70694 nếu có cách hợp lệ.
- Event-Driven DDD: lab không có Kafka và Debezium; chỉ chạy trên Windows. Cấu hình `staleness.*` và chế độ `outbox` của Modulith chưa chạy thử.

## Tiến độ theo đợt

| Đợt | Nội dung | Trạng thái |
|---|---|---|
| 0 | Hai bài Kafka làm thử | Khuôn mẫu đã được duyệt 2026-12-28 |
| 1 | Toàn bộ Kafka: sửa lỗi, cập nhật 4.4, case, bài 14 (share group), bài 15 và `labs/kafka` | Đã push và deploy 2026-12-28 (`eb9ae7d`) |
| 2 | Database: sửa 11 bài tầng 0–1 theo PG 19, viết 11 bài tầng 2–6, `07-lab.md`, `labs/database` | Đã push 2026-12-29 |
| 3 | Distributed Systems (13 bài + `14-lab.md`, `labs/distributed`) và Redis theo 8.10.3 (17 bài + `18-lab.md`, `labs/redis`); viết lại `redis/15` | Đã viết xong 2026-12-29, đã push 2026-12-29 |
| 4 | Base OS: sửa 7 bài, thêm case (Indeed, Twitter, GitHub, Cloudflare), pinning/JEP 491, `08-lab-chay-duoc.md`, `labs/base-os` (6 lab) | Đã push 2026-12-29 |
| 5a | RabbitMQ theo 4.4.2: sửa 15 chương + 4 phụ lục, case CircleCI (05), Prequel (15), benchmark ổ đĩa (03), PostgreSQL làm queue (15), `16-lab.md`, `labs/rabbitmq` (7 lab) | Xong 2026-12-29 |
| 5b | Event-Driven DDD: sửa 4 lỗi thiết kế (relay song song, `xid8`, deadline, closing the books), cập nhật Modulith 2.2 và Kafka 4.4, 8 case (04, 07, 10, 12–15), `16-lab.md`, `labs/event-driven-ddd` (8 lab) | Đã push 2026-12-29 |
| 5c–6 | Clean Architecture, Design Patterns; rồi trang tra cứu theo sự cố | Chưa bắt đầu; tiếp theo là Clean Architecture |
