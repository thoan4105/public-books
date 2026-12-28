# 01-07 — Trục 7: Plan stability & kiến trúc parse

> Trục cuối cùng. Câu hỏi: *"plan được tính lại mỗi lần hay tái sử dụng, và ai được phép ghim nó?"* Câu trả lời quyết định hai tính chất trái ngược: throughput parse và khả năng dự đoán.

!!! info "Phiên bản"
    Đã rà lại theo tài liệu PostgreSQL 19 ngày 2026-12-28. PG19 thêm `pg_plan_advice` và `pg_stash_advice`, nên câu "PostgreSQL không ghim được plan" không còn đúng.

---

## 1. Khái niệm

| | PostgreSQL | InnoDB/MariaDB | Oracle |
|---|---|---|---|
| Cache plan | Trong session, qua prepared statement | Rất hạn chế | **Shared pool** toàn instance |
| Tái sử dụng liên session | Không (do process model — xem [`01-01`](01-01-process-connection-model.md)) | Không | Có → **soft parse** |
| Bind variable peeking | Custom plan 5 lần đầu, rồi cân nhắc generic | Không đáng kể | Có + Adaptive Cursor Sharing |
| Ghim plan | PG19: `pg_plan_advice`, `pg_stash_advice`; trước đó `pg_hint_plan` (ngoài) | Optimizer hints trong SQL | **SQL Plan Management (SPM)** |
| Bệnh đặc trưng | Generic plan regression sau lần thứ 6 | Ít gặp | Library cache contention; plan kẹt do peeking |

Lưu ý mối liên hệ: PostgreSQL **không thể** có shared plan cache vì mỗi connection là một process riêng ([`01-01`](01-01-process-connection-model.md)). Đây không phải thiếu sót mà là hệ quả bắt buộc của trục 1.

---

## 2. Cơ chế

### 2.1 Oracle — hard parse vs soft parse

```
Nhận SQL text
   ↓
Băm text → tìm trong library cache
   ├── TRÚNG (cùng text chính xác, cùng user, cùng môi trường)
   │      → SOFT PARSE: dùng lại plan có sẵn.  ~10-100 µs
   └── TRƯỢT
          → HARD PARSE: parse, optimize, sinh plan.  ~1-50 ms
             Tốn CPU nặng + phải giữ library cache mutex
```

Chênh lệch 100–1000× là lý do bind variable quan trọng đến vậy trong Oracle.

```sql
-- Mỗi giá trị là một SQL text khác nhau → hard parse mỗi lần
SELECT * FROM orders WHERE id = 12345;
SELECT * FROM orders WHERE id = 12346;

-- Một SQL text duy nhất → hard parse một lần, soft parse mãi mãi
SELECT * FROM orders WHERE id = :1;
```

Ở tải cao, hard parse liên tục gây `library cache: mutex X` và `cursor: pin S wait on X`. Triệu chứng: CPU cao, nhưng CPU dành cho parse chứ không phải cho thực thi. Đây là một trong những sự cố Oracle phổ biến nhất và **hoàn toàn do tầng application gây ra**.

Trong Java: dùng `PreparedStatement` với `?`, không nối chuỗi. Điều này đúng cho cả ba engine nhưng tác động lên Oracle mạnh hơn nhiều.

`CURSOR_SHARING = FORCE` là biện pháp cấp cứu (Oracle tự thay literal bằng bind). Nó chữa triệu chứng nhưng làm mất thông tin về giá trị thật → plan có thể tệ đi. Chỉ dùng khi không sửa được app.

### 2.2 Bind peeking — và vì sao nó vừa cứu vừa giết

Bind variable giải quyết hard parse nhưng tạo vấn đề mới: **optimizer không biết giá trị**, nên không dùng được histogram.

Oracle giải quyết bằng **bind peeking**: lần hard parse đầu tiên, nó *nhìn trộm* giá trị thật và tối ưu cho giá trị đó.

Vấn đề: plan đó được dùng cho **mọi giá trị sau đó**.

```sql
SELECT * FROM orders WHERE status = :1;

-- status='SHIPPED'  → 99% số row  → nên Full Table Scan
-- status='FAILED'   → 0.01%       → nên Index Scan

-- Nếu lần đầu chạy với 'FAILED' → plan Index Scan được ghim
-- → mọi lần chạy với 'SHIPPED' sau đó dùng Index Scan trên 99% bảng: thảm hoạ
```

Đây là hiện tượng "**query chạy tốt hàng tháng rồi đột nhiên chậm sau khi restart instance**" — vì lần hard parse đầu tiên sau restart trúng một giá trị không đại diện.

