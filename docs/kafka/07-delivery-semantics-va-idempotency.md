# 07 — Delivery semantics và idempotency

Điện thoại gửi một event lên Segment. Server đã nhận, nhưng mạng đứt trước khi điện thoại kịp nhận phản hồi, nên nó gửi lại. Khoảng 0,6% event của Segment tới nơi hơn một lần theo cách này, và không cấu hình Kafka nào phát hiện được: với Kafka, đó là hai message khác nhau.

Case đầy đủ ở [§9](#9-case-production).

!!! info "Phiên bản"
    Đối chiếu với Kafka 4.4 ngày 2026-12-28. Các đoạn SQL đã chạy trên PostgreSQL 17.

Đây là bài quan trọng nhất về mặt kiến trúc. Mọi cơ chế retry, DLQ, replay ở [06](./06-chien-luoc-error-handling.md) chỉ **an toàn** khi tầng này đúng.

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

Đáng chú ý: `enable.auto.commit=true` là at-least-once khi xử lý tuần tự, nhưng **thành at-most-once** khi bạn đẩy việc sang thread khác hoặc đóng consumer lúc batch còn dở. Kết quả chạy thử ở [01 §4](./01-phan-loai-failure-modes.md).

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
| Throughput giảm | Mỗi transaction thêm các lượt gọi tới TransactionCoordinator và bản ghi điều khiển ở từng partition |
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
    event_id       UUID NOT NULL,
    consumer_group TEXT NOT NULL,
    event_date     DATE NOT NULL,      -- ngày TẠO event, lấy từ chính event
    processed_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (event_id, consumer_group, event_date)
) PARTITION BY RANGE (event_date);

CREATE TABLE processed_events_2026_12 PARTITION OF processed_events
    FOR VALUES FROM ('2026-12-01') TO ('2027-01-01');
```

```java
@Transactional
public void process(OrderEvent event) {
    int inserted = jdbc.sql("""
            INSERT INTO processed_events (event_id, consumer_group, event_date)
            VALUES (:id, :group, :date)
            ON CONFLICT DO NOTHING
            """)
        .param("id", event.eventId())
        .param("group", GROUP_ID)
        .param("date", event.createdDate())
        .update();

    if (inserted == 0) {
        meterRegistry.counter("event.duplicate.skipped").increment();
        return;   // đã xử lý rồi
    }
    doBusinessLogic(event);   // cùng transaction với insert ở trên
}
```

**Đừng bắt `DuplicateKeyException` rồi chạy tiếp.** Trên PostgreSQL, một câu lệnh lỗi làm hỏng cả transaction: mọi câu sau đó nhận `current transaction is aborted`. `ON CONFLICT DO NOTHING` không sinh lỗi nên transaction vẫn dùng được.

Điểm then chốt: **insert và business logic phải nằm trong cùng một transaction DB.** Nếu tách ra, bạn tạo ra một dual-write mới.

Vì sao phải có cột `consumer_group`: cùng một event có thể được nhiều group xử lý (order-service, notification-service, analytics). Không có cột này, group thứ hai sẽ bị coi là duplicate.

**Cleanup**: bảng này phình rất nhanh. Chia partition theo thời gian rồi drop partition cũ, thay vì `DELETE` hàng triệu row gây bloat.

PostgreSQL bắt buộc cột chia partition phải nằm trong primary key, và đây là chỗ dễ sai. Nếu chia theo `processed_at`, một event được xử lý lại vào tháng sau sẽ rơi vào partition khác và **lọt qua** kiểm tra trùng. Vì vậy ở trên dùng `event_date` lấy từ event: cùng một event luôn có cùng ngày, dù xử lý lúc nào.

Giữ partition lâu hơn khoảng thời gian dài nhất mà một event có thể quay lại, gồm cả retention của DLT.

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

    if (order.getStatus().isAtOrAfter(OrderStatus.SHIPPED)) {
        return;                                  // trùng: đã qua bước này rồi
    }
    if (order.getStatus() != OrderStatus.PAID) {
        // Tới sớm: OrderPaid chưa được xử lý. KHÔNG được bỏ qua
        throw new EventArrivedTooEarlyException(order.getId(), order.getStatus());
    }
    order.setStatus(OrderStatus.SHIPPED);
}
```

Phải phân biệt hai trường hợp. Nếu gộp thành "sai trạng thái thì bỏ qua", event tới **sớm** sẽ bị vứt đi, và đơn hàng kẹt ở `PAID` mãi mãi. Exception ở trên cần được retry, hoặc lưu event lại chờ.

Ưu điểm lớn: nó nhận ra **cả duplicate lẫn out-of-order**. Đây là lý do state machine explicit đáng đầu tư trong hệ thống event-driven, dù ban đầu trông có vẻ thừa.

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

### Mẫu: ghi ý định trước, thực hiện sau

```java
@Transactional
public void handle(PaymentRequested event) {
    // Bước 1: chỉ ghi ý định, ON CONFLICT DO NOTHING theo eventId
    paymentIntentRepo.insertIfAbsent(event.getEventId(), event.getAmount(), PENDING);
}

// Bước 2: worker riêng, vừa là đường chạy chính vừa là đường phục hồi
@Scheduled(fixedDelay = 500)
public void executePending() {
    // claimBatch: UPDATE ... SET locked_until = now() + interval '1 minute'
    //             WHERE id IN (SELECT ... FOR UPDATE SKIP LOCKED) RETURNING *
    for (var intent : paymentIntentRepo.claimBatch(50)) {
        // eventId làm idempotency key: gọi lại lần hai không trừ tiền hai lần
        gateway.charge(intent.amount(), /* Idempotency-Key */ intent.eventId());
        paymentIntentRepo.markCompleted(intent.eventId());
    }
}
```

