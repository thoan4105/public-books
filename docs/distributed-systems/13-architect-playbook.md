# 13 — Architect Playbook

Tổng hợp: checklist thiết kế, bộ câu hỏi phỏng vấn, sai lầm kinh điển, và lộ trình tiếp theo.

---

## 1. Checklist review thiết kế hệ phân tán

Dùng khi review một thiết kế mới hoặc một RFC. Mỗi câu hỏi nên có câu trả lời **được viết ra**, không phải "chắc là ổn".

### 1.1. Dữ liệu và consistency

- [ ] Với **mỗi loại dữ liệu**, mức consistency yêu cầu là gì và vì sao? (bản đồ như bài 08, mục 3.1)
- [ ] Bất biến nghiệp vụ nào tồn tại? Chúng được ép ở **tầng nào** — DB constraint, ứng dụng, hay convention?
- [ ] Có luồng read-then-write nào đọc từ replica không?
- [ ] Nếu dùng eventual consistency: cửa sổ không nhất quán là bao lâu, hậu quả là gì, và **phát hiện sai lệch bằng cách nào**?
- [ ] Có dual write nào không? (ghi DB + gửi message không atomic)
- [ ] Conflict resolution dùng gì? Có LWW theo wall clock ở đâu không?

### 1.2. Thất bại

