# Lab Event-Driven DDD

Tám chương trình Java, dùng PostgreSQL 19 nhúng, Spring Modulith 2.2.0 và Avro 1.12.0.

Hướng dẫn và kết quả: [docs/event-driven-ddd/16-lab.md](../../docs/event-driven-ddd/16-lab.md)

| Chương trình | Dùng để |
|---|---|
| `Lab1OutboxGap` | Đọc outbox theo sequence bỏ sót event; theo `xid8` thì không |
| `Lab2AggregateOrder` | Relay song song với `SKIP LOCKED` đảo thứ tự |
| `Lab3Deadline` | Xoá deadline trước khi xử lý làm đơn treo mãi |
| `Lab4EventStore` | Expected version, và ghi vào tháng đã khoá sổ |
| `Lab5Dcb` | Append condition cần `SERIALIZABLE` hoặc khoá |
| `Lab6Inbox` | Chống trùng đúng và sai |
| `shop.Lab7Modulith` | Publication dở dang khi process chết |
| `Lab8Schema` | Avro kiểm tra được gì |

```bash
mvn -q compile exec:exec -Dlab=Lab1OutboxGap
```

Cần JDK 21 và Maven. PostgreSQL được tải qua Maven, chạy trong thư mục tạm ở một cổng ngẫu nhiên và tự tắt; không dùng tới PostgreSQL đã cài trên máy. PostgreSQL không chạy bằng tài khoản root, nên trong container Linux hãy dùng user thường.
