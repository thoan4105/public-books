> **Tầng 0 — Nền tảng trước JVM** · Phần 2/8
> [⌂ Mục lục](README.md) · [← Phần 1 — Thuật ngữ](01-thuat-ngu.md) · [Phần 3 — Hệ điều hành →](03-he-dieu-hanh.md)

---

# Phần 2 — Phần cứng

Cache, coherence, store buffer, memory ordering. Đây là tầng giải thích được `volatile`, false sharing, và chi phí thật của cấu trúc dữ liệu.

| | |
|---|---|
| **Cần nắm trước** | Mục 0.1, 0.2, 0.3 của Phần 1. |
| **Thời lượng gợi ý** | ~1 tuần kèm lab 1-8. |

!!! info "Phiên bản"
    Đối chiếu với JDK 21 trên x86-64, tháng 12/2026. Các con số ns và chu kỳ là bậc độ lớn, khác nhau theo đời CPU.
    Chỗ nào ghi "đo được" là chạy thật trên Intel Core i5-13400F bằng [Lab 4](08-lab-chay-duoc.md#lab-4-ba-thí-nghiệm-về-cache).

---

## Trong phần này

- [A1. Memory wall và Little's Law cho bộ nhớ](#a1-memory-wall-và-littles-law-cho-bộ-nhớ)
- [A2. Tổ chức cache](#a2-tổ-chức-cache)
- [A3. Coherence: MESI và chi phí thật của chia sẻ dữ liệu](#a3-coherence-mesi-và-chi-phí-thật-của-chia-sẻ-dữ-liệu)
- [A4. Store buffer, invalidate queue, và nguồn gốc của reordering](#a4-store-buffer-invalidate-queue-và-nguồn-gốc-của-reordering)
- [A5. False sharing: cơ chế, phát hiện, và khi nào đừng bận tâm](#a5-false-sharing-cơ-chế-phát-hiện-và-khi-nào-đừng-bận-tâm)
- [A6. Bảng chi phí tham chiếu](#a6-bảng-chi-phí-tham-chiếu)
- [Kiểm chứng và case](#kiểm-chứng-và-case)

---

## A1. Memory wall và Little's Law cho bộ nhớ

### Vấn đề gốc

Tốc độ tính của CPU đã tăng nhanh hơn hẳn mức giảm độ trễ của DRAM, vốn vẫn ở khoảng 60-100ns. Đây là **memory wall**. Toàn bộ kiến trúc cache tồn tại để che giấu khoảng cách này.

Hệ quả: một CPU 3GHz đợi 80ns tức là bỏ phí **~240 chu kỳ**. Với IPC 4, đó là gần 1000 instruction slot bị lãng phí cho một lần chạm RAM.

### Latency không cộng dồn tuyến tính

Đây là insight quan trọng nhất của mục A1, và nó giải thích được nhiều thứ hơn bảng latency thông thường.

CPU hiện đại là out-of-order và có **line fill buffer** (khoảng 10-16 entry mỗi core). Nghĩa là core có thể có 10-16 cache miss **đang bay** cùng lúc. Áp dụng Little's Law:

```
Throughput = MLP / Latency

MLP = 12, Latency = 80ns
→ 12 / 80ns = 150 triệu cache miss/giây
→ × 64B = 9.6 GB/s
```

Với 12 miss song song, chi phí *khấu hao* mỗi miss chỉ còn ~6.7ns, không phải 80ns.

Nhưng điều kiện là các miss phải **độc lập**. Nếu địa chỉ của lần truy cập sau phụ thuộc vào giá trị của lần truy cập trước (pointer chasing), MLP = 1 và bạn trả đủ 80ns mỗi lần.

Đo được trên mảng `int` 128 MB:

| Cách đọc | ns mỗi lần đọc |
|---|---|
| Tuần tự | 0,4 |
| Ngẫu nhiên, các địa chỉ độc lập | 22 |
| Ngẫu nhiên, địa chỉ sau phụ thuộc giá trị trước | **105–109** |

Hai dòng cuối chạm bộ nhớ ngẫu nhiên như nhau. Khác biệt gần 5 lần hoàn toàn do CPU có chạy chồng các lần chờ được hay không.

Đây chính là lý do thật đằng sau `long[]` vs `List<Long>`:

| | `long[]` | `ArrayList<Long>` |
|---|---|---|
| Pattern | Sequential, prefetcher đoán được | `Object[]` sequential → `Long` random |
| MLP | ~12 (và prefetch làm miss biến mất hẳn) | ~1-2 trên nhánh dereference |
| Chi phí/phần tử | ~0.3ns | ~30-80ns nếu heap phân mảnh |

Chênh lệch **không** phải 2.5× như tỉ lệ bộ nhớ gợi ý. Khi heap phân mảnh, nó có thể tới **hai bậc độ lớn**, và phần lớn đến từ các lần đọc mà CPU không đoán trước được.

> **Hệ quả thiết kế:** cấu trúc dữ liệu tốt là cấu trúc cho phép CPU đoán trước địa chỉ tiếp theo. Đây là lý do sâu xa của data-oriented design, của columnar storage, và của việc `ArrayList` gần như luôn thắng `LinkedList` kể cả ở thao tác mà Big-O nói ngược lại.

### Big-O và thực tế: khi O(n) thắng O(1)

Nhận định trên có một hệ quả dễ gây tranh cãi, nên cần nói rõ.

Có những thao tác mà Big-O của `LinkedList` **nhìn có vẻ** tốt hơn hẳn. Ví dụ chèn một node vào vị trí đã biết:

```
LinkedList.add() tại node đã biết   →  O(1)
ArrayList.add(index, e)             →  O(n)   (phải dịch phần đuôi)
```

Nhưng đó là mô hình chi phí giả định **mọi truy cập bộ nhớ đều tốn như nhau**. Giả định đó không đúng với CPU có cache. Thực tế hai đường đi hoàn toàn khác nhau:

```
LinkedList                          ArrayList
    ↓                                   ↓
pointer                             contiguous memory
    ↓                                   ↓
random memory                       cache line (64B)
    ↓                                   ↓
cache miss                          prefetch
    ↓                                   ↓
DRAM (~80ns, MLP = 1)               CPU (~1ns, MLP ≈ 12)
```

`ArrayList.add(index, e)` gọi `System.arraycopy`, và đây là một **intrinsic đã vectorize**: nó dịch dữ liệu bằng lệnh SIMD ở tốc độ 10-30 GB/s, tuần tự, prefetcher hoạt động tối đa. `LinkedList.add` chỉ ghi 4 con trỏ, nhưng mỗi con trỏ có thể là một cache miss độc lập không song song hoá được, cộng thêm một lần cấp phát object.

> **Thuật toán O(n) chạy nhanh hơn thuật toán O(1) là chuyện bình thường, không hề mâu thuẫn.**
>
> Big-O mô tả **asymptotic growth** — tốc độ tăng của chi phí khi `n → ∞`. Nó cố tình bỏ qua hằng số. Mà những thứ bị bỏ qua chính là:
>
> cache hierarchy · branch prediction · memory latency · MLP · prefetching · allocation · GC · CPU pipeline · constant factor
>
> Trên phần cứng hiện đại, các "hằng số" đó chênh nhau tới **hai bậc độ lớn**. Một hằng số 100× có thể nuốt trọn lợi thế asymptotic trên toàn bộ dải `n` mà bạn thực sự gặp trong production.

#### Điểm giao ở đâu

Big-O không sai — nó chỉ nói về giới hạn. Câu hỏi đúng là: **`n` phải lớn cỡ nào thì lợi thế asymptotic mới thắng được hằng số?**

Ước lượng thô cho chèn giữa danh sách trên x86-64, compressed oops:

| | Chi phí ước tính |
|---|---|
| `ArrayList` dịch `n` phần tử | `n × 4 byte / ~16 GB/s` → **n = 1000 tốn ~250ns** |
| `LinkedList` chèn tại node đã biết | 1 lần cấp phát (~10ns TLAB) + 4 lần ghi con trỏ, 2-4 cache miss → **~150-350ns**, độc lập với `n` |

→ Điểm giao rơi vào khoảng **n ≈ 1.000-5.000 phần tử**. Dưới ngưỡng đó, `ArrayList` thắng ngay cả ở đúng thao tác mà Big-O nói nó thua.

*(Đây là ước lượng bậc độ lớn, không phải con số đo được — phụ thuộc nặng vào mức độ phân mảnh heap và trạng thái cache. Muốn con số thật thì phải đo bằng JMH trên đúng workload của bạn.)*

Và ngay cả trên ngưỡng đó, `LinkedList` vẫn có hai khoản thuế ẩn:

**1. Cái giá để "biết vị trí".** `O(1)` chỉ đúng khi bạn **đã cầm sẵn tham chiếu node**, tức là đang duyệt bằng `ListIterator`. Nếu bạn gọi `linkedList.add(index, e)`, JDK phải đi bộ từ đầu (hoặc cuối) tới `index` — đó là `O(n)` **pointer chasing với MLP = 1**, tệ hơn nhiều so với `O(n)` **memmove tuần tự** của `ArrayList`. Trong trường hợp này Big-O của hai bên bằng nhau, còn hằng số thì chênh hai bậc.

**2. Chi phí GC.** Đây là góc nhìn mà tài liệu thuật toán không bao giờ nhắc, nhưng lại quyết định trong JVM:

| | `ArrayList` 1 triệu phần tử | `LinkedList` 1 triệu phần tử |
|---|---|---|
| Số object GC phải trace | 1 mảng + phần tử | **1 triệu `Node`** + phần tử |
| Bộ nhớ phụ trợ | 4 byte/phần tử | 24 byte/`Node` (header 12 + 3 tham chiếu, align 8) |
| Pattern lúc GC mark | Tuần tự, prefetch được | Pointer chasing, MLP = 1 |

**Chi phí pha mark của GC tỉ lệ với *số object*, không tỉ lệ với *số byte*.** Một `LinkedList` lớn không chỉ tốn RAM hơn — nó làm dài mọi GC pause trong suốt vòng đời của nó, kể cả khi bạn không hề chạm vào nó.

#### Khi nào linked structure vẫn là lựa chọn đúng

Kết luận ở trên **không** phải "linked list vô dụng". Nó thắng rõ ràng ở những chỗ mà lợi thế không nằm ở Big-O của thao tác đơn lẻ:

| Tình huống | Vì sao linked thắng |
|---|---|
| **Splice / nối hai danh sách** | Thật sự `O(1)`, và không có phiên bản mảng nào làm được |
| **Tham chiếu ổn định khi cấu trúc thay đổi** | Node giữ nguyên địa chỉ; phần tử mảng bị dịch chỗ. Quan trọng với LRU cache (`LinkedHashMap`), intrusive list |
| **Cấu trúc lock-free / concurrent** | `ConcurrentLinkedQueue`, Michael-Scott queue: CAS trên một con trỏ đơn giản hơn nhiều so với đồng bộ việc resize mảng |
| **Phần tử rất lớn** | Chi phí `memmove` tỉ lệ kích thước phần tử; lúc đó ghi con trỏ rẻ hơn dịch dữ liệu |
| **Không được phép có latency spike do resize** | `ArrayList` resize là một lần cấp phát + copy toàn bộ, tạo gai latency và có thể sinh humongous allocation trong G1 |
| **Deque / queue thuần** | Nhưng ở đây `ArrayDeque` thường vẫn thắng `LinkedList`; hãy đo trước |

> **Quy tắc thực dụng:** mặc định dùng cấu trúc liên tục (`ArrayList`, `ArrayDeque`, `long[]`, mảng nguyên thuỷ). Chuyển sang cấu trúc liên kết khi có **lý do cụ thể** thuộc bảng trên, không phải vì Big-O của một thao tác trông đẹp hơn.

#### Điều rút ra ở mức nguyên tắc

Big-O trả lời câu hỏi *"thuật toán này có scale không?"* — vẫn là câu hỏi đúng và quan trọng, và không có gì thay thế được nó. Chọn `HashMap` thay vì quét tuyến tính vẫn là quyết định đúng bất kể cache.

Nhưng nó **không** trả lời câu hỏi *"cái nào nhanh hơn ở `n` mà tôi thực sự có?"*. Với câu hỏi thứ hai, thứ quyết định là:

```
Chi phí thật ≈ (số thao tác) × (chi phí trung bình mỗi thao tác)
                    ↑                        ↑
                 Big-O nói              Big-O im lặng
                                    (cache, MLP, prefetch,
                                     branch, allocation, GC)
```

Và trong hai thừa số đó, thừa số thứ hai biến thiên **100 lần** tuỳ vào việc CPU có đoán trước được địa chỉ tiếp theo hay không.

---

## A2. Tổ chức cache

### Cache line 64B: tại sao là 64

Ba lực kéo ngược nhau:

- Line lớn → tận dụng spatial locality tốt hơn, tag overhead tương đối nhỏ hơn, ít burst transaction hơn
- Line lớn → lãng phí bandwidth khi truy cập rời rạc, **false sharing tệ hơn**, granularity coherence thô hơn
- 64B khớp với burst length của DDR (8 transfer × 8 byte)

64B là điểm cân bằng tồn tại ổn định ~20 năm. Nhớ con số này như hằng số vật lý: nó là đơn vị của false sharing, padding, alignment, `@Contended`.

> **Lưu ý về 128B:** Intel có **adjacent line prefetcher** kéo cả cặp line 128B-aligned. Nên đơn vị false sharing thực tế trên Intel thường là 128B chứ không phải 64B. Đó là lý do `@Contended` mặc định pad 128B (`-XX:ContendedPaddingWidth=128`), và Disruptor pad 128B. Nếu bạn tự pad 64B rồi thấy vẫn còn false sharing, đây là lý do.

### Set-associative và conflict miss

Cache không phải fully associative. L1D điển hình: 32KB, 8-way, 64B line → 64 set. Địa chỉ được chia:

```
[ tag | set index (6 bit) | offset (6 bit) ]
```

Set index lấy từ bit 6-11 của địa chỉ. Nghĩa là hai địa chỉ cách nhau **bội số của 4096** rơi vào cùng một set. Chỉ cần 9 địa chỉ như vậy đang active là bạn thrash một cache 8-way, dù cache còn trống 99%.

**Ví dụ Java thực tế:** duyệt theo cột một ma trận lưu trong **mảng phẳng** `double[rows * cols]`. Với 512 cột, hai hàng liền nhau cách đúng 4096 byte nên cả cột rơi vào một set. Thêm 8 cột đệm là hết:

| Số cột | Bước nhảy | Đo được |
|---|---|---|
| 512 | 4096 byte | 1,1–1,3 ns/phần tử |
| **520** | 4160 byte | 0,94 ns/phần tử |
| 1024 | 8192 byte | **2,7–2,9 ns/phần tử** |
| **1032** | 8256 byte | 0,94 ns/phần tử |

Nhiều dữ liệu hơn mà nhanh hơn, tới 3 lần.

> **Chú ý với `double[512][512]`:** mỗi hàng trong Java là một object riêng có header 16 byte, nên hai hàng liền nhau cách 4112 byte chứ không phải 4096. Ví dụ hay gặp trong sách C không áp dụng thẳng cho mảng hai chiều của Java.

Đây là loại tối ưu ít khi cần trong service CRUD nhưng quyết định trong code numeric/matrix/DSP.

### TLB: cache bị quên lãng

Page table walk trên x86-64 4-level cần tới 4 lần truy cập bộ nhớ. TLB cache kết quả dịch địa chỉ. **TLB reach** = số entry × page size:

| Cấu hình | Reach |
|---|---|
| L2 TLB ~1500-2000 entry × 4KB | ~6-8 MB |
| Cùng số entry × 2MB huge page | ~3-4 GB |

Heap Java 8GB với page 4KB: TLB reach 6MB phủ được **0.075%** heap. GC phase quét toàn heap → TLB miss gần như mỗi line → mỗi miss thêm một page walk.

Đây là **lý do first-principles vì sao huge page ảnh hưởng mạnh tới GC pause**, không phải vì "huge page nhanh hơn" một cách chung chung. Nó cụ thể là: giảm số page walk trong pha quét tuyến tính.

Tác dụng thứ hai, ít người biết: prefetcher L2 của Intel **không vượt qua ranh giới page 4KB** (vì nó làm việc trên địa chỉ vật lý và không biết page tiếp theo ở đâu). Với huge page 2MB, prefetcher chạy liên tục trong 2MB.

---

## A3. Coherence: MESI và chi phí thật của chia sẻ dữ liệu

### Bất biến cần duy trì

Mỗi core có L1/L2 riêng. Cần đảm bảo: **tại mỗi thời điểm, một cache line hoặc có nhiều bản đọc, hoặc có đúng một bản ghi.** Đó là single-writer/multiple-reader invariant.

| State | Nghĩa | Ai còn giữ |
|---|---|---|
| **M**odified | Đã sửa, khác RAM | Chỉ mình tôi |
| **E**xclusive | Sạch, khớp RAM | Chỉ mình tôi |
| **S**hared | Sạch | Nhiều core |
| **I**nvalid | Vô hiệu | - |

Thao tác đắt nhất là **RFO (Read For Ownership)**: muốn ghi vào line đang ở S, phải broadcast invalidate tới mọi core khác và chờ ack.

### Bảng chi phí truy cập theo trạng thái

| Tình huống | Chu kỳ | ~ns @3GHz |
|---|---|---|
| L1 hit | 4-5 | ~1.5 |
| L2 hit | 12-15 | ~4 |
| L3 hit, line ở state S | ~40 | ~13 |
| **L3 hit, line ở state M của core khác (HITM)** | 80-120 | ~30-40 |
| Remote socket HITM | 200-400 | ~70-130 |
| DRAM local | ~200 | ~70 |
| DRAM remote (NUMA) | ~300 | ~110 |

Con số đáng nhớ nhất là **HITM**. Đọc một biến mà core khác vừa ghi đắt gấp 2-3 lần đọc một line sạch trong L3; nếu core đó ở socket khác thì ngang hoặc hơn đọc từ RAM. Đây là lý do một counter `AtomicLong` được 32 thread cập nhật có thể chậm hơn 100 lần so với 1 thread, dù thuật toán không đổi.

### Tách bạch coherence và ordering

Đây là chỗ nhầm lẫn kinh điển, và tôi thấy nó ở cả người có 10 năm kinh nghiệm:

> MESI đảm bảo **coherence**: mọi core đồng ý về thứ tự các lần ghi vào **cùng một địa chỉ**.
>
> MESI **không** đảm bảo **ordering**: thứ tự tương đối giữa các lần ghi vào **các địa chỉ khác nhau** như core khác quan sát được.

Coherence là tự động và miễn phí về mặt lập trình. Ordering là thứ bạn phải trả tiền bằng fence.

Từ đây suy ra ngay: câu hỏi *"`volatile` có flush cache không?"* là **câu hỏi sai**. Cache **luôn** coherent, không cần flush gì cả. `volatile` phát ra fence để chặn **reorder**, và reorder xảy ra ở store buffer và ở compiler, không ở cache.

---

## A4. Store buffer, invalidate queue, và nguồn gốc của reordering

### Store buffer

RFO tốn ~100ns. CPU không thể đứng chờ mỗi lần ghi. Giải pháp: store retire vào **store buffer** (FIFO, khoảng 50-70 entry trên core hiện đại), CPU chạy tiếp, RFO hoàn tất bất đồng bộ.

Hai hệ quả trực tiếp:

1. **Store-to-load forwarding.** Chính core đó đọc lại địa chỉ vừa ghi sẽ lấy từ store buffer. Nên nhìn từ bên trong, mọi thứ nhất quán.
2. **StoreLoad reordering.** Store nằm trong buffer chưa visible, nhưng load sau nó đã thực hiện xong. Từ ngoài nhìn vào, load "vượt mặt" store.

Đây là toàn bộ lý do Dekker/Peterson algorithm hỏng trên x86:

```java
// Thread 1        // Thread 2
x = 1;             y = 1;
r1 = y;            r2 = x;
// Kết quả r1 == 0 && r2 == 0 là HỢP LỆ trên x86
```

Cả hai store còn nằm trong store buffer khi hai load chạy.

### Invalidate queue

Phía nhận invalidate cũng không muốn chờ. Nhiều kiến trúc đưa invalidate vào **invalidate queue** và ack ngay, xử lý sau. Hệ quả: core có thể đọc dữ liệu cũ trong khoảng thời gian đó. Đây là nguồn gốc của **LoadLoad reordering** và là lý do các kiến trúc weak cần cả read barrier.

x86 không dùng invalidate queue theo cách này, nên x86 không có LoadLoad reordering ở tầng phần cứng.

### Taxonomy fence và ánh xạ sang kiến trúc

| Rào cần chặn | x86 cần fence? | AArch64 cần fence? |
|---|---|---|
| LoadLoad | Không | Có |
| LoadStore | Không | Có |
| StoreStore | Không | Có |
| **StoreLoad** | **Có** | Có |

x86 là **TSO (Total Store Order)**: chỉ cho phép đúng một loại reordering. Đây là mô hình mạnh nhất trong các kiến trúc thương mại phổ biến.

### Chi phí `volatile` đảo ngược giữa x86 và ARM

Đây là mục có giá trị thực tế cao nhất nếu bạn đang hoặc sắp chạy trên Graviton/Ampere.

| Thao tác | x86-64 | AArch64 |
|---|---|---|
| volatile read | `mov` thuần. **Miễn phí.** | `ldar` (load-acquire). Có chi phí. |
| volatile write | `mov` + `lock addl $0,(%rsp)` — full fence, ~20-40 chu kỳ | `stlr` (store-release). Rẻ hơn full fence x86. |
| CAS | `lock cmpxchg` | `ldaxr`/`stlxr` loop, hoặc `casal` (LSE, ARMv8.1+) |

HotSpot dùng `lock addl` trên stack thay vì `mfence` vì trên nhiều microarchitecture, `lock`-prefixed op lên vị trí đang nóng trong L1 rẻ hơn `mfence`.

**Hệ quả kiến trúc khi migrate x86 → ARM:**

1. **Code có data race sẽ đổi hành vi.** Bug ẩn nhiều năm sẽ nổ. Đây không phải rủi ro lý thuyết.
2. **Profile hiệu năng của cấu trúc read-heavy xấu đi tương đối.** `CopyOnWriteArrayList`, `volatile` config field đọc trong hot path, double-checked locking: trên x86 phần đọc miễn phí, trên ARM không. Benchmark chạy trên x86 không chuyển kết luận sang ARM được.
3. **Ngược lại, code write-heavy có thể tốt lên** vì `stlr` rẻ hơn full fence.

> **Cảnh báo quan trọng hơn cả phần cứng:** JIT reorder mạnh hơn phần cứng x86 rất nhiều. Vòng lặp `while (!stopped) {}` với `stopped` không volatile được phép bị C2 đưa phép đọc ra ngoài vòng lặp, và thực tế thường là vậy, **trên cả x86 lẫn ARM**. "Chạy được trên x86" là ảo tưởng kép: vừa may mắn về phần cứng, vừa may mắn về việc JIT chưa compile tới.

---

## A5. False sharing: cơ chế, phát hiện, và khi nào đừng bận tâm

### Cơ chế

Hai biến độc lập rơi vào cùng cache line. Hai core mỗi core ghi một biến. Về logic không có chia sẻ. Về phần cứng, line ping-pong giữa hai core, mỗi lần ghi là một RFO ~40-130ns. Đo được với hai thread: hai biến cách nhau 8 byte mất 150–256 ms, cách nhau từ 64 byte trở lên phần lớn chỉ 16–33 ms.

### Điều kiện xảy ra, và điều kiện KHÔNG xảy ra

| Tình huống | Có false sharing? |
|---|---|
| Nhiều core cùng **đọc** cùng line | **Không.** Line ở state S, không ai invalidate ai. |
| Một core ghi, nhiều core đọc | Có, nhưng nhẹ hơn |
| Nhiều core cùng **ghi** vào các offset khác nhau trong line | **Có, nặng nhất** |
| Nhiều core ghi vào cùng biến | Đây là true sharing, pad không cứu được |

> **Nguyên tắc:** chỉ pad field bị ghi thường xuyên bởi nhiều thread khác nhau. Pad field read-mostly là lãng phí cache footprint mà không được gì — và cache footprint cũng là tài nguyên.

### Trong Java

Object layout trên JDK 21: header 12B (mark word 8B + klass 4B), align 8B. Từ JDK 25 có tùy chọn header gọn 8B ([JEP 519](https://openjdk.org/jeps/519)), không bật mặc định. Nghĩa là hai field `long` đầu tiên của một object gần như chắc chắn cùng cache line.

```java
// Sai: hai counter cùng line
class Counters {
    volatile long readCount;   // offset 16
    volatile long writeCount;  // offset 24 — cùng line 64B
}

// Đúng: @Contended (cần -XX:-RestrictContended, hoặc mở module với --add-exports)
class Counters {
    @Contended("read")  volatile long readCount;
    @Contended("write") volatile long writeCount;
}
```

Nơi bạn đã gặp mà có thể chưa nhận ra:

- **`LongAdder.Cell`** — `@Contended`, và đây chính là toàn bộ lý do `LongAdder` nhanh hơn `AtomicLong` khi contention cao. Nó không nhanh hơn về thuật toán; nó **tránh true sharing bằng striping, rồi tránh false sharing bằng padding**.
- `ConcurrentHashMap.CounterCell` — cùng kỹ thuật
- `ForkJoinPool.WorkQueue`
- Disruptor `Sequence`
- `Thread.threadLocalRandomSeed` và các field liền kề

### Phát hiện: `perf c2c` là công cụ duy nhất làm đúng việc này

```bash
perf c2c record -F 4000 -a -- sleep 10
perf c2c report --stdio
```

Nó liệt kê từng cache line có HITM cao, kèm offset trong line và địa chỉ instruction gây ra. Không có công cụ Java nào thay được, vì thông tin này chỉ tồn tại ở tầng PMU.

Tín hiệu gián tiếp rẻ hơn:

```bash
perf stat -e cache-misses,cycles,instructions,\
mem_load_l3_hit_retired.xsnp_hitm -p <pid>
```

Hoặc async-profiler: `-e cache-misses`.

**Dấu hiệu ở tầng cao:** throughput không tăng khi thêm core, hoặc thậm chí giảm. Nếu scale từ 4 lên 16 thread mà throughput đi ngang, false sharing hoặc true sharing là hai giả thuyết đầu tiên.

---

## A6. Bảng chi phí tham chiếu

| Thao tác | ~ns | Chu kỳ @3GHz | Overlap được? |
|---|---|---|---|
| L1 hit | 1 | 4 | Có |
| Branch mispredict | 5-7 | 15-20 | Không (flush pipeline) |
| L2 hit | 4 | 12 | Có |
| L3 hit (S) | 13 | 40 | Có |
| **L3 HITM (line ở M của core khác)** | 30-40 | ~100 | Một phần |
| DRAM local | 70-80 | ~220 | Có, nếu MLP > 1 |
| DRAM remote NUMA | 110-130 | ~350 | Có |
| Uncontended CAS (L1, E state) | 5-10 | 15-30 | Không |
| **Contended CAS** | 40-150 | - | Không |
| `volatile` write x86 (`lock addl`) | 7-15 | 20-45 | Không |
| Uncontended `synchronized` (thin lock) | ~20 | - | Không |
| **`synchronized` inflated + park/unpark** | 2.000-50.000 | - | Không |
| `System.nanoTime()` qua vDSO | 20-25 | - | - |
| `System.nanoTime()` khi clocksource != TSC | ~1.000 | - | - |
| Context switch | 2.000-5.000 | - | - |
| Minor page fault | ~1.000 | - | - |
| Major page fault (SSD) | 50.000-100.000 | - | - |
| THP direct compaction stall | 10⁵ - 10⁸ | - | - |

Hai điểm rút ra:

- **`synchronized` uncontended (~20ns) và inflated (~10µs) cách nhau 500 lần.** "`synchronized` chậm" là phát biểu vô nghĩa nếu không nói rõ contention. Chi phí lock là **bimodal**, không tuyến tính.
- Bảng này là công cụ ước lượng **trước khi đo**. Nếu bạn nghi một hot path chạy 500ns nhưng nó chỉ có 20 instruction và 1 cache miss, con số không khớp và bạn đang nhìn sai chỗ.

---

## Kiểm chứng và case

Bài này chưa có case production riêng. Trong các nguồn đã khảo sát tôi không tìm được bài kể lại sự cố đủ chi tiết về false sharing hay cache trong hệ thống Java, nên thay bằng số đo tự chạy được ở [Lab 4](08-lab-chay-duoc.md#lab-4-ba-thí-nghiệm-về-cache) và một ví dụ có sẵn trong JDK: `LongAdder` chia biến đếm thành nhiều ô và đệm từng ô bằng `@Contended`.

**Kiểm tra trên hệ thống của bạn**, theo thứ tự từ rẻ tới đắt:

1. Tăng gấp đôi số core mà throughput gần như không tăng: nghi có chia sẻ.
2. Tìm `AtomicLong` được cập nhật trong hot path bởi mọi request; thử thay bằng `LongAdder`.
3. `perf stat -e cycles,instructions -p <pid> -- sleep 10`: IPC dưới 1 là dấu hiệu đang chờ bộ nhớ.
4. `perf c2c` trên máy test có tải tương tự.

Phần lớn service gọi database sẽ dừng ở bước 1: thời gian nằm ở mạng và đĩa, không ở cache.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Ulrich Drepper, [What Every Programmer Should Know About Memory](https://people.freebsd.org/~lstewart/articles/cpumemory.pdf) (2007)
- [JEP 519: Compact Object Headers](https://openjdk.org/jeps/519)
- JDK 21, [`LongAdder`](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/concurrent/atomic/LongAdder.html)
- Linux, [`perf c2c`](https://man7.org/linux/man-pages/man1/perf-c2c.1.html)
- [perf-ninja](https://github.com/dendibakh/perf-ninja), bộ bài tập tối ưu CPU có đáp án (C++)

---

[⌂ Mục lục](README.md) · [← Phần 1 — Thuật ngữ](01-thuat-ngu.md) · [Phần 3 — Hệ điều hành →](03-he-dieu-hanh.md)
