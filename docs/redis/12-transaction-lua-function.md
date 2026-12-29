# 12 — Transaction, Lua và Function: ranh giới của atomicity

!!! info "Phiên bản"
    Đối chiếu với Redis 8.10.3. Khác bản cũ: nhiều việc trước đây phải viết Lua nay có lệnh sẵn: `DELEX ... IFEQ` và `SET ... IFEQ` (8.4), `INCREX` (8.8).

## 1. Khái niệm: "transaction" của Redis không phải transaction của DB

`MULTI/EXEC` cho bạn:

- **Atomicity theo nghĩa "không xen kẽ"**: các lệnh giữa `MULTI` và `EXEC` được thực thi liên tục, không lệnh nào của client khác chen vào.
- **Isolation**: hệ quả của việc trên.

Nó **không** cho bạn:

- **Rollback.** Nếu lệnh thứ 3 lỗi runtime (ví dụ `INCR` trên một string), các lệnh 1, 2 **đã có hiệu lực** và 4, 5 vẫn tiếp tục chạy. Không có undo.
- **Durability** (phụ thuộc cấu hình persistence).
- Khả năng **đọc giá trị và quyết định** bên trong transaction.

Lý do triết học của antirez: lỗi runtime trong Redis hầu hết là **lỗi lập trình** (sai kiểu, sai tham số), phát hiện được lúc dev; thêm rollback làm Redis phức tạp và chậm mà không giải quyết được lỗi logic. Đây là lựa chọn thiết kế có chủ ý, không phải thiếu sót.

Hai loại lỗi khác nhau:

- **Lỗi cú pháp/lệnh không tồn tại**: phát hiện lúc queue → `EXEC` bị **huỷ toàn bộ** (từ Redis 2.6.5).
- **Lỗi runtime (sai kiểu)**: chỉ phát hiện khi thực thi → **các lệnh khác vẫn chạy**.

---

## 2. Cơ chế

### 2.1 MULTI/EXEC/DISCARD/WATCH

`MULTI` bật cờ trên client; các lệnh sau đó được **queue vào một mảng** (server trả `QUEUED`, không thực thi). `EXEC` thực thi toàn bộ mảng trong một lần lặp event loop.

**`WATCH` = optimistic locking (CAS).**
```
WATCH balance:123
val = GET balance:123          # đọc và tính toán ở client
MULTI
SET balance:123 <val - 100>
EXEC                           # trả nil nếu balance:123 đã bị sửa từ sau WATCH
```
Nếu bất kỳ key được WATCH bị **sửa bởi client khác** (kể cả sửa thành cùng giá trị) trước `EXEC`, thì `EXEC` trả `nil` và **không** thực thi gì → client phải retry.

Cơ chế nội bộ: mỗi key có danh sách client đang watch; bất kỳ lệnh nào chạm key sẽ đánh dấu `CLIENT_DIRTY_CAS` cho các client đó.

Nếu chỉ cần "ghi khi giá trị chưa đổi" trên một key, từ 8.4 có `SET key <mới> IFEQ <cũ>`: một lệnh, không cần `WATCH`.

Nhược điểm: dưới contention cao, retry loop bão hoà (livelock) và tốn 2+ RTT mỗi lần. Với hot key, Lua tốt hơn nhiều.

### 2.2 Lua script

`EVAL script numkeys key... arg...` — script chạy **atomic tuyệt đối**: từ lúc bắt đầu đến lúc kết thúc, không lệnh nào khác được thực thi. Redis nhúng Lua 5.1 với sandbox (không có `os`, `io`, không load module ngoài).

Ưu điểm quyết định: **read-compute-write trong một round trip, atomic**. Đây là thứ `MULTI` không làm được.

```lua
-- Ví dụ: trừ hạn mức nếu đủ
local avail = tonumber(redis.call('HGET', KEYS[1], 'available'))
local amt = tonumber(ARGV[1])
if avail == nil or avail < amt then return -1 end
redis.call('HINCRBY', KEYS[1], 'available', -amt)   -- số nguyên, đơn vị đồng
redis.call('HINCRBY', KEYS[1], 'version', 1)
return 1
```

**`EVALSHA` và script cache**: `SCRIPT LOAD` trả SHA1; sau đó gửi `EVALSHA <sha>` tiết kiệm băng thông. Script cache **mất khi Redis restart** hoặc `SCRIPT FLUSH` → client phải bắt lỗi `NOSCRIPT` và fallback `EVAL`. Spring Data Redis `DefaultRedisScript` và Lettuce đều xử lý sẵn, nhưng hãy xác nhận thay vì giả định.

