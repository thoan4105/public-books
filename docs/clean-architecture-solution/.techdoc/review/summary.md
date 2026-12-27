# Review — tổng hợp phase 5 (2026-10-11)

15 reviewer (techdoc-reviewer, context sạch), mỗi chương một reviewer. Báo cáo gốc nằm trong transcript; bảng dưới ghi số vấn đề và cách xử lý.

| Chương | Blocker | Major | Minor | Xử lý |
|---|---|---|---|---|
| 1 | 2 | 5 | 5 | Sửa toàn bộ blocker/major; minor 8–12 đã sửa |
| 2 | 2 | 5 | 3 | Blocker #1 (ArchUnit có tính I/A/D) xác minh lại ở ArchUnit User Guide → sửa claim #33 và chương 2, 8; #2 rào đón C++ Report |
| 3 | 1 | 8 | 3 | Sửa; #11 (3.2.8 chồng 3.6) giữ nguyên — 3.2.8 là phần cơ chế hiểu sai, 3.6 là triệu chứng production |
| 4 | 3 | 5 | 5 | Sửa; thêm claim #92 |
| 5 | 0 | 6 | 6 | Sửa (luận điểm, commit vs save, version/FORCE_INCREMENT, exclusion constraint VIP) |
| 6 | 1 | 7 | 4 | Sửa; minor #11 (link thuật ngữ) sửa một phần |
| 7 | 1 | 4 | 5 | Sửa; minor #8 (tên metric HikariCP) bỏ qua — giữ mô tả chung, không nêu tên metric chưa xác minh |
| 8 | 2 | 6 | 4 | Sửa; failOnEmptyShould mặc định true (xác minh) |
| 9 | 2 | 6 | 4 | Sửa; port PaymentRequests trả sealed DepositResult có Unavailable |
| 10 | 2 | 4 | 4 | Sửa |
| 11 | 1 | 6 | 6 | Sửa; lý do chọn event thay async command ghi rõ, context map được cập nhật trong văn bản |
| 12 | 0 | 8 | 4 | Sửa |
| 13 | 2 | 5 | 4 | Sửa; claim #73, #74 cập nhật |
| 14 | 1 | 6 | 2 | Sửa; parallel run tính quyết định mới đồng bộ trước khi code cũ ghi |
| 15 | 0 | 7 | 3 | Sửa; anchor giữ theo slug của check_consistency.py (một gạch); catalog thống nhất vertical slice (ADR-010) |

Không còn blocker. Các claim mới được bổ sung vào claims.md (#81–#92) và các claim cũ mở rộng nội dung đã đối chiếu research note.
