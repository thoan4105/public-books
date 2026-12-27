# 04 — Persistence và ranh giới durability thật sự

Câu hỏi cần trả lời được sau file này: **"Nếu instance Redis chết ngay lúc này, tôi mất bao nhiêu dữ liệu, và vì sao?"**

## 1. Khái niệm

Redis có hai cơ chế, khác nhau về **bản chất**, không chỉ về cấu hình:

| | RDB | AOF |
|---|---|---|
| Bản chất | **Snapshot** trạng thái tại một thời điểm | **Command log** (append-only) |
| Định dạng | Nhị phân, nén | RESP text (chính là các lệnh) |
| Recovery | Load file → xong | Replay toàn bộ lệnh |
| Mất dữ liệu | Từ snapshot cuối → hiện tại | Từ lần fsync cuối → hiện tại |
| Kích thước | Nhỏ | Lớn hơn nhiều (trước khi rewrite) |
| Tốc độ khôi phục | Nhanh | Chậm hơn 3–10x |

Điểm mấu chốt: **AOF ghi SAU khi lệnh đã thực thi**, khác hoàn toàn với WAL của PostgreSQL/MySQL (ghi trước khi commit). Nghĩa là Redis **về nguyên tắc không đảm bảo durability của một write đã trả OK** trừ khi bạn dùng `appendfsync always`.

---

## 2. Cơ chế

### 2.1 RDB: fork + copy-on-write

`BGSAVE` (hoặc trigger tự động theo `save 900 1`):

1. Redis gọi `fork()`. Child process kế thừa **cùng address space** qua page table, tất cả page đánh dấu read-only.
2. Child tuần tự duyệt keyspace, serialize ra file tạm, `rename()` atomic khi xong.
3. Parent tiếp tục phục vụ. Mỗi khi parent **ghi** vào một page, kernel raise page fault → **copy page đó** (COW).

Ba hệ quả vận hành cực kỳ quan trọng:

**(a) Fork tự nó tốn thời gian tỉ lệ với kích thước page table**, không phải với dữ liệu. Xấp xỉ ~10–20ms cho mỗi 10GB trên EC2/VM thường (nhanh hơn trên bare metal). Trong lúc fork, event loop **bị chặn hoàn toàn**. Đây là nguồn latency spike p99.9 phổ biến nhất mà không xuất hiện trong slowlog.

**(b) Bộ nhớ có thể tăng gấp đôi trong trường hợp xấu nhất.** Nếu trong lúc BGSAVE mà toàn bộ dataset bị ghi đè, mọi page đều bị copy. Thực tế write-heavy 20% → RSS tăng ~20–30%. Đây là lý do `maxmemory` chỉ nên là ~55–65% RAM.

**(c) Transparent Huge Pages là kẻ thù.** Với THP, mỗi COW copy **2MB** thay vì 4KB → memory spike và latency tăng vọt. `echo never > /sys/kernel/mm/transparent_hugepage/enabled` là bắt buộc.

`vm.overcommit_memory = 1` cũng bắt buộc: mặc định Linux có thể từ chối fork vì "không đủ memory" dù COW sẽ không thực sự cần chừng đó.

### 2.2 AOF và ba chính sách fsync

Luồng ghi: command thực thi → append vào `aof_buf` trong RAM → `beforeSleep()` gọi `write()` vào page cache OS → `fsync()` theo policy.

| `appendfsync` | Hành vi | Mất tối đa | Throughput |
|---|---|---|---|
| `always` | fsync mỗi lệnh write (thực tế: mỗi event loop iteration) | ~1 lệnh | Giảm rất mạnh (bị chặn bởi IOPS/fsync latency của disk) |
| `everysec` | Bio thread fsync mỗi giây | **~1–2 giây** | Gần như không ảnh hưởng |
| `no` | Để OS quyết định | 30s+ (theo `dirty_expire_centisecs`) | Cao nhất |

