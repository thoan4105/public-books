# 01-02 — Trục 2: Memory architecture

> Buffer pool tồn tại vì disk chậm hơn RAM 10⁴ lần ([`00-01`](../00-nen-tang/00-01-storage-io-reality.md)). Nhưng *cách* ba engine quản lý nó khác nhau ở một điểm nền tảng: **có bypass OS page cache hay không**. Mọi khác biệt về sizing đều bắt nguồn từ đó.

!!! info "Phiên bản"
    Đã rà lại theo tài liệu PostgreSQL 19 ngày 2026-12-28. PG18 thêm I/O bất đồng bộ; PG19 đổi cách cấu hình IO worker.

---

## 1. Khái niệm

| Engine | Cache chính | Quan hệ với OS page cache | Thay đổi khi chạy |
|---|---|---|---|
| PostgreSQL | `shared_buffers` | **Cố ý dựa vào** OS cache như tầng thứ hai | Không (cần restart) |
| InnoDB | Buffer pool | **Bypass** bằng `O_DIRECT` | Có (online resize) |
| Oracle | Buffer cache (trong SGA) | Thường bypass (ASM / direct IO) | Có (ASMM/AMM tự điều chỉnh) |

Đây là quyết định gốc. Nó giải thích vì sao "75% RAM cho buffer pool" là đúng với MySQL và sai với PostgreSQL.

---

## 2. Cơ chế

### 2.1 Vì sao PostgreSQL chọn double buffering

Nghe như một khuyết điểm, nhưng là lựa chọn có chủ đích:

- PostgreSQL ra đời trong thời kỳ mà OS page cache đã rất tốt, và triết lý là "không viết lại thứ kernel đã làm tốt".
- Kernel có thông tin toàn hệ thống (memory pressure, các process khác) mà DB không có.
- Đơn giản hoá code: không cần tự quản lý readahead, không cần tự lo direct IO alignment.

Cái giá:

1. **Một page có thể tồn tại 2 bản trong RAM** → RAM hiệu dụng giảm.
2. **Không kiểm soát được eviction ở tầng OS** → kernel có thể đá page nóng ra vì một `pg_dump` vừa quét cả bảng.
3. **Khó ước lượng chính xác cache hit thật** — `pg_stat_database.blks_read` đếm cả những lần thực ra trúng OS cache (rất nhanh) lẫn chạm đĩa thật.

Điểm (3) là lý do khuyến nghị `shared_buffers = 25% RAM`: để lại 75% cho OS cache, nơi vẫn còn phần lớn working set.

Điểm (2) sinh ra `pg_prewarm` (nạp lại cache sau restart) và giải thích vì sao PostgreSQL thường có "cold period" sau restart dài hơn InnoDB.

**Từ PG18: đọc bất đồng bộ.** `io_method` mặc định là `worker`: các tiến trình IO worker đọc trước thay cho backend, dùng cho seq scan, bitmap heap scan và VACUUM. `effective_io_concurrency` mặc định 16. PG19 thay `io_workers` bằng cặp `io_min_workers`/`io_max_workers` (mặc định 2 và 8), tự co giãn theo tải. Dữ liệu vẫn đi qua page cache của OS, nên phần double buffering ở trên không đổi.

### 2.2 Eviction — ba thuật toán, ba mối lo khác nhau

**PostgreSQL: clock sweep**

Không phải LRU thật (LRU cần danh sách liên kết + lock toàn cục → contention). Thay vào đó:

```
Mỗi buffer có usage_count (0..5) và refcount.
Con trỏ "kim đồng hồ" quay vòng qua các buffer:
    nếu refcount > 0        → bỏ qua (đang được dùng)
    nếu usage_count > 0     → usage_count--, đi tiếp
    nếu usage_count == 0    → chọn buffer này để evict
```

Đây là xấp xỉ LRU với chi phí O(1) amortized và **không cần lock toàn cục** — mỗi bước chỉ chạm một buffer. Đánh đổi: kém chính xác hơn LRU, và trong trường hợp xấu (mọi buffer đều nóng) con trỏ phải quay nhiều vòng.

**Ring buffer cho scan lớn**: PostgreSQL phát hiện Seq Scan trên bảng lớn hơn `shared_buffers/4` và dùng một ring 256KB thay vì cả buffer pool → **chống cache pollution**. Cơ chế này rất quan trọng và ít người biết: nó là lý do một `SELECT *` trên bảng 500GB không thổi bay toàn bộ cache.

VACUUM cũng dùng ring riêng, cỡ `vacuum_buffer_usage_limit` (mặc định 2 MB). Tăng giá trị này giúp VACUUM nhanh hơn, đổi lại nó đẩy nhiều page nóng ra khỏi cache hơn.

**InnoDB: LRU với midpoint insertion**

