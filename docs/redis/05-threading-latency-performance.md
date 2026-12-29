# 05 — Threading, latency và performance

Mục tiêu: xây dựng được **latency budget** và biết chính xác nguồn gốc mỗi mili-giây.

!!! info "Phiên bản"
    Đối chiếu với Redis 8.10.3. Khác bản cũ: `io-threads` nay lo cả đọc và parse, không cần `io-threads-do-reads`; lệnh `HOTKEYS` (8.6).

## 1. Khái niệm: Redis chậm vì cái gì

Trên một Redis khoẻ mạnh, bản thân lệnh `GET` chỉ mất vài micro giây; đường mạng mới là phần lớn (tài liệu Redis lấy khoảng 200 µs làm mức điển hình cho mạng 1 Gbit/s). Nếu ứng dụng Java của bạn đo được 5 ms, thì gần như toàn bộ 5 ms đó **không nằm trong lúc chạy lệnh**. Phân rã latency đầu-cuối:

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
io-threads 4     # mặc định 1, tức là tắt
```

Chỉ song song hoá **đọc/ghi socket và parse**, không song song hoá thực thi: lệnh vẫn chạy lần lượt trên main thread. Tài liệu cũ nhắc tới `io-threads-do-reads`; ở bản hiện tại, bật `io-threads` là đọc và parse cũng được chia luồng.

Khi nào có ích: payload lớn hoặc rất nhiều client, và bạn đã thấy main thread tốn phần lớn thời gian cho `read()`/`write()` chứ không phải cho lệnh.
Khi nào vô ích: nút thắt là lệnh O(N) hoặc script.

`redis.conf` khuyên chỉ bật khi máy có từ 4 core, luôn chừa ít nhất một core (máy 4 core dùng 3 thread), và chỉ khi Redis thật sự đang ngốn nhiều CPU.

**Không dùng io-threads để "làm Redis nhanh gấp N lần".** Nếu bottleneck là command execution, cách duy nhất là sharding.

### 2.2 Pipelining — đòn bẩy lớn nhất

Không pipeline: mỗi command tốn 1 RTT. 1000 lệnh × 0.3ms = 300ms.
Pipeline: gửi 1000 lệnh trong vài packet, đọc 1000 reply → chỉ còn vài RTT.

Mức lợi phụ thuộc RTT. Ngay cả khi client và Redis nằm cùng một máy (RTT gần bằng 0), lab vẫn đo được `SET` tăng từ khoảng 185 nghìn lên 1,6 triệu lệnh/giây khi pipeline 16 lệnh, vì bớt được số lần gọi `read()`/`write()`. Nhưng:

- Pipeline **không atomic** (khác `MULTI`). Lệnh của client khác có thể xen vào.
- Batch quá lớn (>10k lệnh) làm output buffer phình. Chia thành batch vài trăm lệnh rồi đo.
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

Mặc định là 10.000 µs (10 ms) và giữ 128 dòng.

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

### 2.5 Các nguồn latency spike

| Nguồn | Dấu hiệu | Cách xác nhận |
|---|---|---|
| Big key / lệnh O(N) | Spike ngẫu nhiên, tương quan với một endpoint | `SLOWLOG`, `--bigkeys` |
| Fork (BGSAVE/BGREWRITEAOF) | Spike đều đặn theo chu kỳ | `latest_fork_usec`, `LATENCY HISTORY fork` |
| AOF fsync bị chặn | Spike theo giây, tương quan disk | `aof_delayed_fsync`, iostat await |
| Eviction | Spike khi memory sát ngưỡng | `evicted_keys` tăng |
| Active expire cycle | Spike khi nhiều key hết hạn cùng lúc | `expired_keys` nhảy bậc |
| Rehash keyspace | Spike khi dataset tăng nhanh | `mem_overhead_db_hashtable_rehashing` trong `INFO memory` khác 0 |
| Swap | Latency thảm hoạ, `frag_ratio < 1` | `/proc/<pid>/smaps` xem Swap |
| CPU steal / noisy neighbor | Latency nền cao | `--intrinsic-latency`, `vmstat st` |
| Client output buffer lớn | Một client, nhiều memory | `CLIENT LIST` xem `omem` |
| THP | Spike lúc BGSAVE + RSS tăng | `cat /sys/kernel/mm/transparent_hugepage/enabled` |

---

## 3. Ví dụ thực tế

Hai tình huống dưới đây là **bài tập chẩn đoán tự dựng**, không phải sự cố có thật. Case thật nằm ở mục 7.

**Tình huống 1: p99 của API tra cứu hồ sơ vay nhảy từ 20ms lên 400ms theo chu kỳ đều đặn.**

1. `SLOWLOG GET` → rỗng. Loại trừ lệnh chậm.
2. Chu kỳ đều → nghi thứ chạy tự động. `INFO persistence` cho thấy mỗi nhịp trùng một lần BGSAVE.
3. `latest_fork_usec` khoảng 300.000 trên dataset 28GB. Khớp với mức 9–13 ms/GB của tài liệu ([bài 04](04-persistence-durability.md)).
4. Kiểm tra THP → **đang bật `always`**.

Đây là **hai nguyên nhân khác nhau**, cần hai cách chữa:

- 300 ms đứng hình là do fork. Tắt THP **không** làm fork nhanh hơn. Muốn hết thì chuyển BGSAVE sang replica, hoặc chia nhỏ instance.
- Phần latency kéo dài *sau* fork là do mỗi lần ghi phải copy trang 2MB. Tắt THP để chữa phần này.

**Tình huống 2: throughput chạm trần dù CPU host chỉ 25%.**
Host 8 core, nhưng Redis chỉ dùng được 1 core cho execution. Nhìn CPU theo **từng thread** (`top -H`), không nhìn trung bình cả máy. **Đây là trần kiến trúc, không phải trần tài nguyên.** Lựa chọn: (a) giảm số lệnh bằng pipeline/MGET, (b) bật `io-threads` nếu thời gian nằm ở mạng, (c) đọc từ replica, (d) shard bằng Cluster, (e) chạy nhiều instance trên cùng host.

---

## 4. Trade-off

| Kỹ thuật | Được | Mất |
|---|---|---|
| Pipelining | Tăng throughput nhiều nhất với ít công nhất | Mất tính "mỗi lệnh một quyết định"; xử lý lỗi phức tạp hơn |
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
- Đưa slowlog vào monitoring từ ngày đầu. Ngưỡng mặc định 10 ms là khá rộng: một lệnh 10 ms đã làm mọi client khác chờ 10 ms.
- Không đặt Redis cross-AZ với app nếu latency quan trọng: RTT giữa các AZ sẽ nhân với số lần gọi. Tự đo bằng `redis-cli --latency` từ máy của app.
- Chạy `redis-benchmark` với **payload và command giống production**, không dùng số liệu mặc định để capacity planning.

---

## 6. Bẫy production

1. **Đo latency phía client rồi đổ lỗi cho Redis.** Phải tách bạch: connection pool wait, GC pause của JVM, network, queueing, execution.
2. **JVM GC pause bị nhầm là Redis chậm.** Một Full GC 2s làm mọi lệnh Redis "trông như" timeout.
3. **`io-threads` bật bừa** rồi thấy chậm hơn.
4. **Dùng `KEYS` trong health check hoặc job dọn dẹp.** [Lab 4](18-lab.md): trên 2 triệu key, `KEYS` là một lần chặn 317 ms; `SCAN` là 2.000 lần, mỗi lần khoảng 0,24 ms. Tổng thời gian của `SCAN` còn lâu hơn, nhưng client khác chen vào được.
5. **Retry không backoff khi Redis chậm** → tự DDoS chính mình, biến degradation thành outage.
6. **Lua script chạy 200ms** trong giờ cao điểm — Lua block toàn bộ server, không có preemption (chỉ có `busy-reply-threshold` để trả BUSY, và lúc đó bạn chỉ còn `SCRIPT KILL`).

---

## 7. Case production

Hai case thật về latency của Redis nằm ở bài khác, đọc theo thứ tự này:

- [GitLab, 2022](03-memory-eviction-expiration.md#7-case-production): slowlog không chỉ ra được gì, vì thời gian mất vào eviction chứ không phải vào lệnh.
- [Grab, 2019](07-ha-sentinel-va-cluster.md#f-case-production): Redis khoẻ, lỗi nằm ở cách client dùng pipeline.

**Kiểm tra ngay trên hệ thống của bạn:** bật `CONFIG SET latency-monitor-threshold 100` (mặc định là 0, tức là tắt), để chạy một ngày rồi xem `LATENCY LATEST` và `LATENCY DOCTOR`. Khác với slowlog, nó ghi cả fork, fsync, eviction và chu trình expire.

---

## 8. Câu hỏi tự kiểm tra

1. `SLOWLOG` rỗng nhưng p99 client là 300ms. Liệt kê 5 giả thuyết và cách xác minh từng cái.
2. Vì sao pipelining nhanh hơn nhiều so với việc tăng số connection?
3. `io-threads 8` trên máy 8 core — vấn đề gì?
4. Giải thích vì sao timeout client cao lại **làm sự cố tệ hơn**.
5. Bạn cần 500k ops/s. Trình bày ít nhất 3 topology và trade-off của từng cái.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Redis, [Diagnosing latency issues](https://redis.io/docs/latest/operate/oss_and_stack/management/optimization/latency/)
- Redis 8.10, [redis.conf](https://raw.githubusercontent.com/redis/redis/8.10/redis.conf): `io-threads`, `slowlog-*`, `latency-monitor-threshold`
