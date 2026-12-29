# 11 — Backpressure & Flow Control

!!! info "Phiên bản"
    Đã rà lại ngày 2026-12-29 theo các tài liệu gốc ghi ở cuối bài. Số đo ở mục 2.10 lấy từ [lab](14-lab.md), chạy trên Java 21.

## 1. Khái niệm

### 1.1. Định nghĩa

> **Backpressure** là cơ chế mà bên tiêu thụ chậm **làm chậm** bên sản xuất, thay vì để công việc tích tụ vô hạn ở giữa.

Nếu hệ thống không có backpressure, nó có ba lựa chọn khi quá tải, và chỉ ba:

1. **Buffer** — tích tụ trong queue → độ trễ tăng vô hạn → **OOM**
2. **Drop** — vứt bỏ công việc → mất dữ liệu, nhưng hệ thống sống
3. **Block/reject** — từ chối nhận thêm → **đây là backpressure**

Không có lựa chọn thứ tư. Một hệ thống không chọn tường minh sẽ mặc định rơi vào (1), và (1) luôn kết thúc bằng sập.

### 1.2. Little's Law — công cụ định lượng

```
L = λ × W
```

- `L` = số request đang trong hệ thống (concurrency)
- `λ` = throughput (req/s)
- `W` = thời gian mỗi request ở trong hệ thống (latency)

Ba hệ quả rất thực dụng:

**(a) Tính số thread cần thiết.** Muốn 500 req/s với latency 200 ms ⇒ `L = 500 × 0.2 = 100` request đồng thời. Nếu mỗi request chiếm một thread chặn, bạn cần ~100 thread.

**(b) Latency tăng thì throughput giảm với cùng số thread.** Downstream chậm từ 200 ms lên 2 s ⇒ với 100 thread, `λ = 100 / 2 = 50 req/s`. Throughput sụt **10×** mà không có gì "hỏng". Đây là cơ chế của mọi cascading failure.

**(c) Queue vô hạn làm `W` vô hạn.** Nếu λ_vào > λ_ra, hàng đợi tăng tuyến tính, và thời gian chờ tăng tuyến tính theo. Request ở cuối hàng đã hết hạn từ lâu trước khi được xử lý — bạn tiêu tốn tài nguyên để làm việc vô ích.

### 1.3. Vì sao queue vô hạn là một bug

Đây là điểm quan trọng nhất của bài. Một `LinkedBlockingQueue` không có capacity (mặc định `Integer.MAX_VALUE`) trông vô hại, nhưng nó:

- **Che giấu quá tải** cho tới lúc OOM — không có tín hiệu sớm
- **Biến vấn đề throughput thành vấn đề latency** — request cuối hàng chờ vài phút
- **Làm mọi request đều thất bại** thay vì làm một số request thất bại nhanh
- **Vô hiệu hóa timeout của client**: client đã bỏ cuộc, server vẫn xử lý

Hàng đợi tồn tại để hấp thụ **burst ngắn**, không phải để hấp thụ **thiếu hụt năng lực kéo dài**. Kích thước đúng của một hàng đợi là: đủ để chịu burst trong vài trăm mili-giây, không hơn.

> Một câu hỏi tôi hay dùng khi review: *"Hàng đợi này đầy thì chuyện gì xảy ra?"* Nếu câu trả lời là "nó không đầy được", đó là một bug.

---

## 2. Cơ chế theo tầng

### 2.1. TCP flow control — mô hình gốc

TCP đã giải bài toán này từ 1981. Receiver quảng cáo `window size` = chỗ trống trong receive buffer. Sender không được gửi vượt window. Buffer đầy → window = 0 → sender **dừng**.

Đây là backpressure hoàn hảo: tín hiệu chậm lan ngược từ điểm nghẽn về nguồn, tự động, không mất dữ liệu.

Bài học kiến trúc: **backpressure phải lan ngược qua toàn bộ chuỗi**. Nếu một mắt xích có buffer vô hạn, chuỗi bị đứt tại đó và mọi thứ phía trước không nhận được tín hiệu.

### 2.2. HTTP/2 flow control

Có window ở hai mức: connection và stream. Cho phép một stream chậm không chặn stream khác. gRPC thừa hưởng điều này — đây là một lợi thế thật của gRPC so với HTTP/1.1, nơi backpressure duy nhất là TCP window của cả kết nối.

