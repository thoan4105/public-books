# 03-01: Thống kê và ước lượng số dòng

Một ngày, nhiều truy vấn của GoCardless vốn chạy dưới 50 ms bỗng rất lâu mới xong. Không deploy, không đổi index. Điểm chung: tất cả đều đụng tới một bảng gần nửa tỷ dòng.

Cách chữa đầu tiên của họ là chạy lại `ANALYZE`. Không ăn thua. Chạy thêm vài lần nữa thì truy vấn nhanh trở lại. Một cách chữa phụ thuộc vào may rủi như vậy cho biết khá nhiều về nguyên nhân. Lời giải ở [§6](#6-case-production).

!!! info "Phiên bản"
    Đối chiếu tài liệu PostgreSQL 19 ngày 2026-12-28. Số đo lấy từ `labs/database` (`sql/05-optimizer.sql`, `sql/14-ndistinct.sql`).

---

## 1. `ANALYZE` lưu lại những gì

`ANALYZE` không đọc cả bảng. Nó lấy mẫu `300 × statistics target` dòng, với target mặc định 100 là 30.000 dòng, dù bảng có 100 nghìn hay 1 tỷ dòng.

| Thống kê (`pg_stats`) | Dùng để đoán |
|---|---|
| `null_frac` | `IS NULL`, và phần loại trừ khỏi mọi phép so sánh |
| `most_common_vals`, `most_common_freqs` | `= 'giá trị phổ biến'` |
| `n_distinct` | `= 'giá trị không phổ biến'`, `GROUP BY`, join |
| `histogram_bounds` | `<`, `>`, `BETWEEN` |
| `correlation` | Index scan sẽ đọc ngẫu nhiên hay gần như tuần tự |

Với một giá trị không nằm trong danh sách phổ biến, ước lượng xấp xỉ:

```
số dòng ≈ tổng × (1 − null_frac) / n_distinct
```

`n_distinct` dương là số tuyệt đối; âm là tỷ lệ so với số dòng (`-1` nghĩa là duy nhất).

`correlation` so thứ tự vật lý của dòng với **thứ hạng** của giá trị, nằm trong khoảng -1 tới 1. Cột có ít giá trị cho con số khó diễn giải; đừng dùng riêng nó để quyết định BRIN ([02-02](../02-index/02-02-chon-index.md)).

## 2. `n_distinct` là con số khó đoán nhất

Thấy 30.000 dòng mẫu thì có thể suy ra tỷ lệ NULL rất chính xác. Nhưng đoán "cả bảng có bao nhiêu giá trị khác nhau" từ mẫu thì về mặt thống kê không có cách nào luôn đúng.

Còn tệ hơn khi các dòng cùng giá trị nằm **cạnh nhau**. PostgreSQL chọn ngẫu nhiên các page trước, rồi mới lấy dòng trong những page đó. Dòng cùng nhóm nằm chung page nên bị gặp lại nhiều lần, và công thức kết luận rằng có ít giá trị hơn thực tế.

Lab: 10 triệu dòng, 100.001 nhóm, mỗi nhóm 20 dòng chèn liền nhau, 80% còn lại NULL.

| | `n_distinct` | Dòng ước lượng mỗi nhóm (thật: 20) |
|---|---|---|
| Target 100 (mặc định) | 28.082 | 70 |
| Target 1000 | 100.618 | 20 |
| Đặt tay | 100.000 | 20 |

Kiểu dữ liệu này rất phổ biến: dòng chi tiết của đơn, giao dịch của đợt chi trả, log của phiên.

```sql
-- tăng mẫu cho đúng một cột
ALTER TABLE t ALTER COLUMN payout_id SET STATISTICS 1000;
-- hoặc đặt thẳng; số âm là tỷ lệ, tự đúng khi bảng lớn lên
ALTER TABLE t ALTER COLUMN payout_id SET (n_distinct = -0.01);
ANALYZE t;
```

Cả hai chỉ có tác dụng từ lần `ANALYZE` kế tiếp.

## 3. Các cột phụ thuộc nhau

Planner coi các điều kiện độc lập: `P(a và b) = P(a) × P(b)`. Biết quận thì suy ra tỉnh, nên phép nhân này sai. Lab với 30 tỉnh, 600 quận, 600.000 dòng:

| Điều kiện | Thật | Không có extended stats | `dependencies` | `mcv` (target 1000) |
|---|---|---|---|---|
| Quận thuộc tỉnh | 992 | 33 | 999 | 986 |
| Quận **không** thuộc tỉnh | 0 | 33 | 999 | 1 |

Hai điều thường bị bỏ qua:

- Giả định độc lập không phải lúc nào cũng đoán **thiếu**. Hai điều kiện loại trừ nhau thì nó đoán **thừa**.
- `dependencies` giả định người dùng luôn hỏi tổ hợp hợp lệ. Ở dòng thứ hai nó còn làm kết quả tệ hơn. `mcv` lưu tổ hợp thật nên đúng cả hai, đổi lại chỉ nhớ được một số tổ hợp nhất định.

```sql
CREATE STATISTICS dc (mcv, ndistinct) ON tinh, quan FROM dia_chi;
ALTER STATISTICS dc SET STATISTICS 1000;
ANALYZE dia_chi;
```

`ndistinct` giúp `GROUP BY tinh, quan`. Đừng tạo cho mọi cặp cột: mỗi cái làm `ANALYZE` và việc lập plan chậm hơn. Tạo khi `EXPLAIN` chỉ ra đúng cặp đó bị đoán sai. Extended statistics không giúp ước lượng qua join.

Biểu thức cũng cần thống kê riêng. `WHERE lower(email) = ?` không dùng được thống kê của `email`; tạo index trên biểu thức, hoặc `CREATE STATISTICS ... ON (lower(email))`.

## 4. Thống kê cũ

Autovacuum chạy `ANALYZE` khi số dòng thay đổi vượt `50 + 10% × số dòng`. Bảng 500 triệu dòng phải đổi 50 triệu dòng mới tới lượt. Ba tình huống hay dính:

- **Dữ liệu mới nằm ngoài histogram.** `WHERE created_at >= hôm nay` trong khi thống kê dừng ở tuần trước: planner đoán gần như không có dòng nào.
- **Vừa nạp lô lớn** rồi truy vấn ngay. Tự chạy `ANALYZE` ở cuối job.
- **Vừa nâng cấp phiên bản lớn.** Trước PG18, `pg_upgrade` không mang thống kê theo. Từ PG18 có mang, nhưng extended statistics vẫn nên phân tích lại.

```sql
ALTER TABLE su_kien SET (autovacuum_analyze_scale_factor = 0.01);
```

Bảng cha của partition không được autovacuum phân tích; phải tự chạy `ANALYZE` trên bảng cha.

## 5. Quy trình tìm chỗ đoán sai

1. `EXPLAIN (ANALYZE, BUFFERS)` với đúng tham số gây chậm.
2. Ở mỗi node, so `rows` ước lượng với `rows` thật. Cả hai đều là số **mỗi vòng lặp**; nhân với `loops` để biết tổng.
3. Tìm node **sâu nhất** lệch quá khoảng 10 lần. Các node phía trên chỉ là hậu quả.
4. Phân loại: thống kê cũ, `n_distinct`, cột phụ thuộc, biểu thức, tham số bị ẩn trong generic plan.
5. Sửa đúng loại đó. Thêm index để chữa một ước lượng sai thì chỉ dời vấn đề sang truy vấn khác.

Sai số nhân lên: mỗi bước join sai 2 lần cùng chiều, sau 5 join là 32 lần.

---

## 6. Case production

### GoCardless: đoán 25.650 thay vì 3,5 triệu

**Bối cảnh.** Database khoảng 2 TB. Bảng `payment_transitions` lưu mỗi lần đổi trạng thái của một khoản thanh toán. Bài gốc dùng số xấp xỉ 350 triệu dòng, khoảng 20% có `payout_id`, mỗi đợt chi trả chừng 20 dòng. Có index trên `payout_id`.

**Triệu chứng.** Nhiều truy vấn từ API và worker chậm bất thường. Câu điển hình:

```sql
SELECT * FROM payment_transitions JOIN payments ON payments.id = payment_transitions.payment_id
WHERE  payment_transitions.payout_id = '...' ORDER BY payment_transitions.id LIMIT 1;
```

Plan không dùng index `payout_id`. Nó đi dọc khóa chính từ đầu bảng, lọc từng dòng cho tới khi gặp dòng khớp.

**Cơ chế.** Hai lỗi chồng nhau:

1. `n_distinct` của `payout_id` là 25.650, trong khi thật khoảng 3,5 triệu. Planner vì thế đoán mỗi đợt có hơn 2.600 dòng thay vì 20. Nguyên nhân là kiểu lấy mẫu ở §2: các dòng cùng đợt được chèn một lượt nên nằm cạnh nhau. Họ kiểm chứng bằng `TABLESAMPLE`: cùng cỡ mẫu, lấy theo page thấy 11.029 giá trị, lấy theo dòng thấy 25.351.
2. Đoán nhiều dòng khớp cộng với `LIMIT 1` khiến planner tin rằng đi dọc khóa chính sẽ sớm gặp. Thực tế các đợt được hỏi đều mới, nằm ở **cuối** bảng. Đây là bẫy `LIMIT`, xem [03-02](03-02-chi-phi-limit-join.md).

**Cách xử lý.** `ANALYZE` lại nhiều lần cho tới khi trúng một mẫu đỡ tệ. Sau đó tăng statistics target của cột; 500 hầu như không cải thiện, tới 5000 con số mới ổn định. Họ cũng rút ra rằng nên đơn giản hóa cách truy cập dữ liệu, thay vì chỉ chỉnh thống kê.

**Áp vào hệ thống của bạn.** Tìm cột bị đoán thấp nghiêm trọng, bắt đầu từ các khóa ngoại của bảng lớn:

```sql
SELECT s.tablename, s.attname, s.n_distinct AS doan, c.reltuples::bigint AS tong_dong
FROM   pg_stats s JOIN pg_class c ON c.relname = s.tablename AND c.relnamespace = s.schemaname::regnamespace
WHERE  c.reltuples > 1e7 AND s.n_distinct BETWEEN 1000 AND 1e6
ORDER  BY c.reltuples DESC;
```

Với mỗi cột đáng ngờ, so với số thật. `SELECT count(DISTINCT cot)` đọc cả bảng, nên chạy trên replica hoặc bản restore.

**Giới hạn.** Lab ở §2 tái hiện được phần đoán thấp, nhưng ở 10 triệu dòng plan **chưa lật**: 70 dòng so với 20 vẫn quá ít để planner đổi ý. Sai số như nhau có thể vô hại ở bảng này và gây sự cố ở bảng khác, tùy khoảng cách chi phí giữa hai plan. Bài gốc không ghi phiên bản PostgreSQL.

---

## 7. Câu hỏi tự kiểm

1. Vì sao bảng 1 tỷ dòng và bảng 1 triệu dòng dùng cùng cỡ mẫu mà `null_frac` vẫn chính xác, còn `n_distinct` thì không?
2. `EXPLAIN` ghi `rows=1`, thật là 40.000, điều kiện là `created_at >= now() - interval '1 hour'`. Nghi gì đầu tiên?
3. Khi nào `dependencies` làm ước lượng tệ hơn?
4. Vì sao không đặt `default_statistics_target = 10000` cho xong?

??? note "Gợi ý"
    1. Độ chính xác của một tỷ lệ phụ thuộc cỡ mẫu, không phụ thuộc cỡ bảng. Số giá trị khác nhau thì phụ thuộc cả những giá trị chưa từng xuất hiện trong mẫu.
    2. Thống kê cũ: khoảng thời gian này nằm ngoài histogram.
    3. Khi người dùng hỏi tổ hợp không tồn tại, như quận không thuộc tỉnh.
    4. `ANALYZE` lâu hơn, lập plan chậm hơn cho mọi truy vấn. Chỉ tăng ở cột cần.

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- GoCardless, Lawrence Jones, [Debugging the Postgres query planner](https://gocardless.com/blog/debugging-the-postgres-query-planner/)
- PostgreSQL 19, [Statistics Used by the Planner](https://www.postgresql.org/docs/19/planner-stats.html), [Row Estimation Examples](https://www.postgresql.org/docs/19/row-estimation-examples.html)
- PostgreSQL 19, [ALTER TABLE: n_distinct](https://www.postgresql.org/docs/19/sql-altertable.html), [ANALYZE](https://www.postgresql.org/docs/19/sql-analyze.html)
- PostgreSQL 18, [Release Notes](https://www.postgresql.org/docs/18/release-18.html) (`pg_upgrade` giữ thống kê)