**Replication của script**: từ Redis 5, mặc định là **effect replication** — Redis replicate **các lệnh mà script đã thực hiện**, không replicate script. Điều này cho phép script dùng `TIME`, `RANDOMKEY`, `SPOP` mà vẫn an toàn (trước đó script phải deterministic).

**Blocking**: script chạy trên main thread. Script 500ms = cả server treo 500ms. `busy-reply-threshold` (cũ: `lua-time-limit`, mặc định 5s) chỉ khiến Redis bắt đầu trả `BUSY` cho client khác — **nó không dừng script**. Lúc đó chỉ còn `SCRIPT KILL` (nếu script chưa ghi gì) hoặc `SHUTDOWN NOSAVE` (nếu đã ghi — nghĩa là mất dữ liệu). Đây là tình huống tệ nhất bạn có thể tự tạo ra.

**Trong Cluster**: mọi key script chạm phải cùng slot, và **phải khai báo qua `KEYS`**. Truy cập key không khai báo bằng cách nối chuỗi trong `ARGV` sẽ chạy được trên single node nhưng **vỡ trong Cluster** — một lỗi rất hay gặp khi migrate.

### 2.3 Redis Functions (7.0+)

Khắc phục nhược điểm của `EVAL`:

```lua
#!lua name=lending
redis.register_function('deduct_limit', function(keys, args)
  local avail = tonumber(redis.call('HGET', keys[1], 'available'))
  if avail == nil or avail < tonumber(args[1]) then return -1 end
  redis.call('HINCRBY', keys[1], 'available', -tonumber(args[1]))
  return 1
end)
```
`FUNCTION LOAD` → gọi bằng `FCALL deduct_limit 1 key arg`.

Khác biệt với EVAL:

| | Lua script (EVAL) | Function (FCALL) |
|---|---|---|
| Lưu trữ | Cache tạm, mất khi restart | **Persist trong RDB/AOF**, replicate sang replica |
| Định danh | SHA1 (khó hiểu) | Tên có nghĩa |
| Tổ chức | Từng script rời | Library, nhiều function |
| Vận hành | App phải load lại | Deploy một lần như stored procedure |

Function là cách đúng cho logic dùng lâu dài. Nhưng cẩn thận với anti-pattern quen thuộc của stored procedure: **logic nghiệp vụ trôi dạt vào Redis**, không có version control, không test được, deploy tách rời khỏi app.

### 2.4 So sánh atomicity

| Cơ chế | Atomic | Đọc-rồi-quyết định | RTT | Blocking risk |
|---|---|---|---|---|
| Lệnh đơn (`INCR`, `SET NX`) | Có | Không | 1 | Không |
| Pipeline | **Không** | Không | 1 | Không |
| `MULTI/EXEC` | Có | Không | 1 (+1 nếu WATCH) | Thấp |
| `WATCH` + CAS | Có (optimistic) | Có | 2+ và retry | Thấp, nhưng livelock |
| Lua / Function | Có | **Có** | 1 | **Cao nếu script chậm** |

---

## 3. Ví dụ thực tế

**Trừ hạn mức tín dụng khả dụng.** Cần: đọc hạn mức, kiểm tra đủ, trừ — atomic.

- `MULTI` không dùng được (không đọc được giữa chừng).
- `WATCH` dùng được nhưng với 500 req/s trên cùng một hạn mức thì retry storm.
- **Lua** là lựa chọn đúng về mặt kỹ thuật.

**Nhưng câu hỏi kiến trúc quan trọng hơn:** hạn mức tín dụng có nên nằm trong Redis không? Nếu Redis mất giá trị này khi failover, khách hàng có thể vay vượt hạn mức. Thiết kế đúng:

- **PostgreSQL là nguồn chân lý**, dùng `UPDATE ... WHERE available >= :amt` (conditional update atomic, trả về số row affected).
- Redis chỉ để **kiểm tra sơ bộ nhanh** (từ chối sớm những trường hợp rõ ràng không đủ), giảm tải DB.
- Reconcile định kỳ.

Đây lại là nguyên tắc từ file 04: **Redis để tối ưu, DB để đảm bảo.**

**Ngược lại**, Lua hoàn toàn phù hợp cho: rate limiter, distributed lock release, dedup + enqueue atomic, sliding window — những thứ mà mất dữ liệu chỉ gây bất tiện.

---

## 4. Best practices

