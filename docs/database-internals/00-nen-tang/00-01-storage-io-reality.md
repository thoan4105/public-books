# 00-01 — Storage & IO reality

> Mọi quyết định kiến trúc của một RDBMS đều là hệ quả của ba sự thật vật lý. File này là ba sự thật đó.

!!! info "Phiên bản"
    Đã rà lại theo tài liệu PostgreSQL 19 ngày 2026-12-28. Phần InnoDB và Oracle mô tả cơ chế, chưa chạy lại trên bản mới nhất. Các con số độ trễ là bậc độ lớn để suy luận, không phải kết quả đo.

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

- HDD vs SSD khác nhau ở **random access**, không phải sequential. Sequential throughput chỉ chênh ~5–10×; random IOPS chênh ~1000×. Đây là bối cảnh của `random_page_cost` trong PostgreSQL. Tài liệu nói rõ: trên đĩa quay, đọc ngẫu nhiên đắt hơn 4 lần rất nhiều; con số 4.0 đã giả định phần lớn lần đọc ngẫu nhiên nằm sẵn trong cache. Trên NVMe tỷ lệ đó thường vẫn cao hơn thực tế và làm optimizer né index scan.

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
- **`fsync` báo lỗi rồi thì gọi lại không cứu được.** Sau khi ghi hỏng, Linux đánh dấu page là sạch, nên lần `fsync` sau có thể báo thành công dù dữ liệu đã mất. Xem case ở §7.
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
| Chi phí commit / fsync | `pg_stat_io` với `object = 'wal'`: `fsyncs`, `fsync_time` (PG18+, cần `track_wal_io_timing`); PG14–17 dùng `pg_stat_wal.wal_sync_time` | `Innodb_os_log_fsyncs` | wait event `log file sync` trong `v$system_event` |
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
- **Chỉnh `random_page_cost` theo thiết bị thật.** Trên NVMe, 1.1 là điểm khởi đầu quen dùng. Đổi xong phải so lại các truy vấn chính, vì nó ảnh hưởng tới mọi plan.
- **Đặt page size theo workload chi phối**, không theo mặc định — nhưng chỉ khi bạn đo được lợi ích, vì đổi page size của PostgreSQL cần compile lại và initdb.
- **Tính write amplification tổng** khi sizing storage: DB-level × filesystem × SSD-level. Bỏ qua bước này là lý do phổ biến khiến SSD hết chu kỳ ghi sớm hơn dự tính vài năm.

---

## 6. Lỗi thường gặp trong production

**6.1 Suy ra "IO không phải vấn đề" từ throughput cao**
`iostat` báo 500 MB/s và bạn kết luận đĩa ổn. Nhưng OLTP đau vì *latency của random 8KB read*, không phải bandwidth. Chỉ số cần nhìn là `await` / `r_await`, không phải `rMB/s`.

**6.2 `shared_buffers = 75% RAM` copy từ hướng dẫn của MySQL**
InnoDB dùng `O_DIRECT`, bypass OS page cache → 75% RAM là hợp lý. PostgreSQL mặc định dựa vào OS page cache → đặt 75% gây double buffering, mỗi page tồn tại 2 bản trong RAM, hiệu dụng giảm. Khuyến nghị thực tế cho PostgreSQL: 25% và để phần còn lại cho OS cache.

**6.3 Bật `synchronous_commit = off` để "cho nhanh" mà không hiểu mất gì**
Không mất tính toàn vẹn (DB vẫn consistent sau crash) nhưng **mất các transaction đã báo commit thành công** trong tối đa khoảng 3 × `wal_writer_delay`. Với hệ thống tài chính đây là không chấp nhận được; với bảng log/analytics thì hoàn toàn hợp lý. Đây là quyết định business, không phải quyết định kỹ thuật.

**6.4 SSD tiêu dùng trong production DB**
Không có power-loss protection capacitor → khi mất điện, dữ liệu trong DRAM cache của SSD bay mất *dù* đã `fsync`. Enterprise SSD có PLP; đây là khác biệt thật, không phải marketing.

**6.5 Tắt data checksum**
Từ PG18, `initdb` bật checksum sẵn. Cụm nâng cấp từ bản cũ có thể vẫn tắt; kiểm tra bằng `SHOW data_checksums`. Không có nó, page hỏng được đọc như dữ liệu bình thường.

