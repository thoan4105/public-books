# 01-03 — Trục 3 & 4: Page/tuple layout và cấu trúc bảng

> Sự thật "IO theo page" ([`00-01`](../00-nen-tang/00-01-storage-io-reality.md)) biến việc xếp row vào page thành một quyết định kiến trúc thật sự. Đây cũng là nơi khác biệt lớn nhất giữa PostgreSQL và InnoDB: **heap vs clustered index**.

!!! info "Phiên bản"
    Đã rà lại theo tài liệu PostgreSQL 19 ngày 2026-12-28. Số đo căn chỉnh cột, UUID và HOT lấy từ lab trên PG 19.0. Từ PG19, TOAST nén bằng lz4 theo mặc định.

---

## 1. Khái niệm

Hai câu hỏi tách biệt:

**(a) Trong một page, row được xếp thế nào?** → tuple layout, line pointer, alignment.
**(b) Các page của một bảng được tổ chức thế nào?** → heap vs clustered index (IOT).

| | PostgreSQL | InnoDB | Oracle |
|---|---|---|---|
| Cấu trúc bảng | **Heap** (không thứ tự) | **Clustered index theo PK** | Heap (mặc định) hoặc IOT |
| Index trỏ tới | `ctid` = (page, offset) vật lý | **Giá trị PK** | `ROWID` vật lý |
| Chỗ trống cho update | `fillfactor` | `MERGE_THRESHOLD`, page split | `PCTFREE` |
| Row rộng | TOAST (out-of-line, có nén) | Overflow page | Row chaining |

---

## 2. Cơ chế

### 2.1 PostgreSQL heap page — cấu trúc chính xác

```
┌────────────────────────────────────────┐  offset 0
│ PageHeaderData (24 byte)               │  pd_lsn, pd_checksum, pd_lower, pd_upper
├────────────────────────────────────────┤
│ ItemIdData[] (line pointer, 4 byte/cái)│  ─┐ lớn dần xuống
│  → (offset, length, flags)             │   │
├────────────────────────────────────────┤   │
│                                        │   │  free space
│           FREE SPACE                   │   │
│                                        │   │
├────────────────────────────────────────┤  ─┘ lớn dần lên
│ Tuple N                                │
│ Tuple N-1                              │
│ ...                                    │
│ Tuple 1                                │
├────────────────────────────────────────┤
│ Special space (dùng cho index page)    │
└────────────────────────────────────────┘  offset 8192
```

**Line pointer là tầng gián tiếp quan trọng nhất.** Index không trỏ thẳng vào byte offset của tuple; nó trỏ vào `ctid = (block, line_pointer_index)`. Nhờ đó tuple có thể **di chuyển trong page** (khi VACUUM nén page) mà index không cần cập nhật.

Line pointer có 4 trạng thái (`lp_flags`):

- `LP_UNUSED` — trống, tái sử dụng được
- `LP_NORMAL` — trỏ tới tuple thật
- `LP_REDIRECT` — trỏ tới line pointer khác (dùng cho HOT chain)
- `LP_DEAD` — tuple chết, đã biết chắc không ai thấy

Tuple header (23 byte + padding):
```
t_xmin       (4)  transaction tạo ra tuple
t_xmax       (4)  transaction xoá/update tuple (0 nếu còn sống)
t_cid/t_xvac (4)  command id trong transaction
t_ctid       (6)  trỏ tới version MỚI HƠN của chính row này (hoặc chính nó)
t_infomask2  (2)  số cột + flag HOT
t_infomask   (2)  flag: XMIN_COMMITTED, XMAX_COMMITTED, ...
t_hoff       (1)  offset tới dữ liệu
[null bitmap]     nếu có cột NULL
```

**23 byte overhead mỗi row.** Với bảng có 3 cột `int`, dữ liệu là 12 byte và overhead là 23+4(line pointer) = 27 byte — overhead hơn gấp đôi dữ liệu. Đây là lý do PostgreSQL không phù hợp cho bảng cực hẹp có hàng tỷ row nếu không dùng column store.

