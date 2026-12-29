# 03 — Memory, eviction và expiration

Redis là hệ thống mà **bộ nhớ vừa là storage vừa là tài nguyên vận hành**. Rất nhiều sự cố bắt đầu từ memory.

!!! info "Phiên bản"
    Đối chiếu với Redis 8.10.3. Khác bản cũ: có thêm hai policy `allkeys-lrm` và `volatile-lrm` (8.6), và không còn AOF rewrite buffer (từ 7.0).

## 1. Khái niệm: bộ nhớ đi đâu

`INFO memory` cho bạn các con số then chốt:

| Metric | Ý nghĩa |
|---|---|
| `used_memory` | Redis **nghĩ** nó đang dùng (theo allocator) |
| `used_memory_rss` | OS **thấy** process chiếm (Resident Set Size) |
| `mem_fragmentation_ratio` | `rss / used_memory` |
| `used_memory_peak` | Đỉnh lịch sử — quyết định RSS thực tế |
| `used_memory_lua` / `functions` | Bộ nhớ script |
| `mem_clients_normal` / `mem_clients_slaves` | Output buffer của client và replica |
| `mem_replication_backlog` | Ring buffer cho partial resync |
| `maxmemory` / `maxmemory_policy` | Ngưỡng và chính sách |

Cấu thành `used_memory`:

1. Dữ liệu thật (key + value + overhead robj/dict entry).
2. Chi phí của TTL: key có TTL được ghi nhận thêm trong một cấu trúc riêng. Đo trên 8.10.3 với 1 triệu key ngắn: thêm khoảng 22 byte mỗi key.
3. Client input/output buffer.
4. Replication backlog + replica output buffer.
5. AOF buffer (trước 7.0 còn có AOF rewrite buffer).
6. Lua/Function cache, module.

Điều nhiều người bỏ sót: mục 3–5 có thể **phình đột ngột** và có thể là nguyên nhân OOM chứ không phải dữ liệu.

Chúng cũng không được đối xử như nhau khi so với `maxmemory`: buffer của **client thường** được tính, còn output buffer của replica và AOF buffer thì **không** tính (xem `mem_not_counted_for_evict`). Vì vậy Redis có thể vượt `maxmemory` mà không evict gì.

---

## 2. Cơ chế

### 2.1 Allocator và fragmentation

Redis mặc định dùng **jemalloc**, phân bổ theo **size class** (8, 16, 32, 48, 64, 80, 96, 112, 128, 160...). Xin 130 byte → nhận 160 byte. Phần dư là **internal fragmentation**, không thể tránh.

**External fragmentation** xảy ra khi workload có nhiều size khác nhau và bị xoá xen kẽ: page vẫn giữ vài object sống nên OS không thu hồi được → `rss` cao dù `used_memory` giảm.

Đọc `mem_fragmentation_ratio`:

- `~1.0 – 1.5`: bình thường.
- `> 1.5`: phân mảnh thật. Bật `activedefrag yes` (jemalloc di chuyển object, tốn CPU) hoặc restart có kế hoạch.
- `< 1.0`: **nguy hiểm** — thường là một phần Redis đã bị swap ra đĩa. Kiểm tra swap thật sự (`/proc/<pid>/smaps`) rồi giảm dữ liệu hoặc thêm RAM.

Cấu hình bắt buộc trên host Redis:
```
vm.overcommit_memory = 1        # để fork không thất bại
transparent_hugepage = never    # THP làm COW copy 2MB thay vì 4KB → latency spike
```

### 2.2 Expiration: lazy + active

Redis **không** có timer cho từng key (không khả thi với 50 triệu key). Nó dùng hai cơ chế:

**Lazy expire** — khi truy cập key, `lookupKey` kiểm tra TTL; hết hạn thì xoá và trả `nil`.
Vấn đề: key hết hạn mà **không ai đọc** sẽ nằm mãi trong RAM.

