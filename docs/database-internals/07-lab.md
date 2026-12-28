# 07. Lab: tự gây lỗi và quan sát

Biết rằng "transaction dài chặn VACUUM" khác với việc nhìn 100.000 dòng chết không dọn được vì một phiên đang ngồi không. Các kịch bản dưới đây chạy trên máy cá nhân.

!!! info "Đã chạy thật"
    Output lấy từ lần chạy ngày 2026-12-28 với PostgreSQL 19.0 trong Docker, Spring Boot 4.2.1, Java 21 trên Windows 11, đã rút gọn. Thời gian trên máy bạn sẽ khác; số dòng, số page và thứ tự lớn nhỏ thì nên gần giống.

---

## Chuẩn bị

Cần Docker, khoảng 5 GB đĩa trống. Riêng lab 7 cần thêm JDK 21 và Maven. Trên Windows, chạy trong Git Bash.

```bash
git clone https://github.com/thoan4105/public-books.git
cd public-books/labs/database

docker compose up -d --wait
./psql.sh sql/00-du-lieu.sql       # 3 triệu đơn hàng
```

`./psql.sh` không tham số sẽ mở `psql` trên primary; `NODE=standby ./psql.sh` mở trên standby.

!!! warning "Chạy lần lượt"
    Các kịch bản dùng chung một cụm. Chạy hai cái cùng lúc sẽ làm sai số đo của nhau.

---

## Lab 1: transaction nào chặn VACUUM

**Câu hỏi:** một phiên `idle in transaction` có luôn làm bảng phình không?

```bash
./07-horizon.sh        # khoảng 15 giây
```

```
=== READ COMMITTED, chỉ mới SELECT
state=idle in transaction | backend_xid=-      | backend_xmin=-
tuples: 100000 removed, 0 are dead but not yet removable
=== READ COMMITTED, đã INSERT
state=idle in transaction | backend_xid=146076 | backend_xmin=-
tuples: 0 removed, 100000 are dead but not yet removable
=== REPEATABLE READ, chỉ mới SELECT
state=idle in transaction | backend_xid=-      | backend_xmin=146079
tuples: 0 removed, 100000 are dead but not yet removable
```

Phiên giữ transaction không hề chạm vào bảng bị VACUUM. Vẫn đủ để chặn. Lý thuyết ở [01-04 §2.4](01-truc-kien-truc/01-04-mvcc.md).

---

## Lab 2: một `ALTER TABLE` chặn mọi người

**Câu hỏi:** `ADD COLUMN` chỉ sửa metadata, vì sao vẫn làm đứng hệ thống?

```bash
./08-khoa.sh
```

```
=== 1. ALTER TABLE không đặt lock_timeout
3495 | Lock | ALTER TABLE cha ADD COLUMN ...     | {3488}
3502 | Lock | SELECT ten FROM cha WHERE id = 1   | {3495}
  SELECT theo khóa chính mất 3668 ms
=== 2. ALTER TABLE với lock_timeout = 1s
  ALTER: ERROR:  canceling statement due to lock timeout
  SELECT theo khóa chính mất 989 ms
```

Cột cuối là `pg_blocking_pids`: `SELECT` chờ `ALTER`, còn `ALTER` chờ một transaction đọc đang mở. Phần 3 của script tái hiện multixact trong case Metronome: 8 `INSERT` cùng trỏ tới một dòng cha làm số thành viên tăng 35. Lý thuyết ở [01-05](01-truc-kien-truc/01-05-locking-concurrency.md).

---

## Lab 3: thêm `LIMIT 10` mà chậm hơn

**Câu hỏi:** lấy 10 dòng sao lại lâu hơn lấy tất cả?

```bash
./psql.sh sql/05-optimizer.sql
```

```
 Limit  (cost=0.43..71.77 rows=10) (actual rows=10.00)
   Buffers: shared read=36056
   ->  Index Scan using viec_pkey on viec  (rows=10067) (actual rows=10.00)
         Filter: (trang_thai = 'LOI'::text)
         Rows Removed by Filter: 1990000
 Execution Time: 210.640 ms
```

Dòng `LOI` nằm hết ở cuối bảng, còn optimizer tin rằng chúng rải đều. Trước khi đọc tiếp output, thử đoán: index nào sửa được, và có cách nào không cần thêm index? Đáp án ở [03-02](03-optimizer/03-02-chi-phi-limit-join.md). File này còn chạy extended statistics, generic plan và `pg_plan_advice`.

