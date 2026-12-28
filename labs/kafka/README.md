# Lab Kafka

Cụm 3 broker (KRaft, `apache/kafka:4.4.0`) và một ứng dụng Spring Boot nhỏ để tự gây lỗi rồi quan sát.

Hướng dẫn từng bước: [docs/kafka/15-lab.md](../../docs/kafka/15-lab.md)

| File | Dùng để |
|---|---|
| `docker-compose.yml` | Cụm Kafka, chỉ mở cổng trên `127.0.0.1` |
| `kafka.sh` | Chạy công cụ dòng lệnh của Kafka trong container |
| `app/` | Consumer Spring Kafka, mỗi kịch bản là một profile |

Không dùng cấu hình này cho production: không có TLS và xác thực.
