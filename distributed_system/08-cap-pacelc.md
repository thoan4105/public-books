# 08 — CAP & PACELC

## 1. Khái niệm

### 1.1. Phát biểu chính xác của CAP

Định lý CAP (Brewer 2000, Gilbert & Lynch chứng minh 2002):

> Trong một hệ thống dữ liệu phân tán, khi xảy ra **network partition (P)**, bạn phải chọn giữa **consistency (C)** và **availability (A)**.

Ba định nghĩa phải chính xác, nếu không toàn bộ thảo luận trở nên vô nghĩa:

| Ký hiệu | Định nghĩa **chính xác** trong CAP | Cách hiểu sai phổ biến |
|---|---|---|
| **C** | **Linearizability** (bài 01) — không phải ACID-C, không phải "dữ liệu đúng" | "Dữ liệu không bị sai" |
| **A** | **Mọi** request tới **mọi** node không lỗi đều nhận được phản hồi **không lỗi**, trong thời gian hữu hạn | "Uptime cao", "99.99%" |
| **P** | Mạng được phép đánh rơi/trì hoãn tùy ý message giữa các node | "Hệ thống có nhiều node" |

### 1.2. Bốn cách hiểu sai cần loại bỏ

**Sai 1: "Chọn 2 trong 3."** Không phải. **P không phải lựa chọn** — mạng sẽ bị partition dù bạn có muốn hay không. Bạn chỉ chọn giữa C và A, và chỉ **trong lúc partition đang xảy ra**. Phát biểu đúng: *khi P, chọn C hoặc A*.

**Sai 2: "Hệ thống CA."** Một hệ phân tán "CA" chỉ tồn tại nếu bạn giả định mạng không bao giờ lỗi — tức là không phải hệ phân tán. RDBMS đơn node là CA theo nghĩa tầm thường (không có mạng giữa các bản sao). Gọi PostgreSQL với streaming replication là "CA" là sai.

**Sai 3: "A trong CAP = uptime."** A trong CAP là một điều kiện **tuyệt đối và lý thuyết**: *mọi* node không lỗi phải trả lời. Một hệ thống có 99.999% uptime vẫn là "CP" nếu trong lúc partition nó từ chối phục vụ ở phía thiểu số. Ngược lại, một hệ "AP" có thể có uptime tệ vì lý do khác (GC, quá tải).

**Sai 4: "MongoDB là CP, Cassandra là AP, xong."** Phân loại này quá thô. Cả hai đều có consistency level cấu hình được **theo từng thao tác**. Cassandra với `QUORUM` khác hẳn Cassandra với `ONE`. Câu hỏi đúng là: *thao tác này, với cấu hình này, chọn gì khi partition?*

### 1.3. Vì sao CAP không còn đủ hữu ích

CAP chỉ nói về **lúc partition** — một trạng thái hiếm (nhưng không phải không xảy ra). Nó không nói gì về 99.9% thời gian còn lại, khi hệ thống chạy bình thường. Nhưng chính trong thời gian bình thường đó, bạn vẫn phải đánh đổi: **muốn nhất quán hơn thì phải chờ nhiều node hơn ⇒ latency cao hơn.**

Đây là lỗ hổng mà PACELC lấp.

---

## 2. PACELC

### 2.1. Phát biểu

Daniel Abadi (2012):

> **If (P)artition, choose (A)vailability or (C)onsistency; **E**lse, choose (L)atency or (C)onsistency.

Viết gọn: `PA/EL`, `PC/EC`, `PA/EC`, `PC/EL`.

Vế **ELC** mới là vế quan trọng trong vận hành hàng ngày. Nó nói: ngay cả khi mạng hoàn toàn khỏe mạnh, nếu bạn muốn linearizability, bạn phải trả bằng latency (chờ quorum, chờ replica đồng bộ). Không có bữa trưa miễn phí.

### 2.2. Phân loại một số hệ thống

