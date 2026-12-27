# 00-01 — Storage & IO reality

> Mọi quyết định kiến trúc của một RDBMS đều là hệ quả của ba sự thật vật lý. File này là ba sự thật đó.

---

## 1. Khái niệm

Ba sự thật, không engine nào thoát được:

1. **Disk chậm hơn RAM 10⁴–10⁵ lần.** Không phải "chậm hơn một chút".
2. **Đơn vị IO là page/block, không phải row.** Bạn không thể đọc 20 byte từ đĩa.
3. **Ghi một page không atomic.** Mất điện giữa chừng để lại page hỏng một nửa.

Sự thật (1) sinh ra buffer pool. Sự thật (2) sinh ra toàn bộ nghệ thuật page layout và index. Sự thật (3) sinh ra WAL và các cơ chế chống torn page.

---

## 2. Cơ chế

### 2.1 Latency stack — con số phải thuộc

| Tầng | Latency | Quy về "nếu L1 = 1 giây" |
|---|---|---|
| L1 cache | ~1 ns | 1 giây |
| L2 cache | ~4 ns | 4 giây |
| RAM (DRAM) | ~100 ns | 1.5 phút |
| NVMe SSD (random 4K) | ~20–100 µs | 6–30 giờ |
| SATA SSD | ~100–200 µs | 1–2 ngày |
| HDD (seek + rotate) | ~5–10 ms | 2–4 tháng |
| Network RTT trong DC | ~0.5 ms | 6 ngày |
| Network RTT cross-region | ~50–150 ms | 2–5 năm |

**Suy luận quan trọng:**

- Khoảng cách RAM → NVMe là ~1000×. Đây là lý do buffer pool hit ratio là chỉ số sống còn: giảm hit ratio từ 99% xuống 98% *không phải* giảm 1% hiệu năng, mà là **gấp đôi** số lần chạm đĩa.

    ```
    avg_latency = hit_ratio × 100ns + (1 - hit_ratio) × 50µs

    hit 99.0%  →  0.99×0.1 + 0.01×50   = 0.599 µs
    hit 98.0%  →  0.98×0.1 + 0.02×50   = 1.098 µs   (gấp ~1.8×)
    hit 95.0%  →  0.95×0.1 + 0.05×50   = 2.595 µs   (gấp ~4.3×)
    ```

- Khoảng cách NVMe → network cross-region là ~1000×. Đây là lý do synchronous replication cross-region gần như luôn không khả thi cho OLTP: commit latency bị chi phối bởi tốc độ ánh sáng, không phải bởi tuning.

- HDD vs SSD khác nhau ở **random access**, không phải sequential. Sequential throughput chỉ chênh ~5–10×; random IOPS chênh ~1000×. Đây là gốc rễ của `random_page_cost` trong PostgreSQL: giá trị mặc định 4.0 mô hình hoá HDD, và trên NVMe nó sai lệch nghiêm trọng khiến optimizer né index scan.

### 2.2 Page là đơn vị IO — hệ quả sâu hơn bạn tưởng

Storage device không cho phép đọc/ghi tuỳ ý byte. Tầng thấp nhất:

```
Row (vài chục–vài trăm byte)
  ↓ nằm trong
DB page/block (PostgreSQL 8KB, InnoDB 16KB, Oracle 2–32KB thường 8KB)
  ↓ ánh xạ lên
Filesystem block (thường 4KB)
  ↓ ánh xạ lên
Device sector (512B logical / 4096B physical trên đĩa 4Kn)
```

Hệ quả dây chuyền:

- **Đọc 1 row = đọc cả page.** Nếu row rộng 100 byte và page 8KB, bạn trả giá IO cho ~80 row hàng xóm dù chỉ cần 1. Đây là lý do *locality* quan trọng: clustered index (InnoDB) đặt các row gần nhau theo PK; heap (PostgreSQL) thì không đảm bảo gì → sinh ra `CLUSTER`, BRIN, và chỉ số `correlation` trong `pg_stats`.

- **Sửa 1 byte = ghi cả page.** Đây là *write amplification* ở tầng DB. Cộng thêm write amplification ở tầng SSD (erase block 256KB–4MB, phải copy-and-erase) → tổng khuếch đại có thể 10–40× cho workload random write.

- **Page càng lớn càng ít metadata overhead nhưng càng lãng phí khi random access.** InnoDB 16KB tối ưu cho clustered index scan; PostgreSQL 8KB tối ưu cho random heap access. Không có kích thước đúng, chỉ có kích thước phù hợp workload.

- **Fillfactor / PCTFREE tồn tại vì page là đơn vị.** Chừa chỗ trống trong page để update tại chỗ, tránh phải di chuyển row sang page khác (PostgreSQL: HOT update; Oracle: tránh row migration).

### 2.3 Torn page — vì sao `fsync` không đủ

