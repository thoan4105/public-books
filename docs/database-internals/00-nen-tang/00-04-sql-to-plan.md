# 00-04 — Từ SQL tới execution plan

> SQL là ngôn ngữ **khai báo**: bạn nói *cái gì*, không nói *làm thế nào*. Toàn bộ khoảng cách giữa hai điều đó là công việc của optimizer. Không hiểu tầng này thì đọc `EXPLAIN` chỉ là đoán mò.

!!! info "Phiên bản"
    Đã rà lại theo tài liệu PostgreSQL 19 ngày 2026-12-28. Từ PG18, `EXPLAIN ANALYZE` tự kèm `BUFFERS`. Từ PG19, JIT tắt theo mặc định và có `pg_plan_advice`.

---

## 1. Khái niệm

Đường đi của một câu SQL:

```
SQL text
   ↓  parser              — cú pháp → parse tree
   ↓  analyzer/binder     — phân giải tên bảng/cột, kiểu, quyền → query tree
   ↓  rewriter            — view expansion, rule, subquery flattening
   ↓  logical plan        — đại số quan hệ: σ (select), π (project), ⋈ (join)
   ↓  OPTIMIZER           — sinh nhiều physical plan, ước lượng cost, chọn rẻ nhất
   ↓  physical plan       — cây operator: Seq Scan, Index Scan, Hash Join, Sort...
   ↓  executor            — chạy cây operator
Result set
```

Điểm mấu chốt: **logical plan có vô số physical plan tương đương**. `A ⋈ B ⋈ C` có thể thực hiện theo 12 thứ tự join × 3 thuật toán join × N cách truy cập bảng. Optimizer chọn một, dựa trên *ước lượng*. Ước lượng sai → chọn sai.

---

## 2. Cơ chế

### 2.1 Đại số quan hệ và các phép biến đổi tương đương

Optimizer làm việc trên logical plan bằng các luật biến đổi bảo toàn kết quả:

| Luật | Nội dung | Vì sao có lợi |
|---|---|---|
| **Predicate pushdown** | Đẩy σ xuống sát nguồn dữ liệu | Lọc sớm → ít row đi lên các tầng trên |
| **Projection pushdown** | Đẩy π xuống | Ít cột → row hẹp hơn → ít memory, nhiều row/page |
| **Join reordering** | `(A⋈B)⋈C` ≡ `A⋈(B⋈C)` | Thứ tự khác nhau cho intermediate result khác nhau vài bậc độ lớn |
| **Subquery flattening** | Biến subquery thành join | Mở khoá join reordering; subquery không flatten được thường là nguyên nhân plan tệ |
| **Predicate transitivity** | `a.x = b.x AND a.x = 5` → thêm `b.x = 5` | Cho phép index scan trên b |
| **Aggregate pushdown** | Gom nhóm trước khi join | Chỉ hợp lệ trong điều kiện nhất định; giảm mạnh input của join |

**Điều quan trọng để chẩn đoán:** khi plan tệ, câu hỏi đầu tiên không phải "sao nó không dùng index" mà là **"phép biến đổi nào đã KHÔNG xảy ra"**. Ví dụ điển hình: hàm bọc quanh cột (`WHERE date(created_at) = '...'`) chặn predicate pushdown xuống index; `OR` giữa hai bảng chặn join reordering; scalar subquery có tương quan không flatten được biến thành vòng lặp N lần.

### 2.2 Cost model — optimizer đang tối ưu cái gì

Optimizer không tối ưu thời gian. Nó tối ưu một **con số cost không thứ nguyên** do model của nó sinh ra.

PostgreSQL:
```
cost = seq_page_cost      × số page đọc tuần tự
     + random_page_cost   × số page đọc ngẫu nhiên
     + cpu_tuple_cost     × số tuple xử lý
     + cpu_index_tuple_cost × số index entry xử lý
     + cpu_operator_cost  × số lần đánh giá biểu thức
```

Mặc định: `seq_page_cost=1.0`, `random_page_cost=4.0`, `cpu_tuple_cost=0.01`.