- Trước khi viết script, xem đã có lệnh sẵn chưa: nhả lock (`DELEX ... IFEQ`), đếm có trần (`INCREX`), đặt nhiều key kèm TTL (`MSETEX`).
- Script phải **ngắn và O(1) hoặc O(log N)**. Không loop trên tập dữ liệu lớn trong Lua.
- Không bao giờ gọi lệnh chặn (`BLPOP`) hay ngủ trong script.
- Khai báo **mọi** key qua `KEYS[]`, kể cả khi chạy single node — để sẵn sàng cho Cluster.
- Version hoá script trong repo, có unit test (dùng Testcontainers với đúng phiên bản production).
- Trả về giá trị có ngữ nghĩa rõ (`1/0/-1`) thay vì ném lỗi; xử lý lỗi ở Java dễ hơn.
- Chú ý kiểu số: Lua dùng double; số nguyên lớn (>2^53) sẽ mất chính xác. Với tiền, dùng **integer đơn vị nhỏ nhất (đồng)** hoặc xử lý dưới dạng string.
- `redis.call` ném lỗi và abort script; `redis.pcall` trả về lỗi để bạn tự xử lý. Chọn có ý thức.
- **Vá Redis đều đặn, và chỉ cho quyền `EVAL` với user thật sự cần.** Bộ máy Lua từng có nhiều lỗ hổng nghiêm trọng, ví dụ CVE-2025-49844: một script Lua có thể dẫn tới chạy mã từ xa.

## 5. Bẫy production

1. **Nghĩ `MULTI` có rollback** → thiết kế dựa trên giả định sai.
2. **Script chạy lâu** → toàn bộ Redis treo, và `SCRIPT KILL` không dùng được nếu script đã ghi.
3. **`WATCH` retry loop không giới hạn** → CPU app cháy khi contention cao.
4. **`EVAL` mỗi lần thay vì `EVALSHA`** → tốn băng thông và parse lặp lại.
5. **Không xử lý `NOSCRIPT`** → sau khi Redis restart, toàn bộ tính năng lỗi.
6. **Key nối chuỗi trong Lua** thay vì qua `KEYS[]` → vỡ khi lên Cluster.
7. **Dùng `redis.call('TIME')` rồi giả định script deterministic** trên Redis cũ (<5) với replication kiểu script → dữ liệu phân kỳ giữa master và replica.
8. **Logic nghiệp vụ phức tạp trong Function** → không ai dám sửa, không test được.

## 6. Case production

Chúng tôi không tìm được case công khai nào về script Lua làm treo Redis mà đủ chi tiết và có tên tổ chức, nên bài này không có case. Hai thứ thay thế:

- [Figma, 2017](10-rate-limiting-va-counter.md#7-case-production) loại token bucket vì đọc và ghi là hai bước rời nhau. Đó chính là bài toán "đọc rồi quyết định" ở mục 2.4.
- Tự làm Redis treo trong một container bỏ đi, để biết nó trông thế nào trước khi gặp thật:

```bash
docker run -d --rm --name redis-thu redis:8.10.3
docker exec redis-thu redis-cli EVAL "while true do end" 0 &
sleep 6
docker exec redis-thu redis-cli PING          # BUSY ...
docker exec redis-thu redis-cli SCRIPT KILL   # được, vì script chưa ghi gì
docker stop redis-thu
```

Chờ 6 giây vì `busy-reply-threshold` mặc định là 5.000 ms. Trong 5 giây đầu, `PING` không báo lỗi mà chỉ **đứng im**.

**Kiểm tra ngay trên hệ thống của bạn:** `INFO commandstats` rồi xem dòng `cmdstat_eval`, `cmdstat_evalsha`, `cmdstat_fcall`: `usec_per_call` cao bất thường là script cần xem lại.

---

## 7. Câu hỏi tự kiểm tra

1. `MULTI` gồm 5 lệnh, lệnh thứ 3 lỗi runtime. Điều gì xảy ra với lệnh 1,2 và 4,5? Vì sao Redis chọn thiết kế này?
2. Vì sao `WATCH` không phù hợp cho hot key mà Lua thì phù hợp?
3. Effect replication là gì và nó cho phép điều gì mà script replication không cho?
4. Script của bạn chạy 10 giây và đã ghi dữ liệu. Bạn còn lựa chọn nào?
5. So sánh Function với stored procedure của RDBMS — ưu điểm và rủi ro tổ chức.
6. Viết Lua an toàn cho "trừ hạn mức" và giải thích vì sao bạn vẫn không nên đặt hạn mức trong Redis.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Redis, lệnh [DELEX](https://redis.io/docs/latest/commands/delex/), [SET](https://redis.io/docs/latest/commands/set/), [INCREX](https://redis.io/docs/latest/commands/increx/)
- Redis, [8.0 release notes](https://redis.io/docs/latest/operate/oss_and_stack/stack-with-enterprise/release-notes/redisce/redisos-8.0-release-notes/): các bản vá CVE về Lua
- Redis 8.10, [redis.conf](https://raw.githubusercontent.com/redis/redis/8.10/redis.conf): `busy-reply-threshold`
