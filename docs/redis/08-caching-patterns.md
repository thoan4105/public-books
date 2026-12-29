# 08 — Caching patterns và các nghịch lý của cache

Cache là bài toán về **tính đúng đắn**, không phải về tốc độ. Tốc độ là phần dễ.

!!! info "Phiên bản"
    Phần khái niệm không phụ thuộc phiên bản. Mặc định của Spring đối chiếu với Spring Data Redis 4.2.

## 1. Khái niệm: cache tạo ra vấn đề gì

Khi bạn thêm cache, bạn tạo ra một **bản sao thứ hai của sự thật**. Từ đó phát sinh:

- **Staleness**: bản sao lỗi thời bao lâu là chấp nhận được?
- **Invalidation**: ai xoá, khi nào, và nếu xoá thất bại thì sao?
- **Thundering herd**: khi bản sao biến mất, chuyện gì xảy ra với nguồn?
- **Correctness under concurrency**: hai luồng đọc/ghi xen kẽ có tạo ra cache sai vĩnh viễn không?

Câu thứ tư là câu khó nhất và bị bỏ qua nhiều nhất.

---

## 2. Các pattern

### 2.1 Cache-Aside (Lazy Loading) — mặc định

```java
public CustomerProfile get(String id) {
    String key = "los:cust:" + id + ":prof";
    var cached = redis.get(key);
    if (cached != null) return deserialize(cached);

    var fromDb = repository.findById(id);          // 1
    redis.set(key, serialize(fromDb), Duration.ofMinutes(10)); // 2
    return fromDb;
}
```

Ưu: đơn giản, chỉ cache thứ được dùng, cache chết không ảnh hưởng tính đúng đắn.
Nhược: cache miss đầu tiên chậm; và có **race condition tinh vi**:

```
T1: đọc DB, được giá trị V1 (chưa kịp SET)
T2: cập nhật DB thành V2, DEL cache
T1: SET cache = V1        ← cache giữ giá trị cũ cho đến khi TTL hết
```

Đây là lý do **TTL là bắt buộc, kể cả khi bạn có invalidation chủ động**. TTL là cơ chế tự chữa lành cho mọi race condition bạn chưa nghĩ ra.

### 2.2 Write flow: Delete vs Update, và thứ tự

Bốn lựa chọn khi ghi:

| Cách | Vấn đề |
|---|---|
| Update DB → Update cache | Hai write đồng thời có thể ghi ngược thứ tự → cache sai lâu dài |
| Update cache → Update DB | Nếu DB fail, cache sai; tệ hơn |
| **Delete cache → Update DB** | Cửa sổ giữa hai bước, một reader có thể load giá trị cũ và cache lại |
| **Update DB → Delete cache** | Cửa sổ nhỏ hơn nhiều; là lựa chọn tiêu chuẩn |

**Kết luận thực dụng: Update DB rồi Delete cache (không phải update cache).** Lý do:

- Delete rẻ và idempotent.
- Tránh ghi cache giá trị mà có thể không bao giờ được đọc (lazy).
- Tránh lost update do hai luồng ghi cache ngược thứ tự.

Nếu cần chặt hơn: **Cache-Aside + delayed double delete** (xoá, cập nhật DB, đợi một khoảng dài hơn thời gian đọc DB rồi xoá lần nữa) để dọn giá trị bẩn do reader chèn vào. Đây là hack, không phải giải pháp đẹp, nhưng thực tế nhiều hệ thống dùng.

Chặt nhất: **invalidation qua CDC** (Debezium đọc WAL của PostgreSQL → Kafka → consumer xoá cache). Ưu điểm quyết định: invalidation **không phụ thuộc vào việc mọi code path đều nhớ xoá cache**. Với hệ thống có nhiều service cùng ghi vào một bảng, đây là cách đáng tin hơn hẳn. Facebook làm đúng như vậy (mục 7).

### 2.3 Read-Through / Write-Through / Write-Behind

- **Read-through**: cache tự load từ DB (logic nằm trong cache layer, ví dụ Caffeine `LoadingCache` hoặc Redisson `RMapCache` với loader). Ưu: app code sạch. Nhược: khó kiểm soát.
- **Write-through**: ghi cache và DB đồng bộ. Cache luôn tươi, nhưng latency write tăng và cần xử lý partial failure.
- **Write-behind (write-back)**: ghi cache, flush DB bất đồng bộ. Throughput write rất cao. **Mất dữ liệu khi Redis chết.** Trong fintech, gần như không bao giờ chấp nhận được cho dữ liệu giao dịch; có thể dùng cho counter/metric.

