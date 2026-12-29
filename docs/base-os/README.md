# Tầng 0 — Nền tảng phần cứng, OS, I/O, mạng và phương pháp đo

> Tài liệu học **trước** khi vào JVM internals.
> Mục tiêu cuối: cầm heap dump, GC log, hay một ca "service chậm" lên là kết luận được nguyên nhân, không cần đoán.

---

## Nguyên tắc chi phối

**Mọi con số bạn thấy ở tầng ứng dụng đều là hệ quả của tầng dưới, không phải nguyên nhân gốc.**

- Pause 20ms là hệ quả của việc copy 160MB qua memory bus.
- Request đứng 95ms rồi chạy tiếp có thể là hệ quả của CPU quota.
- "PostgreSQL COMMIT chậm" là hệ quả của `fsync` latency — không có câu trả lời ở tầng PostgreSQL.
- "Client timeout mà server không có log" có thể là hệ quả của accept queue tràn; application code không cho thấy điều đó.

Nếu chỉ học ở tầng ứng dụng, bạn sẽ nhớ được hiện tượng nhưng không suy luận được sang tình huống mới. Đó chính là ranh giới giữa "biết công cụ" với "chẩn đoán được".

---

## Cấu trúc tài liệu

| Phần | Nội dung | Vì sao cần |
|---|---|---|
| **[1 — Thuật ngữ](01-thuat-ngu.md)** | ~180 khái niệm, 9 nhóm | Tra cứu. Phần 2-7 dùng các thuật ngữ này mà không giải thích lại |
| **[2 — Phần cứng](02-phan-cung.md)** | Cache, coherence, store buffer, memory ordering | Giải thích `volatile`, false sharing, chi phí thật của cấu trúc dữ liệu |
| **[3 — Hệ điều hành](03-he-dieu-hanh.md)** | Virtual memory, stack/heap, mmap, COW, huge page, NUMA, process/thread/core, cgroup, futex | Giải thích TTSP, pause vô hình, OOMKilled |
| **[4 — I/O và storage](04-io.md)** | `write()` → NAND, page cache, `fsync`, block layer, SSD, filesystem, ca PostgreSQL | Giải thích COMMIT chậm, WAL, durability |
| **[5 — Networking](05-networking.md)** | `send()` → NIC, TCP, socket buffer, HTTP/1-2-3, TLS, connection pool, ma trận timeout | Giải thích timeout, cascading failure, pool giới hạn cái gì |
| **[6 — Phương pháp đo](06-phuong-phap-do.md)** | Coordinated omission, thống kê latency, JMH, công cụ | Quyết định bạn có đang nhìn số liệu thật hay không |
| **[7 — Lab & ôn tập](07-lab-va-on-tap.md)** | 38 lab, 14 lỗi production, 48 câu hỏi, lộ trình | Biến kiến thức thành phản xạ |
| **[8 — Lab chạy được](08-lab-chay-duoc.md)** | 6 chương trình Java, chỉ cần JDK 21, kèm số đo thật | Tự nhìn thấy cơ chế trong vài phút |

---

## Cách đọc

**Mới với phần cứng và OS:** lướt [Phần 1](01-thuat-ngu.md) một lượt (60 phút, không cần thuộc), rồi mở song song ở tab khác để tra.

**Đã quen:** vào thẳng [Phần 2](02-phan-cung.md).

**Quan tâm DB trước:** Phần 1 mục 0.4 + 0.8 → [Phần 4](04-io.md) → quay lại 2, 3.

**Quan tâm microservice/timeout trước:** Phần 1 mục 0.5 + 0.9 → [Phần 5](05-networking.md) → quay lại 3.

**Đừng để Phần 7 tới cuối.** Lab phải làm song song với đọc.

---

## Case production trong bộ này

