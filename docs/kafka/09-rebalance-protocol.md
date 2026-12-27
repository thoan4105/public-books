# 09 — Rebalance protocol: internals

Rebalance là nguồn gốc của phần lớn sự cố consumer. Hiểu nó ở mức cơ chế là điều kiện để debug được [04 §1](./04-consumer-side.md).

---

## 1. Hai loại timeout — phân biệt cho đúng

Đây là câu hỏi phỏng vấn kinh điển, và cũng là hiểu nhầm phổ biến nhất.

| | `session.timeout.ms` | `max.poll.interval.ms` |
|---|---|---|
| Mặc định | 45.000ms (Kafka ≥ 3.0) | 300.000ms |
| Do thread nào duy trì | **Heartbeat thread** (background) | **Main thread** (gọi `poll()`) |
| Phát hiện điều gì | Process/network chết | Xử lý quá lâu / treo |
| Trigger khi | Không nhận heartbeat trong khoảng này | Không gọi `poll()` lại trong khoảng này |
| Ràng buộc | `heartbeat.interval.ms ≈ session.timeout.ms / 3` | Nên > thời gian xử lý p99 của cả batch |

### Vì sao Kafka tách làm hai?

Trước Kafka 0.10.1, chỉ có `session.timeout.ms`, và heartbeat được gửi **trong** `poll()`. Hậu quả: muốn xử lý lâu thì phải tăng `session.timeout.ms` lên rất cao, nhưng như thế thì khi consumer chết thật, group phải chờ rất lâu mới phát hiện.

Kafka tách heartbeat ra background thread để phân tách hai mối quan tâm:

- **Liveness của process** → heartbeat thread, timeout ngắn, phát hiện nhanh
- **Liveness của việc xử lý** → main thread, timeout dài, cho phép xử lý lâu

Hệ quả thực tế: **consumer bị treo trong business logic vẫn gửi heartbeat bình thường.** Nó không bị kick vì `session.timeout`, mà bị kick vì `max.poll.interval`. Đây là lý do tăng `session.timeout.ms` không bao giờ sửa được rebalance loop do xử lý chậm.

### Bẫy với static membership

Với `group.instance.id`, khi consumer vượt `max.poll.interval.ms`, nó bị kick nhưng **`group.instance.id` vẫn được giữ chỗ** tới khi `session.timeout.ms` hết. Điều này có thể làm rebalance chậm hơn dự kiến trong tình huống consumer treo (khác với tình huống restart nhanh mà static membership được thiết kế để tối ưu).

---

## 2. Eager rebalance (RangeAssignor, RoundRobinAssignor)

### Trình tự

```
1. Coordinator phát hiện thay đổi (join/leave/timeout)
2. Gửi REBALANCE_IN_PROGRESS trong heartbeat response
3. TẤT CẢ consumer revoke TẤT CẢ partition       ← stop-the-world
4. Tất cả gửi JoinGroup
5. Coordinator chọn một consumer làm group leader
6. Leader tính assignment, gửi qua SyncGroup
7. Coordinator phân phối assignment
8. Consumer bắt đầu fetch trở lại
```

Bước 3 là vấn đề: **toàn bộ group ngừng xử lý** trong suốt quá trình. Với group lớn (50+ member) và nhiều partition, có thể mất vài chục giây.

### Hệ quả: rebalance storm

```
Pod A bị OOMKilled
  → rebalance #1 (toàn group dừng ~10s)
Pod A restart, join lại
  → rebalance #2 (dừng thêm ~10s)
Pod A lại OOMKilled (vì nguyên nhân gốc chưa sửa)
  → rebalance #3
  ...
```

Group không bao giờ xử lý được gì. Đây là lý do một pod lỗi có thể làm sập toàn bộ pipeline.

### RangeAssignor còn có vấn đề riêng

`RangeAssignor` chia partition theo dải, **theo từng topic độc lập**. Với consumer subscribe nhiều topic có ít partition, nó gây phân bổ lệch: consumer đầu tiên nhận partition 0 của mọi topic, consumer cuối có thể không nhận gì.

Đây là mặc định lịch sử của Kafka và là một mặc định tồi cho hầu hết trường hợp.

---

## 3. Cooperative rebalance (CooperativeStickyAssignor)

### Nguyên lý: incremental

```
Vòng 1: Consumer chỉ revoke những partition SẼ BỊ chuyển đi
        → những partition khác VẪN TIẾP TỤC được xử lý
Vòng 2: Assign những partition vừa được giải phóng
```

Không có stop-the-world. Chỉ những partition thực sự di chuyển mới bị gián đoạn.

### Trade-off

| | Eager | Cooperative |
|---|---|---|
| Downtime khi rebalance | Toàn group | Chỉ partition di chuyển |
| Số vòng rebalance | 1 | **2** |
| Tổng thời gian rebalance | Ngắn hơn | Dài hơn (nhưng không chặn) |
| Độ phức tạp | Thấp | Cao hơn |
| Sticky (giữ nguyên assignment cũ) | Không | Có |

Điểm hay bị bỏ qua: cooperative **không nhanh hơn**, nó chỉ **không chặn**. Tổng thời gian có thể dài hơn vì cần 2 vòng. Cái bạn được là throughput không về 0.

### Migration — không thể đổi trực tiếp

