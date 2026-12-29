# 14 — Observability và vận hành

Nguyên tắc: **bạn không thể vận hành thứ bạn không đo được**, và với Redis, những thứ quan trọng nhất lại không hiện ra ở CPU/memory dashboard mặc định.

!!! info "Phiên bản"
    Đối chiếu với Redis 8.10.3. Các ngưỡng alert là **điểm khởi đầu**, hãy chỉnh theo đường nền của hệ thống bạn. Khác bản cũ: lệnh `HOTKEYS` (8.6) và `CLUSTER SLOT-STATS`.

## 1. Metric phải có (và ngưỡng alert)

### 1.1 Memory
| Metric | Nguồn | Alert |
|---|---|---|
| `used_memory / maxmemory` | INFO memory | Lock/queue: > 80%. Cache `allkeys-*`: sống ở 100% là bình thường, nhìn tốc độ evict |
| `mem_fragmentation_ratio` | INFO memory | > 1.5 hoặc **< 1.0** (swap!) |
| `evicted_keys` (rate) | INFO stats | Tăng đột ngột, hoặc khác 0 trên instance không phải cache |
| `maxmemory_policy` | CONFIG | Kiểm tra không phải `noeviction` bất ngờ |

### 1.2 Latency & throughput
| Metric | Alert |
|---|---|
| `instantaneous_ops_per_sec` | Biến động đột ngột (tăng = retry storm, giảm = client chết) |
| `latest_fork_usec` | Vượt ngân sách latency của bạn, ví dụ 200 ms |
| Slowlog entries rate | > 0 nên điều tra |
| `blocked_clients` | Tăng bất thường |
| `total_commands_processed` (rate) | Baseline |

### 1.3 Replication
| Metric | Alert |
|---|---|
| `connected_slaves` | Giảm so với kỳ vọng |
| `master_repl_offset - slave_repl_offset` | Lag byte > ngưỡng |
| `sync_full` (counter) | **Bất kỳ lần tăng nào** — mỗi full resync là một sự kiện |
| `sync_partial_err` | Backlog quá nhỏ |
| `rdb_bgsave_in_progress`, `aof_rewrite_in_progress` | Kéo dài bất thường |

### 1.4 Client & keyspace
| Metric | Alert |
|---|---|
| `connected_clients` | Sát `maxclients` |
| `rejected_connections` | > 0 là nghiêm trọng |
| `client_output_buffer` lớn nhất (`CLIENT LIST` → `omem`) | > vài chục MB |
| `keyspace_hits / (hits+misses)` | Hit rate giảm bất thường |
| `expired_keys` (rate) | Nhảy bậc = hết hạn đồng loạt |

**Hit rate toàn cục là chỉ số gây hiểu lầm.** Nó trộn lẫn mọi loại cache. Hãy đo hit rate **ở tầng ứng dụng, theo tên cache** (Micrometer `cache.gets{result=hit|miss}`).

---

## 2. Công cụ chẩn đoán

```bash
redis-cli --stat                 # dashboard đơn giản, cập nhật mỗi giây
redis-cli --latency              # latency hiện tại
redis-cli --latency-history      # theo thời gian
redis-cli --intrinsic-latency 100  # độ trễ của MÁY, chạy trên host Redis
redis-cli --bigkeys              # quét tìm key lớn nhất mỗi loại (dùng SCAN, an toàn)
redis-cli --memkeys              # tương tự nhưng theo MEMORY USAGE
redis-cli --keystats             # gộp bigkeys và memkeys
redis-cli --hotkeys              # cần maxmemory-policy là *-lfu
redis-cli HOTKEYS START METRICS 2 CPU NET COUNT 10   # 8.6+, không cần LFU; xem bằng HOTKEYS GET
redis-cli --scan --pattern 'los:*' | head

MEMORY DOCTOR
LATENCY DOCTOR
LATENCY LATEST
INFO everything
CLIENT LIST TYPE normal
INFO commandstats     # calls, usec_per_call theo từng lệnh
INFO latencystats     # 7.0+: percentile latency theo lệnh
```

**`INFO commandstats` là công cụ bị bỏ quên nhưng cực mạnh:** nó cho biết lệnh nào chiếm nhiều thời gian CPU nhất của Redis. Nếu `usec_per_call` của `HGETALL` là 5000 trong khi `GET` là 4, bạn biết ngay phải sửa gì.

**`MONITOR` không dùng trong production** — nó gửi mọi lệnh tới client, tài liệu Redis đo được **một** client `MONITOR` làm throughput giảm hơn 50%, và nó có thể gây output buffer phình.

**Tìm hot key:**

- Từ 8.6: `HOTKEYS START METRICS 2 CPU NET COUNT 10`, chờ một lúc, `HOTKEYS GET`, rồi `HOTKEYS STOP` và `HOTKEYS RESET`. Đo theo CPU và băng thông, không phụ thuộc eviction policy.
- Bản cũ hơn: `redis-cli --hotkeys` nếu đang dùng policy LFU.
- Bền vững nhất: đếm theo key prefix ở ứng dụng bằng Micrometer.

