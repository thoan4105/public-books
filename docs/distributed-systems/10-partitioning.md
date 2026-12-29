# 10 — Partitioning (Sharding)

!!! info "Phiên bản"
    Đã rà lại ngày 2026-12-29 theo các tài liệu gốc ghi ở cuối bài. Phần PostgreSQL theo bản 19, Kafka theo 4.4, Cassandra theo cấu hình mặc định hiện hành.

## 1. Khái niệm

### 1.1. Replication giải quyết gì, partitioning giải quyết gì

| | Replication | Partitioning |
|---|---|---|
| Bài toán | Độ bền, khả dụng, scale **đọc** | Scale **ghi**, scale **dung lượng** |
| Mỗi node chứa | Toàn bộ dữ liệu | **Một phần** dữ liệu |
| Giới hạn phá bỏ | Một node chết | Một node không đủ CPU/IO/đĩa cho toàn bộ ghi |

Hai kỹ thuật này **luôn đi cùng nhau** trong hệ thống lớn: partition để chia, replicate mỗi partition để bền. Kafka làm chính xác điều đó (partition × replication factor).

### 1.2. Partitioning quan trọng vì nó tạo ra "single writer"

Điểm mà nhiều người bỏ qua: partitioning không chỉ để scale. Nó là **cách rẻ nhất để có tuần tự hóa mà không cần lock hay consensus**.

Nếu mọi thao tác lên `accountId = X` đều đi vào cùng một partition và partition đó có đúng một writer, thì:

- Các thao tác lên X được xử lý tuần tự ⇒ không có race
- Không cần distributed lock (bài 05)
- Không cần consensus cho từng thao tác (bài 07)
- Bất biến cục bộ của X được đảm bảo bằng logic đơn luồng đơn giản

Đây là lý do vì sao **chọn partition key là một quyết định kiến trúc, không phải chi tiết triển khai**. Nó quyết định bất biến nào bạn có thể ép rẻ và bất biến nào bạn phải trả giá đắt.

---

## 2. Cơ chế

### 2.1. Ba chiến lược cơ bản

**(a) Range partitioning** — chia theo khoảng giá trị.

```sql
CREATE TABLE txn (id BIGINT, txn_date DATE, ...) PARTITION BY RANGE (txn_date);
CREATE TABLE txn_2026_08 PARTITION OF txn FOR VALUES FROM ('2026-08-01') TO ('2026-09-01');
```

- ✅ Range query hiệu quả (`WHERE txn_date BETWEEN ...` chỉ chạm vài partition)
- ✅ Dọn dữ liệu cũ bằng `DROP PARTITION` — thao tác metadata, không phải `DELETE` hàng triệu dòng
- ❌ **Hot spot**: dữ liệu mới nhất luôn vào partition cuối ⇒ mọi ghi đổ vào một chỗ

**(b) Hash partitioning** — `hash(key) mod N`.

- ✅ Phân bố đều
- ❌ Mất khả năng range query (phải quét mọi partition)
- ❌ **Thay đổi N làm xáo trộn gần như toàn bộ dữ liệu**

**(c) Directory / lookup based** — một bảng ánh xạ key → partition.

- ✅ Linh hoạt tối đa, di chuyển từng key được
- ❌ Thêm một lần tra cứu, và bảng lookup trở thành điểm nghẽn / SPOF

### 2.2. Consistent hashing

Giải bài toán "đổi N làm xáo trộn tất cả".

Ý tưởng: ánh xạ cả node và key lên một vòng tròn hash (0 → 2³²). Key thuộc về node đầu tiên theo chiều kim đồng hồ. Thêm/bớt một node chỉ ảnh hưởng đến các key nằm giữa node đó và node kế trước ⇒ trung bình chỉ **K/N** key phải di chuyển (thay vì gần như tất cả).

