> **Tầng 0 — Nền tảng trước JVM** · Phần 7/8
> [⌂ Mục lục](README.md) · [← Phần 6 — Phương pháp đo](06-phuong-phap-do.md) · [Phần 8 — Lab chạy được →](08-lab-chay-duoc.md)

---

# Phần 7 — Lab, lỗi production, câu hỏi và lộ trình

38 đề lab, 14 lỗi thường gặp, 48 câu hỏi mức Senior/Architect, checklist môi trường và tiêu chí tự đánh giá.

| | |
|---|---|
| **Cần nắm trước** | Đọc song song với Phần 2-6, không để tới cuối. |
| **Thời lượng gợi ý** | Xuyên suốt. |

---

## Trong phần này

- [D. Lab](#d-lab)
- [E. Lỗi thường gặp trong production](#e-lỗi-thường-gặp-trong-production)
- [F. Câu hỏi mức Senior/Architect](#f-câu-hỏi-mức-seniorarchitect)
- [G. Lộ trình và tiêu chí](#g-lộ-trình-và-tiêu-chí)

---

## D. LAB

!!! info "Đề bài và lab có sẵn mã"
    Bảng này là **đề bài** để bạn tự dựng; cột "Tín hiệu kỳ vọng" là dự đoán, chưa phải kết quả đo. Sáu lab đã có mã chạy được và số đo thật nằm ở [Phần 8](08-lab-chay-duoc.md), gồm các đề 3, 4, 5, 13, 24, một phần của 9 và 26.

> Phương pháp bắt buộc: **viết giả thuyết và tín hiệu kỳ vọng TRƯỚC khi chạy.** Không làm bước này thì bạn chỉ đang xác nhận thứ mình đã biết.

| # | Lab | Cách làm | Tín hiệu kỳ vọng | Học được |
|---|---|---|---|---|
| 1 | Xác minh clocksource | JMH `System.nanoTime()` | 20-30ns/op nếu TSC | Nền tảng cho mọi đo lường sau |
| 2 | Cache line size | JMH stride 1,2,4...128 byte trên mảng lớn | Gãy khúc ở 64B | Xác nhận hằng số 64B bằng tay |
| 3 | MLP | Duyệt mảng tuần tự vs pointer chase (random permutation) | Chênh trên 100× dù cùng số lần truy cập | Dependent load phá MLP |
| 4 | Conflict miss | Mảng phẳng `double[512*1024]` vs `double[512*1032]`, duyệt theo cột | 1032 cột nhanh hơn khoảng 3 lần | Set-associative |
| 5 | False sharing | 2 thread ghi 2 field `long` liền nhau, có/không `@Contended` | 5-20× | RFO ping-pong |
| 6 | `perf c2c` | Chạy lab 5 dưới `perf c2c record` | Report chỉ đúng offset trong line | Công cụ quyết định |
| 7 | Đọc assembly volatile | JMH `-prof perfasm` trên volatile read/write | `lock addl` ở write, `mov` trần ở read | Chi phí thật của `volatile` |
| 8 | JIT hoisting | `while(!stopped)` non-volatile, thread khác set sau 1s | Treo vĩnh viễn sau khi C2 compile | JIT reorder mạnh hơn hardware |
| **9** | **CPU throttling** | Container `--cpus=1`, ép `-XX:+UseParallelGC -XX:ParallelGCThreads=16`, tạo GC pressure | `nr_throttled` tăng, TTSP nổ | Nguyên nhân pause số 1 trong container |
| 10 | `ActiveProcessorCount` | `-Xlog:os+container=trace` với `--cpus=2`, `--cpus=0.5`, và chỉ `--cpu-shares` | 2 CPU; 1 CPU và Serial GC; toàn bộ CPU của máy | JVM đọc quota, không đọc requests |
| **11** | **THP stall** | THP `always`+`defrag=always`, fragment RAM rồi allocate lớn | `compact_stall` tăng, canary thấy stall vài trăm ms | Pause vô hình với JVM |
| 12 | AlwaysPreTouch | Có/không, đo p999 canary trong 60s đầu | Không pretouch: spike rải rác | Demand paging |
| **13** | **Coordinated omission** | Cùng service, `wrk` vs `wrk2` cùng rps, chèn stall 200ms | p99 chênh 10-50× | Bài học đắt nhất phần C |
| 14 | Swap | `swapon` file nhỏ, `swappiness=60`, ép memory pressure | GC pause nổ tung | Vì sao JVM và swap không đội trời chung |
| 15 | Logging block | Async appender bounded queue + sink chậm, so với sync appender | Sync: business thread ở `write()` | Bẫy stdout/writeback |
| 16 | Lock bimodal | 1→64 thread trên một `synchronized` counter | Cliff, không phải dốc thoải | Fast path vs futex |
| 17 | Thread không bằng parallelism | Task CPU-bound thuần, pool size 1→8→64→1000 trên máy 8 core | Throughput đi ngang rồi giảm sau khi vượt số core | Concurrency ≠ parallelism |
| 18 | Chi phí thread lên GC | 100 vs 4000 thread idle, đo pause và TTSP | Pause dài hơn dù heap không đổi | Thread stack là GC root |
| 19 | TLB miss vs cache miss | Duyệt mảng 100MB với/không huge page, `perf stat -e dTLB-load-misses,cache-misses` | Huge page giảm mạnh dTLB-miss, cache-miss gần như không đổi | Hai tầng cache độc lập |
| 20 | Copy-on-write | JVM heap 8GB đã pretouch, gọi `Runtime.exec("echo")` 100 lần; so `-Djdk.lang.Process.launchMechanism=POSIX_SPAWN` vs `FORK` | `FORK` chậm hơn hẳn, RSS nhảy tạm thời | COW + chi phí copy page table |
| 21 | Stack vs heap | JMH: object escape vs không escape, `-prof gc` | Không escape → `0 B/op` | Escape analysis, vì sao stack rẻ hơn |
| 22 | `MappedByteBuffer` vs `read()` | Đọc file 2GB bằng hai cách, đo throughput và major page fault | mmap nhanh hơn nhưng có major fault | Zero-copy và cái giá của nó |
| 23 | RSS không cộng được | Chạy 10 JVM cùng image, so `Σ RSS` với `free -h` và với `Σ PSS` | Σ RSS vượt RAM thật | Page cache dùng chung, CDS |
| **24** | **`fsync` nhỏ có giá cố định** | `fio --fsync=1` với bs=4k, 64k, 1M, 16M | Gần như không đổi tới khoảng 1M, sau đó tăng | Vì sao group commit hiệu quả |
| **25** | **`pg_test_fsync`** | Chạy trên mọi loại storage bạn có (local NVMe, EBS, NFS) | Chênh nhau 10-100× | Tách "chậm vì DB" khỏi "chậm vì đĩa" |
| 26 | Group commit | PostgreSQL `commit_delay=0` vs `=1000` với 50 client song song | TPS tăng mạnh, p99 tăng nhẹ | Little's Law cho I/O |
| 27 | Queue depth | `fio --rw=randread --iodepth=1,4,16,64` trên NVMe | IOPS tăng gần tuyến tính rồi bão hoà | `IOPS = QD / latency` |
| 28 | Dirty page throttling | Ghi liên tục 10GB, theo dõi `nr_dirty`; so `dirty_ratio` vs `dirty_bytes` | Có lúc `write()` bị chặn hẳn | Writer bị chặn mà JVM không biết |
| 29 | Buffer vs syscall | Ghi 100MB bằng `FileOutputStream` từng byte vs `BufferedOutputStream` | Chênh 100-1000× | Chi phí syscall |
| 30 | `flush()` ≠ `fsync()` | Ghi + `flush()`, `kill -9` JVM → dữ liệu còn; ghi + `flush()`, cắt điện VM → mất | Ba tầng buffer khác nhau | Mức bền vững |
| **31** | **Accept queue tràn** | Trên Linux: server `backlog=5`, app `Thread.sleep` trong accept loop, bắn 200 kết nối | `ss -lnt` Recv-Q đầy, `ListenOverflows` tăng, client timeout mà server im lặng | Sự cố không dấu vết |
| 32 | Ephemeral port exhaustion | Vòng lặp mở/đóng kết nối tới cùng đích, không keep-alive | Cạn port sau ~28k kết nối, `Cannot assign requested address` | TIME_WAIT |
| **33** | **Nagle + delayed ACK** | Client ghi header rồi body bằng 2 lần `write()`, không `TCP_NODELAY` | Latency hai cụm: ~1ms và ~40ms | Deadlock hai tối ưu |
| 34 | Slow start | Đo thời gian tải 200KB: kết nối mới vs kết nối đã ấm; rồi bật/tắt `tcp_slow_start_after_idle` | Chênh nhiều lần | Vì sao pool quan trọng hơn ta tưởng |
| 35 | BDP | `iperf3` với RTT giả lập bằng `tc netem delay 100ms`, đổi window size | Throughput tỉ lệ window/RTT | Little's Law cho mạng |
| **36** | **Pool exhaustion cascade** | Downstream giả chậm 2s, pool 20, `connection-request-timeout` vô hạn → rồi đặt 200ms | Vô hạn: thread pool cạn, service sập. Hữu hạn: fail nhanh, service sống | Chốt chặn quan trọng nhất |
| 37 | Keep-alive mismatch | Server keep-alive 5s, client idle timeout 60s, gửi request mỗi 10s | `NoHttpResponseException` ngẫu nhiên | Vì sao client phải nhỏ hơn server |
| 38 | Connection leak | HTTP client không consume response entity | `CLOSE_WAIT` tăng đơn điệu, pool cạn dần | Chỉ số trỏ thẳng vào code |

> **Lab 9, 11, 13 đáng làm nhất** nếu chỉ có thời gian cho ba. Chúng lần lượt là: nguyên nhân số một của pause trong container, nguồn pause vô hình nhất, và lỗi đo lường tốn kém nhất.

Mỗi lab kết thúc bằng 5 dòng:

```
triệu chứng → artifact quyết định → cơ chế → cách chữa → metric phát hiện sớm
```

---

## E. LỖI THƯỜNG GẶP TRONG PRODUCTION

1. **Đọc cột VIRT của `top` rồi kết luận JVM ăn nhiều RAM.** VIRT là reserved, gần như vô nghĩa với JVM.
2. **Bỏ `limits.cpu` mà không đặt `ActiveProcessorCount`.** JVM thấy toàn bộ core của node và mở pool theo con số đó. Có limit thì JVM đọc đúng quota, nhưng pool của **ứng dụng** vẫn có thể vượt quota và bị throttle.
3. **Để `THP=always` với `defrag=always`** rồi đi tìm nguyên nhân pause trong GC log.
4. **Đo p99 bằng closed-loop generator** rồi tune JVM theo con số hư cấu.
5. **`avg(p99)` trên dashboard.** Không có ý nghĩa toán học.
6. **Bật swap trên node chạy JVM.** Kể cả 1GB.
7. **Log đồng bộ trong hot path**, hoặc log ra stdout mà không tính tới việc pipe có thể block.
8. **Pad mọi field bằng `@Contended`.** Chỉ pad field ghi-nhiều-thread. Padding read-mostly làm phình cache footprint.
9. **Tin microbenchmark JMH mà không kiểm chứng trên hệ thống thật.** Monomorphic trong bench, megamorphic trong production.
10. **Không kiểm tra clocksource** trên môi trường mới, rồi mọi số liệu latency đều bị nhiễu bởi chính instrumentation.
11. **Benchmark trên x86 rồi deploy lên ARM** mà không kiểm tra lại phần concurrent.
12. **Không có `@Fork` trong JMH**, để profile pollution làm sai kết quả so sánh.
13. **Tối ưu p50 trong kiến trúc fan-out.** Tail mới quyết định trải nghiệm.
14. **Nhầm coherence với ordering**, dẫn tới những phát biểu kiểu "volatile flush cache".

---

## F. CÂU HỎI MỨC SENIOR/ARCHITECT

1. `volatile` có "flush cache" không? Nếu không thì nó làm gì, và cache đã luôn coherent thì tại sao vẫn cần nó?
2. Vì sao chi phí `volatile` read/write đảo ngược giữa x86 và AArch64? Điều đó ảnh hưởng thế nào tới quyết định migrate sang Graviton?
3. `List<Long>` chậm hơn `long[]` bao nhiêu, và bao nhiêu phần trăm của chênh lệch đó đến từ memory footprint, bao nhiêu từ MLP?
4. Pod `limits.cpu: 2` trên node 64 core. JVM 21 mặc định mở bao nhiêu GC thread? Nếu ai đó đặt `ActiveProcessorCount=64`, tính vì sao một young GC "10ms" kéo thành khoảng 200ms.
5. Phân biệt reserved / committed / RSS / touched. Con số nào kernel dùng để quyết định OOMKill?
6. Tại sao huge page ảnh hưởng tới GC pause? Trả lời bằng TLB reach và prefetcher, không bằng "huge page nhanh hơn".
7. `THP=always` + `defrag=always` gây pause như thế nào, và vì sao pause đó không xuất hiện ở bất kỳ log nào của JVM?
8. Coordinated omission là gì? Với stall 100ms ở 10k rps và generator 100 thread, tính ra bạn mất bao nhiêu mẫu và sai lệch bao nhiêu lần.
9. Vì sao không được lấy trung bình của p99 giữa các instance? Cách đúng là gì?
10. Request fan-out tới 20 service, mỗi service p99 = 50ms. Ước lượng xác suất request tổng chạm ít nhất một tail. Suy ra hệ quả thiết kế.
11. Vì sao chi phí `synchronized` là bimodal chứ không tuyến tính theo contention? Con số hai mode là bao nhiêu?
12. Trong JMH, `@Fork` giải quyết vấn đề gì? Bỏ nó đi thì kết quả sai theo hướng nào?
13. `gc.alloc.rate.norm = 0 B/op` chứng minh điều gì? Có cách nào khác chứng minh điều đó không?
14. Clocksource là `hpet` thay vì `tsc` thì những phép đo nào bị ảnh hưởng và ảnh hưởng bao nhiêu?
15. Bạn thấy involuntary context switch cao và IPC thấp. Hai giả thuyết đầu tiên là gì và bạn phân biệt chúng bằng công cụ nào?
16. Ứng dụng chậm, thread dump cho thấy nhiều thread ở `FileOutputStream.write`. Liệt kê các cơ chế có thể và cách phân biệt.
17. Phân biệt process, thread và CPU core. Cái nào là tài nguyên thật sự có giới hạn cứng?
18. `Executors.newFixedThreadPool(1000)` trên container `limits.cpu: 2`. Có bao nhiêu task chạy đồng thời trên CPU? Liệt kê 7 khoản chi phí phải trả.
19. Vì sao tăng số thread lại làm **GC pause** dài hơn, dù heap không đổi?
20. Concurrency và parallelism khác nhau thế nào? Cái nào có trần cứng, trần đó là gì?
21. Cho service p99 = 40ms, mục tiêu 500 req/s. Tính kích thước thread pool bằng Little's Law. Nếu 90% thời gian là chờ DB thì con số đổi ra sao?
22. Vẽ chuỗi từ địa chỉ ảo tới RAM thật. Ở bước nào TLB tham gia, ở bước nào cache dữ liệu tham gia? Một truy cập có thể TLB hit mà cache miss không?
23. "Heap đầy" — kể ba nghĩa khác nhau của từ heap trong ngữ cảnh JVM, và cách chẩn đoán khác nhau ra sao.
24. Vì sao heap 31GB thường chứa được nhiều object hơn heap 33GB?
25. Java heap nằm ở vùng nào trong không gian địa chỉ? Vì sao điều đó khiến heap dump vô dụng với native memory leak?
26. Copy-on-write là gì? Vì sao `Runtime.exec()` trên Linux không chép page table của JVM theo mặc định?
27. Vì sao cộng cột RES của `top` cho mọi tiến trình có thể ra số lớn hơn RAM vật lý mà máy vẫn chạy bình thường?
28. `MappedByteBuffer` nhanh hơn `read()` nhờ cơ chế gì, và nó mang lại rủi ro gì cho GC pause?
29. Vẽ chuỗi từ `write()` của ứng dụng tới NAND. Chỉ ra hai chỗ dữ liệu "có vẻ đã ghi xong nhưng chưa an toàn".
30. `flush()` của Java, `fsync()` và write cache của ổ đĩa — ba thứ này xoá tầng buffer nào? Mất dữ liệu trong trường hợp nào?
31. Vì sao `fsync` sau khi ghi 4KB và 1MB tốn gần bằng nhau, còn 16MB thì không? Khi nào group commit làm giảm cả độ trễ, khi nào không?
32. "PostgreSQL COMMIT chậm" — liệt kê thứ tự loại trừ từ tầng ứng dụng xuống tầng thiết bị. Công cụ nào cắt đôi không gian tìm kiếm nhanh nhất?
33. Vì sao SSD doanh nghiệp đắt hơn SSD tiêu dùng cùng dung lượng nhiều lần? Điều đó ảnh hưởng gì tới `fsync`?
34. `IOPS = QD / latency`. Ổ ghi 1 triệu IOPS trên tờ rơi, latency 80µs. Một luồng đọc tuần tự từng request đạt bao nhiêu IOPS?
35. Vì sao PostgreSQL không dùng `O_DIRECT` cho data file, và điều đó ảnh hưởng thế nào tới cách đặt `memory.max` của container?
36. `full_page_writes` giải quyết vấn đề gì? Cái giá là gì và nó biểu hiện ra sao trong biểu đồ WAL?
37. Virtual thread có giúp gì cho file I/O không? Vì sao khác với socket I/O? Trên JDK 21, chờ trong `synchronized` thì chuyện gì xảy ra với carrier, và JDK 24 đổi điều gì?
38. Chỉ ra **năm** chỗ trong Tầng 0 mà Little's Law xuất hiện. Điểm chung của cả năm là gì?
39. Client báo timeout, server không có log nào cho request đó. Liệt kê các cơ chế có thể và cách phân biệt.
40. Phân biệt SYN queue và accept queue. Hai tham số nào quyết định giới hạn, cái nào thắng, và mỗi queue tràn thì kernel làm gì?
41. Nhiều `CLOSE_WAIT` nói lên điều gì? Còn nhiều `TIME_WAIT` **ở phía server** thì sao?
42. `read-timeout: 10000` đảm bảo điều gì và **không** đảm bảo điều gì? Cần thêm gì để có ràng buộc trên thật sự?
43. Vì sao `connection-request-timeout` quan trọng hơn `connect-timeout` trong việc chống cascading failure?
44. RTT 100ms, window 64KB. Throughput tối đa là bao nhiêu? Trên đường truyền 10Gbps thì bạn dùng được mấy phần trăm?
45. Giải thích stall 40ms từ Nagle + delayed ACK. Vì sao gộp write tốt hơn `TCP_NODELAY`?
46. Vì sao HTTP/2 trên mạng mất gói có thể chậm hơn HTTP/1.1? Điều đó ảnh hưởng thế nào tới `max-connections`?
47. Kết nối trong pool đã mở sẵn, nhưng request đầu tiên sau 10 phút idle vẫn chậm. Vì sao?
48. Vẽ chuỗi từ business thread xuống NIC. Connection pool giới hạn tài nguyên nào — của bạn hay của downstream?

---

## G. LỘ TRÌNH VÀ TIÊU CHÍ

### Thứ tự học đề xuất (~4-5 tuần nếu làm lab nghiêm túc)

**Tuần 1 — Phần cứng.** A1 → A6, lab 1-8.
*Mục tiêu:* đọc được assembly do `-prof perfasm` sinh ra, dùng được `perf c2c`, giải thích được `volatile` bằng store buffer chứ không bằng ẩn dụ.

**Tuần 2 — OS.** B1 → B8, lab 9-23.
*Mục tiêu:* đọc được `/proc` và `/sys` mà không tra Google, chẩn đoán được throttling trong 2 phút, có checklist môi trường mới.

**Tuần 3 — I/O.** D1 → D8, lab 24-30.
*Mục tiêu:* vẽ được chuỗi `write()` → NAND, đo được `fsync` của ổ, chẩn đoán được COMMIT chậm.

**Tuần 4 — Networking.** E1 → E8, lab 31-38.
*Mục tiêu:* chẩn đoán "client timeout, server im lặng", rà được ma trận timeout, giải thích connection pool giới hạn cái gì.

**Tuần 5 — Đo lường.** C1 → C5, lab 13 làm kỹ.
*Mục tiêu:* dựng được test harness open-loop đáng tin, viết được JMH benchmark không bị JIT lừa.

### Tiêu chí "đã chắc tầng 0"

Làm được, không cần tra cứu:

- [ ] Giải thích `volatile` bằng store buffer và fence, và nói được vì sao câu hỏi "flush cache" là câu hỏi sai
- [ ] Nhìn số liệu latency, ước lượng được nó memory-bound hay CPU-bound hay lock-bound, bằng bảng chi phí ở A6
- [ ] Trước một môi trường mới, chạy được checklist 6 lệnh bên dưới
- [ ] Nhìn một load test setup, nói ngay nó có bị coordinated omission không
- [ ] Giải thích tail amplification bằng số học và suy ra hệ quả kiến trúc
- [ ] Viết được JMH benchmark có `@Fork`, `Blackhole`, `-prof gc` và biết kết quả nào tin được, kết quả nào không
- [ ] Dùng được `perf c2c` để tìm false sharing trên code thật
- [ ] Vẽ được chuỗi Java Thread → OS Thread → scheduler → core và chỉ ra tầng nào là tài nguyên thật
- [ ] Tính được kích thước thread pool từ Little's Law thay vì đoán
- [ ] Vẽ được chuỗi địa chỉ ảo → page → TLB → page table → RAM, và tách được TLB miss với cache miss
- [ ] Phân biệt ba nghĩa của "heap" và chọn đúng công cụ chẩn đoán cho mỗi loại
- [ ] Vẽ được chuỗi `write()` → NAND và chỉ ra hai ranh giới durability
- [ ] Chạy `pg_test_fsync` và kết luận được storage có phải bottleneck không, trước khi tune DB
- [ ] Nhận ra Little's Law ở cả năm tầng: MLP, thread pool, queue depth, BDP, connection pool
- [ ] Chẩn đoán được "client timeout, server không thấy gì" trong 5 phút
- [ ] Rà được toàn bộ ma trận timeout của một HTTP client và chỉ ra cái nào đang vô hạn

### Checklist môi trường mới

```bash
# 6 lệnh, 30 giây, loại trừ phần lớn nguyên nhân hạ tầng trước khi đụng tới JVM
cat /sys/devices/system/clocksource/clocksource0/current_clocksource
cat /sys/kernel/mm/transparent_hugepage/enabled /sys/kernel/mm/transparent_hugepage/defrag
free -h | grep -i swap
cat /sys/fs/cgroup/cpu.max /sys/fs/cgroup/memory.max
java -Xlog:os+container=trace -version 2>&1 | head -30
grep -E 'compact_stall|thp_fault_fallback|pgmajfault' /proc/vmstat
```

### Tài liệu

Theo thứ tự ưu tiên:

1. **"What Every Programmer Should Know About Memory"** — Ulrich Drepper, 2007. Dài, một số chi tiết đã cũ, nhưng phần cache/coherence vẫn là tài liệu tốt nhất.
2. **"Systems Performance"** — Brendan Gregg, 2nd ed. Phần OS và USE method. Sách gối đầu giường cho khối B và C.
3. **"The Tail at Scale"** — Dean & Barroso, CACM 2013. 8 trang, bắt buộc ở mức architect.
4. **"How NOT to Measure Latency"** — Gil Tene, video ~45 phút. Coordinated omission, xem một lần là đủ hiểu.
5. **"JVM Anatomy Quarks"** — Aleksey Shipilëv. Nhiều bài thuộc đúng tầng 0-1, đặc biệt về TLAB, false sharing, `AlwaysPreTouch`.
6. **"Memory Barriers: a Hardware View for Software Hackers"** — Paul McKenney. Store buffer và invalidate queue từ góc nhìn phần cứng.

---

### Bước tiếp theo

Tầng 0 xong thì quay lại mạch JVM với nền tảng vững hơn nhiều:

| # | Chủ đề | Cần gì từ tầng 0 |
|---|---|---|
| 1 | **G1 internals** (remembered set, card table, refinement, IHOP) | TLB, cache line, MLP — để hiểu vì sao `Merge Heap Roots` đắt |
| 2 | **Barrier** (SATB vs incremental update, write barrier vs load barrier) | Store buffer và coherence từ A3/A4 |
| 3 | **Allocation path + escape analysis + object layout** | JMH và `-prof gc` từ C3 |
| 4 | **Native memory + NMT** | B1 (RSS/committed) và B5 (cgroup) |
| 5 | **DB internals** (buffer pool, WAL, checkpoint, execution plan) | Toàn bộ Phần 4 |
| 6 | **Distributed systems** (retry, idempotency, backpressure, circuit breaker) | Phần 5, đặc biệt E6-E7 |

---

[⌂ Mục lục](README.md) · [← Phần 6 — Phương pháp đo](06-phuong-phap-do.md) · [Phần 8 — Lab chạy được →](08-lab-chay-duoc.md)
