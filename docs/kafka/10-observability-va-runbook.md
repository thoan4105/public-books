# 10 — Observability và runbook

> Nếu chỉ đọc một file trong lúc đang có incident, đọc file này.

Cloudflare từng gặp những consumer ngồi im không đọc gì trong khi mọi health check đều xanh: kết nối tới broker tốt, liệt kê topic được, pod chạy bình thường. Người trực thường phải restart tay. Khi họ viết health check thông minh hơn để tự động hoá việc đó, bản đầu tiên lại làm các replica restart lan truyền sang nhau.

Vì sao một health check đúng ý tưởng lại gây sự cố? Xem [§9](#9-case-production).

!!! info "Phiên bản"
    Lệnh và metric đối chiếu với Kafka 4.3, Spring Kafka 4.x ngày 2026-12-28. Chỗ nào khác ở bản cũ được ghi ngay tại dòng đó.

---

## 1. Cây chẩn đoán nhanh

```bash
kafka-consumer-groups.sh --bootstrap-server $BS --describe --group $GROUP
```

| Quan sát | Kết luận | Đọc tiếp |
|---|---|---|
| Cột `CONSUMER-ID` rỗng | Không có member active → app chết / container stopped / auth fail | [04 §5, §9](./04-consumer-side.md) |
| `CURRENT-OFFSET` không đổi qua 2 lần, có consumer | **Stuck**: poison pill, downstream treo, hoặc rebalance loop | [04 §1–2](./04-consumer-side.md) |
| `CURRENT-OFFSET` tăng nhưng chậm hơn `LOG-END-OFFSET` | **Slow**: bottleneck throughput | [05](./05-downstream-va-ha-tang.md) |
| Lag tăng, CPU consumer thấp, thêm pod không giúp | Nghẽn ở chỗ chờ: pool nhỏ, delay, downstream chậm | [04 §10.1](./04-consumer-side.md#101-trivago-đủ-pod-cpu-rảnh-lag-vẫn-tăng) |
| Lag lệch hẳn vào vài partition | Skew do key | [04 §4](./04-consumer-side.md) |
| Lag = 0 nhưng nghiệp vụ báo thiếu | Loại C hoặc D | [01 §4–5](./01-phan-loai-failure-modes.md) |
| Lag đột ngột về 0 mà không xử lý gì | Retention + `auto.offset.reset=latest` | [03 §2](./03-broker-side.md) |
| `LOG-END-OFFSET` tăng, consumer im, `read_committed` | Hanging transaction chặn LSO | [03 §1](./03-broker-side.md) |
| `CONSUMER-ID` đổi liên tục | Rebalance loop | [09](./09-rebalance-protocol.md) |
| Duplicate downstream + lag không giảm | Rebalance loop (dấu hiệu kép, gần như chắc chắn) | [04 §1](./04-consumer-side.md) |

---

## 2. Bộ lệnh chẩn đoán

```bash
BS=broker1:9092
G=order-processor
T=orders

# 1. Tổng quan group
kafka-consumer-groups.sh --bootstrap-server $BS --describe --group $G

# 1b. Trạng thái group, broker làm coordinator, assignor, số member
kafka-consumer-groups.sh --bootstrap-server $BS --describe --group $G --state

# 2. Có tiến không? (chạy 3 lần)
for i in 1 2 3; do
  kafka-consumer-groups.sh --bootstrap-server $BS --describe --group $G \
    | awk 'NR>1 {print $3, $4, $5, $6}'
  echo "==="; sleep 20
done

# 3. Partition nào lag nặng nhất
kafka-consumer-groups.sh --bootstrap-server $BS --describe --group $G \
  | sort -k6 -nr | head -5

# 4. Message có thật trong log không (loại C vs D)
kafka-console-consumer.sh --bootstrap-server $BS --topic $T \
  --partition 3 --offset 158200 --max-messages 5 \
  --property print.key=true --property print.timestamp=true
  # Kafka >= 4.2: --property đã deprecated, thay bằng --formatter-property

# 5. Nghi hanging transaction: chạy lệnh hai lần với hai isolation level.
#    Công cụ này mặc định read_uncommitted nên phải ghi rõ read_committed.
#    Chỉ read_uncommitted thấy message  → transaction chưa kết thúc đang chặn
for L in read_uncommitted read_committed; do
  echo "== $L"
  kafka-console-consumer.sh --bootstrap-server $BS --topic $T \
    --partition 3 --offset 158200 --max-messages 1 \
    --isolation-level $L --timeout-ms 10000
done

# 6. Tìm transaction treo (Kafka >= 3.0)
kafka-transactions.sh --bootstrap-server $BS find-hanging --topic $T

# 7. Cấu hình của topic. Thiếu --all thì chỉ thấy giá trị đã ghi đè
kafka-configs.sh --bootstrap-server $BS --describe --all \
  --entity-type topics --entity-name $T

# 8. Thread dump của consumer pod
#    Tên thread của Spring Kafka có dạng <listener-id>-<n>-C-<m>
kubectl exec $POD -- jcmd 1 Thread.print > /tmp/td.txt
grep -A 20 -E '^"[^"]*-C-[0-9]+"' /tmp/td.txt
```

---

## 3. Metrics bắt buộc phải có sẵn

Đừng đợi tới lúc cháy mới thêm metric — lúc đó bạn không có dữ liệu lịch sử để so sánh.

### Consumer

Tên dưới đây là tên Micrometer xuất ra Prometheus, trừ `consumer_lag_seconds` là metric tự tạo.

| Metric | Ý nghĩa | Ngưỡng alert |
|---|---|---|
| `kafka_consumer_fetch_manager_records_lag_max` | Lag tệ nhất theo partition | Theo SLA nghiệp vụ |
| **`consumer_lag_seconds`** (tự tính) | Trễ theo thời gian | Đây mới là chỉ số đúng |
| `kafka_consumer_coordinator_rebalance_rate_per_hour` | Tần suất rebalance | > 2/h |
| `spring_kafka_listener_seconds` (p99) | Thời gian xử lý | > 50% ngân sách poll |
| `kafka_consumer_last_poll_seconds_ago` | Consumer còn gọi `poll()`? | > 50% `max.poll.interval.ms` |
| `kafka_consumer_time_between_poll_max` | Đã tiến gần rebalance loop chưa? | > 50% `max.poll.interval.ms` |
| `kafka_consumer_fetch_manager_records_consumed_rate` | Throughput | Về 0 đột ngột |
| `kafka_consumer_coordinator_commit_latency_max` | Sức khoẻ coordinator | > 1000ms |

Các ngưỡng ở mục này là điểm khởi đầu, không phải chuẩn. Đo mức bình thường của hệ thống bạn rồi chỉnh.

!!! warning "`records_lag_max` không thấy được consumer đã chết"
    Metric này do chính consumer báo ra. Container dừng thì metric biến mất, và nhiều alert coi "không có dữ liệu" là bình thường. Nó còn tính theo vị trí đang đọc chứ không theo offset đã commit. Hãy có thêm một nguồn đo lag từ bên ngoài group, dựa trên committed offset.

### Producer

| Metric | Ngưỡng |
|---|---|
| `kafka_producer_record_error_rate` | > 0 |
| `kafka_producer_record_retry_rate` | Tăng đột biến |
| `kafka_producer_buffer_available_bytes` | Giảm về gần 0 |

### Broker

| Metric | Ngưỡng |
|---|---|
| `UnderReplicatedPartitions` | ≠ 0 |
| `OfflinePartitionsCount` | ≠ 0 (critical) |
| `LastStableOffsetLag` | > 0 kéo dài |
| `UncleanLeaderElectionsPerSec` | > 0 (critical) |

### Nghiệp vụ — quan trọng nhất

| Metric | Vì sao |
|---|---|
| Số record vào DLQ | Bất kỳ giá trị > 0 nào cũng là bất thường |
| Kết quả reconciliation outbox ↔ processed | **Cách duy nhất** bắt được loại C và D |
| `event.duplicate.skipped` | Tăng đột biến = đang có rebalance loop |

---

## 4. `consumer_lag_seconds` — chỉ số bị bỏ quên

Lag tuyệt đối gần như vô nghĩa nếu không biết throughput:

| Tình huống | Lag | Throughput | Trễ thực | Đánh giá |
|---|---|---|---|---|
| Analytics | 1.000.000 | 100k/s | 10 giây | Bình thường |
| Payment callback | 1.000 | 1/s | ~17 phút | **Sự cố** |

Cách tính, chi phí gần bằng 0:

```java
@KafkaListener(topics = "orders")
public void listen(ConsumerRecord<String, Order> record) {
    long lagMs = System.currentTimeMillis() - record.timestamp();
    meterRegistry.timer("consumer.lag",
        "topic", record.topic(),
        "partition", String.valueOf(record.partition()))
        .record(lagMs, TimeUnit.MILLISECONDS);

    process(record.value());
}
```

Lưu ý về `record.timestamp()`: nó có thể là `CreateTime` (do producer set) hoặc `LogAppendTime` (do broker set), tuỳ `message.timestamp.type` của topic. Với `CreateTime`, clock skew giữa producer và consumer có thể làm sai lệch — nhưng thường vẫn đủ tốt để phát hiện xu hướng.

---

## 5. Runbook: lag tăng đột biến

```
BƯỚC 1 — Phân loại (2 phút)
  □ Consumer có member không?          → không: nhảy tới BƯỚC 5
  □ CURRENT-OFFSET có tiến không?      → có: Slow (BƯỚC 3), không: Stuck (BƯỚC 2)
  □ Lag tập trung ở partition nào?     → lệch: nghi skew

BƯỚC 2 — Stuck
  □ CONSUMER-ID có đổi liên tục?       → có: rebalance loop
      → giảm max.poll.records, kiểm tra timeout downstream
  □ Log có lặp cùng offset + exception? → có: poison pill
      → xác nhận DLQ config, cân nhắc seek qua offset đó
  □ Thread dump: listener thread ở đâu?
      - SocketRead        → downstream treo, thiếu timeout
      - getConnection     → pool cạn
      - poll() idle       → nghi hanging transaction (BƯỚC 4)
      - rảnh, không rõ lý do → tìm giới hạn đồng thời hoặc delay (04 §10.1)

BƯỚC 3 — Slow
  □ Downstream p99 có tăng không?
      → có: KHÔNG scale consumer, sửa downstream trước
      → không: kiểm tra số consumer vs số partition, cân nhắc scale
  □ CPU consumer thấp?
      → có: đang nghẽn ở chỗ chờ, thêm pod chỉ che triệu chứng
  □ Đo throughput ở concurrency khác nhau trước khi scale

BƯỚC 4 — Nghi broker
  □ read_uncommitted có thấy message không?  → có: hanging transaction
  □ UnderReplicatedPartitions ≠ 0?           → sự cố broker/disk/network

BƯỚC 5 — Không có consumer
  □ Pod có chạy không?                → kubectl get pods
  □ Container listener có running?    → /actuator/health
  □ Log có TopicAuthorizationException? → cert/token hết hạn
      → tìm cả log cũ: mặc định Spring Kafka chỉ log một lần rồi dừng
      → sửa quyền xong phải restart consumer
  □ autoStartup có bị set false?
```

---

## 6. Runbook: lag = 0 nhưng nghiệp vụ báo thiếu

Đây là tình huống nguy hiểm nhất, và cây chẩn đoán khác hoàn toàn.

```
BƯỚC 1 — Xác định message có tồn tại trong Kafka không
  kafka-console-consumer với timestamp quanh thời điểm nghi ngờ
  □ Có     → loại C (skipped)  → BƯỚC 2
  □ Không  → loại D (never arrived) → BƯỚC 3

BƯỚC 2 — Loại C: tìm chỗ commit sớm
  □ enable.auto.commit = true?
  □ Listener có executor.submit() mà không join()?
  □ Listener có try-catch nuốt exception?
  □ Có sự cố retention + auto.offset.reset=latest gần đây?
  □ Có rolling deploy đúng khoảng thời gian đó?
      → kiểm tra terminationGracePeriodSeconds vs thời gian xử lý batch

BƯỚC 3 — Loại D: tìm chỗ producer mất
  □ send() có callback không?
  □ Metric kafka_producer_record_error_rate quanh thời điểm đó?
  □ Có outbox không? → so sánh outbox vs Kafka
  □ Có ISR shrink / NotEnoughReplicas trong log broker?
  □ acks = ? min.insync.replicas = ?
```

---

## 7. Reconciliation job — lớp bảo vệ cuối

Không có metric Kafka nào phát hiện được loại C và D. Chỉ có đối chiếu số lượng.

```sql
-- Chạy mỗi 5 phút, alert nếu có kết quả
SELECT o.event_id, o.aggregate_id, o.created_at
FROM outbox_events o
LEFT JOIN processed_events p
  ON p.event_id = o.event_id
 AND p.consumer_group = 'order-processor'
WHERE o.created_at BETWEEN now() - interval '1 hour'
                       AND now() - interval '10 minutes'
  AND p.event_id IS NULL
ORDER BY o.created_at
LIMIT 100;
```

Khoảng `10 minutes` là **grace period** — cho phép xử lý bình thường hoàn tất trước khi coi là bất thường. Điều chỉnh theo SLA của bạn.

Đây là thứ phân biệt hệ thống "chạy được" với hệ thống "đúng được". Nó không đẹp, không thời thượng, nhưng nó là lớp duy nhất bắt được lỗi khi mọi lớp khác đã thất bại.

---

## 8. Dashboard tối thiểu

Bốn panel, theo thứ tự quan trọng:

1. **Lag theo thời gian, tách theo partition** — không phải lag tổng
2. **Rebalance rate + `kafka_consumer_last_poll_seconds_ago`** — sức khoẻ consumer group
3. **DLQ count + producer error rate** — dữ liệu đang mất ở đâu
4. **Reconciliation gap** — sự thật cuối cùng

Nếu chỉ có ngân sách cho một alert duy nhất, chọn #4. Nó bắt được mọi thứ mà ba cái kia bỏ sót.

---

## 9. Case production

### Cloudflare: health check tự gây rebalance dây chuyền

**Bối cảnh.** Cloudflare chạy các consumer viết bằng Go (thư viện Sarama) trên Kubernetes, cho những việc như gửi email và cảnh báo cần đúng giờ. Có topic tới hàng trăm partition. Bài viết tháng 1/2023.

**Triệu chứng.** Consumer báo healthy nhưng không xử lý gì, lag tích lại. Liveness probe chỉ kiểm tra kết nối tới broker nên luôn đạt.

**Cơ chế.** Trong thư viện nội bộ của họ, nếu consumer không xác nhận lệnh dừng khi rebalance, nó đứng chờ mãi message từ một partition không còn thuộc về mình. Kết nối vẫn tốt nên không ai biết.

**Cách xử lý, lần một.** Lấy ý tưởng từ PagerDuty: đo **tiến độ** thay vì đo kết nối. Với mỗi partition, so offset đã commit với offset mới nhất. Còn message chưa đọc mà offset đã commit không đổi so với lần kiểm tra trước thì coi là hỏng, để Kubernetes restart pod.

**Sự cố do chính cách sửa.** Offset lần trước được lưu trong bộ nhớ của từng pod. Sau một lần rebalance, pod vẫn nhớ offset của partition đã chuyển cho pod khác. Bản ghi đó không được cập nhật nữa, nên pod tự kết luận mình bị treo:

```
rebalance → pod A mất partition 3 nhưng còn nhớ offset cũ
  → health check của A: "partition 3 không tiến" → A bị restart
  → A rời group → rebalance → pod B gặp đúng lỗi này → ...
```

**Cách xử lý, lần hai.** Khi có rebalance thì xoá partition đã mất khỏi bộ nhớ. Họ kiểm thử bằng cách tăng số replica từ 1 lên bằng số partition rồi giảm về 1, để đi qua cả hai chiều được giao thêm và bị lấy đi.

PagerDuty cũng đi qua hai bản hỏng trước đó, đáng để tránh lặp lại:

- *"Bao lâu rồi chưa xử lý message nào"*: báo nhầm ở topic ít traffic và môi trường test.
- Cập nhật trạng thái health check **theo từng message**: không theo kịp tải production và tự sập. Bản chạy được là kiểm tra định kỳ mỗi 10 giây.

### Áp vào hệ thống của bạn

Bản dưới đây dùng cho Spring Boot 4. Nó đã được chạy thử với Kafka nhúng ở ba tình huống: topic không có message, partition bị lấy đi rồi trả lại, và listener treo thật. Chỉ tình huống cuối bị báo `DOWN`.

```java
public class KafkaProgressHealthIndicator implements HealthIndicator, DisposableBean {

    private record Progress(long committed, Instant laggingSince) {}

    private final KafkaListenerEndpointRegistry registry;
    private final Admin admin;
    private final Duration maxStall;
    private final Map<String, Map<TopicPartition, Progress>> seen = new HashMap<>();

    public KafkaProgressHealthIndicator(KafkaListenerEndpointRegistry registry,
                                        KafkaAdmin kafkaAdmin, Duration maxStall) {
        this.registry = registry;
        this.admin = Admin.create(kafkaAdmin.getConfigurationProperties());
        this.maxStall = maxStall;
    }

    @Override
    public synchronized Health health() {
        var problems = new TreeMap<String, Object>();
        for (var container : registry.getListenerContainers()) {
            String id = container.getListenerId();
            if (!container.isRunning() || !container.isInExpectedState()) {
                problems.put(id, "container stopped");
                continue;
            }
            try {
                var stalled = stalledPartitions(container);
                if (!stalled.isEmpty()) {
                    problems.put(id, "no commit progress: " + stalled);
                }
            } catch (Exception e) {
                return Health.unknown().withException(e).build();
            }
        }
        return problems.isEmpty()
            ? Health.up().build()
            : Health.down().withDetails(problems).build();
    }

    private List<TopicPartition> stalledPartitions(MessageListenerContainer c) throws Exception {
        var assigned = Set.copyOf(
            Objects.requireNonNullElse(c.getAssignedPartitions(), Set.<TopicPartition>of()));
        var progress = seen.computeIfAbsent(c.getListenerId(), k -> new HashMap<>());

        // Quên các partition không còn giữ. Bỏ dòng này là gặp lại sự cố của Cloudflare
        progress.keySet().retainAll(assigned);
        if (assigned.isEmpty()) {
            return List.of();
        }

        var committed = admin.listConsumerGroupOffsets(c.getGroupId())
            .partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS);
        var latestSpec = new HashMap<TopicPartition, OffsetSpec>();
        assigned.forEach(tp -> latestSpec.put(tp, OffsetSpec.latest()));
        var latest = admin.listOffsets(latestSpec).all().get(5, TimeUnit.SECONDS);

        var now = Instant.now();
        var stalled = new ArrayList<TopicPartition>();
        for (var tp : assigned) {
            var prev = progress.get(tp);
            var om = committed.get(tp);
            long end = latest.get(tp).offset();
            // Chưa từng commit: lấy cuối log ở lần đầu nhìn thấy làm mốc
            long offset = om != null ? om.offset() : prev != null ? prev.committed() : end;

            if (offset >= end) {
                progress.put(tp, new Progress(offset, null));          // đã đọc hết
            } else if (prev == null || prev.committed() != offset || prev.laggingSince() == null) {
                progress.put(tp, new Progress(offset, now));           // còn lag nhưng vẫn tiến
            } else if (prev.laggingSince().plus(maxStall).isBefore(now)) {
                stalled.add(tp);                                       // còn lag, đứng yên quá lâu
            }
        }
        return stalled;
    }

    @Override
    public void destroy() {
        admin.close(Duration.ofSeconds(5));
    }
}
```

```java
@Bean
KafkaProgressHealthIndicator kafkaProgress(KafkaListenerEndpointRegistry registry,
                                           KafkaAdmin kafkaAdmin) {
    return new KafkaProgressHealthIndicator(registry, kafkaAdmin, Duration.ofMinutes(6));
}
```

Ở Spring Boot 3, `Health` và `HealthIndicator` nằm trong package `org.springframework.boot.actuate.health`.

Ba điểm khác với bản của Cloudflare:

1. **Có `maxStall` thay vì so với lần kiểm tra liền trước.** Spring Kafka mặc định commit sau cả batch, nên offset đứng yên trong lúc xử lý một batch dài là bình thường. Đặt `maxStall` lớn hơn `max.poll.interval.ms` (mặc định 5 phút) để không báo nhầm batch chậm.
2. **`retainAll(assigned)` chạy ở mỗi lần kiểm tra**, nên không cần gắn rebalance listener.
3. **Lỗi khi hỏi broker trả về `UNKNOWN`, không phải `DOWN`.** Restart pod không sửa được broker.

Cách đưa vào vận hành: gọi endpoint này đều đặn, thưa nhất cũng phải dày hơn `maxStall` vài lần, vì indicator chỉ đo lúc được gọi. Dùng nó cho alert trước. Chỉ nối vào liveness probe khi đã chạy qua vài đợt deploy và scale mà không báo nhầm.

**Giới hạn.**

- Restart chỉ giúp khi lỗi nằm ở trạng thái của consumer. Poison pill, downstream chết hay hanging transaction cũng làm offset đứng yên, và restart sẽ lặp vô ích.
- Rebalance loop có thể lọt lưới: partition đổi chủ liên tục thì bộ đếm cũng bị xoá liên tục. Bắt nó bằng rebalance rate ở §3.
- Consumer chưa từng commit và chỉ có backlog cũ thì chưa bị coi là treo cho tới khi có message mới đến.
- Topic dùng transaction có marker chiếm offset ở cuối log, nên có thể thấy "còn lag" dù đã đọc hết. Thử riêng trước khi dùng cho loại topic này.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-27 và 2026-12-28.

- Cloudflare: [Intelligent, automatic restarts for unhealthy Kafka consumers](https://blog.cloudflare.com/intelligent-automatic-restarts-for-unhealthy-kafka-consumers/)
- PagerDuty: [Writing Intelligent Health Checks for Kafka Services](https://www.pagerduty.com/eng/kafka-health-checks/)
- Apache Kafka 4.3: [Monitoring](https://kafka.apache.org/43/operations/monitoring/) — định nghĩa từng metric
- Spring Kafka: [Container properties](https://docs.spring.io/spring-kafka/reference/kafka/container-props.html), [Application Events](https://docs.spring.io/spring-kafka/reference/kafka/events.html)

➡️ Tiếp theo: [11 — Config reference](./11-config-reference-production.md)