**Vấn đề và cách chữa — virtual node:** với ít node thật, phân bố trên vòng rất lệch. Giải pháp: mỗi node vật lý được ánh xạ thành nhiều điểm ảo trên vòng. Nhiều hơn không phải lúc nào cũng tốt: Cassandra từng dùng 256, nay mặc định là 16 kèm thuật toán chọn vị trí cho đều. Phân bố đều hơn, và khi một node chết, tải của nó được chia cho **nhiều** node khác thay vì dồn hết vào một node kế tiếp.

Cassandra, DynamoDB, Riak, và các hệ cache phân tán đều dùng cơ chế này.

**Lưu ý:** consistent hashing giải quyết *rebalancing*, không giải quyết *hot key*. Một key nóng vẫn nóng dù ở node nào.

### 2.3. Cách Kafka làm (và vì sao thiết kế của nó khác)

Kafka **không** dùng consistent hashing. Nó dùng `hash(key) % numPartitions` với số partition **cố định**.

Lý do: partition trong Kafka không chỉ là đơn vị lưu trữ mà là **đơn vị ordering**. Nếu partition của một key thay đổi, thứ tự các message của key đó bị phá vỡ giữa partition cũ và mới. Kafka chọn cách đơn giản: **không cho giảm số partition, và tăng số partition sẽ phá vỡ ordering cho các key bị ánh xạ lại**.

Hệ quả thực tế:

> **Chọn số partition ngay từ đầu, dư ra một cách có tính toán.** Tăng partition sau này với một topic có key-based ordering là thao tác gây gián đoạn ngữ nghĩa.

Cách ước lượng: `numPartitions = max(throughput_mục_tiêu / throughput_một_partition, số_consumer_tối_đa_mong_muốn)`, rồi nhân hệ số dự phòng 2–3×. Thông lượng một partition phải tự đo với cỡ message của bạn; giới hạn thực tế thường là số consumer bạn muốn chạy song song.

Nhưng đừng quá tay: mỗi partition tốn file handle, memory ở broker, và làm tăng thời gian rebalance/failover. KRaft (bắt buộc từ Kafka 4) đã bỏ được đoạn controller mới phải nạp lại toàn bộ metadata từ ZooKeeper, nhưng chi phí trên broker thì vẫn còn.

### 2.4. Hot partition — vấn đề thực tế nhất

Phân bố khóa trong dữ liệu thật gần như không bao giờ đều. Một vài ví dụ trong lending:

| Partition key | Vấn đề |
|---|---|
| `customerId` | Khách doanh nghiệp có 50k giao dịch/ngày, khách cá nhân có 5 |
| `branchId` | Chi nhánh Hà Nội gấp 50 lần chi nhánh tỉnh |
| `productId` | 80% khoản vay thuộc một sản phẩm chủ lực |
| `txn_date` | Mọi ghi mới vào partition hôm nay |
| `status` | 95% bản ghi ở trạng thái `ACTIVE` |

**Các kỹ thuật giảm nhiệt:**

1. **Composite key**: `customerId + productType` — chia nhỏ khách lớn, nhưng mất ordering theo customer.
2. **Salting có kiểm soát**: `hash(customerId) % 10 + ":" + customerId` cho các key nóng đã biết. Ordering chỉ còn trong mỗi salt bucket ⇒ chỉ dùng khi ordering theo customer không bắt buộc.
3. **Đổi granularity của ordering**: hỏi lại nghiệp vụ — thứ tự có thực sự cần theo customer, hay chỉ cần theo **account**? Thường là theo account, và `accountId` phân bố đều hơn nhiều. **Đây thường là câu trả lời đúng.**
4. **Tách luồng riêng cho key nóng**: khách VIP đi topic/queue riêng với tài nguyên riêng.

### 2.5. Chọn partition key — khung quyết định

Bốn câu hỏi, theo thứ tự:

1. **Bất biến nào cần được tuần tự hóa?** → key phải bao trùm phạm vi của bất biến đó. Nếu bất biến là "số dư tài khoản không âm", key phải là `accountId`.
2. **Query nào chạy nhiều nhất?** → key nên có mặt trong `WHERE` của query đó, nếu không mọi query đều là scatter-gather.
3. **Phân bố có đều không?** → kiểm tra bằng dữ liệu thật, không bằng trực giác. `SELECT key, count(*) FROM t GROUP BY 1 ORDER BY 2 DESC LIMIT 20`.
4. **Có tăng đơn điệu không?** → nếu có (timestamp, auto-increment ID), bạn sẽ có hot partition ở cuối.

**Xung đột thường gặp:** bất biến cần `accountId`, nhưng query phổ biến nhất là "tất cả giao dịch trong ngày X". Hai yêu cầu mâu thuẫn. Cách giải: partition chính theo `accountId` (cho ghi và bất biến), và một **index/view thứ cấp** theo ngày (cho đọc) — chấp nhận nó eventual.

### 2.6. Secondary index: local vs global

| | Local (document-partitioned) | Global (term-partitioned) |
|---|---|---|
| Index nằm ở | Cùng partition với dữ liệu | Partition riêng theo giá trị index |
| Ghi | Nhanh (một partition) | **Chậm** (ghi chéo partition, cần distributed transaction hoặc eventual) |
| Đọc | **Scatter-gather** mọi partition | Một partition |
| Ví dụ | Elasticsearch shard, MongoDB index, PG partition-local index | DynamoDB GSI, Cassandra materialized view |

**Trong PostgreSQL declarative partitioning:** index trên bảng cha thực chất tạo index trên từng partition (local). Một `UNIQUE` constraint chỉ ép được **trong partition** trừ khi partition key nằm trong cột unique. Đây là hạn chế rất quan trọng:

```sql
-- KHÔNG được: unique toàn cục trên bảng partition không chứa partition key
ALTER TABLE txn ADD CONSTRAINT uk_ref UNIQUE (txn_ref);   -- lỗi

-- Được, nhưng chỉ unique trong phạm vi (txn_date, txn_ref)
ALTER TABLE txn ADD CONSTRAINT uk_ref UNIQUE (txn_date, txn_ref);
```

Hệ quả trực tiếp cho bài 04: nếu bạn partition bảng idempotency theo ngày, unique constraint chỉ có tác dụng trong ngày đó. Nếu retry đến vào ngày hôm sau (qua nửa đêm), nó rơi vào partition khác và **không bị chặn**. Đây là một bug rất khó tìm.

*Chữa:* đưa ngày vào chính key (`idem_key` chứa business date), hoặc không partition bảng idempotency mà dọn bằng `DELETE` theo lô, hoặc partition theo hash của key thay vì theo ngày.

### 2.7. Rebalancing

**Nguyên tắc: đừng dùng `hash mod N`** nếu N sẽ thay đổi.

Các cách tốt hơn:

| Cách | Cơ chế | Ví dụ |
|---|---|---|
| **Fixed partitions** | Tạo sẵn nhiều partition hơn số node (ví dụ 1024 partition cho 4 node), di chuyển nguyên partition khi thêm node | Elasticsearch, Riak |
| **Dynamic partitioning** | Partition tự tách khi vượt ngưỡng kích thước, tự gộp khi nhỏ | HBase region, MongoDB chunk |
| **Consistent hashing + vnode** | Như 2.2 | Cassandra |

**Fixed partitions với số lượng lớn là lựa chọn đơn giản và mạnh nhất cho hầu hết trường hợp tự xây.** Ánh xạ `key → logical_partition (0..1023) → physical_node` cho phép thêm node mà chỉ cần di chuyển một số logical partition, và bảng ánh xạ nhỏ đủ để giữ trong memory / etcd.

**Rebalancing tự động hay thủ công?** Tự động nguy hiểm: một node chậm bị coi là chết → rebalance → chuyển dữ liệu → tăng tải mạng → các node khác chậm theo → rebalance tiếp → cascade. Nhiều hệ thống trưởng thành để rebalancing là thao tác **có người phê duyệt**.

