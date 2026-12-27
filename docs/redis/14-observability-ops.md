# 14 — Observability và vận hành

Nguyên tắc: **bạn không thể vận hành thứ bạn không đo được**, và với Redis, những thứ quan trọng nhất lại không hiện ra ở CPU/memory dashboard mặc định.

## 1. Metric phải có (và ngưỡng alert)

### 1.1 Memory
| Metric | Nguồn | Alert |
|---|---|---|
| `used_memory / maxmemory` | INFO memory | > 80% warning, > 90% critical |
| `mem_fragmentation_ratio` | INFO memory | > 1.5 hoặc **< 1.0** (swap!) |
| `evicted_keys` (rate) | INFO stats | > 0 kéo dài = thiếu RAM |
| `maxmemory_policy` | CONFIG | Kiểm tra không phải `noeviction` bất ngờ |

### 1.2 Latency & throughput
| Metric | Alert |
|---|---|
| `instantaneous_ops_per_sec` | Biến động đột ngột (tăng = retry storm, giảm = client chết) |
| `latest_fork_usec` | > 200ms |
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
redis-cli --hotkeys              # cần maxmemory-policy là *-lfu
redis-cli --scan --pattern 'los:*' | head

MEMORY DOCTOR
LATENCY DOCTOR
LATENCY LATEST
INFO everything
CLIENT LIST TYPE normal
COMMANDSTATS          # INFO commandstats: calls, usec_per_call theo từng lệnh
INFO latencystats     # 7.0+: percentile latency theo lệnh
```

**`INFO commandstats` là công cụ bị bỏ quên nhưng cực mạnh:** nó cho biết lệnh nào chiếm nhiều thời gian CPU nhất của Redis. Nếu `usec_per_call` của `HGETALL` là 5000 trong khi `GET` là 4, bạn biết ngay phải sửa gì.

**`MONITOR` không dùng trong production** — nó gửi mọi lệnh tới client, giảm throughput 50%+ và có thể gây output buffer phình.

**Tìm hot key** khi không có LFU: lấy mẫu bằng `MONITOR` trong 1–2 giây trên môi trường ít tải, hoặc dùng `redis-cli --hotkeys`, hoặc đo ở tầng application (đếm theo key prefix trong Micrometer). Cách cuối là bền vững nhất.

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
latest_fork_usec cao + chu kỳ?   → persistence, tắt THP / chuyển sang replica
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
- `resources.limits.memory` phải **lớn hơn** `maxmemory` ít nhất 1.5x (chỗ cho COW, buffer, fragmentation). Nếu không, OOMKill xảy ra trước eviction — và OOMKill là `SIGKILL`, không có graceful shutdown, mất mọi thứ chưa persist.
- **`podAntiAffinity`** bắt buộc: master và replica không được ở cùng node.
- **`terminationGracePeriodSeconds`** đủ lớn để `SIGTERM` → Redis save → thoát.
- **CPU limit là bẫy**: CFS throttling làm Redis đứng hình theo chu kỳ 100ms, tạo latency spike khó hiểu. Với Redis, cân nhắc **không đặt CPU limit** (chỉ đặt request), hoặc đặt rất rộng rãi.
- Dùng **Redis Operator** (Spotahome, OT-container-kit, hoặc Redis Enterprise Operator) thay vì tự viết StatefulSet + Sentinel — failover trong K8s có nhiều tình huống biên (Pod IP đổi, DNS cache).
- **Readiness probe** không nên dùng lệnh nặng. `redis-cli PING` là đủ. Đặc biệt không dùng `KEYS` hay `INFO everything` trong probe (đã gặp thật).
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

**Rename lệnh nguy hiểm** trong production:
```
rename-command FLUSHALL ""
rename-command FLUSHDB ""
rename-command KEYS ""
rename-command CONFIG "CONFIG_a8f3d2"
rename-command DEBUG ""
```
Hoặc dùng **ACL** (Redis 6+), cách sạch hơn:
```
ACL SETUSER appuser on >pass ~los:* +@read +@write +@string +@hash -@dangerous
```

## 6. Bảo mật (tóm tắt)

- **Không bao giờ expose Redis ra internet.** `protected-mode yes` + `bind` chỉ interface nội bộ + NetworkPolicy trong K8s.
- Redis không mã hoá mặc định → bật **TLS** (`tls-port`) nếu traffic đi qua mạng không tin cậy. Chi phí ~10–20% throughput.
- Dùng **ACL** thay vì `requirepass` chung: user riêng cho mỗi service, giới hạn key pattern và command category.
- **Không lưu PII/dữ liệu nhạy cảm chưa mã hoá** trong Redis nếu tuân thủ yêu cầu bảo mật ngành tài chính. Redis không có encryption-at-rest (RDB là file phẳng) — nếu cần, mã hoá phía app hoặc dùng encrypted volume.
- Log truy cập không có sẵn — nếu cần audit, làm ở tầng proxy/app.
- Cẩn thận với các lỗ hổng khai thác `CONFIG SET dir` + `SLAVEOF` để ghi file lên server (kỹ thuật tấn công đã biết). Đây là lý do phải chặn `CONFIG` cho user ứng dụng.

## 7. Bẫy production

1. **Không có alert nào cho Redis** cho đến khi nó chết.
2. **`MONITOR` chạy quên tắt** → throughput giảm một nửa.
3. **Health check dùng lệnh nặng** → probe gây ra chính sự cố nó định phát hiện.
4. **CPU limit trong K8s gây throttling** → latency spike chu kỳ 100ms không giải thích được.
5. **Đo hit rate toàn cục** → che giấu một cache hỏng hoàn toàn.
6. **Không test restore** → phát hiện backup hỏng đúng lúc cần.
7. **`CONFIG SET` không đồng bộ vào file** → cấu hình biến mất sau restart, sự cố tái diễn sau nhiều tháng.
8. **Nhiều team dùng chung một Redis không có ACL/prefix** → xung đột key, `FLUSHDB` nhầm.

## 8. Câu hỏi tự kiểm tra

1. App báo Redis timeout nhưng `redis-cli --latency` trên host Redis cho 0.1ms. Liệt kê nguyên nhân theo thứ tự xác suất.
2. `INFO commandstats` cho biết điều gì mà `SLOWLOG` không cho biết?
3. Vì sao `limits.memory` = `maxmemory` là cấu hình nguy hiểm trong K8s?
4. Vì sao CPU limit có thể gây latency spike cho Redis dù CPU trung bình thấp?
5. Thiết kế bộ alert tối thiểu (5–7 alert) cho một Redis production. Giải thích ngưỡng.
6. `sync_full` tăng 3 lần trong 1 giờ — điều gì đang xảy ra và bạn kiểm tra gì?