**Adaptive Cursor Sharing** (11g+) vá vấn đề này: Oracle phát hiện plan cho ra số row rất khác nhau tuỳ bind value, đánh dấu cursor là "bind sensitive", rồi sinh nhiều **child cursor** cho các khoảng giá trị khác nhau.

```sql
SELECT sql_id, child_number, is_bind_sensitive, is_bind_aware, plan_hash_value
FROM   v$sql WHERE sql_id = '...';
```
`IS_BIND_AWARE = Y` với nhiều child có `plan_hash_value` khác nhau = ACS đang hoạt động đúng.

Hạn chế: ACS **học sau khi đã bị đau** — nó cần vài lần thực thi tệ để phát hiện. Không phòng ngừa được lần đầu.

### 2.3 PostgreSQL — generic vs custom plan

Cơ chế đơn giản hơn nhưng cùng bản chất vấn đề.

Với prepared statement (`PREPARE`, hoặc JDBC server-side prepare sau `prepareThreshold` lần):

```
Lần 1–5:  CUSTOM PLAN  — biết giá trị tham số, ước lượng chính xác
Lần 6+ :  so avg_cost(custom) với cost(generic)
            nếu generic không đắt hơn đáng kể → dùng GENERIC PLAN cho tới khi plan bị vô hiệu
```

Generic plan tính selectivity mà không biết giá trị → dùng ước lượng trung bình. Trên cột phân bố đều thì không sao. Trên cột lệch thì tai hại.

Triệu chứng: **query nhanh 5 lần đầu rồi đột ngột chậm**. `EXPLAIN` với giá trị cụ thể không tái hiện được. Dùng một trong hai cách:

```sql
EXPLAIN (GENERIC_PLAN) SELECT * FROM orders WHERE status = $1;      -- PG16+
SELECT queryid, generic_plan_calls, custom_plan_calls FROM pg_stat_statements;  -- PG19
```

Bước chuyển không tự động ở lần 6. Trong lab, một câu với giá trị hiếm vẫn dùng custom plan cả 7 lần, vì generic plan bị ước lượng đắt hơn. Rủi ro nằm ở chiều ngược lại: 5 lần đầu gặp toàn giá trị đắt.

Điều khiển:
```sql
SET plan_cache_mode = 'force_custom_plan';    -- luôn custom
SET plan_cache_mode = 'force_generic_plan';   -- luôn generic
SET plan_cache_mode = 'auto';                 -- mặc định
```

Trong JDBC:
```
prepareThreshold=0     -- tắt server-side prepare hoàn toàn
```

Tham số này từng bắt buộc khi đi qua PgBouncer ở transaction mode. Từ PgBouncer 1.21 thì không còn, xem [01-01 §2.5](01-01-process-connection-model.md).


Đánh đổi của `prepareThreshold=0`: mất lợi ích cache plan trong session, tốn CPU parse. Với PostgreSQL chi phí parse thấp hơn Oracle nhiều nên thường chấp nhận được.

### 2.4 Ghim plan: SQL Plan Management và `pg_stash_advice`

SPM của Oracle là cơ chế đầy đủ nhất trong ba engine.

```
Baseline = tập plan ĐÃ ĐƯỢC CHẤP NHẬN cho một SQL statement.

Khi optimizer sinh plan mới:
    nếu plan mới nằm trong baseline đã accept  → dùng
    nếu không                                   → dùng plan cũ trong baseline,
                                                  ghi plan mới ở trạng thái
                                                  UNACCEPTED để đánh giá sau
```

Quy trình evolution: `DBMS_SPM.EVOLVE_SQL_PLAN_BASELINE` chạy thử plan mới, so sánh hiệu năng thực tế, chỉ accept nếu tốt hơn.

**Đây là giải pháp đúng về mặt nguyên tắc** cho bài toán plan regression: không đóng băng vĩnh viễn (như hint), mà cho phép tiến hoá có kiểm chứng.

```sql
SELECT sql_handle, plan_name, enabled, accepted, fixed
FROM   dba_sql_plan_baselines WHERE sql_text LIKE '%orders%';

-- Ghim khẩn cấp một plan đang tốt
DECLARE n NUMBER;
BEGIN
  n := DBMS_SPM.LOAD_PLANS_FROM_CURSOR_CACHE(sql_id => 'abc123');
END;
```

**PostgreSQL từ PG19** có hai module đi kèm:

- `pg_plan_advice`: đọc ra "lời khuyên" mô tả một plan, và áp lại lời khuyên đó khi lập plan.
- `pg_stash_advice`: lưu lời khuyên theo **query id**, nên không phải sửa SQL của ứng dụng.