**Active expire** — trong `serverCron`, thuật toán lấy mẫu:
```
lặp:
  chọn ngẫu nhiên 20 key từ expires dict
  xoá những key đã hết hạn
  nếu tỉ lệ key hết hạn trong mẫu còn cao hơn ngưỡng → lặp lại ngay
  dừng khi vượt quota CPU (tối đa 25% thời gian)
```
Đây là thuật toán **xác suất**, nhắm tới việc giữ tỉ lệ key đã hết hạn nhưng chưa bị xoá ở khoảng 10% với `active-expire-effort 1` mặc định (theo `redis.conf`; con số 25% trong nhiều bài viết là của bản cũ). Đổi lấy: không đảm bảo xoá đúng lúc, và nếu hàng triệu key hết hạn cùng thời điểm thì active expire sẽ ngốn CPU đáng kể trong nhiều chu kỳ.

**Trên replica:** replica **không tự xoá** key hết hạn. Nó chờ `DEL` do master propagate. Nhưng khi client đọc từ replica, replica **kiểm tra TTL logic** và trả `nil` dù key còn trong bộ nhớ. Hệ quả: `DBSIZE` trên replica vẫn đếm cả key đã hết hạn mà master chưa kịp xoá.

### 2.3 Eviction khi chạm maxmemory

Khi `used_memory > maxmemory`, trước mỗi command Redis gọi `performEvictions()` để giải phóng đủ chỗ. Nếu không giải phóng được → trả lỗi `OOM command not allowed when used memory > 'maxmemory'`.

| Policy | Hành vi |
|---|---|
| `noeviction` | Từ chối mọi write (đọc vẫn được). Mặc định. |
| `allkeys-lru` | Loại key ít dùng gần đây nhất, trên **toàn bộ** key |
| `allkeys-lfu` | Loại key ít dùng **thường xuyên** nhất |
| `allkeys-random` | Ngẫu nhiên |
| `allkeys-lrm` (8.6+) | Loại key lâu không được **ghi** nhất; đọc không làm key "mới" lại |
| `volatile-lru/lfu/lrm/random` | Chỉ trên key **có TTL** |
| `volatile-ttl` | Key gần hết hạn nhất bị loại trước |

**LRU là xấp xỉ, không chính xác.** Redis không giữ linked list LRU toàn cục (tốn RAM và phải cập nhật mỗi lần truy cập). Thay vào đó, mỗi robj có 24 bit `lru` clock; khi cần evict, Redis lấy mẫu `maxmemory-samples` key (mặc định 5) và loại key cũ nhất trong mẫu. Từ 3.0 có thêm **pool 16 phần tử** giữ lại ứng viên tốt giữa các lần lấy mẫu → xấp xỉ rất gần LRU thật. Tăng samples lên 10 chính xác hơn, tốn CPU hơn.

**LFU (4.0+)** dùng 24 bit chia thành: 16 bit `decay time` + 8 bit `counter` logarit (Morris counter). Counter tăng theo xác suất giảm dần (`lfu-log-factor`) nên 8 bit biểu diễn được tần suất rất lớn; và giảm dần theo thời gian (`lfu-decay-time`) để key từng hot không "bất tử".

**Khi nào chọn gì:**

- Cache thuần với hot set rõ ràng, có key hot lâu dài → **LFU**. LRU dễ bị "cache pollution" bởi một job scan quét toàn bộ key một lần.
- Workload theo phiên/recency (session, token) → **LRU**.
- Redis chứa cả dữ liệu không được mất (lock, hàng đợi) lẫn cache → **volatile-lru** + kỷ luật: dữ liệu quan trọng **không đặt TTL**. Nhưng đây là thiết kế mong manh; tốt hơn là **tách instance**.
- Redis dùng như data store (queue, lock) → **noeviction**, và bạn phải alert memory sớm.

**Bẫy lớn:** `volatile-*` mà không key nào có TTL → hành xử như `noeviction`, write bị từ chối. [Lab 3](18-lab.md) cho thấy đúng điều đó: `volatile-lru` không TTL ghi được 47.594 trên 60.000 key rồi báo lỗi, `evicted_keys` bằng 0, giống hệt `noeviction`.

---

## 3. Ví dụ thực tế

**Tình huống minh hoạ** (không phải sự cố có thật): Redis cache 32GB, policy `allkeys-lru`. 3h sáng job đối soát chạy `SCAN` + `GET` toàn bộ 40 triệu key để export. Sáng ra hit rate rớt mạnh, DB quá tải.

