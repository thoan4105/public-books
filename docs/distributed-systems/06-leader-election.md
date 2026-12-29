# 06 — Leader Election

!!! info "Phiên bản"
    Đã rà lại ngày 2026-12-29 theo các tài liệu gốc ghi ở cuối bài. Tham số Kubernetes lấy từ `kube-controller-manager`; thư viện bạn dùng có thể đặt khác.

## 1. Khái niệm

### 1.1. Vì sao cần leader

Leader tồn tại để **biến bài toán đồng thuận phân tán thành bài toán tuần tự tập trung**. Có một node quyết định thứ tự thì mọi node khác chỉ cần tuân theo — đây là lý do gần như mọi hệ thống thực tế (Kafka controller, PostgreSQL primary, Raft leader, Kubernetes controller-manager) đều có leader, dù lý thuyết có các thuật toán leaderless.

Ba mục đích điển hình:

| Mục đích | Ví dụ |
|---|---|
| **Single-writer** để có total order | Kafka partition leader, PG primary |
| **Điều phối duy nhất** | Kafka controller phân công partition, k8s scheduler |
| **Chạy tác vụ một lần** | Batch cuối ngày trong deployment nhiều replica |

### 1.2. Leader election không phải distributed lock

Chúng giống nhau về cơ chế nhưng khác về **ngữ nghĩa và vòng đời**:

| | Distributed lock | Leader election |
|---|---|---|
| Thời gian giữ | Ngắn, theo tác vụ | Dài, cho tới khi node chết |
| Ai được giữ | Bất kỳ ai đến trước | Một node, ổn định (sticky) |
| Khi mất | Thử lại lần sau | **Phải dừng ngay mọi việc đang làm** |
| Số lượng | Nhiều lock cho nhiều tài nguyên | Thường một leader cho một vai trò |

Sự khác biệt then chốt nằm ở dòng "khi mất": leader **bị tước quyền** phải chủ động dừng, không được tiếp tục cho tới hết công việc. Đây là chỗ đa số triển khai làm sai.

---

## 2. Cơ chế

### 2.1. Ba họ thuật toán

**(a) Lock-based / lease-based** — đơn giản nhất. Có một kho lưu trữ nhất quán (etcd, ZK, DB); ai ghi được key trước thì làm leader; giữ lease bằng heartbeat.

**(b) Consensus-based (Raft, Paxos)** — leader được bầu bởi đa số, với `term` tăng đơn điệu. Xem bài 07.

**(c) Bully / Ring** — thuật toán cổ điển trong sách giáo khoa, giả định mạng đáng tin. Không dùng trong production hiện đại.

Trong thực tế bạn dùng (a) hoặc dựa lưng vào (b) của một hệ thống có sẵn.

### 2.2. Lease — cơ chế cốt lõi

```
t=0    Node A ghi: leader=A, lease_expiry = t+15s   → A là leader
t=5    A gia hạn: lease_expiry = t+20s
t=10   A gia hạn: lease_expiry = t+25s
t=12   A chết
t=25   lease hết hạn → B/C thấy trống → tranh nhau ghi → B thắng
```

Hai tham số và ràng buộc giữa chúng:

- `leaseDuration` (15 s) — thời gian một leader giữ quyền mà không cần gia hạn
- `renewInterval` (5 s) — nhịp gia hạn
- `renewDeadline` — gia hạn thất bại quá lâu thì leader **tự bỏ quyền**. Phải **nhỏ hơn** `leaseDuration`, để người cũ dừng trước khi người mới lên

**Ràng buộc:** `renewInterval` phải đủ nhỏ để chịu được vài lần gia hạn thất bại: `leaseDuration ≥ 3 × renewInterval` là quy tắc thường dùng. Kubernetes mặc định: `leaseDuration=15s`, `renewDeadline=10s`, `retryPeriod=2s`.