```sql
-- cần pg_stash_advice trong shared_preload_libraries
SELECT pg_create_advice_stash('khan_cap');
SELECT pg_set_stashed_advice('khan_cap', 123456789, 'INDEX_SCAN(orders orders_pkey)');
ALTER DATABASE app SET pg_stash_advice.stash_name = 'khan_cap';   -- áp cho phiên mới
```

So với SPM thì còn thiếu phần quan trọng: không tự thử plan mới rồi so sánh. Bạn ghim tay và phải tự nhớ gỡ. Plan đã cache cũng không đổi khi bạn sửa stash. Trước PG19, lựa chọn là extension ngoài `pg_hint_plan`.

### 2.5 Đánh đổi tổng thể: throughput vs predictability

| | Oracle (shared cache) | PostgreSQL (per-session) |
|---|---|---|
| CPU cho parse | Rất thấp (soft parse) | Cao hơn |
| Plan tươi | Không (có thể kẹt) | Có |
| Plan đổi bất ngờ | **Có** (peeking, stats refresh, cache flush) | Ít hơn nhiều |
| Chẩn đoán | Phức tạp (child cursor, ACS, baseline) | Đơn giản hơn |
| Chống regression | SPM: có quy trình thử và duyệt | Ghim tay bằng `pg_stash_advice` (PG19) |
| Contention | Library cache mutex | Không có |

Kết luận không có bên thắng: Oracle tối ưu cho **throughput ở quy mô lớn với workload lặp lại**; PostgreSQL tối ưu cho **tính dự đoán được**. Với đội ngũ nhỏ không có DBA chuyên trách, tính dự đoán thường có giá trị hơn.

Plan của PostgreSQL vẫn có thể đổi mà không ai đụng vào code: autovacuum chạy `ANALYZE`, mẫu khác, ước lượng khác. Case bên dưới là một ví dụ.

---

## 3. Observable

**Oracle**
```sql
-- Tỉ lệ hard parse
SELECT name, value FROM v$sysstat
WHERE  name IN ('parse count (total)','parse count (hard)','execute count');
-- hard/total > 5% với workload OLTP = có vấn đề bind variable

-- SQL có nhiều plan khác nhau = không ổn định
SELECT sql_id, count(DISTINCT plan_hash_value) AS plans, sum(executions)
FROM   v$sql GROUP BY sql_id HAVING count(DISTINCT plan_hash_value) > 1
ORDER  BY 3 DESC;

-- Tìm SQL không dùng bind (nhiều text gần giống nhau)
SELECT force_matching_signature, count(*) AS variants
FROM   v$sql WHERE force_matching_signature <> 0
GROUP  BY force_matching_signature HAVING count(*) > 20 ORDER BY 2 DESC;
```
Query cuối là cách nhanh nhất tìm ra chỗ app đang nối chuỗi thay vì dùng bind.

**PostgreSQL**
```sql
SELECT queryid, calls, mean_exec_time, stddev_exec_time,
       round(stddev_exec_time/nullif(mean_exec_time,0),2) AS cv
FROM   pg_stat_statements WHERE calls > 100 ORDER BY cv DESC LIMIT 20;
```
Hệ số biến thiên (cv) cao = plan không ổn định hoặc dữ liệu lệch. Đây là tín hiệu gián tiếp; PG19 bổ sung số lần chạy generic và custom plan ngay trong view này.

```sql
-- Kiểm tra generic plan có tệ hơn không
SET plan_cache_mode = 'force_generic_plan';
EXPLAIN (ANALYZE) EXECUTE my_stmt(...);
SET plan_cache_mode = 'force_custom_plan';
EXPLAIN (ANALYZE) EXECUTE my_stmt(...);
```

---

## 4. Best practices

- **Luôn dùng bind variable / `PreparedStatement`.** Bắt buộc với Oracle, tốt cho mọi engine, và là biện pháp chống SQL injection.
- **Nhưng:** với cột phân bố cực lệch và query có literal cố định (ví dụ `status = 'FAILED'` trong job dọn dẹp), literal có thể tốt hơn bind. Đây là ngoại lệ có ý thức, không phải cẩu thả.
- Trên Oracle, dùng SPM cho các SQL quan trọng **trước khi** nâng cấp version hoặc thu thập lại thống kê. Đây là biện pháp phòng ngừa regression tốt nhất.
- Trên PostgreSQL với cột lệch: `plan_cache_mode = 'force_custom_plan'` cho session/query cụ thể, hoặc `prepareThreshold=0`.
- Theo dõi số `plan_hash_value` khác nhau cho mỗi `sql_id` (Oracle) và `stddev/mean` (PG) như chỉ số plan stability.
- Không dùng `CURSOR_SHARING = FORCE` như giải pháp lâu dài. Nó là băng cứu thương.