| Hệ thống | PACELC | Giải thích |
|---|---|---|
| PostgreSQL (sync replication, `remote_apply`) | **PC/EC** | Partition với standby → primary chặn ghi. Bình thường → chờ standby apply, latency cao |
| PostgreSQL (async replication) | **PA/EL** ở tầng replica | Primary vẫn ghi khi standby mất; đọc replica có thể cũ |
| MariaDB semi-sync | PC/EC (có `rpl_semi_sync_master_timeout` → tự rơi về async, thành PA/EL) | Chú ý: timeout khiến nó **âm thầm đổi loại** |
| MongoDB (`w:majority`, `readConcern:linearizable`) | **PC/EC** | Chờ đa số |
| Cassandra (`ONE`) | **PA/EL** | Ưu tiên khả dụng và tốc độ |
| Cassandra (`QUORUM`) | PC/EC-ish | Nhưng vẫn không linearizable (bài 07) |
| DynamoDB (eventually consistent read) | **PA/EL** | |
| DynamoDB (strongly consistent read) | PC/EC | Đắt hơn 2× về RCU |
| Kafka (`acks=all`, `unclean=false`) | **PC/EC** | Mất đa số/ISR → dừng ghi |
| Redis Cluster | **PA/EL** | Replication bất đồng bộ; failover có thể mất ghi |
| etcd / ZooKeeper / Consul | **PC/EC** | Consensus, thiểu số tự dừng |
| Spanner | **PC/EC** | Nhưng dùng TrueTime để giảm chi phí latency |
| DNS | **PA/EL** | Ví dụ kinh điển của eventual consistency ở quy mô toàn cầu |

**Điểm đáng chú ý về MariaDB semi-sync:** khi timeout, master tự chuyển sang async mà không báo lỗi cho ứng dụng. Bạn nghĩ mình đang PC/EC nhưng thực tế đã là PA/EL. Đây là ví dụ điển hình của "cấu hình mặc định che giấu đánh đổi".

---

## 3. Ví dụ trong domain: bản đồ CAP của một hệ thống cho vay

Một hệ thống thật không có **một** vị trí trên bản đồ CAP. Nó có nhiều, theo từng loại dữ liệu.

| Dữ liệu / thao tác | Chọn | Lý do | Hiện thực |
|---|---|---|---|
| Sổ cái, bút toán, số dư | **CP** | Sai một đồng là sự cố pháp lý. Thà từ chối giao dịch còn hơn ghi sai | PG primary, sync/quorum replication, không đọc replica |
| Kiểm tra hạn mức tín dụng | **CP** | Bất biến "không vượt hạn mức" phải tuyệt đối | Atomic conditional update trên primary |
| Xét duyệt tự động (scoring) | **CP** cho quyết định, nhưng chấp nhận từ chối phục vụ | Ra quyết định sai tệ hơn không ra quyết định | Nếu bureau không tới được → đưa hồ sơ sang duyệt tay, **không** đoán |
| Danh mục sản phẩm vay | **AP** | Hiển thị lãi suất cũ vài giây là chấp nhận được | Cache Redis, CDN, eventual |
| Hồ sơ khách hàng (đọc) | **AP** | Xem thông tin cũ vài giây không gây hại | Read replica + hiển thị `as_of` |
| Lịch sử giao dịch (xem) | **AP** | Như trên | Read replica / search index |
| Thông báo, SMS | **AP** | Trễ chấp nhận được, mất thì gửi lại | Kafka, at-least-once |
| Báo cáo quản trị | **AP** | Trễ vài phút chấp nhận | Data warehouse, CDC |
| Xác thực / phiên đăng nhập | **AP** thiên về A | Không đăng nhập được là sự cố lớn hơn phiên hơi cũ | Redis, JWT stateless |

**Nguyên tắc rút ra:** *Đường ghi tiền là CP. Đường đọc để hiển thị là AP. Ranh giới giữa hai bên phải tường minh trong kiến trúc.*

### 3.2. Một tình huống cụ thể: partition giữa app và bureau CIC

App gọi CIC để lấy điểm tín dụng. CIC không phản hồi (timeout).

Lựa chọn AP: dùng điểm cũ đã cache, tiếp tục duyệt. **Sai** — điểm tín dụng có thể đã thay đổi vì khách vừa vay nơi khác; duyệt dựa trên dữ liệu cũ là rủi ro tín dụng thật.

Lựa chọn CP: từ chối duyệt tự động, chuyển sang luồng duyệt tay. **Đúng** — hy sinh availability của luồng tự động để giữ tính đúng đắn của quyết định.

Nhưng lưu ý: "CP" ở đây không có nghĩa là trả lỗi 500 cho khách. Nó có nghĩa là **degrade một cách có thiết kế**: hồ sơ vẫn được nhận, chỉ là đi con đường khác. Đây là khác biệt giữa CP tốt và CP tồi.

