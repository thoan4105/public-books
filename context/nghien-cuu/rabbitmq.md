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