Tỉ lệ 4:1 nói rằng random IO đắt gấp 4 lần sequential. Đúng với HDD. Trên NVMe tỉ lệ thật gần 1.1:1. Để mặc định trên NVMe → optimizer đánh giá index scan đắt hơn thực tế → chọn Seq Scan ở những chỗ index scan tốt hơn nhiều. **Đây là một trong rất ít tham số mà mặc định gần như luôn sai trên hạ tầng hiện đại.**

Oracle có cách tiếp cận khác: **system statistics** (`DBMS_STATS.GATHER_SYSTEM_STATS`) đo trực tiếp `sreadtim`, `mreadtim`, `cpuspeed` của máy thật và đưa vào cost model. Về nguyên tắc đúng đắn hơn PostgreSQL (đo thay vì đoán), nhưng thực tế lại là nguồn của plan instability nếu thu thập vào lúc tải bất thường.

### 2.3 Startup cost vs total cost — chi tiết hay bị bỏ qua

PostgreSQL báo cost dạng `cost=X..Y`:

- **X = startup cost**: chi phí trước khi trả về row **đầu tiên**
- **Y = total cost**: chi phí để trả về **toàn bộ**

Vì sao quan trọng: có `LIMIT` thì optimizer chỉ tính một phần chi phí, `startup + (total − startup) × số dòng cần / số dòng ước lượng`. Lấy càng ít dòng thì startup càng chi phối, và plan được chọn có thể khác hẳn.

```
Hash Join:   startup cao (phải build hash table trước), total thấp
Nested Loop: startup ~0 (trả row ngay), total cao nếu nhiều row
```

Hệ quả — **LIMIT amplification**, một trong những cái bẫy nguy hiểm nhất:

```sql
SELECT * FROM orders WHERE status = 'PENDING' ORDER BY created_at LIMIT 10;
```
Optimizer nghĩ: "có index trên `created_at`, quét theo thứ tự đó, lọc `status`, gặp 10 row là dừng — startup rẻ". Nhưng nếu `PENDING` chỉ chiếm 0.001% và nằm ở cuối theo `created_at`, nó phải quét gần hết bảng. Plan có cost ước lượng rất thấp và runtime thảm hoạ. Càng estimate sai về selectivity thì `LIMIT` càng khuếch đại sai lầm.

Oracle có `FIRST_ROWS(n)` vs `ALL_ROWS` làm điều tương tự một cách tường minh.

### 2.4 Đọc `EXPLAIN` — quy trình, không phải cảm tính

Quy tắc: đọc **từ trong ra ngoài, từ dưới lên**. Node thụt sâu nhất chạy trước.

Với `EXPLAIN (ANALYZE, BUFFERS)`:

```
Nested Loop  (cost=0.43..8.47 rows=1 width=64)
             (actual time=0.02..1250.31 rows=48213 loops=1)
  Buffers: shared hit=193422 read=8211
  ->  Index Scan using idx_a on a  (cost=0.43..4.45 rows=1 width=32)
                                   (actual time=0.01..12.4 rows=48213 loops=1)
  ->  Index Scan using idx_b on b  (cost=0.29..4.01 rows=1 width=32)
                                   (actual time=0.02..0.02 rows=1 loops=48213)
```

**Giao thức chẩn đoán 5 bước:**

1. Với mỗi node, tính `actual rows × loops` — đây mới là số row thật. Node cuối ở trên chạy 48.213 lần, không phải 1 lần.
2. So `rows` (estimate) với `actual rows`. Tìm **node đầu tiên từ dưới lên** có sai lệch > 10×.
3. Node đó là **gốc**. Mọi sai lệch ở các node phía trên là *thiệt hại phái sinh* — sửa chúng là vô ích.
4. Xem `Buffers`: `read` cao = chạm đĩa; `hit` rất cao ở Nested Loop = dấu hiệu lặp thừa.
5. Truy nguyên nhân của estimate sai: thống kê cũ? cột tương quan? hàm không có statistics? biến bind?

Trong ví dụ trên: node Index Scan trên `a` ước lượng 1 row, thực tế 48.213 → **underestimate 48.000×**. Optimizer vì thế chọn Nested Loop (hợp lý nếu thật sự 1 row). Sai lầm nằm ở đó, không phải ở việc "chọn Nested Loop".

**Đối xứng bị phá vỡ:** underestimate nguy hiểm hơn overestimate rất nhiều.

