# Thư viện tài liệu kỹ thuật

Chín bộ tài liệu tiếng Việt về hệ thống backend, từ phần cứng và hệ điều hành đến kiến trúc phần mềm. Ví dụ code dùng Java và Spring Boot.

Nội dung được viết với sự hỗ trợ của AI. Hãy đối chiếu với tài liệu chính thức trước khi áp dụng số liệu hoặc cấu hình vào production.

Mục lục đầy đủ: [docs/index.md](docs/index.md)

## Chạy ở máy

```bash
python -m venv .venv
.venv\Scripts\activate          # Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
mkdocs serve                    # http://127.0.0.1:8000
```

Trước khi push, chạy `mkdocs build --strict`: lệnh này báo lỗi khi có link gãy, anchor sai hoặc trang chưa có trong nav.

## Deploy

Push lên `main` là GitHub Actions tự build và đưa lên GitHub Pages. Lần đầu cần vào **Settings → Pages → Source** và chọn **GitHub Actions**.

## Cấu trúc

```
docs/            Nội dung; mỗi thư mục là một bộ tài liệu, README.md là trang mở đầu
docs/*/.techdoc  Ghi chú nghiên cứu và kiểm chứng của từng bộ, không đưa lên site
mkdocs.yml       Cấu hình site và mục lục (nav)
```

Thêm trang mới: tạo file `.md` trong bộ tương ứng rồi khai báo ở `nav` trong `mkdocs.yml`.