| Case | Chuyện gì xảy ra | Ở đâu |
|---|---|---|
| Indeed, 2019 | Bị throttle nặng dù CPU chưa hết quota, do một lỗi kernel | [Phần 3](03-he-dieu-hanh.md#indeed-bị-throttle-nặng-dù-cpu-chưa-dùng-hết) |
| Twitter, 2019 | Dùng 40% quota đã vi phạm SLO vì quá nhiều thread | [Phần 3](03-he-dieu-hanh.md#twitter-mới-dùng-40-quota-đã-vi-phạm-slo) |
| GitHub | Gói tin trễ 100 ms vì agent giám sát đọc `memory.stat` | [Phần 5](05-networking.md#github-gói-tin-trễ-100-ms-vì-một-lệnh-đọc-file-thống-kê) |
| Cloudflare | `tcp_rmem` 32 MiB làm kernel đứng 21 ms | [Phần 5](05-networking.md#cloudflare-buffer-nhận-quá-lớn-làm-kernel-đứng-hình) |
| PostgreSQL, 2018 | `fsync` báo thành công mà dữ liệu đã mất | [Phần 4](04-io.md#postgresql-và-fsync-2018) |

---

## Lộ trình 5 tuần

| Tuần | Đọc | Lab | Mục tiêu |
|---|---|---|---|
| **1** | [Phần 2](02-phan-cung.md) | 1-8 | Đọc assembly từ `-prof perfasm`, dùng `perf c2c`, giải thích `volatile` bằng store buffer |
| **2** | [Phần 3](03-he-dieu-hanh.md) | 9-23 | Đọc `/proc` và `/sys` không cần tra, chẩn đoán throttling trong 2 phút |
| **3** | [Phần 4](04-io.md) | 24-30 | Vẽ chuỗi `write()` → NAND, dùng `fio` và `pg_test_fsync`, chẩn đoán COMMIT chậm |
| **4** | [Phần 5](05-networking.md) | 31-38 | Chẩn đoán "client timeout, server im lặng", rà ma trận timeout |
| **5** | [Phần 6](06-phuong-phap-do.md) | 13 làm kỹ | Dựng test harness open-loop, viết JMH không bị JIT lừa |

> **Năm lab đáng làm nhất:** **9** (CPU throttling), **11** (THP stall), **13** (coordinated omission), **25** (`pg_test_fsync`), **36** (pool exhaustion cascade).

---

## Sợi chỉ xuyên suốt: Little's Law

Một định luật xuất hiện ở **năm tầng khác nhau**. Nhận ra nó là dấu hiệu bạn đang học đúng thứ nền tảng:

```
Throughput = Số việc song song / Latency
```

| Tầng | "Song song" là gì | Trần cứng | Cái phá vỡ nó |
|---|---|---|---|
| [Bộ nhớ (A1)](02-phan-cung.md#a1-memory-wall-và-littles-law-cho-bộ-nhớ) | MLP — cache miss đang bay | ~12 line fill buffer | Pointer chasing |
| [Thread (B4)](03-he-dieu-hanh.md#b4-process-thread-cpu-core-và-scheduler) | Thread runnable | Số core | Task CPU-bound |
| [Disk I/O (D4)](04-io.md#d4-block-layer-và-thiết-bị) | Queue depth | `nr_requests`, queue NVMe | `fsync` tuần tự |
| [Mạng (E3)](05-networking.md#e3-socket-buffer-flow-control-congestion-control) | TCP window (BDP) | `cwnd`, `rwnd` | RTT dài, slow start |
| [Connection pool (E6)](05-networking.md#e6-connection-pool-thực-chất-giới-hạn-cái-gì) | Số connection | `max-connections` | Downstream chậm |

Năm tầng trải sáu bậc độ lớn về thời gian, cùng một định luật, cùng một kết luận: **thao tác phụ thuộc tuần tự buộc bạn trả đủ latency mỗi lần.**

Một mẫu lặp lại khác: **mọi tầng đều có một hàng đợi có giới hạn, và câu hỏi thiết kế luôn là "đầy thì từ chối hay chờ".** Accept queue, thread pool queue, connection pool, block layer queue, socket buffer — cùng một bài toán backpressure ở năm chỗ.

---

## Năm mục có tỉ lệ giá trị/độ dài cao nhất

1. **[A4 — Store buffer và nguồn gốc reordering](02-phan-cung.md#a4-store-buffer-invalidate-queue-và-nguồn-gốc-của-reordering)** — gốc của toàn bộ memory model.
2. **[B5 — Scheduler, cgroup và CPU throttling](03-he-dieu-hanh.md#b5-scheduler-cgroup-và-cpu-throttling)** — pause số một trong container, hầu như không ai monitor.
3. **[D3 — `fsync` và cái giá thật](04-io.md#d3-durability-fsync-o_direct-và-cái-giá-thật)** — nền tảng của mọi thứ liên quan tới DB.
4. **[E6 — Connection pool giới hạn cái gì](05-networking.md#e6-connection-pool-thực-chất-giới-hạn-cái-gì)** — nền tảng của mọi thứ liên quan tới microservice.
5. **[C1 — Coordinated omission](06-phuong-phap-do.md#c1-coordinated-omission)** — sai ở đây thì mọi thứ sau đó vô nghĩa.

---

## Checklist môi trường mới

```bash
# CPU & đo lường
cat /sys/devices/system/clocksource/clocksource0/current_clocksource
cat /sys/fs/cgroup/cpu.max /sys/fs/cgroup/memory.max
java -Xlog:os+container=trace -version 2>&1 | head -30

# Bộ nhớ
cat /sys/kernel/mm/transparent_hugepage/enabled /sys/kernel/mm/transparent_hugepage/defrag
free -h | grep -i swap
grep -E 'compact_stall|thp_fault_fallback|pgmajfault' /proc/vmstat

# I/O
cat /sys/block/*/queue/scheduler /sys/block/*/queue/write_cache
pg_test_fsync -f /path/to/data/fsync_test

# Mạng
ss -lnt                                      # accept queue có đầy không
nstat -az | grep -E 'ListenOverflow|ListenDrop|Retrans'
sysctl net.core.somaxconn net.ipv4.ip_local_port_range net.ipv4.tcp_slow_start_after_idle
cat /proc/net/softnet_stat | awk '{print $2}' | grep -v '^00000000$' | head
```

---

## Sau Tầng 0

| # | Chủ đề | Cần gì từ Tầng 0 |
|---|---|---|
| 1 | **G1 internals** (remembered set, card table, IHOP) | TLB, cache line, MLP |
| 2 | **Barrier** (SATB vs incremental update, write vs load barrier) | Store buffer và coherence từ A3/A4 |
| 3 | **Allocation path + escape analysis + object layout** | Stack vs heap từ B1, JMH từ C3 |
| 4 | **Native memory + NMT** | B1 (RSS/committed/mmap) và B5 (cgroup) |
| 5 | **DB internals** (buffer pool, WAL, checkpoint, execution plan) | Toàn bộ Phần 4 |
| 6 | **Distributed systems** (retry, idempotency, backpressure, circuit breaker) | Phần 5, đặc biệt E6-E7 |

---

## Tài liệu tham khảo

| # | Nguồn | Dùng cho |
|---|---|---|
| 1 | *What Every Programmer Should Know About Memory* — Drepper | Phần 2 |
| 2 | *Systems Performance* — Brendan Gregg, 2nd ed | Phần 3, 4, 5, 6. Sách gối đầu giường |
| 3 | *Database Internals* — Alex Petrov | Phần 4 |
| 4 | *TCP/IP Illustrated Vol.1* — Stevens/Fall | Phần 5 |
| 5 | *High Performance Browser Networking* — Ilya Grigorik (đọc online miễn phí) | Phần 5, đặc biệt HTTP/2, HTTP/3, TLS |
| 6 | *The Tail at Scale* — Dean & Barroso, CACM 2013 | Phần 6. 8 trang, bắt buộc ở mức architect |
| 7 | *How NOT to Measure Latency* — Gil Tene (video) | Coordinated omission |
| 8 | *JVM Anatomy Quarks* — Shipilëv | Xuyên suốt |
| 9 | *Memory Barriers: a Hardware View* — McKenney | A3/A4 |

---

[Bắt đầu → Phần 1: Thuật ngữ](01-thuat-ngu.md)
