# 08 — Transactional Outbox và CDC

Shopify có một công cụ cứ mỗi giờ lại truy vấn các bảng xem có gì mới. Nó bỏ sót mọi row bị xoá hẳn, và không thấy những trạng thái chỉ tồn tại giữa hai lần truy vấn. Họ chuyển sang đọc thẳng log của database trên hơn 100 shard MySQL.

Bài này nói về hai kỹ thuật để database và Kafka không lệch nhau: outbox và CDC. Case ở [§8](#8-case-production).

!!! info "Phiên bản"
    Đối chiếu với tài liệu Debezium (stable) ngày 2026-12-28. Các câu SQL đã chạy trên PostgreSQL 17.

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
| Kafka **không hỗ trợ XA** | Kafka transaction không phải XA resource. KIP-939 cho producer tham gia 2PC do bên ngoài điều phối; từ 4.1 có `transaction.two.phase.commit.enable`, mặc định tắt |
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

Event trở thành **một phần state của DB**, được bảo vệ bởi cùng transaction. Việc publish sang Kafka trở thành một thao tác **retry được tới khi thành công**, vì nguồn chân lý nằm trong DB.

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
-- SAI: PostgreSQL báo "FOR UPDATE is not allowed with DISTINCT clause"
SELECT DISTINCT ON (aggregate_id) * FROM outbox_events
WHERE published_at IS NULL ORDER BY aggregate_id, id
FOR UPDATE SKIP LOCKED;
```

Cách chạy được là chia aggregate thành một số **shard** cố định và khoá theo shard:

```sql
CREATE TABLE outbox_shard (shard INT PRIMARY KEY);
INSERT INTO outbox_shard SELECT generate_series(0, 15);
```

```sql
-- Relay lặp qua từng shard 0..15, mỗi shard một transaction ngắn
BEGIN;
SELECT shard FROM outbox_shard WHERE shard = :s FOR UPDATE SKIP LOCKED;
-- Không có row trả về: instance khác đang giữ shard này → chuyển shard kế tiếp

SELECT * FROM outbox_events
WHERE published_at IS NULL
  AND mod(abs(hashtext(aggregate_id)::bigint), 16) = :s
ORDER BY id
LIMIT 100;
-- publish, rồi UPDATE published_at
COMMIT;
```

Mọi event của một aggregate luôn thuộc cùng shard, và mỗi lúc chỉ một instance giữ shard đó, nên thứ tự được giữ. Instance khác vẫn chạy song song trên các shard còn lại.

`id` tăng dần chỉ phản ánh đúng thứ tự khi các transaction ghi cùng aggregate **không chạy chồng nhau**. Khoá row của aggregate trước khi ghi outbox (`SELECT ... FOR UPDATE` hoặc optimistic lock) để bảo đảm điều này.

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
  "transforms.outbox.table.field.event.id": "event_id",
  "transforms.outbox.table.fields.additional.placement": "event_type:header"
}
```

Các dòng `table.field.*` là bắt buộc với schema ở §2, vì tên cột mặc định của Debezium khác (`id`, `aggregateid`, `aggregatetype`). Topic đích mặc định có dạng `outbox.event.<aggregate_type>`.

---

## 4. So sánh Polling vs CDC

| Tiêu chí | Polling | CDC (Debezium) |
|---|---|---|
| Độ trễ | Phụ thuộc chu kỳ polling | Thường thấp hơn, vì đọc log liên tục. Đo trên hệ thống của bạn |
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

WAL vẫn ghi lại cả INSERT lẫn DELETE. Outbox Event Router tự bỏ qua DELETE và chỉ phát INSERT, còn bảng outbox luôn **rỗng** ⇒ không cần cleanup job. Đừng `UPDATE` row trong bảng này: router coi đó là thao tác không hợp lệ. Đây là một thủ thuật đẹp, chỉ hoạt động với CDC (polling sẽ không thấy gì).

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
- Kafka ngừng hoàn toàn thì event vẫn nằm an toàn trong DB, chờ gửi sau
- Có audit trail tự nhiên trong DB
- Bảng outbox là nguồn để **reconciliation** phát hiện loại C — xem [07 §7](./07-delivery-semantics-va-idempotency.md). Nếu dùng mẹo DELETE ngay ở §4 thì **mất** lợi ích này, phải đối soát với bảng nghiệp vụ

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

Outbox thêm một bảng, một tiến trình và các alert đi kèm. Đáng với payment, order, inventory; quá mức với notification, tracking.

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
│  1. insert processed_events    │  ← ON CONFLICT DO NOTHING (bài 07)
│  2. đã có → bỏ qua             │
│  3. business logic             │  ← cùng transaction với bước 1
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

## 8. Case production

### Shopify: CDC trên hơn 100 shard MySQL

**Bối cảnh.** Shopify chạy một ứng dụng monolith chia shard trên hơn 100 database MySQL. Kho dữ liệu cần mọi thay đổi từ đó. Dự án CDC bắt đầu từ giữa 2019.

**Triệu chứng của cách cũ.** Công cụ Longboat truy vấn bảng theo `updated_at`, nhanh nhất là mỗi giờ. Nó bỏ sót row bị xoá hẳn, bỏ sót thay đổi không cập nhật `updated_at`, và chỉ thấy trạng thái cuối cùng của mỗi chu kỳ.

**Cơ chế.** Truy vấn định kỳ trả lời câu *"bây giờ dữ liệu ra sao"*. Log của database trả lời *"đã có những thay đổi nào"*. Hai câu này khác nhau, giống khác biệt giữa polling và CDC ở §4.

**Cách xử lý.**

- Mỗi shard một Debezium connector, gom mọi bảng của shard vào **một** topic. Nếu để mặc định mỗi bảng mỗi shard một topic, số topic sẽ quá lớn.
- Một ứng dụng Kafka Streams đọc các topic đó và chia lại thành topic theo bảng, key là khoá chính, bật compaction.
- p99 từ lúc ghi vào MySQL tới lúc có trong Kafka dưới 10 giây.

**Những chỗ khó họ gặp.**

| Vấn đề | Họ làm gì |
|---|---|
| Snapshot ban đầu giữ read lock hàng giờ | Chạy trên replica, viết chế độ snapshot riêng |
| Bảng thêm vào sau không được snapshot | Phải xử lý riêng |
| Record tới hàng chục MB, giới hạn message là 1 MB | Cần đường xử lý riêng cho record lớn |
| Đổi schema nội bộ làm hỏng bên đọc | Bên đọc bị buộc chặt vào mô hình dữ liệu nội bộ |

**Áp vào hệ thống của bạn.**

- Dòng cuối là lý do nên dùng **bảng outbox + CDC** cho event giữa các service, thay vì phát thẳng bảng nghiệp vụ. Đổi tên cột trong `orders` không nên làm hỏng service khác.
- CDC thẳng từ bảng nghiệp vụ hợp với đồng bộ sang kho dữ liệu hoặc search index, nơi cần đủ mọi cột.
- Thử snapshot trên bản sao có dung lượng như thật và đo thời gian trước khi chạy ở production.
- Tìm row lớn nhất trước khi bật CDC: `SELECT max(pg_column_size(t)) FROM orders t;` rồi so với `max.message.bytes` của topic.

**Giới hạn.** Case dùng MySQL. PostgreSQL có thêm rủi ro replication slot (§4) mà bài này không nói tới. Các bản Debezium sau này đã có incremental snapshot, nên chi phí khoá lúc snapshot có thể khác.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Shopify: [Capturing Every Change From Shopify's Sharded Monolith](https://shopify.engineering/capturing-every-change-shopify-sharded-monolith)
- Debezium: [Outbox Event Router](https://debezium.io/documentation/reference/stable/transformations/outbox-event-router.html)
- PostgreSQL: [SELECT, mục Locking Clause](https://www.postgresql.org/docs/current/sql-select.html#SQL-FOR-UPDATE-SHARE)

➡️ Tiếp theo: [09 — Rebalance protocol](./09-rebalance-protocol.md)
