# 13 — Java client: Lettuce, Jedis, Redisson và Spring Data Redis

Phần lớn sự cố "Redis chậm" thực ra là sự cố **client**. File này tập trung vào mô hình kết nối và những cấu hình quyết định.

## 1. Ba client, ba triết lý

| | Jedis | Lettuce | Redisson |
|---|---|---|---|
| I/O | Blocking socket | **Netty, non-blocking** | Netty |
| Mô hình kết nối | Connection pool (1 conn = 1 thread tại một thời điểm) | **Multiplexing** — nhiều thread chia sẻ 1 connection | Multiplexing + pool |
| Thread-safe | Không (phải pool) | Có (`StatefulRedisConnection`) | Có |
| API | Sát Redis command | Sync/Async/Reactive | **Abstraction cao** (RMap, RLock, RQueue...) |
| Cluster | Có | Có, topology refresh cấu hình được | Có |
| Trọng lượng | Nhẹ | Trung bình | Nặng (nhiều tính năng) |
| Mặc định Spring Boot | Không (từ 2.0) | **Có** | Không |

### 1.1 Multiplexing của Lettuce — hiểu cho đúng

Lettuce gửi nhiều command từ nhiều thread trên **một** TCP connection, dựa vào tính chất Redis xử lý tuần tự và trả reply đúng thứ tự. Ưu điểm: rất ít connection (thường 1–2), không có connection pool contention, tận dụng pipelining tự nhiên ở tầng TCP.

**Nhưng multiplexing hỏng với:**

- **Blocking command** (`BLPOP`, `BRPOP`, `XREAD BLOCK`) — chiếm connection, chặn mọi command khác đang dùng chung. Phải dùng connection riêng.
- **Transaction (`MULTI/EXEC`)** — trạng thái gắn với connection.
- `SUBSCRIBE` — connection chuyển sang chế độ pub/sub.

Trong Spring Data Redis, `LettuceConnectionFactory` mặc định **shareNativeConnection = true**. Nếu bạn dùng `MULTI` hoặc blocking command mà không cấu hình pool, bạn sẽ gặp hành vi kỳ lạ. Bật pool khi cần:
```java
LettucePoolingClientConfiguration.builder()
    .poolConfig(poolConfig)   // commons-pool2
    .commandTimeout(Duration.ofMillis(300))
    .build();
```

**Quan điểm:** với workload thông thường (GET/SET/HGET), Lettuce không pool là lựa chọn tốt nhất — ít tài nguyên, throughput cao. Chỉ bật pool khi thực sự dùng blocking/transaction.

### 1.2 Khi nào chọn gì

- **Lettuce**: mặc định. Reactive, hiệu năng tốt, tích hợp Spring Boot sẵn.
- **Jedis**: khi cần đơn giản, code đồng bộ, ít phụ thuộc. Mô hình pool dễ hiểu hơn khi debug.
- **Redisson**: khi bạn cần các cấu trúc phân tán cấp cao (RLock, RSemaphore, RRateLimiter, RMapCache với TTL từng entry, RLocalCachedMap). Đừng dùng Redisson chỉ để `GET/SET` — nó thêm nhiều abstraction và một lượng object/thread không nhỏ.

Có thể dùng **Lettuce cho cache + Redisson cho lock** trong cùng ứng dụng; đây là cấu hình khá phổ biến, chỉ cần chấp nhận hai connection pool.

---

## 2. Cấu hình quyết định

### 2.1 Timeout — quan trọng nhất

```yaml
spring.data.redis:
  timeout: 300ms          # command timeout
  connect-timeout: 500ms
  lettuce:
    shutdown-timeout: 100ms
```

**Nguyên tắc:** timeout Redis phải **nhỏ hơn nhiều** so với timeout của API. Nếu API SLA 2s và Redis timeout 5s, thì khi Redis chậm bạn giữ thread 5s → thread pool Tomcat cạn → **toàn bộ ứng dụng chết vì cache chậm**. Đây là cascading failure kinh điển.

