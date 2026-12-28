# 06-01: JDBC và connection pool

Nền tảng gửi tin nhắn của Woowahan Brothers, công ty vận hành ứng dụng giao đồ ăn Baemin, không ghi được tin vào database. Log cứ 30 giây lại báo hết kết nối. Kỹ sư thử MySQL từ máy chủ: vào được. Từ máy cá nhân: vào được. Truy vấn chạy nhanh. Kỳ lạ là thỉnh thoảng vẫn có một hai tin ghi thành công.

Đoạn code gây lỗi chỉ có một dòng: `repository.save(message)`. Lời giải ở [§6](#6-case-production).

!!! info "Phiên bản"
    Lab chạy ngày 2026-12-28 với Spring Boot 4.2.1, Java 21, pgJDBC và HikariCP đi kèm Boot, PostgreSQL 19.0 trên cùng máy. Giá trị mặc định lấy từ tài liệu pgJDBC và README của HikariCP cùng ngày.

---

## 1. `fetchSize`: đọc bảng lớn mà không nổ heap

Mặc định pgJDBC nạp **toàn bộ** kết quả vào RAM trước khi trả dòng đầu tiên. Đọc 1 triệu dòng:

| Cấu hình | Dòng đầu sau | Heap giữ thêm | Tổng |
|---|---|---|---|
| Mặc định | 1.076 ms | 271 MB | 1.244 ms |
| `setFetchSize(1000)`, autocommit **bật** | 1.199 ms | 271 MB | 1.368 ms |
| `setFetchSize(1000)`, autocommit **tắt** | 4 ms | 0 MB | 1.634 ms |

Dòng giữa là bẫy: đặt `fetchSize` rồi, không có cảnh báo nào, và nó không có tác dụng. Đọc từng phần cần một cursor phía server, cursor chỉ sống trong transaction, mà autocommit thì đóng transaction ngay sau câu lệnh. Điều kiện đầy đủ theo tài liệu: autocommit tắt, `ResultSet` kiểu `TYPE_FORWARD_ONLY`, và chỉ một câu lệnh trong chuỗi SQL.

Trong Spring, chỉ cần phương thức có `@Transactional(readOnly = true)`.

**Cái giá:** transaction mở suốt thời gian đọc. Xử lý mỗi dòng mất 10 ms thì 1 triệu dòng là gần 3 giờ giữ một kết nối. Với việc dài, đọc từng trang bằng keyset ([06-02](06-02-spring-va-orm.md)), mỗi trang một transaction ngắn.

## 2. Ghi theo lô

Chèn 100.000 dòng, mỗi lô 1.000 (chạy hai lượt, lượt sau JVM đã nóng):

| | Lượt 1 | Lượt 2 |
|---|---|---|
| `addBatch` / `executeBatch` | 1.006 ms | 843 ms |
| Thêm `reWriteBatchedInserts=true` | 448 ms | 171 ms |

Batch thường đã gộp nhiều lệnh vào một lượt mạng, nhưng server vẫn chạy từng `INSERT`. Tham số này viết lại thành `INSERT ... VALUES (...), (...)`. Mặc định nó tắt. Đánh đổi: `executeBatch` không trả về số dòng chính xác cho từng lệnh (`SUCCESS_NO_INFO`).

Nạp dữ liệu thật lớn thì dùng `COPY` qua `CopyManager`.

Dù cách nào, **autocommit bật thì mỗi lệnh là một commit**, mỗi commit là một lần flush WAL.

## 3. Prepared statement và PgBouncer

pgJDBC chuyển sang prepared statement phía server sau 5 lần chạy cùng một `PreparedStatement` (`prepareThreshold=5`). Hai hệ quả:

- PostgreSQL có thể chuyển sang generic plan ([01-07](../01-truc-kien-truc/01-07-plan-stability.md)).
- Prepared statement gắn với một kết nối phía server. PgBouncer ở chế độ transaction đổi kết nối phía sau liên tục, nên từng sinh lỗi `prepared statement "S_1" does not exist`.

Lời khuyên cũ là đặt `prepareThreshold=0`. Từ PgBouncer 1.21, proxy tự theo dõi prepared statement ở mức giao thức, và về sau `max_prepared_statements` được bật sẵn với giá trị 200. Kiểm tra phiên bản đang chạy trước khi tắt prepare. Lệnh SQL `PREPARE`/`EXECUTE` viết tay và biến session `SET` vẫn không dùng được ở chế độ transaction.

## 4. Cỡ pool

Hai giới hạn khác nhau, đừng trộn:

**Giới hạn dưới, để không tự khóa.** `số_thread × (kết_nối_mỗi_việc − 1) + 1`, công thức từ wiki của HikariCP. Mỗi việc chỉ cần một kết nối thì công thức cho ra 1: không bao giờ deadlock, chỉ có thể chậm.

**Giới hạn trên, để DB không quá tải.** Tổng kết nối *đang chạy truy vấn* nên ở mức vài lần số nhân CPU. Wiki HikariCP gợi ý `nhân × 2 + số đĩa`, nhân không tính siêu phân luồng. Tài liệu đó nói rõ chưa có phân tích cho SSD, nên coi là điểm bắt đầu để đo.

Nhớ nhân với số instance: pool 50 × 20 pod = 1.000 kết nối cho một database 16 nhân. Bắt đầu với 5 mỗi pod, đo, rồi tăng; hoặc đặt PgBouncer ở giữa.

Bao nhiêu là đủ: Little's Law. 200 request/giây, mỗi request giữ kết nối 20 ms thì trung bình có 4 kết nối bận. Nếu cần nhiều hơn hẳn con số tính được, hãy tìm xem ai giữ kết nối lâu trước khi tăng pool.

| Tham số Hikari | Mặc định | Ghi chú |
|---|---|---|
| `maximumPoolSize` | 10 | Đủ cho nhiều service |
| `connectionTimeout` | 30 giây | Quá dài cho API. Người dùng đã bỏ đi từ lâu; 1–3 giây lỗi nhanh và rõ hơn |
| `maxLifetime` | 30 phút | Phải ngắn hơn giới hạn của firewall, proxy, DB |
| `keepaliveTime` | 2 phút | Giữ kết nối rảnh không bị thiết bị mạng cắt |
| `leakDetectionThreshold` | 0, tắt | Bật 10–30 giây ở staging để biết đoạn code nào giữ lâu |

Ba metric cần có: `hikaricp.connections.pending`, `.usage` (giữ bao lâu), `.acquire` (chờ bao lâu).

## 5. Ai giữ kết nối quá lâu

- **Gọi HTTP trong `@Transactional`.** Đối tác chậm từ 50 ms lên 8 giây thì mỗi request giữ kết nối 8 giây. Đọc dữ liệu, đóng transaction, gọi HTTP, mở transaction mới để ghi. Muốn không mất việc khi crash ở giữa thì dùng [outbox](../../kafka/08-transactional-outbox-va-cdc.md).
- **Open Session in View.** `spring.jpa.open-in-view` mặc định `true`: kết nối có thể bị giữ tới khi trả xong response. Đặt `false`.
- **Một việc cần hai kết nối.** Case dưới đây.

---

## 6. Case production

### Woowahan Brothers: `save()` cần hai kết nối

**Bối cảnh.** Consumer đọc tin từ message queue, chèn vào MySQL trên RDS. Máy 4 nhân, 16 thread consumer, pool Hikari để mặc định 10. Bài công bố ngày 06/02/2020, dùng Hibernate 5.4.8.

**Triệu chứng.** Khoảng 30 giây một lần:

```
HikariPool-1 - Connection is not available, request timed out after 30000ms.
HikariPool-1 - Timeout failure stats (total=10, active=10, idle=0, waiting=16)
```

Kết nối tới DB vẫn tốt, mạng không có gì bất thường, và lác đác vài tin vẫn ghi được.

**Cơ chế.** Entity dùng `@GeneratedValue(strategy = GenerationType.AUTO)`. Từ Spring Boot 2, `AUTO` với kiểu số chọn `SequenceStyleGenerator`. MySQL không có sequence, nên Hibernate mô phỏng bằng bảng `hibernate_sequence`, đọc `SELECT ... FOR UPDATE` trong **một transaction riêng, trên một kết nối riêng**, để không khóa bảng đó tới hết transaction chính.

Vậy mỗi `save()` cần hai kết nối cùng lúc. Khi tải cao, 10 thread mỗi thread cầm một kết nối, rồi cùng chờ kết nối thứ hai. Không ai nhả. Sau 30 giây tất cả timeout, rollback, và vòng lặp bắt đầu lại; ai may mắn chen được vào lúc vừa rollback thì ghi thành công.

**Cách xử lý.** Tăng pool lên 24: mức tối thiểu 16 × (2−1) + 1 = 17, cộng thêm dư địa. Đồng thời lấy ID theo lô 1.000 (`pooled-lotl`) để đa số lần lưu không cần kết nối thứ hai. Họ không chuyển sang `IDENTITY` vì đối tác nhận tin không cho dùng lại ID cũ, trong khi `AUTO_INCREMENT` có thể lùi sau khi RDS khởi động lại.

**Tái hiện bằng PostgreSQL.** PostgreSQL có sequence thật nên `save()` chỉ cần một kết nối. Nhưng `REQUIRES_NEW` gây đúng hiện tượng này. Lab dùng pool 2, hai request đồng thời, mỗi request ghi nhật ký bằng `REQUIRES_NEW`:

```
HikariPool-1 - Connection is not available, request timed out after 3005ms (total=2, active=2, idle=0, waiting=1)
CannotCreateTransactionException sau 3033 ms
CannotCreateTransactionException sau 3030 ms
```

Cả hai cùng thất bại, trong khi database hoàn toàn rảnh.

**Áp vào hệ thống của bạn.**

1. Tìm `REQUIRES_NEW`, `GenerationType.AUTO` trên MySQL, `GenerationType.TABLE`, và code tự gọi `dataSource.getConnection()` bên trong transaction.
2. Trong test tích hợp, đặt `maximum-pool-size: 1` rồi chạy từng luồng nghiệp vụ một. Luồng nào timeout là luồng cần nhiều hơn một kết nối. Đây là mẹo từ chính bài của họ.
3. So `số thread có thể chạy cùng lúc` với `maximumPoolSize`: thread Tomcat, consumer Kafka, `@Async`, scheduler. Bật virtual thread thì số thread gần như không còn giới hạn, và công thức trở thành không thể thỏa. Khi đó cách duy nhất là mỗi việc chỉ dùng một kết nối.

**Giới hạn.** Chi tiết `hibernate_sequence` thuộc Hibernate 5; cơ chế pool deadlock thì không phụ thuộc phiên bản.

---

## 7. Cấu hình khởi điểm

```yaml
spring:
  datasource:
    url: jdbc:postgresql://db1,db2/app?targetServerType=primary&connectTimeout=3&socketTimeout=60&reWriteBatchedInserts=true&ApplicationName=don-hang
    hikari:
      maximum-pool-size: 10
      connection-timeout: 2000
      max-lifetime: 1200000
      leak-detection-threshold: 20000
  jpa:
    open-in-view: false
```

`ApplicationName` hiện trong `pg_stat_activity`, và là thứ đầu tiên bạn cần khi tìm xem service nào giữ khóa. Phía DB đặt thêm cho role của ứng dụng:

```sql
ALTER ROLE app SET idle_in_transaction_session_timeout = '30s';
ALTER ROLE app SET statement_timeout = '30s';
ALTER ROLE app SET lock_timeout = '5s';
```

## 8. Câu hỏi tự kiểm

1. Đặt `fetchSize` rồi mà service vẫn `OutOfMemoryError`. Kiểm tra gì trước?
2. Pool 50, DB 16 nhân, 20 pod. Vấn đề là gì, sửa ra sao?
3. Vì sao tăng `connectionTimeout` khi pool cạn thường làm tình hình tệ hơn?
4. 200 thread, mỗi việc cần 3 kết nối. Pool tối thiểu để không deadlock?

??? note "Gợi ý"
    1. Có transaction không. Autocommit đang bật thì `fetchSize` bị bỏ qua.
    2. Tối đa 1.000 kết nối vào 16 nhân. Giảm pool, hoặc thêm PgBouncer; đo thời gian giữ kết nối.
    3. Request xếp hàng lâu hơn, giữ thread và bộ nhớ, còn nguyên nhân giữ kết nối vẫn đó.
    4. 200 × (3 − 1) + 1 = 401. Con số này cho biết phải sửa thiết kế, không phải tăng pool.

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- 우아한형제들 (Woowahan Brothers), HikariCP Dead lock에서 벗어나기: [phần lý thuyết](https://techblog.woowahan.com/2664/) và [phần thực tế](https://techblog.woowahan.com/2663/) (tiếng Hàn, 06/02/2020)
- HikariCP, [About Pool Sizing](https://github.com/brettwooldridge/HikariCP/wiki/About-Pool-Sizing), [README: cấu hình](https://github.com/brettwooldridge/HikariCP#gear-configuration-knobs-baby)
- pgJDBC, [Connection Parameters](https://jdbc.postgresql.org/documentation/use/), [Getting results based on a cursor](https://jdbc.postgresql.org/documentation/query/)
- PgBouncer, [Configuration](https://www.pgbouncer.org/config.html), [Changelog](https://www.pgbouncer.org/changelog.html)
