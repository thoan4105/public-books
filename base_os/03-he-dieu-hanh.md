> **Tầng 0 — Nền tảng trước JVM** · Phần 3/7
> [⌂ Mục lục](00-README.md) · [← Phần 2 — Phần cứng](02-phan-cung.md) · [Phần 4 — I/O và storage →](04-io.md)

---

# Phần 3 — Hệ điều hành

Virtual memory, stack/heap, mmap, copy-on-write, huge page, NUMA, process/thread/core, cgroup, futex, swap, clocksource. Đây là tầng giải thích được TTSP, pause vô hình, và OOMKilled.

| | |
|---|---|
| **Cần nắm trước** | Mục 0.4, 0.5 của Phần 1. Phần 2 giúp hiểu sâu hơn nhưng không bắt buộc. |
| **Thời lượng gợi ý** | ~1 tuần kèm lab 9-18. |

---

## Trong phần này

- [B1. Virtual memory: từ địa chỉ ảo tới RAM thật](#b1-virtual-memory-từ-địa-chỉ-ảo-tới-ram-thật)
- [B2. Huge pages: nơi trả giá đắt nhất nếu cấu hình sai](#b2-huge-pages-nơi-trả-giá-đắt-nhất-nếu-cấu-hình-sai)
- [B3. NUMA](#b3-numa)
- [B4. Process, thread, CPU core và scheduler](#b4-process-thread-cpu-core-và-scheduler)
- [B5. Scheduler, cgroup và CPU throttling](#b5-scheduler-cgroup-và-cpu-throttling)
- [B6. futex và tính bimodal của lock](#b6-futex-và-tính-bimodal-của-lock)
- [B7. Swap](#b7-swap)
- *(Page cache và writeback đã chuyển sang [Phần 4 — I/O](04-io.md#d2-buffered-io-page-cache-readahead-writeback))*
- [B8. Clocksource: thứ có thể làm hỏng mọi phép đo](#b8-clocksource-thứ-có-thể-làm-hỏng-mọi-phép-đo)

---

## B1. Virtual memory: từ địa chỉ ảo tới RAM thật

### Chuỗi dịch địa chỉ

Mọi lần truy cập bộ nhớ của Java đều đi qua chuỗi này:

```
Địa chỉ ảo (virtual address)        cái mà chương trình nhìn thấy
        ↓
Page (4KB, hoặc 2MB nếu huge page)  đơn vị quản lý của OS
        ↓
TLB                                 cache kết quả dịch — hit thì xong ở đây
        ↓  (miss)
Page table (4 tầng trên x86-64)     page table walk: TỚI 4 LẦN TRUY CẬP RAM
        ↓
Physical memory / page frame        RAM thật
```

Ba điểm cần nắm về chuỗi này:

**Việc dịch địa chỉ tự nó cũng tốn truy cập bộ nhớ.** Page table walk trên x86-64 phải đọc 4 tầng bảng. Đó là lý do TLB tồn tại, và là lý do TLB miss đắt hơn nhiều so với "chỉ chậm hơn một chút".

**TLB rất nhỏ so với heap.** Chi tiết ở [A2](02-phan-cung.md#a2-tổ-chức-cache): với 2000 entry × 4KB, TLB chỉ phủ ~8MB. Heap 8GB → 0,1%. Đây là lý do first-principles vì sao huge page ảnh hưởng tới GC pause.

**Hai tầng cache hoàn toàn khác nhau đang hoạt động cùng lúc**, và người mới hay nhầm:

| | Cache dữ liệu (L1/L2/L3) | TLB |
|---|---|---|
| Cache cái gì | **Nội dung** ô nhớ | **Ánh xạ** địa chỉ ảo → vật lý |
| Đơn vị | Cache line 64B | Page 4KB / 2MB |
| Miss thì làm gì | Đọc từ RAM (~80ns) | Page table walk (~4 lần đọc RAM) |
| Cải thiện bằng | Locality, cấu trúc dữ liệu liên tục | **Huge page** |

Một truy cập có thể **TLB hit + cache miss** (biết địa chỉ thật, nhưng dữ liệu không có trong cache) hoặc **TLB miss + cache hit** (dữ liệu có sẵn nhưng phải walk để biết nó ở đâu). Hai vấn đề độc lập, hai cách chữa khác nhau.

### Bốn con số không được nhầm

| Khái niệm | Nghĩa | Đo ở đâu |
|---|---|---|
| **Reserved** (virtual) | Vùng địa chỉ đã `mmap` nhưng có thể chưa có backing | `VmSize`, cột VIRT của `top` |
| **Committed** | JVM đã cam kết dùng, đã `mprotect` cho phép đọc/ghi | GC log, phần đã dùng của `Xmx` |
| **RSS** | Số page **vật lý** thực sự đang map | `VmRSS`, cột RES |
| **Touched** | Page đã bị chạm ít nhất một lần | Xấp xỉ RSS |

JVM khởi động: `mmap` toàn bộ `Xmx` dưới dạng reserved. `VmSize` có thể là 10GB dù `Xmx=2g`, do còn metaspace, code cache, stack, GC structure, direct buffer.

> **Cột VIRT của `top` gần như vô dụng để phán đoán bộ nhớ của JVM.** Nếu ai đó báo cáo "JVM ăn 12GB" mà dựa vào VIRT, hãy hỏi lại.

Con số kernel quan tâm khi quyết định OOMKill là **RSS** — chính xác hơn: `memory.current` của cgroup, gồm RSS + page cache thuộc cgroup + kernel memory.

### Bản đồ không gian địa chỉ của một tiến trình JVM

Không gian địa chỉ ảo 64-bit không phải một khối đồng nhất. Nó gồm nhiều vùng có tính chất khác hẳn nhau:

```
địa chỉ cao
┌──────────────────────────────┐
│ Kernel space                 │  không truy cập được từ user
├──────────────────────────────┤
│ Stack (mỗi thread một cái)   │  mọc XUỐNG, -Xss mặc định 1MB
│         ↓                    │
│                              │
│                              │  ← khoảng trống
│         ↑                    │
│ mmap region                  │  ← PHẦN LỚN BỘ NHỚ JVM Ở ĐÂY
│   ├ Java heap (anonymous)    │     -Xmx
│   ├ Metaspace                │
│   ├ Code cache (JIT)         │
│   ├ GC structures            │     card table, remset, bitmap
│   ├ Direct/Mapped ByteBuffer │
│   ├ Thread stacks            │
│   └ .so đã load (file-backed)│     libjvm.so, libc, JNI lib
├──────────────────────────────┤
│ Native heap (brk/malloc)     │  glibc malloc — mọc LÊN
│         ↑                    │
├──────────────────────────────┤
│ BSS / Data / Text            │  binary của chính tiến trình
└──────────────────────────────┘
địa chỉ thấp
```

Ba điều rút ra:

**"Heap" là từ đồng âm nguy hiểm.** *Java heap* là một vùng anonymous mmap do JVM tự quản lý và tự GC. *Native heap* (còn gọi C heap) là vùng do `malloc` của glibc quản lý, JVM không biết gì về nó. Khi ai đó nói "heap đầy", phải hỏi lại là heap nào — cách chẩn đoán hoàn toàn khác nhau.

**Java heap không nằm ở vùng "heap" của OS.** Nó là `mmap` anonymous, không phải `brk`. Đây là lý do `-Xmx` lớn không làm `brk` tăng, và là lý do heap dump vô dụng khi vấn đề nằm ở native heap.

**Compressed oops cần heap nằm dưới ngưỡng địa chỉ nhất định.** JVM cố `mmap` heap ở vùng địa chỉ thấp để dùng tham chiếu 32-bit (nhân 8 nhờ alignment → phủ được 32GB). Vượt ~32GB thì mất compressed oops, mọi tham chiếu thành 8 byte, footprint tăng ~20-50%. **Heap 31GB thường dùng được nhiều object hơn heap 33GB** — một trong những nghịch lý dễ nhớ nhất của JVM tuning.

### Stack và Heap: khác nhau ở tầng phần cứng

Hai vùng này khác nhau nhiều hơn "cái tự động, cái thủ công":

| | Stack | Java heap |
|---|---|---|
| Cấp phát | Dịch con trỏ stack, ~0 chi phí | TLAB bump pointer (rẻ) hoặc slow path |
| Giải phóng | Tự động khi return, ~0 chi phí | **GC** — chi phí trả sau, không tất định |
| Phạm vi | **Riêng từng thread** | **Dùng chung mọi thread** |
| Cache coherence | Không có traffic — không ai khác chạm | Có RFO, HITM, false sharing |
| Nhiệt độ cache | **Luôn nóng** — đỉnh stack gần như luôn trong L1 | Lạnh, phân tán |
| Locality | Rất tốt, tuần tự | Tuỳ cấu trúc dữ liệu |
| Kích thước | Nhỏ (1MB), tràn thì `StackOverflowError` | Lớn (GB) |

> **Đây là lý do escape analysis + scalar replacement là tối ưu mạnh đến vậy.** Nó không chỉ "tiết kiệm một lần cấp phát". Nó chuyển dữ liệu từ vùng dùng chung, lạnh, phải GC sang vùng riêng thread, nóng sẵn trong L1, giải phóng miễn phí — hoặc thậm chí thẳng vào thanh ghi, không chạm bộ nhớ lần nào. Kiểm chứng bằng JMH `-prof gc`: `gc.alloc.rate.norm = 0 B/op`.

### mmap: bốn tổ hợp cần phân biệt

`mmap` ánh xạ một vùng địa chỉ ảo tới một nguồn. Hai trục lựa chọn tạo thành bốn tổ hợp, và JVM dùng cả bốn:

| | **Anonymous** (không gắn file) | **File-backed** (gắn file) |
|---|---|---|
| **MAP_PRIVATE** | Java heap, metaspace, thread stack, DirectByteBuffer | Thư viện `.so`, **CDS archive** — chia sẻ vật lý, ghi thì COW |
| **MAP_SHARED** | Chia sẻ giữa tiến trình cha-con sau `fork` | `MappedByteBuffer` với `FileChannel.MapMode.READ_WRITE` |

Bốn tính chất cần nhớ:

**`mmap` không cấp RAM.** Nó chỉ đăng ký một vùng địa chỉ và ghi nhận "nếu ai chạm vào đây thì lấy dữ liệu từ nguồn này". RAM chỉ được cấp lúc page fault đầu tiên. Đây là lý do JVM `mmap` được cả `Xmx` ngay lúc khởi động mà máy không hết RAM.

**File-backed mapping dùng chung page cache.** 50 JVM trên cùng một máy load cùng `libjvm.so` chỉ tốn **một** bản trong RAM. Đây cũng là cơ chế của **CDS (Class Data Sharing)**: archive được map `MAP_PRIVATE` file-backed, nhiều JVM chia sẻ cùng page vật lý cho metadata class, chỉ khi JVM nào ghi vào mới tách bản riêng.

**`MappedByteBuffer` là file-backed mapping.** Đọc file qua `read()` phải copy từ page cache sang buffer của bạn; qua `mmap` thì không copy lần nào. Đây là gốc của "zero-copy" mà Kafka hay được nhắc tới.
*Hai cái bẫy:* (1) truy cập vào page chưa nạp gây **major page fault** — nếu xảy ra trong lúc GC đang STW thì pause nổ; (2) không có cách unmap tất định trước Java 21 (`FileChannel.map` cũ chỉ giải phóng khi `Cleaner` chạy), nên file bị giữ và địa chỉ ảo bị chiếm lâu hơn dự kiến. Từ Java 21 dùng `Arena` của FFM API để kiểm soát vòng đời.

**Overcommit.** Linux mặc định (`vm.overcommit_memory=0`) cho phép hứa nhiều RAM hơn thực có, vì phần lớn chương trình không chạm hết chỗ đã xin. JVM khai thác điều này để reserve `Xmx`. Nhưng trong container có `memory.max`, lời hứa đó không cứu bạn: chạm tới đâu tính tới đó, vượt là OOMKilled.

### Copy-on-write (COW)

Cơ chế: khi cần "sao chép" một vùng nhớ, kernel **không copy gì cả**. Nó chỉ tạo thêm một bản ánh xạ trỏ vào cùng page vật lý, đánh dấu read-only cả hai bên. Chỉ khi một bên **ghi**, page fault mới kích hoạt và kernel copy đúng page đó ra.

```
fork()
  ↓
Page table của con trỏ vào CÙNG page vật lý với cha
  ↓
Cả hai đánh dấu read-only
  ↓
Con ghi vào một page  →  page fault  →  kernel copy RIÊNG page đó
  ↓
Chỉ page bị ghi mới tốn RAM thật
```

Ba chỗ COW ảnh hưởng trực tiếp tới JVM:

**1. `Runtime.exec()` / `ProcessBuilder` trên JVM heap lớn** — ca production đáng nhớ nhất.
Cách cũ (`fork()` + `exec()`): kernel phải **sao chép toàn bộ page table** của JVM. Với heap 30GB, page table có thể tới hàng chục MB, và việc copy nó tốn hàng trăm ms — trong lúc đó JVM đứng im. Tệ hơn: với `vm.overcommit_memory=2`, kernel có thể **từ chối** `fork()` vì trên lý thuyết cần gấp đôi bộ nhớ, dù thực tế COW sẽ không dùng tới.
JDK 13+ đổi mặc định `jdk.lang.Process.launchMechanism` sang **`POSIX_SPAWN`**, dùng `posix_spawn()` — tránh sao chép page table hoàn toàn. Nếu bạn còn chạy JDK cũ và thấy pause lạ mỗi khi app gọi lệnh ngoài, đây là chỗ cần nhìn.

**2. CDS (Class Data Sharing)** — COW dùng đúng chỗ. Archive metadata class được map `MAP_PRIVATE` file-backed; nhiều JVM trên cùng máy chia sẻ page vật lý, chỉ tách bản khi ghi. Giảm cả startup time lẫn RSS tổng.

**3. `AlwaysPreTouch` và COW triệt tiêu nhau.** Pretouch chạm mọi page → mọi page đều thành riêng, RSS đầy ngay. Đó là chủ ý (đổi lấy latency ổn định), nhưng nghĩa là bạn từ bỏ mọi lợi ích chia sẻ trang. Trong K8s với `requests == limits` thì bạn vốn đã từ bỏ rồi, nên không mất gì thêm.

> **Hệ quả chẩn đoán:** vì COW và page cache dùng chung, **tổng RSS của mọi tiến trình có thể lớn hơn RAM vật lý** mà máy vẫn bình thường. Cộng cột RES của `top` lại để tính "máy đang dùng bao nhiêu RAM" là sai. Dùng `free -h`, hoặc `PSS` (Proportional Set Size) trong `/proc/<pid>/smaps_rollup` — PSS chia đều page dùng chung cho các tiến trình đang dùng nó.

### Demand paging và `AlwaysPreTouch`

Page được cấp phát vật lý ở lần **chạm đầu tiên** (minor page fault → kernel cấp page, zero nó, map vào). Chi phí ~1µs mỗi page. Heap 4GB = 1 triệu page 4KB = **~1 giây** phân tán rải rác trong giai đoạn warmup, xuất hiện dưới dạng latency spike ngẫu nhiên không giải thích được.

`-XX:+AlwaysPreTouch` chạm mọi page lúc khởi động, dồn toàn bộ chi phí vào startup.

| | Bật `AlwaysPreTouch` | Tắt |
|---|---|---|
| Latency lúc warmup | Ổn định từ request đầu | Spike rải rác vài phút đầu |
| Startup time | Chậm hơn (giây tới phút với heap lớn) | Nhanh |
| RSS | Đầy `Xmx` ngay từ t=0 | Tăng dần |
| Overcommit / density / COW | Mất khả năng | Tận dụng được |
| Tương tác NUMA | Cần pretouch song song, nếu không cả heap dồn về một node | - |

> **Chính kiến:** trong K8s với `requests.memory == limits.memory` (mà bạn nên làm với JVM), khả năng overcommit vốn đã bị bỏ đi rồi. Lúc đó `AlwaysPreTouch` gần như miễn phí và rõ ràng đúng. Chỉ startup time là cái giá, và HotSpot đã pretouch song song từ khoảng JDK 14 (`-XX:PreTouchParallelChunkSize`) nên chi phí này giảm nhiều. Tôi bật mặc định cho service latency-sensitive.

---

## B2. Huge pages: nơi trả giá đắt nhất nếu cấu hình sai

### Ba chế độ và ma trận cấu hình

```bash
cat /sys/kernel/mm/transparent_hugepage/enabled   # always | madvise | never
cat /sys/kernel/mm/transparent_hugepage/defrag    # always | defer | madvise | defer+madvise | never
```

| `enabled` | `defrag` | Hành vi | Đánh giá |
|---|---|---|---|
| always | always | Mọi allocation lớn cố lấy huge page, **compaction đồng bộ trong page fault handler** | **Nguy hiểm nhất.** Stall 100ms-vài giây, hoàn toàn vô hình với JVM |
| always | defer | Lấy được thì lấy, không thì đánh thức kswapd/kcompactd rồi dùng page thường | Chấp nhận được |
| madvise | defer+madvise | Chỉ vùng được `madvise(MADV_HUGEPAGE)` mới lấy huge page và mới compact đồng bộ | **Mặc định tốt** |
| never | - | Không huge page | An toàn, mất lợi ích TLB |

**Cơ chế của thảm hoạ `always/always`:** một Java thread bình thường gọi `new byte[...]`, chạm page mới, rơi vào page fault handler. Kernel thấy `defrag=always`, cố tìm 2MB liên tục. Không có → chạy **compaction đồng bộ**, di chuyển page khắp hệ thống để gom vùng liên tục. Thread đứng im trong syscall. GC log không biết gì. Safepoint log chỉ thấy TTSP tăng nếu vô tình có safepoint lúc đó.

Sau vài ngày uptime, memory fragmentation tăng, xác suất phải compact tăng, nên **triệu chứng xuất hiện dần theo thời gian sống của pod** và biến mất sau restart. Rất dễ bị chẩn đoán nhầm thành memory leak.

### Ba lựa chọn cho JVM

| Phương án | Cách bật | Ưu | Nhược |
|---|---|---|---|
| THP `madvise` + JVM opt-in | THP=madvise, `-XX:+UseTransparentHugePages` | Không cần cấu hình node đặc biệt, JVM chủ động madvise vùng heap | Vẫn có thể compaction đồng bộ trên vùng madvise; khugepaged chạy nền |
| **hugetlbfs (explicit)** | `vm.nr_hugepages` lúc boot, `-XX:+UseLargePages`, K8s `hugepages-2Mi` | **Không fragmentation, không compaction, không swap.** Xác định được | Nặng về vận hành: reserve lúc boot, memory bị khoá cứng, K8s cần cấu hình node |
| THP `never` | - | Đơn giản, an toàn | Mất lợi ích TLB, GC phase quét heap chậm hơn |

> **Chính kiến:** nếu bạn kiểm soát được node (bare metal, node pool riêng) và chạy JVM heap lớn latency-sensitive, hugetlbfs là câu trả lời đúng. Nếu chạy trên node dùng chung, `THP=madvise` + `UseTransparentHugePages` + `AlwaysPreTouch` là điểm cân bằng hợp lý. `THP=always` với `defrag=always` là thứ tôi luôn kiểm tra **đầu tiên** khi gặp pause không giải thích được.

### Đo

```bash
# Có đang stall vì compaction không (xem delta trước/sau sự cố)
grep -E 'compact_stall|compact_fail|thp_fault_fallback' /proc/vmstat

# JVM có thực sự lấy được huge page không
grep -E 'AnonHugePages|Rss' /proc/<pid>/smaps_rollup

# Xem hugetlbfs
cat /proc/meminfo | grep -i huge
```

Nếu `thp_fault_fallback` cao, JVM đang xin huge page mà không được — tức là bạn đang trả chi phí tìm kiếm mà không nhận được lợi ích.

---

## B3. NUMA

### Cơ chế

Hai socket, mỗi socket có memory controller riêng. Truy cập memory của socket kia đi qua interconnect (UPI/Infinity Fabric): latency +50-70%, bandwidth thấp hơn.

**First-touch policy:** page vật lý được cấp trên node của thread **chạm đầu tiên**, không phải node của thread `malloc`.

Bẫy trực tiếp: `AlwaysPreTouch` bằng một thread duy nhất sẽ đặt **toàn bộ heap lên một node**. Sau đó mọi thread trên node kia trả remote latency cho mọi truy cập. HotSpot pretouch song song từ JDK 14 giải quyết phần lớn chuyện này, nhưng đáng kiểm tra.

### Trong Java

`-XX:+UseNUMA` (Parallel GC, G1): chia eden theo node, thread allocate vào phần eden của node mình.
`-XX:+UseNUMAInterleaving` cho old gen.

### Đánh giá thực tế

| Ngữ cảnh | NUMA quan trọng? |
|---|---|
| Microservice trong container, `limits.cpu` ≤ số core một socket, heap < 8GB | Thứ yếu. Thường container bị pin trong một node sẵn |
| JVM heap lớn (Kafka, Cassandra, ES, Solr) trên máy 2-4 socket | **Rất quan trọng.** Có thể 20-40% throughput |
| Batch/analytics chiếm cả máy | Quan trọng |

```bash
numactl --hardware              # topology + distance matrix
numastat -p <pid>               # phân bố page theo node
cat /proc/<pid>/numa_maps
```

> Không đáng đầu tư nhiều thời gian vào NUMA nếu bạn chủ yếu chạy microservice container hoá. Nhưng cần biết nó tồn tại để không bị bất ngờ khi chuyển sang workload heap lớn.

---

## B4. Process, thread, CPU core và scheduler

### Ba thứ khác nhau, thường bị gộp làm một

| | Là gì | Ai tạo | Số lượng điển hình |
|---|---|---|---|
| **Process** | Một không gian địa chỉ ảo | OS | 1 JVM = 1 process |
| **Thread** | Một dòng thực thi, có stack riêng, dùng chung bộ nhớ của process | OS (theo yêu cầu của app) | Hàng trăm tới hàng nghìn |
| **CPU core** | Phần cứng thật sự thực thi lệnh | Nhà sản xuất chip | **Cố định.** 8, 16, 64... |

Điểm mấu chốt: **số thread bạn tạo không liên quan gì tới số core bạn có.** Bạn có thể tạo 10.000 thread trên máy 4 core — OS sẽ nhận hết, và vẫn chỉ có 4 thread chạy thật tại bất kỳ khoảnh khắc nào.

### Chuỗi ánh xạ

```
Java Thread          new Thread() / ExecutorService
      ↓              (ánh xạ 1:1 — platform thread)
OS Thread            kernel task, có stack riêng, có PID phụ
      ↓              (scheduler quyết định ai chạy, khi nào)
CPU scheduling       runqueue, time slice, preemption, cgroup quota
      ↓
CPU core             nơi lệnh thực sự chạy — SỐ LƯỢNG CỐ ĐỊNH
```

Bốn tầng, và **chỉ tầng cuối là tài nguyên thật**. Ba tầng trên đều là trừu tượng có thể tạo ra vô hạn.

Vài điểm cần nắm chắc về chuỗi này:

**Java `Thread` (platform thread) ánh xạ 1:1 với OS thread.** Từ Java 1.3 trở đi HotSpot bỏ mô hình green thread. `new Thread().start()` gọi `pthread_create` → syscall `clone()` → kernel tạo một task thật. Tốn ~50-100µs và ~1MB địa chỉ ảo. Đây là lý do người ta phải dùng thread pool: tạo thread không hề rẻ.

**Virtual thread (Loom, JDK 21+) phá vỡ mắt xích thứ nhất**, chuyển sang M:N — nhiều virtual thread ánh xạ lên ít carrier thread. Ba tầng dưới **không đổi**. Đây chính là lý do Loom bỏ được giới hạn *số thread* nhưng không bỏ được giới hạn *số core*. (Chi tiết ở tầng 1.)

**Scheduler chỉ xếp lịch cho thread ở trạng thái runnable.** Thread đang chờ I/O hay chờ lock nằm ngoài runqueue, không tốn gì của scheduler ngoài bộ nhớ. Đây là lý do 1000 thread chờ I/O ít hại hơn 100 thread cùng tính toán.

### Vì sao `newFixedThreadPool(1000)` không chạy 1000 task đồng thời trên CPU

```java
ExecutorService pool = Executors.newFixedThreadPool(1000);
```

Câu này tạo ra **1000 OS thread**. Nó **không** tạo ra 1000 đơn vị năng lực tính toán. Trên máy 8 core (hoặc container `limits.cpu: 2`), tại bất kỳ khoảnh khắc nào vẫn chỉ có 8 (hoặc 2) thread thực sự chạy. 992 thread còn lại hoặc đang chờ, hoặc đang xếp hàng trong runqueue.

Đây chính là phân biệt **concurrency vs parallelism**: bạn có concurrency 1000, parallelism vẫn bằng số core.

Điều gì thực sự xảy ra, tuỳ loại workload:

| Loại workload | Kết quả với 1000 thread trên 8 core |
|---|---|
| **CPU-bound** | Throughput **không tăng**, thường **giảm**. Mỗi task bị chia lát thời gian, thời gian hoàn thành từng task dài ra ~125 lần, cộng thêm chi phí context switch và cache bị đá qua đá lại |
| **I/O-bound** | Có ích — thread chờ I/O không chiếm CPU. Nhưng trần thật thường nằm ở **tài nguyên phía sau** (connection pool DB 20 kết nối, rate limit của downstream), không phải ở số thread |
| **Hỗn hợp** | Phần I/O được lợi, phần CPU bị hại. Thường nên tách thành hai pool riêng |

Bảy khoản chi phí phải trả cho 1000 thread:

| Chi phí | Cơ chế |
|---|---|
| Địa chỉ ảo | 1000 × `-Xss` (mặc định 1MB) = **1GB reserve** |
| RSS | Vài chục KB mỗi stack đã chạm → hàng trăm MB thật |
| **GC pause** | **Stack của mọi thread là GC root.** GC phải quét hết tại mỗi STW → pause dài hơn |
| **TTSP** | Safepoint chờ **thread cuối cùng** dừng. Càng nhiều thread, xác suất có một thread chậm càng cao |
| Context switch | Mỗi lần 2-5µs, cộng chi phí ẩn do cache và TLB lạnh |
| Cache pollution | 1000 working set thay nhau đá nhau ra khỏi L2/L3 |
| Thread dump / APM | `GetAllStackTraces` là O(số thread) và chạy **trong safepoint**. 4000 thread + agent sample mỗi 10s = thảm hoạ |

Ba khoản in đậm là chỗ số thread biến thành **latency**, không chỉ thành bộ nhớ. Đây là lý do "thread nhiều thì cùng lắm tốn RAM" là nhận định sai.

### Chọn kích thước pool: Little's Law lần thứ hai

Little's Law ở [mục A1](02-phan-cung.md#a1-memory-wall-và-littles-law-cho-bộ-nhớ) dùng cho truy cập bộ nhớ. Nó áp dụng y hệt cho thread pool:

```
Số thread cần = Throughput mục tiêu × Thời gian xử lý mỗi task

Ví dụ: 500 req/s × 40ms/req = 20 thread
```

Hoặc theo công thức của Brian Goetz, tương đương:

```
N = N_core × U × (1 + W/C)

N_core : số core KHẢ DỤNG (theo cgroup quota, không phải theo /proc/cpuinfo)
U      : mức sử dụng CPU mong muốn (0.7-0.8)
W/C    : tỉ lệ thời gian chờ / thời gian tính
```

- **CPU-bound thuần** (`W/C = 0`) → `N ≈ số core`. Thêm nữa chỉ có hại.
- **Chờ 90%, tính 10%** (`W/C = 9`) → `N ≈ 10 × số core`.

> **Chính kiến:** kích thước thread pool nên được hiểu là **cơ chế backpressure**, không phải núm vặn throughput. Pool nhỏ + bounded queue làm hệ thống **từ chối sớm và rõ ràng** khi quá tải. Pool 1000 + unbounded queue biến quá tải thành một hàng đợi vô hình dài dần, latency tăng không giới hạn, và cuối cùng là OOM — hỏng theo cách khó chẩn đoán hơn nhiều.

Ba lỗi liên quan hay gặp:

1. **`newFixedThreadPool(N)` dùng `LinkedBlockingQueue` không giới hạn.** Task dồn vô hạn trong bộ nhớ, không bao giờ bị từ chối. Nên dùng `ThreadPoolExecutor` với `ArrayBlockingQueue` và `RejectedExecutionHandler` rõ ràng.
2. **Tính `N_core` từ `Runtime.availableProcessors()` mà không kiểm tra cgroup.** Xem tiếp mục B5.
3. **Submit task vào chính pool đang chạy rồi chờ kết quả.** Nếu pool cạn thread, deadlock — mọi thread đều đang chờ task mà không còn ai chạy được task đó.

---

## B5. Scheduler, cgroup và CPU throttling

### CFS/EEVDF và bandwidth control

Linux < 6.6 dùng CFS, từ 6.6 dùng EEVDF. Cả hai thực thi bandwidth control giống nhau qua cgroup:

```
cgroup v2: cpu.max = "<quota> <period>"    # ví dụ "200000 100000"
cgroup v1: cpu.cfs_quota_us / cpu.cfs_period_us
```

Period mặc định **100ms**. `limits.cpu: 2` nghĩa là: mỗi 100ms, tất cả thread trong cgroup được dùng tổng cộng 200ms CPU-time. Hết quota → **toàn bộ cgroup bị đóng băng cho tới đầu period sau.**

### Số học của thảm hoạ

Node 64 core. Pod đặt `limits.cpu: 2`. JVM không được cấu hình `ActiveProcessorCount`:

```
JVM thấy 64 core
→ ParallelGCThreads ≈ 5 + (64-8)*5/8 ≈ 43
→ ForkJoinPool.commonPool ≈ 63 thread
→ Netty EventLoop ≈ 128
```

Một young GC với 43 worker chạy 10ms wall-clock đốt **430ms CPU-time**. Quota chỉ có 200ms/period.

Hệ quả: GC chưa xong đã hết quota, cgroup bị freeze, GC tiếp tục ở period sau. Một GC "10ms" trở thành **200ms+ wall clock**, và trong suốt thời gian đó mọi thread khác cũng đóng băng.

### Chẩn đoán

```bash
# cgroup v2
cat /sys/fs/cgroup/cpu.stat
# nr_periods, nr_throttled, throttled_usec

# Tỉ lệ throttle
awk '/nr_periods/{p=$2} /nr_throttled/{t=$2} END{print t/p*100 "%"}' \
    /sys/fs/cgroup/cpu.stat
```

Bất kỳ giá trị nào **trên 1%** đã đáng điều tra với service latency-sensitive. Trên 5% là bệnh.

### JVM thấy gì

```bash
java -Xlog:os+container=trace -version
```

Lệnh này in ra chính xác JVM đọc được gì từ cgroup. Chạy nó **trong container thật**, không phải trên laptop. Đây là bước đầu tiên khi debug bất kỳ vấn đề CPU/memory nào trong container.

> Cách JVM suy ra số CPU từ `cpu.shares`/`cpu.weight` (khi chỉ có requests mà không có limits) đã thay đổi qua các bản JDK, và có `-XX:+PreferContainerQuotaForCPUCount`. Đừng suy đoán: chạy lệnh trên và đọc kết quả.

### Ba hướng xử lý, kèm trade-off

| Hướng | Cơ chế | Trade-off |
|---|---|---|
| Đặt `-XX:ActiveProcessorCount=N` khớp quota | JVM sizing đúng mọi thread pool nội bộ | Phải giữ đồng bộ với manifest. Nên sinh từ downward API |
| Giảm period xuống 10-20ms | Stall tối đa ngắn hơn 5-10× | Overhead scheduler cao hơn; cần quyền sửa kubelet |
| **Bỏ `limits.cpu`, chỉ giữ `requests`** | Không bao giờ throttle, dùng CPU nhàn rỗi | Noisy neighbor; mất tính tất định về capacity |

> **Chính kiến (điểm còn tranh cãi trong ngành):** với service latency-sensitive, tôi nghiêng về **bỏ CPU limit, giữ CPU request đủ lớn**. Lập luận: CFS shares đã đảm bảo công bằng khi máy bận; limit chỉ thêm một cơ chế phạt phi tuyến khi máy đang rảnh. Phía phản đối lập luận rằng không có limit thì không tái lập được hành vi giữa các môi trường và một pod xấu có thể ảnh hưởng cả node. Cả hai đều có lý; điều quan trọng là bạn quyết định **có ý thức** chứ không để mặc default của template.
>
> Với memory thì ngược lại: **luôn đặt `limits.memory == requests.memory`** và cấu hình `-XX:MaxRAMPercentage` bên trong. Memory không co giãn được như CPU.

### Context switch như tín hiệu

```bash
pidstat -w -p <pid> 1
grep ctxt_switches /proc/<pid>/status
```

- **Voluntary**: thread tự block (I/O, park, futex wait). Cao = nhiều blocking, có thể bình thường.
- **Involuntary**: bị scheduler cướp CPU. Cao = quá nhiều runnable thread hoặc bị throttle.

Involuntary cao với số thread thấp là dấu hiệu throttling khá tin cậy.

---

## B6. futex và tính bimodal của lock

### Fast path và slow path

```
Uncontended:
  CAS trong userspace → thành công → xong. ~20ns, KHÔNG có syscall.

Contended:
  CAS thất bại
  → spin một lúc (adaptive spinning, JVM tự chỉnh theo lịch sử)
  → vẫn thất bại → futex(FUTEX_WAIT) syscall
  → thread rời runqueue
  ...
  → chủ lock thả: futex(FUTEX_WAKE)
  → thread vào runqueue, chờ scheduler
  → được schedule: cache đã lạnh, TLB đã lạnh
  Tổng: 2-50µs
```

Chênh lệch 100-1000 lần. **Chi phí lock là bimodal, không tuyến tính theo contention.** Đây là lý do biểu đồ throughput theo số thread của code có lock thường có dạng "cliff": ổn định rồi sụp đột ngột, chứ không suy giảm mượt.

Đây cũng là lý do JVM spin trước khi park: nếu critical section ngắn hơn chi phí park+unpark, spin luôn thắng. Và là lý do **critical section ngắn quan trọng hơn số lượng critical section**.

### Đo

```bash
# Thread chờ off-CPU bao lâu và vì sao (bcc/bpftrace)
offcputime-bpfcc -p <pid> -f 30 > out.stack
runqlat-bpfcc 10 1          # scheduler latency: từ runnable đến chạy
```

Ở tầng JVM: async-profiler `-e lock`; JFR `jdk.JavaMonitorEnter`, `jdk.ThreadPark`.

`runqlat` đặc biệt hữu ích: nó cho biết sau khi thread được đánh thức, nó phải chờ scheduler bao lâu. Nếu p99 của runqlat là 50ms, bạn đang thiếu CPU hoặc đang bị throttle, và **mọi tối ưu lock đều vô nghĩa**.

---

> **Page cache, dirty page và writeback** đã chuyển sang [Phần 4 — I/O](04-io.md#d2-buffered-io-page-cache-readahead-writeback), nơi chúng nằm đúng ngữ cảnh.

---

## B7. Swap

Với JVM, swap không phải "chậm hơn một chút", mà là **hỏng hẳn**. Lý do: GC **quét toàn bộ live set**. Nếu 5% heap bị swap out, GC phải fault chúng vào trong lúc đang STW. 100MB từ SSD ở ~500MB/s là **200ms cộng thẳng vào pause**. Từ HDD thì tính bằng giây.

```bash
vmstat 1                          # cột si/so phải là 0
grep VmSwap /proc/<pid>/status    # phải là 0 kB
sysctl vm.swappiness              # đặt 1 hoặc 0
```

K8s mặc định tắt swap (kubelet từ chối start nếu có swap, trừ khi bật `NodeSwap` feature gate). Với JVM, nên giữ nguyên trạng thái tắt.

---

## B8. Clocksource: thứ có thể làm hỏng mọi phép đo

Mục ngắn nhất nhưng có tỉ lệ giá trị/độ dài cao nhất trong tầng 0.

`System.nanoTime()` → `clock_gettime(CLOCK_MONOTONIC)`.

- Clocksource là **TSC** → xử lý trong **vDSO**, hoàn toàn ở userspace, **~20-25ns**
- Clocksource là `xen`, `hpet`, `acpi_pm` → trở thành **syscall thật**, **~500-2000ns**

Chênh lệch 50-100 lần. Hệ quả dây chuyền:

- Mọi timer instrumentation (Micrometer `@Timed`, tracing span) đắt gấp 50 lần
- JFR và profiler chậm hẳn, và bản thân chúng làm nhiễu thứ chúng đo
- Vòng lặp benchmark đo `nanoTime` mỗi iteration đo chủ yếu chính `nanoTime`
- Canary thread (stall detector) cũng bị nhiễu

```bash
cat /sys/devices/system/clocksource/clocksource0/current_clocksource
cat /sys/devices/system/clocksource/clocksource0/available_clocksource
```

Kỳ vọng thấy `tsc`. Nếu thấy `xen` hoặc `hpet` trên VM, hãy điều tra **trước khi tin bất kỳ con số latency nào**. Trên một số hypervisor cũ hoặc cấu hình migration, TSC bị vô hiệu vì lý do đồng bộ.

Kiểm chứng nhanh bằng JMH:

```java
@Benchmark public long nanoTime() { return System.nanoTime(); }
```

Kỳ vọng 20-30ns/op. Nếu thấy 1000ns/op, bạn có vấn đề clocksource.

---

---

[⌂ Mục lục](00-README.md) · [← Phần 2 — Phần cứng](02-phan-cung.md) · [Phần 4 — I/O và storage →](04-io.md)
