# 01-01 — Trục 1: Process / thread & connection model

> Quyết định "một connection ánh xạ thành cái gì" là quyết định *đầu tiên* mà mỗi engine phải đưa ra, và nó lan toả tới sizing, cache plan, isolation lỗi, và cả cách bạn cấu hình HikariCP.

---

## 1. Khái niệm

Ba câu trả lời:

| Engine | Đơn vị | Cách tạo |
|---|---|---|
| PostgreSQL | **Process** riêng cho mỗi connection | `fork()` từ postmaster |
| InnoDB/MariaDB | **Thread** trong một process | `pthread_create`, hoặc lấy từ thread pool |
| Oracle | **Process** (dedicated server) hoặc chia sẻ (shared server / DRCP), hoặc thread (`THREADED_EXECUTION`) | `fork()+exec()` hoặc lấy từ pool có sẵn |

Điểm cần chú ý ngay: PostgreSQL dùng `fork()` thuần (con thừa hưởng address space copy-on-write của postmaster). Oracle dùng `fork()+exec()` trên Unix — process con nạp lại binary, không thừa hưởng gì → chi phí tạo cao hơn, nhưng cách ly hoàn toàn.

---

## 2. Cơ chế

### 2.1 Process model (PostgreSQL) — hệ quả dây chuyền

```
postmaster (listener)
   ├── fork() → backend process cho connection 1
   ├── fork() → backend process cho connection 2
   ├── background writer
   ├── checkpointer
   ├── WAL writer
   ├── autovacuum launcher → autovacuum worker (fork thêm)
   └── stats collector / logical replication launcher
```

Suy ra một loạt tính chất, tất cả đều từ một gốc "process không chia sẻ address space":

1. **Muốn chia sẻ gì phải đặt tường minh vào shared memory.** Đó là lý do `shared_buffers` là một vùng POSIX shared memory được cấp phát lúc khởi động và **không thể thay đổi khi đang chạy** — đổi nó cần restart. InnoDB có thể resize buffer pool online vì mọi thread ở chung address space.

2. **Plan cache không chia sẻ được giữa connection.** Mỗi backend parse lại. Đây là lý do PostgreSQL không có khái niệm "soft parse" như Oracle, và cũng là lý do nó không có library cache contention.

3. **Chi phí tạo connection cao.** `fork()` + khởi tạo catalog cache + relcache của backend mới ≈ 1–5 ms và vài MB RSS. Với app mở/đóng connection mỗi request, đây là chi phí thống trị.

4. **Cách ly lỗi tốt.** Backend segfault → postmaster phát hiện, kill toàn bộ backend khác và recovery. Nghe có vẻ tệ, nhưng đảm bảo không có backend nào tiếp tục chạy trên shared memory có thể đã hỏng. Đây là lựa chọn *an toàn trước hết*.

5. **Mỗi backend tốn memory riêng**: `work_mem` × số node cần sort/hash × số backend. Đây là công thức bị hiểu sai nhiều nhất — `work_mem` **không phải** giới hạn cho mỗi connection mà cho **mỗi operation** trong plan. Một query với 3 Hash Join và 2 Sort có thể dùng 5 × `work_mem`.

```
Worst case RAM = shared_buffers + (max_connections × work_mem × avg_nodes) + maintenance_work_mem × autovacuum_max_workers
```

Đặt `max_connections = 1000` và `work_mem = 64MB` là công thức OOM.

### 2.2 Thread model (InnoDB/MariaDB)

```
mysqld (một process)
   ├── thread cho connection 1
   ├── thread cho connection 2
   ├── page cleaner threads
   ├── purge threads
   └── io threads
```

Tính chất:

- Tạo thread rẻ hơn fork ~10×; thread pool của MariaDB còn rẻ hơn nữa (tái sử dụng).
- Chia sẻ memory tự nhiên → buffer pool resize online được.
- **Một thread crash kéo cả server.** Không có cách ly.
- Context switch nhẹ hơn (không đổi page table), nhưng vẫn tốn: ở mức vài nghìn thread active, scheduler overhead trở thành nút cổ chai.

