# 05 — Distributed Lock

## 1. Khái niệm

### 1.1. Hai mục đích hoàn toàn khác nhau

Trước khi chọn công nghệ, phải trả lời: **bạn khóa vì hiệu quả hay vì tính đúng đắn?**

| Mục đích | Ý nghĩa | Hậu quả khi lock hỏng | Yêu cầu |
|---|---|---|---|
| **Efficiency** | Tránh làm việc thừa (hai node cùng gửi một email, cùng gọi API tốn phí) | Lãng phí, không sai dữ liệu | Lock "gần đúng" là đủ. Redis ổn |
| **Correctness** | Bảo vệ một bất biến (không được ghi đè, không được vượt hạn mức) | **Dữ liệu sai** | Lock phải đúng tuyệt đối → cần fencing hoặc không dùng lock |

Đây là phân biệt của Martin Kleppmann và nó là điểm quan trọng nhất của toàn bài. **Phần lớn distributed lock trong production được dùng cho efficiency nhưng lại được mô tả (và tin tưởng) như correctness.**

### 1.2. Vì sao distributed lock khó hơn `synchronized`

`synchronized` trong JVM có ba thứ mà distributed lock không có:

1. **Không có mạng** — không mất message, không timeout.
2. **Chủ sở hữu lock chết = process chết** — JVM giải phóng monitor tự động, và code đang giữ lock cũng chết theo.
3. **Không có "thời hạn"** — không cần TTL, nên không có chuyện lock hết hạn khi công việc chưa xong.

Trong hệ phân tán, cả ba đều mất. Đặc biệt điểm 2: **process giữ lock có thể vẫn sống và vẫn tiếp tục làm việc sau khi lock của nó đã hết hạn.**

---

## 2. Cơ chế

### 2.1. Redis đơn node

```
SET lock:facility:9931 <random-uuid> NX PX 30000
```

- `NX`: chỉ set nếu chưa tồn tại → atomic acquire
- `PX 30000`: TTL 30 s → tự giải phóng nếu owner chết
- Giá trị `<random-uuid>`: định danh owner, **bắt buộc**

Release phải atomic (Lua), nếu không sẽ xóa nhầm lock của người khác:

```lua
if redis.call("GET", KEYS[1]) == ARGV[1] then
    return redis.call("DEL", KEYS[1])
else
    return 0
end
```

**Vì sao cần UUID:** node A acquire, bị GC pause 35 s, lock hết hạn ở giây 30, node B acquire. Node A tỉnh dậy, gọi `DEL lock:...` → **xóa lock của B**. Với UUID check, A không xóa được.

Nhưng chú ý: UUID check chỉ chống *xóa nhầm*. Nó **không** chống được việc A và B cùng làm việc trong khoảng giây 30–35. Đó là vấn đề khác và nghiêm trọng hơn.

### 2.2. Vấn đề gốc: lock TTL và GC pause

```
Node A:  ──acquire(TTL=30s)──▶ [làm việc] ══GC PAUSE 40s══▶ [ghi DB]  ✗
                                          │
Lock:    ├──────── 30s ────────┤ hết hạn  │
                                          │
Node B:                        ├─acquire──┼──[làm việc]──▶ [ghi DB]
                                          ▼
                              HAI NODE CÙNG GHI
```

Đây không phải trường hợp hiếm. Nguyên nhân thực tế: Full GC với heap lớn, VM bị pause bởi hypervisor, IO treo, container bị throttle CPU (cgroup `cpu.cfs_quota` — rất phổ biến trong Kubernetes khi đặt `limits.cpu` thấp).

**Kết luận quan trọng: không có TTL nào đủ dài để an toàn tuyệt đối.** Tăng TTL chỉ giảm xác suất và tăng thời gian kẹt khi node thật sự chết.

**Watchdog / auto-renewal** (Redisson làm mặc định: gia hạn lock mỗi `TTL/3`) giảm vấn đề TTL quá ngắn nhưng **không giải quyết được GC pause** — vì thread watchdog cũng bị pause cùng lúc.

### 2.3. Fencing token — cách chữa đúng