Không thể đổi thẳng từ `RangeAssignor` sang `CooperativeStickyAssignor` bằng một lần rolling deploy, vì hai protocol không tương thích.

Phải làm **hai giai đoạn**:

```properties
# Deploy 1: khai báo cả hai, thứ tự quan trọng
partition.assignment.strategy=org.apache.kafka.clients.consumer.RangeAssignor,\
org.apache.kafka.clients.consumer.CooperativeStickyAssignor

# Chờ TẤT CẢ instance đã chạy config trên

# Deploy 2: bỏ RangeAssignor
partition.assignment.strategy=org.apache.kafka.clients.consumer.CooperativeStickyAssignor
```

Nhảy cóc bước này ⇒ group không thể hình thành, consumer kẹt trong vòng lặp JoinGroup.

---

## 4. Static membership

```properties
group.instance.id=order-consumer-0
session.timeout.ms=45000
```

### Cơ chế

Bình thường, `member.id` được coordinator cấp mới mỗi lần join ⇒ restart = member mới = rebalance.

Với `group.instance.id`, consumer có danh tính **ổn định**. Khi shutdown:

- Consumer **không** gửi `LeaveGroup`
- Coordinator giữ assignment cũ
- Nếu consumer quay lại trong `session.timeout.ms` với cùng `group.instance.id` ⇒ nhận lại đúng partition cũ ⇒ **không rebalance**

### Ứng dụng: rolling deploy không rebalance

```
terminationGracePeriod + thời gian khởi động < session.timeout.ms
```

Ví dụ: shutdown 10s + startup 20s = 30s < 45s ⇒ rolling deploy hoàn toàn không gây rebalance.

Đây là cải thiện rất lớn với group nhiều member. Từ chỗ mỗi lần deploy gây N lần rebalance (N = số pod), xuống còn 0.

### Yêu cầu và rủi ro

**Yêu cầu**: `group.instance.id` phải ổn định giữa các lần restart ⇒ trên k8s cần **StatefulSet** (Deployment sinh tên pod ngẫu nhiên).

```yaml
env:
  - name: KAFKA_GROUP_INSTANCE_ID
    valueFrom:
      fieldRef:
        fieldPath: metadata.name    # order-consumer-0, -1, -2 với StatefulSet
```

**Rủi ro**: nếu consumer chết thật (không quay lại), partition của nó **không được gán lại** cho tới khi `session.timeout.ms` hết. Với `session.timeout.ms=45s`, đó là 45 giây không ai xử lý partition đó.

Đây là đánh đổi rõ ràng: **giảm rebalance khi deploy, đổi lấy phát hiện chậm hơn khi chết thật.** Với hệ thống deploy nhiều lần mỗi ngày, đánh đổi này thường có lợi.

---

## 5. Kết hợp: cấu hình khuyến nghị

```properties
partition.assignment.strategy=org.apache.kafka.clients.consumer.CooperativeStickyAssignor
group.instance.id=${HOSTNAME}
session.timeout.ms=45000
heartbeat.interval.ms=3000
max.poll.interval.ms=300000
max.poll.records=50
```

Ba cơ chế bổ trợ nhau:

| Cơ chế | Giải quyết |
|---|---|
| Static membership | Rebalance khi **deploy** (tình huống thường xuyên nhất) |
| Cooperative | Giảm tác động khi rebalance **vẫn xảy ra** |
| `max.poll.records` thấp | Ngăn rebalance do xử lý chậm ngay từ gốc |

---

## 6. `CommitFailedException` — hiểu đúng thông điệp

```
CommitFailedException: Offset commit cannot be completed since the consumer
is not part of an active group for auto partition assignment...
```

Nghĩa là: consumer đã bị kick khỏi group **trước khi** kịp commit. Gần như luôn luôn là do vượt `max.poll.interval.ms`.

Điều quan trọng phải hiểu: **những message trong batch đó đã được xử lý rồi**, nhưng offset không commit được ⇒ chúng sẽ được xử lý lại. Nếu có side effect ra ngoài (gọi API, gửi email), side effect đó đã xảy ra và sẽ xảy ra lần nữa.

Đây là bằng chứng trực tiếp cho thấy vì sao idempotency không phải tuỳ chọn — xem [07](./07-delivery-semantics-va-idempotency.md).

---

## 7. Monitoring rebalance

| Metric | Ngưỡng bất thường |
|---|---|
| `kafka_consumer_coordinator_rebalance_rate_per_hour` | > 2/h |
| `kafka_consumer_coordinator_rebalance_latency_avg` | > 5000ms |
| `kafka_consumer_coordinator_failed_rebalance_rate_per_hour` | > 0 |
| `kafka_consumer_coordinator_last_rebalance_seconds_ago` | Giảm liên tục = đang loop |

Dấu hiệu nhận biết rebalance loop nhanh nhất trong incident:

```bash
# Chạy 3 lần cách nhau 15s — CONSUMER-ID đổi mỗi lần = đang loop
for i in 1 2 3; do
  kafka-consumer-groups.sh --bootstrap-server $BS --describe --group $G \
    | awk 'NR>1 {print $7}' | sort -u
  echo "---"; sleep 15
done
```

---

➡️ Tiếp theo: [10 — Observability và runbook](./10-observability-va-runbook.md)
