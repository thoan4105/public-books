# 07 — Quorum & Consensus

!!! info "Phiên bản"
    Đã rà lại ngày 2026-12-29 theo các tài liệu gốc ghi ở cuối bài. Phần Kafka theo bản 4.4; phần Raft theo paper gốc.

## 1. Khái niệm

### 1.1. Quorum ≠ Consensus

Hai từ hay bị dùng lẫn. Chúng giải hai bài toán khác nhau.

| | **Quorum** | **Consensus** |
|---|---|---|
| Bài toán | Đảm bảo hai tập thao tác **giao nhau** | Đảm bảo mọi node **đồng ý cùng một giá trị** |
| Kết quả | Đọc thấy ít nhất một bản mới | Total order, không phân kỳ |
| Ví dụ | Dynamo R+W>N, Kafka `min.insync.replicas` | Raft, Paxos, ZAB |
| Đủ cho linearizability? | **Không** (thiếu cơ chế bổ sung) | **Có** |
| Chi phí | 1 vòng mạng | ≥1 vòng mạng + bầu leader + log |

Quorum là **một kỹ thuật**; consensus là **một bài toán** (và quorum thường là một phần trong lời giải của nó).

### 1.2. Vì sao "đa số"

Hai tập con của một tập N phần tử, mỗi tập có kích thước > N/2, **bắt buộc giao nhau**. Đây là toàn bộ trực giác của majority quorum:

- Không thể có hai nhóm cùng lúc đạt đa số ⇒ không thể có hai leader hợp lệ ⇒ chống split brain.
- Tập ghi và tập đọc giao nhau ⇒ đọc chắc chắn chạm vào ít nhất một bản có dữ liệu mới.

Hệ quả về số node: chịu được `f` node lỗi cần `2f+1` node.

| N | Đa số | Chịu lỗi | Nhận xét |
|---|---|---|---|
| 2 | 2 | 0 | **Vô dụng** — tệ hơn 1 node |
| 3 | 2 | 1 | Tiêu chuẩn |
| 4 | 3 | 1 | Tốn hơn 3 mà không lợi hơn |
| 5 | 3 | 2 | Dùng khi cần độ bền cao |
| 7 | 4 | 3 | Latency tăng, hiếm khi đáng |

**Vì sao luôn là số lẻ:** thêm một node chẵn tăng ngưỡng đa số mà không tăng khả năng chịu lỗi. Ngoài ra số chẵn dễ bị chia đôi hoàn hảo khi partition.

---

## 2. Cơ chế

### 2.1. Quorum kiểu Dynamo (R + W > N)

N replica, ghi chờ W ack, đọc chờ R phản hồi. `R + W > N` ⇒ tập đọc và tập ghi giao nhau.

Cấu hình phổ biến với N=3:

| R | W | Đặc tính |
|---|---|---|
| 2 | 2 | Cân bằng, chịu 1 node lỗi cho cả đọc và ghi |
| 1 | 3 | Đọc rất nhanh, ghi không chịu được node nào lỗi |
| 3 | 1 | Ghi nhanh, đọc chậm và mong manh |
| 1 | 1 | **R+W ≤ N** → không có bảo đảm, thuần eventual |

**Nhưng R+W>N không cho linearizability.** Ba lý do:

1. **Ghi thất bại một phần.** W=2 nhưng chỉ 1 replica ghi được rồi client crash. Ghi không được rollback. Lần đọc sau có thể thấy hoặc không thấy, tùy replica nào trả lời trước ⇒ vi phạm monotonic read.
2. **Sloppy quorum.** Khi node đích không tới được, Dynamo/Cassandra ghi vào node "thay thế" (hinted handoff). W=2 được thỏa mãn nhưng **không phải bởi 2 node trong tập N**. Tập giao có thể rỗng.
3. **Không có total order.** Hai ghi đồng thời tới các replica theo thứ tự khác nhau; cần LWW hoặc vector clock để giải quyết — cả hai đều không cho linearizability.

Cassandra giải bằng `SERIAL`/`LOCAL_SERIAL` consistency level, thực chất chạy **Paxos nhẹ (LWT)** cho thao tác đó — tức là quay lại consensus.

**Read repair và anti-entropy:** cơ chế đảm bảo *eventual* thật sự xảy ra.

