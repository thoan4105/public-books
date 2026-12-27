# 06 — Replication và mô hình nhất quán

Đây là nơi Redis khác biệt căn bản với DB truyền thống, và là nguồn của những sự cố khó chịu nhất.

## 1. Khái niệm

Redis replication là **asynchronous, single-master, command-stream based**.

- **Async**: master trả `OK` cho client **trước khi** replica nhận được lệnh. Không có chờ đợi.
- **Command-stream**: master gửi lại chính các lệnh write (đã chuẩn hoá thành dạng xác định) cho replica. Không phải physical log như WAL shipping của PostgreSQL.
- **Single-master**: chỉ một node nhận write. Replica mặc định read-only.

Hệ quả trực tiếp và không thể tránh: **Redis không thể đảm bảo không mất write khi failover.** Bất kỳ ai nói ngược lại đều đang bán cái gì đó.

---

## 2. Cơ chế

### 2.1 Bắt tay: PSYNC

Replica gửi `PSYNC <replid> <offset>`:

**Full resync** (lần đầu, hoặc không thể partial):

1. Master `fork()` → BGSAVE ra file (hoặc diskless: stream thẳng RDB qua socket với `repl-diskless-sync yes`).
2. Trong lúc đó, master **đệm mọi lệnh write mới** vào replica output buffer.
3. Gửi RDB → replica load (flush toàn bộ dữ liệu cũ của nó trước) → nhận buffer tích luỹ → vào chế độ streaming.

**Partial resync** (mất kết nối ngắn):
Master giữ **replication backlog** — một ring buffer (`repl-backlog-size`, mặc định 1MB) chứa các byte gần nhất của replication stream. Nếu offset replica yêu cầu vẫn còn trong backlog → chỉ gửi phần thiếu.

`repl-backlog-size 1mb` là **quá nhỏ** cho gần như mọi production. Với 20MB/s write stream, 1MB chỉ chịu được 50ms mất kết nối. Đặt sao cho chịu được thời gian downtime mạng dự kiến: `backlog = write_rate * expected_disconnect_seconds`. 256MB–1GB là hợp lý cho hệ thống write-heavy.

Hậu quả nếu backlog quá nhỏ: mỗi lần mạng chớp → **full resync** → fork trên master + truyền toàn bộ dataset + replica flush sạch dữ liệu → latency spike, băng thông tăng vọt, và nếu nhiều replica cùng lúc thì master sập.

### 2.2 Replication ID và failover

Mỗi master có `replication ID` (random 40 hex). Từ Redis 4.0, node giữ **hai** ID (`master_replid`, `master_replid2`) để: khi một replica được promote thành master, nó vẫn nhớ ID cũ, cho phép các replica anh em **partial resync** với nó thay vì full resync. Đây là cải tiến lớn về vận hành.

### 2.3 Chained replication

Replica có thể có replica riêng (`sub-replica`). Giảm tải cho master khi có nhiều replica. Đổi lại: tăng độ trễ lan truyền và thêm một điểm hỏng.

### 2.4 Diskless replication

- `repl-diskless-sync yes`: master stream RDB thẳng qua socket, không ghi đĩa. Tốt khi disk chậm nhưng mạng nhanh.
- `repl-diskless-load`: phía replica. `swapdb` giữ dataset cũ trong RAM cho tới khi load xong (tốn gấp đôi RAM nhưng an toàn hơn `on-empty-db`).

### 2.5 Ranh giới nhất quán

Redis cung cấp:

- **Eventual consistency** giữa master và replica.
- **Read-your-writes** chỉ khi đọc từ master và cùng connection.
- **Monotonic reads** không đảm bảo nếu client đọc từ nhiều replica.

`WAIT numreplicas timeout` trả về số replica đã **nhận** (không phải đã persist) tới offset hiện tại. Nó cho bạn một dạng "quorum ack" **thủ công, sau khi write đã xảy ra**. Nó **không** biến Redis thành hệ thống nhất quán mạnh vì:

- Write đã có hiệu lực trên master và đã trả OK cho client trước đó.
- Nếu `WAIT` timeout, bạn không thể rollback.
- Replica "nhận" ≠ "ghi đĩa" (dùng `WAITAOF` từ Redis 7.2 nếu cần fsync ack).

`min-replicas-to-write 1` + `min-replicas-max-lag 10`: master **từ chối write** nếu không có đủ replica khoẻ. Đây là cách đổi availability lấy giảm rủi ro mất dữ liệu — hữu ích, nhưng vẫn không phải đảm bảo.

---

## 3. Ví dụ thực tế: mất write khi failover

Kịch bản chuẩn:
```
t0: Client SET lock:disb:123 = ownerA  → master OK
t1: master chưa kịp gửi cho replica thì mất mạng
t2: Sentinel promote replica thành master
t3: Client khác SET lock:disb:123 = ownerB → master mới OK
     → HAI process cùng nghĩ mình giữ lock
```

