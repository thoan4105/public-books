# 04 — Consumer side: nguồn gốc của phần lớn sự cố

Service đẩy giá khách sạn của trivago bị lag kéo dài, đã qua 19 sự cố P1. CPU chỉ khoảng 10%. Số pod đã bằng số partition nên thêm pod không còn tác dụng. JFR cho thấy gần như mọi thread đều rảnh, không pool nào báo đầy. Mỗi lần sửa một chỗ thì lag vẫn y nguyên.

Hệ thống không thiếu tài nguyên, vậy nó đang chờ cái gì? Lời giải ở [§10](#10-case-production). Các mục trước đó là những cơ chế cần biết để tự tìm ra.

!!! info "Phiên bản"
    Đối chiếu với tài liệu Kafka 4.3 và Spring Kafka 4.x ngày 2026-12-28. Bài viết theo rebalance protocol `classic`, vẫn là mặc định của client. Khi đặt `group.protocol=consumer` (KIP-848), client không dùng `session.timeout.ms` và `heartbeat.interval.ms` nữa mà theo cấu hình ở broker; `max.poll.interval.ms` vẫn có hiệu lực.

---

## 1. Rebalance loop do `max.poll.interval.ms` — kinh điển nhất

### Cơ chế

Consumer phải gọi `poll()` lại trong vòng `max.poll.interval.ms` (mặc định **300.000ms = 5 phút**). Nếu vượt quá, heartbeat thread ở phía client nhận ra main thread đã đứng, chủ động gửi `LeaveGroup`, và group rebalance. Consumer dùng static membership thì khác: nó chỉ ngừng heartbeat, partition được gán lại sau khi hết `session.timeout.ms`.

Điều quan trọng: đây là **liveness check của main thread**, khác hoàn toàn với heartbeat. Xem [09](./09-rebalance-protocol.md) để hiểu rõ sự khác biệt.

### Vòng lặp chết

```
poll() trả về 500 records  (max.poll.records mặc định)
   → mỗi record gọi 1 API ngoài mất 1s
   → tổng 500s > 300s
   → consumer bị loại khỏi group, nhưng listener vẫn chạy tiếp hết batch
   → commit() thất bại
   → rebalance
   → consumer (hoặc consumer khác) nhận lại đúng partition đó
   → đọc lại từ offset cũ vì chưa commit được
   → lặp vô hạn
```

### Vì sao đây là failure mode tệ nhất

Nó có **hai tác hại cùng lúc**:

1. **Không tiến bộ** — lag không giảm một đơn vị nào
2. **Duplicate side effect ra ngoài** — cả 500 record đều đã gọi API thật, gửi email thật, trừ tiền thật, rồi bị xử lý lại từ đầu

Có thể tái hiện dễ dàng: đưa 5 record vào topic, mỗi record xử lý 1,5 giây, đặt `max.poll.interval.ms=3000`. Chạy thử với Spring Kafka 4.x và Kafka nhúng, sau 25 giây listener đã xử lý **17 lượt cho 5 record** mà group **chưa commit được offset nào**.

Đây là lý do dấu hiệu "duplicate ở downstream + lag không giảm" gần như luôn luôn là rebalance loop.

Nhìn từ dashboard: consumer vẫn bận, nhưng committed offset đứng yên. Trong log, tìm dòng WARN `consumer poll timeout has expired`. Đừng chỉ tìm `CommitFailedException`: chạy thử với Spring Kafka 4.2 ở mức log mặc định, exception đó **không xuất hiện lần nào**. Tự tái hiện ở [lab 1](./15-lab.md).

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

`DefaultErrorHandler` mặc định **ngủ ngay trên listener thread** trong lúc backoff. Nhưng sau mỗi lần thất bại nó seek lại và container gọi `poll()` tiếp, nên thứ phải so với `max.poll.interval.ms` là **một** khoảng backoff, không phải tổng các khoảng:

```
thời gian xử lý batch + khoảng backoff dài nhất  <  max.poll.interval.ms
```

Kiểm chứng: 4 lần backoff, mỗi lần 3 giây (tổng 12 giây) với `max.poll.interval.ms=5000` không gây rebalance nào.

Nếu cần một khoảng chờ dài hơn `max.poll.interval.ms`, truyền `ContainerPausingBackOffHandler` vào error handler (từ Spring Kafka 2.9). Nó pause container và vẫn poll trong lúc chờ. Đây là lựa chọn phải tự bật, container không tự làm.

Tổng thời gian backoff vẫn quan trọng vì lý do khác: suốt thời gian đó, các record phía sau trong partition phải đứng đợi.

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

- `CommonContainerStoppingErrorHandler` được dùng → container stop ngay ở lỗi đầu tiên, không retry
- Uncaught `Error` (OOM, `NoClassDefFoundError`, `StackOverflowError`) trong listener thread
- `@KafkaListener(autoStartup = "false")` còn sót từ config môi trường test
- Lỗi xác thực hoặc phân quyền: mặc định Spring Kafka coi là lỗi chết và dừng container, xem §9

Điểm chung: **pod vẫn "healthy"** với k8s vì `/actuator/health` vẫn trả 200. Liveness probe không biết gì về Kafka.

### Fix: đưa trạng thái container vào health check

Mức tối thiểu là hỏi container:

```java
var stopped = registry.getListenerContainers().stream()
    .filter(c -> !c.isRunning() || !c.isInExpectedState())
    .map(MessageListenerContainer::getListenerId)
    .toList();
```

`isRunning()` bắt được listener bị quên `autoStartup=false`. `isInExpectedState()` trả về `false` khi container dừng vì lỗi.

Cách này **không** bắt được consumer còn chạy nhưng bị treo: lúc đó cả hai vẫn trả về `true`. Muốn bắt trường hợp này phải kiểm tra offset có tiến không. Code hoàn chỉnh, cùng sự cố Cloudflare gặp khi làm việc này, nằm ở [10 §9](./10-observability-va-runbook.md#9-case-production).

Cẩn thận: đưa các kiểm tra này vào **liveness** probe nghĩa là một sự cố Kafka có thể gây restart hàng loạt pod, và mỗi restart lại là một rebalance. Nên bắt đầu bằng một endpoint riêng dùng cho alert.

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
// Cần spring.kafka.listener.ack-mode=manual để nhận được Acknowledgment
@KafkaListener(topics = "orders", batch = "true")
public void listen(List<ConsumerRecord<String, Order>> records, Acknowledgment ack) {

    // Shard theo key để giữ ordering trong cùng aggregate
    Map<Integer, List<ConsumerRecord<String, Order>>> shards = records.stream()
        .collect(Collectors.groupingBy(r -> Math.floorMod(Objects.hashCode(r.key()), PARALLELISM)));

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

Ba chi tiết quan trọng:

1. **`.join()` là bắt buộc** — nó biến việc offload thành một cách tăng throughput mà vẫn giữ đúng ngữ nghĩa commit. Không có nó, bạn quay lại lỗi loại C.
2. **Shard theo `key.hashCode()`** — nếu chỉ `parallelStream()` bừa thì mất ordering trong cùng aggregate, sinh bug kiểu `OrderUpdated` chạy trước `OrderCreated`. Dùng `floorMod` vì `Math.abs(Integer.MIN_VALUE)` vẫn là số âm.
3. **`orTimeout` không dừng công việc đang chạy** — nó chỉ làm `join()` ném exception. Batch sẽ được giao lại trong khi task cũ có thể vẫn chạy, nên từng lời gọi bên trong vẫn phải có timeout riêng và xử lý phải idempotent.

### Khi nào offload thật sự đáng?

Chỉ khi bottleneck là **I/O wait**, không phải CPU. Nếu listener chỉ ghi DB, tăng `concurrency` của container (mỗi container một consumer riêng) đơn giản và an toàn hơn nhiều so với tự quản thread pool.

Cân nhắc: nếu đang dùng JDK 21+, virtual thread làm phương án offload rẻ hơn đáng kể — nhưng vẫn phải `.join()`, và vẫn phải cẩn thận với connection pool (virtual thread không làm DB pool to ra).

---

## 7. `enable.auto.commit=true`

Auto-commit chạy bên trong `poll()` và `close()`, commit vị trí của những record đã trả về, **không biết business logic đã xong hay chưa**. Vòng lặp một thread xử lý hết batch rồi mới `poll()` thì vẫn an toàn; mất dữ liệu khi xử lý bất đồng bộ, hoặc khi đóng consumer lúc batch còn dở.

```
enable.auto.commit=true
auto.commit.interval.ms=5000
```

Ba tình huống đã chạy thử nằm ở [01 §4](./01-phan-loai-failure-modes.md).

Nên dùng **`enable.auto.commit=false`**. Spring Kafka đã đặt sẵn như vậy khi bạn không cấu hình gì.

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

GC pause dài hơn `session.timeout.ms` (mặc định **45 giây** từ Kafka 3.0, trước đó là 10 giây) ⇒ heartbeat thread không gửi kịp ⇒ bị kick ⇒ rebalance.

Trên k8s, pod bị OOMKilled restart liên tục tạo **rebalance storm**: mỗi lần join/leave là một rebalance, và với `RangeAssignor` (eager) thì **toàn bộ group ngừng xử lý** trong suốt thời gian rebalance.

Giảm nhẹ:

```yaml
partition.assignment.strategy: org.apache.kafka.clients.consumer.CooperativeStickyAssignor
group.instance.id: ${HOSTNAME}     # static membership, cần StatefulSet
```

Khi `concurrency` > 1, Spring Kafka tự thêm hậu tố cho từng consumer nên `group.instance.id` không bị trùng trong cùng một pod.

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

Triệu chứng phụ thuộc vào cấu hình container của Spring Kafka:

| `authExceptionRetryInterval` | Hành vi | Nhìn từ ngoài |
|---|---|---|
| `null` (**mặc định**) | Log lỗi một lần rồi **dừng container** | `CONSUMER-ID` rỗng, pod vẫn healthy, log im lặng |
| Có giá trị, ví dụ 30s | Log lỗi và thử lại mãi | Lag tăng đều, log lặp, không có gì "sập" |

Với mặc định, cấp lại quyền xong consumer **vẫn không tự chạy lại**, phải restart. Nếu lỗi quyền ở hệ thống của bạn thường là tạm thời, đặt `authExceptionRetryInterval`:

```java
factory.getContainerProperties().setAuthExceptionRetryInterval(Duration.ofSeconds(30));
```

Cách bắt: health check trạng thái container ở §5, cộng alert trên log `TopicAuthorizationException` / `SaslAuthenticationException`.

---

## 10. Case production

### 10.1 trivago: đủ pod, CPU rảnh, lag vẫn tăng

**Bối cảnh.** Service `PSE-kafka` đọc message giá khách sạn và đẩy sang một dịch vụ quảng cáo bên ngoài. Giá có hạn dùng, nên lag cao nghĩa là đẩy đi giá đã hết hạn. Bài viết công bố tháng 6/2026.

**Triệu chứng.** Lag cao, CPU khoảng 10%, pod mất khoảng 60 giây để khởi động. Có lúc khoảng cách giữa hai lần `poll()` vượt `max.poll.interval.ms` và consumer bị loại khỏi group (§1). Trước đó, mỗi lần có P1 họ thêm pod và vấn đề tạm biến mất, cho tới khi số pod chạm số partition (§3).

**Cơ chế.** Ba giới hạn chồng lên nhau, đều là *chờ* chứ không phải *tính toán*:

1. Consumer tự viết chỉ commit khi gọi `poll()`. Xử lý chậm thì `poll()` chậm, kéo commit chậm theo.
2. Một đoạn `delayElement` giữ message tới khi đủ 75 giây tuổi để chờ hệ thống khác chuẩn bị dữ liệu. Nó không chặn thread, nhưng vẫn chiếm chỗ trong `flatMap`, vốn mặc định cho 256 phần tử chạy đồng thời. Trần là 256 / 75 ≈ 3,4 message/giây cho mỗi luồng `flatMap` khi message còn mới.
3. Pool gọi gRPC có 15 thread, trong khi server trả lời trung bình 7 giây, tối đa 30 giây. Nếu mỗi thread giữ trọn một lời gọi thì trần khoảng 15 / 7 ≈ 2 lời gọi/giây.

(Hai phép chia trên là tính lại từ số liệu trong bài.) Gỡ một giới hạn thì giới hạn kế tiếp lộ ra, nên thử từng cách riêng lẻ đều thấy "không có tác dụng".

**Cách xử lý.** Chuyển sang reactor-kafka, bỏ hẳn đoạn chờ bằng cách thêm cờ `IsFinished` vào message, và tăng pool gRPC. Kết quả: từ 60 xuống 6 pod, chi phí triển khai giảm 83%, khởi động còn khoảng 10 giây, cảnh báo P1 về lag không quay lại. Trong môi trường test, với thông số đẩy cao hơn production, service đạt 8.000 message/giây.

**Áp vào hệ thống của bạn.** CPU thấp mà lag tăng thì đi tìm chỗ chờ trước khi thêm pod. Với mỗi pool hoặc giới hạn đồng thời trong listener, tính:

```
số việc đồng thời cần có = throughput mong muốn × latency trung bình
```

Ví dụ cần 50 lời gọi/giây, mỗi lời gọi 200ms ⇒ cần 10 chỗ. Pool nhỏ hơn con số này là nút thắt, dù CPU đang rảnh. Rà theo danh sách:

- Connection pool của HTTP client, DB, gRPC mà listener dùng tới
- `concurrency` của `flatMap`, semaphore, bulkhead
- `Thread.sleep`, `delayElement` hoặc retry có backoff nằm trong luồng xử lý
- Metric `time-between-poll-max`: tiến gần `max.poll.interval.ms` là sắp rơi vào §1

**Giới hạn.** Consumer của họ là bản tự viết trên codebase reactive, nên nguyên nhân thứ nhất không xảy ra với `@KafkaListener` thông thường. Số pod giảm 90% nhưng chi phí giảm 83%; bài gốc không giải thích phần chênh.

### 10.2 Grab: autoscaler làm lệch partition

**Bối cảnh.** Nền tảng xử lý stream của Grab chạy các consumer viết bằng Go trên Kubernetes, phục vụ gần 400 tỷ event mỗi tuần. Bài viết năm 2020.

**Triệu chứng.** Pod nhận tải không đều, dù dữ liệu trong Kafka chia khá đều giữa các partition. Tài nguyên khai báo dư nhiều so với mức dùng.

**Cơ chế.** HPA đổi số pod theo CPU và bộ nhớ, không biết gì về partition. Mỗi partition chỉ thuộc một consumer (§3), nên khi số pod không chia hết số partition, sẽ có pod gánh nhiều hơn. Ví dụ 12 partition trên 5 pod: hai pod giữ 3 partition, ba pod giữ 2, tức chênh 50%.

**Cách xử lý.** Cố định số pod **bằng số partition**, đọc số này từ Kafka lúc deploy, rồi để VPA chỉnh CPU và bộ nhớ của từng pod. Họ ghi nhận mức giảm khoảng 45% khi so tài nguyên dùng với tài nguyên yêu cầu.

**Áp vào hệ thống của bạn.**

- Chọn `số_pod × concurrency` là **ước số** của số partition. Với 12 partition: 2, 3, 4, 6 hoặc 12 thread.
- Nếu vẫn cần autoscale ngang, chỉ cho nhảy giữa các ước số đó, và scale theo lag thay vì CPU. Case trivago cho thấy CPU có thể thấp đúng lúc lag cao.
- Kiểm tra chế độ cập nhật của VPA. Chế độ nào tạo lại pod thì mỗi lần chỉnh là một lần rebalance.

**Giới hạn.** VPA dựa trên xu hướng tải trong một khoảng thời gian, chính Grab ghi nhận nó không phản ứng với thay đổi nhanh. Đặt pod bằng partition cũng nghĩa là **không còn đường scale ngang**, đúng vị trí trivago bị kẹt. Cách này chỉ chia đều *số lượng* partition, không sửa được hot partition ở §4.

---

## 11. Bảng tổng hợp consumer-side

| Vấn đề | Dấu hiệu | Fix chính |
|---|---|---|
| Rebalance loop | `CONSUMER-ID` đổi liên tục, duplicate downstream | Giảm `max.poll.records`, timeout downstream |
| Poison pill | Log lặp cùng offset + exception | `ErrorHandlingDeserializer` + DLQ |
| Thừa consumer | Pod idle, lag không giảm | Đếm lại partition |
| Hot partition | `records-lag-max` >> `avg` | Đổi key / tách topic |
| Container chết | `CONSUMER-ID` rỗng, pod healthy | Health indicator cho listener |
| Offload sai | Lag = 0 nhưng thiếu dữ liệu | `.join()` trước khi ack |
| Auto-commit + xử lý bất đồng bộ | Mất dữ liệu khi crash | `enable.auto.commit=false` |
| GC / OOM | Rebalance storm | `MaxRAMPercentage`, cooperative, static membership |
| Auth hết hạn | Mặc định container dừng hẳn, pod vẫn healthy | Health check container, alert theo exception type |
| Chờ I/O trong listener | CPU thấp, lag tăng, thêm pod không giúp | Tính số việc đồng thời cần có, nới pool, bỏ đoạn chờ |
| Autoscale lệch | Lag dồn vào vài pod sau khi scale | Số thread là ước số của số partition |

---

## Nguồn tham khảo

Truy cập ngày 2026-12-27 và 2026-12-28.

- trivago: [How We Cut Kafka Consumer Deployment Costs by 83%](https://tech.trivago.com/post/2026-06-12-how-we-cut-kafka-consumer-deployment-costs-by-83)
- Grab: [Optimally Scaling Kafka Consumer Applications](https://engineering.grab.com/optimally-scaling-kafka-consumer-applications)
- Apache Kafka 4.3: [Consumer configs](https://kafka.apache.org/43/configuration/consumer-configs/) — giá trị mặc định và hành vi các timeout
- [KIP-735](https://cwiki.apache.org/confluence/display/KAFKA/KIP-735%3A+Increase+default+consumer+session+timeout) — vì sao `session.timeout.ms` tăng từ 10 lên 45 giây
- Spring Kafka: [Handling Exceptions](https://docs.spring.io/spring-kafka/reference/kafka/annotation-error-handling.html) — backoff và các exception mặc định không retry
- Spring Kafka: [Container properties](https://docs.spring.io/spring-kafka/reference/kafka/container-props.html) — `authExceptionRetryInterval`

Hai kết quả chạy thử ở §1 và §2 đo bằng Spring Boot 4 với Kafka nhúng trên một máy. Chúng minh hoạ cơ chế, không phải số đo hiệu năng.

➡️ Tiếp theo: [05 — Downstream và hạ tầng](./05-downstream-va-ha-tang.md)