- *Read repair*: khi đọc thấy replica lệch, ghi giá trị mới nhất về replica cũ. Có hai kiểu: đồng bộ (trước khi trả về client) và bất đồng bộ (sau).
- *Anti-entropy*: so sánh định kỳ bằng Merkle tree — chỉ truyền phần chênh lệch, không truyền toàn bộ dữ liệu.
- *Hinted handoff*: node thay thế giữ "hint" và chuyển lại khi node đích sống.

### 2.2. Kafka ISR — không phải quorum đa số

Đây là điểm rất hay bị hiểu sai và là câu hỏi phỏng vấn tốt.

Kafka **không** dùng majority quorum. Nó dùng **ISR (In-Sync Replicas)**:

- Leader duy trì một tập ISR = các replica đang bắt kịp (trong `replica.lag.time.max.ms`, mặc định 30 s).
- `acks=all` ⇒ chờ **tất cả replica trong ISR**, không phải đa số.
- Nếu một follower tụt lại, nó **bị loại khỏi ISR**, và ghi tiếp tục với ISR nhỏ hơn.

**Hệ quả quan trọng:** với RF=3, ISR có thể co về 1 (chỉ còn leader). `acks=all` khi đó hiệu quả bằng `acks=1`. Leader hỏng đĩa ⇒ **mất dữ liệu**, âm thầm. `min.insync.replicas` mặc định là **1**, nên cấu hình mặc định cho phép đúng chuyện này.

`min.insync.replicas=2` khiến producer nhận `NotEnoughReplicasException` thay vì ghi thành công vào một replica duy nhất. Đây là chuyển đổi có chủ đích: **từ mất dữ liệu im lặng sang không khả dụng ồn ào**. Trong hệ tài chính, luôn chọn vế sau.

**So sánh triết lý:**

| | Majority quorum (Raft) | ISR (Kafka) |
|---|---|---|
| Chờ bao nhiêu | ⌈(N+1)/2⌉ | Toàn bộ ISR |
| Chịu f lỗi cần | 2f+1 node | f+1 node |
| Latency | Bị chi phối bởi replica **trung vị** | Bị chi phối bởi replica **chậm nhất trong ISR** |
| Node chậm | Không ảnh hưởng (đa số đã đủ) | Kéo chậm mọi ghi cho tới khi bị loại ISR |
| Độ bền với N=3 | Chịu 1 lỗi | Dữ liệu đã ghi đủ ISR còn nguyên sau 2 lỗi; nhưng với `min.insync=2` thì chỉ **ghi tiếp** được sau 1 lỗi |

Kafka chọn ISR vì nó cho **độ bền cao hơn với ít node hơn**, đổi lại nhạy cảm với replica chậm. Đó là đánh đổi hợp lý cho một hệ thống log throughput cao.

**ELR (Eligible Leader Replicas).** Từ Kafka 4.1, cụm tạo mới bật sẵn cơ chế này. Controller nhớ những replica đã rời ISR nhưng chắc chắn còn đủ dữ liệu, và ưu tiên bầu chúng khi ISR trống. Nó giảm số lần phải chọn giữa "chờ" và "mất dữ liệu", không thay cho `min.insync.replicas=2`.

**`unclean.leader.election.enable`:** nếu `true`, khi mọi ISR chết, Kafka cho phép một replica ngoài ISR lên leader ⇒ **mất dữ liệu đã ack**, nhưng topic khả dụng trở lại. Với dữ liệu tài chính: giữ `false` (đã là mặc định từ 0.11). Đây là lựa chọn C-over-A tường minh (bài 08).

### 2.3. Raft

Raft được thiết kế để **dễ hiểu**, và nó đã thành công ở mục tiêu đó. Ba thành phần:

**(a) Leader election.**

- Mỗi node ở một trong ba trạng thái: Follower, Candidate, Leader.
- `term` là số nguyên tăng đơn điệu — **đây chính là fencing token** (bài 05).
- Follower không nhận heartbeat trong `electionTimeout` (random 150–300 ms) → tăng term, thành Candidate, xin phiếu.
- Thắng khi có đa số phiếu. Random timeout để tránh chia phiếu liên tục.

**(b) Log replication.**

- Mọi ghi đi qua leader, được append vào log với `(term, index)`.
- Leader gửi `AppendEntries` tới follower; khi **đa số** đã ghi, entry được coi là **committed** và áp dụng vào state machine.
- **Log Matching Property**: nếu hai log có cùng `(term, index)` tại một vị trí thì mọi entry trước đó đều giống nhau. Đây là bất biến làm cho Raft đơn giản.

**(c) Safety.**

