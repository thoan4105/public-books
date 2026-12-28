# 02-01: B-tree bên trong

Chèn cùng 1 triệu dòng vào ba bảng, chỉ khác kiểu khóa chính. Khóa tăng dần cho index 21 MB; UUID v4 cho index 38 MB, sinh thêm 30% WAL và chậm gấp đôi. Dữ liệu 16 byte so với 8 byte chỉ giải thích được một phần, vì UUID v7 cũng 16 byte mà index chỉ 30 MB.

Phần còn lại nằm ở cách B-tree tách page.

!!! info "Phiên bản"
    Đối chiếu tài liệu PostgreSQL 19 ngày 2026-12-28. Số đo lấy từ `labs/database` với `postgres:19`. Phần InnoDB và Oracle mô tả cơ chế chung, chưa chạy lab.

---

## 1. Cây cao bao nhiêu

Mỗi page 8 KB chứa vài trăm khóa, nên cây rất thấp và rất rộng. Đo trên khóa chính `bigint` của bảng 3 triệu dòng:

```sql
SELECT level FROM bt_metap('orders_pkey');                          -- 2
SELECT tree_level, internal_pages, leaf_pages, avg_leaf_density
FROM   pgstatindex('orders_pkey');                                  -- 2 | 30 | 8197 | 90.04
```

`level = 2` nghĩa là gốc → trung gian → lá, tức ba page. Mỗi page lá chứa 367 entry, 30 page nội bộ đủ dẫn tới 8.197 page lá.

Ước lượng cho 1 tỷ dòng với cùng mật độ: 1 tỷ / 366 ≈ 2,7 triệu page lá; / ~280 ≈ 9.800 page trung gian; / 280 ≈ 35; rồi một page gốc. Bốn tầng. Từ 3 triệu lên 1 tỷ dòng chỉ thêm **một** lần đọc page, và các tầng trên gần như luôn nằm trong RAM.

Hệ quả: khi tra cứu theo khóa bị chậm, chiều cao cây hiếm khi là thủ phạm. Chỗ tốn là số page heap phải đọc sau khi tìm được khóa.

## 2. Page split

Page lá đầy thì tách. Có hai trường hợp:

- **Chèn ở giữa**: chia khoảng đôi. Hai page đều còn trống nhiều, mật độ trung bình dài hạn quanh 70%.
- **Chèn ở mép phải** (khóa tăng dần): PostgreSQL để page trái gần đầy theo `fillfactor` (mặc định 90 cho B-tree) và mở page mới. Mật độ giữ quanh 90%.

