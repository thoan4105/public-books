# 14 — Share group: hàng đợi công việc trên Kafka

Một service gọi API thanh toán, mỗi lời gọi mất 1 giây, cần 1.000 lời gọi mỗi giây. Với consumer group thông thường xử lý tuần tự thì phải có 1.000 partition, dù mỗi partition chỉ chở 1 message mỗi giây. Uber dùng đúng ví dụ này để giải thích vì sao họ tự xây một lớp proxy riêng.

Từ Kafka 4.2, broker làm được phần lớn việc đó bằng **share group** (KIP-932). Bài này nói nó hoạt động ra sao, khi nào nên dùng và những chỗ dễ mất message. Case Uber ở [§7](#7-case-production).

!!! info "Phiên bản"
    Đối chiếu với Kafka 4.4 và Spring Kafka 4.2 ngày 2026-12-28. Share group thử nghiệm sớm ở 4.0, preview ở 4.1, dùng được trong production từ **4.2**. DLQ có từ **4.4**. Mọi kết quả chạy thử trong bài đều từ broker 4.4.0.

---

## 1. Khác consumer group ở đâu

| | Consumer group | Share group |
|---|---|---|
| Một partition do ai đọc | Đúng một consumer | Nhiều consumer cùng lúc |
| Số consumer hữu ích tối đa | Bằng số partition | Không bị chặn bởi số partition |
| Đơn vị xác nhận | Offset: "đã xong tới đây" | Từng record |
| Thứ tự | Giữ trong partition | **Không bảo đảm** giữa các lần lấy |
| Record lỗi | Chặn partition | Các record khác vẫn chạy |
| Đếm số lần giao | Không có | Có, broker đếm |
| Mức bảo đảm | At-least-once | At-least-once |

Chạy thử: topic **một** partition, ba consumer cùng share group, 30 message. Kết quả chia 11 – 8 – 11. Với consumer group, hai trong ba consumer sẽ ngồi không.

---

## 2. Vòng đời của một record

```
            acquire                    Accept
Available ───────────► Acquired ─────────────────► Acknowledged
    ▲                     │
    │   Release, hoặc     │  Reject, hoặc hết số lần giao
    └── hết hạn khoá ─────┤
                          └──────────────────────► Archived (→ DLQ nếu có cấu hình)
```

Consumer lấy record thì record bị **khoá** cho riêng nó trong một thời gian. Nó phải trả lời:

| Trả lời | Nghĩa |
|---|---|
| `ACCEPT` | Xong |
| `RELEASE` | Chưa được, giao lại cho ai cũng được |
| `REJECT` | Không thể xử lý, đừng giao lại |
| `RENEW` | Vẫn đang làm, gia hạn khoá |

Consumer chết hoặc quá hạn khoá mà chưa trả lời thì record tự quay về `Available`.

### Cấu hình chính

| Cấu hình | Mặc định | Ghi chú |
|---|---|---|
| `share.record.lock.duration.ms` | 30 giây | Việc lâu hơn mức này phải gia hạn |
| `share.delivery.count.limit` | 5 | Quá số này thì record bị archive |
| `share.partition.max.record.locks` | 2000 | Số record đang xử lý tối đa trên mỗi partition |
| `share.auto.offset.reset` | `latest` | Group mới **bỏ qua** message có sẵn |
| `share.isolation.level` | `read_uncommitted` | Đọc cả transaction chưa commit |

Các giá trị này đặt ở **group**, không phải ở client:

```bash
kafka-configs.sh --bootstrap-server $BS --alter \
  --entity-type groups --entity-name email-worker \
  --add-config share.auto.offset.reset=earliest,share.record.lock.duration.ms=60000
```

Đặt trước khi consumer đầu tiên khởi động. `latest` mặc định là lý do hay gặp khiến người mới thử "không thấy message nào".

---

## 3. Dùng với Spring Kafka

```java
@Bean
ShareConsumerFactory<String, String> shareConsumerFactory() {
    return new DefaultShareConsumerFactory<>(Map.of(
        "bootstrap.servers", bootstrapServers,
        "key.deserializer", StringDeserializer.class,
        "value.deserializer", StringDeserializer.class,
        // Mỗi lần chỉ lấy một record. Mặc định batch_optimized có thể trả nhiều hơn max.poll.records
        "share.acquire.mode", "record_limit",
        "max.poll.records", 1));
}

@Bean
ShareKafkaListenerContainerFactory<String, String> shareFactory(
        ShareConsumerFactory<String, String> consumerFactory) {
    var factory = new ShareKafkaListenerContainerFactory<>(consumerFactory);
    factory.setShareConsumerRecordRecoverer((record, ex) -> {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof TransientDataAccessException || t instanceof SocketTimeoutException) {
                return AcknowledgeType.RELEASE;     // tạm thời: cho giao lại
            }
        }
        return AcknowledgeType.REJECT;              // vĩnh viễn: không thử nữa
    });
    return factory;
}

@KafkaListener(topics = "emails", groupId = "email-worker",
               containerFactory = "shareFactory", concurrency = "10")
void send(ConsumerRecord<String, String> record) {
    mailer.send(record.value());
}
```

`concurrency = "10"` chạy được cả khi topic chỉ có một partition.

### Bẫy 1: mặc định, exception nghĩa là bỏ record

Không khai báo `setShareConsumerRecordRecoverer` thì **mọi** exception đều thành `REJECT`. Chạy thử với một record luôn ném lỗi:

| Cấu hình | Số lần giao |
|---|---|
| Mặc định | **1** |
| Recoverer trả `RELEASE` | 5 |

Nghĩa là một lần timeout tới database cũng đủ mất message, nếu không có DLQ. Điều này **ngược** với `DefaultErrorHandler` của consumer group, vốn thử lại theo mặc định.

### Bẫy 2: việc lâu hơn 30 giây

Quá hạn khoá, record được giao cho worker khác trong khi worker đầu vẫn đang làm: hai lần gửi email. Bật tự gia hạn:

```java
factory.getContainerProperties().setShareAutoRenewLocks(true);
```

Khi bật, listener chạy trên thread khác, nên những thứ gắn với thread như MDC không tự đi theo.

### Bẫy 3: không có backoff tăng dần

`RELEASE` trả record về ngay, nên năm lần giao có thể hết trong chưa tới một giây khi downstream đang hỏng. Lúc đó cần dừng lấy message ([06 §5](./06-chien-luoc-error-handling.md)), không phải release liên tục.

---

## 4. Dead letter queue

Trước Kafka 4.4, record quá số lần giao hoặc bị `REJECT` thì **biến mất**: vẫn nằm trong log nhưng group không bao giờ đọc lại. Từ 4.4 có thể chuyển sang DLQ:

```bash
# 1. Topic đích phải cho phép làm DLQ. Tên phải bắt đầu bằng "dlq."
kafka-topics.sh --bootstrap-server $BS --create --topic dlq.emails \
  --partitions 3 --config errors.deadletterqueue.group.enable=true

# 2. Gắn vào group, và chép cả nội dung record
kafka-configs.sh --bootstrap-server $BS --alter \
  --entity-type groups --entity-name email-worker \
  --add-config errors.deadletterqueue.topic.name=dlq.emails,errors.deadletterqueue.copy.record.enable=true
```

Kiểm tra `share.version` bằng 2 với `kafka-features.sh --bootstrap-server $BS describe`. Cụm nâng cấp từ bản cũ phải tự nâng giá trị này.

Record trong DLQ mang theo thông tin nguồn:

```
__dlq.errors.topic:jobs, __dlq.errors.partition:0, __dlq.errors.offset:32,
__dlq.errors.group:lab-share, __dlq.errors.delivery.count:5,
__dlq.errors.message:Offset delivery count exceeded the threshold.
```

!!! warning "Đặt sai tên DLQ thì vẫn mất message"
    Khi chạy thử, tôi đặt tên topic là `jobs-dlq`. Lệnh cấu hình báo thành công. Tới lúc có record lỗi, broker chỉ ghi một dòng vào log của nó:

    ```
    ERROR Failed to write to DLQ, proceeding to ARCHIVED regardless.
    ConfigException: Configured DLQ topic name does not comply with the DLQ topic prefix ... prefix: dlq..
    ```

    Record bị bỏ, phía consumer không thấy gì. Tiền tố đổi được bằng `errors.deadletterqueue.topic.name.prefix` ở broker. Luôn gửi thử **một message hỏng** và xác nhận nó tới DLQ trước khi đưa vào dùng.

Mặc định `copy.record.enable` là `false`: DLQ chỉ có thông tin nguồn, không có nội dung. Khi đó phải đọc lại từ topic gốc trước khi hết retention.

---

## 5. Vận hành

```bash
kafka-share-groups.sh --bootstrap-server $BS --list
kafka-share-groups.sh --bootstrap-server $BS --describe --group email-worker
```

- **Lag** đọc khác consumer group. Vị trí bắt đầu chỉ tiến khi mọi record trước đó đã có kết luận, nên một record xử lý lâu giữ nó lại dù các record sau đã xong.
- **Môi trường dev một broker**: topic nội bộ của share group mặc định cần 3 bản sao. Trên một broker, consumer khởi động bình thường nhưng **không nhận gì**. Đặt `share.coordinator.state.topic.replication.factor=1` và `share.coordinator.state.topic.min.isr=1`. Với `@EmbeddedKafka` thì đưa hai dòng này vào `brokerProperties`.
- **Health check**: thread của container có thể chết trong khi `isRunning()` vẫn trả `true`. Dùng `isInExpectedState()`.
- Consumer vẫn phải **idempotent** ([07](./07-delivery-semantics-va-idempotency.md)). Số lần giao chỉ là con số gần đúng, đừng dùng nó để suy ra "đã xử lý hay chưa".

---

## 6. Khi nào dùng

| Nhu cầu | Chọn |
|---|---|
| Cần thứ tự theo key (đơn hàng, số dư, state machine) | Consumer group |
| Việc độc lập, xử lý lâu hoặc thời gian không đều, đã có Kafka | **Share group** |
| Cần nhiều hệ thống đọc lại cùng dữ liệu theo tốc độ riêng | Consumer group |
| Cần độ ưu tiên, định tuyến linh hoạt, worker nhiều ngôn ngữ | RabbitMQ, xem [phân tích task queue](../rabbitmq-deep-dive/10-usecase-task-queue.md) |

Cùng một topic có thể có cả hai loại group. Topic `orders` có thể vừa được consumer group cập nhật số dư theo thứ tự, vừa được share group gửi email.

**Trước khi chuyển**, kiểm tra lag có thật do số partition không. trivago cũng bị kẹt ở số pod bằng số partition, nhưng nguyên nhân là pool gRPC và đoạn chờ trong code ([04 §10.1](./04-consumer-side.md#101-trivago-đủ-pod-cpu-rảnh-lag-vẫn-tăng)). Share group không sửa được chuyện đó.

---

## 7. Case production

### Uber: Consumer Proxy

**Bối cảnh.** Uber có hơn 300 microservice dùng Kafka làm hàng đợi, trong 5 năm tăng từ 1 triệu lên 12 triệu message mỗi giây. Bài viết tháng 8/2021, trước khi có share group.

**Triệu chứng.** Hai giới hạn của consumer group:

- **Số partition.** Lời gọi 1 giây thì 1.000 message mỗi giây cần 1.000 partition. Một cụm chịu khoảng 200.000 partition, tức chỉ chứa được khoảng 200 topic như vậy.
- **Nghẽn đầu hàng.** Một nhà cung cấp thanh toán chậm, hoặc một message hỏng, giữ lại mọi message phía sau trong cùng partition.

**Cách xử lý.** Một lớp proxy đọc Kafka rồi đẩy từng message tới service qua gRPC:

- Nhiều instance cùng xử lý message của một partition.
- Service xác nhận **từng message**. Proxy theo dõi và chỉ commit offset về Kafka khi mọi message trước đó đã có kết luận.
- Message hỏng được service yêu cầu đưa vào DLQ, xem như đã có kết luận. Có công cụ đưa lại hoặc xoá.
- Khi service sập hẳn, circuit breaker ngừng đẩy, tránh đưa message tốt vào DLQ.

**Đối chiếu với share group.**

| Consumer Proxy | Share group |
|---|---|
| Nhiều instance trên một partition | Có sẵn |
| Xác nhận từng message | `ACCEPT` / `RELEASE` / `REJECT` |
| Kích thước bộ theo dõi | `share.partition.max.record.locks` |
| DLQ | Từ Kafka 4.4 |
| Công cụ đưa lại, xoá DLQ | Tự làm |
| Circuit breaker | Tự làm |
| Dùng được với mọi ngôn ngữ qua gRPC | Tuỳ client |

**Áp vào hệ thống của bạn.** Hai dòng "tự làm" là phần việc còn lại khi dùng share group. Cách làm ở [06 §3 và §5](./06-chien-luoc-error-handling.md).

**Giới hạn.** Uber xây proxy còn vì lý do khác: hơn 1.000 service viết bằng nhiều ngôn ngữ, nâng cấp thư viện client mất hàng tháng. Nếu bạn có vài service Java thì lý do đó không áp dụng. Ví dụ 1.000 partition trong bài là giả định của chính họ, không phải số đo.

Chưa tìm được postmortem công khai nào về share group trong production, vì tính năng còn mới.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Uber: [Enabling Seamless Kafka Async Queuing with Consumer Proxy](https://www.uber.com/en-US/blog/kafka-async-queuing-with-consumer-proxy/) (2021)
- [KIP-932: Queues for Kafka](https://cwiki.apache.org/confluence/display/KAFKA/KIP-932%3A+Queues+for+Kafka)
- [KIP-1191: Dead-letter queues for share groups](https://cwiki.apache.org/confluence/display/KAFKA/KIP-1191%3A+Dead-letter+queues+for+share+groups)
- Apache Kafka 4.4: [Group configs](https://kafka.apache.org/44/configuration/group-configs/)
- Spring Kafka: [Kafka Queues (Share Consumer)](https://docs.spring.io/spring-kafka/reference/kafka/kafka-queues.html)

➡️ Tiếp theo: [15 — Lab](./15-lab.md)
