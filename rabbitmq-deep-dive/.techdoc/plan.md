---
title: RabbitMQ chuyên sâu: cơ chế và use case
slug: rabbitmq-deep-dive
output_language: Vietnamese (thuật ngữ kỹ thuật giữ nguyên tiếng Anh)
phase: done
status: approved
created: 2026-10-07
---

# Plan — RabbitMQ chuyên sâu: cơ chế và use case

output_language: vi   # mọi file dưới docs/ viết tiếng Việt, giữ thuật ngữ tiếng Anh (exchange, binding, prefetch, backpressure, throughput…)

## 1. Ràng buộc (user chạy lại `/doc-plan` không sửa gì → chấp nhận toàn bộ default)

| Ràng buộc | Giá trị |
|---|---|
| Người đọc | Backend engineer 2–5 năm, đã publish/consume message (Spring AMQP, Kafka client hoặc tương tự), hiểu transaction DB, HTTP, retry cơ bản |
| Được bỏ qua | "Message queue là gì", "async là gì", lợi ích chung chung của decoupling |
| Không được bỏ qua | Mô hình exchange/binding/routing, delivery guarantee theo từng chặng, ack/confirm, vì sao duplicate là bình thường, quorum queue/Raft ở mức cơ chế |
| Mục đích | (a) Ra quyết định chọn công nghệ + thiết kế, vận hành RabbitMQ production; (b) ôn phỏng vấn Senior/Architect |
| Độ sâu | Xuống internals ở mức cơ chế: Raft trong quorum queue, segment của stream, credit flow / memory & disk alarm, Erlang process model ở mức khái niệm. **Không** đọc source Erlang/OTP |
| Kích thước | 15 chương + tổng quan + 3 phụ lục, 2000–2600 từ/chương (~34.000 từ, đọc ~3 giờ) |
| Phiên bản | RabbitMQ **4.x** — bản GA hiện hành chốt ở phase 2. Giao thức chính AMQP 0-9-1; AMQP 1.0 có mặt; MQTT/STOMP ở chương 13 |
| Stack ví dụ | Java 21 + Spring Boot / Spring AMQP (phiên bản chốt ở phase 2), CLI `rabbitmqctl`, `rabbitmq-diagnostics`, `rabbitmq-queues`; triển khai self-hosted VM + Kubernetes (Cluster Operator); managed (Amazon MQ, CloudAMQP) nhắc ngắn |
| Tập so sánh | Kafka, Apache Pulsar, NATS JetStream, Redis Streams (+ job queue trên Redis ở chương 10), AWS SQS/SNS |
| Phần use case | Khối riêng chương 10–15 (6/15 chương ≈ 40%), không rải mỏng |
| output_language | Tiếng Việt, giữ thuật ngữ tiếng Anh |

## 2. Giả định Claude tự đặt (user chưa nói, cần biết)

1. **"Xử lý rất tốt so với công nghệ khác" không được biến thành giọng marketing.** Mỗi chương use case (10–14) phải nêu cả điều kiện RabbitMQ *thua*, và chương 15 là đối trọng có chủ đích: khi nào không dùng RabbitMQ.
2. **ActiveMQ Artemis / JMS broker không nằm trong tập so sánh** — chỉ nhắc 1 dòng ở chương 1 như "cùng họ smart broker". Lý do: user hỏi về lựa chọn thay thế điển hình trong hệ thống mới; thêm Artemis làm mọi bảng so sánh rộng thêm một cột mà ít người đọc cần.
3. **Không tự chạy benchmark.** Mọi con số hiệu năng phải có nguồn; số liệu do vendor công bố ghi rõ "claim của vendor".
4. **Phiên bản được pin ở phase 2**: RabbitMQ 4.x GA hiện hành, Spring Boot/Spring AMQP tương ứng. Bất kỳ tính năng nào không xác minh được phiên bản → không nêu số phiên bản.
5. **Luận điểm của từng chương là opinion có chủ đích.** Chương phải lập luận bảo vệ nó; phase 5 được phép đề xuất sửa luận điểm nếu research phản bác. Hai luận điểm rủi ro nhất: chương 10 (phụ thuộc trạng thái Kafka Share Groups — KIP-932) và chương 14 (phạm vi thực tế của RabbitMQ Streams).
6. **Ví dụ code chỉ dùng Java/Spring + CLI.** Client ngôn ngữ khác chỉ nhắc tên khi liên quan (ví dụ Celery ở chương 10).
7. **Phụ lục C — bảng tra nhanh**: queue arguments, policy keys, config keys, giá trị mặc định — mỗi dòng trỏ về chương sở hữu. Dữ liệu lấy từ claim ledger, không phát sinh claim mới.
8. Scaffold tạo bằng `.claude/scripts/init_doc_project.py`; phase 6 dùng `.claude/scripts/check_consistency.py`.

## 3. Chiến lược phân rã

**Lai: layered (01–03) + decision-oriented cơ chế (04–09) + decision-oriented use case (10–14) + tổng hợp (15).**

Lý do:
- Mọi so sánh với Kafka/Pulsar/NATS ở phần use case đều quy về **mô hình dữ liệu (queue vs log)** và **nơi định tuyến (broker vs consumer)**. Nếu người đọc chưa có hai trục đó (chương 1) và mô hình AMQP (chương 2–3), phần so sánh thành liệt kê tính năng. Vì vậy 01–03 đọc tuần tự.
- Mục đích "thiết kế & vận hành production" + "phỏng vấn Senior" → 04–09 theo **câu hỏi thiết kế** (mất message ở đâu? consumer chậm thì sao? message lỗi đi đâu? broker đầy thì sao? node chết thì sao? đo gì?), đọc độc lập được sau Phần I.
- Mục đích "chọn công nghệ" → 10–14 mỗi chương **một cụm use case**, có bảng so sánh với tập đối thủ trên đúng trục của use case đó; chương 15 tổng hợp ma trận quyết định và anti-use-case.

**Quy tắc phân xử ranh giới (dùng ở phase 3/6):**
- **Cơ chế** có "nhà" duy nhất ở Phần I/II. Chương use case (10–15) chỉ được nhắc lại cơ chế tối đa 1–2 câu + link, không giải thích lại.
- **Đặc điểm của đối thủ**: baseline 2–4 câu mỗi công nghệ ở chương 1; chi tiết *theo trục của use case* ở chương 10–14; chương 15 chỉ tổng hợp kết luận + link.

## 4. Non-goals toàn bộ