### 3.3. Một tình huống nguy hiểm: partition giữa hai DC

Hệ thống có DC chính và DC dự phòng, replication bất đồng bộ. Mạng giữa hai DC đứt.

- Nếu có cơ chế **tự động failover** dựa trên "DC chính không phản hồi" → DC dự phòng lên primary → **split brain**, hai primary cùng ghi, dữ liệu phân kỳ, không merge được với dữ liệu tài chính.
- Đây là lý do failover cross-DC trong ngân hàng thường là **thủ công có kiểm soát**, hoặc dùng witness/arbiter ở địa điểm thứ ba để có quorum thật.

Kết luận: **automatic failover không có quorum là công thức tạo split brain.** Nếu chỉ có hai địa điểm, bạn cần địa điểm thứ ba (dù chỉ chứa một arbiter nhẹ) để có đa số.

---

## 4. Trade-off

### 4.1. Bảng quyết định

| Câu hỏi | Nếu "có" → thiên về C | Nếu "có" → thiên về A |
|---|---|---|
| Dữ liệu sai gây mất tiền hoặc rủi ro pháp lý? | ✓ | |
| Có bất biến toàn cục (hạn mức, số dư ≥ 0)? | ✓ | |
| Sai sót phát hiện được và sửa được sau bằng đối soát? | | ✓ |
| Từ chối phục vụ gây mất doanh thu lớn hơn rủi ro sai? | | ✓ |
| Thao tác có tính giao hoán (đếm, thêm vào tập)? | | ✓ |
| Người dùng có thể chấp nhận "thử lại sau"? | ✓ | |

### 4.2. Chi phí của C ở vế E (latency)

| Cấu hình | Latency ghi thêm | Mất dữ liệu khi node chết |
|---|---|---|
| Async replication | ~0 | Có (RPO > 0) |
| Semi-sync (chờ nhận, chưa apply) | +1 RTT | Rất ít |
| Sync replication (chờ apply) | +1 RTT + fsync + apply | Không |
| Quorum (3 node, 1 AZ) | +1–2 ms | Không (với 1 lỗi) |
| Quorum (3 node, cross-region) | **+60–150 ms** | Không (với 1 lỗi) |

Con số cuối cùng là lý do vì sao "consistency toàn cầu" không phải là quyết định kỹ thuật đơn thuần mà là quyết định sản phẩm.

---

## 5. Best practices

1. **Đừng phân loại "hệ thống của tôi là CP hay AP".** Hãy vẽ **bản đồ theo từng loại dữ liệu** như bảng ở mục 3.1. Đây là artifact thiết kế thật sự có giá trị.
2. **Ghi rõ hành vi khi partition cho từng luồng.** "Khi mất kết nối tới X thì luồng Y sẽ ..." — nếu không viết ra, hành vi thực tế sẽ là bất kỳ thứ gì mà framework mặc định làm.
3. **CP không có nghĩa là trả 500.** Thiết kế **graceful degradation**: chuyển sang luồng thủ công, xếp hàng để xử lý sau, trả kết quả một phần với cảnh báo rõ ràng.
4. **Cảnh giác với cấu hình âm thầm đổi loại** — semi-sync timeout, `unclean.leader.election`, sloppy quorum. Những thứ này biến hệ CP thành AP mà không ai biết.
5. **Không tự động failover khi không có quorum thật.** Hai địa điểm cần một arbiter ở địa điểm thứ ba.
6. **Đo và kiểm chứng:** thực sự thử ngắt mạng trong môi trường staging. Rất nhiều hệ thống có tài liệu nói "CP" nhưng hành xử "AP" khi test.
7. **Với AP, đối soát là bắt buộc**, không phải tùy chọn (bài 01, 12).

---

## 6. Lỗi production thường gặp

**1. Nói "chúng ta chọn AP cho tốc độ" rồi đặt số dư vào Redis.** Redis Cluster failover có thể mất ghi đã ack. Số dư sai. Đây là chọn AP cho dữ liệu bắt buộc CP.

**2. Tự động failover DB giữa hai DC.** Split brain, hai primary. Kịch bản khôi phục sau đó (merge hai chuỗi bút toán phân kỳ) thường không tồn tại.

