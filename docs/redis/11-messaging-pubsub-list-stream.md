# 11 — Messaging: Pub/Sub, List, Stream và ranh giới với Kafka

Redis có ba cơ chế messaging với **ba mô hình đảm bảo hoàn toàn khác nhau**. Chọn sai là nguồn của việc mất message âm thầm.

!!! info "Phiên bản"
    Đối chiếu với Redis 8.10.3 và Lettuce 7.8. Khác bản cũ: `XADD`/`XTRIM ... ACKED` và `XACKDEL` (8.2), `XREADGROUP ... CLAIM` (8.4), `XADD ... IDMP` chống ghi trùng (8.6), `XNACK` (8.8).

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
BLMOVE queue processing RIGHT LEFT 5     # atomic: lấy ra + đưa vào list "đang xử lý"
... xử lý ...
LREM processing 1 <message>              # ack thủ công
```
Cộng thêm một job quét `processing` để phát hiện message treo quá lâu và đẩy lại `queue`. Producer `LPUSH` (đẩy vào bên trái) thì phải lấy từ bên **phải**; lấy nhầm `LEFT` là hàng đợi thành ngăn xếp, message cũ nằm mãi ở đáy.

Lưu ý `LREM` là O(N) — list `processing` phải ngắn.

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
redis.xautoclaim("stream:lead.assigned", XAutoClaimArgs.Builder.xautoclaim(
        Consumer.from("g1", "worker-3"), Duration.ofMinutes(5), "0-0"));
```

Từ Redis 8.4, `XREADGROUP ... CLAIM <ms>` làm cả hai việc trong một lệnh: lấy message mới và nhận lại message treo quá thời gian đó, nên không cần vòng recovery riêng. Từ 8.8, consumer sắp tắt có thể chủ động trả message bằng `XNACK` thay vì để nó chờ hết thời gian.

**Trimming bắt buộc**: stream không tự xoá.

- `XADD stream MAXLEN ~ 1000000 * ...` — dấu `~` cho phép trim gần đúng theo biên macro node → **rẻ hơn nhiều** so với trim chính xác.
- `XTRIM stream MINID ~ <id>` — trim theo thời gian, thường hợp lý hơn theo số lượng.

**Bẫy PEL:** message không bao giờ được ack (do consumer luôn lỗi khi xử lý) sẽ nằm trong PEL **mãi mãi**. Bạn phải có **dead letter**: sau N lần deliver (`XPENDING` cho biết `delivery_count`), chuyển message sang stream DLQ và `XACK` bản gốc.

**Bẫy trim làm mất message:** `MAXLEN` và `MINID` mặc định xoá entry **kể cả khi nó chưa được ack**. ID vẫn còn trong PEL nhưng nội dung đã mất. Thử trên 8.10.3: ghi 3 entry, giao cả 3 cho consumer, `XTRIM s MAXLEN 1`, rồi đọc lại PEL: vẫn thấy đủ 3 ID, nhưng 2 ID không còn dữ liệu.

- Từ 8.2: thêm `ACKED` (`XADD ... MAXLEN ~ 1000000 ACKED * ...`) để chỉ trim entry mà mọi group đã ack.
- Bản cũ hơn: chọn ngưỡng lớn hơn hẳn độ trễ tệ nhất của consumer, và alert khi lag tiến gần ngưỡng.
- Dùng `ACKED` thì một group bỏ hoang sẽ giữ stream lớn mãi. Xoá group không dùng nữa.

### 2.4 Stream vs Kafka — ranh giới quyết định

| Tiêu chí | Redis Stream | Kafka |
|---|---|---|
| Latency | Thấp hơn | Cao hơn, đổi lấy ghi theo lô |
| Throughput | Cao, nhưng giới hạn 1 core/shard | Rất cao, scale theo partition |
| Retention | Giới hạn bởi **RAM** | Đĩa, hàng TB, hàng tháng |
| Durability | Async replication, có thể mất | Replication có ack (`acks=all`), rất bền |
| Ordering | Trong một stream | Trong một partition |
| Replay lịch sử | Chỉ trong phạm vi chưa trim | Toàn bộ retention |
| Ecosystem | Nghèo | Connect, Streams, Schema Registry, CDC |
| Ops | Đơn giản | Nặng |
| Exactly-once | Không | Có (transaction, idempotent producer) |

**Ranh giới thực dụng:**

