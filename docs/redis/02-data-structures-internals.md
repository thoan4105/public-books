# 02 — Data structures & internals

Đây là file quan trọng nhất của series. Hiểu encoding = biết trước lệnh nào O(1), lệnh nào O(N), và vì sao 1 triệu key ngốn 3GB thay vì 300MB.

## 1. Khái niệm: hai tầng trừu tượng

Redis tách **kiểu logic** (string, list, hash, set, zset...) khỏi **encoding vật lý**. Cùng một `Hash` có thể được lưu bằng `listpack` (mảng byte liền kề) hoặc `hashtable` (dict) tuỳ kích thước.

```
robj {
  type   : 4 bit   // OBJ_STRING, OBJ_LIST, OBJ_HASH, OBJ_SET, OBJ_ZSET, OBJ_STREAM
  encoding: 4 bit  // OBJ_ENCODING_INT, EMBSTR, RAW, LISTPACK, QUICKLIST, HT, SKIPLIST, INTSET
  lru    : 24 bit  // clock LRU hoặc counter LFU
  refcount: int
  ptr    : void*
}
```

Kiểm tra bằng `OBJECT ENCODING key` — đây là lệnh bạn nên chạy trước khi ký duyệt bất kỳ design nào dùng Hash/ZSet lớn.

---

## 2. Cơ chế từng cấu trúc

### 2.1 String — SDS (Simple Dynamic String)

Không dùng C string. SDS lưu `len`, `alloc`, `flags`, `buf[]`.

- `strlen` là O(1).
- Binary-safe (chứa được `\0`, ảnh nhị phân, protobuf).
- Pre-allocation: khi tăng chuỗi <1MB, cấp phát gấp đôi → `APPEND` amortized O(1).
- 5 biến thể header (`sdshdr5/8/16/32/64`) để tiết kiệm byte cho chuỗi ngắn.

Ba encoding của String:

| Encoding | Điều kiện | Đặc điểm |
|---|---|---|
| `int` | Giá trị là số nguyên ≤ 20 chữ số | Lưu thẳng long trong `ptr`, 0 byte cấp phát thêm; số 0–9999 còn được **shared object** |
| `embstr` | Chuỗi ≤ 44 byte | robj + SDS cấp phát **một lần liền kề** → 1 lần malloc, cache-friendly, **immutable** |
| `raw` | > 44 byte, hoặc đã bị `APPEND`/`SETRANGE` | 2 lần malloc, robj trỏ tới SDS riêng |

Lưu ý: `APPEND` lên một `embstr` sẽ convert sang `raw` vĩnh viễn, kể cả khi chuỗi vẫn ngắn.

### 2.2 List — quicklist (+ listpack)

Redis 7: list nhỏ = **listpack** đơn lẻ; lớn hơn = **quicklist** = danh sách liên kết hai chiều mà **mỗi node là một listpack** (trước 7.0 là ziplist).

Vì sao không dùng linked list thuần: mỗi phần tử tốn 2 con trỏ (16 byte) + overhead malloc, và duyệt gây cache miss liên tục. Vì sao không dùng mảng liền kề thuần: chèn đầu/cuối O(N) khi list rất dài, và phải realloc khối lớn.

Quicklist là compromise: `list-max-listpack-size 128` (số phần tử/node) và tuỳ chọn nén các node ở giữa bằng LZF (`list-compress-depth`) — hữu ích cho log/queue mà chỉ chạm hai đầu.

Hệ quả vận hành: `LPUSH/RPUSH/LPOP/RPOP` O(1); `LINDEX`, `LINSERT`, `LREM` là **O(N)**. Đừng dùng list làm nơi tra cứu.

### 2.3 Hash — listpack → hashtable

- Nhỏ (`hash-max-listpack-entries 128`, `hash-max-listpack-value 64`): listpack, lưu tuần tự `field,value,field,value`. Tra cứu O(N) nhưng N ≤ 128 và dữ liệu nằm liền trong cache line → thực tế nhanh hơn hashtable, và **tiết kiệm 5–10 lần bộ nhớ**.
- Vượt ngưỡng: chuyển sang `hashtable` (dict). **Chuyển một chiều, không quay lại** kể cả khi bạn xoá bớt field.

Từ Redis 7.4: hỗ trợ **TTL trên từng field** (`HEXPIRE`) — trước đó TTL chỉ áp cho cả key.

### 2.4 Set — intset / listpack / hashtable

