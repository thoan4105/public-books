# 06 — Chiến lược xử lý message lỗi: so sánh và chọn

---

## 1. Bảng so sánh tổng hợp

| Chiến lược | Cơ chế | Ordering | Rủi ro chính | Dùng khi |
|---|---|---|---|---|
| **Retry in-place (blocking)** | Seek lại offset, sleep, thử lại trong listener thread | **Giữ nguyên** | Chặn cả partition; dễ vượt `max.poll.interval` | Lỗi thoáng qua, ngắn (< vài giây) |
| **DLQ ngay** | Publish sang `topic.DLT`, commit, đi tiếp | Giữ với message tốt | Cần quy trình replay; dễ trôi vào quên lãng | Lỗi vĩnh viễn: validation, schema |
| **Retry topic phân tầng** | Publish sang `retry-5s`/`retry-30s`/`retry-5m`, consumer riêng | **MẤT** | Phức tạp vận hành, nhiều topic, bug ordering | Downstream chập chờn, event độc lập |
| **Pause + backoff container** | `container.pause()`, resume sau | Giữ nguyên | Toàn bộ throughput dừng | Downstream sập hoàn toàn |
| **Circuit breaker + pause** | Resilience4j mở circuit → pause listener | Giữ nguyên | Cần tuning ngưỡng | Bảo vệ downstream khỏi bị dập chết |

---

## 2. Retry in-place

### Cơ chế thật sự

Spring Kafka **không** dùng `Thread.sleep` đơn thuần. `DefaultErrorHandler` gọi `consumer.seek()` về offset lỗi, và từ 2.9+ còn `pause()` container trong lúc backoff để heartbeat vẫn chạy mà `poll()` không trả record mới.

```java
var backoff = new ExponentialBackOffWithMaxRetries(3);
backoff.setInitialInterval(1_000L);
backoff.setMultiplier(2.0);
backoff.setMaxInterval(10_000L);
// → 1s, 2s, 4s → tổng 7s
```

### Ưu điểm
- Giữ ordering tuyệt đối
- Đơn giản, không thêm topic, không thêm hạ tầng
- Không tạo duplicate ngoài phạm vi retry

### Nhược điểm
- **Head-of-line blocking**: partition đứng im trong lúc retry
- Ngân sách thời gian bị giới hạn bởi `max.poll.interval.ms`

### Ràng buộc phải tính

```
Σ backoff  +  (max.poll.records × p99_xử_lý)  <  max.poll.interval.ms
```

Vi phạm ràng buộc này = tự tạo rebalance loop.

### Thêm jitter — chi tiết hay bị bỏ qua

Khi downstream sập, **tất cả** consumer retry cùng lúc theo cùng lịch trình ⇒ thundering herd đúng lúc downstream đang yếu nhất.

```java
// Backoff có jitter, tránh đồng bộ hoá retry giữa các consumer
var backoff = new ExponentialBackOff(1_000L, 2.0);
backoff.setJitter(0.3);   // Spring 6.2+; nếu không có, tự implement BackOff
```

---

## 3. DLQ (Dead Letter Queue / Topic)

### Cơ chế

```java
var recoverer = new DeadLetterPublishingRecoverer(template,
    (record, ex) -> new TopicPartition(record.topic() + ".DLT", record.partition()));
```

Giữ nguyên `partition` khi publish sang DLT giúp giữ ordering **trong nội bộ DLT**, hữu ích khi replay.

Spring tự thêm header chẩn đoán:

| Header | Nội dung |
|---|---|
| `kafka_dlt-original-topic` | Topic gốc |
| `kafka_dlt-original-partition` | Partition gốc |
| `kafka_dlt-original-offset` | Offset gốc |
| `kafka_dlt-exception-fqcn` | Class của exception |
| `kafka_dlt-exception-message` | Message |
| `kafka_dlt-exception-stacktrace` | Stacktrace đầy đủ |

### DLQ không phải là giải pháp, nó là một cam kết vận hành

> **DLQ không có dashboard, alert và công cụ replay chỉ là chỗ chôn dữ liệu.**

