# 09 — Distributed lock: cái bẫy phổ biến nhất

Đây là use case bị làm sai nhiều nhất. Không phải vì khó code, mà vì **hầu hết người dùng không biết mình đang đảm bảo cái gì**.

!!! info "Phiên bản"
    Đối chiếu với Redis 8.10.3, Lettuce 7.8, Spring Data Redis 4.2. Khác bản cũ: nhả lock an toàn không cần Lua nữa, nhờ `DELEX ... IFEQ` (Redis 8.4).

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

Release **phải** là compare-and-delete nguyên khối. Từ Redis 8.4 có sẵn một lệnh:

```
DELEX lock:job:daily IFEQ <token>      → 1 nếu đã xoá, 0 nếu lock không còn là của bạn
```

Trong Java: `redis.delex(key, CompareCondition.valueEq(token))` với Lettuce, hoặc `redisTemplate.opsForValue().compareAndDelete(key, token)` với Spring Data Redis. (Valkey 9 có lệnh tương đương là `DELIFEQ`.)

Bản cũ hơn thì dùng Lua:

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

**(b) Clock drift.** Redlock dựa vào đồng hồ để tính TTL còn lại, và chính tài liệu Redis ghi rằng TTL của key dùng đồng hồ có thể nhảy. NTP nhảy, VM migrate, leap second → giả định về thời gian bị phá vỡ.

**(c) Async replication.** Đã nêu ở file 06.

### 2.3 Fencing token — giải pháp thực sự

Ý tưởng: lock cấp kèm một **số tăng đơn điệu**; **tài nguyên được bảo vệ** từ chối mọi thao tác có token nhỏ hơn token lớn nhất đã thấy.

```java
long fence = redis.incr("fence:disb:" + loanId);   // monotonic
// ... làm việc ...
// downstream:
UPDATE loan_disbursement
   SET status = 'DONE', fence_token = :fence
 WHERE loan_id = :id AND (fence_token IS NULL OR fence_token <= :fence);
// affected rows = 0 → bạn đã bị "vượt mặt", abort
```

Dùng `<=` chứ không phải `<`, để cùng một người giữ lock ghi được nhiều lần hoặc retry được.

Với fencing, kể cả khi hai client cùng nghĩ mình giữ lock, chỉ client có token lớn hơn được ghi. **Tính đúng đắn được đảm bảo bởi storage layer, không phải bởi lock.**

Hạn chế: `INCR` trong Redis cũng có thể mất giá trị khi failover (counter tụt lại) → token không còn đơn điệu. Nếu cần tuyệt đối, dùng sequence của PostgreSQL hoặc Zookeeper `zxid`.

**Đây là insight quan trọng nhất của cả file:** nếu bạn đã có cơ chế ở storage layer đảm bảo đúng đắn (unique constraint, optimistic version, conditional update), thì **lock chỉ còn để giảm contention** — và lúc đó Redis lock hoàn toàn phù hợp.

### 2.4 Redlock và cuộc tranh luận

Redlock: acquire lock trên N master Redis độc lập (thường 5), thành công nếu đạt N/2+1 trong thời gian ngắn hơn TTL.

**Kleppmann phê bình (02/2016):** Redlock không an toàn cho correctness vì nó là "thuật toán đồng thuận" dựa vào **timing assumptions** thay vì dựa vào một mô hình hệ thống bất đồng bộ đúng đắn. Process pause và clock jump phá nó. Và nếu bạn đã cần fencing token thì Redlock không thêm giá trị gì.

**Antirez (tác giả Redis) phản biện:** mọi lock tự nhả theo thời gian đều có vấn đề pause; client kiểm tra lại đồng hồ sau khi lấy đủ đa số nên khoảng dừng *trong lúc xin lock* không gây hại; và nếu tài nguyên kiểm tra được token thì token ngẫu nhiên cũng dùng được. Ông đồng ý rằng nên dùng đồng hồ đơn điệu.

**Quan điểm thực dụng, có chính kiến:**

