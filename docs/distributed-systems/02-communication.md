# 02 — Communication: TCP, HTTP, gRPC, WebSocket, Kafka, RabbitMQ

!!! info "Phiên bản"
    Đã rà lại ngày 2026-12-29 theo các tài liệu gốc ghi ở cuối bài. Giá trị mặc định lấy từ Spring Boot 4, HikariCP, Lettuce, RabbitMQ 4 và Kafka 4.4.

## 1. Khái niệm

### 1.1. Đừng so sánh theo "công nghệ", so sánh theo trục bảo đảm

Câu hỏi "nên dùng gRPC hay Kafka" là câu hỏi sai. Đúng hơn: *tôi cần bảo đảm gì?* Sáu trục quyết định:

| Trục | Câu hỏi | Vì sao quan trọng |
|---|---|---|
| **Coupling thời gian** | Bên nhận có cần sống cùng lúc với bên gửi không? | Quyết định availability của toàn luồng |
| **Delivery semantics** | At-most-once / at-least-once / effectively-once | Quyết định có cần idempotency không |
| **Ordering** | Có bảo toàn thứ tự không, trong phạm vi nào | Quyết định có thể xử lý song song không |
| **Backpressure** | Bên nhận chậm thì điều gì xảy ra | Quyết định hệ thống sập kiểu nào khi quá tải |
| **Failure visibility** | Bên gửi biết được kết quả không | Quyết định có in-doubt state không |
| **Replay** | Đọc lại lịch sử được không | Quyết định khả năng khôi phục và onboard consumer mới |

### 1.2. Phân loại gốc

```
Đồng bộ, request/response          Bất đồng bộ, message
├── TCP (raw)                      ├── Kafka (log, pull, replay)
├── HTTP/1.1, HTTP/2, HTTP/3       └── RabbitMQ (broker queue, push, ack)
├── gRPC (trên HTTP/2)
└── WebSocket (song công, có state)
```

Ranh giới thật không nằm ở "sync vs async" mà ở **temporal coupling**: HTTP đòi hỏi bên nhận sống *ngay lúc này*; Kafka/RabbitMQ thì không. Đó là khác biệt kiến trúc quan trọng nhất, mọi thứ còn lại là chi tiết.

---

## 2. Cơ chế hoạt động

### 2.1. TCP — và ảo giác về độ tin cậy

TCP đảm bảo: byte stream **có thứ tự**, **không mất**, **không trùng** — **với điều kiện kết nối còn sống**. Vế điều kiện này là nơi mọi vấn đề nằm.

**Những gì TCP KHÔNG đảm bảo:**

- **`write()` thành công ≠ bên kia đã nhận.** Nó chỉ có nghĩa dữ liệu đã vào socket send buffer của kernel. Có thể bên kia đã chết.
- **ACK ở tầng TCP ≠ ứng dụng đã xử lý.** Kernel ACK khi dữ liệu vào receive buffer. Nếu process crash trước khi `read()`, dữ liệu mất mà bên gửi tưởng đã tới. → **Đây là lý do vì sao mọi protocol nghiêm túc đều cần application-level ACK.**
- **Half-open connection.** Bên kia bị mất điện / bị firewall drop state. Bên này không nhận được FIN hay RST. Socket vẫn `ESTABLISHED` **vô thời hạn**. Chỉ khi bạn gửi dữ liệu mới phát hiện (sau khi retransmit hết, thường 15 phút với default `tcp_retries2=15`).

**Hệ quả vận hành cực kỳ thực tế:** connection pool (HikariCP, Lettuce, HTTP client) giữ các kết nối idle. Nếu NAT gateway/firewall của bank có idle timeout 5 phút và **silently drop** state, các kết nối trong pool trở thành zombie. Request đầu tiên dùng lại chúng sẽ treo cho tới khi TCP retransmit hết.

*Chữa:*

