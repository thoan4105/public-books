# Cách nghiên cứu và những gì đã thử

Khảo sát ngày 2026-12-27.

## Cách làm hiệu quả

1. Tìm kiếm chung ("X production incident postmortem") trả về nhiều bài do AI viết. Hiệu quả hơn là nghĩ tới công ty và sự cố cụ thể rồi mở thẳng blog của họ.
2. Danh mục đáng tra trước: [danluu/post-mortems](https://github.com/danluu/post-mortems) `[postmortems]`, [kafka-in-production](https://github.com/dttung2905/kafka-in-production) `[kip]`, [Kubernetes Failure Stories](https://k8s.af/) `[k8saf]`.
3. Tải bằng `curl` với User-Agent trình duyệt, bỏ thẻ HTML, tìm theo từ khoá, rồi mới đọc trọn bài được chọn.
4. Câu hỏi hay vướng: API Stack Exchange (`/2.3/questions?order=desc&sort=votes&tagged=...&site=...`) và Hacker News (`hn.algolia.com/api/v1/search?tags=story&numericFilters=points>150&query=...`).
5. Trên Windows, chạy Python với `-X utf8`, nếu không sẽ lỗi khi in tiếng Việt.

## Trang chặn công cụ tự động

| Trang | Kết quả | Cách xử lý |
|---|---|---|
| uber.com/blog | 406 hoặc 429 | Mở bằng trình duyệt |
| netflixtechblog.com | 307 hoặc 403 | Mở bằng trình duyệt |
| careersatdoordash.com | 403 | Trình duyệt, hoặc slide trên SlideShare của Confluent |
| medium.com (Airbnb, Wix) | Không kết nối được | Mở bằng trình duyệt |
| sec.gov | 403 hoặc không kết nối được | Trình duyệt; kết quả tìm kiếm cũng thấy bản lệnh ở justia.com |
| 15445.courses.cs.cmu.edu | Không kết nối được | Trình duyệt; thông tin hiện có từ kết quả tìm kiếm |
| stackoverflow.com và các site cùng hệ | 403 | Dùng API ở trên |
| university.redis.io | Mở được nhưng nội dung nạp bằng JS | Mở bằng trình duyệt |

## Nguồn đã loại

- DEV Community, tác giả johalputt: loạt "war story" và "postmortem" có số liệu rất cụ thể nhưng không kiểm chứng được.
- prodrescue-ai.vercel.app và ai-reliability-copilot.vercel.app: sự cố do công cụ AI tạo.
- Bài Medium/Stackademic/Level Up Coding không nêu công ty, gồm cả bài "47 Postgres outages".
- Blog cá nhân về CQRS ghi "nhanh hơn 23 lần": một tác giả, không kiểm chứng được.

## Đã tìm mà không có

- Postmortem hoặc blog kỹ thuật chính thức của Tiki, MoMo, Zalo (mới thử 2 truy vấn chung, chưa tìm riêng từng công ty).
- Case công ty về RabbitMQ ngoài CircleCI, DoorDash, Prequel.
- Khoá học phân tích mã nguồn Spring, Netty và Resilience4j theo pattern.

## Chưa khảo sát

- Khoá trả phí: Udemy, Coursera, Educative.
- Reddit, Lobsters, Discord/Slack cộng đồng.
- Riêng từng số trong GitHub Discussions của RabbitMQ (mới xác nhận trang mở được).
