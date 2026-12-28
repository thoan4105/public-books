# 01 — Phân loại failure modes: Stuck / Slow / Skipped / Never-arrived

Hai sự cố có cùng biểu hiện "khách không nhận được email". Ở vụ thứ nhất, lag tăng tới hàng triệu và ai cũng thấy. Ở vụ thứ hai, lag bằng 0, mọi biểu đồ đều xanh. Cách xử lý vụ thứ nhất không giúp gì cho vụ thứ hai, nên việc đầu tiên là biết mình đang ở loại nào.

!!! info "Phiên bản"
    Đối chiếu với Kafka 4.4 và Spring Kafka 4.x ngày 2026-12-28. Ba tình huống auto-commit ở §4 là kết quả chạy thử thật.

## 1. Bảng phân loại

| Loại | Bản chất | Message ở đâu | Lag hiển thị | Mức nguy hiểm | Có tự phục hồi? |
|---|---|---|---|---|---|
| **A. Stuck** | Có trong log, consumer không tiến được | Trong log | Tăng, không giảm | Trung bình | Không |
| **B. Slow** | Consumer vẫn tiến, chậm hơn producer | Trong log | Tăng đều | Thấp | Có, nếu tải giảm |
| **C. Skipped** | Offset đã commit, logic chưa chạy | Trong log (sẽ bị retention xoá) | **0** | **Rất cao** | Không — mất im lặng |
| **D. Never arrived** | Chưa từng vào broker | Không tồn tại | **0** | **Rất cao** | Không — mất im lặng |

Trục nguy hiểm không phải là "lag cao hay thấp", mà là **"hệ thống có báo cho bạn biết không"**.

- A và B **ồn ào**: dashboard đỏ, alert kêu, ai cũng thấy.
- C và D **im lặng**: mọi metric xanh, chỉ có khách hàng phát hiện, thường là sau vài ngày.

> Nghịch lý cần nhớ: **failure mode càng ít nhìn thấy thì càng đắt.** Một sự cố lag 5 triệu message được phát hiện trong 2 phút rẻ hơn nhiều so với 500 message bị skip âm thầm trong 3 ngày.

---

## 2. Loại A — Stuck

### Triệu chứng
- `CURRENT-OFFSET` đứng yên qua nhiều lần đo
- `LOG-END-OFFSET` vẫn tăng
- Consumer vẫn còn trong group (có `CONSUMER-ID`)

### Các nguyên nhân gốc

| Nguyên nhân | Dấu hiệu phân biệt | Chi tiết |
|---|---|---|
| Poison pill + retry vô hạn | Log lặp cùng một offset, cùng một exception | [04 §2](./04-consumer-side.md) |
| Rebalance loop | `CONSUMER-ID` đổi liên tục mỗi lần describe | [09](./09-rebalance-protocol.md) |
| Downstream treo (không timeout) | Thread dump: listener thread ở `SocketRead` / `getConnection` | [05](./05-downstream-va-ha-tang.md) |
| Deadlock trong app | Thread dump có `BLOCKED` cycle | [05 §3](./05-downstream-va-ha-tang.md) |
| Hanging transaction chặn LSO | Consumer im hoàn toàn, không cả log | [03 §1](./03-broker-side.md) |

### Điểm quan trọng về Stuck

Stuck **không phải là vấn đề throughput**. Thêm consumer sẽ không giúp gì, và nếu nguyên nhân là rebalance loop thì thêm consumer làm nó **tệ hơn** (mỗi lần join là một rebalance nữa).

Đây là lỗi phản xạ hay gặp nhất khi thấy lag: mở HPA lên, scale replica từ 3 lên 12, và tự hỏi vì sao lag không giảm.

### Cách phân biệt nhanh Stuck vs Slow

```bash
for i in 1 2 3; do
  kafka-consumer-groups.sh --bootstrap-server $BS --describe --group $G \
    | awk '{print $2, $4, $5, $6}'
  sleep 20
done
```

`CURRENT-OFFSET` bất động qua 3 lần đo, trong khi `LOG-END-OFFSET` tăng ⇒ Stuck.

---

## 3. Loại B — Slow

### Triệu chứng
- Cả `CURRENT-OFFSET` và `LOG-END-OFFSET` đều tăng
- Tốc độ tăng của consumer < tốc độ tăng của producer
- Lag tăng tuyến tính

### Bản chất

Đây là bài toán **thông lượng**, không phải bài toán lỗi. Bất đẳng thức cần thoả:

```
consumer_throughput  ≥  producer_throughput
```

Trong đó:

```
consumer_throughput = min(số_partition, số_consumer_thread) / thời_gian_xử_lý_1_record
```

Ba biến để can thiệp, theo thứ tự chi phí tăng dần:

1. **Giảm `thời_gian_xử_lý_1_record`** — tối ưu downstream, batch DB write, bỏ N+1 query. Rẻ nhất, hiệu quả cao nhất, và thường bị bỏ qua.
2. **Tăng `số_consumer_thread`** — chỉ có tác dụng khi `số_consumer_thread < số_partition`, **và** khi downstream còn dư năng lực.
3. **Tăng `số_partition`** — quyết định **một chiều**, không thể giảm, và làm hỏng ordering theo key với dữ liệu cũ. Xem [04 §3](./04-consumer-side.md).