- `keepaliveTime` của pool < idle timeout của firewall. HikariCP mặc định 2 phút, và chỉ ping kết nối đang rảnh. Đây là tham số đúng cho việc này
- `maxLifetime` (mặc định 30 phút) giới hạn tuổi kết nối, không giữ kết nối rảnh sống. Chỉ cần hạ nó khi bên kia cắt theo **tuổi** kết nối
- Bật TCP keepalive với `tcp_keepalive_time` ngắn (Linux mặc định 7200s = 2 giờ, vô dụng)
- Tốt nhất: **application-level heartbeat** + **socket read timeout** tường minh. Không bao giờ để một socket không có `SO_TIMEOUT`.

**Vài chi tiết đáng nhớ:**

- **Nagle + delayed ACK**: hai thuật toán này tương tác xấu, gây độ trễ ~40 ms cho request nhỏ. Đặt `TCP_NODELAY` — đa số client Java hiện đại đã bật, nhưng đáng kiểm tra.
- **`TIME_WAIT`**: bên đóng chủ động giữ socket 2×MSL (60s Linux). Client gọi nhiều, không dùng keep-alive → cạn ephemeral port. Triệu chứng: `Cannot assign requested address`.
- **RST vs FIN**: `Connection reset by peer` nghĩa là bên kia gửi RST — thường do process chết đột ngột, hoặc LB đóng kết nối, hoặc gửi vào socket đã đóng. Khác hẳn `Connection refused` (không ai listen) và `timeout` (không có phản hồi gì).

### 2.2. HTTP/1.1 → HTTP/2 → HTTP/3

| | HTTP/1.1 | HTTP/2 | HTTP/3 |
|---|---|---|---|
| Transport | TCP | TCP | QUIC (UDP) |
| Multiplexing | Không (pipelining thất bại thực tế) | Có, nhiều stream / 1 TCP conn | Có, không HOL blocking ở transport |
| HOL blocking | Ở tầng ứng dụng | **Vẫn còn ở tầng TCP** (1 packet mất → chặn mọi stream) | Không |
| Header | Text, lặp lại | HPACK nén | QPACK |
| Server push | Không | Có (đã bị deprecate thực tế) | — |
| Flow control | Chỉ TCP | **Có per-stream** | Có |

**Điểm quan trọng cho kiến trúc:** HTTP/2 dùng **một kết nối TCP dài** cho nhiều request. Điều này phá vỡ load balancing ở tầng 4.

Trong Kubernetes: `ClusterIP` service làm load balancing bằng iptables/IPVS **ở mức kết nối**, không phải mức request. Với HTTP/1.1 + connection pool, mỗi kết nối đi tới một pod ngẫu nhiên → phân bố tạm ổn. Với HTTP/2 hoặc gRPC, client mở **một** kết nối và bơm mọi request qua đó → **toàn bộ tải đổ vào một pod**. Scale out không có tác dụng.

*Chữa:*

- Dùng L7 proxy (Envoy / Istio / Linkerd) làm load balancing theo request
- Hoặc client-side LB với headless service + DNS resolve tất cả pod IP (gRPC `round_robin` policy + `dns:///`)
- Hoặc ép `maxConnectionAge` phía server (gRPC `MAX_CONNECTION_AGE`) để buộc client kết nối lại định kỳ → phân bố lại

**Về semantics HTTP:** `GET`, `PUT`, `DELETE`, `HEAD` được đặc tả là **idempotent**; `POST` thì không. Điều này có hệ quả thật: HTTP client và proxy được phép **tự động retry** các method idempotent. Nếu bạn viết một `PUT` không thực sự idempotent, bạn sẽ có lỗi mà không ai retry tường minh cả. Ngược lại, nếu API tạo giao dịch của bạn là `POST` (đúng), thì **không client nào được phép tự retry** — bạn phải thiết kế idempotency key (bài 04).

### 2.3. gRPC

Chạy trên HTTP/2 + Protobuf. Điểm mạnh thật sự không phải "nhanh hơn JSON" (khác biệt thường nhỏ so với chi phí mạng và DB), mà là:

1. **Contract-first + code generation** — schema là nguồn sự thật, khó lệch giữa các team.
2. **Deadline propagation.** Đây là tính năng bị đánh giá thấp nhất. Client đặt deadline; deadline đó được **truyền tự động** xuống mọi hop. Service ở giữa biết còn bao nhiêu thời gian, có thể hủy sớm thay vì làm việc vô ích. Với HTTP thuần bạn phải tự cài (truyền header `X-Deadline` và tự trừ). Đây là nền tảng của **timeout budget** (bài 03).
3. **Streaming** bốn chiều (unary, server-stream, client-stream, bidi).

**Điểm yếu:**

- Khó debug (binary), cần `grpcurl`/reflection
- Load balancing như đã nói ở trên
- Khó đi qua các tầng hạ tầng cũ (một số WAF, API gateway của bank không hỗ trợ HTTP/2 trailer)
- Backward compatibility của protobuf dễ, nhưng dễ bị làm sai (đổi ý nghĩa field mà giữ tag number)

**Trong hệ thống ngân hàng thực tế:** giao tiếp với core banking thường bị ép về SOAP/XML hoặc ISO 8583, không phải bạn chọn. gRPC dùng nội bộ giữa các microservice của bạn.

### 2.4. WebSocket

Song công, có trạng thái, chạy trên một kết nối TCP đã upgrade.

**Chi phí kiến trúc thường bị bỏ qua:** WebSocket biến service **stateless thành stateful**. Hệ quả:

- Cần sticky session hoặc một registry ánh xạ user → pod
- Rolling deployment ngắt toàn bộ kết nối → client phải reconnect với backoff + jitter, nếu không sẽ có **thundering herd** khi deploy
- Broadcast tới user cần một pub/sub layer (Redis pub/sub, Kafka) để pod đang giữ kết nối nhận được message
- Mỗi kết nối tốn file descriptor + memory buffer; 100k kết nối cần tuning `ulimit`, `somaxconn`, heap

Dùng khi: thực sự cần server→client push với độ trễ thấp (thông báo giao dịch realtime, chat CSKH). Không dùng khi: SSE hoặc polling là đủ. SSE (Server-Sent Events) đơn giản hơn nhiều nếu chỉ cần một chiều.

### 2.5. Kafka

**Bản chất:** không phải message queue. Là **distributed append-only log có phân vùng, được replicate**. Khác biệt cốt lõi so với queue truyền thống:

| | Queue (RabbitMQ) | Log (Kafka) |
|---|---|---|
| Message sau khi đọc | Bị xóa khỏi queue | **Vẫn còn**, tới hết retention |
| Vị trí đọc | Broker giữ | **Consumer giữ** (offset) |
| Thêm consumer mới | Chia sẻ cùng message | Đọc lại từ đầu được |
| Ordering | Yếu khi nhiều consumer | Chặt trong một partition |
| Mô hình | Push | Pull |

**Cơ chế then chốt:**

- **Partition = đơn vị song song và đơn vị ordering.** Số consumer hữu ích trong một group ≤ số partition. Ordering chỉ trong partition.
- **ISR (In-Sync Replicas)**: tập replica đang bắt kịp leader. `acks=all` nghĩa là chờ **tất cả ISR**, không phải tất cả replica. Nếu ISR co lại còn 1 (các follower tụt lại), `acks=all` chỉ còn bằng `acks=1` → **mất dữ liệu âm thầm khi leader chết**. Vì thế **bắt buộc** đặt `min.insync.replicas=2` (với RF=3). Đây là cấu hình bị bỏ sót nhiều nhất trong các cụm Kafka production.
- **Idempotent producer** (`enable.idempotence=true`): producer gắn PID + sequence number, broker khử trùng lặp do retry ở tầng mạng. Chỉ khử trong phạm vi một session producer và một partition.
- **Transaction** (`transactional.id`): cho phép ghi atomic vào nhiều partition + commit offset trong cùng transaction ⇒ "exactly-once semantics" cho luồng **Kafka → xử lý → Kafka**.