---

### 2.8. Cell: chia cả hệ thống, không chỉ chia dữ liệu

Partition chia **dữ liệu**. Cell chia luôn cả **ứng dụng phục vụ nó**: mỗi cell là một bản đầy đủ và độc lập, phục vụ một nhóm khách hàng, có kích thước tối đa cố định.

| | Thêm máy vào một cụm chung | Thêm cell |
|---|---|---|
| Lỗi lan tới đâu | Toàn bộ khách hàng | Khách hàng của một cell |
| Quy mô mỗi cụm | Tăng mãi, luôn ở mức **chưa từng thử** | Cố định, đã test tới trần |
| Deploy | Rủi ro trên tất cả | Từng cell một |
| Cái giá | Rẻ, đơn giản | Lớp định tuyến, tài nguyên dư, công cụ vận hành cho nhiều cell |

Cột "quy mô" là lý do ít người nghĩ tới. Có những giới hạn chỉ lộ ra ở một kích thước mà bạn chưa từng chạy; case ở mục 7 là một ví dụ.

---

## 3. Ví dụ trong domain

### 3.1. Partition bảng giao dịch trong PostgreSQL

```sql
CREATE TABLE txn (
    id          BIGSERIAL,
    account_id  BIGINT       NOT NULL,
    txn_date    DATE         NOT NULL,
    amount      NUMERIC(19,4) NOT NULL,
    txn_ref     VARCHAR(64)  NOT NULL,
    PRIMARY KEY (txn_date, id)                     -- partition key phải nằm trong PK
) PARTITION BY RANGE (txn_date);

CREATE INDEX ON txn (account_id, txn_date DESC);   -- local index trên mỗi partition
```

Lợi ích thật sự:

- **`DROP PARTITION` thay cho `DELETE`** khi hết thời hạn lưu trữ — thao tác giây, không sinh bloat, không cần `VACUUM` nặng
- **Partition pruning**: query có `WHERE txn_date >= ...` chỉ đọc partition liên quan → giảm IO đáng kể
- Index nhỏ hơn cho mỗi partition → nhiều khả năng nằm trong shared buffers
- `VACUUM`/`ANALYZE` chạy song song trên các partition

Cạm bẫy:

- Query **không có** `txn_date` phải quét mọi partition → chậm hơn bảng không partition. Đây là lý do partitioning có thể làm hệ thống **chậm đi** nếu chọn key sai.
- Cần job tạo partition tương lai (`pg_partman` hoặc cron). Quên tạo → INSERT lỗi lúc 00:00.
- Quá nhiều partition làm tăng thời gian lập kế hoạch và bộ nhớ. Tài liệu PostgreSQL nói planner xử lý ổn tới vài nghìn partition, **với điều kiện** truy vấn loại bỏ được gần hết ngay lúc lập kế hoạch.

### 3.2. Partition key cho Kafka topic `loan.events`

| Ứng viên | Ordering đảm bảo | Phân bố | Kết luận |
|---|---|---|---|
| `customerId` | Theo khách | **Lệch** (khách VIP) | Chỉ khi thật sự cần ordering theo khách |
| `loanAccountId` | Theo khoản vay | Đều | ✅ **Chọn cái này** |
| `null` (round-robin) | Không | Rất đều | Chỉ cho event không cần thứ tự |
| `branchId` | Theo chi nhánh | Rất lệch | ❌ |

`loanAccountId` là đúng vì: (a) hầu hết bất biến nghiệp vụ nằm ở phạm vi khoản vay, (b) phân bố đều tự nhiên, (c) một khoản vay không có quá nhiều event nên không tạo hot partition.

Nếu có nghiệp vụ thật sự cần ordering xuyên các khoản vay của một khách (ví dụ tính tổng dư nợ để phân loại nhóm), xử lý bằng cách khác: đọc trạng thái hiện tại từ DB thay vì dựa vào thứ tự event.