- Hướng dẫn cài đặt từng bước.
- Source code Erlang/OTP, internals của Ra/Osiris ở mức code.
- Tính năng thương mại Tanzu RabbitMQ (Warm Standby Replication…) — chỉ nhắc tên khi cần.
- Benchmark tự chạy.
- Internals của Kafka/Pulsar/NATS/Redis — chỉ đủ để so sánh.
- API reference đầy đủ của Spring AMQP; client ngôn ngữ khác Java.
- Classic mirrored queue — chỉ như lịch sử.
- Schema registry, định dạng serialization (Avro/Protobuf), event schema versioning.
- Stream processing framework (Kafka Streams, Flink).
- Workflow engine (Temporal, Airflow) — chỉ nhắc ranh giới ở chương 10.

## 5. Scope contract từng chương

### Chương 0 — Tổng quan
- **Luận điểm**: — (chương điều hướng)
- **Câu hỏi trung tâm**: Bộ tài liệu này dành cho ai, đọc theo đường nào, và không đề cập gì?
- **Scope**: người đọc; bản đồ khái niệm (mô hình broker → routing → queue type → bảo đảm/vận hành → use case); đường đọc (học tuần tự / đang chọn công nghệ / đang có sự cố / ôn phỏng vấn); phạm vi & non-goals; quy ước
- **Non-goals**: mọi nội dung kỹ thuật — chỉ điều hướng
- **Câu hỏi cần research**: —
- **Phụ thuộc**: tất cả (viết ở phase 7)
- **Độ dài ước lượng**: ~900 từ

---

## Phần I — Nền tảng (đọc tuần tự)

### Chương 1 — RabbitMQ là loại broker gì: queue vs log, smart broker, và bản đồ đối thủ
- **File**: `01-broker-model.md`
- **Luận điểm**: Khác biệt cốt lõi giữa RabbitMQ và Kafka là mô hình dữ liệu: queue thì xóa message khi tiêu thụ, log thì giữ lại. Gần như mọi điểm mạnh và yếu của RabbitMQ đều suy ra được từ đó, và mô hình dữ liệu quyết định nhiều hơn hiệu năng.
- **Câu hỏi trung tâm**: RabbitMQ thuộc mô hình messaging nào, và chỉ riêng mô hình đó (trước khi bàn tới cấu hình) đã cho và lấy đi những khả năng gì?
- **Scope**: bài toán gốc (decoupling thời gian/không gian, load leveling); queue (consume là xoá, trạng thái per-message: ready/unacked) vs log (offset, consume không phá huỷ); push vs pull; định tuyến ở broker vs ở consumer; kiến trúc tổng thể: node, virtual host, connection, channel, exchange → queue (giới thiệu tên); Erlang/OTP và mô hình process ở mức khái niệm, hệ quả: một queue là một đơn vị xử lý tuần tự; lịch sử & licence (ngắn); phân loại Kafka, Pulsar, NATS JetStream, Redis Streams, SQS/SNS theo 3 trục (mô hình dữ liệu, nơi định tuyến, push/pull), 2–4 câu mỗi công nghệ; Artemis 1 dòng
- **Non-goals**: semantics exchange/binding (ch2); internals từng loại queue (ch3); so sánh theo use case (ch10–14); ma trận quyết định (ch15)
- **Câu hỏi cần research**:
  - [verified] năm phát hành đầu tiên và chuỗi sở hữu (Rabbit Technologies → SpringSource/VMware → Pivotal → VMware → Broadcom)
  - [verified] licence hiện hành (MPL 2.0?)
  - [verified] bản GA mới nhất dòng 4.x tại 2026-10 và chính sách community support
  - [verified] wording chính xác trong docs về "mỗi queue là một Erlang process" (classic) và "mỗi quorum queue là một Ra cluster"
  - [unverified] nguồn gốc cụm "smart broker / dumb consumer" — tránh gán sai tác giả
  - [verified] AMQP 1.0 chuẩn hoá OASIS / ISO/IEC 19464 — năm
  - [verified] mô hình consume của Pulsar (subscription types), NATS JetStream (push/pull consumer), Redis Streams (consumer group + PEL), SQS (pull + visibility timeout) — để phân loại đúng
- **Phụ thuộc**: —
- **Độ dài ước lượng**: ~2200 từ

### Chương 2 — Mô hình định tuyến AMQP 0-9-1: exchange, binding, queue
- **File**: `02-amqp-routing-model.md`
- **Luận điểm**: Topology (exchange + binding) mới là hợp đồng thật giữa producer và consumer. Producer chỉ cam kết với exchange và routing key, không cam kết với queue, nên thêm consumer mới mà không phải sửa producer.
- **Câu hỏi trung tâm**: Message đi từ publisher tới queue nào, theo luật gì, và thiết kế topology ra sao để producer không cần biết consumer?
- **Scope**: connection vs channel (multiplexing, channel-per-thread, lỗi channel-level vs connection-level); exchange types: default, direct, fanout, topic, headers (+ local random nếu có ở 4.x); wildcard `*`/`#`; binding, exchange-to-exchange binding; alternate exchange; message không định tuyến được: `mandatory` + `basic.return`; message properties (delivery_mode, content_type, headers, correlation_id, reply_to, expiration, message_id, timestamp) — chỉ định nghĩa, ý nghĩa sâu ở chương dùng; declare là idempotent; ai sở hữu topology (app tự khai báo vs ops/Topology Operator); AMQP 1.0 ở 4.x: address v2 ánh xạ vào exchange/queue (mức khái niệm)
- **Non-goals**: consistent hash exchange (ch14); delayed message exchange (ch6); DLX (ch6); loại queue (ch3); thiết kế topology cho từng use case (ch10–13); frame/wire protocol
- **Câu hỏi cần research**:
  - [verified] giới hạn độ dài routing key (255 byte?)
  - [verified] giá trị `x-match` của headers exchange (`all`, `any`, `all-with-x`, `any-with-x`?)
  - [verified] cờ `immediate` bị bỏ từ phiên bản nào
  - [verified] tên argument `alternate-exchange` và cách đặt qua policy
  - [verified] exchange type `x-local-random` — có trong 4.x? từ phiên bản nào?
  - [verified] mặc định `channel_max`, `frame_max` ở 4.x
  - [verified] định dạng address v2 của AMQP 1.0 (`/exchanges/{name}/{key}`, `/queues/{name}`?)
  - [verified] `RabbitAdmin`, `Declarables` còn đúng tên/hành vi trong Spring AMQP phiên bản hiện hành
- **Phụ thuộc**: ch1
- **Độ dài ước lượng**: ~2000 từ