### 2.4 Ba nghịch lý kinh điển

**(a) Cache Penetration** — query key **không tồn tại** liên tục (thường là tấn công, hoặc ID sai). Mọi request đều miss và đập vào DB.

Giải pháp:

- Cache **negative result** với TTL ngắn: `SET cust:999999 "__NULL__" EX 60`.
- **Bloom filter** chứa toàn bộ ID hợp lệ, kiểm tra trước khi vào DB. Bloom không có false negative → nếu Bloom nói "không có" thì chắc chắn không có.

**(b) Cache Breakdown / Stampede** — một **hot key** hết hạn, 5000 request đồng thời cùng miss và cùng gọi DB.

Giải pháp theo mức độ:

1. **Mutex / single-flight**: chỉ một luồng được load, các luồng khác chờ hoặc trả giá trị cũ.
```java
if (redis.set(lockKey, token, SetArgs.Builder.nx().px(3000)) != null) {
    try { value = loadFromDb(); redis.setex(key, ttl, value); }
    finally { releaseIfOwner(lockKey, token); }   // DELEX lockKey IFEQ token, xem bài 09
} else {
    return waitOrStale(id);   // chờ CÓ GIỚI HẠN số lần, hoặc trả giá trị cũ
}
```
2. **Logical expiration**: value chứa field `expireAt`; key trong Redis **không bao giờ hết hạn**. Khi đọc thấy quá hạn logic → trả giá trị cũ ngay + spawn task refresh nền. Hot key không bao giờ miss vì hết hạn (vẫn có thể miss vì bị evict hoặc Redis khởi động lại, nên vẫn cần cách 1 làm lớp sau). Rất hợp với hot key.
3. **Probabilistic early expiration** (XFetch): refresh sớm với xác suất tăng dần khi gần hết hạn — `now - delta*beta*ln(rand()) >= expiry`. Mượt hơn, không cần lock.

[Lab 8](18-lab.md) đo ba cách với 200 luồng đọc một key, mỗi lần nạp từ DB mất 200 ms, chạy 6 giây:

| Cách | Số lần gọi DB | Gọi đồng thời nhiều nhất | p99 của người đọc |
|---|---|---|---|
| Không bảo vệ | 1.000 | 200 | 206 ms |
| Single-flight, người khác chờ | 5 | 1 | 205 ms |
| Trả giá trị cũ, làm mới ở nền | 7 | 1 | 27 ms |

Single-flight cứu **database** nhưng người đọc vẫn phải chờ. Muốn cứu cả hai thì phải chấp nhận trả giá trị cũ.

**(c) Cache Avalanche** — **nhiều key** hết hạn cùng lúc (thường do warm-up cùng thời điểm), hoặc Redis chết hẳn.

Giải pháp:

- **TTL jitter**: `ttl = base + random(0, base * 0.2)`.
- **Multi-level cache**: L1 in-process (Caffeine, 1–5s TTL) + L2 Redis. L1 hấp thụ hot key và bảo vệ cả khi Redis chết. Rất hiệu quả với hot key, và cũng là bảo hiểm khi Redis hỏng.
- **Circuit breaker + bulkhead** ở tầng DB: khi Redis chết, giới hạn số truy vấn DB đồng thời thay vì để 10.000 thread cùng vào (Resilience4j Bulkhead/RateLimiter).

### 2.5 Multi-level cache và vấn đề đồng bộ L1

L1 in-process nhanh nhưng mỗi pod có bản sao riêng → invalidation phải broadcast. Ba cách:

- **Pub/Sub**: publish `invalidate:cust:123`, mọi pod subscribe và xoá L1. Đơn giản, at-most-once (mất message khi pod disconnect).
- **Redis client-side caching (RESP3 tracking)**: Redis chủ động push invalidation cho client đang cache key đó. Lettuce hỗ trợ. Chính xác hơn Pub/Sub thủ công.
- **TTL rất ngắn cho L1** (1–3s) và chấp nhận stale. Đơn giản nhất, thường là đủ.

---

## 3. Ví dụ thực tế (lending)