**MariaDB thread pool** giải bài toán "nhiều connection nhưng ít đồng thời": N connection ánh xạ vào M worker thread (M ≈ số core). Connection nào đang chờ IO thì nhả thread. Đây là mô hình mà PostgreSQL *không* có sẵn — nên phải dùng pooler bên ngoài (PgBouncer).

### 2.3 Oracle — bốn mô hình, và trục thật sự là "UGA nằm ở đâu"

Đây là phần tinh tế nhất của trục này. Oracle tách bộ nhớ session thành:

- **PGA** (Process Global Area): riêng của mỗi server process — sort area, hash area, stack.
- **UGA** (User Global Area): trạng thái *session* — session variable, cursor state, package state.
- **CGA** (Call Global Area): sống trong phạm vi một lời gọi.

Bốn mô hình khác nhau ở chỗ đặt UGA:

| Mô hình | Server process | UGA nằm ở | Phù hợp |
|---|---|---|---|
| **Dedicated server** | 1 process / session | Trong PGA | OLTP có ít connection, session dài, cần hiệu năng cao nhất |
| **Shared server** (MTS) | Pool process dùng chung qua dispatcher | Trong **SGA** (large pool) | Rất nhiều session phần lớn idle |
| **DRCP** | Pool process, session "checkin/checkout" | Trong SGA, nhưng session state được giải phóng giữa các lần dùng | App có connection pool riêng (web/microservice) |
| **Threaded execution** | Thread thay vì process | Trong process chung | Giảm số process trên hệ thống lớn |

**Vì sao đây là trục quan trọng**: câu hỏi "database chịu được bao nhiêu connection" không có câu trả lời chung — nó phụ thuộc *state của session nằm ở đâu và tốn bao nhiêu*.

- Oracle shared server có thể giữ hàng chục nghìn session vì mỗi session chỉ tốn UGA trong SGA, không tốn một process.
- PostgreSQL không thể, vì mỗi session **là** một process với memory riêng.

DRCP là câu trả lời hiện đại nhất và về ý tưởng rất giống PgBouncer ở chế độ transaction pooling — nhưng nằm *trong* database, nên hiểu được session state và giải phóng đúng lúc.

### 2.4 Vì sao PostgreSQL bắt buộc phải có connection pool

Không phải vì "connection tốn RAM" (dù đúng). Lý do sâu hơn: **throughput không tăng theo số connection sau một ngưỡng, mà giảm.**

Little's Law:
```
L = λ × W

L  = số request đang xử lý đồng thời (≈ số connection active)
λ  = throughput (req/s)
W  = thời gian xử lý trung bình (s)
```

Đảo lại: `λ = L / W`. Nghe như tăng `L` thì tăng `λ`. Nhưng khi `L` vượt quá số tài nguyên vật lý (core CPU, IO queue depth), `W` bắt đầu **tăng tuyến tính theo L** vì phải xếp hàng → `λ` đứng yên, rồi giảm vì overhead context switch, lock contention, cache thrashing.

Công thức sizing thực dụng (từ PostgreSQL wiki, xuất phát từ mô hình trên):
```
connections = ((core_count × 2) + effective_spindle_count)
```
Với server 16 core + NVMe: khoảng 32–40. Không phải 200.

**Đây là con số làm nhiều người không tin.** Cách thuyết phục: chạy `pgbench` với `-c` tăng dần và vẽ đồ thị TPS. Nó sẽ tăng, đạt đỉnh ở khoảng 2–3× số core, rồi đi ngang và giảm. Số liệu tự nói.

Cấu hình HikariCP tương ứng:
```
maximumPoolSize   = 20        # KHÔNG phải 100
minimumIdle       = 20        # bằng max: tránh churn
connectionTimeout = 3000      # fail nhanh còn hơn xếp hàng vô hạn
maxLifetime       = 1800000   # < wait_timeout của DB
```

