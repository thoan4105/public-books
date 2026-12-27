# 04 — Consumer side: nguồn gốc của ~80% sự cố

Đây là file dài nhất series, vì đây là nơi phần lớn incident thật sự xảy ra.

---

## 1. Rebalance loop do `max.poll.interval.ms` — kinh điển nhất

### Cơ chế

Consumer phải gọi `poll()` lại trong vòng `max.poll.interval.ms` (mặc định **300.000ms = 5 phút**). Nếu vượt quá, group coordinator coi consumer là chết, kick khỏi group, trigger rebalance.

Điều quan trọng: đây là **liveness check của main thread**, khác hoàn toàn với heartbeat. Xem [09](./09-rebalance-protocol.md) để hiểu rõ sự khác biệt.

### Vòng lặp chết

```
poll() trả về 500 records  (max.poll.records mặc định)
   → mỗi record gọi 1 API ngoài mất 1s
   → tổng 500s > 300s
   → coordinator kick consumer khỏi group
   → commit() ném CommitFailedException
   → rebalance
   → consumer (hoặc consumer khác) nhận lại đúng partition đó
   → đọc lại từ offset cũ vì chưa commit được
   → lặp vô hạn
```

### Vì sao đây là failure mode tệ nhất

Nó có **hai tác hại cùng lúc**:

1. **Không tiến bộ** — lag không giảm một đơn vị nào
2. **Duplicate side effect ra ngoài** — 400 record đầu đã gọi API thật, gửi email thật, trừ tiền thật, rồi bị xử lý lại từ đầu

Đây là lý do dấu hiệu "duplicate ở downstream + lag không giảm" gần như luôn luôn là rebalance loop.

Nhìn từ dashboard: CPU cao, log đầy, throughput = 0.

### Cách sửa, theo thứ tự ưu tiên

| Cách | Chi phí | Hiệu quả | Nhận xét |
|---|---|---|---|
| **1. Giảm `max.poll.records`** (500 → 50 → 10) | Rất thấp | Cao | Nên thử đầu tiên, luôn |
| 2. Tăng `max.poll.interval.ms` | Thấp | Che triệu chứng | Băng dán. Làm chậm phát hiện consumer chết thật |
| 3. Thêm timeout cho mọi lời gọi downstream | Trung bình | Cao | Sửa gốc rễ |
| 4. Tách xử lý sang thread pool | Cao | Cao nhưng dễ sai | Xem §6, rất dễ tạo ra loại C |

### Nguyên tắc thiết kế then chốt

> **Thời gian xử lý một batch phải là đại lượng có trần cứng.**

Mọi lời gọi ra ngoài trong listener bắt buộc phải có timeout. Một `RestTemplate` không set `readTimeout` là đủ để treo cả partition vô thời hạn.

```java
// Bắt buộc trong mọi HTTP client dùng trong listener
@Bean
RestClient paymentClient() {
    var factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(Duration.ofSeconds(2));
    factory.setReadTimeout(Duration.ofSeconds(5));
    return RestClient.builder().requestFactory(factory).build();
}
```

Công thức chọn `max.poll.records`:

```
max.poll.records × p99_processing_time_per_record  <  max.poll.interval.ms × 0.5
```

Dùng **p99** chứ không phải trung bình — rebalance được kích hoạt bởi trường hợp xấu nhất. Hệ số 0.5 là biên an toàn cho GC pause và jitter của downstream.

Ví dụ: p99 = 800ms, `max.poll.interval.ms` = 300.000
⇒ `max.poll.records < 300000 × 0.5 / 800 = 187` ⇒ chọn 100 cho tròn và an toàn.

---

## 2. Poison pill và head-of-line blocking

### Cơ chế

Một message không deserialize được (schema đổi, ai đó produce JSON vào topic Avro, message bị cắt) ⇒ exception xảy ra **trước cả khi vào listener** ⇒ offset không commit ⇒ poll lại chính message đó ⇒ lặp vĩnh viễn.