Page DB 8KB được ghi thành nhiều sector 4KB. Không có bảo đảm nguyên tử ở tầng nào cả trong trường hợp mất điện giữa chừng:

```
Page 8KB = [sector A | sector B]

Mất điện sau khi ghi A, trước khi ghi B:
  → trên đĩa: A = phiên bản mới, B = phiên bản cũ
  → page checksum sai, cấu trúc B-tree có thể trỏ vào rác
  → redo log KHÔNG cứu được, vì redo record là "sửa byte offset X" —
    áp lên một page đã hỏng thì kết quả vẫn hỏng
```

Điểm mấu chốt cần hiểu: **WAL/redo chỉ hoạt động nếu page nền còn nguyên vẹn.** Redo record là *delta*, không phải *full image*. Delta áp lên base hỏng = kết quả hỏng.

Ba cách xử lý, ba engine ba lựa chọn:

| Engine | Cơ chế | Chi phí |
|---|---|---|
| PostgreSQL | `full_page_writes` — ghi **full image** của page vào WAL ở lần sửa đầu tiên sau mỗi checkpoint | WAL phình rất mạnh ngay sau checkpoint; là gốc của "WAL amplification" |
| InnoDB | **Doublewrite buffer** — ghi page vào vùng tuần tự trước, rồi mới ghi vào vị trí thật | Ghi 2× lượng data (nhưng lần 1 là sequential nên rẻ hơn 2× thời gian) |
| Oracle | Không cần cơ chế riêng nếu `db_block_size` = filesystem block size; nếu không thì dựa vào block checksum + recover từ standby/backup | Ràng buộc cấu hình; phát hiện được nhưng không tự sửa |

**Trade-off này là ví dụ mẫu:** PostgreSQL trả giá bằng WAL volume (ảnh hưởng replication lag, archive storage); InnoDB trả giá bằng write throughput đều đặn; Oracle trả giá bằng ràng buộc vận hành và phụ thuộc backup.

### 2.4 `fsync()` thực sự đảm bảo gì

`write()` chỉ chuyển data vào page cache của OS. Sau khi `write()` trả về thành công, data **chưa** trên đĩa.

`fsync(fd)` yêu cầu OS flush page cache của file đó xuống thiết bị. Nhưng:

- Thiết bị có thể có **volatile write cache** riêng. `fsync` phải phát lệnh FLUSH/FUA xuống thiết bị. Nếu disk controller nói dối (một số RAID card, một số SSD tiêu dùng), durability mất mà không có cách phát hiện từ tầng DB.
- Trên Linux < 4.13, nếu `fsync` gặp lỗi IO, lỗi có thể bị "nuốt" ở lần `fsync` sau — sự cố nổi tiếng **fsyncgate 2018** của PostgreSQL. Hậu quả: PostgreSQL đổi hành vi thành panic khi `fsync` fail, vì không có cách nào biết page nào đã mất.
- `fdatasync` rẻ hơn `fsync` (không flush metadata như mtime) — đây là lý do `wal_sync_method` mặc định là `fdatasync` trên Linux.

**Cách kiểm chứng** (không chạy trên production):

```bash
# PostgreSQL có sẵn công cụ đo chi phí fsync thực tế
pg_test_fsync

# Kết quả điển hình cho biết engine có thể commit bao nhiêu lần/giây
# nếu không có group commit
```

Nếu số op/s của `fdatasync` cao bất thường (ví dụ > 50k/s trên đĩa quay), gần như chắc chắn có tầng nào đó đang nói dối về durability.

---

## 3. Observable

| Cần đo | PostgreSQL | InnoDB | Oracle |
|---|---|---|---|
| Buffer hit ratio | `pg_stat_database.blks_hit / (blks_hit+blks_read)` | `SHOW ENGINE INNODB STATUS` → Buffer pool hit rate | `v$sysstat` (consistent gets vs physical reads) |
| Chi phí commit / fsync | `pg_stat_wal.wal_sync_time` (cần `track_wal_io_timing`) | `Innodb_os_log_fsyncs` | wait event `log file sync` trong `v$system_event` |
| Write amplification | `pg_stat_wal.wal_bytes` so với data thay đổi | `Innodb_dblwr_pages_written` | redo size trong `v$sysstat` |
| Random vs sequential IO | `pg_statio_*` + `iostat -x` | `Innodb_data_reads` + `iostat` | ASH: `db file sequential read` vs `db file scattered read` |

> Lưu ý cái bẫy đặt tên của Oracle: `db file sequential read` = **single block read**, thường là index access (random IO). `db file scattered read` = multiblock read, tức full scan (sequential IO). Tên gọi ngược với trực giác vì nó mô tả cách data nằm trong buffer cache, không phải cách đọc từ đĩa.

---

## 4. Trade-off

