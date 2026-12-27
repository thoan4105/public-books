# 07 — Delivery semantics và idempotency

Đây là file quan trọng nhất về mặt kiến trúc. Mọi cơ chế retry, DLQ, replay ở [06](./06-chien-luoc-error-handling.md) chỉ **an toàn** khi tầng này đúng.

---

## 1. Ba mức delivery semantics

| Mức | Nghĩa | Đạt được bằng | Chi phí |
|---|---|---|---|
| **At-most-once** | 0 hoặc 1 lần | Commit **trước** khi xử lý | Mất dữ liệu khi crash |
| **At-least-once** | ≥ 1 lần | Commit **sau** khi xử lý | Duplicate |
| **Exactly-once** | Đúng 1 lần | Transaction (chỉ Kafka→Kafka) | Phức tạp + throughput thấp |

### Vì sao at-most-once gần như luôn sai

```java
// At-most-once
consumer.commitSync();
process(record);   // crash ở đây → mất vĩnh viễn
```

Không có cách nào phát hiện, không có cách nào phục hồi. Chỉ chấp nhận được với dữ liệu thực sự vứt bỏ được (metrics sampling, heartbeat).

Đáng chú ý: `enable.auto.commit=true` trong nhiều tình huống **thực chất là at-most-once**, dù nhiều người tưởng nó là at-least-once.

---

## 2. Exactly-once của Kafka thật sự bảo vệ cái gì?

Đây là chỗ hiểu nhầm phổ biến nhất trong ngành.

### EOS hoạt động thế nào

Kafka transaction cho phép ghi **nguyên tử** vào nhiều partition, **bao gồm cả** `__consumer_offsets`:

```java
producer.beginTransaction();
producer.send(outputRecord);
producer.sendOffsetsToTransaction(offsets, groupMetadata);  // ← điểm mấu chốt
producer.commitTransaction();
```

Vì offset commit nằm **trong cùng transaction** với output record, hai thứ này hoặc cùng thành công hoặc cùng thất bại. Đó là toàn bộ phép màu.

### Giới hạn nghiêm ngặt

> **EOS chỉ đúng cho luồng Kafka → Kafka.**

Ngay khi listener gọi HTTP hoặc ghi vào DB ngoài, guarantee sụp đổ:

```java
producer.beginTransaction();
paymentGateway.charge(order);        // ← KHÔNG nằm trong transaction
producer.sendOffsetsToTransaction(...);
producer.commitTransaction();        // ← crash ở đây → charge đã xảy ra, offset chưa commit
```

Kết quả: khách hàng bị trừ tiền hai lần. Kafka transaction không có quyền gì với payment gateway.

### Chi phí của EOS

| Chi phí | Chi tiết |
|---|---|
| Throughput giảm | Mỗi transaction cần ≥ 2 round-trip tới TransactionCoordinator |
| Latency tăng | Consumer `read_committed` phải chờ tới LSO |
| Rủi ro hanging transaction | Producer chết ⇒ chặn cả partition, xem [03 §1](./03-broker-side.md) |
| Vận hành phức tạp | `transactional.id` phải ổn định và duy nhất |

### Chính kiến

> **Đừng tin vào "exactly-once" như một tính năng bật là xong. Hãy làm at-least-once + idempotent consumer.**

At-least-once + idempotency cho bạn kết quả **tương đương exactly-once về mặt hiệu ứng**, với:

- Chi phí thấp hơn
- Ít điểm gãy hơn
- Hoạt động với **mọi** downstream, không chỉ Kafka
- Dễ suy luận và dễ debug hơn

EOS chỉ thực sự đáng dùng khi bạn làm stream processing thuần Kafka (Kafka Streams với `processing.guarantee=exactly_once_v2`).

---

## 3. Vì sao duplicate là điều **chắc chắn** xảy ra

Không phải "có thể", mà là "chắc chắn". Các nguồn duplicate không thể loại bỏ:

| Nguồn | Cơ chế |
|---|---|
| Rebalance giữa chừng | Batch chưa commit được xử lý lại bởi consumer khác |
| Pod bị SIGKILL sau khi xử lý, trước khi commit | Offset cũ vẫn còn |
| `CommitFailedException` | Commit thất bại nhưng logic đã chạy |
| Producer retry sau khi app restart | PID mới ⇒ idempotence không còn tác dụng |
| Replay từ DLQ | Cố ý |
| Reset offset khi khắc phục sự cố | Cố ý |

> **Nếu consumer không idempotent, hệ thống của bạn không đúng — nó chỉ chưa gặp sự cố.**

---

## 4. Idempotency ở tầng nghiệp vụ — các kỹ thuật

### 4.1. Unique constraint trên event id — đơn giản và mạnh nhất

```sql
CREATE TABLE processed_events (
    event_id     UUID PRIMARY KEY,
    consumer_group TEXT NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (event_id, consumer_group)
);
CREATE INDEX ON processed_events (processed_at);   -- phục vụ cleanup
```

```java
@Transactional
public void process(OrderEvent event) {
    try {
        processedEventRepository.insert(event.getEventId(), GROUP_ID);
    } catch (DuplicateKeyException e) {
        meterRegistry.counter("event.duplicate.skipped").increment();
        return;   // đã xử lý rồi
    }
    doBusinessLogic(event);   // cùng transaction với insert ở trên
}
```

Điểm then chốt: **insert và business logic phải nằm trong cùng một transaction DB.** Nếu tách ra, bạn tạo ra một dual-write mới.

Vì sao phải có cột `consumer_group`: cùng một event có thể được nhiều group xử lý (order-service, notification-service, analytics). Không có cột này, group thứ hai sẽ bị coi là duplicate.

**Cleanup**: bảng này phình rất nhanh. Cần partition theo ngày (PostgreSQL declarative partitioning) và drop partition cũ, thay vì `DELETE` — `DELETE` hàng triệu row tạo bloat và vacuum pressure.

### 4.2. Idempotency tự nhiên qua thiết kế thao tác

Cách rẻ nhất: làm cho thao tác vốn dĩ idempotent, không cần bảng phụ.

| Không idempotent | Idempotent |
|---|---|
| `balance = balance + 100` | `balance = 500` (absolute value) |
| `INSERT INTO orders ...` | `INSERT ... ON CONFLICT (id) DO UPDATE` |
| `sendEmail(...)` | `sendEmail(idempotencyKey)` — nếu provider hỗ trợ |
| `counter++` | Ghi event append-only, tính tổng khi đọc |

### 4.3. State machine guard — mạnh nhất về mặt nghiệp vụ

```java
@Transactional
public void handle(OrderShipped event) {
    Order order = repo.findByIdForUpdate(event.getOrderId());

    // Transition không hợp lệ ⇒ bỏ qua, không cần bảng processed_events
    if (order.getStatus() != OrderStatus.PAID) {
        log.info("Bỏ qua: order {} đang ở {}", order.getId(), order.getStatus());
        return;
    }
    order.setStatus(OrderStatus.SHIPPED);
}
```

Ưu điểm lớn: nó xử lý **cả duplicate lẫn out-of-order** cùng lúc. Đây là lý do state machine explicit đáng đầu tư trong hệ thống event-driven, dù ban đầu trông có vẻ thừa.

### 4.4. Optimistic locking bằng version

```java
@Entity
class Order {
    @Version
    private Long version;
}
```

Kết hợp với version trong event:

```java
if (event.getVersion() <= order.getVersion()) {
    return;   // event cũ hoặc trùng
}
```

Cách này bảo vệ được cả duplicate lẫn message đến muộn (late arrival) — hữu ích khi dùng retry topic đã phá vỡ ordering.

---

## 5. So sánh các kỹ thuật idempotency

| Kỹ thuật | Chi phí | Chống duplicate | Chống out-of-order | Cần thêm bảng |
|---|---|---|---|---|
| Unique constraint trên event_id | Trung bình (1 insert + storage) | Có | **Không** | Có |
| Upsert / absolute value | Rất thấp | Có | Không | Không |
| State machine guard | Thấp | Có | **Có** | Không |
| Version check | Thấp | Có | **Có** | Không |
| Redis SETNX | Thấp | Có (nhưng có TTL) | Không | Không (nhưng thêm hạ tầng) |