### 2.3. Reactive Streams

Đảo ngược mô hình push: subscriber gọi `request(n)` để nói mình sẵn sàng nhận `n` phần tử. Publisher không được gửi nhiều hơn. Backpressure là **một phần của giao thức**, không phải thứ thêm vào sau.

```java
Flux.fromIterable(loans)
    .flatMap(this::callCreditBureau, 10)   // concurrency=10 → backpressure tường minh
    .subscribe();
```

Tham số concurrency của `flatMap` chính là giới hạn `L` trong Little's Law. Không có nó, `flatMap` sẽ bung ra hàng nghìn cuộc gọi đồng thời.

**Nhận xét thẳng thắn:** Reactive giải bài toán backpressure rất tốt nhưng chi phí nhận thức cao (debug khó, stack trace vô dụng, dễ chặn nhầm event loop). Với Java 21+, **virtual thread + semaphore** cho phần lớn lợi ích với mô hình lập trình đơn giản hơn nhiều. Trừ khi bạn thực sự cần luồng streaming, tôi không khuyến nghị viết lại hệ thống blocking sang reactive chỉ vì backpressure — hãy dùng bounded pool và semaphore.

**Cảnh báo về virtual thread:** nó gỡ bỏ giới hạn "số thread" — mà giới hạn đó vô tình đang đóng vai trò backpressure trong nhiều hệ thống. Với virtual thread, bạn có thể tạo 1 triệu tác vụ đồng thời và làm sập downstream. **Virtual thread khiến việc giới hạn tường minh (semaphore, rate limiter, bounded pool) trở nên bắt buộc hơn, không phải ít cần hơn.**

### 2.4. Kafka — pull model

Kafka có backpressure tự nhiên: consumer **kéo** khi sẵn sàng. Nếu consumer chậm, message tích tụ **trong log của broker** — nơi được thiết kế để chứa nhiều (đĩa, có retention), chứ không phải trong memory của consumer.

Điều chỉnh:

- `max.poll.records` — số message mỗi lần poll
- `max.poll.interval.ms` — nếu xử lý lâu hơn, consumer bị coi là chết → rebalance
- `pause()` / `resume()` — dừng nhận cho một partition khi buffer nội bộ đầy

**Cạm bẫy:** nếu bạn đưa message từ `@KafkaListener` vào một `ExecutorService` không giới hạn để "xử lý song song cho nhanh", bạn vừa phá bỏ backpressure của Kafka. Consumer poll nhanh, đẩy vào queue nội bộ, queue phình, OOM. Nếu cần song song, dùng bounded queue + `CallerRunsPolicy` (khiến poll thread tự xử lý → tự nhiên chậm lại) hoặc dùng nhiều partition + nhiều consumer.

### 2.5. RabbitMQ — prefetch

`basicQos(prefetch)` = số message chưa ack mà broker được phép đẩy cho một consumer.

- `prefetch = 0` (không giới hạn): broker đẩy toàn bộ → **OOM**
- Spring AMQP đặt sẵn 250: ổn với message nhỏ, quá nhiều với message lớn hoặc việc chậm
- `prefetch = 1`: an toàn tuyệt đối nhưng throughput thấp (round-trip mỗi message)
- `prefetch = số thread × 2`: điểm cân bằng thường dùng

RabbitMQ còn có **flow control ở broker**: khi memory vượt `vm_memory_high_watermark` (mặc định 60% RAM ở RabbitMQ 4) hoặc đĩa dưới `disk_free_limit`, broker **chặn publisher**. Đây là backpressure ở tầng broker — publisher sẽ thấy `connection.blocked`. Ứng dụng phải xử lý sự kiện này, nếu không nó sẽ treo im lặng.

### 2.6. Thread pool và bulkhead

```java
new ThreadPoolExecutor(
    core, max,
    60L, TimeUnit.SECONDS,
    new ArrayBlockingQueue<>(100),                  // BOUNDED — bắt buộc
    new ThreadPoolExecutor.CallerRunsPolicy()        // hoặc AbortPolicy
);
```

**Chọn rejection policy:**