```
Node A acquire → token = 33
Node A pause...
Lock hết hạn
Node B acquire → token = 34
Node B ghi với token 34 → storage ghi nhận fence = 34
Node A tỉnh dậy, ghi với token 33 → storage TỪ CHỐI (33 < 34)
```

Yêu cầu: (a) dịch vụ lock sinh token **đơn điệu tăng** (ZooKeeper `zxid`/`czxid`, etcd revision, hoặc một sequence trong DB), và (b) **storage đích phải kiểm tra token**.

Vế (b) là lý do fencing hiếm được dùng: S3, phần lớn API bên thứ ba, và nhiều DB không có cơ chế nhận token. Nhưng **trong ứng dụng của bạn thì làm được**:

```sql
-- bảng tài nguyên có cột fence
UPDATE credit_facility
   SET used_amount = used_amount + :amt,
       fence_token = :token
 WHERE id = :id
   AND fence_token < :token;          -- node cũ với token nhỏ hơn bị chặn
```

Nếu bạn đã làm được điều này, hãy hỏi câu tiếp theo: *tại sao vẫn cần distributed lock?* Câu trả lời thường là: không cần.

### 2.4. Redlock — điểm tranh cãi của ngành

Redlock (Antirez): acquire lock trên N Redis master độc lập, thành công nếu chiếm được đa số **và** thời gian chiếm nhỏ hơn TTL.

**Phê phán của Kleppmann:**

- Vẫn phụ thuộc vào giả định về **thời gian bounded** (clock không nhảy, GC pause không quá dài). Nếu clock của một node nhảy, tính đúng đắn vỡ.
- Vẫn không có fencing token đơn điệu.
- Do đó: an toàn cho efficiency, **không** an toàn cho correctness.

**Phản biện của Antirez:** thuật toán dựa trên *khoảng thời gian trôi qua* (đo cục bộ) chứ không phải thời gian tuyệt đối; các giả định của nó không mạnh hơn giả định mà bất kỳ hệ thống lease-based nào (kể cả ZooKeeper) đưa ra.

**Quan điểm của tôi:** cuộc tranh luận này thường bị đặt sai chỗ. Điểm thực tiễn là — nếu bạn *cần* correctness, thì bạn cần fencing, và nếu bạn có fencing thì bạn thường không cần distributed lock nữa. Redlock thêm đáng kể độ phức tạp vận hành (N cụm Redis độc lập, không phải Redis Cluster) để đổi lấy một mức an toàn vẫn không đủ cho tiền. Trong hệ tài chính, tôi không dùng Redlock; tôi dùng ràng buộc ở tầng DB.

### 2.5. ZooKeeper / etcd

**ZooKeeper**: tạo ephemeral sequential znode dưới `/locks/resource`. Node có sequence nhỏ nhất giữ lock. Các node khác `watch` node liền trước (tránh herd effect).

Ưu điểm thật sự: **ephemeral node được xóa khi session chết**, và session sống nhờ heartbeat. Không có TTL cứng → không có chuyện "lock hết hạn khi công việc chưa xong" nếu client còn kết nối. Và `czxid` cho fencing token miễn phí.

Nhưng vẫn không giải quyết GC pause: nếu client pause > `sessionTimeout`, ZK xóa ephemeral node, client khác chiếm lock, client cũ tỉnh dậy vẫn tưởng mình giữ lock. **Client bắt buộc phải kiểm tra trạng thái session trước mỗi thao tác quan trọng** — điều mà hầu như không ai làm.

**etcd**: lease + key với lease đó; `keepalive` gia hạn. `revision` của etcd là số đơn điệu toàn cục → fencing token tự nhiên. Kubernetes dùng chính cơ chế này cho `Lease` object và leader election của controller.

### 2.6. DB-based lock

**PostgreSQL advisory lock:**

```sql
SELECT pg_advisory_xact_lock(hashtext('facility:9931'));
-- tự động giải phóng khi transaction kết thúc
```

Ưu: giải phóng tự động khi transaction commit/rollback hoặc **khi connection chết** — không có TTL, không có vấn đề GC pause vì lock gắn với session TCP. Nhược: chỉ trong một cụm PostgreSQL; tất cả lock đi qua một node; `hashtext` có thể va chạm (dùng 2 tham số `int` để giảm rủi ro).

