# 05 — Threading, latency và performance

Mục tiêu: xây dựng được **latency budget** và biết chính xác nguồn gốc mỗi mili-giây.

## 1. Khái niệm: Redis chậm vì cái gì

Trên một Redis khoẻ mạnh, `GET` mất ~50–100µs xử lý nội bộ. Nếu ứng dụng Java của bạn đo được 5ms, thì 4.9ms đó **không nằm trong Redis**. Phân rã latency đầu-cuối:

```
App latency = thời gian chờ connection pool
            + serialize payload
            + network RTT (thường 0.2–0.5ms trong DC, 1–2ms cross-AZ)
            + thời gian xếp hàng trong Redis (queueing delay)
            + thời gian thực thi command
            + deserialize
```

**Queueing delay** là phần bị bỏ qua nhiều nhất. Vì Redis xử lý tuần tự, nếu có một lệnh 50ms đứng trước bạn, bạn chờ 50ms — dù lệnh của bạn là `GET`. Đây là lý do một `HGETALL` big key duy nhất làm p99 của **toàn bộ** hệ thống nổ tung.

Mô hình đúng để suy nghĩ: **Redis là hàng đợi M/M/1 với một server.** Khi utilization tiến gần 1, latency tăng theo hàm phi tuyến. Utilization ở đây = (tổng thời gian CPU cho command) / (thời gian thực). Nếu bạn đang ở 70%, một biến động nhỏ đủ gây spike.

---

## 2. Cơ chế

### 2.1 io-threads (Redis 6+)

```
io-threads 4
io-threads-do-reads no    # mặc định; yes để cả đọc cũng đa luồng
```

Chỉ song song hoá **đọc/ghi socket và parse**, không song song hoá thực thi. Cách hoạt động: main thread gom danh sách client cần I/O, chia đều cho các io-thread, **chờ tất cả xong** (spin barrier), rồi thực thi tuần tự.

Khi nào có ích: payload lớn (value hàng chục KB), nhiều client, và bạn đã thấy CPU của main thread bị chiếm bởi `write()`/`read()` chứ không phải command logic.
Khi nào vô ích hoặc có hại: workload payload nhỏ QPS cao — barrier synchronization thêm overhead. Thực nghiệm cho thấy `io-threads` chỉ nên bằng số core – 1, và tối đa hữu ích khoảng 4–6.

**Không dùng io-threads để "làm Redis nhanh gấp N lần".** Nếu bottleneck là command execution, cách duy nhất là sharding.

### 2.2 Pipelining — đòn bẩy lớn nhất

Không pipeline: mỗi command tốn 1 RTT. 1000 lệnh × 0.3ms = 300ms.
Pipeline: gửi 1000 lệnh trong vài packet, đọc 1000 reply → ~2–5ms.

Cải thiện 50–100x, lớn hơn mọi tối ưu cấu hình. Nhưng:

- Pipeline **không atomic** (khác `MULTI`). Lệnh của client khác có thể xen vào.
- Batch quá lớn (>10k lệnh) làm output buffer phình và giữ event loop lâu. Chia batch 100–1000.
- Trong Cluster, pipeline chỉ hiệu quả khi các key cùng node → client phải gom theo slot.

`MGET`/`MSET`/`HMGET` là dạng pipelining ở cấp protocol, thậm chí tốt hơn vì một lệnh duy nhất.

### 2.3 Blocking commands

`BLPOP`, `BRPOPLPUSH`, `BLMOVE`, `XREAD BLOCK`, `WAIT` **không chặn server**. Client bị đưa vào danh sách blocked, event loop tiếp tục chạy. Khi có dữ liệu, client được đánh thức trong `beforeSleep`.

Nhưng chúng **chiếm giữ một connection** phía client. Với connection pool Java, 50 consumer dùng `BLPOP` = 50 connection bị giữ vĩnh viễn. Phải dùng pool riêng hoặc dedicated connection (Lettuce cho phép vì nó multiplexing — nhưng blocking command thì **không** multiplex được, xem file 13).

### 2.4 Slowlog và latency monitor

```
CONFIG SET slowlog-log-slower-than 5000   # microseconds → 5ms
CONFIG SET slowlog-max-len 512
SLOWLOG GET 10
```

Slowlog chỉ đo **thời gian thực thi command**, không tính thời gian chờ trong queue, không tính I/O mạng. Nghĩa là: **slowlog rỗng không có nghĩa Redis không chậm.**

Công cụ bổ sung:
```
CONFIG SET latency-monitor-threshold 100   # ms
LATENCY LATEST      # sự kiện gần nhất theo loại: fork, expire-cycle, aof-fsync-always, command...
LATENCY HISTORY fork
LATENCY DOCTOR      # phân tích tự động, đáng đọc
redis-cli --latency / --latency-history / --intrinsic-latency 100
```

`--intrinsic-latency` đo độ trễ nội tại của **máy** (scheduler, hypervisor steal time), chạy trên chính host Redis. Nếu con số này đã là 5ms thì vấn đề nằm ở hạ tầng, không phải Redis.

### 2.5 Nguồn latency spike theo thứ tự phổ biến