### 3.3. Khi nào chưa cần shard database

Trước khi shard, hãy cạn kiệt các phương án rẻ hơn theo thứ tự:

1. Tối ưu query và index (rẻ nhất, làm trước)
2. Connection pooling đúng (pgbouncer), giảm số connection
3. Read replica cho đọc
4. Partition bảng lớn trong cùng một instance
5. Tách bảng lạnh sang archive
6. Scale up (vertical) — một máy 64 core / 512 GB RAM đi rất xa
7. Tách theo domain (functional sharding): loan DB, customer DB, ledger DB
8. **Rồi mới** shard theo key

Sharding thêm chi phí vĩnh viễn: không còn transaction xuyên shard, không còn `JOIN` tự nhiên, không còn `UNIQUE` toàn cục, backup/restore phức tạp, migration schema × N. Với vài triệu khoản vay, bước 6–7 thường là đủ và bước 8 là quá sớm.

---

## 4. Trade-off

| Chiến lược | Range query | Phân bố | Rebalance | Hot spot | Dùng khi |
|---|---|---|---|---|---|
| Range | ✅ Tốt nhất | ❌ Lệch | Dễ (chia đôi) | ❌ Cao (dữ liệu mới) | Time-series, cần TTL |
| Hash | ❌ Scatter | ✅ Đều | ❌ Khó nếu `mod N` | ✅ Thấp | Point lookup theo key |
| Consistent hash + vnode | ❌ Scatter | ✅ Đều | ✅ Dễ | ✅ Thấp | Cluster co giãn |
| Fixed logical partitions | ❌ Scatter | ✅ Đều | ✅ Dễ | ✅ Thấp | **Tự xây — lựa chọn tốt nhất** |
| Directory | Tùy | ✅ Điều chỉnh được | ✅ Dễ nhất | Kiểm soát được | Cần đặt key nóng riêng |

---

## 5. Best practices

1. **Chọn partition key theo bất biến nghiệp vụ trước, theo query pattern sau, và kiểm tra phân bố bằng dữ liệu thật.**
2. **Đo phân bố trước khi quyết định.** Trực giác về "khách hàng phân bố đều" gần như luôn sai.
3. **Với Kafka: chọn số partition dư ngay từ đầu.** Tăng sau sẽ phá ordering.
4. **Với PostgreSQL: partition key phải nằm trong mọi UNIQUE constraint và PK.** Hiểu rõ hệ quả với idempotency (mục 2.6).
5. **Tự động tạo partition tương lai** (`pg_partman`) và **cảnh báo** khi partition sắp hết.
6. **Đừng shard sớm.** Cạn kiệt các phương án ở mục 3.3 trước.
7. **Thiết kế để tránh query xuyên shard** trong đường nóng; chấp nhận scatter-gather cho báo cáo.
8. **Giám sát độ lệch partition**: `kafka_log_size` theo partition, số dòng theo partition trong PG. Lệch >3× là dấu hiệu cần xem lại key.
9. **Khi cần cả ordering theo A và query theo B**: partition theo A, dựng projection/index eventual theo B. Đừng cố có cả hai ở cùng một nơi.

---

## 6. Lỗi production thường gặp

**1. Kafka key = `customerId`, một khách chiếm 60% traffic.** Một consumer quá tải, các consumer khác nhàn rỗi. Lag của partition đó tăng vô hạn. Không scale được bằng cách thêm consumer.

**2. Tăng số partition trên topic đang chạy** → key được ánh xạ lại → message của cùng một account nằm ở hai partition → thứ tự bị đảo → trạng thái sai. Rất khó phát hiện vì nó chỉ ảnh hưởng một phần key.

**3. Partition PostgreSQL theo ngày nhưng query chính không có `txn_date`.** Mọi query quét toàn bộ partition → chậm hơn trước khi partition. Partitioning làm giảm hiệu năng.

