# 06 — Chiến lược xử lý message lỗi: so sánh và chọn

Một đơn đặt trước không thanh toán được. Consumer thử lại, vẫn lỗi, không commit offset, và mọi đơn phía sau đứng chờ. Đó là ví dụ mà nhóm bảo hiểm của Uber dùng để giải thích vì sao họ chuyển message lỗi sang topic riêng. Nhưng cách này đánh đổi thứ tự xử lý, nên không phải lúc nào cũng dùng được.

Bài này so sánh năm cách và đưa ra tiêu chí chọn. Case Uber ở [§8](#8-case-production).

!!! info "Phiên bản"
    Đối chiếu với Spring Kafka 4.x, Spring Boot 4.2.1 và Resilience4j 2.3.0 ngày 2026-12-28. Code retry và circuit breaker trong bài đã chạy thử với Kafka nhúng.

---

## 1. Bảng so sánh tổng hợp

| Chiến lược | Cơ chế | Ordering | Rủi ro chính | Dùng khi |
|---|---|---|---|---|
| **Retry in-place (blocking)** | Seek lại offset, sleep, thử lại trong listener thread | **Giữ nguyên** | Chặn cả partition; một khoảng chờ quá dài sẽ vượt `max.poll.interval` | Lỗi thoáng qua, ngắn (< vài giây) |
| **DLQ ngay** | Publish sang topic DLT, commit, đi tiếp | Giữ với message tốt | Cần quy trình replay; dễ trôi vào quên lãng | Lỗi vĩnh viễn: validation, schema |
| **Retry topic phân tầng** | Publish sang `retry-5s`/`retry-30s`/`retry-5m`, consumer riêng | **MẤT** | Phức tạp vận hành, nhiều topic, bug ordering | Downstream chập chờn, event độc lập |
| **Pause + backoff container** | `container.pause()`, resume sau | Giữ nguyên | Toàn bộ throughput dừng | Downstream sập hoàn toàn |
| **Circuit breaker + pause** | Resilience4j mở circuit → pause listener | Giữ nguyên | Cần tuning ngưỡng | Bảo vệ downstream khỏi bị dập chết |
| **Share group** (Kafka ≥ 4.2) | Trả lại từng record, broker đếm số lần giao | **MẤT** | Không có backoff tăng dần sẵn; DLQ cần 4.4 | Hàng đợi công việc độc lập, xem [14](./14-share-groups.md) |

---

## 2. Retry in-place

### Cơ chế thật sự

Khi listener ném exception, `DefaultErrorHandler` làm lần lượt:

1. Commit những record đã xử lý xong trước record lỗi
2. **Chờ hết khoảng backoff ngay trên listener thread**
3. `seek()` về offset lỗi rồi quay lại `poll()`, nhận lại record đó

Heartbeat chạy ở thread riêng nên không bị ảnh hưởng. Vì sau mỗi lần thử đều có `poll()`, đồng hồ `max.poll.interval.ms` được tính lại từ đầu ở mỗi lần.

Container **không** tự pause trong lúc backoff. Nếu cần khoảng chờ dài hơn `max.poll.interval.ms`, Spring Kafka có `ContainerPausingBackOffHandler` nhưng phải tự cấu hình.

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
(max.poll.records × p99_xử_lý)  +  khoảng backoff DÀI NHẤT  <  max.poll.interval.ms
```

Chỉ tính khoảng dài nhất chứ không phải **tổng** các khoảng, vì giữa hai lần thử có `poll()`. Chạy thử với bốn lần chờ 3 giây (tổng 12 giây) và `max.poll.interval.ms` chỉ 5 giây: không có rebalance nào.

Tổng backoff vẫn quan trọng, nhưng vì lý do khác: đó là thời gian **partition đứng im** cho mỗi record lỗi. 1.000 record lỗi liên tiếp × 7 giây ≈ 2 giờ không tiến triển. Chính vì vậy cần circuit breaker ở §5.

### Thêm jitter — chi tiết hay bị bỏ qua

Khi downstream sập, **tất cả** consumer retry cùng lúc theo cùng lịch trình ⇒ thundering herd đúng lúc downstream đang yếu nhất.

```java
// Backoff có jitter, tránh đồng bộ hoá retry giữa các consumer
var backoff = new ExponentialBackOffWithMaxRetries(3);
backoff.setInitialInterval(1_000L);
backoff.setMultiplier(2.0);
backoff.setJitter(300L);   // mili giây, có từ Spring Framework 7.0
```

Trên Spring Framework 6 không có `setJitter`, phải tự implement `BackOff`.

---

## 3. DLQ (Dead Letter Queue / Topic)

### Cơ chế

```java
var recoverer = new DeadLetterPublishingRecoverer(template,
    (record, ex) -> new TopicPartition(record.topic() + "-dlt", record.partition()));
```

`-dlt` cũng là hậu tố mặc định khi không truyền hàm chọn topic (Spring Kafka đời cũ dùng `.DLT`). Nâng cấp mà không để ý thì DLT mới sinh ra bên cạnh DLT cũ, còn alert vẫn trỏ vào topic cũ.

DLT phải có **ít nhất bằng** số partition của topic gốc, vì hàm trên giữ nguyên số partition.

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

Bốn thứ bắt buộc phải có cùng DLQ:

1. **Alert khi có record mới** — bất kỳ record nào vào DLT đều là bất thường
2. **Dashboard** phân nhóm theo `exception-fqcn`
3. **Công cụ replay** — endpoint hoặc CLI đọc DLT, publish lại vào topic gốc
4. **Retention dài hơn topic gốc** — đủ để phát hiện, sửa lỗi và replay xong. Đừng để mặc định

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
    backOff = @BackOff(delay = 5000, multiplier = 6.0),   // Spring Kafka 3: backoff = @Backoff
    dltStrategy = DltStrategy.FAIL_ON_ERROR
)
@KafkaListener(topics = "orders")
public void listen(Order order) { ... }
```

Spring tự tạo `orders-retry-5000`, `orders-retry-30000`, `orders-retry-180000` và `orders-dlt`. Mặc định hậu tố là **độ trễ tính bằng ms**, không phải số thứ tự. Đổi `delay` là đổi tên topic: phải xử lý hết message trong topic cũ trước khi deploy, nếu không chúng nằm lại đó.

Message lỗi được publish sang retry topic, consumer chính đi tiếp ngay ⇒ **không chặn partition**.

### Cái giá: ordering bị phá vỡ

```
t=0   OrderCreated(id=1)  → lỗi tạm thời → đẩy sang orders-retry-5000
t=1   OrderUpdated(id=1)  → xử lý NGAY, thành công
t=5   OrderCreated(id=1)  → retry thành công
```

Kết quả: `UPDATE` chạy trước `CREATE`. Nếu logic không phòng thủ được, bạn có một bug:

- Tần suất thấp (chỉ khi có lỗi tạm thời)
- Không tái hiện được ở môi trường test
- Dữ liệu sai âm thầm

### Chính kiến

**Đừng dùng retry topic làm mặc định.** Nó phá vỡ ordering, thường là một trong những lý do chọn Kafka. Nếu không cần ordering, hãy xem thêm [share group](./14-share-groups.md) hoặc một message queue như RabbitMQ.

| Domain | Retry topic có phù hợp? |
|---|---|
| Payment, inventory, ledger, state machine | **Không.** Ordering là invariant nghiệp vụ |
| Gửi email, push notification | Có. Event độc lập |
| Analytics, audit log | Có |
| CDC / outbox replication | **Không.** Thứ tự thay đổi là bản chất dữ liệu |

### Khi nào chấp nhận được

Chỉ khi thoả **cả ba**:

1. Event độc lập, không có invariant theo key
2. Lỗi tạm thời kéo dài hơn mức bạn chấp nhận cho partition đứng im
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
                    case HALF_OPEN, CLOSED -> {
                        container.resume();
                        log.info("Cho chạy lại để thử downstream");
                    }
                    default -> { }
                }
            });
    }
}
```

### Hai chỗ dễ sai

Đoạn code trên **chưa đủ**. Thiếu một trong hai phần sau thì hệ thống hỏng theo cách khó thấy.

**1. Circuit breaker phải tự chuyển sang `HALF_OPEN`.** Mặc định của Resilience4j là chờ *lời gọi kế tiếp* mới chuyển trạng thái. Nhưng consumer đã pause thì không còn lời gọi nào, nên circuit mở mãi và consumer dừng vĩnh viễn:

```yaml
resilience4j.circuitbreaker.instances.payment:
  wait-duration-in-open-state: 30s
  permitted-number-of-calls-in-half-open-state: 3
  automatic-transition-from-open-to-half-open-enabled: true   # mặc định false