Hay gặp cách gọi gateway trong `@TransactionalEventListener(AFTER_COMMIT)`. Cách đó nhanh hơn, nhưng process chết ngay sau commit thì không ai gọi nữa, nên đằng nào cũng cần worker quét lại. Dùng luôn worker thì chỉ có một đường để kiểm thử.

Hai điểm cần nắm:

1. **`Idempotency-Key` phía provider**: Stripe, Adyen, hầu hết payment gateway hiện đại đều hỗ trợ. Nếu downstream **không** hỗ trợ, bạn không thể đạt exactly-once — chỉ có thể giảm xác suất và có cơ chế đối soát.
2. **Idempotency key của provider có hạn dùng.** Intent còn PENDING lâu hơn hạn đó thì phải hỏi trạng thái giao dịch trước khi gọi lại. Alert khi có intent PENDING quá lâu.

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

Chạy job này mỗi 5 phút và alert khi có kết quả. Đây là cách trực tiếp nhất để chủ động phát hiện loại C và D, vì Kafka không có metric nào cho việc này.

Với hệ thống nghiêm túc, reconciliation không phải là thứ "nice to have". Nó là lớp bảo vệ cuối cùng khi mọi thứ khác đã thất bại.

---

## 8. Checklist

- [ ] `enable.auto.commit=false`
- [ ] Mỗi event có `eventId` ổn định do **producer** sinh (không phải consumer)
- [ ] PK của bảng idempotency có `event_id` và `consumer_group`; nếu chia partition thì theo ngày **tạo** event
- [ ] Insert idempotency + business logic trong **cùng một transaction**
- [ ] Bảng idempotency được partition và cleanup định kỳ
- [ ] Side effect ra ngoài dùng idempotency key của provider
- [ ] Reconciliation job đối chiếu outbox ↔ processed, có alert
- [ ] Đã test: replay 1000 message từ DLQ, kết quả nghiệp vụ không đổi

---

## 9. Case production

### Segment: khử trùng 200 tỷ message

**Bối cảnh.** Segment nhận event từ SDK trên điện thoại và trình duyệt rồi chuyển tiếp. Bài viết tháng 6/2017, trong ba tháng hệ thống khử trùng đã xử lý 200 tỷ message.

**Triệu chứng.** Khoảng 0,6% event tới nhiều hơn một lần trong vòng 4 tuần. Client gửi lại sau khi mất mạng, có khi cách lần đầu nhiều ngày.

**Cơ chế.** Trùng lặp sinh ra **trước** Kafka nên idempotent producer hay transaction (§2) không giúp được. Chỉ có `messageId` do client sinh ra mới nhận diện được.

**Cách xử lý.**

- Đưa event vào Kafka với key là `messageId`. Mọi bản trùng rơi vào cùng partition, tức cùng một worker, nên **không cần khoá phân tán**.
- Mỗi worker giữ các id đã thấy trong RocksDB trên đĩa cục bộ. Bloom filter trả lời nhanh "chưa từng thấy", là trường hợp phổ biến nhất.
- Cách này thay cho Memcached, vốn phải giữ toàn bộ id trong bộ nhớ. Tổng cộng khoảng 60 tỷ key, 1,5 TB.
- Ghi vào RocksDB và ghi ra Kafka không nguyên tử. Họ chọn **topic đầu ra làm nguồn chân lý**: khi khởi động lại, worker đọc topic đầu ra để cập nhật lại RocksDB.
- Cửa sổ khử trùng giới hạn theo **dung lượng**, không theo thời gian. Nếu cửa sổ tụt dưới 24 giờ thì gọi người trực.

**Áp vào hệ thống của bạn.**

- `eventId` phải do **nơi sinh ra sự kiện** tạo, và giữ nguyên khi gửi lại. Tạo ở API gateway thì mỗi lần client gửi lại là một id mới.
- Có một database quan hệ và lượng event vừa phải thì bảng `processed_events` (§4.1) đơn giản hơn nhiều. Mô hình của Segment hợp khi lượng id quá lớn cho database.
- Dù dùng cách nào, hãy đo **cửa sổ khử trùng thực tế** (id cũ nhất còn giữ là bao lâu) và alert khi nó ngắn hơn thời gian gửi lại dài nhất.

**Giới hạn.** Trùng lặp đến ngoài cửa sổ vẫn lọt. Tiêu đề bài gốc nói "exactly once", nhưng phạm vi thật là khử trùng trong một cửa sổ hữu hạn.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Segment: [Delivering Billions of Messages Exactly Once](https://www.twilio.com/en-us/blog/insights/exactly-once-delivery)
- PostgreSQL: [Table Partitioning](https://www.postgresql.org/docs/current/ddl-partitioning.html) — giới hạn của primary key trên bảng chia partition
- PostgreSQL: [INSERT ... ON CONFLICT](https://www.postgresql.org/docs/current/sql-insert.html)

➡️ Tiếp theo: [08 — Transactional Outbox và CDC](./08-transactional-outbox-va-cdc.md)