**4. Quên tạo partition cho tháng tiếp theo.** 00:00:01 ngày 1, mọi INSERT lỗi `no partition of relation found for row`. Sự cố sạch sẽ và hoàn toàn tránh được.

**5. Unique constraint trên bảng partition không có tác dụng toàn cục.** Đã nêu — đặc biệt nguy hiểm với bảng idempotency.

**6. `DELETE` hàng chục triệu dòng thay vì `DROP PARTITION`.** Sinh dead tuple khổng lồ, `autovacuum` chạy nhiều giờ, bloat, hiệu năng sụp. Đây là lý do chính đáng nhất để partition bảng lịch sử.

**7. Quá nhiều partition.** 50k partition trong PostgreSQL → thời gian planning query tăng vọt, `pg_class` lớn. Quá nhiều partition trong Kafka → tốn file handle và bộ nhớ broker, khởi động lại lâu.

**8. Shard theo `id % N` rồi cần thêm node.** Thêm một node vào N node là phải di chuyển khoảng N/(N+1) dữ liệu. Với TB dữ liệu và hệ thống 24/7, đây là dự án nhiều tháng.

**9. Transaction xuyên shard được thêm vào "tạm thời".** Một khi có, nó không bao giờ bị gỡ, và mọi lợi ích của sharding bị xói mòn.

---

## 7. Case production

### AWS Kinesis, 25/11/2020: thêm máy làm sập cả đội máy

**Bối cảnh.** Kinesis có hai tầng. Back-end đã chia thành nhiều cell, mỗi cell giữ một phần các shard. Front-end gồm hàng nghìn máy, làm việc nhẹ: xác thực, hạn chế tốc độ, và chuyển request tới đúng back-end theo một bản đồ shard. Để dựng bản đồ đó, **mỗi máy front-end mở một thread tới từng máy front-end khác**.

**Triệu chứng.** Từ 2:44 tới 3:47 sáng (giờ PST), AWS thêm một ít máy vào front-end. Tới 5:15 mới có cảnh báo: đọc và ghi đều lỗi, đủ loại lỗi, trên cả máy cũ lẫn máy mới. Phải tới 22:23 hôm đó mọi thứ mới bình thường. Cognito, CloudWatch, Lambda, EventBridge bị kéo theo.

**Cơ chế.** Số thread mỗi máy phải giữ tỉ lệ với số máy trong đội. Thêm máy, *mọi* máy cùng tăng thread, và cùng vượt giới hạn thread của hệ điều hành. Bản đồ shard dựng dở, front-end không biết chuyển request đi đâu.

Độ trễ gần hai tiếng giữa lúc thêm máy và lúc báo động có lý do: máy cũ mất tới một giờ mới biết hết về máy mới.

**Vì sao gỡ máy mới ra vẫn chưa xong.** Máy đã hỏng phải khởi động lại. Dựng bản đồ shard tranh tài nguyên với phục vụ request, bật nhanh quá thì máy vừa lên lại bị coi là không khỏe và bị loại. Vì vậy họ chỉ thêm được vài trăm máy mỗi giờ, trong khi có hàng nghìn.

**Cách xử lý.** Trước mắt: dùng máy lớn hơn để có ít máy hơn, cảnh báo theo số thread. Về lâu dài: đưa bản đồ shard sang một đội máy riêng, và **chia cell cho front-end** như đã làm với back-end. Lý do họ nêu cho việc chia cell: giữ mỗi phần chạy trong khoảng quy mô đã được test.

**Áp vào hệ thống của bạn.** Tìm những tài nguyên tăng theo tích của hai con số cùng tăng:

| Chỗ | Công thức |
|---|---|
| Kết nối PostgreSQL | số pod × `maximumPoolSize` |
| Cache hoặc cluster nhúng (Hazelcast, Infinispan) | số pod × (số pod − 1) kết nối |
| Kết nối tới Redis Cluster | số pod × số node × kết nối mỗi node |
| Kết nối tới Kafka | số client × số broker |

