# 09 — Distributed lock: cái bẫy phổ biến nhất

Đây là use case bị làm sai nhiều nhất. Không phải vì khó code, mà vì **hầu hết người dùng không biết mình đang đảm bảo cái gì**.

## 1. Khái niệm: phân biệt hai mục đích

Trước khi viết dòng code nào, phải trả lời: bạn cần lock để làm gì?

| Mục đích | Yêu cầu | Hậu quả khi lock sai |
|---|---|---|
| **Efficiency** — tránh làm việc trùng lặp (ví dụ: chỉ một pod chạy job gửi SMS nhắc nợ) | Đúng "hầu hết thời gian" là đủ | Gửi 2 SMS. Khó chịu, không chết người. |
| **Correctness** — đảm bảo mutual exclusion tuyệt đối (ví dụ: chỉ một luồng được giải ngân) | Không bao giờ được sai | Giải ngân hai lần. Mất tiền thật. |

**Redis lock chỉ phù hợp cho mục đích efficiency.** Với correctness, Redis lock **một mình** là không đủ — cần fencing token hoặc kiểm tra ở tầng dữ liệu.

Lý do đã nêu ở file 06: async replication → failover → hai client cùng giữ lock. Cộng thêm hai vấn đề nữa được trình bày dưới đây.

---

## 2. Cơ chế

### 2.1 Lock cơ bản đúng cách

```java
// Acquire: atomic, có TTL, có owner token
String token = UUID.randomUUID().toString();
boolean ok = "OK".equals(
    redis.set(lockKey, token, SetArgs.Builder.nx().px(30_000))
);
```

Ba yếu tố bắt buộc:

- `NX` — atomic check-and-set. Không bao giờ dùng `SETNX` + `EXPIRE` riêng (không atomic, crash giữa chừng = lock vĩnh viễn).
- `PX` — TTL. Không có TTL, pod chết = deadlock toàn hệ thống.
- **Token duy nhất** — để không xoá nhầm lock của người khác.

Release **phải** dùng Lua (compare-and-delete atomic):
```lua
if redis.call('GET', KEYS[1]) == ARGV[1] then
  return redis.call('DEL', KEYS[1])
else
  return 0
end
```

Vì sao không `if(get==token) del()` ở Java: giữa `get` và `del` có thể xảy ra TTL expire + client khác acquire → bạn xoá lock của người khác.

### 2.2 Ba vấn đề không giải quyết được bằng code

**(a) Process pause.** Client A acquire lock TTL 30s. JVM Full GC 40s (hoặc pod bị CPU throttle trong K8s, hoặc VM bị suspend). Lock hết hạn, B acquire. A tỉnh dậy, **tin rằng mình vẫn giữ lock**, và ghi dữ liệu.

Không có TTL nào an toàn tuyệt đối vì bạn không thể chặn trên thời gian pause. Đây là lập luận trung tâm trong bài phê bình Redlock của **Martin Kleppmann**.

**(b) Clock drift.** Redlock dựa vào đồng hồ để tính TTL còn lại. NTP nhảy, VM migrate, leap second → giả định về thời gian bị phá vỡ.

**(c) Async replication.** Đã nêu ở file 06.

### 2.3 Fencing token — giải pháp thực sự

Ý tưởng: lock cấp kèm một **số tăng đơn điệu**; **tài nguyên được bảo vệ** từ chối mọi thao tác có token nhỏ hơn token lớn nhất đã thấy.

```java
long fence = redis.incr("fence:disb:" + loanId);   // monotonic
// ... làm việc ...
// downstream:
UPDATE loan_disbursement
   SET status = 'DONE', fence_token = :fence
 WHERE loan_id = :id AND (fence_token IS NULL OR fence_token < :fence);
// affected rows = 0 → bạn đã bị "vượt mặt", abort
```

Với fencing, kể cả khi hai client cùng nghĩ mình giữ lock, chỉ client có token lớn hơn được ghi. **Tính đúng đắn được đảm bảo bởi storage layer, không phải bởi lock.**

Hạn chế: `INCR` trong Redis cũng có thể mất giá trị khi failover (counter tụt lại) → token không còn đơn điệu. Nếu cần tuyệt đối, dùng sequence của PostgreSQL hoặc Zookeeper `zxid`.