### Điểm chí mạng của thiết kế Kafka

So với RabbitMQ (nack một message, các message khác vẫn chảy), Kafka **không thể bỏ qua một message giữa chừng** mà không nhảy offset.

> Ordering guarantee trong partition đồng nghĩa với việc **một message lỗi chặn toàn bộ partition phía sau nó**.

Đây không phải "1 message không xử lý được", mà là "hàng triệu message phía sau bị chặn". Với topic 12 partition và key phân bố đều, một poison pill làm mất 1/12 throughput; với hot partition thì có thể mất 70%.

### Giải pháp bắt buộc — hai lớp

**Lớp 1: `ErrorHandlingDeserializer`** — biến lỗi parse thành một record bình thường có `DeserializationException` trong header, thay vì giết cả consumer.

```properties
spring.kafka.consumer.value-deserializer=org.springframework.kafka.support.serializer.ErrorHandlingDeserializer
spring.kafka.consumer.properties.spring.deserializer.value.delegate.class=io.confluent.kafka.serializers.KafkaAvroDeserializer
```

**Lớp 2: `DefaultErrorHandler` + DLQ + phân loại exception**

```java
@Bean
public DefaultErrorHandler errorHandler(KafkaTemplate<Object, Object> template) {

    var recoverer = new DeadLetterPublishingRecoverer(template,
        (record, ex) -> new TopicPartition(record.topic() + ".DLT", record.partition()));

    var backoff = new ExponentialBackOffWithMaxRetries(3);
    backoff.setInitialInterval(1_000L);
    backoff.setMultiplier(2.0);
    backoff.setMaxInterval(10_000L);

    var handler = new DefaultErrorHandler(recoverer, backoff);

    // Retry những lỗi này là vô ích → đẩy DLQ ngay
    handler.addNotRetryableExceptions(
        DeserializationException.class,
        MethodArgumentNotValidException.class,
        ConversionException.class,
        IllegalArgumentException.class);

    // Những lỗi thoáng qua → nên retry
    handler.addRetryableExceptions(
        SocketTimeoutException.class,
        CannotAcquireLockException.class,
        TransientDataAccessException.class);

    handler.setLogLevel(KafkaException.Level.WARN);
    return handler;
}
```

### Vì sao phân loại exception là điểm thiết kế then chốt

| Loại lỗi | Retry có ích? | Hậu quả nếu làm sai |
|---|---|---|
| `ValidationException`, schema sai | **Không** — dữ liệu sẽ không tự đúng | Nghẽn partition vô ích, đốt CPU |
| `SocketTimeoutException`, DB tạm mất | **Có** — sẽ tự khỏi | Nếu không retry ⇒ mất dữ liệu không cần thiết |
| `OptimisticLockException` | **Có**, nhưng cần jitter | Retry đồng loạt ⇒ thundering herd |

Không phân loại mà retry tất cả = kết hợp cái tệ nhất của cả hai.

### Bẫy: backoff tự tạo ra rebalance

`DefaultErrorHandler` retry **blocking trong listener thread**. Nếu tổng thời gian backoff vượt `max.poll.interval.ms`, bạn tự tạo ra vấn đề ở §1.

Ràng buộc phải kiểm tra:

```
maxRetries × maxInterval + (max.poll.records × p99)  <  max.poll.interval.ms
```

Từ Spring Kafka 2.9+, container tự động `pause()` trong lúc backoff dài để tránh bị kick — nhưng đừng phụ thuộc vào cơ chế này mà không hiểu nó.

---

## 3. Số consumer > số partition

Partition là **đơn vị parallelism nhỏ nhất** của Kafka. Trong một consumer group, mỗi partition được gán cho đúng một consumer.

12 pod cho topic 6 partition ⇒ 6 pod **idle hoàn toàn**. Scale out không giúp gì, chỉ tốn tiền và tăng chi phí rebalance (nhiều member hơn ⇒ rebalance lâu hơn).