### Bẫy nghiêm trọng

Nếu bottleneck nằm ở downstream (DB lock, connection pool), **tăng consumer làm throughput giảm** do contention tăng trong khi năng lực xử lý không đổi. Phải xác định bottleneck trước khi scale.

Chỉ báo phân biệt: đo p99 latency của downstream khi tăng concurrency. Nếu latency tăng tuyến tính theo số consumer ⇒ downstream đã bão hoà, scale thêm chỉ làm tệ đi.

### Lag tuyệt đối là chỉ số vô nghĩa

Đây là điểm mà nhiều team làm sai:

| Tình huống | Lag | Throughput | Trễ thực tế | Đánh giá |
|---|---|---|---|---|
| Topic analytics | 1.000.000 | 100.000 msg/s | **10 giây** | Bình thường |
| Topic payment-callback | 1.000 | 1 msg/s | **~17 phút** | Sự cố nghiêm trọng |

Alert phải dựa trên **lag theo thời gian**, không phải lag theo số lượng:

```
lag_seconds = now() − timestamp(record chưa xử lý cũ nhất)
```

Cách tính đơn giản trong consumer: emit metric bằng `System.currentTimeMillis() - record.timestamp()` cho record đầu tiên của mỗi batch. Chi phí gần như bằng 0, giá trị chẩn đoán rất cao.

---

## 4. Loại C — Skipped (offset commit nhưng logic chưa chạy)

Đây là loại nguy hiểm nhất. Lag = 0, không exception, không alert, dữ liệu mất vĩnh viễn.

### Nguyên nhân 1: Offload sang thread pool sai cách

```java
// SAI NGHIÊM TRỌNG
@KafkaListener(topics = "orders")
public void listen(Order order) {
    executor.submit(() -> process(order));   // return ngay lập tức
}
```

Listener return ⇒ Spring Kafka commit offset ⇒ nhưng công việc còn nằm trong `LinkedBlockingQueue` của executor.

Pod nhận `SIGTERM` (rolling deploy, HPA scale-in, node drain, spot instance reclaim) ⇒ queue bốc hơi ⇒ message mất, lag = 0, log sạch.

Điều làm nó đặc biệt nguy hiểm: nó **chỉ mất khi deploy**, nên trên môi trường test (không deploy) sẽ không bao giờ tái hiện được.

### Nguyên nhân 2: `enable.auto.commit=true` dùng sai chỗ

Có một cách giải thích hay gặp: auto-commit chạy theo đồng hồ nên có thể commit giữa lúc batch đang xử lý dở. Với vòng lặp một thread thì **không phải vậy**. Auto-commit chỉ chạy bên trong `poll()` và `close()`, và nó commit vị trí của những record đã trả về ở lần `poll()` trước. Nếu bạn xử lý xong cả batch rồi mới `poll()` tiếp, những gì được commit đều đã xử lý xong.

Dữ liệu chỉ mất khi giả định đó bị phá. Chạy thử với 30 record, `max.poll.records=10`, `auto.commit.interval.ms=100`:

| Tình huống | Đã xử lý | Đã commit | Kết quả |
|---|---|---|---|
| Xử lý tuần tự, chết giữa batch | 5 / 10 | Chưa commit gì | Xử lý lại, **không mất** |
| Ném exception sau record 3, rồi `close()` | 3 / 10 | **10** | Mất 7 record |
| Đẩy sang thread khác, tiếp tục `poll()` | 0 | **20** | Mất toàn bộ nếu process chết |

Dòng thứ hai dễ dính nhất: `try (var consumer = ...)` tự gọi `close()` khi có exception, và `close()` commit luôn cả phần chưa xử lý.

Spring Kafka đặt `enable.auto.commit=false` khi bạn không cấu hình gì, và container tự commit sau khi listener xong. Rủi ro này chủ yếu nằm ở code dùng `KafkaConsumer` trực tiếp, hoặc ở ứng dụng Spring có ai đó bật lại auto-commit.

Tài liệu của Jepsen từng nêu cách giải thích sai ở trên, rồi đính chính vào tháng 11/2024. Họ cũng lưu ý client ở ngôn ngữ khác có thể hành xử khác client Java.

### Nguyên nhân 3: Nuốt exception trong listener

```java
// SAI
@KafkaListener(topics = "orders")
public void listen(Order order) {
    try {
        process(order);
    } catch (Exception e) {
        log.error("Lỗi xử lý order", e);   // nuốt → listener return bình thường
    }
}
```

Listener không ném exception ⇒ Spring coi là thành công ⇒ commit offset. Message "được xử lý" theo Kafka nhưng thất bại theo nghiệp vụ.

Đây là anti-pattern **phổ biến nhất**, vì nó trông giống defensive programming. Nguyên tắc: **trong listener, exception là một tín hiệu điều khiển luồng, không phải thứ để nuốt.** Nếu muốn bỏ qua, phải bỏ qua một cách tường minh và có metric.

