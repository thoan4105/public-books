# 10 — Rate limiting và atomic counter

Use case mà Redis thực sự là công cụ tốt nhất: cần **trạng thái chia sẻ, thay đổi rất nhanh, chấp nhận mất khi restart**.

!!! info "Phiên bản"
    Đối chiếu với Redis 8.10.3. Khác bản cũ: lệnh `INCREX` (8.8) gộp tăng, chặn trần và đặt TTL trong một lệnh.

## 1. Khái niệm: chọn thuật toán theo ngữ nghĩa nghiệp vụ

| Thuật toán | Ngữ nghĩa | Bộ nhớ | Burst | Độ chính xác |
|---|---|---|---|---|
| Fixed window | "N request mỗi phút theo đồng hồ" | O(1), 1 counter | Cho phép 2N ở biên | Kém |
| Sliding window log | "N request trong 60s bất kỳ" | O(N) — lưu mọi timestamp | Không | Chính xác tuyệt đối |
| Sliding window counter | Xấp xỉ log bằng 2 window | O(1), 2 counter | Nhỏ | Tốt, có sai số nhỏ |
| Token bucket | "Tốc độ trung bình R, burst tối đa B" | O(1), 2 field | **Có kiểm soát** | Tốt |
| Leaky bucket | "Đầu ra đều đặn R" | O(1) | Không | Tốt |
| Concurrency limit | "Tối đa N request đồng thời" | O(1) semaphore | — | Khác loại |

**Chọn thế nào:** hỏi nghiệp vụ muốn gì.

- "Khách chỉ được gửi OTP 5 lần/giờ" → fixed/sliding window (ngữ nghĩa theo lượt).
- "Không gọi bureau quá 100 req/s vì hợp đồng" → token bucket (ngữ nghĩa theo tốc độ, cho phép burst nhỏ).
- "Core banking chỉ chịu được 50 kết nối đồng thời" → concurrency limit, không phải rate limit.

Nhầm rate limit với concurrency limit là lỗi thiết kế phổ biến: giới hạn 100 req/s không ngăn được 100 request cùng treo 30 giây.

---

## 2. Cơ chế

### 2.1 Fixed window

```
key = "rl:otp:{msisdn}:{yyyyMMddHH}"
INCR key
if (result == 1) EXPIRE key 3600
if (result > 5) reject
```

Hai lệnh không atomic → nếu crash giữa `INCR` và `EXPIRE`, key sống mãi và người dùng bị chặn vĩnh viễn.

Từ Redis 8.8, một lệnh là đủ:

```
INCREX rl:otp:{msisdn}:{yyyyMMddHH} UBOUND 5 EX 3600 ENX
```

- `UBOUND 5`: chạm trần thì không tăng nữa. Lệnh trả về hai số: giá trị hiện tại và phần **đã cộng thật**. Phần sau bằng 0 nghĩa là bị từ chối.
- `ENX`: chỉ đặt TTL khi key chưa có TTL, nên gọi liên tục không kéo dài cửa sổ.

Với Lettuce 7.8: `redis.increx(key, 1, IncrexArgs.Builder.ex(3600).enx().ubound(5)).getIncrement() == 0` là bị từ chối. Bản Redis cũ hơn thì đặt cả hai lệnh vào Lua.

**Nhược điểm biên:** giới hạn 5/giờ, khách gửi 5 lúc 10:59:59 và 5 lúc 11:00:01 → 10 request trong 2 giây. [Lab 6](18-lab.md) làm được 10 lượt trong 320 ms với giới hạn 5. Với OTP thì đây là lỗ hổng thật.

Bỏ phần giờ khỏi tên key là hết lỗi mép: cửa sổ khi đó bắt đầu từ request đầu tiên của từng người, không theo đồng hồ chung.

### 2.2 Sliding window log (ZSET)

```lua
-- KEYS[1]=key, ARGV[1]=now(ms), ARGV[2]=window(ms), ARGV[3]=limit, ARGV[4]=member
redis.call('ZREMRANGEBYSCORE', KEYS[1], 0, ARGV[1] - ARGV[2])
local count = redis.call('ZCARD', KEYS[1])
if count < tonumber(ARGV[3]) then
  redis.call('ZADD', KEYS[1], ARGV[1], ARGV[4])
  redis.call('PEXPIRE', KEYS[1], ARGV[2])
  return 1
end
return 0
```