- Cần **correctness** → dùng cơ chế của DB (unique constraint, `SELECT FOR UPDATE`, optimistic locking) hoặc etcd/Zookeeper với fencing. Không dùng Redlock.
- Cần **efficiency** → một Redis instance + `SET NX PX` là đủ. Redlock với 5 instance chỉ làm phức tạp vận hành mà không đổi được bản chất.
- Redlock nằm ở vùng xám: phức tạp hơn lock đơn nhưng vẫn không đủ cho correctness. Tài liệu Redis hiện nay cũng khuyên thêm fencing token khi cần đúng tuyệt đối.

### 2.5 Redisson và watchdog

Redisson `RLock` bổ sung:

- **Watchdog**: nếu lock không truyền `leaseTime`, một scheduler gia hạn TTL mỗi `lockWatchdogTimeout/3` (mặc định 30s → gia hạn mỗi 10s) chừng nào JVM còn sống.
- **Reentrant**: dùng Hash lưu `{threadId: count}`, hỗ trợ lock lồng nhau.
- **Pub/Sub notify**: khi lock được release, các waiter được đánh thức thay vì spin polling → giảm tải Redis đáng kể.
- **Fair lock**, `RReadWriteLock`, `RSemaphore`, `RCountDownLatch`.

Watchdog giải quyết vấn đề "job chạy lâu hơn TTL" nhưng **không** giải quyết process pause: nếu JVM đứng hình, watchdog cũng đứng hình, lock hết hạn, và khi tỉnh lại thì bạn không còn giữ lock nhưng code vẫn chạy tiếp. Redisson **không** kiểm tra lại quyền sở hữu giữa chừng.

**Cấu hình quan trọng:** nếu bạn dùng watchdog (không set leaseTime) mà **luồng nghiệp vụ** bị kẹt (ví dụ gọi HTTP không timeout) trong khi JVM vẫn sống, watchdog cứ gia hạn và lock không bao giờ nhả. Với job có thời hạn xác định, hãy đặt `leaseTime` tường minh — thà lock hết hạn còn hơn deadlock.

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

| Giải pháp | Loại trừ tuyệt đối? | Vận hành | Ghi chú |
|---|---|---|---|
| Redis `SET NX PX` | Không | Rất thấp | Đủ cho efficiency |
| Redisson RLock | Không | Thấp | Tiện: reentrant, watchdog |
| Redlock 5 node | Không | Cao | Ít lý do để chọn |
| Lock bất kỳ + fencing token | **Có, nếu storage kiểm tra token** | Thấp | Phần đảm bảo nằm ở storage |
| PostgreSQL advisory lock | Có, với việc làm trong cùng session/transaction | Rất thấp | Xem [bài lock của bộ Database](../database-internals/README.md) |
| `SELECT FOR UPDATE` | Có, với dữ liệu trong cùng database | Rất thấp | Đơn giản nhất nếu đã có DB |
| ZooKeeper/etcd | **Không, nếu thiếu fencing** | Cao | Bầu chọn chắc chắn, có sẵn số tăng dần để làm fencing |

Dòng cuối hay bị hiểu nhầm: etcd nhất quán mạnh, nhưng lock của nó vẫn hết hạn khi client đứng hình.

**Lời khuyên có chính kiến:** nếu dữ liệu bạn bảo vệ **nằm trong PostgreSQL**, hãy dùng khoá của PostgreSQL. Thêm Redis vào chỉ để lock là thêm một hệ thống có thể hỏng vào đường đi của tính đúng đắn, để đổi lấy một chút latency.

---

## 5. Best practices

- Luôn `SET NX PX` + token + nhả lock có kiểm tra token (`DELEX ... IFEQ` hoặc Lua). Không có ngoại lệ.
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
4. **Watchdog + luồng nghiệp vụ bị kẹt** → JVM vẫn sống nên lock được gia hạn mãi.
5. **Lock trong `@Transactional`**: nhả lock **trước** khi commit → luồng khác vào và đọc dữ liệu chưa commit. Thứ tự đúng: acquire → transaction → commit → release.
6. **Lock trên Redis Cluster mà không hash tag** → lock key và data key khác slot; không vấn đề về tính đúng đắn của lock, nhưng Lua đa key sẽ fail.
7. **Không có metric** → không biết lock đang bị tranh chấp cho đến khi khách hàng phàn nàn.