Redis khoẻ trả lời trong <1ms. Timeout 300ms đã là hào phóng gấp 300 lần. Nếu vượt 300ms thì Redis **đang có vấn đề** và bạn nên fallback ngay, không phải chờ tiếp.

### 2.2 Retry và circuit breaker

Lettuce tự reconnect (`ClientOptions.autoReconnect`), nhưng **không tự retry command**. Bạn phải quyết định:

- Command **idempotent** (`GET`, `SET` cùng giá trị) → retry được, 1 lần, có backoff nhỏ.
- Command **không idempotent** (`INCR`, `LPUSH`) → **không được retry mù**. Retry `INCR` sau timeout có thể tăng hai lần.

Bọc bằng Resilience4j:
```java
CircuitBreaker cb = CircuitBreaker.of("redis", CircuitBreakerConfig.custom()
    .slidingWindowSize(100).failureRateThreshold(50)
    .waitDurationInOpenState(Duration.ofSeconds(10))
    .slowCallDurationThreshold(Duration.ofMillis(200))
    .slowCallRateThreshold(50)
    .build());
```
Khi circuit mở → đi thẳng DB (có bulkhead). Đây là điều biến "Redis chết" từ **outage** thành **degradation**.

### 2.3 Topology refresh cho Cluster

Mặc định Lettuce **không** refresh topology theo chu kỳ → sau failover, client có thể treo. Bắt buộc cấu hình:
```java
ClusterTopologyRefreshOptions.builder()
    .enablePeriodicRefresh(Duration.ofSeconds(30))
    .enableAllAdaptiveRefreshTriggers()      // MOVED, ASK, persistent reconnect
    .adaptiveRefreshTriggersTimeout(Duration.ofSeconds(10))
    .dynamicRefreshSources(true)
    .build();
```
Đây là một trong những cấu hình bị bỏ sót nhiều nhất khi lên Cluster.

### 2.4 Serialization

`RedisTemplate` mặc định dùng **JdkSerializationRedisSerializer** — tệ:

- Payload lớn (2–5x so với JSON).
- Key nhị phân, không đọc được bằng `redis-cli`.
- Vỡ khi đổi `serialVersionUID` hoặc package.
- Không chia sẻ được với service viết bằng ngôn ngữ khác.

Cấu hình tối thiểu nên có:
```java
@Bean
RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory cf) {
    var t = new RedisTemplate<String, Object>();
    t.setConnectionFactory(cf);
    t.setKeySerializer(new StringRedisSerializer());
    t.setHashKeySerializer(new StringRedisSerializer());
    var json = new GenericJackson2JsonRedisSerializer(objectMapper());
    t.setValueSerializer(json);
    t.setHashValueSerializer(json);
    return t;
}
```
Cảnh báo bảo mật: `GenericJackson2JsonRedisSerializer` ghi **tên class** vào JSON và bật default typing khi deserialize. Nếu kẻ tấn công ghi được vào Redis, đây là vector **deserialization RCE**. Trong môi trường nhạy cảm, dùng serializer gắn với type cụ thể (`Jackson2JsonRedisSerializer<T>`) hoặc format binary có schema (protobuf/Avro).

So sánh nhanh: JSON dễ debug, ~100% baseline. MessagePack ~60–70%. Protobuf ~40–50% và nhanh hơn khi serialize. Với 50 triệu key, chênh lệch này là hàng chục GB RAM.

### 2.5 Spring Cache abstraction

```java
@Cacheable(value = "customerProfile", key = "#id", unless = "#result == null")
```
Tiện nhưng có bẫy:

- Mặc định `RedisCacheManager` **cache cả null** nếu bạn không dùng `unless` — hoặc ngược lại, `disableCachingNullValues()` sẽ ném lỗi khi giá trị null.
- **TTL phải cấu hình per-cache**, không dùng một TTL toàn cục:
```java
RedisCacheManager.builder(cf)
  .withCacheConfiguration("customerProfile", cfg.entryTtl(Duration.ofMinutes(10)))
  .withCacheConfiguration("productRate",   cfg.entryTtl(Duration.ofMinutes(30)))
  .build();
```
- `@Cacheable` **không** chống stampede. Nhiều request cùng miss sẽ cùng gọi method. Spring `CaffeineCacheManager` có, Redis thì không → phải tự làm (file 08).
- `@CacheEvict` trong `@Transactional` chạy **trước commit** → xem bẫy ở file 08. Dùng `TransactionAwareCacheManagerProxy` hoặc `afterCommit`.
- **Self-invocation không hoạt động** (proxy AOP) — gọi method `@Cacheable` từ trong cùng class thì cache bị bỏ qua.

---

## 3. JVM và Redis

- **GC pause làm mọi thứ trông như Redis chậm.** Trước khi debug Redis, kiểm tra GC log. Một Full GC 3s trùng với timeout Redis 2s → bạn sẽ đi sai hướng nhiều ngày.
- **Netty event loop thread** của Lettuce không được block. Nếu bạn dùng API reactive rồi gọi code blocking trong callback, bạn chặn event loop dùng chung → toàn bộ command chậm theo.
- Object churn từ deserialize payload lớn → tăng áp lực GC. Cache 1MB JSON × 10k req/s = 10GB/s allocation. Đây là lý do nữa để giữ payload nhỏ.
- Với Java 21, virtual thread hoạt động tốt với Jedis (blocking I/O được unmount) — làm mô hình pool của Jedis bớt tốn kém đáng kể. Đây là lý do hợp lệ để cân nhắc lại Jedis.

---

## 4. Best practices

- Đặt `command timeout` 200–500ms và **luôn** có fallback path.
- Circuit breaker cho mọi lời gọi Redis nằm trên critical path.
- Không retry command không idempotent.
- Serializer tường minh, key là String để `redis-cli` debug được.
- Đặt `client-name` (`CLIENT SETNAME`) theo service + pod → `CLIENT LIST` truy vết được ai gây ra vấn đề.
- Expose metric Micrometer: `lettuce.command.completion`, connection count, circuit breaker state, cache hit/miss theo tên cache.
- Với Cluster: bật periodic + adaptive topology refresh.
- Dùng `MGET`/pipeline thay vì vòng lặp `GET` — kiểm tra trong code review, đây là lỗi phổ biến nhất trong code dùng Redis (N+1 kiểu Redis).

## 5. Bẫy production

1. **Timeout mặc định 60s của Jedis** → Redis chậm kéo sập app.
2. **Không cấu hình topology refresh** → treo sau failover cho đến khi restart.
3. **Blocking command trên shared connection của Lettuce** → mọi command khác bị chặn.
4. **JDK serialization** → payload phình, dữ liệu không đọc được, vỡ khi refactor.
5. **`@Cacheable` trên method có tham số là object không override `hashCode`** → key sinh ra khác nhau mỗi lần, hit rate 0%.
6. **Kết nối Redis qua service mesh/sidecar có timeout riêng** → hai tầng timeout xung đột.
7. **Không đóng `SUBSCRIBE` connection** khi shutdown → connection leak tích luỹ sau nhiều lần redeploy.
8. **Dùng Redisson với hàng nghìn `RLock` object không release** → memory leak phía client.

## 6. Câu hỏi tự kiểm tra

1. Giải thích multiplexing của Lettuce và ba trường hợp nó không dùng được.
2. Vì sao timeout Redis cao lại **làm sự cố tệ hơn** thay vì an toàn hơn?
3. Command nào an toàn để retry sau timeout, command nào không? Nêu nguyên tắc chung.
4. Rủi ro bảo mật của `GenericJackson2JsonRedisSerializer` là gì?
5. Sau failover Cluster, app treo 10 phút rồi tự hồi phục. Nguyên nhân khả dĩ nhất và cách khắc phục?
6. Virtual thread (Java 21) thay đổi cân nhắc giữa Jedis và Lettuce như thế nào?
