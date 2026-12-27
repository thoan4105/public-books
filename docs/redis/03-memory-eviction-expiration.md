# 03 — Memory, eviction và expiration

Redis là hệ thống mà **bộ nhớ vừa là storage vừa là tài nguyên vận hành**. Hầu hết sự cố nghiêm trọng đều quy về memory.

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
2. **Expires dict** — mọi key có TTL nằm thêm trong một dict riêng (~thêm 30–50 byte/key).
3. Client input/output buffer.
4. Replication backlog + replica output buffer.
5. AOF buffer + AOF rewrite buffer.
6. Lua/Function cache, module.

Điều nhiều người bỏ sót: mục 3–5 có thể **phình đột ngột** và chính là nguyên nhân OOM chứ không phải dữ liệu.

---

## 2. Cơ chế

### 2.1 Allocator và fragmentation

Redis mặc định dùng **jemalloc**, phân bổ theo **size class** (8, 16, 32, 48, 64, 80, 96, 112, 128, 160...). Xin 130 byte → nhận 160 byte. Phần dư là **internal fragmentation**, không thể tránh.

**External fragmentation** xảy ra khi workload có nhiều size khác nhau và bị xoá xen kẽ: page vẫn giữ vài object sống nên OS không thu hồi được → `rss` cao dù `used_memory` giảm.

Đọc `mem_fragmentation_ratio`:

- `~1.0 – 1.5`: bình thường.
- `> 1.5`: phân mảnh thật. Bật `activedefrag yes` (jemalloc di chuyển object, tốn CPU) hoặc restart có kế hoạch.
- `< 1.0`: **nguy hiểm** — một phần Redis đã bị swap ra đĩa. Latency sẽ tăng hàng nghìn lần. Phải tắt swap hoặc giảm dữ liệu ngay.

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
  nếu số key hết hạn > 25% (tức > 5) → lặp lại ngay
  dừng khi vượt quota CPU (mặc định 25% thời gian của cycle)
