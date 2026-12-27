# 11 — Config reference cho production

Mọi con số dưới đây đều kèm **lý do**. Đừng copy mà không hiểu — cấu hình đúng phụ thuộc vào workload của bạn.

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
| `enable.idempotence=true` | Chống duplicate do network retry. Mặc định từ 3.0 |
| `max.in.flight=5` | Trần khi bật idempotence để vẫn giữ ordering. Cao hơn ⇒ mất ordering khi retry |
| `max.block.ms=5000` | Fail-fast khi buffer đầy, tránh kéo sập API. Mặc định 60s là quá dài |
| `linger.ms=10` | Đánh đổi 10ms latency lấy batching tốt hơn. Với luồng đồng bộ, cân nhắc 0–5 |
| `compression.type=lz4` | Tỷ lệ nén/CPU tốt nhất cho hầu hết payload. `zstd` nén tốt hơn nhưng tốn CPU |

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
        group.instance.id: ${HOSTNAME}
    listener:
      ack-mode: BATCH
      concurrency: 3
      missing-topics-fatal: false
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
        (record, ex) -> new TopicPartition(record.topic() + ".DLT", record.partition()));

    var backoff = new ExponentialBackOffWithMaxRetries(3);
    backoff.setInitialInterval(1_000L);
    backoff.setMultiplier(2.0);
    backoff.setMaxInterval(10_000L);
    // Tổng: 1 + 2 + 4 = 7s, an toàn so với ngân sách poll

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
Σ backoff + (max.poll.records × p99)  <  max.poll.interval.ms
7s        + (50 × 0.8s = 40s)         <  300s   ✓
```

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
  --config compression.type=producer

# DLT: retention DÀI HƠN topic gốc
kafka-topics.sh --create --topic orders.DLT \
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
server.shutdown: graceful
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

**Về `cpu limit`**: đừng set. CFS throttling gây pause không lường trước được, làm consumer miss `max.poll.interval` một cách ngẫu nhiên. Set `requests` để scheduler biết, không set `limits`.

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
| `enable.auto.commit` | `true` | Mất dữ liệu khi crash | `false` |
| `max.poll.records` | `500` | Dễ vượt `max.poll.interval` | 50–100 |
| `max.block.ms` (producer) | `60000` | Block thread API 60s | 5000 |
| `auto.offset.reset` | `latest` | Bỏ qua backlog im lặng | `earliest` / `none` |
| `partition.assignment.strategy` | `RangeAssignor` | Stop-the-world rebalance + phân bổ lệch | `CooperativeStickyAssignor` |
| `terminationGracePeriodSeconds` (k8s) | `30` | SIGKILL giữa batch | 90 |
| `connection-timeout` (Hikari) | `30000` | Vượt ngân sách poll | 5000 |
| `min.insync.replicas` | `1` | Vô hiệu hoá `acks=all` | 2 (với RF=3) |

---

➡️ Tiếp theo: [12 — Câu hỏi Senior/Architect](./12-cau-hoi-senior-architect.md)
