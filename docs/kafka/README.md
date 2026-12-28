# Series: Kafka — Vì sao message không được xử lý trong Production

> Một series phân tích từ **bản chất (first principles)** thay vì hướng dẫn sử dụng.
> Đối tượng: Backend/Senior Engineer đang vận hành Kafka thật trong production, đang trên đường lên Staff/Architect.

---

## Tư tưởng xuyên suốt

Ba câu này là trục của toàn bộ series. Nếu chỉ nhớ được ba câu, hãy nhớ ba câu này:

1. **Kafka không có khái niệm "message đã được xử lý".** Nó chỉ có **offset đã được commit**. Toàn bộ độ tin cậy của hệ thống nằm ở việc bạn đặt lệnh commit ở đâu so với business logic.
2. **Ordering guarantee của Kafka là con dao hai lưỡi.** Nó đảm bảo thứ tự trong partition, đồng nghĩa với việc **một message lỗi chặn toàn bộ partition phía sau nó**.
3. **Kafka hiếm khi là thủ phạm thật.** Trong phần lớn incident, nguyên nhân gốc nằm ở downstream (DB, HTTP, Redis) hoặc ở cách app dùng client, không phải ở broker.

---

## Mục lục

| # | File | Nội dung | Tầng |
|---|------|----------|------|
| 00 | [00-tong-quan-va-framework-chan-doan.md](./00-tong-quan-va-framework-chan-doan.md) | Định nghĩa lại vấn đề, đường đi của message, phương pháp cắt nhị phân | Khái niệm |
| 01 | [01-phan-loai-failure-modes.md](./01-phan-loai-failure-modes.md) | Stuck / Slow / Skipped / Never-arrived và vì sao `lag = 0` là bẫy | Khái niệm |
| 02 | [02-producer-side.md](./02-producer-side.md) | `send()` nuốt lỗi, acks, ISR, delivery.timeout, buffer | Cơ chế |
| 03 | [03-broker-side.md](./03-broker-side.md) | HW vs LSO, hanging transaction, retention, unclean leader election | Cơ chế |
| 04 | [04-consumer-side.md](./04-consumer-side.md) | Rebalance loop, poison pill, skew, offload sai cách, auto-commit | Cơ chế |
| 05 | [05-downstream-va-ha-tang.md](./05-downstream-va-ha-tang.md) | Connection pool, lock contention, timeout, k8s SIGTERM, GC | Cơ chế |
| 06 | [06-chien-luoc-error-handling.md](./06-chien-luoc-error-handling.md) | So sánh retry in-place / DLQ / retry topic / pause / circuit breaker | Trade-off |
| 07 | [07-delivery-semantics-va-idempotency.md](./07-delivery-semantics-va-idempotency.md) | At-least-once, EOS thật sự bảo vệ cái gì, idempotency ở tầng nghiệp vụ | Trade-off |
| 08 | [08-transactional-outbox-va-cdc.md](./08-transactional-outbox-va-cdc.md) | Dual-write problem, outbox, Debezium CDC | Kiến trúc |
| 09 | [09-rebalance-protocol.md](./09-rebalance-protocol.md) | Hai loại timeout, eager và cooperative, static membership, protocol mới KIP-848 | Internals |
| 10 | [10-observability-va-runbook.md](./10-observability-va-runbook.md) | Metrics cần có, cây chẩn đoán, runbook incident | Vận hành |
| 11 | [11-config-reference-production.md](./11-config-reference-production.md) | Cấu hình nền + cách suy ra từng con số | Best practice |
| 12 | [12-cau-hoi-senior-architect.md](./12-cau-hoi-senior-architect.md) | Câu hỏi phỏng vấn + đáp án phân tích | Ôn tập |
| 13 | [13-roadmap-tiep-theo.md](./13-roadmap-tiep-theo.md) | Học gì tiếp theo, thứ tự ưu tiên | Định hướng |
| 14 | [14-share-groups.md](./14-share-groups.md) | Hàng đợi trên Kafka: ack từng record, số lần giao, DLQ | Kiến trúc |
| 15 | [15-lab.md](./15-lab.md) | Bốn kịch bản lỗi chạy được trên máy | Thực hành |

---

## Cách đọc

**Nếu đang có incident:** đọc thẳng [10](./10-observability-va-runbook.md) → [01](./01-phan-loai-failure-modes.md) để phân loại triệu chứng → nhảy vào file tầng tương ứng.

**Nếu học có hệ thống:** đọc tuần tự 00 → 12, rồi 14. Làm [lab](./15-lab.md) song song với bài 03, 04 và 14.

**Nếu chuẩn bị phỏng vấn Senior/Staff:** 01 → 07 → 08 → 09 → 12.

---

## Case production trong bộ này

| Công ty | Chuyện gì xảy ra | Bài |
|---|---|---|
| Allegro | p999 của produce 3 giây vì journal của ext4 | [02](./02-producer-side.md#8-case-production) |
| Honeycomb | Đổi producer client làm lộ một hệ thống mong manh | [02](./02-producer-side.md#8-case-production) |
| Jepsen | Transaction đã commit vẫn mất dữ liệu | [03](./03-broker-side.md#8-case-production) |
| trivago, Grab | Lag cao khi CPU rảnh; autoscaler làm lệch tải | [04](./04-consumer-side.md#10-case-production) |
| Slack | Database hồi phục mà hàng đợi vẫn kẹt | [05](./05-downstream-va-ha-tang.md#8-case-production) |
| Uber | Retry topic và dead letter queue | [06](./06-chien-luoc-error-handling.md#8-case-production) |
| Segment | Khử trùng 200 tỷ message | [07](./07-delivery-semantics-va-idempotency.md#9-case-production) |
| Shopify | CDC trên hơn 100 shard | [08](./08-transactional-outbox-va-cdc.md#8-case-production) |
| Very Good Security | Thêm consumer làm group nghẽn hơn | [09](./09-rebalance-protocol.md#8-case-production) |
| Cloudflare, PagerDuty | Health check gây rebalance dây chuyền | [10](./10-observability-va-runbook.md#9-case-production) |
| Uber | Consumer Proxy: nhiều worker trên một partition | [14](./14-share-groups.md#7-case-production) |

---

## Phạm vi

- Kafka 4.x (đối chiếu với 4.4), Spring Boot 4 / Spring Kafka 4. Chỗ nào khác ở 3.x có ghi chú riêng
- Ví dụ bằng Java
- Không bàn Kafka Streams (sẽ có series riêng), không bàn cách cài đặt cluster

## Mức độ chắc chắn

Các con số mặc định (`max.poll.interval.ms = 300000`, `session.timeout.ms = 45000`, ...) đối chiếu với tài liệu Kafka 4.4 ngày 2026-12-28. **Luôn kiểm tra lại với version thực tế của bạn** — Kafka đã đổi một vài giá trị mặc định quan trọng qua các bản (ví dụ `session.timeout.ms` từ 10s lên 45s ở 3.0, `linger.ms` từ 0 lên 5 ở 4.0, `offsets.retention.minutes` từ 24h lên 7 ngày ở 2.0).
