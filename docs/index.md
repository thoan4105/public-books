---
title: Trang chủ
---

# Thư viện tài liệu kỹ thuật

Chín bộ tài liệu về hệ thống backend, viết bằng tiếng Việt cho backend engineer muốn hiểu cơ chế bên dưới thay vì chỉ nhớ cách dùng. Ví dụ code dùng Java và Spring Boot. Mỗi bộ đứng độc lập và có trang mở đầu kèm gợi ý cách đọc.

!!! note "Về độ chính xác"
    Nội dung được viết với sự hỗ trợ của AI. Số liệu, giá trị mặc định và hành vi theo phiên bản cần được đối chiếu với tài liệu chính thức trước khi áp dụng vào production.

## Nền tảng hệ thống

| Bộ tài liệu | Nội dung | Quy mô |
|---|---|---|
| [Phần cứng, OS, I/O và mạng](base-os/README.md) | Cache, virtual memory, `fsync`, TCP và phương pháp đo latency; có case và lab | 8 phần |
| [Database Internals](database-internals/README.md) | So sánh PostgreSQL, InnoDB và Oracle theo trục kiến trúc: MVCC, lock, WAL, plan | 22 bài và lab, theo PostgreSQL 19 |
| [Distributed Systems](distributed-systems/README.md) | Consistency, failure mode, idempotency, consensus, replication, backpressure, case production | 13 bài + lab |

## Messaging và cache

| Bộ tài liệu | Nội dung | Quy mô |
|---|---|---|
| [Kafka trong production](kafka/README.md) | Vì sao message không được xử lý: chẩn đoán theo producer, broker, consumer, downstream | 14 bài |
| [RabbitMQ chuyên sâu](rabbitmq-deep-dive/README.md) | Định tuyến AMQP, độ tin cậy, vận hành RabbitMQ 4.4, so sánh theo use case với Kafka, NATS, SQS, PostgreSQL; case production | 15 chương + lab |
| [Redis](redis/README.md) | Internals, persistence, cluster, caching pattern, distributed lock, case production | 17 bài + lab |

## Thiết kế và kiến trúc phần mềm

| Bộ tài liệu | Nội dung | Quy mô |
|---|---|---|
| [Design Pattern từ bản chất](design-patterns-first-principles/README.md) | Suy ra pattern từ lực thiết kế và cơ chế ngôn ngữ thay vì học thuộc catalog GoF | 12 chương |
| [Clean Architecture](clean-architecture-solution/README.md) | Dependency Rule, use case, adapter; modular monolith, bounded context, migrate legacy | 15 chương |
| [Event-Driven DDD](event-driven-ddd/README.md) | Domain event, outbox, idempotency, saga, Event Sourcing, CQRS; có case thật và lab | 16 chương |

## Đọc từ đâu

**Học có hệ thống**, từ tầng dưới lên:

1. [Phần cứng, OS, I/O và mạng](base-os/README.md), rồi [Database Internals](database-internals/README.md)
2. [Distributed Systems](distributed-systems/README.md)
3. [Kafka](kafka/README.md), [RabbitMQ](rabbitmq-deep-dive/README.md), [Redis](redis/README.md) theo công cụ đang dùng
4. [Design Pattern](design-patterns-first-principles/README.md), [Clean Architecture](clean-architecture-solution/README.md), rồi [Event-Driven DDD](event-driven-ddd/README.md)

**Đang có vấn đề cần xử lý:**

| Tình huống | Vào thẳng |
|---|---|
| Consumer Kafka không xử lý message | [Observability và runbook](kafka/10-observability-va-runbook.md) |
| Redis chậm, mất dữ liệu hoặc hết bộ nhớ | [Sự cố Redis có thật và kịch bản minh hoạ](redis/15-production-failure-modes.md) |
| Message RabbitMQ bị lỗi, cần retry hoặc DLX | [Khi message không xử lý được](rabbitmq-deep-dive/06-failure-handling-dlx.md) |
| Gọi service ngoài bị timeout, không rõ kết quả | [Case study: payment timeout](distributed-systems/12-case-study-payment-timeout.md) |
| Đo latency nhưng nghi số liệu sai | [Phương pháp đo](base-os/06-phuong-phap-do.md) |
| Chọn giữa RabbitMQ và Kafka | [Ma trận quyết định](rabbitmq-deep-dive/15-decision-matrix.md) |
| Bảng PostgreSQL bloat, transaction dài | [MVCC](database-internals/01-truc-kien-truc/01-04-mvcc.md) |

**Ôn phỏng vấn Senior/Architect:** [Kafka](kafka/12-cau-hoi-senior-architect.md) · [Redis](redis/17-interview-senior-architect.md) · [Distributed Systems](distributed-systems/13-architect-playbook.md) · [Database](database-internals/99-on-tap/cau-hoi-phan-bien.md) · [OS và mạng](base-os/07-lab-va-on-tap.md)
