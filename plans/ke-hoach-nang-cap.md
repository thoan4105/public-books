# Kế hoạch nâng cấp tài liệu: gắn kiến thức với hệ thống production thật

Lập ngày 2026-12-27. Phạm vi: 9 bộ trong `docs/`.

## 1. Kết quả rà soát

| Bộ | Nguồn dẫn | Case công ty thật | Khoảng trống chính | Ưu tiên |
|---|---|---|---|---|
| kafka | **0 link** | Gần như không | Viết theo Kafka 3.x: không có KIP-848, share group, Kafka 4, tiered storage | 1 |
| database-internals | **0 link** | Không | Tầng 2–6 mới là dàn ý; MultiXact và subtransaction chỉ được nhắc ở 1 file | 2 |
| distributed-systems | **0 link** | Chỉ nhắc tên | Thiếu metastable failure, control plane/data plane, static stability, Jepsen | 3 |
| redis | **0 link** | Không | "12 sự cố kinh điển" không dẫn sự cố thật nào; Redis 8 và Valkey mới được nhắc ở README | 4 |
| base-os | **0 link** | Không | Thiếu fsyncgate, cpuset, `cpu.max.burst`, JEP 491 | 5 |
| rabbitmq-deep-dive | 126 link ở phụ lục | Không | Cơ chế tốt, thiếu sự cố thật và phương án "dùng Postgres làm queue" | 6 |
| event-driven-ddd | 113 link ở phụ lục | Gần như không | Chỉ có case hư cấu *Ăn Liền* | 7 |
| clean-architecture-solution | 78 link ở phụ lục | Có Shopify | Chỉ có một công ty; case study là phòng khám hư cấu | 8 |
| design-patterns-first-principles | 47 link ở phụ lục | Không | Không đọc code thật của Netty, Resilience4j; case study hư cấu | 9 |

Hai kết luận:

- Phần giải thích cơ chế đã tốt. Thiếu nhất là **bằng chứng**: nguồn để kiểm chứng và sự cố thật cho thấy cơ chế đó gây hậu quả gì.
- Năm bộ không có nguồn cần được đối chiếu lại từng con số trong lúc thêm case. Lần rà trước đã phát hiện lỗi tính toán và sai phiên bản ở chính nhóm này.

## 2. Khuôn mẫu cho mỗi bài

Giữ cấu trúc hiện có, thêm ba phần:

1. **Mở bài bằng tình huống thật** (3–5 câu): hệ thống nào, triệu chứng gì. Chưa giải thích nguyên nhân.
2. **Mục "Case production"** theo khung cố định:

   | Mục | Nội dung |
   |---|---|
   | Bối cảnh | Công ty, thời điểm, quy mô (chỉ ghi số có trong nguồn) |
   | Triệu chứng | Thứ người trực nhìn thấy đầu tiên |
   | Cơ chế | Nối về đúng mục lý thuyết trong bài |
   | Cách xử lý | Họ đã sửa gì, đánh đổi gì |
   | Áp vào hệ thống của bạn | Cấu hình, metric hoặc truy vấn kiểm tra trên Java/Spring |
   | Giới hạn | Phiên bản cũ, bối cảnh khác, điểm còn tranh cãi |

3. **Nguồn tham khảo** ở cuối bài, kèm ngày truy cập.

Mỗi case có **một bài chính**. Bài khác chỉ dẫn link sang, không kể lại.

### Quy tắc chọn nguồn

| Hạng | Loại | Cách dùng |
|---|---|---|
| A | Postmortem chính thức, blog kỹ thuật của chính công ty, tài liệu chính thức, paper | Dùng làm case và dẫn số liệu |
| B | Khoá học đại học, sách, blog của tác giả có uy tín | Dùng cho lý thuyết và bài lab |
| C | Stack Overflow, Hacker News, Viblo | Chỉ dùng để biết người đọc hay vướng ở đâu |
| Loại | Bài "war story" không rõ tác giả hoặc công ty, nội dung sinh bằng AI | Không dùng |

