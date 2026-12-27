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
| 15 | [15-production-failure-modes.md](15-production-failure-modes.md) | 12 sự cố kinh điển và cách phòng ngừa |
| 16 | [16-architecture-decision.md](16-architecture-decision.md) | Sizing, topology selection, khi nào KHÔNG dùng Redis, alternatives |
| 17 | [17-interview-senior-architect.md](17-interview-senior-architect.md) | Câu hỏi phỏng vấn + khung trả lời |

---

## Cách đọc

- **Đọc tuần tự 01 → 07.** Đây là phần "internals". Không hiểu phần này thì mọi pattern ở phần sau chỉ là copy-paste.
- **08 → 13 là phần pattern**, có thể đọc theo nhu cầu.
- **14 → 16 là phần ops/kiến trúc**, đọc trước khi bạn ký vào một design doc.
- Mỗi file có mục **"Bẫy production"** và **"Câu hỏi tự kiểm tra"**. Nếu trả lời được hết phần tự kiểm tra, bạn ở mức senior vững về Redis.

## Phiên bản tham chiếu

Nội dung viết theo Redis 7.x (OSS). Những chỗ khác biệt đáng kể với 6.x sẽ được ghi chú. Lưu ý licensing: từ Redis 7.4 chuyển sang RSALv2/SSPL, dẫn tới fork **Valkey** (Linux Foundation); từ Redis 8.0 có thêm lựa chọn AGPLv3. Về mặt kỹ thuật, internals của Valkey gần như tương đương ở thời điểm fork, nên toàn bộ series vẫn áp dụng được cho Valkey.
