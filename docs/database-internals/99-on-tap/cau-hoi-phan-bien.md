# Câu hỏi phản biện (dành cho seminar / phỏng vấn)

Tập hợp những câu hỏi khó nhất, gom từ mục 7 của các file. Dùng khi chuẩn bị trình bày và cần chịu được chất vấn.

---

## Loại 1 — "Vì sao thiết kế như vậy"

Đây là loại câu hỏi phân biệt người hiểu và người thuộc.

1. Vì sao XID của PostgreSQL là 32-bit? Chuyển sang 64-bit phải trả giá ở đâu?
2. Vì sao PostgreSQL cố ý dựa vào OS page cache trong khi InnoDB cố ý bypass?
3. Vì sao clock sweep thay vì LRU thật?
4. Vì sao Oracle cho tune checkpoint bằng RTO còn PostgreSQL bằng tham số IO? Cách nào đúng tầng trừu tượng hơn?
5. Vì sao PostgreSQL không có UNDO phase trong recovery?
6. Vì sao latch không có deadlock detection còn transactional lock thì có?
7. Vì sao một backend PostgreSQL crash lại khiến cả cluster restart? Đây là bug hay thiết kế?

## Loại 2 — "Truy nguyên nhân qua nhiều tầng"

8. Từ "checkpoint storm" truy ngược về sự thật vật lý nào ở Tầng 0.
9. Từ "Index-Only Scan không còn nhanh" truy về VACUUM và Visibility Map.
10. Từ "replication lag tăng" truy về lựa chọn kiểu dữ liệu của PK.
11. Từ "query đơn giản mất 30 giây" trên InnoDB truy về một report đang chạy ở session khác.
12. Từ "database treo hoàn toàn" trên Oracle truy về archiver và FRA.

## Loại 3 — "So sánh có điều kiện"

13. Transaction dài gây bloat trên PostgreSQL và ORA-01555 trên Oracle. Kiểu thất bại nào dễ vận hành hơn, và câu trả lời phụ thuộc yếu tố nào?
14. Full page write vs doublewrite buffer: cái nào tệ hơn, ở chiều nào?
15. Shared plan cache vs per-session: throughput hay predictability quan trọng hơn, tuỳ bối cảnh nào?
16. Deadlock detection liên tục (InnoDB) vs sau timeout (PostgreSQL): workload nào hợp với cách nào?
17. PK tuần tự tránh page split nhưng tạo hot page. Ở quy mô nào thì đánh đổi đảo chiều?

## Loại 4 — "Bẫy" (câu hỏi có tiền đề sai)

18. *"Tăng `max_connections` để chịu tải tốt hơn"* — sai ở đâu?
19. *"`shared_buffers` nên là 75% RAM"* — vì sao đúng với MySQL và sai với PostgreSQL?
20. *"Oracle `SERIALIZABLE` là serializable"* — sai ở đâu và hậu quả gì?
21. *"Commit thường xuyên hơn để giảm undo"* — vì sao có thể làm ORA-01555 tệ hơn?
22. *"Thêm index để sửa plan tệ"* — khi nào đúng, khi nào chỉ che giấu vấn đề?
23. *"Tắt autovacuum cho nhanh"* — chuyện gì thực sự xảy ra?
24. *"Buffer hit ratio 99.9% nên cache tốt"* — vì sao có thể ngược lại?

## Loại 5 — "Thiết kế mở"

25. Thiết kế cấu hình durability cho: sổ cái ngân hàng / clickstream 200k rows/s / session store. Biện luận từng cái.
26. Thiết kế quy trình migration an toàn cho bảng 500 triệu row đang có traffic trên PostgreSQL.
27. Thiết kế chiến lược giám sát MVCC health cho cả ba engine, phát hiện được vấn đề *trước* khi người dùng bị ảnh hưởng.
28. Đội chuyển từ Oracle sang PostgreSQL: liệt kê những giả định sẽ mang theo và bị sai.
29. RPO = 0, RTO = 30s, hai DC cách 800km. Khả thi không? Nhượng bộ ở đâu?
30. Cho một hệ thống booking không được trùng giờ: so sánh 4 giải pháp về đúng/sai, throughput, độ phức tạp vận hành, và hành vi khi có nhiều instance app.

---

## Cách luyện

Với mỗi câu: nói ra thành tiếng trong 3–5 phút, không nhìn tài liệu. Ghi âm lại và nghe. Chỗ nào ấp úng hoặc phải nói "kiểu như là" — chỗ đó chưa hiểu.

Tiêu chuẩn cho seminar: trình bày được **không cần slide**, và trả lời được câu hỏi chệch hướng mà không mất mạch.