- **Election restriction**: chỉ node có log "đủ mới" (up-to-date) mới được bầu ⇒ entry đã committed không bao giờ mất.
- Leader **không bao giờ ghi đè hay xóa** entry của mình, chỉ append.
- Leader mới **không được commit entry của term cũ chỉ bằng cách đếm replica** — nó phải commit một entry của term hiện tại trước. Chi tiết tinh tế này (Figure 8 trong paper) là chỗ nhiều triển khai làm sai.

**Chi phí:** mỗi ghi cần ít nhất 1 RTT tới đa số + fsync log. Trong một region thường là vài mili giây, giữa các châu lục là hàng chục tới hàng trăm. Đây là lý do vì sao consensus cross-region đắt và vì sao Spanner cần TrueTime để giảm số vòng.

**Đọc trong Raft:** đọc từ leader không tự động linearizable (leader có thể đã bị thay). Ba cách (nhắc lại bài 01): ReadIndex (1 vòng heartbeat), lease read (dựa clock), hoặc đọc qua log (đắt nhất).

### 2.4. Paxos và ZAB — điểm khác biệt đáng nhớ

**Multi-Paxos**: tương đương Raft về khả năng, nhưng tách bạch hai pha (prepare/accept) và không bắt buộc leader mạnh. Khó hiểu và khó triển khai đúng hơn — đây là lý do Raft ra đời.

**ZAB (ZooKeeper Atomic Broadcast)**: giống Raft ở việc có leader mạnh. Khác biệt chính: ZAB tối ưu cho **primary-backup broadcast** với thứ tự FIFO cho mỗi client, và có pha "discovery/sync" tường minh khi bầu leader.

**Điều đáng nhớ cho architect:** bạn gần như không bao giờ *triển khai* consensus; bạn *chọn* một hệ thống đã triển khai nó (etcd, ZooKeeper, Consul) và **hiểu chi phí của nó**. Chi phí đó là: latency ghi ≈ RTT tới đa số, và toàn bộ cụm không khả dụng khi mất đa số.

### 2.5. Consensus không phải lúc nào cũng cần

Câu hỏi quan trọng nhất: **dữ liệu này có cần total order không?**

| Cần consensus | Không cần |
|---|---|
| Ai là leader | Đếm lượt xem |
| Cấu hình cluster (membership) | Ghi log/audit (append-only, không xung đột) |
| Cấp phát ID duy nhất theo thứ tự | ID duy nhất không cần thứ tự (UUID) |
| Chuyển tiền giữa hai tài khoản | Cập nhật hồ sơ khách hàng (LWW chấp nhận được) |
| Khóa phân tán cho correctness | Cache |

Nhiều bài toán được cho là cần consensus thực ra chỉ cần **một CRDT** hoặc **một partition với single writer**. Ví dụ: đếm số dư bằng PN-Counter thì hội tụ không cần đồng thuận — nhưng nó không cho phép ràng buộc "số dư không âm", vì ràng buộc đó cần biết trạng thái toàn cục. Đây chính là ranh giới: **bất biến toàn cục ⇒ cần consensus (hoặc phân vùng sao cho bất biến trở thành cục bộ).**

---

## 3. Ví dụ trong domain

### 3.1. Cấp mã hợp đồng theo thứ tự (`HD-2026-000123`)

Yêu cầu: duy nhất, tăng dần, không nhảy số (kiểm toán).

| Phương án | Đánh giá |
|---|---|
| PostgreSQL `SEQUENCE` | Duy nhất, tăng, nhưng **có gap** khi rollback. Đủ dùng nếu nghiệp vụ chấp nhận gap |
| Bảng counter + `SELECT FOR UPDATE` | Không gap, nhưng tuần tự hóa hoàn toàn → nút cổ chai |
| Snowflake ID | Duy nhất, gần như tăng, phân tán — **nhưng phụ thuộc clock** (bài 03), và không đọc được như mã hợp đồng |
| etcd / Raft counter | Đúng, nhưng thêm hạ tầng và latency cho một việc DB làm được |

Kết luận thực dụng: dùng `SEQUENCE` và thương lượng với nghiệp vụ về gap. Nếu bắt buộc không gap → chấp nhận nút cổ chai, nhưng tách nó ra khỏi transaction chính (cấp số ở bước riêng, sau khi mọi thứ khác đã chắc chắn).

### 3.2. Cấu hình cụm Kafka cho dữ liệu giao dịch