**Chi phí thực tế:** thời gian không có leader sau khi leader chết ≈ `leaseDuration`. Ngắn hơn = failover nhanh nhưng nhiều false failover (leader còn sống bị tước quyền do một nhịp mạng chậm). Đây là đánh đổi *nhạy vs trơ* của failure detector (bài 03).

### 2.3. Điều leader phải làm khi mất quyền — phần bị bỏ sót

```java
// SAI — chỉ đăng ký, không xử lý mất quyền
@EventListener(OnGrantedEvent.class)
public void onGranted() { startBatchJob(); }
```

Thiếu: khi lease không gia hạn được, node này **vẫn đang chạy batch**. Node mới lên leader và cũng chạy batch. Hai leader.

**Đúng:**

```java
private final AtomicReference<String> leaderTerm = new AtomicReference<>(null);

@EventListener(OnGrantedEvent.class)
public void onGranted(OnGrantedEvent e) {
    leaderTerm.set(UUID.randomUUID().toString());   // chỉ để đánh dấu; KHÔNG phải fencing token
    executor.submit(this::runLoop);
}

@EventListener(OnRevokedEvent.class)
public void onRevoked(OnRevokedEvent e) {
    leaderTerm.set(null);            // vòng lặp tự dừng ở checkpoint gần nhất
}

private void runLoop() {
    while (leaderTerm.get() != null && !Thread.currentThread().isInterrupted()) {
        processBatch();              // mỗi vòng nhỏ, kiểm tra lại quyền
    }
}
```

**Nhưng ngay cả thế vẫn không đủ** — vì lý do quen thuộc: GC pause. Node A pause 30 s, lease hết, B lên leader. A tỉnh dậy, `leaderTerm` vẫn còn giá trị cũ (nó chưa nhận được `OnRevokedEvent`), tiếp tục ghi.

**Chỉ có hai cách chữa thật:**

1. **Fencing token ở tầng dữ liệu**: mỗi lần bầu, term tăng; mọi ghi mang term; DB từ chối term cũ.
2. **Làm cho công việc idempotent** để double-execution vô hại.

Trong thực tế, (2) là cách phổ biến và đủ dùng. (1) là cách đúng khi không thể idempotent.

### 2.4. Các triển khai trong stack Java/Kubernetes

| Công cụ | Nền tảng | Khi nào dùng |
|---|---|---|
| **ShedLock** | JDBC / Mongo / Redis | Chỉ cần "job chạy một lần". Không phải leader election thật (mỗi lần chạy tranh lock riêng), nhưng thường là thứ bạn thật sự cần |
| **Spring Integration `LockRegistryLeaderInitiator`** | Một `LockRegistry`: JDBC, Redis, ZooKeeper... | Cần vai trò leader dài hạn, có event granted/revoked |
| **Kubernetes `Lease` (coordination.k8s.io)** | etcd qua API server | Ứng dụng chạy trên k8s, không muốn thêm hạ tầng. Dùng `Fabric8`/`kubernetes-client` leader election |
| **Apache Curator `LeaderLatch`/`LeaderSelector`** | ZooKeeper | Đã có ZK trong hệ thống |
| **Raft nhúng** (Atomix, JGroups Raft) | Tự quản | Hiếm khi đáng — vận hành một cụm consensus tự viết là gánh nặng lớn |

**Lời khuyên thực dụng:** với phần lớn ứng dụng doanh nghiệp, câu trả lời đúng là **ShedLock hoặc Kubernetes CronJob**, không phải leader election. Chỉ dùng leader election khi bạn thực sự cần một vai trò *thường trực* (ví dụ: một node giữ kết nối duy nhất tới hệ thống đối tác chỉ cho phép một session).

### 2.5. Split brain trong leader election

Đã nói ở bài 03. Ở đây thêm một điểm quan trọng: **nhóm thiểu số phải tự dừng.**

