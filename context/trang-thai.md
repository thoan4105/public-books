# Trạng thái công việc

Cập nhật: 2026-12-27

## Đã xong

- Tổ chức lại 9 bộ vào `docs/`, dựng MkDocs, push lên `thoan4105/public-books`.
- Rà soát 9 bộ, khảo sát nguồn, viết [kế hoạch nâng cấp](../plans/ke-hoach-nang-cap.md).

## Yêu cầu gốc của người dùng

Tài liệu phải vừa cung cấp kiến thức, vừa có ví dụ và đối chiếu với hệ thống production thật. Làm lần lượt từng chủ đề.

## Quyết định

| Quyết định | Trạng thái |
|---|---|
| Giữ cấu trúc bài hiện có, thêm "Case production" và "Nguồn tham khảo" | Đề xuất, chờ duyệt qua bài làm thử |
| Thứ tự: Kafka → Database → Distributed → Redis → Base OS → bốn bộ còn lại | Đề xuất, chờ duyệt |
| Làm thử `kafka/04-consumer-side` và `kafka/10-observability-va-runbook` trước | Đã hỏi, chưa có câu trả lời |

## Còn treo

- GitHub Pages: lúc kiểm tra sau lần push đầu, bước deploy lỗi và site báo 404 vì repo chưa bật Pages. Người dùng cần chọn Settings → Pages → Source → GitHub Actions rồi chạy lại workflow. Kiểm tra lại trước khi báo site đã chạy.

## Tiến độ theo đợt

| Đợt | Nội dung | Trạng thái |
|---|---|---|
| 0 | Hai bài Kafka làm thử | Chưa bắt đầu |
| 1–6 | Xem mục 4 của kế hoạch | Chưa bắt đầu |
