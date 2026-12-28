# Phần cứng, OS, I/O, mạng: ghi chú nghiên cứu

**Hiện trạng `docs/base-os`** (8 file): 0 link nguồn. Đã có EEVDF, virtual thread, HTTP/3. Chưa có fsyncgate, cpuset, `cpu.max.burst`, JEP 491; io_uring mới nhắc ở 1 file.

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
    - Hai queue lấy giới hạn từ `backlog` của `listen()`. Bài nói `tcp_max_syn_backlog` **không còn** quyết định SYN queue. **Mâu thuẫn với tài liệu hiện có**: `docs/base-os/01-thuat-ngu.md:727` và `05-networking.md:82,116` ghi giới hạn là `tcp_max_syn_backlog`. Kiểm tra bằng tài liệu kernel rồi sửa.
- ✅ **LWN, PostgreSQL và fsync (2018)** `[os-fsync]` https://lwn.net/Articles/752063/
    - Checkpointer mở lại file rồi mới `fsync`, nên lỗi xảy ra trước lúc mở có thể không được báo và `fsync` vẫn thành công.
- ⚠️ **Netflix, virtual thread** https://netflixtechblog.com/java-21-virtual-threads-dude-wheres-my-lock-3052540e231d
    - Theo nguồn thứ cấp: socket CLOSE_WAIT tăng, mọi carrier bị pin trong `synchronized`, luồng giữ lock không có carrier. JEP 491 (JDK 24) sửa phần `synchronized`, native frame vẫn pin. https://openjdk.org/jeps/491
- ⚠️ **Uber, cpuset** https://www.uber.com/en-IN/blog/avoiding-cpu-throttling-in-a-containerized-environment/
    - Theo kết quả tìm kiếm: thay quota bằng cpuset, tiết kiệm khoảng 11% core.

## Khoá học, tham khảo

OSTEP `[os-ostep]` · MIT 6.1810 `[os-mit]` · Brendan Gregg `[os-gregg]` · perf-ninja `[os-perfninja]` · arXiv 2510.10747, lập luận bỏ CPU limit (chưa đọc)
