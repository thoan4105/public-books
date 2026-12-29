---
title: Lab — tự gây lỗi với RabbitMQ
chapter: 16
status: final
updated: 2026-12-29
---

# 16. Lab — tự gây lỗi với RabbitMQ

Bảy thí nghiệm ngắn để thấy tận mắt những điều các chương trước nói. Sáu cái là chương trình Java, một cái là lệnh CLI. Lab nào cũng xong dưới một phút.

!!! info "Kết quả dưới đây lấy từ đâu"
    Chạy ngày 2026-12-29 với RabbitMQ **4.4.2**, JDK 21, một node trên máy Windows cá nhân. Mình chạy broker từ bản cài chính thức cho Windows, **chưa chạy qua file Docker Compose** đi kèm. Lab 1, 2, 4 và 5 chạy hai lần, kết quả như nhau (riêng lab 2 số vòng lặp có dao động); lab còn lại chạy một lần. Thứ cần nhìn là **hình dạng**, không phải năng lực broker.

Mã nằm ở [`labs/rabbitmq/`](https://github.com/thoan4105/public-books/tree/main/labs/rabbitmq). Cần Docker, JDK 21 và Maven. Broker của lab dùng cổng riêng 5673, 15673 và 15693, chỉ mở cho máy bạn.

```bash
cd labs/rabbitmq
docker compose up -d
mvn -q compile exec:java -Dexec.mainClass=Lab1Timeout   # và tương tự cho các lab khác
docker compose down -v                                  # dọn dẹp khi xong
```

## Lab 1: consumer rụng dần về 0 {#lab-1}

**Câu hỏi:** worker xử lý lâu hơn consumer timeout. Ai biết chuyện đó?

Queue đặt timeout 5 giây. Bốn worker, mỗi việc lần lượt mất 2,5 · 5 · 7,5 · 10 giây.

```text
  0.0 s  consumers=4 ready=16
  5.0 s  worker 2 (mỗi việc 5000 ms) nhận basic.cancel
  5.1 s  consumers=1 ready=17
  7.5 s  worker 3 (mỗi việc 7500 ms) nhận basic.cancel
 10.0 s  worker 4 (mỗi việc 10000 ms) nhận basic.cancel
 20.1 s  consumers=1 ready=12
Process vẫn sống, connection vẫn mở: true
```

Nhìn giây 5,1: broker đã bỏ **cả ba** worker chậm, nhưng worker 3 và 4 chỉ biết sau khi làm xong việc dở. Trong khoảng đó, message của chúng đã được giao cho người khác, nên việc bị làm hai lần.

Đây là hình dạng của [sự cố CircleCI](./05-consumer-flow.md#case-circleci). Process sống, connection mở, không có exception nào, chỉ có số consumer tụt xuống.

## Lab 2: nack lặp mãi, reject thì dừng {#lab-2}

**Câu hỏi:** delivery limit đặt 5, một message luôn lỗi. Có chắc nó dừng lại không?

| Consumer trả lỗi bằng | Số lần giao trong 3 giây | `x-delivery-count` | Vào DLQ |
|---|---|---|---|
| `basic.nack` + requeue | **849 và 911** (hai lần chạy) | Không có | 0 |
| `basic.reject` + requeue | 6 | 5 | 1 |

Limit 5 nghĩa là giao 6 lần: lần đầu cộng 5 lần lại. Với nack, `x-acquired-count` vẫn tăng nhưng không ai dùng nó để dừng. Lý thuyết ở [chương 3](./03-queue-types.md).

## Lab 3: Spring AMQP cũ và mới {#lab-3}

**Câu hỏi:** cùng một listener ném exception, cấu hình mặc định, chỉ khác phiên bản thư viện.

| Spring AMQP | Listener chạy trong 5 giây | Vào DLQ |
|---|---|---|
| 4.1.1 | **1.498 lần** | 0 |
| 4.2.1 | 6 lần | 1 |

Không dòng code nào khác nhau. Nâng RabbitMQ lên 4.3+ mà giữ Spring AMQP cũ là đủ để một message hỏng quay vòng vô hạn. Phiên bản nào dùng lệnh nào: [bảng ở chương 4](./04-delivery-guarantees.md#423).

Chạy với bản cũ: thêm `-Dspring-amqp.version=4.1.1` vào lệnh Maven.

## Lab 4: job ngắn kẹt sau job dài {#lab-4}

**Câu hỏi:** hai worker, một job 6 giây và năm job 0,2 giây. Job ngắn phải chờ bao lâu?

| Cấu hình | Job ngắn đầu tiên bắt đầu | Job ngắn cuối cùng bắt đầu |
|---|---|---|
| Prefetch 1, ack sau khi xong | 0,1 giây | 0,9 giây |
| Prefetch 1, ack ngay khi nhận | **6,0 giây** | 6,8 giây |
| Prefetch 250, ack sau khi xong | **6,0 giây** | 6,8 giây |

Ở hai dòng dưới, worker đầu tiên ôm hết sáu job. Worker thứ hai ngồi không. Dòng giữa là cái bẫy: đã đặt prefetch 1 mà vẫn kẹt, vì prefetch chỉ đếm message *chưa ack*. Đây là cách giải thích hợp lý nhất cho [case Prequel](./15-decision-matrix.md#case-prequel).

Lab cho job vào queue trước rồi mới nối worker, giống lúc vừa deploy lại.

## Lab 5: hẹn giờ giao {#lab-5}

**Câu hỏi:** gửi ba message hẹn 6, 1 và 3 giây, theo thứ tự đó.

| Hẹn | TTL + DLX, chung một queue | `x-opt-delivery-time` (4.4) |
|---|---|---|
| 1 giây | **6,0 giây** | 1,0 giây |
| 3 giây | **6,0 giây** | 3,0 giây |
| 6 giây | 6,0 giây | 6,0 giây |

TTL chỉ xét message ở đầu queue, nên message 6 giây chặn hai message sau. Cách mới của 4.4 không bị. Lý thuyết ở [chương 6](./06-failure-handling-dlx.md#625).

## Lab 6: message không ai nhận {#lab-6}

**Câu hỏi:** gõ sai routing key (`order.creatd`), không binding nào khớp. Publisher confirm nói gì?

| Cách publish | Confirm | Tín hiệu khác |
|---|---|---|
| Mặc định | **ack** | Không có. Message mất |
| `mandatory=true` | ack | `basic.return`: `NO_ROUTE` |
| Exchange có alternate exchange | ack | Message nằm trong queue audit |

Cả ba đều ack. Confirm nghĩa là "broker đã xử lý xong lệnh publish", không phải "message đã vào queue". Lý thuyết ở [chương 2](./02-amqp-routing-model.md).

## Lab 7: alarm và lệnh kiểm tra rỗng {#lab-7}

**Câu hỏi:** script kiểm tra sức khoẻ của bạn có thật sự thấy alarm không?

Hạ ngưỡng bộ nhớ để ép memory alarm bật, rồi hỏi bằng hai lệnh:

```bash
docker compose exec rabbit rabbitmqctl set_vm_memory_high_watermark 0.0001
sleep 12
docker compose exec rabbit rabbitmq-diagnostics check_local_alarms; echo "mã trả về: $?"
docker compose exec rabbit rabbitmq-diagnostics check_alarms; echo "mã trả về: $?"
curl -s localhost:15693/metrics | grep '^rabbitmq_alarms'
docker compose exec rabbit rabbitmqctl set_vm_memory_high_watermark 0.6
```

| Hỏi bằng | Trả lời khi đang có alarm |
|---|---|
| `check_local_alarms` | "no local alarms", mã **0** |
| `check_alarms` | "Memory alarm on node ...", mã 69 |
| `rabbitmq_alarms_memory_used_watermark` | 1 |

`check_local_alarms` đã bị vô hiệu hoá nhưng không báo lỗi. Script nào còn dùng nó thì luôn xanh. Lý thuyết ở [chương 9](./09-operations.md).

## Việc nên thử tiếp

- Lab 1: bỏ `x-consumer-timeout` khỏi queue, đổi sang classic queue. Worker treo giữ message bao lâu?
- Lab 2: thêm `x-delayed-retry-type=all` và `x-delayed-retry-min=500`. Vòng lặp nack chậm lại, nhưng có dừng không?
- Lab 4: thử prefetch 2. Bao nhiêu job ngắn bị kẹt?

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- RabbitMQ docs — Quorum Queues (4.4): https://www.rabbitmq.com/docs/quorum-queues
- RabbitMQ docs — Consumers (4.4): https://www.rabbitmq.com/docs/consumers
- RabbitMQ docs — Publisher Confirms (4.4): https://www.rabbitmq.com/docs/confirms
- RabbitMQ docs — Time-To-Live: https://www.rabbitmq.com/docs/ttl
