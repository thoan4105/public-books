# 11 — Config reference cho production

Mọi con số dưới đây đều kèm **lý do**. Đừng copy mà không hiểu — cấu hình đúng phụ thuộc vào workload của bạn.

!!! info "Phiên bản"
    Giá trị mặc định đối chiếu với tài liệu Kafka 4.4 ngày 2026-12-28. Cột "nên đổi thành" là khuyến nghị khởi điểm của bài này, không phải của Apache Kafka.

---

## 1. Producer

```properties
# === Durability ===
acks=all
enable.idempotence=true
max.in.flight.requests.per.connection=5

# === Timeout ===
delivery.timeout.ms=120000
request.timeout.ms=30000
max.block.ms=5000

# === Throughput ===
linger.ms=10
batch.size=32768
compression.type=lz4

# === Buffer ===
buffer.memory=67108864
```

| Config | Vì sao giá trị này |
|---|---|
| `acks=all` | Chỉ ACK khi đủ ISR ghi. Bắt buộc với dữ liệu quan trọng |
| `enable.idempotence=true` | Chống duplicate do network retry. Mặc định từ 3.0, nhưng **tự tắt trong im lặng** nếu bạn đặt `acks` khác `all`, nên cứ ghi rõ ra |
| `max.in.flight=5` | Trần khi bật idempotence để vẫn giữ ordering. Cao hơn ⇒ mất ordering khi retry |
| `max.block.ms=5000` | Fail-fast khi buffer đầy, tránh kéo sập API. Mặc định 60s là quá dài |
| `linger.ms=10` | Mặc định là 5 từ Kafka 4.0 (trước đó là 0). Tăng để batch lớn hơn; chỉ hạ về 0 khi đã đo và thấy có lợi |
| `compression.type=lz4` | Nhẹ CPU, hợp làm điểm khởi đầu. `zstd` thường nén tốt hơn nhưng tốn CPU hơn; đo trên payload thật |

**Kèm theo ở phía broker/topic:**

```properties
min.insync.replicas=2
replication.factor=3
unclean.leader.election.enable=false
```

---

## 2. Consumer

```yaml
spring:
  kafka:
    consumer:
      enable-auto-commit: false
      auto-offset-reset: earliest
      max-poll-records: 50
      isolation-level: read_committed
      properties:
        max.poll.interval.ms: 300000
        session.timeout.ms: 45000
        heartbeat.interval.ms: 3000
        fetch.min.bytes: 1
        fetch.max.wait.ms: 500
        partition.assignment.strategy: >
          org.apache.kafka.clients.consumer.CooperativeStickyAssignor
        group.instance.id: ${HOSTNAME}      # chỉ khi tên pod ổn định (StatefulSet)
    listener:
      ack-mode: BATCH
      concurrency: 3
      missing-topics-fatal: false
```

Khối trên dành cho protocol `classic`. Với broker và client 4.x, dùng protocol mới thì **bỏ** ba dòng `session.timeout.ms`, `heartbeat.interval.ms`, `partition.assignment.strategy` và thêm một dòng:

```yaml
        group.protocol: consumer      # xem bài 09 §5
```

### Cách suy ra `max.poll.records`

```
max.poll.records × p99_processing_per_record  <  max.poll.interval.ms × 0.5
```

Ví dụ: p99 = 800ms ⇒ `< 300000 × 0.5 / 800 = 187` ⇒ chọn **100** hoặc **50**.

Dùng **p99** vì rebalance được kích hoạt bởi trường hợp xấu nhất. Hệ số 0.5 là biên cho GC pause và jitter downstream.

### Cách suy ra `concurrency`

```
số_pod × concurrency  ≤  số_partition
```

Vượt quá = thread idle vĩnh viễn. Và nhớ kiểm tra ràng buộc downstream:

```
số_pod × concurrency  ≤  hikari.maximum-pool-size × số_pod
⇒ concurrency ≤ hikari.maximum-pool-size
```

### `auto-offset-reset`: earliest hay none?

| Giá trị | Khi nào |
|---|---|
| `earliest` | Mặc định an toàn. Chấp nhận xử lý lại (cần idempotency) |
| `none` | **Topic quan trọng.** Fail loud thay vì mất im lặng. Cần alert |
| `latest` | Chỉ dữ liệu vứt bỏ được: metrics, telemetry, heartbeat |

Xem [03 §2](./03-broker-side.md) để hiểu vì sao `latest` nguy hiểm.

### `isolation-level`

Chỉ đặt `read_committed` khi **thật sự** có producer dùng transaction. Nếu không, bạn nhận rủi ro hanging transaction ([03 §1](./03-broker-side.md)) mà không được lợi ích gì.

