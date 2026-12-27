# 01-05 — Trục 6: Locking & concurrency primitives

> MVCC loại bỏ xung đột read-write, nhưng xung đột **write-write** vẫn phải giải quyết bằng khoá. Trục này quyết định nơi lưu row lock, và từ đó quyết định bạn sẽ gặp loại deadlock nào.

---

## 1. Khái niệm

Ba **tầng** đồng bộ khác nhau, hay bị gộp làm một:

| Tầng | Bảo vệ | Thời gian giữ | Có phát hiện deadlock | Tên gọi |
|---|---|---|---|---|
| **Latch / mutex** | Cấu trúc dữ liệu trong RAM (buffer header, B-tree page) | ~ns–µs | Không (tránh bằng thứ tự cố định) | PG: LWLock; InnoDB: mutex/rw-lock; Oracle: latch/mutex |
| **Object lock** | Đối tượng logic (bảng, schema) | Cả transaction | Có | PG: heavyweight lock; Oracle: enqueue (TM) |
| **Row lock** | Một row cụ thể | Cả transaction | Có | PG: `xmax`; InnoDB: lock manager; Oracle: ITL |

Nhầm lẫn giữa ba tầng là nguồn của nhiều chẩn đoán sai. `LWLock:BufferContent` (latch) và `Lock:transactionid` (row lock) là hai vấn đề hoàn toàn khác nhau dù cả hai đều hiện ra là "wait".

Lý do phải tách tầng: latch phải **cực rẻ** (được lấy hàng triệu lần/giây), nên không thể có graph phát hiện deadlock. Đổi lại, code phải đảm bảo thứ tự lấy latch nhất quán — deadlock ở tầng latch là **bug của engine**, không phải vấn đề của người dùng.

---

## 2. Cơ chế

### 2.1 Row lock: ba cách lưu hoàn toàn khác nhau

**PostgreSQL — lock nằm trong tuple**

Khoá một row = ghi XID của mình vào `t_xmax` của tuple, cộng cờ trong `t_infomask` để phân biệt lock mode.

Hệ quả:

- **Không có lock table** cho row lock → không tốn bộ nhớ → **không bao giờ lock escalation**. Khoá 10 triệu row cũng như khoá 1 row về mặt bộ nhớ.
- Đổi lại, khoá một row = **ghi vào page** → page dirty → sinh WAL. `SELECT FOR UPDATE` là thao tác ghi.
- Nhiều transaction cùng khoá share một row cần cấu trúc phụ: **multixact**. Đây là nguồn của sự cố riêng — multixact cũng có wraparound và cũng cần freeze.

**InnoDB — lock manager in-memory**

Cấu trúc lock riêng trong bộ nhớ, hash theo (space_id, page_no, heap_no).

Hệ quả:

- Khoá không đụng vào page → không sinh redo cho việc khoá.
- Nhưng tốn bộ nhớ tỉ lệ số row bị khoá → `UPDATE` không có `WHERE` phù hợp trên bảng 50 triệu row có thể ăn hết bộ nhớ lock.
- Và quan trọng nhất: cho phép khoá **khoảng trống giữa các row** — gap lock.

**Oracle — ITL trong block header**

Row lock = con trỏ từ row tới một ITL slot trong header của chính block đó.

Hệ quả:

- Không tốn bộ nhớ ngoài block, **không bao giờ escalate**, giống PostgreSQL.
- Nhưng số ITL slot mỗi block có hạn → hết slot thì phải chờ (`enq: TX - allocate ITL entry`) dù không xung đột row.
- Oracle **không có** shared row lock ở tầng đọc: reader không bao giờ chờ writer. Đây là hệ quả của việc mọi read đều là consistent read qua undo.

### 2.2 Gap lock và next-key lock — nguồn deadlock lớn nhất của InnoDB

Ở `REPEATABLE READ`, InnoDB khoá không chỉ row mà cả **khoảng trống** giữa các row, để ngăn phantom ở mức ghi.

```
Index có giá trị: 10, 20, 30

Gap lock khả dĩ:  (-∞,10)  (10,20)  (20,30)  (30,+∞)
Next-key lock  =  gap lock + record lock:  (10,20]
```

`SELECT * FROM t WHERE id BETWEEN 15 AND 25 FOR UPDATE` khoá next-key `(10,20]` và `(20,30]` → **không ai insert được id = 12 hay id = 28**, dù chúng nằm ngoài điều kiện.

Ba hệ quả thực tế:

1. **Deadlock ở nơi không có row chung.** Hai transaction insert hai giá trị khác nhau nhưng cùng rơi vào một gap → chờ nhau.

