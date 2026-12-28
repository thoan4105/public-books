# 15 — Lab: tự gây lỗi và quan sát

Đọc về rebalance loop khác với nhìn offset đứng yên trong khi log vẫn báo "xong". Bốn kịch bản dưới đây chạy trên máy cá nhân, mỗi kịch bản vài phút.

!!! info "Đã chạy thật"
    Mọi output trong bài lấy từ lần chạy ngày 2026-12-28 với `apache/kafka:4.4.0`, Spring Boot 4.2.1, Java 21 trên Windows 11. Output được rút gọn. Offset và thời gian trên máy bạn sẽ khác.

---

## Chuẩn bị

Cần Docker, JDK 21, Maven, và khoảng 2 GB RAM trống. Trên Windows, chạy các lệnh trong Git Bash. macOS không có sẵn lệnh `timeout`: cài `coreutils`, hoặc bỏ nó đi và bấm Ctrl+C.

```bash
git clone https://github.com/thoan4105/public-books.git
cd public-books/labs/kafka

docker compose up -d                       # 3 broker, chờ khoảng 15 giây
(cd app && mvn -q package)                 # tạo app/target/kafka-lab.jar
./kafka.sh kafka-topics.sh --list          # chạy được là cụm đã sẵn sàng
```

`kafka.sh` chạy công cụ của Kafka bên trong container. Cụm này không có TLS và xác thực, chỉ dùng để học.

---

## Lab 1: rebalance loop

**Câu hỏi:** listener xử lý *thành công* mọi record, vì sao lag không giảm?

Mỗi record mất 1,5 giây, mỗi lần `poll()` lấy 10 record, còn `max.poll.interval.ms` là 10 giây. 10 × 1,5 = 15 giây, vượt hạn.

```bash
./kafka.sh kafka-topics.sh --create --topic slow --partitions 1
seq 1 20 | sed 's/^/don-/' | ./kafka.sh kafka-console-producer.sh --topic slow

java -jar app/target/kafka-lab.jar --spring.profiles.active=slow
```

```
22:04:52 INFO  xong offset=0 value=don-1 (lần xử lý thứ 1)
...
22:05:00 INFO  xong offset=5 value=don-6 (lần xử lý thứ 6)
22:05:01 WARN  consumer poll timeout has expired ...
22:05:06 INFO  xong offset=9 value=don-10 (lần xử lý thứ 10)
22:05:07 INFO  xong offset=0 value=don-1 (lần xử lý thứ 11)     ← quay lại từ đầu
```

Trong terminal khác:

```bash
./kafka.sh kafka-consumer-groups.sh --describe --group slow-loop
```

```
GROUP      TOPIC  PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG
slow-loop  slow   0          -               20              -
```

`CURRENT-OFFSET` là `-`: chưa commit được gì, dù mười đơn đầu đã xử lý nhiều lần. Nếu mỗi đơn là một lần trừ tiền thì khách đã bị trừ nhiều lần.

**Sửa:** dừng app (Ctrl+C) và chạy bản lấy 3 record mỗi lần.

```bash
java -jar app/target/kafka-lab.jar --spring.profiles.active=slow-fixed
```

Lần này (group khác, `slow-fixed`) 20 đơn xử lý đúng 20 lượt. Lý thuyết ở [04 §1](./04-consumer-side.md) và [09](./09-rebalance-protocol.md).

**Thử thêm:** chạy lại profile `slow` với protocol mới, một instance rồi hai instance:

```bash
java -jar app/target/kafka-lab.jar --spring.profiles.active=slow --lab.group=slow-new \
  "--spring.kafka.consumer.properties[group.protocol]=consumer"
```

Kết quả hai lần **khác nhau**. Đoán trước lý do rồi so với [09 §6](./09-rebalance-protocol.md).

---

## Lab 2: poison pill

**Câu hỏi:** một message hỏng ảnh hưởng tới những message nào?

```bash
./kafka.sh kafka-topics.sh --create --topic poison --partitions 1
./kafka.sh kafka-topics.sh --create --topic poison-dlt --partitions 1
printf '{"id":1}\nkhong-phai-json\n{"id":3}\n' | ./kafka.sh kafka-console-producer.sh --topic poison

timeout 10 java -jar app/target/kafka-lab.jar --spring.profiles.active=poison 2>&1 | head -n 40
```

!!! warning "Giữ nguyên `timeout` và `head`"
    Kịch bản này lặp không nghỉ. Khi chạy khoảng 30 giây và ghi ra file, nó tạo **388.113 lần lỗi và 400 MB log**. Ở production, chính lượng log này có thể làm đầy đĩa trước khi có ai để ý tới lag.

```
INFO  xong offset=0 value={id=1} (lần xử lý thứ 1)
ERROR Consumer exception
IllegalStateException: This error handler cannot process 'SerializationException's directly;
  please consider configuring an 'ErrorHandlingDeserializer' ...
Caused by: RecordDeserializationException: Error deserializing VALUE for partition poison-0 at offset 1
```

```
GROUP         TOPIC   PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG
poison-stuck  poison  0          1               3               2
```

Kẹt ở offset 1. Message `{"id":3}` hoàn toàn hợp lệ nhưng không bao giờ tới lượt.

**Sửa:** bọc deserializer bằng `ErrorHandlingDeserializer` và thêm DLT.

