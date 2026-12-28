# 09 — Rebalance protocol: internals

Tháng 6/2025, một service của Very Good Security đọc topic 100 partition bằng 100 consumer. Log đầy `CommitFailedError`, `JoinGroup` hết thời gian chờ, và broker giữ vai trò coordinator có lưu lượng mạng gần gấp đôi các broker khác. Họ thử tăng lên 400 consumer. Mọi thứ tệ hơn và phải lùi lại.

Vì sao thêm máy lại làm group chậm đi? Case đầy đủ ở [§8](#8-case-production). Trước đó cần hiểu rebalance diễn ra thế nào, và vì sao Kafka 4 có hẳn một protocol mới.

!!! info "Phiên bản"
    Đối chiếu với tài liệu Kafka 4.4 và Spring Boot 4.2.1 (client 4.4.0) ngày 2026-12-28. Có hai protocol cùng tồn tại:

    - **`classic`**: vẫn là mặc định của client. §2–4 nói về protocol này.
    - **`consumer`** (KIP-848): dùng được trong production từ Kafka 4.0, broker 4.0+ bật sẵn, client phải tự bật. Xem §5.

    Theo lộ trình của KIP-1274, Kafka 5.0 dự kiến đổi mặc định của client sang `consumer`.

---

## 1. Hai loại timeout — phân biệt cho đúng

Đây là câu hỏi phỏng vấn kinh điển, và cũng là chỗ hay hiểu nhầm.

| | `session.timeout.ms` | `max.poll.interval.ms` |
|---|---|---|
| Mặc định | 45.000ms (Kafka ≥ 3.0) | 300.000ms |
| Do thread nào duy trì | **Heartbeat thread** (background) | **Main thread** (gọi `poll()`) |
| Phát hiện điều gì | Process/network chết | Xử lý quá lâu / treo |
| Ai phát hiện | Coordinator ở broker | Chính client |
| Ràng buộc | `heartbeat.interval.ms` không quá 1/3 `session.timeout.ms` | Lớn hơn thời gian xử lý cả batch ở trường hợp xấu |
| Với `group.protocol=consumer` | Không dùng được ở client, broker quyết định | Vẫn có hiệu lực |

### Vì sao Kafka tách làm hai?

Trước Kafka 0.10.1 chỉ có `session.timeout.ms`, và heartbeat được gửi **trong** `poll()`. Muốn xử lý lâu thì phải tăng `session.timeout.ms`, nhưng như thế thì khi consumer chết thật, group phải chờ rất lâu mới biết.

Tách heartbeat ra thread riêng (KIP-62) cho phép đo hai thứ độc lập:

- **Process còn sống không** → heartbeat, timeout ngắn, phát hiện nhanh
- **Việc xử lý còn tiến không** → `poll()`, timeout dài, cho phép xử lý lâu

Hệ quả thực tế: **consumer treo trong business logic vẫn gửi heartbeat bình thường** cho tới khi hết `max.poll.interval.ms`. Vì vậy tăng `session.timeout.ms` không sửa được rebalance loop do xử lý chậm.

### Bẫy với static membership

Khi vượt `max.poll.interval.ms`, consumer thường chủ động gửi `LeaveGroup` và partition được gán lại ngay. Consumer có `group.instance.id` thì chỉ **ngừng heartbeat**, partition nằm chờ thêm tới khi hết `session.timeout.ms`. Tức là khi listener treo, static member hồi phục chậm hơn.

---

## 2. Eager rebalance (RangeAssignor, RoundRobinAssignor, StickyAssignor)

### Trình tự

```
1. Coordinator phát hiện thay đổi (join/leave/timeout)
2. Báo REBALANCE_IN_PROGRESS trong heartbeat response
3. TẤT CẢ consumer trả lại TẤT CẢ partition      ← stop-the-world
4. Tất cả gửi JoinGroup
5. Coordinator chọn một consumer làm group leader
6. Leader tính assignment, gửi qua SyncGroup
7. Coordinator phân phối assignment
8. Consumer bắt đầu fetch trở lại
```

Bước 3 khiến cả group ngừng xử lý. Bước 4 là một **rào chắn chung**: coordinator phải chờ mọi member join lại, nên một member đang bận xử lý batch dài bắt cả group chờ theo, tối đa tới `max.poll.interval.ms` của nó.

### Hệ quả: rebalance storm

```
Pod A bị OOMKilled        → rebalance #1
Pod A restart, join lại   → rebalance #2
Pod A lại OOMKilled       → rebalance #3 ...
```

Một pod lỗi kéo cả group dừng theo từng chu kỳ restart của nó.

### RangeAssignor còn có vấn đề riêng

`RangeAssignor` chia partition theo dải, **theo từng topic độc lập**. Consumer đăng ký nhiều topic ít partition sẽ bị chia lệch: consumer đầu nhận partition 0 của mọi topic, consumer cuối có thể không nhận gì.

---

## 3. Cooperative rebalance (CooperativeStickyAssignor)

```
Vòng 1: Consumer chỉ trả lại những partition SẼ CHUYỂN ĐI
        → các partition khác vẫn tiếp tục được xử lý
Vòng 2: Giao những partition vừa được trả
```

| | Eager | Cooperative |
|---|---|---|
| Phần bị gián đoạn | Toàn group | Chỉ partition di chuyển |
| Số vòng rebalance | 1 | 2 khi có partition đổi chủ |
| Tổng thời gian | Ngắn hơn | Dài hơn, nhưng không chặn |

Cooperative **không nhanh hơn**, nó chỉ **không chặn**. Phép thử ở §5 cho thấy rõ điều này.

### Đổi từ Range sang Cooperative

Từ Kafka 3.0, giá trị mặc định của `partition.assignment.strategy` là danh sách `[RangeAssignor, CooperativeStickyAssignor]`. Group chọn assignor mà mọi member đều hỗ trợ, nên hiện tại vẫn chạy Range, nhưng ai cũng đã biết Cooperative. Vì vậy:

- **Đang dùng mặc định**: chỉ cần **một lần** rolling deploy để bỏ `RangeAssignor` khỏi danh sách.
- **Đang ghi đè chỉ một assignor eager** (hoặc client cũ hơn 3.0): cần **hai lần**. Lần một khai báo cả hai, chờ mọi instance chạy xong; lần hai bỏ assignor cũ.

```properties
partition.assignment.strategy=org.apache.kafka.clients.consumer.CooperativeStickyAssignor
```

Bỏ qua bước trung gian ở trường hợp thứ hai thì member mới bị từ chối với `InconsistentGroupProtocolException`, vì group không còn assignor chung.

Nếu broker và client đều đã ở 4.x, cân nhắc đi thẳng tới §5.

---

## 4. Static membership

```properties
group.instance.id=order-consumer-0
session.timeout.ms=45000
```

Bình thường, restart nghĩa là một member mới và một lần rebalance. Với `group.instance.id`, consumer có danh tính **ổn định**: khi tắt nó không gửi `LeaveGroup`, và nếu quay lại trong `session.timeout.ms` thì nhận lại đúng partition cũ, **không rebalance**.

```
thời gian shutdown + thời gian khởi động  <  session.timeout.ms
```

Ví dụ shutdown 10s + khởi động 20s = 30s < 45s ⇒ rolling deploy không gây rebalance.

`group.instance.id` phải ổn định qua các lần restart và **không trùng nhau**, nên trên Kubernetes cần **StatefulSet**:

```yaml
env:
  - name: KAFKA_GROUP_INSTANCE_ID
    valueFrom:
      fieldRef:
        fieldPath: metadata.name    # order-consumer-0, -1, -2 với StatefulSet
```

Với Spring Kafka, khi `concurrency > 1` container tự thêm hậu tố `-n` cho từng thread để không trùng.

**Đánh đổi**: consumer chết thật thì partition của nó bỏ trống tới khi hết `session.timeout.ms`. Giảm rebalance lúc deploy, đổi lấy phát hiện chậm hơn lúc hỏng.

---

## 5. Protocol mới: `group.protocol=consumer` (KIP-848)

### Khác gì về cơ chế

| | `classic` | `consumer` |
|---|---|---|
| Ai tính assignment | Một consumer được chọn làm leader | Coordinator ở broker |
| Đồng bộ | Cả group phải JoinGroup/SyncGroup cùng lúc | Từng member hội tụ riêng qua heartbeat |
| Kiểu thu hồi | Tuỳ assignor | Luôn incremental |
| Session timeout, heartbeat | Cấu hình ở client | Cấu hình ở broker hoặc theo group |
| Assignor | `partition.assignment.strategy` | `group.remote.assignor`: `uniform` (mặc định) hoặc `range` |

Điểm quan trọng nhất là **không còn rào chắn chung**. Một member chậm chỉ làm chậm phần partition mà nó đang phải trả lại.

### Chạy thử: thêm member thứ tư vào group 12 partition

Ba consumer đang giữ mỗi người 4 partition, thêm người thứ tư. Đếm số partition bị thu hồi và thời gian tới khi chia đều 3–3–3–3:

| Cấu hình | Partition bị thu hồi | Thời gian hội tụ |
|---|---|---|
| `classic` + Range | **12 / 12** | 1,5 giây |
| `classic` + CooperativeSticky | 3 / 12 | 4,5 giây |
| `consumer` + `uniform` | 3 / 12 | 5,2 giây |

Range hội tụ nhanh nhất nhưng bắt cả group dừng. Hai cách còn lại lâu hơn vì phải chờ các nhịp heartbeat, song 9 partition không chuyển đi vẫn được xử lý suốt thời gian đó. (Đo một lần, một broker nhúng, listener rảnh. Con số chỉ minh hoạ cơ chế; group lớn và bận sẽ khác nhiều.)

### Bật trong Spring Boot

```yaml
spring:
  kafka:
    consumer:
      properties:
        group.protocol: consumer
        # group.remote.assignor: uniform   # mặc định của broker
```

Phải **bỏ** các cấu hình client không còn dùng được: `session.timeout.ms`, `heartbeat.interval.ms`, `partition.assignment.strategy`. Giá trị tương ứng nằm ở broker:

| Broker config | Mặc định |
|---|---|
| `group.consumer.session.timeout.ms` | 45 giây |
| `group.consumer.heartbeat.interval.ms` | 5 giây |

Muốn đổi cho riêng một group thì đặt ở mức group:

```bash
kafka-configs.sh --bootstrap-server $BS --alter \
  --entity-type groups --entity-name order-processor \
  --add-config consumer.session.timeout.ms=60000
```

### Chuyển đổi không dừng hệ thống

1. Broker ở 4.0 trở lên. Kiểm tra bằng `kafka-features.sh --bootstrap-server $BS describe`: `group.version` phải là 1.
2. Đối chiếu assignor: Range → `range`; CooperativeSticky, Sticky, RoundRobin → `uniform`.
3. Rolling deploy với `group.protocol=consumer`. Khi member mới đầu tiên vào, group được chuyển sang protocol mới; member cũ vẫn chạy chung được.
4. Muốn quay lui thì làm ngược lại. Group về `classic` khi member dùng protocol mới cuối cùng rời đi.

**Chưa nên chuyển** nếu bạn dùng assignor tự viết ở client (không được hỗ trợ), hoặc cần gán partition theo rack (chưa hỗ trợ đầy đủ tới 4.4).

---

## 6. Chọn cấu hình nào?

| Tình huống | Chọn |
|---|---|
| Broker và client 4.x, không có assignor riêng | `group.protocol=consumer` |
| Broker còn 3.x | `classic` + `CooperativeStickyAssignor` |
| Deploy nhiều lần mỗi ngày, state cục bộ lớn | Thêm static membership |

```properties
# Với protocol classic
partition.assignment.strategy=org.apache.kafka.clients.consumer.CooperativeStickyAssignor
session.timeout.ms=45000
heartbeat.interval.ms=3000
max.poll.interval.ms=300000
max.poll.records=50
```

Không protocol nào cứu được listener chậm. Chạy thử 20 record, mỗi record 1,5 giây, `max.poll.records=10`, `max.poll.interval.ms=10000`, khoảng 50 giây:

| Protocol | Số member | Lượt xử lý | Record khác nhau đã xử lý | Đã commit |
|---|---|---|---|---|
| `classic` | 1 | 33 | 10 | Chưa |
| `classic` | 2 | 29 | 10 | Chưa |
| `consumer` | 2 | 32 | 10 | Chưa |
| `consumer` | 1 | 20 | **20** | 20 |

Dòng cuối là ngoại lệ dễ đánh lừa: group chỉ có một member dùng protocol mới thì vẫn tiến được, nhiều khả năng vì lúc đó group trống nên broker chấp nhận commit. Thử ở máy dev với một instance thấy ổn, lên production với hai instance là lặp. Giữ thời gian xử lý batch có trần ([04 §1](./04-consumer-side.md)) vẫn là việc phải làm trước.

---

## 7. `CommitFailedException` và cách theo dõi

```
CommitFailedException: Offset commit cannot be completed since the consumer
is not part of an active group for auto partition assignment...
```

Consumer đã ra khỏi group **trước khi** kịp commit, thường do vượt `max.poll.interval.ms`. Bạn sẽ gặp exception này khi tự gọi `commitSync()`. Với Spring Kafka 4.2 ở mức log mặc định, dấu hiệu thấy được là dòng WARN `consumer poll timeout has expired`. Những message trong batch đó **đã được xử lý rồi** nhưng sẽ được xử lý lại. Email đã gửi, API đã gọi thì sẽ xảy ra lần nữa. Vì vậy idempotency không phải tuỳ chọn, xem [07](./07-delivery-semantics-va-idempotency.md).

| Metric | Bất thường khi |
|---|---|
| `kafka_consumer_coordinator_rebalance_rate_per_hour` | Tăng ngoài giờ deploy |
| `kafka_consumer_coordinator_rebalance_latency_avg` | Tăng so với mức thường ngày |
| `kafka_consumer_coordinator_failed_rebalance_rate_per_hour` | > 0 |
| `kafka_consumer_coordinator_last_rebalance_seconds_ago` | Cứ tăng một chút lại về gần 0 |

Trong lúc có sự cố với protocol `classic`:

```bash
# CONSUMER-ID đổi giữa các lần đo = member bị loại rồi vào lại
for i in 1 2 3; do
  kafka-consumer-groups.sh --bootstrap-server $BS --describe --group $G \
    | awk 'NR>1 {print $7}' | sort -u
  echo "---"; sleep 15
done
```

Mẹo này **không dùng được** với `group.protocol=consumer`: client tự sinh member id và giữ nguyên suốt đời process (KIP-1082), kể cả khi rời group rồi vào lại. Khi đó dựa vào metric và log `consumer poll timeout has expired`.

---

## 8. Case production

### Very Good Security: thêm consumer làm group nghẽn hơn

**Bối cảnh.** Tháng 6/2025. Service Python (aiokafka) đọc topic 100 partition, chạy 25 pod × 4 consumer = 100 consumer. Cụm Kafka 2.8.1, 3 broker.

**Triệu chứng.** `CommitFailedError`, `JoinGroup` hết thời gian chờ, và broker làm coordinator của group có lưu lượng mạng khoảng gấp đôi các broker còn lại.

**Phản ứng đầu tiên.** Tăng lên 400 consumer. Với 100 partition thì ít nhất 300 consumer không có việc, nhưng vẫn tham gia mọi vòng rebalance. Tình hình xấu đi và họ lùi lại.

**Cơ chế.** Assignor là round robin, tức eager (§2): mỗi thay đổi thành viên bắt cả 100 consumer dừng và join lại. Rào chắn chung càng nhiều member càng khó qua kịp. Member trễ hạn thì bị loại, việc bị loại lại tạo ra rebalance mới. Batch xử lý lâu khiến vòng này dễ khởi động hơn.

**Cách xử lý.** Họ đổi đồng thời nhiều thứ:

| Tham số (tên bên Java) | Trước | Sau |
|---|---|---|
| Assignor | RoundRobin | CooperativeSticky |
| `session.timeout.ms` | 30s | 60s |
| `heartbeat.interval.ms` | — | 20s |
| `request.timeout.ms` | 60s | 120s |
| `max.poll.interval.ms` | 300s | 600s |
| `max.poll.records` | 10 | 5 |

Để có assignor cooperative họ phải nâng aiokafka từ 0.8 lên 0.12. Kết quả ghi trong bài: từ 13 lên 135 request mỗi giây.

**Áp vào hệ thống của bạn.**

- Số consumer không vượt số partition. Phần dư không xử lý gì mà vẫn làm rebalance nặng thêm.
- So lưu lượng của broker coordinator với các broker khác. Tìm coordinator bằng `kafka-consumer-groups.sh --describe --state --group $G`.
- Với broker 4.x, `group.protocol=consumer` bỏ hẳn rào chắn chung, tức xử lý đúng gốc của sự cố này thay vì nới timeout.
- Đổi từng nhóm tham số và đo lại, để biết cái nào có tác dụng.

**Giới hạn.** Nhiều thay đổi được đưa vào cùng nhau nên không tách được phần đóng góp của từng cái. `max.poll.interval.ms` 10 phút cũng nghĩa là listener treo thật thì 10 phút sau mới bị phát hiện. Client Python nên hành vi chi tiết có thể khác Java.

Rebalance còn có thể do chính health check gây ra, xem case Cloudflare ở [10 §9](./10-observability-va-runbook.md#9-case-production). Muốn tự tạo một rebalance loop để quan sát, làm [lab 1](./15-lab.md).

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Very Good Security: [Solving Kafka Rebalancing Issues: A Case Study](https://www.verygoodsecurity.com/blog/posts/solving-kafka-rebalancing-issues-a-case-study)
- Apache Kafka 4.4: [Consumer Rebalance Protocol](https://kafka.apache.org/44/operations/consumer-rebalance-protocol/) — bảng ánh xạ assignor, cách chuyển đổi, giới hạn, lộ trình
- Apache Kafka 4.4: [Consumer configs](https://kafka.apache.org/44/configuration/consumer-configs/)
- [KIP-848](https://cwiki.apache.org/confluence/display/KAFKA/KIP-848%3A+The+Next+Generation+of+the+Consumer+Rebalance+Protocol) — thiết kế protocol mới
- [KIP-1082](https://cwiki.apache.org/confluence/display/KAFKA/KIP-1082%3A+Require+Client-Generated+IDs+over+the+ConsumerGroupHeartbeat+RPC) — vòng đời của member id

➡️ Tiếp theo: [10 — Observability và runbook](./10-observability-va-runbook.md)