| Policy | Hành vi | Khi nào dùng |
|---|---|---|
| `AbortPolicy` | Ném `RejectedExecutionException` | **Mặc định tốt** — lỗi rõ ràng, client biết để retry |
| `CallerRunsPolicy` | Thread gọi tự chạy tác vụ | Tạo backpressure tự nhiên lên nguồn. Tốt cho pipeline nội bộ. **Nguy hiểm** nếu caller là thread nhận request (làm chậm cả việc nhận) |
| `DiscardPolicy` | Vứt im lặng | Chỉ cho dữ liệu thật sự bỏ được (metrics) |
| `DiscardOldestPolicy` | Vứt cái cũ nhất | Khi dữ liệu mới có giá trị hơn (giá real-time) |

**Bulkhead** (vách ngăn): tách thread pool theo downstream. Nếu bureau CIC chậm, chỉ pool gọi CIC bị cạn; pool gọi core banking vẫn hoạt động. Không có bulkhead, một downstream chậm làm cạn pool chung và **mọi thứ** dừng.

```java
Bulkhead cicBulkhead = Bulkhead.of("cic",
    BulkheadConfig.custom()
        .maxConcurrentCalls(20)          // giới hạn L trong Little's Law
        .maxWaitDuration(Duration.ofMillis(100))   // chờ tối đa rồi từ chối
        .build());
```

### 2.7. Load shedding — chủ động vứt việc

Khi quá tải, tốt hơn là **phục vụ tốt 70% request và từ chối nhanh 30%** thay vì phục vụ tệ 100%.

Chiến lược:

| Cách | Cơ chế |
|---|---|
| **Theo hàng đợi** | Queue dài > ngưỡng → trả `503` ngay |
| **Theo deadline** | Request đã ở trong hàng đợi quá lâu → vứt (nó đã hết hạn ở client rồi) |
| **Theo ưu tiên** | Giữ giao dịch thanh toán, vứt request báo cáo |
| **Adaptive concurrency** | Tự động điều chỉnh giới hạn đồng thời dựa trên latency đo được (Netflix `concurrency-limits`, thuật toán kiểu Vegas/Gradient) |

**Vứt theo deadline rẻ mà ít người dùng.** Nếu request mang deadline (bài 03) và deadline đã qua, xử lý nó là lãng phí thuần túy — và trong lúc quá tải, lãng phí là thứ giết bạn.

```java
// deadlineNanos tính tại máy này, lúc nhận request: nanoTime() + thời gian còn lại mà caller gửi sang
long left = request.deadlineNanos() - System.nanoTime();
if (left < expectedWorkNanos) {              // KHÔNG phải left < 0
    meterRegistry.counter("request.shed.expired").increment();
    throw new DeadlineExceededException();   // không tốn CPU và DB cho việc vô ích
}
```

