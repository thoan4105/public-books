# 15 — 12 sự cố Redis kinh điển

Mỗi case theo cấu trúc: **Triệu chứng → Nguyên nhân gốc → Cơ chế → Phòng ngừa**. Đây là phần đáng đọc lại trước mỗi lần thiết kế.

---

## Case 1 — Cache stampede làm sập database

**Triệu chứng:** DB CPU 100%, connection pool cạn, API timeout hàng loạt. Redis vẫn khoẻ.
**Nguyên nhân:** một hot key hết hạn; 8000 request đồng thời cùng miss và cùng query DB.
**Cơ chế:** cache-aside không có cơ chế nào giới hạn số luồng cùng load. Cache miss biến thành DDoS nội bộ.
**Phòng ngừa:** logical expiration (không bao giờ để hot key hết hạn thật) + single-flight lock + bulkhead giới hạn concurrency ở tầng DB + L1 cache in-process.
**Bài học:** cache miss là một **sự kiện tải**, phải được thiết kế như mọi burst khác.

---

## Case 2 — Mất toàn bộ dữ liệu sau khi master restart

**Triệu chứng:** sáng ra Redis trống rỗng, cả master lẫn replica.
**Nguyên nhân:** master crash lúc 3h, systemd/K8s tự restart, persistence tắt → master khởi động **rỗng**. Replica thấy master mới, thực hiện full resync → **xoá sạch dữ liệu của chính mình** để đồng bộ với dataset rỗng.
**Cơ chế:** replication luôn hội tụ về trạng thái master, kể cả khi master rỗng. Đây là hành vi đúng theo thiết kế.
**Phòng ngừa:** bật persistence trên ít nhất một node; dùng Sentinel/Operator để **promote replica** thay vì để master rỗng quay lại; `min-replicas-to-write` không giúp trong case này.

---

## Case 3 — Fork spike làm p99 nổ mỗi 15 phút

**Triệu chứng:** latency spike đều đặn, slowlog rỗng.
**Nguyên nhân:** `save 900 1` trigger BGSAVE trên dataset 28GB, THP bật → fork 400ms + COW copy 2MB/page.
**Phòng ngừa:** `transparent_hugepage=never`, `vm.overcommit_memory=1`, chuyển RDB sang replica, hoặc tắt hẳn nếu là cache thuần.

---

## Case 4 — OOMKilled trong Kubernetes

**Triệu chứng:** pod restart ngẫu nhiên, exit code 137, không có log lỗi.
**Nguyên nhân:** `maxmemory` không set (hoặc bằng `limits.memory`); Redis dùng vượt limit → cgroup OOM killer `SIGKILL`.
**Cơ chế:** Redis chỉ evict khi biết `maxmemory`. Nếu không, nó ăn đến khi kernel giết. `SIGKILL` không cho phép save.
**Phòng ngừa:** `maxmemory ≈ limits.memory * 0.6`, alert ở 80%, `maxmemory-policy` phù hợp.

---

## Case 5 — Full resync loop

**Triệu chứng:** băng thông mạng tăng vọt, master latency cao, `sync_full` tăng liên tục.
**Nguyên nhân:** `repl-backlog-size 1mb` (mặc định) + mạng chớp nhoáng vài trăm ms + write rate 30MB/s → không partial resync được → full resync → fork → chậm hơn → dễ mất kết nối hơn → lặp lại.
**Phòng ngừa:** `repl-backlog-size 512mb`, `repl-backlog-ttl 0`, `repl-timeout` hợp lý, giới hạn `client-output-buffer-limit replica`.

---

## Case 6 — Double disbursement do lock failover

**Triệu chứng:** một khoản vay được giải ngân hai lần cách nhau 200ms.
**Nguyên nhân:** master nhận `SET lock NX`, trả OK, chưa kịp replicate thì mất mạng; Sentinel promote replica; client thứ hai acquire được lock trên master mới.
**Cơ chế:** async replication — không cấu hình nào của Redis OSS loại bỏ được.
**Phòng ngừa:** không dựa vào Redis lock cho correctness. Chốt chặn phải là `UPDATE ... WHERE status='APPROVED'` trong PostgreSQL + idempotency key có UNIQUE constraint + fencing token gửi xuống core banking.

---

## Case 7 — Big key làm treo cluster khi resharding

**Triệu chứng:** thao tác `MIGRATE` timeout, slot kẹt ở trạng thái `importing`, cluster báo `CLUSTERDOWN` một phần.
**Nguyên nhân:** một Hash 800MB (log giao dịch tích luỹ theo ngày, không TTL).
**Cơ chế:** `MIGRATE` serialize toàn bộ key và gửi đồng bộ, block cả node nguồn lẫn đích.
**Phòng ngừa:** giới hạn kích thước mọi collection ngay từ thiết kế; `--bigkeys` chạy định kỳ và alert; phân mảnh key theo thời gian (`txlog:20260827`).

