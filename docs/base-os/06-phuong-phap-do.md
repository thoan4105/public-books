> **Tầng 0 — Nền tảng trước JVM** · Phần 6/8
> [⌂ Mục lục](README.md) · [← Phần 5 — Networking](05-networking.md) · [Phần 7 — Lab & ôn tập →](07-lab-va-on-tap.md)

---

# Phần 6 — Phương pháp đo

Coordinated omission, thống kê latency, JMH, bộ công cụ, USE method. **Đo sai thì kiến thức ở Phần 2-5 trở nên vô dụng** — tệ hơn, nó dẫn bạn tự tin đi sai hướng.

| | |
|---|---|
| **Cần nắm trước** | Mục 0.1, 0.6, 0.7 của Phần 1. |
| **Thời lượng gợi ý** | ~1 tuần, lab 13 làm kỹ. |

!!! info "Phiên bản"
    Đối chiếu với JDK 21, tài liệu Gatling và k6, tháng 12/2026.

---

## Trong phần này

- [C1. Coordinated omission](#c1-coordinated-omission)
- [C2. Thống kê latency](#c2-thống-kê-latency)
- [C3. JMH: tại sao không tự viết benchmark được](#c3-jmh-tại-sao-không-tự-viết-benchmark-được)
- [C4. Bộ công cụ tầng 0](#c4-bộ-công-cụ-tầng-0)
- [C5. USE method như checklist](#c5-use-method-như-checklist)
- [Áp vào hệ thống của bạn](#áp-vào-hệ-thống-của-bạn)

---

> Phần này ngang hàng với hai phần trên vì lý do đơn giản: **đo sai thì kiến thức phần cứng và OS trở nên vô dụng, và tệ hơn, nó dẫn bạn tự tin đi sai hướng.**

## C1. Coordinated omission

### Định nghĩa

Coordinated omission xảy ra khi **tốc độ phát request của hệ thống đo bị ràng buộc bởi thời gian phản hồi của hệ thống được đo.** Hệ quả: đúng vào lúc hệ thống chậm nhất, bạn lấy được ít mẫu nhất.

### Số học cụ thể

Load generator closed-loop, 100 thread, mỗi thread gửi request rồi chờ response rồi gửi tiếp. Service bình thường 1ms → 100.000 rps. Xảy ra một stall 100ms.

**Cái bạn đo được:** 100 thread bị kẹt, mỗi thread ghi nhận một request ~100ms → **100 mẫu.**

**Cái đáng lẽ phải đo:** trong thế giới thật, người dùng không chờ. Trong 100ms đó, 10.000 request đã đến. Request đến ở thời điểm `t` sẽ có latency ít nhất `100 - t` ms, cộng thêm thời gian xả hàng đợi sau đó. Phân phối đúng: **10.000 mẫu trải từ 0 đến 100ms+**, chứ không phải 100 mẫu ở 100ms.

**Sai lệch:** thiếu 9.900 mẫu, tất cả đều thuộc phần đuôi. p99 báo ra thấp hơn sự thật nhiều lần.

> Điều làm coordinated omission nguy hiểm là kết quả sai vẫn **trông hợp lý**. Không có cảnh báo, không có lỗi. Bạn tune JVM để cải thiện một con số vốn đã là hư cấu.

**Đo thật** với 200 request/giây trong 10 giây, service đứng đúng 1 giây ([Lab 6](08-lab-chay-duoc.md#lab-6-cùng-một-sự-cố-hai-con-số-p99)):

| Cách phát tải | Mẫu trên 100 ms | p50 | p99 |
|---|---|---|---|
| Chờ xong mới gửi | 1 | 2,9 ms | **4 ms** |
| Gửi theo lịch | 181 | 4,5 ms | **910 ms** |

Cùng một service, cùng một sự cố.

### Cách xử lý

| Công cụ | Có bị CO không | Ghi chú |
|---|---|---|
| `wrk` | **Có** | Closed-loop |
| **`wrk2`** | Không | Gil Tene viết chính để sửa CO. Constant throughput + HdrHistogram |
| JMeter mặc định | **Có** | Thread group là closed-loop thuần |
| JMeter + Throughput Shaping + đủ thread | Giảm | Vẫn có thể CO nếu thread cạn |
| **Gatling** với `constantUsersPerSec` / `rampUsersPerSec` | Không | Open model (`injectOpen`). Closed model (`injectClosed`, `constantConcurrentUsers`) thì có |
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
Lúc đầu:               Interpreter (~20-100× chậm hơn)
                       + class loading + verification
~200 invocation:       C1 compile (tier 3, có profiling counter)
~5000 invocation:      C2 compile (tier 4)
Sau đó:                Có thể deopt và compile lại nếu assumption bị phá
```

(Ngưỡng mặc định của JDK 21, chưa tính vòng lặp; xem `Tier3*`, `Tier4*` trong `-XX:+PrintFlagsFinal`.)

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

## Áp vào hệ thống của bạn

Trong 15 phút, trả lời được sáu câu này là biết số liệu của mình có tin được không:

1. Kịch bản load test hiện tại là open hay closed? Tìm `constant-vus`, `constantConcurrentUsers`, Thread Group của JMeter, `wrk` không có `-R`.
2. Dashboard có chỗ nào lấy `avg()` của một percentile không? Tìm `avg(` đứng trước `quantile=` trong PromQL.
3. p99 đang đo ở đâu: trong handler, ở load balancer, hay ở client? Chênh lệch giữa chúng chính là thời gian xếp hàng.
4. CPU trong container được vẽ mỗi bao nhiêu giây? Đỉnh 10 ms không hiện trên đồ thị một phút.
5. Có vẽ `nr_throttled`, độ dài hàng đợi của pool, và thời gian chờ lấy connection không?
6. Load test có chạy tới điểm gãy không, hay chỉ tới mức mong đợi?

**Đo sai trông như thế nào ở production:** cả hai case ở [Phần 3](03-he-dieu-hanh.md#case-production) đều bắt đầu bằng một đồ thị CPU trung bình trông bình thường. Case GitHub ở [Phần 5](05-networking.md#case-production) là mẫu mực về cách loại trừ từng lớp thay vì đoán.

Tôi chưa tìm được bài công khai nào kể một sự cố có nguyên nhân trực tiếp là coordinated omission, nên phần đó dựa vào lab.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Dean, Barroso, [The Tail at Scale](https://research.google/pubs/the-tail-at-scale/) (CACM, 2013)
- Gil Tene, [wrk2](https://github.com/giltene/wrk2) và [HdrHistogram](https://github.com/HdrHistogram/HdrHistogram)
- Gatling, [Injection](https://docs.gatling.io/concepts/injection/); k6, [Open and closed models](https://grafana.com/docs/k6/latest/using-k6/scenarios/concepts/open-vs-closed/)
- OpenJDK, [JMH](https://github.com/openjdk/jmh)
- Brendan Gregg, [The USE Method](https://www.brendangregg.com/usemethod.html) và [Linux Performance](https://www.brendangregg.com/linuxperf.html)

---

[⌂ Mục lục](README.md) · [← Phần 5 — Networking](05-networking.md) · [Phần 7 — Lab & ôn tập →](07-lab-va-on-tap.md)