Với mỗi dòng, tính giá trị khi HPA lên **mức tối đa**, rồi so với giới hạn:

```sql
SELECT count(*) AS dang_dung, current_setting('max_connections') AS toi_da
  FROM pg_stat_activity;
```

```bash
kubectl exec <pod> -- sh -c 'cat /proc/1/status | grep Threads; cat /sys/fs/cgroup/pids.max'
```

Thêm một luật: thay đổi *số lượng máy* cũng là một lần deploy. Có theo dõi, có đường lùi, và chờ đủ lâu trước khi làm bước tiếp theo.

**Giới hạn.** AWS không công bố giá trị giới hạn thread hay số máy chính xác.

**Case liên quan.** Chia shard database trong thực tế: [Notion và Figma](../database-internals/05-phan-tan/05-03-sharding.md#6-case-production).

---

## 8. Câu hỏi Senior / Architect

**Q1. Chọn partition key thế nào?**
Khung bốn câu hỏi ở mục 2.5. Điểm phân loại: ứng viên có nhắc tới **bất biến nghiệp vụ** không, hay chỉ nói về phân bố đều. Người có kinh nghiệm sẽ nói: partition key quyết định bất biến nào tôi ép được rẻ.

**Q2. Vì sao không nên `hash mod N`?**
Thay đổi N làm ánh xạ lại gần như toàn bộ key. Thay thế: consistent hashing với vnode, hoặc fixed logical partitions nhiều hơn số node.

**Q3. Consistent hashing giải quyết hot key không?**
Không. Nó giải quyết *rebalancing*. Một key nóng vẫn nóng. Hot key cần salting, composite key, hoặc tách luồng riêng.

**Q4. Tăng số partition Kafka có an toàn không?**
Không, nếu topic dùng key-based ordering. Message của một key có thể đi sang partition khác, phá vỡ thứ tự tương đối với message cũ. An toàn nếu topic không có key hoặc ordering không quan trọng. Cách an toàn khi bắt buộc: tạo topic mới với số partition mới và chuyển consumer sau khi đã xử lý hết topic cũ.

**Q5. Sharding có nhược điểm gì?**
Mất transaction xuyên shard, mất `JOIN`, mất `UNIQUE` toàn cục, mất global secondary index rẻ, phức tạp trong backup/restore/migration, và cần routing layer. Đây là chi phí vĩnh viễn — nên chỉ trả khi thực sự cần.

**Q6. Bạn có bảng 500 triệu dòng, query chậm. Shard ngay?**
Không. Trình tự ở mục 3.3. 500 triệu dòng là hoàn toàn nằm trong khả năng của một PostgreSQL được index đúng và partition theo thời gian. Sharding cho bài toán này gần như chắc chắn là giải pháp sai.

**Q7. Partitioning và replication khác nhau thế nào, và tại sao chúng luôn đi cùng nhau?**
Partitioning chia dữ liệu để scale ghi/dung lượng; replication nhân bản dữ liệu để bền và scale đọc. Đi cùng nhau vì partition đơn lẻ vẫn là SPOF: mất node chứa partition P là mất toàn bộ dữ liệu của P. Kafka thể hiện rõ nhất: `partitions × replication.factor`.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- AWS, [Summary of the Amazon Kinesis Event in the Northern Virginia (US-EAST-1) Region](https://aws.amazon.com/message/11201/), 25/11/2020
- PostgreSQL 19, [Table Partitioning](https://www.postgresql.org/docs/19/ddl-partitioning.html) (giới hạn của unique constraint, số partition)
- Cassandra, [cassandra.yaml](https://github.com/apache/cassandra/blob/trunk/conf/cassandra.yaml) (`num_tokens: 16`)

---

**Tiếp theo:** [`11-backpressure.md`](./11-backpressure.md)