2. **Cột không có index → khoá toàn bảng.** `UPDATE t SET x=1 WHERE non_indexed_col = 5` phải quét toàn bộ clustered index và đặt next-key lock trên **mọi** row nó chạm. Đây là nguyên nhân số một của "deadlock ngẫu nhiên" trong ứng dụng Java.

3. **`INSERT ... ON DUPLICATE KEY UPDATE` và `REPLACE`** lấy khoá theo trình tự phức tạp và là ổ deadlock kinh điển khi có nhiều unique index.

**Chuyển sang `READ COMMITTED` tắt phần lớn gap lock** — đây là lý do rất nhiều hệ thống MySQL production chạy RC thay vì mặc định RR, và là một trong số ít trường hợp "hạ isolation level" là quyết định đúng.

PostgreSQL **không có gap lock**. Phantom được xử lý bằng snapshot (RR) hoặc predicate lock của SSI (SERIALIZABLE). Đây là lý do deadlock của PostgreSQL thường dễ giải thích hơn: chúng gần như luôn là xung đột row thật, theo thứ tự ngược nhau.

### 2.3 Deadlock detection

| Engine | Cách phát hiện | Cấu hình |
|---|---|---|
| PostgreSQL | Sau `deadlock_timeout` (1s), dựng wait-for graph, tìm chu trình | `deadlock_timeout`, `log_lock_waits = on` |
| InnoDB | Wait-for graph **liên tục**, phát hiện gần như tức thì | `innodb_deadlock_detect` (có thể tắt để dùng timeout, tăng throughput ở concurrency cực cao) |
| Oracle | Wait-for graph, mặc định 3 giây | Ghi trace file, `ORA-00060` |

Điểm khác biệt đáng chú ý: InnoDB kiểm tra graph **mỗi lần** có transaction phải chờ. Ở concurrency rất cao, chính việc dò graph trở thành nút cổ chai — nên MySQL 8 cho phép tắt và dùng `innodb_lock_wait_timeout` thay thế.

PostgreSQL chỉ dò sau 1 giây chờ, nên deadlock hiếm hơn thì rẻ hơn, nhưng khi có thì mất ít nhất 1 giây mới phát hiện.

**Ai bị chọn làm nạn nhân:** InnoDB chọn transaction đã sửa ít row nhất (rẻ nhất để rollback). PostgreSQL chọn transaction phát hiện ra chu trình. Oracle chọn transaction phát hiện ra. Hệ quả: trên InnoDB, transaction nhỏ hay bị hy sinh hơn — nghịch lý với trực giác "transaction nhỏ thì an toàn".

### 2.4 Object lock (DDL) — nơi PostgreSQL có lợi thế thật

PostgreSQL có **transactional DDL**: `ALTER TABLE` nằm trong transaction, rollback được.

```sql
BEGIN;
ALTER TABLE t ADD COLUMN c int;
CREATE INDEX ...;
-- có lỗi → ROLLBACK, mọi thứ về nguyên trạng
COMMIT;
```

Oracle và MySQL: mỗi DDL commit ngầm. Migration thất bại giữa chừng để lại schema ở trạng thái trung gian — phải viết script sửa tay.

Đây là một trong số ít điểm PostgreSQL vượt trội rõ ràng, và nó có giá trị vận hành rất lớn với migration tự động.

Nhưng nó cũng tạo ra một cái bẫy riêng: **lock queue**.

```
T1 (chạy lâu):        đang giữ ACCESS SHARE trên t (chỉ là SELECT)
T2 (ALTER TABLE):     xin ACCESS EXCLUSIVE → phải chờ T1
T3, T4, ... (SELECT): xin ACCESS SHARE → PHẢI XẾP HÀNG SAU T2
```

Một `ALTER TABLE` tưởng như tức thì (thêm cột có DEFAULT NULL từ PG11 là metadata-only) vẫn **chặn toàn bộ traffic** vì nó đứng chờ một transaction dài phía trước. Đây là sự cố production rất phổ biến và hoàn toàn bất ngờ với người chưa gặp.

Cách phòng:
```sql
SET lock_timeout = '3s';       -- BẮT BUỘC trước mọi DDL trên production
ALTER TABLE ...;
-- fail nhanh còn hơn chặn cả hệ thống; retry sau
```

### 2.5 Latch/mutex contention — tầng thấp nhất

Không do người dùng gây ra trực tiếp, nhưng biểu hiện thành hiệu năng.

**PostgreSQL** — `pg_stat_activity.wait_event_type = 'LWLock'`:

| Wait event | Nguyên nhân thường gặp |
|---|---|
| `WALWrite`, `WALInsert` | Commit rate quá cao |
| `BufferContent` | Nhiều backend tranh cùng một page (hot row/page) |
| `LockManager` | Quá nhiều lock được lấy đồng thời (nhiều partition?) |
| `ProcArray` | Nhiều connection, snapshot taking tốn kém |

**Oracle** — latch có tên và có `v$latch`:

| Latch | Nguyên nhân |
|---|---|
| `library cache` / `cursor: pin S` | Hard parse quá nhiều (không dùng bind variable) |
| `cache buffers chains` | Hot block — nhiều session cùng đọc một block |
| `shared pool` | Shared pool phân mảnh |

`cursor: pin S wait on X` là chỉ báo kinh điển của việc **không dùng bind variable**: mỗi query text khác nhau → hard parse → tranh library cache mutex.

**InnoDB** — `performance_schema.events_waits_summary_global_by_event_name` với prefix `wait/synch/`.

Mô típ chung của mọi giải pháp giảm latch contention: **chia nhỏ tài nguyên chia sẻ** (buffer pool instances, lock partitions, shared pool subpools). Cùng ý tưởng đã gặp ở [`01-02`](01-02-memory-architecture.md).

---

## 3. Observable

**PostgreSQL**
```sql
-- Ai đang chặn ai
SELECT blocked.pid AS blocked_pid, blocked.query AS blocked_query,
       blocking.pid AS blocking_pid, blocking.query AS blocking_query,
       blocked.wait_event_type, blocked.wait_event
FROM   pg_stat_activity blocked
JOIN   pg_stat_activity blocking
       ON blocking.pid = ANY(pg_blocking_pids(blocked.pid))
WHERE  blocked.wait_event_type = 'Lock';

SELECT locktype, relation::regclass, mode, granted, pid
FROM   pg_locks WHERE NOT granted;

-- Bật vĩnh viễn trên production
-- log_lock_waits = on
-- deadlock_timeout = '1s'
```

**InnoDB**
```sql
SHOW ENGINE INNODB STATUS\G     -- LATEST DETECTED DEADLOCK: đọc kỹ lock mode

SELECT * FROM performance_schema.data_locks;        -- thấy rõ RECORD/GAP/NEXT-KEY
SELECT * FROM sys.innodb_lock_waits;                -- ai chặn ai, dạng dễ đọc

SHOW GLOBAL STATUS LIKE 'Innodb_row_lock%';
```
Trong output deadlock, `lock_mode X locks gap before rec` chính là gap lock — nếu thấy nó thường xuyên, cân nhắc chuyển sang RC.

**Oracle**
```sql
SELECT s.sid, s.blocking_session, s.event, s.seconds_in_wait,
       s.row_wait_obj#, o.object_name
FROM   v$session s LEFT JOIN dba_objects o ON o.object_id = s.row_wait_obj#
WHERE  s.blocking_session IS NOT NULL;

SELECT * FROM v$latch ORDER BY sleeps DESC FETCH FIRST 15 ROWS ONLY;

-- ASH: xem lịch sử, không chỉ hiện tại
SELECT event, count(*) FROM v$active_session_history
WHERE  sample_time > sysdate - 1/24 GROUP BY event ORDER BY 2 DESC;
```

---

## 4. Trade-off

| Cách lưu row lock | Được | Mất |
|---|---|---|
| Trong tuple (PG) | Không tốn RAM, không escalation, đơn giản | Khoá = ghi = sinh WAL; cần multixact cho shared lock |
| Lock manager (InnoDB) | Không đụng page, hỗ trợ gap lock, lock mode phong phú | Tốn RAM theo số row khoá; gap lock gây deadlock bất ngờ |
| ITL trong block (Oracle) | Không tốn RAM ngoài, không escalation | Số slot có hạn → chờ ITL; cần tune `INITRANS` |
| Deadlock detect liên tục (InnoDB) | Phát hiện tức thì | Chi phí dò graph ở concurrency cao |
| Deadlock detect sau timeout (PG) | Rẻ khi hiếm deadlock | Mất ≥ 1s mới phát hiện |
| Transactional DDL (PG) | Migration an toàn, rollback được | Lock queue có thể chặn toàn hệ thống |

---

## 5. Best practices