### Vì sao không cứ tăng partition cho nhiều?

| Chi phí của việc tăng partition | Giải thích |
|---|---|
| **Không thể giảm** | Quyết định một chiều |
| **Hỏng ordering theo key** | `hash(key) % N` đổi khi N đổi ⇒ message cùng key rơi partition khác |
| Tăng file handle, memory trên broker | Mỗi partition = vài file segment + index |
| Tăng thời gian leader election | Controller phải xử lý nhiều partition hơn khi broker chết |
| Tăng end-to-end latency | Batch nhỏ hơn trên mỗi partition |

Đây là **quyết định kiến trúc một chiều** — phải tính dư ngay từ đầu. Quy tắc thực dụng: ước lượng throughput đỉnh trong 2 năm tới, chia cho throughput của 1 consumer thread, rồi nhân 2.

### Về `concurrency` trong Spring Kafka

```yaml
spring.kafka.listener.concurrency: 3
```

Con số này là **số listener container con trên mỗi instance app**, mỗi cái có một `KafkaConsumer` riêng.

Ràng buộc thực tế:

```
tổng_thread = số_pod × concurrency  ≤  số_partition
```

Vượt quá ⇒ thread thừa idle vĩnh viễn, tốn memory, và gây hiểu nhầm nghiêm trọng khi đọc thread dump lúc incident.

---

## 4. Partition skew — hot partition

Key phân bố lệch (dùng `tenantId` mà 1 tenant chiếm 70% traffic) ⇒ 1 partition ngập, 11 partition rảnh.

Lag **tổng** nhìn có vẻ chấp nhận được, nhưng có message chờ hàng giờ trong partition nóng.

### Hệ quả vận hành

- Alert dựa trên lag trung bình sẽ **không bao giờ kêu**
- Scale out vô ích: partition nóng vẫn chỉ có 1 consumer xử lý
- SLA bị vi phạm cho đúng khách hàng lớn nhất

### Cách phát hiện

Luôn monitor `records-lag-max` (theo partition), **không phải** `records-lag-avg`.

```bash
kafka-consumer-groups.sh --bootstrap-server $BS --describe --group $G \
  | sort -k6 -n -r | head -10
```

### Cách xử lý

| Cách | Cơ chế | Đánh đổi |
|---|---|---|
| Composite key | `tenantId + ":" + orderId` | Mất ordering theo tenant, giữ ordering theo order |
| Custom partitioner | Tách tenant lớn ra partition riêng | Phức tạp, cần rebalance thủ công khi tenant đổi |
| Tách topic riêng cho tenant lớn | Cách ly hoàn toàn | Vận hành nhiều topic hơn |

Câu hỏi phải trả lời trước: **đơn vị ordering thật sự mà nghiệp vụ cần là gì?** Rất nhiều hệ thống dùng `tenantId` làm key trong khi thực ra chỉ cần ordering theo `orderId`.

---

## 5. Consumer container đã chết mà không ai biết

### Các nguyên nhân

- `CommonContainerStoppingErrorHandler` được dùng → hết retry → container stop
- Uncaught `Error` (OOM, `NoClassDefFoundError`, `StackOverflowError`) trong listener thread
- `@KafkaListener(autoStartup = "false")` còn sót từ config môi trường test
- `TopicAuthorizationException` liên tục (token/cert hết hạn) — container sống nhưng không đọc được gì

Điểm chung: **pod vẫn "healthy"** với k8s vì `/actuator/health` vẫn trả 200. Liveness probe không biết gì về Kafka.

### Fix: đưa trạng thái container vào health check

```java
@Component
@RequiredArgsConstructor
public class KafkaListenerHealthIndicator implements HealthIndicator {

    private final KafkaListenerEndpointRegistry registry;

    @Override
    public Health health() {
        var stopped = registry.getListenerContainers().stream()
            .filter(c -> !c.isRunning())
            .map(MessageListenerContainer::getListenerId)
            .toList();

        return stopped.isEmpty()
            ? Health.up().build()
            : Health.down().withDetail("stoppedListeners", stopped).build();
    }
}
```