**Đây là insight quan trọng nhất của cả file:** nếu bạn đã có cơ chế ở storage layer đảm bảo đúng đắn (unique constraint, optimistic version, conditional update), thì **lock chỉ còn để giảm contention** — và lúc đó Redis lock hoàn toàn phù hợp.

### 2.4 Redlock và cuộc tranh luận

Redlock: acquire lock trên N master Redis độc lập (thường 5), thành công nếu đạt N/2+1 trong thời gian ngắn hơn TTL.

**Kleppmann phê bình:** Redlock không an toàn cho correctness vì nó là "thuật toán đồng thuận" dựa vào **timing assumptions** thay vì dựa vào một mô hình hệ thống bất đồng bộ đúng đắn. Process pause và clock jump phá nó. Và nếu bạn đã cần fencing token thì Redlock không thêm giá trị gì.

**Antirez (tác giả Redis) phản biện:** Redlock không tệ hơn các hệ thống lease-based khác; mọi lock có timeout đều có vấn đề pause; và với mục đích efficiency thì nó tốt và rẻ.

**Quan điểm thực dụng, có chính kiến:**

- Cần **correctness** → dùng cơ chế của DB (unique constraint, `SELECT FOR UPDATE`, optimistic locking) hoặc etcd/Zookeeper với fencing. Không dùng Redlock.
- Cần **efficiency** → một Redis instance + `SET NX PX` là đủ. Redlock với 5 instance chỉ làm phức tạp vận hành mà không đổi được bản chất.
- Redlock nằm ở vùng xám: phức tạp hơn lock đơn nhưng vẫn không đủ cho correctness. Đó là lý do nó ít được dùng trong thực tế.

### 2.5 Redisson và watchdog

Redisson `RLock` bổ sung:

- **Watchdog**: nếu lock không truyền `leaseTime`, một scheduler gia hạn TTL mỗi `lockWatchdogTimeout/3` (mặc định 30s → gia hạn mỗi 10s) chừng nào JVM còn sống.
- **Reentrant**: dùng Hash lưu `{threadId: count}`, hỗ trợ lock lồng nhau.
- **Pub/Sub notify**: khi lock được release, các waiter được đánh thức thay vì spin polling → giảm tải Redis đáng kể.
- **Fair lock**, `RReadWriteLock`, `RSemaphore`, `RCountDownLatch`.

Watchdog giải quyết vấn đề "job chạy lâu hơn TTL" nhưng **không** giải quyết process pause: nếu JVM đứng hình, watchdog cũng đứng hình, lock hết hạn, và khi tỉnh lại thì bạn không còn giữ lock nhưng code vẫn chạy tiếp. Redisson **không** kiểm tra lại quyền sở hữu giữa chừng.

**Cấu hình quan trọng:** nếu bạn dùng watchdog (không set leaseTime), một pod bị treo mà chưa chết sẽ giữ lock mãi. Với job có thời hạn xác định, hãy đặt `leaseTime` tường minh — thà lock hết hạn còn hơn deadlock.

---

## 3. Ví dụ thực tế (lending)

**Yêu cầu:** chống double disbursement cho một khoản vay.

Thiết kế **sai** (rất phổ biến):
```java
if (lock.tryLock("disb:" + loanId, 30, TimeUnit.SECONDS)) {
    if (loan.getStatus() != DISBURSED) { callCoreBanking(); markDisbursed(); }
}
```
Chỉ dựa vào Redis lock cho một thao tác **không idempotent và mất tiền**.

Thiết kế **đúng, phòng thủ nhiều lớp**:

1. **Idempotency key** ở API gateway/service: `request_id` unique, lưu trong bảng Postgres với `UNIQUE` constraint.
2. **Redis lock** để tránh 100 request đồng thời cùng đập vào DB → giảm contention (efficiency).
3. **Conditional update trong DB** là chốt chặn cuối:
    `UPDATE loan SET status='DISBURSING' WHERE id=? AND status='APPROVED'` → 0 row = ai đó đã làm.
4. **Idempotency key gửi xuống core banking** để hệ thống hạ nguồn cũng chống trùng.
5. **Outbox pattern** để đảm bảo lệnh gửi core banking và cập nhật DB nhất quán.

Lớp 3 và 4 là thứ thực sự bảo vệ bạn. Lớp 2 chỉ để hệ thống không sập vì contention.