**6.6 Checkpoint quá thưa để "giảm IO"**
Tăng `max_wal_size` để checkpoint ít lại → giảm số full page write, đúng. Nhưng crash recovery time tăng tỉ lệ thuận với lượng WAL phải replay. Trade-off là *IO đều đặn* ↔ *RTO*. Phải quyết định dựa trên SLA, không phải cảm tính.

---

## 7. Case production

### PostgreSQL và `fsync`, 2018: báo thành công mà dữ liệu đã mất

**Bối cảnh.** Suốt nhiều năm PostgreSQL tin rằng `fsync()` trả về thành công nghĩa là mọi thứ ghi từ lần trước đều đã xuống đĩa. Nếu `fsync` lỗi, checkpoint thất bại và lần checkpoint sau thử lại.

**Triệu chứng.** Cuối tháng 3/2018, Craig Ringer báo lên danh sách thư pgsql-hackers: sau lỗi I/O của thiết bị, PostgreSQL có thể mất dữ liệu mà không để lại lỗi nào ở tầng ứng dụng.

**Cơ chế.** Khi ghi nền thất bại, kernel Linux thường bỏ dữ liệu trong page và đánh dấu page là **sạch**. Lỗi chỉ được báo một lần, có khi cho tiến trình khác. Lần `fsync` thử lại không còn page bẩn nào nên trả về thành công. PostgreSQL ghi nhận checkpoint đã xong và xóa WAL cũ, tức là xóa luôn bản sao cuối cùng của thay đổi đó.

Linux 4.13 cải thiện việc báo lỗi nhưng chưa đủ: ở 4.13 và 4.15, `fsync` chỉ thấy lỗi xảy ra **sau** khi file được mở, trong khi checkpointer thường mở lại file. Từ 4.16 hành vi này tốt hơn, còn việc gọi lại `fsync` thì vẫn không an toàn.

**Cách xử lý.** Từ PG12, và được đưa ngược về các bản tới 9.4, PostgreSQL **PANIC** khi `fsync` lỗi. Dừng hẳn rồi dựng lại từ WAL là cách duy nhất chắc chắn, vì WAL vẫn còn.

**Áp vào hệ thống của bạn.**

- PANIC kèm `could not fsync file` trong log là lỗi **thiết bị**. Chuyển sang replica và thay đĩa; đừng chỉ khởi động lại.
- Code Java tự ghi file quan trọng bằng `FileChannel.force()` cũng gặp đúng vấn đề này: `force()` ném `IOException` thì phải ghi lại từ dữ liệu gốc, không phải gọi `force()` lần nữa.
- Ổ thin-provisioned hoặc ổ mạng hết chỗ cũng sinh lỗi ghi muộn kiểu này. Cảnh báo dung lượng ở tầng lưu trữ, không chỉ ở filesystem.

**Giới hạn.** Hành vi khác nhau theo hệ điều hành và filesystem; bảng đầy đủ ở trang wiki bên dưới.

---

## 8. Câu hỏi Senior/Architect

1. Tại sao WAL phải `fsync` khi commit còn data page thì không? Dẫn từ write-ahead rule, không phải từ "tài liệu nói vậy".
2. Nếu thiết bị đảm bảo ghi 8KB nguyên tử, PostgreSQL có thể tắt `full_page_writes` không? Được lợi gì, rủi ro gì? Làm sao xác minh đảm bảo đó là thật?
3. Một hệ thống có buffer hit ratio 99.5% nhưng p99 latency query vẫn 200ms. Đưa ra ít nhất ba giả thuyết và cách phân biệt chúng.
4. Vì sao `random_page_cost = 4` lại khiến optimizer *né* index scan chứ không phải ngược lại? Viết ra công thức cost để chứng minh.
5. So sánh chi phí tổng của `full_page_writes` (PostgreSQL) và doublewrite buffer (InnoDB) trên workload ghi ngẫu nhiên 10k TPS. Cái nào tệ hơn, và tệ hơn ở chiều nào (IOPS, bandwidth, WAL volume, replication lag)?
6. Vì sao Oracle không cần cơ chế chống torn page tương đương, và giả định nào phải đúng để điều đó an toàn?

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- LWN, [PostgreSQL's fsync() surprise](https://lwn.net/Articles/752063/) (18/04/2018)
- PostgreSQL wiki, [Fsync Errors](https://wiki.postgresql.org/wiki/Fsync_Errors)
- PostgreSQL 19, [Query Planning: random_page_cost](https://www.postgresql.org/docs/19/runtime-config-query.html)
- PostgreSQL 18, [Release Notes](https://www.postgresql.org/docs/18/release-18.html) (checksum mặc định, `pg_stat_io` cho WAL)
