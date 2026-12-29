# 01 — Consistency Models

!!! info "Phiên bản"
    Đã rà lại ngày 2026-12-29 theo các tài liệu gốc ghi ở cuối bài. Ví dụ dùng PostgreSQL 19 và MariaDB. Số độ trễ mạng là bậc độ lớn để suy luận, hãy đo trên hạ tầng của bạn.

## 1. Khái niệm

### 1.1. Ba chữ "Consistency" khác nhau hoàn toàn

Đây là nguồn nhầm lẫn số một. Ba khái niệm dùng chung một từ nhưng không liên quan nhau:

| Tên | Thuộc về | Ý nghĩa | Ai đảm bảo |
|---|---|---|---|
| **C trong ACID** | Database transaction | Transaction đưa DB từ trạng thái hợp lệ sang trạng thái hợp lệ (không vi phạm constraint, invariant nghiệp vụ) | **Ứng dụng**, DB chỉ hỗ trợ constraint |
| **C trong CAP** | Hệ phân tán | **Linearizability** — hệ thống nhiều bản sao hành xử như thể chỉ có một bản duy nhất | Giao thức replication |
| **Consistency model** | Bộ nhớ chia sẻ / storage | Tập các thứ tự đọc-ghi mà hệ thống cho phép xảy ra | Giao thức + phần cứng |

Khi ai đó nói "chúng ta cần strong consistency", câu hỏi đầu tiên phải là: *bạn đang nói về invariant nghiệp vụ, hay về việc replica đọc ra dữ liệu cũ?*

### 1.2. Consistency model thực chất là gì

Định nghĩa từ bản chất:

> Consistency model là **một hợp đồng giữa storage và ứng dụng**, quy định: với một tập các thao tác đọc/ghi đồng thời, những **lịch sử (history)** nào là hợp lệ và những lịch sử nào là không.

Model càng mạnh → tập lịch sử hợp lệ càng nhỏ → lập trình viên càng dễ suy luận → nhưng hệ thống càng phải phối hợp nhiều → latency cao hơn, availability thấp hơn.

Đây là **trade-off duy nhất** của toàn bộ chủ đề này: *sự dễ suy luận đổi lấy phối hợp*.

### 1.3. Cây phân cấp

```
Linearizability  (mạnh nhất, cấp single-object)
      ↑
Sequential Consistency
      ↑
Causal Consistency  ← ranh giới quan trọng: từ đây trở lên không thể available khi partition
      ↑
Session Guarantees (read-your-writes, monotonic reads, ...)
      ↑
Eventual Consistency  (yếu nhất còn có ý nghĩa)
```

Song song, ở trục **giao dịch nhiều object**, có một cây khác:

```
Strict Serializable (= Serializable + Linearizable)
      ↑
Serializable
      ↑
Snapshot Isolation  ← PostgreSQL REPEATABLE READ
      ↑
Read Committed      ← mặc định PostgreSQL
```

Hai trục này **trực giao**. Một hệ có thể Serializable nhưng không Linearizable (ví dụ đọc từ snapshot cũ), và ngược lại.

---

## 2. Cơ chế hoạt động

### 2.1. Linearizability

**Định nghĩa chính xác:** mỗi thao tác trông như xảy ra tức thời tại **một điểm duy nhất** nằm giữa thời điểm gửi và thời điểm nhận phản hồi. Và thứ tự các điểm đó phải tôn trọng **real time**: nếu op A hoàn thành *trước khi* op B bắt đầu, thì A phải đứng trước B.

Chính ràng buộc real-time này làm linearizability đắt. Nó buộc hệ thống phải đồng thuận về thứ tự **ngay cả với hai client không hề biết nhau**.

**Cách hiện thực:**

1. **Single leader + synchronous replication.** Mọi ghi đi qua leader, leader chỉ ack sau khi majority replica đã ghi. Đọc cũng phải qua leader — và leader phải chắc chắn mình *vẫn còn là* leader.
2. **Vấn đề "stale leader":** leader cũ bị partition, chưa biết mình đã bị thay. Nó vẫn trả lời read → trả dữ liệu cũ → vi phạm linearizability. Hai cách chữa:
    - **ReadIndex** (Raft): trước khi trả lời read, leader gửi một vòng heartbeat và chờ majority ack → xác nhận mình còn quyền. Tốn 1 RTT mạng cho mỗi read.
    - **Leader lease**: leader giữ lease có thời hạn; trong thời hạn không ai được bầu leader mới. Read cục bộ, không cần RTT. Đổi lại: **phụ thuộc vào đồng hồ** — nếu clock skew vượt lease margin, hai leader cùng tồn tại.