Chú ý cái bẫy ở `everysec`: nếu bio thread đang fsync mà lần fsync trước **chưa xong** (disk chậm), main thread sẽ **chờ** ở lần `write()` tiếp theo → latency spike lan sang cả lệnh đọc. Trên cloud disk (gp2 bị burst-credit cạn, hoặc network-attached storage), đây là nguyên nhân "Redis chậm bất thường mà CPU rảnh".

`always` cũng không có nghĩa là "không mất gì": nó fsync một lần cho tất cả lệnh đã tích trong event loop iteration đó, và nếu disk nói dối về việc flush cache thì vẫn mất.

### 2.3 AOF rewrite

AOF phình vô hạn (`INCR` 1 triệu lần = 1 triệu dòng cho một key). `BGREWRITEAOF` tạo AOF mới tối thiểu, cũng bằng **fork**:

- Child ghi snapshot trạng thái hiện tại ra file mới.
- Parent tiếp tục ghi lệnh mới vào **AOF rewrite buffer** đồng thời với AOF cũ.
- Xong: nối buffer vào file mới, đổi tên.

Trigger tự động: `auto-aof-rewrite-percentage 100` (gấp đôi so với lần rewrite trước) + `auto-aof-rewrite-min-size 64mb`.

**Redis 7 đổi kiến trúc AOF thành multi-part**: thư mục `appendonlydir/` chứa `*.base.rdb` (base, có thể ở định dạng RDB), `*.incr.aof` (phần tăng thêm) và `*.manifest`. Điều này loại bỏ rewrite buffer (giảm memory spike) và làm rewrite an toàn hơn.

### 2.4 Hybrid persistence

`aof-use-rdb-preamble yes` (mặc định từ 4.0): base của AOF được ghi ở **định dạng RDB nhị phân** thay vì text. Kết quả: file nhỏ hơn, khôi phục nhanh gần bằng RDB, mà vẫn giữ tail AOF cho durability. Đây là cấu hình mặc định nên dùng.

### 2.5 Thứ tự ưu tiên khi khởi động

Nếu `appendonly yes`, Redis **luôn load AOF**, bỏ qua RDB. Bẫy kinh điển: bạn restore một file RDB từ backup, restart, nhưng AOF đang bật và rỗng → **dataset trống**, và AOF rỗng đó sẽ được replicate sang replica, xoá sạch. Quy trình restore đúng: tắt `appendonly`, load RDB, `CONFIG SET appendonly yes` (Redis sẽ rewrite AOF từ dữ liệu trong RAM), rồi mới bật lại trong config file.

---

## 3. Ví dụ thực tế

**Hệ thống lending — idempotency key cho lệnh giải ngân.** Service ghi `SET disb:req:{uuid} PENDING NX EX 86400` để chống double disbursement. Nếu Redis mất key này khi restart, một retry từ upstream có thể gây **giải ngân hai lần**.

Phân tích: `everysec` mất tối đa 1 giây dữ liệu. Trong 1 giây đó có thể có N request. Rủi ro là thật.

Giải pháp đúng không phải là bật `appendfsync always` (giết throughput), mà là **không đặt tính đúng đắn tài chính lên Redis**:

- Nguồn chân lý cho idempotency là **unique constraint trong PostgreSQL** (`UNIQUE(request_id)`).
- Redis chỉ là **fast path** để tránh gọi DB cho 99% trường hợp trùng lặp rõ ràng.
- Mất Redis = chậm hơn, không phải sai.

Đây là nguyên tắc kiến trúc quan trọng nhất: **dùng Redis để tối ưu, dùng DB để đảm bảo.**

Ngược lại, với cache bureau (file 01) thì `save ""` + `appendonly no` là hợp lý — tắt hoàn toàn persistence, tránh mọi fork spike, chấp nhận cold start.

---

## 4. Trade-off

