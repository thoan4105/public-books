# 01-05 — Trục 6: Locking & concurrency primitives

> MVCC loại bỏ xung đột read-write, nhưng xung đột **write-write** vẫn phải giải quyết bằng khoá. Trục này quyết định nơi lưu row lock, và từ đó quyết định bạn sẽ gặp loại deadlock nào.

!!! info "Phiên bản"
    Đã rà lại theo tài liệu PostgreSQL 19 ngày 2026-12-28. PG19 bật `log_lock_waits` sẵn, thêm `pg_stat_lock`, và mở rộng không gian thành viên multixact lên 64 bit. Số đo lấy từ `labs/database/08-khoa.sh`.

---

## 1. Khái niệm

Ba **tầng** đồng bộ khác nhau, hay bị gộp làm một:

| Tầng | Bảo vệ | Thời gian giữ | Có phát hiện deadlock | Tên gọi |
|---|---|---|---|---|
| **Latch / mutex** | Cấu trúc dữ liệu trong RAM (buffer header, B-tree page) | ~ns–µs | Không (tránh bằng thứ tự cố định) | PG: LWLock; InnoDB: mutex/rw-lock; Oracle: latch/mutex |
| **Object lock** | Đối tượng logic (bảng, schema) | Cả transaction | Có | PG: heavyweight lock; Oracle: enqueue (TM) |
| **Row lock** | Một row cụ thể | Cả transaction | Có | PG: `xmax`; InnoDB: lock manager; Oracle: ITL |

Nhầm lẫn giữa ba tầng là nguồn của nhiều chẩn đoán sai. Chờ khóa nội dung page (latch; `LWLock:BufferContent` trước PG19, `Buffer:BufferExclusive`/`BufferShared` từ PG19) và `Lock:transactionid` (row lock) là hai vấn đề hoàn toàn khác nhau dù cả hai đều hiện ra là "wait".

Lý do phải tách tầng: latch phải **cực rẻ** (được lấy hàng triệu lần/giây), nên không thể có graph phát hiện deadlock. Đổi lại, code phải đảm bảo thứ tự lấy latch nhất quán — deadlock ở tầng latch là **bug của engine**, không phải vấn đề của người dùng.

---

## 2. Cơ chế

### 2.1 Row lock: ba cách lưu hoàn toàn khác nhau

**PostgreSQL — lock nằm trong tuple**

Khoá một row = ghi XID của mình vào `t_xmax` của tuple, cộng cờ trong `t_infomask` để phân biệt lock mode.

Hệ quả:

- **Không có lock table** cho row lock → không tốn bộ nhớ → **không bao giờ lock escalation**. Khoá 10 triệu row cũng như khoá 1 row về mặt bộ nhớ.
- Đổi lại, khoá một row = **ghi vào page** → page dirty → sinh WAL. `SELECT FOR UPDATE` là thao tác ghi.
- Nhiều transaction cùng khoá share một row cần cấu trúc phụ: **multixact**. Đây là nguồn của sự cố riêng: multixact cũng có wraparound và cũng cần freeze (case ở §7). Khóa ngoại dùng nó thường xuyên: mỗi `INSERT` vào bảng con khóa share dòng cha.

**InnoDB — lock manager in-memory**

Cấu trúc lock riêng trong bộ nhớ, hash theo (space_id, page_no, heap_no).

Hệ quả:

- Khoá không đụng vào page → không sinh redo cho việc khoá.
- Tốn bộ nhớ, nhưng thông tin khoá được lưu gọn nên theo tài liệu MySQL thì InnoDB cũng không cần lock escalation. Cái giá thật của `UPDATE` không có `WHERE` phù hợp là nó khoá gần như cả bảng.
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
| PostgreSQL | Sau `deadlock_timeout` (1s), dựng wait-for graph, tìm chu trình | `deadlock_timeout`; `log_lock_waits` (bật sẵn từ PG19) |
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

