# Redis từ Senior đến Solution Architect

Series này **không** dạy cách dùng lệnh Redis. Mục tiêu là hiểu **tại sao Redis được thiết kế như vậy**, nó hỏng như thế nào trong production, và khi nào **không** nên dùng nó.

Giả định người đọc: backend engineer đã dùng Redis ở mức cache-aside, biết `GET/SET/HGETALL`, đã từng deploy Redis trong Kubernetes, và giờ cần chịu trách nhiệm cho quyết định kiến trúc.

---

## Nguyên tắc xuyên suốt

1. **Redis là một single-threaded state machine chạy trên RAM.** Gần như mọi đặc tính (nhanh, atomic, dễ tắc nghẽn, mất dữ liệu khi failover) đều suy ra được từ câu này.
2. **Redis đánh đổi durability và consistency lấy latency.** Nếu bạn cần cả ba, bạn đang dùng sai công cụ.
3. **Mọi thứ trong Redis đều là trade-off về bộ nhớ.** Encoding, persistence, replication buffer, client buffer — tất cả đều ăn RAM và RAM là tài nguyên cứng.
4. **Failure mode quan trọng hơn happy path.** Một kiến trúc Redis "đúng" là kiến trúc mà bạn biết chính xác điều gì xảy ra khi node chết giữa lúc ghi.

---

## Cấu trúc series

| # | File | Nội dung cốt lõi |
|---|------|------------------|
| 01 | [01-mental-model-kien-truc-noi-bo.md](01-mental-model-kien-truc-noi-bo.md) | Event loop, RESP, vòng đời một command, tại sao single-thread lại nhanh |
| 02 | [02-data-structures-internals.md](02-data-structures-internals.md) | SDS, listpack, quicklist, skiplist, dict + rehash, encoding conversion |
| 03 | [03-memory-eviction-expiration.md](03-memory-eviction-expiration.md) | jemalloc, fragmentation, maxmemory, LRU/LFU xấp xỉ, lazy vs active expire |
| 04 | [04-persistence-durability.md](04-persistence-durability.md) | RDB fork + COW, AOF fsync policy, rewrite, hybrid, ranh giới durability thật sự |
| 05 | [05-threading-latency-performance.md](05-threading-latency-performance.md) | io-threads, blocking command, pipelining, big key, latency budget |
| 06 | [06-replication-consistency.md](06-replication-consistency.md) | PSYNC, repl backlog, async replication, WAIT, mất write khi failover |
| 07 | [07-ha-sentinel-va-cluster.md](07-ha-sentinel-va-cluster.md) | Sentinel quorum, Cluster hash slot, MOVED/ASK, resharding, split-brain |
| 08 | [08-caching-patterns.md](08-caching-patterns.md) | Cache-aside vs write-through, TTL strategy, stampede/penetration/avalanche |
| 09 | [09-distributed-lock.md](09-distributed-lock.md) | SET NX PX, fencing token, tranh cãi Redlock, Redisson watchdog |
| 10 | [10-rate-limiting-va-counter.md](10-rate-limiting-va-counter.md) | Fixed/sliding window, token bucket, atomicity bằng Lua, hot key |
| 11 | [11-messaging-pubsub-list-stream.md](11-messaging-pubsub-list-stream.md) | Pub/Sub vs List vs Stream, consumer group, at-least-once, khi nào phải dùng Kafka |
| 12 | [12-transaction-lua-function.md](12-transaction-lua-function.md) | MULTI/EXEC không phải transaction, WATCH/CAS, Lua atomicity, Function |
| 13 | [13-java-client-spring-data.md](13-java-client-spring-data.md) | Lettuce vs Jedis vs Redisson, connection model, timeout, serialization |
| 14 | [14-observability-ops.md](14-observability-ops.md) | INFO metrics phải alert, latency monitor, bigkeys, hot key, capacity |
| 15 | [15-production-failure-modes.md](15-production-failure-modes.md) | 5 sự cố có thật đặt cạnh nhau, 12 kịch bản minh hoạ, checklist |
| 16 | [16-architecture-decision.md](16-architecture-decision.md) | Sizing, topology selection, khi nào KHÔNG dùng Redis, alternatives |
| 17 | [17-interview-senior-architect.md](17-interview-senior-architect.md) | Câu hỏi phỏng vấn + khung trả lời |
| 18 | [18-lab.md](18-lab.md) | 8 thí nghiệm chạy được: mất dữ liệu, lock đôi, đầy bộ nhớ, stampede |

---

## Cách đọc

- **Đọc tuần tự 01 → 07.** Đây là phần "internals". Không hiểu phần này thì mọi pattern ở phần sau chỉ là copy-paste.
- **08 → 13 là phần pattern**, có thể đọc theo nhu cầu.
- **18 là lab**, mỗi thí nghiệm dưới vài phút. Đọc bài nào thì chạy lab của bài đó.
- **14 → 16 là phần ops/kiến trúc**, đọc trước khi bạn ký vào một design doc.
- Mỗi file có mục **"Bẫy production"** và **"Câu hỏi tự kiểm tra"**. Nếu trả lời được hết phần tự kiểm tra, bạn ở mức senior vững về Redis.

## Case production trong bộ này

| Tổ chức | Bài học một dòng | Bài |
|---|---|---|
| Twilio, 2013 | Khởi động lại sai cấu hình, số dư về 0 | [04](04-persistence-durability.md#7-case-production) |
| Facebook, 2013 | Muốn ghi cache phải có vé còn hiệu lực | [08](08-caching-patterns.md#7-case-production) |
| Kleppmann và antirez, 2016 | Lock nào cũng hết hạn; storage phải tự kiểm tra | [09](09-distributed-lock.md#7-case-production) |
| Figma, 2017 và Stripe | Chọn và vận hành rate limiter | [10](10-rate-limiting-va-counter.md#7-case-production) |
| Grab, 2019 | Một replica chết, client tự làm hỏng cả pipeline | [07](07-ha-sentinel-va-cluster.md#f-case-production) |
| GitLab, 2022 | TTL quá dài làm Redis giật theo nhịp | [03](03-memory-eviction-expiration.md#7-case-production) |
| OpenAI, 2023 | Kiểm tra dữ liệu cache có đúng chủ không | [13](13-java-client-spring-data.md#6-case-production) |

## Phiên bản tham chiếu

Đối chiếu với **Redis 8.10.3**, Lettuce 7.8, Jedis 8.0, Spring Data Redis 4.2 (Spring Boot 4.2), tháng 12/2026. Lệnh nào mới có từ bản 8.x đều ghi rõ phiên bản, kèm cách làm cho bản cũ.

**Về Valkey.** Từ 7.4 Redis đổi giấy phép, dẫn tới bản tách **Valkey** (Linux Foundation); từ 8.0 Redis có thêm lựa chọn AGPLv3. Phần nguyên lý trong bộ này đúng cho cả hai. Phần **lệnh mới, cấu hình và số đo thì không mặc nhiên đúng cho Valkey**, vì hai bên đã phát triển riêng từ sau 7.2. So sánh ngắn ở [bài 16](16-architecture-decision.md).
