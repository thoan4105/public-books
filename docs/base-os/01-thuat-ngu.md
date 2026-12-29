> **Tầng 0 — Nền tảng trước JVM** · Phần 1/8
> [⌂ Mục lục](README.md) · [Phần 2 — Phần cứng →](02-phan-cung.md)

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
*Mẹo ghi nhớ:* nếu 1 chu kỳ CPU (0,33 ns) là 1 giây thì đọc RAM (~80 ns) là khoảng 4 phút, đọc SSD (~100 µs) là hơn 3 ngày.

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
Hiện tượng: qua nhiều thập kỷ, tốc độ tính của CPU tăng nhanh hơn hẳn mức giảm độ trễ của RAM. Khoảng cách ngày càng lớn giữa "CPU tính nhanh cỡ nào" và "lấy dữ liệu về nhanh cỡ nào".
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
Tình huống: core A muốn đọc một cache line mà core B đang giữ ở trạng thái Modified. Dữ liệu phải chuyển từ cache của B sang A. Tốn 80-120 chu kỳ (~30-40ns) trong cùng socket, đắt gấp 2-3 lần một L3 hit thường. Nếu line nằm ở **socket khác** thì ngang hoặc hơn đọc từ RAM.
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

Trong container, OOMKill xảy ra khi `memory.current` của cgroup (chủ yếu là RSS) chạm `memory.max` mà không thu hồi được nữa; không liên quan tới VIRT. Cột VIRT gần như vô dụng với JVM.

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
*Chỗ gặp trong JVM:* CDS archive chia sẻ metadata class giữa nhiều JVM, và `MAP_PRIVATE` file-backed nói chung.

**PSS (Proportional Set Size)**
Biến thể của RSS có chia đều page dùng chung: một page được 4 tiến trình dùng thì mỗi tiến trình tính 1/4. Vì COW và page cache dùng chung, **cộng RSS của mọi tiến trình có thể vượt RAM vật lý** mà máy vẫn bình thường — lúc đó PSS mới là con số đúng. Xem `/proc/<pid>/smaps_rollup`.

**Overcommit**
Chính sách Linux cho phép hứa nhiều bộ nhớ hơn thực có (`vm.overcommit_memory`), vì đa số chương trình không chạm hết chỗ đã xin. JVM khai thác điều này để `mmap` toàn bộ `-Xmx` lúc khởi động. *Trong container có `memory.max` thì lời hứa này không cứu bạn:* chạm tới đâu tính tới đó.

**MappedByteBuffer / Zero-copy**
`FileChannel.map()` tạo file-backed mapping: đọc file mà **không copy** từ page cache sang buffer ứng dụng. Kafka gửi dữ liệu cho consumer bằng cơ chế khác, `sendfile`.
*Hai bẫy:* truy cập page chưa nạp gây **major page fault** — nếu rơi vào lúc GC đang STW thì pause nổ; và kiểu `map()` cũ chỉ giải phóng khi `Cleaner` chạy; unmap đúng lúc cần `Arena`, chính thức từ JDK 22.

**CDS (Class Data Sharing)**
Cơ chế JVM lưu sẵn metadata class đã parse vào một archive, rồi `mmap` nó `MAP_PRIVATE` file-backed. Nhiều JVM trên cùng máy chia sẻ page vật lý nhờ COW. Giảm startup time và RSS tổng.

**Page cache (bộ đệm trang của OS)**
RAM mà kernel dùng để lưu đệm nội dung file. Khi bạn `write()`, dữ liệu vào page cache và hàm trả về ngay; kernel ghi xuống đĩa sau (**writeback**).

**Dirty page (trang bẩn)**
Page trong page cache đã bị sửa nhưng chưa ghi xuống đĩa. Khi tỉ lệ dirty vượt `vm.dirty_ratio` (mặc định 20% **bộ nhớ khả dụng**, không phải tổng RAM), kernel **chặn** tiến trình đang gọi `write()` cho tới khi flush bớt — Java thread đứng im mà không có log nào của JVM ghi nhận.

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
Thành phần kernel quyết định thread nào chạy trên core nào, lúc nào. Linux dùng CFS, và bắt đầu chuyển sang EEVDF từ bản 6.6.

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
*Vì sao nguy hiểm với JVM:* nhiều thread chạy cùng lúc (GC, pool của ứng dụng) đốt sạch quota rất nhanh, kéo theo cả ứng dụng đứng yên. Kiểm tra bằng `nr_throttled` trong `/sys/fs/cgroup/cpu.stat`.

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

