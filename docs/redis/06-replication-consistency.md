# 06 — Replication và mô hình nhất quán

Đây là nơi Redis khác biệt căn bản với DB truyền thống, và là nguồn của những sự cố khó chịu nhất.

!!! info "Phiên bản"
    Đối chiếu với Redis 8.10.3. Mặc định đáng nhớ: `repl-diskless-sync yes`, `repl-backlog-size 1mb`, `repl-backlog-ttl 3600`, `min-replicas-to-write 0`.

## 1. Khái niệm

Redis replication là **asynchronous, single-master, command-stream based**.

- **Async**: master trả `OK` cho client **trước khi** replica nhận được lệnh. Không có chờ đợi.
- **Command-stream**: master gửi lại chính các lệnh write (đã chuẩn hoá thành dạng xác định) cho replica. Không phải physical log như WAL shipping của PostgreSQL.
- **Single-master**: chỉ một node nhận write. Replica mặc định read-only.

Hệ quả trực tiếp và không thể tránh: **Redis không thể đảm bảo không mất write khi failover.** Tài liệu của lệnh `WAIT` cũng nói thẳng: nó không biến Redis thành hệ thống nhất quán mạnh.

---

## 2. Cơ chế

### 2.1 Bắt tay: PSYNC

Replica gửi `PSYNC <replid> <offset>`:

**Full resync** (lần đầu, hoặc không thể partial):

1. Master `fork()` → stream thẳng RDB qua socket (diskless, mặc định hiện nay) hoặc BGSAVE ra file rồi gửi.
2. Trong lúc đó, master **đệm mọi lệnh write mới** vào replica output buffer.
3. Gửi RDB → replica nhận xong mới xoá dữ liệu cũ và load → nhận buffer tích luỹ → vào chế độ streaming.

**Partial resync** (mất kết nối ngắn):
Master giữ **replication backlog** — một ring buffer (`repl-backlog-size`, mặc định 1MB) chứa các byte gần nhất của replication stream. Nếu offset replica yêu cầu vẫn còn trong backlog → chỉ gửi phần thiếu.

`repl-backlog-size 1mb` là **quá nhỏ** cho gần như mọi production. Với luồng ghi 20MB/s, 1MB chỉ chịu được 50ms mất kết nối. Đặt sao cho chịu được thời gian downtime mạng dự kiến: `backlog = write_rate * expected_disconnect_seconds`. Ví dụ ghi 5MB/s và muốn chịu được 60 giây: 300MB.