```properties
# Broker
default.replication.factor=3
min.insync.replicas=2
unclean.leader.election.enable=false

# Producer: ba dòng đầu đã là mặc định từ Kafka 3.0, ghi ra để không ai vô tình đổi
acks=all
enable.idempotence=true
retries=Integer.MAX_VALUE
max.in.flight.requests.per.connection=5
delivery.timeout.ms=120000
```

Đặt 3 replica trên **3 AZ khác nhau** (`broker.rack` + rack-aware assignment). Điều này biến `min.insync.replicas=2` thành bảo đảm: mất một AZ vẫn ghi được, mất hai AZ thì dừng ghi (đúng ý muốn).

### 3.3. Vì sao không đặt cụm consensus cross-region cho ledger

Một đề xuất hay gặp: đặt etcd/CockroachDB 3 node ở 3 region để "chịu lỗi region". Chi phí: mỗi ghi cần đa số ⇒ ít nhất một RTT giữa hai region cho **mỗi bút toán**, hàng chục mili giây trở lên. Với hệ thống làm 500 TPS, điều này quyết định toàn bộ kiến trúc.

Thay thế thường đúng hơn: consensus **trong một region** (3 AZ, RTT ~1 ms) + replication bất đồng bộ sang region dự phòng, chấp nhận RPO > 0 khi mất cả region, và có quy trình DR tường minh. Đổi lại, phải diễn tập DR đều đặn.

---

## 4. Trade-off

| Cơ chế | Bảo đảm | Latency ghi | Khả dụng khi mất đa số | Phức tạp |
|---|---|---|---|---|
| Không replication | Không | Thấp nhất | — | Thấp |
| Async replication | Eventual, RPO>0 | Thấp | Ghi được (primary) | Thấp |
| Sync replication (1 replica) | Không mất khi 1 node chết | +1 RTT | **Chặn ghi** nếu replica chết | Thấp |
| Majority quorum | Chịu f lỗi với 2f+1 | +1 RTT tới đa số | Không khả dụng | Trung bình |
| ISR (Kafka) | Chịu f lỗi với f+1 (nếu ISR đầy) | +1 RTT tới **chậm nhất** | Dừng ghi khi ISR < `min.insync.replicas` | Trung bình |
| R+W>N (Dynamo) | Giao nhau, không linearizable | +1 RTT | **Vẫn khả dụng** (sloppy quorum) | Trung bình |
| Consensus (Raft/Paxos) | Linearizable, total order | +1 RTT + fsync | Không khả dụng | Cao |

**Nhận xét về latency:** trong quorum đa số, latency bị chi phối bởi replica **trung vị**, nên một node chậm không ảnh hưởng. Trong ISR, latency bị chi phối bởi replica **chậm nhất còn trong ISR**. Đây là khác biệt thực tế lớn khi có gray failure.

---

## 5. Best practices

1. **Số node lẻ, tối thiểu 3, phân bố trên các AZ khác nhau.**
2. **Đừng đặt cụm consensus cross-region** trừ khi bạn đã tính toán latency và chấp nhận nó.
3. **Kafka: `min.insync.replicas=2` với RF=3, `unclean.leader.election=false`, `acks=all`.** Bộ ba này đi cùng nhau; thiếu một cái là có lỗ.
4. **Hiểu rằng R+W>N không phải linearizability.** Nếu cần linearizable trong Cassandra, dùng LWT và chấp nhận chi phí Paxos.
5. **Đo `UnderMinIsrPartitionCount` và cảnh báo ở mức nghiêm trọng.** Đây là chỉ số cho biết bạn đang chạy không có lưới an toàn.
6. **Consensus dùng cho metadata, không dùng cho dữ liệu khối lượng lớn.** etcd không phải là DB; nó cho cấu hình, membership, leader. Đưa dữ liệu nghiệp vụ vào là sai công cụ.
7. **Với đọc từ Raft leader, biết mình đang dùng ReadIndex hay lease read**, vì nó quyết định bạn có thật sự linearizable hay không.

---

## 6. Lỗi production thường gặp

**1. Cụm 2 node.** "Có replication rồi, an toàn." Thực tế: đa số = 2, mất 1 node là mất quorum, tệ hơn 1 node đơn lẻ về mặt khả dụng.

**2. Kafka RF=3 nhưng không đặt `min.insync.replicas`.** Mặc định là 1. Follower tụt lại → ISR co về 1 → leader chết → mất message đã ack. Không có log nào báo mất; chỉ phát hiện khi đối soát lệch.