So với **thời gian cần để làm xong**, đừng so với 0. Khi hàng đợi dài, việc được lấy ra luôn nằm sát mép hạn: vẫn "chưa quá hạn", nhưng làm xong thì đã trễ. Trong [lab](14-lab.md#lab-1-hỏng-luôn-dù-nguyên-nhân-đã-hết), điều kiện `left < 0` gần như không cứu được gì, còn chừa ra ba lần thời gian xử lý thì hệ thống hồi phục ngay.

Cũng vì lý do đó, Google SRE gợi ý đổi hàng đợi sang LIFO hoặc CoDel khi quá tải: phục vụ request mới đến, vì người gửi request cũ có lẽ đã bỏ đi.

### 2.8. Rate limiting

Khác load shedding: rate limiting là **giới hạn được thỏa thuận trước** (theo client/tenant), load shedding là **phản ứng với quá tải thực tế**. Cần cả hai.

| Thuật toán | Đặc điểm |
|---|---|
| **Token bucket** | Cho phép burst tới kích thước bucket; đơn giản; **lựa chọn mặc định** |
| **Leaky bucket** | Làm phẳng hoàn toàn, không cho burst |
| **Fixed window** | Đơn giản nhưng cho phép 2× rate ở ranh giới cửa sổ |
| **Sliding window log** | Chính xác, tốn memory |
| **Sliding window counter** | Xấp xỉ tốt, rẻ — thường dùng trong Redis |

Phân tán: dùng Redis với script Lua để atomic. Chú ý: rate limiter tập trung thêm một round-trip vào đường nóng và bản thân nó có thể trở thành điểm nghẽn. Với giới hạn thô, **local rate limiter trên mỗi pod với hạn mức = tổng/số pod** rẻ hơn nhiều, chấp nhận sai số khi số pod thay đổi.

### 2.9. Sizing connection pool — nơi hay sai nhất

**HikariCP:** công thức thường được trích dẫn `connections = ((core_count × 2) + effective_spindle_count)` cho DB. Với server 8 core, 1 đĩa: khoảng 17. Chính tài liệu HikariCP nói công thức chưa được kiểm chứng nhiều với SSD, và SSD nghiêng về **ít** kết nối hơn, không phải nhiều hơn. Coi nó là điểm bắt đầu để đo, xem [Cỡ pool](../database-internals/06-application/06-01-jdbc-va-pool.md#4-cỡ-pool).

**Trực giác quan trọng:** pool **lớn hơn** không cho throughput cao hơn nếu DB đã bão hòa. Nó chỉ **di chuyển hàng đợi** từ ứng dụng vào DB, nơi bạn không kiểm soát được và nơi mỗi connection tốn thêm memory + context switch. Với PostgreSQL, mỗi connection là một process; 500 connection là 500 process.

Điểm nghẽn thật thường không phải số connection mà là: query chậm, thiếu index, lock contention.

**Ràng buộc phải kiểm tra:**
```
tổng maxPoolSize của mọi instance ≤ max_connections của PostgreSQL - dự phòng
```
Với 20 pod × `maxPoolSize=20` = 400 connection, trong khi `max_connections=200` → các pod tranh nhau và lỗi ngẫu nhiên. Dùng **pgbouncer** (transaction pooling) nếu số pod lớn.

**`connectionTimeout` ngắn (500 ms–2 s, thay cho mặc định 30 s)** là một dạng load shedding: khi pool cạn, fail nhanh tốt hơn xếp hàng.

---

### 2.10. Metastable failure: hỏng luôn dù nguyên nhân đã hết

Mạng chập chờn mười giây. Mạng khỏe lại. Hệ thống vẫn chết, và cứ chết mãi tới khi có người tắt bớt lưu lượng. Paper *Metastable Failures in Distributed Systems* (HotOS 2021) đặt tên cho dạng sự cố này và tách nó thành ba phần:

| Phần | Ý nghĩa | Ví dụ |
|---|---|---|
| **Trạng thái dễ tổn thương** | Chạy hoàn toàn bình thường, nhưng nếu ngã thì không tự dậy được | Tải 280 req/s, database chịu 300, mỗi lỗi được thử lại một lần |
| **Tác nhân** (trigger) | Cú xô. Bao nhiêu thứ làm được việc này | Mạng đứt 10 giây, deploy, cache bị xóa |
| **Vòng tự nuôi** (sustaining effect) | Thứ giữ hệ thống nằm im | Chậm → timeout → retry → tải gấp đôi → càng chậm |

Nhóm tác giả gọi **vòng tự nuôi** là nguyên nhân gốc, không phải tác nhân. Sửa tác nhân thì lần sau có tác nhân khác.

**Số đo từ lab.** Database chịu 400 truy vấn/giây, tải 200 yêu cầu/giây, tức mới dùng một nửa. Database treo 3 giây rồi khỏe hẳn. Tải không đổi từ đầu tới cuối. Theo dõi trong 14 giây sau đó:

| Cách retry | Tải vào database | Kết quả |
|---|---|---|
| Không retry | 200/s | Hồi phục sau khoảng 4 giây |
| Một tầng, gọi tối đa 3 lần | 600/s | **0 request thành công, không tự dậy** |
| Hai tầng, 3 × 3 | 1800/s | **0 request thành công, không tự dậy** |
| Một tầng, retry tối đa 10% | 220/s | Hồi phục sau khoảng 4 giây |
| Hai tầng, bỏ việc không còn kịp làm | giảm về 200/s sau 2 giây | Hồi phục ngay |
| Hai tầng, hàng đợi tối đa 40 | giảm về 200/s sau 1 giây | Hồi phục ngay |

Hai dòng in đậm là cùng một hệ thống đang chạy ở **50% công suất** ngay trước sự cố. Dashboard CPU không cho thấy điều gì bất thường.

**Công suất thật sự** vì vậy không phải là "database chịu 400". Nó là mức tải mà từ đó hệ thống còn tự đứng dậy được, xấp xỉ `sức chứa ÷ hệ số khuếch đại lớn nhất`. Với ba lần gọi: 400 ÷ 3 ≈ 133 yêu cầu/giây. Với chín lần: 44.

**Những vòng tự nuôi khác** mà paper nêu:

- *Cache:* cache có tỉ lệ trúng 90% bị mất → database nhận gấp 10 → truy vấn timeout → không ai nạp lại được cache. Chi tiết ở [Redis: Caching patterns](../redis/08-caching-patterns.md).
- *Xử lý lỗi chậm:* đường lỗi chụp stack trace, ghi log đồng bộ, gọi DNS. Càng lỗi càng tốn máy, càng tốn máy càng lỗi.
- *Kết nối vừa dùng được ưu tiên dùng lại:* kết nối đi qua đường mạng nghẽn trả về sau cùng, nên luôn nằm trên đỉnh pool và hút thêm truy vấn vào đúng đường nghẽn đó. Lỗi này mất hơn hai năm mới giải thích được; bản vá là một dòng.

**Khi đang bị:** nguyên nhân ban đầu lúc này không quan trọng nữa. Phải giảm tải mạnh tay: tắt retry, chặn bớt request ở cửa, hoặc dừng một phần client. Rồi mở lại **từ từ**. Khởi động lại riêng database thường không giúp gì, vì đám retry vẫn đợi sẵn.

**Phòng trước:** giới hạn độ khuếch đại (retry budget, một tầng), giới hạn hàng đợi, và làm cho đường lỗi rẻ như đường thành công.

---

## 3. Ví dụ trong domain

### 3.1. Thiết kế chống cascading cho service giải ngân

```
Client ──▶ [Rate limit: 1000 rps/tenant]
        ──▶ [Tomcat: 200 thread, acceptCount=100]
        ──▶ [Load shed: queue>50 hoặc deadline hết → 503]
        ──▶ Disbursement Service
              ├─▶ [Bulkhead CIC: 20 concurrent]  ──▶ CIC
              ├─▶ [Bulkhead Bank: 50 concurrent] ──▶ Core Banking
              └─▶ [HikariCP: 20] ──▶ PostgreSQL (statement_timeout=5s)
```

Mỗi ranh giới có giới hạn tường minh. Khi Core Banking chậm, bulkhead của nó cạn ở 50 → request mới bị từ chối nhanh → thread Tomcat được giải phóng → các luồng khác (kiểm tra hồ sơ, truy vấn trạng thái) **vẫn hoạt động**.

Không có bulkhead: 200 thread Tomcat đều chờ Core Banking → service chết hoàn toàn dù chỉ một downstream có vấn đề.

### 3.2. Batch import 500k bản ghi

Sai:
```java
records.parallelStream().forEach(r -> service.process(r));  // bung ra, cạn DB pool
```

Đúng:
```java
Semaphore limiter = new Semaphore(20);          // khớp với DB pool size
try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
    for (var chunk : Lists.partition(records, 500)) {
        limiter.acquire();
        executor.submit(() -> {
            try { service.processBatch(chunk); }
            finally { limiter.release(); }
        });
    }
}
```

Điểm mấu chốt: **giới hạn đồng thời phải khớp với tài nguyên khan hiếm nhất** (thường là DB connection hoặc rate limit của đối tác), không phải với số core.

### 3.3. Cảnh báo dựa trên backpressure

Các chỉ số cho tín hiệu **sớm hơn** CPU/memory:

| Chỉ số | Ý nghĩa |
|---|---|
| `hikaricp_connections_pending` | Số thread đang chờ connection — **> 0 kéo dài là báo động** |
| `tomcat_threads_busy / max` | Tỉ lệ thread bận |
| `executor_queue_remaining_capacity` | Hàng đợi còn chỗ không |
| `kafka_consumer_records_lag_max` | Consumer có theo kịp không |
| `resilience4j_bulkhead_available_concurrent_calls` | Bulkhead sắp cạn chưa |
| `rabbitmq_queue_messages_ready` | Backlog |

CPU 60% khi mọi thread đang chờ IO là bình thường — CPU **không** phải chỉ số quá tải tốt cho service IO-bound. Các chỉ số hàng đợi thì có.

---

## 4. Trade-off

| Chiến lược | Bảo toàn công việc | Độ trễ khi quá tải | Rủi ro | Dùng khi |
|---|---|---|---|---|
| Buffer (bounded) | Có, tới giới hạn | Tăng | Vẫn có thể đầy | Burst ngắn |
| Buffer (unbounded) | Có | **Vô hạn** | **OOM** | Không bao giờ |
| Block (backpressure) | Có | Lan ngược lên nguồn | Nguồn có thể treo | Pipeline nội bộ |
| Reject (load shed) | **Không** | Thấp, ổn định | Mất request | API đối mặt người dùng |
| Drop cũ nhất | Không | Thấp | Mất dữ liệu cũ | Dữ liệu real-time |

**Quy tắc chọn:** với luồng **đồng bộ hướng người dùng**, reject nhanh. Với luồng **bất đồng bộ có broker**, để backlog nằm ở broker (nơi được thiết kế để chứa) và làm chậm consumer, không làm chậm producer.

---

## 5. Best practices

1. **Không có hàng đợi vô hạn ở bất kỳ đâu.** Kiểm tra: `ExecutorService`, `LinkedBlockingQueue`, RabbitMQ prefetch, Reactor `onBackpressureBuffer`, `WebClient` connection pool.
2. **Giới hạn đồng thời ở mọi ranh giới ra ngoài** (bulkhead), tách theo downstream.
3. **Fail fast khi cạn tài nguyên.** `connectionTimeout` ngắn, `maxWaitDuration` ngắn.
4. **Vứt request không còn kịp deadline** trước khi tốn CPU/DB cho chúng.
5. **Đặt `statement_timeout` ở PostgreSQL** — lưới an toàn không phụ thuộc code ứng dụng.
6. **Pool size dựa trên Little's Law và năng lực downstream**, không dựa vào cảm giác. Lớn hơn không phải tốt hơn.
7. **Cảnh báo trên chỉ số hàng đợi**, không chỉ CPU/memory.
8. **Với virtual thread, thêm semaphore tường minh** — thread không còn là giới hạn tự nhiên.
9. **Test với downstream chậm**, không chỉ downstream chết. Fault injection với độ trễ (toxiproxy, Istio) tìm ra nhiều lỗi hơn là kill pod.
10. **Biết công suất tự hồi phục của mình**, không chỉ công suất tối đa (mục 2.10). Test bằng cách làm downstream treo vài giây dưới tải đỉnh rồi xem hệ thống có tự dậy không.
11. **Circuit breaker + bulkhead + retry budget đi cùng nhau.** Ba thứ này giải ba vấn đề khác nhau: ngừng gọi khi hỏng, giới hạn tài nguyên, giới hạn khuếch đại.

---

## 6. Lỗi production thường gặp

**1. `Executors.newCachedThreadPool()`** — tạo thread không giới hạn. Burst → hàng nghìn thread → OOM hoặc context switch thrashing.

**2. `LinkedBlockingQueue` không capacity trong `ThreadPoolExecutor`.** Hệ quả tinh vi: pool **không bao giờ vượt `corePoolSize`**, vì `maximumPoolSize` chỉ được dùng khi queue đầy. Bạn cấu hình `max=200` nhưng thực tế luôn chạy với `core=10`, và 190 thread kia không bao giờ tồn tại.

**3. RabbitMQ prefetch không giới hạn** → OOM khi consumer khởi động với backlog lớn.

**4. Kafka listener đẩy vào executor không giới hạn** → phá backpressure của Kafka.

**5. HikariCP `maximumPoolSize=100` trên 20 pod** → 2000 connection tới PostgreSQL có `max_connections=200`. Lỗi ngẫu nhiên, khó tái hiện.

**6. Không có bulkhead** → một downstream chậm làm cạn thread pool chung → toàn service chết.

**7. Retry không có budget** → retry storm khuếch đại tải trong lúc downstream đang cố phục hồi (bài 03).

**8. Load shedding trả `500` thay vì `503`.** Client không phân biệt được "server hỏng" và "server quá tải, thử lại sau" → không có `Retry-After` → retry ngay lập tức → tệ hơn.

**9. Health check bị load shed.** Khi quá tải, `/actuator/health` cũng bị từ chối → Kubernetes giết pod → tải dồn sang pod khác → cascade. **Endpoint health phải có đường riêng, không qua hàng đợi chung.**

**10. Circuit breaker mở nhưng fallback lại gọi một downstream khác cũng đang quá tải** → chuyển vấn đề chứ không giải quyết.

---

## 7. Case production

### Slack, 04/01/2021: autoscaler gỡ máy đúng lúc cần thêm

**Bối cảnh.** Ngày làm việc đầu năm. Sau kỳ nghỉ, cache phía client đều nguội, nên mỗi người mở Slack lại kéo nhiều dữ liệu hơn bình thường. Tải nhảy từ mức thấp nhất năm lên một trong những ngày cao nhất, trong một đêm. Slack nối các mạng riêng (VPC) của mình bằng AWS Transit Gateway.

**Triệu chứng.** Sáng giờ Mỹ, lỗi tăng dần, rồi dashboard và cảnh báo mất trước. 6:57 vẫn còn 99% tin nhắn gửi được. 7:00 là đỉnh nhỏ đầu giờ do các cron job khắp nơi, và web tier bão hòa. Slack ngừng hoạt động. Khoảng 9:15 dùng lại được nhưng chậm; 10:40 mới bình thường.

**Cơ chế.** Transit Gateway không giãn kịp và làm rơi gói tin. Từ đó mọi thứ đi theo Little's Law: gọi backend lâu hơn, mỗi thread bị giữ lâu hơn.

1. Thread ngồi **chờ**, nên CPU **giảm**. Autoscaler nhìn CPU, thấy rảnh, bớt máy.
2. Ngay sau đó tín hiệu thứ hai, số thread đang bận, tăng vọt. Autoscaler quay ra thêm 1.200 máy trong 14 phút.
3. Dịch vụ cấu hình máy mới cũng đi qua mạng hỏng đó. Bị gọi dồn dập, nó chạm giới hạn số file mở của Linux và một hạn mức của AWS.
4. Máy tạo ra mà chưa cấu hình xong vẫn được tính vào trần của nhóm autoscaling. Chạm trần, không thêm được máy nào nữa.

Dashboard mất vì chúng nằm khác VPC với database của mình, tức là cũng đi qua Transit Gateway.

**Cách xử lý.** Tắt việc giảm máy, dọn máy hỏng, sửa dịch vụ cấu hình. Load balancer có *panic mode*: khi quá nhiều máy bị báo là hỏng thì bỏ qua health check và chia đều cho tất cả. Cùng với retry và circuit breaker, nó kéo Slack trở lại. AWS tăng công suất Transit Gateway bằng tay.

**Áp vào hệ thống của bạn.** Với service chủ yếu chờ I/O, CPU thấp có thể nghĩa là *đang chết*. Đừng để HPA chỉ nhìn CPU, và đừng cho nó bớt máy vội:

```yaml
spec:
  metrics:
    - type: Resource
      resource: { name: cpu, target: { type: Utilization, averageUtilization: 60 } }
    - type: Pods
      pods:
        metric: { name: tomcat_threads_busy_ratio }      # metric tự định nghĩa, cần adapter
        target: { type: AverageValue, averageValue: "600m" }
  behavior:
    scaleDown:
      stabilizationWindowSeconds: 600
      policies: [{ type: Percent, value: 10, periodSeconds: 60 }]
```

HPA lấy số **lớn nhất** trong các metric, nên thêm metric thứ hai là chặn được bước 1. Chặn bước 3 thì cần test: ra lệnh tăng gấp đôi số pod một lần và xem registry, config server, database có chịu được không.

Cảnh báo cho đúng dấu hiệu "chờ": CPU giảm **trong khi** thread bận tăng.

**Giới hạn.** Slack không mô tả vụ này là metastable: khi mạng được sửa, mọi thứ trở lại. Phần giống là các cơ chế tự động đẩy tình hình xấu thêm.

**Case liên quan.** Một ví dụ metastable thật: hệ quản lý máy chủ của EC2 kẹt trong quá tải sau khi DynamoDB đã sống lại, [bài 03, mục 7.1](03-failure-modes.md#71-aws-dynamodb-1920102025-kiểm-tra-xong-rồi-mới-ghi).

---

## 8. Câu hỏi Senior / Architect

**Q1. Backpressure là gì và vì sao cần?**
Cơ chế lan tín hiệu quá tải ngược về nguồn. Cần vì không có nó, hệ thống chỉ còn hai lựa chọn: buffer vô hạn (OOM, latency vô hạn) hoặc mất dữ liệu im lặng. Nêu được ba lựa chọn (buffer/drop/block) và việc phải chọn tường minh là dấu hiệu hiểu sâu.

**Q2. Little's Law áp dụng thế nào vào sizing?**
`L = λ × W`. Từ throughput mục tiêu và latency đo được, tính số đồng thời cần thiết. Và ngược lại: khi W tăng do downstream chậm, λ giảm với cùng L — đây là cơ chế của cascading failure.

**Q3. Tăng thread pool có tăng throughput không?**
Không, nếu điểm nghẽn ở downstream. Nó chỉ chuyển hàng đợi từ chỗ bạn kiểm soát được sang chỗ bạn không kiểm soát được, và tăng chi phí context switch. Throughput bị giới hạn bởi tài nguyên khan hiếm nhất trong chuỗi.

**Q4. Downstream chậm 10×. Điều gì xảy ra và bạn chuẩn bị thế nào?**
Theo Little's Law, throughput giảm 10× với cùng số thread. Thread bị giữ, pool cạn, cascade lên các tầng trên. Chuẩn bị: bulkhead giới hạn đồng thời cho downstream đó, timeout đúng, circuit breaker, load shedding, và **fallback có thiết kế** (chuyển sang luồng thủ công, xếp hàng xử lý sau).

**Q5. Load shedding và rate limiting khác nhau thế nào?**
Rate limiting là giới hạn thỏa thuận trước theo client (công bằng, chống lạm dụng). Load shedding là phản ứng động với quá tải thực tế (bảo vệ hệ thống). Cần cả hai: rate limit không cứu bạn khi tổng tải hợp lệ vượt năng lực.

**Q6. Virtual thread có làm backpressure dễ hơn không?**
Ngược lại — nó gỡ bỏ giới hạn số thread, mà giới hạn đó vốn đang vô tình đóng vai trò backpressure. Với virtual thread, bạn **bắt buộc** phải thêm semaphore hoặc bulkhead tường minh, nếu không bạn sẽ làm sập downstream một cách hiệu quả hơn trước.

**Q7. Bạn giám sát quá tải bằng chỉ số nào?**
Không phải CPU (service IO-bound có CPU thấp khi đang chết). Dùng: độ dài hàng đợi, số thread chờ connection (`hikaricp_connections_pending`), consumer lag, tỉ lệ bulkhead cạn, tỉ lệ request bị shed, và latency p99 so với p50 (khoảng cách giãn ra là dấu hiệu hàng đợi đang hình thành).

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Slack, [Slack's Outage on January 4th 2021](https://slack.engineering/slacks-outage-on-january-4th-2021/)
- Nathan Bronson và cộng sự, [Metastable Failures in Distributed Systems](https://sigops.org/s/conferences/hotos/2021/papers/hotos21-s11-bronson.pdf), HotOS 2021
- Google SRE, [Addressing Cascading Failures](https://sre.google/sre-book/addressing-cascading-failures/)
- AWS Builders' Library, [Timeouts, retries, and backoff with jitter](https://aws.amazon.com/builders-library/timeouts-retries-and-backoff-with-jitter/)
- HikariCP, [About Pool Sizing](https://github.com/brettwooldridge/HikariCP/wiki/About-Pool-Sizing)
- RabbitMQ, [Memory Threshold and Limit](https://www.rabbitmq.com/docs/memory) · Spring AMQP, [Container Configuration](https://docs.spring.io/spring-amqp/reference/amqp/containerAttributes.html)
- Kubernetes, [Horizontal Pod Autoscaling](https://kubernetes.io/docs/tasks/run-application/horizontal-pod-autoscale/)

---

**Tiếp theo:** [`12-case-study-payment-timeout.md`](./12-case-study-payment-timeout.md) — nơi mọi thứ hội tụ.