### Chương 3 — Ba loại queue: classic, quorum, stream
- **File**: `03-queue-types.md`
- **Luận điểm**: Ở 4.x, mặc định đúng cho mọi dữ liệu không được mất là quorum queue. Classic queue chỉ còn hợp với dữ liệu tạm thời, chấp nhận mất. Stream là một mô hình tiêu thụ khác chứ không phải "queue nhanh hơn".
- **Câu hỏi trung tâm**: Với một workload cụ thể, chọn classic, quorum hay stream, và mỗi loại lưu trữ, nhân bản, giao message ra sao?
- **Scope**: thuộc tính chung (durable, exclusive, auto-delete; queue arguments vs policies vs operator policies và thứ tự ưu tiên); classic queue v2 (message store, queue index, hành vi bộ nhớ, không nhân bản); classic mirrored queue: lịch sử và vì sao bị bỏ; quorum queue: Raft (thư viện Ra), leader/follower, quorum commit, WAL & segment file, replication factor, delivery-limit & poison message, tính năng không hỗ trợ; stream: append-only log, segment, offset, retention theo kích thước/thời gian, consume không phá huỷ, stream protocol vs consume qua AMQP; bảng chọn loại queue
- **Non-goals**: vận hành quorum queue trong cluster — thêm/bớt replica, partition (ch8); DLX semantics (ch6); super stream & stream vs Kafka (ch14); prefetch & ack (ch4, ch5)
- **Câu hỏi cần research**:
  - [verified] classic queue v1 bị bỏ ở phiên bản nào; CQv2 mặc định từ đâu
  - [verified] `x-queue-mode=lazy` bị bỏ qua từ phiên bản nào (3.12?)
  - [verified] classic mirrored queue bị loại bỏ ở 4.0 — xác nhận
  - [verified] kích thước nhóm mặc định của quorum queue (`x-quorum-initial-group-size`) ở 4.x
  - [verified] default `delivery-limit` của quorum queue ở 4.x (20?)
  - [verified] quorum queue hỗ trợ priority — bao nhiêu mức, từ phiên bản nào
  - [verified] danh sách tính năng quorum queue không hỗ trợ ở 4.x (exclusive, non-durable, global QoS…)
  - [unverified] quorum queue còn giữ toàn bộ message trong RAM không; `x-max-in-memory-length` deprecated từ khi nào
  - [verified] stream ra mắt phiên bản nào; args `x-max-age`, `x-max-length-bytes`, `x-stream-max-segment-size-bytes` và default; cổng stream protocol (5552?)
  - [verified] thứ tự ưu tiên policy vs argument vs operator policy
- **Phụ thuộc**: ch1, ch2
- **Độ dài ước lượng**: ~2600 từ

---

## Phần II — Độ tin cậy & vận hành (đọc độc lập sau Phần I)

### Chương 4 — Không mất message: publisher confirm, consumer ack, persistence, idempotency
- **File**: `04-delivery-guarantees.md`
- **Luận điểm**: RabbitMQ chỉ cho at-least-once khi có đủ cả bốn điều kiện: durable queue, persistent message (với classic queue), publisher confirm, và manual ack sau khi xử lý xong. Thiếu một điều kiện là mất bảo đảm. "Exactly-once" chỉ đạt được bằng idempotency ở consumer, không đạt được bằng cấu hình broker.
- **Câu hỏi trung tâm**: Ở mỗi chặng (producer → broker, lưu trữ tại broker, broker → consumer), message có thể mất hoặc nhân đôi ở đâu, và chặn bằng cơ chế nào?
- **Scope**: phân tích lỗi theo chặng; publisher confirms (async, batch, correlated) vs AMQP transaction (`tx`) và vì sao tránh `tx`; thời điểm broker ack/nack theo loại queue; persistence (delivery_mode) + durable; consumer ack: auto vs manual, ack/nack/reject, requeue, multiple; redelivered flag & delivery count; các nguồn sinh duplicate; idempotent consumer (dedup table, natural key, upsert); dual-write DB + broker và transactional outbox (mức cơ chế); cấu hình Spring AMQP tương ứng
- **Non-goals**: prefetch & throughput consumer (ch5); xử lý message lỗi & retry (ch6); replication/HA (ch3, ch8); CDC/Debezium chi tiết (ngoài bộ)
- **Câu hỏi cần research**:
  - [verified] thời điểm broker gửi confirm cho message persistent vào classic vs quorum queue (sau fsync? sau quorum commit?)
  - [verified] các trường hợp broker gửi `basic.nack`
  - [verified] mức giảm throughput khi dùng `tx` theo docs ("~250 lần"?)
  - [verified] hành vi transient message trong quorum queue
  - [verified] key Spring Boot: `spring.rabbitmq.publisher-confirm-type`, `spring.rabbitmq.publisher-returns`, `spring.rabbitmq.template.mandatory`, `spring.rabbitmq.listener.simple.acknowledge-mode` — xác minh với Spring Boot hiện hành
  - [verified] `AcknowledgeMode.AUTO` của Spring (ack sau khi listener trả về — khác auto-ack của AMQP)
  - [unverified] header `x-delivery-count` của quorum queue: từ phiên bản nào, có trên lần giao đầu không
  - [verified] nguồn tham chiếu transactional outbox (microservices.io)
- **Phụ thuộc**: ch2, ch3
- **Độ dài ước lượng**: ~2400 từ

### Chương 5 — Tiêu thụ: prefetch, concurrency, thứ tự, consumer timeout
- **File**: `05-consumer-flow.md`
- **Luận điểm**: Prefetch là núm vặn quan trọng nhất của hiệu năng consumer, và cả hai thái cực đều sai. Đặt quá cao thì phân phối lệch giữa các consumer và dồn message unacked; quá thấp thì consumer ngồi chờ mạng. Giá trị đúng tính từ thời gian xử lý và RTT chứ không phải đoán.
- **Câu hỏi trung tâm**: Làm sao để consumer nhận đủ nhanh, chia việc công bằng, giữ thứ tự khi cần, mà không làm quá tải chính nó hoặc broker?
- **Scope**: push (`basic.consume`) vs pull (`basic.get`) và vì sao get kém; prefetch (`basic.qos`) per-consumer vs global, công thức ước lượng; competing consumers & round-robin dispatch; concurrency trong Spring listener container; bảo đảm thứ tự: FIFO trong một queue, bị phá bởi requeue và nhiều consumer; single active consumer; consumer priority; consumer timeout (delivery acknowledgement timeout) và tác động lên task dài; consumer cancel notification
- **Non-goals**: ordering theo key với nhiều consumer — consistent hash, super stream (ch14); retry/DLX (ch6); backpressure phía publisher (ch7); message priority / priority queue (ch10)
- **Câu hỏi cần research**:
  - [verified] semantics cờ `global` của `basic.qos` trong RabbitMQ (khác spec AMQP); quorum queue có hỗ trợ global QoS không
  - [verified] prefetch mặc định của Spring AMQP listener container (250?)
  - [verified] `consumer_timeout` mặc định (30 phút?) và cách đặt per-queue (`x-consumer-timeout`?) ở 4.x
  - [verified] argument `x-single-active-consumer`, `x-priority` (consumer priority) — tên chính xác, hỗ trợ trên quorum queue
  - [unverified] quorum queue ở 4.x requeue message về đầu hay cuối queue
  - [verified] khuyến nghị giá trị prefetch trong docs chính thức