---

## 3. Quy trình chẩn đoán sự cố

**Bước 0 — xác định vấn đề ở đâu.** Trước khi mở `redis-cli`, so sánh: latency đo từ app vs latency đo từ `redis-cli --latency` chạy **trên cùng host với Redis**. Nếu redis-cli thấy 0.1ms mà app thấy 200ms → vấn đề ở client/mạng/GC, không phải Redis.

**Cây quyết định khi Redis chậm:**
```
--intrinsic-latency cao?         → vấn đề hạ tầng (CPU steal, hypervisor)
   ↓ không
frag_ratio < 1?                  → đang swap, xử lý memory ngay
   ↓ không
SLOWLOG có entry?                → lệnh O(N)/big key → sửa code
   ↓ không
latest_fork_usec cao + chu kỳ?   → persistence, chuyển sang replica (tắt THP nếu chậm kéo dài sau fork)
   ↓ không
aof_delayed_fsync tăng?          → disk chậm
   ↓ không
evicted_keys tăng?               → thiếu memory
   ↓ không
connected_clients sát max?       → connection leak phía app
   ↓ không
→ nghi ngờ mạng hoặc client
```

---

## 4. Vận hành trong Kubernetes

- **StatefulSet + PVC** nếu cần persistence. `emptyDir` = mất dữ liệu khi reschedule.
- `resources.limits.memory` phải **lớn hơn** `maxmemory` rõ rệt, ví dụ 1,5 lần (chỗ cho COW, buffer, fragmentation). Nếu không, OOMKill xảy ra trước eviction — và OOMKill là `SIGKILL`, không có graceful shutdown, mất mọi thứ chưa persist.
- **`podAntiAffinity`** bắt buộc: master và replica không được ở cùng node.
- **`terminationGracePeriodSeconds`** đủ lớn để `SIGTERM` → Redis save → thoát.
- **CPU limit là bẫy**: CFS throttling làm Redis đứng hình theo chu kỳ 100ms, tạo latency spike khó hiểu. Với Redis, cân nhắc **không đặt CPU limit** (chỉ đặt request), hoặc đặt rất rộng rãi.
- Dùng **Redis Operator** (Spotahome, OT-container-kit, hoặc Redis Enterprise Operator) thay vì tự viết StatefulSet + Sentinel — failover trong K8s có nhiều tình huống biên (Pod IP đổi, DNS cache).
- **Readiness probe** không nên dùng lệnh nặng. `redis-cli PING` là đủ. Đặc biệt không dùng `KEYS` hay `INFO everything` trong probe.
- Liveness probe quá nhạy → pod bị restart khi Redis chỉ đang bận (ví dụ đang load RDB lớn) → vòng lặp restart. Cân nhắc `startupProbe` với `failureThreshold` cao cho instance có dataset lớn.

---

## 5. Vận hành thường ngày

**Nâng cấp version:** upgrade replica trước → `CLUSTER FAILOVER` / Sentinel failover chủ động → upgrade master cũ. Không bao giờ upgrade master trực tiếp trong giờ làm việc.

**Thay đổi cấu hình:** `CONFIG SET` có hiệu lực ngay nhưng **mất khi restart**. Phải đồng bộ vào ConfigMap/config file. `CONFIG REWRITE` ghi lại vào file (không dùng được nếu config nằm trong ConfigMap read-only).

**Backup:** `BGSAVE` → copy `dump.rdb` ra object storage. Test restore hàng quý. Replication không phải backup.

**Xoá dữ liệu an toàn:**
```bash
redis-cli --scan --pattern 'tmp:*' | xargs -L 100 redis-cli UNLINK
```
Không bao giờ `KEYS pattern | xargs DEL`.

**Chặn lệnh nguy hiểm** bằng ACL (Redis 6+):

```
ACL SETUSER appuser on >matkhau ~los:* &los:* +@read +@write +@connection -@dangerous
```

Kiểm tra bằng `ACL DRYRUN` trước khi giao cho ứng dụng. Kết quả trên 8.10.3 với user trên:

| Lệnh | Kết quả |
|---|---|
| `GET los:1`, `SCAN 0` | Được |
| `KEYS los:*`, `FLUSHDB`, `CONFIG GET` | Bị chặn |
| `EVAL` | Bị chặn. Ứng dụng cần Lua thì thêm `+eval +evalsha` một cách có ý thức |

Thứ tự trong lệnh có ý nghĩa: `-@dangerous` phải đứng **sau** `+@read`, vì `KEYS` nằm trong cả hai nhóm.

`rename-command` vẫn còn trong cấu hình nhưng là cách cũ: nó đổi tên cho **mọi** user, kể cả công cụ vận hành, và `redis.conf` cảnh báo có thể gây lỗi với AOF và replica.

## 6. Bảo mật (tóm tắt)