Một `ALTER TABLE` tưởng như tức thì (thêm cột không có `DEFAULT` luôn chỉ đổi metadata; từ PG11 thêm cột với `DEFAULT` là giá trị cố định cũng vậy) vẫn **chặn toàn bộ traffic** vì nó đứng chờ một transaction dài phía trước. Trong lab, một `SELECT` theo khóa chính phải chờ 3,6 giây chỉ vì một `ALTER TABLE` đang đứng đợi một transaction đọc. Với `lock_timeout = 1s`, `ALTER` bỏ cuộc và `SELECT` chỉ mất khoảng 1 giây.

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
| `BufferContent` (PG19: nhóm `Buffer`, `BufferShared`/`BufferShareExclusive`/`BufferExclusive`) | Nhiều backend tranh cùng một page (hot row/page) |
| `LockManager` | Quá nhiều lock vượt fast-path: nhiều partition hoặc nhiều index. Case GitLab 2023 ở [02-02](../02-index/02-02-chon-index.md) |
| `MultiXactMemberSLRU`, `MultiXactOffsetSLRU` | Nhiều transaction cùng khóa share một dòng, thường do khóa ngoại |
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

-- PG19: thống kê chờ khóa tích lũy theo loại
SELECT * FROM pg_stat_lock;

-- PG19: không gian multixact đang dùng
SELECT *, pg_size_pretty(members_size) FROM pg_get_multixact_stats();

-- Trước PG19 phải tự bật: log_lock_waits = on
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
| Lock manager (InnoDB) | Không đụng page, hỗ trợ gap lock, lock mode phong phú | Tốn RAM cho khoá; gap lock gây deadlock bất ngờ |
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
- Giữ `log_lock_waits` bật (PG; mặc định từ PG19), `innodb_print_all_deadlocks` (MySQL). Không có log thì deadlock không tái hiện được.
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
"Query chờ" — nhưng chờ khóa nội dung page (hot page, cần thiết kế lại phân bố dữ liệu) và `Lock:transactionid` (xung đột nghiệp vụ, cần sửa thứ tự khoá) đòi hỏi hai hành động hoàn toàn khác nhau. Luôn nhìn `wait_event_type` trước `wait_event`.

**6.6 `SELECT ... FOR UPDATE` trên PostgreSQL với read replica**
`FOR UPDATE` là thao tác ghi → không chạy được trên standby. Code hoạt động ở primary, fail khi định tuyến sang replica.

**6.7 Không dùng bind variable trên Oracle**
Mỗi query text khác nhau → hard parse → `library cache` latch/mutex contention. Ở tải cao, CPU dành cho parse vượt CPU dành cho thực thi. Trong Java, dùng `PreparedStatement` với tham số, không nối chuỗi.

---

## 7. Case production

### Metronome, 10–17/05/2025: bốn lần ngừng ghi vì khóa ngoại

**Bối cảnh.** Metronome làm hệ thống tính cước (nay thuộc Stripe). Họ chạy Aurora PostgreSQL 13.18, hơn 30 TB. Từ tháng 4 họ chuyển bảng hóa đơn gần 10 TB sang bảng phân vùng: ghi song song hai nơi, và một job backfill chạy nền. Ngày 7/5 họ triển khai bản backfill nhanh hơn.

**Triệu chứng.** Trong một tuần, bốn lần mọi lệnh ghi từ API và UI bị lỗi, mỗi lần hơn một giờ. Dashboard cho thấy mức dùng multixact ID **dưới 50%** ngưỡng, nên họ tin là còn nhiều chỗ và cho backfill chạy tiếp sau lần đầu.

**Cơ chế.** Mỗi `INSERT` vào bảng con khóa share dòng cha mà khóa ngoại trỏ tới. Nhiều transaction cùng khóa một dòng thì PostgreSQL ghi danh sách đó thành một multixact. Multixact **không sửa được**: thêm một thành viên là phải tạo danh sách mới chép lại toàn bộ. Vì vậy n transaction cùng khóa một dòng tạo ra số thành viên theo bậc hai.

Danh sách thành viên nằm trong một không gian riêng, tối đa khoảng 4 tỷ mục ở phiên bản đó. Thứ cạn là không gian này, không phải bộ đếm ID mà họ theo dõi, và PostgreSQL khi ấy không có chỉ số cho nó.

