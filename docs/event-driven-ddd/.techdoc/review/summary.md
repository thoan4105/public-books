# Review phase 5 — tổng hợp (2026-10-09)

8 reviewer độc lập (techdoc-reviewer), mỗi người 2 file. Báo cáo gốc nằm trong transcript phiên; file này ghi lại kết quả xử lý.

## Blocker (9) — đã xử lý hết

| Chương | Blocker | Xử lý |
|---|---|---|
| 3 | "nửa ngày tới một ngày" không nguồn | Đổi thành ước lượng, gắn nhãn opinion (claim #84) |
| 5 | "Quên @Transactional sẽ mất event" chưa xác minh | Tra lại mã nguồn Spring Data (research/review-verifications.md #4): publish nằm trong transaction của repository; viết lại 5.2.5, 5.5, 5.6 (claim #85) |
| 7 | Mô tả sai Spring Modulith registry ("polling") | Viết lại 7.2.4: dispatch sau commit, republish mặc định tắt (claim #91) |
| 8 | Tên DLT | Tra lại: mặc định `<topic>-dlt` (reviewer nhầm `.DLT`); bổ sung "cùng partition" (claim #86) |
| 8 | Backoff vs `max.poll.interval.ms` | Tra lại: backoff dừng thread; viết thành suy luận + ContainerPausingBackOffHandler (claim #88) |
| 10 | EDPB viết như chắc chắn | Hedge, ghi rõ chưa đọc văn bản gốc (claim #92 unverified) |
| 12 | Code Kafka Streams thiếu serde | Thêm Consumed/Produced/Materialized, @EnableKafkaStreams |
| C | Temporal Java SDK version không nguồn | Nguồn có trong research/aggregates-sagas.md; thêm claim #98 |
| C | "có Kurrent Cloud" chưa xác minh | Hedge |

## Major — đã sửa phần lớn

Đã sửa theo đề xuất cụ thể của reviewer ở tất cả chương. Đáng chú ý:
- Ch1: thêm phiên bản "event CRUD qua broker" để bảo vệ vế hai luận điểm; query/document message.
- Ch2: chứng minh "ranh giới quyết định hình dạng" bằng ba hình dạng của một sự việc; giải thích từng cạnh context map.
- Ch3: sửa sơ đồ (actor, read model, policy đúng ngữ pháp); trình tự chạy phiên; Given–When–Then đúng aggregate.
- Ch4: sửa code (DRAFT guard, applyDiscount, redeem idempotent); ví dụ phối hợp trong cùng context.
- Ch9: pivot là transaction chấp nhận xác nhận; xử lý xác nhận đến muộn trong code; cơ chế "bù trừ bình phương".
- Ch10: chi phí ES nêu rõ; cơ chế closing the books; DCB không giảm contention.
- Ch11: rebuild blue-green đổi cả groupId và bảng; `occurredAt` thay `now()`; điều kiện cho từng chiến lược read-your-own-writes.
- Ch12: grace period Kafka Streams; versioned store; mục mới 12.2.5 stream processor làm read model; quy tắc dwell 30 s.
- Ch13: khuyến nghị đổi sang FULL_TRANSITIVE cho integration event có consumer ngoài tầm kiểm soát; default mang nghĩa "không biết".
- Ch14: thêm ví dụ Pact consumer/provider và test projection; Micrometer Tracing bridge.
- Ch15: shadow mode khi strangler; lý do tách Dispatch đo được.
- Phụ lục C: thêm cột trạng thái/lock-in; hedge license.

## Major bỏ qua có lý do
- Ch7: "listen-to-yourself" không được bổ sung — chuyển thành non-goal (ghi trong plan.md), vì chương đã dài và pattern này không thay đổi quyết định outbox/CDC.
- Một số minor về nhịp văn (ch12 #12 dùng "luồng dữ liệu" thay "stream") chỉ áp dụng một phần.

## Exit
Không còn blocker. Mọi chương → `reviewed`.
