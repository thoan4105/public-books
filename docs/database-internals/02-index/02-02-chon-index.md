# 02-02: Chọn index

Ngày 05/04/2023, GitLab.com chạy với 6 replica thay vì 8. Vài tuần trước họ cũng từng chạy 6 replica mà không sao, và tổng tải không tăng đáng kể. Lần này truy vấn trên một số replica chậm hẳn trong nhiều giờ, PgBouncer hết kết nối, người dùng thấy lỗi. Không truy vấn nào đổi plan, không có khóa bảng nào chặn ai.

Mỗi index được thêm vào đều có lý do chính đáng. Tổng của chúng thì không ai tính. Lời giải ở [§8](#8-case-production).

!!! info "Phiên bản"
    Đối chiếu tài liệu PostgreSQL 19 ngày 2026-12-28. Plan và số đo lấy từ `labs/database` (`postgres:19`, bảng `orders` 3 triệu dòng, 50.000 khách, `random_page_cost=1.1`).

---

## 1. Thứ tự cột trong composite index

**Cột so sánh bằng đứng trước, cột khoảng hoặc cột sắp xếp đứng sau.** B-tree chỉ thu hẹp được vùng quét bằng dãy cột `=` liên tiếp từ trái, cộng thêm một cột khoảng ngay sau đó.

Tìm đơn của khách 777 trong 4 tháng (26 dòng):

| Index | Số page đọc |
|---|---|
| `(customer_id, created_at)` | 29 |
| `(created_at, customer_id)` | 4.080 |

Cả hai plan đều ghi `Index Scan` và cả hai cột đều nằm trong `Index Cond`. Khác biệt chỉ lộ ra ở dòng `Buffers`. Với index thứ hai, engine đi qua toàn bộ entry của 4 tháng rồi mới lọc khách ngay trong index.

**Hai điều hay bị nói sai:**

- *"Cột có nhiều giá trị nhất phải đứng đầu."* Không đúng khi mọi cột đều so bằng: thứ tự giữa các cột `=` không đổi số page phải đọc cho truy vấn đó. Hãy xếp theo truy vấn nào khác cần dùng lại phần đầu của index.
- *"Có `(a, b)` rồi vẫn cần `(a)`."* Thường là thừa. Lab cho thấy `count(*) WHERE customer_id = 777` dùng ngay index `(customer_id, created_at)`, đọc 5 page. Ngoại lệ: index `(a)` nhỏ hơn nhiều nhờ dedup, hoặc là unique index giữ ràng buộc.

## 2. Index phục vụ cả `ORDER BY ... LIMIT`

Câu "20 đơn mới nhất của một khách":

```sql
SELECT * FROM orders WHERE customer_id = 777 ORDER BY created_at DESC LIMIT 20;
```

| Index | Plan | Page đọc |
|---|---|---|
| `(customer_id)` | Đọc hết 65 đơn, rồi sort | 71 |
| `(customer_id, created_at)` | Quét ngược, dừng sau 20 dòng, không sort | 23 |

Khách này chỉ có 65 đơn nên chênh lệch nhỏ. Với khách có 200.000 đơn, dòng đầu vẫn phải đọc cả 200.000, dòng sau vẫn dừng ở 20.

## 3. Bỏ qua cột đầu: skip scan

Trước PG18, câu hỏi "index `(a, b)` có dùng được cho `WHERE b = ?` không" có câu trả lời gần như luôn là không. Từ PG18, B-tree tự lặp qua từng giá trị của cột đầu. Lọc 1 giờ theo `created_at`:

| Index | Cột đầu có | `Index Searches` | Page đọc |
|---|---|---|---|
| `(status, created_at)` | 4 giá trị | 9 | 59 |
| `(customer_id, created_at)` | 50.000 giá trị | 1 | 11.797 |

Dòng thứ hai là quét **toàn bộ** index, không phải skip scan. Tài liệu nói rõ: cách này chỉ có lợi khi cột đầu ít giá trị. Skip scan cứu được một truy vấn phụ, không thay cho index đúng.

## 4. Index Only Scan và visibility map

Nếu mọi cột cần đọc đều có trong index, PostgreSQL có thể bỏ qua heap, với điều kiện visibility map ghi nhận page đó toàn dòng ai cũng nhìn thấy. `Heap Fetches` cho biết phải quay lại heap bao nhiêu lần.

```sql
CREATE INDEX i_cust_inc ON orders (customer_id) INCLUDE (amount);
SELECT sum(amount) FROM orders WHERE customer_id BETWEEN 1000 AND 1100;
```

| Thời điểm | `Heap Fetches` | Page đọc |
|---|---|---|
| Ngay sau `VACUUM` | 0 | 229 |
| Sau một `UPDATE` rải khắp bảng | 6.285 | 6.741 |
| `VACUUM` lại | 0 | 229 |

Plan vẫn mang tên `Index Only Scan` ở cả ba lần. Bảng ghi nhiều mà autovacuum thưa thì covering index gần như mất tác dụng. Từ PG19, quét bảng thông thường cũng có thể đánh dấu page là all-visible, nên tình trạng này nhẹ đi nhưng không hết.

**`INCLUDE` hay thêm vào khóa?** Dùng `INCLUDE` khi cột chỉ để đọc, không lọc và không sắp xếp, hoặc khi cần giữ ràng buộc unique trên phần khóa. Cái giá: index có `INCLUDE` không được dedup, và sửa cột đó thì `UPDATE` không còn HOT.

## 5. Partial index

Bảng việc cần làm có 3 triệu dòng nhưng chỉ vài nghìn dòng đang chờ:

```sql
CREATE INDEX i_pending ON orders (created_at) WHERE status = 'PENDING';
```

88 kB so với 20 MB của index đầy đủ trên `status`. Nó còn không bị đụng tới khi sửa những dòng ngoài điều kiện.

Bẫy: planner phải **chứng minh** được điều kiện truy vấn nằm trong điều kiện index. Với `WHERE status = ?` và generic plan, planner không biết tham số là gì nên không dùng được index này. Viết hằng số thẳng vào SQL cho điều kiện của partial index.

## 6. BRIN: chỉ khi thứ tự vật lý khớp

BRIN lưu min/max cho mỗi 128 page. Rất nhỏ (32 kB cho bảng 385 MB), nhưng chỉ loại được block khi giá trị gần nhau nằm gần nhau trên đĩa.

Lấy một ngày dữ liệu (8.640 dòng) từ bảng 22.080 page:

| Tình huống | Block heap phải đọc |
|---|---|
| Vừa nạp, `created_at` tăng dần | 256 |
| Sau khi `UPDATE` 2% số dòng rải đều | 612 |
| Lọc theo `customer_id` phân bố ngẫu nhiên | 22.080 (cả bảng) |

Dòng thứ hai đáng nhớ: `correlation` vẫn là 0,96 mà số block đã tăng 2,4 lần, vì mỗi dòng cũ dời xuống cuối bảng kéo rộng khoảng min/max ở đó. BRIN hợp với bảng chỉ ghi thêm: log, sự kiện, đo đạc.

## 7. Các loại còn lại

| Loại | Dùng khi | Không dùng khi |
|---|---|---|
| GIN | Full-text, `jsonb @>`, mảng | Cột ghi rất dày; mỗi dòng sinh nhiều entry |
| GiST | Khoảng thời gian, hình học, tìm gần nhất, `EXCLUDE` | So sánh bằng thông thường |
| Hash | Chỉ `=` trên khóa dài | Cần sắp xếp, khoảng, hoặc unique |
| Index trên biểu thức | `WHERE lower(email) = ?` | Truy vấn viết khác biểu thức một chút là không khớp |
| Bitmap (Oracle) | Kho dữ liệu, nạp theo lô | OLTP: một entry phủ nhiều dòng nên sửa một dòng khóa cả vùng |

**`IN` với danh sách lớn.** `= ANY(array)` với vài trăm giá trị vẫn chạy tốt trên B-tree: PG17 trở đi gộp các giá trị nằm cùng page lá thay vì đi từ gốc cho từng giá trị. Khi danh sách lên hàng chục nghìn, nạp nó vào bảng tạm, `ANALYZE` rồi join, để planner biết kích thước thật.

---

## 8. Case production

### GitLab, 04/2023: 57 index trên một bảng

**Bối cảnh.** Các replica phục vụ truy vấn chỉ đọc của GitLab.com, đỉnh 60.000 truy vấn/giây mỗi replica. Số replica vừa giảm từ 8 xuống 6.

**Triệu chứng.** Thời gian truy vấn trung bình tăng vọt trên một số replica, pool của PgBouncer cạn, kéo theo lỗi phía người dùng. Lấy mẫu `pg_stat_activity` thấy hàng trăm backend cùng chờ `LWLock: lock_manager`. Biểu đồ chỉ có hai trạng thái: không ai chờ, hoặc hàng trăm người chờ.

**Cơ chế.** Trước khi chọn plan, planner phải lấy khóa trên bảng **và trên mọi index của bảng**, kể cả index không dùng tới. Mỗi backend có một số ô "fast path" để tự ghi khóa nhẹ mà không đụng bảng khóa chung. Ở các bản trước PG18, con số đó là 16. Khóa thứ 17 trở đi phải ghi vào bảng khóa chung, được bảo vệ bởi 16 lightweight lock cho cả server.

GitLab có 17 bảng nhiều hơn 16 index; bảng `projects` có 57, tức 58 khóa cho một truy vấn đơn giản nhất. Khảo sát 2 giờ cho thấy gần 70% số khóa phải đi đường chậm. Khi số truy vấn mỗi giây trên mỗi replica tăng, 16 lock đó thành điểm nghẽn. Nhóm kỹ sư cho rằng cách giải thích đơn giản nhất cho việc cùng 6 replica mà lần này hỏng là số khóa trung bình mỗi truy vấn đã tăng dần theo thay đổi schema và truy vấn.

**Cách xử lý.** Thêm lại replica để giảm truy vấn mỗi máy. Theo dõi số backend chờ `lock_manager` như một chỉ số bão hòa. Về lâu dài: bỏ index thừa trên bảng nóng, giảm số bảng join, đảm bảo truy vấn trên bảng partition luôn lọc theo khóa partition.

**Áp vào hệ thống của bạn.** Đếm số index trên những bảng nóng nhất:

```sql
SELECT relid::regclass AS bang, count(*) AS so_index,
       count(*) FILTER (WHERE idx_scan = 0) AS chua_dung
FROM   pg_stat_user_indexes GROUP BY 1 ORDER BY 2 DESC LIMIT 20;
```

`idx_scan` tính riêng trên từng node: index "chưa dùng" ở primary có thể đang phục vụ replica. Xem thêm `last_idx_scan` (PG16+) và loại trừ index giữ unique.

Rồi đếm xem có ai đang chờ, nên đưa vào metric lấy mẫu mỗi vài giây:

```sql
SELECT wait_event, count(*) FROM pg_stat_activity
WHERE  state = 'active' AND wait_event_type = 'LWLock' GROUP BY 1 ORDER BY 2 DESC;
```

Lab [13-fastpath.sql](https://github.com/thoan4105/public-books/blob/main/labs/database/sql/13-fastpath.sql) tạo bảng có 30 index rồi chạy một câu `SELECT`:

| Bản | Khóa đi fast path | Khóa đi đường chậm |
|---|---|---|
| PostgreSQL 17.12 | 16 | 15 |
| PostgreSQL 19.0 | 31 | 0 |
| Cả hai, prepared statement đã có generic plan | 1 khóa tổng cộng | 0 |

Dòng cuối là cách giảm rẻ nhất: plan đã cache thì không phải khóa lại những index không dùng.

**Giới hạn.** Ở quy mô vài nghìn truy vấn/giây bạn gần như không gặp chuyện này. Từ PG18 số ô fast path tăng theo `max_locks_per_transaction` nên ngưỡng lùi xa hơn nhiều, nhưng chi phí khác của index thừa vẫn còn: ghi thêm WAL, mất HOT, planner chậm hơn.

---

## 9. Quy trình thêm một index

1. Lấy truy vấn thật từ `pg_stat_statements`, xếp theo `total_exec_time`.
2. Chạy `EXPLAIN (ANALYZE, BUFFERS)` với tham số thật, ghi lại số page.
3. Xem index sẵn có: thêm một cột vào cuối có đủ không?
4. Tạo bằng `CREATE INDEX CONCURRENTLY`, đặt `lock_timeout`, rồi kiểm tra `indisvalid`.
5. Đo lại số page. Không giảm thì xóa.
6. Bù lại: tìm một index thừa để bỏ.

## 10. Câu hỏi tự kiểm

1. Truy vấn `WHERE a = ? AND b > ? AND c = ? ORDER BY b`. Thứ tự cột nào tốt nhất?
2. `EXPLAIN` ghi `Index Only Scan` mà vẫn chậm. Nhìn vào đâu?
3. Vì sao bảng partition không có điều kiện trên khóa partition lại làm nặng lock manager?
4. `correlation = 0,96` có đủ để kết luận BRIN sẽ tốt không?

??? note "Gợi ý"
    1. `(a, c, b)`: hai cột `=` trước, rồi cột vừa là khoảng vừa là thứ tự sắp xếp.
    2. `Heap Fetches`, rồi tới lần `VACUUM` gần nhất.
    3. Phải khóa mọi partition cùng mọi index của từng partition.
    4. Không. Vài phần trăm dòng nằm lạc chỗ đủ kéo rộng khoảng min/max. Đo số `Heap Blocks`.

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- GitLab, [Investigate intermittent saturation of lock_manager lwlocks in main db replicas](https://gitlab.com/gitlab-com/gl-infra/scalability/-/issues/2301) (nguồn chính của case)
- pganalyze, [GitLab's challenge with Postgres LWLock lock_manager contention](https://pganalyze.com/blog/5mins-postgres-LWLock-lock-manager-contention)
- PostgreSQL 19, [Multicolumn Indexes](https://www.postgresql.org/docs/19/indexes-multicolumn.html) (skip scan)
- PostgreSQL 19, [Index-Only Scans and Covering Indexes](https://www.postgresql.org/docs/19/indexes-index-only-scans.html)
- PostgreSQL, [Release Notes 17](https://www.postgresql.org/docs/17/release-17.html), [18](https://www.postgresql.org/docs/18/release-18.html), [19](https://www.postgresql.org/docs/19/release-19.html)
- Câu hỏi gốc: [composite index và cột đầu](https://dba.stackexchange.com/questions/27481), [IN với danh sách lớn](https://dba.stackexchange.com/questions/91247)