### 2.2 Alignment padding — chi tiết đo được

PostgreSQL căn chỉnh mỗi cột theo kích thước tự nhiên của nó. Thứ tự khai báo cột ảnh hưởng kích thước bảng **thật sự**:

```sql
-- Tệ: 32 byte dữ liệu cho 20 byte thông tin
CREATE TABLE bad  (a smallint, b bigint, c smallint, d bigint);
--  a(2) + pad(6) + b(8) + c(2) + pad(6) + d(8) = 32

-- Tốt: cùng dữ liệu, 20 byte
CREATE TABLE good (b bigint, d bigint, a smallint, c smallint);
--  b(8) + d(8) + a(2) + c(2) = 20
```

Kiểm chứng:
```sql
INSERT INTO bad  SELECT 1,1,1,1 FROM generate_series(1,1000000);
INSERT INTO good SELECT 1,1,1,1 FROM generate_series(1,1000000);
SELECT pg_size_pretty(pg_relation_size('bad')),
       pg_size_pretty(pg_relation_size('good'));
```

Kết quả trên PG19: 57 MB so với 50 MB, tức nhỏ hơn 12%. Chênh lệch ít hơn tỷ lệ 32:20 vì mỗi dòng còn header 24 byte, và cả tuple được căn lên bội số của 8.

Quy tắc: **khai báo cột theo thứ tự kích thước giảm dần**, cột biến độ dài (`text`, `varchar`) và nullable đặt cuối. Trên bảng lớn, lợi ích tùy số cột nhỏ nằm xen kẽ. Dung lượng ở đây nghĩa là *ít page hơn* → *ít IO hơn*, không chỉ là tiết kiệm đĩa.

### 2.3 TOAST — vì sao tồn tại và khi nào nó cắn

Tuple không được vượt quá một page (8KB). Với giá trị lớn hơn ~2KB, PostgreSQL:

1. Thử **nén**. PG14 thêm lz4 bên cạnh pglz; PG19 dùng lz4 làm mặc định (`default_toast_compression`). Dữ liệu cũ giữ kiểu nén cũ cho tới khi được ghi lại.
2. Nếu vẫn lớn, đẩy **out-of-line** vào bảng TOAST riêng, chia thành chunk ~2KB.
3. Trong tuple chính chỉ để lại con trỏ 18 byte.

Bốn chiến lược (`ALTER TABLE ... ALTER COLUMN ... SET STORAGE`):

| Strategy | Nén | Out-of-line | Dùng khi |
|---|---|---|---|
| `PLAIN` | Không | Không | Kiểu cố định nhỏ |
| `EXTENDED` | Có | Có | Mặc định cho `text`, `jsonb` |
| `EXTERNAL` | Không | Có | Dữ liệu đã nén (ảnh, gzip); tăng tốc substring |
| `MAIN` | Có | Chỉ khi bắt buộc | Muốn giữ trong page |

**Hệ quả hiệu năng ít người biết**: mỗi lần đọc cột đã TOAST là một lần truy cập bảng khác qua index của nó. `SELECT *` trên bảng có cột `jsonb` lớn có thể chậm hơn `SELECT id, name` hàng chục lần — không phải vì băng thông mà vì **số lần random IO**.

Ngược lại: cột lớn được TOAST khiến tuple chính hẹp lại → nhiều row/page hơn → scan các cột khác nhanh hơn. TOAST vừa là chi phí vừa là lợi ích, tuỳ truy vấn.

### 2.4 InnoDB clustered index — bảng *chính là* index

Đây là khác biệt kiến trúc lớn nhất so với PostgreSQL.

```
Clustered index (B+Tree theo PK)
    leaf page chứa TOÀN BỘ row data, sắp theo PK

Secondary index (B+Tree theo cột khác)
    leaf page chứa: (khoá secondary, GIÁ TRỊ PK)
    → muốn lấy cột khác phải tra ngược clustered index
```

