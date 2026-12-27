# 11 — Messaging: Pub/Sub, List, Stream và ranh giới với Kafka

Redis có ba cơ chế messaging với **ba mô hình đảm bảo hoàn toàn khác nhau**. Chọn sai là nguồn của việc mất message âm thầm.

## 1. So sánh nền tảng

| | Pub/Sub | List (queue) | Stream |
|---|---|---|---|
| Delivery | **At-most-once**, fire-and-forget | At-least-once (nếu dùng đúng) | **At-least-once** với ack |
| Lưu trữ | Không lưu gì | Lưu đến khi pop | Lưu theo log, có thể replay |
| Consumer offline | **Mất message** | Message chờ trong list | Nhận lại được |
| Nhiều consumer | Tất cả cùng nhận (broadcast) | Cạnh tranh (mỗi msg 1 consumer) | Cả hai (consumer group hoặc độc lập) |
| Ack | Không | Không (trừ khi dùng `BLMOVE`) | Có (`XACK`, PEL) |
| Replay | Không | Không | **Có** |
| Ordering | Theo publish | FIFO | Theo ID tăng dần |
| Backpressure | Không (buffer phình) | Có (list dài) | Có (`MAXLEN`) |

---

## 2. Cơ chế

### 2.1 Pub/Sub — không phải messaging, là notification

`PUBLISH` gửi tới các subscriber **đang kết nối tại thời điểm đó**. Không có buffer, không có ack, không có persistence. Nếu subscriber vừa disconnect trong 100ms → message biến mất vĩnh viễn, không ai biết.

Ngoài ra:

- Message tích trong **client output buffer** của subscriber. Subscriber chậm → buffer phình → chạm `client-output-buffer-limit pubsub` → Redis **ngắt kết nối** subscriber đó (mất thêm message).
- Trong Cluster (RESP2), `PUBLISH` được broadcast tới **mọi node** qua cluster bus — tốn băng thông tỉ lệ với số node. Redis 7 có `SSUBSCRIBE/SPUBLISH` (sharded pub/sub) giới hạn trong slot; nên dùng cho cluster.
- **Keyspace notifications** (`notify-keyspace-events`) dùng Pub/Sub → cũng at-most-once. Đừng dùng expired event để trigger nghiệp vụ quan trọng: bạn sẽ mất event, và event `expired` còn bị **trễ** đến khi active expire quét tới (file 03).

**Dùng Pub/Sub khi:** cache invalidation broadcast (mất một event thì TTL vẫn cứu), thông báo config reload, presence, chat realtime chấp nhận mất.
**Không dùng khi:** bất kỳ thứ gì mà mất message gây sai lệch dữ liệu.

### 2.2 List làm queue

Producer `LPUSH`, consumer `BRPOP`. Đơn giản, nhanh, FIFO.

Vấn đề: `BRPOP` **lấy message ra khỏi list ngay**. Nếu consumer crash sau khi nhận nhưng trước khi xử lý xong → mất message.

Cách đúng — **reliable queue pattern**:
```
BLMOVE queue processing LEFT RIGHT 5     # atomic: lấy ra + đưa vào list "đang xử lý"
... xử lý ...
LREM processing 1 <message>              # ack thủ công
```
Cộng thêm một job quét `processing` để phát hiện message treo quá lâu và đẩy lại `queue`. Lưu ý `LREM` là O(N) — list `processing` phải ngắn.

(`RPOPLPUSH`/`BRPOPLPUSH` bị deprecated từ 6.2, thay bằng `LMOVE`/`BLMOVE`.)

Đây thực chất là **tự implement lại consumer group** — và đó chính là lý do Stream ra đời.

### 2.3 Stream — thiết kế cho messaging thật sự

**Cấu trúc**: append-only log, mỗi entry có ID `<millisecondsTime>-<sequence>` tăng đơn điệu. Lưu bằng radix tree + listpack macro node (file 02).

**Consumer group** (`XGROUP CREATE`):

- Mỗi group có con trỏ `last-delivered-id` riêng → nhiều group đọc độc lập cùng stream (giống consumer group của Kafka).
- Trong một group, mỗi message giao cho **một** consumer (`XREADGROUP ... >`).
- Message đã giao nhưng chưa `XACK` nằm trong **PEL (Pending Entries List)** kèm consumer name, thời điểm giao, số lần giao.
- `XPENDING` xem PEL; `XCLAIM`/`XAUTOCLAIM` chuyển message treo sang consumer khác (xử lý consumer chết).

```java
// Consumer loop
var msgs = redis.xreadgroup(Consumer.from("g1", "worker-3"),
        XReadArgs.Builder.block(2000).count(10),
        XReadArgs.StreamOffset.lastConsumed("stream:lead.assigned"));
for (var m : msgs) {
    try { handle(m); redis.xack("stream:lead.assigned", "g1", m.getId()); }
    catch (Exception e) { /* không ack → nằm trong PEL → sẽ được claim lại */ }
}
// Recovery loop định kỳ:
redis.xautoclaim("stream:lead.assigned", "g1", "worker-3", Duration.ofMinutes(5), "0-0");
```

**Trimming bắt buộc**: stream không tự xoá.

- `XADD stream MAXLEN ~ 1000000 * ...` — dấu `~` cho phép trim gần đúng theo biên macro node → **rẻ hơn nhiều** so với trim chính xác.
- `XTRIM stream MINID ~ <id>` — trim theo thời gian, thường hợp lý hơn theo số lượng.

