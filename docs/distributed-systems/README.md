# Distributed Systems cho Solution Architect — Series phân tích chuyên sâu

> Rà lại lần gần nhất: 2026-12-29. Nguồn ghi ở cuối từng bài.
>
> Bối cảnh xuyên suốt: hệ thống cho vay / thanh toán (LOS, CRM, Credit Engine, Core Banking, Payment Gateway).
> Stack tham chiếu: Java 21 / Spring Boot 4, PostgreSQL, MariaDB, Kafka, Redis, RabbitMQ, Kubernetes.

---

## 1. Triết lý của series

Hầu hết tài liệu distributed systems dạy **danh mục kỹ thuật** (Raft là gì, CAP là gì). Series này đi theo hướng khác: mọi khái niệm đều được suy ra từ **một sự thật vật lý duy nhất**:

> Trong hệ phân tán, bạn không bao giờ quan sát được trạng thái hiện tại của một node khác. Bạn chỉ quan sát được **thông điệp về quá khứ của nó**, đến sau một độ trễ không xác định, và có thể không bao giờ đến.

Mọi thứ còn lại — consistency model, quorum, consensus, idempotency, fencing token, backpressure — đều là **hệ quả kỹ thuật** của sự thật đó. Nếu bạn hiểu điều này, bạn không cần học thuộc; bạn suy ra được.

Ba hệ quả gốc, sẽ lặp lại trong mọi bài:

| Hệ quả | Phát biểu | Sinh ra kỹ thuật gì |
|---|---|---|
| **H1. Không phân biệt được "chậm" và "chết"** | Không có thuật toán nào phân biệt được node chậm với node đã chết trong mạng bất đồng bộ (gốc của định lý FLP) | timeout, failure detector, lease, quorum, consensus |
| **H2. Timeout không phải là thất bại** | Timeout chỉ nói "tôi không biết". Trạng thái phía bên kia là **UNKNOWN**, không phải FAILED | idempotency, reconciliation, in-doubt transaction, saga |
| **H3. Không có "cùng lúc"** | Không có đồng hồ chung. "Trước/sau" chỉ tồn tại khi có quan hệ nhân quả | Lamport clock, vector clock, HLC, causal consistency, fencing token |

---

## 2. Bài toán trung tâm

Toàn bộ series được viết để cuối cùng trả lời được câu hỏi này một cách đầy đủ, chứ không phải bằng vài gạch đầu dòng:

> **"Payment Service gọi Bank Service, request timeout. Làm sao biết giao dịch đã thành công hay chưa?"**

Câu hỏi này là bài kiểm tra hội tụ của: transaction, consistency, failure model, idempotency, retry, reconciliation, state machine, và vận hành. Bài `12` là lời giải đầy đủ. Các bài trước là công cụ để hiểu lời giải đó.

---

## 3. Mục lục

### Phần I — Nền tảng: dữ liệu và giao tiếp

| # | File | Nội dung cốt lõi |
|---|---|---|
| 01 | [`01-consistency-models.md`](./01-consistency-models.md) | Linearizability, sequential, causal, eventual, session guarantees. Vì sao "consistency" trong ACID ≠ trong CAP |
| 02 | [`02-communication.md`](./02-communication.md) | TCP, HTTP/1.1–2–3, gRPC, WebSocket, Kafka, RabbitMQ — so sánh theo trục ordering / delivery / backpressure / failure |

### Phần II — Thất bại: bản chất của hệ phân tán

| # | File | Nội dung cốt lõi |
|---|---|---|
| 03 | [`03-failure-modes.md`](./03-failure-modes.md) | Timeout, retry, duplicate, lost message, partition, partial failure, split brain, clock skew, gray failure |
| 04 | [`04-idempotency.md`](./04-idempotency.md) | **Bài quan trọng nhất cho fintech.** Idempotency key, atomic claim, race condition, lưu response, triển khai Spring |
| 05 | [`05-distributed-lock.md`](./05-distributed-lock.md) | Redis/Redisson, ZooKeeper, etcd, DB advisory lock, vấn đề GC pause, fencing token, khi nào **không** cần lock |

### Phần III — Điều phối: ai là người quyết định

| # | File | Nội dung cốt lõi |
|---|---|---|
| 06 | [`06-leader-election.md`](./06-leader-election.md) | Lease, heartbeat, ZK/etcd/k8s Lease, ShedLock, batch job trong deployment nhiều replica |
| 07 | [`07-quorum-consensus.md`](./07-quorum-consensus.md) | R+W>N, sloppy quorum, read repair; Raft/Paxos/ZAB; vì sao Kafka ISR **không phải** quorum đa số |
| 08 | [`08-cap-pacelc.md`](./08-cap-pacelc.md) | Định nghĩa chính xác, những cách hiểu sai phổ biến, PACELC, phân loại hệ thống thật |

### Phần IV — Mở rộng: dữ liệu và tải