**Về "exactly-once" — điểm ngành còn tranh cãi:** Kafka EOS là thật *trong phạm vi Kafka*. Nhưng nếu consumer ghi vào PostgreSQL rồi commit offset vào Kafka, đó là hai hệ thống khác nhau ⇒ **không có atomicity** ⇒ vẫn at-least-once ⇒ **vẫn phải idempotent**. Cách duy nhất để có exactly-once end-to-end thực sự là lưu offset **cùng transaction** với dữ liệu trong DB đích (kỹ thuật này gọi là *consumer-managed offset*, khả thi nhưng ít người làm). Quan điểm tôi cho là đúng: **đừng thiết kế dựa trên exactly-once; thiết kế at-least-once + idempotent**.

**Rebalance** — nguồn sự cố phổ biến: consumer xử lý lâu hơn `max.poll.interval.ms` (mặc định 5 phút) → bị coi là chết → rebalance → partition chuyển đi → khi consumer cũ commit thì bị từ chối → duplicate. Với `eager` rebalance protocol, **toàn bộ** consumer dừng (stop-the-world). `CooperativeStickyAssignor` giảm bớt; giao thức mới (`group.protocol=consumer`) chuyển việc phân công sang broker, xem [Rebalance](../kafka/09-rebalance-protocol.md).

### 2.6. RabbitMQ

**Bản chất:** broker định tuyến message với mô hình exchange → binding → queue. Trí tuệ nằm ở broker, khác Kafka (trí tuệ nằm ở consumer).

**Điểm mạnh thật sự:**

- **Routing linh hoạt**: topic exchange, header exchange, fanout — thay đổi topology mà không đụng code producer
- **Per-message ack và redelivery**: nack một message cụ thể, những message khác vẫn chạy. Consumer group của Kafka không làm được vì offset là tuyến tính; từ Kafka 4 có thêm [share group](../kafka/14-share-groups.md) cho nhu cầu này
- **Delayed message** (plugin) và **DLX (Dead Letter Exchange)** — làm retry với backoff rất tự nhiên
- **Priority queue**

**Điểm yếu:**

- Throughput thấp hơn Kafka một bậc (queue phải giữ state từng message)
- Hợp với queue ngắn. Backlog dài thì message nằm trên đĩa, và mọi việc nặng dần: khởi động lại, đồng bộ bản sao, dọn hàng
- Không replay
- Classic queue không có bản sao. Dữ liệu quan trọng phải dùng **Quorum Queue** (dựa trên Raft). Mirrored queue bị công bố deprecated năm 2021 và **bị gỡ hẳn ở RabbitMQ 4.0**; xem [Các loại queue](../rabbitmq-deep-dive/03-queue-types.md).

**`prefetch` (QoS)** là tham số quan trọng nhất: số message broker đẩy trước cho một consumer chưa ack. Bản thân giao thức cho phép không giới hạn, và nhiều client để vậy: broker đẩy cả backlog vào bộ nhớ consumer → **OOM**. Spring AMQP đặt sẵn 250 cho mỗi consumer. Con số đó hợp với message nhỏ, xử lý nhanh; việc nặng thì hạ xuống bằng số thread xử lý × 1–2. Đây chính là backpressure (bài 11).

---

## 3. Ví dụ: chọn kênh trong hệ thống cho vay

| Luồng | Kênh | Lý do |
|---|---|---|
| LOS → Credit Engine (chấm điểm) | **gRPC/HTTP đồng bộ**, timeout 3s | Cần kết quả để tiếp tục luồng; user đang chờ |
| LOS → Bank (giải ngân) | **HTTP đồng bộ + idempotency key + query API** | Bên ngoài áp đặt; phải xử lý in-doubt (bài 12) |
| Loan → CRM (khách mới) | **Kafka** | Tách coupling; CRM sập không được chặn giải ngân |
| Loan → Notification | **Kafka** hoặc RabbitMQ | Không critical; chấp nhận trễ |
| Retry gọi bureau (PCB/CIC) với backoff tăng dần | **RabbitMQ + DLX delay** hoặc Kafka retry topic theo tầng | Cần delay theo message, RabbitMQ tự nhiên hơn |
| Đẩy sự kiện giao dịch cho web CSKH | **WebSocket/SSE** trên nền Kafka consumer | Cần push realtime |
| Đồng bộ dữ liệu sang data warehouse | **Kafka (CDC/Debezium)** | Cần replay và không đụng vào service |

