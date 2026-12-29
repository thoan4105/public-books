# 01 — Mental model: Redis thực sự là cái gì

!!! info "Phiên bản"
    Đối chiếu với Redis 8.10.3 (tháng 12/2026). Các số đo ghi "lab" là chạy trên máy cá nhân, xem [bài 18](18-lab.md).

## 1. Khái niệm

Định nghĩa chính xác nhất về mặt kỹ thuật:

> Redis là một **single-threaded, in-memory, event-driven state machine**, nhận lệnh qua TCP theo giao thức text (RESP), thực thi tuần tự từng lệnh đến hoàn tất, và tuỳ chọn ghi nhật ký/snapshot ra đĩa để phục hồi.

Bốn từ khoá này quyết định mọi thứ:

| Đặc tính | Hệ quả trực tiếp |
|---|---|
| In-memory | Phần lớn latency là mạng, không phải Redis; dung lượng bị giới hạn bởi RAM; mất điện = mất dữ liệu nếu không persist |
| Single-threaded (phần thực thi) | Mọi lệnh **atomic** miễn phí, không cần lock; nhưng **một lệnh chậm chặn toàn bộ server** |
| Event-driven | Giữ được rất nhiều connection vì không cần một thread cho mỗi connection |
| State machine tuần tự | Replication chỉ cần stream lại **cùng chuỗi lệnh** là replica hội tụ cùng trạng thái |

**Điểm quan trọng nhất mà nhiều người hiểu sai:** Redis nhanh **không phải chủ yếu** vì nó ở trong RAM. Một DB có buffer pool hit 100% cũng đọc từ RAM. Redis nhanh vì nó **không làm những việc mà DB phải làm**: không có query planner, không MVCC, không transaction log bắt buộc, không index secondary, không kiểm tra constraint, không phân tích SQL, không lock manager. Đường đi từ socket đến kết quả cực ngắn.

---

## 2. Cơ chế hoạt động

### 2.1 Vòng đời một command

```
Client TCP
  → epoll báo socket readable
  → readQueryFromClient(): read() vào querybuf
  → processInputBuffer(): parse RESP thành argv[]
  → lookupCommand(): tra bảng lệnh (dict tên → commandProc)
  → kiểm tra ACL / arity / maxmemory / cluster slot
  → call(): thực thi commandProc trên keyspace (dict chính)
       ├─ ghi vào AOF buffer (nếu bật)
       ├─ propagate lệnh sang replication buffer của từng replica
       └─ bắn keyspace notification (nếu bật)
  → addReply(): ghi kết quả vào output buffer của client
  → beforeSleep(): flush AOF buffer (fsync theo policy), flush reply ra socket
  → quay lại epoll_wait
```

Toàn bộ phần `call()` chạy trên **một thread duy nhất**. Đây là lý do:

- `INCR` an toàn tuyệt đối giữa 1000 client mà không cần lock.
- `KEYS *` chặn cả node cho tới khi duyệt xong. Lab: 2 triệu key ngắn mất 317 ms, và trong 317 ms đó không client nào được phục vụ.

### 2.2 Event loop (ae)

Redis dùng abstraction `ae` bọc `epoll` (Linux), `kqueue` (BSD). Vòng lặp:

```
while (!stop) {
    beforeSleep();           // flush AOF, xử lý client unblocked, fast expire cycle
    numevents = epoll_wait(timeout = thời điểm timer gần nhất);
    xử lý file events (đọc/ghi socket);
    xử lý time events (serverCron);
}
```

`serverCron` chạy mặc định 10 lần/giây (`hz 10`), làm: active expire, incremental rehash, kiểm tra replica timeout, thống kê, trigger BGSAVE theo `save` rule, resize dict.

Tăng `hz` → phản hồi timer mịn hơn nhưng tốn CPU. `dynamic-hz yes` (mặc định) tự scale theo số client.

### 2.3 Redis không hoàn toàn single-threaded

Điều này cần nói rõ vì hay bị hiểu sai:

| Thành phần | Thread |
|---|---|
| Thực thi command | **Main thread** (duy nhất) |
| Đọc/ghi socket và parse lệnh, khi bật `io-threads` | Thread phụ. Mặc định `io-threads 1`, tức là tắt |
| `BGSAVE`, `BGREWRITEAOF` | **Process con** (fork) |
| `UNLINK`, `FLUSHALL ASYNC`, lazy expire | Bio thread (background I/O) |
| `fsync` AOF ở chế độ everysec | Bio thread |
| Đóng file descriptor lớn | Bio thread |

Nghĩa là: **command execution** tuần tự, nhưng I/O phụ trợ thì không. Đây là điểm quan trọng khi debug latency spike — spike có thể đến từ fork, từ fsync bị block bởi disk, chứ không phải từ command.

### 2.4 RESP protocol

RESP2 là text-based (mọi connection vẫn bắt đầu ở RESP2 cho tới khi client gửi `HELLO 3`), dễ debug bằng `telnet`. Ví dụ `SET k v`:

```
*3\r\n$3\r\nSET\r\n$1\r\nk\r\n$1\r\nv\r\n
```

Chi phí parse gần như bằng 0 (chỉ đếm byte, không có state machine phức tạp như HTTP header hay JSON). Đây là một phần lý do Redis đạt throughput cao với payload nhỏ.

**RESP3** (Redis 6+) thêm: kiểu dữ liệu có ngữ nghĩa (map, set, double, big number), **push message** cho phép server chủ động đẩy dữ liệu trên cùng connection — nền tảng cho **client-side caching (tracking)**. Nếu bạn dùng Lettuce/Redisson bản mới, RESP3 có thể đã bật; kiểm tra vì nó thay đổi kiểu trả về của một số lệnh (`HGETALL`, `CONFIG GET` trả map thay vì flat array).

---

## 3. Ví dụ thực tế (lending)

Bài toán: mỗi lần chấm điểm tín dụng, LOS gọi 4 bureau (PCB, CIC, S37, R11). Kết quả bureau có hiệu lực 30 ngày và tốn tiền mỗi lần gọi.

```
KEY: bureau:pcb:{nationalId}   TTL 30d   VALUE: JSON response nén
```

Vì sao Redis là lựa chọn đúng ở đây:

- Access pattern là **point lookup theo key** — đúng thứ Redis làm tốt nhất.
- Dữ liệu **có thể tái tạo** (gọi lại bureau) → mất cache không mất tính đúng đắn, chỉ mất tiền.
- TTL là first-class citizen, không cần job dọn dẹp.
- Latency budget của luồng chấm điểm là ~2s; Redis chỉ chiếm một phần rất nhỏ.

Vì sao **không** lưu kết quả phê duyệt khoản vay trong Redis: đó là dữ liệu **system of record**, không tái tạo được, cần audit trail và durability tuyệt đối → PostgreSQL.

Đây là bài kiểm tra đầu tiên cho mọi quyết định "có nên bỏ vào Redis không":
**Nếu toàn bộ Redis biến mất ngay bây giờ, hệ thống có mất đi sự thật nào không?** Nếu có → bạn đang dùng Redis như database, và bạn phải chấp nhận mô hình durability của nó (file 04).

---

## 4. Trade-off

| Thuộc tính | Redis | Ghi chú |
|---|---|---|
| Latency | Rất tốt (lab, cùng máy: p50 khoảng 0,15 ms với 50 connection) | Nhưng p99.9 phụ thuộc fork/eviction/big key |
| Throughput/node | Lab: khoảng 185 nghìn `SET`/s không pipeline, 1,6 triệu/s khi pipeline 16 lệnh | Bị chặn bởi **1 core** cho execution. Số của bạn sẽ khác: phải tự đo |
| Scale vertical | Kém sau một ngưỡng | Thêm core không giúp gì cho execution |
| Scale horizontal | Cluster, nhưng đánh mất multi-key atomic | Xem file 07 |
| Durability | Yếu đến trung bình | `appendfsync always` mới gần bằng DB, và rất chậm |
| Consistency | Async replication → mất write khi failover | Xem file 06 |
| Query flexibility | Không có | Bạn phải thiết kế key trước, không "ad-hoc query" được |

