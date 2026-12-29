# RabbitMQ: ghi chú nghiên cứu

**Hiện trạng `docs/rabbitmq-deep-dive`**: 126 link ở phụ lục, cơ chế tốt (Khepri, delivery limit, consumer timeout đều có). Không có case công ty; không nhắc PostgreSQL làm queue.

## Case

- ✅ **CircleCI, 21/05/2021** `[rb-circle]` https://discuss.circleci.com/t/postmortem-may-21-2021-delay-in-starting-docker-jobs-machine-remote-docker-environments-blocked/40274
    - Nâng 3.8.9 → 3.8.16. Changelog mô tả ack timeout 15 phút cho quorum queue, nhưng queue của họ cũng bị. Consumer của VM destroyer mất dần, VM không được xoá, rồi chặn việc tạo VM. Khoảng 12 giờ (theo danh mục Dan Luu).
    - Bài 05 đang ghi mặc định 30 phút: cần nêu giá trị theo từng phiên bản.
- ✅ **Prequel, bỏ RabbitMQ** `[rb-prequel]` https://www.prequel.co/blog/sql-maxis-why-we-ditched-rabbitmq-and-replaced-it-with-a-postgres-queue
    - Vài nghìn job mỗi ngày, job dài. Vướng prefetch và kết nối lại consumer. HN 2023: 628 điểm, 361 bình luận; nên đọc phần phản biện về cấu hình.
- ⚠️ **DoorDash, Celery/RabbitMQ → Kafka (2020)** https://careersatdoordash.com/blog/eliminating-task-processing-outages-with-kafka/
    - Theo slide và nguồn thứ cấp: hơn 900 loại task; consumer Celery ngừng xử lý kể cả lúc tải thấp; đổi broker không giải quyết được connection churn.
- ✅ **Quorum queue và ổ đĩa** `[rb-blogqq]` https://www.rabbitmq.com/blog/2020/04/21/quorum-queues-and-why-disks-matter
    - Tách ổ cho WAL giúp HDD gần bằng SSD ở tải nhẹ hỗn hợp; một HDD thì kém. Benchmark năm 2020.

## Tham khảo

Partitions, bản 4.x đã bỏ các chiến lược xử lý partition `[rb-parts]` · CloudAMQP best practices `[rb-cloudamqp]` · https://training.cloudamqp.com/ · Giám sát: https://www.cloudamqp.com/blog/monitoring-rabbitmq-in-production/ (chưa đọc)
Các nguồn nói khác nhau về memory watermark mặc định (40% hoặc 60%): tra tài liệu theo phiên bản.

## Câu hỏi forum (Stack Overflow, số vote)

577 RabbitMQ hay Kafka (42151544) · 275 vì sao cần broker thay DB (13005410) · 251 connection và channel (18418936) · 249 nhiều consumer cùng message (10620976)

## Đã kiểm chứng khi viết (2026-12-29)

- **nack hay reject trong Spring AMQP** (đọc mã nguồn theo tag): nack ở 3.2.0, 3.2.8, 4.0.0–4.0.5, 4.1.0–4.1.1; reject từ 4.0.6, 4.1.2, 4.2.0. RabbitMQ 4.3+ không tính nack vào delivery limit, nên bản cũ lặp vô hạn (lab 3: 1.498 lần trong 5 giây với 4.1.1; 6 lần với 4.2.1).
- **`check_local_alarms` là lệnh rỗng trên 4.4.2**, trả mã 0 cả khi có memory alarm. Dùng `check_alarms`.
- Metric `rabbitmq_alarms_*_watermark` có thật trên 4.4.2 dù không nằm trong `metrics.md`.
- Consumer timeout: 15 phút ở 3.8.15, 30 phút từ 3.8.17; từ 4.3 chỉ quorum queue, huỷ consumer thay vì đóng channel.
- `delivery-limit` đổi bằng policy và `x-modulus-hash` vào lõi: release note 4.3.0 và 4.4.0 cùng ghi (PR 16035, 15849). Đã thử policy trên 4.4.2, có tác dụng.
- Memory watermark mặc định là 0.6 (tài liệu 4.4); 0.4 là số cũ.
- Prequel: phản biện trên HN 35526846 về prefetch và ack sớm; lab 4 dựng lại được triệu chứng bằng ack sớm. Vẫn là suy luận.