**Một nguyên tắc tôi cho là quan trọng:** *dùng đồng bộ khi bên gọi cần kết quả để ra quyết định ngay; dùng bất đồng bộ khi bên gọi chỉ cần thông báo rằng chuyện gì đó đã xảy ra.* Nếu một luồng đồng bộ có 5 hop, availability của nó là tích của 5 con số — 5 service 99.9% cho ra 99.5%, tức 3.6 giờ downtime/tháng.

---

## 4. Trade-off tổng hợp

| Tiêu chí | HTTP/1.1 | gRPC | Kafka | RabbitMQ | WebSocket |
|---|---|---|---|---|---|
| Temporal coupling | Chặt | Chặt | **Lỏng** | **Lỏng** | Chặt |
| Delivery | at-most-once (trừ khi tự retry) | như HTTP | **at-least-once** | at-least-once (với ack) | at-most-once |
| Ordering | Không | Trong stream | **Trong partition** | Trong queue, yếu khi nhiều consumer | Trong kết nối |
| Backpressure | Không (chỉ TCP) | **Có, per-stream** | Có (pull) | Có (prefetch) | Yếu |
| Replay | Không | Không | **Có** | Không | Không |
| Throughput | Trung bình | Cao | **Rất cao** | Trung bình | Cao |
| Latency p50 | Thấp | Thấp | Trung bình | Thấp | **Rất thấp** |
| Độ phức tạp vận hành | Thấp | Trung bình | **Cao** | Trung bình | Trung bình |
| Failure visibility với caller | Có (nhưng timeout = unknown) | Có | Không (fire-and-forget) | Có publisher confirm | Có |

---

## 5. Best practices

- **Mọi cuộc gọi mạng phải có timeout tường minh.** Không có ngoại lệ. Nhiều mặc định là *vô hạn* hoặc quá dài: `socketTimeout` của pgjdbc là 0 (chờ mãi), lệnh Lettuce chờ 60 giây. Với HTTP client của Spring Boot 4, đặt chung bằng `spring.http.clients.connect-timeout` và `spring.http.clients.read-timeout`. Một timeout thiếu ở tầng sâu sẽ làm cạn thread pool ở tầng trên.
- **Timeout phải giảm dần theo độ sâu** (timeout budget). Nếu API gateway timeout 5s, service tầng 2 phải < 5s, tầng 3 < tầng 2. Ngược lại là lãng phí: tầng dưới vẫn làm việc cho một request đã bị bỏ.
- **Với Kafka:** `acks=all` + `min.insync.replicas=2` + `enable.idempotence=true` + `max.in.flight.requests.per.connection<=5`. Ba tham số phía producer đã là mặc định từ Kafka 3.0; phần dễ quên là `min.insync.replicas`, mặc định vẫn là 1.
- **Với RabbitMQ:** quorum queue + publisher confirm + manual ack + prefetch giới hạn + DLQ có alert.
- **Không dùng message broker làm RPC.** Reply-to queue với correlation ID là anti-pattern trong đa số trường hợp: bạn nhận đủ độ phức tạp của async nhưng vẫn giữ nguyên coupling của sync.
- **Đặt `keepaliveTime` của pool ngắn hơn idle timeout của mọi thiết bị mạng trên đường đi**, kể cả load balancer (AWS NLB mặc định 350 giây cho luồng TCP, chỉnh được) và firewall của đối tác.
- **Contract versioning:** với protobuf, không bao giờ tái sử dụng field number; đánh dấu `reserved`. Với JSON, thêm field là tương thích, xóa/đổi ý nghĩa thì không.

---

## 6. Lỗi production thường gặp

**1. gRPC + Kubernetes ClusterIP → một pod nhận 100% tải.** Đã mô tả ở 2.2. Triệu chứng: HPA scale lên 10 pod nhưng CPU chỉ một pod cao.

