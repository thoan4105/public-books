# Consistency Report — 2026-10-09

## Automated

`python .claude/scripts/check_consistency.py docs/rabbitmq-deep-dive` → `OK - no deterministic issues found.` (exit 0), chạy lại sau mọi sửa đổi của phase 6.

## Contradictions

| Chương A | Chương B | Mâu thuẫn | Xử lý |
|---|---|---|---|
| 4 (4.2.3), 6 (6.3) | 3 (3.2.3) | 4 và 6 nói delivery limit chặn vòng lặp requeue của Spring; 3 nói từ 4.3 `basic.nack` không tăng delivery count | Thêm điều kiện vào 4 và 6: ở 4.3 chỉ chặn được nếu framework trả lỗi bằng `basic.reject`; khuyến nghị listener tự route sang parking |
| 3 (argument/policy) | 2 (alternate-exchange) | Bản nháp 3 viết "operator policy > policy > argument", 2 (đúng theo docs) nói argument thắng | Sửa 3 theo docs; câu hỏi 3.7.5 và phụ lục C thống nhất |
| 5 (5.2.5) | 6 (6.1) | Hành vi consumer timeout | Thống nhất: trang Consumers nói đóng channel và requeue mọi unacked; blog 4.3 nói cancel consumer. Chương 5 trình bày cả hai, chương 6 tham chiếu chương 5 |
| 13 | 15 | Ngưỡng IoT ("vài trăm nghìn" vs "hàng chục triệu") | Thống nhất một ngưỡng: vùng đã có số đo ~1 triệu kết nối (blog native MQTT) |
| 11 (11.2.2) | 11 (11.4) | Lối thoát khi nhóm đọc gần toàn bộ dữ liệu: stream hay Kafka | Thêm tiêu chí: stream nếu đã có RabbitMQ và không cần compaction/tiered/hệ sinh thái; Kafka khi cần |
| 15 (15.3) | 15 (15.5) | "phát qua outbox vào cả hai" vs "một hướng chảy, một chỗ chuyển" | Sửa 15.3: outbox → RabbitMQ → một relay sang Kafka |

## Duplication

| Nội dung | Xuất hiện ở | Chủ sở hữu | Xử lý |
|---|---|---|---|
| Thiết kế routing key như schema | 2, 11 | 11 | 2 giữ quy tắc wildcard (cơ chế), 11 giữ thiết kế schema; link chéo |
| Delivery limit 4.3 | 3, 4, 5, 6, 10 | 3 | Các chương khác 1–2 câu + link chương 3 |
| Consumer timeout | 5, 6, 10 | 5 | 6 và 10 nhắc ngắn + link |
| Delayed message / plugin archive | 6, 10 | 6 | 10 tóm tắt + link |
| Share group | 1, 10, 12, 15 | 10 (10.2.6) | 1, 12, 15 nhắc ngắn |
| Fan-out storage per queue type | 3, 11 | 11 | 3 nêu ngưỡng CQv2 ở mức lưu trữ, 11 phân tích chi phí fan-out |

## Unkept forward promises

29 cặp forward reference (plan.md mục 11) đã được rà: mọi chương đích có nội dung được hứa. Không có lời hứa treo.

## Terminology drift (glossary updated?)

- Thêm vào glossary: `shared subscription`, `RPO / RTO`, `KRaft`.
- "automatic ack (no-ack)" dùng thống nhất ở 4 và 12.
- "partition stream" dùng ở 14 theo quy tắc glossary.
- "publisher" cho ngữ cảnh RabbitMQ ở 11 (đã đổi một số chỗ "producer").

## Reading path assessment

Đọc tuần tự 1 → 15: thuật ngữ nền (queue/log, exchange, quorum, Raft) được giới thiệu ở 1–3 trước khi dùng ở Phần II/III. Chương 11 bổ sung tiền đề chương 3 và 7. Đường "đang chọn công nghệ" (1 → 15 → 10–14) đọc được độc lập vì 15 tóm tắt kết luận từng chương và link sâu.

## Mâu thuẫn nguồn để ngỏ (đã trình bày công khai trong tài liệu)

- Consumer timeout trên AMQP 0-9-1 ở 4.3 (chương 5).
- Amazon MQ hỗ trợ stream hay không (chương 15).
- Chu kỳ scrape Prometheus 30 s vs tối thiểu 15 s (chương 9).