| Quyết định | Được | Mất |
|---|---|---|
| Page lớn (16–32KB) | Ít metadata, scan tuần tự nhanh, B-tree thấp hơn | Lãng phí IO khi random access; contention cao hơn trên mỗi page |
| Page nhỏ (4–8KB) | Random access hiệu quả, contention thấp | B-tree cao hơn, nhiều metadata hơn, row rộng phải off-page sớm |
| Full page write vào WAL | Đơn giản, tự phục hồi, không cần vùng lưu riêng | WAL volume tăng vọt sau checkpoint |
| Doublewrite buffer | WAL gọn, volume ổn định | Ghi 2× data, tốn IO bandwidth đều đặn |
| Dựa vào atomic write của thiết bị | Không overhead | Phụ thuộc hardware; rủi ro âm thầm nếu giả định sai |

---

## 5. Best practices

- **Đo trước khi tune.** `pg_test_fsync`, `fio` với đúng block size và queue depth của workload thật. Con số vendor công bố luôn là sequential 128KB QD32 — không liên quan gì tới OLTP.
- **Kiểm tra thiết bị có nói dối về flush không** trước khi tin vào bất kỳ cấu hình durability nào.
- **Chỉnh `random_page_cost` theo thiết bị thật.** Trên NVMe: 1.1. Đây là một trong số ít tham số mà giá trị mặc định gần như luôn sai trên hạ tầng hiện đại.
- **Đặt page size theo workload chi phối**, không theo mặc định — nhưng chỉ khi bạn đo được lợi ích, vì đổi page size của PostgreSQL cần compile lại và initdb.
- **Tính write amplification tổng** khi sizing storage: DB-level × filesystem × SSD-level. Bỏ qua bước này là lý do phổ biến khiến SSD hết chu kỳ ghi sớm hơn dự tính vài năm.

---

## 6. Lỗi thường gặp trong production

**6.1 Suy ra "IO không phải vấn đề" từ throughput cao**
`iostat` báo 500 MB/s và bạn kết luận đĩa ổn. Nhưng OLTP đau vì *latency của random 8KB read*, không phải bandwidth. Chỉ số cần nhìn là `await` / `r_await`, không phải `rMB/s`.

**6.2 `shared_buffers = 75% RAM` copy từ hướng dẫn của MySQL**
InnoDB dùng `O_DIRECT`, bypass OS page cache → 75% RAM là hợp lý. PostgreSQL **cố ý** dựa vào OS page cache → đặt 75% gây double buffering, mỗi page tồn tại 2 bản trong RAM, hiệu dụng giảm. Khuyến nghị thực tế cho PostgreSQL: 25% và để phần còn lại cho OS cache.

**6.3 Bật `synchronous_commit = off` để "cho nhanh" mà không hiểu mất gì**
Không mất tính toàn vẹn (DB vẫn consistent sau crash) nhưng **mất các transaction đã báo commit thành công** trong khoảng `wal_writer_delay`. Với hệ thống tài chính đây là không chấp nhận được; với bảng log/analytics thì hoàn toàn hợp lý. Đây là quyết định business, không phải quyết định kỹ thuật.

**6.4 SSD tiêu dùng trong production DB**
Không có power-loss protection capacitor → khi mất điện, dữ liệu trong DRAM cache của SSD bay mất *dù* đã `fsync`. Enterprise SSD có PLP; đây là khác biệt thật, không phải marketing.

**6.5 Checkpoint quá thưa để "giảm IO"**
Tăng `max_wal_size` để checkpoint ít lại → giảm số full page write, đúng. Nhưng crash recovery time tăng tỉ lệ thuận với lượng WAL phải replay. Trade-off là *IO đều đặn* ↔ *RTO*. Phải quyết định dựa trên SLA, không phải cảm tính.

---

## 7. Câu hỏi Senior/Architect

1. Tại sao WAL phải `fsync` khi commit còn data page thì không? Dẫn từ write-ahead rule, không phải từ "tài liệu nói vậy".
2. Nếu thiết bị đảm bảo ghi 8KB nguyên tử, PostgreSQL có thể tắt `full_page_writes` không? Được lợi gì, rủi ro gì? Làm sao xác minh đảm bảo đó là thật?
3. Một hệ thống có buffer hit ratio 99.5% nhưng p99 latency query vẫn 200ms. Đưa ra ít nhất ba giả thuyết và cách phân biệt chúng.
4. Vì sao `random_page_cost = 4` lại khiến optimizer *né* index scan chứ không phải ngược lại? Viết ra công thức cost để chứng minh.
5. So sánh chi phí tổng của `full_page_writes` (PostgreSQL) và doublewrite buffer (InnoDB) trên workload ghi ngẫu nhiên 10k TPS. Cái nào tệ hơn, và tệ hơn ở chiều nào (IOPS, bandwidth, WAL volume, replication lag)?
6. Vì sao Oracle không cần cơ chế chống torn page tương đương, và giả định nào phải đúng để điều đó an toàn?