### Về Redis SETNX

```java
Boolean isNew = redis.opsForValue()
    .setIfAbsent("evt:" + eventId, "1", Duration.ofHours(24));
```

Nhanh nhưng có **hai vấn đề nghiêm trọng**:

1. **Không nguyên tử với DB write.** Set Redis thành công rồi DB fail ⇒ message bị coi là đã xử lý mãi mãi ⇒ mất dữ liệu. Phải set Redis **sau** khi DB commit, nhưng khi đó lại có khe hở duplicate.
2. **TTL là giới hạn cứng.** Replay từ DLQ sau 3 ngày với TTL 24h ⇒ duplicate lọt qua.

Redis chỉ nên dùng làm **lớp lọc nhanh phía trước** (giảm tải cho DB), không phải nguồn chân lý. Nguồn chân lý phải là unique constraint trong cùng transaction với business logic.

---

## 6. Idempotency với side effect ra ngoài

Khó nhất là khi side effect **không thể rollback**: gửi email, gọi payment gateway, push notification.

### Mẫu: two-phase với intent record

```java
@Transactional
public void handle(PaymentRequested event) {
    // Phase 1: ghi intent trong cùng transaction — nguyên tử, có thể rollback
    var intent = paymentIntentRepo.insertIfAbsent(
        event.getEventId(), event.getAmount(), Status.PENDING);
    if (intent == null) return;   // đã có → duplicate
}

// Phase 2: chạy sau khi transaction commit
@TransactionalEventListener(phase = AFTER_COMMIT)
public void executePayment(PaymentIntentCreated e) {
    // Dùng eventId làm idempotency key của gateway
    gateway.charge(e.getAmount(), /* Idempotency-Key */ e.getEventId());
    paymentIntentRepo.markCompleted(e.getEventId());
}
```

Hai điểm cần nắm:

1. **`Idempotency-Key` phía provider**: Stripe, Adyen, hầu hết payment gateway hiện đại đều hỗ trợ. Nếu downstream **không** hỗ trợ, bạn không thể đạt exactly-once — chỉ có thể giảm xác suất và có cơ chế đối soát.
2. **Intent record ở trạng thái PENDING quá lâu** = dấu hiệu crash giữa phase 1 và phase 2. Cần một reconciliation job quét PENDING cũ và quyết định (query gateway hoặc retry).

---

## 7. Idempotency table cũng là công cụ phát hiện loại C

Bảng `processed_events` phục vụ hai mục đích, và mục đích thứ hai thường bị bỏ quên:

```sql
-- Phát hiện message bị skip âm thầm (failure loại C)
SELECT o.event_id, o.created_at
FROM outbox_events o
LEFT JOIN processed_events p
  ON p.event_id = o.event_id AND p.consumer_group = 'order-processor'
WHERE o.created_at < now() - interval '10 minutes'
  AND p.event_id IS NULL
ORDER BY o.created_at;
```

Chạy job này mỗi 5 phút và alert khi có kết quả. Đây là **cách duy nhất** phát hiện loại C và D một cách chủ động — vì Kafka không có metric nào cho việc này.

Với hệ thống nghiêm túc, reconciliation không phải là thứ "nice to have". Nó là lớp bảo vệ cuối cùng khi mọi thứ khác đã thất bại.

---

## 8. Checklist

- [ ] `enable.auto.commit=false`
- [ ] Mỗi event có `eventId` ổn định do **producer** sinh (không phải consumer)
- [ ] Bảng idempotency có `(event_id, consumer_group)` làm PK
- [ ] Insert idempotency + business logic trong **cùng một transaction**
- [ ] Bảng idempotency được partition và cleanup định kỳ
- [ ] Side effect ra ngoài dùng idempotency key của provider
- [ ] Reconciliation job đối chiếu outbox ↔ processed, có alert
- [ ] Đã test: replay 1000 message từ DLQ, kết quả nghiệp vụ không đổi

---

➡️ Tiếp theo: [08 — Transactional Outbox và CDC](./08-transactional-outbox-va-cdc.md)
