# 03 — Distributed Failure: timeout, retry, duplicate, partition, split brain, clock skew

> Bài quan trọng nhất về mặt tư duy. Nếu chỉ đọc một bài trước bài 12, đọc bài này.

!!! info "Phiên bản"
    Đã rà lại ngày 2026-12-29 theo các tài liệu gốc ghi ở cuối bài. Code Java dùng Java 21, Spring Boot 4, Resilience4j, PostgreSQL 19.

## 1. Khái niệm

### 1.1. Hai định lý làm nền

**FLP Impossibility (1985).** Trong hệ bất đồng bộ (không có giới hạn trên cho độ trễ message), **không tồn tại** thuật toán deterministic nào giải được consensus nếu có dù chỉ một node có thể chết.

Gốc của kết quả này là: bạn không thể phân biệt *"node chậm"* với *"node chết"*. Mọi failure detector đều chỉ là **phỏng đoán dựa trên timeout**. Đây là lý do mọi hệ thực tế đều là *partially synchronous* — giả định rằng mạng "thường thì" nhanh, và chấp nhận sai lầm khi giả định đó vỡ.

**Two Generals Problem.** Không thể đạt thỏa thuận chắc chắn qua kênh không tin cậy bằng số message hữu hạn. Bên gửi không bao giờ biết chắc bên nhận đã nhận; bên nhận không biết bên gửi đã biết mình nhận.

Ý nghĩa thực dụng: **không có commit tuyệt đối an toàn giữa hai hệ thống**. Bạn chỉ có thể giảm xác suất và thêm cơ chế phát hiện + sửa chữa sau (reconciliation).

### 1.2. Phân loại thất bại theo mức độ khó chịu

| Loại | Mô tả | Độ khó xử lý |
|---|---|---|
| **Fail-stop** | Node chết và mọi người biết | Dễ nhất (nhưng hiếm) |
| **Crash-recovery** | Node chết, khởi động lại, có thể mất state trong memory | Trung bình |
| **Omission** | Message bị mất, node bỏ qua request | Trung bình |
| **Timing** | Node phản hồi nhưng quá chậm | Khó — không phân biệt được với chết |
| **Gray failure** | Node "hơi hỏng": chậm 100×, lỗi 5% request, đĩa hỏng một phần | **Khó nhất** — health check vẫn xanh |
| **Byzantine** | Node trả lời sai/độc hại | Rất khó, thường bỏ qua trong hệ nội bộ |

**Gray failure** là kẻ giết người thật trong production. Node không chết hẳn nên không bị loại ra; nó chỉ đủ chậm để làm nghẽn mọi caller. Health check `/actuator/health` trả 200 vì nó không đo cùng thứ mà request thật đi qua.

---

## 2. Cơ chế: từng loại thất bại

### 2.1. Timeout — hiểu cho đúng

**Phát biểu quan trọng nhất trong toàn series:**

> Timeout **không** có nghĩa là request thất bại. Timeout có nghĩa là **bạn không biết**. Trạng thái là `UNKNOWN`, không phải `FAILED`.

Ba khả năng khi timeout xảy ra, và bạn không phân biệt được:

```
Client ──request──→ Server
   A. Request chưa tới Server            → chưa xảy ra gì
   B. Server đã xử lý xong, response mất → ĐÃ xảy ra
   C. Server đang xử lý, chưa xong       → SẼ xảy ra (sau khi bạn đã bỏ cuộc)
```

Trường hợp **C là nguy hiểm nhất** và thường bị bỏ qua: bạn timeout ở 3 giây, nhưng server vẫn chạy tiếp và commit ở giây thứ 8. Nếu bạn retry ở giây thứ 4, có thể có **hai giao dịch cùng chạy song song**.

**Chọn giá trị timeout:** không phải "cho rộng ra cho chắc". Timeout quá dài = giữ thread, giữ connection, làm cạn tài nguyên, và tăng cửa sổ trường hợp C. Cách chọn có cơ sở:

- Chọn tỉ lệ timeout nhầm bạn chấp nhận được, rồi lấy phân vị tương ứng của downstream. Amazon lấy ví dụ: chấp nhận 0,1% thì dùng p99.9
- Cộng thêm biên nếu p99.9 sát p50 (chậm đi chút xíu là hàng loạt request timeout), và cộng độ trễ mạng nếu gọi qua Internet
- Nếu p99.9 quá cao để chấp nhận → vấn đề là downstream, không phải timeout
- **Timeout budget**: mỗi hop nhận deadline từ caller, trừ đi thời gian đã dùng, truyền xuống. gRPC làm tự động; với HTTP, truyền header `X-Request-Deadline` (epoch millis) hoặc `grpc-timeout` tương đương.

**Timeout kiểu nào:** phân biệt rõ, thiếu một cái là có lỗ hổng.