**Row lock:**

```sql
SELECT * FROM credit_facility WHERE id = :id FOR UPDATE;
```

Đây là "distributed lock" tự nhiên nhất trong hầu hết ứng dụng doanh nghiệp: dữ liệu và lock ở cùng một nơi, không có khoảng lệch giữa "tôi giữ lock" và "tôi ghi được".

**Chú ý `FOR UPDATE NOWAIT` / `SKIP LOCKED`:** `SKIP LOCKED` cực kỳ hữu ích cho hàng đợi trong DB (nhiều worker lấy job khác nhau mà không chờ nhau).

### 2.7. Thứ tự lock và transaction — bẫy kinh điển trong Spring

```java
// SAI
@Transactional
public void process(Long id) {
    RLock lock = redisson.getLock("res:" + id);
    lock.lock();
    try { doWork(id); }
    finally { lock.unlock(); }   // unlock TRƯỚC KHI transaction commit
}
```

`unlock()` chạy trong `finally`, còn commit xảy ra **sau khi method kết thúc** (AOP proxy). Cửa sổ giữa unlock và commit: thread khác chiếm lock, đọc dữ liệu **chưa có thay đổi của bạn**, và ghi đè. Toàn bộ lock trở nên vô nghĩa.

**Đúng:** lock ở ngoài, transaction ở trong.

```java
public void process(Long id) {
    RLock lock = redisson.getLock("res:" + id);
    if (!lock.tryLock(2, 30, TimeUnit.SECONDS)) throw new LockAcquisitionException(id);
    try {
        txService.doWorkInTransaction(id);   // bean khác → proxy hoạt động, commit xong ở đây
    } finally {
        lock.unlock();
    }
}
```

Lỗi này rất phổ biến vì code trông hợp lý và test đơn luồng luôn pass.

### 2.8. Khi nào KHÔNG cần distributed lock

Đây là phần có giá trị nhất của bài. Bốn cách thay thế, tất cả đều tốt hơn:

| Thay thế | Cơ chế | Khi nào dùng |
|---|---|---|
| **Single-writer bằng partition** | Key theo `accountId` vào Kafka partition; mỗi partition chỉ một consumer → **tuần tự hóa tự nhiên**, không lock | Xử lý sự kiện theo entity. Đây là thiết kế đẹp nhất |
| **Optimistic locking** | Cột `version`, `UPDATE ... WHERE version = :v`, retry khi 0 row | Contention thấp, xung đột hiếm |
| **DB constraint** | `UNIQUE`, `CHECK`, `EXCLUDE` | Khi bất biến diễn đạt được bằng constraint |
| **Atomic update có điều kiện** | `UPDATE ... SET x = x + :d WHERE x + :d <= limit` | Đếm, hạn mức, tồn kho |

Ví dụ hạn mức tín dụng, viết lại không cần lock:

```sql
UPDATE credit_facility
   SET used_amount = used_amount + :amount
 WHERE id = :id
   AND used_amount + :amount <= limit_amount;
-- rowsAffected = 0 → vượt hạn mức, từ chối
```

Một câu lệnh. Atomic. Không lock ứng dụng, không TTL, không GC pause, không phụ thuộc Redis. **Đây là câu trả lời đúng cho 80% trường hợp người ta định dùng distributed lock.**

---

## 3. Ví dụ trong domain

### 3.1. Batch tính lãi cuối ngày, deployment 5 replica

Vấn đề: `@Scheduled` chạy trên cả 5 pod → tính lãi 5 lần.

| Giải pháp | Đánh giá |
|---|---|
| ShedLock (`@SchedulerLock` + DB) | Đơn giản nhất, đủ tốt. Lock trong DB, không cần hạ tầng mới |
| Leader election (bài 06) | Tốt khi cần nhiều job và cần "một node điều phối" |
| Kubernetes `CronJob` chạy pod riêng | **Tốt nhất về mặt kiến trúc** — tách batch khỏi service online, scale và fail độc lập |
| Redis lock | Thừa; ShedLock rẻ hơn và bền hơn |