- **`SET lock_timeout` trước mọi DDL trên PostgreSQL production.** Đây là lời khuyên có tỉ lệ lợi ích/chi phí cao nhất trong file này.
- **Khoá theo thứ tự nhất quán** trong toàn bộ codebase (ví dụ: luôn theo thứ tự tăng dần của id). Phần lớn deadlock biến mất chỉ nhờ quy ước này.
- **Đảm bảo mọi `WHERE` của `UPDATE`/`DELETE` đều có index** trên InnoDB. Không có index = next-key lock trên toàn bảng.
- **Cân nhắc `READ COMMITTED` trên MySQL production** nếu gặp gap-lock deadlock. Mất phantom protection ở mức ghi, nhưng phần lớn ứng dụng không dựa vào nó.
- Bật `log_lock_waits` (PG), `innodb_print_all_deadlocks` (MySQL). Không có log thì deadlock không tái hiện được.
- Giữ transaction ngắn. Lặp lại lần thứ ba trong bộ tài liệu này, vì nó là biện pháp hiệu quả nhất cho cả ba trục MVCC/locking/durability.
- Với Oracle concurrency cao trên bảng nhỏ: tăng `INITRANS` để tránh ITL wait.
- **Luôn có retry logic cho deadlock ở tầng app.** Deadlock là bình thường trong hệ thống đồng thời, không phải bug. Xử lý nó là trách nhiệm của app.

---

## 6. Lỗi thường gặp trong production

**6.1 `ALTER TABLE` chặn cả hệ thống**
Không phải vì DDL chậm, mà vì nó xếp hàng sau một transaction dài và mọi query mới xếp hàng sau nó. Không có `lock_timeout` → outage. Cách kiểm tra trước: xem `pg_stat_activity` có transaction nào chạy lâu trên bảng đó không.

**6.2 Deadlock trên InnoDB không có row chung**
Gap lock. Nhìn `SHOW ENGINE INNODB STATUS` phần `LATEST DETECTED DEADLOCK`, tìm chữ `gap`. Nếu có, đó là câu trả lời.

**6.3 `UPDATE ... WHERE non_indexed_column = ?`**
Khoá toàn bảng trên InnoDB (mọi row bị quét đều bị next-key lock). Chạy tốt ở dev với 100 row, sập ở production với 10 triệu.

**6.4 Retry deadlock ngay lập tức không có backoff**
Hai transaction cùng bị abort, cùng retry ngay, va nhau lần nữa. Cần exponential backoff **có jitter**.

**6.5 Nhầm latch contention với lock contention**
"Query chờ" — nhưng `LWLock:BufferContent` (hot page, cần thiết kế lại phân bố dữ liệu) và `Lock:transactionid` (xung đột nghiệp vụ, cần sửa thứ tự khoá) đòi hỏi hai hành động hoàn toàn khác nhau. Luôn nhìn `wait_event_type` trước `wait_event`.

**6.6 `SELECT ... FOR UPDATE` trên PostgreSQL với read replica**
`FOR UPDATE` là thao tác ghi → không chạy được trên standby. Code hoạt động ở primary, fail khi định tuyến sang replica.

**6.7 Không dùng bind variable trên Oracle**
Mỗi query text khác nhau → hard parse → `library cache` latch/mutex contention. Ở tải cao, CPU dành cho parse vượt CPU dành cho thực thi. Trong Java, dùng `PreparedStatement` với tham số, không nối chuỗi.

---

## 7. Câu hỏi Senior/Architect

1. Vì sao PostgreSQL không bao giờ lock escalation còn các engine dùng lock manager thì phải lo vấn đề đó? Truy về nơi lưu row lock.
2. `SELECT FOR UPDATE` trên PostgreSQL sinh ra WAL. Giải thích cơ chế và ba hệ quả vận hành.
3. Gap lock ngăn phantom ở mức ghi. Vì sao PostgreSQL không cần nó ở `REPEATABLE READ`? Cơ chế thay thế là gì và nó đủ mạnh không?
4. InnoDB dò deadlock graph liên tục, PostgreSQL chỉ dò sau 1 giây. Phân tích đánh đổi và chỉ ra workload nào phù hợp với cách nào.
5. Transactional DDL là lợi thế của PostgreSQL nhưng cũng tạo lock queue. Thiết kế quy trình migration an toàn cho bảng 500 triệu row đang có traffic.
6. `enq: TX - allocate ITL entry` xuất hiện trên bảng nhỏ nhưng ghi nhiều. Giải thích cơ chế đầy đủ và ba cách sửa, xếp theo mức độ xâm lấn.
7. Phân biệt latch, lightweight lock và transactional lock bằng ba tiêu chí: cái gì được bảo vệ, giữ bao lâu, và ai chịu trách nhiệm tránh deadlock. Vì sao không thể gộp làm một tầng?
8. Hệ thống có deadlock rate tăng gấp 10 sau khi thêm một index. Đưa ra ít nhất hai cơ chế có thể gây ra điều này.