3. **Quorum đọc-ghi (leaderless):** R + W > N là *cần* nhưng **không đủ** cho linearizability. Cần thêm read-repair đồng bộ hoặc cơ chế ghi lại giá trị đọc được trước khi trả về (xem bài 07).

**Chi phí:** mỗi thao tác cần ít nhất một vòng đồng thuận giữa các replica. Nếu replica nằm khác AZ (~1–2 ms RTT) hoặc khác region (~30–150 ms RTT), latency ghi bị ràng buộc bởi vật lý.

### 2.2. Sequential Consistency

Bỏ ràng buộc real-time, chỉ giữ: (a) tồn tại một thứ tự tổng thể duy nhất mà mọi node đều thấy giống nhau, và (b) thứ tự đó tôn trọng thứ tự chương trình của từng client.

Hệ quả thực tế: client A ghi xong, gọi điện báo client B, B đọc — B vẫn có thể chưa thấy. Sequential consistency không cấm điều đó, linearizability thì cấm.

Ít hệ storage nào target chính xác mức này; nó chủ yếu quan trọng trong **Java Memory Model** (`volatile`, `synchronized` cho sequential consistency trên các biến đồng bộ).

### 2.3. Causal Consistency

**Định nghĩa:** nếu thao tác A **xảy ra trước** (happens-before, ký hiệu A → B) thao tác B, thì mọi node phải thấy A trước B. Các thao tác **đồng thời** (concurrent — không có quan hệ nhân quả) có thể được thấy theo thứ tự khác nhau ở các node khác nhau.

Quan hệ happens-before của Lamport:

- Cùng một process: A trước B trong chương trình → A → B
- Gửi/nhận message: send(m) → receive(m)
- Bắc cầu: A → B và B → C ⇒ A → C

**Cơ chế:** version vector / vector clock. Mỗi bản ghi mang một vector `{node1: 5, node2: 3, ...}`. So sánh hai vector:

- V1 ≤ V2 ở mọi thành phần ⇒ V1 xảy ra trước
- Không so sánh được ⇒ **concurrent** ⇒ conflict, cần giải quyết (LWW, merge, CRDT, hoặc trả về cả hai cho ứng dụng như Riak sibling)

**Tại sao causal quan trọng:** nó nằm sát ranh giới của những gì còn available khi mạng bị chia cắt. Nói chặt chẽ, có hai điều kiện đi kèm:

- Causal là *sticky available*: client phải bám một server. Đổi server giữa chừng thì bảo đảm này mất.
- Kết quả của Mahajan và cộng sự nói về **real-time causal**, một biến thể mạnh hơn chút: đó là mức mạnh nhất cho hệ luôn available và hội tụ một chiều.

Trong thực tế ít hệ thương mại triển khai đầy đủ vì chi phí metadata (vector tăng theo số writer) và khó tích hợp với transaction.

**HLC (Hybrid Logical Clock):** kết hợp wall clock + counter logic. Cho ra timestamp vừa gần thời gian thật (dễ debug, dễ TTL) vừa đảm bảo nếu A → B thì HLC(A) < HLC(B). CockroachDB, MongoDB (từ 3.6) dùng HLC. Đây là kỹ thuật rất đáng biết cho hệ thống có event ordering.

### 2.4. Session Guarantees

Nhóm bảo đảm "vừa đủ dùng" cho ứng dụng web/mobile, định nghĩa theo **góc nhìn của một session**, không phải toàn hệ thống:

| Bảo đảm | Nội dung | Hỏng thì user thấy gì |
|---|---|---|
| **Read-your-writes** | Đọc phải thấy được ghi của chính mình | Sửa số điện thoại xong, refresh vẫn thấy số cũ |
| **Monotonic reads** | Không được đọc "lùi về quá khứ" | F5 hai lần, lần đầu thấy giao dịch mới, lần sau biến mất |
| **Monotonic writes** | Các ghi của cùng session được áp dụng đúng thứ tự | Tạo hồ sơ rồi update, replica áp dụng update trước → mất update |
| **Writes-follow-reads** | Ghi dựa trên một lần đọc phải được áp dụng sau lần đọc đó | Trả lời một comment xuất hiện trước comment gốc |

**Cách hiện thực rẻ nhất trong production:**

