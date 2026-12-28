# 13 — Roadmap: học gì tiếp theo

Sắp xếp theo **mức độ tạo khác biệt** giữa Middle → Senior → Staff/Architect, không phải theo độ khó.

---

## Nguyên tắc chọn chủ đề

Không phải kiến thức nào cũng đáng đầu tư như nhau. Ba tiêu chí tôi dùng:

1. **Tần suất gặp trong production** — chủ đề gặp hàng tuần đáng học kỹ hơn chủ đề gặp hàng năm.
2. **Chi phí khi làm sai** — sai idempotency mất tiền thật; sai tuning batch size chỉ chậm.
3. **Khó tự học từ tài liệu** — internals và trade-off khó hơn nhiều so với API, và chính chúng phân biệt cấp bậc.

Theo ba tiêu chí này, **thứ tự dưới đây không phải ngẫu nhiên**.

---

## Tier 1 — Bắt buộc cho Senior

### 1. Delivery semantics và idempotency ở tầng nghiệp vụ
📄 Đã có: [07](./07-delivery-semantics-va-idempotency.md)

Đây là nền tảng của mọi thứ còn lại. Không có nó, mọi cơ chế retry/DLQ/replay đều biến thành nguồn tạo bug dữ liệu.

Đào sâu thêm: idempotency cho side effect không rollback được, reconciliation pattern, saga compensation.

### 2. Transactional Outbox / CDC với Debezium
📄 Đã có: [08](./08-transactional-outbox-va-cdc.md)

Giải quyết dual-write — thứ mà **rất nhiều hệ thống production đang sai âm thầm**. Đây là câu hỏi hầu như luôn xuất hiện ở vòng system design cấp Staff.

Đào sâu thêm: Debezium snapshot mode, replication slot management, schema change handling, Debezium + Kafka Connect ở quy mô lớn.

### 3. Schema evolution với Schema Registry

Nguồn gốc thường gặp của poison pill. Cần hiểu:

- BACKWARD / FORWARD / FULL compatibility — và vì sao BACKWARD là mặc định đúng cho hầu hết trường hợp
- Avro vs Protobuf vs JSON Schema: trade-off về kích thước, tốc độ, tooling
- Vì sao thêm field có default là an toàn, xoá field required là không
- Schema Registry là SPOF — chiến lược cache và fallback

### 4. Rebalance protocol chi tiết
📄 Đã có: [09](./09-rebalance-protocol.md)

Gồm cả protocol mới KIP-848. Đào sâu thêm: chạy thử chuyển đổi trên staging, đo thời gian hội tụ với đúng số member của bạn.

### 5. Share group
📄 Đã có: [14](./14-share-groups.md)

Hàng đợi công việc ngay trên Kafka, dùng được trong production từ 4.2. Cần biết để không dựng thêm hệ thống khi không cần, và để không dùng nhầm cho luồng cần thứ tự.

---

## Tier 2 — Phân biệt Senior với Staff

### 6. Kafka internals: storage layer

- **Segment, index, timeindex**: vì sao Kafka đọc nhanh — sparse index + binary search
- **Zero-copy** (`sendfile`): vì sao consumer đọc từ page cache gần như miễn phí, và vì sao SSL/TLS **phá vỡ** zero-copy (đây là trade-off ít người biết)
- **Page cache**: vì sao broker chỉ cần heap vừa phải và để phần RAM còn lại cho OS
- **Log compaction internals**: cleaner thread, dirty ratio, tombstone retention