| # | File | Nội dung cốt lõi |
|---|---|---|
| 09 | [`09-replication.md`](./09-replication.md) | Single/multi-leader/leaderless, sync–semisync–async, replication lag, failover và RPO, CDC/Debezium |
| 10 | [`10-partitioning.md`](./10-partitioning.md) | Hash/range/consistent hashing, hot partition, rebalance, chọn partition key Kafka, partition PostgreSQL |
| 11 | [`11-backpressure.md`](./11-backpressure.md) | Little's Law, bounded queue, load shedding, bulkhead, circuit breaker, sizing HikariCP/Tomcat |

### Phần V — Hội tụ

| # | File | Nội dung cốt lõi |
|---|---|---|
| 12 | [`12-case-study-payment-timeout.md`](./12-case-study-payment-timeout.md) | Lời giải đầy đủ bài toán trung tâm: in-doubt transaction, query API, reversal, reconciliation, code Java |
| 13 | [`13-architect-playbook.md`](./13-architect-playbook.md) | Checklist thiết kế, bộ câu hỏi phỏng vấn Senior→Architect kèm khung trả lời, sai lầm kinh điển |
| 14 | [`14-lab.md`](./14-lab.md) | Ba lab chạy bằng JDK thuần: metastable failure, kiểm tra rồi mới ghi, jitter |

### Case production

| Case | Một câu | Bài |
|---|---|---|
| AWS DynamoDB, 10/2025 | Plan cũ ghi đè plan mới, rồi bị dọn mất | [03](03-failure-modes.md#7-case-production) |
| Cloudflare, 11/2025 | File cấu hình lớn gấp đôi làm proxy panic | [03](03-failure-modes.md#7-case-production) |
| Stripe | Một header cho mọi lệnh ghi | [04](04-idempotency.md#7-case-production) |
| Jepsen, etcd 3.4.3 | Lock trên kho nhất quán mạnh vẫn không loại trừ được | [05](05-distributed-lock.md#7-case-production) |
| Cloudflare, 11/2020 | Switch hỏng sáu phút, sự cố sáu tiếng rưỡi | [06](06-leader-election.md#7-case-production) |
| Roblox, 10/2021 | Cụm Consul chậm chứ không chết, 73 giờ | [07](07-quorum-consensus.md#7-case-production) |
| Jepsen, MariaDB Galera 12.1.2 | Lost update trên cụm khỏe mạnh | [08](08-cap-pacelc.md#7-case-production) |
| Jepsen, RDS PostgreSQL 17.4 | Primary và replica bất đồng về thứ tự | [01](01-consistency-models.md#7-case-production) |
| AWS Kinesis, 11/2020 | Thêm máy làm sập cả đội máy | [10](10-partitioning.md#7-case-production) |
| Slack, 01/2021 | Autoscaler gỡ máy đúng lúc cần thêm | [11](11-backpressure.md#7-case-production) |
| Shopify, 2022 | Thực hành của một đội thanh toán lớn | [12](12-case-study-payment-timeout.md#9-case-production) |

---

## 4. Cấu trúc mỗi bài

Các bài theo cùng một khung:

1. **Khái niệm** — định nghĩa chính xác, phân biệt với khái niệm dễ nhầm
2. **Cơ chế** — chạy dưới nắp capo thế nào
3. **Ví dụ** — tình huống fintech thật
4. **Trade-off** — bảng so sánh, không có "best practice" phi ngữ cảnh
5. **Best practices** — có điều kiện áp dụng
6. **Lỗi production** — các dạng lỗi hay gặp, viết dưới dạng tình huống khái quát
7. **Case production** — sự cố thật có tên và có nguồn, kèm cách áp vào hệ thống của bạn
8. **Câu hỏi Senior/Architect** — kèm gợi ý khung trả lời

---

## 5. Lộ trình đọc

**Nếu bạn có 1 tuần** → đọc `03` → `04` → `12`. Ba bài này là phần khác biệt lớn nhất giữa Senior và Architect trong domain tài chính.

**Nếu bạn chuẩn bị phỏng vấn Architect** → `08` → `03` → `04` → `07` → `12` → `13`.

**Nếu bạn đang thiết kế hệ thống mới** → `01` → `09` → `10` → `11` → `02`.

**Đọc tuần tự** nếu mục tiêu là xây nền chắc — thứ tự file đã được sắp theo phụ thuộc khái niệm.

---

## 6. Một cảnh báo về "best practice"

Trong hệ phân tán, gần như mọi câu trả lời đúng đều bắt đầu bằng *"tùy vào..."*. Series này cố gắng luôn nói rõ **tùy vào cái gì**, và khi nào một lựa chọn trở nên sai. Nếu bạn thấy một bài nào đó đưa ra kết luận tuyệt đối mà không kèm điều kiện, đó là chỗ cần nghi ngờ.

Những chỗ ngành còn tranh cãi (Redlock có an toàn không, exactly-once có tồn tại không, microservice có nên dùng distributed transaction không) sẽ được nêu rõ **cả hai phía**, không giấu.
