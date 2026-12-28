# 02 — Producer side: message chưa từng tồn tại

Cụm Kafka chính của Allegro trả lời produce request với trung vị vài mili giây, nhưng p999 lên tới 3 giây. CPU, mạng và bản thân Kafka đều không cho thấy điều gì bất thường. Nguyên nhân nằm ở nơi ít ai nhìn: journal của filesystem.

Bài này đi từ lời gọi `send()` tới lúc broker xác nhận, tức những chỗ message có thể biến mất hoặc kẹt lại. Case ở [§8](#8-case-production).

!!! info "Phiên bản"
    Đối chiếu với tài liệu Kafka 4.4 ngày 2026-12-28.

Khi debug loại **D (never arrived)**, đây là nơi phải soi. Đặc điểm chung của mọi lỗi ở tầng này: **chúng im lặng theo mặc định**.

---

## 1. `send()` không kiểm tra kết quả — lỗi #1

```java
// SAI — lỗi biến mất hoàn toàn
kafkaTemplate.send(topic, key, payload);
```

### Vì sao im lặng?

`KafkaProducer.send()` là **asynchronous**. Nó chỉ làm hai việc:

1. Serialize + chọn partition
2. Ghi record vào `RecordAccumulator` (buffer trong memory)

Rồi return ngay một `Future`. Việc gửi thật sự do **Sender thread** (background I/O thread) thực hiện sau đó.

Nếu Sender thread gặp `TimeoutException`, `RecordTooLargeException`, `NotEnoughReplicasException`, `UnknownTopicOrPartitionException` — exception đó được đặt vào `Future`. Nếu không ai đọc `Future` và không có callback, exception **chết trong im lặng**.

Kết quả: app log sạch, metric đẹp, message không tồn tại.

### Cách viết đúng

```java
kafkaTemplate.send(topic, key, payload)
    .whenComplete((result, ex) -> {
        if (ex != null) {
            meterRegistry.counter("kafka.produce.failed",
                "topic", topic,
                "exception", ex.getClass().getSimpleName()).increment();
            log.error("Publish thất bại: key={}", key, ex);
            // Bắt buộc: có đường lui, không chỉ log
            outboxRepository.markForRetry(eventId);
        }
    });
```

Điểm cần nhấn mạnh: **log không phải là xử lý lỗi.** Log chỉ giúp bạn biết đã mất dữ liệu, không giúp bạn lấy lại. Đường lui thật sự là outbox — xem [08](./08-transactional-outbox-va-cdc.md).

### Trade-off: sync vs async

```java
// Sync — an toàn nhưng giết throughput
try {
    kafkaTemplate.send(topic, key, payload).get(5, TimeUnit.SECONDS);
} catch (ExecutionException | TimeoutException e) { ... }
```

| | Async + callback | Sync (`.get()`) |
|---|---|---|
| Throughput | Cao (batching hoạt động) | Rất thấp (~1 record/RTT) |
| Batching | Có | Bị vô hiệu hoá thực tế |
| Xử lý lỗi | Trong I/O thread, không block caller | Trong thread nghiệp vụ |
| Ordering khi retry | Cần `max.in.flight ≤ 5` + idempotence | Tự nhiên đúng |

**Chính kiến:** đừng dùng sync để "cho chắc". Dùng async + callback + outbox. Sync `.get()` biến Kafka thành một hàng đợi chậm hơn HTTP, và vẫn không giải quyết được dual-write problem.

---

## 2. `acks` và `min.insync.replicas` — durability thật sự

### Cơ chế

`acks` quyết định khi nào broker trả lời producer:

| `acks` | Broker trả lời khi | Rủi ro mất |
|---|---|---|
| `0` | Ngay khi ghi vào socket | Mất bất cứ lúc nào, không biết |
| `1` | Leader ghi vào **page cache** (chưa fsync) | Leader chết trước khi replicate ⇒ mất |
| `all` | Tất cả replica trong ISR đã ghi | Mất khi toàn bộ ISR hỏng trước khi kịp ghi xuống đĩa |

Điểm ít người để ý: **kể cả `acks=all`, Kafka vẫn chưa fsync xuống đĩa.** Kafka đánh cược vào replication chứ không vào fsync (`log.flush.interval.messages` mặc định là vô hạn). Nghĩa là mất điện đồng thời cả 3 broker ⇒ vẫn mất. Đây là lựa chọn thiết kế có chủ ý: replication qua mạng rẻ hơn fsync rất nhiều.

### Bẫy cấu hình

`acks` nằm ở producer, `min.insync.replicas` nằm ở topic. `acks=all` **một mình nó không đủ**. Nếu ISR co lại còn 1 replica, `acks=all` nghĩa là "1 replica đã ghi" — tức là tương đương `acks=1`.

Phải kết hợp:

```properties
# Producer
acks=all
enable.idempotence=true

# Topic / Broker
min.insync.replicas=2
replication.factor=3
```

### Vì sao RF=3 / minISR=2 chứ không phải RF=2 / minISR=2?

| Cấu hình | Mất 1 broker | Nhận xét |
|---|---|---|
| RF=2, minISR=2 | Producer **chết ngay** | Không có khả năng chịu lỗi. Cấu hình tồi. |
| RF=3, minISR=2 | Vẫn ghi được | Điểm cân bằng đúng |
| RF=3, minISR=3 | Producer chết ngay | Quá chặt, không thực tế |
| RF=3, minISR=1 | Vẫn ghi được | Nhưng có thể mất dữ liệu — vô hiệu hoá `acks=all` |

Công thức: `RF − minISR` = số broker được phép chết mà vẫn ghi được. Muốn chịu 1 lỗi thì cần chênh lệch ít nhất 1.

Khi ISR tụt dưới `min.insync.replicas`, producer nhận `NotEnoughReplicasException`. **Đây là hành vi đúng** — fail-fast thay vì mất dữ liệu âm thầm. Nhưng nếu app không có outbox thì nó vẫn biến thành mất message ở tầng app. Broker làm đúng việc của nó; app phải làm đúng việc của app.

Thử trên cụm 3 broker với topic đặt `min.insync.replicas=3`, tắt một broker:

| Producer | Kết quả |
|---|---|
| `acks=all` | `NotEnoughReplicasException` |
| `acks=1` | Báo **thành công**, nhưng consumer chưa thấy record cho tới khi broker thứ ba quay lại |

Dòng thứ hai là vì high watermark không tiến khi ISR thấp hơn mức tối thiểu. Producer tưởng đã xong, consumer không thấy gì, lag cũng không báo. Cách tự chạy ở [lab 3](./15-lab.md).

---

## 3. `enable.idempotence` — chống duplicate ở tầng producer

### Cơ chế

Producer được gán `producer_id` (PID). Mỗi `(PID, partition)` có một sequence number tăng đơn điệu. Broker nhớ sequence cuối cùng đã nhận.

- Sequence = số cuối + 1 ⇒ chấp nhận
- Sequence ≤ số cuối ⇒ **đã có rồi**, không ghi thêm (đây là chỗ chống duplicate)
- Sequence > số cuối + 1 ⇒ có lỗ hổng, trả lỗi `OutOfOrderSequenceException`

Nhờ đó, retry ở tầng network không tạo bản sao trong log.

### Giới hạn quan trọng

Idempotence này chỉ có phạm vi **trong một session của producer**. Nếu app restart, PID mới được cấp ⇒ retry sau restart **vẫn tạo duplicate**.

> Nói cách khác: `enable.idempotence=true` chống duplicate do network retry, **không** chống duplicate do app retry. Đừng nhầm hai thứ này.

Từ Kafka 3.0, `enable.idempotence=true` là mặc định, kéo theo `acks=all`, `retries=Integer.MAX_VALUE`, `max.in.flight.requests.per.connection≤5`. 

Bẫy nằm ở chỗ đặt cấu hình xung đột. Kết quả chạy thử với client 4.4:

| Cấu hình | Kết quả |
|---|---|
| `acks=1`, không nhắc tới idempotence | Producer tạo bình thường, idempotence **tắt trong im lặng** |
| `acks=1` và `enable.idempotence=true` | `ConfigException: Must set acks to all in order to use the idempotent producer` |

Vì vậy hãy **ghi rõ** `enable.idempotence=true` dù nó là mặc định: ai đó đổi `acks` thì ứng dụng sẽ báo lỗi ngay lúc khởi động.

---

## 4. `delivery.timeout.ms` — trần thời gian bao trùm

Đây là config hay bị hiểu nhầm nhất trong producer.

```
delivery.timeout.ms  ≥  linger.ms + request.timeout.ms
```

`delivery.timeout.ms` (mặc định 120.000ms) là **trần tổng** cho toàn bộ vòng đời của record kể từ khi `send()` được gọi: thời gian nằm trong accumulator + tất cả các lần retry + thời gian chờ response.

Nghĩa là `retries=Integer.MAX_VALUE` **không phải retry vô hạn**. Nó retry tới khi `delivery.timeout.ms` hết. Đây mới là con số bạn cần tune, không phải `retries`.

### Kịch bản production điển hình

Broker bị GC pause 30s hoặc disk I/O chậm:

```
t=0     send() → record vào accumulator
t=0–120 retry liên tục, mỗi lần request.timeout.ms=30s
t=120   delivery.timeout.ms hết → callback nhận TimeoutException
```

Nếu không có callback ⇒ mất im lặng. Nếu có callback nhưng chỉ log ⇒ biết là mất nhưng không cứu được.

### Nên set bao nhiêu?

Suy luận từ yêu cầu nghiệp vụ, không copy giá trị mặc định:

- API đồng bộ, người dùng đang chờ ⇒ giảm xuống 10–20s, fail nhanh, trả lỗi cho client, dựa vào outbox để retry sau
- Batch job nền ⇒ tăng lên 300s, chịu được broker chậm

---

## 5. Buffer full — triệu chứng lây sang API

```properties
buffer.memory=33554432   # 32MB mặc định
max.block.ms=60000
```

Khi accumulator đầy (producer gửi chậm hơn app sinh ra record), `send()` **block** tới `max.block.ms` rồi ném `TimeoutException`.

Điểm quan trọng về mặt vận hành: `send()` block trong **thread nghiệp vụ** (thread HTTP xử lý request). Triệu chứng nhìn từ ngoài không giống lỗi Kafka chút nào:

- p99 latency của REST API tăng vọt
- Tomcat thread pool cạn
- Health check timeout → k8s restart pod → càng tệ

Đây là ví dụ điển hình của **failure lan ngược từ hạ tầng lên tầng application**. Khi thấy API chậm bất thường, thread dump là bạn: nếu nhiều thread đang ở `KafkaProducer.send` → `RecordAccumulator.append` thì đã rõ nguyên nhân.

Giảm nhẹ:

- Tăng `buffer.memory`
- Giảm `max.block.ms` xuống rất thấp (ví dụ 1000ms) để fail-fast thay vì kéo sập API
- Kiểm tra `compression.type` — bật `lz4`/`zstd` giảm cả băng thông lẫn áp lực buffer

---

## 6. Partitioner và ordering

Ordering trong Kafka chỉ tồn tại **trong một partition**. Nếu producer không set key:

- Producer gom batch vào một partition rồi mới đổi sang partition khác (sticky, từ Kafka 2.4)
- Message của cùng một entity nghiệp vụ rơi vào các partition khác nhau ⇒ **không có ordering**

Hệ quả trong production: `OrderUpdated` được xử lý trước `OrderCreated`, gây lỗi "not found" ngẫu nhiên, tần suất thấp, không tái hiện được ở môi trường test.

Quy tắc: **key = đơn vị ordering của nghiệp vụ**, thường là aggregate id (`orderId`, `accountId`, `userId`).

Nhưng cẩn thận với hệ quả ngược: key có cardinality thấp (ví dụ `tenantId` với 3 tenant) ⇒ **hot partition**, xem [04 §4](./04-consumer-side.md). Đây là trade-off thật sự giữa ordering và cân bằng tải, không có đáp án đúng chung.

---

## 7. Checklist producer cho production

```properties
acks=all
enable.idempotence=true
max.in.flight.requests.per.connection=5
delivery.timeout.ms=120000
request.timeout.ms=30000
linger.ms=10                    # mặc định 5 từ Kafka 4.0, trước đó là 0
compression.type=lz4
max.block.ms=5000               # fail-fast, tránh kéo sập API
```

Và ở tầng app, ba thứ không thể thiếu:

1. Callback trên **mọi** lời gọi `send()`
2. Metric `kafka.produce.failed` có alert
3. Outbox làm đường lui — không có nó thì hai điều trên chỉ giúp bạn biết mình đã mất gì

---

## 8. Case production

### 8.1 Allegro: p999 ba giây vì journal của ext4

**Bối cảnh.** Sàn thương mại điện tử Allegro, bài viết tháng 3/2024. Kafka của họ nhận tới 300.000 message mỗi giây và phát ra 1 triệu message mỗi giây.

**Triệu chứng.** Trung vị thời gian xử lý produce request chỉ vài mili giây, nhưng p99 tới 1 giây và p999 tới 3 giây.

**Cơ chế.** Broker ghi vào page cache chứ không fsync từng record (§2), nên nhiều người cho rằng đĩa không ảnh hưởng tới latency. Nhưng lệnh ghi vẫn đi qua filesystem. Khi ext4 commit journal, một lệnh ghi có thể bị giữ lại lâu. Lệnh ghi đó đang cầm lock của partition log, nên mọi request vào cùng partition xếp hàng phía sau.

p999 của lệnh ghi ở mức filesystem chưa tới 1 ms. Một lệnh ghi chậm hiếm hoi vẫn đủ tạo ra cả chuỗi request chậm.

**Cách tìm.** Họ bắt gói tin để ghép từng request với response, biết request nào chậm và thuộc partition nào. Sau đó dùng eBPF đo lệnh ghi ext4 chậm và async-profiler để thấy thread nào chờ lock.

**Cách xử lý.**

| Phương án | p999 của produce |
|---|---|
| ext4 mặc định | 3 giây |
| ext4 với `data=writeback` | 800 ms |
| ext4 với fast commit | 500 ms |
| XFS | Tốt nhất, số request vượt 65 ms giảm 82% |

Họ chuyển toàn bộ broker sang XFS.

**Áp vào hệ thống của bạn.**

- Nhìn p99 và p999 của `request-latency` ở producer, không chỉ trung bình.
- Phía broker, tách `kafka.network:type=RequestMetrics,name=TotalTimeMs,request=Produce` thành các phần. `LocalTimeMs` cao là chậm ở leader (ghi đĩa, lock); `RemoteTimeMs` cao là chờ follower.
- Tự vận hành broker thì kiểm tra filesystem: `findmnt -T /đường/dẫn/log.dirs`.
- Request chậm lâu hơn `max.block.ms` hoặc `delivery.timeout.ms` thì từ latency biến thành mất message (§4, §5).

**Giới hạn.** Kết quả phụ thuộc kernel, loại đĩa và tải. Nếu dùng dịch vụ Kafka có quản lý, bạn thường không đổi được filesystem, nhưng vẫn dùng được cách tách latency ở trên.

### 8.2 Honeycomb: đổi thư viện producer và một hệ thống đã sẵn mong manh

**Bối cảnh.** Ngày 25/11/2026, dịch vụ nhận dữ liệu của Honeycomb viết bằng Go. Ngay trước đó họ bật một thư viện Kafka producer mới (Franz-go thay Sarama) bằng feature flag, sau nhiều tuần thử qua sáu môi trường. CPU mỗi lần ghi giảm khoảng 6,5%.

**Triệu chứng.** Bộ nhớ của service tăng vọt, GC và tranh chấp lock nặng, pod chết hàng loạt. Lúc 14:38 UTC, 40–50% event bị từ chối.

**Cơ chế.** Thư viện mới chỉ là ngòi nổ:

1. Khi một batch thất bại đúng lúc sắp gửi, thư viện gửi đi bản ghi rỗng. Broker đời mới gặp `NullPointerException` và **không trả lời**, kết nối treo tới khi client bỏ cuộc.
2. Lệnh ghi bị treo làm request dồn lại, bộ nhớ tăng, GC chạy nhiều hơn.
3. Request dồn lại tranh nhau một read-write lock. Lock này càng đông càng chậm.
4. Các tối ưu CPU trước đó khiến mỗi pod nhận thêm gần 55% lưu lượng mà CPU không đổi. Autoscaler dựa vào CPU nên không thấy gì.

Bước 2 và 3 nuôi lẫn nhau. Tắt flag và tăng gấp ba số pod đều không cứu được: hệ thống đã ở trạng thái **metastable**, tức vẫn hỏng dù nguyên nhân ban đầu đã được gỡ.

**Cách xử lý.** Chặn toàn bộ traffic trong 10 phút để các pod khởi động lại cùng nhau, rồi mở lại. Sau đó họ cho autoscale sớm hơn, thay loại lock và thêm cảnh báo theo lưu lượng trên mỗi pod.

**Áp vào hệ thống của bạn.**

- Alert theo buffer của producer: `kafka_producer_buffer_available_bytes` giảm dần, `kafka_producer_bufferpool_wait_ratio` khác 0.
- Đặt `max.block.ms` thấp (§5) để request thất bại nhanh thay vì dồn lại trong bộ nhớ.
- Autoscale theo CPU thì sau mỗi lần tối ưu CPU phải xem lại ngưỡng. Theo dõi thêm số request đang xử lý trên mỗi pod.
- Chuẩn bị sẵn cách chặn traffic tạm thời. Lúc hệ thống đã metastable, thêm máy thường không đủ.
- Đặt **trước** tiêu chí quay lui khi bật thay đổi. Báo cáo ghi nhận rằng thử nghiệm càng kỹ, người ta càng ngại tắt đi.

**Giới hạn.** Service viết bằng Go với thư viện khác client Java, nên lỗi bản ghi rỗng không áp dụng trực tiếp. Chính Honeycomb cho rằng tắt flag sớm hơn cũng không ngăn được sự cố, vì các điều kiện khác đã có sẵn.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Allegro: [Unlocking Kafka's Potential: Tackling Tail Latency with eBPF](https://blog.allegro.tech/2024/03/kafka-performance-analysis.html)
- Honeycomb: [Incident report: ingestion outage](https://www.honeycomb.io/blog/incident-report-ingestion-outage)
- Apache Kafka 4.4: [Producer configs](https://kafka.apache.org/44/configuration/producer-configs/) — `linger.ms`, `enable.idempotence`, `buffer.memory`
- Apache Kafka 4.4: [Monitoring](https://kafka.apache.org/44/operations/monitoring/) — các thành phần của `RequestMetrics`

➡️ Tiếp theo: [03 — Broker side](./03-broker-side.md)