---

## 7. Case production

### 7.1 Kleppmann và antirez, 2016: một cuộc tranh luận thay cho một sự cố

Chúng tôi không tìm được postmortem công khai nào đủ chi tiết về mất tiền do Redis lock. Thứ gần nhất với bằng chứng là cuộc tranh luận này và một phép thử của Jepsen.

**Bối cảnh.** Kleppmann viết bài phê bình Redlock ngày 08/02/2016; antirez trả lời ngay sau đó. Cả hai bài đều nên đọc trọn.

**Cơ chế đang tranh cãi.** Kleppmann dựng chuỗi sau, và nó không cần Redis hỏng:

1. Client 1 lấy lock, rồi đứng hình (GC, hết CPU, hoặc gói tin kẹt trên mạng).
2. Lock hết hạn. Client 2 lấy lock, ghi dữ liệu.
3. Client 1 tỉnh lại, ghi đè.

"Kiểm tra lại lock ngay trước khi ghi" không cứu được: khoảng dừng có thể xảy ra **giữa** kiểm tra và ghi. Ông dẫn một sự cố có thật ở GitHub, nơi gói tin bị giữ trong mạng khoảng 90 giây.

**Hai bên đồng ý ở đâu.** Khoảng dừng *sau khi* đã có lock là vấn đề của mọi lock tự hết hạn, không riêng Redlock. Muốn an toàn thì tài nguyên cuối phải tự kiểm tra.

**Bằng chứng thực nghiệm.** Jepsen thử lock của etcd, một hệ nhất quán mạnh, và vẫn làm mất cập nhật được. Chi tiết ở [bài lock của bộ Distributed Systems](../distributed-systems/05-distributed-lock.md#7-case-production).

**Áp vào hệ thống của bạn.** Với mỗi lock đang có trong code, viết ra một câu: *"nếu hai tiến trình cùng vào, hậu quả là ..."*.

- Hậu quả là tốn công làm hai lần: giữ nguyên, thêm metric.
- Hậu quả là sai dữ liệu hoặc mất tiền: tìm câu `UPDATE ... WHERE` hoặc `UNIQUE` chặn ở tầng dưới. Không có thì đó là việc cần làm tuần này, và đổi sang Redlock không giải quyết được.

**Tự tái hiện:** [lab 2](18-lab.md) cho hai tiến trình cùng giữ một lock sau failover.

---

## 8. Câu hỏi tự kiểm tra

1. Vì sao release lock phải nguyên khối (`DELEX ... IFEQ` hoặc Lua)? Mô tả kịch bản hỏng nếu dùng `GET` rồi `DEL`.
2. Giải thích vì sao không TTL nào an toàn tuyệt đối trước process pause.
3. Fencing token hoạt động thế nào và **ai** là người thực thi nó?
4. Redisson watchdog giải quyết vấn đề gì và **không** giải quyết vấn đề gì?
5. Bạn cần đảm bảo một khoản vay không bị giải ngân hai lần. Thiết kế đầy đủ, chỉ rõ lớp nào đảm bảo tính đúng đắn.
6. Khi nào Redlock là lựa chọn hợp lý? (Câu trả lời trung thực: hiếm khi — giải thích tại sao.)

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Martin Kleppmann, [How to do distributed locking](https://martin.kleppmann.com/2016/02/08/how-to-do-distributed-locking.html) (08/02/2016)
- antirez, [Is Redlock safe?](http://antirez.com/news/101)
- Redis, [Distributed locks with Redis](https://redis.io/docs/latest/develop/clients/patterns/distributed-locks/)
- Redis, lệnh [DELEX](https://redis.io/docs/latest/commands/delex/); Valkey, lệnh [DELIFEQ](https://valkey.io/commands/delifeq/)
- Redisson, [Locks and synchronizers](https://github.com/redisson/redisson/blob/master/docs/data-and-services/locks-and-synchronizers.md): watchdog mặc định 30 giây
