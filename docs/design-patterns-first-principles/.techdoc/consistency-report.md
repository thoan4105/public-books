# Consistency Report — 2026-09-23

## Automated
`check_consistency.py` exit code: 0

```text
OK - no deterministic issues found.
```

## Contradictions
| Chapter A | Chapter B | Contradiction | Resolution |
|---|---|---|---|
| 2.5 ("không thêm `default` vào switch trên sealed type") | 8.3 (switch theo sự kiện có `default`) | Khuyến nghị trái nhau | Không sửa bên nào: 8.3 nói rõ `default` ở đó mang nghĩa nghiệp vụ "cấm trừ khi cho phép", và chỉ đặt ở switch theo *sự kiện*; switch theo *trạng thái* vẫn không `default`. Có tham chiếu chéo tới 2.5. |
| 3.3 (`PaymentGateway.charge(OrderId, Money)`) | 7.3 (`charge(PaymentAttemptId, OrderId, Money)`) | Signature khác nhau | Có chủ đích: 7.3 mở rộng để retry an toàn; comment trong code 7.3 ghi rõ nguồn gốc 3.3. |
| 1.3 (team tách Strategy ở nhánh thứ sáu) | 1.4, 12.3.2 (tách khi có hai implementation) | Ngưỡng khác nhau | 1.3 kể lịch sử thật và tự ghi "muộn hơn quy tắc ở 1.4"; 12.1 nói rõ case study áp quy trình sớm hơn 1.3. |
| 10.4 khuyến nghị (import ngược chiều chưa đủ lý do) | 12.3.6 (bản nháp: import ngược chiều là tín hiệu rõ nhất) | Mâu thuẫn trực tiếp | Đã sửa 12.3.6 theo 10.4. |
| 10.3 (bản nháp: cộng điểm là listener `BEFORE_COMMIT`) | Luận điểm chương 10 | Ví dụ trái luận điểm | Đã sửa trong phase 5: cộng điểm là lời gọi trực tiếp qua port; 12.3.6 đồng bộ theo. |
| 7.3 (bản nháp: Bridge với `Channel(subject, body)`) | 12.3.7–12.3.8 (interface đoán từ email sẽ sai) | 12 dùng đúng hình dạng mà nó cảnh báo | Đã sửa 12.3.8: `Channel` nhận `RenderedMessage`, và ghi rõ khác bản rút gọn ở 7.3. |

## Duplication
| Content | Appears in | Owner | Resolution |
|---|---|---|---|
| God object | 7.2.3, 10.2.3, 11.2.3, 11.6 | 11 (phán quyết phase 3) | 7 và 10 chỉ nêu rủi ro một câu + link; 7.2.3 giữ tiêu chí riêng cho Facade (điều phối vs quyết định), không trùng độ sâu. |
| Outbox | 5.3, 8.2.5, 10.2.4, 10.3, 12.3.6 | 5 (định nghĩa), 10 (lựa chọn theo yêu cầu lỗi) | 8 và 12 chỉ link. Chấp nhận. |
| Idempotency key | 4.3, 5.3, 7.3, 8.3 | 5 (Command id) | Mỗi chương dùng ở ngữ cảnh khác (ràng buộc Builder, retry lệnh, key theo lần thử, webhook trùng); không trùng cơ chế. |
| Self-invocation | 6.2.4, 6.3, 10.6 | 6 | 10.6 chỉ link. |
| Singleton vs scope | 3.2.4, 4.2.5 | scope → 3, pattern → 4 | Đúng phán quyết. |
| Double dispatch | 2.2.2, 9.2.3 | cơ chế → 2, Visitor → 9 | Đúng phán quyết. |

## Unkept forward promises
Tất cả forward ref trong `state.json` đã kiểm: 1→10, 1→11, 2→5, 2→6, 2→7, 2→9, 3→4, 3→6, 5→8, 7→11, 10→11 đều được giữ. 3→10 ("phát event để phá vòng phụ thuộc") **không được giữ**: chương 10 không bàn vòng phụ thuộc. Đã sửa 3.6 để chỉ hứa điều chương 10 thực sự có (cái giá của việc thay lời gọi bằng event).

## Terminology drift (glossary updated?)
- "Observer xóa coupling qua kiểu" (10.2.2) lệch với 1.2.1 ("qua kiểu *cụ thể*") — đã thống nhất.
- Thuật ngữ mới xuất hiện trong phase 5 (outbox, idempotency key, self-use, receiver, guarded pattern, port, contract test, anemic abstraction) — đã thêm vào glossary; appendix A sinh lại (75 mục).
- Biến thể cấm hyphen (`double-dispatch`, `service-locator`) gây false positive vì trùng anchor — đã bỏ khỏi glossary từ phase 4.

## Voice and depth
Đọc liền mục N.2 của 12 chương: cùng mạch "ràng buộc → vì sao cách ngây thơ hỏng → thiết kế → cái giá". Chương 7 và 11 ngắn hơn một chút nhưng trong ngưỡng (tỷ lệ dài nhất/ngắn nhất ≈ 1.2× sau phase 5 (3.499 / 3.000 từ)).

## Reading path assessment
Đi theo README: mỗi thuật ngữ được giới thiệu ở lần đầu hoặc link glossary. Hai chỗ đã sửa trong phase 5: happens-before (4.2.5) và guarded pattern (8.3). Chương 1 nhắc Bridge (chương 7) và Observer (chương 10) chỉ như ví dụ minh họa có link, không đòi hỏi kiến thức trước.