Lab [02-uuid.sql](https://github.com/thoan4105/public-books/blob/main/labs/database/sql/02-uuid.sql) chèn 1 triệu dòng theo 20 lô vào mỗi bảng, có checkpoint xen giữa:

| Khóa chính | WAL | Thời gian | Kích thước index | Mật độ lá |
|---|---|---|---|---|
| `bigint` tăng dần | 227 MB | 2,2 s | 21 MB | 90% |
| UUID v7 (`uuidv7()`, PG18+) | 240 MB | 2,8 s | 30 MB | 90% |
| UUID v4 | 295 MB | 4,4 s | 38 MB | 71% |

Bảng này nằm gọn trong RAM. Khi index lớn hơn `shared_buffers`, UUID v4 còn tệ hơn: mỗi lần chèn chạm một page lá ngẫu nhiên, có thể phải đọc đĩa, và sau mỗi checkpoint lại phải ghi nguyên page đó vào WAL ([full page write](../00-nen-tang/00-02-durability-wal.md)).

## 3. Page rỗng và index bloat

PostgreSQL chỉ xóa page B-tree khi page đó **rỗng hoàn toàn**; nó không gộp hai page còn vài entry. Vì thế kiểu xóa tệ nhất là xóa gần hết nhưng chừa lại rải rác: mỗi page giữ một hai khóa và không bao giờ được thu hồi. Tài liệu PostgreSQL khuyên reindex định kỳ cho đúng kiểu dữ liệu này.

Hai cơ chế giúp index bớt phình khi update nhiều:

- **Simple deletion**: index scan đi ngang thấy entry đã chết thì đánh dấu, lần sắp tách page sau sẽ dọn.
- **Bottom-up deletion** (PG14+): khi page sắp tách vì nhiều version của cùng một dòng, B-tree chủ động dọn trước. Nó chỉ giúp những index mà `UPDATE` **không** đổi giá trị cột.

Cả hai đều bó tay nếu một transaction dài đang giữ horizon: entry chưa được phép chết thì không ai dọn được ([01-04](../01-truc-kien-truc/01-04-mvcc.md)).

**Heap bloat và index bloat là hai bệnh khác nhau.** `VACUUM` thường xuyên giữ được heap ổn định nhưng không làm index nhỏ lại. Đo riêng:

```sql
CREATE EXTENSION IF NOT EXISTS pgstattuple;
SELECT avg_leaf_density, leaf_fragmentation, deleted_pages
FROM   pgstatindex('ten_index');        -- đọc toàn bộ index: chạy lúc thấp tải
```

Mật độ lá thấp hơn nhiều so với lúc vừa tạo là tín hiệu nên làm lại index:

```sql
REINDEX INDEX CONCURRENTLY ten_index;
```

Lệnh này không chặn ghi nhưng cần thêm chỗ cho bản mới, và nếu hỏng giữa chừng sẽ để lại một index `INVALID` phải tự xóa. Index đó không phục vụ truy vấn nhưng vẫn tốn chi phí ghi.

```sql
SELECT indexrelid::regclass FROM pg_index WHERE NOT indisvalid;
```

## 4. Deduplication

Từ PG13, các entry trùng khóa được gộp thành một khóa kèm danh sách `ctid`. Trên cột `status` chỉ có 4 giá trị, lab cho kết quả:

| Index trên `status` (3 triệu dòng) | Kích thước |
|---|---|
| Có dedup (mặc định) | 20 MB |
| `WITH (deduplicate_items = off)` | 66 MB |
| Partial, `WHERE status = 'PENDING'` | 88 kB |

Dedup **không** áp dụng cho `numeric`, `jsonb`, `float4/8`, `char(n)`, text với collation không xác định, kiểu mảng/composite/range, và mọi index có `INCLUDE`. Lý do chung: hai giá trị "bằng nhau" theo phép so sánh vẫn có thể khác nhau khi hiển thị, ví dụ `1.0` và `1.00`. Một cột tiền kiểu `numeric` lặp nhiều vì thế không được lợi.

Index cũ nâng cấp bằng `pg_upgrade` từ trước PG13 chỉ có dedup sau khi `REINDEX`.

## 5. Tóm tắt khi chọn khóa chính

| Lựa chọn | Dùng khi | Lưu ý |
|---|---|---|
| `bigint` identity/sequence | Mặc định | Lộ số lượng nếu đưa ra ngoài; id sinh ở DB |
| UUID v7 | Cần sinh id ở nhiều nơi, hoặc sẽ chia shard | Lộ thời điểm tạo; lớn gấp đôi `bigint` ở mọi FK và index |
| UUID v4 | Id phải khó đoán, bảng nhỏ | Trả giá ở page split và WAL |

Một cách kết hợp thường dùng: `bigint` làm khóa chính nội bộ, UUID v4 làm mã công khai với một unique index riêng. Index đó vẫn bị split ngẫu nhiên, nhưng khóa ngoại và các index khác thì không.

## 6. Case production

Chưa tìm được case công khai nào nói riêng về page split hay index bloat mà có đủ số liệu và người đứng tên. Vì vậy bài này dùng số đo từ lab. Case Uber ở [01-03](../01-truc-kien-truc/01-03-page-tuple-layout.md) nói về chi phí ghi vào nhiều index, còn GitLab ở [02-02](02-02-chon-index.md) nói về chi phí của việc có quá nhiều index.

**Tự kiểm tra trên hệ thống của bạn.** Lấy 10 index lớn nhất, so mật độ lá với lúc vừa `REINDEX` trên một bản restore:

```sql
SELECT indexrelid::regclass, pg_size_pretty(pg_relation_size(indexrelid)), idx_scan
FROM   pg_stat_user_indexes ORDER BY pg_relation_size(indexrelid) DESC LIMIT 10;
```

## 7. Câu hỏi tự kiểm

1. Bảng tăng từ 10 triệu lên 1 tỷ dòng, tra theo khóa chính thêm bao nhiêu lần đọc page?
2. Xóa 95% đơn hàng cũ, chừa lại 5% đơn đang tranh chấp nằm rải rác. `VACUUM` xong index có nhỏ lại không? Làm gì tiếp?
3. Vì sao dedup không dùng được cho `numeric`?
4. Bottom-up deletion giúp index trên cột nào khi chạy `UPDATE orders SET status = ...`: `status` hay `customer_id`?

??? note "Gợi ý"
    1. Thường là một.
    2. Không, trừ những page rỗng hẳn. `REINDEX CONCURRENTLY`, hoặc thiết kế lại để xóa theo partition.
    3. `1.0 = 1.00` nhưng phải in ra khác nhau; gộp lại sẽ mất một dạng.
    4. `customer_id`. Entry trong index `status` là giá trị mới thật, không phải bản sao của cùng giá trị.

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- PostgreSQL 19, [B-Tree Indexes: Behavior và Implementation](https://www.postgresql.org/docs/19/btree.html)
- PostgreSQL 19, [Routine Reindexing](https://www.postgresql.org/docs/19/routine-reindex.html)
- PostgreSQL 19, [CREATE INDEX: Building Indexes Concurrently](https://www.postgresql.org/docs/19/sql-createindex.html#SQL-CREATEINDEX-CONCURRENTLY)
- PostgreSQL 18, [Release Notes](https://www.postgresql.org/docs/18/release-18.html) (`uuidv7()`)