| Encoding | Điều kiện |
|---|---|
| `intset` | Toàn bộ phần tử là integer và số lượng ≤ `set-max-intset-entries` (512) |
| `listpack` | Có phần tử không phải số, nhưng nhỏ (7.2+) |
| `hashtable` | Còn lại |

`intset` là mảng số **sắp xếp**, tìm kiếm bằng binary search O(log N), cực gọn bộ nhớ. Nhưng chèn là O(N) vì phải dịch mảng, và nó tự **upgrade encoding** int16→int32→int64 khi gặp số lớn (thao tác O(N) toàn mảng).

### 2.5 Sorted Set — listpack / skiplist + dict

Đây là cấu trúc đắt nhất và cũng mạnh nhất.

Encoding `skiplist` thực chất là **hai cấu trúc song song**:

- **dict**: `member → score`, cho `ZSCORE` O(1).
- **skiplist**: sắp theo `(score, member)`, cho range query O(log N + M).

Skiplist thay cho balanced tree vì: dễ implement đúng, dễ làm range query, không cần rebalancing phức tạp, và hiệu năng tương đương. Mỗi node có số tầng ngẫu nhiên theo phân phối hình học (p=0.25, tối đa 32 tầng).

Chi phí: **mỗi member lưu 2 lần** (trong dict và trong skiplist) + con trỏ nhiều tầng. Một ZSet 1 triệu member dễ dàng chiếm >100MB. Đây là nguồn OOM phổ biến nhất trong các hệ thống dùng ZSet làm leaderboard/priority queue.

### 2.6 dict và incremental rehash

Keyspace chính là một `dict`: mảng bucket + chaining. Load factor > 1 → rehash lên gấp đôi (nếu đang BGSAVE thì ngưỡng nâng lên 5 để tránh COW).

Điểm tinh tế: rehash **không làm một lần**. Dict giữ **hai bảng** `ht[0]`, `ht[1]` và một con trỏ `rehashidx`. Mỗi thao tác truy cập dict sẽ di chuyển một bucket; `serverCron` cũng làm 1ms mỗi vòng. Trong lúc rehash: `lookup` phải tìm ở cả hai bảng, `insert` luôn vào `ht[1]`.

Vì sao thiết kế thế: nếu rehash 10 triệu key một lần, event loop treo hàng giây. Đây là ví dụ mẫu mực của việc **amortize latency spike thành cost đều**.

Hệ quả: `SCAN` phải dùng thuật toán **reverse binary iteration** trên cursor để đảm bảo không bỏ sót key tồn tại suốt quá trình duyệt, dù dict có resize giữa chừng. Đổi lại, `SCAN` **có thể trả trùng** → code client phải idempotent với phần tử lặp.

### 2.7 Stream — radix tree + listpack

Stream lưu entry trong các **macro node** listpack, index bởi **rax (radix tree)** theo ID `<ms>-<seq>`. Delta-encoding field name giữa các entry cùng cấu trúc → rất tiết kiệm với dữ liệu dạng bảng. Chi tiết ở file 11.

### 2.8 Các cấu trúc xấp xỉ

| Cấu trúc | Bản chất | Chi phí | Sai số |
|---|---|---|---|
| Bitmap | String thao tác theo bit (`SETBIT/BITCOUNT`) | 1 bit/phần tử, nhưng **sparse rất tốn** | Chính xác |
| HyperLogLog | Xấp xỉ cardinality | 12KB cố định | ~0.81% |
| Bloom (module) | Kiểm tra tồn tại | Tuỳ cấu hình | Chỉ false positive |
| Geo | ZSet + geohash 52-bit làm score | Như ZSet | Chính xác đến ~0.6m |

`SETBIT user:active:20260827 <userId> 1` với userId lên tới 100 triệu → tạo chuỗi 12.5MB **ngay lập tức** dù chỉ có 1000 user active. Bitmap chỉ đúng khi ID dày đặc.

---

## 3. Ví dụ thực tế: chọn cấu trúc trong hệ thống lending