---

## 5. Lỗi thường gặp trong production

**5.1 Nối chuỗi SQL trong vòng lặp**
```java
for (Long id : ids) {
    jdbc.query("SELECT * FROM orders WHERE id = " + id);  // hard parse mỗi lần
}
```
Trên Oracle: hàng nghìn hard parse/giây, library cache mutex, CPU 100% vì parse. Sửa: `PreparedStatement` + batch, hoặc `WHERE id = ANY(?)`.

**5.2 Query chậm đột ngột sau lần chạy thứ 6 (PostgreSQL)**
Chuyển sang generic plan. Xem bằng `EXPLAIN (GENERIC_PLAN)`, không phải `EXPLAIN` với giá trị cụ thể.

**5.3 Plan tệ sau restart Oracle**
Library cache trống, hard parse đầu tiên trúng một bind value không đại diện, plan kẹt. Phòng: SPM baseline cho các SQL trọng yếu.

**5.4 Plan đổi sau khi gather statistics**
Thống kê mới → cost model tính khác → plan khác → có thể tệ hơn. Đây là lý do SPM tồn tại. Trên PostgreSQL, `ANALYZE` cũng có rủi ro tương tự, và không có cơ chế nào tự chặn plan mới tệ hơn.

**5.5 Ghim hint vào SQL rồi quên**
Hint đóng băng plan vĩnh viễn. Sáu tháng sau dữ liệu đổi, plan cũ trở thành tệ, nhưng không ai nhớ có hint. Nếu buộc phải hint, ghi chú lý do và ngày rà soát ngay trong SQL.

**5.6 `CURSOR_SHARING = FORCE` toàn hệ thống**
Chữa được hard parse nhưng mọi literal bị thay bằng bind → mất histogram → plan xấu đi trên các cột lệch. Đổi một vấn đề lấy một vấn đề khác.

---

## 6. Case production

**GoCardless** gặp đúng loại sự cố của bài này: không deploy, không đổi schema, một truy vấn dưới 50 ms bỗng chậm vì `ANALYZE` tự động lấy mẫu và đoán sai `n_distinct`. Kể ở [03-01](../03-optimizer/03-01-thong-ke-va-uoc-luong.md#6-case-production).

**Tự kiểm tra trên hệ thống của bạn:** lưu `queryid`, `calls`, `mean_exec_time` từ `pg_stat_statements` mỗi giờ. Khi có người báo chậm, so hai mốc sẽ biết ngay câu nào đổi hành vi và từ lúc nào. Không có lịch sử này thì chỉ còn cách đoán.

---

## 7. Câu hỏi Senior/Architect

1. Vì sao PostgreSQL không thể có shared plan cache như Oracle? Truy về trục 1. Nếu muốn làm, phải thay đổi gì ở tầng nào?
2. Bind peeking vừa cứu vừa giết. Phát biểu chính xác nó cứu cái gì và giết cái gì, và ACS vá được bao nhiêu phần của vấn đề.
3. PostgreSQL chuyển sang generic plan sau lần thứ 6. Vì sao là 6? Ngưỡng này nên phụ thuộc yếu tố nào nếu được thiết kế lại?
4. SPM cho phép plan tiến hoá có kiểm chứng, `pg_stash_advice` thì ghim tay. Thiết kế phần còn thiếu trên nền `pg_stash_advice`: cần lưu gì, ở đâu, và khó ở chỗ nào?
5. Một SQL trên Oracle có 12 `plan_hash_value` khác nhau trong 24 giờ. Liệt kê 4 nguyên nhân có thể và cách phân biệt.
6. Khi nào literal tốt hơn bind variable? Đưa hai ví dụ cụ thể và biện luận bằng cardinality estimation.
7. Đội của bạn chuyển từ Oracle sang PostgreSQL. Liệt kê những giả định về plan stability mà team sẽ mang theo và bị sai, cùng biện pháp thay thế cho từng cái.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- PostgreSQL 19, [PREPARE](https://www.postgresql.org/docs/19/sql-prepare.html), [EXPLAIN](https://www.postgresql.org/docs/19/sql-explain.html), [pg_plan_advice](https://www.postgresql.org/docs/19/pgplanadvice.html), [pg_stash_advice](https://www.postgresql.org/docs/19/pgstashadvice.html), [pg_stat_statements](https://www.postgresql.org/docs/19/pgstatstatements.html)
- PgBouncer, [Changelog](https://www.pgbouncer.org/changelog.html)