---

## 5. Best practices ở tầng mental model

- Thiết kế **access pattern trước, key schema sau**. Redis không cho phép bạn đổi ý bằng cách thêm index.
- Luôn hỏi: "lệnh này là O(gì) trên dữ liệu production của tôi?" — không phải trên dữ liệu dev.
- Coi mỗi Redis instance như một **hàng đợi tuần tự**: tổng thời gian thực thi của tất cả lệnh phải nhỏ hơn nhiều so với 1 giây, nếu không bạn đã hết công suất bất kể CPU còn rảnh.
- Đặt namespace rõ ràng cho key: `{service}:{entity}:{id}:{aspect}`, ví dụ `los:offer:1234:score`. Không có schema thì convention chính là schema.

---

## 6. Bẫy production

1. **`KEYS`, `SMEMBERS` trên set lớn, `HGETALL` trên hash 100k field, `LRANGE 0 -1`** — mọi lệnh O(N) đều là bom hẹn giờ. Dùng `SCAN`/`HSCAN`/`SSCAN` có `COUNT`.
2. **Coi Redis như "cache nên hỏng cũng không sao"** rồi đặt nó vào critical path đồng bộ mà không có fallback → Redis chết = toàn hệ thống chết. Cache phải có đường degrade.
3. **Một Redis dùng chung cho mọi thứ** (cache + lock + queue + session). Một big key ở module A làm chậm lock của module B. Tách theo *đặc tính workload*, không theo team.
4. **Không giới hạn `client-output-buffer-limit`** → một client `MONITOR` hoặc `SUBSCRIBE` chậm có thể đẩy memory Redis lên vượt maxmemory.

---

## 7. Case production

Bài này là nền, nên không kể case riêng. Hai hệ quả của "một thread, một hàng đợi" có thể xem ở nơi khác trong bộ:

- [GitLab, 2022](03-memory-eviction-expiration.md#7-case-production): vài giây Redis bận dọn bộ nhớ là đủ để tốc độ xử lý rơi từ 25 nghìn xuống 5 nghìn lệnh mỗi giây.
- [Twilio, 2013](04-persistence-durability.md#7-case-production): dùng Redis làm nơi giữ số dư, và cái giá khi nó khởi động lên với dữ liệu rỗng.

**Kiểm tra ngay trên hệ thống của bạn:** chạy `INFO commandstats`, lấy tổng cột `usec` chia cho số micro giây kể từ khi khởi động (`uptime_in_seconds` × 1.000.000). Đó là phần thời gian main thread bận vì chạy lệnh. Con số này nói về công suất còn lại chính xác hơn biểu đồ CPU của cả máy.

---

## 8. Câu hỏi tự kiểm tra

1. Vì sao Redis atomic mà không cần lock, và điều đó **không** đúng với chuỗi hai lệnh từ cùng một client?
2. Bật `io-threads 4` có làm lệnh `SORT` chạy nhanh gấp 4 không? Vì sao không?
3. Một lệnh `HGETALL` trả về 20MB gây ảnh hưởng gì ngoài băng thông?
4. Tại sao Redis không cần WAL trước khi apply command như PostgreSQL, mà AOF lại ghi **sau** khi thực thi?

> Gợi ý cho câu 4: đây là khác biệt bản chất giữa **write-ahead log** (đảm bảo recovery đúng) và **command log** (đảm bảo replay ra cùng state). Redis ghi AOF **sau** khi thực thi, nghĩa là có cửa sổ mà lệnh đã có hiệu lực trên RAM nhưng chưa vào đĩa. Chi tiết ở file 04.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Redis, [Diagnosing latency issues](https://redis.io/docs/latest/operate/oss_and_stack/management/optimization/latency/)
- Redis 8.10, [redis.conf](https://raw.githubusercontent.com/redis/redis/8.10/redis.conf): `io-threads`, `hz`, `dynamic-hz`
