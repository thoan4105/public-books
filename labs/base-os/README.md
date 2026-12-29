# Lab phần cứng, OS, I/O và mạng

Sáu chương trình Java một file, chỉ cần JDK 21. Không cần Docker, không cần Maven.

Hướng dẫn và kết quả mẫu: [docs/base-os/08-lab-chay-duoc.md](../../docs/base-os/08-lab-chay-duoc.md)

| File | Dùng để |
|---|---|
| `Throttle.java` | Tính thời gian bị CPU quota bóp theo số thread (mô phỏng bằng số học) |
| `Pinning.java` | Virtual thread chờ trong `synchronized` trên JDK 21, kể cả trường hợp kẹt hẳn |
| `Fsync.java` | Đo `force()` trên ổ của bạn: theo kích thước ghi, và khi gom commit |
| `Memory.java` | Đọc phụ thuộc, conflict miss, false sharing |
| `Deadline.java` | Server nhỏ giọt: read timeout có cắt được không |
| `Omission.java` | Cùng một sự cố, hai cách phát tải, hai con số p99 |

Chạy bằng `java Throttle.java`. `Memory.java` cần `-Xmx1g`. `Fsync.java` tạo một file tạm 64 MB trong thư mục hiện tại (hoặc thư mục bạn truyền vào) rồi tự xóa.

Trên Windows, nếu tiếng Việt bị lỗi: `export JAVA_TOOL_OPTIONS=-Dstdout.encoding=UTF-8`.

Các chương trình này để thấy cơ chế, không thay được JMH hay `fio`.
