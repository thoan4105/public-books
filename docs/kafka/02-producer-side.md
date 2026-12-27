# 02 — Producer side: message chưa từng tồn tại

Khi debug loại **D (never arrived)**, đây là nơi phải soi. Đặc điểm chung của mọi lỗi ở tầng này: **chúng im lặng theo mặc định**.

---

## 1. `send()` không kiểm tra kết quả — lỗi #1

```java
// SAI — lỗi biến mất hoàn toàn
kafkaTemplate.send(topic, key, payload);
```

### Vì sao im lặng?

`KafkaProducer.send()` là **asynchronous**. Nó chỉ làm hai việc:

1. Serialize + chọn partition
2. Ghi record vào `RecordAccumulator` (buffer trong memory)

Rồi return ngay một `Future`. Việc gửi thật sự do **Sender thread** (background I/O thread) thực hiện sau đó.

Nếu Sender thread gặp `TimeoutException`, `RecordTooLargeException`, `NotEnoughReplicasException`, `UnknownTopicOrPartitionException` — exception đó được đặt vào `Future`. Nếu không ai đọc `Future` và không có callback, exception **chết trong im lặng**.

Kết quả: app log sạch, metric đẹp, message không tồn tại.

### Cách viết đúng

```java
kafkaTemplate.send(topic, key, payload)
    .whenComplete((result, ex) -> {
        if (ex != null) {
            meterRegistry.counter("kafka.produce.failed",
                "topic", topic,
                "exception", ex.getClass().getSimpleName()).increment();
            log.error("Publish thất bại: key={}", key, ex);
            // Bắt buộc: có đường lui, không chỉ log
            outboxRepository.markForRetry(eventId);
        }
    });
```

Điểm cần nhấn mạnh: **log không phải là xử lý lỗi.** Log chỉ giúp bạn biết đã mất dữ liệu, không giúp bạn lấy lại. Đường lui thật sự là outbox — xem [08](./08-transactional-outbox-va-cdc.md).

### Trade-off: sync vs async

```java
// Sync — an toàn nhưng giết throughput
try {
    kafkaTemplate.send(topic, key, payload).get(5, TimeUnit.SECONDS);
} catch (ExecutionException | TimeoutException e) { ... }
```

| | Async + callback | Sync (`.get()`) |
|---|---|---|
| Throughput | Cao (batching hoạt động) | Rất thấp (~1 record/RTT) |
| Batching | Có | Bị vô hiệu hoá thực tế |
| Xử lý lỗi | Trong I/O thread, không block caller | Trong thread nghiệp vụ |
| Ordering khi retry | Cần `max.in.flight ≤ 5` + idempotence | Tự nhiên đúng |

**Chính kiến:** đừng dùng sync để "cho chắc". Dùng async + callback + outbox. Sync `.get()` biến Kafka thành một hàng đợi chậm hơn HTTP, và vẫn không giải quyết được dual-write problem.

---

## 2. `acks` và `min.insync.replicas` — durability thật sự

### Cơ chế

`acks` quyết định khi nào broker trả lời producer:

| `acks` | Broker trả lời khi | Rủi ro mất |
|---|---|---|
| `0` | Ngay khi ghi vào socket | Mất bất cứ lúc nào, không biết |
| `1` | Leader ghi vào **page cache** (chưa fsync) | Leader chết trước khi replicate ⇒ mất |
| `all` | Tất cả replica trong ISR đã ghi | Chỉ mất khi mất toàn bộ ISR |

Điểm ít người để ý: **kể cả `acks=all`, Kafka vẫn chưa fsync xuống đĩa.** Kafka đánh cược vào replication chứ không vào fsync (`log.flush.interval.messages` mặc định là vô hạn). Nghĩa là mất điện đồng thời cả 3 broker ⇒ vẫn mất. Đây là lựa chọn thiết kế có chủ ý: replication qua mạng rẻ hơn fsync rất nhiều.

### Bẫy cấu hình

`acks=all` **một mình nó không đủ**. Nếu ISR co lại còn 1 replica, `acks=all` nghĩa là "1 replica đã ghi" — tức là tương đương `acks=1`.

Phải kết hợp:

```properties
# Producer
acks=all
enable.idempotence=true

# Topic / Broker
min.insync.replicas=2
replication.factor=3
```

### Vì sao RF=3 / minISR=2 chứ không phải RF=2 / minISR=2?

| Cấu hình | Mất 1 broker | Nhận xét |
|---|---|---|
| RF=2, minISR=2 | Producer **chết ngay** | Không có khả năng chịu lỗi. Cấu hình tồi. |
| RF=3, minISR=2 | Vẫn ghi được | Điểm cân bằng đúng |
| RF=3, minISR=3 | Producer chết ngay | Quá chặt, không thực tế |
| RF=3, minISR=1 | Vẫn ghi được | Nhưng có thể mất dữ liệu — vô hiệu hoá `acks=all` |

Công thức: `RF − minISR` = số broker được phép chết mà vẫn ghi được. Muốn chịu 1 lỗi thì cần chênh lệch ít nhất 1.

Khi ISR tụt dưới `min.insync.replicas`, producer nhận `NotEnoughReplicasException`. **Đây là hành vi đúng** — fail-fast thay vì mất dữ liệu âm thầm. Nhưng nếu app không có outbox thì nó vẫn biến thành mất message ở tầng app. Broker làm đúng việc của nó; app phải làm đúng việc của app.

---

## 3. `enable.idempotence` — chống duplicate ở tầng producer

### Cơ chế