- **Sticky routing**: trong N giây sau khi ghi, route read của session đó về primary. Đơn giản, hiệu quả, dùng được ngay với Spring `@Transactional(readOnly=true)` + custom `AbstractRoutingDataSource`.
- **LSN token**: sau khi ghi, primary trả về LSN (PostgreSQL: `pg_current_wal_lsn()`). Client gửi kèm LSN ở request sau; replica so `pg_last_wal_replay_lsn()`, nếu chưa tới thì chờ hoặc chuyển về primary. PostgreSQL 19 có sẵn lệnh `WAIT FOR LSN` cho việc này, xem [Replication và read replica](../database-internals/05-phan-tan/05-01-replication-va-read-replica.md). Chính xác hơn sticky, nhưng cần truyền token xuyên qua các tầng.

### 2.5. Eventual Consistency

**Định nghĩa:** nếu ngừng ghi, cuối cùng mọi replica sẽ hội tụ về cùng giá trị. Không nói gì về *bao lâu*, và không nói gì về những gì bạn đọc được trong lúc đó.

Đây là bảo đảm cực yếu — về mặt hình thức nó gần như vô nghĩa ("cuối cùng" có thể là vô hạn). Giá trị thực tế của nó nằm ở việc **hội tụ được đảm bảo về mặt cơ chế**:

- **Anti-entropy**: định kỳ so sánh dữ liệu giữa các replica (Merkle tree ở Cassandra/Dynamo) và đồng bộ phần chênh
- **Read repair**: khi đọc thấy replica lệch, ghi đè giá trị mới nhất
- **Hinted handoff**: node nhận thay khi node đích chết, chuyển lại khi sống

**Giải quyết conflict:**

- **LWW (Last Write Wins)** theo timestamp — đơn giản, nhưng **mất dữ liệu âm thầm** khi clock skew. Không dùng cho tiền.
- **CRDT** — cấu trúc dữ liệu mà phép merge có tính giao hoán, kết hợp, lũy đẳng ⇒ hội tụ không cần đồng thuận. G-Counter, PN-Counter, OR-Set, LWW-Register. Redis Enterprise CRDB, Riak, Automerge dùng.
- **Trả conflict lên ứng dụng** — an toàn nhất, đắt nhất về mặt code.

---

## 3. Ví dụ trong domain cho vay / thanh toán

### 3.1. Đọc số dư sau khi giải ngân — cần linearizability

Luồng: `Disbursement Service` ghi bút toán → CSKH gọi API xem số dư → API đọc từ **read replica**.

Replica lag 300 ms. CSKH thấy số dư cũ, báo khách "chưa giải ngân". Khách đã nhận tiền.

Đây là vi phạm **read-your-writes ở mức hệ thống** (hai service khác nhau nhưng cùng một luồng nhân quả). Xử lý:

- Endpoint số dư **luôn** đọc primary. Không thương lượng.
- Hoặc: trả kèm `as_of_timestamp` và LSN, UI hiển thị "dữ liệu tính đến 10:32:04".

**Nguyên tắc:** *đọc để hiển thị* có thể eventual; *đọc để ra quyết định ghi* phải linearizable.

### 3.2. Kiểm tra hạn mức tín dụng — cần serializable, không chỉ linearizable

`CreditFacility` có hạn mức 500tr. Hai đơn vay 300tr được duyệt đồng thời. Mỗi transaction đọc `used = 0`, thấy còn chỗ, cùng ghi `used = 300`.

Đây **không phải** vấn đề replication — nó xảy ra ngay cả trên một PostgreSQL đơn lẻ ở mức `READ COMMITTED`. Đây là vấn đề isolation, không phải consistency model. Tên của nó tùy cách lưu:

- Cả hai cùng ghi đè cột `used` trên **một** dòng: **lost update**. `REPEATABLE READ` của PostgreSQL chặn được (transaction sau báo lỗi 40001).
- Mỗi đơn `INSERT` một dòng khoản vay **riêng** rồi hạn mức được tính bằng `SUM`: **write skew**. `REPEATABLE READ` để lọt, phải dùng `SERIALIZABLE` hoặc khóa dòng facility.

Cách chữa (xem thêm [bài 05](05-distributed-lock.md)):