**2. Không có timeout ở JDBC.** `socketTimeout` không set. DB bị treo do lock → connection không bao giờ trả về pool → HikariCP cạn → toàn bộ service treo → cascading failure lên các service gọi tới. Một sự cố DB cục bộ trở thành sự cố toàn hệ thống.

**3. Retry ở nhiều tầng nhân lên.** Gateway retry 3 lần, service A retry 3 lần, HTTP client retry 3 lần → **27 request** tới hệ thống đang quá tải. Retry storm là cách phổ biến nhất để biến một sự cố nhỏ thành outage. *Chữa:* retry chỉ ở **một tầng**, cộng retry budget (Envoy mặc định 20%: số retry đang chạy so với số request đang chạy và đang chờ) + circuit breaker.

**4. Kafka consumer lag tăng vô hạn do một message độc.** Trường hợp kinh điển là record **không giải mã được**: lỗi nổ trong `poll()`, trước khi tới listener, nên cứ lặp lại mãi. *Chữa:* bọc bằng `ErrorHandlingDeserializer`. Lỗi trong listener thì `DefaultErrorHandler` đã giới hạn số lần thử, nhưng mặc định hết lượt là **bỏ qua record và chỉ ghi log**; thêm `DeadLetterPublishingRecoverer` để giữ lại. Chi tiết ở [Consumer side](../kafka/04-consumer-side.md).

**5. RabbitMQ prefetch không hợp với cỡ message.** Client không đặt giới hạn thì nhận cả backlog. Với Spring AMQP, 250 message × 5 MB × 8 consumer đã là 10 GB.

**6. Nhầm "message đã gửi" với "message đã xử lý".** `kafkaTemplate.send()` trả về `CompletableFuture`; nếu không chờ và không xử lý callback, bạn không biết gì cả. Với `acks=0` thì càng không.

**7. Header `Content-Length` vs `Transfer-Encoding: chunked` không khớp giữa các proxy → request smuggling.** Vấn đề an ninh, nhưng cũng gây lỗi kỳ lạ ở các API gateway cũ của bank.

---

## 7. Case production

Bài này là bản đồ các kênh, nên case nằm ở bài của từng kênh. Tôi chưa tìm được postmortem công khai, có nguồn rõ, về hai lỗi ở 6.1 (gRPC dồn vào một pod) và 6.2 (JDBC thiếu timeout), dù cả hai suy ra được trực tiếp từ cơ chế.

