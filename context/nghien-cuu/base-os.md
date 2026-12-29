# Phần cứng, OS, I/O, mạng: ghi chú nghiên cứu

**Hiện trạng `docs/base-os`** (9 file, cập nhật 2026-12-29): đợt 4 đã viết xong. Case fsync có nhà chính ở `database-internals/00-01`, Base OS chỉ dẫn link.

**Đã kiểm chứng khi viết (mã nguồn/tài liệu chính thức):**

- SYN queue so với `sk_max_ack_backlog` như accept queue; `tcp_max_syn_backlog` chỉ xét khi `tcp_syncookies=0`.
- JDK 21 lấy số CPU = quota/period làm tròn lên; không đọc `cpu.shares`. 1 CPU thì mặc định Serial GC.
- `Runtime.exec()` trên Linux: JDK 11 mặc định `VFORK`, từ 13 `POSIX_SPAWN`; không phải `fork`.
- Kafka dùng `sendfile` ở chiều gửi cho consumer, không phải producer.
- HttpClient 5 và OpenFeign: `connection-request-timeout` mặc định 3 phút. OpenFeign `max-connections-per-route` mặc định 50.
- `HttpRequest.timeout` trên JDK 21 không tính body (đã đo).
- Hoán vị sinh bằng `java.util.Random` cho độ trễ bộ nhớ sai (30 ns thay vì 105 ns); dùng `SplittableRandom`.

## Case

- ✅ **Indeed, Unthrottled (2019)** `[os-indeed]` https://engineering.indeedblog.com/blog/2019/12/unthrottled-fixing-cpu-limits-in-the-cloud/
    - Throttle nặng dù CPU dùng dưới giới hạn. Commit `512ac999d275` sửa một lỗi nhưng gây lỗi này. Worst case từ hơn 2 giây xuống 30ms.
- ✅ **Dan Luu, Twitter** `[os-danluu]` https://danluu.com/cgroup-throttling/
    - Thread pool lớn hơn số core được cấp; GC thread theo số core của máy. CPU trung bình 40% quota vẫn vi phạm SLO. Giảm thread pool tiết kiệm 0–20% CPU, 10–40% bộ nhớ ở các service lớn.
- ✅ **GitHub, nghẽn mạng Kubernetes** `[os-gh-stall]` https://github.blog/engineering/debugging-network-stalls-on-kubernetes/
    - Độ trễ ngẫu nhiên tới hơn 100ms. Truy tới cAdvisor gọi syscall chậm, chặn softirq; ksoftirqd xử lý dồn sau đó.
- ✅ **Cloudflare, một latency spike** `[os-cf-spike]` https://blog.cloudflare.com/the-story-of-one-latency-spike/
    - `tcp_collapse` tới 21ms với `tcp_rmem` tối đa 32MiB. Thử 2MiB còn tối đa 3ms; chọn 4MiB để giữ throughput.
- ✅ **Cloudflare, SYN** `[os-cf-syn]` https://blog.cloudflare.com/syn-packet-handling-in-the-wild/
    - Hai queue lấy giới hạn từ `backlog` của `listen()`. Bài nói `tcp_max_syn_backlog` **không còn** quyết định SYN queue. Đã đối chiếu mã nguồn kernel và sửa `01`, `05`.
- ✅ **LWN, PostgreSQL và fsync (2018)** `[os-fsync]` https://lwn.net/Articles/752063/
    - Checkpointer mở lại file rồi mới `fsync`, nên lỗi xảy ra trước lúc mở có thể không được báo và `fsync` vẫn thành công.
- ⚠️ **Netflix, virtual thread** https://netflixtechblog.com/java-21-virtual-threads-dude-wheres-my-lock-3052540e231d
    - Theo nguồn thứ cấp: socket CLOSE_WAIT tăng, mọi carrier bị pin trong `synchronized`, luồng giữ lock không có carrier. JEP 491 (JDK 24) sửa phần `synchronized`, native frame vẫn pin. https://openjdk.org/jeps/491
- ⚠️ **Uber, cpuset** https://www.uber.com/en-IN/blog/avoiding-cpu-throttling-in-a-containerized-environment/
    - Theo kết quả tìm kiếm: thay quota bằng cpuset, tiết kiệm khoảng 11% core.

## Khoá học, tham khảo

OSTEP `[os-ostep]` · MIT 6.1810 `[os-mit]` · Brendan Gregg `[os-gregg]` · perf-ninja `[os-perfninja]` · arXiv 2510.10747, lập luận bỏ CPU limit (chưa đọc)
