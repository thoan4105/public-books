# Tầng 3 — Optimizer & statistics

> Trạng thái: **KHUNG**. Tiên quyết: [`00-04`](../00-nen-tang/00-04-sql-to-plan.md) (SQL → plan), Tầng 2.
> Tầng phân biệt Senior và Expert rõ nhất, vì khó "học vẹt" nhất.

---

## Luận điểm trung tâm

Optimizer không sai vì thuật toán tệ. Nó sai vì **ước lượng cardinality sai**, và sai số **nhân lên** qua join tree. Mọi công cụ trong tầng này phục vụ một trong hai mục đích: làm ước lượng chính xác hơn, hoặc hạn chế thiệt hại khi nó vẫn sai.

---

## Dàn ý

### 3.1 Statistics: cái gì được lưu
- Sampling: `default_statistics_target` (PG, mặc định 100 → 300 sample point/bucket), `AUTO_SAMPLE_SIZE` (Oracle)
- MCV list + frequency
- Histogram: equi-height, frequency, hybrid (Oracle 12c+), top-frequency
- `n_distinct` — vì sao rất khó ước lượng đúng từ sample (bài toán "số loài" trong thống kê); khi nào nên set thủ công
- `correlation`: thực chất là **Spearman rank correlation**, không phải Pearson trên giá trị thô. Cột low-cardinality cho giá trị bị thổi phồng. Ảnh hưởng của nó bị trung hoà khi `random_page_cost = 1.1`.

### 3.2 Cardinality estimation
- Selectivity formula cho `=`, `<`, `BETWEEN`, `IN`, `LIKE`
- **Independence assumption**: vì sao nó luôn *under*estimate với cột tương quan
- Extended statistics: `CREATE STATISTICS (ndistinct, dependencies, mcv)` — giải pháp cấu trúc
- Oracle: column group statistics, expression statistics
- Join selectivity qua `n_distinct` hai phía
- **Error propagation**: sai số nhân theo cấp số nhân; vì sao query 8 bảng nguy hiểm hơn hẳn query 2 bảng

### 3.3 Cost model
- Thành phần cost của PostgreSQL (xem [`00-04`](../00-nen-tang/00-04-sql-to-plan.md) §2.2)
- Oracle system statistics: `sreadtim`, `mreadtim`, `cpuspeed`, `mbrc`
- `optimizer_index_cost_adj` — vì sao là công cụ nguy hiểm
- Startup vs total cost; LIMIT amplification

### 3.4 Join
- Nested Loop / Hash Join / Merge Join: cost model từng cái, điểm hoà vốn
- Join order: dynamic programming vs GEQO (`geqo_threshold = 12`)
- Oracle: giới hạn permutation, adaptive join (chuyển NL↔Hash lúc runtime)
- Left-deep vs bushy tree

### 3.5 Chống regression
Xem [`01-07-plan-stability.md`](../01-truc-kien-truc/01-07-plan-stability.md).

---

## Observable

```sql
-- PostgreSQL
SELECT attname, n_distinct, null_frac, correlation,
       most_common_vals, most_common_freqs
FROM   pg_stats WHERE tablename = 't';

CREATE STATISTICS s_city_district (dependencies, ndistinct, mcv)
  ON city, district FROM addresses;
ANALYZE addresses;
SELECT * FROM pg_statistic_ext_data;
```

```sql
-- Oracle
SELECT column_name, num_distinct, density, num_buckets, histogram
FROM   user_tab_col_statistics WHERE table_name = 'T';

SELECT * FROM TABLE(DBMS_XPLAN.DISPLAY_CURSOR(
  format => 'ALLSTATS LAST +PEEKED_BINDS'));
```
So `E-Rows` vs `A-Rows` là chỉ số quan trọng nhất trong toàn bộ tầng này.

---

## Giao thức chẩn đoán (thuộc lòng)

1. `EXPLAIN (ANALYZE, BUFFERS)`.
2. Với mỗi node tính `actual rows × loops`.
3. Tìm node **đầu tiên từ dưới lên** lệch estimate > 10×.
4. Node đó là gốc. Mọi lệch ở trên là thiệt hại phái sinh.
5. Phân loại nguyên nhân: thống kê cũ / cột tương quan / biểu thức không có stats / bind variable / skew.
6. Sửa nguyên nhân, không sửa triệu chứng. Đừng thêm index để vá estimate sai.

---

## Câu hỏi dẫn đường

1. Vì sao independence assumption luôn under-estimate với cột tương quan, không bao giờ over-estimate? Chứng minh bằng xác suất.
2. Vì sao `correlation` dùng Spearman chứ không Pearson? Vì sao cột low-cardinality cho giá trị bị thổi phồng?
3. Tính điểm hoà vốn Nested Loop vs Hash Join cho join 2 bảng; chỉ ra nó phụ thuộc đại lượng nào.
4. Với 5 join, mỗi bước sai 2× cùng hướng, sai số cuối là bao nhiêu?
5. Extended statistics giải quyết tương quan 2–3 cột. Vì sao không tạo cho mọi tổ hợp?
6. GEQO thay DP khi vượt 12 bảng. Đánh đổi là gì, và làm sao biết GEQO đang cho plan tệ?
7. `optimizer_index_cost_adj = 10` làm Oracle ưa index hơn. Vì sao đây là công cụ nguy hiểm so với sửa system statistics?