| Loại | Ý nghĩa | Giá trị tham khảo |
|---|---|---|
| Connect timeout | Bắt tay TCP | 1–3 s (trong VPC: 500 ms) |
| Socket/read timeout | Không nhận byte nào trong X | Theo p99.9 |
| Request timeout | Toàn bộ request, kể cả nhiều lần đọc | Bao trùm read timeout |
| Connection pool acquire timeout | Chờ lấy connection từ pool | Ngắn, khoảng 0,5–2 s. HikariCP mặc định 30 s và không nhận dưới 250 ms |
| Transaction timeout | DB transaction | Ngắn hơn socket timeout của app |
| `statement_timeout` / `lock_timeout` (PG) | Ở phía DB | **Bắt buộc có** — cứu bạn khi app quên set |

Nguyên tắc: `pool acquire` < `connect` + `read` < `request` < timeout của caller. Đặt cả ở phía server (`statement_timeout`) để không phụ thuộc hoàn toàn vào client cư xử đúng.

### 2.2. Retry

Retry biến at-most-once thành at-least-once. Điều đó nghĩa là **retry và duplicate là cùng một chuyện** — bạn không thể có cái này mà không chuẩn bị cho cái kia.

**Khi nào được retry:**

| Tình huống | Retry? | Lý do |
|---|---|---|
| Connection refused | **Có** | Request chắc chắn chưa tới |
| DNS resolve fail | Có | Chưa tới |
| Connect timeout | Có (khá an toàn) | Gần như chắc chắn chưa tới |
| HTTP 429, 503 (có `Retry-After`) | Có, sau khoảng chờ server yêu cầu | Thường là bị từ chối trước khi xử lý. Nhưng 503 do proxy trả về thì **không** chứng minh điều đó: với thao tác ghi, vẫn cần idempotency key |
| HTTP 500 | **Cẩn trọng** | Có thể đã có side effect một phần |
| **Read timeout** | **Chỉ khi idempotent** | Trạng thái UNKNOWN |
| HTTP 400/404/409 | Không | Retry không đổi kết quả |
| HTTP 401/403 | Không (trừ khi refresh token) | — |

**Backoff + jitter.** Exponential backoff không có jitter tạo ra hiện tượng đồng pha: mọi client retry cùng lúc tại t=1s, 2s, 4s → sóng tải. Luôn thêm jitter. Công thức được AWS khuyến nghị (*full jitter*):

```
sleep = random_between(0, min(cap, base * 2^attempt))
```

Resilience4j: `IntervalFunction.ofExponentialRandomBackoff(initialInterval, multiplier, randomizationFactor)`.

**Retry budget / retry amplification.** Với N tầng mỗi tầng retry k lần, tải khuếch đại k^N. Hai biện pháp:

1. Retry **chỉ ở một tầng** — thường là tầng gần nhất với downstream không ổn định, hoặc tầng ngoài cùng. Chọn một, ghi vào tài liệu kiến trúc.
2. **Retry budget**: giới hạn tổng số retry theo tỉ lệ traffic (ví dụ ≤ 10%). Envoy có `retry_budget`; tự cài được bằng token bucket.