**3. `unclean.leader.election.enable=true` trên topic giao dịch.** Kafka tự động ưu tiên khả dụng, mất dữ liệu. Mặc định của Kafka đã là `false` từ 0.11, nhưng nhiều cụm được tạo từ template cũ hoặc bị override.

**4. 3 replica cùng một AZ / cùng một rack.** Chịu được lỗi broker nhưng không chịu được lỗi AZ — mà lỗi AZ là kịch bản chính bạn định phòng.

**5. Etcd bị đưa vào đường dữ liệu nóng.** Ứng dụng ghi state vào etcd mỗi request → etcd fsync mỗi lần → latency tăng vọt và cụm k8s cùng bị ảnh hưởng (nếu dùng chung).

**6. Coi `acks=all` là "không bao giờ mất".** Xem mục 2.2.

**7. Thêm node vào cụm Raft mà không dùng joint consensus / thay đổi từng node một** → có thể tạo ra hai đa số phân biệt trong quá trình chuyển đổi. Các thư viện tốt xử lý việc này, nhưng cấu hình tay dễ sai.

**8. Cụm ZooKeeper/etcd đặt trên đĩa mạng chậm.** Consensus cần fsync mỗi entry; đĩa chậm → mọi thao tác chậm → leader election liên tục. Tài liệu etcd khuyến nghị mạnh việc dùng SSD; hãy đo `fsync` bằng `fio` trước khi đưa lên production.

---

## 7. Case production

### Roblox, 28–31/10/2021: cụm đồng thuận khỏe trên giấy, sập 73 giờ

**Bối cảnh.** Hơn 18.000 máy chủ và 170.000 container dựa vào **một** cụm Consul: service discovery, health check, khóa, và cả kho key-value. Cụm có năm node bỏ phiếu và năm node chỉ đọc. Đây là cách làm đúng sách, chịu được hai node chết.

**Triệu chứng.** Chiều 28/10, một node Consul tăng CPU. Độ trễ trung vị của lệnh ghi KV, bình thường dưới 300 ms, lên 2 giây. Tới 16:35 mất nửa số người chơi, rồi sập hẳn. Không node nào chết.

**Điều tra sai bốn lần.** Đội xử lý lần lượt: thay phần cứng nghi hỏng; chuyển lên máy 128 lõi; dựng lại cụm từ snapshot; giảm tải gần hết rồi mở lại từ từ. Lần nào cũng tốt lên một lúc rồi hỏng lại. Máy mạnh hơn có lẽ còn làm tệ hơn.

Công cụ giám sát cũng dựa vào Consul, nên lúc cần nhất thì thiếu số liệu.

**Cơ chế.** Hai lỗi không liên quan, trùng lúc:

- *Tranh chấp.* Tính năng streaming của Consul vừa được bật thêm cho dịch vụ định tuyến một ngày trước đó. Khi cả đọc lẫn ghi đều rất cao, mọi thứ dồn vào một Go channel và chặn luồng ghi. Máy hai socket làm việc tranh chấp nặng hơn.
- *Đĩa.* Raft phải ghi log xuống đĩa ở mỗi lần append. Consul dùng BoltDB, thư viện này ghi lại danh sách trang trống mỗi lần ghi. File log 4,2 GB chỉ chứa 489 MB dữ liệu thật, còn danh sách trang trống dài 7,8 MB. Kết quả: ghi 16 KB kéo theo ghi 7,8 MB. Node nào dính lỗi này mà lên làm leader thì cả cụm chậm.

Leader chậm chứ không chết, nên Raft không có lý do gì để thay nó.

**Cách xử lý.** Tắt streaming, ngăn các node chậm giữ vai leader. Mất thêm nhiều giờ dựng lại hệ thống cache từ số không, rồi cho người chơi vào từng 10% bằng DNS. Về lâu dài: tách Consul theo nhóm dịch vụ, chuyển dữ liệu không thuộc về nó đi chỗ khác, bỏ phụ thuộc vòng của hệ giám sát.

**Áp vào hệ thống của bạn.** etcd, ZooKeeper, Consul và cả controller của Kafka đều có cùng điểm yếu: tốc độ cả cụm bằng tốc độ ghi đĩa của leader. Theo dõi đúng chỗ đó:

```promql
histogram_quantile(0.99, rate(etcd_disk_wal_fsync_duration_seconds_bucket[5m]))
histogram_quantile(0.99, rate(etcd_network_peer_round_trip_time_seconds_bucket[5m]))
```

