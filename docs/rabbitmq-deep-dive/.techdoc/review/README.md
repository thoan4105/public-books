# Phase 5 — Review log (2026-10-08 → 2026-10-09)

15 reviewer độc lập (context sạch), mỗi người một chương. Báo cáo gốc nằm trong transcript phiên; file này tóm tắt kết quả và cách xử lý.

## Tổng hợp

| Chương | Luận điểm được bảo vệ | Blocker | Xử lý chính |
|---|---|---|---|
| 1 | một phần | 0 | Tách giới hạn "một queue = một process" (cài đặt) khỏi mô hình queue; sửa khuyến nghị "ít binding" sai cơ chế; thêm loại trừ consumer chậm; sửa mốc share group/Khepri |
| 2 | có | 1 | Bỏ tên metric chưa xác minh; sửa luật `*` (mọi binding không kết thúc bằng `#`); AE + routing key lạ; ngoại lệ direct reply-to |
| 3 | một phần | 1 | Sửa thứ tự argument/policy (argument thắng; operator policy đặt trần); hệ quả 4.3 nack/reject với delivery limit; stream không chia việc |
| 4 | một phần | 1 | Dedup bằng ON CONFLICT (không dựa exception); relay có trạng thái IN_FLIGHT; cảnh báo charge gọi API ngoài; x-delivery-count 4.3 |
| 5 | một phần | 1 | Công thức prefetch nhất quán; bảng sửa; capacity check; DLX trong ví dụ; claim Raft log (đã lỗi thời ở 4.3) |
| 6 | phần lớn | 5 | Delayed retry (giá trị, tuyến tính); retry queue at-least-once; chờ confirm trước khi ack; DLX cho queue chính; operator policy không đặt được DLX |
| 7 | một phần | 4 | Bỏ số credit chưa xác minh; sửa cơ chế message lớn; reject-publish-dlx; ví dụ publisher có Semaphore + Spring events; alarm không tránh được bằng tách connection |
| 8 | một phần | 8 | Đa số quorum queue theo replica của từng queue; định nghĩa RPO/RTO, LAN/WAN; các claim upgrade/CMR/federation xác minh lại |
| 9 | một phần | 8 | Xác minh lại toàn bộ metric/CRD/OAuth; bộ rule đầy đủ hơn; `rabbitmq-diagnostics check_if_node_is_quorum_critical`; Topology Operator ≥ 1.7.0 |
| 10 | một phần | 2 | Thêm 10.2.6 cơ chế share group; capacity; DLX + DLQ; điểm thua của RabbitMQ (delayed job, retry ở thư viện) |
| 11 | một phần | 1 | Bỏ claim trie; binding kết thúc `#`; khai báo AE; tách core NATS/JetStream; tiêu chí multi-tenancy; phép NOT |
| 12 | một phần | 2 | Bean AsyncRabbitTemplate + JacksonJsonMessageConverter; query vs command nhất quán; capacity; TTL vs prefetch; 12.2.5 kiến trúc lai |
| 13 | một phần | 8 | Xác minh MQTT (process, QoS2, qos0 queue, DETS); ngưỡng thống nhất ~1 triệu kết nối; cơ chế cầu nối mất/trùng |
| 14 | một phần | 3 | Dedup cần publishingId tường minh; idempotent sau SAC failover; định lượng "quy mô vừa"; vế 3 hạ thành opinion có lập luận |
| 15 | một phần | 2 | Sửa lịch sử quorum queue; trích dẫn nguyên văn; Amazon MQ stream = mâu thuẫn nguồn (nêu cả hai); kịch bản đảo chiều kết luận |

## Claim mới / xác minh lại

Claim #156–#205 trong `claims.md`, nguồn ở `research/verify-*.md`.

## Mâu thuẫn nguồn còn để ngỏ (đã trình bày trong tài liệu)

- Hành vi consumer timeout trên AMQP 0-9-1 ở 4.3 (đóng channel vs basic.cancel) — chương 5.
- Amazon MQ có hỗ trợ stream hay không — chương 15.
- Chu kỳ scrape Prometheus khuyến nghị (30 s vs tối thiểu 15 s) — chương 9.

## Không còn blocker

Mọi blocker đã được sửa bằng cách xác minh lại nguồn (không làm mềm câu chữ) hoặc bỏ claim chưa xác minh được.
