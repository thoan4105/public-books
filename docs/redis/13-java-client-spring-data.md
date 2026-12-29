# 13 — Java client: Lettuce, Jedis, Redisson và Spring Data Redis

Rất nhiều sự cố "Redis chậm" thực ra là sự cố **client**. File này tập trung vào mô hình kết nối và những cấu hình quyết định.

!!! info "Phiên bản"
    Đối chiếu với Spring Boot 4.2 (Lettuce 7.8.0, Jedis 8.0.2, Spring Data Redis 4.2.0). Các đoạn code Lettuce và Spring dưới đây đã biên dịch với đúng các bản này.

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

Trong Spring Data Redis, `LettuceConnectionFactory` mặc định **shareNativeConnection = true**, và dùng connection riêng cho transaction và lệnh blocking. Không có pool thì mỗi lần như vậy là một connection mới. Bật pool khi dùng chúng thường xuyên:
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

Mặc định rất khác nhau: **Lettuce 60 giây**, **Jedis 2 giây**. Dùng Spring Boot với Lettuce mà không đặt `timeout` nghĩa là chấp nhận chờ một phút.

**Nguyên tắc:** timeout Redis phải **nhỏ hơn nhiều** so với timeout của API. Nếu API SLA 2s và Redis timeout 5s, thì khi Redis chậm bạn giữ thread 5s → thread pool Tomcat cạn → **toàn bộ ứng dụng chết vì cache chậm**. Đây là cascading failure kinh điển.

Redis khoẻ trong cùng datacenter thường trả lời trong khoảng 1 ms. Nếu vượt 300ms thì Redis **đang có vấn đề** và bạn nên fallback ngay, không phải chờ tiếp.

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

Client giữ một bản đồ "slot nào ở node nào". Bản đồ cũ sau failover là nguồn lỗi kéo dài.

| | Lettuce 6.x | Lettuce 7.x (Spring Boot 4.2) |
|---|---|---|
| Cập nhật khi gặp MOVED, ASK, mất kết nối nhiều lần... (adaptive) | Tắt | **Bật sẵn**, cách nhau ít nhất 5 giây |
| Cập nhật theo chu kỳ (periodic) | Tắt | Vẫn tắt |

Nên bật thêm phần chu kỳ, để client phát hiện thay đổi cả khi chưa có lệnh nào lỗi:

```yaml
spring.data.redis.lettuce.cluster.refresh.period: 30s
```

Nếu còn ở Lettuce 6.x thì phải tự bật cả hai (`enableAllAdaptiveRefreshTriggers()` và `enablePeriodicRefresh(...)`).

### 2.4 Serialization

`RedisTemplate` mặc định dùng **JdkSerializationRedisSerializer** — tệ:

- Payload lớn hơn JSON, vì kèm mô tả class.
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
    var chiChoPhep = BasicPolymorphicTypeValidator.builder()
        .allowIfSubType("vn.example.los.")          // chỉ class của mình
        .build();
    var json = GenericJacksonJsonRedisSerializer.builder()
        .enableDefaultTyping(chiChoPhep)
        .build();
    t.setValueSerializer(json);
    t.setHashValueSerializer(json);
    return t;
}
```
Từ Spring Data Redis 4.0, các serializer có chữ `Jackson2` trong tên bị đánh dấu sẽ xoá. Bản thay thế dùng Jackson 3: `GenericJacksonJsonRedisSerializer` và `JacksonJsonRedisSerializer<T>`.

Cảnh báo bảo mật: serializer kiểu "generic" ghi **tên class** vào JSON rồi dựa vào đó để tạo object khi đọc. Nếu cho phép mọi class và kẻ tấn công ghi được vào Redis, đây là đường **chạy mã từ xa qua deserialization**. Vì vậy:

- Tốt nhất: serializer gắn với một kiểu cụ thể (`JacksonJsonRedisSerializer<CustomerProfile>`), không cần tên class.
- Cần nhiều kiểu: `enableDefaultTyping(validator)` với danh sách cho phép, như đoạn code trên.
- Tránh `enableUnsafeDefaultTyping()`. Tên của nó đã nói lên tất cả.

Định dạng nhị phân (MessagePack, Protobuf) gọn hơn JSON. Gọn bao nhiêu thì đo trên payload thật của bạn trước khi đổi, vì cái giá là không đọc được bằng `redis-cli`.

### 2.5 Spring Cache abstraction

```java
@Cacheable(value = "customerProfile", key = "#id", unless = "#result == null")
```
Tiện nhưng có bẫy:

- **Không có TTL.** Mặc định của `RedisCacheManager` là không bao giờ hết hạn. Đây là thứ đầu tiên phải sửa.
- **Ghi bất đồng bộ khi dùng Lettuce.** `put`, `evict`, `clear` trả về **trước khi** Redis làm xong. Đọc lại ngay sau `@CacheEvict` có thể vẫn thấy giá trị cũ, và lỗi khi xoá không ném ra cho bạn mà đi vào `CacheErrorHandler`. Cần chắc chắn thì bật `immediateWrites()`.
- **Xoá cả cache bằng `KEYS`.** `@CacheEvict(allEntries = true)` mặc định dùng lệnh `KEYS`, chặn Redis trên keyspace lớn. Đổi sang `BatchStrategies.scan(...)`.
- Mặc định **cache cả null**. Dùng `disableCachingNullValues()` thì phải kèm `unless`, nếu không gặp null là ném lỗi.
- **TTL phải cấu hình per-cache**, không dùng một TTL toàn cục:
```java
var writer = RedisCacheWriter.create(cf, c -> c
    .immediateWrites()                              // chờ Redis xác nhận
    .batchStrategy(BatchStrategies.scan(1000)));    // không dùng KEYS