Và ba câu hỏi cho buổi review kiến trúc:

1. Bao nhiêu loại việc đang dùng chung một cụm đồng thuận? Có dữ liệu nào nằm ở đó chỉ vì tiện?
2. Cụm này hỏng thì dashboard và cảnh báo còn chạy không?
3. Có quy trình bật lại **từ số không** chưa, và lần cuối thử là khi nào?

**Giới hạn.** Cả hai lỗi cụ thể thuộc về bản Consul năm 2021 và đã được xử lý. Điều còn nguyên giá trị là hình dạng của sự cố.

---

## 8. Câu hỏi Senior / Architect

**Q1. Vì sao cụm consensus luôn có số node lẻ?**
Thêm node chẵn tăng ngưỡng đa số mà không tăng khả năng chịu lỗi: 3 node và 4 node đều chỉ chịu được 1 lỗi. Node thứ tư chỉ thêm chi phí và tăng xác suất có lỗi.

**Q2. Kafka dùng quorum đa số phải không?**
Không — Kafka dùng ISR. Giải thích khác biệt và hệ quả (`min.insync.replicas`, độ nhạy với replica chậm, chịu được f lỗi với f+1 replica thay vì 2f+1). Đây là câu hỏi phân loại rất tốt.

**Q3. R+W>N có cho strong consistency không?**
Không, vì lý do ở mục 2.1 (ghi thất bại một phần, sloppy quorum, không có total order). Nó chỉ đảm bảo tập giao khác rỗng trong điều kiện lý tưởng.

**Q4. Chi phí thật của consensus là gì?**
(a) Latency: ≥1 RTT tới đa số + fsync cho mỗi ghi. (b) Khả dụng: mất đa số ⇒ dừng hoàn toàn (chọn C trong CAP). (c) Throughput: mọi ghi qua leader ⇒ leader là nút cổ chai ⇒ scale bằng cách **phân vùng** thành nhiều nhóm consensus (Raft group per shard), như CockroachDB/TiKV làm. (d) Vận hành: cần đĩa nhanh, cần giám sát, cần quy trình thay đổi membership cẩn thận.

**Q5. Khi nào bạn KHÔNG cần consensus?**
Khi không có bất biến toàn cục. Nếu mỗi entity có một writer duy nhất (phân vùng theo key) thì thứ tự cục bộ là đủ. Nếu thao tác có tính giao hoán và kết hợp (CRDT) thì hội tụ không cần đồng thuận. Nhận ra được điều này thường cho thiết kế đơn giản và nhanh hơn nhiều bậc.

**Q6. Raft leader nhận request và ghi vào log của mình. Đã an toàn chưa?**
Chưa. Entry chỉ **committed** khi đa số đã ghi. Trước đó, nếu leader chết, entry có thể bị leader mới ghi đè. Đây là lý do leader không được trả lời client trước khi commit — và là lỗi hay gặp trong các triển khai tự viết.

**Q7. Vì sao Raft không cho leader mới commit entry của term cũ bằng cách đếm replica?**
Vì có kịch bản (Figure 8 của paper) mà một entry đạt đa số ở term cũ vẫn có thể bị ghi đè sau đó. Raft yêu cầu leader mới commit một entry của **term hiện tại** trước; khi đó Log Matching Property gián tiếp commit các entry cũ một cách an toàn. Đây là chi tiết cho thấy consensus đúng khó hơn vẻ ngoài của nó.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Roblox, [Roblox Return to Service 10/28-10/31 2021](https://blog.roblox.com/2022/01/roblox-return-to-service-10-28-10-31-2021/), 20/01/2022
- Diego Ongaro, John Ousterhout, [In Search of an Understandable Consensus Algorithm (Extended Version)](https://raft.github.io/raft.pdf)
- Kafka 4.4, [Eligible Leader Replicas](https://kafka.apache.org/44/operations/eligible-leader-replicas/), [Topic configs](https://kafka.apache.org/44/configuration/topic-configs/), [Design](https://kafka.apache.org/44/design/design/)
- etcd 3.6, [FAQ](https://etcd.io/docs/v3.6/faq/) (đĩa, số node lẻ)
- Cassandra, [Guarantees](https://cassandra.apache.org/doc/latest/cassandra/architecture/guarantees.html) (lightweight transaction dùng Paxos)

---

**Tiếp theo:** [`08-cap-pacelc.md`](./08-cap-pacelc.md)