Tôi đã thấy nhiều hệ thống có DLT với hàng trăm nghìn message mà không ai biết, phát hiện sau 6 tháng khi retention xoá sạch.

Bốn thứ bắt buộc phải có cùng DLQ:

1. **Alert khi có record mới** — bất kỳ record nào vào DLT đều là bất thường
2. **Dashboard** phân nhóm theo `exception-fqcn`
3. **Công cụ replay** — endpoint hoặc CLI đọc DLT, publish lại vào topic gốc
4. **Retention dài hơn topic gốc** — DLT thường cần 30 ngày trở lên

### Replay tool tối thiểu

```java
@PostMapping("/admin/dlt/replay")
public ReplayResult replay(@RequestParam String dltTopic,
                           @RequestParam int maxRecords) {
    // Consumer riêng, group riêng, đọc DLT
    // Với mỗi record: đọc header original-topic, publish lại
    // Ghi log kèm original-offset để truy vết
    // QUAN TRỌNG: consumer đích phải idempotent, xem file 07
}
```

Điều kiện tiên quyết để replay an toàn: **consumer phải idempotent**. Không có idempotency thì replay biến sự cố mất dữ liệu thành sự cố dữ liệu sai — thường tệ hơn.

---

## 4. Retry topic phân tầng — và vì sao tôi phản đối lạm dụng nó

### Cơ chế

```java
@RetryableTopic(
    attempts = "4",
    backoff = @Backoff(delay = 5000, multiplier = 6.0),
    dltStrategy = DltStrategy.FAIL_ON_ERROR
)
@KafkaListener(topics = "orders")
public void listen(Order order) { ... }
```

Spring tự tạo: `orders-retry-0` (5s), `orders-retry-1` (30s), `orders-retry-2` (3m), `orders-dlt`.

Message lỗi được publish sang retry topic, consumer chính đi tiếp ngay ⇒ **không chặn partition**.

### Cái giá: ordering bị phá vỡ

```
t=0   OrderCreated(id=1)  → lỗi tạm thời → đẩy sang orders-retry-0
t=1   OrderUpdated(id=1)  → xử lý NGAY, thành công
t=5   OrderCreated(id=1)  → retry thành công
```

Kết quả: `UPDATE` chạy trước `CREATE`. Nếu logic không phòng thủ được, bạn có một bug:

- Tần suất thấp (chỉ khi có lỗi tạm thời)
- Không tái hiện được ở môi trường test
- Dữ liệu sai âm thầm

### Chính kiến

**Retry topic bị lạm dụng nghiêm trọng.** Nó phá vỡ ordering — chính là thứ mà bạn chọn Kafka vì nó. Nếu bạn không cần ordering, có lẽ SQS/RabbitMQ đã phù hợp hơn từ đầu.

| Domain | Retry topic có phù hợp? |
|---|---|
| Payment, inventory, ledger, state machine | **Không.** Ordering là invariant nghiệp vụ |
| Gửi email, push notification | Có. Event độc lập |
| Analytics, audit log | Có |
| CDC / outbox replication | **Không.** Thứ tự thay đổi là bản chất dữ liệu |

### Khi nào chấp nhận được

Chỉ khi thoả **cả ba**:

1. Event độc lập, không có invariant theo key
2. Downstream có lỗi tạm thời kéo dài (> `max.poll.interval.ms`)
3. Team có đủ năng lực vận hành thêm 3–4 topic mỗi luồng

---

## 5. Pause container + circuit breaker — phương án tôi ưu tiên

Khi downstream **sập hoàn toàn** (không phải lỗi lẻ tẻ), cả retry in-place lẫn DLQ đều sai:

- Retry in-place: đốt CPU vô ích, có thể vượt timeout
- DLQ: đẩy toàn bộ traffic vào DLT ⇒ mất ý nghĩa của DLT, và tạo ra một núi việc phải replay

Cách đúng là **ngừng tiêu thụ**, để message nằm yên trong Kafka — Kafka vốn được sinh ra để làm buffer.