**3. Semi-sync timeout không được giám sát.** Hệ thống chạy async trong nhiều tuần mà không ai biết, cho tới khi failover và phát hiện mất dữ liệu.

**4. Đọc từ replica trong luồng ghi.** Đã nêu ở bài 01 — đây thực chất là chọn A ở nơi cần C mà không nhận ra.

**5. Circuit breaker mở → trả về giá trị mặc định.** Ví dụ: không gọi được service kiểm tra blacklist → mặc định "không nằm trong blacklist" → cho vay. Fallback **phải fail-closed** với các kiểm tra an toàn, fail-open chỉ cho các tính năng phụ trợ. Đây là quyết định CAP ẩn trong một dòng code fallback.

**6. Hiểu A trong CAP là SLA uptime** rồi kết luận "chúng tôi cần AP vì SLA 99.99%". Hai thứ không liên quan; một hệ CP hoàn toàn có thể đạt 99.99% nếu partition hiếm.

**7. Multi-region active-active cho dữ liệu có bất biến toàn cục.** Hai region cùng cho phép ghi vào cùng tài khoản → không thể vừa active-active vừa giữ bất biến số dư, trừ khi có consensus cross-region (và trả giá latency). Nhiều dự án phát hiện điều này quá muộn.

---

## 7. Câu hỏi Senior / Architect

**Q1. Phát biểu CAP.**
Đáp án tốt nhấn mạnh: P không phải lựa chọn; đánh đổi chỉ xảy ra *trong lúc* partition; C là linearizability chứ không phải ACID-C; A là "mọi node không lỗi đều trả lời", không phải uptime.

**Q2. Hệ thống của bạn là CP hay AP?**
Câu trả lời đúng không phải một từ. Đúng: *"Tùy dữ liệu. Sổ cái và hạn mức là CP — thà từ chối còn hơn sai. Danh mục sản phẩm và lịch sử giao dịch là AP — đọc từ replica, chấp nhận trễ, có `as_of`. Ranh giới nằm ở: dữ liệu này có phải nguồn sự thật cho một quyết định tài chính không."*

**Q3. PACELC bổ sung gì so với CAP?**
Vế ELC: ngay cả khi không partition, vẫn có đánh đổi giữa latency và consistency. Đây mới là đánh đổi bạn trả tiền hàng ngày, còn CAP là đánh đổi bạn trả trong sự cố hiếm. PACELC thực dụng hơn cho việc thiết kế.

**Q4. Vì sao "CA system" là vô nghĩa trong hệ phân tán?**
Vì P không thể loại trừ. Nói CA tương đương với nói "chúng tôi giả định mạng không bao giờ lỗi" — một giả định luôn sai theo thời gian đủ dài. Trong thực tế, hệ thống tự nhận CA thường là hệ CP mà không có kế hoạch cho partition, hoặc hệ AP mà không nhận ra mình đang mất dữ liệu.

**Q5. Cho một ví dụ trong hệ thống của bạn nơi bạn chọn A và chấp nhận C yếu.**
Trả lời tốt phải kèm **cơ chế bù**: chọn A ở đâu, dữ liệu sai lệch được phát hiện bằng gì (đối soát), sửa bằng gì, và trong bao lâu. Chọn A mà không có cơ chế phát hiện sai lệch là chọn A một cách vô trách nhiệm.

**Q6. Partition xảy ra giữa hai DC. Bạn muốn hệ thống làm gì?**
Cần trả lời được: (a) ai có quyền ghi (dựa trên quorum hay quyết định thủ công), (b) phía kia làm gì (read-only hay từ chối hoàn toàn), (c) khi mạng hồi phục thì đồng bộ lại thế nào, (d) nếu cả hai đã ghi thì merge ra sao — và nếu câu trả lời cho (d) là "không thể merge", thì (a) phải được thiết kế để (d) không bao giờ xảy ra.

**Q7. Định lý CAP có bị "vượt qua" bởi các hệ thống mới như Spanner không?**
Không. Spanner vẫn là CP — khi mất quorum, nó dừng phục vụ. Điều Spanner làm được là **giảm chi phí latency của C** (vế E trong PACELC) bằng TrueTime và hạ tầng mạng riêng, và làm cho partition **hiếm tới mức** availability thực tế đạt 99.999%. Đó là kỹ thuật giảm xác suất P, không phải phá vỡ định lý.

---

**Tiếp theo:** [`09-replication.md`](./09-replication.md)
