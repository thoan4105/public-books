> **Tầng 0 — Nền tảng trước JVM** · Phần 3/8
> [⌂ Mục lục](README.md) · [← Phần 2 — Phần cứng](02-phan-cung.md) · [Phần 4 — I/O và storage →](04-io.md)

---

# Phần 3 — Hệ điều hành

Virtual memory, stack/heap, mmap, copy-on-write, huge page, NUMA, process/thread/core, cgroup, futex, swap, clocksource. Đây là tầng giải thích được TTSP, pause vô hình, và OOMKilled.

| | |
|---|---|
| **Cần nắm trước** | Mục 0.4, 0.5 của Phần 1. Phần 2 giúp hiểu sâu hơn nhưng không bắt buộc. |
| **Thời lượng gợi ý** | ~1 tuần kèm lab 9-18. |

!!! info "Phiên bản"
    Đối chiếu với JDK 21, tài liệu kernel Linux nhánh chính (cgroup v2) và Kubernetes, tháng 12/2026.
    Các con số ns, µs, ms không kèm nguồn trong bài là bậc độ lớn để ước lượng, không phải cam kết. Số đo thật ở [Phần 8](08-lab-chay-duoc.md).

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
- [Case production](#case-production)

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

Trong container, con số quyết định là **`memory.current` của cgroup**: RSS, page cache thuộc cgroup và kernel memory. Khi chạm `memory.max`, kernel thu hồi trước (page cache sạch bỏ được ngay); chỉ khi **không giảm được nữa** mới gọi OOM killer. Vì heap Java không thu hồi được kiểu đó, RSS vẫn là phần đáng lo nhất.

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
| **MAP_PRIVATE** | Java heap, metaspace, thread stack; cả vùng lớn do `malloc` xin (nơi `DirectByteBuffer` nằm) | Thư viện `.so`, **CDS archive** — chia sẻ vật lý, ghi thì COW |
| **MAP_SHARED** | Chia sẻ giữa tiến trình cha-con sau `fork` | `MappedByteBuffer` với `FileChannel.MapMode.READ_WRITE` |

Bốn tính chất cần nhớ:

**`mmap` không cấp RAM.** Nó chỉ đăng ký một vùng địa chỉ và ghi nhận "nếu ai chạm vào đây thì lấy dữ liệu từ nguồn này". RAM chỉ được cấp lúc page fault đầu tiên. Đây là lý do JVM `mmap` được cả `Xmx` ngay lúc khởi động mà máy không hết RAM.

**File-backed mapping dùng chung page cache.** 50 JVM trên cùng một máy load cùng `libjvm.so` chỉ tốn **một** bản trong RAM. Đây cũng là cơ chế của **CDS (Class Data Sharing)**: archive được map `MAP_PRIVATE` file-backed, nhiều JVM chia sẻ cùng page vật lý cho metadata class, chỉ khi JVM nào ghi vào mới tách bản riêng.

**`MappedByteBuffer` là file-backed mapping.** Đọc file qua `read()` phải copy từ page cache sang buffer của bạn; qua `mmap` thì không copy lần nào. Đây là một dạng "zero-copy". Thứ Kafka dùng để gửi log cho consumer là dạng khác, `sendfile`; xem [Phần 4](04-io.md#d7-phía-java).
*Hai cái bẫy:* (1) truy cập vào page chưa nạp gây **major page fault** — nếu xảy ra trong lúc GC đang STW thì pause nổ; (2) `FileChannel.map` kiểu cũ chỉ giải phóng khi `Cleaner` chạy, nên file bị giữ và địa chỉ ảo bị chiếm lâu hơn dự kiến. Muốn unmap đúng lúc thì dùng `Arena` của FFM API, chính thức từ **JDK 22** (JEP 454); ở JDK 21 nó còn là preview.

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

**1. `Runtime.exec()` / `ProcessBuilder` trên JVM heap lớn.**
`fork()` thuần phải sao chép page table của JVM; heap càng lớn thì bảng càng lớn. Với `vm.overcommit_memory=2`, kernel còn có thể từ chối `fork()` vì trên lý thuyết cần gấp đôi bộ nhớ.
Nhưng JDK trên Linux **không** dùng cách này theo mặc định. JDK 11 mặc định là `VFORK`, dùng chung không gian địa chỉ với cha nên không chép page table. Từ JDK 13 mặc định là `POSIX_SPAWN`, và `VFORK` đã bị bỏ khỏi nhánh chính của OpenJDK. Bạn chỉ gặp chi phí chép page table nếu ai đó đặt `-Djdk.lang.Process.launchMechanism=FORK`. Hãy tìm cờ này trước khi đổ lỗi cho `exec`.

**2. CDS (Class Data Sharing)** — COW dùng đúng chỗ. Archive metadata class được map `MAP_PRIVATE` file-backed; nhiều JVM trên cùng máy chia sẻ page vật lý, chỉ tách bản khi ghi. Giảm cả startup time lẫn RSS tổng.

**3. `AlwaysPreTouch` không làm mất phần chia sẻ này.** Nó chạm các page của **Java heap**, vốn là vùng anonymous riêng của từng JVM và không chia sẻ với ai. Phần chia sẻ được (`libjvm.so`, CDS archive) nằm ngoài heap. Cái bạn mất khi bật pretouch là khả năng overcommit phần heap chưa dùng.

> **Hệ quả chẩn đoán:** vì COW và page cache dùng chung, **tổng RSS của mọi tiến trình có thể lớn hơn RAM vật lý** mà máy vẫn bình thường. Cộng cột RES của `top` lại để tính "máy đang dùng bao nhiêu RAM" là sai. Dùng `free -h`, hoặc `PSS` (Proportional Set Size) trong `/proc/<pid>/smaps_rollup` — PSS chia đều page dùng chung cho các tiến trình đang dùng nó.

### Demand paging và `AlwaysPreTouch`

Page được cấp phát vật lý ở lần **chạm đầu tiên** (minor page fault → kernel cấp page, zero nó, map vào). Chi phí ~1µs mỗi page. Heap 4GB = 1 triệu page 4KB = **~1 giây** phân tán rải rác trong giai đoạn warmup, xuất hiện dưới dạng latency spike ngẫu nhiên không giải thích được.

`-XX:+AlwaysPreTouch` chạm mọi page lúc khởi động, dồn toàn bộ chi phí vào startup.

| | Bật `AlwaysPreTouch` | Tắt |
|---|---|---|
| Latency lúc warmup | Ổn định từ request đầu | Spike rải rác vài phút đầu |
| Startup time | Chậm hơn (giây tới phút với heap lớn) | Nhanh |
| RSS | Đầy `Xmx` ngay từ t=0 | Tăng dần |
| Overcommit / density | Mất khả năng | Tận dụng được |
| Tương tác NUMA | Cần pretouch song song, nếu không cả heap dồn về một node | - |

> **Chính kiến:** trong K8s với `requests.memory == limits.memory` (mà bạn nên làm với JVM), khả năng overcommit vốn đã bị bỏ đi rồi. Lúc đó `AlwaysPreTouch` gần như miễn phí và rõ ràng đúng. Chỉ startup time là cái giá, và HotSpot chia việc pretouch cho nhiều GC thread (`-XX:PreTouchParallelChunkSize`, có trong JDK 21). Tôi bật mặc định cho service latency-sensitive.

---

## B2. Huge pages: nơi trả giá đắt nhất nếu cấu hình sai

### Ba chế độ và ma trận cấu hình

```bash
cat /sys/kernel/mm/transparent_hugepage/enabled   # always | madvise | never
cat /sys/kernel/mm/transparent_hugepage/defrag    # always | defer | madvise | defer+madvise | never
```

| `enabled` | `defrag` | Hành vi | Đánh giá |
|---|---|---|---|
| always | always | Mọi allocation lớn cố lấy huge page, **thu hồi và compaction đồng bộ ngay trong page fault** | **Nguy hiểm nhất.** Thread đứng chờ, vô hình với log của JVM |
| always | defer | Lấy được thì lấy, không thì đánh thức kswapd/kcompactd rồi dùng page thường | Chấp nhận được |
| madvise | madvise | Chỉ vùng được `madvise(MADV_HUGEPAGE)` mới lấy huge page và mới thu hồi đồng bộ. `defrag=madvise` là mặc định của kernel | **Lựa chọn tốt** |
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

Bẫy trực tiếp: `AlwaysPreTouch` bằng một thread duy nhất sẽ đặt **toàn bộ heap lên một node**. Sau đó mọi thread trên node kia trả remote latency cho mọi truy cập. Pretouch song song giảm bớt chuyện này, nhưng nên kiểm tra bằng `numastat -p`.

### Trong Java

`-XX:+UseNUMA` (Parallel GC, G1): chia eden theo node, thread allocate vào phần eden của node mình.
`-XX:+UseNUMAInterleaving` cho old gen.

### Đánh giá thực tế

| Ngữ cảnh | NUMA quan trọng? |
|---|---|
| Microservice trong container, `limits.cpu` ≤ số core một socket, heap < 8GB | Thứ yếu. Thường container bị pin trong một node sẵn |
| JVM heap lớn (Kafka, Cassandra, ES, Solr) trên máy 2-4 socket | **Quan trọng.** Đo trên chính workload của bạn trước khi chỉnh |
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

**Virtual thread (JDK 21+) phá vỡ mắt xích thứ nhất**, chuyển sang M:N: nhiều virtual thread chạy trên ít carrier thread. Ba tầng dưới **không đổi**. Vì vậy nó bỏ được giới hạn *số thread* nhưng không bỏ được giới hạn *số core*. Khi nào carrier bị giữ lại thì xem [mục bên dưới](#virtual-thread-bị-ghim-vào-carrier).

**Scheduler chỉ xếp lịch cho thread ở trạng thái runnable.** Thread đang chờ I/O hay chờ lock nằm ngoài runqueue, không tốn gì của scheduler ngoài bộ nhớ. Đây là lý do 1000 thread chờ I/O ít hại hơn 100 thread cùng tính toán.

### Virtual thread bị ghim vào carrier

Khi một virtual thread chờ, JDK gỡ nó khỏi carrier để carrier chạy việc khác. Gỡ không được thì gọi là **bị ghim** (pinned): carrier đứng chờ cùng.

| JDK | Chờ bên trong `synchronized` | Chờ khi có native frame trên stack |
|---|---|---|
| 21–23 | **Ghim** | Ghim |
| 24 trở lên ([JEP 491](https://openjdk.org/jeps/491)) | Không ghim | Vẫn ghim |

Số carrier mặc định bằng số CPU JVM nhìn thấy. Trong container `limits.cpu: 2`, chỉ cần hai virtual thread bị ghim là toàn bộ virtual thread khác đứng yên.

Đo trên JDK 21, 200 task, mỗi task chờ 50 ms, 4 carrier ([Lab 2](08-lab-chay-duoc.md#lab-2-virtual-thread-bị-ghim)):

| Chờ trong | Tổng thời gian |
|---|---|
| `ReentrantLock` | 83 ms |
| `synchronized` | **2.555 ms**, tức là 200/4 × 50 ms |

Tệ hơn chậm là **kẹt hẳn**. Mọi carrier bị ghim để chờ một lock, còn virtual thread đang giữ lock cần một carrier để chạy tiếp và nhả lock. Lab 2 tái hiện được chuyện này. Dấu hiệu: CPU gần 0, request treo, thread dump kiểu cũ (`jstack`) không cho thấy virtual thread nào.

**Kiểm tra trên hệ thống của bạn (JDK 21–23):**

```bash
java -Djdk.tracePinnedThreads=short -jar app.jar          # in stack mỗi lần ghim; từ JDK 24 cờ này không còn tác dụng
jcmd <pid> JFR.start duration=60s filename=pin.jfr
jfr print --events jdk.VirtualThreadPinned pin.jfr
jcmd <pid> Thread.dump_to_file -format=json threads.json  # dump có cả virtual thread
```

Netflix có viết về một sự cố thuộc loại này trên Java 21, nhưng tôi không mở được bài gốc nên không kể lại ở đây.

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

### Chọn kích thước pool bằng Little's Law

Little's Law ở [mục A1](02-phan-cung.md#a1-memory-wall-và-littles-law-cho-bộ-nhớ) dùng cho truy cập bộ nhớ. Nó áp dụng y hệt cho thread pool:

```
Số thread cần = Throughput mục tiêu × Thời gian xử lý mỗi task

Ví dụ: 500 req/s × 40ms/req = 20 thread
```

Hoặc theo công thức của Brian Goetz, tương đương:

```
N = N_core × U × (1 + W/C)

N_core : số core KHẢ DỤNG (theo cgroup quota, không phải số core của node)
U      : mức sử dụng CPU mong muốn (0.7-0.8)
W/C    : tỉ lệ thời gian chờ / thời gian tính
```

- **CPU-bound thuần** (`W/C = 0`) → `N ≈ số core`. Thêm nữa chỉ có hại.
- **Chờ 90%, tính 10%** (`W/C = 9`) → `N ≈ 10 × số core`.

> **Chính kiến:** kích thước thread pool nên được hiểu là **cơ chế backpressure**, không phải núm vặn throughput. Pool nhỏ + bounded queue làm hệ thống **từ chối sớm và rõ ràng** khi quá tải. Pool 1000 + unbounded queue biến quá tải thành một hàng đợi vô hình dài dần, latency tăng không giới hạn, và cuối cùng là OOM — hỏng theo cách khó chẩn đoán hơn nhiều.

Ba lỗi liên quan hay gặp:

1. **`newFixedThreadPool(N)` dùng `LinkedBlockingQueue` không giới hạn.** Task dồn vô hạn trong bộ nhớ, không bao giờ bị từ chối. Nên dùng `ThreadPoolExecutor` với `ArrayBlockingQueue` và `RejectedExecutionHandler` rõ ràng.
2. **Nhiều pool, mỗi pool đều lấy cỡ "2 × số core".** Từng pool nhìn hợp lý, cộng lại vượt xa quota. Đây đúng là tình huống của Twitter ở [phần Case](#twitter-mới-dùng-40-quota-đã-vi-phạm-slo).
3. **Submit task vào chính pool đang chạy rồi chờ kết quả.** Nếu pool cạn thread, deadlock — mọi thread đều đang chờ task mà không còn ai chạy được task đó.

---

## B5. Scheduler, cgroup và CPU throttling

### CFS/EEVDF và bandwidth control

Linux bắt đầu chuyển từ CFS sang EEVDF ở bản 6.6. Cách đặt quota qua cgroup không đổi:

```
cgroup v2: cpu.max = "<quota> <period>"    # ví dụ "200000 100000"
cgroup v1: cpu.cfs_quota_us / cpu.cfs_period_us
```

Period mặc định **100ms**. `limits.cpu: 2` nghĩa là: mỗi 100ms, tất cả thread trong cgroup được dùng tổng cộng 200ms CPU-time. Hết quota → **mọi thread trong cgroup đứng yên cho tới đầu period sau.** Quota được chia xuống từng CPU theo lát (mặc định 5 ms), nên thread nào hết lát trước thì dừng trước.

### Số học: càng nhiều thread, càng đứng yên lâu

Lấy một đợt việc cần 430 ms CPU, `limits.cpu: 2`, tức là 200 ms CPU mỗi period 100 ms. Đổi số thread cùng làm ([Lab 1](08-lab-chay-duoc.md#lab-1-thread-nhiều-hơn-quota)):

| Số thread | Xong sau | Lần đứng yên dài nhất |
|---|---|---|
| 1 | 430 ms | 0 |
| **2** | 215 ms | **0** |
| 8 | 204 ms | 75 ms |
| 43 | 201 ms | **95 ms** |

Từ 2 lên 43 thread chỉ nhanh hơn 14 ms, đổi lại **mọi** request khác trong JVM bị đứng tới 95 ms mỗi period. 10 ms đầu trông rất nhanh, sau đó là im lặng.

**Ai tạo ra 43 thread đó?** Trên máy 64 core, HotSpot chọn `ParallelGCThreads = 8 + (64 − 8) × 5/8 = 43`. Nhưng JVM hiện nay đọc được quota, nên phải phân biệt:

| Cấu hình pod trên node 64 core | JDK 21 nhìn thấy | Hệ quả |
|---|---|---|
| `limits.cpu: 2` | 2 CPU (quota / period, làm tròn lên) | GC và `ForkJoinPool` có cỡ đúng |
| `limits.cpu: 500m` | 1 CPU | Mặc định chuyển sang **Serial GC** |
| Chỉ có `requests.cpu: 2` | **64 CPU** | Không bị throttle, nhưng mở 43 GC thread; node bận là tranh nhau |
| `-XX:ActiveProcessorCount=64` hoặc JVM đời cũ, có limit 2 | 64 CPU | Đúng kịch bản 43 thread ở bảng trên |

> Các bản trước 11.0.17 và 17.0.5 còn suy ra số CPU từ `cpu.shares`, nên cùng một manifest có thể cho kết quả khác sau khi nâng bản vá ([JDK-8281181](https://bugs.openjdk.org/browse/JDK-8281181)).

GC đã có cỡ đúng thì thủ phạm thường gặp còn lại là **pool của ứng dụng và thư viện**: pool đặt cứng 200 thread, mỗi thư viện tự mở một pool.

### Chẩn đoán

```bash
# cgroup v2
cat /sys/fs/cgroup/cpu.stat
# nr_periods, nr_throttled, throttled_usec

# Tỉ lệ throttle
awk '/nr_periods/{p=$2} /nr_throttled/{t=$2} END{print t/p*100 "%"}' \
    /sys/fs/cgroup/cpu.stat
```

Không có ngưỡng chuẩn. Tôi bắt đầu xem khi tỉ lệ này vượt 1% ở service cần độ trễ thấp, rồi so với đồ thị p99 để biết nó có gây hại không. Tính bằng **mức tăng** giữa hai lần đọc; hai số này cộng dồn từ lúc container khởi động.

### JVM thấy gì

```bash
java -Xlog:os+container=trace -version
```

Lệnh này in ra chính xác JVM đọc được gì từ cgroup. Chạy nó **trong container thật**, không phải trên laptop. Đây là bước đầu tiên khi debug bất kỳ vấn đề CPU/memory nào trong container.

### Các hướng xử lý, kèm trade-off

| Hướng | Cơ chế | Trade-off |
|---|---|---|
| **Giảm tổng số thread chạy cùng lúc** | Không vượt quota ngay từ đầu | Phải rà từng pool, kể cả pool của thư viện. Hiệu quả nhất trong case Twitter |
| Đặt `-XX:ActiveProcessorCount=N` | JVM chọn cỡ pool nội bộ theo N. Cần nhất khi pod **không** có limit | Phải giữ đồng bộ với manifest |
| Giảm period | Mỗi lần đứng yên ngắn hơn | Tổng throttle có thể tăng. Trên Kubernetes cần bật feature gate `CustomCPUCFSQuotaPeriod`, vẫn là alpha và tắt mặc định |
| `cpu.max.burst` | Để dành quota chưa dùng cho đợt sau | Mặc định 0, tức là tắt. Tài liệu kernel nêu rõ cái giá là gây nhiễu cho nhóm khác. Đừng cho rằng nền tảng của bạn có mở nút này |
| **cpuset** (ghim CPU) | Cấp hẳn vài CPU riêng, không cần quota để giữ giới hạn | Phải là số nguyên CPU, không mượn được core rảnh. Trên Kubernetes: `cpuManagerPolicy: static`, pod phải thuộc lớp Guaranteed và xin số CPU nguyên |
| **Bỏ `limits.cpu`, chỉ giữ `requests`** | Không bao giờ throttle, dùng CPU nhàn rỗi | Noisy neighbor; mất tính tất định về capacity |

> **Chính kiến (điểm còn tranh cãi trong ngành):** với service latency-sensitive, tôi nghiêng về **bỏ CPU limit, giữ CPU request đủ lớn**. Lập luận: trọng số theo `requests` đã đảm bảo công bằng khi máy bận; limit chỉ thêm một cơ chế phạt phi tuyến khi máy đang rảnh. Phía phản đối có bằng chứng thật: Twitter **từng** chạy không quota, và đa số chủ service không ước lượng nổi hiệu năng khi máy bận, nên họ mới bật quota. Cả hai đều có lý; điều quan trọng là bạn quyết định **có ý thức** chứ không để mặc default của template. Nếu bỏ limit, nhớ đặt `ActiveProcessorCount`.
>
> Với memory thì ngược lại: **luôn đặt `limits.memory == requests.memory`** và cấu hình `-XX:MaxRAMPercentage` bên trong. Memory không co giãn được như CPU.

### Context switch như tín hiệu

```bash
pidstat -w -p <pid> 1
grep ctxt_switches /proc/<pid>/status
```

- **Voluntary**: thread tự block (I/O, park, futex wait). Cao = nhiều blocking, có thể bình thường.
- **Involuntary**: bị scheduler cướp CPU. Cao = quá nhiều runnable thread hoặc bị throttle.

Involuntary cao dù ít thread là một gợi ý về throttling. Xác nhận bằng `cpu.stat`, đừng kết luận từ con số này.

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

Trên Kubernetes, kubelet mặc định không chịu khởi động khi node có swap (`failSwapOn`). Nếu đặt `failSwapOn: false`, workload vẫn được cấp 0 swap cho tới khi quản trị viên đổi `memorySwap.swapBehavior`. Với node chạy JVM, nên giữ trạng thái không swap.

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

## Case production

### Indeed: bị throttle nặng dù CPU chưa dùng hết

**Bối cảnh.** Hệ thống container của Indeed đặt CPU limit cứng. Sau khi Linux 4.18 ra mắt, độ trễ phần đuôi của các ứng dụng web tăng.

**Triệu chứng.** Đồ thị CPU bình thường, nhưng lúc nào độ trễ cao thì `nr_throttled` cũng cao. Một ứng dụng chậm nhất tới hơn 2 giây.

**Cơ chế.** Kernel chia quota xuống từng CPU theo lát 5 ms. Thread chạy xong sớm thì phần dư được trả lại, **trừ 1 ms giữ lại trên CPU đó**. Máy 88 core có thể kẹt 87 ms quota mỗi period theo cách này, gần một CPU.

Trước 4.18, nhờ một lỗi cũ, phần 1 ms kẹt lại không bao giờ hết hạn nên không ai thấy gì. Commit `512ac999d275` sửa lỗi đó đúng như thiết kế, và phần kẹt lại bắt đầu bị hủy cuối mỗi period. Ứng dụng Java với rất nhiều worker thread nhỏ chịu nặng nhất.

**Cách xử lý.** Nhóm viết một chương trình tái hiện, dùng `git bisect` tìm commit, rồi đưa bản sửa vào kernel: bỏ hẳn việc hết hạn. Bản sửa có từ Linux 5.4 và được đưa về 4.14.154, 4.19.84, 5.3.9. Trường hợp xấu nhất giảm từ hơn 2 giây còn 30 ms.

**Áp vào hệ thống của bạn.**

- Theo dõi `nr_throttled / nr_periods`, không chỉ `%CPU`. Indeed chọn tỉ lệ này thay cho `throttled_time` vì số sau phụ thuộc số thread.
- `uname -r` trên node. Kernel cũ hơn các bản trên thì nâng kernel trước khi chỉnh JVM.
- Cùng một ứng dụng bị throttle nhiều hơn khi chuyển sang máy nhiều core là dấu hiệu của kiểu lỗi này.

**Giới hạn.** Trên kernel hiện nay lỗi này đã hết. Nếu vẫn bị throttle, nguyên nhân gần như chắc chắn là quá nhiều thread, như case dưới.

### Twitter: mới dùng 40% quota đã vi phạm SLO

**Bối cảnh.** Tài liệu nội bộ của Twitter tháng 4/2019, được Dan Luu công bố lại. Service lớn nhất của họ được cấp 20 core. Các service nặng CPU nhìn chung bắt đầu hỏng ở khoảng 50% CPU được cấp.

**Triệu chứng.** Service vượt SLO khi trung bình mới dùng khoảng 8 core, tức là 40% quota. Muốn an toàn thì phải xin dư CPU.

**Cơ chế.** Số trung bình che mất các đỉnh. Biểu đồ lấy mẫu mỗi 10 ms cho thấy có lúc dùng hơn 20 core, vì tổng số thread lớn hơn nhiều số core được cấp. Quota hết sớm, cả container đứng yên.

Trong lúc đứng yên request vẫn tới, nên khi chạy lại service có nhiều việc hơn trước và lại bị bóp sớm hơn. Họ gọi đây là *vòng xoáy chết vì throttling*.

Nguồn của số thread: nhiều pool, mỗi pool lấy cỡ gấp đôi số core được cấp, hoặc gấp đôi số core của **máy**.

**Cách xử lý.** Giảm cỡ các pool: service đó chịu được khoảng 2 lần tải với cùng tài nguyên. Về sau họ tách việc của ứng dụng khỏi thread I/O, kết hợp đặt lại cỡ pool, giảm 15–60% chi phí tùy service. Họ cũng viết bản vá kernel nội bộ, không cho container dùng quá số core của quota tại bất kỳ lúc nào.

**Áp vào hệ thống của bạn.**

- Lấy thread dump lúc tải cao, đếm thread `RUNNABLE` theo tên pool, so tổng với `limits.cpu`. Lưu ý `RUNNABLE` của Java gồm cả thread đang chờ socket.
- Vẽ CPU theo cửa sổ ngắn. Đồ thị một điểm mỗi phút không bao giờ thấy được đỉnh 10 ms.
- Load test tới điểm gãy và ghi lại tỉ lệ `CPU dùng / limit` lúc đó. Gãy ở 40–50% là lý do để rà pool, không phải để xin thêm CPU.

**Giới hạn.** Số liệu chi phí bị lược bớt trong bản công bố, và nền tảng là Mesos với Finagle. Cơ chế thì giống hệt trên Kubernetes.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

**Case**

- Indeed Engineering, [Unthrottled: Fixing CPU Limits in the Cloud](https://engineering.indeedblog.com/blog/2019/12/unthrottled-fixing-cpu-limits-in-the-cloud/) và [phần 2: How a Valid Fix Becomes a Regression](https://engineering.indeedblog.com/blog/2019/12/cpu-throttling-regression-fix/) (12/2019)
- Dan Luu, David Mackey, [The container throttling problem](https://danluu.com/cgroup-throttling/) (viết 04/2019, công bố kèm kết quả 12/2021)

**Kernel và Kubernetes**

- Linux, [Control Group v2](https://docs.kernel.org/admin-guide/cgroup-v2.html) (`cpu.max`, `cpu.max.burst`, `memory.max`)
- Linux, [CFS Bandwidth Control](https://docs.kernel.org/scheduler/sched-bwc.html) và [EEVDF Scheduler](https://docs.kernel.org/scheduler/sched-eevdf.html)
- Linux, [Transparent Hugepage Support](https://docs.kernel.org/admin-guide/mm/transhuge.html)
- Kubernetes, [CPU Management Policies](https://kubernetes.io/docs/tasks/administer-cluster/cpu-management-policies/), [Feature Gates](https://kubernetes.io/docs/reference/command-line-tools-reference/feature-gates/), [Swap memory management](https://kubernetes.io/docs/concepts/cluster-administration/swap-memory-management/)

**JDK**

- [JEP 444: Virtual Threads](https://openjdk.org/jeps/444), [JEP 491: Synchronize Virtual Threads without Pinning](https://openjdk.org/jeps/491), [JEP 454: Foreign Function & Memory API](https://openjdk.org/jeps/454)
- Mã nguồn JDK 21, [`cgroupUtil_linux.cpp`](https://github.com/openjdk/jdk21u/blob/master/src/hotspot/os/linux/cgroupUtil_linux.cpp) (cách tính số CPU) và `ProcessImpl.java` ở các bản [11](https://github.com/openjdk/jdk11u/blob/master/src/java.base/unix/classes/java/lang/ProcessImpl.java), [21](https://github.com/openjdk/jdk21u/blob/master/src/java.base/unix/classes/java/lang/ProcessImpl.java)

**Đọc thêm**

- [Operating Systems: Three Easy Pieces](https://pages.cs.wisc.edu/~remzi/OSTEP/), sách miễn phí về hệ điều hành
- [MIT 6.1810](https://pdos.csail.mit.edu/6.1810/), khóa học tự viết một phần kernel
- Uber, [Avoiding CPU Throttling in a Containerized Environment](https://www.uber.com/en-IN/blog/avoiding-cpu-throttling-in-a-containerized-environment/): chuyển từ quota sang cpuset. Tôi chưa đọc được bản đầy đủ nên không trích số liệu

---

[⌂ Mục lục](README.md) · [← Phần 2 — Phần cứng](02-phan-cung.md) · [Phần 4 — I/O và storage →](04-io.md)