---

## Case 8 — Cache pollution bởi batch job

**Triệu chứng:** hit rate rớt từ 95% xuống 40% mỗi sáng sau khi job đêm chạy.
**Nguyên nhân:** job scan toàn bộ keyspace, LRU coi mọi key vừa được truy cập là "hot", đẩy hot set thật ra ngoài.
**Phòng ngừa:** chuyển sang `allkeys-lfu`; hoặc cho job đọc từ replica riêng; hoặc đọc thẳng từ DB.

---

## Case 9 — Cascading failure do timeout quá cao

**Triệu chứng:** Redis chậm (không chết) → toàn bộ API 503 → cả hệ thống down.
**Nguyên nhân:** Redis timeout 5s, Tomcat 200 thread; khi Redis trả lời trong 3s, 200 thread bị giữ hết trong 3 giây → không còn thread cho bất kỳ request nào, kể cả request không dùng Redis.
**Cơ chế:** thread pool exhaustion. Cache — thứ đáng lẽ để tăng tốc — trở thành single point of failure.
**Phòng ngừa:** timeout 200–300ms, circuit breaker, bulkhead riêng cho lời gọi Redis, fallback đi DB.

---

## Case 10 — Mất message do Pub/Sub

**Triệu chứng:** một số lead không được phân bổ cho telesale, không có lỗi trong log.
**Nguyên nhân:** dùng Pub/Sub để thông báo "có lead mới"; khi pod consumer rolling update, message trong khoảng disconnect biến mất hoàn toàn.
**Cơ chế:** Pub/Sub là at-most-once, không buffer, không ack, không metric báo mất.
**Phòng ngừa:** dùng Stream với consumer group + XACK + XAUTOCLAIM; hoặc Kafka nếu là event liên bounded context.

---

## Case 11 — Lua script làm treo toàn bộ Redis

**Triệu chứng:** mọi client nhận `BUSY Redis is busy running a script`.
**Nguyên nhân:** script duyệt một ZSet 2 triệu phần tử trong vòng lặp Lua; đã ghi dữ liệu nên `SCRIPT KILL` bị từ chối.
**Kết cục:** phải `SHUTDOWN NOSAVE` — mất dữ liệu chưa persist.
**Phòng ngừa:** script phải O(1)/O(log N); review mọi Lua như review migration DB; test với dataset production-size.

---

## Case 12 — Hot key làm một shard cluster quá tải

**Triệu chứng:** cluster 6 shard, một shard CPU 100%, 5 shard còn lại 10%.
**Nguyên nhân:** key `config:interest-rate` được đọc 40.000 lần/giây, nằm trên một slot duy nhất.
**Cơ chế:** sharding phân tán **key**, không phân tán **traffic của một key**.
**Phòng ngừa:** L1 cache in-process (giải pháp tốt nhất); hoặc nhân bản key thành `config:interest-rate:{0..15}` và client chọn ngẫu nhiên; hoặc dùng client-side caching RESP3.

---

## Checklist phòng ngừa tổng hợp

**Trước khi lên production:**

- [ ] `maxmemory` + `maxmemory-policy` set tường minh, `maxmemory ≤ 60% RAM/limit`
- [ ] THP tắt, `vm.overcommit_memory=1`, swap tắt
- [ ] `repl-backlog-size` tính theo write rate, không dùng mặc định
- [ ] `client-output-buffer-limit` cho replica và pubsub
- [ ] Persistence phù hợp mục đích, đã test restore
- [ ] Timeout client < 500ms, có circuit breaker và fallback
- [ ] Không lệnh O(N) nào trong hot path (review code)
- [ ] Mọi collection có giới hạn kích thước; mọi key có TTL (hoặc lý do rõ ràng vì sao không)
- [ ] `FLUSHALL`/`KEYS`/`CONFIG` bị chặn qua ACL hoặc rename
- [ ] Alert: memory, evicted_keys, sync_full, rejected_connections, slowlog, latency
- [ ] Đã diễn tập failover trong staging
- [ ] Đã trả lời được: "Redis chết 10 phút thì chuyện gì xảy ra?"

**Câu hỏi cuối cùng** là bài kiểm tra thật sự. Nếu câu trả lời là "hệ thống dừng hoạt động", thì Redis không còn là cache — nó là một database không có durability nằm trên critical path của bạn.