```

**2. Lỗi `CallNotPermittedException` không được đi vào DLT.** `pause()` chỉ có tác dụng từ lần `poll()` sau. Record còn lại trong batch vẫn chạy, bị circuit chặn ngay, rồi hết lượt retry và bị đẩy sang DLT dù chẳng có lỗi gì:

```java
var handler = new DefaultErrorHandler(recoverer, backoff);
handler.setBackOffFunction((record, ex) -> {
    for (Throwable t = ex; t != null; t = t.getCause()) {
        if (t instanceof CallNotPermittedException) {
            // Circuit đang mở: giữ record lại, thử tới khi circuit đóng
            return new FixedBackOff(1_000L, FixedBackOff.UNLIMITED_ATTEMPTS);
        }
    }
    return null;   // lỗi khác: dùng backoff mặc định
});
```

Kết quả chạy thử: gửi 20 record, downstream hỏng 8 giây đầu rồi hồi phục.

| | Tự chuyển `HALF_OPEN` bật | Tắt (mặc định) |
|---|---|---|
| Record xử lý xong | 18 | **0** |
| Record vào DLT | 2 | 1 |
| Trạng thái cuối | `CLOSED`, đang chạy | `OPEN`, **pause mãi** |

Hai record vào DLT ở cột đầu là những record thực sự gọi downstream và nhận lỗi hết ba lần, gồm cả lần thăm dò lúc `HALF_OPEN`. Vẫn cần replay DLT sau sự cố. Nếu không chấp nhận được, cho lỗi "downstream không phản hồi" retry không giới hạn giống `CallNotPermittedException`, và chỉ đưa lỗi của chính dữ liệu vào DLT.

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
- Không mất dữ liệu, rất ít record vào DLT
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
3. **Một khoảng backoff dài hơn `max.poll.interval.ms`** — tự tạo rebalance.
4. **Không có jitter** — thundering herd đúng lúc downstream yếu nhất.
5. **DLQ không ai xem** — chỗ chôn dữ liệu.
6. **Replay mà consumer không idempotent** — biến sự cố mất dữ liệu thành sự cố dữ liệu sai.
7. **Dùng `@RetryableTopic` cho domain cần ordering** — bug ngầm, khó tái hiện.
8. **`CommonContainerStoppingErrorHandler` mà không có health check container** — container dừng nhưng pod vẫn xanh. Kiểm tra `isInExpectedState()`, xem [10 §9](./10-observability-va-runbook.md#9-case-production).
9. **Pause theo circuit breaker mà không bật tự chuyển `HALF_OPEN`** — consumer dừng vĩnh viễn.

---

## 8. Case production

### Uber: retry topic và dead letter queue cho phí bảo hiểm

**Bối cảnh.** Nhóm Insurance Engineering của Uber, bài viết tháng 2/2018. Chương trình Driver Injury Protection chạy ở hơn 200 thành phố, trừ phí theo quãng đường của từng chuyến. Mỗi chuyến cần hai việc độc lập: trừ tiền và ghi bản ghi báo cáo.

**Triệu chứng.** Retry ngay tại chỗ làm nghẽn cả batch: message không thể thành công lại là message chiếm nhiều thời gian nhất, còn offset không tiến (§2).

**Cách xử lý.**

- Consumer thất bại sau vài lần thì publish message sang retry topic của **riêng consumer group đó** rồi commit. "Thành công" được định nghĩa lại là *đã có kết luận*: xử lý xong, hoặc đã chuyển sang nơi khác.
- Có nhiều tầng retry topic, tầng sau chờ lâu hơn tầng trước. Hết tầng thì vào DLQ.
- DLQ có ba thao tác: **xem** (list), **xoá** (purge), **đưa lại** (merge). Đưa lại thì publish vào **retry topic đầu tiên**, không phải topic gốc, để không cản luồng đang chạy.
- Lỗi do code như null pointer vào thẳng DLQ, chỉ lỗi mạng mới retry.

**Áp vào hệ thống của bạn.**

- `@RetryableTopic` cho gần đúng kiến trúc này. Phần Spring **không** làm hộ là công cụ xem, xoá và đưa lại.
- Tách retry theo từng consumer group. Dùng chung thì việc báo cáo bị lỗi sẽ kéo theo trừ tiền lần nữa.
- Khi replay từ DLT, publish vào retry topic đầu tiên thay vì `original-topic` nếu topic gốc có nhiều group khác đang đọc.
- Theo dõi tỷ lệ message vào retry topic và DLT so với topic gốc.

**Giới hạn.** Chính bài gốc nêu hai điều kiện: nghiệp vụ phải chấp nhận xử lý sai thứ tự, và consumer phải idempotent. Họ cũng lưu ý số topic tăng nhanh khi có nhiều loại event.

Ba năm sau, một nhóm khác của Uber giải bài toán này ở tầng hạ tầng thay vì tạo thêm topic. Xem [14 §7](./14-share-groups.md#7-case-production).

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Uber: [Building Reliable Reprocessing and Dead Letter Queues with Apache Kafka](https://www.uber.com/en-US/blog/reliable-reprocessing/) (2018)
- Spring Kafka: [Handling Exceptions](https://docs.spring.io/spring-kafka/reference/kafka/annotation-error-handling.html) — `DefaultErrorHandler`, backoff, DLT
- Spring Kafka: [Non-Blocking Retries](https://docs.spring.io/spring-kafka/reference/retrytopic.html) — cách đặt tên và dùng lại retry topic
- Resilience4j: [CircuitBreaker](https://resilience4j.readme.io/docs/circuitbreaker) — `automaticTransitionFromOpenToHalfOpenEnabled`

➡️ Tiếp theo: [07 — Delivery semantics và idempotency](./07-delivery-semantics-va-idempotency.md)