---

## 3. Error handler

```java
@Bean
public DefaultErrorHandler errorHandler(KafkaTemplate<Object, Object> template) {

    var recoverer = new DeadLetterPublishingRecoverer(template,
        (record, ex) -> new TopicPartition(record.topic() + "-dlt", record.partition()));

    var backoff = new ExponentialBackOffWithMaxRetries(3);
    backoff.setInitialInterval(1_000L);
    backoff.setMultiplier(2.0);
    backoff.setMaxInterval(10_000L);
    // Chờ 1s, 2s, 4s. Partition đứng im tối đa ~7s cho mỗi record lỗi

    var handler = new DefaultErrorHandler(recoverer, backoff);

    handler.addNotRetryableExceptions(
        DeserializationException.class,
        MethodArgumentNotValidException.class,
        ConversionException.class,
        IllegalArgumentException.class);

    handler.addRetryableExceptions(
        SocketTimeoutException.class,
        TransientDataAccessException.class,
        CannotAcquireLockException.class);

    return handler;
}
```

Ràng buộc phải kiểm tra:

```
khoảng backoff dài nhất + (max.poll.records × p99)  <  max.poll.interval.ms
4s                      + (50 × 0.8s = 40s)         <  300s   ✓
```

Không cộng tổng backoff, vì giữa hai lần thử có `poll()`. Xem [06 §2](./06-chien-luoc-error-handling.md).

---

## 4. Deserializer chống poison pill

```yaml
spring:
  kafka:
    consumer:
      key-deserializer: org.springframework.kafka.support.serializer.ErrorHandlingDeserializer
      value-deserializer: org.springframework.kafka.support.serializer.ErrorHandlingDeserializer
      properties:
        spring.deserializer.key.delegate.class: org.apache.kafka.common.serialization.StringDeserializer
        spring.deserializer.value.delegate.class: io.confluent.kafka.serializers.KafkaAvroDeserializer
        specific.avro.reader: true
```

---

## 5. Topic

```bash
kafka-topics.sh --create --topic orders \
  --partitions 12 \
  --replication-factor 3 \
  --config min.insync.replicas=2 \
  --config retention.ms=604800000 \
  --config cleanup.policy=delete \
  --config compression.type=producer    # giữ nguyên kiểu nén của producer

# DLT: retention DÀI HƠN topic gốc
kafka-topics.sh --create --topic orders-dlt \
  --partitions 12 \
  --replication-factor 3 \
  --config min.insync.replicas=2 \
  --config retention.ms=2592000000    # 30 ngày
```

### Chọn số partition

```
số_partition ≥ (throughput_đỉnh_dự_kiến × 2) / throughput_1_consumer_thread
```

Nhân 2 là biên cho tăng trưởng. Nhớ rằng **tăng partition được nhưng giảm thì không**, và tăng partition phá vỡ ordering theo key với dữ liệu cũ — xem [04 §3](./04-consumer-side.md).

---

## 6. Kubernetes

```yaml
apiVersion: apps/v1
kind: StatefulSet          # Bắt buộc nếu dùng static membership
metadata:
  name: order-consumer
spec:
  replicas: 3
  template:
    spec:
      terminationGracePeriodSeconds: 90     # > timeout-per-shutdown-phase
      containers:
        - name: app
          env:
            - name: KAFKA_GROUP_INSTANCE_ID
              valueFrom:
                fieldRef:
                  fieldPath: metadata.name
            - name: JAVA_TOOL_OPTIONS
              value: "-XX:MaxRAMPercentage=70 -XX:+UseG1GC -XX:MaxGCPauseMillis=200"
          resources:
            requests: { memory: 1Gi, cpu: 500m }
            limits:   { memory: 2Gi }        # KHÔNG set cpu limit (tránh throttling)
          readinessProbe:
            httpGet: { path: /actuator/health/readiness, port: 8080 }
          livenessProbe:
            httpGet: { path: /actuator/health/liveness, port: 8080 }
            failureThreshold: 6
```

```yaml
# application.yml
# server.shutdown: graceful   # đã là mặc định ở Spring Boot hiện tại, và chỉ áp dụng cho web server
spring.lifecycle.timeout-per-shutdown-phase: 60s
```

### Ba ràng buộc phải nhớ

```
1. terminationGracePeriodSeconds (90s)
     > timeout-per-shutdown-phase (60s)
     > p99 thời gian xử lý 1 batch

2. terminationGracePeriod + startup_time  <  session.timeout.ms
   (điều kiện để static membership tránh được rebalance)

3. MaxRAMPercentage=70, KHÔNG dùng -Xmx cố định
   (Kafka client dùng nhiều direct buffer off-heap)
```