Hậu quả nếu backlog quá nhỏ: mỗi lần mạng chớp → **full resync** → fork trên master + truyền toàn bộ dataset + replica flush sạch dữ liệu → latency spike, băng thông tăng vọt, và nếu nhiều replica cùng lúc thì master có thể quá tải. Twilio gặp đúng chuyện này ([bài 04](04-persistence-durability.md#7-case-production)).

### 2.2 Replication ID và failover

Mỗi master có `replication ID` (random 40 hex). Từ Redis 4.0, node giữ **hai** ID (`master_replid`, `master_replid2`) để: khi một replica được promote thành master, nó vẫn nhớ ID cũ, cho phép các replica anh em **partial resync** với nó thay vì full resync. Đây là cải tiến lớn về vận hành.

### 2.3 Chained replication

Replica có thể có replica riêng (`sub-replica`). Giảm tải cho master khi có nhiều replica. Đổi lại: tăng độ trễ lan truyền và thêm một điểm hỏng.

### 2.4 Diskless replication

- `repl-diskless-sync yes`: master stream RDB thẳng qua socket, không ghi đĩa. Tốt khi disk chậm nhưng mạng nhanh. Đây là mặc định.
- `repl-diskless-load`: phía replica, mặc định `disabled` (ghi ra đĩa rồi mới load). `swapdb` giữ dataset cũ trong RAM cho tới khi load xong (tốn gấp đôi RAM nhưng an toàn hơn `on-empty-db`).

### 2.5 Ranh giới nhất quán

Redis cung cấp:

- **Eventual consistency** giữa master và replica.
- **Read-your-writes** chỉ khi đọc từ master và cùng connection.
- **Monotonic reads** không đảm bảo nếu client đọc từ nhiều replica.

`WAIT numreplicas timeout` trả về số replica đã **nhận** (không phải đã persist) tới offset hiện tại. Nó cho bạn một dạng "quorum ack" **thủ công, sau khi write đã xảy ra**. Nó **không** biến Redis thành hệ thống nhất quán mạnh vì:

- Write đã có hiệu lực trên master và đã trả OK cho client trước đó.
- Nếu `WAIT` timeout, bạn không thể rollback.
- Replica "nhận" ≠ "ghi đĩa" (dùng `WAITAOF` từ Redis 7.2 nếu cần fsync ack).
- `WAIT` chỉ tính các write **của chính connection đó**. Gọi `WAIT` trên connection khác (dễ xảy ra với pool) sẽ trả về con số đẹp mà vô nghĩa.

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

Đây không phải bug, đây là **hệ quả toán học của async replication**. Không cấu hình nào của Redis loại bỏ được nó hoàn toàn. [Lab 2](18-lab.md) tái hiện đủ bốn bước trên hai container. Đây chính là lõi của cuộc tranh luận Redlock (file 09).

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
| Đọc từ replica | Thêm công suất đọc | Stale read, phức tạp routing |
| Chained replication | Giảm tải master | Tăng lag, thêm điểm hỏng |
| `repl-backlog` lớn | Ít full resync | Tốn RAM cố định trên master |

---

## 5. Best practices

- Tính `repl-backlog-size` theo tốc độ ghi thực tế (đo bằng độ tăng của `master_repl_offset`), đừng để 1MB.
- `repl-backlog-ttl 0` (mặc định 3600 giây) trên master quan trọng để backlog không bị giải phóng khi mất hết replica.
- Giám sát `master_repl_offset` (master) vs `slave_repl_offset` (replica) → **lag theo byte**, chính xác hơn `master_last_io_seconds_ago`.
- Alert khi `connected_slaves` giảm, và khi `sync_full` tăng (mỗi full resync là một sự kiện đáng điều tra).
- `replica-read-only yes` luôn luôn. Ghi vào replica tạo dữ liệu phân kỳ sẽ bị xoá sạch ở lần resync sau, và bạn sẽ mất nhiều giờ để hiểu tại sao.
- Đặt `repl-ping-replica-period` và `repl-timeout` hợp lý (mặc định 10 và 60); `repl-timeout` quá thấp trên link chậm gây resync loop.
- Trong K8s: dùng headless service + stable network identity; đảm bảo replica không mất kết nối mỗi lần rolling update ConfigMap.

---

## 6. Bẫy production

1. **Full resync loop**: backlog nhỏ + mạng chập chờn → resync liên tục → master fork liên tục → càng chậm → càng resync. Death spiral.
2. **Nhiều replica cùng full resync**: master fork một lần nhưng phải giữ N output buffer khổng lồ → OOM. Giới hạn `client-output-buffer-limit replica`.
3. **Replica load RDB lâu** trên dataset lớn → trong lúc load, replica không phục vụ read. (Trong lúc còn đang *nhận* RDB thì nó vẫn trả dữ liệu cũ, do `replica-serve-stale-data yes`.)
4. **Ghi nhầm vào replica** (do config sai hoặc client tự chọn node) → dữ liệu ma.
5. **Đọc từ replica cho luồng cần read-your-writes** → bug "vừa lưu xong không thấy đâu", rất khó tái hiện.
6. **`FLUSHALL`/`FLUSHDB` được replicate** — replication không bảo vệ khỏi lỗi con người. Chặn bằng ACL (`-@dangerous`) cho user của ứng dụng.
7. **Expire trên replica**: replica trả `nil` cho key hết hạn nhưng `DBSIZE` vẫn đếm → alert memory nhầm.

---

## 7. Case production

Không kể lại case ở đây, vì sự cố công khai rõ nhất về replication đã nằm ở [bài 04: Twilio, 2013](04-persistence-durability.md#7-case-production). Phần liên quan tới bài này là mắt xích đầu tiên: mạng chớp một lần, mọi replica cùng xin full resync, master không chịu nổi.

Mất write khi failover thì có phép thử độc lập: Jepsen với etcd cho thấy ngay cả hệ có consensus cũng không cứu được một lock không có fencing, xem [bài về lock của bộ Distributed Systems](../distributed-systems/05-distributed-lock.md#7-case-production).

**Tự tái hiện:** [lab 1 và lab 2](18-lab.md) chạy trong khoảng một phút bằng Docker.

**Kiểm tra ngay trên hệ thống của bạn:**

```bash
redis-cli INFO stats | grep sync_          # sync_full tăng = có full resync
redis-cli CONFIG GET repl-backlog-size
redis-cli INFO replication | grep master_repl_offset   # chạy hai lần cách 60 giây → tốc độ ghi
```

Lấy `repl-backlog-size` chia cho tốc độ ghi, được số giây mất mạng mà hệ thống chịu được. Nếu là vài chục mili giây thì mọi lần mạng chớp đều thành full resync.

---

## 8. Câu hỏi tự kiểm tra

1. Vì sao Redis propagate `SPOP` dưới dạng `SREM` cụ thể? Điều gì hỏng nếu không làm vậy?
2. Tính `repl-backlog-size` cần thiết cho hệ thống ghi 30MB/s và muốn chịu được 60 giây mất kết nối.
3. `WAIT 2 1000` trả về 2 — bạn đã đảm bảo được gì và **chưa** đảm bảo được gì?
4. Master và 3 replica. Mạng chia đôi: master + 1 replica ở nhánh A, 2 replica + Sentinel quorum ở nhánh B. Mô tả điều gì xảy ra và dữ liệu nào bị mất.
5. Tại sao `min-replicas-to-write` giảm rủi ro mất dữ liệu nhưng không loại bỏ nó?

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Redis, [Replication](https://redis.io/docs/latest/operate/oss_and_stack/management/replication/)
- Redis, lệnh [WAIT](https://redis.io/docs/latest/commands/wait/) và [WAITAOF](https://redis.io/docs/latest/commands/waitaof/)
- Redis 8.10, [redis.conf](https://raw.githubusercontent.com/redis/redis/8.10/redis.conf): `repl-*`, `min-replicas-*`