RedisCacheManager.builder(writer)
  .cacheDefaults(cfg.entryTtl(Duration.ofMinutes(5)))   // không để cache nào thiếu TTL
  .withCacheConfiguration("customerProfile", cfg.entryTtl(Duration.ofMinutes(10)))
  .withCacheConfiguration("productRate",   cfg.entryTtl(Duration.ofMinutes(30)))
  .transactionAware()                                  // chờ commit rồi mới ghi/xoá
  .build();
```
- `@Cacheable` **không** chống stampede: nhiều request cùng miss sẽ cùng gọi method. `sync = true` chỉ có tác dụng giữa các pod khi dùng `lockingRedisCacheWriter`, mà writer đó khoá theo **cả cache**, không theo từng key. Key nóng thì tự làm như [bài 08](08-caching-patterns.md).
- `@CacheEvict` cùng chỗ với `@Transactional`: mặc định **không có gì bảo đảm** việc xoá cache diễn ra sau commit. Bật `transactionAware()` như trên, hoặc tự xoá trong `afterCommit`.
- **Self-invocation không hoạt động** (proxy AOP) — gọi method `@Cacheable` từ trong cùng class thì cache bị bỏ qua.

---

## 3. JVM và Redis

- **GC pause làm mọi thứ trông như Redis chậm.** Trước khi debug Redis, kiểm tra GC log. Một Full GC 3s trùng với timeout Redis 2s rất dễ bị đọc nhầm thành sự cố Redis.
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
- Với Cluster: bật thêm periodic topology refresh.
- Dùng `MGET`/pipeline thay vì vòng lặp `GET` — kiểm tra trong code review, đây là N+1 kiểu Redis.

## 5. Bẫy production

1. **Timeout mặc định 60 giây của Lettuce** → Redis chậm kéo sập app.
2. **Lettuce 6.x không cấu hình topology refresh** → lỗi sau failover cho đến khi restart.
3. **Blocking command trên shared connection của Lettuce** → mọi command khác bị chặn.
4. **JDK serialization** → payload phình, dữ liệu không đọc được, vỡ khi refactor.
5. **`@Cacheable` với tham số là object có `toString()` không ổn định** (in ra thời gian, địa chỉ...) → Spring dựng key từ `toString()`, nên mỗi lần một key, hit rate 0%. Chỉ rõ `key = "#req.id"`.
6. **Kết nối Redis qua service mesh/sidecar có timeout riêng** → hai tầng timeout xung đột.
7. **Không đóng `SUBSCRIBE` connection** khi shutdown → connection leak tích luỹ sau nhiều lần redeploy.
8. **Dùng Redisson với hàng nghìn `RLock` object không release** → memory leak phía client.

## 6. Case production

### 6.1 OpenAI, 20/03/2023: đọc cache ra dữ liệu của người khác

**Bối cảnh.** ChatGPT giữ thông tin người dùng trong Redis Cluster. Server viết bằng Python, dùng redis-py ở chế độ asyncio.

**Triệu chứng.** Một số người thấy tiêu đề hội thoại của người khác. Khoảng 1,2% người dùng ChatGPT Plus hoạt động trong khung chín giờ có thể đã lộ thông tin thanh toán: họ tên, email, địa chỉ, bốn số cuối và ngày hết hạn thẻ. Số thẻ đầy đủ không bị lộ.

**Cơ chế.** Mỗi connection là hai hàng đợi: gửi lệnh vào một đầu, nhận kết quả ở đầu kia, **ghép cặp chỉ bằng thứ tự**.

1. Request A gửi lệnh rồi bị huỷ, trước khi đọc kết quả.
2. Connection được trả về pool, trong khi kết quả của A vẫn còn nằm trong đó.
3. Request B lấy connection này, gửi lệnh của mình, và đọc được **kết quả của A**.

Phần lớn trường hợp kiểu dữ liệu không khớp nên báo lỗi. Đôi khi kiểu lại khớp, và B nhận dữ liệu của A mà không có lỗi nào.

Lỗi có sẵn trong thư viện từ trước. Ngày hôm đó một thay đổi ở server làm số request bị huỷ tăng vọt, nên xác suất nhỏ thành sự cố.

**Cách xử lý.** Vá thư viện; thêm bước **kiểm tra dữ liệu lấy từ cache có đúng của người đang hỏi không**; cải thiện log để biết khi nào chuyện này xảy ra.

**Áp vào hệ thống của bạn.** Đây là lỗi của một thư viện Python, không phải của Lettuce hay Jedis. Nhưng *lớp kiểm tra* mà họ thêm vào thì dùng được cho mọi client:

```java
record CachedProfile(String ownerId, CustomerProfile data) {}

