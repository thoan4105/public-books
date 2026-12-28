# 03-02: Chi phí, LIMIT và join

```sql
SELECT * FROM viec WHERE trang_thai = 'LOI' ORDER BY id LIMIT 10;
```

Bảng 2 triệu dòng, 10.000 dòng lỗi, có index trên `trang_thai`. Bỏ `LIMIT 10` thì truy vấn trả đủ 10.000 dòng trong 1,2 ms. Thêm `LIMIT 10` vào, nó mất 201 ms.

Xin ít dữ liệu hơn lại chậm hơn 170 lần. Planner không hỏng; nó đang đặt cược.

!!! info "Phiên bản"
    Plan lấy từ PostgreSQL 19.0 ngày 2026-12-28, `labs/database/sql/05-optimizer.sql`, `random_page_cost = 1.1`, tắt parallel cho dễ đọc.

---

## 1. Đơn vị chi phí

Chi phí là số trừu tượng, không phải mili giây. Các hằng số chính:

| Tham số | Mặc định | Ý nghĩa |
|---|---|---|
| `seq_page_cost` | 1.0 | Đọc một page tuần tự |
| `random_page_cost` | 4.0 | Đọc một page ngẫu nhiên, đã tính rằng phần lớn nằm trong cache |
| `cpu_tuple_cost` | 0.01 | Xử lý một dòng |
| `cpu_index_tuple_cost` | 0.005 | Xử lý một entry index |
| `effective_cache_size` | 4GB | Gợi ý về lượng cache, không cấp phát gì |

Trên SSD, 4.0 thường quá cao và làm planner tránh index. 1.1 là giá trị khởi đầu quen dùng; đổi rồi so lại các truy vấn chính, vì nó ảnh hưởng tới **mọi** plan.

Mỗi node có hai con số `startup..total`: chi phí tới dòng đầu, và tới dòng cuối.

## 2. Bẫy `LIMIT`

Planner có hai lựa chọn cho câu ở đầu bài:

| Plan | Ý tưởng | Ước lượng cho LIMIT 10 | Thật |
|---|---|---|---|
| A: index `trang_thai`, rồi sort | Lấy cả 10.000, sắp xếp, trả 10 | ~1.100 | 166 page, 0,7 ms |
| B: đi dọc khóa chính, lọc | Đã đúng thứ tự, gặp đủ 10 thì dừng | **73** | 36.056 page, 201 ms |

Chi phí của B khi đọc hết là 71.819. Với `LIMIT`, planner chỉ tính một phần theo tỷ lệ: 71.819 × 10 / 9.867 ≈ 73. Phép tính đó giả định các dòng khớp **rải đều**. Trong lab, chúng nằm cả ở cuối, nên phải bỏ qua 1.990.000 dòng.

Thực tế rất hay gặp: việc lỗi là việc mới, đơn của khách mới nằm cuối bảng, và người ta luôn hỏi về cái mới. [GoCardless](03-01-thong-ke-va-uoc-luong.md) vấp đúng chỗ này, cộng thêm `n_distinct` sai làm mẫu số phình lên.

**Sửa tận gốc:** index cho cả lọc lẫn sắp xếp.

```sql
CREATE INDEX CONCURRENTLY ON viec (trang_thai, id);     -- 4 page, 0,04 ms
```

Planner không còn gì để cược. Khi chưa thêm index được ngay:

```sql
-- chặn việc đi dọc khóa chính: biểu thức không khớp index
SELECT * FROM viec WHERE trang_thai = 'LOI' ORDER BY id + 0 LIMIT 10;
-- hoặc tách bước
WITH x AS MATERIALIZED (SELECT * FROM viec WHERE trang_thai = 'LOI')
SELECT * FROM x ORDER BY id LIMIT 10;
```

Nhớ ghi chú lý do ngay cạnh, nếu không người sau sẽ dọn `+ 0` đi.

## 3. Ba kiểu join

| Kiểu | Tốt khi | Hỏng khi |
|---|---|---|
| Nested loop | Phía ngoài ít dòng, phía trong có index | Phía ngoài thật ra nhiều gấp nghìn lần ước lượng |
| Hash join | Hai tập lớn, điều kiện `=` | Bảng băm không vừa bộ nhớ, phải ghi ra đĩa |
| Merge join | Hai phía đã có thứ tự sẵn | Phải sort từ đầu |

Nested loop là plan **rủi ro nhất** khi ước lượng sai. Chi phí của nó tỷ lệ thẳng với số dòng phía ngoài: đoán 10 mà thật 100.000 thì chậm hơn 10.000 lần. Hash join trong cùng tình huống chỉ chậm hơn một chút. Vì vậy khi thấy nested loop với `loops` rất lớn, quay lại [03-01](03-01-thong-ke-va-uoc-luong.md) tìm chỗ đoán thiếu.

### `work_mem` và hash join

3 triệu đơn join 50.000 khách:

| `work_mem` | `Batches` | Ghi tạm | Thời gian |
|---|---|---|---|
| 1 MB | 2 | 4.496 page | 504 ms |
| 16 MB | 1 | 0 | 323 ms |

`Batches` lớn hơn 1 nghĩa là phải chia ra đĩa. Giới hạn thật của hash là `work_mem × hash_mem_multiplier` (mặc định 2.0), và áp dụng cho **mỗi node, mỗi tiến trình**, không phải mỗi truy vấn. Tăng cho riêng truy vấn cần thay vì cho cả server:

```sql
BEGIN; SET LOCAL work_mem = '64MB'; SELECT ...; COMMIT;
```