- **Phụ thuộc**: ch3, ch4
- **Độ dài ước lượng**: ~2200 từ

### Chương 6 — Khi message không xử lý được: reject, TTL, length limit, dead-lettering, retry
- **File**: `06-failure-handling-dlx.md`
- **Luận điểm**: RabbitMQ không có retry miễn phí. Requeue ngay là vòng lặp nóng; retry có backoff phải dựng thành topology riêng (TTL + DLX hoặc delayed exchange). Vì vậy topology retry là quyết định thiết kế, không phải một dòng cấu hình.
- **Câu hỏi trung tâm**: Khi message bị từ chối, hết hạn hoặc tràn queue, nó đi đâu? Dựng retry có backoff thế nào để không thành vòng lặp vô hạn và không chặn message khác?
- **Scope**: các lý do dead-letter (rejected, expired, maxlen, delivery_limit); DLX & dead-letter routing key; header `x-death`; TTL per-queue/per-message và hành vi "chỉ hết hạn khi ở đầu queue"; length limit (`x-max-length`, `x-max-length-bytes`) & ngữ nghĩa overflow (drop-head, reject-publish, reject-publish-dlx); at-least-once dead-lettering của quorum queue; poison message & delivery-limit; các topology retry: requeue ngay / retry queue cố định / bậc thang backoff / delayed message exchange plugin / parking-lot queue; retry ở client (Spring) vs ở broker; queue TTL (`x-expires`)
- **Non-goals**: dùng length limit như công cụ backpressure (ch7); scheduled job nghiệp vụ (ch10); so sánh retry với Kafka/SQS (ch10, ch15); cơ chế ack (ch4)
- **Câu hỏi cần research**:
  - [verified] tên chính xác các argument: `x-dead-letter-exchange`, `x-dead-letter-routing-key`, `x-message-ttl`, `x-expires`, `x-max-length`, `x-max-length-bytes`, `x-overflow`, `x-dead-letter-strategy`, `x-delivery-limit`
  - [verified] cấu trúc header `x-death` và thay đổi ở 3.13/4.x
  - [verified] điều kiện bật at-least-once dead-lettering (bắt buộc `overflow=reject-publish`?)
  - [verified] tình trạng plugin `rabbitmq_delayed_message_exchange` với 4.x/Khepri: còn hỗ trợ? giới hạn lưu trữ, không nhân bản?
  - [unverified] per-message TTL trong quorum queue hỗ trợ từ phiên bản nào
  - [verified] cơ chế retry trong Spring AMQP hiện hành (`RetryInterceptorBuilder`, `RepublishMessageRecoverer`) — còn dựa trên Spring Retry hay chuyển sang core retry của Spring Framework 7?
- **Phụ thuộc**: ch3, ch4, ch5
- **Độ dài ước lượng**: ~2400 từ

### Chương 7 — Flow control & giới hạn tài nguyên
- **File**: `07-flow-control-resources.md`
- **Luận điểm**: RabbitMQ không phải nơi giữ backlog dài hạn. Backlog càng lớn thì mỗi message càng tốn (bộ nhớ, đĩa, thời gian khôi phục), cho tới khi broker chặn publisher. Backpressure phải được thiết kế từ đầu thay vì để broker tự chặn.
- **Câu hỏi trung tâm**: Khi producer nhanh hơn consumer, RabbitMQ phản ứng ở những tầng nào (credit flow, alarm, block publisher), và thiết kế gì để hệ thống chậm lại có kiểm soát thay vì sập?
- **Scope**: credit-based flow control nội bộ (chuỗi process, trạng thái `flow` của connection); memory high watermark & memory alarm; disk free limit & disk alarm; alarm áp dụng toàn cluster → chặn mọi publisher; `connection.blocked`/`unblocked`; chi phí tài nguyên của connection/channel/queue và connection churn; message lớn (`max_message_size`) & claim-check pattern; length limit + reject-publish như backpressure chủ động; publisher nên làm gì khi bị chặn
- **Non-goals**: ngữ nghĩa overflow/DLX (ch6); prefetch (ch5); metric & alert (ch9); sizing cluster (ch9)
- **Câu hỏi cần research**:
  - [verified] mặc định `vm_memory_high_watermark` (0.6?) và dạng absolute
  - [verified] mặc định `disk_free_limit` (50MB?) và khuyến nghị production
  - [unverified] mô tả chính xác credit flow từ docs/blog chính thức
  - [verified] mặc định `max_message_size` ở 4.x (16 MiB?)
  - [unverified] số đo bộ nhớ trên mỗi connection/queue (chỉ dùng nếu có nguồn)
  - [verified] key WAL của quorum queue (`raft.wal_max_size_bytes`) và default
  - [verified] Java client / Spring hỗ trợ `connection.blocked` thế nào (`BlockedListener`?)
- **Phụ thuộc**: ch3, ch5, ch6
- **Độ dài ước lượng**: ~2000 từ

### Chương 8 — Cluster, HA và đa trung tâm dữ liệu
- **File**: `08-clustering-ha.md`
- **Luận điểm**: Cluster RabbitMQ được thiết kế cho LAN. Muốn chịu lỗi giữa nhiều data center thì dùng federation hoặc shovel và chấp nhận nhân bản bất đồng bộ, đừng kéo dãn một cluster qua WAN.
- **Câu hỏi trung tâm**: Cần bao nhiêu node, chịu được loại lỗi nào, mất gì khi mạng chia cắt, và mở rộng ra nhiều DC thế nào?
- **Scope**: cluster formation & peer discovery; metadata store Mnesia → Khepri (Raft); số node lẻ & quorum; quorum queue khi node chết/partition; chiến lược partition handling (pause_minority, autoheal, ignore) và mức liên quan khi dùng Khepri; client reconnect & topology recovery; rolling upgrade, feature flags, blue-green; federation (exchange/queue) & shovel — ngữ nghĩa, at-least-once qua WAN; quorum queue membership (grow/shrink, reconciliation)
- **Non-goals**: Raft internals của quorum queue (ch3); monitoring & Kubernetes operator (ch9); kiến trúc edge-to-cloud cho IoT (ch13); Tanzu Warm Standby Replication (chỉ nhắc tên)
- **Câu hỏi cần research**:
  - [verified] trạng thái Khepri: experimental (3.13?) → supported (4.0?) → mặc định (4.2?) → Mnesia bị bỏ khi nào
  - [unverified] `cluster_partition_handling` còn áp dụng thế nào khi dùng Khepri
  - [verified] danh sách peer discovery backend hiện hành
  - [verified] khuyến nghị kích thước cluster (3/5/7) trong docs
  - [verified] đường nâng cấp 3.13 → 4.x (feature flags bắt buộc)
  - [verified] lệnh `rabbitmq-queues grow`/`shrink` và key continuous membership reconciliation (`quorum_queue.continuous_membership_reconciliation.*`?)
  - [verified] tình trạng federation & shovel ở 4.x (thay đổi liên quan AMQP 1.0?)
  - [verified] Java client: `automaticRecoveryEnabled`, `topologyRecoveryEnabled` — default và giới hạn
