# 10 — Observability và runbook

> Nếu chỉ đọc một file trong lúc đang có incident, đọc file này.

---

## 1. Cây chẩn đoán nhanh

```bash
kafka-consumer-groups.sh --bootstrap-server $BS --describe --group $GROUP
```

| Quan sát | Kết luận | Đọc tiếp |
|---|---|---|
| Cột `CONSUMER-ID` rỗng | Không có member active → app chết / container stopped / auth fail | [04 §5](./04-consumer-side.md) |
| `CURRENT-OFFSET` không đổi qua 2 lần, có consumer | **Stuck**: poison pill, downstream treo, hoặc rebalance loop | [04 §1–2](./04-consumer-side.md) |
| `CURRENT-OFFSET` tăng nhưng chậm hơn `LOG-END-OFFSET` | **Slow**: bottleneck throughput | [05](./05-downstream-va-ha-tang.md) |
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

# 5. Nghi hanging transaction: so sánh hai isolation level
kafka-console-consumer.sh --bootstrap-server $BS --topic $T \
  --partition 3 --offset 158200 --max-messages 1 \
  --consumer-property isolation.level=read_uncommitted

# 6. Tìm transaction treo (Kafka >= 3.0)
kafka-transactions.sh --bootstrap-server $BS find-hanging --topic $T

# 7. Cấu hình thực tế của topic
kafka-configs.sh --bootstrap-server $BS --describe --entity-type topics --entity-name $T

# 8. Thread dump của consumer pod
kubectl exec -it $POD -- jcmd 1 Thread.print > /tmp/td.txt
grep -A 8 "kafka-listener" /tmp/td.txt
```

---

## 3. Metrics bắt buộc phải có sẵn

Đừng đợi tới lúc cháy mới thêm metric — lúc đó bạn không có dữ liệu lịch sử để so sánh.

### Consumer

| Metric | Ý nghĩa | Ngưỡng alert |
|---|---|---|
| `kafka_consumer_fetch_manager_records_lag_max` | Lag tệ nhất theo partition | Theo SLA nghiệp vụ |
| **`consumer_lag_seconds`** (tự tính) | Trễ theo thời gian | Đây mới là chỉ số đúng |
| `kafka_consumer_coordinator_rebalance_rate_per_hour` | Tần suất rebalance | > 2/h |
| `spring_kafka_listener_seconds` (p99) | Thời gian xử lý | > 50% ngân sách poll |
| `last_poll_seconds_ago` | Consumer còn sống? | > 60s |
| `kafka_consumer_fetch_manager_records_consumed_rate` | Throughput | Về 0 đột ngột |
| `commit_latency_max` | Sức khoẻ coordinator | > 1000ms |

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

BƯỚC 3 — Slow
  □ Downstream p99 có tăng không?
      → có: KHÔNG scale consumer, sửa downstream trước
      → không: kiểm tra số consumer vs số partition, cân nhắc scale
  □ Đo throughput ở concurrency khác nhau trước khi scale

BƯỚC 4 — Nghi broker
  □ read_uncommitted có thấy message không?  → có: hanging transaction
  □ UnderReplicatedPartitions ≠ 0?           → sự cố broker/disk/network

BƯỚC 5 — Không có consumer
  □ Pod có chạy không?                → kubectl get pods
  □ Container listener có running?    → /actuator/health
  □ Log có TopicAuthorizationException? → cert/token hết hạn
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
2. **Rebalance rate + last_poll_seconds_ago** — sức khoẻ consumer group
3. **DLQ count + producer error rate** — dữ liệu đang mất ở đâu
4. **Reconciliation gap** — sự thật cuối cùng

Nếu chỉ có ngân sách cho một alert duy nhất, chọn #4. Nó bắt được mọi thứ mà ba cái kia bỏ sót.

---

➡️ Tiếp theo: [11 — Config reference](./11-config-reference-production.md)