Lưu ý ShedLock: nó là **efficiency lock**, không phải correctness lock. Nếu job của bạn *bắt buộc* không được chạy hai lần, job đó phải idempotent (ví dụ: bút toán lãi có `UNIQUE(loan_id, accrual_date)`).

### 3.2. Chống double-submit đơn vay từ UI

Đừng dùng distributed lock. Dùng idempotency key (bài 04) hoặc `UNIQUE(customer_id, product_id, business_date)` với `ON CONFLICT DO NOTHING`. Lock giải quyết đúng vấn đề đồng thời nhưng không giải quyết vấn đề *submit lại sau 10 phút*.

### 3.3. Đồng bộ dữ liệu từ file, tránh xử lý trùng file

`UNIQUE(file_name, file_checksum)` + trạng thái. Không cần lock: `INSERT ... ON CONFLICT DO NOTHING` quyết định ai là người xử lý.

---

## 4. Trade-off

| Cơ chế | Correctness | Fencing | Chịu lỗi | Latency | Phức tạp vận hành | Ghi chú |
|---|---|---|---|---|---|---|
| Redis single | Không | Không | Mất khi failover | Rất thấp | Thấp | Efficiency only |
| Redlock | Vẫn không đủ | Không | Tốt hơn | Thấp | **Cao** (N cụm riêng) | Tranh cãi |
| Redisson + watchdog | Không | Không | Như Redis | Thấp | Thấp | Tiện, che giấu rủi ro |
| ZooKeeper | Gần đúng | **Có** (zxid) | Tốt (quorum) | Trung bình | Cao | Cần kiểm tra session |
| etcd lease | Gần đúng | **Có** (revision) | Tốt | Trung bình | Trung bình | Nền của k8s |
| PG advisory lock | **Tốt** | Không cần | Theo DB | Thấp | Rất thấp | Giới hạn 1 cụm DB |
| `SELECT FOR UPDATE` | **Tốt nhất** | Không cần | Theo DB | Thấp | Rất thấp | Lock ở nơi có dữ liệu |
| Không lock (atomic update) | **Tốt nhất** | Không cần | Theo DB | Thấp nhất | Không có | Ưu tiên số 1 |

---

## 5. Best practices

1. **Hỏi trước: đây là efficiency hay correctness?** Nếu correctness, gần như chắc chắn bạn nên dùng ràng buộc DB thay vì distributed lock.
2. **Thử viết lại thành một câu `UPDATE` atomic** trước khi nghĩ tới lock.
3. **Lock ngoài, transaction trong.** Không bao giờ unlock trước commit.
4. **Luôn dùng `tryLock` có timeout**, không bao giờ `lock()` chờ vô hạn — nó biến contention thành cạn thread pool.
5. **TTL > thời gian xử lý p99.9 × biên an toàn**, cộng watchdog nếu có. Nhưng đừng tin rằng TTL làm bạn an toàn.
6. **Lock granularity càng nhỏ càng tốt** — khóa theo `facilityId`, không khóa theo `"disbursement-job"`.
7. **Đo và cảnh báo:** tỉ lệ acquire fail, thời gian giữ lock p99, số lần lock hết hạn khi công việc chưa xong. Con số cuối cùng phải bằng 0; nếu khác 0, bạn đang có double-execution.
8. **Nếu bắt buộc dùng lock cho correctness, thêm fencing token và cho DB kiểm tra nó.**

---

## 6. Lỗi production thường gặp

**1. `unlock()` trước commit** (mục 2.7). Lock hoạt động, nhưng không bảo vệ gì.

**2. Xóa nhầm lock của người khác** do không kiểm tra owner UUID khi release.

**3. TTL 30 s, job chạy 45 s.** Job thứ hai bắt đầu ở giây 30. Nếu job không idempotent → dữ liệu trùng. Rất hay xảy ra khi dữ liệu lớn dần theo thời gian mà TTL không đổi.

