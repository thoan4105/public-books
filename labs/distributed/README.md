# Lab Distributed Systems

Ba chương trình Java một file, chỉ cần JDK 21. Không cần Docker, không cần Maven.

Hướng dẫn từng bước: [docs/distributed-systems/14-lab.md](../../docs/distributed-systems/14-lab.md)

| File | Dùng để |
|---|---|
| `RetryStorm.java` | Database treo 3 giây rồi khỏe lại; bảy cách retry và bỏ việc, chạy song song trong khoảng 20 giây |
| `StaleCheck.java` | Kiểm tra lúc bắt đầu rồi ghi sau, so với kiểm tra ngay lúc ghi |
| `Jitter.java` | 5.000 client cùng retry: bốn cách tính thời gian chờ |

Chạy bằng `java RetryStorm.java`. Trên Windows, nếu tiếng Việt bị lỗi: `export JAVA_TOOL_OPTIONS=-Dstdout.encoding=UTF-8`.

Đây là mô phỏng để thấy cơ chế, không phải công cụ đo tải.