| Dữ liệu | TTL | Invalidation | Lý do |
|---|---|---|---|
| Bảng lãi suất sản phẩm | 30 phút | Pub/Sub khi admin sửa | Ít đổi, đọc cực nhiều, hot key → cần L1 + logical expiration |
| Kết quả bureau (PCB/CIC) | 30 ngày | Không | Đắt tiền, bất biến trong kỳ |
| Hồ sơ khách hàng | 10 phút | CDC từ Postgres | Nhiều service cùng ghi |
| Hạn mức tín dụng khả dụng | **Không cache** | — | Đọc-sửa-ghi có tranh chấp; phải đọc từ DB có lock hoặc dùng atomic counter trong Redis như nguồn chân lý có reconcile |
| Trạng thái hồ sơ vay | 5–30s | Event từ Kafka | Cần tươi nhưng chịu được vài giây |
| Danh mục tỉnh/huyện | 24h + L1 | Deploy mới | Bất biến thực tế |

Bảng lãi suất là **hot key điển hình**: 20.000 req/s cùng đọc một key. Nếu để TTL thường, mỗi 30 phút có một stampede. Dùng logical expiration + L1 Caffeine 5s → mỗi pod chỉ hỏi Redis khoảng một lần mỗi 5 giây, bất kể có bao nhiêu request.

---

## 4. Trade-off tổng hợp

| Pattern | Consistency | Complexity | Chịu Redis chết | Dùng khi |
|---|---|---|---|---|
| Cache-aside + TTL | Yếu (bounded by TTL) | Thấp | Tốt | Mặc định |
| + Delete on write | Trung bình | Thấp | Tốt | Khi TTL dài |
| + CDC invalidation | Tốt | Cao (thêm Debezium/Kafka) | Tốt | Nhiều writer, TTL dài |
| Write-through | Tốt | Trung bình | Kém (write fail) | Ít write, cần tươi |
| Write-behind | Kém | Cao | **Mất dữ liệu** | Counter, metric, không dùng cho tiền |
| Logical expiration | Yếu nhưng ổn định | Trung bình | Tốt | Hot key |
| Multi-level | Yếu hơn (L1 stale) | Cao | Rất tốt | QPS cực cao |

---

## 5. Best practices