Với etcd/ZK, node bị partition khỏi quorum sẽ **không gia hạn được lease** → thư viện client phát sinh sự kiện revoked. Nhưng nếu bạn tự cài leader election trên một DB đơn (ví dụ bảng `leader_election` trong PostgreSQL), thì node bị partition khỏi DB không nhận được tín hiệu gì — nó chỉ thấy lỗi kết nối. **Bạn phải tự quyết định: không gia hạn được lease trong X giây ⇒ tự coi mình mất quyền, với X nhỏ hơn `leaseDuration`.** Đây là logic phải viết tay và rất hay bị quên.

```java
// Trong vòng gia hạn. Ví dụ: leaseDuration = 15s, renewDeadline = 10s
long startedAt = System.nanoTime();
try {
    boolean renewed = repo.renewLease(nodeId, leaseDuration);
    if (renewed) lastSuccessfulRenew = startedAt;   // lấy lúc BẮT ĐẦU gửi, không phải lúc nhận trả lời
    else stepDown("lease bị node khác chiếm");
} catch (Exception e) {
    if (Duration.ofNanos(System.nanoTime() - lastSuccessfulRenew)
                .compareTo(renewDeadline) > 0) {            // KHÔNG chờ tới leaseDuration
        stepDown("không gia hạn được lease");               // BẮT BUỘC
    }
}
```

Hai chi tiết dễ sai:

- Câu gọi `renewLease` phải có timeout ngắn. Nếu nó treo 30 giây thì đoạn kiểm tra bên dưới không bao giờ được chạy.
- Dùng `nanoTime()` chứ không phải wall clock (bài 03).

---

## 3. Ví dụ trong domain

### 3.1. Job phân loại nhóm nợ cuối ngày

Chạy 00:30 hàng ngày, quét 2 triệu khoản vay, ghi bút toán dự phòng.

Thiết kế tôi khuyến nghị:

- **Kubernetes CronJob** riêng, không chạy trong service online (tách tài nguyên, tránh GC của batch ảnh hưởng latency API)
- `concurrencyPolicy: Forbid` để không chồng lần chạy
- **Job vẫn phải idempotent**: `UNIQUE(loan_id, business_date)` cho bản ghi phân loại; chạy lại chỉ ghi phần thiếu
- Chia theo lô có checkpoint (`last_processed_id`) để chạy lại từ điểm dừng
- Nếu `Forbid` không đủ (CronJob controller cũng có thể tạo trùng trong tình huống hiếm) → ShedLock trong job

Đây là ví dụ điển hình: **không cần leader election, cần idempotency + tách tiến trình.**

### 3.2. Kết nối duy nhất tới hệ thống đối tác

Một số cổng thanh toán / hệ thống bureau chỉ cho phép **một session TCP** cho mỗi merchant. Với 5 replica, phải có đúng một node giữ kết nối.

Đây là trường hợp **thật sự cần leader election**:

- Leader mở kết nối, các node khác forward request tới leader (qua HTTP nội bộ hoặc Kafka)
- Khi leader mất quyền → **đóng kết nối ngay** (nếu không, node mới không mở được)
- Cần thời gian "step down" nhanh hơn thời gian "step up" của node mới → đặt `leaseDuration` đủ để node cũ kịp đóng

Điểm tinh tế: đối tác thường tự đóng session cũ khi có session mới. Vậy nên thiết kế phải chịu được cả trường hợp node cũ chưa đóng kịp.

### 3.3. Consumer của topic có ordering nghiêm ngặt

Không cần leader election — dùng Kafka consumer group. Kafka **đã** làm leader election cho bạn: mỗi partition được gán cho đúng một consumer trong group. Đây là ví dụ về nguyên tắc "đừng tự cài lại thứ hạ tầng đã có".

---

## 4. Trade-off