Hệ quả dây chuyền, tất cả từ một quyết định:

1. **PK width nhân lên trong mọi secondary index.** PK `bigint` (8 byte) với 5 secondary index → mỗi row tốn thêm 40 byte. PK `uuid` dạng char(36) → 180 byte. Đây là lý do PK hẹp quan trọng với InnoDB hơn nhiều so với PostgreSQL.

2. **Range scan theo PK cực nhanh** — dữ liệu nằm liền kề vật lý. `WHERE id BETWEEN x AND y` là sequential IO. Trên PostgreSQL heap, cùng query là random IO trừ khi bảng đã được `CLUSTER`.

3. **Secondary index lookup tốn 2 lần tra cứu** (secondary → PK → clustered). PostgreSQL chỉ 1 lần (index → ctid → heap page). Đổi lại PostgreSQL không có covering tự nhiên qua PK.

4. **Insert theo thứ tự PK ngẫu nhiên gây page split khắp nơi.** Đây là gốc của UUID v4 pathology, và nó nặng hơn trên InnoDB vì split xảy ra trên *chính bảng*, không chỉ trên index.

5. **Không có PK thì InnoDB tự tạo** một `ROW_ID` 6 byte ẩn, dùng chung một counter toàn instance → điểm nóng contention. Luôn khai báo PK tường minh.

### 2.5 UUID v4 làm PK — chuỗi nhân quả đầy đủ

Đây là ví dụ tốt nhất để luyện tư duy "truy nguyên nhân qua nhiều tầng".

```
UUID v4 = ngẫu nhiên hoàn toàn
   ↓
Insert rơi vào vị trí ngẫu nhiên trong B+Tree
   ↓
Page split ở giữa (50/50) thay vì ở cuối (90/10 rightmost split tối ưu)
   ↓
┌── Page index đầy khoảng 70% thay vì 90%
│      → index to hơn
│      → ít row/page → nhiều page phải đọc → buffer pool hiệu dụng giảm
│
├── Mỗi split sửa 2-3 page
│      → PostgreSQL: mỗi page bị sửa lần đầu sau checkpoint phải ghi
│        FULL PAGE IMAGE vào WAL (8KB thay vì ~100 byte)
│      → WAL amplification
│      → checkpoint bị ép sớm → chu kỳ full page write lặp lại
│      → replication lag tăng, archive storage tăng
│
└── Insert chạm page ngẫu nhiên khắp bảng
       → working set của insert = TOÀN BỘ index, không phải phần đuôi
       → buffer pool miss cao ngay cả khi bảng vừa RAM lúc đầu
       → random write IO thay vì sequential
```