| Cấu hình | Durability | Latency p99 | Recovery | Dùng khi |
|---|---|---|---|---|
| Không persist | Mất tất cả | Tốt nhất | Cold start (nguy hiểm nếu thundering herd) | Cache thuần, có thể tái tạo |
| RDB only | Mất tới N phút | Spike theo chu kỳ fork | Nhanh | Cache lớn cần warm start, backup |
| AOF everysec | Mất ~1s | Tốt, spike khi rewrite | Chậm hơn | Mặc định cho dữ liệu bán quan trọng |
| AOF always | Mất ~0 | Xấu (phụ thuộc fsync) | Chậm | Hiếm khi đáng; nếu cần mức này hãy dùng DB |
| RDB + AOF | Cả hai | Hai nguồn fork spike | AOF ưu tiên | Production nghiêm túc + backup định kỳ |

**Quan điểm cá nhân, có thể tranh luận:** nếu bạn thấy mình đang cân nhắc `appendfsync always`, gần như chắc chắn bạn đã đặt sai dữ liệu vào Redis. Redis không cạnh tranh với DB ở trục durability; ép nó làm vậy thì bạn nhận được một DB chậm với ít tính năng hơn.

---

## 5. Best practices

- Bật persistence trên **replica**, không trên master, nếu ưu tiên latency master. Master không fork → không spike. Đổi lại: nếu master chết, phải promote replica (có dữ liệu) — và điều này chỉ an toàn khi failover tự động **không** khởi động lại master rỗng rồi replicate ngược (xem bẫy #1).
- Đặt `stop-writes-on-bgsave-error yes` (mặc định) để phát hiện sớm disk full — nhưng phải có alert, nếu không bạn sẽ thấy "Redis từ chối write" mà không hiểu vì sao.
- Backup RDB ra object storage định kỳ. Replication **không phải backup** — `FLUSHALL` nhầm sẽ được replicate ngay lập tức.
- Đo thời gian fork: `INFO stats` → `latest_fork_usec`. Alert nếu > 200ms.
- Trong K8s: dùng StatefulSet + PVC nếu cần persistence; `emptyDir` nghĩa là mất dữ liệu khi pod reschedule.
- Test restore định kỳ. File RDB không đọc được thì không phải backup.

---

## 6. Bẫy production

1. **Master restart tự động với dataset rỗng** (persistence tắt) rồi replica sync từ nó → **xoá sạch dữ liệu trên replica**. Đây là kịch bản mất toàn bộ dữ liệu kinh điển. Phòng: bật persistence hoặc dùng Sentinel/Operator không tự khởi động lại master.
2. **THP bật** → latency spike và memory doubling khi BGSAVE.
3. **`vm.overcommit_memory = 0`** → `fork` fail, log "Can't save in background: fork: Cannot allocate memory", BGSAVE không bao giờ chạy, AOF không bao giờ rewrite.
4. **Disk chậm** (gp2 hết burst, NFS) → `everysec` biến thành block. Theo dõi `aof_delayed_fsync`.
5. **Đĩa đầy vì AOF không rewrite được** → Redis dừng nhận write.
6. **Restore RDB trong khi AOF bật** → mất dữ liệu (mục 2.5).
7. **Fork trong container có memory limit chặt** → cgroup OOM kill cả parent lẫn child.

---

## 7. Câu hỏi tự kiểm tra

1. Vì sao AOF ghi sau khi thực thi mà vẫn khôi phục đúng trạng thái? Điều gì xảy ra với lệnh không xác định như `SPOP` hay `EXPIRE`? (Gợi ý: Redis propagate lệnh đã **được viết lại thành dạng xác định** — `SPOP` thành `SREM <member cụ thể>`, `EXPIRE` thành `PEXPIREAT <timestamp tuyệt đối>`.)
2. `latest_fork_usec = 800000` trên instance 40GB nghĩa là gì và ảnh hưởng ra sao đến SLA?
3. Vì sao `appendfsync always` vẫn không cho bạn durability như PostgreSQL `synchronous_commit=on`?
4. Bạn bật AOF trên replica và RDB trên master. Master chết. Mô tả quy trình khôi phục an toàn.
5. Trong K8s, giải thích vì sao `maxmemory = limits.memory` là cấu hình sai.