- [ ] Mọi cuộc gọi ra ngoài có timeout tường minh không? Giá trị dựa trên gì?
- [ ] Timeout budget có giảm dần theo độ sâu không?
- [ ] Với mỗi cuộc gọi có side effect: nó **idempotent nhờ cơ chế nào**?
- [ ] Retry ở tầng nào? Có jitter không? Có budget không? Có circuit breaker không?
- [ ] Trạng thái `UNKNOWN`/`IN_DOUBT` được mô hình hóa ở đâu?
- [ ] Điều gì xảy ra khi mỗi downstream (a) chết, (b) **chậm 10×**? Kịch bản (b) đã được test chưa?
- [ ] `livenessProbe` có phụ thuộc downstream không? (phải là không)
- [ ] Có chỗ nào dùng wall clock để xác định thứ tự không?
- [ ] Downstream treo 10 giây dưới tải đỉnh rồi khỏe lại: hệ thống có **tự** dậy không? ([metastable failure](11-backpressure.md#210-metastable-failure-hỏng-luôn-dù-nguyên-nhân-đã-hết))
- [ ] Có chỗ nào kiểm điều kiện lúc bắt đầu rồi rất lâu sau mới ghi không? ([AWS, 10/2025](03-failure-modes.md#71-aws-dynamodb-1920102025-kiểm-tra-xong-rồi-mới-ghi))
- [ ] File cấu hình tự sinh bị hỏng hoặc phình to thì service làm gì? ([Cloudflare, 11/2025](03-failure-modes.md#72-cloudflare-18112025-file-cấu-hình-lớn-gấp-đôi))
- [ ] Kế hoạch khi mất một AZ có cần tạo thêm máy không? (nếu có, bạn đang dựa vào control plane)

### 1.3. Điều phối

- [ ] Có distributed lock không? Nó cho **efficiency hay correctness**? Nếu correctness, có fencing không?
- [ ] Có thay thế được bằng atomic conditional update / DB constraint / partition không?
- [ ] Leader election: xử lý mất quyền thế nào? Công việc của leader có idempotent không?
- [ ] Scheduled job trong deployment nhiều replica được xử lý thế nào?

### 1.4. Mở rộng

- [ ] Partition key là gì? Chọn dựa trên bất biến hay chỉ dựa trên phân bố?
- [ ] Phân bố khóa đã được **đo trên dữ liệu thật** chưa?
- [ ] Số partition Kafka có dư dự phòng không? (tăng được, nhưng thứ tự theo key bị phá)
- [ ] Tài nguyên nào tăng theo *số máy × số máy*? Ở mức HPA tối đa thì còn dưới giới hạn không? ([Kinesis, 2020](10-partitioning.md#7-case-production))
- [ ] Replication: sync hay async? RPO/RTO là bao nhiêu và đã **test** chưa?
- [ ] Auto-failover có quorum bên ngoài không?

### 1.5. Tải và tài nguyên

- [ ] Có hàng đợi vô hạn nào không? (executor, queue, prefetch, buffer)
- [ ] Có bulkhead cho từng downstream không?
- [ ] Khi quá tải, hệ thống **reject** hay **buffer**? Quyết định tường minh chưa?
- [ ] Pool size dựa trên Little's Law hay dựa trên cảm giác?
- [ ] Tổng connection từ mọi pod có vượt `max_connections` của DB không?
- [ ] Cảnh báo dựa trên chỉ số hàng đợi hay chỉ CPU/memory?

### 1.6. Vận hành

- [ ] Có đối soát cho mọi luồng bất đồng bộ quan trọng không?
- [ ] Chênh lệch tạo case có người phụ trách và SLA không?
- [ ] Có chỉ số tổng hợp nào cho biết "hệ thống đang tích tụ vấn đề"? (ví dụ: số dư suspense, số case in-doubt, tuổi case cũ nhất)
- [ ] Idempotency key / correlation id có trong log và trace không?
- [ ] Hệ giám sát có dùng chung thứ gì với hệ thống nó giám sát không? (Slack và Roblox đều mất dashboard đúng lúc cần)
- [ ] Có quy trình bật lại toàn bộ **từ số không** chưa?
- [ ] Runbook cho các kịch bản: downstream chết, downstream chậm, DB failover, Kafka lag tăng?

---

## 2. Mười sai lầm kinh điển

Xếp theo mức độ thường gặp × mức độ tốn kém.

| # | Sai lầm | Vì sao nguy hiểm | Bài |
|---|---|---|---|
| 1 | Coi timeout là thất bại | Kết luận sai trong đa số trường hợp; mất tiền hoặc chi trùng | 03, 12 |
| 2 | Retry không idempotent | Tạo giao dịch trùng | 03, 04 |
| 3 | Dual write (DB + Kafka) | Mất event hoặc event ma, âm thầm | 03, 09 |
| 4 | Đọc từ replica trong luồng ghi | Quyết định dựa trên dữ liệu cũ | 01, 09 |
| 5 | Hàng đợi vô hạn | OOM, latency vô hạn, không có tín hiệu sớm | 11 |
| 6 | Thiếu timeout ở một tầng | Cạn thread pool → cascading failure | 02, 03 |
| 7 | Distributed lock dùng cho correctness không có fencing | Split brain, double execution | 05 |
| 8 | Kafka `acks=all` không có `min.insync.replicas` | Mất message âm thầm | 07 |
| 9 | Không có đối soát | Sai lệch tích tụ, phát hiện quá muộn | 01, 12 |
| 10 | Auto-failover không có quorum | Split brain, dữ liệu phân kỳ không merge được | 03, 08, 09 |

**Điểm chung của cả mười:** chúng không gây lỗi ngay. Chúng tạo ra **sai lệch âm thầm** hoặc **sự cố chỉ xuất hiện dưới tải/khi có lỗi hạ tầng**. Đây là lý do vì sao test đơn vị và test tích hợp thông thường không bắt được, và vì sao chúng là công việc của architect chứ không phải của QA.

---

## 3. Bộ câu hỏi phỏng vấn theo cấp độ

### 3.1. Middle → Senior

Kiểm tra: hiểu cơ chế, biết dùng đúng công cụ.

1. At-least-once và at-most-once khác nhau thế nào? Bạn chọn cái nào cho Kafka consumer và vì sao?
2. Idempotency là gì? Cho ví dụ một thao tác idempotent và một thao tác không.
3. Circuit breaker hoạt động thế nào? Ba trạng thái là gì?
4. Vì sao cần jitter khi retry?
5. Kafka partition dùng để làm gì? Ordering được đảm bảo ở phạm vi nào?
6. `@Transactional(readOnly = true)` làm gì? Nó có ảnh hưởng gì tới việc đọc từ replica không?
7. Optimistic lock và pessimistic lock khác nhau thế nào? Khi nào dùng cái nào?
8. Replication lag đo bằng gì?

### 3.2. Senior → Staff/Architect

Kiểm tra: hiểu đánh đổi, thiết kế được hệ thống chịu lỗi.

1. **Payment service gọi bank, timeout. Làm sao biết đã thành công?** (bài 12 — câu hỏi phân loại tốt nhất)
2. Thiết kế idempotency cho API chuyển tiền. Xử lý hai request đồng thời cùng key thế nào?
3. Hệ thống của bạn là CP hay AP? (đáp án đúng: tùy dữ liệu — vẽ bản đồ)
4. Redis distributed lock có an toàn không? Fencing token là gì?
5. Vì sao `acks=all` vẫn có thể mất dữ liệu?
6. Downstream chậm 10×, chuyện gì xảy ra với service của bạn?
7. Dual write problem là gì và bạn giải quyết thế nào?
8. Chọn partition key thế nào? Cho một ví dụ bạn từng chọn sai.
9. GC pause 30 giây trên leader. Chuyện gì xảy ra?
10. Exactly-once có tồn tại không?

### 3.3. Câu hỏi mở dành cho Architect

Không có đáp án đúng; đánh giá cách suy luận.

1. Thiết kế hệ thống giải ngân xử lý 1000 giao dịch/phút, tích hợp với 5 ngân hàng có SLA và API khác nhau, không được chi trùng, phải đối soát được cuối ngày. Bắt đầu từ đâu?
2. Hệ thống hiện tại là monolith PostgreSQL 2TB, 500 TPS, đang chậm. Bạn phân tích và đề xuất thế nào? (Kỳ vọng: không nhảy ngay sang microservice/sharding; đo trước, cạn kiệt phương án rẻ trước — bài 10, mục 3.3)
3. Team muốn chuyển sang event-driven hoàn toàn. Bạn đồng ý hay phản đối, và với điều kiện gì?
4. Mô tả một sự cố production bạn từng xử lý. Nguyên nhân gốc là gì? Bạn thay đổi gì về mặt thiết kế sau đó? (Câu hỏi giá trị nhất — người có kinh nghiệm thật kể được chuỗi nhân quả, không chỉ triệu chứng)
5. Bạn phải chọn giữa "đúng nhưng chậm 3 tháng" và "đủ dùng nhưng ship tuần sau". Bạn quyết định thế nào và bạn ghi lại nợ kỹ thuật ra sao?

---

## 4. Khung trả lời cho câu hỏi thiết kế

Khi được hỏi "thiết kế hệ thống X", đừng nhảy vào vẽ box. Trình tự này cho câu trả lời có cấu trúc:

**Bước 1 — Làm rõ (2–3 phút).**
Quy mô (TPS, dung lượng, tăng trưởng), SLO (latency, availability), ràng buộc consistency, ràng buộc pháp lý/kiểm toán, hệ thống bên ngoài phải tích hợp.

**Bước 2 — Xác định bất biến.**
Cái gì tuyệt đối không được sai? Đây là thứ định hình toàn bộ thiết kế. Với fintech: số dư, không chi trùng, audit trail đầy đủ.

**Bước 3 — Vẽ luồng chính, chỉ luồng thành công.**
Càng ít hop đồng bộ càng tốt. Đánh dấu rõ đâu là sync, đâu là async.

**Bước 4 — Chọn mô hình dữ liệu và consistency cho từng phần.**
Bản đồ CP/AP. Partition key. Replication.

**Bước 5 — Đi qua từng thất bại.**
Với mỗi hop: nó chết thì sao, nó chậm thì sao, message trùng thì sao, message mất thì sao. **Đây là bước phân biệt Senior với Architect** — nhiều người dừng ở bước 3.

**Bước 6 — Bottleneck và scale.**
Điểm nghẽn đầu tiên khi tải × 10 là gì? Scale bằng cách nào? Cái gì không scale được?

**Bước 7 — Vận hành.**
Giám sát gì, alert khi nào, đối soát ra sao, runbook cho sự cố nào.

**Bước 8 — Nêu 2–3 phương án và đánh đổi**, thay vì một đáp án duy nhất. Nói rõ bạn chọn cái nào và với giả định gì.

---

## 5. Lộ trình học tiếp theo

### 5.1. Đọc gì

**Sách (theo thứ tự ưu tiên):**

1. *Designing Data-Intensive Applications* — Kleppmann. Nếu chỉ đọc một cuốn, đọc cuốn này. Các chương về replication, partitioning, transaction, lỗi trong hệ phân tán và consensus là cốt lõi của series này.
2. *Database Internals* — Petrov. Nửa đầu về storage engine, nửa sau về distributed. Bổ sung chiều sâu cho bài 07, 09.
3. *Release It!* — Nygard. Stability patterns: circuit breaker, bulkhead, timeout. Nền của bài 11.
4. *Site Reliability Engineering* — Google. Chương về overload, cascading failure, và triết lý SLO.

**Paper nên đọc bản gốc:**

- *Time, Clocks, and the Ordering of Events* — Lamport 1978 (bài 03)
- *In Search of an Understandable Consensus Algorithm* — Ongaro & Ousterhout (Raft, bài 07)
- *Dynamo: Amazon's Highly Available Key-value Store* (bài 07, 09, 10)
- *How to do distributed locking* — Kleppmann blog (bài 05)
- *CAP Twelve Years Later* — Brewer (bài 08)
- *Metastable Failures in Distributed Systems* — Bronson và cộng sự, 2021 (bài 11). Bảy trang, dễ đọc

### 5.2. Roadmap Senior → Architect

Theo thứ tự đầu tư thời gian, cao xuống thấp:

**Tầng 1 — Nền tảng bắt buộc (nếu chưa vững, làm ngay)**

1. Distributed systems failure & idempotency (series này, bài 03–04–12)
2. Database internals: index, execution plan, MVCC, lock, WAL — vì phần lớn sự cố production bắt nguồn từ đây
3. JVM: GC, memory model, thread dump/heap dump analysis
4. Observability: distributed tracing, metric có ý nghĩa, đọc được flame graph

**Tầng 2 — Chiều rộng của Architect**

5. Kafka internals: ISR, transaction, consumer group protocol, tuning
6. Kubernetes: networking, resource limit & throttling, probe, rolling update semantics
7. Security: OAuth2/OIDC, mTLS, quản lý secret, mã hóa dữ liệu nhạy cảm — bắt buộc trong fintech
8. Domain modeling: DDD, aggregate boundary — vì ranh giới aggregate sai là nguồn của distributed lock và distributed transaction

**Tầng 3 — Phân biệt Architect với Senior**

9. **Kỹ năng đánh đổi và trình bày**: viết ADR (Architecture Decision Record), trình bày 2–3 phương án với chi phí và rủi ro, thuyết phục stakeholder không kỹ thuật
10. **Capacity planning**: mô hình hóa tải, dự báo, tính chi phí hạ tầng
11. **Migration strategy**: strangler fig, dual-run, backfill, rollback plan — vì Architect hiếm khi xây từ đầu, chủ yếu là thay đổi hệ thống đang chạy
12. **Incident command**: dẫn dắt xử lý sự cố, viết postmortem không đổ lỗi

**Điều tôi cho là đáng đầu tư nhất, và ít người làm:** đọc kỹ **postmortem công khai** của các công ty lớn (AWS, Cloudflare, GitLab, Stripe). Mỗi postmortem là một bài học về tương tác giữa các thành phần mà không sách nào dạy được.

Bắt đầu bằng những bản series này đã phân tích, đọc bản gốc trước rồi so với phần tóm tắt:

| Sự cố | Bài học chính | Ở bài |
|---|---|---|
| AWS DynamoDB, 10/2025 | Kiểm tra và ghi phải là một | [03](03-failure-modes.md#7-case-production) |
| Cloudflare, 11/2025 | Dữ liệu tự sinh cũng là đầu vào không tin được | [03](03-failure-modes.md#7-case-production) |
| Cloudflare, 11/2020 | Hỏng một phần khó hơn hỏng hẳn | [06](06-leader-election.md#7-case-production) |
| Roblox, 10/2021 | Một cụm đồng thuận gánh quá nhiều việc | [07](07-quorum-consensus.md#7-case-production) |
| AWS Kinesis, 11/2020 | Có giới hạn chỉ lộ ra khi lớn hơn | [10](10-partitioning.md#7-case-production) |
| Slack, 01/2021 | CPU thấp không có nghĩa là rảnh | [11](11-backpressure.md#7-case-production) |

Danh mục lớn để đọc tiếp: [danluu/post-mortems](https://github.com/danluu/post-mortems). Khóa học có lab: [MIT 6.5840](https://pdos.csail.mit.edu/6.824/).

**Bài tập nhóm.** Mỗi tháng chọn một bản, đọc trước, rồi trả lời một câu: *chuyện này xảy ra với mình thì dấu hiệu đầu tiên hiện ở dashboard nào?* Không ai trả lời được thì đó là việc cần làm.

### 5.3. Điều không nên đầu tư nhiều

Nói thẳng, để tránh học lan man:

- **Học thuộc nhiều framework/công cụ cùng loại.** Biết sâu Kafka có giá trị hơn biết sơ Kafka + Pulsar + NATS.
- **Cài đặt lại thuật toán consensus.** Hiểu để chọn và vận hành đúng là đủ; triển khai Raft từ đầu gần như không bao giờ là quyết định đúng.
- **Chạy theo mọi pattern kiến trúc mới.** Đa số vấn đề trong hệ thống doanh nghiệp là vấn đề cũ: transaction boundary sai, thiếu index, không có idempotency, không có đối soát.
- **Microservice hóa vì nó "hiện đại".** Chi phí phối hợp của microservice là thật và vĩnh viễn. Nó đáng trả khi có nhiều team cần triển khai độc lập, không đáng trả chỉ vì một dịch vụ đang lớn.

---

## 6. Nguyên tắc rút gọn

Nếu phải rút toàn bộ series thành mười câu:

1. **Timeout nghĩa là không biết**, không phải thất bại.
2. **At-least-once + idempotent** là mô hình mặc định. Exactly-once delivery không tồn tại.
3. **Ép bất biến ở tầng thấp nhất có thể** — DB constraint mạnh hơn mọi kỷ luật lập trình.
4. **Không có hàng đợi vô hạn.** Ở bất kỳ đâu.
5. **Đọc để hiển thị có thể cũ; đọc để ra quyết định ghi thì không.**
6. **Không dual write.** Outbox hoặc CDC.
7. **Distributed lock cho correctness cần fencing** — và nếu bạn có fencing, bạn thường không cần lock.
8. **Partition key quyết định bất biến nào bạn ép được rẻ.** Chọn nó như một quyết định kiến trúc.
9. **Đối soát là một thành phần kiến trúc**, không phải công cụ vá lỗi.
10. **Mọi câu trả lời đúng bắt đầu bằng "tùy vào"** — và nhiệm vụ của architect là nói rõ tùy vào cái gì.

---

## 7. Kết

Series này cố tình không cho bạn một kiến trúc mẫu để sao chép. Lý do: kiến trúc đúng phụ thuộc vào ràng buộc cụ thể của hệ thống bạn — quy mô, nghiệp vụ, đội ngũ, hệ thống kế thừa, và cả năng lực vận hành. Cái chuyển giao được là **cách suy luận**: bắt đầu từ ba hệ quả gốc ở [trang giới thiệu](README.md), đi qua từng thất bại, và luôn hỏi "cái gì xảy ra khi cái này hỏng".

Nếu sau khi đọc xong, bạn thay đổi cách phản ứng với một dòng `catch (SocketTimeoutException e)` trong code của mình, series này đã đạt mục tiêu.

---

**Tiếp theo:** [`14-lab.md`](./14-lab.md) — tự gây lỗi và quan sát.
