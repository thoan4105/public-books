# 03 — Broker side: message có nhưng không "nhìn thấy được"

Tầng này ít gặp hơn consumer side, nhưng khi gặp thì **rất khó chẩn đoán**, vì triệu chứng thường bị quy nhầm cho app.

---

## 1. High Watermark vs LSO — và hanging transaction

### Ba con trỏ trong một partition

```
        ┌──────────────────────────────────────────────┐
 offset │ 0 ......... HW ..... LSO ......... LEO       │
        └──────────────────────────────────────────────┘
                       ▲        ▲             ▲
                       │        │             └─ Log End Offset:
                       │        │                record mới nhất leader đã ghi
                       │        └─ Last Stable Offset:
                       │           offset trước transaction đang mở cũ nhất
                       └─ High Watermark:
                          offset đã replicate đủ ISR
```

| Con trỏ | Ý nghĩa | Ai bị giới hạn bởi nó |
|---|---|---|
| **LEO** | Leader đã ghi tới đâu | Không ai (nội bộ) |
| **HW** | Đã replicate đủ ISR | Consumer `read_uncommitted` |
| **LSO** | Trước transaction đang mở cũ nhất | Consumer `read_committed` |

Quan hệ: `LSO ≤ HW ≤ LEO`.

### Hanging transaction — case tinh vi nhất trong Kafka

Kịch bản:

```
t=0    Producer mở transaction, ghi record tại offset 1000
t=1    Producer bị SIGKILL (OOMKilled) — chưa commit, chưa abort
t=2    Producer khác ghi record 1001–5000, commit bình thường
       → LEO = 5000, HW = 5000
       → nhưng LSO vẫn = 1000, vì transaction tại 1000 còn treo
t=3    Consumer read_committed: KHÔNG NHẬN ĐƯỢC GÌ CẢ
```

Consumer bị chặn **hoàn toàn**, kể cả với những message đã commit hợp lệ sau đó. Vì Kafka phải giữ ordering: không thể giao record 1001 khi chưa biết record 1000 sẽ commit hay abort.

### Triệu chứng đặc trưng

- Lag tăng vọt
- Consumer **không có traffic nào** — không log, không exception
- Không rebalance
- Thread dump: listener thread đang idle ở `poll()`

Rất dễ bị chẩn đoán nhầm thành "consumer treo" và bị xử lý bằng cách restart pod — vô ích, vì vấn đề ở broker.

### Chẩn đoán

```bash
# Đọc bằng read_uncommitted — nếu thấy message thì vấn đề nằm ở LSO
kafka-console-consumer.sh --bootstrap-server $BS --topic orders \
  --partition 3 --offset 1000 --max-messages 5 \
  --consumer-property isolation.level=read_uncommitted
```

Thấy message với `read_uncommitted` nhưng không thấy với `read_committed` ⇒ xác nhận hanging transaction.

Metric broker cần theo dõi: `kafka.server:type=ReplicaManager,name=LastStableOffsetLag` — bình thường phải sát 0.

### Xử lý

Transaction treo sẽ tự động bị abort khi `transaction.timeout.ms` hết (mặc định 60s, trần broker là `transaction.max.timeout.ms` = 15 phút). Nếu treo lâu hơn thế, dùng `kafka-transactions.sh` (Kafka ≥ 3.0):

```bash
kafka-transactions.sh --bootstrap-server $BS find-hanging --topic orders
kafka-transactions.sh --bootstrap-server $BS abort \
  --topic orders --partition 3 --start-offset 1000
```

### Bài học kiến trúc

`isolation.level=read_committed` không miễn phí. Nó gắn **availability của consumer** vào **sức khoẻ của producer**. Một producer chết sai thời điểm có thể chặn cả pipeline.

Chỉ bật `read_committed` khi thật sự dùng transaction. Nếu không dùng transaction mà vẫn bật, bạn trả cái giá mà không nhận lợi ích gì.

---

## 2. Retention xoá message trước khi consumer đọc kịp

### Cơ chế

```properties
retention.ms=604800000        # 7 ngày
retention.bytes=-1            # không giới hạn theo dung lượng
segment.ms=604800000
```

Retention hoạt động ở mức **segment**, không phải record. Segment chỉ bị xoá khi **toàn bộ** record trong nó đã quá hạn, và segment đang active không bao giờ bị xoá. Nghĩa là dữ liệu thực tế thường sống lâu hơn `retention.ms` một chút — đây là nguồn gốc của việc "sao vẫn còn đọc được message cũ hơn retention".

### Hậu quả khi consumer tụt lại quá xa

Consumer đang ở offset đã bị xoá ⇒ `OffsetOutOfRangeException` ⇒ client tự động áp dụng `auto.offset.reset`:

| Giá trị | Hành vi | Hậu quả |
|---|---|---|
| `latest` | Nhảy tới cuối log | **Bỏ qua toàn bộ backlog trong im lặng.** Lag về 0 ngay lập tức |
| `earliest` | Về đầu log | Xử lý lại từ đầu ⇒ bão duplicate |
| `none` | Ném exception | Consumer chết — nhưng ít nhất bạn biết |

Đây chính là lời giải thích cho hiện tượng: **lag đang 5 triệu bỗng về 0 sau một đêm mà không ai xử lý gì.** Không có phép màu nào cả, dữ liệu đã mất.

### Chính kiến