- **Phụ thuộc**: ch3, ch7
- **Độ dài ước lượng**: ~2300 từ

### Chương 9 — Vận hành production: quan sát, bảo mật, Kubernetes
- **File**: `09-operations.md`
- **Luận điểm**: Management UI không thay được hệ thống giám sát. Production cần Prometheus với một tập nhỏ metric có ngưỡng cảnh báo: ready, unacked, publish/ack rate, alarm, file descriptor, và quorum queue thiếu replica.
- **Câu hỏi trung tâm**: Cần đo gì để phát hiện sự cố trước người dùng, bảo vệ broker ra sao, và chạy RabbitMQ trên Kubernetes cần chú ý gì?
- **Scope**: Prometheus plugin (aggregated vs per-object metrics); metric & ngưỡng cảnh báo cốt lõi; health check (`rabbitmq-diagnostics`) — lệnh nào cho liveness/readiness; chi phí của management plugin; logging; bảo mật: TLS, user/vhost permission, `guest` chỉ loopback, OAuth 2.0, LDAP, x509; vhost & user limits; Kubernetes: Cluster Operator, Messaging Topology Operator, StatefulSet, PodDisruptionBudget, storage; capacity planning ở mức nguyên tắc; deprecated features khi nâng cấp; checklist go-live
- **Non-goals**: cơ chế alarm (ch7); cluster & partition (ch8); cài đặt từng bước; Grafana dashboard chi tiết (chỉ trỏ link); thiết kế multi-tenancy (ch11)
- **Câu hỏi cần research**:
  - [verified] cổng & endpoint Prometheus (15692? `/metrics`, `/metrics/per-object`, `/metrics/detailed`)
  - [verified] tên metric chính xác (`rabbitmq_queue_messages_ready`, `rabbitmq_queue_messages_unacked`…)
  - [verified] lệnh diagnostics khuyến nghị cho Kubernetes probe
  - [verified] trạng thái thu thập metrics của management plugin ở 4.x (deprecated?)
  - [verified] tên plugin OAuth 2.0 và hỗ trợ nhiều identity provider ở 4.x
  - [verified] key `loopback_users`
  - [verified] CRD của Cluster Operator & Messaging Topology Operator
  - [verified] khuyến nghị file descriptor limit
  - [verified] key giới hạn vhost (`max-connections`, `max-queues`) và user limits
- **Phụ thuộc**: ch7, ch8
- **Độ dài ước lượng**: ~2300 từ

---

## Phần III — Use case & so sánh (mỗi chương một cụm quyết định)

Mỗi chương 10–14 bắt buộc có: (1) đặc trưng workload, (2) thiết kế bằng RabbitMQ (link cơ chế ở Phần I/II), (3) bảng so sánh với các đối thủ liên quan **trên trục của use case đó**, (4) điều kiện RabbitMQ thua.

### Chương 10 — Use case: task queue & xử lý job nền
- **File**: `10-usecase-task-queue.md`
- **Luận điểm** *(sửa ở phase 3 theo R3)*: Từ khi Kafka 4.2 có share group, khác biệt giữa hai bên không còn nằm ở per-message ack. RabbitMQ vẫn là lựa chọn mặc định đúng cho task queue nhờ bộ công cụ quanh queue mà Kafka chưa có hoặc mới có ở mức sơ khai: priority, DLX và topology retry, consumer timeout, routing tới nhiều loại worker, cùng hệ sinh thái task queue đã trưởng thành. Kafka share group chỉ thắng khi job vốn đã nằm sẵn trên Kafka.
- **Câu hỏi trung tâm**: Với job có thời gian xử lý biến động (ms tới phút), cần ưu tiên, cần retry — vì sao RabbitMQ phù hợp hơn Kafka/Redis/SQS, và ranh giới ở đâu?
- **Scope**: đặc trưng workload task; thiết kế: quorum queue + prefetch thấp + manual ack + retry topology; priority queue (`x-max-priority`) và cái giá; job dài vs consumer timeout; scale consumer theo độ sâu queue (KEDA); scheduled/delayed job; so sánh: Kafka consumer group (head-of-line blocking, consumer ≤ partition, rebalance) và Kafka share group (KIP-932); job queue trên Redis (Sidekiq, BullMQ, Celery-on-Redis) — mức bảo đảm; SQS (visibility timeout, không phải vận hành); ranh giới với workflow engine; bảng so sánh
- **Non-goals**: cơ chế prefetch/ack (ch4, ch5 — chỉ link); topology retry chi tiết (ch6); workflow engine (Temporal, Airflow) — chỉ nhắc ranh giới
- **Câu hỏi cần research**:
  - [verified] KIP-932 Share Groups: early access (4.0?) → preview (4.1?) → GA ở phiên bản nào; giới hạn hiện tại
  - [verified] Celery: RabbitMQ còn là broker khuyến nghị/mặc định không
  - [verified] Sidekiq OSS mất job khi process chết? reliable fetch chỉ có ở bản Pro?
  - [verified] BullMQ: cơ chế stalled job
  - [verified] SQS: visibility timeout tối đa (12h?), retention tối đa (14 ngày?), kích thước message tối đa (256 KB hay 1 MiB sau 2025?), delay tối đa (15 phút?)
  - [verified] `x-max-priority` tối đa và khuyến nghị số mức
  - [verified] KEDA RabbitMQ scaler: metric hỗ trợ (`QueueLength`, `MessageRate`?)
- **Phụ thuộc**: ch4, ch5, ch6
- **Độ dài ước lượng**: ~2500 từ