| Phương án | Hạ tầng thêm | Thời gian failover | Fencing | Phức tạp code | Ghi chú |
|---|---|---|---|---|---|
| ShedLock (JDBC) | Không (dùng DB sẵn có) | Không áp dụng (mỗi lần chạy tranh lại) | Không | **Rất thấp** | Ưu tiên cho scheduled job |
| K8s CronJob riêng | Không | Không áp dụng | Không | Rất thấp | Sạch nhất về kiến trúc |
| K8s Lease API | Không (dùng etcd của cluster) | ~15 s | **Không** cho dữ liệu của bạn, xem dưới | Thấp | Tốt cho ứng dụng đã ở k8s |
| Spring Integration + ZK | **Cụm ZK** | ~sessionTimeout | Có (zxid) | Trung bình | Chỉ khi đã có ZK |
| etcd trực tiếp | **Cụm etcd** | ~lease | Có (revision) | Trung bình | — |
| Raft nhúng | Tự quản | Nhanh (~election timeout) | Có (term) | **Cao** | Hiếm khi đáng |
| Bảng leader trong DB tự cài | Không | Tùy cấu hình | Tự làm | Trung bình | Dễ sai ở phần step-down |

Về cột Fencing của K8s Lease: `resourceVersion` chỉ bảo đảm hai node không ghi đè nhau **trên chính object Lease**. Tài liệu trong mã nguồn client-go nói thẳng rằng cách làm này không bảo đảm chỉ có một client hành động như leader. Muốn có fencing, bạn phải lấy một số tăng dần (ví dụ `leaseTransitions`) và cho database của mình kiểm tra số đó ở mỗi lần ghi.

---

## 5. Best practices

1. **Hỏi trước: có thật sự cần leader không?** Đa số nhu cầu là "chạy một lần" → ShedLock/CronJob. Leader election chỉ cần khi có *trạng thái thường trực*.
2. **Luôn xử lý sự kiện mất quyền, và xử lý bằng cách dừng công việc**, không phải chỉ ghi log.
3. **Công việc của leader vẫn phải idempotent.** Đây là lưới an toàn duy nhất chống GC pause.
4. **Dùng `nanoTime()` để đo lease**, không dùng wall clock.
5. **Tự step-down khi không gia hạn được lease**, trước khi lease hết hạn, kể cả khi không nhận được tín hiệu bị tước quyền.
6. **`leaseDuration ≥ 3 × renewInterval`.**
7. **Đo và cảnh báo:** số lần đổi leader trong ngày (leader flapping là dấu hiệu mạng/GC có vấn đề), thời gian không có leader.
8. **Không đặt logic nghiệp vụ quan trọng phụ thuộc vào "chỉ có một leader"** nếu bạn không có fencing. Đặt nó vào DB constraint.

---

## 6. Lỗi production thường gặp

**1. Không xử lý revoked.** Node cũ tiếp tục chạy batch song song với node mới. Bút toán lãi được ghi hai lần cho một phần khách hàng — phát hiện sau nhiều ngày, khi số liệu lệch.

**2. Leader flapping.** `leaseDuration` quá ngắn (5 s) so với GC pause và jitter mạng → leader đổi liên tục → mỗi lần đổi mất trạng thái đang xử lý, job không bao giờ chạy xong. Triệu chứng dễ nhận: log đầy "acquired leadership" / "lost leadership".

**3. Leader ôm quá nhiều việc.** Một node làm mọi thứ trong khi 4 node khác nhàn rỗi. Đây không phải bug mà là hệ quả của thiết kế; nếu tải lớn, cần **partition công việc** (nhiều leader cho nhiều shard) chứ không phải một leader cho tất cả.

**4. `@Scheduled` vẫn chạy trên mọi pod dù đã có leader election**, vì quên bọc điều kiện `if (isLeader)`. Rất hay gặp khi thêm leader election vào codebase đã có sẵn scheduler.

**5. Dùng leader election cho việc vốn dĩ có thể song song.** Batch quét 2 triệu bản ghi chạy trên một node duy nhất mất 6 giờ. Đúng hơn là chia shard theo `loan_id % N` và chạy N worker song song, mỗi worker giữ lock riêng cho shard của mình.

**6. Leader giữ kết nối tới đối tác, mất quyền nhưng không đóng kết nối** → đối tác thấy hai session → từ chối cả hai.