Nguyên nhân: job scan làm mọi key cũ được "touch", đẩy hot set thật ra ngoài — cache pollution kinh điển. LRU không phân biệt "được đọc 1 lần bởi batch job" và "được đọc 1000 lần/phút bởi user".

Cách xử lý:

1. Đổi sang `allkeys-lfu` — một lần đọc không đủ để key lạnh thắng key hot. Nếu dữ liệu nên bị loại theo lần ghi cuối thì xem `allkeys-lrm` (8.6+): đọc quét không ảnh hưởng gì tới nó.
2. Hoặc cho job đọc từ **replica** riêng.
3. Hoặc job đọc thẳng từ PostgreSQL — dữ liệu gốc ở đó mà.

**Sizing thực tế:** đừng đặt `maxmemory` = RAM của máy. Điểm khởi đầu theo kinh nghiệm, cần chỉnh lại theo số đo của bạn:
```
maxmemory ≈ (RAM * 0.55 .. 0.65)  nếu bật RDB/AOF rewrite (cần dư cho COW)
maxmemory ≈ (RAM * 0.80)          nếu tắt hoàn toàn persistence
```
Cộng thêm dư địa cho replication backlog và client buffer. Trong K8s, `limits.memory` phải cao hơn `maxmemory` đáng kể, nếu không kernel OOM-killer sẽ giết pod trước khi Redis kịp evict — và OOM-kill nghĩa là **mất toàn bộ dữ liệu chưa persist, không có graceful shutdown**.

---

## 4. Trade-off

| Quyết định | Được | Mất |
|---|---|---|
| Bật `activedefrag` | RSS giảm | Tốn CPU của main thread: mặc định từ 1% tới 25% (`active-defrag-cycle-min/max`) |
| Tăng `maxmemory-samples` | Evict chính xác hơn | CPU cho mỗi lần evict |
| LFU thay LRU | Chống pollution | Key mới bị evict sớm ("newcomer problem"), phải chỉnh `lfu-log-factor` |
| Đặt TTL cho mọi key | Tự dọn, hỗ trợ volatile policy | Thêm khoảng 22 byte/key (lab), risk cache miss đồng loạt |
| `maxmemory` cao sát RAM | Chứa nhiều dữ liệu hơn | Fork thất bại, OOM-kill, swap |

---

## 5. Best practices

- **Luôn set `maxmemory` và `maxmemory-policy` tường minh.** Mặc định `maxmemory 0` trong Docker/K8s = Redis ăn đến khi bị kill.
- Với instance không được evict (lock, queue): alert sớm, ví dụ ở 80% `maxmemory`, để còn thời gian xử lý. Với cache `allkeys-*` thì chạm trần là chuyện bình thường; khi đó theo dõi tốc độ evict và hit rate.
- Theo dõi `evicted_keys` và `expired_keys` riêng biệt. `evicted_keys` tăng liên tục nghĩa là key bị loại vì thiếu chỗ chứ không phải vì hết hạn.
- Rải TTL bằng jitter: `EX (3600 + random(0..600))` để tránh hết hạn đồng loạt.
- `MEMORY DOCTOR` và `MEMORY STATS` là công cụ chẩn đoán đầu tiên; `redis-cli --bigkeys` / `--memkeys` để tìm thủ phạm.
- Với dataset lớn, cân nhắc nén value phía client (LZ4/Snappy) — CPU app thường rẻ hơn RAM Redis. Đo tỉ lệ nén trên dữ liệu thật trước; value ngắn thường không đáng nén.

---

## 6. Bẫy production

1. **`maxmemory` không set trong K8s** → pod bị OOMKilled, mất RDB chưa ghi.
2. **`mem_fragmentation_ratio < 1`** → đang swap. Kiểm tra `vm.swappiness=0` và không đặt swap trên node Redis.
3. **Replica output buffer không giới hạn** khi full resync trên dataset lớn → master hết RAM, vì buffer này nằm ngoài `maxmemory`. Mặc định là `replica 256mb 64mb 60`; đừng đặt về 0.
4. **Client `SUBSCRIBE` chậm** → pubsub buffer phình. Giữ giới hạn mặc định `pubsub 32mb 8mb 60`.
5. **Hàng triệu key hết hạn cùng lúc** → active expire ngốn CPU, latency tăng, `expired_keys` nhảy vọt.
6. **Đặt `noeviction` cho cache** → khi đầy, mọi `SET` fail, ứng dụng ném exception thay vì degrade êm.
7. **Xoá big key bằng `DEL`** giữa giờ cao điểm → block. Luôn `UNLINK`.