| Cách | Cơ chế | Đánh giá |
|---|---|---|
| `SELECT ... FOR UPDATE` trên dòng facility | Pessimistic lock, serialize theo facility | Đơn giản, đúng, hot row nếu facility bị dùng nhiều |
| Version column + optimistic lock | Retry khi conflict | Tốt khi contention thấp |
| `CHECK (used_amount <= limit_amount)` + `UPDATE ... SET used = used + ?` | DB ép invariant, atomic | **Ưu tiên** — invariant nằm ở nơi không ai bypass được |
| `SERIALIZABLE` isolation | PostgreSQL SSI phát hiện và abort | Đúng về lý thuyết, cần retry loop toàn hệ thống |
| Distributed lock (Redis) | Lock theo facilityId | Thừa và kém an toàn hơn DB lock — xem bài 05 |

### 3.3. Phân loại nhóm nợ lan truyền — chấp nhận causal/eventual

Khách hàng bị chuyển nhóm 3 ở một khoản vay → theo quy định, các khoản vay khác của cùng khách phải nâng nhóm tương ứng. Đây là **invariant xuyên aggregate**.

Không thể (và không nên) ép linearizable xuyên nhiều aggregate. Thiết kế đúng:

- Phát `LoanGroupChanged` domain event qua **transactional outbox** (đảm bảo atomic với việc ghi DB)
- Consumer xử lý bất đồng bộ, **idempotent**, cập nhật các khoản vay khác
- Chấp nhận cửa sổ không nhất quán vài giây → phù hợp vì quyết định pháp lý là ở cuối ngày, không phải theo mili-giây
- Có **job đối soát** cuối ngày để bắt các trường hợp event bị mất

Đây là ví dụ mẫu mực: *chọn mô hình yếu hơn vì nghiệp vụ cho phép, và bù bằng đối soát.*

### 3.4. Kafka ordering và causal

Kafka đảm bảo thứ tự **trong một partition**. Nếu bạn key theo `loanAccountId`, mọi event của cùng một khoản vay đi cùng partition ⇒ có total order theo account ⇒ đủ để bảo toàn nhân quả *trong phạm vi account*. Giữa hai account khác nhau: không có bảo đảm nào.

Sai lầm hay gặp: key theo `customerId` để đảm bảo ordering theo khách, nhưng khách VIP có 50k giao dịch → **hot partition** (bài 10).

---

## 4. Trade-off

| Model | Latency ghi | Đọc từ replica | Available khi partition | Độ khó code | Dùng cho |
|---|---|---|---|---|---|
| Linearizable | Cao (1+ RTT quorum) | Không (hoặc cần ReadIndex) | **Không** | Thấp | Số dư, hạn mức, sổ cái, sequence |
| Sequential | Trung bình | Hạn chế | Không | Thấp | Ít dùng trực tiếp ở tầng storage |
| Causal | Thấp | Có (theo version) | **Có** | Trung bình–cao | Feed sự kiện, collaborative, audit trail |
| Session guarantees | Thấp | Có (sticky/LSN) | Có | Thấp | UI/UX web, mobile — **đa số API đọc** |
| Eventual | Thấp nhất | Có | Có | **Cao** (phải xử lý conflict) | Cache, search index, báo cáo, catalog |

**Quy tắc quyết định tôi dùng khi review thiết kế:**

1. Dữ liệu này có phải là **nguồn sự thật cho một quyết định tài chính** không? → linearizable, đọc primary.
2. Có invariant nào bị vi phạm nếu hai request đồng thời cùng đọc giá trị cũ không? → cần isolation (không chỉ consistency), ép ở tầng DB.
3. Nếu user thấy dữ liệu trễ 2 giây thì hậu quả là gì? → nếu chỉ là khó chịu, dùng session guarantee. Nếu là gọi điện đòi nợ sai người, thì không.
4. Có thể phát hiện và sửa sai lệch bằng đối soát định kỳ không? → nếu có, mô hình yếu chấp nhận được.

---

## 5. Best practices

- **Phân tầng API theo yêu cầu consistency.** Đặt tên rõ: `/balance` (primary, linearizable) vs `/balance-summary` (replica, có `as_of`). Đừng để một endpoint mơ hồ phục vụ cả hai mục đích.
- **Không bao giờ dùng LWW theo wall clock cho dữ liệu tiền tệ.** Clock skew vài trăm ms là chuyện thường; một bút toán biến mất là chuyện không thường.
- **Luôn trả về `as_of` / version cho dữ liệu đọc từ replica.** Nó biến một bug âm thầm thành thông tin hiển thị.
- **Ép invariant ở tầng thấp nhất có thể.** DB constraint > application check > convention. Application check chỉ đúng khi mọi đường ghi đều đi qua nó — điều không bao giờ đúng lâu dài.
- **Dùng transactional outbox thay vì dual write.** Ghi DB + gửi Kafka trong hai bước không có atomicity là nguồn của phần lớn sự cố mất event (xem bài 03).
- **Đối soát là một thành phần kiến trúc, không phải công cụ vá lỗi.** Với eventual consistency, job đối soát là *cách bạn đảm bảo* eventual thực sự xảy ra.