---

## Lab 4: index và khóa chính

```bash
./psql.sh sql/01-index.sql         # thứ tự cột, covering, partial
./psql.sh sql/02-uuid.sql          # bigint, UUID v7, UUID v4
./psql.sh sql/03-hot.sql           # fillfactor và HOT
./psql.sh sql/04-brin.sql          # BRIN hỏng khi dòng dời chỗ
./psql.sh sql/06-phan-trang.sql    # OFFSET và keyset
```

Mỗi file trả lời một câu hỏi. Thử đoán kết quả trước khi chạy:

| File | Câu hỏi | Bài |
|---|---|---|
| `01` | Đổi thứ tự hai cột của index thì số page đọc thay đổi thế nào? | [02-02](02-index/02-02-chon-index.md) |
| `02` | UUID v4 sinh thêm bao nhiêu WAL so với `bigint`? | [01-03](01-truc-kien-truc/01-03-page-tuple-layout.md) |
| `03` | `fillfactor` 85 có giúp khi cột bị sửa có index? | [01-03](01-truc-kien-truc/01-03-page-tuple-layout.md) |
| `04` | `UPDATE` một phần nhỏ của bảng ảnh hưởng gì tới BRIN? | [02-02](02-index/02-02-chon-index.md) |
| `06` | Keyset viết bằng `OR` có nhanh như so sánh bộ `(a, b) > (x, y)`? | [06-02](06-application/06-02-spring-va-orm.md) |

`sql/13-fastpath.sql` và `sql/14-ndistinct.sql` tái hiện cơ chế của hai case GitLab 2023 và GoCardless. `10-repack.sh` so sánh `REPACK (CONCURRENTLY)` với `VACUUM FULL` trong khi vẫn có tải ghi.

---

## Lab 5: replica và failover

**Câu hỏi:** primary mất mạng, standby được promote. Dữ liệu ghi ở hai bên ra sao?

```bash
./09-replica.sh        # đọc sau ghi, truy vấn bị hủy trên standby, synchronous_commit
./11-failover.sh       # khoảng 2 phút, gồm cả dựng lại standby
```

```
primary cũ:   primary cu  | 40      truoc su co | 100
primary mới:  primary moi | 25      truoc su co | 100
timeline: cũ 1, mới 2
id trùng nhưng nội dung khác: 101-125; chỉ có ở primary cũ: 126-140
```

Không có lệnh nào tự ghép hai nhánh này. Với từng dòng 101–125, thử trả lời: giữ bên nào, và ai có quyền quyết định? Lý thuyết và case GitHub 2018 ở [05-02](05-phan-tan/05-02-failover.md).

---

## Lab 6: khôi phục sau khi lỡ `DROP TABLE`

```bash
./12-pitr.sh           # khoảng 25 giây
```

```
base backup: 13 giây, 474M
backup successfully verified
mốc khôi phục: 2026-12-28 16:54:22+00; sau đó bảng bị DROP
LOG:  recovery stopping before commit of transaction 146088
khôi phục xong sau 2 giây, số dòng: 1500
```

1.500 gồm 1.000 dòng có trong base backup và 500 dòng ghi sau đó, lấy lại từ WAL. Tự làm lại phần này với một bản backup của staging là cách tốt nhất để biết RTO thật. Lý thuyết ở [04-02](04-van-hanh/04-02-backup-va-khoi-phuc.md).

---

## Lab 7: JDBC, Hibernate và Spring

```bash
(cd app && mvn -q package)
java -jar app/target/database-lab.jar
```

Ứng dụng in tám phần: `fetchSize`, gộp batch, khóa `IDENTITY` và `SEQUENCE`, N+1, các bẫy `@Transactional`, `NESTED`, lost update và write skew, cạn connection pool. Kết quả được dùng và giải thích trong [06-01](06-application/06-01-jdbc-va-pool.md), [06-02](06-application/06-02-spring-va-orm.md) và [00-03](00-nen-tang/00-03-transaction-theory.md).

---

## Dọn dẹp

```bash
docker compose down -v     # xoá cả dữ liệu của cụm lab
```

---

## Nguồn tham khảo

- Mã nguồn lab: [labs/database](https://github.com/thoan4105/public-books/tree/main/labs/database)
- Docker image: [postgres](https://hub.docker.com/_/postgres)

➡️ Quay lại: [Mục lục](README.md)
