# 06-02: Spring và ORM

Phương thức có `@Transactional`. Giữa chừng nó ném exception. Bạn mở database: dòng dữ liệu vẫn nằm đó.

Lab dưới đây cho thấy đúng chuyện này, cùng với vài hành vi khác mà code nhìn vào không thấy.

!!! info "Phiên bản"
    Output chạy ngày 2026-12-28: Spring Boot 4.2.1, Java 21, PostgreSQL 19.0. Mã ở `labs/database/app`.

---

## 1. `@Transactional` là proxy

Spring bọc bean bằng một proxy; proxy mở transaction rồi mới gọi vào phương thức thật. Lời gọi không đi qua proxy thì không có transaction:

```
gọi từ bean khác: có transaction = true
gọi qua this:     có transaction = false
```

Cách sửa theo thứ tự nên dùng: tách phương thức sang bean khác; dùng `TransactionTemplate` cho đoạn cần transaction; cuối cùng mới tới tự tiêm chính mình.

## 2. Exception nào thì rollback

Mặc định chỉ `RuntimeException` và `Error`:

```
loiChecked() ném IOException            → dòng 'checked' còn trong bảng
loiRuntime() ném IllegalStateException  → dòng 'runtime' đã rollback
```

Nếu quy ước của bạn là mọi lỗi đều phải rollback, khai rõ `@Transactional(rollbackFor = Exception.class)`.

Bẫy ngược lại: bắt `RuntimeException` ở phương thức ngoài khi phương thức trong đã tham gia cùng transaction. Transaction bị đánh dấu chỉ-rollback, nên lúc commit sẽ nhận `UnexpectedRollbackException`.

## 3. Propagation

| Kiểu | Thực chất | Chú ý |
|---|---|---|
| `REQUIRED` | Dùng chung transaction sẵn có | Isolation, timeout, `readOnly` khai ở phương thức trong bị bỏ qua, không cảnh báo |
| `REQUIRES_NEW` | Transaction khác trên **kết nối khác** | Có thể làm pool tự khóa ([06-01](06-01-jdbc-va-pool.md)) |
| `NESTED` | `SAVEPOINT` trên cùng kết nối | `JpaTransactionManager` mặc định không cho phép |

Lab với `NESTED`:

```
JpaTransactionManager: NestedTransactionNotSupportedException: ... specify 'nestedTransactionAllowed' ...
JdbcTransactionManager: số subtransaction của backend = 3        ← sau 3 lần gọi trong một vòng lặp
```

Mỗi lần gọi sinh một subtransaction, sống tới hết transaction cha. Đây chính là thứ mà GitLab đã phải gỡ khỏi toàn bộ code của họ vì làm nghẽn replica; đọc case ở [01-04](../01-truc-kien-truc/01-04-mvcc.md) trước khi dùng `NESTED` trong vòng lặp. Muốn bỏ qua dòng trùng, `INSERT ... ON CONFLICT DO NOTHING` không cần savepoint.

## 4. `readOnly = true` làm gì

- **Hibernate**: không dirty check và không tự flush, bớt CPU và bộ nhớ.
- **PostgreSQL**: transaction mở ở chế độ chỉ đọc. Lab xác nhận `transaction_read_only = on`, và cố ghi thì bị từ chối: `cannot execute INSERT in a read-only transaction` (SQLSTATE 25006).
- **Định tuyến**: nhiều hệ thống dùng nó làm tín hiệu chọn replica. Khi đó xem lại [đọc dữ liệu vừa ghi](../05-phan-tan/05-01-replication-va-read-replica.md).

## 5. Hai người cùng sửa một dòng

Hai transaction cùng đọc `so_tien = 0`, cùng ghi `đọc_được + 1`:

| Cách | Kết quả | `so_tien` cuối |
|---|---|---|
| `READ COMMITTED` | Cả hai commit | **1**, mất một lần cập nhật |
| `REPEATABLE READ` | Một bên `CannotAcquireLockException` | 1, bên kia biết để thử lại |
| `READ COMMITTED` + `@Version` | Một bên `ObjectOptimisticLockingFailureException` | Bên kia biết để thử lại |

Dòng đầu là mặc định của phần lớn ứng dụng Spring trên PostgreSQL, và không có lỗi nào được ghi log. Nếu phép tính đơn giản thì để database tự làm: `UPDATE ... SET so_tien = so_tien + 1`.

Quy tắc trải trên **hai dòng** thì `@Version` và `REPEATABLE READ` đều không đủ. Lab: tổng của đơn 3 và 4 phải không âm, mỗi bên thấy 200 rồi trừ 150 ở một dòng khác nhau.

| Mức | Kết quả | Tổng cuối |
|---|---|---|
| `REPEATABLE READ` | Cả hai commit | **-100** |
| `SERIALIZABLE` | Một bên `CannotAcquireLockException` | 50 |

Cả `REPEATABLE READ` lẫn `SERIALIZABLE` đều đòi hỏi thử lại, và **vòng thử lại phải nằm ngoài transaction**: mỗi lần thử là một transaction mới với snapshot mới. Lý thuyết ở [00-03](../00-nen-tang/00-03-transaction-theory.md).

## 6. N+1

100 đơn, mỗi đơn 3 dòng chi tiết:

| Cách đọc | Số lệnh SQL |
|---|---|
| Duyệt `don.dongs` lazy | 101 |
| `join fetch` | 1 |

Trên máy cá nhân 101 lệnh vẫn nhanh. Mạng giữa pod và DB mất 1 ms mỗi vòng thì đã là 100 ms, cho một trang.