Bổ sung mạnh hơn — kiểm tra **thời điểm poll gần nhất**, bắt được cả trường hợp container "running" nhưng bị treo:

```java
long secondsSinceLastPoll = registry.getListenerContainers().stream()
    .mapToLong(c -> (System.currentTimeMillis()
        - ((ConcurrentMessageListenerContainer<?,?>) c).getLastPollTime()) / 1000)
    .max().orElse(0);

if (secondsSinceLastPoll > 120) {
    return Health.down().withDetail("lastPollSecondsAgo", secondsSinceLastPoll).build();
}
```

Cẩn thận: đưa cái này vào **liveness** probe nghĩa là mọi sự cố Kafka sẽ gây restart hàng loạt pod. Thường nên đặt ở **readiness** hoặc một endpoint riêng dùng cho alert, không dùng cho auto-restart.

---

## 6. Offload sang thread pool sai cách → mất message thật (loại C)

```java
// SAI NGHIÊM TRỌNG
@KafkaListener(topics = "orders")
public void listen(Order order) {
    executor.submit(() -> process(order));
}
```

Offset commit khi listener return, nhưng công việc còn trong queue. `SIGTERM` ⇒ queue bốc hơi ⇒ **message mất vĩnh viễn, lag = 0, không log lỗi nào**.

### Cách làm đúng nếu thật sự cần song song

```java
@KafkaListener(topics = "orders", batch = "true")
public void listen(List<ConsumerRecord<String, Order>> records, Acknowledgment ack) {

    // Shard theo key để giữ ordering trong cùng aggregate
    Map<Integer, List<ConsumerRecord<String, Order>>> shards = records.stream()
        .collect(Collectors.groupingBy(r -> Math.abs(r.key().hashCode()) % PARALLELISM));

    List<CompletableFuture<Void>> futures = shards.values().stream()
        .map(shard -> CompletableFuture.runAsync(
            () -> shard.forEach(r -> process(r.value())), executor))
        .toList();

    // Chặn tới khi xong — vẫn nằm trong ngân sách max.poll.interval.ms
    CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
        .orTimeout(30, TimeUnit.SECONDS)
        .join();

    ack.acknowledge();
}
```

Hai chi tiết quan trọng:

1. **`.join()` là bắt buộc** — nó biến việc offload thành một cách tăng throughput mà vẫn giữ đúng ngữ nghĩa commit. Không có nó, bạn quay lại lỗi loại C.
2. **Shard theo `key.hashCode()`** — nếu chỉ `parallelStream()` bừa thì mất ordering trong cùng aggregate, sinh bug kiểu `OrderUpdated` chạy trước `OrderCreated`.

### Khi nào offload thật sự đáng?

Chỉ khi bottleneck là **I/O wait**, không phải CPU. Nếu listener chỉ ghi DB, tăng `concurrency` của container (mỗi container một consumer riêng) đơn giản và an toàn hơn nhiều so với tự quản thread pool.

Cân nhắc: nếu đang dùng JDK 21+, virtual thread làm phương án offload rẻ hơn đáng kể — nhưng vẫn phải `.join()`, và vẫn phải cẩn thận với connection pool (virtual thread không làm DB pool to ra).

---

## 7. `enable.auto.commit=true`

Auto-commit chạy theo timer bên trong `poll()`, **hoàn toàn không biết business logic đã xong hay chưa**.

```
enable.auto.commit=true
auto.commit.interval.ms=5000
```

Kịch bản mất dữ liệu chi tiết đã phân tích ở [01 §4](./01-phan-loai-failure-modes.md).

Production nghiêm túc: **luôn `enable.auto.commit=false`**.

Với Spring Kafka, chọn `AckMode`:

| AckMode | Commit khi nào | Dùng khi |
|---|---|---|
| `BATCH` (mặc định) | Sau khi cả batch xử lý xong | Mặc định tốt cho hầu hết trường hợp |
| `RECORD` | Sau mỗi record | Giảm duplicate khi crash, nhưng tốn I/O commit |
| `MANUAL` | Khi gọi `ack.acknowledge()`, commit ở cuối batch | Cần kiểm soát chi tiết |
| `MANUAL_IMMEDIATE` | Commit ngay khi gọi `acknowledge()` | Batch dài, muốn checkpoint giữa chừng |
| `TIME` / `COUNT` | Theo ngưỡng | Throughput cao, chấp nhận duplicate nhiều hơn |

Đánh đổi cốt lõi: **commit thường xuyên hơn ⇒ ít duplicate hơn khi crash, nhưng tốn nhiều request tới coordinator hơn.** Với topic throughput cao, `RECORD` có thể làm coordinator thành bottleneck.

---

## 8. GC pause và OOMKilled → rebalance storm

Full GC 20s vượt `session.timeout.ms` ⇒ heartbeat thread không gửi kịp ⇒ bị kick ⇒ rebalance.

Trên k8s, pod bị OOMKilled restart liên tục tạo **rebalance storm**: mỗi lần join/leave là một rebalance, và với `RangeAssignor` (eager) thì **toàn bộ group ngừng xử lý** trong suốt thời gian rebalance.

Giảm nhẹ:

```yaml
partition.assignment.strategy: org.apache.kafka.clients.consumer.CooperativeStickyAssignor
group.instance.id: ${HOSTNAME}     # static membership, cần StatefulSet
```

Và ở tầng JVM/k8s:

```yaml
# Kafka client dùng nhiều direct buffer (off-heap) → phải chừa chỗ
env:
  - name: JAVA_TOOL_OPTIONS
    value: "-XX:MaxRAMPercentage=70 -XX:+UseG1GC -XX:MaxGCPauseMillis=200"
resources:
  limits:
    memory: 2Gi
```

Lỗi hay gặp: set `-Xmx2g` với memory limit 2Gi ⇒ off-heap tràn ⇒ OOMKilled bởi kernel, **không có heap dump, không có OutOfMemoryError trong log**. Dùng `MaxRAMPercentage` thay vì `-Xmx` cố định.

Chi tiết rebalance ở [09](./09-rebalance-protocol.md).

---

## 9. Xác thực hết hạn — lỗi im lặng kéo dài

- SASL/OAUTHBEARER token expired
- mTLS certificate hết hạn
- ACL bị đổi khi migrate cluster

Consumer log `TopicAuthorizationException` liên tục nhưng **không chết**, client cứ retry mãi. Lag tăng đều, không có gì "sập", health check xanh.

Cách bắt: alert trên log pattern `TopicAuthorizationException` / `SaslAuthenticationException`, và theo dõi metric `last_poll_seconds_ago`.

---

## 10. Bảng tổng hợp consumer-side

| Vấn đề | Dấu hiệu | Fix chính |
|---|---|---|
| Rebalance loop | `CONSUMER-ID` đổi liên tục, duplicate downstream | Giảm `max.poll.records`, timeout downstream |
| Poison pill | Log lặp cùng offset + exception | `ErrorHandlingDeserializer` + DLQ |
| Thừa consumer | Pod idle, lag không giảm | Đếm lại partition |
| Hot partition | `records-lag-max` >> `avg` | Đổi key / tách topic |
| Container chết | `CONSUMER-ID` rỗng, pod healthy | Health indicator cho listener |
| Offload sai | Lag = 0 nhưng thiếu dữ liệu | `.join()` trước khi ack |
| Auto-commit | Mất dữ liệu khi crash | `enable.auto.commit=false` |
| GC / OOM | Rebalance storm | `MaxRAMPercentage`, cooperative, static membership |
| Auth hết hạn | Lag tăng, log lặp, không sập | Alert theo exception type |

---

➡️ Tiếp theo: [05 — Downstream và hạ tầng](./05-downstream-va-ha-tang.md)