- **Không bao giờ expose Redis ra internet.** `protected-mode yes` + `bind` chỉ interface nội bộ + NetworkPolicy trong K8s.
- Redis không mã hoá mặc định → bật **TLS** (`tls-port`) nếu traffic đi qua mạng không tin cậy. TLS tốn thêm CPU; đo bằng `redis-benchmark --tls` trên máy của bạn.
- Dùng **ACL** thay vì `requirepass` chung: user riêng cho mỗi service, giới hạn key pattern và command category.
- **Không lưu PII/dữ liệu nhạy cảm chưa mã hoá** trong Redis nếu tuân thủ yêu cầu bảo mật ngành tài chính. Redis không có encryption-at-rest (RDB là file phẳng) — nếu cần, mã hoá phía app hoặc dùng encrypted volume.
- **Vá phiên bản đều đặn.** Các bản 8.x trong 2025–2026 vá nhiều lỗ hổng ở Lua và `RESTORE`, có lỗi dẫn tới chạy mã từ xa (ví dụ CVE-2025-49844). Tránh cấp `EVAL` và `RESTORE` cho user không cần.
- Log truy cập không có sẵn — nếu cần audit, làm ở tầng proxy/app.
- Cẩn thận với các lỗ hổng khai thác `CONFIG SET dir` + `SLAVEOF` để ghi file lên server (kỹ thuật tấn công đã biết). Đây là lý do phải chặn `CONFIG` cho user ứng dụng.

## 7. Bẫy production

1. **Không có alert nào cho Redis** cho đến khi nó chết.
2. **`MONITOR` chạy quên tắt** → throughput giảm mạnh.
3. **Health check dùng lệnh nặng** → probe gây ra chính sự cố nó định phát hiện.
4. **CPU limit trong K8s gây throttling** → latency spike chu kỳ 100ms không giải thích được.
5. **Đo hit rate toàn cục** → che giấu một cache hỏng hoàn toàn.
6. **Không test restore** → phát hiện backup hỏng đúng lúc cần.
7. **`CONFIG SET` không đồng bộ vào file** → cấu hình biến mất sau restart, sự cố tái diễn sau nhiều tháng.
8. **Nhiều team dùng chung một Redis không có ACL/prefix** → xung đột key, `FLUSHDB` nhầm.

## 8. Case production

Ba case của bộ này, nhìn từ góc giám sát: **metric nào đã có thể báo sớm?**

| Case | Dấu hiệu có trước | Metric |
|---|---|---|
| [GitLab, 2022](03-memory-eviction-expiration.md#7-case-production) | Eviction theo từng đợt, cùng nhịp với latency | `evicted_keys` ở độ phân giải vài giây |
| [Twilio, 2013](04-persistence-durability.md#7-case-production) | Mọi replica full resync cùng lúc, hơn một giờ trước khi hỏng | `sync_full`, `connected_slaves` |
| [Grab, 2019](07-ha-sentinel-va-cluster.md#f-case-production) | Redis bình thường, chỉ client thấy lỗi | Tỉ lệ lỗi đo **ở ứng dụng** |

Dòng Twilio đáng nhớ nhất: mạng chớp lúc 1:35, dịch vụ hỏng lúc 2:39. Một alert trên `sync_full` cho họ một giờ. Dòng Grab nói điều ngược lại: chỉ giám sát Redis thì bạn sẽ thấy mọi thứ đều xanh.

**Kiểm tra ngay:** mở bộ alert hiện tại, đối chiếu ba metric trên. `INFO stats` lấy mỗi phút một lần sẽ không thấy nhịp vài giây của GitLab; dùng `redis-cli --stat` khi điều tra.

---

## 9. Câu hỏi tự kiểm tra

1. App báo Redis timeout nhưng `redis-cli --latency` trên host Redis cho 0.1ms. Liệt kê nguyên nhân theo thứ tự xác suất.
2. `INFO commandstats` cho biết điều gì mà `SLOWLOG` không cho biết?
3. Vì sao `limits.memory` = `maxmemory` là cấu hình nguy hiểm trong K8s?
4. Vì sao CPU limit có thể gây latency spike cho Redis dù CPU trung bình thấp?
5. Thiết kế bộ alert tối thiểu (5–7 alert) cho một Redis production. Giải thích ngưỡng.
6. `sync_full` tăng 3 lần trong 1 giờ — điều gì đang xảy ra và bạn kiểm tra gì?

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Redis, lệnh [HOTKEYS](https://redis.io/docs/latest/commands/hotkeys/), [MONITOR](https://redis.io/docs/latest/commands/monitor/)
- Redis, [Diagnosing latency issues](https://redis.io/docs/latest/operate/oss_and_stack/management/optimization/latency/)
- Redis, [8.0](https://redis.io/docs/latest/operate/oss_and_stack/stack-with-enterprise/release-notes/redisce/redisos-8.0-release-notes/) và [8.8 release notes](https://redis.io/docs/latest/operate/oss_and_stack/stack-with-enterprise/release-notes/redisce/redisos-8.8-release-notes/): các bản vá bảo mật
- Redis 8.10, [redis.conf](https://raw.githubusercontent.com/redis/redis/8.10/redis.conf): `rename-command`, ACL