Vấn đề của LRU thuần: một full table scan đưa toàn bộ page mới vào đầu danh sách, đẩy page nóng ra.

Giải pháp:
```
LRU list chia hai phần bởi midpoint (mặc định 5/8 từ đầu):
    [ young sublist (5/8) ][ old sublist (3/8) ]

Page mới đọc → chèn vào MIDPOINT, không phải đầu danh sách.
Chỉ khi page được truy cập LẦN NỮA sau innodb_old_blocks_time (mặc định 1000ms)
mới được thăng lên young sublist.
```

Hiệu quả: full scan đọc mỗi page đúng một lần → page nằm ở old sublist và bị evict nhanh, không đụng vào young sublist. Đây là giải pháp thanh lịch hơn ring buffer của PostgreSQL vì nó tổng quát (không cần phát hiện "đây là scan").

**Oracle: touch count + multiple pools**

Tương tự midpoint nhưng phức tạp hơn, cộng với khả năng chỉ định pool riêng:

- `KEEP` pool — bảng nhỏ nóng, không bao giờ evict
- `RECYCLE` pool — bảng lớn quét một lần, evict ngay
- `DEFAULT` pool

Đây là cách tiếp cận *thủ công có kiểm soát*: DBA tuyên bố ý định thay vì để heuristic đoán. Mạnh nếu dùng đúng, nợ kỹ thuật nếu cấu hình rồi quên.

### 2.3 Memory ngoài buffer pool

Buffer pool không phải tất cả. Ba vùng còn lại và ai chịu trách nhiệm:

| Vùng | PostgreSQL | InnoDB | Oracle |
|---|---|---|---|
| Sort / hash | `work_mem` (per operation!) | `sort_buffer_size`, `join_buffer_size` (per thread) | PGA, quản lý tự động qua `PGA_AGGREGATE_TARGET` |
| Metadata / catalog | Catalog cache + relcache (per backend) | Table definition cache | Dictionary cache trong shared pool |
| Plan / SQL | Không chia sẻ | Không đáng kể | **Library cache** trong shared pool |
| Maintenance | `maintenance_work_mem` | `innodb_sort_buffer_size` | PGA |

**Khác biệt kiến trúc đáng chú ý**: Oracle quản lý PGA bằng một *target tổng* (`PGA_AGGREGATE_TARGET`) và tự phân bổ giữa các session. PostgreSQL cấp phát `work_mem` cho **từng operation** không có trần tổng — đây là lỗ hổng thiết kế thực sự và là nguyên nhân OOM phổ biến nhất.

`hash_mem_multiplier` (có từ PG13, mặc định 2.0 từ PG15) cho phép thao tác hash dùng gấp đôi `work_mem`. Khi tính trần bộ nhớ, nhớ nhân thêm hệ số này. Vẫn không có trần tổng. Cách phòng ngừa duy nhất là kỷ luật: `work_mem` toàn cục thấp + `SET LOCAL work_mem` cho query cần.

### 2.4 Vì sao InnoDB resize được online mà PostgreSQL thì không

Truy về [`01-01`](01-01-process-connection-model.md): PostgreSQL là process model, `shared_buffers` là POSIX shared memory segment cấp phát lúc khởi động, mọi backend map vào cùng địa chỉ. Thay đổi kích thước cần mọi process remap → không làm được an toàn khi đang chạy.

InnoDB là thread model, buffer pool là heap của process duy nhất → cấp phát/giải phóng chunk là thao tác bình thường. `innodb_buffer_pool_size` đổi online, thực hiện theo chunk (`innodb_buffer_pool_chunk_size`).

Đây là ví dụ điển hình cho nguyên tắc của bộ tài liệu này: một tính năng vận hành (online resize) không phải là "engine này chịu khó làm hơn", mà là **hệ quả bắt buộc của quyết định ở trục 1**.

### 2.5 Buffer pool instances / partitioning

Một buffer pool là cấu trúc dữ liệu chia sẻ → mọi truy cập cần latch → contention khi nhiều core.

- InnoDB: `innodb_buffer_pool_instances` chia pool thành N vùng độc lập, hash theo page id. Mỗi vùng có mutex riêng. Với pool > 1GB nên đặt N sao cho mỗi instance ≥ 1GB.
- PostgreSQL: buffer mapping table được phân mảnh sẵn (`NUM_BUFFER_PARTITIONS = 128`), không cấu hình được.
- Oracle: multiple buffer pool + `_db_block_hash_latches` (tham số ẩn).

Ý tưởng chung giống nhau: **giảm contention bằng cách chia nhỏ tài nguyên chia sẻ**. Đây là mô típ lặp lại khắp DB internals (xem thêm partition của lock manager trong [`01-05`](01-05-locking-concurrency.md)).

---

## 3. Observable