### Thứ tự join

Số cách xếp tăng theo giai thừa. PostgreSQL duyệt đủ cho tới `geqo_threshold` (12) bảng, sau đó dùng thuật toán di truyền: nhanh hơn nhưng không chắc tìm được plan tốt. Ngoài ra `join_collapse_limit` và `from_collapse_limit` (8) giới hạn số bảng được xáo trộn cùng lúc; vượt quá thì thứ tự viết trong câu `JOIN` bắt đầu có ý nghĩa.

## 4. Khi truy vấn đang chậm ngay lúc này

Theo thứ tự ít rủi ro:

1. `ANALYZE bang;` Chỉ lấy khóa nhẹ, thường mất vài giây.
2. Ép hướng đi cho riêng truy vấn đó: `SET LOCAL enable_nestloop = off;`. Chỉ trong transaction, không bao giờ đặt toàn server.
3. PG19: ghim một phần plan bằng `pg_plan_advice`.
4. Thêm index bằng `CONCURRENTLY`.

```sql
LOAD 'pg_plan_advice';
EXPLAIN (COSTS OFF, PLAN_ADVICE)            -- in ra lời khuyên ứng với plan hiện tại
SELECT * FROM viec WHERE trang_thai = 'LOI' ORDER BY id LIMIT 10;

SET pg_plan_advice.advice = 'INDEX_SCAN(viec viec_tt)';
```

Lab áp lời khuyên này cho câu ở đầu bài: 36.056 page còn 166, 201 ms còn 0,7 ms, và `EXPLAIN` xác nhận `/* matched */`. Áp dụng theo query ID mà không sửa ứng dụng thì dùng `pg_stash_advice`, xem [01-07](../01-truc-kien-truc/01-07-plan-stability.md). Trước PG19, extension ngoài `pg_hint_plan` làm việc tương tự.

Cả ba cách đầu chỉ mua thời gian. Ghi việc sửa gốc vào backlog ngay lúc đó.

## 5. Oracle và InnoDB

- **Oracle** thu thập chi phí đọc thật của hệ thống (system statistics) và có adaptive join: bắt đầu bằng nested loop, đổi sang hash khi số dòng vượt ngưỡng. Tham số `optimizer_index_cost_adj` làm mọi index trông rẻ đi cùng tỷ lệ; nó che vấn đề này và tạo vấn đề khác.
- **MySQL** có hash join từ các bản 8.0, và nested loop vẫn là lựa chọn chính cho OLTP. Lỗi `LIMIT` ở trên cũng có ở MySQL; công tắc `prefer_ordering_index` trong `optimizer_switch` tồn tại vì nó.

---

## 6. Case production

Case của bài này là GoCardless, kể đầy đủ ở [03-01](03-01-thong-ke-va-uoc-luong.md#6-case-production). Đọc lại nó sau §2: hãy tự tính vì sao đoán 2.688 dòng thay vì 20 làm plan đi dọc khóa chính trông rẻ hơn 130 lần.

**Áp vào hệ thống của bạn.** Tìm các câu có `ORDER BY ... LIMIT` nhỏ, thời gian dao động lớn:

```sql
SELECT queryid, calls, round(mean_exec_time::numeric, 1) AS tb_ms,
       round(max_exec_time::numeric, 1) AS max_ms, left(query, 80) AS query
FROM   pg_stat_statements
WHERE  query ILIKE '%order by%limit%' AND calls > 100
ORDER  BY max_exec_time / nullif(mean_exec_time, 0) DESC LIMIT 20;
```

Với mỗi câu, chạy `EXPLAIN (ANALYZE, BUFFERS)` bằng **giá trị hiếm nhất và mới nhất**, không phải giá trị đầu tiên bạn nghĩ ra. Dấu hiệu: `Rows Removed by Filter` lớn nằm dưới một node `Limit`.

## 7. Câu hỏi tự kiểm

1. Vì sao cùng câu truy vấn mà khách cũ nhanh, khách mới chậm?
2. `Hash Join` có `Batches: 64`. Ngoài tăng `work_mem`, còn nên nhìn gì?
3. Đặt `enable_seqscan = off` toàn server để "bắt dùng index" sai ở đâu?
4. Câu join 14 bảng cho plan mỗi lúc một khác. Vì sao?

??? note "Gợi ý"
    1. Dòng của khách mới nằm cuối thứ tự quét, nên plan đi dọc index phải bỏ qua gần cả bảng.
    2. Phía được băm có đúng là phía nhỏ hơn không, và ước lượng của nó có sai không.
    3. Nó phạt mọi plan có seq scan, kể cả khi seq scan là đúng, và che ước lượng sai bên dưới.
    4. Vượt `geqo_threshold`: tìm kiếm heuristic, thống kê đổi chút ít cũng ra kết quả khác.

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- PostgreSQL 19, [Query Planning](https://www.postgresql.org/docs/19/runtime-config-query.html), [Using EXPLAIN](https://www.postgresql.org/docs/19/using-explain.html)
- PostgreSQL 19, [pg_plan_advice](https://www.postgresql.org/docs/19/pgplanadvice.html)
- PostgreSQL 19, [Resource Consumption](https://www.postgresql.org/docs/19/runtime-config-resource.html) (`work_mem`, `hash_mem_multiplier`)
- GoCardless, [Debugging the Postgres query planner](https://gocardless.com/blog/debugging-the-postgres-query-planner/)
- MySQL 8.4, [Switchable Optimizations](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/switchable-optimizations.html), [Hash Join](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/hash-joins.html)