| Nguồn | Dấu hiệu | Cách xác nhận |
|---|---|---|
| Big key / lệnh O(N) | Spike ngẫu nhiên, tương quan với một endpoint | `SLOWLOG`, `--bigkeys` |
| Fork (BGSAVE/BGREWRITEAOF) | Spike đều đặn theo chu kỳ | `latest_fork_usec`, `LATENCY HISTORY fork` |
| AOF fsync bị chặn | Spike theo giây, tương quan disk | `aof_delayed_fsync`, iostat await |
| Eviction | Spike khi memory sát ngưỡng | `evicted_keys` tăng |
| Active expire cycle | Spike khi nhiều key hết hạn cùng lúc | `expired_keys` nhảy bậc |
| Rehash keyspace | Spike khi dataset tăng nhanh | `rdb_changes_since_last_save`, `INFO keyspace` |
| Swap | Latency thảm hoạ, `frag_ratio < 1` | `/proc/<pid>/smaps` xem Swap |
| CPU steal / noisy neighbor | Latency nền cao | `--intrinsic-latency`, `vmstat st` |
| Client output buffer lớn | Một client, nhiều memory | `CLIENT LIST` xem `omem` |
| THP | Spike lúc BGSAVE + RSS tăng | `cat /sys/kernel/mm/transparent_hugepage/enabled` |

---

## 3. Ví dụ thực tế

**Case: p99 của API tra cứu hồ sơ vay nhảy từ 20ms lên 400ms mỗi 15 phút.**

Chẩn đoán từng bước:

1. `SLOWLOG GET` → rỗng. Loại trừ lệnh chậm.
2. Chu kỳ 15 phút → nghi ngờ trigger tự động. `INFO persistence` → `rdb_last_bgsave_time_sec` và `save 900 1` khớp.
3. `latest_fork_usec = 420000` (420ms) trên dataset 28GB.
4. Kiểm tra THP → **đang bật `always`**.

Xử lý: tắt THP → fork xuống ~120ms. Chuyển RDB sang chạy trên replica → master hết spike hoàn toàn.

**Case: throughput trần ở 80k ops/s dù CPU host chỉ 25%.**
Host 8 core nhưng Redis chỉ dùng được 1 core cho execution. 25% ≈ 2 core (main + io/bio). **Đây là trần kiến trúc, không phải trần tài nguyên.** Lựa chọn: (a) giảm số lệnh bằng pipeline/MGET/Lua, (b) đọc từ replica, (c) shard bằng Cluster, (d) chạy nhiều instance trên cùng host với các port khác nhau (cách nghèo nhưng hiệu quả nếu client tự shard).

---

## 4. Trade-off

| Kỹ thuật | Được | Mất |
|---|---|---|
| Pipelining | Throughput 10–100x | Mất tính "mỗi lệnh một quyết định"; xử lý lỗi phức tạp hơn |
| Lua script | Giảm RTT, atomic | Chặn server suốt thời gian chạy; khó debug; phải quản lý script |
| Đọc từ replica | Scale read | Stale read (async replication) |
| Cluster | Scale write + memory | Mất multi-key, client phức tạp, resharding rủi ro |
| Nhiều instance/host | Đơn giản, dùng hết core | Phải tự shard, ops nặng hơn |
| Nén value | Ít RAM, ít băng thông | CPU app, không tìm kiếm được nội dung |

---

## 5. Best practices

- **Latency budget rõ ràng.** Ví dụ: API 200ms → Redis được 5ms tổng cho tối đa 3 round trip. Nếu design cần 20 lần gọi Redis, đó là lỗi thiết kế, không phải lỗi Redis.
- Gom N lần `GET` thành `MGET`. Gom N lệnh phụ thuộc nhau thành Lua.
- Đặt `timeout` client **thấp** (200–500ms) và có fallback. Timeout cao khiến sự cố Redis lan thành sự cố toàn hệ thống (cascading failure) vì thread pool app bị cạn.
- Bật `slowlog-log-slower-than 10000` (10ms) từ ngày đầu và scrape vào monitoring.
- Không đặt Redis cross-AZ với app nếu latency quan trọng: RTT cross-AZ ~0.5–2ms sẽ nhân với số lần gọi.
- Chạy `redis-benchmark` với **payload và command giống production**, không dùng số liệu mặc định để capacity planning.

---

## 6. Bẫy production

1. **Đo latency phía client rồi đổ lỗi cho Redis.** Phải tách bạch: connection pool wait, GC pause của JVM, network, queueing, execution.
2. **JVM GC pause bị nhầm là Redis chậm.** Một Full GC 2s làm mọi lệnh Redis "trông như" timeout.
3. **`io-threads` bật bừa** rồi thấy chậm hơn.
4. **Dùng `KEYS` trong health check.** Đã gặp thật.
5. **Retry không backoff khi Redis chậm** → tự DDoS chính mình, biến degradation thành outage.
6. **Lua script chạy 200ms** trong giờ cao điểm — Lua block toàn bộ server, không có preemption (chỉ có `busy-reply-threshold` để trả BUSY, và lúc đó bạn chỉ còn `SCRIPT KILL`).

---

## 7. Câu hỏi tự kiểm tra

1. `SLOWLOG` rỗng nhưng p99 client là 300ms. Liệt kê 5 giả thuyết và cách xác minh từng cái.
2. Vì sao pipelining nhanh hơn nhiều so với việc tăng số connection?
3. `io-threads 8` trên máy 8 core — vấn đề gì?
4. Giải thích vì sao timeout client cao lại **làm sự cố tệ hơn**.
5. Bạn cần 500k ops/s. Trình bày ít nhất 3 topology và trade-off của từng cái.