### Chương 11 — Use case: định tuyến linh hoạt, fan-out có chọn lọc, multi-tenant
- **File**: `11-usecase-routing-fanout.md`
- **Luận điểm**: Khi nhiều consumer cần những tập con khác nhau của cùng một luồng sự kiện, RabbitMQ lọc ngay ở broker nên thêm một subscriber chỉ tốn một binding. Kafka để consumer tự lọc, kéo theo đọc thừa hoặc nhân topic. Đối thủ thật ở use case này là NATS và SNS filter policy, không phải Kafka.
- **Câu hỏi trung tâm**: Khi một sự kiện phải tới N nhóm consumer với điều kiện lọc khác nhau và thay đổi thường xuyên, công nghệ nào cho chi phí thay đổi thấp nhất?
- **Scope**: các mẫu topology: topic exchange với routing key phân cấp, headers exchange, exchange-to-exchange, alternate exchange để bắt message lạc; thiết kế routing key (schema, versioning); multi-tenant: vhost-per-tenant vs queue-per-tenant vs routing-key-per-tenant; chi phí fan-out (message được nhân bản bao nhiêu lần); so sánh: Kafka (lọc phía consumer, topic-per-type, giới hạn số topic), SNS + SQS filter policy, NATS subject wildcard, Pulsar; bảng so sánh
- **Non-goals**: định nghĩa exchange types (ch2 — chỉ link); cấu hình permission/vhost limit (ch9); replay sự kiện (ch14); event schema registry (ngoài bộ)
- **Câu hỏi cần research**:
  - [verified] khi fan-out tới nhiều queue, message body lưu một bản hay nhiều bản (classic vs quorum)
  - [unverified] hiệu năng topic exchange khi số binding lớn (cấu trúc trie? có nguồn đo không)
  - [verified] SNS filter policy: lọc theo attribute & payload; giới hạn số filter/subscription
  - [verified] NATS subject wildcard `*`/`>` và subject mapping
  - [verified] Kafka (KRaft): giới hạn thực tế số partition/topic — nguồn
  - [verified] Pulsar: subscription types, mô hình tenant/namespace
- **Phụ thuộc**: ch2, ch9
- **Độ dài ước lượng**: ~2200 từ

### Chương 12 — Use case: giao tiếp giữa service — command, request-reply, orchestration
- **File**: `12-usecase-service-messaging.md`
- **Luận điểm**: Command ("làm X", đúng một bên xử lý, cần kết quả) hợp với RabbitMQ; event ("X đã xảy ra", nhiều bên đọc, có thể cần đọc lại) hợp với log. Gom cả hai về một công nghệ vẫn được, miễn biết mình đang trả giá gì.
- **Câu hỏi trung tâm**: Trong kiến trúc microservice, message nào nên đi qua RabbitMQ, request-reply qua broker khi nào đáng hơn HTTP/gRPC, và xử lý timeout/correlation ra sao?
- **Scope**: command vs event vs query — tính chất; request-reply: reply queue riêng vs direct reply-to, correlation_id, timeout & reply đến muộn; RPC qua broker vs HTTP/gRPC (load leveling, không cần service discovery, độ trễ cộng thêm); orchestration Saga bằng command qua RabbitMQ (mức mẫu); kiến trúc lai RabbitMQ (command) + Kafka (event); so sánh Kafka request-reply, NATS request-reply; bảng so sánh
- **Non-goals**: transactional outbox (ch4 — chỉ link); lý thuyết Saga đầy đủ (ngoài bộ); routing topology (ch11); schema/serialization (ngoài bộ)
- **Câu hỏi cần research**:
  - [verified] direct reply-to (`amq.rabbitmq.reply-to`): ràng buộc (consume no-ack, cùng channel?), hỗ trợ qua AMQP 1.0 ở 4.x?
  - [verified] Spring AMQP: `RabbitTemplate.convertSendAndReceive`, `AsyncRabbitTemplate`, reply timeout mặc định (5 giây?)
  - [verified] Spring Kafka `ReplyingKafkaTemplate` — cơ chế
  - [verified] NATS request-reply: cơ chế inbox
  - [out-of-scope] độ trễ round-trip điển hình qua RabbitMQ (chỉ dùng nếu có nguồn)
- **Phụ thuộc**: ch2, ch4, ch5
- **Độ dài ước lượng**: ~2000 từ

### Chương 13 — Use case: IoT, thiết bị và đa giao thức (MQTT, STOMP, AMQP 1.0)
- **File**: `13-usecase-iot-multiprotocol.md`
- **Luận điểm**: Trong IoT, RabbitMQ khác biệt ở chỗ một broker vừa nhận MQTT từ thiết bị vừa phục vụ AMQP cho backend (MQTT topic được ánh xạ sang topic exchange), nên không phải dựng cầu nối giữa hai hệ thống. Lên tới hàng chục triệu kết nối thì broker MQTT chuyên dụng vẫn hơn.
- **Câu hỏi trung tâm**: Khi nguồn message là thiết bị hoặc trình duyệt dùng MQTT/STOMP/WebSocket, khi nào RabbitMQ là lựa chọn tốt, khi nào cần broker MQTT chuyên dụng hoặc Kafka phía sau?
- **Scope**: native MQTT (kiến trúc, bộ nhớ trên kết nối); tính năng MQTT 5 được hỗ trợ; QoS hỗ trợ; ánh xạ MQTT topic ↔ topic exchange; retained message, session, will; Web MQTT / Web STOMP cho browser; STOMP; AMQP 1.0 để tích hợp hệ khác; kiến trúc edge-to-cloud (broker tại edge + shovel/federation, link ch8); so sánh: EMQX/HiveMQ/Mosquitto, Kafka (thiết bị không kết nối trực tiếp), NATS (MQTT); bảng so sánh
- **Non-goals**: cơ chế federation/shovel (ch8); spec MQTT đầy đủ; bảo mật thiết bị/PKI chi tiết; lưu trữ time-series
- **Câu hỏi cần research**:
  - [verified] native MQTT ra mắt phiên bản nào (3.12?) và số đo bộ nhớ/kết nối trong blog "Serving Millions of Clients with Native MQTT"
  - [verified] MQTT 5 hỗ trợ từ phiên bản nào (3.13?); danh sách tính năng MQTT 5 hỗ trợ/không hỗ trợ
  - [verified] QoS 2 có được hỗ trợ không (bị hạ xuống QoS 1?)
  - [verified] retained message store có nhân bản trong cluster không
  - [verified] ánh xạ `/` ↔ `.`, exchange mặc định `amq.topic`
  - [verified] queue type dùng cho MQTT session (QoS 0 queue type riêng? QoS 1 → quorum/classic?)
  - [verified] tình trạng STOMP / Web STOMP / Web MQTT plugin ở 4.x
  - [verified] AMQP 1.0 native ở 4.0 và số đo throughput (blog chính thức)
  - [verified] EMQX/HiveMQ claim số kết nối (ghi rõ claim vendor); NATS hỗ trợ MQTT ở mức nào
- **Phụ thuộc**: ch2, ch8
- **Độ dài ước lượng**: ~2200 từ