Lab tái hiện ở mức nhỏ: 8 `INSERT` đồng thời trỏ tới cùng một dòng cha tạo 7 multixact với **35** thành viên (2 + 3 + … + 8).

**Cách xử lý.**

- Lần đầu họ failover, vô tình khiến VACUUM phải chạy lại từ đầu.
- Lần hai họ dừng job **sinh** việc backfill mà quên dừng consumer. Hàng đợi còn dài vẫn tiếp tục ghi, và gây ra lần ba, lần tư.
- Cách cứu nhanh là hủy VACUUM đang chạy và chạy lại, bỏ qua index: chỉ xử lý file dữ liệu nên nhanh hơn nhiều.
- Về lâu dài: thêm giám sát cho không gian thành viên, sửa cách backfill và tham số.

**Áp vào hệ thống của bạn.**

- PG19 đã mở rộng không gian này lên 64 bit và có `pg_get_multixact_stats()`. Từ PG18 trở xuống, giới hạn vẫn còn: theo dõi dung lượng thư mục `pg_multixact/members`.
- Tìm dòng cha "nóng": bảng cấu hình, tenant, trạng thái, được hàng loạt dòng con trỏ tới. Backfill song song vào bảng con là tình huống nguy hiểm nhất.
- Trong backfill, gom nhiều dòng cùng cha vào một transaction thay vì nhiều transaction song song.
- Viết sẵn trong runbook cách dừng **cả producer lẫn consumer** của job nền.
- Câu lệnh cứu nguy: `VACUUM (INDEX_CLEANUP OFF, TRUNCATE OFF) ten_bang;`

**Giới hạn.** Cần bảng rất lớn và ghi song song kéo dài. Quy trình khôi phục trên Aurora có thể khác PostgreSQL tự vận hành.

---

## 8. Câu hỏi Senior/Architect

1. Vì sao PostgreSQL không bao giờ lock escalation trong khi SQL Server thì có? Truy về nơi lưu row lock.
2. `SELECT FOR UPDATE` trên PostgreSQL sinh ra WAL. Giải thích cơ chế và ba hệ quả vận hành.
3. Gap lock ngăn phantom ở mức ghi. Vì sao PostgreSQL không cần nó ở `REPEATABLE READ`? Cơ chế thay thế là gì và nó đủ mạnh không?
4. InnoDB dò deadlock graph liên tục, PostgreSQL chỉ dò sau 1 giây. Phân tích đánh đổi và chỉ ra workload nào phù hợp với cách nào.
5. Transactional DDL là lợi thế của PostgreSQL nhưng cũng tạo lock queue. Thiết kế quy trình migration an toàn cho bảng 500 triệu row đang có traffic.
6. `enq: TX - allocate ITL entry` xuất hiện trên bảng nhỏ nhưng ghi nhiều. Giải thích cơ chế đầy đủ và ba cách sửa, xếp theo mức độ xâm lấn.
7. Phân biệt latch, lightweight lock và transactional lock bằng ba tiêu chí: cái gì được bảo vệ, giữ bao lâu, và ai chịu trách nhiệm tránh deadlock. Vì sao không thể gộp làm một tầng?
8. Hệ thống có deadlock rate tăng gấp 10 sau khi thêm một index. Đưa ra ít nhất hai cơ chế có thể gây ra điều này.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Metronome, [Root Cause Analysis: PostgreSQL MultiXact member exhaustion incidents](https://metronome.com/blog/root-cause-analysis-postgresql-multixact-member-exhaustion-incidents-may-2025) (20/05/2025)
- PostgreSQL 19, [Explicit Locking](https://www.postgresql.org/docs/19/explicit-locking.html), [Multixacts and Wraparound](https://www.postgresql.org/docs/19/routine-vacuuming.html), [ALTER TABLE](https://www.postgresql.org/docs/19/sql-altertable.html), [Release Notes 19](https://www.postgresql.org/docs/19/release-19.html)
- MySQL 8.4, [InnoDB Transaction Model](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/innodb-transaction-model.html), [InnoDB Locking](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/innodb-locking.html)
