---
title: Ghi chú bảo trì
chapter: D
status: final
updated: 2026-12-29
---

# Phụ lục D. Ghi chú bảo trì

Phụ lục này trả lời câu hỏi mà mọi người bảo trì sẽ hỏi: "phần nào của bộ tài liệu có lẽ đã sai rồi?". Trạng thái làm việc của pipeline nằm trong `.techdoc/`: `plan.md` (ranh giới và non-goals từng chương), `glossary.md` (thuật ngữ chuẩn), `claims.md` (claim → nguồn → trạng thái), `research/` (ghi chú tra cứu). Khi cập nhật, đọc `plan.md` và `glossary.md` trước, rồi chạy `.claude/scripts/check_consistency.py docs/event-driven-ddd`.

## D.1 Nội dung dễ lỗi thời nhất

| Nội dung | Ở đâu | Vì sao lỗi thời | Kiểm tra lại khi |
|---|---|---|---|
| Version, license, trạng thái công cụ | Phụ lục C (toàn bộ) | Release vài lần mỗi năm; license đã đổi nhiều lần 2024–2026 | Mỗi 6 tháng, hoặc trước khi chọn công cụ |
| License KurrentDB 26.2, Axon Server 2026.0, Camunda 8.6+ | C.2, C.4, 9.2.6 | Thông báo license còn được điều chỉnh | Trước khi dựa vào để quyết định |
| Trạng thái KIP: KIP-848 (opt-in), KIP-932 (share groups), KIP-939 (2PC) | 7.2.5, 8.2.6 | Mặc định và mức độ hỗ trợ framework thay đổi theo release Kafka | Mỗi minor release của Kafka |
| Mặc định Spring: `@TransactionalEventListener`, `DefaultErrorHandler`, `@RetryableTopic`, Modulith registry, observation | 5.2.5, 7.2.4, 8.2.5, 8.3, 14.2.5 | Đổi giữa các minor version của Spring | Mỗi lần nâng Spring Boot |
| Config Debezium EventRouter | 7.2.3, 7.3 | Đổi giữa các bản Debezium | Mỗi lần nâng Debezium |
| OpenTelemetry messaging semantic conventions | 14.2.5 | Vẫn ở trạng thái Development, tên attribute có thể đổi | Khi semconv lên stable |
| DCB: spec và danh sách store hỗ trợ | 10.2.5, C.2 | Spec cộng đồng, chưa có version | Mỗi 6 tháng |
| Hướng dẫn pháp lý về xoá dữ liệu (EDPB) | 10.2.6 | Bản cuối v2 (07/07/2026) nói về blockchain, chưa có hướng dẫn riêng cho event store | Khi EDPB hoặc cơ quan quốc gia ra hướng dẫn mới |
| Mặc định của Modulith registry (`staleness.*`, `abandon-after-attempts`, gửi lại khi khởi động) | 7.2.4, Lab 7 | Đổi gần như mỗi minor: 2.0, 2.1 và 2.2 đều đổi | Mỗi lần nâng Spring Modulith; chạy lại Lab 7 |
| Testcontainers 2.x package/artifact | 14.3 | Đổi tên giữa 1.x và 2.x | Khi nâng Testcontainers |

## D.2 Claim chưa xác minh

Các claim dưới đây được viết có hedge trong chương; nếu xác minh được, bỏ hedge và cập nhật `claims.md`.

| Claim | Chương | Lý do chưa xác minh |
|---|---|---|
| Tác giả đầu tiên của "closing the books" trong event sourcing | 10.2.2 | Không tìm được nguồn gốc (claim #61) |
| Nguồn gốc thuật ngữ "event soup" | 15.2.2 | Chỉ thấy blog dùng lỏng (claim #77) |
| Quyết định của SEC về Knight Capital (Release 34-70694) | 13.6 | Trang sec.gov từ chối truy cập; đang dựa vào hai nguồn thứ cấp |
| Version EventSourcingDB | C.2 | Không tìm được trang release / repo |
| Version hiện hành của Confluent Schema Registry | C.5 | Không có GitHub release |
| Thứ tự interceptor publish/transaction của Spring Data | 5.2.5 | Suy từ mã nguồn, không có câu tường minh trong docs (claim #85) |

**Đã sửa ở đợt 12/2026**, ghi lại để người từng đọc bản cũ biết:

| Bản cũ nói | Nay sửa thành | Bằng chứng |
|---|---|---|
| Lấy advisory lock theo aggregate sau khi `SKIP LOCKED` là đủ giữ thứ tự (7.2.2) | Vẫn đảo; phải chọn dòng cũ nhất chưa gửi của mỗi aggregate | [Lab 2](./16-lab.md#lab-2) |
| Transaction dài bất kỳ, kể cả báo cáo, làm outbox `xid8` đứng (7.2.2, 7.4) | Chỉ transaction **đã ghi** | [Lab 1](./16-lab.md#lab-1) |
| Xoá cả batch deadline rồi xử lý từng cái (9.3) | Xoá và xử lý trong cùng transaction | [Lab 3](./16-lab.md#lab-3) |
| `MonthClosed` không làm gì khi `apply` (10.3) | Đánh dấu đã đóng và từ chối ghi tiếp | [Lab 4](./16-lab.md#lab-4) |

## D.3 Chủ đề loại trừ có chủ đích

| Chủ đề | Lý do loại | Nếu mở rộng thì đặt ở đâu |
|---|---|---|
| Vận hành và tuning broker | Người dùng loại ở phase 1; có bộ `rabbitmq-deep-dive` | Bộ tài liệu riêng về Kafka |
| Security / authorization của consumer (ai được nghe topic nào, ACL Kafka, mã hoá payload) | Không có trong outline đã duyệt | Chương mới `14a-` hoặc mở rộng chương 6 |
| Listen-to-yourself | Không đổi quyết định outbox/CDC | Một mục ngắn trong chương 7 |
| Multi-tenancy với event | Ngoài phạm vi | Chương mới sau chương 6 |
| Hạ tầng microservices chung | Chỉ giữ điểm giao (scale theo lag, trace context) | — |
| Vận hành Flink / Kafka Streams / workflow engine | Ngoài trọng tâm thiết kế | Tài liệu chính thức |

## D.4 Quy tắc khi cập nhật

- Không đánh số lại chương; chèn chương mới bằng hậu tố `a` (ví dụ `10a-`).
- Thêm thuật ngữ vào `.techdoc/glossary.md` trước, rồi sinh lại Phụ lục A.
- Mỗi version, config key, mặc định hay số liệu mới phải có dòng trong `.techdoc/claims.md`, rồi mới viết vào chương.
- Sinh lại Phụ lục B từ mục "Nguồn tham khảo" của các chương sau mỗi đợt sửa.