```java
@Component
@RequiredArgsConstructor
public class DownstreamCircuitBreaker {

    private final KafkaListenerEndpointRegistry registry;
    private final CircuitBreakerRegistry cbRegistry;

    @PostConstruct
    void wire() {
        cbRegistry.circuitBreaker("payment").getEventPublisher()
            .onStateTransition(e -> {
                var container = registry.getListenerContainer("order-listener");
                switch (e.getStateTransition().getToState()) {
                    case OPEN -> {
                        container.pause();
                        log.warn("Downstream sập → pause consumer");
                    }
                    case CLOSED, HALF_OPEN -> {
                        container.resume();
                        log.info("Downstream hồi phục → resume consumer");
                    }
                    default -> { }
                }
            });
    }
}
```

### Vì sao `pause()` an toàn hơn `stop()`

| | `pause()` | `stop()` |
|---|---|---|
| Vẫn heartbeat | **Có** — không bị kick khỏi group | Không |
| Rebalance | Không xảy ra | Xảy ra |
| Resume | Gọi `resume()` là chạy tiếp | Phải `start()` lại, và rebalance nữa |
| Partition assignment | Giữ nguyên | Bị gán lại |

`pause()` khiến `poll()` vẫn được gọi (heartbeat + liveness đều ổn) nhưng không trả về record. Đây chính xác là hành vi mong muốn.

### Ưu điểm của phương án này

- Giữ ordering tuyệt đối
- Không mất dữ liệu, không tạo DLT rác
- Tự động bảo vệ downstream khỏi bị dập chết (retry storm)
- Lag tăng — và **đó là điều tốt**: nó là tín hiệu trung thực, alert sẽ kêu, con người biết có sự cố

### Nhược điểm
- Cần tuning ngưỡng circuit breaker (`failureRateThreshold`, `slidingWindowSize`)
- Lag có thể rất lớn nếu downstream sập lâu ⇒ phải kiểm tra `retention.ms` đủ dài

---

## 6. Kiến trúc tôi khuyến nghị cho hệ thống có ordering constraint

```
                 ┌─────────────────────────────┐
                 │  Exception trong listener   │
                 └──────────────┬──────────────┘
                                ▼
                    ┌───────────────────────┐
                    │ Phân loại exception   │
                    └───┬───────────────┬───┘
              non-retryable         retryable
                    │                   │
                    ▼                   ▼
             ┌────────────┐   ┌──────────────────────┐
             │  DLQ ngay  │   │ Retry in-place       │
             │  + alert   │   │ 3 lần, backoff+jitter│
             └────────────┘   └──────────┬───────────┘
                                         │ vẫn lỗi
                                         ▼
                            ┌─────────────────────────┐
                            │ Circuit breaker đếm lỗi │
                            └────┬───────────────┬────┘
                       tỷ lệ lỗi cao      lỗi lẻ tẻ
                                 │               │
                                 ▼               ▼
                        ┌────────────────┐  ┌─────────┐
                        │ pause()        │  │  DLQ    │
                        │ + alert        │  │ + alert │
                        └────────────────┘  └─────────┘
```

Nguyên tắc: **chấp nhận dừng partition còn hơn xử lý sai thứ tự.** Lag là vấn đề nhìn thấy được và sửa được; dữ liệu sai thì không.

---

## 7. Lỗi thường gặp khi làm error handling

1. **Nuốt exception trong listener** — biến lỗi thành mất dữ liệu im lặng. Xem [01 §4](./01-phan-loai-failure-modes.md).
2. **Retry mọi loại exception** — đốt tài nguyên cho lỗi không bao giờ tự khỏi.
3. **Backoff dài hơn `max.poll.interval.ms`** — tự tạo rebalance.
4. **Không có jitter** — thundering herd đúng lúc downstream yếu nhất.
5. **DLQ không ai xem** — chỗ chôn dữ liệu.
6. **Replay mà consumer không idempotent** — biến sự cố mất dữ liệu thành sự cố dữ liệu sai.
7. **Dùng `@RetryableTopic` cho domain cần ordering** — bug ngầm, khó tái hiện.
8. **`CommonContainerStoppingErrorHandler` trong production** — container chết mà health check vẫn xanh.

---

➡️ Tiếp theo: [07 — Delivery semantics và idempotency](./07-delivery-semantics-va-idempotency.md)
