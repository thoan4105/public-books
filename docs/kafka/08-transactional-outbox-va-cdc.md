# 08 — Transactional Outbox và CDC

> Đây là điểm phân biệt rõ ràng nhất giữa hệ thống được thiết kế bởi Senior và bởi Middle. Và là câu hỏi hầu như luôn xuất hiện ở vòng system design cấp Staff.

---

## 1. Bài toán: dual-write

```java
@Transactional
public void createOrder(CreateOrderCmd cmd) {
    Order order = orderRepository.save(new Order(cmd));   // ghi #1: PostgreSQL
    kafkaTemplate.send("orders", order.getId(), toEvent(order));  // ghi #2: Kafka
}
```

Đoạn code này **sai**, và nó xuất hiện trong rất nhiều codebase production.

### Vì sao sai

`@Transactional` chỉ bao được PostgreSQL. Kafka nằm ngoài phạm vi transaction. Có bốn kịch bản, hai trong đó phá vỡ tính nhất quán:

| Kịch bản | DB | Kafka | Kết quả |
|---|---|---|---|
| Cả hai thành công | ✅ | ✅ | Đúng |
| DB fail trước | ❌ | — | Đúng (rollback, không gửi) |
| **DB ok, Kafka fail** | ✅ | ❌ | **Order tồn tại, downstream không biết** |
| **Kafka ok, DB rollback sau** | ❌ | ✅ | **Event ma — downstream xử lý order không tồn tại** |

Kịch bản 4 tinh vi hơn: `send()` là async và đưa record vào buffer ngay, trong khi transaction commit ở cuối method. Nếu commit fail (deadlock, constraint violation), event đã bay đi rồi.

### Vì sao không dùng distributed transaction (XA/2PC)?

| Vấn đề của 2PC | Chi tiết |
|---|---|
| Kafka **không hỗ trợ XA** | Kafka transaction không phải XA resource |
| Coordinator là SPOF | Coordinator chết ⇒ resource bị khoá |
| Blocking protocol | Participant phải giữ lock tới khi có quyết định |
| Throughput sụp | Nhiều round-trip, lock giữ lâu |

2PC không phải là lựa chọn thực tế. Ngành đã hội tụ về hướng khác: **chấp nhận eventual consistency, đảm bảo atomicity bằng cách chỉ ghi vào một nơi.**

---

## 2. Transactional Outbox — nguyên lý

**Ý tưởng cốt lõi: biến hai lần ghi thành một lần ghi.**

```
┌─────────────────────────────────────┐
│  MỘT transaction PostgreSQL         │
│                                     │
│   INSERT INTO orders (...)          │
│   INSERT INTO outbox_events (...)   │
│                                     │
│   → nguyên tử theo đúng nghĩa ACID  │
└─────────────────────────────────────┘
              │
              ▼  (tiến trình riêng, bất đồng bộ)
     ┌──────────────────┐
     │ Relay / Publisher │ ──────► Kafka
     └──────────────────┘
```

Event trở thành **một phần state của DB**, được bảo vệ bởi cùng transaction. Việc publish sang Kafka trở thành một thao tác **có thể retry vô hạn** mà không mất mát, vì nguồn chân lý nằm trong DB.

### Schema

```sql
CREATE TABLE outbox_events (
    id              BIGSERIAL PRIMARY KEY,
    event_id        UUID        NOT NULL UNIQUE,
    aggregate_type  TEXT        NOT NULL,      -- 'Order'
    aggregate_id    TEXT        NOT NULL,      -- dùng làm Kafka key
    event_type      TEXT        NOT NULL,      -- 'OrderCreated'
    payload         JSONB       NOT NULL,
    headers         JSONB,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at    TIMESTAMPTZ                -- NULL = chưa gửi
);

-- Partial index: chỉ index row chưa gửi → index nhỏ, quét nhanh
CREATE INDEX idx_outbox_unpublished
    ON outbox_events (id)
    WHERE published_at IS NULL;
```

Chi tiết đáng chú ý: **partial index**. Bảng outbox có thể có hàng chục triệu row lịch sử, nhưng số row chưa gửi luôn nhỏ (vài chục tới vài nghìn). Partial index giữ cho index chỉ chứa đúng phần đó ⇒ index nằm gọn trong shared_buffers, query polling gần như miễn phí.

Nếu dùng index thường trên `published_at`, PostgreSQL sẽ phải duy trì index trên toàn bộ bảng và query planner có thể chọn seq scan khi thống kê lệch.

### Ghi vào outbox