**PostgreSQL**
```sql
-- Hit ratio ở tầng shared_buffers (KHÔNG tính OS cache)
SELECT datname,
       blks_hit::float/nullif(blks_hit+blks_read,0) AS hit_ratio
FROM   pg_stat_database WHERE datname = current_database();

-- Cái gì đang chiếm buffer pool
CREATE EXTENSION IF NOT EXISTS pg_buffercache;
SELECT c.relname, count(*) AS buffers,
       pg_size_pretty(count(*) * 8192) AS size
FROM   pg_buffercache b JOIN pg_class c ON b.relfilenode = pg_relation_filenode(c.oid)
GROUP  BY 1 ORDER BY 2 DESC LIMIT 15;
```
> `hit_ratio` thấp không nhất thiết là xấu với PostgreSQL — phần "miss" có thể trúng OS cache. Đối chiếu với `iostat` để biết có chạm đĩa thật không. Đây là điểm mà chỉ số của PostgreSQL kém trực tiếp hơn InnoDB.

**InnoDB**
```sql
SELECT * FROM information_schema.innodb_buffer_pool_stats\G
SHOW ENGINE INNODB STATUS\G   -- mục BUFFER POOL AND MEMORY

-- Cái gì đang chiếm
SELECT object_schema, object_name, count(*) pages
FROM   information_schema.innodb_buffer_page
GROUP  BY 1,2 ORDER BY 3 DESC LIMIT 15;
```
Chỉ số cần theo dõi: `Buffer pool hit rate`, `Pages made young / not young` (nếu `made young` rất cao → midpoint quá gần đầu, hoặc working set không vừa pool).

**Oracle**
```sql
SELECT name, block_size, buffers FROM v$buffer_pool;

SELECT * FROM v$db_cache_advice
WHERE  name = 'DEFAULT' ORDER BY size_for_estimate;
-- Cho biết: nếu tăng cache lên X thì physical read giảm bao nhiêu.
-- Đây là công cụ tốt nhất trong ba engine cho việc sizing.

SELECT * FROM v$pgastat;
SELECT * FROM v$pga_target_advice;
```
`v$db_cache_advice` là thứ PostgreSQL và MySQL không có tương đương: nó *mô phỏng* các kích thước khác nhau và dự báo lợi ích. Sizing bằng dữ liệu thay vì bằng quy tắc ngón tay cái.

---

## 4. Trade-off

| Quyết định | Được | Mất |
|---|---|---|
| Dựa vào OS cache (PG) | Code đơn giản, kernel tự điều tiết theo memory pressure | Double buffering, mất kiểm soát eviction, chỉ số khó đọc |
| `O_DIRECT` (InnoDB) | Kiểm soát hoàn toàn, chỉ số chính xác, không lãng phí RAM | Phải tự làm readahead; sai cấu hình filesystem có thể chậm hơn |
| Clock sweep | O(1), không lock toàn cục | Xấp xỉ thô của LRU |
| Midpoint LRU | Chống scan pollution tổng quát | Thêm tham số phải tune (`old_blocks_pct`, `old_blocks_time`) |
| KEEP/RECYCLE pool (Oracle) | Kiểm soát chính xác theo ý định | Cấu hình thủ công, dễ lỗi thời khi workload đổi |
| `work_mem` per-operation | Query phức tạp được nhiều memory | Không có trần tổng → rủi ro OOM |
| PGA target tổng (Oracle) | An toàn, tự cân bằng | Một session nặng có thể bị bóp |

---

## 5. Best practices

- **PostgreSQL: `shared_buffers` ≈ 25% RAM.** Vượt 40% hiếm khi có lợi vì double buffering. Ngoại lệ: workload hoàn toàn vừa trong RAM và có bằng chứng đo được.
- **InnoDB: `innodb_buffer_pool_size` ≈ 70–80% RAM** trên máy chuyên dụng, vì nó bypass OS cache.
- **`work_mem` toàn cục thấp** (4–16MB), nâng cục bộ bằng `SET LOCAL` cho query cần. Đây là kỷ luật quan trọng nhất về memory trong PostgreSQL.
- Dùng `v$db_cache_advice` / `v$pga_target_advice` để sizing Oracle. Đừng đoán khi có công cụ mô phỏng.
- Sau restart PostgreSQL, cân nhắc `pg_prewarm` cho bảng nóng nếu cold period ảnh hưởng SLA.
- `innodb_buffer_pool_instances` sao cho mỗi instance ≥ 1GB; nhiều instance nhỏ là phản tác dụng.
- Đo `Pages made young` của InnoDB — tăng đột biến là tín hiệu sớm của working set vượt pool.

---

## 6. Lỗi thường gặp trong production