Giá trị: hiểu vì sao Kafka nhanh giúp bạn biết khi nào nó **sẽ không nhanh** (nhiều consumer group đọc dữ liệu cũ ⇒ page cache miss ⇒ disk I/O). [Case Allegro](./02-producer-side.md#8-case-production) cho thấy cả đường **ghi** cũng phụ thuộc filesystem.

Thêm vào danh sách: **tiered storage** (KIP-405), đẩy segment cũ sang object storage.

### 7. Controller và KRaft

- Vì sao Kafka bỏ ZooKeeper. Từ 4.0 chỉ còn KRaft, nên cụm 3.x dùng ZooKeeper phải chuyển sang KRaft **trước** khi lên 4.x
- Metadata propagation, leader election
- Vì sao số partition ảnh hưởng thời gian recovery khi broker chết

### 8. Backpressure và flow control

Khi Kafka nối với hệ thống chậm. Bao gồm:

- `container.pause()` / `resume()` — đã đề cập ở [06](./06-chien-luoc-error-handling.md)
- Reactive Kafka (Project Reactor) — backpressure tự nhiên nhưng phức tạp hơn
- Rate limiting ở consumer
- Vì sao "buffer vô hạn" là ảo tưởng

### 9. Multi-datacenter và disaster recovery

- MirrorMaker 2: active-passive vs active-active
- Offset translation giữa cluster — vấn đề khó nhất
- Vì sao failover Kafka không bao giờ "sạch"
- RPO/RTO thực tế

---

## Tier 3 — Kiến trúc

### 10. Event-driven architecture patterns

- Event notification vs event-carried state transfer vs event sourcing — ba thứ hay bị gọi chung là "event-driven" nhưng có hệ quả kiến trúc hoàn toàn khác
- Saga pattern: choreography vs orchestration
- CQRS và read model rebuild
- Khi nào **không** nên dùng event-driven (câu hỏi quan trọng hơn người ta tưởng)

### 11. Kafka Streams / Flink

- Stateful processing, RocksDB state store
- Windowing, watermark, late arrival
- EOS trong stream processing (`exactly_once_v2`)
- Khi nào Kafka Streams đủ, khi nào cần Flink

### 12. Data contract và governance

- Ai sở hữu topic? Ai được phép đổi schema?
- Topic naming convention ở quy mô hàng trăm topic
- Quản lý DLQ tập trung
- Chi phí: retention, replication, cross-AZ traffic — thường bị bỏ qua tới khi nhận hoá đơn cloud

---

## Lộ trình theo thời gian

| Giai đoạn | Chủ đề | Kết quả đạt được |
|---|---|---|
| Tháng 1–2 | Tier 1 (1–5) | Tự phân loại và xử lý được các sự cố thường gặp, thiết kế được luồng event đúng |
| Tháng 3–4 | Tier 2 (6–8) | Hiểu vì sao chứ không chỉ biết cách; tuning có cơ sở |
| Tháng 5–6 | Tier 2 (9) + Tier 3 (10) | Thiết kế được hệ thống multi-service |
| Sau đó | Tier 3 (11–12) | Ra quyết định kiến trúc, định hình chuẩn cho tổ chức |

---

## Những thứ tôi khuyên **không** nên đầu tư nhiều thời gian

Học lan man là kẻ thù. Ba nhóm sau có ROI thấp:

1. **Thuộc lòng danh sách config.** Có hàng trăm config Kafka. Chỉ cần nắm ~20 cái quan trọng ([11](./11-config-reference-production.md)) và biết tra tài liệu cho phần còn lại.
2. **Tự vận hành Kafka cluster** — trừ khi đó là công việc của bạn. Với hầu hết team, managed service (MSK, Confluent Cloud) là lựa chọn đúng, và thời gian nên dành cho tầng application.
3. **So sánh Kafka vs Pulsar vs RabbitMQ ở mức bề mặt.** Chỉ hữu ích khi bạn thực sự phải chọn. Hiểu sâu **một** hệ thống có giá trị hơn nhiều so với biết nông **ba** hệ thống.

---

## Cách học hiệu quả nhất

Theo kinh nghiệm, thứ tự hiệu quả:

1. **Dựng môi trường local và cố ý gây lỗi.** [Bài lab](./15-lab.md) có sẵn cụm 3 broker và bốn kịch bản: rebalance loop, poison pill, mất broker, share group. Làm xong thì tự thêm:
    - Kill process giữa batch rồi đếm số record bị xử lý lại
    - Kill leader trong lúc produce với `acks=1` rồi so số lượng hai đầu

    Không có cách nào thay thế được việc tự tay tạo ra failure và quan sát nó.

2. **Đọc code Spring Kafka** — đặc biệt `KafkaMessageListenerContainer`, `DefaultErrorHandler`. Ngắn hơn bạn tưởng và giải thích được rất nhiều hành vi khó hiểu.

3. **Đọc KIP** (Kafka Improvement Proposals) cho tính năng bạn dùng. KIP-98 (transactions), KIP-345 (static membership), KIP-848 (rebalance protocol mới), KIP-890 (transaction chặt hơn), KIP-932 (share group). KIP viết rất rõ về **động cơ** và **trade-off** — đây chính là thứ tài liệu chính thức thường thiếu.

4. **Viết postmortem cho mọi incident**, kể cả nhỏ. Đây là cách chuyển kinh nghiệm thành kiến thức có cấu trúc.

---

## Đề xuất chủ đề tiếp theo cho series

Nếu tiếp tục, tôi sẽ viết theo thứ tự:

1. **Transactional Outbox chuyên sâu** — implementation đầy đủ, Debezium production setup, replication slot operations
2. **Schema evolution** — Avro/Protobuf, compatibility mode, migration không downtime
3. **Kafka storage internals** — segment, zero-copy, page cache và ảnh hưởng tới capacity planning
4. **Saga pattern trong Spring Boot** — orchestration với state machine, compensation, timeout handling