| Nhu cầu | Sai lầm thường gặp | Nên dùng |
|---|---|---|
| Cache thông tin khách hàng (15 field) | 15 key String riêng | 1 Hash → listpack, ~1/8 bộ nhớ, atomic theo entity |
| Hàng đợi phân bổ lead cho telesale | List + polling | Stream + consumer group (ack, replay) hoặc List + `BLMOVE` |
| Xếp hạng ưu tiên lead theo score | ZSet toàn bộ 5 triệu lead | ZSet giới hạn top-N + trim, hoặc để trong DB có index |
| Đánh dấu SĐT đã gọi trong ngày | Set 10 triệu string | Bitmap nếu ID dày, HLL nếu chỉ cần đếm, Set nếu cần liệt kê |
| Idempotency key của giao dịch giải ngân | Set toàn cục không TTL | String `SET key 1 NX EX 86400`, TTL bắt buộc |

**Case bộ nhớ điển hình:** 5 triệu khách hàng, mỗi khách 15 field ngắn.

- 75 triệu key String riêng lẻ: mỗi key ~80–100 byte overhead (robj + dict entry + SDS key + expire dict) → **~7GB**.
- 5 triệu Hash listpack: mỗi hash ~250–400 byte tổng → **~1.5–2GB**.
Chênh lệch này không đến từ dữ liệu mà đến từ **overhead cấu trúc**.

---

## 4. Trade-off cốt lõi: listpack vs hashtable

| | listpack | hashtable/skiplist |
|---|---|---|
| Bộ nhớ | Rất gọn (không con trỏ, không bucket) | Tốn 5–10x |
| Truy cập | O(N) tuyến tính | O(1) / O(log N) |
| Cache locality | Xuất sắc | Kém |
| Cập nhật | Có thể phải realloc + memmove cả block | O(1) |
| Rủi ro | Nếu ngưỡng đặt quá cao → CPU spike ẩn | Nếu ngưỡng quá thấp → phí RAM |

Nâng `hash-max-listpack-entries` lên 1000 để tiết kiệm RAM là chiêu quen thuộc, nhưng nó biến `HSET` thành O(N) với N=1000 kèm memmove. Với QPS cao, đây là cách tự tạo latency spike mà không thấy trong slowlog. **Không nên vượt quá 512, và phải benchmark bằng workload thật.**

---

## 5. Best practices

- Chạy `OBJECT ENCODING` và `MEMORY USAGE key SAMPLES 0` trên dữ liệu **giống production** trước khi chốt design.
- Ưu tiên gom field vào Hash thay vì rải nhiều key — trừ khi cần TTL riêng từng field (hoặc dùng Redis ≥7.4 với `HEXPIRE`).
- Đặt key ngắn nhưng vẫn đọc được: `los:cust:123:prof` thay vì `lending_origination_system:customer:123:profile_data`. Với 50 triệu key, tiết kiệm 30 byte/key = 1.5GB.
- Với ZSet lớn: luôn có chiến lược **trim** (`ZREMRANGEBYRANK`) hoặc phân mảnh theo thời gian (`lead:score:20260827`).
- Không bao giờ để một collection tăng trưởng **không giới hạn**. Mọi Set/List/ZSet/Hash phải có cơ chế bounded.

---

## 6. Bẫy production

1. **Encoding downgrade không tồn tại.** Hash từng có 200 field rồi xoá còn 5 vẫn là `hashtable`. Muốn thu lại RAM phải `DEL` và ghi lại.
2. **Big key trong Cluster.** Một key 500MB không thể chia slot, làm resharding treo và migration timeout.
3. **`DEL` big key chặn event loop.** Xoá một Hash 5 triệu field là O(N) giải phóng bộ nhớ. Dùng `UNLINK` (lazy free) hoặc bật `lazyfree-lazy-user-del yes`.
4. **ZSet với score là timestamp và member là JSON dài** — member dài nhân đôi bộ nhớ vì lưu ở cả dict lẫn skiplist.
5. **Dùng Set để "join"**: `SINTERSTORE` giữa hai set triệu phần tử là O(N*M) trong thực tế và chặn server.

---

## 7. Câu hỏi tự kiểm tra

1. Vì sao `embstr` giới hạn ở 44 byte? (Gợi ý: 64 byte cache line trừ đi header robj và sdshdr8.)
2. Trong lúc dict đang rehash, `SCAN` đảm bảo gì và không đảm bảo gì?
3. Một ZSet 2 triệu member, member dài 40 byte — ước lượng bộ nhớ và giải thích các thành phần.
4. Vì sao Redis chọn skiplist thay vì red-black tree cho ZSet? Nêu ít nhất hai lý do kỹ thuật.
5. `SETBIT k 4000000000 1` gây ra chuyện gì?