- **Không có TTL = bug.** Kể cả khi bạn có invalidation hoàn hảo. Lưu ý `RedisCacheManager` của Spring **mặc định không đặt TTL**.
- Đặt TTL theo **mức chịu đựng stale của nghiệp vụ**, không theo cảm tính. Hỏi PO: "dữ liệu này cũ 5 phút thì ai đau?"
- Serialize bằng format gọn và ổn định: JSON dễ debug nhưng to hơn protobuf/MessagePack. Đo trên payload của bạn; với hàng chục triệu key, chênh lệch là tiền thật.
- **Version hoá key khi đổi schema**: `los:cust:v2:{id}` — tránh deserialization error hàng loạt khi deploy.
- Đo **hit rate theo từng loại cache**, không phải hit rate toàn cục. Hit rate 95% tổng có thể che giấu một loại cache 20%.
- Mọi đường gọi cache phải có **fallback khi Redis lỗi** — bắt exception, log, đi thẳng DB (có bulkhead). Không được ném lỗi lên user.
- Không cache dữ liệu đã cá nhân hoá theo quyền mà không đưa yếu tố quyền vào key — đây là lỗ hổng rò rỉ dữ liệu. Sự cố [OpenAI, 2023](13-java-client-spring-data.md#6-case-production) cho thấy vì sao nên lưu thêm **chủ sở hữu** vào value và kiểm tra lại khi đọc.

---

## 6. Bẫy production

1. **Cache key trùng giữa các môi trường** (dev/prod chung Redis) → dữ liệu prod hiển thị ở dev hoặc ngược lại.
2. **Cache object có chứa `LocalDateTime` với Jackson mặc định** → sai timezone hoặc deserialize fail sau khi nâng version lib.
3. **Cache toàn bộ list kết quả tìm kiếm** → key nổ tung theo tổ hợp filter, hit rate ~0, chỉ tốn RAM.
4. **Invalidation dựa trên code path** → một service mới ghi vào DB mà không xoá cache → dữ liệu bẩn vĩnh viễn (nếu TTL dài).
5. **Cache trong transaction**: xoá cache **trước** khi commit DB → reader load giá trị chưa commit hoặc giá trị cũ. Luôn xoá cache **sau commit** (dùng `TransactionSynchronization.afterCommit` trong Spring).
6. **`@Cacheable` của Spring với Redis mặc định dùng JDK serialization** → payload lớn, không đọc được từ ngôn ngữ khác, dễ vỡ khi đổi class.

---

## 7. Case production

### 7.1 Facebook, 2013: vé cho phép ghi cache

**Bối cảnh.** Bài báo "Scaling Memcache at Facebook" (NSDI 2013) mô tả tầng cache look-aside trước MySQL. Đây là Memcached, không phải Redis, nhưng vấn đề giống hệt mục 2.1 và 2.4.

**Triệu chứng.** Hai thứ đã nói ở trên: *stale set* (luồng đọc chậm ghi đè giá trị cũ lên cache sau khi có người vừa xoá) và *thundering herd* (một key nóng bị xoá liên tục, mọi luồng đọc đổ vào DB).

**Cơ chế và cách xử lý.** Một cơ chế duy nhất giải quyết cả hai, gọi là **lease**:

- Khi miss, server cache trả về một **vé 64 bit** gắn với key đó. Muốn `set` phải nộp vé.
- Có lệnh xoá xen vào giữa thì vé bị huỷ, `set` đến sau bị từ chối. Hết stale set.
- Mỗi key chỉ phát **một vé mỗi 10 giây**. Luồng khác được bảo chờ một chút rồi thử lại, hoặc dùng tạm giá trị vừa bị xoá. Hết thundering herd: với nhóm key dễ bị, tải đỉnh lên DB giảm từ 17 nghìn xuống 1,3 nghìn truy vấn/giây.

Ba quyết định khác cũng đáng mượn:

- **Xoá chứ không cập nhật** cache khi ghi DB, vì xoá là idempotent. Đúng kết luận ở mục 2.2.
- **Xoá theo log của database**: một tiến trình đọc commit log của MySQL rồi phát lệnh xoá, nên không phụ thuộc vào việc code nào quên xoá.
- **Cache chết thì không đổ sang node cache khác.** Một key có thể chiếm 20% tải của một server, dồn sang node khác là node đó chết theo. Họ dành khoảng 1% số server (Gutter) làm chỗ tạm với TTL ngắn; số lỗi client nhìn thấy giảm 99%.

**Áp vào hệ thống của bạn.** Redis không có lệnh lease, nhưng mô phỏng được bằng số phiên bản:

```text
Đọc miss:  v = GET ver:{id}  →  đọc DB  →  ghi cache CHỈ KHI ver:{id} vẫn bằng v
Ghi:       cập nhật DB       →  INCR ver:{id}, xoá cache
```

Bước "ghi khi phiên bản chưa đổi" phải nguyên khối: một đoạn Lua ngắn, hai key cùng hash tag. Chỉ làm vậy cho loại dữ liệu mà cũ vài phút là có người đau; còn lại TTL ngắn là đủ.

**Kiểm tra ngay:** chọn cache quan trọng nhất và hỏi: *Redis mất trắng dữ liệu lúc cao điểm thì DB nhận bao nhiêu truy vấn/giây, và chịu nổi không?* Hit rate 90% nghĩa là tải DB tăng gấp 10. Xem thêm [metastable failure](../distributed-systems/11-backpressure.md).

**Giới hạn.** Quy mô của họ khác bạn rất xa. Thứ dùng lại được là *vé* và *xoá theo log*; Gutter thì hầu hết hệ thống chưa cần.

---

## 8. Câu hỏi tự kiểm tra

1. Vì sao "update DB rồi delete cache" tốt hơn "update DB rồi update cache"?
2. Mô tả đầy đủ race condition khiến cache-aside giữ giá trị cũ, và giải thích vì sao TTL là biện pháp cuối cùng.
3. Phân biệt penetration, breakdown, avalanche và giải pháp tương ứng.
4. Bạn có 1 key được đọc 50.000 lần/giây. Thiết kế để không bao giờ có stampede.
5. Trong Spring, vì sao xoá cache trong `@Transactional` mà không dùng `afterCommit` là sai?
6. Khi nào bạn chọn CDC invalidation thay vì xoá cache trong code?

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Nishtala và cộng sự, [Scaling Memcache at Facebook](https://www.usenix.org/system/files/conference/nsdi13/nsdi13-final170_update.pdf), NSDI 2013
- Spring Data Redis, [Redis Cache](https://docs.spring.io/spring-data/redis/reference/redis/redis-cache.html): mặc định của `RedisCacheManager`
- Redis, [Client-side caching](https://redis.io/docs/latest/develop/clients/client-side-caching/)