**Đo thật** (PG19, chèn cùng số dòng, [lab `02-uuid.sql`](https://github.com/thoan4105/public-books/blob/main/labs/database/sql/02-uuid.sql)):

| Kiểu khóa | WAL | Thời gian | Kích thước index | Độ đầy page lá |
|---|---|---|---|---|
| `bigint` | 227 MB | 2,2 s | 21 MB | 90% |
| UUID v7 | 240 MB | 2,8 s | 30 MB | 90% |
| UUID v4 | 295 MB | 4,4 s | 38 MB | 70,5% |

Trong lab mọi thứ còn nằm trong RAM. Khi index lớn hơn `shared_buffers`, v4 còn phải đọc đĩa cho gần như mỗi lần chèn, và khoảng cách rộng ra.

**Cách sửa, theo thứ tự ưu tiên:**

| Giải pháp | Cơ chế | Lưu ý |
|---|---|---|
| `bigint` + sequence/identity | Tuần tự hoàn toàn | Tốt nhất nếu không cần sinh ID phía client; có thể lộ thông tin quy mô |
| **UUID v7** | 48 bit timestamp ở đầu → gần như tuần tự | Chuẩn RFC 9562; PG18+ có sẵn hàm `uuidv7()`; giải pháp đúng cho hệ phân tán hiện nay |
| ULID / KSUID | Tương tự v7 | Ít chuẩn hoá hơn |
| Snowflake ID | 64-bit, timestamp + node + seq | Cần điều phối node id |
| UUID v4 nhưng lưu dạng `binary(16)` | Chỉ giảm dung lượng, **không** sửa vấn đề random insert | Nửa vời |

Điểm quan trọng: `binary(16)` thay cho `char(36)` là cải thiện đáng kể về dung lượng nhưng **không giải quyết gốc rễ**. Gốc rễ là tính ngẫu nhiên, không phải kích thước.

### 2.6 HOT update (PostgreSQL) — tối ưu hoá quan trọng nhất của heap

Bình thường, UPDATE trong PostgreSQL = tạo tuple mới + cập nhật **mọi index** trỏ tới nó. Rất đắt với bảng nhiều index.

**HOT (Heap-Only Tuple)** áp dụng khi thoả **cả hai** điều kiện:

1. Không cột nào được index bị thay đổi.
2. Tuple mới vừa trong **cùng page**.

Khi đó:
```
Line pointer 1 [LP_REDIRECT] ──┐
                               ↓
Line pointer 2 [LP_NORMAL] → tuple v2
```
Index vẫn trỏ tới line pointer 1, không cần cập nhật. Chuỗi HOT có thể dài nhiều bước.

**Đây là lý do `fillfactor` quan trọng.** Bảng update-heavy nên đặt `fillfactor = 70–85` để luôn còn chỗ cho HOT trong page. Không còn chỗ → mất HOT → mọi index phải cập nhật → write amplification.

```sql
ALTER TABLE t SET (fillfactor = 80);
-- Dữ liệu cũ phải được ghi lại mới theo fillfactor mới:
REPACK (CONCURRENTLY) t;   -- PG19; bản cũ dùng pg_repack. VACUUM FULL chặn cả đọc lẫn ghi

-- Đo tỉ lệ HOT
SELECT relname, n_tup_upd, n_tup_hot_upd,
       round(100.0*n_tup_hot_upd/nullif(n_tup_upd,0), 1) AS hot_pct
FROM   pg_stat_user_tables ORDER BY n_tup_upd DESC;
```
Đo trên bảng 200.000 dòng, 4 index phụ, cập nhật 10% số dòng ([lab `03-hot.sql`](https://github.com/thoan4105/public-books/blob/main/labs/database/sql/03-hot.sql)):

| Cột được sửa | `fillfactor` | Tỷ lệ HOT | WAL |
|---|---|---|---|
| Không có index | 100 | 0% | 50 MB |
| Không có index | 85 | 100% | 22 MB |
| **Có** index | 85 | 0% | 48 MB |

Dòng cuối là điểm hay bị quên: chỉ cần một cột có index bị sửa thì `fillfactor` không cứu được gì. Trước khi index một cột như `updated_at` hoặc `status`, hãy nghĩ tới mọi `UPDATE` chạm vào nó.

`hot_pct` < 50% trên bảng update-heavy là tín hiệu cần xem lại fillfactor hoặc số lượng index.

### 2.7 Oracle block — PCTFREE, row migration, row chaining

Oracle block header có `PCTFREE`: phần trăm chừa lại cho update tại chỗ. Vai trò tương đương `fillfactor` nhưng ngữ nghĩa ngược (PCTFREE 20 ≈ fillfactor 80).

Hai hiện tượng dễ nhầm:

- **Row migration**: row lớn lên, không vừa block hiện tại → di chuyển sang block khác, để lại **con trỏ chuyển tiếp** ở chỗ cũ. ROWID cũ vẫn hợp lệ (index không cần sửa) nhưng mỗi lần đọc tốn **2 lần IO**. Đây là hệ quả trực tiếp của PCTFREE quá thấp trên bảng có cột `varchar2` hay lớn dần.

- **Row chaining**: row *bản thân nó* lớn hơn một block → phải chia nhiều block. Không sửa được bằng PCTFREE; phải tăng block size hoặc tách bảng.

Phát hiện:
```sql
ANALYZE TABLE t COMPUTE STATISTICS;
SELECT table_name, chain_cnt, num_rows FROM user_tables WHERE table_name='T';
-- chain_cnt cao và row nhỏ hơn block → là migration, sửa bằng PCTFREE + reorg
```

So sánh ba engine cho cùng bài toán "row lớn lên khi update":

| Engine | Cơ chế | Chi phí |
|---|---|---|
| PostgreSQL | Tuple mới ở page khác; mất HOT | Cập nhật mọi index + dead tuple cần VACUUM |
| InnoDB | Page split hoặc overflow page | Split đắt; index secondary không bị ảnh hưởng (trỏ bằng PK) |
| Oracle | Row migration + forwarding pointer | 2 lần IO mỗi lần đọc, cho tới khi reorg |

---

## 3. Observable

**PostgreSQL — nhìn thẳng vào page**
```sql
CREATE EXTENSION IF NOT EXISTS pageinspect;
CREATE EXTENSION IF NOT EXISTS pgstattuple;

-- Line pointer và trạng thái của chúng
SELECT lp, lp_off, lp_flags, lp_len, t_xmin, t_xmax, t_ctid
FROM   heap_page_items(get_raw_page('mytable', 0));

-- lp_flags: 0=UNUSED 1=NORMAL 2=REDIRECT 3=DEAD

-- Mức bloat và fill thật
SELECT * FROM pgstattuple('mytable');
-- tuple_percent, dead_tuple_percent, free_percent

-- Kích thước bao gồm TOAST và index
SELECT pg_size_pretty(pg_relation_size('t'))       AS heap,
       pg_size_pretty(pg_total_relation_size('t')) AS total;
```

**InnoDB**
```sql
SELECT name, n_rows, clustered_index_size, sum_of_other_index_sizes
FROM   mysql.innodb_table_stats WHERE table_name='t';

-- Kiểm tra mức phân mảnh
SELECT table_name, data_length, index_length, data_free
FROM   information_schema.tables WHERE table_name='t';
```

**Oracle**
```sql
SELECT segment_name, blocks, bytes FROM user_segments WHERE segment_name='T';
SELECT DBMS_ROWID.ROWID_BLOCK_NUMBER(rowid), count(*)
FROM   t GROUP BY 1 ORDER BY 2 DESC;   -- phân bố row theo block
```

---

## 4. Trade-off

| Quyết định | Được | Mất |
|---|---|---|
| Heap (PG, Oracle) | Insert rẻ (append), secondary index rẻ (1 lần tra), không phụ thuộc PK | Range scan theo PK là random IO; cần `CLUSTER`/BRIN để có locality |
| Clustered index (InnoDB) | Range scan theo PK cực nhanh, PK lookup 1 lần tra | PK width nhân vào mọi secondary index; insert ngẫu nhiên rất đắt |
| Fillfactor thấp | HOT update, ít split | Bảng to hơn, scan chậm hơn |
| Fillfactor cao | Bảng chặt, scan nhanh | Mất HOT, page split nhiều |
| TOAST out-of-line | Tuple chính hẹp, scan cột khác nhanh | Truy cập cột lớn tốn IO thêm |
| PK tuần tự | Insert rẻ, fill cao | Điểm nóng ở page cuối (contention khi ghi song song rất cao) |
| PK ngẫu nhiên | Không có điểm nóng, sinh được ở client | Toàn bộ cascade ở mục 2.5 |

> Chú ý dòng "PK tuần tự": nó không hoàn hảo. Với insert rate rất cao và nhiều thread, mọi thread cùng tranh nhau page cuối cùng của B+Tree → latch contention. Đây là lý do Oracle có `reverse key index`, và là lý do một số hệ thống cực lớn cố tình dùng hash-partitioned PK.

---

## 5. Best practices

- **Khai báo cột theo kích thước giảm dần** trong PostgreSQL. Chi phí bằng 0, lợi ích khoảng 12% trong ví dụ ở §2.2.
- **PK hẹp và gần tuần tự.** UUID v7 nếu cần sinh phía client, `bigint identity` nếu không.
- **`fillfactor` 70–85 cho bảng update-heavy** (PostgreSQL), `PCTFREE` tương ứng cho Oracle. Mặc định 100/10 giả định workload append-only.
- Theo dõi `n_tup_hot_upd / n_tup_upd`. Tỉ lệ tụt là dấu hiệu sớm của bloat sắp tới.
- Với InnoDB: mọi bảng phải có PK tường minh. Không bao giờ để nó tự sinh `ROW_ID`.
- Cột `jsonb`/`text` lớn: cân nhắc tách sang bảng riêng nếu ít khi truy vấn cùng các cột khác — hiệu quả hơn TOAST vì tránh cả overhead con trỏ.
- Tránh `SELECT *` trên bảng có cột TOAST. Đây không phải lời khuyên phong cách mà là vấn đề IO đo được.

---

## 6. Lỗi thường gặp trong production

**6.1 UUID v4 làm PK trên bảng 500 triệu row**
Cascade đầy đủ ở mục 2.5. Triệu chứng thường được báo là "checkpoint chậm" hoặc "replication lag tăng" — cách xa nguyên nhân gốc vài tầng.

**6.2 Nhiều index trên bảng update-heavy**
Mỗi index thêm là một cây phải cập nhật mỗi lần UPDATE không-HOT. 12 index trên bảng ghi nhiều là gánh nặng lớn hơn nhiều so với cảm nhận. Đo bằng `pg_stat_user_indexes.idx_scan` — index không bao giờ được scan là chi phí thuần.

**6.3 `fillfactor = 100` mặc định trên bảng update liên tục**
Không còn chỗ HOT ngay từ đầu. Mọi UPDATE cập nhật mọi index. Bloat nhanh.

**6.4 PK là `varchar` dài trên InnoDB**
PK `varchar(64)` với 6 secondary index → mỗi row tốn thêm ~400 byte chỉ cho việc trỏ ngược. Trên 100 triệu row là 40 GB.

**6.5 `ALTER TABLE ... SET (fillfactor)` mà không rewrite**
Chỉ áp dụng cho page mới. Dữ liệu cũ giữ nguyên. Cần ghi lại bảng: `REPACK (CONCURRENTLY)` ở PG19, `pg_repack` ở bản cũ, hoặc `VACUUM FULL` nếu chấp nhận dừng cả đọc lẫn ghi. Hai cách đầu vẫn cần khóa `ACCESS EXCLUSIVE` trong thời gian ngắn, nên phải đặt `lock_timeout` hoặc tương đương.

**6.6 Row migration trên Oracle không được phát hiện**
Query "bỗng dưng chậm gấp đôi" sau vài tháng. `chain_cnt` tăng dần. Không có cảnh báo tự động; phải chủ động đo.

---

## 7. Case production

### Uber rời PostgreSQL, 2016: cái giá của index trỏ thẳng vào dòng

!!! warning "Nguồn gián tiếp"
    Không mở lại được bài gốc của Uber khi viết. Phần này dựa trên bài tường thuật của LWN, có trích cả lời Uber lẫn phản hồi từ cộng đồng PostgreSQL.

**Bối cảnh.** Uber chạy một ứng dụng Python nguyên khối trên PostgreSQL. Trong đó có bảng nhiều index và bị cập nhật liên tục. Tháng 7/2016 họ công bố lý do chuyển sang Schemaless, một lớp sharding tự viết trên MySQL.

**Triệu chứng.** Mỗi lần sửa một cột có index thì **mọi** index đều phải ghi thêm, và toàn bộ lượng ghi đó còn phải chuyển sang các replica.

**Cơ chế.** Index của PostgreSQL trỏ thẳng tới vị trí vật lý. Bản ghi mới nằm ở vị trí mới, nên index nào cũng cần entry mới. Index phụ của InnoDB trỏ tới khóa chính, nên sửa một cột chỉ động tới index chứa cột đó.

**Phản biện đáng đọc hơn cả bài gốc:**

- Markus Winand chỉ ra bài của Uber không nhắc tới **HOT** (§2.6). HOT đã giải quyết đúng vấn đề này khi cột bị sửa không có index. Suy ra tải của Uber phải sửa ít nhất một cột có index.
- Ông cũng nêu cái giá mà Uber bỏ qua: đọc qua index phụ của InnoDB phải tra thêm cây khóa chính (§2.4).
- Phía PostgreSQL, Robert Haas thừa nhận đã gặp nhiều trường hợp kiểu này khiến hệ thống không theo kịp tải.

**Áp vào hệ thống của bạn.**

```sql
SELECT s.relname, s.n_tup_upd,
       round(100.0 * s.n_tup_hot_upd / nullif(s.n_tup_upd, 0), 1) AS hot_pct,
       (SELECT count(*) FROM pg_index i WHERE i.indrelid = s.relid) AS so_index
FROM   pg_stat_user_tables s WHERE s.n_tup_upd > 10000
ORDER  BY s.n_tup_upd * (1 - coalesce(s.n_tup_hot_upd, 0)::numeric / s.n_tup_upd) DESC LIMIT 10;
```

Bảng đứng đầu có `hot_pct` thấp và nhiều index là "bảng Uber" của bạn. Thử theo thứ tự: bỏ index không dùng, bỏ cột hay đổi ra khỏi index, tách cột hay đổi sang bảng riêng, rồi mới hạ `fillfactor`. Đổi database là phương án cuối.

**Giới hạn.** Chuyện của năm 2016, PostgreSQL 9.2. Bài học về cơ chế còn nguyên, còn kết luận "nên chọn MySQL" thì không suy ra được từ đây.

---

## 8. Câu hỏi Senior/Architect

1. Vì sao index của PostgreSQL trỏ vào `ctid` còn của InnoDB trỏ vào PK? Mỗi lựa chọn tối ưu cho thao tác nào và trả giá ở đâu?
2. Truy đầy đủ chuỗi nhân quả từ "UUID v4 làm PK" tới "replication lag tăng". Chỉ ra ở mỗi bước cái gì được khuếch đại và bao nhiêu lần.
3. Vì sao line pointer tồn tại? Bỏ nó đi thì thao tác nào không thực hiện được?
4. HOT update yêu cầu hai điều kiện. Vì sao *cả hai* đều cần thiết? Đưa phản ví dụ cho từng điều kiện.
5. So sánh chi phí UPDATE một cột không có index trên bảng 10 index: PostgreSQL (có/không HOT), InnoDB, Oracle. Đơn vị: số page bị sửa, số log record sinh ra.
6. PK tuần tự tránh được page split nhưng tạo hot page. Ở quy mô nào thì đánh đổi này đảo chiều, và các engine giải quyết thế nào?
7. Một bảng có `pgstattuple` báo `free_percent = 45%` sau khi VACUUM. Đây là bình thường hay có vấn đề? Cần thông tin gì nữa để kết luận?

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- LWN, [Why Uber dropped PostgreSQL](https://lwn.net/Articles/696085/) (03/08/2016)
- PostgreSQL 19, [Heap-Only Tuples](https://www.postgresql.org/docs/19/storage-hot.html), [REPACK](https://www.postgresql.org/docs/19/sql-repack.html), [Release Notes 19](https://www.postgresql.org/docs/19/release-19.html)