```java
@Transactional
public void createOrder(CreateOrderCmd cmd) {
    Order order = orderRepository.save(new Order(cmd));
    outboxRepository.save(OutboxEvent.builder()
        .eventId(UUID.randomUUID())
        .aggregateType("Order")
        .aggregateId(order.getId().toString())
        .eventType("OrderCreated")
        .payload(objectMapper.valueToTree(toEvent(order)))
        .build());
    // Không gọi Kafka ở đây. Một transaction, một nguồn chân lý.
}
```

---

## 3. Relay: hai cách triển khai

### 3.1. Polling publisher

```java
@Scheduled(fixedDelay = 500)
@Transactional
public void publishPending() {
    List<OutboxEvent> batch = outboxRepository.lockNextBatch(100);
    for (OutboxEvent e : batch) {
        kafkaTemplate.send(topicFor(e), e.getAggregateId(), e.getPayload())
                     .join();               // chờ ACK — chấp nhận chậm để chắc chắn
        e.setPublishedAt(Instant.now());
    }
}
```

```sql
-- lockNextBatch: SKIP LOCKED cho phép nhiều instance chạy song song an toàn
SELECT * FROM outbox_events
WHERE published_at IS NULL
ORDER BY id
LIMIT :n
FOR UPDATE SKIP LOCKED;
```

`FOR UPDATE SKIP LOCKED` là chi tiết then chốt: instance A khoá 100 row đầu, instance B **bỏ qua** chúng và lấy 100 row tiếp theo, không chờ. Không có nó, các instance sẽ xếp hàng và bạn mất hết lợi ích của việc chạy nhiều replica.

**Cảnh báo về ordering**: `SKIP LOCKED` cho phép instance B publish event id=150 trước khi instance A publish event id=100. Nếu cần ordering theo aggregate, phải khoá theo `aggregate_id`:

```sql
-- Chỉ lấy event thuộc các aggregate chưa bị instance khác giữ
SELECT DISTINCT ON (aggregate_id) *
FROM outbox_events
WHERE published_at IS NULL
ORDER BY aggregate_id, id
FOR UPDATE SKIP LOCKED;
```

### 3.2. CDC với Debezium — cách tôi ưu tiên

Debezium đọc **WAL của PostgreSQL** (logical replication slot), phát hiện INSERT vào `outbox_events` và publish sang Kafka.

```
PostgreSQL WAL → logical decoding → Debezium connector
    → EventRouter SMT → Kafka topic
```

Cấu hình với Outbox Event Router:

```json
{
  "connector.class": "io.debezium.connector.postgresql.PostgresConnector",
  "plugin.name": "pgoutput",
  "table.include.list": "public.outbox_events",
  "transforms": "outbox",
  "transforms.outbox.type": "io.debezium.transforms.outbox.EventRouter",
  "transforms.outbox.route.by.field": "aggregate_type",
  "transforms.outbox.table.field.event.key": "aggregate_id",
  "transforms.outbox.table.field.event.payload": "payload",
  "transforms.outbox.table.fields.additional.placement": "event_type:header"
}
```

---

## 4. So sánh Polling vs CDC

| Tiêu chí | Polling | CDC (Debezium) |
|---|---|---|
| Độ trễ | 100ms – vài giây (theo interval) | ~10–100ms |
| Tải lên DB | Query lặp liên tục | Đọc WAL, gần như không thêm tải query |
| Hạ tầng thêm | Không | **Kafka Connect cluster** — cần vận hành |
| Ordering | Cần thiết kế cẩn thận (SKIP LOCKED) | Theo đúng thứ tự WAL, chính xác |
| Cần bảng outbox? | Có | Có (khuyến nghị) hoặc đọc thẳng bảng nghiệp vụ |
| Xoá row đã gửi | Cần job cleanup | Có thể `DELETE` ngay sau `INSERT` trong cùng transaction (!) |
| Debug | Dễ — chỉ là code Java | Khó hơn — cần hiểu replication slot, connector state |
| Điểm gãy đặc thù | Job scheduler chết | **Replication slot đầy ⇒ WAL không được xoá ⇒ đầy disk DB** |

### Mẹo với CDC: INSERT rồi DELETE ngay

Với Debezium, bạn có thể làm thế này:

```sql
BEGIN;
INSERT INTO orders (...);
INSERT INTO outbox_events (...);
DELETE FROM outbox_events WHERE event_id = ...;   -- xoá ngay!
COMMIT;
```

WAL vẫn ghi lại cả INSERT lẫn DELETE, Debezium vẫn bắt được INSERT, nhưng bảng outbox luôn **rỗng** ⇒ không cần cleanup job, không phình bảng. Đây là một thủ thuật đẹp, chỉ hoạt động với CDC (polling sẽ không thấy gì).

### Rủi ro lớn nhất của CDC: replication slot