**Use case Redis lock hoàn toàn phù hợp:** "chỉ một pod chạy job tính lãi lúc 0h". Nếu chạy 2 lần thì job phải idempotent (và nó nên idempotent bất kể có lock hay không).

---

## 4. So sánh giải pháp

| Giải pháp | Correctness | Latency | Ops | Ghi chú |
|---|---|---|---|---|
| Redis `SET NX PX` | Không đảm bảo | ~0.5ms | Rất thấp | Đủ cho efficiency |
| Redisson RLock | Không đảm bảo | ~1ms | Thấp | Tiện, reentrant, watchdog |
| Redlock 5 node | Vẫn không đảm bảo | ~3ms | Cao | Ít lý do để chọn |
| Redis + fencing token | **Đảm bảo** (nếu storage kiểm tra) | ~1ms | Thấp | Đúng cách làm |
| PostgreSQL advisory lock | Đảm bảo (trong 1 DB) | ~1–3ms | Rất thấp | Bị giới hạn bởi DB session |
| `SELECT FOR UPDATE` | Đảm bảo | ~2–5ms | Rất thấp | Đơn giản nhất nếu đã có DB |
| Zookeeper/etcd | Đảm bảo (linearizable + fencing) | ~5–20ms | Cao | Chuẩn mực nhưng nặng |

**Lời khuyên có chính kiến:** nếu dữ liệu bạn bảo vệ **nằm trong PostgreSQL**, hãy dùng khoá của PostgreSQL. Thêm Redis vào chỉ để lock là thêm một hệ thống có thể hỏng vào đường đi của tính đúng đắn, đổi lấy vài mili-giây.

---

## 5. Best practices

- Luôn `SET NX PX` + token + Lua release. Không có ngoại lệ.
- TTL = **2–3 lần thời gian thực thi p99** của critical section, không phải "cho chắc thì để 5 phút".
- Critical section càng ngắn càng tốt. Không gọi HTTP bên ngoài trong lock nếu tránh được; nếu buộc phải, timeout của HTTP client phải nhỏ hơn TTL lock.
- Sau khi lấy lock, **vẫn kiểm tra điều kiện nghiệp vụ** (double-check). Lock không thay thế việc kiểm tra trạng thái.
- Log `lockKey`, `token`, thời điểm acquire/release để truy vết. Khi có sự cố tiền bạc, đây là bằng chứng.
- Đo tỉ lệ `tryLock` thất bại. Tỉ lệ cao = thiết kế sai granularity (lock quá thô).
- Granularity: lock theo `loanId`, không lock theo `"disbursement"` toàn cục.

---

## 6. Bẫy production

1. **`SETNX` + `EXPIRE` hai lệnh** → crash giữa chừng = deadlock vĩnh viễn.
2. **Release bằng `DEL` không kiểm tra token** → xoá lock của người khác, mất mutual exclusion hoàn toàn.
3. **TTL ngắn hơn thời gian xử lý** → hai luồng chạy song song mà không ai biết. Triệu chứng: dữ liệu sai ngẫu nhiên, không tái hiện được.
4. **Watchdog + pod bị treo (không chết)** → lock không bao giờ nhả.
5. **Lock trong `@Transactional`**: nhả lock **trước** khi commit → luồng khác vào và đọc dữ liệu chưa commit. Thứ tự đúng: acquire → transaction → commit → release.
6. **Lock trên Redis Cluster mà không hash tag** → lock key và data key khác slot; không vấn đề về tính đúng đắn của lock, nhưng Lua đa key sẽ fail.
7. **Không có metric** → không biết lock đang bị tranh chấp cho đến khi khách hàng phàn nàn.

---

## 7. Câu hỏi tự kiểm tra

1. Vì sao release lock phải dùng Lua? Mô tả kịch bản hỏng nếu dùng `GET` rồi `DEL`.
2. Giải thích vì sao không TTL nào an toàn tuyệt đối trước process pause.
3. Fencing token hoạt động thế nào và **ai** là người thực thi nó?
4. Redisson watchdog giải quyết vấn đề gì và **không** giải quyết vấn đề gì?
5. Bạn cần đảm bảo một khoản vay không bị giải ngân hai lần. Thiết kế đầy đủ, chỉ rõ lớp nào đảm bảo tính đúng đắn.
6. Khi nào Redlock là lựa chọn hợp lý? (Câu trả lời trung thực: hiếm khi — giải thích tại sao.)
