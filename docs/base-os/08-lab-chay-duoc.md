> **Tầng 0 — Nền tảng trước JVM** · Phần 8/8
> [⌂ Mục lục](README.md) · [← Phần 7 — Lab & ôn tập](07-lab-va-on-tap.md)

---

# Phần 8 — Lab chạy được

Sáu chương trình Java, mỗi cái một file, chạy dưới một phút. Chỉ cần JDK 21, không cần Docker hay Linux.

!!! info "Đã chạy thật"
    Số liệu lấy ngày 2026-12-29 trên một máy Windows 11 cá nhân: Intel Core i5-13400F, ổ NVMe tiêu dùng, JDK 21.0.10. Lab 1 là tính toán; các lab còn lại là đo thật. Máy bạn sẽ ra số khác, hãy so **tỉ lệ** và **hình dạng**.

```bash
git clone https://github.com/thoan4105/public-books.git
cd public-books/labs/base-os
export JAVA_TOOL_OPTIONS=-Dstdout.encoding=UTF-8     # Windows, để hiện đúng tiếng Việt
```

Với mỗi lab: **viết dự đoán ra trước**, rồi mới chạy.

---

## Lab 1: thread nhiều hơn quota

**Câu hỏi:** có 430 ms việc CPU, quota 2 CPU. Dùng 43 thread thay vì 2 thì nhanh hơn bao nhiêu?

```bash
java Throttle.java
```

| Số thread | Xong sau | Số period bị bóp | Lần đứng yên dài nhất |
|---|---|---|---|
| 1 | 430 ms | 0 | 0 |
| 2 | 215 ms | 0 | 0 |
| 4 | 207 ms | 2 | 50 ms |
| 8 | 204 ms | 2 | 75 ms |
| 16 | 202 ms | 2 | 87 ms |
| 43 | 201 ms | 2 | 95 ms |

Nhanh hơn 7%, đổi lại mọi thread khác trong container đứng yên tới 95 ms. Giữ 43 thread và tăng quota lên 5 CPU thì việc xong trong 10 ms và không bị bóp lần nào: throttling có dạng vách đá, không phải dốc thoải.

Phần A của chương trình tính lại ví dụ trong bài của Indeed (200 ms việc, limit 0,4 CPU) và ra đúng 440 ms.