Chính xác tuyệt đối. Nhưng bộ nhớ O(limit) mỗi khoá và `ZREMRANGEBYSCORE` là O(log N + M). Với limit 5 thì hoàn hảo; với limit 10.000 req/phút cho 1 triệu user thì không.

### 2.3 Token bucket bằng Lua

```lua
-- KEYS[1] = bucket key (Hash: tokens, ts)
-- ARGV: rate(tokens/sec), capacity, now(ms), requested
local data = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
local tokens = tonumber(data[1])
local ts = tonumber(data[2])
local rate, cap, now, req = tonumber(ARGV[1]), tonumber(ARGV[2]), tonumber(ARGV[3]), tonumber(ARGV[4])

if tokens == nil then tokens = cap; ts = now end
tokens = math.min(cap, tokens + (now - ts) / 1000 * rate)

local allowed = 0
if tokens >= req then tokens = tokens - req; allowed = 1 end

redis.call('HSET', KEYS[1], 'tokens', tokens, 'ts', now)
redis.call('PEXPIRE', KEYS[1], math.ceil(cap / rate * 2000))
return {allowed, tokens}
```

Điểm tinh tế: **không có background job nào "đổ thêm token"**. Token được tính **lazily** từ thời gian trôi qua. Đây là kỹ thuật chung rất đáng học: thay vì mô phỏng trạng thái theo thời gian bằng timer, hãy tính nó khi cần.

**Thời gian lấy từ đâu?** Không dùng `redis.call('TIME')` trong Lua nếu bạn cần script deterministic cho replication cũ (Redis <5 cấm lệnh không xác định). Từ Redis 5 dùng effect-based replication nên `TIME` được phép. Nhưng truyền `now` từ client cũng có bẫy: **clock skew giữa các pod**. An toàn hơn là dùng `redis.call('TIME')` — một đồng hồ duy nhất.

### 2.4 Vì sao thường phải là Lua

Rate limiting là chuỗi **read → compute → write** phải atomic. Ba cách:

| Cách | Atomic | RTT | Ghi chú |
|---|---|---|---|
| Nhiều lệnh từ client | Không | Nhiều | Sai dưới tải cao |
| `MULTI/EXEC` | Có (thực thi liền mạch) | 1 | **Không tính toán được** — không đọc được kết quả giữa chừng |
| `WATCH` + CAS | Có (optimistic) | 2+ và retry | Contention cao → retry bão hoà |
| **Lua** | Có | 1 | Lựa chọn đúng cho token bucket, sliding window |
| `INCREX` (8.8+) | Có | 1 | Đủ cho bộ đếm theo cửa sổ, không cần script |

`MULTI` không dùng được vì bạn cần **quyết định dựa trên giá trị đọc được** — mà trong `MULTI`, kết quả chỉ có sau `EXEC`.

### 2.5 Hot key và phân tán rate limiter

Rate limit toàn cục cho một API = **một key duy nhất** nhận toàn bộ traffic → hot slot, và mọi request phải đi qua Redis (thêm 1 RTT vào critical path).

Giải pháp:

- **Local pre-filter + global**: mỗi pod tự giữ token bucket cục bộ với quota = `global / numPods * 0.9`, chỉ đồng bộ với Redis định kỳ. Chấp nhận sai số để bớt hẳn số lượt gọi Redis.
- **Shard key**: `rl:api:{shardId}` với `shardId = hash(clientIp) % 16`, mỗi shard giới hạn `limit/16`. Không chính xác tuyệt đối nhưng phân tán tải.
- Chấp nhận Redis là điểm nghẽn nếu đo thấy main thread còn dư nhiều — đơn giản vẫn có giá trị.

### 2.6 Counter và độ chính xác

`INCR`/`INCRBY`/`HINCRBY`/`ZINCRBY` đều atomic O(1). Redis là nơi tuyệt vời cho counter tốc độ cao (view count, số lần thử OTP, quota tiêu thụ).

**Nhưng counter trong Redis có thể mất giá trị** khi failover (file 06). Với counter mang tính tiền bạc (ví dụ: hạn mức đã sử dụng), bắt buộc phải:

- Coi Redis là **cache tăng tốc**, DB là nguồn chân lý, và **reconcile định kỳ**; hoặc
- Ghi song song vào DB (chậm hơn nhưng đúng); hoặc
- Chấp nhận sai số và có job đối soát cuối ngày.

Đừng bao giờ để "số dư khả dụng" chỉ tồn tại trong Redis.

---

## 3. Ví dụ thực tế (lending)

**(a) OTP** — `5 lần / 1 giờ / số điện thoại`, cộng thêm `3 lần / 5 phút` chống spam nhanh, cộng thêm giới hạn theo IP để chống enumeration. Ba tầng, dùng sliding window log (limit nhỏ nên ZSET rẻ). Phải log mọi lần từ chối để phát hiện tấn công.

**(b) Bureau API** — hợp đồng cho phép 100 req/s, vượt thì bị phạt tiền. Token bucket với `rate=100, capacity=120` (cho phép burst nhỏ). Đặt ở tầng **gateway ra ngoài**, không ở từng service — nếu mỗi service tự giới hạn thì tổng vẫn vượt.

**(c) Chống brute force đăng nhập** — fixed window theo `username` + exponential backoff: sau mỗi lần sai, `SET lockout:{user} 1 EX (2^n)`. Kết hợp với giới hạn theo IP.

**(d) Bảo vệ core banking** — đây là **concurrency limit**, dùng `RSemaphore` của Redisson hoặc Bulkhead của Resilience4j (tốt hơn: bulkhead cục bộ mỗi pod, đơn giản và không phụ thuộc Redis).

---

## 4. Trade-off

| Quyết định | Được | Mất |
|---|---|---|
| Rate limit tập trung ở Redis | Chính xác toàn cục | +1 RTT, hot key, Redis là SPOF |
| Rate limit cục bộ mỗi pod | Nhanh, không phụ thuộc | Sai số khi số pod thay đổi (autoscale!) |
| Hybrid (local + sync) | Cân bằng tốt | Phức tạp |
| Sliding log | Chính xác | O(limit) memory |
| Token bucket | Ít memory, kiểm soát burst | Cần đồng hồ, khó giải thích cho nghiệp vụ |
| Fail-open khi Redis lỗi | Không chặn khách | Mất bảo vệ đúng lúc cần nhất |
| Fail-close khi Redis lỗi | Vẫn an toàn | Redis chết = API chết |

**Quyết định fail-open/fail-close phải theo từng limiter:** OTP nên **fail-close** (thà từ chối còn hơn bị lạm dụng); rate limit chống quá tải chung nên **fail-open** (Redis chết không được kéo theo toàn hệ thống).

---

## 5. Best practices

- Logic rate limit phải chạy nguyên khối: `INCREX` cho bộ đếm đơn giản, Lua cho phần còn lại. Đăng ký bằng `SCRIPT LOAD` + `EVALSHA`, có fallback `EVAL` khi `NOSCRIPT` (Redis restart xoá script cache).
- Trả về header `X-RateLimit-Remaining` / `Retry-After` — client biết chờ bao lâu sẽ giảm retry storm.
- TTL cho mọi key rate limit, tính từ window. Không TTL = rò rỉ bộ nhớ tuyến tính theo số user.
- Đặt limiter càng gần biên (gateway/ingress) càng tốt; chặn sớm tiết kiệm toàn bộ tài nguyên phía sau.
- Trong Cluster, dùng hash tag để key của cùng một chủ thể nằm cùng slot nếu script cần nhiều key.
- Đo và alert: `rate_limit_rejected_total` theo limiter. Rejection tăng đột biến là tín hiệu tấn công hoặc bug retry.

---

## 6. Bẫy production

1. **`INCR` không kèm `EXPIRE` atomic** → key sống vĩnh viễn, memory leak.
2. **Clock skew giữa pod** khi truyền `now` từ client → token bucket tính sai, có pod luôn bị chặn.
3. **Fixed window biên** → cho phép gấp đôi limit; kẻ tấn công biết cách khai thác.
4. **Rate limit theo pod trong khi HPA autoscale** → limit thực tế nhân theo số pod, vô nghĩa.
5. **Retry của client không có backoff** khi bị rate limit → tự khuếch đại tải.
6. **`EVAL` thay vì `EVALSHA`** → gửi cả script mỗi request, tốn băng thông và parse.
7. **Rate limit dùng chung Redis với cache** → khi cache gây latency spike, rate limiter cũng chậm theo và block request hợp lệ.