**Carrier thread và pinning**
Carrier là OS thread chạy các virtual thread. **Pinning** (bị ghim) là khi virtual thread chờ mà không gỡ được khỏi carrier, làm carrier chờ theo. Trên JDK 21–23 xảy ra khi chờ trong `synchronized`; từ JDK 24 chỉ còn khi có native frame. Chi tiết ở [B4](03-he-dieu-hanh.md#virtual-thread-bị-ghim-vào-carrier).

**cpuset**
Cách giới hạn CPU khác quota: chỉ định hẳn những CPU nào được dùng. Không có throttling, đổi lại không mượn được CPU rảnh.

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
- **C1** (từ khoảng 200 lần gọi): biên dịch nhanh, tối ưu vừa phải, đồng thời **thu thập profile**
- **C2** (từ khoảng 5.000 lần gọi): biên dịch chậm, tối ưu tối đa, dựa trên profile mà C1 thu được

Ngưỡng trên là `Tier3InvocationThreshold` và `Tier4InvocationThreshold` của JDK 21; vòng lặp có ngưỡng riêng. Xem bằng `java -XX:+PrintFlagsFinal -version`.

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
Sai lầm đo lường: khi hệ thống chậm lại, bộ đo cũng tự động chậm theo, nên **đúng lúc hệ thống tệ nhất thì lấy được ít mẫu nhất**. Kết quả: p99 bị đánh giá thấp nhiều lần; [Lab 6](08-lab-chay-duoc.md#lab-6-cùng-một-sự-cố-hai-con-số-p99) cho 4 ms so với 910 ms.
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

*Đặc tính quan trọng nhất:* với lượng ghi nhỏ, chi phí `fsync` **gần như cố định**. Đo trên một ổ NVMe tiêu dùng, 4 KB và 1 MB đều khoảng 3 ms; tới 16 MB mới lên 14 ms. Đây là nền tảng của group commit.

*Trong Java:* `channel.force(true)` ≈ `fsync`, `channel.force(false)` ≈ `fdatasync`. **`flush()` của stream KHÔNG phải fsync** — nó chỉ đẩy từ buffer JVM xuống page cache.

**Group commit**
Kỹ thuật gom nhiều transaction vào **một** lần `fsync`. Một `fsync` nhỏ có chi phí gần như cố định, nên gom càng nhiều transaction thì mỗi transaction gánh càng ít. Chính là Little's Law áp dụng cho I/O.

**`O_DIRECT`**
Cờ mở file yêu cầu bỏ qua page cache, đọc/ghi thẳng giữa buffer ứng dụng và thiết bị. Tránh double-buffering, nhưng đòi hỏi alignment nghiêm ngặt và mất readahead. Oracle và MySQL/InnoDB dùng; **PostgreSQL cố tình không dùng cho data file** vì dựa vào page cache của OS.

**Volatile write cache**
DRAM trên chính ổ đĩa. Ổ xác nhận ghi xong khi dữ liệu mới vào đây, chưa xuống NAND. `fsync` phát lệnh FLUSH để buộc đẩy xuống. Nếu ổ hoặc controller không làm đúng lệnh này, `fsync` báo xong mà dữ liệu vẫn mất khi cúp điện.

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
Chuyển dữ liệu mà không copy qua userspace. `sendfile()` (Java: `FileChannel.transferTo`) copy thẳng page cache → socket; `mmap` cho phép đọc file không copy. Kafka dùng `sendfile` khi gửi log cho consumer.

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

- **SYN queue**: kết nối đang bắt tay dở. Giới hạn cũng là `min(listen(backlog), net.core.somaxconn)`. Đầy thì kernel chuyển sang SYN cookie (mặc định bật). `tcp_max_syn_backlog` chỉ còn tác dụng khi tắt SYN cookie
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
*Bẫy:* `tcp_slow_start_after_idle=1` (mặc định) thu nhỏ `cwnd` khi kết nối nằm im quá một RTO. Pool giữ được kết nối nhưng không giữ được tốc độ.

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
Thời gian chờ để **lấy được** một connection từ pool. Mặc định 3 phút ở Apache HttpClient 5 và OpenFeign, coi như vô hạn. **Đây là chốt chặn quan trọng nhất chống cascading failure**, và cũng là tham số hay bị quên nhất.

**Bulkhead**
Mẫu thiết kế cách ly sự cố: giới hạn tài nguyên một thành phần được dùng, để nó hỏng thì không kéo cả hệ thống. Connection pool và bounded queue của thread pool đều là bulkhead.

**Timeout budget**
Nguyên tắc: timeout phải **giảm dần** khi đi sâu vào chuỗi gọi. API có SLA 1s mà cho downstream 10s thì timeout của bạn vô nghĩa.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

Trang này là bảng tra cứu; nguồn của từng chủ đề nằm cuối bài tương ứng: [Phần 2](02-phan-cung.md#nguồn-tham-khảo), [Phần 3](03-he-dieu-hanh.md#nguồn-tham-khảo), [Phần 4](04-io.md#nguồn-tham-khảo), [Phần 5](05-networking.md#nguồn-tham-khảo), [Phần 6](06-phuong-phap-do.md#nguồn-tham-khảo).

- Linux, [IP Sysctl](https://docs.kernel.org/networking/ip-sysctl.html), [sysctl vm](https://docs.kernel.org/admin-guide/sysctl/vm.html), [Control Group v2](https://docs.kernel.org/admin-guide/cgroup-v2.html)
- [JEP 491: Synchronize Virtual Threads without Pinning](https://openjdk.org/jeps/491)

Các con số ns, µs không kèm nguồn là bậc độ lớn để ước lượng.

---

[⌂ Mục lục](README.md) · [Phần 2 — Phần cứng →](02-phan-cung.md)