---

## 6. Lỗi production thường gặp

**1. Read replica cho luồng ghi tiếp theo.**
Spring `@Transactional(readOnly = true)` route về replica. Một service đọc trạng thái hồ sơ từ replica rồi quyết định chuyển bước. Replica lag → đọc trạng thái cũ → chuyển sai bước → hồ sơ kẹt. Lỗi này rất khó tái hiện ở môi trường test vì lag gần 0.
*Chữa:* mọi read-then-write phải nằm trong cùng một transaction ghi, hoặc đọc primary tường minh.

**2. Cache Redis không có invalidation đúng.**
Cache TTL 5 phút cho `customerProfile`. Cập nhật hồ sơ ghi DB nhưng evict cache ở một service khác, bất đồng bộ. Có cửa sổ mà cache mới bị nạp lại từ DB *trước khi* DB commit → cache giữ giá trị cũ nguyên 5 phút.
*Chữa:* evict sau commit (`TransactionSynchronization.afterCommit`), hoặc dùng CDC (Debezium) làm nguồn invalidation.

**3. Dual write DB + Kafka.**
```java
repo.save(loan);          // commit
kafka.send(event);        // process chết ở đây → event mất vĩnh viễn
```
Hoặc ngược lại (gửi trước, DB rollback → event ma). Không có thứ tự nào an toàn.
*Chữa:* outbox pattern.

**4. Đảo ngược thứ tự do retry.**
Consumer xử lý `LoanUpdated(v1)` lỗi → đẩy sang retry topic. Trong lúc đó `LoanUpdated(v2)` được xử lý thành công. Sau đó v1 retry thành công → **ghi đè v2**.
*Chữa:* mọi update mang version, consumer chỉ áp dụng nếu `event.version > current.version` (áp dụng có điều kiện, tự nhiên idempotent + chống đảo thứ tự).

**5. Đo replication lag sai.**
Dùng chênh lệch timestamp giữa primary và replica → phụ thuộc clock skew. Đúng hơn: dùng LSN byte-lag (`pg_wal_lsn_diff`) với PostgreSQL, `Seconds_Behind_Master` chỉ để tham khảo với MariaDB: nó bằng 0 khi replica đang rảnh, và vẫn có thể bằng 0 khi kết nối tới primary đã đứt mà luồng nhận chưa phát hiện ra.

---

## 7. Case production

### Jepsen và Amazon RDS for PostgreSQL 17.4, 2025: hai replica kể hai câu chuyện

**Bối cảnh.** RDS multi-AZ cluster cho một endpoint ghi (primary) và một endpoint đọc (các secondary). Replication là đồng bộ: commit chỉ trả về khi dữ liệu đã bền trên primary và ít nhất một secondary. Mức cô lập cao nhất dùng được trên mọi endpoint là `REPEATABLE READ`, tức Snapshot Isolation.

**Triệu chứng.** Cụm hoàn toàn khỏe, không ai gây lỗi, tải khoảng 150 transaction ghi và 1600 transaction đọc mỗi giây. Vài phút lại có một lần hai transaction bất đồng về **thứ tự** của hai lần ghi độc lập: bên này thấy A mà chưa thấy B, bên kia thấy B mà chưa thấy A. Hiện tượng này tên là Long Fork, và Snapshot Isolation cấm nó. Mọi bản được thử, từ 13.15 tới 17.4, đều có.

**Cơ chế.** Primary quyết định thứ tự transaction trở nên thấy được bằng một khóa trong bộ nhớ. Secondary thì theo thứ tự bản ghi trong WAL. Hai thứ tự này có thể khác nhau. Replication đồng bộ không giúp được: nó bảo đảm dữ liệu *có mặt*, không bảo đảm mọi nơi thấy theo *cùng thứ tự*.

**Cách xử lý.** Jepsen gợi ý: chỉ dùng endpoint ghi cho các transaction cần an toàn, hoặc bảo đảm mỗi transaction như vậy có ít nhất một lệnh ghi.

