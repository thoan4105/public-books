# Trạng thái công việc

Cập nhật: 2026-12-28

## Đã xong

- Tổ chức lại 9 bộ vào `docs/`, dựng MkDocs, push lên `thoan4105/public-books`.
- Rà soát 9 bộ, khảo sát nguồn, viết [kế hoạch nâng cấp](../plans/ke-hoach-nang-cap.md).

## Yêu cầu gốc của người dùng

Tài liệu phải vừa cung cấp kiến thức, vừa có ví dụ và đối chiếu với hệ thống production thật. Làm lần lượt từng chủ đề.

## Quyết định

| Quyết định | Trạng thái |
|---|---|
| Giữ cấu trúc bài hiện có, thêm "Case production" và "Nguồn tham khảo" | Đã duyệt qua bài làm thử |
| Thứ tự: Kafka → Database → Distributed → Redis → Base OS → bốn bộ còn lại | Đề xuất, chờ duyệt |
| Làm thử `kafka/04-consumer-side` và `kafka/10-observability-va-runbook` trước | Đã duyệt, đã xong |

## Còn treo

- GitHub Pages: đã bật, site chạy tại https://thoan4105.github.io/public-books/ (kiểm tra 2026-12-28).

- Bộ Kafka: chờ người dùng xem, chưa commit. Link tới `labs/kafka` trên GitHub trả 404 cho tới khi push.
- Loại C (skipped) và share group: chưa tìm được postmortem công khai, đã ghi rõ trong bài.
- Tiered storage (KIP-405) mới nhắc ở `13`, chưa có bài. Nguồn đã đọc: bài Honeycomb về metadata của Confluent Tiered Storage (bản thương mại).
- Ngoài Kafka, chưa sửa: mô tả SYN queue ở `base-os/01` và `base-os/05` cần đối chiếu lại.

## Tiến độ theo đợt

| Đợt | Nội dung | Trạng thái |
|---|---|---|
| 0 | Hai bài Kafka làm thử | Khuôn mẫu đã được duyệt 2026-12-28 |
| 1 | Toàn bộ Kafka: sửa lỗi, cập nhật 4.4, case, bài 14 (share group), bài 15 và `labs/kafka` | Đã viết và kiểm tra ở máy 2026-12-28, chưa commit |
| 2–6 | Xem mục 4 của kế hoạch | Chưa bắt đầu; tiếp theo là Database |
