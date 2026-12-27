# Tầng 0 — Nền tảng phần cứng, OS, I/O, mạng và phương pháp đo

> **Bản gộp toàn bộ, dùng để Ctrl+F.** Đọc theo trình tự: [00-README.md](00-README.md).

---

# Phần 1 — Thuật ngữ

~180 khái niệm nền tảng, nhóm theo lĩnh vực. Đây là **tài liệu tra cứu** — không cần đọc thuộc, nhưng nên lướt qua một lượt trước khi vào Phần 2, rồi mở song song để tra khi gặp từ lạ.

| | |
|---|---|
| **Cần nắm trước** | Không cần gì trước. |
| **Thời lượng gợi ý** | Lướt 30-45 phút. Sau đó dùng để tra cứu. |

---

## Trong phần này

- [0.1 Đơn vị và khái niệm đo lường cơ bản](#01-đơn-vị-và-khái-niệm-đo-lường-cơ-bản)
- [0.2 Bộ nhớ và cache](#02-bộ-nhớ-và-cache)
- [0.3 Cache coherence và memory ordering](#03-cache-coherence-và-memory-ordering)
- [0.4 Bộ nhớ ảo và hệ điều hành](#04-bộ-nhớ-ảo-và-hệ-điều-hành)
- [0.5 Tiến trình, luồng, scheduler](#05-tiến-trình-luồng-scheduler)
- [0.6 JVM, JIT và profiling](#06-jvm-jit-và-profiling)
- [0.7 Đo lường và kiến trúc hệ thống](#07-đo-lường-và-kiến-trúc-hệ-thống)
- [0.8 I/O và lưu trữ](#08-io-và-lưu-trữ)
- [0.9 Mạng](#09-mạng)

---

> **Đọc mục này trước.** Phần còn lại của tài liệu dùng các thuật ngữ ở đây mà không giải thích lại.
> Nhóm theo lĩnh vực chứ không xếp theo bảng chữ cái, vì các khái niệm giải thích lẫn nhau — đọc tuần tự trong mỗi nhóm sẽ dễ hiểu hơn.

## 0.1 Đơn vị và khái niệm đo lường cơ bản

**Chu kỳ CPU (clock cycle)**
Đơn vị thời gian nhỏ nhất của CPU. CPU 3GHz có 3 tỉ chu kỳ mỗi giây → **1 chu kỳ ≈ 0,33 nanosecond**. Mọi thao tác đều tính bằng chu kỳ: cộng hai số ~1 chu kỳ, đọc từ RAM ~200 chu kỳ.
*Vì sao quan trọng:* khi tài liệu nói "L1 hit tốn 4 chu kỳ, DRAM tốn 200 chu kỳ", nghĩa là đọc từ RAM lãng phí thời gian đủ để làm 200 phép cộng.

**Nanosecond (ns), microsecond (µs), millisecond (ms)**
`1 ms = 1.000 µs = 1.000.000 ns`. Thang đo hay dùng: cache ~1ns, RAM ~80ns, context switch ~3µs, GC pause ~20ms, request HTTP ~50ms.
*Mẹo ghi nhớ:* nếu 1 chu kỳ CPU là 1 giây thì đọc RAM là ~3 phút, đọc SSD là ~1 ngày.

**IPC (Instructions Per Cycle)**
Số lệnh CPU hoàn thành được trung bình mỗi chu kỳ. CPU hiện đại lý thuyết đạt 4-6. Thực tế code Java thường 1-2.
*Cách dùng:* **IPC < 1 là dấu hiệu CPU đang chờ bộ nhớ** (memory-bound), không phải đang tính toán. Đo bằng `perf stat`.

**Latency vs Throughput vs Bandwidth**
- **Latency**: một thao tác mất bao lâu (80ns để đọc một cache line)
- **Throughput**: bao nhiêu thao tác mỗi giây (100.000 request/s)
- **Bandwidth**: bao nhiêu byte mỗi giây (10 GB/s)

Ba đại lượng này **độc lập nhau**. Latency cao vẫn có thể throughput cao nếu làm được nhiều việc song song. Đây là ý chính của Little's Law bên dưới.

**Little's Law**
Định luật từ lý thuyết hàng đợi:

```
Số việc đang xử lý = Tốc độ đến × Thời gian xử lý
L = λ × W
```

Viết lại cho mục đích của chúng ta:

```
Throughput = Số việc song song / Latency
```

*Ví dụ:* nếu mỗi lần đọc RAM tốn 80ns nhưng CPU chạy được 12 lần đọc **song song**, thì throughput là `12 / 80ns` = 150 triệu lần đọc/giây, tức là chi phí *khấu hao* mỗi lần chỉ còn ~6,7ns.
*Vì sao quan trọng:* nó giải thích tại sao "đọc RAM tốn 80ns" không có nghĩa là 1000 lần đọc tốn 80µs. Nếu song song được thì rẻ hơn nhiều; nếu không song song được thì phải trả đủ.

**p50, p99, p999 (percentile)**
`p99 = 100ms` nghĩa là 99% request nhanh hơn 100ms, 1% chậm hơn. Còn gọi là "tail latency" (độ trễ phần đuôi).
*Vì sao dùng percentile thay vì trung bình:* trung bình che giấu phần đuôi. 99 request 1ms + 1 request 1000ms cho trung bình 11ms, trông ổn, nhưng 1% người dùng đã chờ 1 giây.

**Big-O / Asymptotic growth (tốc độ tăng tiệm cận)**
Ký hiệu mô tả chi phí của thuật toán **tăng nhanh cỡ nào khi dữ liệu lớn dần** (`n → ∞`). `O(n)` = tăng tuyến tính, `O(1)` = không đổi.
*Điều Big-O cố tình bỏ qua:* hằng số nhân và mọi chi phí phần cứng — cache, memory latency, MLP, prefetch, branch prediction, allocation, GC. Trên phần cứng hiện đại các "hằng số" đó chênh nhau tới 100 lần, đủ để một thuật toán `O(n)` chạy nhanh hơn `O(1)` trên toàn bộ dải `n` thực tế. Xem [mục A1](02-phan-cung.md#a1-memory-wall-và-littles-law-cho-bộ-nhớ).

**Constant factor (hệ số hằng)**
Phần chi phí bị Big-O bỏ qua. `O(n)` với hằng số 1ns/phần tử và `O(n)` với hằng số 80ns/phần tử có cùng ký hiệu nhưng chênh nhau 80 lần trong thực tế. Phần lớn công việc tối ưu hiệu năng là làm việc với hệ số hằng, không phải đổi độ phức tạp.

**Histogram**
Cấu trúc dữ liệu đếm số mẫu rơi vào từng khoảng giá trị (bucket). Cách duy nhất đúng để tính percentile khi gộp dữ liệu từ nhiều máy: gộp histogram rồi mới tính percentile, chứ không lấy trung bình các percentile.

---

## 0.2 Bộ nhớ và cache

**Memory wall (bức tường bộ nhớ)**
Hiện tượng: từ 1990 tới nay tốc độ CPU tăng ~1000 lần, nhưng tốc độ (latency) của RAM chỉ cải thiện vài lần. Khoảng cách ngày càng lớn giữa "CPU tính nhanh cỡ nào" và "lấy dữ liệu về nhanh cỡ nào".
*Hệ quả:* toàn bộ kiến trúc cache hiện đại tồn tại chỉ để **che giấu** khoảng cách này. Và trong phần lớn ứng dụng Java thực tế, bottleneck là chờ bộ nhớ chứ không phải thiếu sức tính.

**Cache (bộ nhớ đệm CPU)**
Bộ nhớ nhỏ và rất nhanh nằm ngay trên chip CPU, giữ bản sao dữ liệu hay dùng. Ba tầng:

| Tầng | Kích thước điển hình | Latency | Phạm vi |
|---|---|---|---|
| L1 | 32-48 KB | ~1 ns | Riêng mỗi core |
| L2 | 512 KB - 2 MB | ~4 ns | Riêng mỗi core |
| L3 | 8-64 MB | ~13 ns | Dùng chung cả socket |
| RAM | GB | ~80 ns | Toàn máy |

**Cache hit / cache miss**
*Hit*: dữ liệu cần đã có sẵn trong cache → nhanh. *Miss*: phải đi xuống tầng dưới → chậm. Mục tiêu tối ưu là tăng tỉ lệ hit.

**Cache line**
Cache **không** làm việc theo từng byte, mà theo khối cố định **64 byte**. Đọc 1 byte cũng kéo về cả 64 byte chứa nó.
*Hệ quả 1 (tốt):* đọc phần tử `array[0]` thì `array[1..7]` (nếu là `long`) đã có sẵn trong cache, miễn phí.
*Hệ quả 2 (xấu):* hai biến hoàn toàn không liên quan nằm cùng 64 byte sẽ "dính" nhau về mặt phần cứng → sinh ra **false sharing**.

**Spatial locality (tính cục bộ theo không gian)**
Xu hướng: nếu chương trình vừa truy cập địa chỉ X, nó rất có khả năng sắp truy cập X+1, X+2... Ví dụ: duyệt mảng.
Cache line 64B và prefetcher đều được thiết kế để khai thác tính chất này. **Cấu trúc dữ liệu liên tục (`long[]`) khai thác được; cấu trúc rải rác (`LinkedList`) thì không.**

**Temporal locality (tính cục bộ theo thời gian)**
Xu hướng: dữ liệu vừa dùng thì sắp dùng lại. Ví dụ: biến trong vòng lặp. Đây là lý do cache giữ lại dữ liệu thay vì vứt đi ngay.

**Prefetcher (bộ nạp trước)**
Mạch phần cứng quan sát pattern truy cập bộ nhớ và **đoán trước** để nạp sẵn dữ liệu vào cache. Nếu bạn duyệt mảng tuần tự, prefetcher nhận ra và nạp trước, làm cache miss gần như biến mất.
*Giới hạn quan trọng:* nó chỉ đoán được pattern đều đặn. Truy cập ngẫu nhiên (đi theo con trỏ) thì prefetcher bó tay. Ngoài ra prefetcher L2 của Intel **không vượt qua ranh giới page 4KB**.

**Adjacent line prefetcher**
Một loại prefetcher của Intel: khi nạp một cache line, nó nạp luôn line kề bên (cặp 128 byte). Vì thế đơn vị false sharing thực tế trên Intel thường là **128B chứ không phải 64B** — lý do `@Contended` mặc định pad 128 byte.

**Line fill buffer (LFB) / MSHR**
Hàng đợi phần cứng ghi lại các cache miss **đang chờ dữ liệu về**. Mỗi core có khoảng 10-16 entry. Đây là thứ cho phép CPU có nhiều lần chờ bộ nhớ **cùng lúc** thay vì chờ lần lượt.

**MLP (Memory-Level Parallelism)**
Số lượng truy cập bộ nhớ có thể "đang bay" song song. Bị giới hạn bởi số line fill buffer (~12).
- **MLP cao** (duyệt mảng tuần tự): 12 miss chồng lên nhau → chi phí khấu hao ~6,7ns/miss
- **MLP = 1** (pointer chasing): phải chờ xong cái này mới biết địa chỉ cái kia → trả đủ 80ns/miss

*Đây là khái niệm quan trọng nhất trong mục A1.* Chênh lệch giữa `long[]` và `List<Long>` chủ yếu là chênh lệch MLP, không phải chênh lệch dung lượng bộ nhớ.

**Dependent load / Pointer chasing (chuỗi truy cập phụ thuộc)**
Tình huống: địa chỉ của lần đọc sau **phụ thuộc vào giá trị** của lần đọc trước.

```java
node = node.next;   // phải đọc xong node mới biết node.next ở đâu
```

CPU không thể song song hoá được chuỗi này. Đây là kẻ giết chết MLP, và là lý do sâu xa vì sao `LinkedList` gần như luôn thua `ArrayList` trong thực tế dù Big-O có vẻ ngang nhau.

**Out-of-order execution (thực thi không theo thứ tự)**
CPU hiện đại không chạy lệnh đúng thứ tự trong code. Khi một lệnh đang chờ bộ nhớ, nó nhảy sang chạy các lệnh sau đó nếu chúng không phụ thuộc. Kết quả cuối cùng vẫn đúng theo góc nhìn của chính thread đó — nhưng **thread khác có thể quan sát thấy thứ tự khác**. Đây là một trong hai nguồn gốc của memory reordering (nguồn kia là compiler/JIT).

**Branch predictor (bộ dự đoán rẽ nhánh) và branch mispredict**
CPU đoán trước kết quả của `if` để tiếp tục nạp lệnh. Đoán đúng thì miễn phí; đoán sai (**mispredict**) thì phải xả toàn bộ pipeline, tốn ~15-20 chu kỳ.
*Liên quan tới benchmark:* trong benchmark dữ liệu đều đặn, predictor học thuộc và luôn đúng. Trong production dữ liệu ngẫu nhiên, nó đoán sai thường xuyên. Đây là một trong các lý do benchmark "nói dối".

**Burst transaction (giao dịch theo khối)**
DRAM không đọc từng byte mà truyền theo khối liên tiếp — chuẩn DDR truyền 8 lần × 8 byte = **64 byte** một lần. Đây chính là lý do vật lý khiến cache line được chọn là 64B: nó khớp với đơn vị truyền tối thiểu của RAM.

**Memory bandwidth (băng thông bộ nhớ)**
Tổng số byte/giây mà hệ thống có thể chuyển giữa RAM và CPU (thường 20-200 GB/s). Là **tài nguyên dùng chung** giữa tất cả core.
*Liên quan tới GC:* pha GC copy dữ liệu ồ ạt, dễ làm bão hoà bandwidth. Khi đó thêm GC thread không giúp gì — đây là lý do "copy throughput" trong GC log có thể thấp dù CPU còn rảnh.

**Alignment (căn lề địa chỉ)**
Yêu cầu một dữ liệu bắt đầu ở địa chỉ chia hết cho kích thước của nó (một `long` 8 byte nên nằm ở địa chỉ chia hết cho 8). Dữ liệu căn lề đúng nằm gọn trong một cache line; căn lề sai có thể nằm vắt qua hai line, tốn gấp đôi thao tác.
*Trong JVM:* mọi object đều được align 8 byte (`-XX:ObjectAlignmentInBytes`). Đó là lý do object 12 byte thực tế chiếm 16 byte.

**Padding (chèn đệm)**
Cố ý thêm byte thừa vào giữa hoặc sau các trường dữ liệu để chúng **không rơi vào cùng một cache line**. Là cách chữa false sharing.

```java
class Counter {
    volatile long value;      // 8 byte
    long p1,p2,p3,p4,p5,p6,p7; // 56 byte đệm → tổng 64B, chiếm trọn 1 line
}
```

Trong Java hiện đại dùng annotation `@Contended` thay vì tự đếm byte. **Chỉ pad trường bị nhiều thread ghi** — pad bừa làm phình bộ nhớ mà không được lợi gì.

---

## 0.3 Cache coherence và memory ordering

**Coherence (tính nhất quán cache)**
Mỗi core có cache riêng, nên cùng một địa chỉ có thể có nhiều bản sao. Coherence là cơ chế phần cứng đảm bảo: **mọi core luôn đồng ý về giá trị hiện tại của một địa chỉ cụ thể**. Hoàn toàn tự động, lập trình viên không phải làm gì.

**Ordering (thứ tự hiển thị)**
Khác coherence: đây là câu hỏi **thứ tự tương đối giữa các thao tác trên những địa chỉ khác nhau** như core khác quan sát được. Ordering **không** tự động — phải trả tiền bằng fence.

> **Đây là cặp khái niệm bị nhầm nhiều nhất trong tài liệu này.** Coherence = "cùng một địa chỉ, ai cũng thấy giống nhau" (miễn phí). Ordering = "hai địa chỉ khác nhau, ai thấy trước ai" (phải trả tiền). Câu "`volatile` flush cache" sai vì cache đã luôn coherent sẵn rồi.

**MESI**
Giao thức coherence phổ biến. Mỗi cache line ở một trong bốn trạng thái:

| Trạng thái | Nghĩa |
|---|---|
| **M**odified | Tôi đã sửa, dữ liệu này mới nhất, RAM còn cũ. Chỉ mình tôi có |
| **E**xclusive | Chỉ mình tôi có, chưa sửa, khớp với RAM |
| **S**hared | Nhiều core cùng có bản đọc, chưa ai sửa |
| **I**nvalid | Bản sao của tôi đã hỏng, phải lấy lại |

**RFO (Read For Ownership)**
Thao tác một core phải làm **trước khi được ghi** vào một cache line đang ở trạng thái Shared: gửi thông báo tới tất cả core khác yêu cầu vô hiệu hoá bản sao của họ, rồi chờ xác nhận. Tốn ~40-130ns. **Đây là chi phí thật của việc ghi vào dữ liệu dùng chung.**

**Invalidate (vô hiệu hoá)**
Thông điệp gửi tới các core khác: "bản sao cache line này của anh không còn dùng được nữa". Là bước trong RFO.

**HITM (Hit Modified)**
Tình huống: core A muốn đọc một cache line mà core B đang giữ ở trạng thái Modified. Dữ liệu phải chuyển từ cache của B sang A. Tốn 80-120 chu kỳ (~30-40ns) — **đắt hơn cả đọc từ RAM** trên nhiều hệ thống.
*Là chỉ báo chính của false sharing.* Công cụ `perf c2c` đo trực tiếp chỉ số này.

**Granularity of coherence (độ mịn của coherence)**
Phần cứng theo dõi trạng thái coherence ở mức **cả cache line 64B**, không phải từng biến. Nó không biết trong 64 byte đó có mấy biến và ai dùng biến nào.
*Đây chính là nguyên nhân gốc của false sharing:* hai biến độc lập bị phần cứng đối xử như một đơn vị, vì độ mịn của nó chỉ tới mức line.

**False sharing (chia sẻ giả)**
Hai (hoặc nhiều) biến **không liên quan gì đến nhau** về mặt logic nhưng vô tình nằm trong cùng một cache line. Nhiều thread mỗi thread ghi vào một biến riêng → phần cứng vẫn coi là tranh chấp → cache line "ping-pong" qua lại giữa các core, mỗi lần một RFO.
Kết quả: throughput sụt 5-20 lần mà nhìn code không thấy có gì sai.
*"Giả" ở đây nghĩa là:* chia sẻ chỉ tồn tại ở tầng phần cứng, không tồn tại ở tầng logic chương trình.

**True sharing (chia sẻ thật)**
Nhiều thread thực sự cùng đọc/ghi **đúng một biến**. Đây là tranh chấp thật, padding không cứu được. Cách chữa là đổi thuật toán (ví dụ: striping — chia thành nhiều biến con rồi cộng lại, chính là cách `LongAdder` làm).

**Store buffer (bộ đệm ghi)**
Hàng đợi nhỏ (~50-70 entry) trong CPU. Khi lệnh ghi được thực thi, thay vì chờ RFO hoàn tất (~100ns), CPU cho giá trị vào store buffer rồi chạy tiếp; việc ghi thật hoàn tất bất đồng bộ sau đó.
*Hệ quả:* giá trị đã "ghi" nhưng core khác **chưa nhìn thấy**. Đây là nguồn gốc chính của memory reordering trên x86.

**Store-to-load forwarding**
Khi chính core đó đọc lại địa chỉ mà nó vừa ghi, giá trị được lấy thẳng từ store buffer. Nhờ vậy, nhìn từ **bên trong** một thread mọi thứ luôn nhất quán — chỉ thread khác mới thấy bất thường.

**Invalidate queue (hàng đợi vô hiệu hoá)**
Đối xứng với store buffer, nhưng ở phía nhận: core nhận thông điệp invalidate, xếp vào hàng đợi và trả lời "đã nhận" ngay, xử lý thật sau. Trong khoảng thời gian đó nó vẫn đọc dữ liệu cũ. Là nguồn gốc của LoadLoad reordering trên các kiến trúc weak (ARM). x86 không dùng cơ chế này.

**Memory reordering (đảo thứ tự truy cập bộ nhớ)**
Thứ tự thao tác bộ nhớ mà thread khác quan sát được **khác** với thứ tự viết trong code. Có hai nguồn độc lập:
1. **Compiler/JIT** đảo thứ tự khi tối ưu (nguồn này thường mạnh hơn)
2. **Phần cứng** đảo do store buffer / invalidate queue / out-of-order

Bốn loại đảo có thể xảy ra: LoadLoad, LoadStore, StoreStore, **StoreLoad**.

**TSO (Total Store Order)**
Mô hình memory ordering của x86: chỉ cho phép **duy nhất** StoreLoad reordering, cấm ba loại kia. Là mô hình "mạnh", dễ lập trình. ARM/AArch64 dùng mô hình **weak**, cho phép cả bốn loại — nên code có bug đồng bộ chạy đúng trên x86 có thể hỏng trên ARM.

**Fence / Memory barrier (rào cản bộ nhớ)**
Lệnh CPU đặc biệt ra lệnh: "mọi thao tác bộ nhớ trước lệnh này phải hiển thị xong trước khi các thao tác sau nó bắt đầu". Đây là thứ `volatile`, `synchronized`, `AtomicXxx` thực sự sinh ra ở tầng assembly.
Trên x86, một `volatile write` biên dịch thành `lock addl $0,(%rsp)` — một full fence, tốn ~20-40 chu kỳ.

**`lock` prefix (x86)**
Tiền tố lệnh của x86 biến một lệnh thành thao tác nguyên tử (atomic) và đồng thời hoạt động như full fence. Xuất hiện trong `lock cmpxchg` (CAS), `lock addl` (fence của volatile write). Khi đọc assembly, thấy `lock` là biết đang có chi phí đồng bộ.

**CAS (Compare-And-Swap)**
Lệnh nguyên tử: "nếu ô nhớ này đang có giá trị A thì đổi thành B, còn không thì báo thất bại" — tất cả trong một thao tác không thể bị chen ngang. Là nền tảng của toàn bộ `java.util.concurrent.atomic`, của `ReentrantLock`, của fast path trong `synchronized`.
*Chi phí:* không tranh chấp ~5-10ns; có tranh chấp 40-150ns vì phải RFO.

**Atomic (nguyên tử)**
Thao tác không thể bị quan sát ở trạng thái nửa vời: hoặc chưa xảy ra, hoặc đã xong hoàn toàn.

**SIMD / Vectorization (vector hoá)**
Lệnh CPU xử lý nhiều phần tử dữ liệu cùng lúc (ví dụ cộng 8 số `int` bằng một lệnh). JIT tự động vectorize được một số vòng lặp đơn giản trên mảng.
*Liên quan tới safepoint:* code đã vectorize chạy rất nhanh trong vòng lặp và có thể không có điểm dừng bên trong, góp phần làm TTSP dài.

---

## 0.4 Bộ nhớ ảo và hệ điều hành

**Virtual memory (bộ nhớ ảo)**
Mỗi tiến trình thấy một không gian địa chỉ riêng, liên tục, rất lớn. OS + phần cứng MMU ánh xạ các địa chỉ ảo này sang địa chỉ vật lý thật. Tiến trình không bao giờ chạm trực tiếp vào RAM vật lý.

**Page (trang nhớ)**
Đơn vị quản lý bộ nhớ của OS, mặc định **4 KB** trên Linux/x86. Mọi ánh xạ ảo→vật lý đều theo đơn vị page.

**Page table và page table walk**
Bảng tra cứu ánh xạ ảo→vật lý, tổ chức nhiều tầng (x86-64 dùng 4 tầng). Khi cần dịch một địa chỉ chưa có trong TLB, phần cứng phải "đi bộ" qua 4 tầng bảng — tức là **4 lần truy cập bộ nhớ** chỉ để biết địa chỉ thật nằm đâu. Đó là **page table walk**, và nó rất đắt.

**TLB (Translation Lookaside Buffer)**
Cache chuyên dụng lưu kết quả dịch địa chỉ ảo→vật lý, để khỏi phải page table walk mỗi lần. Chứa được ~1500-2000 entry.

**TLB reach (tầm phủ của TLB)**
`số entry × kích thước page`. Với 2000 entry × 4KB = **8 MB**. Nghĩa là với heap Java 8GB, TLB chỉ phủ được 0,1% — mọi lần GC quét toàn heap đều gây TLB miss liên tục.
Dùng huge page 2MB thì reach nhảy lên ~4GB. **Đây là lý do first-principles vì sao huge page ảnh hưởng tới GC pause.**

**Huge page (trang nhớ lớn)**
Page kích thước 2MB (thay vì 4KB) hoặc 1GB. Ít page hơn → ít entry TLB hơn cho cùng lượng bộ nhớ → TLB reach lớn hơn → ít page table walk hơn.

**THP (Transparent Huge Pages)**
Cơ chế Linux tự động gộp các page 4KB thành huge page 2MB mà ứng dụng không cần biết. "Trong suốt" là ưu điểm nhưng cũng là nhược điểm: nó có thể gây stall bất ngờ mà ứng dụng không kiểm soát được.

**hugetlbfs**
Cách dùng huge page **tường minh**: reserve sẵn một lượng huge page lúc boot, ứng dụng xin dùng rõ ràng. Không có bất ngờ, không bị fragmentation, đổi lại phức tạp về vận hành.

**Fragmentation (phân mảnh bộ nhớ)**
RAM còn trống tổng cộng nhiều nhưng không còn vùng **liên tục** đủ lớn. Máy chạy lâu càng phân mảnh nặng. Là lý do vì sao xin huge page 2MB có thể thất bại dù `free -h` báo còn nhiều RAM.

**Compaction (dồn nén bộ nhớ)**
Kernel di chuyển các page đang dùng để gom vùng trống liên tục. **Direct compaction** = làm ngay trong lúc tiến trình đang xin bộ nhớ, tiến trình phải đứng chờ (có thể hàng trăm ms tới vài giây). Đây là cơ chế gây stall của `THP=always` + `defrag=always`.

**Page fault (lỗi trang)**
Xảy ra khi truy cập một địa chỉ ảo chưa được ánh xạ tới page vật lý. Kernel xử lý rồi cho tiếp tục.
- **Minor page fault**: chỉ cần cấp một page vật lý mới và zero nó. ~1µs. Bình thường, xảy ra rất nhiều lúc khởi động.
- **Major page fault**: dữ liệu phải đọc từ đĩa (swap hoặc file). ~50-100µs với SSD, hàng ms với HDD. **Với JVM đây là thảm hoạ.**

**Demand paging (cấp phát theo nhu cầu)**
Chiến lược mặc định: OS chỉ cấp page vật lý thật khi chương trình **chạm** vào lần đầu, không cấp lúc `mmap`. Vì thế JVM khởi động rất nhanh nhưng trả chi phí rải rác trong vài phút đầu — nguồn gốc của latency spike lúc warmup.

**Reserved / Committed / RSS / Touched** *(bốn con số hay bị nhầm)*

| Khái niệm | Nghĩa | Xem ở đâu |
|---|---|---|
| **Reserved** (virtual) | Vùng địa chỉ đã đặt chỗ, có thể chưa có RAM thật nào | `VmSize`, cột VIRT của `top` |
| **Committed** | JVM cam kết sẽ dùng, đã cho phép đọc/ghi | GC log |
| **RSS** (Resident Set Size) | **RAM vật lý thật** đang chiếm | `VmRSS`, cột RES |
| **Touched** | Số page đã bị chạm ít nhất một lần | ≈ RSS |

Kernel quyết định OOMKill dựa trên **RSS**, không phải VIRT. Cột VIRT gần như vô dụng với JVM.

**mmap / mprotect / madvise**
Ba lời gọi hệ thống về bộ nhớ:
- `mmap`: đặt chỗ (reserve) một vùng địa chỉ ảo
- `mprotect`: đổi quyền của vùng đó (đọc/ghi/thực thi). JVM dùng để commit heap, và cũng dùng để tạo trang polling của safepoint
- `madvise`: gợi ý cho kernel về cách dùng vùng nhớ (ví dụ `MADV_HUGEPAGE` = "hãy dùng huge page ở đây")

**Address space (không gian địa chỉ)**
Toàn bộ dải địa chỉ ảo mà một tiến trình nhìn thấy. Trên x86-64 thực tế dùng 47-bit (128TB). Chia thành nhiều vùng có tính chất khác hẳn nhau: text/data, native heap (`brk`), vùng `mmap` (nơi Java heap thực sự nằm), stack của từng thread.

**Stack (ngăn xếp) — góc nhìn bộ nhớ**
Vùng nhớ riêng của mỗi thread, chứa khung gọi hàm và biến cục bộ. Cấp phát chỉ là dịch một con trỏ, giải phóng tự động khi return. **Riêng thread nên không có coherence traffic, và đỉnh stack gần như luôn nằm sẵn trong L1** — đây là lý do dữ liệu trên stack nhanh hơn trên heap nhiều hơn con số "tránh được một lần cấp phát".

**Heap — ba nghĩa khác nhau, đừng nhầm**
- **Java heap**: vùng anonymous `mmap` do JVM quản lý và GC. Giới hạn bởi `-Xmx`
- **Native heap / C heap**: vùng do `malloc` của glibc quản lý, JVM không biết gì về nó. Nơi JNI, thư viện native, và một số cấu trúc nội bộ của JVM cấp phát
- **Vùng "heap" của OS** (`brk`): vùng địa chỉ mọc lên từ cuối phân đoạn data. **Java heap KHÔNG nằm ở đây** — nó là `mmap`

*Khi ai đó nói "heap đầy", phải hỏi lại là heap nào.* Java heap đầy → `OutOfMemoryError`, heap dump có ích. Native heap phình → OOMKilled, heap dump vô dụng, phải dùng NMT.

**Page frame (khung trang)**
Một page **vật lý** trong RAM. Page (ảo) được ánh xạ tới page frame (vật lý). Nhiều page ảo của nhiều tiến trình có thể cùng trỏ vào một page frame — đó là cơ chế của page cache dùng chung và copy-on-write.

**mmap — anonymous vs file-backed**
- **Anonymous**: không gắn với file nào, nội dung khởi tạo bằng 0. Java heap, metaspace, thread stack đều là loại này
- **File-backed**: gắn với một file trên đĩa. Thư viện `.so`, CDS archive, `MappedByteBuffer`. **Nhiều tiến trình map cùng file thì dùng chung page vật lý** — 50 JVM chỉ tốn một bản `libjvm.so` trong RAM

**MAP_PRIVATE vs MAP_SHARED**
- **MAP_PRIVATE**: thay đổi của tôi không ai thấy, và được thực hiện bằng **copy-on-write**
- **MAP_SHARED**: thay đổi hiển thị với mọi tiến trình cùng map, và ghi xuống file

**Copy-on-write (COW)**
Kỹ thuật "sao chép lười": khi cần nhân bản một vùng nhớ, kernel không copy gì, chỉ cho hai bên trỏ vào **cùng page vật lý** và đánh dấu read-only. Chỉ khi một bên ghi, page fault mới kích hoạt và kernel copy **đúng page đó**.
*Ba chỗ gặp trong JVM:* `fork()` khi gọi `Runtime.exec()` (JDK 13+ dùng `posix_spawn` để tránh), CDS archive chia sẻ metadata class giữa nhiều JVM, và `MAP_PRIVATE` file-backed nói chung.

**PSS (Proportional Set Size)**
Biến thể của RSS có chia đều page dùng chung: một page được 4 tiến trình dùng thì mỗi tiến trình tính 1/4. Vì COW và page cache dùng chung, **cộng RSS của mọi tiến trình có thể vượt RAM vật lý** mà máy vẫn bình thường — lúc đó PSS mới là con số đúng. Xem `/proc/<pid>/smaps_rollup`.

**Overcommit**
Chính sách Linux cho phép hứa nhiều bộ nhớ hơn thực có (`vm.overcommit_memory`), vì đa số chương trình không chạm hết chỗ đã xin. JVM khai thác điều này để `mmap` toàn bộ `-Xmx` lúc khởi động. *Trong container có `memory.max` thì lời hứa này không cứu bạn:* chạm tới đâu tính tới đó.

**MappedByteBuffer / Zero-copy**
`FileChannel.map()` tạo file-backed mapping: đọc file mà **không copy** từ page cache sang buffer ứng dụng. Là cơ chế "zero-copy" mà Kafka hay được nhắc.
*Hai bẫy:* truy cập page chưa nạp gây **major page fault** — nếu rơi vào lúc GC đang STW thì pause nổ; và trước Java 21 không có cách unmap tất định (chỉ giải phóng khi `Cleaner` chạy).

**CDS (Class Data Sharing)**
Cơ chế JVM lưu sẵn metadata class đã parse vào một archive, rồi `mmap` nó `MAP_PRIVATE` file-backed. Nhiều JVM trên cùng máy chia sẻ page vật lý nhờ COW. Giảm startup time và RSS tổng.

**Page cache (bộ đệm trang của OS)**
RAM mà kernel dùng để lưu đệm nội dung file. Khi bạn `write()`, dữ liệu vào page cache và hàm trả về ngay; kernel ghi xuống đĩa sau (**writeback**).

**Dirty page (trang bẩn)**
Page trong page cache đã bị sửa nhưng chưa ghi xuống đĩa. Khi tỉ lệ dirty vượt `vm.dirty_ratio` (mặc định 20%), kernel **chặn** tiến trình đang gọi `write()` cho tới khi flush bớt — Java thread đứng im mà không có log nào của JVM ghi nhận.

**Swap**
Cơ chế kernel đẩy page ít dùng ra đĩa để giải phóng RAM. Với ứng dụng thường thì chấp nhận được; với JVM là thảm hoạ vì GC phải quét toàn bộ live set, gặp page bị swap out là major page fault ngay trong lúc đang stop-the-world.

**NUMA (Non-Uniform Memory Access)**
Máy nhiều socket CPU, mỗi socket có RAM "gần" riêng. Truy cập RAM của socket khác phải đi qua đường nối giữa socket (**interconnect**), chậm hơn 50-70%.
**First-touch policy**: page vật lý được cấp trên node của thread **chạm đầu tiên**, không phải thread cấp phát.

---

## 0.5 Tiến trình, luồng, scheduler

**Process (tiến trình)**
Một chương trình đang chạy, kèm **không gian địa chỉ ảo riêng**. Hai process không thấy bộ nhớ của nhau (trừ khi cố ý chia sẻ). Một JVM = một process.
*Cái process sở hữu:* bộ nhớ ảo, file descriptor, quyền hạn, PID.

**Thread (luồng)**
Một dòng thực thi bên trong process. Nhiều thread trong cùng process **dùng chung toàn bộ bộ nhớ**, nhưng mỗi thread có **stack riêng** và bộ thanh ghi riêng.
*Cái thread sở hữu:* stack, program counter, thanh ghi, trạng thái scheduler.
*Đây là đơn vị mà scheduler xếp lịch* — kernel xếp lịch cho thread, không phải cho process.

> **Process ≠ Thread ≠ CPU core.** Ba thứ hoàn toàn khác nhau: process là *không gian bộ nhớ*, thread là *dòng thực thi*, core là *phần cứng thực sự chạy*. Số thread không liên quan gì tới số core.

**Thread stack**
Vùng nhớ riêng của mỗi thread chứa biến cục bộ và khung gọi hàm. Mặc định JVM reserve **1MB mỗi thread** (`-Xss`), nhưng RSS thật chỉ bằng số page đã chạm (thường vài chục KB).
*Hai chi phí ẩn:* (1) 4000 thread = 4GB địa chỉ ảo reserve; (2) **stack của mọi thread đều là GC root** — GC phải quét hết ở mỗi lần STW, nên nhiều thread làm dài pause và TTSP.

**CPU core (nhân vật lý) / Logical core / SMT / Hyper-Threading**
- **Physical core**: một đơn vị tính toán thật, có ALU và L1/L2 riêng
- **SMT / Hyper-Threading**: một core vật lý giả lập thành 2 **logical core**, chia sẻ ALU và cache. Máy 32 core vật lý báo cáo 64 logical core
- OS và JVM (`Runtime.availableProcessors()`) đếm **logical core**

*Cảnh báo:* 2 logical core **không** cho gấp đôi năng lực. Với workload CPU-bound, SMT thường chỉ thêm 10-30%. Với workload nhiều cache miss thì lợi hơn (một luồng chờ bộ nhớ thì luồng kia dùng ALU). Nhưng chúng cạnh tranh L1/L2, nên có thể làm p99 xấu đi — nhiều hệ thống latency-critical tắt hẳn SMT.

**Concurrency vs Parallelism (đồng thời vs song song)** — *cặp khái niệm bị nhầm nhiều nhất*
- **Concurrency (đồng thời)**: nhiều tác vụ **đang trong quá trình xử lý** cùng lúc, xen kẽ nhau. Chỉ cần 1 core vẫn có concurrency.
- **Parallelism (song song)**: nhiều tác vụ **thực sự chạy cùng một khoảnh khắc** trên nhiều core.

*Trần cứng của parallelism = số core khả dụng.* Concurrency không có trần đó — nhưng nó cũng không tạo ra thêm năng lực tính toán. `newFixedThreadPool(1000)` cho bạn concurrency 1000, parallelism vẫn bằng số core.

**Time slice / Quantum (lát thời gian)**
Khoảng thời gian scheduler cho một thread chạy trước khi xem xét chuyển sang thread khác. Trên Linux là giá trị động, thường vài trăm µs tới vài ms.

**Preemption (trưng dụng)**
Scheduler **cưỡng chế** lấy lại CPU của một thread đang chạy để trao cho thread khác. Sinh ra involuntary context switch. Đối lập với việc thread tự nhường (voluntary).

**Runnable vs Blocked**
- **Runnable**: sẵn sàng chạy, đang xếp hàng trong runqueue chờ core
- **Blocked/Waiting**: đang chờ sự kiện (I/O xong, lock được thả), **không** chiếm chỗ trong runqueue

*Phân biệt này quyết định trong chẩn đoán:* 1000 thread nhưng 995 đang blocked thì scheduler không hề bận. 1000 thread cùng runnable trên 2 core mới là vấn đề.

**Kernel space / User space**
Hai chế độ chạy. Code ứng dụng chạy ở user space, không được đụng trực tiếp phần cứng. Muốn làm gì với phần cứng (đọc file, gửi mạng, xin bộ nhớ) phải nhờ kernel qua **syscall**.

**Syscall (lời gọi hệ thống)**
Lời gọi từ user space vào kernel. Tốn ~100-1000ns cho việc chuyển chế độ, đắt hơn nhiều so với gọi hàm thường (~1ns).

**vDSO (virtual Dynamic Shared Object)**
Thủ thuật của Linux: một số syscall đơn giản như "mấy giờ rồi" được kernel ánh xạ vào không gian của tiến trình, chạy hoàn toàn ở user space, **không phải chuyển chế độ**.
*Vì sao quan trọng:* `System.nanoTime()` qua vDSO tốn ~20ns; nếu vDSO không dùng được (clocksource không phải TSC) thì thành syscall thật, ~1000ns — chậm 50 lần, làm hỏng mọi phép đo.

**Clocksource**
Nguồn đồng hồ mà kernel dùng để đo thời gian. `tsc` (Time Stamp Counter, bộ đếm ngay trên CPU) là nhanh nhất và dùng được vDSO. `hpet`, `xen`, `acpi_pm` chậm hơn 50-100 lần.
Kiểm tra: `cat /sys/devices/system/clocksource/clocksource0/current_clocksource`

**Scheduler (bộ định thời)**
Thành phần kernel quyết định thread nào chạy trên core nào, lúc nào. Linux dùng CFS (< 6.6) hoặc EEVDF (≥ 6.6).

**Runqueue (hàng đợi chạy)**
Danh sách các thread **sẵn sàng chạy** nhưng đang chờ tới lượt. Runqueue dài = thiếu CPU. Là chỉ số **saturation** của CPU, quan trọng hơn chỉ số utilization (%CPU).

**Context switch (chuyển ngữ cảnh)**
Việc scheduler chuyển core từ thread này sang thread khác: lưu trạng thái cũ, nạp trạng thái mới. Tốn 2-5µs, nhưng chi phí thật lớn hơn vì cache và TLB của thread mới đang "lạnh".
- **Voluntary**: thread tự nhường (chờ I/O, chờ lock). Nhiều = nhiều blocking.
- **Involuntary**: bị scheduler cướp. Nhiều = quá tải hoặc bị throttle.

**cgroup (control group)**
Cơ chế Linux giới hạn tài nguyên cho một nhóm tiến trình. Là nền tảng của mọi giới hạn CPU/memory trong Docker và Kubernetes.

**CPU quota và period**
Cách cgroup giới hạn CPU: "trong mỗi **period** (mặc định 100ms), nhóm này được dùng tối đa `quota` mili-giây CPU-time".
`limits.cpu: 2` → quota 200ms / period 100ms.

**Throttling (bóp CPU)**
Khi nhóm dùng hết quota trước khi hết period, kernel **đóng băng toàn bộ nhóm** cho tới đầu period sau. Có thể đứng im tới 100ms.
*Vì sao nguy hiểm với JVM:* GC dùng nhiều thread song song, đốt sạch quota rất nhanh, kéo theo cả ứng dụng bị đóng băng. Kiểm tra bằng `nr_throttled` trong `/sys/fs/cgroup/cpu.stat`.

**OOMKilled vs OutOfMemoryError** *(hai thứ hoàn toàn khác nhau)*

| | OOMKilled | OutOfMemoryError |
|---|---|---|
| Ai gây | Kernel (cgroup vượt `memory.max`) | JVM |
| Cơ chế | SIGKILL, giết ngay lập tức | Exception Java |
| Có stack trace? | **Không** | Có |
| Có heap dump? | **Không** | Có, nếu bật `HeapDumpOnOutOfMemoryError` |
| Nguyên nhân điển hình | Bộ nhớ **ngoài heap** phình | Heap không đủ |

*Hệ quả chẩn đoán:* container OOMKilled mà heap chỉ dùng 40% → heap dump vô dụng, phải dùng NMT.

**futex (fast userspace mutex)**
Cơ chế khoá của Linux có hai đường:
- **Fast path** (không tranh chấp): CAS trong user space, **không có syscall**, ~20ns
- **Slow path** (có tranh chấp): syscall `futex(FUTEX_WAIT)`, thread bị đưa ra khỏi runqueue, ~2-50µs

Chênh lệch 100-1000 lần giữa hai đường là lý do chi phí lock là **bimodal**.

**Bimodal (hai chế độ)**
Đặc tính có hai vùng giá trị tách biệt hẳn, không có vùng ở giữa. Chi phí `synchronized` là bimodal: hoặc ~20ns (fast path), hoặc ~10µs (park/unpark). Không có "hơi chậm".
*Hệ quả:* đồ thị throughput theo số thread có dạng **cliff** (vực) — ổn định rồi sụp đột ngột, không suy giảm dần.

**Spin (quay vòng chờ)**
Thay vì ngủ ngay, thread lặp vô ích một lúc để chờ lock được thả. Đáng làm nếu critical section ngắn hơn chi phí park+unpark. JVM dùng **adaptive spinning** — tự điều chỉnh số vòng spin theo lịch sử của từng lock.

**park / unpark**
Cơ chế của Java để đưa thread vào trạng thái ngủ (`park`) và đánh thức (`unpark`). Bên dưới là futex trên Linux.

**Capability (Linux)**
Quyền hạn chi tiết được tách nhỏ từ quyền root. Ví dụ `PERFMON` cho phép dùng `perf` mà không cần root hoàn toàn. Cần biết khi muốn profile trong container.

---

## 0.6 JVM, JIT và profiling

**JIT (Just-In-Time compiler)**
Trình biên dịch chạy **lúc runtime**, dịch bytecode thành mã máy khi phát hiện đoạn code đó chạy nhiều. Đây là lý do Java chạy nhanh dần lên sau khi khởi động.

**Tiered compilation, C1 và C2**
JVM biên dịch theo nhiều tầng:
- **Interpreter**: chạy bytecode trực tiếp, chậm 20-100 lần
- **C1** (~1500 lần gọi): biên dịch nhanh, tối ưu vừa phải, đồng thời **thu thập profile**
- **C2** (~10000 lần gọi): biên dịch chậm, tối ưu tối đa, dựa trên profile mà C1 thu được

**Warmup (khởi động nóng)**
Giai đoạn đầu khi code còn chạy ở interpreter/C1, chưa đạt hiệu năng đỉnh. **Mọi phép đo không có warmup là đo compiler chứ không đo code.**

**Inline (nội tuyến hoá)**
JIT thay lời gọi hàm bằng chính thân hàm đó. Là **tối ưu quan trọng nhất** vì nó mở đường cho mọi tối ưu khác (escape analysis, lock elision chỉ hoạt động sau khi inline). Giới hạn: `FreqInlineSize` 325 bytecode, `MaxInlineSize` 35.

**Call site (điểm gọi)**
Một vị trí cụ thể trong code có lời gọi hàm. JIT thu thập profile theo từng call site, không theo từng method.

**Monomorphic / Bimorphic / Megamorphic**
Đặc tính của một call site theo số kiểu thực tế nó gặp:
- **Monomorphic** (1 kiểu): JIT inline được → nhanh nhất
- **Bimorphic** (2 kiểu): còn xử lý được
- **Megamorphic** (≥3 kiểu): không inline được → mọi tối ưu phụ thuộc inline biến mất

*Vì sao quan trọng cho benchmark:* trong microbenchmark thường monomorphic; trong production cùng interface có 5 implementation → megamorphic → kết quả benchmark không còn đúng.

**Deoptimization (deopt)**
JIT tối ưu dựa trên giả định ("class này chưa ai kế thừa"). Khi giả định bị phá (một class mới được load), mã đã tối ưu bị vứt bỏ và quay về interpreter. Deopt gây safepoint.

**OSR (On-Stack Replacement)**
Biên dịch một vòng lặp đang chạy dở và thay thế ngay giữa chừng. Chất lượng mã thường kém hơn biên dịch bình thường — một lý do nữa khiến benchmark tự viết không đáng tin.

**Escape analysis (phân tích thoát)**
JIT phân tích xem một object có "thoát" ra khỏi phạm vi method không. Nếu không thoát, có thể áp dụng:
- **Scalar replacement**: xoá hẳn object, chỉ giữ các trường như biến cục bộ trong thanh ghi → **không cấp phát heap nào cả**
- **Lock elision**: xoá bỏ `synchronized` vì không ai khác thấy object này

*Cách kiểm chứng duy nhất:* JMH `-prof gc`, xem `gc.alloc.rate.norm`. Bằng `0 B/op` nghĩa là đã scalar-replace thành công.

**Safepoint (điểm an toàn)**
Điểm trong mã đã biên dịch mà tại đó JVM biết chính xác chỗ nào trên stack đang chứa tham chiếu object. GC và nhiều thao tác khác chỉ chạy được khi mọi thread đã dừng tại safepoint.

**TTSP (Time To Safe Point)**
Thời gian từ lúc JVM yêu cầu dừng tới lúc thread cuối cùng thực sự dừng. **Không nằm trong GC pause time** nhưng ứng dụng vẫn đứng im trong khoảng đó. Là nguyên nhân của rất nhiều pause "không giải thích được".

**STW (Stop-The-World)**
Trạng thái mọi Java thread bị dừng để VM làm việc gì đó (thường là GC).

**Live set (tập sống)**
Tổng dung lượng các object **còn được tham chiếu** (chưa phải rác) tại một thời điểm. Chi phí của pha mark trong GC tỉ lệ với live set, không tỉ lệ với kích thước heap.

**Allocation rate / Promotion rate**
- **Allocation rate**: tốc độ tạo object mới, MB/s. Quyết định GC chạy thường xuyên cỡ nào.
- **Promotion rate**: tốc độ object "sống sót" được chuyển từ young gen lên old gen. **Đây mới là con số quyết định GC có đau hay không.**

**TLAB (Thread-Local Allocation Buffer)**
Mỗi thread được cấp riêng một vùng nhỏ trong eden để cấp phát object mà không cần đồng bộ với thread khác. Nhờ vậy cấp phát trong Java thường chỉ là tăng một con trỏ, rẻ hơn `malloc` của C.

**NMT (Native Memory Tracking)**
Tính năng JVM theo dõi bộ nhớ **ngoài heap**: metaspace, code cache, thread stack, cấu trúc GC, direct buffer. Bật bằng `-XX:NativeMemoryTracking=summary`, xem bằng `jcmd VM.native_memory`.
*Là công cụ đúng cho ca OOMKilled mà heap còn trống.*

**JMH (Java Microbenchmark Harness)**
Framework benchmark chính thức của OpenJDK. Cần thiết vì JIT có quá nhiều cách phá hỏng benchmark tự viết (xoá dead code, gấp hằng số, hoisting...).

**Blackhole**
Đối tượng của JMH dùng để "tiêu thụ" kết quả tính toán, ngăn JIT nhận ra kết quả không được dùng rồi xoá luôn cả phép tính.

**`@Fork`**
Chỉ thị JMH chạy mỗi benchmark trong một **JVM mới hoàn toàn**. Cần thiết vì profile của JIT bị "nhiễm bẩn" giữa các benchmark chạy chung JVM (call site thành megamorphic).

**Profiler: sampling vs instrumentation**
- **Sampling**: định kỳ chụp lại stack của các thread. Overhead thấp, nhưng chỉ thấy được cái đủ phổ biến.
- **Instrumentation**: chèn mã đo vào từng method. Chính xác hơn nhưng overhead cao và làm méo kết quả.

**Safepoint bias (thiên lệch safepoint)**
Khuyết tật của các profiler dùng JVMTI `GetAllStackTraces`: chúng chỉ lấy mẫu được **tại safepoint**, nên bỏ sót đúng những vòng lặp nóng mà JIT đã loại bỏ safepoint poll. Kết quả: profile trông hợp lý nhưng chỉ sai chỗ.
**async-profiler** tránh được nhờ dùng `AsyncGetCallTrace` + perf_events.

**Wall-clock vs CPU profiling**
- **CPU mode**: chỉ lấy mẫu thread đang **chạy trên CPU**. Tìm ra hot code.
- **Wall-clock mode**: lấy mẫu cả thread đang **chờ**. Tìm ra bottleneck I/O, lock, pool — thứ mà CPU mode hoàn toàn mù.

**PMU (Performance Monitoring Unit)**
Bộ đếm phần cứng trong CPU đếm các sự kiện: cache miss, branch mispredict, chu kỳ, HITM... Là nguồn dữ liệu của `perf`. Thông tin này **chỉ tồn tại ở tầng phần cứng**, không công cụ Java thuần nào lấy được.

---

## 0.7 Đo lường và kiến trúc hệ thống

**Load generator (bộ phát tải)**
Công cụ tạo request giả để đo hệ thống: wrk, wrk2, JMeter, Gatling, k6, Vegeta.

**Closed-loop vs Open-loop** *(phân biệt quan trọng nhất trong đo latency)*
- **Closed-loop**: N thread, mỗi thread gửi request → **chờ trả lời** → gửi tiếp. Tốc độ phát tải **phụ thuộc** vào tốc độ hệ thống. Khi hệ thống chậm, tải tự động giảm.
- **Open-loop**: phát request theo tốc độ cố định, **bất kể** hệ thống trả lời nhanh hay chậm. Giống người dùng thật.

Closed-loop gây coordinated omission.

**Coordinated omission (bỏ sót có phối hợp)**
Sai lầm đo lường: khi hệ thống chậm lại, bộ đo cũng tự động chậm theo, nên **đúng lúc hệ thống tệ nhất thì lấy được ít mẫu nhất**. Kết quả: p99 bị đánh giá thấp 10-100 lần.
*Nguy hiểm nhất ở chỗ:* kết quả sai vẫn trông rất hợp lý, không có cảnh báo gì.

**HdrHistogram**
Thư viện histogram được thiết kế cho đo latency: ghi giá trị với chi phí O(1) không cấp phát bộ nhớ, giữ được độ chính xác cao ở phần đuôi, và có cơ chế bù coordinated omission.

**Fan-out**
Một request tới hệ thống sinh ra N request song song tới các service con, và phải **chờ tất cả** trả lời.

**Tail amplification (khuếch đại phần đuôi)**
Hệ quả toán học của fan-out: nếu mỗi service con có p99 = 100ms và fan-out tới 10 service, thì ~10% request tổng sẽ chạm ít nhất một tail.
`P(không chạm tail nào) = 0.99^10 = 0.904`
**p99 của service con trở thành p90 của request tổng.**

**Hedged request (request phòng hờ)**
Kỹ thuật chống tail: nếu request đầu chưa trả lời sau ngưỡng p95, gửi thêm một request nữa tới replica khác, lấy cái nào về trước. Đổi ~5% tải để cải thiện tail đáng kể.

**SLO / SLI**
- **SLI** (Service Level Indicator): chỉ số đo được, ví dụ "p99 latency"
- **SLO** (Service Level Objective): mục tiêu đặt ra cho chỉ số đó, ví dụ "p99 < 200ms trong 99,9% thời gian"

**USE method**
Phương pháp chẩn đoán của Brendan Gregg: với **mỗi** tài nguyên, kiểm tra ba thứ:
- **U**tilization: đang dùng bao nhiêu phần trăm
- **S**aturation: có bao nhiêu việc đang **xếp hàng chờ**
- **E**rrors: có lỗi không

*Điểm cốt lõi:* **saturation là tín hiệu dẫn trước, utilization là tín hiệu trễ.** CPU 70% với runqueue dài đã là vấn đề; CPU 95% với runqueue rỗng thì không.

**Canary thread / Stall detector**
Một thread nhỏ chạy nền, cứ 1ms lại "thức dậy" và đo xem nó thực sự ngủ bao lâu. Chênh lệch giữa dự kiến và thực tế chính là thời gian ứng dụng bị đứng — **bất kể nguyên nhân là GC, safepoint, throttling hay page fault**.
*Giá trị:* nó không nói cho bạn biết nguyên nhân, nhưng nó phân loại được tầng. Canary im lặng mà request vẫn chậm → vấn đề ở tầng ứng dụng, không phải JVM/OS.

**JFR (JDK Flight Recorder)**
Hệ thống ghi sự kiện tích hợp sẵn trong JVM, overhead rất thấp (~1%). Ghi lại GC, safepoint, allocation, lock, I/O... trên **cùng một trục thời gian**, nên rất mạnh để tìm mối tương quan.

**async-profiler**
Profiler mã nguồn mở dùng `AsyncGetCallTrace` + perf_events. Không bị safepoint bias, thấy được cả Java frame lẫn native frame, hỗ trợ nhiều chế độ: `cpu`, `wall`, `alloc`, `lock`, `cache-misses`.

**Flame graph (đồ thị ngọn lửa)**
Cách trực quan hoá dữ liệu profiler: trục ngang là **tỉ lệ thời gian** (không phải thời gian trôi), trục dọc là độ sâu stack. Thanh càng rộng = càng tốn thời gian. Tìm các "cao nguyên" rộng ở phía trên.


---

---

## 0.8 I/O và lưu trữ

**VFS (Virtual File System)**
Lớp trừu tượng của kernel cho phép cùng một `read()`/`write()` hoạt động trên ext4, XFS, NFS, tmpfs... Ứng dụng không cần biết filesystem nào bên dưới.

**Buffered I/O**
Chế độ mặc định: dữ liệu đi qua **page cache** của kernel. `write()` trả về ngay khi vào page cache, chưa xuống đĩa.

**`fsync()` / `fdatasync()`**
Syscall buộc dữ liệu của một file thực sự xuống thiết bị bền vững.
- `fsync`: dữ liệu **và** toàn bộ metadata (mtime, size...)
- `fdatasync`: dữ liệu và chỉ phần metadata cần để đọc lại được — **rẻ hơn**, đủ dùng khi file đã preallocate

*Đặc tính quan trọng nhất:* **`fsync` là một hàng rào, không phải một phép chuyển dữ liệu.** Chi phí không tỉ lệ với lượng byte — ghi 4KB rồi fsync và ghi 4MB rồi fsync tốn gần bằng nhau. Đây là nền tảng của group commit.

*Trong Java:* `channel.force(true)` ≈ `fsync`, `channel.force(false)` ≈ `fdatasync`. **`flush()` của stream KHÔNG phải fsync** — nó chỉ đẩy từ buffer JVM xuống page cache.

**Group commit**
Kỹ thuật gom nhiều transaction vào **một** lần `fsync`. Vì fsync là hàng rào có chi phí cố định, gom 100 transaction làm throughput tăng 100 lần trong khi latency mỗi transaction gần như không đổi. Chính là Little's Law áp dụng cho I/O.

**`O_DIRECT`**
Cờ mở file yêu cầu bỏ qua page cache, đọc/ghi thẳng giữa buffer ứng dụng và thiết bị. Tránh double-buffering, nhưng đòi hỏi alignment nghiêm ngặt và mất readahead. Oracle và MySQL/InnoDB dùng; **PostgreSQL cố tình không dùng cho data file** vì dựa vào page cache của OS.

**Volatile write cache**
DRAM trên chính ổ đĩa. Ổ xác nhận ghi xong khi dữ liệu mới vào đây, chưa xuống NAND. `fsync` phát lệnh FLUSH để buộc đẩy xuống. **Một số ổ tiêu dùng bỏ qua lệnh này** để trông nhanh hơn — nghĩa là `fsync` của bạn không có ý nghĩa.

**PLP (Power Loss Protection)**
Tụ điện trên SSD doanh nghiệp, đủ năng lượng để xả write cache xuống NAND khi mất điện. Có PLP thì `fsync` vừa nhanh vừa trung thực (~50-200µs). Không có thì hoặc chậm (~10ms) hoặc nói dối.

**Queue depth (QD)**
Số I/O request đang chờ xử lý đồng thời trên thiết bị. `IOPS = QD / latency` — chính là Little's Law. Thông số "1 triệu IOPS" của NVMe được đo ở QD rất cao; với QD=1 và latency 80µs, trần thật chỉ ~12.500 IOPS. Xem cột `aqu-sz` của `iostat -x`.

**Write amplification (khuếch đại ghi)**
Tỉ lệ giữa lượng ghi vật lý xuống NAND và lượng ghi logic từ ứng dụng. Do NAND không ghi đè tại chỗ được: FTL phải gom rác và ghi lại. Hệ số này **tăng vọt khi ổ gần đầy** — giữ SSD dưới 80% là quy tắc vận hành.

**FTL (Flash Translation Layer)**
Firmware trong SSD ánh xạ địa chỉ logic sang vị trí vật lý trên NAND, và chạy garbage collection để thu hồi block. **Đây đúng là một compacting GC nằm trong ổ đĩa**, và nó cũng gây gai latency không báo trước — song song đáng chú ý với GC của JVM.

**Journaling (filesystem)**
Cơ chế ghi trước ý định thay đổi để phục hồi sau crash. ext4 có `data=journal` / `data=ordered` (mặc định) / `data=writeback`. Với `data=ordered`, `fsync` một file có thể kéo theo flush dữ liệu của file khác cùng transaction journal — nguồn latency khó giải thích khi nhiều tiến trình chia sẻ filesystem.

**Torn page / Partial write**
Sector vật lý là 4KB, page của PostgreSQL là 8KB → ghi một page **không nguyên tử**. Mất điện giữa chừng để lại nửa cũ nửa mới. PostgreSQL chống bằng `full_page_writes` (ghi cả page vào WAL ở lần chạm đầu sau mỗi checkpoint) — cái giá là WAL phình theo chu kỳ checkpoint.

**WAL (Write-Ahead Log)**
Nguyên tắc: ghi ý định vào log **tuần tự** và `fsync` log, trước khi sửa data file **ngẫu nhiên**. Đổi một lần ghi ngẫu nhiên đắt lấy một lần ghi tuần tự rẻ, và cho phép gom nhiều thay đổi vào một `fsync`.

**Readahead**
Kernel phát hiện pattern đọc tuần tự và nạp trước các block kế tiếp. **Chính là prefetcher của cache, ở thang thời gian lớn hơn ba bậc** — và cùng điều kiện: chỉ hoạt động khi pattern đoán được.

**Zero-copy**
Chuyển dữ liệu mà không copy qua userspace. `sendfile()` (Java: `FileChannel.transferTo`) copy thẳng page cache → socket; `mmap` cho phép đọc file không copy. Là cơ chế nền của Kafka.

**`fio`**
Công cụ benchmark I/O chuẩn, mô phỏng được pattern thật (block size, queue depth, fsync, random/sequential). **Dùng `fio`, không dùng `dd`** — `dd` chỉ đo ghi tuần tự QD1, không phản ánh workload DB.

**`pg_test_fsync`**
Công cụ đo trực tiếp latency `fsync` của thiết bị bằng mọi phương thức. Tách bạch được "chậm vì PostgreSQL" với "chậm vì storage". Chạy nó **trước** khi tune bất kỳ tham số PG nào.


---

## 0.9 Mạng

**Socket**
Điểm cuối của một kết nối, được ứng dụng thao tác qua một file descriptor. Server: `socket() → bind() → listen() → accept()`. Client: `socket() → connect()`.

**SYN queue vs Accept queue** — *cặp khái niệm quan trọng nhất trong nhóm này*
Server có **hai** hàng đợi, không phải một:
- **SYN queue**: kết nối đang bắt tay dở. Giới hạn `net.ipv4.tcp_max_syn_backlog`
- **Accept queue**: đã ESTABLISHED, **đang chờ ứng dụng gọi `accept()`**. Giới hạn `min(listen(backlog), net.core.somaxconn)`

*Vì sao phải nhớ:* accept queue tràn thì kernel **drop im lặng** (mặc định). Client thấy timeout, server **không thấy gì cả** — không log, không exception. `ss -lnt`: với listening socket, `Recv-Q` là độ dài hiện tại, `Send-Q` là giới hạn.

**TIME_WAIT**
Trạng thái kéo dài 60s ở bên **chủ động đóng** kết nối. Cần để gói trễ của kết nối cũ không lọt vào kết nối mới cùng bộ 4. Nhiều TIME_WAIT ở client → cạn ephemeral port. **Nhiều TIME_WAIT ở server nghĩa là server đang chủ động đóng** — đó mới là thứ cần sửa.

**CLOSE_WAIT**
Bên kia đã gửi FIN, kernel đã ACK, **đang chờ ứng dụng của bạn gọi `close()`**. Không có timeout, tồn tại mãi. **Luôn là bug của application code** — thiếu try-with-resources, hoặc HTTP response body không được đóng.

**Ephemeral port**
Dải port nguồn kernel tự cấp cho kết nối outbound, mặc định 32768-60999 (~28.000). Với TIME_WAIT 60s, trần là ~470 kết nối mới/giây tới cùng một đích. Connection pool là cách đúng để tránh chạm trần này.

**cwnd / rwnd (congestion window / receive window)**
- **rwnd**: bên nhận quảng bá còn nhận được bao nhiêu — flow control. Ứng dụng đọc chậm thì rwnd co lại và bóp nghẹt bên gửi
- **cwnd**: bên gửi tự ước lượng theo tình trạng tắc nghẽn

Window thực tế = `min(cwnd, rwnd)`.

**BDP (Bandwidth-Delay Product)**
`bandwidth × RTT` — lượng dữ liệu cần "đang trên đường" để lấp đầy đường truyền. `Throughput = Window / RTT` chính là Little's Law: RTT 100ms với window 64KB cho trần 5 Mbps, bất kể đường truyền 10 Gbps.

**Slow start**
TCP khởi đầu ở `initcwnd` ≈ 10 gói (~14KB), nhân đôi mỗi RTT. Response 100KB trên kết nối mới cần ~4 RTT chỉ vì slow start. **Đây là lý do lớn nhất khiến tái sử dụng kết nối quan trọng** — quan trọng hơn cả tiết kiệm handshake.
*Bẫy:* `tcp_slow_start_after_idle=1` (mặc định) reset `cwnd` khi kết nối nằm im quá một RTO. Pool giữ được kết nối nhưng không giữ được tốc độ.

**Nagle + Delayed ACK**
Hai tối ưu hợp lý riêng lẻ, kết hợp thành **stall 40ms**: Nagle giữ dữ liệu nhỏ chờ ACK, delayed ACK giữ ACK chờ tối đa 40ms. Triệu chứng: latency hai cụm, ~1ms và ~40ms, không có gì ở giữa. Chữa bằng gộp write, hoặc `TCP_NODELAY`.

**`TCP_NODELAY`**
Tắt Nagle. Netty/Tomcat/gRPC đã bật mặc định; `java.net.Socket` trần thì **không**.

**Congestion control: CUBIC vs BBR**
CUBIC (mặc định Linux) dùng mất gói làm tín hiệu tắc nghẽn. BBR ước lượng bandwidth và RTT, thường thắng rõ trên đường dài hoặc mạng có buffer lớn.

**softirq / NAPI**
Cơ chế kernel xử lý gói nhận được. **Tốn CPU nhưng không hiện trong `%usr`** — xem `%soft` của `mpstat -P ALL 1` và tiến trình `ksoftirqd`. Core có `%soft` cao đang bận việc mạng, và Java thread trên core đó bị ảnh hưởng.

**RSS / RPS / RFS**
Cơ chế phân phối gói nhận được lên nhiều core. **RFS** đưa gói tới đúng core đang `read()` để dữ liệu nóng trong cache của core đó — ứng dụng trực tiếp của cache locality.

**TSO / GSO / GRO / LRO**
Offload gom/cắt gói giữa kernel và NIC, giảm số lần xử lý. Checksum offload làm `tcpdump` báo checksum "sai" — bình thường.

**Conntrack**
Bảng theo dõi kết nối của netfilter. Mỗi kết nối một entry. Tràn bảng → **drop gói im lặng**. Hay nổ trong K8s tải cao. Kiểm tra `nf_conntrack_count` vs `nf_conntrack_max`, và `dmesg | grep conntrack`.

**Head-of-line blocking (HOL)**
Một mục bị kẹt chặn cả hàng phía sau.
- HTTP/1.1: HOL **ở tầng HTTP** — một request chiếm cả kết nối
- HTTP/2: hết HOL ở tầng HTTP, **vẫn còn ở tầng TCP** — một gói mất thì mọi stream dừng
- HTTP/3 (QUIC trên UDP): hết cả hai

*Hệ quả:* trên mạng có mất gói, HTTP/2 một kết nối có thể **tệ hơn** HTTP/1.1 sáu kết nối.

**`read-timeout` / `SO_TIMEOUT`**
**Khoảng cách tối đa giữa hai lần có byte về**, KHÔNG phải tổng thời gian request. Server nhả 1 byte mỗi 9 giây sẽ không bao giờ timeout với `read-timeout: 10000`. Đây là hiểu nhầm phổ biến nhất về timeout.

**`connection-request-timeout`**
Thời gian chờ để **lấy được** một connection từ pool. Mặc định vô hạn ở nhiều client. **Đây là chốt chặn quan trọng nhất chống cascading failure**, và cũng là tham số hay bị quên nhất.

**Bulkhead**
Mẫu thiết kế cách ly sự cố: giới hạn tài nguyên một thành phần được dùng, để nó hỏng thì không kéo cả hệ thống. Connection pool và bounded queue của thread pool đều là bulkhead.

**Timeout budget**
Nguyên tắc: timeout phải **giảm dần** khi đi sâu vào chuỗi gọi. API có SLA 1s mà cho downstream 10s thì timeout của bạn vô nghĩa.

---

# Phần 2 — Phần cứng

Cache, coherence, store buffer, memory ordering. Đây là tầng giải thích được `volatile`, false sharing, và chi phí thật của cấu trúc dữ liệu.

| | |
|---|---|
| **Cần nắm trước** | Mục 0.1, 0.2, 0.3 của Phần 1. |
| **Thời lượng gợi ý** | ~1 tuần kèm lab 1-8. |

---

## Trong phần này

- [A1. Memory wall và Little's Law cho bộ nhớ](#a1-memory-wall-và-littles-law-cho-bộ-nhớ)
- [A2. Tổ chức cache](#a2-tổ-chức-cache)
- [A3. Coherence: MESI và chi phí thật của chia sẻ dữ liệu](#a3-coherence-mesi-và-chi-phí-thật-của-chia-sẻ-dữ-liệu)
- [A4. Store buffer, invalidate queue, và nguồn gốc của reordering](#a4-store-buffer-invalidate-queue-và-nguồn-gốc-của-reordering)
- [A5. False sharing: cơ chế, phát hiện, và khi nào đừng bận tâm](#a5-false-sharing-cơ-chế-phát-hiện-và-khi-nào-đừng-bận-tâm)
- [A6. Bảng chi phí tham chiếu](#a6-bảng-chi-phí-tham-chiếu)

---

## A1. Memory wall và Little's Law cho bộ nhớ

### Vấn đề gốc

Từ 1990 đến nay, tốc độ CPU tăng khoảng ba bậc độ lớn. Latency của DRAM giảm chưa tới một bậc: vẫn khoảng 60-100ns. Đây là **memory wall**. Toàn bộ kiến trúc cache tồn tại để che giấu khoảng cách này.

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

Đây chính là lý do thật đằng sau `long[]` vs `List<Long>`:

| | `long[]` | `ArrayList<Long>` |
|---|---|---|
| Pattern | Sequential, prefetcher đoán được | `Object[]` sequential → `Long` random |
| MLP | ~12 (và prefetch làm miss biến mất hẳn) | ~1-2 trên nhánh dereference |
| Chi phí/phần tử | ~0.3ns | ~30-80ns nếu heap phân mảnh |

Chênh lệch **không** phải 2.5× như tỉ lệ bộ nhớ gợi ý. Nó là **hai bậc độ lớn**, và toàn bộ nằm ở chỗ dependent load phá vỡ MLP.

> **Hệ quả thiết kế:** cấu trúc dữ liệu tốt là cấu trúc cho phép CPU đoán trước địa chỉ tiếp theo. Đây là lý do sâu xa của data-oriented design, của columnar storage, và của việc `ArrayList` gần như luôn thắng `LinkedList` kể cả ở thao tác mà Big-O nói ngược lại.

### Big-O và thực tế: khi O(n) thắng O(1)

Nhận định trên có một hệ quả dễ gây tranh cãi, nên cần nói rõ.

Có những thao tác mà Big-O của `LinkedList` **nhìn có vẻ** tốt hơn hẳn. Ví dụ chèn một node vào vị trí đã biết:

```
LinkedList.add() tại node đã biết   →  O(1)
ArrayList.add(index, e)             →  O(n)   (phải dịch phần đuôi)
```

Nhưng đó là mô hình chi phí giả định **mọi truy cập bộ nhớ đều tốn như nhau**. Giả định đó sai từ khoảng năm 1995. Thực tế hai đường đi hoàn toàn khác nhau:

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

**Ví dụ Java thực tế:** duyệt cột của mảng hai chiều `double[512][512]`. Mỗi hàng 4096 byte. `a[0][j]`, `a[1][j]`, `a[2][j]`... đều cùng set. Duyệt theo cột chậm hơn theo hàng không chỉ vì mất spatial locality mà còn vì conflict miss. Đổi thành `double[512][513]` (padding một phần tử) làm stride thành 4104, phá được pattern, và thường nhanh lên đáng kể.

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

Con số đáng nhớ nhất là **HITM**. Đọc một biến mà core khác vừa ghi đắt hơn đọc từ RAM trên nhiều hệ thống. Đây là lý do một counter `AtomicLong` được 32 thread cập nhật có thể chậm hơn 100 lần so với 1 thread, dù thuật toán không đổi.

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

> **Cảnh báo quan trọng hơn cả phần cứng:** JIT reorder mạnh hơn phần cứng x86 rất nhiều. Vòng lặp `while (!stopped) {}` với `stopped` không volatile sẽ bị C2 hoist ra ngoài loop **100% trường hợp trên cả x86 lẫn ARM**. "Chạy được trên x86" là ảo tưởng kép: vừa may mắn về phần cứng, vừa may mắn về việc JIT chưa compile tới.

---

## A5. False sharing: cơ chế, phát hiện, và khi nào đừng bận tâm

### Cơ chế

Hai biến độc lập rơi vào cùng cache line. Hai core mỗi core ghi một biến. Về logic không có chia sẻ. Về phần cứng, line ping-pong giữa hai core, mỗi lần ghi là một RFO ~40-130ns. Throughput sụp 5-20 lần.

### Điều kiện xảy ra, và điều kiện KHÔNG xảy ra

| Tình huống | Có false sharing? |
|---|---|
| Nhiều core cùng **đọc** cùng line | **Không.** Line ở state S, không ai invalidate ai. |
| Một core ghi, nhiều core đọc | Có, nhưng nhẹ hơn |
| Nhiều core cùng **ghi** vào các offset khác nhau trong line | **Có, nặng nhất** |
| Nhiều core ghi vào cùng biến | Đây là true sharing, pad không cứu được |

> **Nguyên tắc:** chỉ pad field bị ghi thường xuyên bởi nhiều thread khác nhau. Pad field read-mostly là lãng phí cache footprint mà không được gì — và cache footprint cũng là tài nguyên.

### Trong Java

Object layout: header 12B (mark word 8B + klass 4B với compressed oops), align 8B. Nghĩa là hai field `long` đầu tiên của một object gần như chắc chắn cùng cache line.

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

# Phần 4 — I/O và storage

Từ `write()` tới NAND. Đây là tầng giải thích được vì sao "PostgreSQL COMMIT chậm" **không có câu trả lời ở tầng PostgreSQL**.

| | |
|---|---|
| **Cần nắm trước** | Mục 0.4 và 0.8 của Phần 1. Mục B1 (virtual memory, mmap) của Phần 3. |
| **Thời lượng gợi ý** | ~1 tuần kèm lab 24-30. |

---

## Trong phần này

- [D1. Chuỗi I/O: từ `write()` tới NAND](#d1-chuỗi-io-từ-write-tới-nand)
- [D2. Buffered I/O: page cache, readahead, writeback](#d2-buffered-io-page-cache-readahead-writeback)
- [D3. Durability: `fsync`, `O_DIRECT` và cái giá thật](#d3-durability-fsync-o_direct-và-cái-giá-thật)
- [D4. Block layer và thiết bị](#d4-block-layer-và-thiết-bị)
- [D5. Filesystem](#d5-filesystem)
- [D6. Ca thực hành: "PostgreSQL COMMIT chậm"](#d6-ca-thực-hành-postgresql-commit-chậm)
- [D7. Phía Java](#d7-phía-java)
- [D8. Công cụ](#d8-công-cụ)

---

## D1. Chuỗi I/O: từ `write()` tới NAND

Mọi thao tác ghi dữ liệu của backend đều đi qua chuỗi này. Biết chuỗi này là điều kiện cần để không dừng lại ở "PostgreSQL chậm".

```
Application            FileOutputStream.write(), INSERT, COMMIT
      ↓                buffer trong JVM/app — CHƯA rời tiến trình
syscall                write(), fsync(), pwritev()
      ↓                ~100-1000ns chỉ để chuyển chế độ
VFS                    lớp trừu tượng chung cho mọi filesystem
      ↓
Page cache             RAM. write() thường DỪNG Ở ĐÂY rồi trả về
      ↓                ← ranh giới "nhanh" / "bền vững"
Filesystem             ext4/XFS: journal, extent, allocation
      ↓
Block layer            queue, merge, I/O scheduler, plug/unplug
      ↓
Device driver          NVMe multi-queue / SCSI
      ↓
Volatile write cache   DRAM trên chính ổ đĩa — vẫn CHƯA bền vững
      ↓                ← ranh giới thứ hai, chỗ hay bị nói dối
NAND / đĩa từ          bền vững thật
```

Hai đường ngang là hai chỗ dữ liệu **có vẻ đã ghi xong nhưng chưa an toàn**. Toàn bộ độ phức tạp của durability nằm ở việc kiểm soát hai ranh giới đó.

### Chi phí từng tầng

| Tầng | Latency điển hình | Ghi chú |
|---|---|---|
| Ghi vào buffer trong JVM | ~1-10ns | Chỉ là copy bộ nhớ |
| `write()` syscall vào page cache | 1-10µs | Chủ yếu là chi phí syscall + copy |
| `fsync()` — NVMe có PLP | 50-200µs | Doanh nghiệp, có bảo vệ mất điện |
| `fsync()` — SATA SSD tiêu dùng | 1-10ms | Phải đợi NAND thật |
| `fsync()` — HDD 7200rpm | 5-15ms | Một vòng quay + seek |
| Đọc random NVMe (QD1) | 80-150µs | |
| Đọc random SATA SSD (QD1) | 100-500µs | |
| Đọc random HDD | 5-15ms | Seek chi phối |
| Đọc tuần tự từ page cache | ~100ns/4KB | Chỉ là copy RAM |

> **Con số cần khắc:** `write()` vào page cache và `fsync()` cách nhau **ba bậc độ lớn**. Mọi thiết kế về durability đều xoay quanh việc `fsync` bao nhiêu lần và ai chịu chi phí đó.

---

## D2. Buffered I/O: page cache, readahead, writeback

### Đọc: page cache và readahead

`read()` không đọc thẳng từ đĩa. Kernel kiểm tra page cache trước; trúng thì chỉ là copy RAM (~100ns/4KB), trượt thì mới xuống block layer.

**Readahead**: kernel phát hiện pattern đọc tuần tự và nạp trước các block kế tiếp. Đây là lý do đọc tuần tự nhanh hơn đọc ngẫu nhiên **nhiều hơn** so với chênh lệch thuần tuý của thiết bị.

```bash
blockdev --getra /dev/nvme0n1     # readahead hiện tại (đơn vị: sector 512B)
```

*Liên hệ với A1:* readahead ở tầng I/O đúng là prefetcher ở tầng cache — cùng một ý tưởng, khác ba bậc độ lớn về thang thời gian. Cả hai đều chỉ hoạt động khi bạn truy cập theo pattern đoán được. Đây là lý do sequential scan của DB rẻ hơn nhiều so với ước lượng từ số block.

### Ghi: writeback và dirty page

`write()` ghi vào page cache và trả về ngay. Kernel flush nền sau. Nhưng khi tỉ lệ dirty page vượt ngưỡng:

```bash
sysctl vm.dirty_background_ratio   # mặc định 10 — bắt đầu flush nền
sysctl vm.dirty_ratio              # mặc định 20 — CHẶN writer đồng bộ
sysctl vm.dirty_expire_centisecs   # mặc định 3000 — dirty quá 30s thì flush
```

Vượt `dirty_ratio`, tiến trình gọi `write()` bị **throttle đồng bộ trong syscall**. Java thread đứng im — không phải safepoint, không phải GC, không có gì trong bất kỳ log nào của JVM.

> **Trên máy RAM lớn, tỉ lệ phần trăm là bẫy.** 20% của 256GB = 51GB dirty page. Khi cuối cùng phải flush, đó là một cơn bão I/O kéo dài hàng chục giây, và mọi writer đều bị chặn. Với server có RAM lớn nên chuyển sang `vm.dirty_bytes` / `vm.dirty_background_bytes` để đặt giá trị tuyệt đối.

### Ba đường dẫn tới sự cố với logging

1. **Logback/Log4j2 synchronous appender.** Business thread gọi trực tiếp `write()`. Disk chậm hoặc dirty ratio cao → business thread block. Latency p99 nhảy vọt; thread dump cho thấy thread ở `FileOutputStream.write`.

2. **Log ra stdout trong K8s.** Bẫy tinh vi hơn. stdout đi qua pipe tới container runtime, runtime ghi ra file, log collector (Fluent Bit/Vector) đọc. **Pipe có buffer hữu hạn (64KB mặc định).** Nếu collector chậm hoặc backend log nghẽn, buffer đầy, `write()` lên stdout **block**. Ứng dụng bị nghẽn bởi hệ thống log.

3. **GC log lên volume mạng.** VMThread ghi log *trong lúc* safepoint.

**Xử lý:**
- Async appender với **bounded queue** và policy rõ ràng khi đầy. Log4j2 async (LMAX Disruptor) tốt hơn Logback async về throughput.
- Quyết định có ý thức: khi queue đầy thì **drop** hay **block**? Với log INFO nên drop. Với audit log có thể phải block — và lúc đó phải chấp nhận log là dependency có khả năng gây outage.
- Ghi ra local disk/tmpfs, để collector đọc file, thay vì đẩy qua stdout pipe.
- Đo: `grep -E 'nr_dirty|nr_writeback' /proc/vmstat`, `biolatency-bpfcc`.

### Ba tầng buffer chồng nhau

Người mới hay nhầm ba thứ này làm một:

| Buffer | Ở đâu | Xoá bằng | Mất khi |
|---|---|---|---|
| `BufferedOutputStream` | **Trong JVM heap** | `flush()` | JVM crash |
| Page cache | **RAM của kernel** | `fsync()` | Máy mất điện / kernel panic |
| Volatile write cache | **DRAM trên ổ đĩa** | FLUSH command (do `fsync` phát) | Mất điện, nếu ổ không có PLP |

> `flush()` của Java **không** phải `fsync`. Nó chỉ đẩy từ buffer JVM xuống page cache — tức là đi được một trong ba tầng. Nhầm lẫn này là nguyên nhân của không ít vụ mất dữ liệu.

---

## D3. Durability: `fsync`, `O_DIRECT` và cái giá thật

### Bốn mức bền vững

| Mức | Cách làm | Mất dữ liệu khi | Chi phí |
|---|---|---|---|
| 1 | `write()` thường | Tiến trình crash → **không mất** (page cache còn) | ~1-10µs |
| 2 | `write()` + `fdatasync()` | Chỉ mất khi ổ nói dối | 50µs - 10ms |
| 3 | `write()` + `fsync()` | Như trên, thêm bảo đảm metadata | Tương tự, thường chậm hơn chút |
| 4 | `O_DIRECT` + `fsync`, hoặc `O_DSYNC` | Như trên | Bỏ qua page cache |

**Điểm ít người biết:** với mức 1, dữ liệu **sống sót qua việc tiến trình chết**, vì page cache thuộc về kernel chứ không thuộc tiến trình. Nó chỉ mất khi mất điện hoặc kernel panic. Rất nhiều hệ thống chọn mức này một cách hoàn toàn hợp lý.

### `fsync` vs `fdatasync`

- `fsync(fd)`: ghi bền vững dữ liệu **và** metadata (mtime, size...)
- `fdatasync(fd)`: chỉ dữ liệu và phần metadata **cần thiết để đọc lại được** (ví dụ size nếu file lớn ra)

`fdatasync` rẻ hơn vì thường tránh được một lần cập nhật inode → tránh một lần ghi journal của filesystem. Với file đã cấp phát sẵn kích thước cố định (chính xác là cách PostgreSQL WAL và nhiều DB làm — preallocate segment), `fdatasync` đủ và nhanh hơn rõ rệt.

Trong Java:
```java
channel.force(true);   // ~ fsync  — cả metadata
channel.force(false);  // ~ fdatasync — chỉ dữ liệu
```
Mặc định của nhiều thư viện là `force(true)`. Nếu file đã preallocate, đổi sang `false` là một cải thiện miễn phí.

### `fsync` không tỉ lệ với lượng dữ liệu

Đây là đặc tính quan trọng nhất và trái trực giác nhất:

**`fsync` là một hàng rào (barrier), không phải một phép chuyển dữ liệu.** Chi phí của nó chủ yếu là: đợi thiết bị xác nhận đã đẩy write cache xuống media, cộng chi phí ghi journal của filesystem. Ghi 4KB rồi `fsync` và ghi 4MB rồi `fsync` có thể tốn gần bằng nhau.

Hệ quả trực tiếp, và là nền tảng của **group commit**:

```
1 transaction  → 1 fsync → 1ms → 1.000 TPS
100 transaction gộp → 1 fsync → 1ms → 100.000 TPS

Throughput tăng 100 lần. Latency mỗi transaction KHÔNG đổi (thậm chí tăng nhẹ vì phải chờ gom nhóm).
```

Đây là Little's Law lần thứ ba trong tài liệu này (sau MLP ở [A1](02-phan-cung.md#a1-memory-wall-và-littles-law-cho-bộ-nhớ) và thread pool ở [B4](03-he-dieu-hanh.md#b4-process-thread-cpu-core-và-scheduler)): **throughput = số việc song song / latency**. Không cách nào giảm latency của một `fsync`, nhưng có thể tăng số transaction chia sẻ nó.

Tham số tương ứng: PostgreSQL `commit_delay` + `commit_siblings`; MySQL `innodb_flush_log_at_trx_commit` và binlog group commit.

### Volatile write cache: chỗ phần cứng có thể nói dối

Ổ đĩa có DRAM cache riêng. Khi nhận lệnh ghi, nó xác nhận ngay khi dữ liệu vào DRAM — chưa xuống NAND. `fsync` phát lệnh FLUSH để buộc đẩy xuống.

Vấn đề: **một số ổ tiêu dùng bỏ qua hoặc rút gọn lệnh FLUSH** để trông có vẻ nhanh. Kết quả là `fsync` trả về 100µs nghe rất tuyệt, nhưng mất điện thì mất dữ liệu đã commit.

Ổ doanh nghiệp có **PLP (Power Loss Protection)** — tụ điện đủ để xả cache xuống NAND khi mất điện. Với PLP, `fsync` nhanh **và** trung thực, vì cache đã là bền vững.

> **Đây là lý do kỹ thuật khiến SSD doanh nghiệp đắt hơn nhiều lần SSD tiêu dùng cùng dung lượng.** Không phải NAND tốt hơn, mà là PLP + over-provisioning. Nếu bạn chạy DB trên SSD tiêu dùng, `fsync` của bạn có thể không có ý nghĩa.

```bash
# Xem trạng thái write cache
hdparm -W /dev/sda
cat /sys/block/nvme0n1/queue/write_cache    # "write back" hoặc "write through"
```

### `O_DIRECT`: bỏ qua page cache

`O_DIRECT` ghi/đọc thẳng giữa buffer ứng dụng và thiết bị, không qua page cache.

| | Ưu | Nhược |
|---|---|---|
| `O_DIRECT` | Không double-buffering; ứng dụng tự kiểm soát cache; không gây dirty page pressure; latency ổn định hơn | Yêu cầu alignment nghiêm ngặt (buffer, offset, size theo block size); mất readahead; **ứng dụng phải tự làm cache tốt hơn kernel** |

Ai dùng: Oracle, MySQL/InnoDB (`innodb_flush_method=O_DIRECT`), một số storage engine tự quản buffer pool.
Ai không dùng: **PostgreSQL cố tình dựa vào page cache của OS** cho dữ liệu (WAL có thể dùng `O_DIRECT` tuỳ `wal_sync_method`). Đây là quyết định thiết kế có chủ ý, và là lý do khuyến nghị `shared_buffers` của PG chỉ khoảng 25% RAM — phần còn lại để dành cho page cache.

> **Hệ quả vận hành thường bị bỏ sót:** vì PostgreSQL dựa vào page cache, **`memory.max` của container phải tính cả phần page cache**, không chỉ `shared_buffers` + work_mem. Đặt limit sát quá thì kernel liên tục evict page cache, và hiệu năng đọc sụp mà không có chỉ số nào trong PG cho thấy điều đó.

Trong Java, `O_DIRECT` chỉ dùng được qua JNI/FFM hoặc thư viện ngoài; NIO chuẩn không expose. Đây là một lý do các storage engine viết bằng Java (Cassandra, Kafka, Lucene) đều thiết kế quanh page cache thay vì chống lại nó.
---

## D4. Block layer và thiết bị

### Queue depth: Little's Law lần thứ tư

Thông số "1 triệu IOPS" trên tờ rơi NVMe được đo ở queue depth rất cao. Với một luồng đọc tuần tự từng request một:

```
IOPS = Queue depth / Latency

QD=1,   latency 80µs  →  12.500 IOPS      (bất kể ổ ghi 1M trên hộp)
QD=32,  latency 90µs  →  355.000 IOPS
QD=128, latency 200µs →  640.000 IOPS     (latency bắt đầu xấu đi)
```

Đây **đúng là câu chuyện MLP ở [A1](02-phan-cung.md#a1-memory-wall-và-littles-law-cho-bộ-nhớ)**, chỉ khác thang thời gian ba bậc. Cùng một định luật, ba tầng khác nhau:

| Tầng | "Song song" là gì | Bị giới hạn bởi |
|---|---|---|
| Bộ nhớ | MLP — cache miss đang bay | Line fill buffer (~12) |
| Thread | Số thread runnable | Số core |
| I/O | Queue depth | `nr_requests`, số queue của NVMe |

Và cùng một kết luận: **thao tác phụ thuộc tuần tự (dependent) phá vỡ song song, buộc bạn trả đủ latency mỗi lần.** Một transaction phải `fsync` rồi mới làm tiếp là dependent I/O — QD hiệu dụng bằng 1.

```bash
cat /sys/block/nvme0n1/queue/nr_requests
iostat -x 1        # cột aqu-sz = queue depth trung bình thực tế
```

Nếu `aqu-sz` gần 1 mà `%util` cao, bạn đang bị chặn bởi latency chứ không phải bởi băng thông thiết bị — thêm ổ nhanh hơn giúp ít, tăng song song giúp nhiều.

### I/O scheduler

```bash
cat /sys/block/nvme0n1/queue/scheduler
```

| Scheduler | Dùng khi |
|---|---|
| `none` | **NVMe** — thiết bị tự có nhiều queue và tự sắp xếp; scheduler chỉ thêm overhead |
| `mq-deadline` | SATA SSD, hoặc khi cần chặn trên latency |
| `bfq` | Desktop, workload tương tác lẫn lộn |
| `kyber` | Mục tiêu latency, throughput cao |

Mặc định của nhiều distro cho NVMe đã là `none`. Nếu thấy `bfq` trên NVMe chạy DB, đó là cấu hình cần xem lại.

### SSD internals: vì sao latency không ổn định

Ba cơ chế gây gai latency mà tầng trên hoàn toàn không thấy:

**1. Không ghi đè tại chỗ được.** NAND phải xoá cả block (vài MB) trước khi ghi lại page (vài KB). FTL (Flash Translation Layer) ánh xạ địa chỉ logic sang vật lý và ghi vào chỗ trống, đánh dấu chỗ cũ là rác.

**2. Garbage collection của SSD.** Khi hết chỗ trống, FTL phải gom các page còn sống từ nhiều block, ghi lại, rồi xoá block. **Đây đúng là compacting GC, chỉ nằm trong firmware ổ đĩa.** Nó chạy nền và gây gai latency không báo trước — hiện tượng song song đáng chú ý với GC của JVM.

**3. Write amplification.** Ghi 4KB logic có thể thành 1MB ghi vật lý sau khi FTL gom rác. Hệ số này tăng vọt khi ổ gần đầy.

> **Quy tắc vận hành:** giữ SSD dưới ~80% dung lượng. Phần trống là không gian làm việc của FTL, y như headroom của GC. Ổ đầy 95% có thể chậm hơn 5-10 lần và latency biến động mạnh. Đây là lý do SSD doanh nghiệp **over-provision** sẵn (bán 3.2TB trên 4TB NAND thật).

---

## D5. Filesystem

### Journaling: bạn ghi nhiều hơn bạn nghĩ

ext4 có ba chế độ:

| Chế độ | Journal cái gì | An toàn | Tốc độ |
|---|---|---|---|
| `data=journal` | Cả metadata lẫn dữ liệu | Cao nhất | Chậm nhất — ghi mọi thứ hai lần |
| `data=ordered` (mặc định) | Chỉ metadata, nhưng **ép ghi dữ liệu trước metadata** | Tốt | Trung bình |
| `data=writeback` | Chỉ metadata, không đảm bảo thứ tự | Metadata an toàn, dữ liệu có thể là rác cũ sau crash | Nhanh nhất |

Hệ quả với `data=ordered`: `fsync` một file có thể kéo theo việc flush dữ liệu của file khác trong cùng transaction của journal. Đây là một nguồn latency `fsync` khó giải thích khi nhiều tiến trình cùng ghi lên một filesystem.

**Khuyến nghị thực dụng:** tách WAL và data file sang **filesystem riêng** (lý tưởng là thiết bị riêng). Không chỉ để chia băng thông, mà để tách journal — `fsync` của WAL không bị kéo theo dirty page của data file.

XFS thường được chọn cho DB vì journal chỉ dành cho metadata và cơ chế allocation group song song tốt hơn với ghi đồng thời.

### Alignment và torn page

Sector vật lý của SSD hiện đại là **4KB**. PostgreSQL page là **8KB**. Một page PG = 2 sector → ghi page PG **không nguyên tử**: mất điện giữa chừng có thể để lại nửa cũ nửa mới. Đó là **torn page** (partial write).

Cách PostgreSQL chống: `full_page_writes=on` — sau mỗi checkpoint, lần ghi đầu tiên vào một page sẽ ghi **toàn bộ page** vào WAL, để recovery có bản nguyên vẹn dựng lại.

> **Cái giá:** WAL phình lên rất nhiều ngay sau mỗi checkpoint. Đây là nguyên nhân của hiện tượng "WAL tăng vọt theo chu kỳ" và của gai latency sau checkpoint. Tắt `full_page_writes` chỉ an toàn nếu filesystem/thiết bị bảo đảm ghi 8KB nguyên tử (ZFS, hoặc một số ổ có atomic write).

Alignment của partition cũng quan trọng: partition bắt đầu lệch sector 4KB làm mọi lần ghi thành read-modify-write. Công cụ hiện đại tự căn 1MB nên hiếm gặp, nhưng vẫn cần kiểm tra trên hệ thống cũ hoặc LVM/RAID cấu hình tay.

---

## D6. Ca thực hành: "PostgreSQL COMMIT chậm"

Đây là ví dụ mẫu cho việc **không dừng lại ở tầng ứng dụng**. Chuỗi cần đi:

```
COMMIT
  ↓  WAL record được ghi vào wal_buffers (RAM)
  ↓  write() xuống page cache
  ↓  fsync() / fdatasync()   ← ĐA SỐ THỜI GIAN NẰM Ở ĐÂY
  ↓  filesystem journal
  ↓  block layer queue
  ↓  device FLUSH command
  ↓  NAND / PLP cache
  ↓  trả về → COMMIT hoàn tất
```

### Bảng chẩn đoán xuyên tầng

| Tầng | Giả thuyết | Đo bằng | Chữa |
|---|---|---|---|
| Ứng dụng | Transaction quá nhỏ, mỗi thao tác một commit | Số commit/s vs số row/s | Gộp batch |
| PostgreSQL | Không có group commit | `pg_stat_wal`, `commit_delay=0` | `commit_delay` + `commit_siblings` |
| PostgreSQL | Checkpoint dồn cục | `log_checkpoints=on`, xem `sync` time | Tăng `max_wal_size`, `checkpoint_completion_target=0.9` |
| PostgreSQL | `full_page_writes` gây WAL phình sau checkpoint | Tốc độ sinh WAL theo thời gian | Checkpoint thưa hơn, hoặc FS có atomic write |
| PostgreSQL | `wal_sync_method` không tối ưu | `pg_test_fsync` | Thường `fdatasync` là tốt nhất trên Linux |
| Kernel | Dirty page throttling | `/proc/vmstat` `nr_dirty`, `nr_writeback` | `dirty_bytes` thay vì `dirty_ratio` |
| Filesystem | Journal bị chia sẻ với workload khác | `iostat -x` theo device, `data=` mount option | Tách WAL sang FS/device riêng |
| Block layer | Queue depth thấp nhưng util cao | `iostat -x` cột `aqu-sz`, `%util`, `w_await` | Tăng song song, không phải tăng tốc độ ổ |
| Thiết bị | SSD gần đầy → write amplification | `smartctl -a`, mức sử dụng | Giữ dưới 80%, over-provision |
| Thiết bị | Không có PLP → `fsync` thật sự đợi NAND | `pg_test_fsync` cho ~10ms/op | Đổi sang SSD doanh nghiệp |
| Ảo hoá / cloud | EBS/PD burst credit cạn | Metric của cloud provider | Đổi loại volume, tăng IOPS đã cấp |

**Công cụ chốt hạ:** `pg_test_fsync`. Nó đo trực tiếp `fsync` latency của thiết bị bằng mọi phương thức, tách bạch được "chậm vì PostgreSQL" với "chậm vì storage". Chạy nó trước khi tune bất kỳ tham số PG nào.

```bash
pg_test_fsync -f /var/lib/postgresql/wal_test
# fdatasync khoảng 50-200µs  → thiết bị tốt, đi tìm nguyên nhân ở tầng PG
# fdatasync khoảng 5-15ms    → thiết bị là bottleneck, tune PG vô ích
```

> **Đây chính là tinh thần của cả Tầng 0.** Câu hỏi "PostgreSQL COMMIT chậm" không có câu trả lời ở tầng PostgreSQL. Nó có câu trả lời ở việc bạn đi được bao xa xuống dưới.

---

## D7. Phía Java

**`FileOutputStream.write()` là một syscall mỗi lần gọi.** Ghi từng byte là ~1µs mỗi byte. Luôn bọc `BufferedOutputStream` (hoặc dùng `FileChannel` với `ByteBuffer` đủ lớn). Đây là lỗi hiệu năng phổ biến nhất trong code I/O Java.

**`flush()` ≠ `fsync()`.** `flush()` đẩy từ buffer JVM xuống page cache. Muốn bền vững phải `channel.force(false)`.

**Virtual thread không giúp file I/O.** File operation trên Linux không "pollable" như socket, nên JDK vẫn thực hiện chúng bằng cách chuyển sang một thread pool nền — virtual thread bị **pinned** hoặc offload trong suốt thời gian đó. Loom giúp mạnh với socket I/O, gần như không giúp với file I/O. (`io_uring` là hướng giải quyết nhưng chưa được tích hợp vào JDK ở dạng chuẩn tính tới thời điểm tài liệu này.)

**`MappedByteBuffer`**: đã bàn ở [B1](03-he-dieu-hanh.md#b1-virtual-memory-từ-địa-chỉ-ảo-tới-ram-thật). Nhắc lại hai bẫy: major page fault có thể rơi vào lúc GC đang STW; và trước Java 21 không unmap tất định được.

**`FileChannel.transferTo()`** dùng `sendfile()` — copy thẳng từ page cache ra socket, không qua userspace. Là cơ chế zero-copy của Kafka producer path.

**Direct buffer và `MaxDirectMemorySize`.** `ByteBuffer.allocateDirect()` cấp phát ngoài heap. Nó chỉ được reclaim khi `Cleaner` chạy, tức là phụ thuộc vào GC — nếu heap rộng rãi và GC hiếm, direct memory có thể cạn trước. Khi gần chạm giới hạn, `Bits.reserveMemory()` gọi `System.gc()`, gây Full GC định kỳ khó hiểu. Đây là lý do không nên đặt `-XX:+DisableExplicitGC` một cách mù quáng.

---

## D8. Công cụ

| Câu hỏi | Công cụ |
|---|---|
| Latency I/O phân bố thế nào | `biolatency-bpfcc`, `iostat -x 1` |
| Tiến trình nào đang gây I/O | `iotop`, `biotop-bpfcc`, `pidstat -d 1` |
| `fsync` tốn bao lâu trên thiết bị này | **`pg_test_fsync`**, `fio --fsync=1` |
| Đọc có trúng page cache không | `cachestat-bpfcc`, `vmtouch` |
| Dirty page và writeback | `grep -E 'nr_dirty\|nr_writeback' /proc/vmstat` |
| Queue depth thực tế | `iostat -x`, cột `aqu-sz` |
| Ổ có write cache không | `hdparm -W`, `/sys/block/*/queue/write_cache` |
| Sức khoẻ và độ hao mòn SSD | `smartctl -a` |
| Syscall I/O nào bị chậm | `strace -c -f -e trace=write,fsync` (chỉ dùng ngoài production) |
| Java thread nào chờ I/O | async-profiler `-e wall`, JFR `jdk.FileWrite` / `jdk.FileRead` |

**Benchmark bằng `fio`, không bằng `dd`.** `dd` chỉ đo ghi tuần tự QD1, không phản ánh workload DB:

```bash
# Mô phỏng WAL: ghi tuần tự nhỏ, fsync mỗi lần
fio --name=wal --rw=write --bs=8k --size=1G --fsync=1 --direct=0

# Mô phỏng data file: đọc ngẫu nhiên, nhiều queue
fio --name=data --rw=randread --bs=8k --size=4G --iodepth=32 --direct=1
```

---

# Phần 5 — Networking

Từ `send()` tới NIC, rồi từ TCP lên HTTP. Đây là tầng giải thích được **connection pool thực chất giới hạn tài nguyên nào**, và vì sao `read-timeout: 10000` không phải là giới hạn thời gian request.

| | |
|---|---|
| **Cần nắm trước** | Mục 0.4, 0.5, 0.9 của Phần 1. Mục D1-D2 của Phần 4 (mô hình buffer giống hệt). |
| **Thời lượng gợi ý** | ~1 tuần kèm lab 31-38. |

---

## Trong phần này

- [E1. Chuỗi mạng: từ `send()` tới dây](#e1-chuỗi-mạng-từ-send-tới-dây)
- [E2. Vòng đời TCP connection](#e2-vòng-đời-tcp-connection)
- [E3. Socket buffer, flow control, congestion control](#e3-socket-buffer-flow-control-congestion-control)
- [E4. Kernel network stack và NIC](#e4-kernel-network-stack-và-nic)
- [E5. Từ TCP lên HTTP và TLS](#e5-từ-tcp-lên-http-và-tls)
- [E6. Connection pool thực chất giới hạn cái gì](#e6-connection-pool-thực-chất-giới-hạn-cái-gì)
- [E7. Ma trận timeout](#e7-ma-trận-timeout)
- [E8. Công cụ](#e8-công-cụ)

---

## E1. Chuỗi mạng: từ `send()` tới dây

```
PHÍA GỬI                              PHÍA NHẬN
Application                           Application
   ↓ send() / write()                    ↑ read() / recv()
Socket send buffer (kernel)           Socket recv buffer (kernel)
   ↓ ← send() trả về Ở ĐÂY               ↑ ← dữ liệu chờ ở đây
TCP                                   TCP
   ↓ cwnd, rwnd, retransmit, ACK         ↑ reorder, ACK, flow control
IP / routing                          IP
   ↓                                     ↑
qdisc (hàng đợi gửi)                  softirq / NAPI
   ↓                                     ↑
Driver + NIC ring buffer              NIC ring buffer + IRQ
   ↓                                     ↑
        ═══════ dây / switch / router ═══════
```

**`send()` trả về không có nghĩa là dữ liệu đã ra khỏi máy**, càng không có nghĩa là bên kia đã nhận. Nó chỉ có nghĩa là "đã copy xong vào socket send buffer của kernel". Song song hoàn hảo với `write()` vào page cache ở [Phần 4](04-io.md#d1-chuỗi-io-từ-write-tới-nand) — cùng một mô hình: syscall trả về ở một tầng đệm, độ bền vững/độ tin cậy nằm ở tầng sâu hơn.

Khác biệt then chốt so với disk I/O: **mạng có một bên thứ hai có thể chậm, mất gói, hoặc biến mất im lặng.** Đó là lý do timeout và retry là chuyện của mạng chứ không phải của disk.

### Bảng chi phí

| Thao tác | Latency điển hình |
|---|---|
| `send()` vào socket buffer | 1-10µs (chi phí syscall + copy) |
| Loopback RTT | 20-50µs |
| Cùng rack / cùng AZ | 0,2-0,5ms |
| Cross-AZ trong một region | 0,5-2ms |
| Cross-region (VN ↔ Singapore) | 30-50ms |
| Cross-continent | 150-250ms |
| **TCP handshake** | **1 RTT** trước khi gửi được byte dữ liệu đầu tiên |
| **TLS 1.2 handshake** | **+2 RTT** |
| **TLS 1.3 handshake** | **+1 RTT** (0-RTT nếu resume) |
| DNS lookup (miss cache) | 1-50ms |

> **Con số phải khắc:** mở một kết nối HTTPS mới tới service cross-AZ tốn `1 (TCP) + 1 (TLS 1.3) = 2 RTT ≈ 2-4ms` **trước khi** gửi được byte request nào. Với TLS 1.2 là 3 RTT. Đây là lý do toán học khiến connection pool tồn tại — và cũng là lý do pool cấu hình sai đắt hơn nhiều so với cảm nhận trực giác.

---

## E2. Vòng đời TCP connection

### Hai hàng đợi ở phía server

Đây là kiến thức có tỉ lệ giá trị cao nhất trong mục E2, vì nó giải thích một lớp sự cố mà **client thấy timeout còn server không thấy gì cả**.

```
Client SYN
   ↓
┌─────────────────┐   SYN queue (incomplete)
│  chưa bắt tay   │   giới hạn: net.ipv4.tcp_max_syn_backlog
│  xong           │   tràn → SYN bị DROP (hoặc gửi SYN cookie)
└─────────────────┘
   ↓ bắt tay 3 bước xong
┌─────────────────┐   Accept queue (completed)
│  đã ESTABLISHED │   giới hạn: min(listen(backlog), net.core.somaxconn)
│  chờ app gọi    │   tràn → theo tcp_abort_on_overflow:
│  accept()       │     = 0 (mặc định): DROP im lặng, client retry SYN
└─────────────────┘     = 1: gửi RST, client thấy "connection reset"
   ↓ app gọi accept()
Socket sẵn sàng đọc/ghi
```

**Vì sao đây là bẫy:** khi accept queue tràn với `tcp_abort_on_overflow=0`, kernel **im lặng vứt gói ACK cuối**. Client tưởng kết nối đã mở (nó đã nhận SYN-ACK), gửi request, không ai trả lời, rồi timeout. Phía server: không có log, không có exception, application code chưa từng nhìn thấy kết nối đó. Bạn sẽ đi tìm nguyên nhân trong application vô ích.

Chẩn đoán:

```bash
# Với listening socket: Recv-Q = accept queue hiện tại, Send-Q = giới hạn
ss -lnt
# State   Recv-Q  Send-Q  Local Address:Port
# LISTEN  128     128     0.0.0.0:8080        ← ĐẦY

# Đếm số lần tràn (con số này phải là 0)
nstat -az | grep -E 'TcpExtListenOverflows|TcpExtListenDrops'
netstat -s | grep -E 'listen queue|SYNs to LISTEN'
```

Ba tham số phải khớp nhau, và **giá trị nhỏ nhất thắng**:

| Tầng | Tham số | Mặc định |
|---|---|---|
| Kernel | `net.core.somaxconn` | 4096 (kernel ≥ 5.4), trước đó 128 |
| Ứng dụng | tham số `backlog` của `listen()` | Tomcat `acceptCount=100`, Netty `SO_BACKLOG` 128-200 |
| Kernel | `net.ipv4.tcp_max_syn_backlog` | 128-1024 tuỳ RAM |

> **Chính kiến:** accept queue lớn **không** phải là giải pháp cho việc app xử lý chậm. Nó chỉ đổi "từ chối nhanh" thành "chờ lâu rồi timeout" — tức là biến một tín hiệu rõ ràng thành một tín hiệu mờ. Queue nên đủ để hấp thụ burst ngắn (vài trăm), không nên đủ để giấu vấn đề capacity. Đây đúng là lập luận về bounded queue của thread pool ở [B4](03-he-dieu-hanh.md#b4-process-thread-cpu-core-và-scheduler).

### TIME_WAIT: hiểu đúng để không tắt bậy

Bên nào **chủ động đóng** (gửi FIN trước) sẽ giữ socket ở `TIME_WAIT` trong 2×MSL (Linux: 60 giây, hằng số biên dịch, không sửa bằng sysctl).

Lý do tồn tại: (1) gói trễ của kết nối cũ có thể tới sau và bị nhận nhầm vào kết nối mới cùng bộ 4 (src IP, src port, dst IP, dst port); (2) đảm bảo ACK cuối cùng tới được bên kia.

Vấn đề thực tế: **cạn ephemeral port**. Dải mặc định `net.ipv4.ip_local_port_range` là 32768-60999, tức ~28.000 port. Một client mở kết nối mới liên tục tới **cùng một** server:port sẽ cạn port trong ~28.000/60 ≈ **470 kết nối/giây**.

```bash
ss -s                                    # tổng quan, xem số timewait
ss -tan state time-wait | wc -l
sysctl net.ipv4.ip_local_port_range
```

| Cách xử lý | Đánh giá |
|---|---|
| **Dùng connection pool / keep-alive** | **Đúng nhất.** Không mở kết nối mới thì không có TIME_WAIT |
| Mở rộng `ip_local_port_range` | Hợp lý, nới lên `1024 65535` |
| `net.ipv4.tcp_tw_reuse=1` | Chấp nhận được **cho phía client (outbound)**, dựa trên TCP timestamp. Không giúp cho inbound |
| `tcp_tw_recycle` | **Đã bị xoá khỏi kernel 4.12.** Nó phá vỡ kết nối từ client sau NAT. Nếu thấy nó trong tài liệu nào thì tài liệu đó đã cũ |
| `SO_LINGER 0` để tránh TIME_WAIT | **Đừng.** Nó gửi RST, có thể mất dữ liệu đang trên đường |

> **Nếu server của bạn có nhiều TIME_WAIT**, nghĩa là **server đang chủ động đóng kết nối**. Thường là do keep-alive timeout của server ngắn hơn của client, hoặc `Connection: close`. Đó là thứ cần sửa, không phải tăng port range.

### CLOSE_WAIT: luôn là bug của ứng dụng

`CLOSE_WAIT` nghĩa là: **bên kia đã gửi FIN, kernel của bạn đã ACK, và đang chờ ứng dụng của bạn gọi `close()`.** Kernel không thể tự đóng thay bạn.

Socket ở `CLOSE_WAIT` **không có timeout** — nó tồn tại mãi cho tới khi tiến trình gọi `close()` hoặc chết.

> **Quy tắc chẩn đoán:** nhiều `CLOSE_WAIT` = code không đóng resource. Trong Java thường là thiếu try-with-resources, hoặc response body của HTTP client không được consume/close (đặc biệt Apache HttpClient: không đọc hết entity thì kết nối không trả về pool và không được đóng). Đây là một trong số ít chỉ số mạng **chỉ thẳng vào application code**, không cần điều tra thêm.

```bash
ss -tan state close-wait
ss -tanp state close-wait | head    # kèm tên tiến trình
```
---

## E3. Socket buffer, flow control, congestion control

### BDP: Little's Law lần thứ tư

```
Throughput = Window / RTT
```

Đây **chính là** Little's Law lần thứ tư trong tài liệu (sau MLP, thread pool, queue depth). "Window" là số byte được phép có mặt trên đường mà chưa được ACK — tức là số việc song song.

```
RTT 100ms, window 64KB  →  64KB / 0,1s = 640 KB/s ≈ 5 Mbps
                            ...trên đường truyền 10 Gbps.

Muốn đạt 1 Gbps với RTT 100ms cần window = 1Gbps × 0,1s / 8 = 12,5 MB
```

**Bandwidth-Delay Product (BDP) = bandwidth × RTT** là kích thước window cần thiết để lấp đầy đường truyền. Với kết nối đường dài, window nhỏ khiến bạn dùng được vài phần trăm băng thông đã trả tiền — và không có chỉ số nào ở tầng ứng dụng cho thấy điều đó.

Window thực tế = `min(cwnd của bên gửi, rwnd của bên nhận)`:
- **rwnd** (receive window): bên nhận quảng bá, phụ thuộc socket receive buffer còn trống. **Nếu ứng dụng đọc chậm, rwnd co lại và bóp nghẹt bên gửi** — flow control.
- **cwnd** (congestion window): bên gửi tự ước lượng, phụ thuộc mất gói và thuật toán congestion control.

```bash
sysctl net.ipv4.tcp_rmem    # min default max — autotuning của receive buffer
sysctl net.ipv4.tcp_wmem
ss -tin                     # xem cwnd, rtt, retrans của TỪNG kết nối đang mở
```

`ss -tin` là công cụ bị đánh giá thấp nhất trong mảng này: nó hiện `rtt`, `cwnd`, `retrans`, `bytes_retrans` cho từng kết nối. Thấy `retrans` khác 0 là biết ngay có mất gói, không cần tcpdump.

> **Lưu ý:** đặt `SO_RCVBUF`/`SO_SNDBUF` bằng tay sẽ **tắt autotuning** của kernel. Trên Linux hiện đại, autotuning thường tốt hơn con số bạn đoán. Chỉ đặt tay khi đã đo và biết rõ BDP.

### Slow start: vì sao kết nối mới luôn chậm

TCP không bắt đầu ở tốc độ tối đa. `initcwnd` mặc định là **10 gói ≈ 14KB**, rồi nhân đôi mỗi RTT.

```
RTT 1        gửi được ~14 KB
RTT 2        ~28 KB
RTT 3        ~56 KB
RTT 4        ~112 KB
```

Một response 100KB trên kết nối mới cần **~4 RTT** chỉ vì slow start, cộng 1 RTT handshake, cộng 1-2 RTT TLS. Trên kết nối đã ấm, nó về trong 1 RTT.

> **Đây là lý do thứ hai (và thường lớn hơn lý do handshake) khiến connection pool quan trọng.** Kết nối được tái sử dụng không chỉ tiết kiệm handshake — nó còn giữ được `cwnd` đã lớn.

**Cái bẫy ít người biết:** `net.ipv4.tcp_slow_start_after_idle` mặc định **bật**. Một kết nối keep-alive nằm im quá một RTO (~200ms) sẽ bị **reset `cwnd` về initcwnd**. Nghĩa là connection pool của bạn giữ được kết nối nhưng **không giữ được tốc độ** nếu traffic thưa. Với service nội bộ RTT thấp và traffic không đều, tắt nó là hợp lý:

```bash
sysctl -w net.ipv4.tcp_slow_start_after_idle=0
```

### Nagle + delayed ACK: 40ms stall kinh điển

Hai tối ưu hợp lý riêng lẻ, kết hợp lại thành thảm hoạ.

- **Nagle** (bên gửi): "nếu còn dữ liệu chưa được ACK, hãy gom dữ liệu nhỏ lại, đừng gửi ngay." Mục tiêu: tránh gói tin 1 byte payload + 40 byte header.
- **Delayed ACK** (bên nhận): "đừng ACK ngay, chờ tối đa 40ms xem có dữ liệu gửi ngược lại để ghép ACK vào không." Mục tiêu: giảm số gói.

Ghép lại:

```
Gửi:  write(header)      → gửi ngay (chưa có gì pending)
      write(body)        → Nagle GIỮ LẠI vì header chưa được ACK
Nhận: nhận header        → delayed ACK, chờ tới 40ms
      ...
      40ms sau, ACK      → Nagle mới thả body ra
```

**Deadlock 40ms mỗi request**, và nó chỉ xuất hiện khi ứng dụng ghi thành nhiều lần `write()` nhỏ. Triệu chứng đặc trưng: latency phân bố hai cụm, một cụm ~1ms và một cụm ~40ms, không có gì ở giữa.

Cách chữa, theo thứ tự ưu tiên:
1. **Gộp thành một lần ghi** — dồn header + body vào một buffer rồi `write()` một lần. Đây là cách đúng nhất, vì nó giải quyết nguyên nhân.
2. **`TCP_NODELAY`** — tắt Nagle. Trong Java: `socket.setTcpNoDelay(true)`, Netty `ChannelOption.TCP_NODELAY`.

> Hầu hết framework hiện đại (Netty, Tomcat NIO, gRPC) đã bật `TCP_NODELAY` mặc định. Nhưng `java.net.Socket` trần thì **không** — nếu bạn viết client TCP tay, đây là dòng đầu tiên cần thêm.

### Congestion control

| Thuật toán | Cơ chế | Phù hợp |
|---|---|---|
| **CUBIC** (mặc định Linux) | Dựa vào **mất gói** làm tín hiệu tắc nghẽn | Mạng có dây, mất gói hiếm |
| **BBR** | Dựa vào **ước lượng bandwidth và RTT** | Mạng đường dài, có buffer bloat, có mất gói ngẫu nhiên |

BBR thường thắng rõ trên đường truyền cross-region hoặc qua mạng có buffer lớn. Trên mạng nội bộ RTT thấp, chênh lệch nhỏ.

```bash
sysctl net.ipv4.tcp_congestion_control
sysctl -w net.ipv4.tcp_congestion_control=bbr    # cần module tcp_bbr
```

---

## E4. Kernel network stack và NIC

### Đường nhận gói

```
NIC nhận frame
   ↓ DMA vào ring buffer
   ↓ raise IRQ (hoặc để NAPI polling nếu đang tải cao)
softirq NET_RX          ← chạy trên CPU nào? Quyết định bởi RSS/RPS
   ↓ GRO gom các gói nhỏ thành gói lớn
   ↓ đi qua netfilter/iptables
   ↓ tìm socket
Socket receive buffer
   ↓
Ứng dụng gọi read()
```

**Softirq tiêu tốn CPU nhưng không hiện ra trong `%usr`.** Nó hiện ở `%soft` của `top`/`mpstat`, và ở tiến trình `ksoftirqd/N`. Nếu một core có `%soft` cao (>30%), core đó đang bận xử lý mạng và mọi Java thread chạy trên đó bị ảnh hưởng — kể cả thời gian tới safepoint.

```bash
mpstat -P ALL 1              # cột %soft theo từng core
cat /proc/net/softnet_stat   # cột 2 khác 0 = gói bị DROP do backlog đầy
cat /proc/interrupts | grep -i eth
```

### RSS, RPS, RFS

NIC hiện đại có nhiều queue. **RSS** (Receive Side Scaling) băm bộ 4 để phân gói vào các queue, mỗi queue gắn IRQ riêng, gắn core riêng → xử lý mạng song song.

Vấn đề thường gặp: `irqbalance` phân IRQ mạng lên đúng core đang chạy hot thread của app. Với service latency-critical, cách làm là ghim IRQ mạng vào một tập core riêng và ghim app vào tập còn lại.

**RFS** (Receive Flow Steering) đi xa hơn: đưa gói tới **đúng core mà ứng dụng đang `read()`**, để dữ liệu nóng trong cache của core đó. Đây là ứng dụng trực tiếp của kiến thức cache locality ở [Phần 2](02-phan-cung.md#a2-tổ-chức-cache).

### Offload

| Offload | Làm gì | Rủi ro |
|---|---|---|
| **TSO/GSO** | Kernel đưa buffer lớn (64KB) xuống, NIC tự cắt thành gói MTU | Tăng độ trễ hàng đợi (bufferbloat) |
| **GRO/LRO** | NIC/kernel gom nhiều gói nhận được thành một buffer lớn | LRO không dùng được khi forward/bridge (container!) |
| **Checksum offload** | NIC tính checksum | Làm `tcpdump` hiện checksum "sai" — bình thường, đừng hoảng |

```bash
ethtool -k eth0          # xem offload đang bật
ethtool -S eth0          # thống kê drop/error của NIC
ethtool -g eth0          # kích thước ring buffer
```

`rx_dropped` hoặc `rx_no_buffer` tăng nghĩa là NIC ring buffer đầy trước khi softirq kịp xử lý — cần tăng ring buffer (`ethtool -G`) hoặc phân tải RSS tốt hơn.

### Đặc thù container

Mỗi pod có network namespace riêng, nối qua `veth` pair. Gói phải đi qua thêm bridge/iptables/eBPF của CNI. Với `kube-proxy` chế độ `iptables`, số rule tăng tuyến tính theo số service — cluster lớn thì mỗi gói đi qua hàng nghìn rule. `IPVS` hoặc CNI dựa trên eBPF (Cilium) tránh được điều này.

**Conntrack** là chỗ hay nổ trong cluster tải cao: mỗi kết nối chiếm một entry, tràn bảng thì gói bị drop im lặng.

```bash
sysctl net.netfilter.nf_conntrack_max
cat /proc/sys/net/netfilter/nf_conntrack_count
dmesg | grep -i 'conntrack table full'     # tín hiệu rõ ràng nhất
```
---

## E5. Từ TCP lên HTTP và TLS

### Ba thế hệ HTTP, và hệ quả với connection pool

| | HTTP/1.1 | HTTP/2 | HTTP/3 |
|---|---|---|---|
| Transport | TCP | TCP | **QUIC trên UDP** |
| Song song trên một kết nối | **1 request tại một thời điểm** | Nhiều stream multiplex | Nhiều stream |
| Head-of-line blocking | **Ở tầng HTTP** — request chậm chặn cả hàng | Hết ở tầng HTTP, **còn ở tầng TCP** | Hết cả hai |
| Header | Text, lặp lại mỗi request | HPACK nén | QPACK nén |
| Handshake | TCP + TLS | TCP + TLS (ALPN) | **QUIC gộp, 1 RTT hoặc 0-RTT** |
| Pool cần bao nhiêu kết nối | **Nhiều** (bằng số request song song) | **Ít** (2-8 là đủ) | Ít |

**Điểm quan trọng nhất cho việc cấu hình:** HTTP/2 vẫn bị **TCP-level head-of-line blocking** — một gói mất thì *mọi* stream trên kết nối đó dừng chờ retransmit, vì TCP đảm bảo thứ tự cho toàn bộ byte stream. Trên mạng có mất gói, HTTP/2 với một kết nối có thể **tệ hơn** HTTP/1.1 với 6 kết nối. HTTP/3 sinh ra chính để giải quyết điều này bằng cách cho mỗi stream một dòng riêng trên QUIC.

> **Hệ quả trực tiếp:** `max-connections: 200` là con số **hợp lý cho HTTP/1.1**, và gần như **vô nghĩa cho HTTP/2** — với HTTP/2 bạn cần điều chỉnh `SETTINGS_MAX_CONCURRENT_STREAMS`, không phải số kết nối. Nếu bạn nâng cấp downstream lên HTTP/2 mà giữ nguyên config pool, bạn đang cấu hình sai tham số.

### TLS

| | RTT trước byte dữ liệu đầu | Ghi chú |
|---|---|---|
| TLS 1.2 full | 2 | Cộng 1 RTT của TCP = 3 tổng |
| TLS 1.2 resume (session ticket) | 1 | |
| **TLS 1.3 full** | **1** | Cộng 1 TCP = 2 tổng |
| TLS 1.3 resume (PSK) | 1 | |
| TLS 1.3 0-RTT | **0** | Dữ liệu đi kèm ClientHello. **Không an toàn với request không idempotent** — có thể bị replay |

Chi phí CPU: handshake tốn bất đối xứng (RSA/ECDHE, ~1ms CPU), còn mã hoá đối xứng sau đó gần như miễn phí trên CPU có AES-NI. Nghĩa là **chi phí TLS gần như toàn bộ nằm ở handshake** — lại thêm một lý do nữa để tái sử dụng kết nối.

Trong Java: session resumption hoạt động qua `SSLSessionContext`, và HTTP client phải tái dùng cùng `SSLContext` thì mới có cache. Tạo `SSLContext` mới cho mỗi request là lỗi tôi thấy khá thường xuyên.

---

## E6. Connection pool thực chất giới hạn cái gì

Đây là mục trả lời câu hỏi trong đề bài. Chuỗi đầy đủ:

```
Business thread                    ← giới hạn: thread pool size
   ↓ gọi HTTP client
Connection pool                    ← giới hạn: max-connections (per route và total)
   ↓ lấy được một connection
Socket (fd)                        ← giới hạn: ulimit -n, fs.file-max
   ↓
TCP connection                     ← giới hạn: ephemeral port (nếu là client)
   ↓                                          conntrack table (nếu qua NAT/CNI)
Kernel: cwnd, socket buffer        ← giới hạn: BDP, congestion window
   ↓
NIC / mạng                         ← giới hạn: bandwidth, RTT
   ↓
SERVER phía kia                    ← GIỚI HẠN THẬT thường nằm ở đây
```

**Câu trả lời: connection pool không giới hạn tài nguyên của bạn. Nó giới hạn tải bạn đặt lên server phía kia, và giới hạn số thread của bạn bị kẹt chờ.**

Nó là một **bulkhead** — cơ chế cách ly sự cố, cùng họ với bounded queue của thread pool. Nếu downstream chậm, pool cạn, và các thread tiếp theo bị **từ chối nhanh** thay vì cùng nhau chờ. Không có pool (hoặc pool vô hạn), một downstream chậm sẽ hút cạn toàn bộ thread của bạn và biến sự cố của họ thành sự cố của bạn.

### Kích thước pool: Little's Law lần thứ năm

```
Số connection cần = Throughput mục tiêu × Latency trung bình

500 req/s × 40ms = 20 connection
```

Đúng công thức đã dùng cho thread pool ở [B4](03-he-dieu-hanh.md#b4-process-thread-cpu-core-và-scheduler). Với HTTP/1.1, số connection cần ≈ số request đồng thời. Với HTTP/2, chia thêm cho số stream mỗi kết nối.

`max-connections: 200` cho một downstream có p99 40ms nghĩa là bạn đang cho phép đặt tới 5.000 req/s lên nó. **Câu hỏi phải hỏi: nó chịu được bao nhiêu?** Pool size của bạn nên xuất phát từ capacity của họ, không phải từ con số tròn.

### Phân tích cấu hình Feign trong đề bài

```yaml
connection-timeout: 5000
read-timeout: 10000
max-connections: 200
```

| Tham số | Thực sự đo cái gì | Đánh giá |
|---|---|---|
| `connection-timeout: 5000` | Thời gian bắt tay TCP (+TLS tuỳ client). **Không** gồm DNS ở nhiều client | **Quá dài.** Trong cùng AZ, handshake là ~1ms. 5 giây nghĩa là bạn chờ 5 giây để phát hiện một host chết. Nên đặt 200-500ms cho service nội bộ |
| `read-timeout: 10000` | **Khoảng cách tối đa GIỮA HAI LẦN có byte về** (`SO_TIMEOUT`), **không phải tổng thời gian request** | **Hiểu sai phổ biến nhất.** Một server nhả 1 byte mỗi 9 giây sẽ **không bao giờ** timeout. Cần thêm một deadline tổng |
| `max-connections: 200` | Tổng số kết nối trong pool | Phải kèm `max-connections-per-route`. Nếu không, một downstream chậm chiếm hết 200 và bỏ đói mọi downstream khác |
| **(thiếu)** `connection-request-timeout` | **Thời gian chờ để LẤY ĐƯỢC connection từ pool** | **Đây là tham số quan trọng nhất và hay bị bỏ quên nhất.** Mặc định ở nhiều client là vô hạn. Khi pool cạn, thread chờ mãi — và đó chính là con đường tới cascading failure |
| **(thiếu)** deadline tổng | Tổng thời gian cho cả lời gọi | Không có thì không có ràng buộc trên thật sự nào |

**Ba tham số ẩn khác cần kiểm tra:**

- **Idle timeout của client vs keep-alive timeout của server.** Nếu server đóng kết nối sau 5s idle mà client giữ 60s, client sẽ gửi request vào một kết nối đang chết → `NoHttpResponseException` / `Connection reset` ngẫu nhiên, tỉ lệ thấp, rất khó tái hiện. **Quy tắc: idle timeout của client phải NHỎ HƠN keep-alive timeout của server.** Với Apache HttpClient còn có `validateAfterInactivity` để kiểm tra trước khi dùng lại.
- **Response body không được đóng.** Apache HttpClient: không consume hết entity thì kết nối không trả về pool. Pool cạn dần theo thời gian, biểu hiện giống memory leak nhưng thực ra là connection leak. Kèm theo là `CLOSE_WAIT` tăng.
- **DNS TTL.** JVM cache DNS. `networkaddress.cache.ttl` mặc định là `-1` (cache vĩnh viễn) khi có SecurityManager, `30` giây khi không. Với downstream đứng sau load balancer đổi IP, cache vĩnh viễn nghĩa là bạn gọi mãi vào IP chết.

### Cascading failure: chuỗi sự kiện

```
Downstream chậm từ 40ms → 2s
   ↓
Connection pool (200) cạn trong ~0,1s ở tải 5.000 req/s
   ↓
connection-request-timeout vô hạn → business thread CHỜ MÃI
   ↓
Thread pool (200) cạn
   ↓
Accept queue của chính bạn đầy
   ↓
Client CỦA BẠN timeout → RETRY
   ↓
Tải tăng gấp đôi → downstream càng chậm
   ↓
Sập dây chuyền
```

Bốn chốt chặn, theo thứ tự hiệu quả:

1. **`connection-request-timeout` hữu hạn** (100-500ms). Chốt rẻ nhất và hiệu quả nhất. Nó biến "chờ mãi" thành "fail nhanh".
2. **Deadline tổng cho mỗi lời gọi**, và **timeout phải giảm dần khi đi sâu vào chuỗi gọi** (timeout budget). Nếu API của bạn có SLA 1s mà bạn cho downstream 10s, timeout của bạn vô nghĩa.
3. **Circuit breaker** — ngừng gọi hẳn khi tỉ lệ lỗi vượt ngưỡng, cho downstream thời gian hồi phục.
4. **Retry có kiểm soát**: budget (ví dụ tối đa 10% tổng request), exponential backoff + jitter, và **chỉ retry thao tác idempotent**. Retry không giới hạn là cách biến một sự cố nhỏ thành outage.

---

## E7. Ma trận timeout

Mặc định của phần lớn thư viện Java là **vô hạn**. Đây là danh sách cần rà:

| Tầng | Timeout | Mặc định điển hình | Nên đặt (service nội bộ) |
|---|---|---|---|
| DNS | resolve timeout + `networkaddress.cache.ttl` | 30s / cache lâu | TTL 30-60s |
| Pool | **`connection-request-timeout`** | **∞** | 100-500ms |
| TCP | `connect-timeout` | ∞ hoặc 5s | 200-500ms |
| TLS | handshake timeout | thường gộp vào connect | |
| Socket | `read-timeout` (`SO_TIMEOUT`) | ∞ | ~p99,9 của downstream |
| Ứng dụng | **deadline tổng** | **không có** | Từ SLA, giảm dần theo độ sâu |
| Keep-alive | idle timeout của client | 60s | **< keep-alive của server** |
| TCP | `SO_KEEPALIVE` + `tcp_keepalive_time` | tắt / 7200s | Bật, 30-60s nếu qua NAT/LB |

> **`SO_KEEPALIVE` đáng chú ý riêng.** Mặc định TCP không phát hiện được bên kia biến mất (mất điện, rớt mạng) — socket ở `ESTABLISHED` vĩnh viễn. Nếu bật keepalive của Linux thì mặc định `tcp_keepalive_time=7200` giây, tức **2 tiếng**. Trong khi NAT/load balancer thường xoá entry sau 5-15 phút. Kết quả: pool giữ đầy kết nối chết. Đặt `tcp_keepalive_time` xuống 60s, hoặc dùng application-level ping (HTTP/2 PING, gRPC keepalive).

---

## E8. Công cụ

| Câu hỏi | Công cụ |
|---|---|
| Accept queue có tràn không | `ss -lnt` (Recv-Q/Send-Q), `nstat -az \| grep ListenOverflow` |
| Kết nối đang ở trạng thái nào | `ss -tan state ...`, `ss -s` |
| Có mất gói / retransmit không | **`ss -tin`** (hiện `rtt`, `cwnd`, `retrans` từng kết nối) |
| Thống kê TCP toàn hệ thống | `nstat -az`, `netstat -s` |
| Gói bị drop ở đâu | `/proc/net/softnet_stat`, `ethtool -S`, `dropwatch` |
| CPU dành cho mạng | `mpstat -P ALL 1` cột `%soft` |
| Conntrack đầy chưa | `/proc/sys/net/netfilter/nf_conntrack_count` vs `_max` |
| Latency thật của từng gói | `tcpdump -i any -w out.pcap`, đọc bằng Wireshark |
| Java thread đang chờ mạng | JFR `jdk.SocketRead`/`jdk.SocketWrite`, async-profiler `-e wall` |
| Kết nối leak | `ss -tanp` + `lsof -p <pid> \| grep TCP`, đếm `CLOSE_WAIT` |
| Đo băng thông/latency thật | `iperf3`, `sockperf`, `ping -i 0.01` |

**JFR có event mạng sẵn** mà ít người bật: `jdk.SocketRead` và `jdk.SocketWrite` ghi lại địa chỉ đích, số byte, và thời gian. Với threshold 10ms, nó chỉ ra ngay downstream nào chậm mà không cần APM.

```
-XX:StartFlightRecording=settings=profile,+jdk.SocketRead#threshold=10ms
```

---

# Phần 6 — Phương pháp đo

Coordinated omission, thống kê latency, JMH, bộ công cụ, USE method. **Đo sai thì kiến thức ở Phần 2-5 trở nên vô dụng** — tệ hơn, nó dẫn bạn tự tin đi sai hướng.

| | |
|---|---|
| **Cần nắm trước** | Mục 0.1, 0.6, 0.7 của Phần 1. |
| **Thời lượng gợi ý** | ~1 tuần, lab 13 làm kỹ. |

---

## Trong phần này

- [C1. Coordinated omission](#c1-coordinated-omission)
- [C2. Thống kê latency](#c2-thống-kê-latency)
- [C3. JMH: tại sao không tự viết benchmark được](#c3-jmh-tại-sao-không-tự-viết-benchmark-được)
- [C4. Bộ công cụ tầng 0](#c4-bộ-công-cụ-tầng-0)
- [C5. USE method như checklist](#c5-use-method-như-checklist)

---

> Phần này ngang hàng với hai phần trên vì lý do đơn giản: **đo sai thì kiến thức phần cứng và OS trở nên vô dụng, và tệ hơn, nó dẫn bạn tự tin đi sai hướng.**

## C1. Coordinated omission

### Định nghĩa

Coordinated omission xảy ra khi **tốc độ phát request của hệ thống đo bị ràng buộc bởi thời gian phản hồi của hệ thống được đo.** Hệ quả: đúng vào lúc hệ thống chậm nhất, bạn lấy được ít mẫu nhất.

### Số học cụ thể

Load generator closed-loop, 100 thread, mỗi thread gửi request rồi chờ response rồi gửi tiếp. Service bình thường 1ms → 100.000 rps. Xảy ra một stall 100ms.

**Cái bạn đo được:** 100 thread bị kẹt, mỗi thread ghi nhận một request ~100ms → **100 mẫu.**

**Cái đáng lẽ phải đo:** trong thế giới thật, người dùng không chờ. Trong 100ms đó, 10.000 request đã đến. Request đến ở thời điểm `t` sẽ có latency ít nhất `100 - t` ms, cộng thêm thời gian xả hàng đợi sau đó. Phân phối đúng: **10.000 mẫu trải từ 0 đến 100ms+**, chứ không phải 100 mẫu ở 100ms.

**Sai lệch:** thiếu 9.900 mẫu, tất cả đều thuộc phần đuôi. p99 bị đánh giá thấp **10 đến 100 lần**.

> Điều làm coordinated omission nguy hiểm là kết quả sai vẫn **trông hợp lý**. Không có cảnh báo, không có lỗi. Bạn tune JVM để cải thiện một con số vốn đã là hư cấu.

### Cách xử lý

| Công cụ | Có bị CO không | Ghi chú |
|---|---|---|
| `wrk` | **Có** | Closed-loop |
| **`wrk2`** | Không | Gil Tene viết chính để sửa CO. Constant throughput + HdrHistogram |
| JMeter mặc định | **Có** | Thread group là closed-loop thuần |
| JMeter + Throughput Shaping + đủ thread | Giảm | Vẫn có thể CO nếu thread cạn |
| **Gatling** với `constantUsersPerSec` / `rampUsersPerSec` | Không | Open model. `atOnceUsers`/`constantConcurrentUsers` thì có |
| **k6** với `constant-arrival-rate` executor | Không | `constant-vus` thì có |
| **Vegeta** | Không | Open-loop theo thiết kế |

HdrHistogram có `recordValueWithExpectedInterval(value, expectedInterval)` để bù CO bằng nội suy các mẫu bị thiếu. Đây là biện pháp **chữa cháy** khi không đổi được generator. Tốt hơn là phát request theo open-loop thật, vì nó cũng tái tạo đúng hiệu ứng dồn hàng đợi mà nội suy không mô phỏng được.

### CO ở phía server nữa

Ít người để ý: APM đo latency từ lúc **application thread bắt đầu xử lý**. Thời gian request nằm trong accept queue của kernel, trong queue của Tomcat/Netty, trong hàng đợi của load balancer đều không được tính. Khi hệ thống nghẽn, phần lớn latency nằm chính ở đó.

> **Nguyên tắc: sự thật nằm ở phía client.** Server-side metric hữu ích để chẩn đoán nguyên nhân, nhưng không dùng để định nghĩa SLO.

---

## C2. Thống kê latency

### Đừng bao giờ trung bình percentile

Lỗi phổ biến nhất trong dashboard Prometheus. `avg(p99_by_instance)` **không có ý nghĩa toán học**. Percentile không cộng được.

Cách đúng: giữ histogram → merge histogram → tính percentile trên histogram đã merge. Công cụ: HdrHistogram, Prometheus native histogram (sparse histogram), DDSketch. Cũng vì lý do này mà `histogram_quantile()` phải áp lên `sum(rate(bucket))`, không phải lên percentile đã tính sẵn.

### Tail amplification: điểm quan trọng nhất ở mức kiến trúc

Một request fan-out tới N service song song, phải chờ tất cả. Nếu mỗi service độc lập có p99 = 100ms:

```
P(request không chạm tail nào) = 0.99^N

N = 10  → 0.904 → ~10% request chạm ít nhất một p99
N = 100 → 0.366 → 63% request chạm ít nhất một p99
```

> **p99 của service con trở thành p90 của request tổng khi N=10.** Đây là nội dung cốt lõi của "The Tail at Scale" (Dean & Barroso, 2013) — bài đọc bắt buộc ở mức architect.

Hệ quả thiết kế trực tiếp:

- Trong kiến trúc microservice fan-out, **p99.9 của service lá quan trọng hơn p50**, và tối ưu p50 gần như không giúp gì cho trải nghiệm.
- **Hedged request** (gửi request thứ hai sau khi vượt p95, lấy cái nào về trước) là kỹ thuật đúng ở đây: đổi ~5% tải lấy cải thiện tail lớn.
- Giảm fan-out degree có giá trị lớn hơn tối ưu từng service.
- Một GC pause 50ms ở một service lá xuất hiện ở **p90 của trang**, không phải p99.

### Warmup

Bất kỳ phép đo nào không có warmup đều đang đo compiler chứ không đo code:

```
Iteration 1-1000:      Interpreter (~20-100× chậm hơn)
                       + class loading + verification
~1500 invocation:      C1 compile (tier 3, có profiling counter)
~10000 invocation:     C2 compile (tier 4)
Sau đó:                Có thể deopt và compile lại nếu assumption bị phá
```

Với C2, còn cần đủ số vòng để **profile hội tụ**: type profile ở call site, branch probability, null-ness. Một benchmark chạy 1000 vòng với dữ liệu đồng nhất sẽ khiến C2 sinh code monomorphic tối ưu mà production (đa hình) không bao giờ đạt được.

---

## C3. JMH: tại sao không tự viết benchmark được

### Những gì JIT làm hỏng benchmark ngây thơ

| Vấn đề | Cơ chế | JMH xử lý |
|---|---|---|
| **Dead code elimination** | Kết quả không dùng → C2 xoá cả phép tính | `Blackhole`, hoặc return giá trị |
| **Constant folding** | Input là hằng → tính sẵn lúc compile | `@State` object, field không final |
| **Loop unrolling/hoisting** | Vòng lặp benchmark bị kéo phép tính ra ngoài | Harness sinh loop riêng, không inline payload |
| **Profile pollution** | Benchmark A chạy trước làm call site megamorphic cho B | `@Fork` — **JVM mới hoàn toàn mỗi fork** |
| **OSR compile** | Compile trong lúc loop chạy, chất lượng code khác | Harness tránh long-running loop |
| **Chỉ đo được throughput** | Không thấy allocation, cache miss | `-prof gc`, `-prof perfnorm` |

`@Fork` là thứ hay bị bỏ qua nhất và tốn kém nhất. C2 profile theo **call site**, không theo method. Chạy hai benchmark trong cùng JVM khiến call site chung trở thành bimorphic/megamorphic, và bạn đo được một thứ không tồn tại ở đâu cả.

### Bộ profiler cần biết

```bash
-prof gc         # gc.alloc.rate.norm (B/op) — DUY NHẤT để verify escape analysis
-prof perfnorm   # cycles, instructions, IPC, cache-misses, branch-misses per op
-prof perfasm    # assembly của hot region, kèm % thời gian mỗi instruction
-prof jfr        # JFR recording cho mỗi fork
```

`gc.alloc.rate.norm = 0 B/op` là bằng chứng **scalar replacement** đã xảy ra. Không có cách nào khác để biết chắc — đây là lý do không có JMH thì bạn chỉ đang tin lời người khác về escape analysis.

`-prof perfasm` là chỗ bạn thực sự thấy `lock addl` cho volatile write trên x86, thấy loop có được vectorize không, thấy safepoint poll nằm ở đâu. Nếu học nghiêm túc tầng 0, hãy đọc assembly ít nhất vài lần.

### Giới hạn của microbenchmark

> **Microbenchmark đo sự thật của microbenchmark, và sự thật đó thường không chuyển sang production được.**

Lý do cụ thể:

- Trong benchmark, call site là **monomorphic**. Trong production, cùng interface có 5 implementation → megamorphic → không inline được → mọi tối ưu phụ thuộc inline (escape analysis, lock elision) đều biến mất.
- Trong benchmark, working set nằm gọn trong L1/L2. Trong production, nó bị đẩy ra bởi mọi thứ khác đang chạy.
- Trong benchmark, branch predictor học được pattern. Trong production, dữ liệu ngẫu nhiên.
- Trong benchmark không có GC pressure từ phần còn lại của ứng dụng.

**Quy tắc:** dùng JMH để trả lời câu hỏi *"cơ chế X có tồn tại không và nó hoạt động thế nào"*, không phải *"tôi có nên đổi code sản xuất không"*. Câu hỏi thứ hai cần đo trên hệ thống thật với traffic thật.

---

## C4. Bộ công cụ tầng 0

| Câu hỏi | Công cụ | Ghi chú |
|---|---|---|
| CPU đang làm gì | `perf record -g`, async-profiler `-e cpu` | async-profiler thấy cả Java lẫn native frame |
| Thread chờ gì khi không chạy | `offcputime-bpfcc`, async-profiler `-e wall` | Wall-clock mode tìm ra bottleneck I/O mà CPU profiling mù |
| Cache line nào bị ping-pong | **`perf c2c`** | Duy nhất cho false sharing |
| Đợi scheduler bao lâu | `runqlat-bpfcc`, `perf sched latency` | |
| Có bị throttle không | `/sys/fs/cgroup/cpu.stat` | Kiểm tra đầu tiên trong container |
| Page fault, compaction | `/proc/vmstat`, `perf stat -e page-faults` | |
| Bộ nhớ thật đang ở đâu | `/proc/<pid>/smaps_rollup`, `pmap -X` | Kết hợp với NMT của JVM |
| I/O latency | `biolatency-bpfcc`, `iostat -x 1` | |
| Syscall nào tốn thời gian | `strace -c -f`, `perf trace` | strace đắt, không dùng trong production |
| IPC, cache miss rate | `perf stat -p <pid>` | IPC < 1 gợi ý memory-bound |
| JVM thấy gì từ container | `-Xlog:os+container=trace` | Chạy trong container thật |

### perf trong container

Thường không chạy được ngay — chi tiết vận hành đáng biết **trước** khi cần gấp:

```bash
# Trên host
sysctl kernel.perf_event_paranoid=1   # hoặc 0/-1 tuỳ mức
sysctl kernel.kptr_restrict=0         # để thấy kernel symbol
```

```yaml
# Container cần
securityContext:
  capabilities:
    add: ["PERFMON", "SYS_PTRACE"]    # PERFMON từ kernel 5.8; cũ hơn cần SYS_ADMIN
```

Với async-profiler còn cần `-XX:+UnlockDiagnosticVMOptions -XX:+DebugNonSafepoints` để có stack trace chính xác ở code đã compile.

> **Khuyến nghị vận hành:** chuẩn bị sẵn một debug container image có đủ `perf`, `bcc`, async-profiler, `jcmd`, và test nó **trước** khi có sự cố. Lúc production đang cháy không phải lúc đi xin thêm capability.

---

## C5. USE method như checklist

Với mỗi tài nguyên, kiểm tra ba thứ theo đúng thứ tự:

| Tài nguyên | Utilization | Saturation | Errors |
|---|---|---|---|
| CPU | `%usr + %sys` | runqueue length, `nr_throttled`, involuntary ctxt switch | - |
| Memory | RSS / limit | swap in/out, page fault rate, `compact_stall` | OOMKill, `OutOfMemoryError` |
| Memory bandwidth | `perf stat` uncore | IPC giảm khi thêm core | - |
| Disk | `%util` | avgqu-sz, await, dirty page throttling | I/O error |
| Network | bandwidth | drop, retransmit, backlog overflow | error counter |
| **JVM heap** | occupancy sau GC | GC overhead %, allocation stall | OOME |
| **JVM thread pool** | active/max | **queue depth**, rejection count | rejection |
| Lock | - | contention time, park/unpark rate | - |

> **Điểm cốt lõi: saturation là tín hiệu dẫn trước, utilization là tín hiệu trễ.** CPU 70% với runqueue dài đã là vấn đề; CPU 95% với runqueue rỗng thì không. Dashboard chỉ có utilization là dashboard nhìn vào quá khứ.

Áp dụng cho JVM: **`queue depth` của thread pool quan trọng hơn `active thread count`.** Rất nhiều dashboard Java chỉ có cái sau.

---

---

# Phần 7 — Lab, lỗi production, câu hỏi và lộ trình

18 bài lab, 14 lỗi thường gặp, 21 câu hỏi mức Senior/Architect, checklist môi trường và tiêu chí tự đánh giá.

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

> Phương pháp bắt buộc: **viết giả thuyết và tín hiệu kỳ vọng TRƯỚC khi chạy.** Không làm bước này thì bạn chỉ đang xác nhận thứ mình đã biết.

| # | Lab | Cách làm | Tín hiệu kỳ vọng | Học được |
|---|---|---|---|---|
| 1 | Xác minh clocksource | JMH `System.nanoTime()` | 20-30ns/op nếu TSC | Nền tảng cho mọi đo lường sau |
| 2 | Cache line size | JMH stride 1,2,4...128 byte trên mảng lớn | Gãy khúc ở 64B | Xác nhận hằng số 64B bằng tay |
| 3 | MLP | Duyệt mảng tuần tự vs pointer chase (random permutation) | Chênh 20-50× dù cùng số lần truy cập | Dependent load phá MLP |
| 4 | Conflict miss | `double[512][512]` vs `[512][513]`, duyệt theo cột | `[513]` nhanh hơn rõ rệt | Set-associative |
| 5 | False sharing | 2 thread ghi 2 field `long` liền nhau, có/không `@Contended` | 5-20× | RFO ping-pong |
| 6 | `perf c2c` | Chạy lab 5 dưới `perf c2c record` | Report chỉ đúng offset trong line | Công cụ quyết định |
| 7 | Đọc assembly volatile | JMH `-prof perfasm` trên volatile read/write | `lock addl` ở write, `mov` trần ở read | Chi phí thật của `volatile` |
| 8 | JIT hoisting | `while(!stopped)` non-volatile, thread khác set sau 1s | Treo vĩnh viễn sau khi C2 compile | JIT reorder mạnh hơn hardware |
| **9** | **CPU throttling** | Container `--cpus=1`, `ParallelGCThreads=16`, tạo GC pressure | `nr_throttled` tăng, TTSP nổ | Nguyên nhân pause số 1 trong container |
| 10 | `ActiveProcessorCount` | `-Xlog:os+container=trace` với/không limits | JVM thấy sai số core | Bẫy container phổ biến nhất |
| **11** | **THP stall** | THP `always`+`defrag=always`, fragment RAM rồi allocate lớn | `compact_stall` tăng, canary thấy stall vài trăm ms | Pause vô hình với JVM |
| 12 | AlwaysPreTouch | Có/không, đo p999 canary trong 60s đầu | Không pretouch: spike rải rác | Demand paging |
| **13** | **Coordinated omission** | Cùng service, `wrk` vs `wrk2` cùng rps, chèn stall 200ms | p99 chênh 10-50× | Bài học đắt nhất phần C |
| 14 | Swap | `swapon` file nhỏ, `swappiness=60`, ép memory pressure | GC pause nổ tung | Vì sao JVM và swap không đội trời chung |
| 15 | Logging block | Async appender bounded queue + sink chậm, so với sync appender | Sync: business thread ở `write()` | Bẫy stdout/writeback |
| 16 | Lock bimodal | 1→64 thread trên một `synchronized` counter | Cliff, không phải dốc thoải | Fast path vs futex |
| 17 | Thread không bằng parallelism | Task CPU-bound thuần, pool size 1→8→64→1000 trên máy 8 core | Throughput đi ngang rồi giảm sau khi vượt số core | Concurrency ≠ parallelism |
| 18 | Chi phí thread lên GC | 100 vs 4000 thread idle, đo pause và TTSP | Pause dài hơn dù heap không đổi | Thread stack là GC root |
| 19 | TLB miss vs cache miss | Duyệt mảng 100MB với/không huge page, `perf stat -e dTLB-load-misses,cache-misses` | Huge page giảm mạnh dTLB-miss, cache-miss gần như không đổi | Hai tầng cache độc lập |
| 20 | Copy-on-write | JVM heap 8GB đã pretouch, gọi `Runtime.exec("echo")` 100 lần; so `POSIX_SPAWN` vs `FORK` | `FORK` chậm hơn hẳn, RSS nhảy tạm thời | COW + chi phí copy page table |
| 21 | Stack vs heap | JMH: object escape vs không escape, `-prof gc` | Không escape → `0 B/op` | Escape analysis, vì sao stack rẻ hơn |
| 22 | `MappedByteBuffer` vs `read()` | Đọc file 2GB bằng hai cách, đo throughput và major page fault | mmap nhanh hơn nhưng có major fault | Zero-copy và cái giá của nó |
| 23 | RSS không cộng được | Chạy 10 JVM cùng image, so `Σ RSS` với `free -h` và với `Σ PSS` | Σ RSS vượt RAM thật | Page cache dùng chung, CDS |
| **24** | **`fsync` là hàng rào** | `fio --fsync=1` với bs=4k, 64k, 1M | Latency gần như không đổi theo bs | Vì sao group commit hiệu quả |
| **25** | **`pg_test_fsync`** | Chạy trên mọi loại storage bạn có (local NVMe, EBS, NFS) | Chênh nhau 10-100× | Tách "chậm vì DB" khỏi "chậm vì đĩa" |
| 26 | Group commit | PostgreSQL `commit_delay=0` vs `=1000` với 50 client song song | TPS tăng mạnh, p99 tăng nhẹ | Little's Law cho I/O |
| 27 | Queue depth | `fio --rw=randread --iodepth=1,4,16,64` trên NVMe | IOPS tăng gần tuyến tính rồi bão hoà | `IOPS = QD / latency` |
| 28 | Dirty page throttling | Ghi liên tục 10GB, theo dõi `nr_dirty`; so `dirty_ratio` vs `dirty_bytes` | Có lúc `write()` bị chặn hẳn | Writer bị chặn mà JVM không biết |
| 29 | Buffer vs syscall | Ghi 100MB bằng `FileOutputStream` từng byte vs `BufferedOutputStream` | Chênh 100-1000× | Chi phí syscall |
| 30 | `flush()` ≠ `fsync()` | Ghi + `flush()`, `kill -9` JVM → dữ liệu còn; ghi + `flush()`, cắt điện VM → mất | Ba tầng buffer khác nhau | Mức bền vững |
| **31** | **Accept queue tràn** | Server `backlog=5`, app `Thread.sleep` trong accept loop, bắn 200 kết nối | `ss -lnt` Recv-Q đầy, `ListenOverflows` tăng, client timeout mà server im lặng | Sự cố không dấu vết |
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
2. **Đặt `limits.cpu` mà không đặt `ActiveProcessorCount`.** JVM sizing thread pool theo số core sai → throttle → TTSP. Lỗi cấu hình JVM-trong-K8s phổ biến nhất.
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
4. Pod `limits.cpu: 2` trên node 64 core, JVM mặc định. Tính ra số học vì sao một young GC "10ms" trở thành stall 200ms.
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
26. Copy-on-write là gì? Vì sao JDK 13 đổi mặc định `Runtime.exec()` sang `posix_spawn`?
27. Vì sao cộng cột RES của `top` cho mọi tiến trình có thể ra số lớn hơn RAM vật lý mà máy vẫn chạy bình thường?
28. `MappedByteBuffer` nhanh hơn `read()` nhờ cơ chế gì, và nó mang lại rủi ro gì cho GC pause?
29. Vẽ chuỗi từ `write()` của ứng dụng tới NAND. Chỉ ra hai chỗ dữ liệu "có vẻ đã ghi xong nhưng chưa an toàn".
30. `flush()` của Java, `fsync()` và write cache của ổ đĩa — ba thứ này xoá tầng buffer nào? Mất dữ liệu trong trường hợp nào?
31. Vì sao `fsync` 4KB và `fsync` 4MB tốn gần bằng nhau? Suy ra vì sao group commit tăng throughput mà không giảm latency.
32. "PostgreSQL COMMIT chậm" — liệt kê thứ tự loại trừ từ tầng ứng dụng xuống tầng thiết bị. Công cụ nào cắt đôi không gian tìm kiếm nhanh nhất?
33. Vì sao SSD doanh nghiệp đắt hơn SSD tiêu dùng cùng dung lượng nhiều lần? Điều đó ảnh hưởng gì tới `fsync`?
34. `IOPS = QD / latency`. Ổ ghi 1 triệu IOPS trên tờ rơi, latency 80µs. Một luồng đọc tuần tự từng request đạt bao nhiêu IOPS?
35. Vì sao PostgreSQL không dùng `O_DIRECT` cho data file, và điều đó ảnh hưởng thế nào tới cách đặt `memory.max` của container?
36. `full_page_writes` giải quyết vấn đề gì? Cái giá là gì và nó biểu hiện ra sao trong biểu đồ WAL?
37. Virtual thread có giúp gì cho file I/O không? Vì sao khác với socket I/O?
38. Chỉ ra **năm** chỗ trong Tầng 0 mà Little's Law xuất hiện. Điểm chung của cả năm là gì?
39. Client báo timeout, server không có log nào cho request đó. Liệt kê các cơ chế có thể và cách phân biệt.
40. Phân biệt SYN queue và accept queue. Ba tham số nào cùng quyết định giới hạn, và cái nào thắng?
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

**Tuần 2 — OS.** B1 → B9, lab 9-16.
*Mục tiêu:* đọc được `/proc` và `/sys` mà không tra Google, chẩn đoán được throttling trong 2 phút, có checklist môi trường mới.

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