```bash
java -jar app/target/kafka-lab.jar --spring.profiles.active=poison-fixed
```

```
INFO  xong offset=0 value={id=1} (lần xử lý thứ 1)
INFO  xong offset=2 value={id=3} (lần xử lý thứ 2)
```

Dừng app rồi xem message hỏng đã nằm ở đâu:

```bash
./kafka.sh kafka-console-consumer.sh --topic poison-dlt --from-beginning \
  --max-messages 1 --formatter-property print.headers=true
```

Các header `kafka_dlt-*` cho biết topic gốc, exception và stacktrace. Offset trong header là số nhị phân nên không đọc được trực tiếp ở đây.

Cấu hình ở [application.yml](https://github.com/thoan4105/public-books/blob/main/labs/kafka/app/src/main/resources/application.yml), lý thuyết ở [04 §2](./04-consumer-side.md).

---

## Lab 3: mất một broker

**Câu hỏi:** producer báo thành công thì consumer có chắc chắn thấy message không?

```bash
./kafka.sh kafka-topics.sh --create --topic orders --partitions 1 --config min.insync.replicas=2
./kafka.sh kafka-topics.sh --create --topic orders-strict --partitions 1 --config min.insync.replicas=3

docker compose stop kafka-3
./kafka.sh kafka-topics.sh --describe --topic orders,orders-strict
```

```
Topic: orders-strict  Partition: 0  Leader: 1  Replicas: 1,2,3  Isr: 1,2  Elr: 3
Topic: orders         Partition: 0  Leader: 2  Replicas: 2,3,1  Isr: 2,1  Elr:
```

Gửi vào từng topic (các cảnh báo không phân giải được `kafka-3` là bình thường):

```bash
send() { echo "don-$2" | ./kafka.sh kafka-console-producer.sh --topic "$1" --command-property acks="$2"; }
send orders all            # thành công
send orders-strict all     # NotEnoughReplicasException
send orders-strict 1       # không báo lỗi

./kafka.sh kafka-get-offsets.sh --topic 'orders.*'
```

```
orders:0:1
orders-strict:0:0          ← producer đã "thành công", nhưng ở đây chưa có gì
```

```bash
docker compose start kafka-3 && sleep 10
./kafka.sh kafka-get-offsets.sh --topic 'orders.*'
```

```
orders:0:1
orders-strict:0:1          ← giờ mới hiện ra
```

Với `acks=1`, leader đã ghi và trả lời ngay. Nhưng ISR ít hơn `min.insync.replicas` thì high watermark không tiến, nên consumer chưa được thấy record. Nếu leader hỏng hẳn trong khoảng đó, message mất dù producer đã nhận xác nhận.

Lý thuyết ở [02 §2](./02-producer-side.md) và [03 §4–5](./03-broker-side.md).

---

## Lab 4: share group và DLQ

**Câu hỏi:** một partition có cho ba worker cùng làm được không? Message hỏng đi đâu?

```bash
./kafka.sh kafka-topics.sh --create --topic jobs --partitions 1
./kafka.sh kafka-topics.sh --create --topic dlq.jobs --partitions 1 \
  --config errors.deadletterqueue.group.enable=true
./kafka.sh kafka-configs.sh --alter --entity-type groups --entity-name lab-share --add-config \
  share.auto.offset.reset=earliest,errors.deadletterqueue.topic.name=dlq.jobs,errors.deadletterqueue.copy.record.enable=true
```

Mở **ba** terminal, mỗi nơi chạy:

```bash
./kafka.sh kafka-console-share-consumer.sh --topic jobs --group lab-share \
  --command-property share.acquire.mode=record_limit --command-property max.poll.records=1 \
  --formatter-property print.offset=true --formatter-property print.delivery=true
```

Ở terminal thứ tư:

```bash
seq 1 30 | sed 's/^/viec-/' | ./kafka.sh kafka-console-producer.sh --topic jobs
```

Cả ba đều nhận việc, dù chỉ có một partition. Lần chạy của tôi chia 11 – 8 – 11.

Dừng cả ba, rồi giả lập một worker luôn trả việc lại bằng `--release`:

```bash
echo viec-hong | ./kafka.sh kafka-console-producer.sh --topic jobs
./kafka.sh kafka-console-share-consumer.sh --topic jobs --group lab-share --release \
  --timeout-ms 6000 --formatter-property print.offset=true --formatter-property print.delivery=true
```

```
Offset:32  Delivery:1  viec-hong
Offset:32  Delivery:2  viec-hong
...
Offset:32  Delivery:5  viec-hong
```

Sau lần thứ năm, broker chuyển nó sang DLQ:

```bash
./kafka.sh kafka-console-consumer.sh --topic dlq.jobs --from-beginning \
  --max-messages 1 --formatter-property print.headers=true
```

**Thử thêm:** đổi DLQ sang một topic không bắt đầu bằng `dlq.`, gửi thêm một message hỏng, rồi tìm nó. Đáp án ở [14 §4](./14-share-groups.md).

---

## Dọn dẹp

```bash
docker compose down -v     # xoá cả dữ liệu của cụm lab
```

---

## Nguồn tham khảo

- Mã nguồn lab: [labs/kafka](https://github.com/thoan4105/public-books/tree/main/labs/kafka)
- Docker image: [apache/kafka](https://hub.docker.com/r/apache/kafka)

➡️ Quay lại: [Mục lục](./README.md)