Lúc khảo sát có khá nhiều bài hạng "Loại" (ví dụ "Black Friday Redis OOM" trên DEV, các trang postmortem do công cụ AI tạo), nên bước lọc này là bắt buộc.

Ký hiệu ở phần sau: ✅ đã mở được bản gốc và trích ý chính bằng công cụ, vẫn cần đọc trọn bài trước khi viết · ⚠️ trang chặn truy cập tự động, mới xác nhận qua nguồn thứ cấp hoặc chưa đọc, **phải đọc bản gốc trước khi viết**.

## 3. Kế hoạch theo chủ đề

### 3.1 Kafka

**Học từ đâu:** [Confluent Developer](https://developer.confluent.io/courses/) (khoá miễn phí) · [kafka-in-production](https://github.com/dttung2905/kafka-in-production) (danh mục blog của các công ty) · [KIP-848](https://cwiki.apache.org/confluence/display/KAFKA/KIP-848%3A+The+Next+Generation+of+the+Consumer+Rebalance+Protocol)

**Người học hay vướng:** [RabbitMQ hay Kafka](https://stackoverflow.com/q/42151544) · [đồng bộ transaction DB với producer](https://stackoverflow.com/q/52207598) (câu nhiều vote nhất của tag spring-kafka) · [Kafka hay chỉ cần Postgres](https://topicpartition.io/blog/postgres-pubsub-queue-benchmarks) (tranh luận lớn trên HN năm 2025)

| Case | Bài chính | Bài học |
|---|---|---|
| ✅ [Cloudflare: tự restart consumer hỏng](https://blog.cloudflare.com/intelligent-automatic-restarts-for-unhealthy-kafka-consumers/) | 10, dẫn từ 04 §5 | Health check theo tiến độ commit offset; bẫy báo nhầm khi rebalance vì giữ offset cũ trong bộ nhớ |
| ✅ [Slack: job queue](https://slack.engineering/scaling-slacks-job-queue/) | 05 | DB chậm làm Redis đầy bộ nhớ, và dequeue cũng cần bộ nhớ nên không tự phục hồi; đặt Kafka phía trước làm bộ đệm |
| ✅ [Grab: scale consumer](https://engineering.grab.com/optimally-scaling-kafka-consumer-applications) | 04 §3–4 | HPA làm lệch partition giữa các pod; cố định số pod và dùng VPA giảm khoảng 45% tài nguyên thừa |
| ✅ [trivago: giảm 83% chi phí](https://tech.trivago.com/post/2026-06-12-how-we-cut-kafka-consumer-deployment-costs-by-83) | 04 | Số replica đã bằng số partition thì thêm pod không giảm lag; phải tối ưu bên trong consumer |
| ✅ [Very Good Security: 100 consumer](https://www.verygoodsecurity.com/blog/posts/solving-kafka-rebalancing-issues-a-case-study) | 09 | Chỉnh session timeout, `max.poll.*` và chuyển sang CooperativeSticky |
| ✅ [Shopify: CDC trên 100+ shard](https://shopify.engineering/capturing-every-change-shopify-sharded-monolith) | 08 | Debezium khoá bảng khi snapshot; gộp topic qua nhiều shard |
| ⚠️ [Uber: Consumer Proxy](https://www.uber.com/en-US/blog/kafka-async-queuing-with-consumer-proxy/) | 06 | Head-of-line blocking, commit không theo thứ tự, DLQ |

**Việc cần làm**
- Cập nhật cả bộ lên Kafka 4.x, ghi rõ khác biệt với 3.x. Viết lại bài 09 quanh KIP-848.
- Thêm một bài về share group, thống nhất với những gì `rabbitmq-deep-dive/10` đã viết.
- Lab: docker-compose 3 broker, tái hiện vòng lặp rebalance và poison pill (ý đã có trong bài 13 nhưng chưa có code).

### 3.2 Database Internals

**Học từ đâu:** [CMU 15-445](https://15445.courses.cs.cmu.edu/fall2025/schedule.html) (bài giảng và project BusTub) · [The Internals of PostgreSQL](https://www.interdb.jp/pg/) · [Use The Index, Luke](https://use-the-index-luke.com/) · [Jepsen: PostgreSQL 12.3](https://jepsen.io/analyses/postgresql-12.3)

**Người học hay vướng:** [composite index có dùng được cho cột đầu](https://dba.stackexchange.com/q/27481) · [IN với danh sách lớn](https://dba.stackexchange.com/q/91247) · [lấy bản ghi mới nhất theo nhóm](https://dba.stackexchange.com/q/49540). Cả ba thuộc tầng 2–3, đúng phần đang là dàn ý.

| Case | Bài chính | Bài học |
|---|---|---|
| ✅ [Sentry: XID wraparound (2015)](https://blog.sentry.io/transaction-id-wraparound-in-postgres/) | 01-04 | Ngừng ghi gần cả ngày làm việc; `maintenance_work_mem` 100GB vô ích vì có giới hạn cứng 1GB lúc đó |
| ✅ [GitLab: loại bỏ subtransaction](https://about.gitlab.com/blog/why-we-spent-the-last-month-eliminating-postgresql-subtransactions/) | 01-04 | Một `SAVEPOINT` cộng một transaction dài đủ làm replica nghẽn. Map sang Spring: `Propagation.NESTED` |
| ✅ [Metronome: cạn MultiXact member (2025)](https://metronome.com/blog/root-cause-analysis-postgresql-multixact-member-exhaustion-incidents-may-2025) | 01-05 | Backfill làm cạn không gian member khoảng 4 tỷ; giám sát XID là chưa đủ |
| ✅ [GitHub: sự cố 21/10/2018](https://github.blog/news-insights/company-news/oct21-post-incident-analysis/) | 05-phan-tan | Mất kết nối 43 giây dẫn tới 24 giờ 11 phút suy giảm vì failover xuyên vùng |
| ✅ [GitLab: mất dữ liệu 31/01/2017](https://about.gitlab.com/blog/postmortem-of-database-outage-of-january-31/) | 04-van-hanh | Xoá nhầm khoảng 300GB trên primary; backup chưa được diễn tập phục hồi |
| ✅ [GoCardless: Pacemaker không promote](https://gocardless.com/blog/incident-review-api-and-dashboard-outage-on-10th-october/) | 05-phan-tan | HA có trên giấy nhưng chưa thử với tổ hợp lỗi thật |
| ✅ [Notion: 480 logical shard](https://www.notion.com/blog/sharding-postgres-at-notion) và [Figma: colo, DBProxy](https://www.figma.com/blog/how-figmas-databases-team-lived-to-tell-the-scale/) | 05-phan-tan | Hai cách chọn shard key; vì sao 480 chứ không phải 512 |
| ✅ [OpenAI: một primary, gần 50 replica](https://openai.com/index/scaling-postgresql/) | 05-phan-tan | Đi rất xa không cần shard; cache hỏng dồn tải về DB |
| ⚠️ [Uber: Postgres sang MySQL](https://www.uber.com/en-US/blog/postgres-to-mysql-migration/) | 01-03 | Write amplification. Phải kèm phản biện: dựa trên bản 9.2, [cộng đồng Postgres không đồng ý hoàn toàn](https://lwn.net/Articles/696085) |

**Việc cần làm**
- Viết đầy đủ tầng 2–6, theo thứ tự: index → vận hành → phân tán → application → optimizer.
- Bổ sung những thay đổi của PostgreSQL các bản gần đây sau khi đối chiếu release notes.
- Lab: bảng lớn tạo bằng `generate_series`, chạy lại từng truy vấn trong mục Observable và lưu kết quả thật.

### 3.3 Distributed Systems

**Học từ đâu:** [MIT 6.5840](https://pdos.csail.mit.edu/6.824/schedule.html) (paper và lab Raft) · [Ghi chú của Martin Kleppmann, Cambridge](https://www.cl.cam.ac.uk/teaching/2122/ConcDisSys/dist-sys-notes.pdf) · [Google SRE: Cascading Failures](https://sre.google/sre-book/addressing-cascading-failures/) · [AWS Builders' Library](https://aws.amazon.com/builders-library/timeouts-retries-and-backoff-with-jitter/) · [Jepsen](https://jepsen.io/analyses) · [Tuyển tập postmortem](https://github.com/danluu/post-mortems)

**Người học hay vướng:** [vì sao RDBMS bị xếp là "CA"](https://stackoverflow.com/q/36404765) · [bulkhead là gì](https://stackoverflow.com/q/30391809)

| Case | Bài chính | Bài học |
|---|---|---|
| ✅ [AWS DynamoDB 10/2025](https://aws.amazon.com/message/101925/) | 03 | Hai DNS Enactor chạy đua, bước kiểm tra "plan mới hơn" đã cũ khi ghi. Đúng bài toán fencing token ở bài 05 |
| ✅ [Cloudflare: lỗi Byzantine 11/2020](https://blog.cloudflare.com/a-byzantine-failure-in-the-real-world/) | 06 | Switch hỏng một phần làm etcd bầu leader liên tục, cụm chỉ còn đọc được |
| ✅ [AWS Kinesis 11/2020](https://aws.amazon.com/message/11201/) | 10 | Mỗi server mở thread tới mọi server khác nên thêm máy lại vượt giới hạn thread; khắc phục bằng cell |
| ✅ [Slack 04/01/2021](https://slack.engineering/slacks-outage-on-january-4th-2021/) | 11 | Mạng nghẽn làm autoscaler giảm máy, rồi dịch vụ cấp máy quá tải |
| ✅ [Cloudflare 18/11/2025](https://blog.cloudflare.com/18-november-2025-outage/) | 03 | File cấu hình phình gấp đôi, vượt giới hạn 200 và làm panic; cấu hình cũng cần rollout từng phần |
| ✅ [Metastable Failures (HotOS 2021)](https://sigops.org/s/conferences/hotos/2021/papers/hotos21-s11-bronson.pdf) | 11, mục mới | Hệ thống không tự hồi phục dù nguyên nhân ban đầu đã hết |
| ✅ [Stripe: idempotency key](https://stripe.com/blog/idempotency) | 04 | Thiết kế API và retry có jitter |
| ✅ [Roblox: 73 giờ](https://blog.roblox.com/2022/01/roblox-return-to-service-10-28-10-31-2021/) | 07 | Consul là điểm phụ thuộc chung của cả hệ thống |
| ⚠️ [Airbnb: tránh thanh toán hai lần](https://medium.com/airbnb-engineering/avoiding-double-payments-in-a-distributed-payments-system-2981f6b070bb) | 12 | Đối chiếu với lời giải payment timeout hiện có |

**Việc cần làm**
- Thêm mục metastable failure vào bài 11, thêm control plane/data plane và static stability vào bài 03.
- Bài 08: thay cách phân loại CP/AP bằng kết quả kiểm thử thật từ Jepsen.
- Lab: Toxiproxy với hai service Spring, đo hệ số khuếch đại của retry.

### 3.4 Redis

**Học từ đâu:** [Redis University](https://university.redis.io/) (trang mở được nhưng chưa xem đề cương) · Tranh luận Redlock: [Kleppmann](https://martin.kleppmann.com/2016/02/08/how-to-do-distributed-locking.html) và [antirez](http://antirez.com/news/101)

**Người học hay vướng:** [lỗi MISCONF khi RDB hỏng](https://stackoverflow.com/q/19581059) (khoảng 650 nghìn lượt xem) · [xoá key theo pattern](https://stackoverflow.com/q/4006324) · [có cần Redis khi đã có Postgres](https://spin.atomicobject.com/redis-postgresql/)

| Case | Bài chính | Bài học |
|---|---|---|
| ✅ [OpenAI 20/03/2023](https://openai.com/index/march-20-chatgpt-outage/) | 13 | Huỷ request giữa chừng làm lệch cặp request/response trên connection dùng chung, lộ dữ liệu người khác |
| ✅ [Grab: outage Apollo 2019](https://engineering.grab.com/preventing-pipeline-calls-from-crashing-redis-clusters) | 07 | Một node hỏng, chỉ khoảng 1/21 lời gọi thành công, do cách client xử lý pipeline trên cluster |
| ✅ [GitLab: spike do eviction](https://about.gitlab.com/blog/how-we-diagnosed-and-resolved-redis-latency-spikes/) | 03 | Chạm `maxmemory` thì mỗi đợt xoá 300–500MB và có request chậm tới 1 giây; buffer client dùng chung ngân sách bộ nhớ |
| ✅ [Twilio billing 2013](https://www.twilio.com/en-us/blog/company/communications/billing-incident-post-mortem-breakdown-analysis-and-root-cause-html) | 04, dẫn từ 06 | Mọi replica resync cùng lúc làm master quá tải; restart đọc sai cấu hình, tìm file AOF không tồn tại |
| ✅ [Figma: rate limiter chống spam](https://www.figma.com/blog/an-alternative-approach-to-rate-limiting/) và [Stripe](https://stripe.com/blog/rate-limiters) | 10 | So sánh bộ nhớ các thuật toán; phân biệt rate limit với load shedding |
| ✅ [Facebook: Scaling Memcache](https://www.usenix.org/conference/nsdi13/technical-sessions/presentation/nishtala) | 08 | Lease chống stampede và ghi dữ liệu cũ (mới mở trang giới thiệu, cần đọc paper) |

**Việc cần làm**
- Viết lại bài 15 dựa trên sự cố thật. Mục nào không có nguồn thì ghi rõ là tình huống tổng hợp.
- Thêm thay đổi của Redis 8 và khác biệt với Valkey, vì hai dự án đã tách nhau.
- Lab: đo latency lúc chạm `maxmemory`, tái hiện stampede bằng k6.

### 3.5 Phần cứng, OS, I/O, mạng

**Học từ đâu:** [OSTEP](https://pages.cs.wisc.edu/~remzi/OSTEP/) · [MIT 6.1810](https://pdos.csail.mit.edu/6.1810/) · [Brendan Gregg: Linux Performance](https://www.brendangregg.com/linuxperf.html) · [perf-ninja](https://github.com/dendibakh/perf-ninja) (lab tối ưu CPU)

| Case | Bài chính | Bài học |
|---|---|---|
| ✅ [Indeed: Unthrottled](https://engineering.indeedblog.com/blog/2019/12/unthrottled-fixing-cpu-limits-in-the-cloud/) | 03 | Bị throttle dù CPU thấp do lỗi kernel; worst case từ hơn 2 giây xuống 30ms |
| ✅ [Dan Luu: throttling ở Twitter](https://danluu.com/cgroup-throttling/) | 03 | JVM tạo thread pool theo số core của host |
| ✅ [GitHub: nghẽn mạng trên Kubernetes](https://github.blog/engineering/debugging-network-stalls-on-kubernetes/) | 05 | cAdvisor gọi syscall chậm làm gói tin trễ hơn 100ms; mẫu mực về cách truy nguyên |
| ✅ [Cloudflare: một latency spike](https://blog.cloudflare.com/the-story-of-one-latency-spike/) | 05 | `tcp_rmem` quá lớn khiến `tcp_collapse` mất tới 21ms; giảm còn 4MiB |
| ✅ [Cloudflare: xử lý SYN](https://blog.cloudflare.com/syn-packet-handling-in-the-wild/) | 05 | Nguồn chuẩn cho phần SYN queue và accept queue |
| ✅ [LWN: PostgreSQL và fsync](https://lwn.net/Articles/752063/) | 04 | Lỗi ghi có thể chỉ được báo một lần; `fsync` lần sau thành công không có nghĩa dữ liệu an toàn |
| ⚠️ [Netflix: virtual thread bị pin](https://netflixtechblog.com/java-21-virtual-threads-dude-wheres-my-lock-3052540e231d) | 03 | Socket kẹt CLOSE_WAIT trên Java 21; [JEP 491](https://openjdk.org/jeps/491) sửa phần `synchronized` từ JDK 24 |
| ⚠️ [Uber: cpuset thay quota](https://www.uber.com/en-IN/blog/avoiding-cpu-throttling-in-a-containerized-environment/) | 03 | Bổ sung lựa chọn thứ ba cho tranh luận về CPU limit |

**Việc cần làm**
- Thêm fsyncgate, cpuset, `cpu.max.burst`, JEP 491.
- Biến 38 lab trong bài 07 thành lab chạy được: có script, có kết quả mẫu. Bắt đầu với 5 lab gắn với case ở trên.

### 3.6 RabbitMQ

**Học từ đâu:** [CloudAMQP training](https://training.cloudamqp.com/) · [CloudAMQP best practices](https://www.cloudamqp.com/blog/part1-rabbitmq-best-practice.html) · [GitHub Discussions của RabbitMQ](https://github.com/rabbitmq/rabbitmq-server/discussions)

**Người học hay vướng:** [vì sao cần broker thay vì Postgres](https://stackoverflow.com/q/13005410) · [connection và channel](https://stackoverflow.com/q/18418936) · [nhiều consumer nhận cùng message](https://stackoverflow.com/q/10620976)

| Case | Bài chính | Bài học |
|---|---|---|
| ✅ [CircleCI 21/05/2021](https://discuss.circleci.com/t/postmortem-may-21-2021-delay-in-starting-docker-jobs-machine-remote-docker-environments-blocked/40274) | 05, dẫn từ 09 | Nâng cấp 3.8.9 lên 3.8.16 mang theo ack timeout 15 phút, consumer rụng dần đến 0. Cần alert số consumer |
| ✅ [Prequel: bỏ RabbitMQ, dùng Postgres](https://www.prequel.co/blog/sql-maxis-why-we-ditched-rabbitmq-and-replaced-it-with-a-postgres-queue) | 15 | Quy mô nhỏ, job dài: prefetch không hợp. Kèm mẫu `FOR UPDATE SKIP LOCKED` |
| ⚠️ [DoorDash: Celery/RabbitMQ sang Kafka](https://careersatdoordash.com/blog/eliminating-task-processing-outages-with-kafka/) | 10 | Task ngừng xử lý, connection churn. Cần tách lỗi của broker và lỗi của Celery |
| ✅ [Quorum queue và ổ đĩa](https://www.rabbitmq.com/blog/2020/04/21/quorum-queues-and-why-disks-matter) | 03 | Benchmark của chính nhóm phát triển |

**Việc cần làm:** thêm cột "PostgreSQL làm queue" vào ma trận bài 15. Case công khai về RabbitMQ khá hiếm, không cố thêm cho đủ số lượng.

### 3.7 Event-Driven DDD

**Học từ đâu:** [DDD Starter Modelling Process](https://github.com/ddd-crew/ddd-starter-modelling-process) · [ddd-by-examples/library](https://github.com/ddd-by-examples/library) (Java) · [Debezium: Outbox](https://debezium.io/blog/2019/02/19/reliable-microservices-data-exchange-with-the-outbox-pattern/)

**Người học hay vướng:** [Kafka làm event store được không](https://stackoverflow.com/q/17708489) · [kiểm tra username duy nhất trong CQRS](https://stackoverflow.com/q/9495985) · [nhược điểm của ES/CQRS](https://stackoverflow.com/q/33279680)

| Case | Bài chính | Bài học |
|---|---|---|
| ✅ [Zapier: outbox ở quy mô lớn (2026)](https://zapier.com/blog/lessons-from-using-outbox-pattern-at-scale) | 07 | Outbox bằng SQLite trong pod, 50 shard, rồi bỏ nó. Hiếm có bài nói về giới hạn của outbox |
| ✅ [New York Times: Monolog](https://www.confluent.io/blog/publishing-apache-kafka-new-york-times/) | 10 | Log một partition giữ mọi nội dung từ 1851; trả lời câu "Kafka làm nguồn sự thật" |
| ✅ [Nat Pryce: sai lầm với event sourcing](http://natpryce.com/articles/000819.html) và [Event Sourcing is Hard](https://chriskiehl.com/article/event-sourcing-is-hard) | 15, dẫn từ 10 | Dùng event store làm message bus; không tách lịch sử với trạng thái hiện tại |
| ⚠️ [Netflix Downloads](https://netflixtechblog.com/scaling-event-sourcing-for-netflix-downloads-episode-2-ce1b54d46eec) | 10 | Event sourcing trong hệ thống lớn |
| ⚠️ [Wix: 5 cạm bẫy](https://medium.com/wix-engineering/event-driven-architecture-5-pitfalls-to-avoid-b3ebf885bdb1) | 15 | Đối chiếu danh sách anti-pattern |

**Việc cần làm:** giữ *Ăn Liền* làm ví dụ xuyên suốt, thêm khung "Ngoài đời thật" ở bài 07, 10, 15.

### 3.8 Clean Architecture

**Học từ đâu:** [Spring Modulith](https://docs.spring.io/spring-modulith/reference/) · [buckpal](https://github.com/thombergs/buckpal) · [modular-monolith-with-ddd](https://github.com/kgrzybek/modular-monolith-with-ddd)

**Người học hay vướng:** [transaction đặt ở đâu](https://stackoverflow.com/q/50871171) · [validate input ở đâu](https://stackoverflow.com/q/57603422) · [use case gọi use case](https://stackoverflow.com/q/43803666) · [DTO đặt ở đâu](https://stackoverflow.com/q/54748149)

| Case | Bài chính | Bài học |
|---|---|---|
| ✅ [Segment: Goodbye Microservices](https://www.twilio.com/en-us/blog/developers/best-practices/goodbye-microservices) | 09 | Hơn 140 service gộp về một; ba kỹ sư từng chỉ lo giữ hệ thống chạy |
| ✅ [Shopify: Under Deconstruction](https://shopify.engineering/shopify-monolith) và [Packwerk nhìn lại](https://shopify.engineering/a-packwerk-retrospective) | 08 | 37 component; vì sao bỏ privacy check và quay về đồ thị phụ thuộc |
| ✅ [GitHub Scientist](https://github.blog/developer-skills/application-development/scientist/) | 14 | Chạy song song code cũ và mới để so kết quả khi thay phần phân quyền |
| ⚠️ [Netflix: Hexagonal](https://netflixtechblog.com/ready-for-changes-with-hexagonal-architecture-b315ec967749) | 03 | Đổi nguồn dữ liệu trong khoảng 2 giờ (số từ nguồn thứ cấp) |
| ⚠️ [Uber: DOMA](https://www.uber.com/en-IN/blog/microservice-architecture/) | 10 | Gom microservice theo domain |

**Việc cần làm:** thêm bảng "câu hỏi thường gặp → mục trả lời" ở trang mở đầu; so sánh Segment và Shopify trong bài 09.

### 3.9 Design Patterns

**Học từ đâu:** [Refactoring.Guru](https://refactoring.guru/design-patterns) · [Java Design Patterns](https://java-design-patterns.com/) · [MIT 6.031](https://web.mit.edu/6.031/www/sp22/)

**Người học hay vướng:** [có cần interface khi chỉ có một class](https://softwareengineering.stackexchange.com/q/159813) · [bỏ Singleton thì dùng gì](https://softwareengineering.stackexchange.com/q/40373) · [vì sao pattern cần nhiều class vậy](https://softwareengineering.stackexchange.com/q/369154)

Ở chủ đề này "production thật" chủ yếu là **mã nguồn đang chạy trong production**, không phải sự cố.

| Case | Bài chính | Bài học |
|---|---|---|
| ✅ [Netty ChannelPipeline](https://netty.io/4.1/api/io/netty/channel/ChannelPipeline.html) | 06 | Chain of Responsibility hai chiều |
| ✅ [Resilience4j](https://resilience4j.readme.io/docs/getting-started) | 06 | Decorator bằng function; thứ tự bọc retry và circuit breaker làm đổi hành vi |
| ✅ [The Wrong Abstraction](https://sandimetz.com/blog/2016/1/20/the-wrong-abstraction) | 11 | Lặp code rẻ hơn trừu tượng sai |
| ⚠️ [Knight Capital, lệnh của SEC](https://www.sec.gov/news/press-release/2013-222) | 08 hoặc 11 | Dùng lại cờ cũ, một trong tám server còn code cũ, lỗ hơn 460 triệu USD. Là lỗi quản lý cờ và triển khai, không gán gượng cho một pattern |

**Việc cần làm:** thêm mục "Đọc trong code thật" cho bài 04–10, trỏ tới class cụ thể trong Spring, Netty, Resilience4j theo tag phiên bản cố định.

## 4. Thứ tự thực hiện

| Đợt | Nội dung | Kết quả |
|---|---|---|
| 0 | Làm thử hai bài: `kafka/04` và `kafka/10` | Chốt khuôn mẫu và giọng văn trước khi nhân rộng |
| 1 | Phần còn lại của Kafka | Cập nhật 4.x, 7 case, 1 lab |
| 2 | Database: thêm case vào tầng 0–1, rồi viết tầng 2–6 | Đợt lớn nhất: 5 tầng viết mới |
| 3 | Distributed Systems, Redis | 15 dòng case, viết lại `redis/15` |
| 4 | Base OS | 8 case, 5 lab chạy được |
| 5 | RabbitMQ, Event-Driven DDD, Clean Architecture, Design Patterns | Chủ yếu bổ sung case, không viết lại |
| 6 | Trang "Tra cứu theo sự cố thật" | Bảng công ty → sự cố → bài, liên kết cả 9 bộ |

## 5. Một bài được coi là xong khi

- Có ít nhất một case hạng A đã đọc bản gốc, hoặc ghi rõ là không tìm được case công khai phù hợp.
- Mọi số liệu và giá trị mặc định có nguồn, ghi rõ phiên bản.
- Có ít nhất một cách kiểm tra trên hệ thống của người đọc: truy vấn, metric hoặc lệnh.
- Lab (nếu có) đã được chạy thật, kết quả trong bài là kết quả thật.
- `mkdocs build --strict` không có cảnh báo.

## 6. Giới hạn của khảo sát

- **Việt Nam:** chưa tìm được postmortem chính thức nào của Tiki, MoMo hay Zalo. Viblo chủ yếu là bài hướng dẫn và kinh nghiệm cá nhân. Nguồn gần nhất là Grab.
- **Khoá học trả phí** (Udemy, Coursera, Educative) chưa được khảo sát; kế hoạch chỉ dựa trên khoá miễn phí công khai.
- **Các nguồn ⚠️** cần mở bằng trình duyệt để đọc bản gốc.
- Phần rà soát dựa trên đếm nguồn, tên công ty và từ khoá, không phải đọc lại từng câu của 9 bộ.