- Sửa: `join fetch`, `@EntityGraph`, hoặc `hibernate.default_batch_fetch_size` để gom thành vài lệnh `IN`.
- `join fetch` hai collection cùng lúc nhân số dòng với nhau; tách làm hai truy vấn.
- Chặn tái phát: bật `hibernate.generate_statistics` trong test và kiểm tra `getPrepareStatementCount()` cho các luồng chính. Ở production, tìm câu có `calls` cao gấp hàng chục lần số request trong `pg_stat_statements`.

Chiều ngược lại cũng nguy hiểm: OpenAI từng có sự cố nghiêm trọng vì một truy vấn do ORM sinh ra join 12 bảng ([05-01](../05-phan-tan/05-01-replication-va-read-replica.md)). Đọc SQL thật mà ORM gửi đi.

## 7. Cách sinh ID quyết định batch

Lưu 1.000 entity với `hibernate.jdbc.batch_size = 50`:

| Chiến lược | Lệnh chuẩn bị | Thời gian |
|---|---|---|
| `IDENTITY` | 1.000 | 727 ms |
| `SEQUENCE`, `allocationSize = 50` | 22 | 65 ms |

Với `IDENTITY`, Hibernate phải chèn ngay để biết ID, nên không gom lô được; cấu hình `batch_size` không báo lỗi, chỉ không có tác dụng. `allocationSize` phải khớp với `INCREMENT BY` của sequence. ID sẽ có khoảng trống, và điều đó bình thường.

## 8. Phân trang

Trang bắt đầu sau dòng thứ một triệu, 20 dòng mỗi trang, có index `(created_at, id)`:

| Cách viết | Page đọc | Thời gian |
|---|---|---|
| `OFFSET 1000000 LIMIT 20` | 59.573 | 109 ms |
| `WHERE (created_at, id) > (?, ?) ... LIMIT 20` | 4 | 0,04 ms |
| `WHERE created_at > ? OR (created_at = ? AND id > ?)` | 59.573 | 67 ms |

`OFFSET` vẫn đọc và bỏ một triệu dòng. Dòng thứ ba tương đương về logic với dòng thứ hai nhưng planner không biến `OR` thành điểm bắt đầu trong index. Nếu framework của bạn sinh ra dạng này, hãy viết SQL tay, hoặc thêm điều kiện thừa `created_at >= ?`.

Khóa phải là duy nhất, nên thêm `id` vào cuối. Đổi lại, keyset không nhảy thẳng tới trang 500 được. Với `OFFSET`, còn một lỗi ít người để ý: có dòng mới chèn vào giữa hai lần tải thì người dùng thấy lặp hoặc sót.

Spring Data có sẵn `Window` và `ScrollPosition.keyset()`; nhớ xem SQL nó sinh ra.

## 9. Bản ghi mới nhất của mỗi nhóm

Câu hỏi rất hay gặp trên diễn đàn. 50.000 khách, 3 triệu đơn, index `(customer_id, created_at)`:

| Cách | Page đọc | Thời gian |
|---|---|---|
| `DISTINCT ON (customer_id) ... ORDER BY customer_id, created_at DESC` | ~3.010.000 | 2.535 ms |
| `LATERAL (... ORDER BY created_at DESC LIMIT 1)` từ bảng khách | ~200.000 | 85 ms |

`DISTINCT ON` đọc mọi đơn. `LATERAL` nhảy thẳng tới đơn mới nhất của từng khách. Khi mỗi nhóm chỉ có vài dòng thì chênh lệch biến mất, và `DISTINCT ON` ngắn gọn hơn.

## 10. Case production

Không tìm được case công khai có đủ nguồn về lỗi `@Transactional`; các bài hiện có phần lớn là hướng dẫn hoặc chuyện kể không tên. Ba case liên quan nằm ở bài khác:

| Hành vi trong bài này | Case | Đọc |
|---|---|---|
| `NESTED` sinh subtransaction | GitLab 2021 | [01-04](../01-truc-kien-truc/01-04-mvcc.md) |
| Một việc cần hai kết nối | Woowahan 2020 | [06-01](06-01-jdbc-va-pool.md) |
| ORM sinh join 12 bảng | OpenAI 2026 | [05-01](../05-phan-tan/05-01-replication-va-read-replica.md) |

**Tự kiểm tra trên hệ thống của bạn:** viết một test cho mỗi luồng ghi quan trọng, ép ném lỗi ở bước cuối, rồi kiểm tra database không còn dòng nào. Test này bắt được cả ba lỗi ở §1, §2 và §3.

## 11. Câu hỏi tự kiểm

1. `@Transactional(isolation = SERIALIZABLE)` ở phương thức được gọi từ một `@Transactional` thường. Mức thật là gì?
2. Đặt `@Retryable` và `@Transactional` trên cùng phương thức. Cần kiểm tra điều gì?
3. Vì sao `@Version` không chặn được trường hợp hai dòng ở §5?
4. Người dùng cần nhảy tới trang 500. Còn dùng keyset được không?

??? note "Gợi ý"
    1. Mức của transaction ngoài. Khai báo ở trong bị bỏ qua.
    2. Thứ tự proxy: retry phải bọc ngoài transaction, nếu không sẽ thử lại trong một transaction đã hỏng.
    3. Mỗi bên sửa một dòng khác nhau nên không có version nào xung đột.
    4. Không trực tiếp. Hỏi lại nhu cầu: thường người dùng cần lọc hoặc nhảy theo ngày, mà keyset làm được.

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Spring Framework, [Transaction Propagation](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/tx-propagation.html), [Using @Transactional](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html)
- Markus Winand, [We need tool support for keyset pagination](https://use-the-index-luke.com/no-offset)
- PostgreSQL 19, [Transaction Isolation](https://www.postgresql.org/docs/19/transaction-iso.html)
- Câu hỏi gốc: [bản ghi mới nhất theo nhóm](https://dba.stackexchange.com/questions/49540)
