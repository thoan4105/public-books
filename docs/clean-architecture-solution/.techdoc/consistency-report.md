# Consistency Report — 2026-10-11

## Automated
`check_consistency.py`: 0 lỗi về heading, section, code fence, trade-off table, glossary drift. Còn link tới `appendix-c-rules-enforcement.md` (tạo ở phase 7). Trước đó đã sửa: 4 anchor sai slug, 3 cảnh báo glossary ("kiến trúc sạch" ở tiêu đề chương 14, "quy tắc phụ thuộc" ở chương 3).

## Contradictions
| Chương A | Chương B | Mâu thuẫn | Xử lý |
|---|---|---|---|
| 10 (context map) | 11.2.3 | Ch.10 nói Scheduling không phụ thuộc Payment; ch.11 cho Scheduling nghe event của Payment | Ch.10 nói rõ luồng thanh toán đảo quan hệ (Payment upstream, Published Language), link về 11.2.3 |
| 2, 8 | ArchUnit guide | "ArchUnit không tính I/A/D" — sai | Sửa cả hai chương; claim #33 |
| 13 (catalog vertical slice) | 15 (catalog layered, ADR-004) | Kiểu kiến trúc của catalog lệch | Ch.15 thêm ADR-010 chuyển catalog sang vertical slice ở giai đoạn 3 |
| 4 (config cùng package) | 7 (config ngoài lõi) | Vị trí lớp @Configuration | Ch.4 sửa: config ở package `config`, gọi factory public |
| 5 (phát event sau lưu) | 7, 11 (sau commit) | Thời điểm phát event | Ch.5 thống nhất "sau commit" |

## Duplication
| Nội dung | Xuất hiện | Chủ | Xử lý |
|---|---|---|---|
| Outbox | 7, 11, 12, 15 | 11 | 7/12/15 chỉ nhắc + link |
| Partial boundary | 4, 13 | 13 | 4 chỉ định nghĩa một dòng + link |
| Component metrics | 2, 8, 14 | 2 | 8/14 dùng lại, link |
| Domain vs integration event | 5, 11 | 5 (domain), 11 (integration) | Đúng phán quyết 9.2 |

## Unkept forward promises
- Ch.6 "Chương 14 chỉ cách dịch chuyển sang (b)" — ch.14 không bàn riêng (a)→(b). Đã viết lại thành "kỹ thuật ở chương 14 áp dụng được".
- Các tham chiếu còn lại (ch.1→4/6, ch.4→5 optimistic locking, ch.7→11 outbox, ch.8→11 registry, ch.9→11 event) đã kiểm tra: nơi được hứa có nội dung tương ứng.

## Terminology drift (glossary updated?)
- "Billing" (ch.10) đổi thành "Payment" cho khớp module `payment` — không cần mục glossary.
- Glossary cập nhật: package-by-* (bốn cách của Brown), zone of pain (metric không thấy tần suất sửa), thêm aggregate, optimistic locking.

## Reading path assessment
Đọc tuần tự 1→15: thuật ngữ port/adapter/presenter/interactor xuất hiện trước chương định nghĩa chính đã được giải thích ngắn tại chỗ + link phụ lục A (ch.1, 2, 3, 4). Bước nhảy 8→9 (code → hệ thống) được nối bằng Boundary Anatomy ở 9.2.1. Độ sâu mục N.2 đồng đều giữa nửa đầu và nửa sau (chương 9–14 đều có cơ chế + nguồn).
