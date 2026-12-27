# Consistency Report — 2026-10-09

## Automated
`check_consistency.py docs/event-driven-ddd` → **exit 0**, 0 error, 1 warning.

- Lần chạy đầu (trước phase 5): 85 error anchor (phụ lục A chưa sinh) + 31 warning glossary. Xử lý: sinh `appendix-a-glossary.md` từ `glossary.md` (65 mục); gỡ các biến thể cấm trùng với tên file/URL (`bounded-context`, `event-sourcing`, `event storming`).
- Warning còn lại: `03-eventstorming-discovery.md:157` khớp "event-storming" trong URL nguồn ThreeDots (`process-level-event-storming`). Đây là URL thật của nguồn, không phải drift thuật ngữ — giữ nguyên có chủ đích.

## Contradictions
| Chapter A | Chapter B | Contradiction | Resolution |
|---|---|---|---|
| 13 (trước sửa: BACKWARD_TRANSITIVE) | 15 (khung quyết định) | Mode mặc định cho integration event | Cả hai đổi thành FULL_TRANSITIVE cho consumer ngoài tầm kiểm soát; BACKWARD_TRANSITIVE khi mọi consumer cùng tổ chức |
| 5 (dispatch sau commit) | 6 (lớp dịch chạy trong transaction) | Thời điểm chạy listener | Luận điểm ch 5 viết lại: thời điểm chọn theo quan hệ với commit; ch 6 nói rõ ghi outbox trong transaction, phát sau commit |
| 7 (Modulith "polling") | 15 (registry "không mất event") | Guarantee của Event Publication Registry | Cả hai viết lại: dispatch sau commit, cần cấu hình resubmission |
| 2 (Payment là generic) | 10 (ES cho ví trong Payment) | Mức đầu tư cho Payment | Ch 10 nói rõ ví là phần tự xây, khác tích hợp cổng thanh toán |
| 2, 3, 6 | — | Tên event/command nội bộ của Kitchen (`TicketReceived`, `OpenTicket`/`KitchenTicketOpened`, `TicketRequested`) | Thống nhất: command `OpenTicket`, event `KitchenTicketOpened` |
| 1 (consumer từ chối event là sai) | 2 (ACL ném lỗi ở `default`) | Ném lỗi khi gặp dữ liệu lạ | Không sửa một bên; ch 2 giải thích ngữ cảnh khác (webhook HTTP có retry phía nguồn) |

## Duplication
| Content | Appears in | Owner | Resolution |
|---|---|---|---|
| Sequence vs commit order trên PostgreSQL | 7, 10 | 7 | Ch 10 chỉ nêu high water mark + chi tiết checkpoint, link về ch 7 |
| Anti-pattern xuyên chương | 15.2.2, 15.6 | 15.2.2 | 15.6 rút gọn còn triệu chứng + phát hiện, trỏ về 15.2.2 |
| CRUD events | 5, 15 | 5 | Ch 15 chỉ liệt kê trong bảng 15.2.3 |
| Kafka EOS phạm vi | 7, 12 | 7 | Ch 12 một đoạn ngắn + link |

## Unkept forward promises
Không có. Đã kiểm: ch 1 → 5/6/7/9/10/11/13/14/15; ch 4 → 10 (DCB, 10.2.5); ch 7 → 10 (10.2.3–10.2.4); ch 6 → 10 (10.2.6); ch 11 → 12 (12.2.5, bổ sung trong phase 5); ch 9 → phụ lục C.

## Terminology drift (glossary updated?)
- "model đọc/model ghi" ở ch 11 → thống nhất "read model/write model" (glossary cấm "mô hình đọc").
- "lệnh huỷ" cho một event ở ch 6 → "event huỷ".
- Glossary cập nhật: bỏ 3 biến thể cấm gây dương tính giả.

## Reading path assessment
Đi tuần tự 1 → 15: các thuật ngữ trước đây dùng trước khi giới thiệu (read model ở ch 3–4, compensating action ở ch 4, CDC ở ch 5, process manager ở ch 5) nay có giải thích ngắn tại chỗ kèm chỉ dẫn chương. Đường "đang có sự cố production" (7 → 8 → 9 → 14) đọc được độc lập nhờ mỗi chương có tiền đề và link ngược.
