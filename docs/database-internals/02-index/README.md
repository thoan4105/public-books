# Tầng 2: Index internals

> Tiên quyết: [01-03](../01-truc-kien-truc/01-03-page-tuple-layout.md) (page layout) và [01-04](../01-truc-kien-truc/01-04-mvcc.md) (MVCC).

Cả ba engine đều dùng B+Tree. Khác biệt nằm ở chỗ **index entry trỏ tới cái gì** và **biết gì về version của dòng**:

| | Index phụ trỏ tới | Kiểm tra dòng có nhìn thấy được không |
|---|---|---|
| PostgreSQL | `ctid`, vị trí vật lý | Phải xem heap, trừ khi visibility map báo cả page đều nhìn thấy được |
| InnoDB | Giá trị khóa chính | Nếu entry bị đánh dấu xóa hoặc page index vừa bị transaction mới hơn sửa thì phải tra clustered index |
| Oracle | `ROWID` | Block index có ITL và undo riêng, đọc nhất quán ngay trên block index |

Từ bảng này suy ra được phần lớn hành vi: vì sao Index Only Scan của PostgreSQL phụ thuộc VACUUM, vì sao đổi khóa chính của InnoDB kéo theo mọi index phụ, vì sao một `UPDATE` không HOT ở PostgreSQL phải ghi vào tất cả index.

| Bài | Nội dung | Case production |
|---|---|---|
| [02-01 B-tree bên trong](02-01-btree-ben-trong.md) | Chiều cao cây, page split, page rỗng, dedup, index bloat | Không có case công khai đủ tốt; dùng số đo từ lab |
| [02-02 Chọn index](02-02-chon-index.md) | Thứ tự cột, skip scan, covering, partial, BRIN, chi phí của index thừa | GitLab 04/2023: nghẽn `lock_manager` |

Hàng InnoDB dựa trên tài liệu MySQL 8.4, [InnoDB Multi-Versioning](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/innodb-multi-versioning.html) (truy cập 2026-12-28).
