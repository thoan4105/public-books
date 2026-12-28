# Kafka: ghi chú nghiên cứu

**Hiện trạng `docs/kafka`** (15 file): 0 link nguồn, viết cho Kafka 3.x. Không có KIP-848, share group (KIP-932), Kafka 4, tiered storage. KRaft có ở 2 file, static membership 7, cooperative 6. Bộ RabbitMQ (bài 10) đã viết về Kafka 4.2 share group, cần thống nhất.

## Case

- ✅ **Cloudflare, health check consumer** `[kf-cf]` https://blog.cloudflare.com/intelligent-automatic-restarts-for-unhealthy-kafka-consumers/
    - Consumer không xác nhận lệnh rebalance thì chờ mãi ở partition đã bị thu hồi: treo mà không báo lỗi.
    - Health check so committed offset với lần trước, lưu trong bộ nhớ. Sau rebalance, giá trị cũ của partition không còn giữ làm service bị báo hỏng nhầm. Phải xử lý cả partition được giao thêm và bị lấy đi.
- ✅ **Slack, job queue** `[kf-slack]` https://slack.engineering/scaling-slacks-job-queue/
    - DB nghẽn → job chạy chậm → Redis chạm giới hạn bộ nhớ. Dequeue cũng cần một ít bộ nhớ trống nên DB đã ổn mà hàng đợi vẫn khoá, phải can thiệp tay.
    - Đặt Kafka trước Redis; JQRelay chuyển job sang Redis và giới hạn tốc độ theo tốc độ xử lý.
- ✅ **Grab, scale consumer** `[kf-grab]` https://engineering.grab.com/optimally-scaling-kafka-consumer-applications
    - HPA đổi số pod làm tải partition trên mỗi pod không đều. Chuyển sang số pod cố định bằng số partition và dùng VPA: giảm khoảng 45% mức dùng so với mức yêu cầu tài nguyên.
- ✅ **trivago** `[kf-trivago]` https://tech.trivago.com/post/2026-06-12-how-we-cut-kafka-consumer-deployment-costs-by-83
    - Replica đã bằng số partition nên không giảm lag bằng cách thêm pod. Sau tối ưu: 60 xuống 6 pod, bài ghi chi phí giảm 83%, chấm dứt chuỗi 19 sự cố P1. Cần đọc kỹ cách tính vì 60→6 là 90% số pod.
- ✅ **Very Good Security** `[kf-vgs]` https://www.verygoodsecurity.com/blog/posts/solving-kafka-rebalancing-issues-a-case-study
    - 100 consumer khởi động cùng lúc. Session timeout 30s→60s, heartbeat 20s, max poll interval 300s→600s, max poll records 10→5, chuyển CooperativeSticky. Client Python, cần đổi tên tham số sang Java.
- ✅ **Shopify, CDC** `[kf-shopify]` https://shopify.engineering/capturing-every-change-shopify-sharded-monolith
    - Hơn 100 database shard, mỗi shard một Debezium connector. Mặc định mỗi bảng mỗi instance một topic nên phải gộp. Snapshot giữ read lock trên bảng; họ viết chế độ snapshot riêng.
- 🔎 **Cloudflare, 1 nghìn tỷ message** `[kf-cf-tr]` https://blog.cloudflare.com/using-apache-kafka-to-process-1-trillion-messages/
- ⚠️ **Uber Consumer Proxy** https://www.uber.com/en-US/blog/kafka-async-queuing-with-consumer-proxy/ (bản mới: uForwarder, https://www.uber.com/en-ID/blog/introducing-ufowarder)
    - Theo kết quả tìm kiếm: proxy đẩy message qua gRPC; tracker theo dõi trạng thái commit từng offset; DLQ cho poison pill; phát hiện và gỡ head-of-line blocking.
- ⚠️ **Uber, retry topic và DLQ** https://www.uber.com/en-IN/blog/reliable-reprocessing/ (chưa có dữ kiện)

## Khác

- KIP-848 `[kf-kip848]`: đặc tả đầy đủ, nguồn chính để viết lại bài 09.
- "Kafka is fast, I'll use Postgres" `[kf-topicp]`: benchmark cụm Postgres 3 node đạt 5 MB/s ghi, 25 MB/s đọc. Bài có quan điểm rõ, dùng kèm phản biện. HN 2025: 561 điểm, 401 bình luận.
- Khoá miễn phí: https://developer.confluent.io/courses/ `[kf-confluent]`

## Câu hỏi forum (Stack Overflow, số vote)

577 RabbitMQ hay Kafka (42151544) · 416 topic và partition (38024514) · 327 Kafka làm event store (17708489) · 286 offset của consumer (32390265) · 202 có cần key (29511521) · 86 đồng bộ transaction DB và producer (52207598, cao nhất tag spring-kafka) · 36 `Expiring 1 record(s)` (46649748)