CachedProfile c = cache.get(key(customerId));
if (c != null && !c.ownerId().equals(customerId)) {
    metrics.counter("cache.owner.mismatch").increment();   // phải luôn bằng 0
    c = null;                                              // coi như miss, đọc DB
}
```

- Làm vậy cho dữ liệu cá nhân và dữ liệu tiền. Chi phí là vài chục byte.
- Nó bắt được cả những lỗi thường gặp hơn: key ghép sai, thiếu phần tenant trong key, dev và prod dùng chung Redis.
- Dùng Jedis tự quản lý pool thì connection gặp lỗi hay timeout phải **bị huỷ**, không được trả về pool.

**Giới hạn.** Bài của OpenAI không nói phiên bản redis-py. Theo issue #2665 trên GitHub của thư viện, bản vá đầu tiên chưa đủ và phải vá thêm.

---

## 7. Câu hỏi tự kiểm tra

1. Giải thích multiplexing của Lettuce và ba trường hợp nó không dùng được.
2. Vì sao timeout Redis cao lại **làm sự cố tệ hơn** thay vì an toàn hơn?
3. Command nào an toàn để retry sau timeout, command nào không? Nêu nguyên tắc chung.
4. Rủi ro bảo mật của serializer JSON kiểu "generic" là gì, và chặn bằng cách nào?
5. Sau failover Cluster, app treo 10 phút rồi tự hồi phục. Nguyên nhân khả dĩ nhất và cách khắc phục?
6. Virtual thread (Java 21) thay đổi cân nhắc giữa Jedis và Lettuce như thế nào?

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- OpenAI, [March 20 ChatGPT outage: Here's what happened](https://openai.com/index/march-20-chatgpt-outage/) (2023)
- redis-py, [issue #2665](https://github.com/redis/redis-py/issues/2665)
- Spring Data Redis 4.2, [Redis Cache](https://docs.spring.io/spring-data/redis/reference/redis/redis-cache.html), [Drivers](https://docs.spring.io/spring-data/redis/reference/redis/drivers.html)
- Lettuce, [ClusterTopologyRefreshOptions](https://github.com/redis/lettuce/blob/main/src/main/java/io/lettuce/core/cluster/ClusterTopologyRefreshOptions.java) và [RedisURI](https://github.com/redis/lettuce/blob/main/src/main/java/io/lettuce/core/RedisURI.java): các giá trị mặc định
- Jedis, [Protocol](https://github.com/redis/jedis/blob/master/src/main/java/redis/clients/jedis/Protocol.java): timeout mặc định
- Spring Boot, [Application properties](https://docs.spring.io/spring-boot/appendix/application-properties/index.html): nhóm `spring.data.redis`