**7. ShedLock `lockAtMostFor` ngắn hơn thời gian chạy thật.** Cùng vấn đề TTL ở bài 05: job thứ hai khởi động khi job thứ nhất chưa xong.

---

## 7. Case production

### Cloudflare, 02/11/2020: switch hỏng sáu phút, sự cố sáu tiếng rưỡi

**Bối cảnh.** Control plane của Cloudflare (API và dashboard) dùng etcd ba node để điều phối, và mỗi cụm database có một primary, một replica đồng bộ cùng vài replica bất đồng bộ. Hệ quản lý cụm database dựa vào etcd để biết ai đang là primary.

**Triệu chứng.** 14:43 UTC, một switch hỏng *một phần*: vẫn giữ kết nối ở tầng điều khiển nhưng làm rơi một phần gói tin. Sáu phút sau nó tự khỏi. API thì có lúc chỉ còn 75% request thành công, dashboard chậm tới 80 lần, và mọi thứ kéo dài 6 giờ 33 phút.

**Cơ chế.** Có ba bước nối nhau.

1. *etcd không giữ được leader.* Node 1 mất liên lạc với node 3 (leader) nhưng vẫn nói chuyện được với node 2, còn node 2 và 3 vẫn thấy nhau. Node 1 tưởng leader chết nên liên tục đòi bầu lại. Raft dừng ghi trong lúc bầu, nên cụm thành chỉ đọc.
2. *Failover không cần thiết.* Hai cụm database không báo được với etcd rằng primary của mình vẫn khỏe. Hệ quản lý đưa replica đồng bộ lên thay. Việc này trơn tru và không mất dữ liệu.
3. *Hậu quả của việc failover.* Một lỗi trong hệ quản lý bắt **mọi replica phải dựng lại** sau khi đổi primary. Database xác thực vốn dựa nhiều vào replica để đọc. Không còn replica, primary mới gánh hết và quá tải, trong nhiều giờ chờ dựng lại.

Không thành phần nào chết hẳn. Mỗi thành phần đều có dự phòng.

**Đây là lỗi loại nào.** Cloudflare gọi nó là Byzantine. Sau khi đăng bài, họ thêm ghi chú: cộng đồng chỉ ra rằng gọi là **omission fault** (mất message) thì đúng hơn, và không cần thuật toán chịu lỗi Byzantine để chống. Heidi Howard và Ittai Abraham phân tích tiếp: Raft như trong paper gốc không bảo đảm giữ được leader khi mạng đứt một phần; cần thêm hai cơ chế:

- **PreVote:** hỏi thử xem có thắng cử được không, rồi mới tăng term. Node bị cô lập một phần không lật được leader nữa.
- **CheckQuorum:** leader không còn liên lạc được với đa số thì tự xuống.

**Cách xử lý.** Cloudflare giảm tải cho primary, chuyển tay các truy vấn đọc sang replica ở data center thứ hai, sửa lỗi bắt dựng lại replica, và chỉnh cho failover tự động bớt vội.

**Áp vào hệ thống của bạn.**

- etcd bật `--pre-vote` theo mặc định trong tài liệu 3.6. Bản cũ hơn thì tự kiểm: `ps aux | grep etcd`.
- Cảnh báo khi leader đổi liên tục, vì đó là dấu hiệu sớm nhất của mạng chập chờn:

```promql
increase(etcd_server_leader_changes_seen_total[1h]) > 3
```

- Với Patroni hoặc hệ failover tự động khác, trả lời bằng cách thử thật: *etcd chỉ đọc trong sáu phút thì database của tôi làm gì?* Rồi: *sau khi đổi primary, bao lâu thì đủ replica trở lại, và primary một mình gánh nổi tải đọc không?*

**Giới hạn.** Cấu hình etcd lúc đó không được nêu, nên không biết PreVote có đang bật hay không.