- Underestimate → chọn Nested Loop → chi phí thật = N × chi phí inner → **tăng tuyến tính theo sai số**.
- Overestimate → chọn Hash Join → lãng phí memory build hash table → **chi phí thừa là hằng số**.

Vì thế khi chẩn đoán, luôn săn underestimate trước.

### 2.5 Sai số truyền qua join tree theo cấp số nhân

Optimizer ước lượng selectivity của mỗi predicate rồi **nhân** chúng lại (giả định độc lập):

```
sel(A ⋈ B ⋈ C) ≈ sel(A) × sel(B) × sel(C) × join_selectivity...
```

Nếu mỗi bước sai 3 lần theo cùng một hướng, sau 4 join sai 81 lần. Đây là lý do plan cho query 2 bảng hiếm khi thảm hoạ, còn query 8 bảng thì thường xuyên.

Và giả định độc lập gần như **luôn** sai theo hướng underestimate với cột tương quan:

```sql
WHERE city = 'Hà Nội' AND district = 'Ba Đình'
-- optimizer: sel = (1/63) × (1/700) = 0.0000227
-- thực tế:   district Ba Đình CHỈ tồn tại ở Hà Nội → sel = 1/700 = 0.00143
-- underestimate 63 lần
```

Cách sửa cấu trúc: extended statistics (PostgreSQL `CREATE STATISTICS`), column group statistics (Oracle `DBMS_STATS` với extension). Đây là chủ đề của [`03-optimizer/`](../03-optimizer/README.md).

### 2.6 Hai câu hỏi khác nhau: "plan có tốt không" vs "plan có ổn định không"

Đây là trục thứ 7 trong ma trận kiến trúc.

| | PostgreSQL | InnoDB | Oracle |
|---|---|---|---|
| Cache plan | Chỉ trong session, qua prepared statement | Rất hạn chế | **Shared pool** toàn instance |
| Reuse giữa session | Không | Không | Có (soft parse) |
| Cơ chế ghim plan | PG19: `pg_plan_advice`, `pg_stash_advice` (module đi kèm); trước đó `pg_hint_plan` là extension ngoài | Optimizer hints trong SQL | **SQL Plan Baseline (SPM)** |
| Bind variable peeking | Generic vs custom plan, chuyển sau 5 lần | — | Peeking + Adaptive Cursor Sharing |

Suy ra hai tính chất trái ngược:

- **Oracle**: parse đắt nhưng chỉ một lần cho cả instance → hiệu quả với workload lặp lại nhiều. Cái giá: library cache contention (latch/mutex), và plan có thể "kẹt" ở một plan tệ do bind peeking với giá trị đầu tiên không đại diện.
- **PostgreSQL**: parse mỗi session → tốn CPU hơn, nhưng plan luôn tươi và **dễ dự đoán hơn**. Không có hiện tượng "sáng nay plan tự nhiên đổi" ở quy mô instance.

Đây là ví dụ tốt cho nguyên tắc "không có engine nào tốt hơn": Oracle tối ưu cho throughput parse, PostgreSQL tối ưu cho tính dự đoán được.

### 2.7 Generic vs custom plan trong PostgreSQL — chi tiết cụ thể

Với prepared statement, PostgreSQL:

- 5 lần đầu: lập **custom plan** (biết giá trị tham số thật, ước lượng chính xác).
- Từ lần 6: so cost trung bình custom plan với cost của **generic plan** (không biết giá trị). Nếu generic không đắt hơn đáng kể → dùng generic mãi mãi.

Hệ quả production: query chạy nhanh 5 lần đầu rồi đột ngột chậm. Nguyên nhân là chuyển sang generic plan trên cột có phân bố lệch (skew).

```sql
SET plan_cache_mode = 'force_custom_plan';   -- cho session/query có skew nặng
```

Hành vi này khó chẩn đoán nếu chạy `EXPLAIN` tay với giá trị cụ thể, vì khi đó bạn nhận custom plan. Từ PG16 xem được generic plan ngay với tham số `$1` để nguyên:

```sql
EXPLAIN (GENERIC_PLAN) SELECT * FROM orders WHERE status = $1;
```

---

## 3. Observable