### Chương 14 — Use case: thứ tự theo key, replay và RabbitMQ Streams — khi nào khỏi cần Kafka
- **File**: `14-usecase-ordering-streams.md`
- **Luận điểm**: Ở quy mô vừa, RabbitMQ Streams và super stream đủ cho nhu cầu replay và fan-out lớn mà không cần dựng thêm Kafka. Chúng không thay được Kafka khi cần log compaction, transaction hoặc hệ sinh thái Connect/Streams/Flink, và phần lớn đội chọn Kafka là vì hệ sinh thái chứ không vì throughput.
- **Câu hỏi trung tâm**: Khi cần giữ thứ tự theo key mà vẫn xử lý song song, cần replay lịch sử, hoặc fan-out cho rất nhiều consumer — RabbitMQ (consistent hash exchange, single active consumer, stream, super stream) có đủ không, và ranh giới chuyển sang Kafka ở đâu?
- **Scope**: bài toán ordering-per-key + parallelism; consistent hash exchange + single active consumer; stream: offset tracking, replay, filtering, nhiều consumer đọc độc lập; super stream (partition + SAC) so với Kafka partition + consumer group; throughput stream (chỉ số liệu có nguồn); những gì Kafka có mà RabbitMQ không: compaction, transactions/EOS, Connect/Streams ecosystem, tiered storage; bảng so sánh với Kafka & Pulsar
- **Non-goals**: stream storage internals (ch3 — chỉ link); cơ chế SAC cơ bản (ch5); stream processing framework (ngoài bộ); Kafka internals
- **Câu hỏi cần research**:
  - [verified] consistent hash exchange plugin: hash theo routing key / header / property; trọng số binding
  - [verified] super stream ra mắt phiên bản nào (3.11?); SAC cho super stream
  - [verified] stream filtering ra mắt phiên bản nào (3.13?) và semantics (bloom filter, false positive xử lý phía client)
  - [verified] số liệu throughput stream từ blog/docs chính thức
  - [verified] RabbitMQ stream có log compaction? tiered storage (chỉ bản thương mại?)
  - [verified] thư viện client stream chính thức (Java, Go, .NET, Rust, Python?)
  - [verified] Kafka tiered storage GA ở phiên bản nào; phạm vi EOS/transactions
  - [verified] Pulsar: storage tách compute (BookKeeper), tiered storage built-in
- **Phụ thuộc**: ch3, ch5
- **Độ dài ước lượng**: ~2400 từ

### Chương 15 — Khi nào KHÔNG dùng RabbitMQ: anti-use-case, ma trận quyết định, kiến trúc lai
- **File**: `15-decision-matrix.md`
- **Luận điểm** *(opinion, chương phải lập luận bảo vệ)*: "RabbitMQ hay Kafka" thường là câu hỏi sai. Câu hỏi đúng là cần queue hay log, rồi mới đến ràng buộc vận hành của tổ chức. Với đa số hệ thống backend, câu trả lời là cả hai, mỗi cái một vai trò.
- **Câu hỏi trung tâm**: Với một tập yêu cầu cụ thể, chọn RabbitMQ, Kafka, Pulsar, NATS, Redis Streams hay SQS/SNS — và khi nào kết hợp?
- **Scope**: anti-use-case kèm lý do cơ chế (event store/nguồn sự thật dài hạn, stream processing, backlog khổng lồ làm buffer, fan-in throughput rất cao cho analytics, active-active đa vùng, đội không muốn vận hành broker); ma trận quyết định tổng hợp từ ch10–14 (chỉ kết luận + link); chi phí vận hành & lựa chọn managed (Amazon MQ, CloudAMQP, Confluent Cloud, MSK); kiến trúc lai & cầu nối (shovel, Kafka Connect RabbitMQ connector); lưu ý khi migrate; cách đọc benchmark công khai (bias của vendor)
- **Non-goals**: phân tích lại từng use case (ch10–14 — chỉ link); giá tiền cụ thể (dễ lỗi thời); hướng dẫn migration từng bước
- **Câu hỏi cần research**:
  - [verified] benchmark công khai so sánh Kafka/RabbitMQ/Pulsar (Confluent 2020, OpenMessaging Benchmark) — phương pháp & bias
  - [verified] SQS FIFO: giới hạn throughput (300/3000 TPS?), high-throughput mode
  - [verified] Pulsar geo-replication built-in
  - [verified] NATS JetStream: replication (Raft), KV/Object store
  - [verified] Redis Streams: độ bền phụ thuộc AOF/fsync, giới hạn bộ nhớ
  - [verified] Amazon MQ for RabbitMQ: hỗ trợ 4.x? quorum queue?
  - [unverified] Kafka Connect RabbitMQ source/sink connector (nhà cung cấp, licence)
- **Phụ thuộc**: ch1, ch10–14
- **Độ dài ước lượng**: ~2200 từ

---

## 6. Phụ lục

| Phụ lục | Nội dung | Nguồn dữ liệu |
|---|---|---|
| A. Thuật ngữ | Sinh từ `.techdoc/glossary.md` | phase 3 |
| B. Nguồn tham khảo | Sinh từ `.techdoc/claims.md` | phase 2 |
| C. Bảng tra nhanh | Queue arguments, policy keys, config keys, default — mỗi dòng trỏ chương sở hữu | claim ledger, không có claim mới |

## 7. Self-check (1.4)

| Kiểm tra | Kết quả |
|---|---|
| Overlap | Rủi ro ở 3 cặp: ch3/ch14 (stream), ch6/ch7 (length limit), ch4/ch12 (outbox) → đã phân xử ở mục 8 |
| Gap | Đọc 1 → 15 không có bước nhảy: Phần III chỉ dùng cơ chế đã có ở Phần I/II |
| Thứ tự phụ thuộc | Không có forward dependency. Duy nhất: ch6 nhắc "length limit dùng làm backpressure → ch7" (forward reference có chủ đích, ghi vào state.json) |
| Cân bằng | Ngắn nhất ~2000 (ch2, ch7, ch12), dài nhất ~2600 (ch3) → tỉ lệ 1,3× |
| "So what" | Mỗi câu hỏi trung tâm kết thúc bằng một quyết định người đọc tự đưa ra được (chọn loại queue, đặt prefetch, dựng retry, chọn công nghệ…) |

## 8. Phán quyết tranh chấp scope

