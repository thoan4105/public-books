# 00 — Tổng quan và framework chẩn đoán

## 1. Vấn đề với câu hỏi "message không được xử lý"

!!! info "Phiên bản"
    Lệnh trong bài đã đối chiếu với Kafka 4.4 ngày 2026-12-28.

Đây là mô tả **triệu chứng**, không phải nguyên nhân — và nó gộp chung nhiều tình huống có bản chất ngược nhau. Bắt đầu debug từ câu hỏi này thì gần như chắc chắn sẽ đi lòng vòng.

Một sai lầm chẩn đoán rất dễ mắc:

> Mở `kafka-consumer-groups.sh --describe`, thấy `LAG = 0`, kết luận "Kafka ổn, chắc lỗi ở chỗ khác".

Kết luận này **sai về mặt logic**, vì nó dựa trên một giả định không đúng: rằng lag phản ánh việc xử lý.

## 2. First principles: Kafka thật sự đảm bảo cái gì?

Kafka là một **distributed append-only log**. Nó cung cấp đúng ba thứ:

1. Append record vào partition, gán offset tăng đơn điệu
2. Replicate record theo cấu hình durability
3. Cho phép consumer đọc từ một offset bất kỳ, và **lưu hộ** một con số offset cho mỗi `(group, topic, partition)`

Danh sách trên **không có** mục nào tên là "đảm bảo message được xử lý". Kafka không biết gì về business logic của bạn. Nó chỉ biết một con số.

Hệ quả trực tiếp:

```
lag = LOG-END-OFFSET − CURRENT-OFFSET
```

`CURRENT-OFFSET` là con số mà **chính consumer của bạn** đã ghi vào topic `__consumer_offsets`. Nếu code của bạn commit offset trước khi xử lý xong, thì lag = 0 nghĩa là "tôi đã hứa là xử lý xong rồi", không phải "tôi đã xử lý xong".

> **Lag = 0 không chứng minh message đã được xử lý. Nó chỉ chứng minh offset đã được commit.**

Đây là câu quan trọng nhất trong toàn bộ series.

## 3. Đường đi của một message

Muốn debug có hệ thống thì phải có bản đồ. Mỗi mũi tên dưới đây là một chỗ message có thể chết:

```
[App code]
   │  (1) gọi send() — có kiểm tra Future không?
   ▼
[Producer: serializer → partitioner → RecordAccumulator]
   │  (2) batch có được gửi đi không? buffer full? delivery.timeout?
   ▼
[Broker leader: ghi vào page cache + log segment]
   │  (3) acks=? min.insync.replicas thoả mãn?
   ▼
[ISR replication → High Watermark tiến lên]
   │  (4) LSO có bị transaction treo chặn không? (read_committed)
   ▼
[Retention: segment còn tồn tại không?]
   │  (5) retention.ms / retention.bytes có xoá mất không?
   ▼
[Consumer fetch → poll() trả về batch]
   │  (6) deserialize được không? (poison pill)
   ▼
[Business logic trong listener thread]
   │  (7) có timeout không? có vượt max.poll.interval không?
   ▼
[Commit offset]
        (8) commit trước hay sau business logic?
```

## 4. Phương pháp: cắt nhị phân trên chuỗi này

Đừng đoán mò từ đầu. Chọn một điểm giữa và trả lời câu hỏi nhị phân: **message có tới đây không?**

Điểm cắt tự nhiên nhất là **broker log** — vì nó chia bài toán thành hai nửa hoàn toàn độc lập.

```bash
# Message có thật sự nằm trong log không?
kafka-console-consumer.sh --bootstrap-server $BS \
  --topic orders \
  --partition 3 \
  --offset 158200 \
  --max-messages 5 \
  --formatter-property print.key=true \
  --formatter-property print.timestamp=true
# Kafka < 4.2: dùng --property thay cho --formatter-property
```

| Kết quả | Kết luận | Đọc tiếp file |
|---|---|---|
| Không thấy message | Vấn đề ở nửa **trước** broker | [02 — Producer side](./02-producer-side.md) |
| Thấy message | Vấn đề ở nửa **sau** broker | [04 — Consumer side](./04-consumer-side.md) |
| Thấy khi dùng `read_uncommitted`, không thấy khi `read_committed` | Hanging transaction chặn LSO | [03 — Broker side](./03-broker-side.md) |

Lưu ý khi debug bằng `kafka-console-consumer`: **luôn dùng `--group` khác hoặc không dùng group**, và cẩn thận với `isolation.level` mặc định (`read_uncommitted`) — nó sẽ cho bạn thấy cả những message mà consumer thật (`read_committed`) không nhìn thấy. Chính sự khác biệt này là manh mối.

## 5. Ba câu hỏi mở đầu mọi incident

Trước khi động vào bất cứ config nào, trả lời ba câu:

**Câu 1: Consumer có đang sống không?**

```bash
kafka-consumer-groups.sh --bootstrap-server $BS --describe --group order-processor
```

Cột `CONSUMER-ID` rỗng ⇒ không có member nào trong group. Đây không phải vấn đề Kafka, đây là vấn đề app: container đã stop, pod crash, hoặc auth fail. Xem [04 §5](./04-consumer-side.md).

**Câu 2: Consumer có đang tiến không?**

Chạy lệnh trên hai lần cách nhau 30 giây, so sánh `CURRENT-OFFSET`.

- Không đổi ⇒ **Stuck**
- Tăng nhưng chậm hơn `LOG-END-OFFSET` ⇒ **Slow**

Hai cái này cần cách xử lý **ngược nhau**: Stuck thì scale out vô ích (thậm chí có hại), Slow thì scale out có thể hiệu quả.

**Câu 3: Lag có phản ánh sự thật không?**

Nếu lag = 0 mà nghiệp vụ vẫn báo thiếu, thì bạn đang ở loại C hoặc D trong [01](./01-phan-loai-failure-modes.md), và mọi dashboard sẽ nói dối bạn.

Cách kiểm chứng độc lập: đối chiếu **số lượng** ở hai đầu.

```sql
-- Đếm event đã produce (nếu có outbox / audit log)
SELECT count(*) FROM outbox_events
WHERE created_at BETWEEN ? AND ? AND aggregate_type = 'ORDER';
```

```bash
# Đếm record thực tế trong topic trong cùng khoảng thời gian
# Chạy hai lần, với mốc đầu và mốc cuối khoảng thời gian, rồi lấy hiệu từng partition
kafka-get-offsets.sh --bootstrap-server $BS --topic orders --time <timestamp_ms>
```

Topic thiếu so với outbox là dấu hiệu mạnh của loại D (never arrived). Nếu hai con số khớp mà DB downstream vẫn thiếu, đó là loại C (skipped).

Hiệu offset chỉ là **ước lượng**: topic dùng transaction có thêm bản ghi điều khiển chiếm offset, topic compact thì đã mất bớt record, còn producer gửi lại thì đếm dư. Khi cần kết luận chắc chắn, đối chiếu theo `event_id` như ở [07 §7](./07-delivery-semantics-va-idempotency.md).

## 6. Nguyên tắc vận hành rút ra

1. **Không bao giờ tin một metric duy nhất.** Lag, throughput, error rate, và số lượng nghiệp vụ phải được đối chiếu chéo.
2. **Phân loại trước, sửa sau.** 5 phút phân loại tiết kiệm 2 giờ sửa nhầm chỗ.
3. **Mọi thao tác trong listener phải có trần thời gian cứng.** Đây không phải best practice, đây là điều kiện tồn tại — xem [04 §1](./04-consumer-side.md).
4. **Nghi ngờ code của mình và downstream trước khi nghi ngờ broker.** Nhưng đừng loại trừ broker: [case Allegro](./02-producer-side.md#8-case-production) có gốc rễ ở tận filesystem.

---

## 7. Framework này áp vào sự cố thật ra sao

Các case trong bộ tài liệu, xếp theo câu hỏi đã giúp tìm ra nguyên nhân:

| Sự cố | Dấu hiệu ban đầu dễ đánh lừa | Câu hỏi tách được vấn đề | Đọc |
|---|---|---|---|
| trivago | CPU 10%, thread rảnh, lag vẫn tăng | Consumer đang *chờ* gì? | [04 §10](./04-consumer-side.md#10-case-production) |
| Cloudflare | Health check xanh, không xử lý gì | Offset có *tiến* không? | [10 §9](./10-observability-va-runbook.md#9-case-production) |
| Very Good Security | Thêm consumer thì chậm hơn | Group có ổn định không? | [09 §8](./09-rebalance-protocol.md#8-case-production) |
| Slack | DB đã hồi phục, hàng đợi vẫn kẹt | Chỗ nào đầy *sau* DB? | [05 §8](./05-downstream-va-ha-tang.md#8-case-production) |
| Allegro | Trung vị vài ms, p999 tới 3 giây | Request chậm nằm ở broker hay client? | [02 §8](./02-producer-side.md#8-case-production) |

Muốn luyện cách phân loại, làm các kịch bản ở [bài lab](./15-lab.md): mỗi kịch bản cho thấy một kiểu dấu hiệu khác nhau trên cùng lệnh `--describe`.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Apache Kafka 4.4: [Upgrading](https://kafka.apache.org/44/getting-started/upgrade/) — các tham số dòng lệnh bị thay thế
- Apache Kafka 4.4: [Consumer configs](https://kafka.apache.org/44/configuration/consumer-configs/)

➡️ Tiếp theo: [01 — Phân loại failure modes](./01-phan-loai-failure-modes.md)
