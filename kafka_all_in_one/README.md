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
| 09 | [09-rebalance-protocol.md](./09-rebalance-protocol.md) | Eager vs Cooperative, static membership, hai loại timeout | Internals |
| 10 | [10-observability-va-runbook.md](./10-observability-va-runbook.md) | Metrics cần có, cây chẩn đoán, runbook incident | Vận hành |
| 11 | [11-config-reference-production.md](./11-config-reference-production.md) | Cấu hình nền + cách suy ra từng con số | Best practice |
| 12 | [12-cau-hoi-senior-architect.md](./12-cau-hoi-senior-architect.md) | Câu hỏi phỏng vấn + đáp án phân tích | Ôn tập |
| 13 | [13-roadmap-tiep-theo.md](./13-roadmap-tiep-theo.md) | Học gì tiếp theo, thứ tự ưu tiên | Định hướng |

---

## Cách đọc

**Nếu đang có incident:** đọc thẳng [10](./10-observability-va-runbook.md) → [01](./01-phan-loai-failure-modes.md) để phân loại triệu chứng → nhảy vào file tầng tương ứng.

**Nếu học có hệ thống:** đọc tuần tự 00 → 13.

**Nếu chuẩn bị phỏng vấn Senior/Staff:** 01 → 07 → 08 → 09 → 12.

---

## Phạm vi

- Kafka 3.x (bao gồm cả KRaft), Spring Boot 3.x / Spring Kafka 3.x
- Ví dụ bằng Java
- Không bàn Kafka Streams (sẽ có series riêng), không bàn cách cài đặt cluster

## Mức độ chắc chắn

Các con số mặc định (`max.poll.interval.ms = 300000`, `session.timeout.ms = 45000`, ...) đúng với Kafka client 3.x. **Luôn kiểm tra lại với version thực tế của bạn** — Kafka đã đổi một vài giá trị mặc định quan trọng qua các bản (ví dụ `session.timeout.ms` từ 10s lên 45s ở 3.0, `offsets.retention.minutes` từ 24h lên 7 ngày ở 2.1).