Producer được gán `producer_id` (PID). Mỗi `(PID, partition)` có một sequence number tăng đơn điệu. Broker nhớ sequence cuối cùng đã nhận.

- Sequence = expected + 1 ⇒ chấp nhận
- Sequence = expected (trùng) ⇒ **bỏ qua**, trả về success (đây là chỗ chống duplicate)
- Sequence > expected + 1 ⇒ `OutOfOrderSequenceException`

Nhờ đó, retry ở tầng network không tạo bản sao trong log.

### Giới hạn quan trọng

Idempotence này chỉ có phạm vi **trong một session của producer**. Nếu app restart, PID mới được cấp ⇒ retry sau restart **vẫn tạo duplicate**.

> Nói cách khác: `enable.idempotence=true` chống duplicate do network retry, **không** chống duplicate do app retry. Đừng nhầm hai thứ này.

Từ Kafka 3.0, `enable.idempotence=true` là mặc định, kéo theo `acks=all`, `retries=Integer.MAX_VALUE`, `max.in.flight.requests.per.connection≤5`. Nếu bạn set `acks=1` thủ công cùng lúc, client sẽ ném `ConfigException` — đây là hành vi tốt, nó ép bạn phải chọn tường minh.

---

## 4. `delivery.timeout.ms` — trần thời gian bao trùm

Đây là config hay bị hiểu nhầm nhất trong producer.

```
delivery.timeout.ms  ≥  linger.ms + request.timeout.ms
```

`delivery.timeout.ms` (mặc định 120.000ms) là **trần tổng** cho toàn bộ vòng đời của record kể từ khi `send()` được gọi: thời gian nằm trong accumulator + tất cả các lần retry + thời gian chờ response.

Nghĩa là `retries=Integer.MAX_VALUE` **không phải retry vô hạn**. Nó retry tới khi `delivery.timeout.ms` hết. Đây mới là con số bạn cần tune, không phải `retries`.

### Kịch bản production điển hình

Broker bị GC pause 30s hoặc disk I/O chậm:

```
t=0     send() → record vào accumulator
t=0–120 retry liên tục, mỗi lần request.timeout.ms=30s
t=120   delivery.timeout.ms hết → callback nhận TimeoutException
```

Nếu không có callback ⇒ mất im lặng. Nếu có callback nhưng chỉ log ⇒ biết là mất nhưng không cứu được.

### Nên set bao nhiêu?

Suy luận từ yêu cầu nghiệp vụ, không copy giá trị mặc định:

- API đồng bộ, người dùng đang chờ ⇒ giảm xuống 10–20s, fail nhanh, trả lỗi cho client, dựa vào outbox để retry sau
- Batch job nền ⇒ tăng lên 300s, chịu được broker chậm

---

## 5. Buffer full — triệu chứng lây sang API

```properties
buffer.memory=33554432   # 32MB mặc định
max.block.ms=60000
```

Khi accumulator đầy (producer gửi chậm hơn app sinh ra record), `send()` **block** tới `max.block.ms` rồi ném `TimeoutException`.

Điểm quan trọng về mặt vận hành: `send()` block trong **thread nghiệp vụ** (thread HTTP xử lý request). Triệu chứng nhìn từ ngoài không giống lỗi Kafka chút nào:

- p99 latency của REST API tăng vọt
- Tomcat thread pool cạn
- Health check timeout → k8s restart pod → càng tệ

Đây là ví dụ điển hình của **failure lan ngược từ hạ tầng lên tầng application**. Khi thấy API chậm bất thường, thread dump là bạn: nếu nhiều thread đang ở `KafkaProducer.send` → `RecordAccumulator.append` thì đã rõ nguyên nhân.

Giảm nhẹ:

- Tăng `buffer.memory`
- Giảm `max.block.ms` xuống rất thấp (ví dụ 1000ms) để fail-fast thay vì kéo sập API
- Kiểm tra `compression.type` — bật `lz4`/`zstd` giảm cả băng thông lẫn áp lực buffer

---

## 6. Partitioner và ordering

Ordering trong Kafka chỉ tồn tại **trong một partition**. Nếu producer không set key:

- Kafka ≥ 2.4 dùng **sticky partitioner**: gom batch vào một partition rồi đổi
- Message của cùng một entity nghiệp vụ rơi vào các partition khác nhau ⇒ **không có ordering**

Hệ quả trong production: `OrderUpdated` được xử lý trước `OrderCreated`, gây lỗi "not found" ngẫu nhiên, tần suất thấp, không tái hiện được ở môi trường test.

Quy tắc: **key = đơn vị ordering của nghiệp vụ**, thường là aggregate id (`orderId`, `accountId`, `userId`).

Nhưng cẩn thận với hệ quả ngược: key có cardinality thấp (ví dụ `tenantId` với 3 tenant) ⇒ **hot partition**, xem [04 §4](./04-consumer-side.md). Đây là trade-off thật sự giữa ordering và cân bằng tải, không có đáp án đúng chung.

---

## 7. Checklist producer cho production

```properties
acks=all
enable.idempotence=true
max.in.flight.requests.per.connection=5
delivery.timeout.ms=120000
request.timeout.ms=30000
linger.ms=10                    # đánh đổi latency lấy throughput
compression.type=lz4
max.block.ms=5000               # fail-fast, tránh kéo sập API
```

Và ở tầng app, ba thứ không thể thiếu:

1. Callback trên **mọi** lời gọi `send()`
2. Metric `kafka.produce.failed` có alert
3. Outbox làm đường lui — không có nó thì hai điều trên chỉ giúp bạn biết mình đã mất gì

---

➡️ Tiếp theo: [03 — Broker side](./03-broker-side.md)