---

## 7. Case production

### 7.1 GitLab, 2022: cache đầy và nhịp giật vài phút một lần

**Bối cảnh.** GitLab.com dùng một cụm Redis riêng làm cache, policy LRU, bản 6.2 khi phân tích (bài đăng 28/11/2022).

**Triệu chứng.** Vào giờ cao điểm ngày làm việc, cứ vài phút lại có một nhịp chậm. Khoảng 2 triệu request mỗi ngày làm việc mất hơn 1 giây vì chuyện này.

**Cơ chế.** Khi bộ nhớ chạm trần, mọi thứ lặp theo ba pha:

1. Chạy bình thường, 7–15 phút, bộ nhớ đầy dần.
2. Chạm `maxmemory`. Main thread phải evict trước khi nhận thêm dữ liệu; CPU bão hoà trong 6–8 giây, tốc độ xử lý rơi từ khoảng 25 nghìn xuống 5 nghìn lệnh/giây.
3. Hồi lại trong 30–60 giây, bộ nhớ giảm 300–500 MB, rồi quay về pha 1.

Vì sao evict cả trăm MB trong khi chỉ thiếu một ít? Vì vòng lặp tự nuôi nó. Main thread bận evict → lệnh xếp hàng → **buffer của client phình ra** → buffer client được tính vào `maxmemory` → lại phải evict nhiều hơn.

Cần đủ ba điều kiện cùng lúc: bộ nhớ đầy, CPU của main thread gần bão hoà, và nhiều client.

**Cách xử lý.** Chỉnh `maxmemory-eviction-tenacity` và `lazyfree` không giúp được. Thứ có tác dụng là làm cho bộ nhớ không chạm trần: giảm TTL mặc định từ 2 tuần xuống 8 giờ. Dữ liệu giữ trong cache ít hẳn đi mà hit rate không giảm đáng kể. Họ cũng chuyển một số key sang cache phía client và tách bớt workload.

**Áp vào hệ thống của bạn.**

- Xem `evicted_keys` theo thời gian ở độ phân giải vài giây. Hình răng cưa cùng nhịp với latency là dấu hiệu của case này.
- Hỏi lại TTL. "Cache 30 ngày cho chắc" nghĩa là cache lúc nào cũng đầy, và lúc nào cũng sống sát trần.
- Đặt `maxmemory-clients` (mặc định 0, không giới hạn) để buffer client không ăn hết chỗ của dữ liệu.

**Giới hạn.** Chạm trần không tự động gây hoạ. [Lab 7](18-lab.md) cho Redis evict liên tục nhưng CPU còn dư: throughput gần như không đổi. Đừng sửa TTL chỉ vì thấy `evicted_keys` khác 0.

---

## 8. Câu hỏi tự kiểm tra

1. `used_memory` giảm nhưng `used_memory_rss` không giảm — giải thích và nêu 2 cách xử lý.
2. Vì sao replica không tự xoá key hết hạn, và điều đó ảnh hưởng gì đến việc đọc từ replica?
3. LFU dùng 8 bit counter — làm sao đếm được key truy cập hàng triệu lần?
4. Policy `volatile-lru` với dataset không key nào có TTL sẽ xảy ra gì?
5. Bạn có 64GB RAM, muốn chứa bao nhiêu dữ liệu Redis nếu bật AOF + RDB? Lập luận.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- GitLab, [How we diagnosed and resolved Redis latency spikes with BPF and other tools](https://about.gitlab.com/blog/how-we-diagnosed-and-resolved-redis-latency-spikes/) (28/11/2022)
- Redis, [Key eviction](https://redis.io/docs/latest/develop/reference/eviction/)
- Redis 8.10, [redis.conf](https://raw.githubusercontent.com/redis/redis/8.10/redis.conf): `active-expire-effort`, `maxmemory-*`, `active-defrag-*`, `client-output-buffer-limit`
- Redis, [8.6 release notes](https://redis.io/docs/latest/operate/oss_and_stack/stack-with-enterprise/release-notes/redisce/redisos-8.6-release-notes/): policy LRM