| Bài học | Case |
|---|---|
| Mỗi máy mở kết nối và thread tới mọi máy khác thì không lớn mãi được | [AWS Kinesis, 11/2020](10-partitioning.md#7-case-production) |
| Mạng chập chờn mà không đứt | [Cloudflare, 11/2020](06-leader-election.md#7-case-production) |
| Mạng trễ kéo sập web tier | [Slack, 01/2021](11-backpressure.md#7-case-production) |
| Gửi vào Kafka hỏng thì làm gì | [Producer side](../kafka/02-producer-side.md) |

**Tự kiểm trên hệ thống của bạn.** Liệt kê mọi client đi ra ngoài và ghi cạnh nó bốn con số: connect timeout, read timeout, pool acquire timeout, idle timeout của thiết bị mạng ở giữa. Ô nào trống là một sự cố đang chờ.

Với gRPC qua `ClusterIP`, so số request giữa các pod:

```promql
max(rate(grpc_server_handled_total[5m])) / avg(rate(grpc_server_handled_total[5m]))
```

Tỉ lệ xấp xỉ số pod nghĩa là một pod đang gánh hết. Tên metric tùy thư viện bạn dùng.

---

## 8. Câu hỏi Senior / Architect

**Q1. TCP đảm bảo không mất dữ liệu, vậy tại sao ứng dụng vẫn cần ACK riêng?**
Vì TCP ACK là của **kernel**, không phải của **ứng dụng**. Dữ liệu có thể nằm trong receive buffer khi process crash. Ngoài ra TCP không nói gì về việc ứng dụng có xử lý thành công hay không. Mọi giao thức có ý nghĩa nghiệp vụ đều cần ACK ở tầng ứng dụng — đó chính là lý do Kafka có offset commit và RabbitMQ có consumer ack.

**Q2. Vì sao HTTP/2 giải quyết HOL blocking nhưng vẫn còn HOL blocking?**
HTTP/2 giải quyết ở tầng ứng dụng (nhiều stream logic trên một kết nối) nhưng tất cả vẫn chạy trên **một** TCP stream. Một packet mất → TCP giữ lại mọi byte sau nó cho tới khi retransmit xong → mọi stream bị chặn. HTTP/3 chuyển sang QUIC, mỗi stream có kiểm soát mất gói riêng.

**Q3. Kafka có exactly-once không?**
Có, trong phạm vi Kafka-to-Kafka với transaction. Không, khi có side effect ra ngoài Kafka (DB, HTTP call). Câu trả lời của architect: *"Tôi thiết kế at-least-once và làm cho consumer idempotent; EOS của Kafka là tối ưu hóa, không phải nền tảng."*

**Q4. Khi nào chọn RabbitMQ thay vì Kafka?**
Khi cần: routing phức tạp thay đổi thường xuyên, per-message retry/delay, priority, queue ngắn nhiều loại, số consumer lớn hơn số partition khả thi, hoặc team nhỏ không muốn vận hành Kafka. Kafka thắng khi cần: throughput rất cao, replay, ordering theo key, nhiều consumer group độc lập, event sourcing.

**Q5. Tại sao `acks=all` vẫn có thể mất dữ liệu?**
Vì `all` nghĩa là "tất cả replica **đang trong ISR**". Nếu follower tụt lại và bị loại khỏi ISR, ISR có thể co về 1 (chính leader). Lúc đó `acks=all` = `acks=1`. Leader chết → mất. `min.insync.replicas=2` khiến producer nhận lỗi thay vì mất dữ liệu âm thầm — chuyển từ *silent data loss* sang *loud unavailability*, đúng hướng cho hệ tài chính.

**Q6. Một luồng nghiệp vụ đi qua 6 service đồng bộ. Vấn đề gì?**
(a) Availability nhân dồn. (b) Latency cộng dồn, và xác suất gặp *ít nhất một* hop chậm tăng theo số hop: 6 hop, mỗi hop 1% chậm, thì khoảng 6% request gặp chậm. Đừng cộng các p99 lại; hãy đo p99 của cả luồng. (c) Timeout budget khó quản. (d) Một service chậm làm cạn thread pool của toàn chuỗi. (e) Không thể triển khai độc lập thật sự. Hướng chữa: cắt luồng thành phần đồng bộ tối thiểu (những gì user thực sự cần chờ) + phần bất đồng bộ (event), thêm bulkhead và circuit breaker ở mỗi ranh giới.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- HikariCP, [README](https://github.com/brettwooldridge/HikariCP) (`keepaliveTime`, `maxLifetime`, `connectionTimeout`)
- AWS, [Update the TCP idle timeout for your Network Load Balancer](https://docs.aws.amazon.com/elasticloadbalancing/latest/network/update-idle-timeout.html)
- Lettuce, [RedisURI.java](https://github.com/redis/lettuce/blob/main/src/main/java/io/lettuce/core/RedisURI.java) (`DEFAULT_TIMEOUT = 60`)
- Spring AMQP, [Message Listener Container Configuration](https://docs.spring.io/spring-amqp/reference/amqp/containerAttributes.html) (`prefetchCount`)
- RabbitMQ, [Quorum Queues](https://www.rabbitmq.com/docs/quorum-queues), [Consumer Prefetch](https://www.rabbitmq.com/docs/consumer-prefetch)
- Envoy, [Circuit breaker, RetryBudget](https://www.envoyproxy.io/docs/envoy/latest/api-v3/config/cluster/v3/circuit_breaker.proto)
- Spring Boot, [Common Application Properties](https://docs.spring.io/spring-boot/appendix/application-properties/index.html)

---

**Tiếp theo:** [`03-failure-modes.md`](./03-failure-modes.md) — bản chất thất bại trong hệ phân tán.
