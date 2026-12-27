# Tầng 2 — Index internals

> Trạng thái: **KHUNG**. Mở rộng khi học tới (sau Tầng 1).
> Tiên quyết: [`01-03`](../01-truc-kien-truc/01-03-page-tuple-layout.md) (page layout), [`01-04`](../01-truc-kien-truc/01-04-mvcc.md) (MVCC) — khác biệt lớn nhất giữa index ba engine nằm ở chỗ **index có biết visibility không**.

---

## Luận điểm trung tâm

B+Tree là chung. Khác biệt không nằm ở cấu trúc cây mà ở **quan hệ giữa index entry và version của row**:

| | Index entry trỏ tới | Biết visibility | Hệ quả |
|---|---|---|---|
| PostgreSQL | `ctid` (vị trí vật lý) | Không | Phải tra heap hoặc Visibility Map → Index-Only Scan phụ thuộc VACUUM |
| InnoDB | Giá trị PK | Không | Secondary lookup = 2 lần tra cứu (+ undo nếu cần version cũ) |
| Oracle | `ROWID` | Không | Tương tự PG nhưng không có VM |

Phải trả lời được câu này trước khi học bất kỳ loại index chuyên biệt nào.

---

## Dàn ý

### 2.1 B+Tree internals
- Node: internal vs leaf, sibling pointer, high key
- **Page split**: 50/50 ở giữa vs 90/10 ở rightmost — vì sao insert tuần tự cho fill factor cao hơn hẳn
- Underflow: PostgreSQL **không merge** index page (chỉ đánh dấu deleted, tái sử dụng qua FSM) → index bloat là hiện tượng tách biệt với heap bloat
- Deduplication (PG13+), prefix compression (InnoDB, Oracle)
- Tính chiều cao cây và số IO cho bảng 1 tỷ row

### 2.2 Index-Only Scan và Visibility Map
- Vì sao PostgreSQL cần VM mà InnoDB không cần khái niệm tương đương
- `Heap Fetches` trong EXPLAIN — chỉ số duy nhất cho biết Index-Only Scan có "only" thật không
- `INCLUDE` (covering index): khác gì với thêm cột vào key — kích thước, khả năng dùng cho `WHERE`, khả năng dedup

### 2.3 Index chuyên biệt
| Index | Cấu trúc | Thắng khi | Thua khi |
|---|---|---|---|
| GIN | Inverted | Full-text, `jsonb`, array | Update chậm; phải hiểu `fastupdate` + pending list |
| GiST | Cây cân bằng tổng quát | Geometric, range, KNN | Lossy → luôn cần recheck |
| BRIN | Min/max theo block range | Bảng rất lớn + tương quan vật lý cao | Vô dụng khi correlation thấp |
| Hash | Bảng băm | Chỉ `=` | Không range |
| Bitmap (Oracle) | Bitmap per value | Low cardinality, DW | **Chết trên OLTP** — khoá cả bitmap segment |
| Function-based | Index trên biểu thức | `WHERE lower(x)=…` | Phải khớp chính xác biểu thức |
| Partial (PG) | Index có `WHERE` | Truy vấn tập con nhỏ | Optimizer phải chứng minh được bao hàm |
| Reverse key (Oracle) | Đảo byte của key | Chống hot block khi insert tuần tự | Mất range scan |

### 2.4 Anti-pattern và nguyên nhân gốc
- Index trên cột low-cardinality — tính điểm hoà vốn selectivity
- Index thừa: chi phí ghi **và** chi phí optimize (nhiều lựa chọn hơn = plan lâu hơn)
- Composite prefix dư: có `(a,b,c)` thì `(a)`, `(a,b)` là thừa
- UUID v4 (xem [`01-03`](../01-truc-kien-truc/01-03-page-tuple-layout.md) §2.5)
- Index không bao giờ dùng: `pg_stat_user_indexes.idx_scan = 0`

### 2.5 Thứ tự cột trong composite index
- Quy tắc: cột `=` trước → cột range → cột chỉ để sort
- Vì sao thứ tự quyết định được GroupAggregate over Index-Only Scan hay phải Sort

---

## Observable

```sql
-- PostgreSQL: nhìn thẳng vào B-tree
CREATE EXTENSION IF NOT EXISTS pageinspect;
SELECT * FROM bt_metap('idx_name');
SELECT * FROM bt_page_stats('idx_name', 1);
SELECT * FROM bt_page_items('idx_name', 1);

SELECT indexrelname, idx_scan, idx_tup_read, idx_tup_fetch
FROM   pg_stat_user_indexes ORDER BY idx_scan;

SELECT * FROM pgstatindex('idx_name');   -- avg_leaf_density, leaf_fragmentation
```

```sql
-- Oracle
SELECT index_name, blevel, leaf_blocks, distinct_keys, clustering_factor
FROM   user_indexes;
```
`clustering_factor` của Oracle đo cùng thứ với `correlation` trong `pg_stats`: mức khớp giữa thứ tự logic của index và thứ tự vật lý của dữ liệu. Gần `num_rows` = phân tán = range scan đắt. Gần số block = tập trung = rẻ.

---

## Câu hỏi dẫn đường

1. Vì sao PostgreSQL không merge index page khi underflow? Hệ quả là gì, và `REINDEX CONCURRENTLY` giải quyết đến đâu?
2. Bitmap index rất mạnh trong DW và thảm hoạ trong OLTP. Cơ chế nào gây ra sự đảo ngược đó?
3. Tính chiều cao B+Tree cho 1 tỷ row, key 16 byte, page 8KB. So sánh số IO với hash index.
4. BRIN chỉ hiệu quả khi correlation cao. Tính số block range phải đọc ở correlation 0.99 và 0.1 để chứng minh.
5. Khi nào `INCLUDE` tốt hơn thêm cột vào key?
6. Secondary index của InnoDB tốn 2 lần tra cứu. Khi nào điều đó vẫn *tốt hơn* mô hình `ctid` của PostgreSQL?