Đây không phải bug, đây là **hệ quả toán học của async replication**. Không cấu hình nào của Redis OSS loại bỏ được nó hoàn toàn. Đây chính là lõi của cuộc tranh luận Redlock (file 09).

**Ứng dụng vào lending:** nếu bạn dùng Redis lock để chống double disbursement, bạn phải giả định lock **có thể** bị cấp hai lần. Do đó lớp cuối cùng bảo vệ phải là **unique constraint hoặc optimistic locking trong PostgreSQL**, hoặc **fencing token** (số tăng dần) mà downstream kiểm tra.

**Stale read:** dashboard đọc từ replica hiển thị hạn mức tín dụng cũ vài trăm ms. Với dashboard thì chấp nhận được. Với **kiểm tra hạn mức trước khi giải ngân** thì tuyệt đối không — luồng đó phải đọc từ master, hoặc tốt hơn là đọc từ DB.

Nguyên tắc: **phân loại read theo yêu cầu tươi mới**, đừng bật "read from replica" cho toàn bộ ứng dụng chỉ vì nó tăng throughput.

---

## 4. Trade-off

| Lựa chọn | Được | Mất |
|---|---|---|
| Async replication (mặc định) | Latency write thấp | Mất write khi failover |
| `min-replicas-to-write` | Giảm cửa sổ mất dữ liệu | Master từ chối write khi replica lỗi → giảm availability |
| `WAIT n timeout` sau write quan trọng | Xác nhận đã lan truyền | Tăng latency; không rollback được; không phải fsync |
| Đọc từ replica | Scale read tuyến tính | Stale read, phức tạp routing |
| Chained replication | Giảm tải master | Tăng lag, thêm điểm hỏng |
| `repl-backlog` lớn | Ít full resync | Tốn RAM cố định trên master |

---

## 5. Best practices

- `repl-backlog-size` tối thiểu 128MB cho production write-heavy; tính theo write rate thực tế.
- `repl-backlog-ttl 0` trên master quan trọng để backlog không bị giải phóng khi mất hết replica.
- Giám sát `master_repl_offset` (master) vs `slave_repl_offset` (replica) → **lag theo byte**, chính xác hơn `master_last_io_seconds_ago`.
- Alert khi `connected_slaves` giảm, và khi `sync_full` tăng (mỗi full resync là một sự kiện đáng điều tra).
- `replica-read-only yes` luôn luôn. Ghi vào replica tạo dữ liệu phân kỳ sẽ bị xoá sạch ở lần resync sau, và bạn sẽ mất nhiều giờ để hiểu tại sao.
- Đặt `repl-ping-replica-period` và `repl-timeout` hợp lý (ví dụ 10 và 60); `repl-timeout` quá thấp trên link chậm gây resync loop.
- Trong K8s: dùng headless service + stable network identity; đảm bảo replica không mất kết nối mỗi lần rolling update ConfigMap.

---

## 6. Bẫy production

1. **Full resync loop**: backlog nhỏ + mạng chập chờn → resync liên tục → master fork liên tục → càng chậm → càng resync. Death spiral.
2. **Nhiều replica cùng full resync**: master fork một lần nhưng phải giữ N output buffer khổng lồ → OOM. Giới hạn `client-output-buffer-limit replica`.
3. **Replica load RDB mất vài phút** trên dataset lớn → trong thời gian đó replica không phục vụ read, và nó **đã xoá dữ liệu cũ**.
4. **Ghi nhầm vào replica** (do config sai hoặc client tự chọn node) → dữ liệu ma.
5. **Đọc từ replica cho luồng cần read-your-writes** → bug "vừa lưu xong không thấy đâu", rất khó tái hiện.
6. **`FLUSHALL`/`FLUSHDB` được replicate** — replication không bảo vệ khỏi lỗi con người. Dùng `rename-command FLUSHALL ""` trong production.
7. **Expire trên replica**: replica trả `nil` cho key hết hạn nhưng `DBSIZE` vẫn đếm → alert memory nhầm.

---

## 7. Câu hỏi tự kiểm tra

1. Vì sao Redis propagate `SPOP` dưới dạng `SREM` cụ thể? Điều gì hỏng nếu không làm vậy?
2. Tính `repl-backlog-size` cần thiết cho hệ thống ghi 30MB/s và muốn chịu được 60 giây mất kết nối.
3. `WAIT 2 1000` trả về 2 — bạn đã đảm bảo được gì và **chưa** đảm bảo được gì?
4. Master và 3 replica. Mạng chia đôi: master + 1 replica ở nhánh A, 2 replica + Sentinel quorum ở nhánh B. Mô tả điều gì xảy ra và dữ liệu nào bị mất.
5. Tại sao `min-replicas-to-write` giảm rủi ro mất dữ liệu nhưng không loại bỏ nó?