Ràng buộc 2 hơi căng với `session.timeout.ms=45s`: 90s grace + startup > 45s. Trong thực tế, shutdown thường nhanh hơn nhiều so với grace period (grace chỉ là trần). Nếu app shutdown trong 10s và startup 20s thì tổng 30s < 45s ⇒ vẫn đạt.

**Về `cpu limit`**: đừng set. CFS throttling tạo ra những khoảng dừng khó lường, làm batch lâu hơn dự tính. Set `requests` để scheduler biết. Nếu tổ chức bắt buộc có limit, theo dõi `container_cpu_cfs_throttled_periods_total`.

---

## 7. Datasource

```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 10        # ≥ listener concurrency
      minimum-idle: 5
      connection-timeout: 5000     # fail-fast, không phải 30s mặc định
      max-lifetime: 1800000
      leak-detection-threshold: 30000
```

Ràng buộc toàn cục:

```
Σ (số_pod × maximum-pool-size)  <  max_connections của DB × 0.8
```

20 pod × 10 = 200 > `max_connections=100` mặc định của PostgreSQL ⇒ sự cố khi scale. Xem [05 §1](./05-downstream-va-ha-tang.md).

---

## 8. Bảng tra nhanh giá trị mặc định nguy hiểm

| Config | Mặc định | Vì sao nguy hiểm | Nên đổi thành |
|---|---|---|---|
| `enable.auto.commit` | `true` ở client Java; **Spring Kafka đặt `false`** | Mất dữ liệu nếu xử lý bất đồng bộ hoặc đóng consumer khi batch dở dang ([01 §4](./01-phan-loai-failure-modes.md)) | `false` |
| `max.poll.records` | `500` | Dễ vượt `max.poll.interval` | 50–100 |
| `max.block.ms` (producer) | `60000` | Block thread API 60s | 5000 |
| `auto.offset.reset` | `latest` | Bỏ qua backlog im lặng | `earliest` / `none` |
| `partition.assignment.strategy` | `[Range, CooperativeSticky]`, thực tế chạy Range | Cả group dừng khi rebalance, phân bổ lệch | `CooperativeStickyAssignor`, hoặc `group.protocol=consumer` |
| `share.auto.offset.reset` (share group) | `latest` | Bỏ qua message có trước khi group được tạo | `earliest`, xem [14](./14-share-groups.md) |
| `terminationGracePeriodSeconds` (k8s) | `30` | SIGKILL giữa batch | 90 |
| `connection-timeout` (Hikari) | `30000` | Mỗi record có thể chờ 30s, nhân với cả batch | 5000 |
| `min.insync.replicas` | `1` | Vô hiệu hoá `acks=all` | 2 (với RF=3) |

---

## 9. Cấu hình này từng gây sự cố ra sao

| Cấu hình | Chuyện gì xảy ra | Đọc |
|---|---|---|
| Assignor eager + 100 consumer | Group không ổn định, thêm consumer càng tệ | [VGS, 09 §8](./09-rebalance-protocol.md#8-case-production) |
| Đổi thư viện producer trước mùa cao điểm | Góp phần làm sập luồng ingest | [Honeycomb, 02 §8](./02-producer-side.md#8-case-production) |
| Số pod không chia hết số partition | Tải lệch giữa các pod | [Grab, 04 §10.2](./04-consumer-side.md#10-case-production) |
| Filesystem của broker | p999 của produce tới 3 giây | [Allegro, 02 §8](./02-producer-side.md#8-case-production) |

Trước khi đổi một giá trị, kiểm tra giá trị **đang chạy thật**, vì cấu hình trong repo có thể đã bị ghi đè:

```bash
kafka-configs.sh --bootstrap-server $BS --describe --all \
  --entity-type topics --entity-name orders
```

Phía client, tìm dòng `ConsumerConfig values` và `ProducerConfig values` trong log khởi động.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Apache Kafka 4.4: [Producer](https://kafka.apache.org/44/configuration/producer-configs/), [Consumer](https://kafka.apache.org/44/configuration/consumer-configs/), [Group](https://kafka.apache.org/44/configuration/group-configs/), [Broker configs](https://kafka.apache.org/44/configuration/broker-configs/)
- Spring Kafka: [Container properties](https://docs.spring.io/spring-kafka/reference/kafka/container-props.html)
- Spring Boot: [Graceful Shutdown](https://docs.spring.io/spring-boot/reference/web/graceful-shutdown.html)

➡️ Tiếp theo: [12 — Câu hỏi Senior/Architect](./12-cau-hoi-senior-architect.md)