---

## 7. Case production

### 7.1 Figma, 2017: bốn thuật toán, chọn cái thứ năm

**Bối cảnh.** Figma bị tấn công spam: kẻ xấu mời hàng loạt người vào tài liệu. Họ cần một rate limiter trên Redis và viết lại quá trình chọn.

**Cơ chế.** Từng phương án bị loại vì một lý do cụ thể:

| Phương án | Vì sao không chọn |
|---|---|
| Token bucket trong Hash | Đọc rồi ghi thành hai bước, bị race nếu không dùng Lua |
| Cửa sổ cố định, `INCR` | Lọt gấp đôi ở mép |
| Lưu từng timestamp trong Sorted Set | 10.000 người × 500 request ước tính khoảng 20 MB |

**Cách xử lý.** Chia cửa sổ thành các ô nhỏ bằng 1/60, mỗi ô là một field đếm trong Hash. Giới hạn theo giờ thì đếm theo phút. Cùng bài toán trên chỉ tốn khoảng 2,4 MB, và sai số ở mép chỉ còn cỡ một ô.

Thêm một chi tiết hay: khi chặn, họ vẫn trả về mã **thành công**, để kẻ tấn công không biết mình đã bị phát hiện.

**Áp vào hệ thống của bạn.** Làm đúng phép nhân của họ trước khi chọn: *số chủ thể × số request tối đa × số byte*. Giới hạn 5 lượt thì lưu timestamp vẫn rẻ; 10.000 lượt thì không.

### 7.2 Stripe: bốn lớp, và luôn có đường tắt

**Bối cảnh.** Stripe mô tả bốn bộ giới hạn chạy trước API của họ, dùng token bucket trên Redis.

| Lớp | Chặn cái gì |
|---|---|
| Số request mỗi giây | Một người dùng gọi quá dày |
| Số request **đồng thời**, ví dụ 20 | Một người dùng giữ quá nhiều request chậm |
| Dành chỗ cho request quan trọng, ví dụ 20% | Request phụ chiếm hết máy; vượt thì trả 503 |
| Theo độ bận của worker | Hệ thống đã quá tải: bỏ dần từ loại ít quan trọng nhất, và mở lại **từ từ** |

Hai lớp đầu bảo vệ khỏi *một người dùng*, hai lớp sau bảo vệ *cả hệ thống*. Đó là phân biệt mà nhiều nơi bỏ qua.

**Áp vào hệ thống của bạn.** Mượn ba thói quen của họ:

- **Redis lỗi thì cho qua** (fail open): bắt mọi exception quanh bộ giới hạn. Riêng OTP thì cân nhắc ngược lại, xem mục 4.
- **Có công tắc tắt** từng bộ giới hạn mà không cần deploy.
- **Chạy thử ở chế độ chỉ ghi log** trước, xem sẽ chặn nhầm ai, rồi mới bật chặn thật.

**Giới hạn.** Các con số 20 và 20% là ví dụ trong bài của họ, không phải khuyến nghị.

---

## 8. Câu hỏi tự kiểm tra

1. Vì sao `MULTI/EXEC` không dùng được để implement token bucket?
2. Giải thích cơ chế "lazy refill" và tại sao nó tốt hơn timer.
3. Rate limit 1000 req/s toàn cục, 20 pod, HPA scale từ 5 đến 50 pod. Thiết kế thế nào để vừa chính xác vừa không biến Redis thành nghẽn cổ chai?
4. Khi Redis không phản hồi, limiter của bạn fail-open hay fail-close? Lập luận cho từng loại limiter trong hệ thống của bạn.
5. Vì sao counter trong Redis không nên dùng làm "số dư khả dụng"?

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Figma, [An alternative approach to rate limiting](https://www.figma.com/blog/an-alternative-approach-to-rate-limiting/) (2017)
- Stripe, [Scaling your API with rate limiters](https://stripe.com/blog/rate-limiters)
- Redis, lệnh [INCREX](https://redis.io/docs/latest/commands/increx/)