```java
// ĐÚNG — bỏ qua tường minh, có dấu vết
@KafkaListener(topics = "orders")
public void listen(Order order) {
    try {
        process(order);
    } catch (NonRetryableBusinessException e) {
        // Cố ý bỏ qua, nhưng phải để lại dấu vết đo đếm được
        meterRegistry.counter("order.skipped", "reason", e.getCode()).increment();
        auditLog.recordSkipped(order, e);
    }
    // Mọi exception khác → ném ra cho DefaultErrorHandler xử lý
}
```

### Nguyên nhân 4: `auto.offset.reset=latest` sau khi mất offset

Xem [03 §2](./03-broker-side.md). Consumer nhảy thẳng tới cuối log, **bỏ qua toàn bộ backlog trong im lặng**. Đặc trưng: lag đang 5 triệu bỗng về 0 sau một đêm mà không ai làm gì.

### Cách phát hiện loại C

Không có metric nào của Kafka cho biết điều này. Phải **đối chiếu số lượng nghiệp vụ**:

```sql
-- Reconciliation job chạy định kỳ
SELECT e.event_id
FROM outbox_events e
LEFT JOIN processed_events p ON p.event_id = e.event_id
WHERE e.created_at < now() - interval '10 minutes'
  AND p.event_id IS NULL;
```

Bảng `processed_events` chính là idempotency table — xem [07](./07-delivery-semantics-va-idempotency.md). Một bảng phục vụ hai mục đích: chống duplicate **và** phát hiện message bị skip.

---

## 5. Loại D — Never arrived

Message chưa từng vào broker. Consumer không có lỗi gì cả, vì đơn giản là không có gì để đọc.

### Nguyên nhân
- `send()` async không kiểm tra kết quả → exception biến mất
- `acks=1` + leader failover → mất sau khi đã ACK
- Transaction rollback ở DB nhưng event vẫn published (hoặc ngược lại) → **dual-write problem**
- Producer bị `TimeoutException` khi buffer đầy

Chi tiết ở [02 — Producer side](./02-producer-side.md).

### Giải pháp kiến trúc

Không có config nào của Kafka sửa được loại D một cách triệt để, vì gốc rễ nằm ở chỗ: **bạn đang cố thực hiện hai thao tác ghi (DB + Kafka) một cách nguyên tử mà không có transaction bao trùm cả hai.**

Lời giải duy nhất đúng về mặt lý thuyết là **transactional outbox** hoặc **CDC** — xem [08](./08-transactional-outbox-va-cdc.md).

---

## 6. Ma trận triệu chứng → loại

| Quan sát | Loại nghi ngờ |
|---|---|
| Lag tăng, `CURRENT-OFFSET` đứng yên | A |
| Lag tăng đều, cả hai offset đều tiến | B |
| Lag = 0, nghiệp vụ báo thiếu, có record trong topic | C |
| Lag = 0, nghiệp vụ báo thiếu, **không** có record trong topic | D |
| Lag đột ngột về 0 mà không xử lý gì | C (do `auto.offset.reset=latest`) |
| `CONSUMER-ID` rỗng | A (container chết) |
| `CONSUMER-ID` đổi liên tục | A (rebalance loop) |
| Duplicate ở downstream + lag không giảm | A (rebalance loop — đặc trưng kép) |

---

## 7. Case thật thuộc loại nào

| Loại | Case | Đọc |
|---|---|---|
| A. Stuck | Cloudflare: consumer chờ ở partition đã bị thu hồi, health check vẫn xanh | [10 §9](./10-observability-va-runbook.md#9-case-production) |
| A. Stuck | Very Good Security: group rebalance liên tục, `CommitFailedError` | [09 §8](./09-rebalance-protocol.md#8-case-production) |
| B. Slow | trivago: CPU 10% mà lag vẫn tăng | [04 §10](./04-consumer-side.md#10-case-production) |
| B. Slow | Slack: DB nghẽn làm hàng đợi phía trước đầy | [05 §8](./05-downstream-va-ha-tang.md#8-case-production) |
| D. Never arrived | Honeycomb: 40–50% event bị từ chối trước khi vào Kafka | [02 §8](./02-producer-side.md#8-case-production) |

Chưa tìm được postmortem công khai nào mô tả rõ loại C. Điều này không có nghĩa là nó hiếm: loại C vốn không để lại dấu vết, nên hãy dựa vào job đối soát ở §4 thay vì chờ có người báo.

Muốn tự thấy loại A, làm [lab 1 và 2](./15-lab.md).

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Apache Kafka 4.4: [Consumer configs](https://kafka.apache.org/44/configuration/consumer-configs/)
- Jepsen: [Bufstream 0.1.0](https://jepsen.io/analyses/bufstream-0.1.0) — phần đính chính về auto-commit
- Spring Kafka: [Container properties](https://docs.spring.io/spring-kafka/reference/kafka/container-props.html)

➡️ Tiếp theo: [02 — Producer side](./02-producer-side.md)
