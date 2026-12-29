# Thư viện tài liệu kỹ thuật

Site MkDocs Material, 9 bộ tài liệu backend tiếng Việt, ví dụ Java/Spring. Repo **public**: `thoan4105/public-books`. Push lên `main` là chạy workflow deploy GitHub Pages.

**Việc đang làm:** nâng cấp tài liệu bằng case production thật. Khuôn mẫu đã duyệt; bộ Kafka (đợt 1), Database (đợt 2), Distributed Systems và Redis (đợt 3), Base OS (đợt 4), RabbitMQ và Event-Driven DDD (đợt 5) đã viết xong, tiếp theo là Clean Architecture. Trạng thái mới nhất nằm ở [context/trang-thai.md](../context/trang-thai.md).

## Đọc gì trước

| Khi cần | Đọc |
|---|---|
| Bắt đầu session mới | [context/trang-thai.md](../context/trang-thai.md) |
| Khuôn mẫu bài, quy tắc nguồn, tiêu chí xong, thứ tự đợt | [plans/ke-hoach-nang-cap.md](../plans/ke-hoach-nang-cap.md) |
| Viết hoặc sửa một chủ đề | `context/nghien-cuu/<chủ-đề>.md` |
| Tìm nguồn mới, nguồn bị chặn, nguồn đã loại | [context/cach-nghien-cuu.md](../context/cach-nghien-cuu.md) |

## Cấu trúc

```
docs/<bộ>/           Nội dung lên site; README.md là trang mở đầu
docs/<bộ>/.techdoc/  Ghi chú kiểm chứng của 4 bộ cũ, không lên site
mkdocs.yml           Cấu hình và nav; trang mới phải khai báo ở đây
plans/               Kế hoạch
context/             Kết quả nghiên cứu, trạng thái
context/raw/         Text nguồn đã tải; chỉ có ở máy, không vào git
labs/<bộ>/           Mã chạy được cho bài lab
drafts/              Bản nháp cá nhân, không vào git
```

## Quy tắc khi sửa nội dung

- Theo khuôn "Case production" ở mục 2 của kế hoạch. Mỗi case chỉ kể ở một bài chính, bài khác dẫn link.
- Không ghi số liệu, giá trị mặc định hay chi tiết sự cố theo trí nhớ. Phải có nguồn và phiên bản.
- Đọc trọn bản gốc trước khi viết một case. Ghi chú trong `context/nghien-cuu/` chỉ là ý chính. Nguồn ⚠️ chưa đọc được bản gốc.
- Không dùng bài "war story" vô danh hoặc nội dung sinh bằng AI làm case.
- Không chép nguyên văn dài từ nguồn; diễn giải và dẫn link.
- Không đưa chi tiết công việc nội bộ, email hay thông tin cá nhân vào repo.
- Markdown: có dòng trống trước danh sách, danh sách con thụt 4 dấu cách. Trong bảng, dấu `|` nằm trong code phải viết bằng `<code>...&#124;...</code>`.

## Kiểm tra trước khi commit

```bash
.venv/Scripts/mkdocs build --strict
.venv/Scripts/python -X utf8 .claude/scripts/scan_render.py   # không in gì là sạch
.venv/Scripts/python -X utf8 .claude/scripts/audit_docs.py    # số nguồn và case theo từng bài
```

Chỉ commit và push khi người dùng yêu cầu. Xong một việc thì cập nhật `context/trang-thai.md`.