| Nội dung | Ứng viên | Thuộc về | Lý do |
|---|---|---|---|
| Stream: storage, segment, retention | ch3, ch14 | ch3 | Cơ chế lưu trữ; ch14 chỉ dùng để so sánh với Kafka |
| Super stream, consistent hash exchange | ch2, ch14 | ch14 | Lý do tồn tại là ordering-per-key + parallelism |
| Length limit & overflow semantics | ch6, ch7 | ch6 | Overflow là một lý do dead-letter; ch7 chỉ dùng nó như công cụ backpressure |
| Transactional outbox | ch4, ch12 | ch4 | Dual-write là bài toán mất message ở chặng producer |
| Single active consumer | ch5, ch14 | ch5 (cơ chế) | ch14 chỉ kết hợp SAC với consistent hash/super stream |
| Consumer priority vs message priority | ch5, ch10 | consumer priority → ch5; priority queue → ch10 | Priority queue chỉ có lý do tồn tại trong task queue |
| Consumer timeout | ch5, ch10 | ch5 | ch10 chỉ link khi bàn job dài |
| Delayed message (plugin, TTL+DLX) | ch6, ch10 | ch6 | Cơ chế; ch10 dùng cho scheduled job |
| Federation, shovel | ch8, ch13, ch15 | ch8 | Cơ chế nhân bản giữa cluster; ch13/15 chỉ dùng |
| Virtual host | ch1, ch9, ch11 | định nghĩa → ch1; permission/limit → ch9; thiết kế tenancy → ch11 | Tách theo câu hỏi trung tâm |
| Connection/channel | ch2, ch7 | cách dùng ở client → ch2; chi phí tài nguyên & churn → ch7 | |
| Baseline đối thủ | ch1, ch10–15 | ch1 (2–4 câu/công nghệ) | Chi tiết theo trục use case ở ch10–14; ch15 chỉ tổng hợp |
| KEDA autoscaling | ch9, ch10 | ch10 | Lý do tồn tại là scale worker theo queue depth |

## 9. Kết quả research (phase 2, 2026-10-07)

Chi tiết trong `.techdoc/research/*.md` và `claims.md`. Những phát hiện thay đổi nội dung (không đổi cấu trúc outline):

| # | Phát hiện | Ảnh hưởng |
|---|---|---|
| R1 | Pin: **RabbitMQ 4.3.6** (series 4.3, GA 2026-04-23); Spring Boot 4.1.1 / Spring AMQP 4.1.1; Kafka mới nhất 4.3.0 (4.4 chưa phát hành) | Mọi chương ghi "tính tới 2026-10" |
| R2 | 4.3 bỏ hẳn Mnesia; Khepri là metadata store duy nhất; `pause_minority`/`autoheal` không còn tác dụng | ch8: partition handling chỉ còn là lịch sử (≤ 4.2) |
| R3 | Kafka share groups (KIP-932) production-ready từ Kafka 4.2 (2026-02) | ch10: **sửa luận điểm** — lợi thế RabbitMQ không còn là "Kafka không có per-message ack", mà là routing, priority, delay/retry topology, DLQ có sẵn, độ chín của hệ sinh thái task queue |
| R4 | Plugin `rabbitmq_delayed_message_exchange` bị archive 2026-09-24; delayed queue 4.2 chỉ có ở Tanzu; open source 4.3 có delayed retry của quorum queue | ch6, ch10: không khuyến nghị plugin; dùng TTL+DLX hoặc delayed retry |
| R5 | Quorum queue 4.3: 32 mức priority strict; delivery-limit chỉ đếm lần giao thất bại; consumer timeout chỉ quorum queue enforce | ch3, ch5, ch6, ch10 phải ghi rõ phiên bản |
| R6 | Consistent hash exchange không giữ ổn định key→queue khi topology đổi | ch14: không hứa ordering-per-key qua rebalance; super stream + SAC là tương đương partition Kafka |
| R7 | Retained message MQTT là node-local; không có QoS 2; không có shared subscription | ch13: điểm thua rõ so với EMQX/HiveMQ |
| R8 | Benchmark Confluent 2020 dùng RabbitMQ 3.8.5 + mirrored queue | ch15: ghi rõ là lỗi thời với 4.x |
| R9 | Spring AMQP 4.x bỏ Spring Retry, dùng core retry của Spring Framework 7 | ch6: code retry viết theo API mới |

Luận điểm ch10 sửa thành: *Kafka đã có share group nên khác biệt không còn ở per-message ack. Thế mạnh còn lại của RabbitMQ trong task queue nằm ở bộ công cụ quanh queue: priority, DLX/retry topology, consumer timeout, routing tới nhiều loại worker, và hệ sinh thái task queue đã trưởng thành. Share group vẫn chưa có DLQ (KIP-1191 dự kiến ở 4.4), chưa có ordering và chủ yếu chỉ có Java client.*

## 10. Concept map (phase 3)

```mermaid
flowchart LR
  subgraph Model["Mô hình (ch1-3)"]
    QM[Mô hình queue] -->|hiện thực bởi| CQ[classic queue]
    QM --> QQ[quorum queue]
    LM[Mô hình log] -->|hiện thực bởi| ST[stream / super stream]
    EX[exchange + binding] -->|định tuyến tới| QQ
    EX --> CQ
    EX --> ST
  end
  subgraph Rel["Độ tin cậy & vận hành (ch4-9)"]
    PC[publisher confirm] --> ALO[at-least-once]
    ACK[manual ack] --> ALO
    ALO -->|buộc phải có| IDEM[idempotent consumer]
    PF[prefetch] -->|trade-off| FAIR[phân phối công bằng]
    PF -->|trade-off| TP[throughput consumer]
    DLX[DLX + TTL + delivery limit] --> RETRY[topology retry]
    FC[flow control + alarm] -->|trade-off| AVAIL[publisher availability]
    QQ -->|Raft| HA[chịu lỗi node]
    HA -->|trade-off| LAT[latency ghi]
  end
  subgraph UC["Use case (ch10-15)"]
    TQ[task queue] --> PF
    TQ --> RETRY
    RT[routing / fan-out] --> EX
    RPC[command / request-reply] --> EX
    IOT[IoT / MQTT] --> EX
    ORD[ordering + replay] --> ST
    DEC[ma trận quyết định] --> TQ & RT & RPC & IOT & ORD
  end
  QM -.trade-off.- LM
```

Trục trade-off chính (khung cho các mục N.4):
- **queue ↔ log**: trạng thái theo từng message và định tuyến linh hoạt ↔ replay và fan-out rẻ.
- **an toàn ↔ throughput**: confirm/ack/replication ↔ latency và tốc độ.
- **prefetch cao ↔ thấp**: throughput ↔ công bằng và bộ nhớ.
- **broker gánh việc ↔ client gánh việc**: routing/retry ở broker ↔ đơn giản hoá broker, scale ngang.

## 11. Forward promises (phase 4)

Các chương trỏ tới chương sau (phase 6 kiểm tra nội dung được hứa có thật ở chương đích):

- ch1 → ch2
- ch1 → ch3
- ch1 → ch7
- ch1 → ch10
- ch1 → ch11
- ch1 → ch14
- ch1 → ch15
- ch2 → ch3
- ch2 → ch4
- ch2 → ch7
- ch2 → ch9
- ch2 → ch11
- ch2 → ch12
- ch2 → ch14
- ch3 → ch6
- ch3 → ch8
- ch3 → ch10
- ch3 → ch14
- ch4 → ch6
- ch4 → ch7
- ch5 → ch10
- ch5 → ch14
- ch6 → ch7
- ch7 → ch13
- ch7 → ch15
- ch8 → ch9
- ch9 → ch10
- ch11 → ch14
- ch12 → ch14