```
Đây là thuật toán **xác suất**, đảm bảo kỳ vọng tỉ lệ key hết hạn còn tồn tại < 25%. Đổi lấy: không đảm bảo xoá đúng lúc, và nếu hàng triệu key hết hạn cùng thời điểm thì active expire sẽ ngốn CPU đáng kể trong nhiều chu kỳ.

**Trên replica:** replica **không tự xoá** key hết hạn. Nó chờ `DEL` do master propagate. Nhưng khi client đọc từ replica, replica **kiểm tra TTL logic** và trả `nil` dù key còn trong bộ nhớ. Hệ quả: `DBSIZE` trên replica có thể lớn hơn master, và `RANDOMKEY`/`SCAN` trên replica có thể trả về key đã hết hạn.

### 2.3 Eviction khi chạm maxmemory

Khi `used_memory > maxmemory`, trước mỗi command Redis gọi `performEvictions()` để giải phóng đủ chỗ. Nếu không giải phóng được → trả lỗi `OOM command not allowed when used memory > 'maxmemory'`.

| Policy | Hành vi |
|---|---|
| `noeviction` | Từ chối mọi write (đọc vẫn được). Mặc định. |
| `allkeys-lru` | Loại key ít dùng gần đây nhất, trên **toàn bộ** key |
| `allkeys-lfu` | Loại key ít dùng **thường xuyên** nhất |
| `allkeys-random` | Ngẫu nhiên |
| `volatile-lru/lfu/random` | Chỉ trên key **có TTL** |
| `volatile-ttl` | Key gần hết hạn nhất bị loại trước |

**LRU là xấp xỉ, không chính xác.** Redis không giữ linked list LRU toàn cục (tốn RAM và phải cập nhật mỗi lần truy cập). Thay vào đó, mỗi robj có 24 bit `lru` clock; khi cần evict, Redis lấy mẫu `maxmemory-samples` key (mặc định 5) và loại key cũ nhất trong mẫu. Từ 3.0 có thêm **pool 16 phần tử** giữ lại ứng viên tốt giữa các lần lấy mẫu → xấp xỉ rất gần LRU thật. Tăng samples lên 10 chính xác hơn, tốn CPU hơn.

**LFU (4.0+)** dùng 24 bit chia thành: 16 bit `decay time` + 8 bit `counter` logarit (Morris counter). Counter tăng theo xác suất giảm dần (`lfu-log-factor`) nên 8 bit biểu diễn được tần suất rất lớn; và giảm dần theo thời gian (`lfu-decay-time`) để key từng hot không "bất tử".

**Khi nào chọn gì:**

- Cache thuần với hot set rõ ràng, có key hot lâu dài → **LFU**. LRU dễ bị "cache pollution" bởi một job scan quét toàn bộ key một lần.
- Workload theo phiên/recency (session, token) → **LRU**.
- Redis chứa cả dữ liệu không được mất (lock, hàng đợi) lẫn cache → **volatile-lru** + kỷ luật: dữ liệu quan trọng **không đặt TTL**. Nhưng đây là thiết kế mong manh; tốt hơn là **tách instance**.
- Redis dùng như data store (queue, lock) → **noeviction**, và bạn phải alert memory sớm.

**Bẫy lớn:** `volatile-*` mà không key nào có TTL → hành xử như `noeviction`, write bị từ chối, mọi người ngơ ngác.

---

## 3. Ví dụ thực tế

**Sự cố mẫu:** Redis cache 32GB, policy `allkeys-lru`. 3h sáng job đối soát chạy `SCAN` + `GET` toàn bộ 40 triệu key để export. Sau đó sáng ra hit rate rớt từ 95% xuống 40%, DB quá tải.

Nguyên nhân: job scan làm mọi key cũ được "touch", đẩy hot set thật ra ngoài — cache pollution kinh điển. LRU không phân biệt "được đọc 1 lần bởi batch job" và "được đọc 1000 lần/phút bởi user".

Cách xử lý:

1. Đổi sang `allkeys-lfu` — counter của key batch chỉ tăng 1, không đủ để đánh bật key hot.
2. Hoặc cho job đọc từ **replica** riêng.
3. Hoặc job đọc thẳng từ PostgreSQL — dữ liệu gốc ở đó mà.

**Sizing thực tế:** đừng đặt `maxmemory` = RAM của máy. Công thức an toàn:
```
maxmemory ≈ (RAM * 0.55 .. 0.65)  nếu bật RDB/AOF rewrite (cần dư cho COW)
maxmemory ≈ (RAM * 0.80)          nếu tắt hoàn toàn persistence
```
Cộng thêm dư địa cho replication backlog và client buffer. Trong K8s, `limits.memory` phải cao hơn `maxmemory` đáng kể, nếu không kernel OOM-killer sẽ giết pod trước khi Redis kịp evict — và OOM-kill nghĩa là **mất toàn bộ dữ liệu chưa persist, không có graceful shutdown**.

---

## 4. Trade-off

| Quyết định | Được | Mất |
|---|---|---|
| Bật `activedefrag` | RSS giảm | CPU tăng 5–20%, latency jitter |
| Tăng `maxmemory-samples` | Evict chính xác hơn | CPU cho mỗi lần evict |
| LFU thay LRU | Chống pollution | Key mới bị evict sớm ("newcomer problem"), phải chỉnh `lfu-log-factor` |
| Đặt TTL cho mọi key | Tự dọn, hỗ trợ volatile policy | Thêm expires dict entry (~30-50B/key), risk cache miss đồng loạt |
| `maxmemory` cao sát RAM | Chứa nhiều dữ liệu hơn | Fork thất bại, OOM-kill, swap |

---

## 5. Best practices

- **Luôn set `maxmemory` và `maxmemory-policy` tường minh.** Mặc định `maxmemory 0` trong Docker/K8s = Redis ăn đến khi bị kill.
- Alert ở mức `used_memory / maxmemory > 80%`, không phải 95%.
- Theo dõi `evicted_keys` và `expired_keys` riêng biệt. `evicted_keys > 0` liên tục nghĩa là bạn đang mất dữ liệu do thiếu RAM chứ không phải do TTL.
- Rải TTL bằng jitter: `EX (3600 + random(0..600))` để tránh hết hạn đồng loạt.
- `MEMORY DOCTOR` và `MEMORY STATS` là công cụ chẩn đoán đầu tiên; `redis-cli --bigkeys` / `--memkeys` để tìm thủ phạm.
- Với dataset lớn, cân nhắc nén value phía client (LZ4/Snappy) — CPU app thường rẻ hơn RAM Redis. Đo tỉ lệ nén trước; JSON nén được 5–10x, protobuf thì không nhiều.

---

## 6. Bẫy production

1. **`maxmemory` không set trong K8s** → pod bị OOMKilled, mất RDB chưa ghi.
2. **`mem_fragmentation_ratio < 1`** → đang swap. Kiểm tra `vm.swappiness=0` và không đặt swap trên node Redis.
3. **Replica output buffer không giới hạn** khi full resync trên dataset lớn → master OOM. `client-output-buffer-limit replica 512mb 128mb 60`.
4. **Client `SUBSCRIBE` chậm** → pubsub buffer phình. Giới hạn `pubsub 32mb 8mb 60`.
5. **Hàng triệu key hết hạn cùng lúc** → active expire ngốn CPU, latency tăng, `expired_keys` nhảy vọt.
6. **Đặt `noeviction` cho cache** → khi đầy, mọi `SET` fail, ứng dụng ném exception thay vì degrade êm.
7. **Xoá big key bằng `DEL`** giữa giờ cao điểm → block. Luôn `UNLINK`.

---

## 7. Câu hỏi tự kiểm tra

1. `used_memory` giảm nhưng `used_memory_rss` không giảm — giải thích và nêu 2 cách xử lý.
2. Vì sao replica không tự xoá key hết hạn, và điều đó ảnh hưởng gì đến việc đọc từ replica?
3. LFU dùng 8 bit counter — làm sao đếm được key truy cập hàng triệu lần?
4. Policy `volatile-lru` với dataset không key nào có TTL sẽ xảy ra gì?
5. Bạn có 64GB RAM, muốn chứa bao nhiêu dữ liệu Redis nếu bật AOF + RDB? Lập luận.