**Giới hạn:** đây là mô hình số học. Nó bỏ qua việc kernel chia quota theo lát 5 ms và các tiến trình khác. Muốn thấy trên cgroup thật, làm đề số 9 ở [Phần 7](07-lab-va-on-tap.md#d-lab) trên Linux và đọc `cpu.stat`.

Lý thuyết: [B5](03-he-dieu-hanh.md#b5-scheduler-cgroup-và-cpu-throttling).

---

## Lab 2: virtual thread bị ghim

**Câu hỏi:** 200 virtual thread, mỗi cái chờ 50 ms, không ai tranh khóa với ai. Mất bao lâu?

```bash
java Pinning.java
java -Djdk.virtualThreadScheduler.parallelism=4 -Djdk.virtualThreadScheduler.maxPoolSize=4 Pinning.java
```

| Chờ bên trong | 16 carrier | 4 carrier |
|---|---|---|
| `ReentrantLock` | 91 ms | 83 ms |
| `synchronized` | 685 ms | **2.555 ms** |

Dòng thứ hai đúng bằng 200 / số carrier × 50 ms. Virtual thread lúc này không hơn gì một pool 4 thread.

Phần cuối của lab dựng tình huống kẹt: một virtual thread giữ lock rồi ngủ; các virtual thread khác vào `synchronized` và chờ lock đó, đủ để chiếm hết carrier. Người giữ lock ngủ dậy nhưng không còn carrier nào để chạy tiếp. Kết quả ở cả hai cấu hình: **kẹt, sau 3 giây vẫn chưa xong**.

**Thử thêm:** chạy lại bằng JDK 24 trở lên. Theo [JEP 491](https://openjdk.org/jeps/491) hai dòng phải bằng nhau và phần cuối phải chạy xong. Tôi chưa chạy bước này vì máy chỉ có JDK 21.

Lý thuyết: [B4](03-he-dieu-hanh.md#virtual-thread-bị-ghim-vào-carrier).

---

## Lab 3: `force()` tốn bao lâu, và gom lại thì sao

**Câu hỏi:** ghi gấp 256 lần dữ liệu thì `force()` chậm hơn bao nhiêu?

```bash
java Fsync.java                 # đo ổ chứa thư mục hiện tại
java Fsync.java /duong/dan/khac # đo ổ khác
```

| Ghi rồi `force(false)` | `write()` | `force()` |
|---|---|---|
| 4 KB | 15 µs | 2,7 ms |
| 64 KB | 23 µs | 2,8 ms |
| 1 MB | 0,1 ms | 2,9 ms |
| 4 MB | 1,1 ms | 5,6 ms |
| 16 MB | 3,9 ms | 14,1 ms |

Sau đó 32 luồng cùng commit bản ghi 200 byte trong 3 giây:

| Cách làm | Commit/s | `force`/s | p50 | p99 |
|---|---|---|---|---|
| Mỗi commit một `force` | 388 | 388 | 80 ms | 104 ms |
| Một luồng ghi gom rồi `force` | **6.375** | 343 | 5,9 ms | 7,6 ms |

Chạy lại lần hai: 337 và 6.442 commit/s.

**Bẫy tôi đã gặp khi viết lab này.** Bản đầu để từng luồng tự ghi rồi một luồng `force` hộ, và gần như không nhanh hơn: chỉ 494 commit/s. Nguyên nhân khả dĩ là trên Windows lệnh ghi phải chờ `force` đang chạy trên cùng file, nên không ai kịp chen vào nhóm. Đưa hết việc ghi về một luồng là khỏi. Nếu tự viết WAL, hãy đếm số commit trên mỗi `force`, đừng cho rằng nó đã gom.

Lý thuyết: [D3](04-io.md#d3-durability-fsync-o_direct-và-cái-giá-thật).

---

## Lab 4: ba thí nghiệm về cache

**Câu hỏi:** cùng đọc ngẫu nhiên, vì sao một cách nhanh gần gấp 5 lần cách kia?

```bash
java -Xmx1g Memory.java
```

Kết quả ba lần chạy:

| Thí nghiệm | Kết quả |
|---|---|
| **A.** Đọc tuần tự mảng 128 MB | 0,4 ns mỗi lần đọc |
| Đọc ngẫu nhiên, địa chỉ độc lập | 22–23 ns |
| Đọc ngẫu nhiên, địa chỉ sau phụ thuộc giá trị trước | **104–109 ns** |
| **B.** Duyệt theo cột, 1024 cột (bước 8192 byte) | 2,7–2,9 ns/phần tử |
| Duyệt theo cột, 1032 cột (bước 8256 byte) | **0,94 ns/phần tử** |
| **C.** Hai thread, hai biến cách nhau 8 byte | 150–256 ms |
| Hai biến cách nhau 64 byte | **18–33 ms** |

Phần C dao động mạnh: có lần khoảng cách 128 và 256 byte mất tới 80 ms. CPU này có hai loại nhân, và tôi không ghim thread vào nhân nào, nên đừng đọc chênh lệch giữa 64, 128 và 256 byte.

**Giới hạn:** đây là vòng lặp viết tay. Nó đủ để thấy chênh lệch vài lần, không đủ để so hai cách chênh nhau 10%. Việc đó cần [JMH](06-phuong-phap-do.md#c3-jmh-tại-sao-không-tự-viết-benchmark-được).

Lý thuyết: [A1](02-phan-cung.md#a1-memory-wall-và-littles-law-cho-bộ-nhớ), [A2](02-phan-cung.md#a2-tổ-chức-cache), [A5](02-phan-cung.md#a5-false-sharing-cơ-chế-phát-hiện-và-khi-nào-đừng-bận-tâm).

---

## Lab 5: read timeout không phải deadline

**Câu hỏi:** server nhỏ giọt 1 byte mỗi 400 ms trong 6 giây. Đặt timeout 1 giây thì client có bỏ cuộc sau 1 giây không?

```bash
java Deadline.java
```

| Cách đặt timeout 1 giây | Thời gian thật | Kết quả |
|---|---|---|
| `HttpURLConnection.setReadTimeout` | **6,0 s** | Nhận đủ, không báo gì |
| `HttpRequest.timeout` của `java.net.http`, JDK 21 | **6,1 s** | Nhận đủ, không báo gì |
| `sendAsync` + `future.get(1, SECONDS)` | 1,0 s | `TimeoutException` |

Dòng thứ hai hay làm người ta bất ngờ. Trên JDK 21, bộ đếm dừng ngay khi có header. OpenJDK đã đổi để tính cả body ([JDK-8208693](https://bugs.openjdk.org/browse/JDK-8208693)), nên nâng JDK có thể làm một số request lớn bắt đầu bị cắt.

**Áp dụng:** với mỗi client trong hệ thống của bạn, chỉ ra dòng cấu hình nào giới hạn **tổng** thời gian. Không chỉ ra được thì nghĩa là chưa có.

Lý thuyết: [E6](05-networking.md#e6-connection-pool-thực-chất-giới-hạn-cái-gì), [E7](05-networking.md#e7-ma-trận-timeout).

---

## Lab 6: cùng một sự cố, hai con số p99

**Câu hỏi:** service trả lời trong vài mili giây nhưng đứng hẳn 1 giây. Load test 10 giây báo p99 bao nhiêu?

```bash
java Omission.java
```

| Cách phát tải | Số mẫu | Trên 100 ms | p50 | p99 |
|---|---|---|---|---|
| Chờ xong mới gửi (closed-loop) | 1.793 | 1 | 2,9 ms | **4 ms** |
| Gửi theo lịch (open-loop) | 2.000 | 181 | 4,5 ms | **910 ms** |

Bộ đo thứ nhất đứng cùng với service nên chỉ ghi nhận đúng một mẫu xấu. Trong một giây đó, người dùng thật gửi 200 request.

**Áp dụng:** mở kịch bản load test đang dùng và tìm xem nó thuộc dòng nào. Bảng công cụ ở [C1](06-phuong-phap-do.md#c1-coordinated-omission).

---

## Dọn dẹp

Không có gì để dọn. `Fsync.java` tự xóa file tạm; nếu bạn ngắt giữa chừng, xóa file `fsync*.tmp` trong thư mục đã chạy.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Mã nguồn các lab: [`labs/base-os/`](https://github.com/thoan4105/public-books/tree/main/labs/base-os)
- Indeed Engineering, [Unthrottled: Fixing CPU Limits in the Cloud](https://engineering.indeedblog.com/blog/2019/12/unthrottled-fixing-cpu-limits-in-the-cloud/) (ví dụ ở Lab 1)
- [JEP 491: Synchronize Virtual Threads without Pinning](https://openjdk.org/jeps/491) (Lab 2)
- [JDK-8208693](https://bugs.openjdk.org/browse/JDK-8208693) (Lab 5)

---

[⌂ Mục lục](README.md) · [← Phần 7 — Lab & ôn tập](07-lab-va-on-tap.md)
