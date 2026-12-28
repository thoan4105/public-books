# Tiêu chí tự kiểm

Không đo bằng số file đã đọc. Đo bằng khả năng trả lời các câu dưới đây **không tra cứu**, và giải thích được *chuỗi suy luận* chứ không chỉ kết luận.

---

## Bốn câu chốt (đạt cả bốn = đạt mục tiêu Expert)

**1. Cùng một `UPDATE` trên 1 triệu row**
Mô tả chính xác cái gì xảy ra trong PostgreSQL, InnoDB, Oracle. Chi phí *sau đó* khác nhau thế nào: dọn rác, replication lag, undo/redo volume, hành vi khi rollback giữa chừng.

**2. Plan regression**
Cho một `EXPLAIN ANALYZE` có 6 node. Chỉ ra node hỏng đầu tiên, giả thuyết nguyên nhân từ statistics, và cách xác minh bằng observable cụ thể.

**3. Connection scaling**
Giải thích vì sao PostgreSQL cần connection pool còn Oracle dedicated server chịu được nhiều connection hơn. Dẫn từ process model và nơi lưu session state, không dẫn từ kinh nghiệm.

**4. Schema design**
Thiết kế schema cho bảng ghi 10k rows/s. Biện luận lựa chọn PK khác nhau giữa PostgreSQL và InnoDB, và giải thích vì sao lựa chọn tối ưu không giống nhau.

---

## Kiểm tra theo tầng

### Tầng 0
- [ ] Vì sao WAL phải `fsync` khi commit còn data page thì không?
- [ ] Vì sao Write-Ahead Rule theo chiều đó, không phải chiều ngược lại?
- [ ] Vì sao Snapshot Isolation không chặn được write skew? (bằng cơ chế, không bằng ví dụ)
- [ ] Vì sao under-estimate cardinality nguy hiểm hơn over-estimate?
- [ ] `random_page_cost = 4` khiến optimizer né index scan — viết công thức chứng minh.
- [ ] `REPEATABLE READ` của MySQL và PostgreSQL khác nhau thế nào khi hai bên cùng đọc rồi cùng ghi một dòng?

### Tầng 1
- [ ] Vì sao PostgreSQL không resize `shared_buffers` online mà InnoDB thì được?
- [ ] Truy chuỗi nhân quả đầy đủ: UUID v4 làm PK → replication lag tăng.
- [ ] Vì sao rollback của PostgreSQL là O(1) còn InnoDB là O(n)?
- [ ] Vì sao PostgreSQL không bao giờ lock escalation?
- [ ] Vì sao PostgreSQL không thể có shared plan cache như Oracle?
- [ ] HOT update cần hai điều kiện — đưa phản ví dụ cho từng điều kiện.

### Tầng 2–3
- [ ] Vì sao PostgreSQL không merge index page khi underflow?
- [ ] Giả định độc lập giữa hai cột cho ước lượng thiếu khi nào, và dư khi nào?
- [ ] Tính điểm hoà vốn Nested Loop vs Hash Join.

### Tầng 4–6
- [ ] Thiết kế bộ alert ≤10 chỉ số cho PostgreSQL production, biện luận từng cái.
- [ ] Vì sao Oracle có ASH mà PostgreSQL không? Rào cản kiến trúc nào?
- [ ] Vì sao `setFetchSize` không có tác dụng khi autocommit = true?

---

## Dấu hiệu chưa đạt

- Trả lời bằng cách liệt kê tính năng thay vì dẫn từ cơ chế
- Nói "engine X tốt hơn engine Y" mà không nêu điều kiện
- Biết *cái gì* xảy ra nhưng không biết *vì sao thiết kế như vậy*
- Nhớ được tham số nhưng không suy ra được giá trị hợp lý cho một hệ thống cụ thể
- Không nêu được cách kiểm chứng bằng observable