`maximumPoolSize` lớn không làm hệ thống nhanh hơn — nó chỉ dời hàng đợi từ app pool xuống database, nơi việc xếp hàng đắt hơn nhiều.

### 2.5 PgBouncer — ba chế độ và cái bẫy

| Chế độ | Server connection được nhả khi | Dùng được |
|---|---|---|
| `session` | Client ngắt kết nối | Không giải quyết gì; chỉ tránh chi phí fork |
| `transaction` | Transaction kết thúc | **Chế độ thực dụng nhất** |
| `statement` | Statement kết thúc | Không dùng được với transaction nhiều câu |

Cái bẫy của transaction pooling: **mọi thứ gắn với session bị vỡ**, vì transaction kế tiếp có thể rơi vào server connection khác.

Bị vỡ: `SET` ở cấp session, temporary table, advisory lock cấp session, prepared statement (server-side), `LISTEN`/`NOTIFY`, sequence `currval()`.

Với pgjdbc, điều này nghĩa là phải tắt server-side prepare:
```
prepareThreshold=0
```
Không tắt → lỗi `prepared statement "S_1" does not exist` xuất hiện ngẫu nhiên dưới tải. Đây là một trong những sự cố khó chẩn đoán nhất khi đưa PgBouncer vào hệ thống đang chạy.

---

## 3. Observable

**PostgreSQL**
```sql
SELECT state, wait_event_type, wait_event, count(*)
FROM   pg_stat_activity GROUP BY 1,2,3 ORDER BY 4 DESC;

-- Số connection thực sự ACTIVE mới là con số cần quan tâm.
-- 500 connection với 495 idle không phải là tải; 40 connection active thì có thể là.

SELECT count(*) FILTER (WHERE state='active')   AS active,
       count(*) FILTER (WHERE state='idle in transaction') AS idle_in_tx,
       count(*) AS total
FROM   pg_stat_activity;
```
`idle in transaction` cao là tín hiệu đỏ: transaction đang mở mà không làm gì → giữ snapshot → chặn VACUUM.

```sql
-- Đặt lưới an toàn
ALTER SYSTEM SET idle_in_transaction_session_timeout = '30s';
```

**MariaDB**
```sql
SHOW GLOBAL STATUS LIKE 'Threads_%';       -- connected / running / created
SHOW GLOBAL STATUS LIKE 'Aborted_%';
SELECT * FROM performance_schema.threads WHERE PROCESSLIST_STATE IS NOT NULL;
```
`Threads_created` tăng liên tục = thread cache quá nhỏ hoặc app không dùng pool.

**Oracle**
```sql
SELECT s.status, s.type, count(*) FROM v$session s GROUP BY 1,2;

SELECT name, value FROM v$pgastat WHERE name LIKE '%PGA%';

-- Xác định đang chạy mô hình nào
SELECT server, count(*) FROM v$session GROUP BY server;
-- DEDICATED / SHARED / POOLED / NONE
```

---

## 4. Trade-off

| Mô hình | Được | Mất |
|---|---|---|
| Process (PG) | Cách ly lỗi, ổn định, đơn giản về đúng đắn | Connection đắt, không share plan cache, shared memory cố định |
| Thread (InnoDB) | Connection rẻ, resize online, context switch nhẹ | Một crash kéo cả server; không cách ly memory |
| Dedicated (Oracle) | Hiệu năng cao nhất mỗi session | Không scale số connection |
| Shared server (Oracle) | Hàng chục nghìn session idle | Overhead dispatcher; không dùng cho session dài/nặng |
| DRCP | Kết hợp tốt nhất cho microservice | Cấu hình phức tạp; cần app hiểu mô hình |
| PgBouncer transaction mode | Giải quyết được cho PG | Vỡ mọi thứ gắn với session |

---

## 5. Best practices