**PostgreSQL**
```sql
EXPLAIN (ANALYZE, BUFFERS, VERBOSE, SETTINGS, WAL) SELECT ...;

-- Bắt query chậm tự động, kèm plan — bật trên production
-- auto_explain.log_min_duration = '500ms'
-- auto_explain.log_analyze = on
-- auto_explain.log_buffers = on
-- auto_explain.log_nested_statements = on

SELECT query, calls, mean_exec_time, stddev_exec_time, rows
FROM   pg_stat_statements ORDER BY mean_exec_time * calls DESC LIMIT 20;
```
> Sắp xếp theo `mean_exec_time * calls` (tổng thời gian) chứ không theo `mean_exec_time`. Query chạy 5ms nhưng 1 triệu lần/giờ tốn nhiều tài nguyên hơn query 3 giây chạy 10 lần.

`stddev_exec_time` cao bất thường = dấu hiệu plan không ổn định hoặc dữ liệu lệch.

**InnoDB / MariaDB**
```sql
EXPLAIN FORMAT=JSON SELECT ...;
ANALYZE FORMAT=JSON SELECT ...;      -- MariaDB: có actual rows, tương đương EXPLAIN ANALYZE
SET optimizer_trace = 'enabled=on';  -- MySQL: xem optimizer đã cân nhắc gì
```

**Oracle**
```sql
-- KHÔNG dùng EXPLAIN PLAN FOR trên production — nó cho plan giả định,
-- có thể khác plan thật đang chạy (đặc biệt khi có bind variable)
SELECT * FROM TABLE(DBMS_XPLAN.DISPLAY_CURSOR(sql_id => '...', format => 'ALLSTATS LAST'));

-- Plan đã chạy thật, có A-Rows vs E-Rows
ALTER SESSION SET STATISTICS_LEVEL = ALL;

SELECT sql_id, plan_hash_value, executions, elapsed_time/executions
FROM   v$sql ORDER BY elapsed_time DESC;
```
Nhiều `plan_hash_value` cho cùng `sql_id` = plan đang không ổn định.

---

## 4. Trade-off

| Quyết định | Được | Mất |
|---|---|---|
| Cost model tinh vi hơn | Plan tốt hơn | Thời gian optimize tăng; nhiều tham số hơn để sai |
| Shared plan cache (Oracle) | Parse một lần cho cả instance | Library cache contention; plan có thể kẹt ở dạng tệ |
| Không cache liên session (PG) | Plan tươi, dễ dự đoán | Tốn CPU parse |
| Plan baseline / hint | Chống regression | Đóng băng plan; chặn optimizer khai thác dữ liệu mới |
| Generic plan | Bỏ qua chi phí lập plan | Bỏ qua thông tin giá trị tham số → tệ với cột skew |

---

## 5. Best practices

- **Luôn `EXPLAIN (ANALYZE, BUFFERS)`**, không bao giờ chỉ `EXPLAIN`. Cost một mình là con số vô nghĩa nếu không so với thực tế.
- **Săn node có estimate sai lệch lớn nhất, không săn Seq Scan.** Seq Scan trên bảng nhỏ là đúng đắn.
- Bật `auto_explain` trên production với ngưỡng hợp lý. Query chậm không tái hiện được trong staging là bình thường; không có plan lúc nó chậm thì không chẩn đoán được.
- Trên Oracle, dùng `DBMS_XPLAN.DISPLAY_CURSOR` với `ALLSTATS LAST`, không dùng `EXPLAIN PLAN FOR`.
- Với cột phân bố lệch + prepared statement, cân nhắc `force_custom_plan` cho riêng query đó.
- Xếp hạng query theo **tổng thời gian**, không theo thời gian trung bình.

---

## 6. Lỗi thường gặp trong production

**6.1 "Sao nó không dùng index?"**
Thường không phải lỗi optimizer. Ba nguyên nhân thật, theo tần suất: (a) selectivity thấp — index scan *thật sự* đắt hơn; (b) hàm bọc quanh cột chặn index; (c) kiểu dữ liệu không khớp gây implicit cast (`varchar` vs `number` trong Oracle là kinh điển). Kiểm tra theo thứ tự đó trước khi nghi ngờ cost model.

**6.2 Tin `EXPLAIN` không có `ANALYZE`**
Cost là ước lượng của model. Nếu thống kê sai thì cost cũng sai một cách nhất quán — plan "rẻ" trên giấy có thể là plan tệ nhất.