**Case liên quan.** Failover database chuyển nhầm hoặc không chuyển: [GitHub 2018 và GoCardless 2017](../database-internals/05-phan-tan/05-02-failover.md).

---

## 8. Câu hỏi Senior / Architect

**Q1. Phân biệt leader election và distributed lock.**
Đã nêu ở 1.2. Điểm cần nhấn: khác biệt quan trọng nhất là *nghĩa vụ khi mất quyền*. Lock mất → thử lại. Leader mất → phải dừng ngay.

**Q2. Leader bị GC pause 30 giây, hệ thống bầu leader mới, leader cũ tỉnh dậy. Chuyện gì xảy ra?**
Split brain. Leader cũ không biết mình đã bị thay và tiếp tục ghi. Chỉ có fencing token (mọi ghi mang term, storage từ chối term cũ) hoặc idempotency của chính công việc mới cứu được. Đặt lease dài hơn không giải quyết — chỉ dời ngưỡng.

**Q3. Cần chạy một job cuối ngày trong deployment 5 replica. Thiết kế thế nào?**
Trả lời tốt: (1) tách thành Kubernetes CronJob riêng, `concurrencyPolicy: Forbid`; (2) job idempotent bằng `UNIQUE(entity, business_date)`; (3) checkpoint để chạy lại từ điểm dừng; (4) nếu phải nằm trong service, dùng ShedLock; (5) alert nếu job không hoàn thành trong SLA. Trả lời kém: "dùng Redis lock".

**Q4. Đặt `leaseDuration` bao nhiêu?**
Không có con số phổ quát. Khung: phải lớn hơn (a) p99.9 của GC pause, (b) p99.9 của độ trễ mạng tới kho lease, (c) vài lần `renewInterval`. Và phải nhỏ hơn thời gian downtime chấp nhận được của vai trò leader. Nếu hai ràng buộc mâu thuẫn (GC pause 20 s nhưng chỉ chấp nhận downtime 5 s) thì vấn đề nằm ở GC, không phải ở cấu hình lease.

**Q5. Vì sao Kafka không cần bạn tự làm leader election cho consumer?**
Vì consumer group protocol đã làm: group coordinator gán mỗi partition cho đúng một consumer, và rebalance khi có thay đổi. Đây là ví dụ cho nguyên tắc: leader election nên là thứ bạn *tiêu thụ* từ hạ tầng, không phải thứ bạn *xây*.

**Q6. Có bao nhiêu leader là quá nhiều?**
Nếu mọi vai trò trong hệ thống đều cần leader riêng, bạn đã tạo ra một hệ thống có nhiều điểm đơn lẻ ẩn. Hướng tốt hơn là **partition**: chia công việc thành N shard, mỗi shard có owner riêng — nó cho bạn cả tính duy nhất lẫn khả năng scale ngang. Đây chính là mô hình của Kafka partition và của bài 10.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Cloudflare, [A Byzantine failure in the real world](https://blog.cloudflare.com/a-byzantine-failure-in-the-real-world/), 11/2020
- Heidi Howard, Ittai Abraham, [Raft does not Guarantee Liveness in the face of Network Faults](https://decentralizedthoughts.github.io/2020-12-12-raft-liveness-full-omission/), 12/2020
- etcd 3.6, [Configuration options](https://etcd.io/docs/v3.6/op-guide/configuration/) (`--pre-vote`)
- Kubernetes, [client-go leaderelection.go](https://github.com/kubernetes/client-go/blob/master/tools/leaderelection/leaderelection.go) (ghi chú về fencing và lệch đồng hồ)
- Kubernetes, [kube-controller-manager](https://kubernetes.io/docs/reference/command-line-tools-reference/kube-controller-manager/) (15 s / 10 s / 2 s)
- Spring Integration, [Leadership Event Handling](https://docs.spring.io/spring-integration/reference/leadership-event-handling.html)

---

**Tiếp theo:** [`07-quorum-consensus.md`](./07-quorum-consensus.md)
