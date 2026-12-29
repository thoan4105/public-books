# Lab RabbitMQ

Sáu chương trình Java và một lab CLI, dùng RabbitMQ 4.4.2 và Spring AMQP 4.2.1.

Hướng dẫn và kết quả: [docs/rabbitmq-deep-dive/16-lab.md](../../docs/rabbitmq-deep-dive/16-lab.md)

| Chương trình | Dùng để |
|---|---|
| `Lab1Timeout` | Consumer quá hạn bị huỷ, số consumer tụt dần |
| `Lab2NackReject` | nack lặp mãi, reject dừng ở delivery limit |
| `Lab3Spring` | Spring AMQP 4.1.1 so với 4.2.1 khi listener lỗi |
| `Lab4Prefetch` | Job ngắn kẹt sau job dài |
| `Lab5Delay` | TTL so với hẹn giờ giao của 4.4 |
| `Lab6Unroutable` | Message không ai nhận vẫn được confirm |

```bash
docker compose up -d
mvn -q compile exec:java -Dexec.mainClass=Lab1Timeout
mvn -q compile exec:java -Dexec.mainClass=Lab3Spring -Dspring-amqp.version=4.1.1
docker compose down -v
```

Cần Docker, JDK 21 và Maven. Broker thuộc project riêng `public-books-rabbitmq-lab`, không lưu dữ liệu, chỉ mở cổng trên 127.0.0.1. Trỏ sang broker khác bằng `-Damqp=amqp://user:pass@host:port`. Lab chỉ tạo và xoá queue, exchange có tên bắt đầu bằng `lab.`; đừng trỏ vào broker dùng chung.