**4. Redis failover mất lock.** Master ack `SET NX`, chưa replicate, chết. Replica được promote không có key → node khác chiếm lock ngay. Hai node cùng chạy. Redis replication là bất đồng bộ; `WAIT` chỉ giảm chứ không loại bỏ rủi ro này.

**5. Dùng lock thay cho transaction.** Lock được giữ đúng nhưng hai thao tác trong lock lại ở hai transaction khác nhau → vẫn có thể partial failure.

**6. Lock quá thô** → toàn bộ batch tuần tự hóa, throughput sụp. Ví dụ khóa `"loan-processing"` thay vì khóa từng `loanId`.

**7. Deadlock giữa nhiều lock do thứ tự khác nhau.** Node A khóa `acc:1` rồi `acc:2`; node B khóa `acc:2` rồi `acc:1`. *Chữa:* luôn sắp xếp key theo thứ tự xác định trước khi khóa.

**8. Redisson watchdog gia hạn vô hạn một job bị treo.** Job kẹt ở IO, watchdog vẫn gia hạn → lock không bao giờ được giải phóng → mọi job sau bị chặn im lặng. Cần timeout cứng cho công việc, không chỉ cho lock.

**9. Container bị CPU throttle trong Kubernetes** → hiệu ứng giống GC pause, watchdog trễ nhịp, lock hết hạn. Kiểm tra `container_cpu_cfs_throttled_seconds_total` khi debug các sự cố lock kỳ lạ.

---

## 7. Câu hỏi Senior / Architect

**Q1. Redis distributed lock có an toàn không?**
Trả lời phải phân tách hai mục đích. Cho efficiency: đủ an toàn. Cho correctness: không, vì (a) không có fencing token, (b) TTL không sống sót qua GC pause, (c) replication bất đồng bộ có thể mất lock khi failover. Nêu được cả quan điểm của Kleppmann và phản biện của Antirez là điểm cộng.

**Q2. Fencing token là gì và vì sao ít được dùng?**
Số đơn điệu tăng mỗi lần trao lock; storage từ chối ghi mang token cũ hơn token lớn nhất đã thấy. Ít dùng vì đòi hỏi **storage phải hợp tác** — mà đa số storage/API bên thứ ba không có cơ chế đó. Trong hệ thống nội bộ với DB của mình, hoàn toàn làm được bằng một cột `fence_token` và điều kiện `WHERE`.

**Q3. Có cách nào tránh distributed lock hoàn toàn không?**
Có, và thường nên: (a) partition dữ liệu sao cho mỗi entity chỉ có một writer (Kafka partition + consumer group); (b) optimistic locking bằng version; (c) đẩy bất biến xuống DB constraint; (d) atomic conditional update. Câu trả lời tốt sẽ nêu rằng distributed lock thường là dấu hiệu của **ranh giới aggregate được vẽ sai**.

**Q4. Vì sao ZooKeeper an toàn hơn Redis cho lock?**
Ephemeral node gắn với session (không phải TTL cố định), quorum-based nên không mất khi một node chết, và cung cấp `zxid` làm fencing token. Nhưng vẫn không miễn nhiễm GC pause phía client — client phải tự kiểm tra trạng thái session, điều rất ít người làm.

**Q5. Job scheduled trong deployment nhiều replica — bạn xử lý sao?**
Nêu bậc thang lựa chọn: ShedLock (đơn giản) → leader election (khi cần điều phối) → tách thành Kubernetes CronJob (sạch nhất về kiến trúc). Và nhấn mạnh: bất kể chọn gì, **job phải idempotent**, vì mọi cơ chế trên đều là efficiency lock.

**Q6. Bạn phát hiện lock đôi khi hết hạn trước khi job xong. Làm gì?**
Không phải tăng TTL. Trình tự: (1) làm job idempotent để double-execution không gây hại; (2) tìm nguyên nhân job chậm (GC, throttle, IO); (3) chia nhỏ job; (4) chuyển sang cơ chế không dựa TTL (advisory lock, ephemeral node); (5) TTL chỉ điều chỉnh sau khi hiểu phân phối thời gian chạy thật.

---

**Tiếp theo:** [`06-leader-election.md`](./06-leader-election.md)