**Áp vào hệ thống của bạn.** Tìm những chỗ dùng dữ liệu đọc từ replica để so sánh hai thực thể với nhau, ví dụ đối chiếu tổng tiền ở hai bảng:

```java
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)  // đi replica
public ReconcileResult reconcile(LocalDate d) { ... }
```

Với loại việc này, cho chạy trên primary, hoặc chấp nhận kết quả lệch thoáng qua và chạy lại trước khi mở case.

**Giới hạn.** Jepsen ghi rõ đây là khảo sát ngắn. Bài test không gây lỗi và không failover. Nguyên nhân nằm ở PostgreSQL có replica đọc, không riêng gì RDS; một node PostgreSQL đơn không bị.

---

## 8. Câu hỏi Senior / Architect

**Q1. Phân biệt linearizability và serializability.**
Khung trả lời: linearizability là bảo đảm **recency** trên một object đơn lẻ, có ràng buộc real-time. Serializability là bảo đảm về **thứ tự tương đương tuần tự** của các transaction nhiều object, không ràng buộc real-time (một hệ Serializable có thể cho mọi transaction đọc snapshot từ 1 giờ trước và vẫn đúng định nghĩa). Kết hợp cả hai gọi là **strict serializable** — đây mới là thứ hầu hết người ta *nghĩ* là "strong consistency".

**Q2. R + W > N có cho bạn linearizability không?**
Không. Nó chỉ đảm bảo tập replica đọc và tập replica ghi giao nhau ⇒ đọc thấy *ít nhất một* replica có giá trị mới. Nhưng nếu ghi bị lỗi giữa chừng (một số replica đã ghi, một số chưa) và không có read-repair đồng bộ, hai lần đọc liên tiếp có thể cho hai kết quả khác nhau — vi phạm monotonic read, do đó vi phạm linearizability. Dynamo-style cần thêm cơ chế ghi lại (như Cassandra `SERIAL` với Paxos) để đạt linearizability.

**Q3. Hệ thống của bạn dùng consistency model nào, và tại sao?**
Câu hỏi bẫy: câu trả lời đúng không phải một model, mà là **bản đồ**: dữ liệu nào ở mức nào và vì sao. Nếu ứng viên trả lời một mức duy nhất cho toàn hệ thống, họ chưa từng thiết kế hệ thống đủ lớn.

**Q4. Khi nào eventual consistency là không chấp nhận được, kể cả khi nghiệp vụ nói "trễ vài giây cũng được"?**
Khi cửa sổ không nhất quán có thể bị **khai thác**. Ví dụ: kiểm tra hạn mức eventual → khách bắn 20 request song song trong 200 ms → vay vượt hạn mức. Nghiệp vụ nói "trễ vài giây không sao" vì họ hình dung một người dùng bình thường, không phải kẻ tấn công hoặc một retry loop bị lỗi.

**Q5. Vì sao causal consistency được coi là điểm ngọt lý thuyết?**
Vì nó nằm sát ranh giới: lên tới sequential là phải hy sinh A khi P xảy ra. Đi kèm điều kiện client bám một server (sticky). Trong thực tế nó ít được triển khai đầy đủ vì chi phí metadata và khó kết hợp với transaction nhiều object.

**Q6. Read-your-writes trong kiến trúc microservice có ý nghĩa gì, khi "session" trải trên nhiều service?**
Nó trở thành bài toán **truyền ngữ cảnh nhân quả** (causal token / LSN / HLC) xuyên qua các hop. Nếu không truyền, mỗi service tự quyết định đọc primary hay replica và bảo đảm bị phá vỡ ở ranh giới service. Đây là lý do nhiều hệ thống tài chính đơn giản hóa bằng cách: mọi read trong luồng ghi đều đi primary.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Jepsen, [Amazon RDS for PostgreSQL 17.4](https://jepsen.io/analyses/amazon-rds-for-postgresql-17.4), 29/04/2025, cập nhật 03/05/2025
- Jepsen, [Causal Consistency](https://jepsen.io/consistency/models/causal)
- MySQL 8.4, [Checking Replication Status](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/replication-administration-status.html) (trường hợp độ trễ bằng 0 sai)
- MariaDB, [SHOW REPLICA STATUS](https://mariadb.com/docs/server/reference/sql-statements/administrative-sql-statements/show/show-replica-status)

---

**Tiếp theo:** [`02-communication.md`](./02-communication.md) — các kênh giao tiếp và bảo đảm mà chúng thực sự cung cấp.