Nếu Debezium connector chết và không ai để ý, PostgreSQL **không thể xoá WAL** vì slot vẫn giữ vị trí đọc. WAL tích tụ ⇒ đầy disk ⇒ **database sập hoàn toàn**.

Đây là một sự đánh đổi thật sự: bạn đổi rủi ro "mất event" lấy rủi ro "sập database". Bắt buộc phải alert:

```sql
SELECT slot_name,
       pg_size_pretty(pg_wal_lsn_diff(pg_current_wal_lsn(), restart_lsn)) AS lag
FROM pg_replication_slots;
```

Alert khi lag > vài GB. Và cân nhắc `max_slot_wal_keep_size` (PostgreSQL 13+) để giới hạn — nhưng hiểu rằng khi vượt giới hạn, slot bị invalidate và bạn **mất event**, phải resync.

---

## 5. Trade-off tổng thể của Outbox

### Được gì

- **Atomicity thật** giữa state change và event — loại bỏ hoàn toàn failure loại D
- Event không bao giờ mất, kể cả khi Kafka down toàn bộ
- Có audit trail tự nhiên trong DB
- Bảng outbox là nguồn để **reconciliation** phát hiện loại C — xem [07 §7](./07-delivery-semantics-va-idempotency.md)

### Mất gì

| Chi phí | Chi tiết |
|---|---|
| **Latency tăng** | Thêm một chặng: DB → relay → Kafka |
| **Ghi DB tăng gấp đôi** | Mỗi thao tác nghiệp vụ có thêm 1 INSERT + WAL |
| **Bảng phình** | Cần partition + cleanup, hoặc dùng thủ thuật DELETE ngay |
| **Vẫn là at-least-once** | Relay có thể publish 2 lần nếu crash sau `send()` trước khi update `published_at` ⇒ **consumer vẫn phải idempotent** |
| Vận hành phức tạp hơn | Thêm một tiến trình (polling) hoặc một cluster (Connect) |

Điểm cuối rất quan trọng và hay bị bỏ qua: **outbox không loại bỏ nhu cầu idempotency.** Nó giải quyết bài toán "mất event" (loại D), không giải quyết bài toán "duplicate". Hai thứ này độc lập.

---

## 6. Khi nào **không** cần outbox

Đừng áp dụng một cách máy móc. Không cần outbox khi:

1. **Event không critical** — analytics, log, metrics. Mất vài event không sao.
2. **Không có DB write đi kèm** — chỉ forward message từ Kafka sang Kafka. Dùng EOS thay thế.
3. **Kafka chính là nguồn chân lý** — event sourcing thuần, không có DB riêng.
4. **Có thể tái tạo event từ state** — nếu có job đối soát định kỳ đủ nhanh so với SLA, có thể chấp nhận publish trực tiếp + reconciliation.

Đánh giá thực tế: outbox thêm khoảng 20–30% độ phức tạp cho luồng ghi. Đáng với payment, order, inventory; quá mức với notification, tracking.

---

## 7. Mẫu kiến trúc hoàn chỉnh

```
┌──────────────┐
│  API / Cmd   │
└──────┬───────┘
       │ @Transactional
       ▼
┌────────────────────────────────┐
│ PostgreSQL                     │
│  orders          (state)       │
│  outbox_events   (event)       │  ← MỘT transaction
└──────┬─────────────────────────┘
       │ WAL / polling
       ▼
┌──────────────┐
│ Debezium /   │  at-least-once
│ Relay        │
└──────┬───────┘
       ▼
┌──────────────┐
│    Kafka     │  key = aggregate_id → ordering theo aggregate
└──────┬───────┘
       ▼
┌────────────────────────────────┐
│ Consumer                       │
│  1. check processed_events     │  ← idempotency (file 07)
│  2. business logic             │  ← cùng transaction
│  3. insert processed_events    │
└──────┬─────────────────────────┘
       │
       ▼
┌────────────────────────────────┐
│ Reconciliation job (5 phút/lần)│
│  outbox LEFT JOIN processed    │  ← phát hiện loại C & D
│  → alert nếu có row lệch       │
└────────────────────────────────┘
```

Ba lớp bảo vệ, mỗi lớp giải quyết một vấn đề khác nhau:

| Lớp | Giải quyết | Failure mode bị loại bỏ |
|---|---|---|
| Outbox | Dual-write | D (never arrived) |
| Idempotency | Duplicate | (không phải failure, nhưng là hệ quả của at-least-once) |
| Reconciliation | Mọi thứ còn sót | C (skipped) |

Không lớp nào thay thế được lớp nào.

---

➡️ Tiếp theo: [09 — Rebalance protocol](./09-rebalance-protocol.md)