**6.3 `LIMIT` biến query nhanh thành thảm hoạ**
Thêm `LIMIT 10` vào query đang chạy tốt và nó chậm gấp 1000 lần. Nguyên nhân: optimizer tin rằng các dòng khớp rải đều nên đi dọc index theo `ORDER BY` sẽ sớm gặp đủ 10 dòng, trong khi chúng nằm ở cuối. Số đo và cách sửa ở [03-02](../03-optimizer/03-02-chi-phi-limit-join.md#2-bẫy-limit).

**6.4 Query chậm dần sau vài lần chạy (PostgreSQL)**
Chuyển từ custom sang generic plan ở lần thứ 6. `EXPLAIN` với giá trị cụ thể không cho thấy; dùng `EXPLAIN (GENERIC_PLAN)`, hoặc xem `generic_plan_calls` trong `pg_stat_statements` (PG19).

**6.5 Plan tự đổi lúc 3 giờ sáng (Oracle)**
Job thu thập thống kê tự động chạy, thống kê đổi, plan đổi, không có baseline để giữ. Đây là lý do SQL Plan Management tồn tại.

**6.6 Đọc `EXPLAIN` bỏ qua `loops`**
Node báo `rows=1 ... loops=50000` bị đọc thành "chỉ 1 row". Thực tế là 50.000 row và 50.000 lần thực thi. Đây có lẽ là lỗi đọc plan phổ biến nhất.

**6.7 Thêm index để sửa plan tệ**
Đôi khi hiệu quả, nhưng nếu gốc là estimate sai thì optimizer cũng sẽ ước lượng sai chi phí của index mới. Sửa thống kê trước, thêm index sau.

---

## 7. Case production

Case của bài này là **GoCardless**: `n_distinct` bị đoán thấp hơn 100 lần, cộng với `LIMIT 1`, khiến truy vấn dưới 50 ms phải đi dọc một bảng hàng trăm triệu dòng. Kể đầy đủ ở [03-01](../03-optimizer/03-01-thong-ke-va-uoc-luong.md#6-case-production).

**Tự kiểm tra trên hệ thống của bạn:** lấy 5 truy vấn có tổng thời gian cao nhất, chạy `EXPLAIN (ANALYZE, BUFFERS)`, và với mỗi node ghi lại tỷ lệ giữa dòng thật và dòng ước lượng. Node sâu nhất lệch trên 10 lần là chỗ bắt đầu.

---

## 8. Câu hỏi Senior/Architect

1. Vì sao underestimate cardinality nguy hiểm hơn overestimate? Trả lời bằng hàm chi phí của Nested Loop và Hash Join, không bằng kinh nghiệm.
2. Cho một plan có 6 node và nhiều node lệch estimate. Trình bày quy trình xác định node gốc và biện luận vì sao các node còn lại là hệ quả.
3. `random_page_cost = 4` khiến optimizer né index scan. Viết công thức cost cho Index Scan và Seq Scan trên bảng 1 triệu row, selectivity 2%, để chứng minh điểm giao nhau dịch chuyển thế nào khi đổi thành 1.1.
4. Vì sao `LIMIT` có thể làm query chậm đi hàng nghìn lần? Cơ chế nào của optimizer gây ra và làm sao phát hiện sớm?
5. So sánh shared plan cache của Oracle với mô hình per-session của PostgreSQL trên 3 chiều: throughput parse, plan stability, khả năng chẩn đoán sự cố.
6. Một query có `stddev_exec_time` gấp 8 lần `mean_exec_time`. Liệt kê 4 giả thuyết và cách phân biệt bằng dữ liệu quan sát được.
7. Khi nào nên ghim plan (baseline/hint) và khi nào việc đó là nợ kỹ thuật? Tiêu chí quyết định là gì?

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- PostgreSQL 19, [Using EXPLAIN](https://www.postgresql.org/docs/19/using-explain.html), [EXPLAIN](https://www.postgresql.org/docs/19/sql-explain.html), [PREPARE](https://www.postgresql.org/docs/19/sql-prepare.html)
- PostgreSQL 19, [Release Notes](https://www.postgresql.org/docs/19/release-19.html) (JIT, `pg_plan_advice`)