Với topic quan trọng, `auto.offset.reset=none` + alert là lựa chọn đúng hơn `latest`. Fail loud còn hơn mất im lặng. `latest` chỉ hợp lý cho dữ liệu thực sự vứt bỏ được (metrics, heartbeat, telemetry).

---

## 3. `offsets.retention.minutes` — bẫy của topic low-traffic

Topic `__consumer_offsets` cũng có retention riêng. Nếu một consumer group **không commit offset nào** trong `offsets.retention.minutes` (mặc định 7 ngày từ Kafka 2.0; trước đó chỉ 24 giờ), entry của group bị xoá.

Lần sau consumer khởi động, coordinator không tìm thấy offset ⇒ coi như group mới ⇒ áp dụng `auto.offset.reset`.

### Ai hay dính?

- Topic reconciliation chạy cuối tháng
- Topic của môi trường staging bị tắt cuối tuần
- Consumer group dự phòng chỉ bật khi có sự cố

Điểm cần lưu ý: từ Kafka 2.1 trở đi, offset chỉ bắt đầu đếm retention **sau khi group trở thành empty** (không còn member). Group vẫn đang chạy nhưng không có message mới thì không bị xoá offset. Đây là cải tiến quan trọng — nhưng nếu bạn scale consumer về 0 (KEDA, HPA min=0) thì đồng hồ bắt đầu chạy.

---

## 4. ISR shrink

### Cơ chế

Follower bị coi là out-of-sync khi không fetch kịp trong `replica.lag.time.max.ms` (mặc định 30s). Broker co ISR lại.

Khi `|ISR| < min.insync.replicas`:

- Producer với `acks=all` ⇒ `NotEnoughReplicasException`
- Consumer vẫn đọc bình thường (HW không tiến, nhưng dữ liệu cũ vẫn có)

### Nguyên nhân thường gặp

| Nguyên nhân | Dấu hiệu |
|---|---|
| Disk I/O bão hoà trên follower | `iostat` await cao, `UnderReplicatedPartitions` > 0 |
| Network giữa AZ chậm/đứt | ISR co theo cụm AZ |
| GC pause dài trên broker | `UnderReplicatedPartitions` dao động theo chu kỳ |
| Broker bị quá tải do partition skew | Một broker có nhiều leader hơn hẳn |

Metric bắt buộc phải alert: `kafka.server:type=ReplicaManager,name=UnderReplicatedPartitions` — giá trị bình thường là **0**. Bất kỳ giá trị nào khác 0 kéo dài > 5 phút đều là sự cố.

---

## 5. Unclean leader election

```properties
unclean.leader.election.enable=false   # mặc định từ Kafka 0.11
```

Khi tất cả replica trong ISR đều chết, có hai lựa chọn:

| Cấu hình | Hành vi | Đánh đổi |
|---|---|---|
| `false` | Partition offline, chờ ISR replica sống lại | Chọn **consistency**, mất availability |
| `true` | Bầu một out-of-sync replica lên leader | Chọn **availability**, **log truncation ⇒ mất message đã ACK** |

`true` nghĩa là: message đã được broker xác nhận `acks=all` **vẫn có thể biến mất**, và consumer đã đọc nó rồi có thể thấy offset đó giờ chứa nội dung khác.

Đây là biểu hiện trực tiếp của CAP: khi partition xảy ra, phải chọn C hoặc A.

**Chính kiến:** với hệ thống tài chính, đơn hàng, kho — luôn để `false`. Downtime có thể giải thích với khách hàng; mất giao dịch thì không. Với telemetry/log pipeline, `true` là hợp lý.

---

## 6. Log compaction — nguồn "message biến mất" hợp pháp

Với `cleanup.policy=compact`, Kafka chỉ giữ **record cuối cùng của mỗi key**. Record cũ hơn bị xoá khi cleaner chạy.

Hệ quả cho consumer đọc lại từ đầu: bạn sẽ **không thấy đầy đủ lịch sử**, chỉ thấy state cuối. Nếu logic nghiệp vụ giả định nhận được mọi transition (state machine, event sourcing), nó sẽ sai.

Ngoài ra, **tombstone** (record với `value = null`) đánh dấu xoá key. Consumer phải xử lý `null` value tường minh, nếu không sẽ `NullPointerException` — một dạng poison pill.

Điểm dễ nhầm: compaction **không đảm bảo** record cũ đã biến mất ngay. Đoạn head của log (chưa được cleaner quét) vẫn có thể chứa nhiều bản của cùng một key. Đừng viết logic dựa trên giả định "mỗi key chỉ xuất hiện một lần".

---

## 7. Bảng tổng hợp broker-side

| Vấn đề | Triệu chứng đặc trưng | Metric để phát hiện |
|---|---|---|
| Hanging transaction | Consumer im hoàn toàn, lag tăng | `LastStableOffsetLag` |
| Retention xoá mất | Lag đột ngột về 0 | Log `OffsetOutOfRange` phía client |
| Offset retention | Consumer đọc lại từ đầu/cuối sau khi bật lại | Kiểm tra `__consumer_offsets` |
| ISR shrink | Producer lỗi `NotEnoughReplicas` | `UnderReplicatedPartitions` |
| Unclean election | Offset "quay ngược", dữ liệu đổi | `UncleanLeaderElectionsPerSec` |
| Compaction | Đọc lại thiếu lịch sử | Kiểm tra `cleanup.policy` |

---

➡️ Tiếp theo: [04 — Consumer side](./04-consumer-side.md)