**Bẫy PEL:** message không bao giờ được ack (do consumer luôn lỗi khi xử lý) sẽ nằm trong PEL **mãi mãi**, và **trimming không xoá entry còn trong PEL** khỏi bộ nhớ một cách hiệu quả. Bạn phải có **dead letter**: sau N lần deliver (`XPENDING` cho biết `delivery_count`), chuyển message sang stream DLQ và `XACK` bản gốc.

### 2.4 Stream vs Kafka — ranh giới quyết định

| Tiêu chí | Redis Stream | Kafka |
|---|---|---|
| Latency | Thấp hơn (sub-ms) | ms |
| Throughput | Cao, nhưng giới hạn 1 core/shard | Rất cao, scale theo partition |
| Retention | Giới hạn bởi **RAM** | Đĩa, hàng TB, hàng tháng |
| Durability | Async replication, có thể mất | Replication có ack (`acks=all`), rất bền |
| Ordering | Trong một stream | Trong một partition |
| Replay lịch sử | Chỉ trong phạm vi chưa trim | Toàn bộ retention |
| Ecosystem | Nghèo | Connect, Streams, Schema Registry, CDC |
| Ops | Đơn giản | Nặng |
| Exactly-once | Không | Có (transaction, idempotent producer) |

**Ranh giới thực dụng:**

- Dùng **Redis Stream** cho: hàng đợi tác vụ nội bộ (job queue), event có vòng đời ngắn (phút–giờ), khi bạn **đã có Redis** và không muốn vận hành Kafka, throughput < ~100k msg/s.
- Dùng **Kafka** cho: event backbone giữa các bounded context, dữ liệu cần retention dài, event sourcing, CDC, khi nhiều team tiêu thụ độc lập, khi mất message là không chấp nhận được.

Trong hệ thống lending: `LoanApplicationApproved` — event nghiệp vụ liên bounded context, cần audit, cần replay → **Kafka**. `SendSmsTask` — tác vụ nền, mất thì retry được → **Redis Stream** hoặc List là đủ.

**Đừng dùng Redis Stream làm event store.** RAM đắt gấp ~20–50 lần đĩa; giữ 30 ngày event trong RAM là quyết định tài chính tồi.

---

## 3. Idempotency — điều kiện bắt buộc

Cả ba cơ chế đều **at-least-once ở mức tốt nhất**. Consumer **bắt buộc** phải idempotent:

```java
// Dedup bằng chính Redis, TTL theo cửa sổ retry
Boolean fresh = redis.set("dedup:" + msgId, "1", SetArgs.Builder.nx().ex(86400));
if (fresh == null) return;   // đã xử lý
handle(msg);
```

Nhưng lưu ý: nếu process chết **giữa** `SET NX` và `handle()`, message bị đánh dấu đã xử lý mà thực ra chưa. Đúng hơn là: **làm cho chính thao tác nghiệp vụ idempotent** (upsert theo natural key, conditional update), thay vì dựa vào một cờ dedup bên ngoài.

---

## 4. Best practices

- Đặt tên stream theo event nghiệp vụ: `stream:loan.disbursed`, không phải `queue1`.
- **Luôn** `MAXLEN ~` hoặc job `XTRIM MINID` định kỳ. Stream không giới hạn = OOM chắc chắn.
- Luôn có `XAUTOCLAIM` loop và DLQ theo `delivery_count`.
- Monitor: `XLEN`, `XINFO GROUPS` (lag = `entries-read` vs `entries-added`), số entry trong PEL, tuổi của entry cũ nhất trong PEL.
- Với Pub/Sub, luôn giả định message có thể mất và thiết kế để điều đó không gây hại.
- Không dùng keyspace notification `expired` để kích hoạt nghiệp vụ (mất event + trễ không xác định). Nếu cần "làm gì đó sau X phút", dùng **delayed queue bằng ZSET** với score = timestamp thực thi, và một worker `ZRANGEBYSCORE ... LIMIT` + `ZREM` atomic bằng Lua.

## 5. Bẫy production

1. **Dùng Pub/Sub cho event nghiệp vụ** → mất event âm thầm khi deploy/restart consumer. Không có metric nào báo cho bạn.
2. **Stream không trim** → RAM tăng tuyến tính đến OOM.
3. **PEL phình** vì message độc (poison message) → không có DLQ.
4. **Consumer name trùng** giữa các pod (ví dụ hardcode `"consumer-1"`) → hai pod claim lẫn nhau, hành vi khó hiểu. Dùng hostname/pod name.
5. **`XREADGROUP` với `0` thay vì `>`** → luôn đọc lại PEL của chính mình, không nhận message mới. Đây là lỗi khi viết recovery loop lẫn với main loop.
6. **List queue tăng vô hạn** khi consumer chậm hơn producer → Redis OOM. Phải có giới hạn độ dài và chiến lược drop/backpressure.
7. **`LREM` trên list processing dài** → O(N) block server.

## 6. Câu hỏi tự kiểm tra

1. Vì sao Pub/Sub là at-most-once và điều gì cụ thể gây mất message?
2. Mô tả reliable queue bằng List, chỉ ra điểm yếu còn lại so với Stream.
3. PEL là gì, và điều gì xảy ra với một message không bao giờ được ack?
4. Bạn cần gửi SMS nhắc nợ cho 500.000 khách vào 9h sáng. Thiết kế bằng Redis, chỉ rõ cách đảm bảo không gửi trùng và không mất.
5. Khi nào bạn từ chối dùng Redis Stream và yêu cầu Kafka? Đưa ra tiêu chí định lượng.
6. Thiết kế delayed queue (thực thi sau X phút) bằng Redis mà không dùng keyspace notification.