Con số nên nhớ là của AWS: năm tầng, mỗi tầng gọi ba lần, database nhận **243 lần** tải. [Lab](14-lab.md#lab-1-hỏng-luôn-dù-nguyên-nhân-đã-hết) cho thấy chỉ hai tầng đã đủ làm hệ thống không tự đứng dậy được.

**Circuit breaker.** Khi lỗi vượt ngưỡng, mở mạch → fail nhanh, không gọi nữa, cho downstream thời gian phục hồi. Ba trạng thái CLOSED → OPEN → HALF_OPEN. Điểm hay bị làm sai: đặt `slidingWindowSize` quá nhỏ (nhiễu) hoặc coi timeout không phải lỗi. Circuit breaker và retry phải **cấu hình cùng nhau**. Thứ tự mặc định của Resilience4j trên Spring là:

```
Retry ( CircuitBreaker ( RateLimiter ( TimeLimiter ( Bulkhead ( hàm của bạn ) ) ) ) )
```

Retry nằm **ngoài**, nên breaker đếm từng lần gọi thật, và khi breaker mở thì các lần retry còn lại bị chặn ngay. Nhớ loại `CallNotPermittedException` khỏi danh sách retry, nếu không bạn vẫn ngồi chờ hết các khoảng backoff cho một mạch đang mở.

Breaker cũng có mặt trái. AWS lưu ý rằng nó đưa hệ thống vào hai chế độ chạy khác nhau, khó test và có thể kéo dài thời gian hồi phục. Cách họ ưu tiên là giới hạn retry bằng token bucket ngay tại client.

### 2.3. Duplicate và lost message

**Delivery semantics — ba lựa chọn, không có cái thứ tư:**

| Semantics | Cách đạt | Rủi ro | Dùng khi |
|---|---|---|---|
| At-most-once | Fire and forget, không retry | **Mất** | Metric, log, telemetry |
| At-least-once | Retry cho tới khi ack | **Trùng** | Gần như mọi thứ |
| Effectively-once | At-least-once + **khử trùng ở bên nhận** | Chi phí lưu trữ dedup | Giao dịch tài chính |

"Exactly-once delivery" là **bất khả thi** (hệ quả Two Generals). Cái tồn tại là *exactly-once processing* = at-least-once delivery + idempotent processing. Cách nói chính xác là **effectively-once**.

**Lost message xảy ra ở đâu:**

- Producer gửi, chưa nhận confirm, process chết → mất (nếu không có outbox)
- Broker ack nhưng chưa fsync xuống đĩa, broker chết → mất (Kafka `acks=1` + leader chết)
- Consumer commit offset **trước khi** xử lý xong → mất
- Consumer commit offset **sau khi** xử lý → không mất, nhưng trùng khi crash giữa chừng. **Luôn chọn cái này.**

### 2.4. Network partition

Không chỉ là "mạng đứt". Các dạng thực tế:

- **Partition đối xứng**: hai nhóm node không thấy nhau. Kinh điển, dễ hình dung.
- **Partition bất đối xứng**: A gửi được cho B nhưng B không gửi được cho A. Failure detector của A thấy B sống, của B thấy A chết. Gây ra hành vi rất kỳ lạ.
- **Partial partition**: A↔B ok, B↔C ok, A↔C đứt. Có thể tạo ra tình huống không node nào có được đa số nhất quán.
- **Partition không đối xứng theo cổng**: health check port (9090) thông, service port (8080) bị chặn bởi rule firewall. Health xanh, request chết.

**Điều quan trọng:** partition trong một data center là hiếm nhưng **không phải không xảy ra** (lỗi cấu hình switch, BGP, security group, service mesh sidecar chết). Trong Kubernetes, "partition" thường không phải mạng vật lý mà là: CNI plugin lỗi, conntrack table đầy, `kube-proxy` chậm cập nhật iptables sau khi pod đổi IP, hoặc EndpointSlice propagation trễ.

### 2.5. Partial failure — vấn đề dual write

Đây là dạng thất bại đặc trưng nhất của microservice và là nguồn của phần lớn sự cố dữ liệu:

```java
@Transactional
public void disburse(Long loanId) {
    loanRepo.updateStatus(loanId, DISBURSED);   // (1) DB
    kafkaTemplate.send("loan.disbursed", evt);  // (2) Kafka — NGOÀI transaction
}
```

Các cách hỏng:

- (1) commit, process crash trước (2) → DB có, event mất → CRM không bao giờ biết
- (2) gửi thành công, (1) rollback → event ma → CRM tạo dữ liệu cho khoản vay không tồn tại
- (2) gửi nhưng broker chậm, `send()` async không được kiểm tra → không ai biết đã mất

**Không có thứ tự nào an toàn.** Đây không phải lỗi lập trình cẩu thả mà là **thiếu atomicity giữa hai hệ thống**.

**Giải pháp: Transactional Outbox.**

```java
@Transactional
public void disburse(Long loanId) {
    loanRepo.updateStatus(loanId, DISBURSED);
    outboxRepo.save(new OutboxEvent(
        UUID.randomUUID(),          // event id — dùng làm dedup key phía consumer
        "Loan", loanId.toString(),
        "loan.disbursed",
        toJson(evt)
    ));   // cùng transaction, cùng DB → atomic
}
```

Một relay (poller định kỳ, hoặc **Debezium đọc WAL/binlog**) đọc bảng outbox và publish. Relay có thể publish trùng khi crash → **consumer phải idempotent** (bài 04). Đó là đánh đổi cố ý: chuyển từ *có thể mất* sang *có thể trùng*, vì trùng thì xử lý được, mất thì không.

*Đánh đổi của outbox:* thêm ghi vào DB (tăng WAL, tăng tải), cần dọn bảng outbox, thêm độ trễ (nếu polling). Với Debezium thì độ trễ thấp nhưng thêm một hệ thống phải vận hành.

**Chiều ngược lại: Inbox pattern.** Consumer ghi `processed_event(event_id)` với unique constraint **trong cùng transaction** với việc xử lý nghiệp vụ → khử trùng lặp có tính atomic.

### 2.6. Split brain

Hai node cùng tin mình là leader/primary, cùng ghi. Kết quả: dữ liệu phân kỳ, không thể merge tự động với dữ liệu tài chính.

**Nguyên nhân gốc thường không phải mạng, mà là:**

1. **GC pause / STW.** Leader bị Full GC 20 giây. Các node khác thấy heartbeat mất → bầu leader mới. Leader cũ tỉnh dậy, **không biết mình đã bị thay**, tiếp tục ghi. Đây là kịch bản kinh điển và rất thật với JVM heap lớn.
2. **VM bị pause** (live migration, snapshot, hypervisor overcommit).
3. **Đĩa/IO treo** → thread không tiến triển nhưng process vẫn sống.
4. Clock skew làm lease hết hạn không đồng bộ.

**Cách chống:**

| Cơ chế | Nguyên lý | Điểm yếu |
|---|---|---|
| **Quorum (majority)** | Chỉ nhóm có đa số được hoạt động | Nhóm thiểu số phải **tự dừng**, cần code đúng |
| **Fencing token** | Mỗi lần bầu leader tăng một số đơn điệu; resource từ chối token cũ | Cần **resource** hỗ trợ — đây là điểm khó |
| **Lease** | Leader chỉ có quyền trong thời hạn; tự dừng khi hết hạn | Phụ thuộc đồng hồ; GC pause phá vỡ |
| **STONITH** | Cắt điện/isolate node cũ ở tầng hạ tầng | Cần quyền điều khiển hạ tầng |

**Fencing token là kỹ thuật đúng nhất về mặt lý thuyết** và bị dùng ít nhất về mặt thực tế, vì nó đòi hỏi hệ thống lưu trữ đích phải kiểm tra token. Ví dụ khả thi trong ứng dụng của bạn: mỗi lần acquire lock, tăng một sequence trong DB; mọi `UPDATE` mang điều kiện `WHERE fence_token <= :myToken` và ghi luôn `fence_token = :myToken` — node cũ với token nhỏ hơn sẽ không ghi được. Dùng `<=` chứ không phải `<`, để người đang giữ quyền ghi được nhiều lần.

### 2.7. Clock skew

**Ba loại đồng hồ, đừng nhầm:**

| Loại | Java API | Đặc điểm |
|---|---|---|
| Wall clock | `System.currentTimeMillis()`, `Instant.now()` | Có thể **nhảy lùi** (NTP điều chỉnh, leap second, admin sửa giờ) |
| Monotonic clock | `System.nanoTime()` | Chỉ tăng, nhưng **không so sánh được giữa các máy**, không có ý nghĩa tuyệt đối |
| Logical clock | Lamport / vector / HLC | Bảo toàn nhân quả, không liên quan thời gian thật |

**Quy tắc:** đo **khoảng thời gian** (timeout, lease, đo latency) → luôn dùng `nanoTime()`. Ghi **thời điểm** (audit, business timestamp) → dùng wall clock. Xác định **thứ tự** giữa các máy → **không bao giờ** dùng wall clock.

**Mức skew thực tế:** đừng dùng con số nghe được ở đâu đó. Đo bằng `chronyc tracking` trên từng node, và cảnh báo khi node mất đồng bộ (node_exporter có `node_timex_offset_seconds` và `node_timex_sync_status`).

**Hậu quả trong fintech:**

- LWW conflict resolution → bút toán mới bị ghi đè bởi bút toán cũ có timestamp lớn hơn. **Mất tiền âm thầm.**
- Token JWT `exp` bị lệch → token hết hạn sớm/muộn, hoặc bị từ chối ngay khi phát hành (`nbf` trong tương lai)
- Lease/lock hết hạn sai → split brain
- Sắp xếp giao dịch theo `created_at` từ nhiều service → sai thứ tự → báo cáo sai, đối soát lệch
- TOTP/OTP lệch mã

**Giải pháp:**

- Google Spanner dùng **TrueTime**: API trả về *khoảng* `[earliest, latest]` với sai số bounded (GPS + atomic clock), và **commit wait** — chờ hết khoảng bất định trước khi trả về. Đây là cách duy nhất dùng thời gian thật một cách an toàn, và nó đòi hỏi phần cứng.
- Không có phần cứng đó: dùng **HLC**, hoặc cột `version` tăng dần **trên từng entity**. Cẩn thận với `BIGSERIAL`: số được cấp lúc `INSERT`, không phải lúc commit. Transaction cầm số 100 có thể commit *sau* transaction cầm số 101, nên job đọc `WHERE id > :lastId` sẽ bỏ sót số 100 mãi mãi. Bảng outbox đọc bằng polling rất hay dính lỗi này, xem [Outbox và CDC](../kafka/08-transactional-outbox-va-cdc.md).
- Với business timestamp: ghi cả thời gian của **một nguồn duy nhất** (thường là DB: `clock_timestamp()`) thay vì thời gian của từng app server.

---

### 2.8. Control plane, data plane và static stability

Hai câu hỏi tách được phần lớn các sự cố lớn: *phần nào đang phục vụ*, và *phần nào đang thay đổi thứ gì đó*.

| | Data plane | Control plane |
|---|---|---|
| Việc | Phục vụ hằng ngày | Tạo, sửa, xóa, phân phối cấu hình |
| Ví dụ AWS | EC2 đang chạy, Route 53 trả lời DNS | Khởi tạo EC2, sửa bản ghi DNS |
| Trong hệ thống của bạn | Pod đang chạy nhận request | Deploy, autoscaler, service discovery, config server, cấp secret |
| Đặc điểm | Đơn giản, tải lớn | Nhiều bước, nhiều phụ thuộc, **dễ hỏng hơn** |

**Static stability:** khi control plane hỏng, data plane vẫn chạy tiếp bằng trạng thái đã có. Có thể thiếu cập nhật mới, nhưng thứ gì đang chạy thì vẫn chạy.

Hệ quả hay bị bỏ qua: *kế hoạch cứu hộ không được dựa vào control plane*. "Mất một AZ thì autoscaler thêm máy ở AZ khác" là dựa vào đúng thứ dễ hỏng nhất, vào đúng lúc tệ nhất. Cách của AWS là chuẩn bị dư từ trước: chạy ba AZ thì dư 50%, để mất một AZ vẫn đủ sức mà không cần tạo thêm máy nào.

**Tự kiểm với ứng dụng Spring:**

- Config server hoặc Vault chết: pod **đang chạy** có sao không? Pod **khởi động lại** thì sao? Nếu cả hai đều chết, bạn vừa nối data plane vào control plane.
- Feature flag không tải được: có giá trị cuối cùng để dùng không, hay ném exception ở mỗi request?
- Mất một AZ: `số pod còn lại × tải tối đa đã đo của một pod` có lớn hơn đỉnh tải không? Không tính pod mà HPA *sẽ* thêm.

---

## 3. Ví dụ tổng hợp: một chuỗi thất bại

Đây là kịch bản giả định trong hệ thống LOS, ghép từ các mặc định quen thuộc, không phải một sự cố cụ thể:

1. Một index bị bloat → query `product_offer` chuyển từ Index Scan sang Seq Scan → latency từ 20 ms lên 4 s (**gray failure**, không có gì "chết")
2. Service không đặt `socketTimeout` cho JDBC → connection bị giữ 4 s mỗi request
3. HikariCP `maximumPoolSize=20` → với 4 s/query, throughput trần = 5 req/s. Traffic 50 req/s → **pool cạn**
4. Request chờ pool → vượt timeout của caller → caller **retry 3 lần** → tải thành 150 req/s
5. Tomcat thread pool (200) cạn → service không trả lời cả `/actuator/health`
6. Kubernetes `livenessProbe` fail → **kill pod** → tải dồn sang pod còn lại → chúng cũng chết
7. Toàn bộ deployment vào CrashLoopBackOff. Sự cố index cục bộ trở thành outage toàn service.

**Bài học:** không có bước nào ở trên là "bug". Mỗi bước là một mặc định hợp lý. Sự cố sinh ra từ **tương tác** giữa các mặc định. Đây là lý do architect phải nghĩ theo hệ thống chứ không theo component.

Các điểm chặn đứng chuỗi này: `statement_timeout` ở PG (bước 1–2), pool acquire timeout ngắn + load shedding (3), retry budget (4), bulkhead tách thread pool (5), `livenessProbe` **không** phụ thuộc downstream (6).

---

## 4. Trade-off

| Quyết định | Chọn A | Chọn B | Đánh đổi |
|---|---|---|---|
| Timeout | Ngắn | Dài | Ngắn: nhiều false failure, nhiều retry, nhiều in-doubt. Dài: giữ tài nguyên, cascading |
| Retry | Aggressive | Conservative | Aggressive: che lỗi tạm thời, nhưng khuếch đại tải. Conservative: nhiều lỗi lộ ra ứng dụng |
| Delivery | At-least-once | At-most-once | ALO: cần dedup, tốn storage. AMO: mất dữ liệu |
| Chống split brain | Quorum | Lease | Quorum: cần ≥3 node, latency cao. Lease: rẻ, nhưng phụ thuộc clock |
| Outbox relay | Polling | CDC (Debezium) | Polling: đơn giản, trễ ~1s, tải DB. CDC: trễ thấp, thêm hệ thống vận hành |
| Failure detector | Nhạy (timeout ngắn) | Trơ (timeout dài) | Nhạy: nhiều failover không cần thiết. Trơ: phát hiện chậm, downtime lâu |

---

## 5. Best practices

1. **Coi timeout là `UNKNOWN`, không phải `FAILED`.** Mô hình hóa trạng thái này *tường minh* trong domain model: `PENDING_CONFIRMATION` / `IN_DOUBT`. Nếu state machine của bạn chỉ có SUCCESS và FAILED, thiết kế đã sai.
2. **Mọi thao tác có side effect ra ngoài phải idempotent.** Không có ngoại lệ trong fintech.
3. **Không dual write.** Outbox hoặc CDC.
4. **Timeout budget truyền xuống mọi hop.** Ưu tiên gRPC deadline; nếu HTTP thì tự cài header.
5. **Retry chỉ ở một tầng, có jitter, có budget, bọc ngoài circuit breaker.**
6. **`livenessProbe` chỉ kiểm tra process của chính pod.** Không bao giờ kiểm tra DB/downstream trong liveness — nếu DB sập, bạn không muốn Kubernetes giết toàn bộ pod. Kiểm tra downstream thuộc về `readinessProbe` (và cả điều đó cũng cần cân nhắc).
7. **Đặt `statement_timeout` và `lock_timeout` ở phía PostgreSQL** cho user của ứng dụng. Đây là lưới an toàn cuối cùng.
8. **Dùng `nanoTime()` cho mọi phép đo khoảng thời gian.**
9. **Có job đối soát cho mọi luồng bất đồng bộ quan trọng.** Đối soát không phải để sửa bug, mà là thành phần của thiết kế eventual consistency.
10. **Điều kiện ghi phải được kiểm ngay lúc ghi**, không phải lúc bắt đầu (xem case 7.1).
11. **Coi file cấu hình do chính mình sinh ra như dữ liệu của người lạ:** kiểm kích thước, kiểm định dạng, và khi hỏng thì giữ bản cũ (xem case 7.2).
12. **Chaos testing rẻ tiền:** thêm delay giả lập vào downstream trong môi trường staging (toxiproxy, Istio fault injection). Phần lớn hệ thống chưa từng được test với downstream *chậm*, chỉ với downstream *chết*.

---

## 6. Lỗi production thường gặp

**1. `livenessProbe` gọi DB.** DB có sự cố ngắn → mọi pod fail liveness → Kubernetes giết hết → khi DB hồi phục thì không còn pod nào chạy, và cold start đồng loạt gây thundering herd lên DB.

**2. Retry một `POST` không idempotent.** Khách hàng nhận hai lần giải ngân. Đây là lỗi tốn tiền thật.

**3. Coi `SocketTimeoutException` là thất bại và rollback.** Đúng về mặt kỹ thuật cục bộ, sai về mặt nghiệp vụ: giao dịch bên bank có thể đã thành công. Kết quả: sổ sách lệch, phát hiện sau vài ngày qua đối soát.

**4. Không jitter → retry storm đồng pha.** Sau một sự cố mạng 10 giây, toàn bộ 5000 client retry cùng lúc → downstream sập lần hai, nặng hơn lần đầu.

**5. Health check đo sai thứ.** `/health` trả 200 vì nó chỉ kiểm tra `applicationContext != null`. Trong khi thread pool đã cạn và mọi request thật đều timeout. → Health check nên đi qua *cùng con đường* mà request thật đi qua (ít nhất là cùng thread pool).

**6. Dùng `created_at` từ app server để sắp thứ tự sự kiện.** Hai instance lệch 200 ms → sự kiện "duyệt" xuất hiện trước "tạo hồ sơ" trong audit log. Kiểm toán hỏi, không giải thích được.

**7. Lock TTL ngắn hơn thời gian xử lý.** Redis lock TTL 30 s, job chạy 45 s → job thứ hai bắt đầu ở giây 30 → hai job cùng ghi. Xem bài 05.

**8. Không xử lý `send()` callback của Kafka.** `kafkaTemplate.send()` trả về future; không ai check. Broker từ chối (message quá lớn, topic không tồn tại) → mất im lặng.

**9. Conntrack table đầy trên node Kubernetes.** `nf_conntrack: table full, dropping packet` → gói tin bị drop ngẫu nhiên → biểu hiện như network partition từng phần, cực kỳ khó chẩn đoán.

---

## 7. Case production

### 7.1 AWS DynamoDB, 19–20/10/2025: kiểm tra xong rồi mới ghi

**Bối cảnh.** DynamoDB có hàng trăm nghìn bản ghi DNS trỏ tới đội load balancer. Hai thành phần giữ chúng cập nhật: DNS Planner định kỳ sinh ra một *plan* mới, còn ba DNS Enactor chạy độc lập ở ba AZ, cùng áp plan lên Route 53. Chạy ba bản để không có điểm chết đơn lẻ.

**Triệu chứng.** 23:48 ngày 19/10 (giờ PDT), tên miền `dynamodb.us-east-1.amazonaws.com` trả về **rỗng**. Mọi kết nối mới tới DynamoDB trong vùng này đều hỏng, kể cả từ các dịch vụ khác của AWS. Tự động hóa không tự sửa được, phải có người can thiệp. DNS được khôi phục lúc 2:25, nhưng việc tạo máy EC2 tới 13:50 hôm sau mới bình thường.

**Cơ chế.** Trước khi áp plan, mỗi Enactor kiểm tra **một lần** rằng plan của mình mới hơn plan đang dùng.

1. Enactor 1 kiểm tra xong, rồi bị chậm bất thường vì phải thử lại ở nhiều endpoint.
2. Trong lúc đó Planner sinh thêm nhiều plan. Enactor 2 cầm plan mới nhất, áp xong rất nhanh.
3. Enactor 2 chạy bước dọn dẹp: xóa các plan quá cũ.
4. Đúng lúc đó Enactor 1 ghi plan rất cũ của mình đè lên endpoint chính. Kết quả kiểm tra ở bước 1 đã lỗi thời.
5. Bước dọn dẹp xóa plan cũ đó. Nó đang là plan được dùng, nên endpoint mất sạch địa chỉ IP.

Route 53 vẫn làm đúng: mỗi lần ghi là một transaction. Transaction bảo vệ *một lần ghi*, không bảo vệ khoảng thời gian giữa *kiểm tra* và *ghi*.

**Sau khi DNS sống lại.** Hệ thống quản lý máy chủ của EC2 phải thiết lập lại lease với toàn bộ máy vật lý. Số lượng quá lớn, lease hết hạn trước khi làm xong, việc làm lại chất thêm vào hàng đợi: nó kẹt trong trạng thái quá tải dù nguyên nhân đã hết. Đây là một dạng [metastable failure](11-backpressure.md#210-metastable-failure-hỏng-luôn-dù-nguyên-nhân-đã-hết). Kỹ sư phải hãm việc vào và khởi động lại có chọn lọc.

**Cách xử lý.** AWS tắt tự động hóa DNS này trên toàn cầu cho tới khi sửa xong race condition và thêm lớp chặn áp plan sai. Họ cũng thêm giới hạn tốc độ rút công suất khi health check hỏng, và hãm việc vào theo độ dài hàng đợi.

**Áp vào hệ thống của bạn.** Tìm mọi chỗ "đọc, quyết định, làm một lúc lâu, rồi ghi": job đồng bộ cấu hình, job nạp cache, consumer xử lý batch. Chuyển điều kiện vào chính câu ghi:

```sql
UPDATE endpoint_plan
   SET ips = :ips, generation = :gen
 WHERE endpoint = :endpoint
   AND generation < :gen;      -- 0 dòng: đã có plan mới hơn, dừng lại
```

Bước dọn dẹp cũng cần điều kiện riêng: không bao giờ xóa thứ đang được dùng, dù nó cũ tới đâu.

```sql
DELETE FROM plan p
 WHERE p.generation < :keepFrom
   AND NOT EXISTS (SELECT 1 FROM endpoint_plan e WHERE e.generation = p.generation);
```

[Lab 2](14-lab.md#lab-2-kiểm-tra-xong-rồi-mới-ghi) dựng lại đúng thứ tự này. Đây cũng chính là fencing token ở [bài 05](05-distributed-lock.md).

**Giới hạn.** Bản tổng kết nói đây là tương tác hiếm giữa hai Enactor, không cho biết Enactor 1 chậm vì sao.

### 7.2 Cloudflare, 18/11/2025: file cấu hình lớn gấp đôi

**Bối cảnh.** Module chống bot của Cloudflare đọc một file liệt kê các đặc trưng (feature) cho mô hình học máy. File được sinh lại mỗi năm phút từ một truy vấn ClickHouse, rồi đẩy tới toàn mạng. Phải nhanh, vì kẻ tấn công đổi cách liên tục.

**Triệu chứng.** Từ 11:20 UTC, lỗi 5xx tăng vọt trên toàn mạng. Điều lạ là hệ thống lúc hỏng lúc khỏe, nên đội trực ban đầu nghi bị DDoS. Trang trạng thái, vốn đặt ngoài hạ tầng của họ, cũng sập đúng lúc đó; về sau mới biết là trùng hợp. Lưu lượng chính trở lại lúc 14:30, xong hẳn lúc 17:06.

**Cơ chế.** Một thay đổi về quyền làm truy vấn thấy thêm một schema. Câu truy vấn không lọc theo tên database, nên số dòng trả về tăng hơn gấp đôi. Module cấp phát sẵn bộ nhớ cho tối đa 200 feature, bình thường dùng khoảng 60. File mới vượt 200, đoạn kiểm tra trả về lỗi, còn code gọi `unwrap()` trên lỗi đó nên cả tiến trình proxy panic.

Vì sao lúc hỏng lúc khỏe: thay đổi quyền được rải dần trên cụm ClickHouse. Mỗi năm phút, truy vấn rơi vào node đã đổi thì ra file hỏng, rơi vào node chưa đổi thì ra file tốt.

**Cách xử lý.** Dừng sinh và phân phối file, đưa lại bản tốt gần nhất, khởi động lại proxy. Về sau: kiểm file cấu hình do chính mình sinh ra chặt như dữ liệu của người dùng, thêm công tắc tắt khẩn cấp cho từng tính năng, không để việc thu thập thông tin lỗi ăn hết tài nguyên.

**Áp vào hệ thống của bạn.** Dữ liệu tham chiếu nạp định kỳ (lãi suất, blacklist, rule chấm điểm) đi đúng con đường này. Khi nạp hỏng, giữ bản đang dùng và báo động:

```java
@Scheduled(fixedDelay = 300_000)
void refreshRules() {
    try {
        RuleSet next = loader.load();
        int now = current.get().size();
        if (next.isEmpty() || next.size() > MAX_RULES || next.size() > now * 1.5)
            throw new IllegalStateException("số rule bất thường: " + now + " -> " + next.size());
        current.set(next);
        lastSuccess.set(Instant.now().getEpochSecond());
    } catch (Exception e) {
        log.error("nạp rule thất bại, giữ bản cũ", e);   // KHÔNG để request thấy lỗi này
    }
}
```

Đưa `lastSuccess` thành gauge và cảnh báo khi quá cũ. Không có nó, "giữ bản cũ" sẽ thành "chạy bản cũ ba tháng mà không ai biết". Ngưỡng 1.5 chỉ là ví dụ, chọn theo dữ liệu của bạn.

Module bảo vệ hỏng thì cho qua hay chặn lại là một quyết định nghiệp vụ, xem [bài 08](08-cap-pacelc.md).

---

## 8. Câu hỏi Senior / Architect

**Q1. Request timeout. Bạn làm gì?**
Câu trả lời sai: "retry". Câu trả lời đúng: *"Phụ thuộc thao tác đó có idempotent không. Nếu có → retry với cùng idempotency key. Nếu không → không retry; chuyển sang trạng thái IN_DOUBT, gọi API truy vấn trạng thái của downstream, nếu không có API truy vấn thì đưa vào hàng đợi đối soát và không được phép ghi nhận kết quả cho tới khi xác định được."* (Chi tiết ở bài 12.)

**Q2. Vì sao không thể có exactly-once delivery?**
Two Generals. Bên gửi không bao giờ biết chắc bên nhận đã nhận; nếu không nhận được ack, nó phải chọn giữa gửi lại (có thể trùng) hoặc không gửi (có thể mất). Không có lựa chọn thứ ba. Cái đạt được là exactly-once *effect* nhờ khử trùng lặp ở bên nhận.

**Q3. Hệ thống của bạn xử lý split brain thế nào?**
Cần trả lời được: (a) ai là người ra quyết định "còn sống" (quorum hay một node giám sát), (b) nhóm thiểu số có tự dừng không và bằng cơ chế nào, (c) có fencing token không, (d) nếu split brain đã xảy ra thì phát hiện bằng gì và merge bằng gì. Nếu (d) không có câu trả lời, thiết kế chưa hoàn chỉnh.

**Q4. Vì sao GC pause nguy hiểm hơn node crash?**
Vì crash là fail-stop — node dừng hẳn, không gây hại thêm. GC pause tạo ra một node **tạm thời vô hình rồi quay lại** mang theo giả định cũ (mình vẫn là leader, lock của mình vẫn còn). Đây chính là cơ chế sinh ra split brain và double-write. Với JVM heap lớn và GC không phải ZGC/Shenandoah, pause vài giây là hoàn toàn khả dĩ.

**Q5. Timeout nên đặt bao nhiêu?**
Không có con số phi ngữ cảnh. Khung: xuất phát từ **SLO của luồng nghiệp vụ** (user chấp nhận chờ bao lâu), phân bổ ngược xuống các hop, đối chiếu với p99.9 đo được. Nếu tổng p99.9 của các hop vượt SLO, vấn đề nằm ở kiến trúc (quá nhiều hop đồng bộ), không phải ở con số timeout.

**Q6. Phân biệt `Connection refused`, `Connection reset`, `Connection timed out`.**

- *Refused*: nhận RST ngay khi SYN → không có process listen trên port đó. Request chắc chắn chưa được xử lý → **an toàn để retry**.
- *Reset*: nhận RST giữa chừng → bên kia đóng đột ngột (process chết, LB ngắt, gửi vào socket đã đóng). Trạng thái không chắc chắn.
- *Timed out*: không nhận gì → có thể là drop bởi firewall, node quá tải, hoặc mạng đứt. **UNKNOWN**.
Phân biệt được ba cái này quyết định retry policy đúng.

**Q7. Gray failure là gì và vì sao khó hơn crash?**
Node hoạt động nhưng chất lượng suy giảm nghiêm trọng (chậm, lỗi một phần, chỉ hỏng với một số loại request). Khó vì: health check không phát hiện (đo sai thứ), load balancer vẫn gửi tải tới, và nó làm chậm mọi caller thay vì chỉ fail nhanh. Biện pháp: outlier detection ở service mesh (loại node có tỉ lệ lỗi/latency bất thường), health check đi qua đúng đường dữ liệu, và **latency-based load balancing** thay vì round-robin thuần.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- AWS, [Summary of the Amazon DynamoDB Service Disruption in the Northern Virginia (US-EAST-1) Region](https://aws.amazon.com/message/101925/), 10/2025
- Cloudflare, [Cloudflare outage on November 18, 2025](https://blog.cloudflare.com/18-november-2025-outage/)
- AWS Builders' Library, [Static stability using Availability Zones](https://aws.amazon.com/builders-library/static-stability-using-availability-zones/)
- AWS, [Control planes and data planes](https://docs.aws.amazon.com/whitepapers/latest/aws-fault-isolation-boundaries/control-planes-and-data-planes.html)
- AWS Builders' Library, [Timeouts, retries, and backoff with jitter](https://aws.amazon.com/builders-library/timeouts-retries-and-backoff-with-jitter/)
- AWS Architecture Blog, [Exponential Backoff And Jitter](https://aws.amazon.com/blogs/architecture/exponential-backoff-and-jitter/)
- Resilience4j, [Getting Started, Aspect order](https://resilience4j.readme.io/docs/getting-started-3)

---

**Tiếp theo:** [`04-idempotency.md`](./04-idempotency.md) — vũ khí chính để sống chung với at-least-once.