- Dùng **Redis Stream** cho: hàng đợi tác vụ nội bộ (job queue), event có vòng đời ngắn (phút–giờ), khi bạn **đã có Redis** và không muốn vận hành Kafka, và một core đủ cho throughput của bạn.
- Cần hàng đợi tác vụ mà **đã có Kafka**: xem [share group](../kafka/14-share-groups.md), nó cho ack từng message giống Stream.
- Dùng **Kafka** cho: event backbone giữa các bounded context, dữ liệu cần retention dài, event sourcing, CDC, khi nhiều team tiêu thụ độc lập, khi mất message là không chấp nhận được.

Trong hệ thống lending: `LoanApplicationApproved` — event nghiệp vụ liên bounded context, cần audit, cần replay → **Kafka**. `SendSmsTask` — tác vụ nền, mất thì retry được → **Redis Stream** hoặc List là đủ.

**Đừng dùng Redis Stream làm event store.** RAM đắt hơn đĩa rất nhiều; giữ 30 ngày event trong RAM hiếm khi đáng tiền.

---

## 3. Idempotency — điều kiện bắt buộc

Không cơ chế nào ở trên cho bạn exactly-once. Đã chọn at-least-once (List đúng cách, Stream) thì consumer **bắt buộc** phải idempotent:

```java
// Dedup bằng chính Redis, TTL theo cửa sổ retry
String fresh = redis.set("dedup:" + msgId, "1", SetArgs.Builder.nx().ex(86400));
if (fresh == null) return;   // đã thấy message này rồi
handle(msg);
```

Nhưng lưu ý: nếu process chết **giữa** `SET NX` và `handle()`, message bị đánh dấu đã xử lý mà thực ra chưa. Đúng hơn là: **làm cho chính thao tác nghiệp vụ idempotent** (upsert theo natural key, conditional update), thay vì dựa vào một cờ dedup bên ngoài. Chi tiết ở [bài Idempotency](../distributed-systems/04-idempotency.md).

Phía **ghi** cũng có thể trùng: producer timeout rồi gửi lại. Từ 8.6, `XADD ... IDMP <producer> <id>` để Redis bỏ qua lần ghi trùng.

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

## 6. Case production

Không có case nào về Redis Stream đủ chi tiết để kể ở đây. Case gần nhất là **Slack**: hàng đợi job đặt trên Redis, database chậm lại, hàng đợi đầy RAM tới mức không lấy job ra được nữa vì thao tác lấy cũng cần thêm bộ nhớ. Kể ở [bài 5 của bộ Kafka](../kafka/05-downstream-va-ha-tang.md#8-case-production), vì cách họ sửa là đặt Kafka phía trước Redis.

Bài học dùng ngay được: hàng đợi trong Redis phải có **giới hạn độ dài** và alert, và giới hạn đó phải thấp hơn `maxmemory` đủ xa để còn chỗ mà rút hàng.

**Kiểm tra ngay trên hệ thống của bạn:**

```bash
redis-cli XLEN stream:lead.assigned
redis-cli XINFO GROUPS stream:lead.assigned        # lag, pending của từng group
redis-cli XPENDING stream:lead.assigned g1 - + 10  # số lần giao: lớn hơn 5 là message độc
```

So `XLEN` với `MAXLEN`. Nếu `lag + pending` của group chậm nhất đã gần bằng `MAXLEN` thì bạn sắp mất message mà không có lỗi nào được ghi ra.

---

## 7. Câu hỏi tự kiểm tra

1. Vì sao Pub/Sub là at-most-once và điều gì cụ thể gây mất message?
2. Mô tả reliable queue bằng List, chỉ ra điểm yếu còn lại so với Stream.
3. PEL là gì, và điều gì xảy ra với một message không bao giờ được ack?
4. Bạn cần gửi SMS nhắc nợ cho 500.000 khách vào 9h sáng. Thiết kế bằng Redis, chỉ rõ cách đảm bảo không gửi trùng và không mất.
5. Khi nào bạn từ chối dùng Redis Stream và yêu cầu Kafka? Đưa ra tiêu chí định lượng.
6. Thiết kế delayed queue (thực thi sau X phút) bằng Redis mà không dùng keyspace notification.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Redis, lệnh [XADD](https://redis.io/docs/latest/commands/xadd/), [XTRIM](https://redis.io/docs/latest/commands/xtrim/), [XREADGROUP](https://redis.io/docs/latest/commands/xreadgroup/), [XACKDEL](https://redis.io/docs/latest/commands/xackdel/), [XNACK](https://redis.io/docs/latest/commands/xnack/)
- Redis, [Keyspace notifications](https://redis.io/docs/latest/develop/pubsub/keyspace-notifications/): thời điểm phát sự kiện `expired`