- Size pool bằng **Little's Law + đo thực tế**, không bằng cảm tính. Bắt đầu từ `2 × core` rồi đo TPS khi tăng dần.
- `maximumPoolSize == minimumIdle` trong HikariCP với DB có chi phí kết nối cao. Pool co giãn tạo churn vô ích.
- `maxLifetime` của pool phải **nhỏ hơn** timeout phía DB (`wait_timeout`, `idle_session_timeout`), nếu không pool sẽ đưa ra connection đã chết.
- Đặt `idle_in_transaction_session_timeout` trên PostgreSQL. Đây là lưới an toàn quan trọng nhất chống lại lỗi tầng app.
- Với PostgreSQL + PgBouncer transaction mode: `prepareThreshold=0` trong JDBC URL, và kiểm tra lại mọi chỗ dùng temp table / advisory lock.
- Xem `Threads_running` (MariaDB) và `state='active'` (PG) như chỉ số tải thật; `Threads_connected` chỉ là số ghế đã đặt.

---

## 6. Lỗi thường gặp trong production

**6.1 `max_connections = 1000` để "chịu tải"**
Không tăng throughput. Tăng thời gian chờ, tăng nguy cơ OOM (vì `work_mem` nhân lên), tăng context switch. Ở mức 1000 connection active trên 16 core, thời gian CPU dành cho scheduling có thể vượt thời gian làm việc thật.

**6.2 Không có pool, mở connection mỗi request**
Trên PostgreSQL mỗi lần là một `fork()`. Ở 500 req/s, đó là 500 fork/s — nhìn thấy rõ trong CPU system time.

**6.3 `idle in transaction` do gọi HTTP trong `@Transactional`**
```java
@Transactional
public void x() {
    repo.load();
    httpClient.call();   // 2 giây
    repo.save();
}
```
Transaction sống 2 giây, giữ snapshot 2 giây. Nhân với 100 request đồng thời → VACUUM đứng, bloat tăng. Nguyên tắc: **không bao giờ gọi mạng bên trong transaction.**

**6.4 Bật PgBouncer transaction mode mà không tắt server-side prepare**
Lỗi `prepared statement does not exist` xuất hiện ngẫu nhiên, tỉ lệ tăng theo tải, không tái hiện được ở staging (vì staging ít connection nên hay trúng lại đúng server connection cũ).

**6.5 `maxLifetime` lớn hơn `wait_timeout` của DB**
DB đóng connection, pool không biết, ứng dụng nhận `Connection reset` không đều đặn. Quy tắc: `maxLifetime` ≤ `wait_timeout` − 30s.

**6.6 Đặt `work_mem` cao toàn cục để một report chạy nhanh**
`work_mem = 256MB` × 200 connection × 3 node = 150 GB tiềm năng. Đúng cách: `SET LOCAL work_mem` trong transaction của riêng report đó.

---

## 7. Câu hỏi Senior/Architect

1. Vì sao PostgreSQL không thể resize `shared_buffers` khi đang chạy còn InnoDB thì được? Truy về quyết định process vs thread.
2. Dùng Little's Law chứng minh vì sao tăng pool size quá ngưỡng làm giảm throughput. Ngưỡng đó phụ thuộc những đại lượng nào?
3. Oracle shared server giữ được 10.000 session còn PostgreSQL thì không. Khác biệt cốt lõi nằm ở đâu — không phải "vì process nặng hơn thread", mà sâu hơn thế.
4. DRCP và PgBouncer transaction mode giống nhau về ý tưởng. Liệt kê ba việc DRCP làm được mà PgBouncer không, và vì sao.
5. Thiết kế cấu hình pool cho: 12 microservice instance, mỗi cái phục vụ 300 req/s, query trung bình 8ms, DB 32 core. Trình bày cách tính, không đưa số không giải thích.
6. Vì sao `work_mem` là per-operation chứ không per-connection? Hệ quả với sizing RAM và cách phòng ngừa an toàn.
7. Một backend PostgreSQL segfault khiến cả cluster restart. Đây là bug hay là thiết kế có chủ đích? Biện luận cả hai phía.