**6.1 `shared_buffers = 75% RAM`**
Copy từ hướng dẫn MySQL. Kết quả: mỗi page hai bản, RAM hiệu dụng giảm, và OS thiếu memory cho page cache lẫn cho `work_mem` của các backend → swap hoặc OOM killer.

**6.2 OOM do `work_mem`**
`work_mem = 128MB`, 100 connection, query có 4 hash node, `hash_mem_multiplier = 2` → tiềm năng 100 GB. Máy 32GB. OOM killer chỉ cần giết **một** backend là postmaster ngắt mọi kết nối còn lại và chạy recovery.

**6.3 `pg_dump` làm chậm production**
Ít gặp hơn nhờ ring buffer, nhưng vẫn xảy ra ở tầng **OS page cache** — kernel không có ring buffer, nên `pg_dump` thổi bay OS cache. Triệu chứng: sau backup, hit ratio giảm hàng giờ.

**6.4 Tăng buffer pool nhưng không cải thiện**
Nếu bottleneck là CPU hoặc lock contention thì thêm cache vô ích. Kiểm tra `v$db_cache_advice` (Oracle) hoặc so `blks_read` với `iostat` (PG) trước khi mua RAM.

**6.5 Không tính memory của process khác**
Trên máy chạy cả app và DB, hoặc container có `memory.limit`, việc tính toán trên tổng RAM vật lý là sai. Trong Kubernetes, `shared_buffers` phải tính theo **limit của container**, và cgroup OOM sẽ giết process mà không có cảnh báo dần dần như swap.

**6.6 Hit ratio 99.9% nhưng vẫn chậm**
Hit ratio cao có thể do đọc lặp lại cùng page rất nhiều lần — đặc trưng của Nested Loop với inner scan lặp. Chỉ số cần nhìn là `shared hit` trong `EXPLAIN (BUFFERS)` cho *một* query: hit cao bất thường trong một query đơn lẻ = lặp thừa, không phải cache tốt.

---

## 7. Case production

Chưa tìm được postmortem công khai nào phân tích đủ sâu một sự cố do cấu hình bộ nhớ của PostgreSQL, nên bài này không có case riêng. Thay vào đó, hai phép đo để bạn tự làm.

**1. Có truy vấn nào tràn ra đĩa không?**

```sql
SELECT datname, temp_files, pg_size_pretty(temp_bytes) AS temp FROM pg_stat_database WHERE temp_files > 0;
```

Bật `log_temp_files = 0` trong một giờ cao điểm để biết đích danh câu nào. Sửa câu đó, hoặc `SET LOCAL work_mem` cho riêng nó.

**2. Trần bộ nhớ lý thuyết của cấu hình hiện tại**

```sql
SELECT current_setting('max_connections')::int
     * pg_size_bytes(current_setting('work_mem'))
     * current_setting('hash_mem_multiplier')::numeric / 1024^3 AS gib_neu_moi_ket_noi_chay_1_hash;
```

Con số này là cho **một** hash node trên mỗi kết nối. Cộng `shared_buffers` vào rồi so với limit của container. Vượt xa thì hạ `max_connections` trước, vì đa số kết nối không cần thiết (xem [01-01](01-01-process-connection-model.md)).

---

## 8. Câu hỏi Senior/Architect

1. Vì sao clock sweep tồn tại thay vì LRU thật? Đánh đổi cụ thể là gì và nó bảo vệ chống lại vấn đề nào của LRU?
2. So sánh cách PostgreSQL (ring buffer) và InnoDB (midpoint insertion) chống scan pollution. Cách nào tổng quát hơn và vì sao?
3. Chứng minh vì sao khuyến nghị `shared_buffers` của PostgreSQL và `innodb_buffer_pool_size` của MySQL khác nhau gấp ba, dẫn từ quyết định `O_DIRECT`.
4. Vì sao PostgreSQL không có trần tổng cho `work_mem`? Đây là thiếu sót hay là hệ quả bắt buộc của kiến trúc? Thiết kế một cơ chế trần tổng và chỉ ra nó khó ở đâu trong process model.
5. Máy 64GB, PostgreSQL, 40 connection, workload OLTP với vài report nặng. Đề xuất cấu hình memory đầy đủ và biện luận từng con số.
6. `v$db_cache_advice` mô phỏng lợi ích của các kích thước cache khác nhau. Nó làm điều đó bằng cách nào mà không cần thực sự đổi kích thước?
7. Hệ thống có buffer hit ratio 99.8% và p99 latency tăng gấp 3 sau khi thêm một index. Giải thích cơ chế có thể gây ra.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- PostgreSQL 19, [Resource Consumption](https://www.postgresql.org/docs/19/runtime-config-resource.html)
- PostgreSQL, [Release Notes 18](https://www.postgresql.org/docs/18/release-18.html), [19](https://www.postgresql.org/docs/19/release-19.html)
