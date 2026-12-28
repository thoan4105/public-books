# 00-03 — Lý thuyết transaction & isolation

> Đây là phần duy nhất trong bộ tài liệu mà **định nghĩa quan trọng hơn cơ chế**. Lý do: tên gọi của isolation level trong sản phẩm thực tế không khớp với định nghĩa lý thuyết, và ba engine đặt tên khác nhau cho những thứ giống nhau — và giống nhau cho những thứ khác nhau.

!!! info "Phiên bản"
    Đã rà lại theo tài liệu PostgreSQL 19 ngày 2026-12-28. Phần MySQL dựa trên báo cáo Jepsen cho 8.0.34; phần Spring theo Framework 7. Kịch bản write skew đã chạy lại bằng `labs/database/app`.

---

## 1. Khái niệm

### 1.1 ANSI SQL-92 định nghĩa isolation level bằng anomaly — và đó là sai lầm lịch sử

Chuẩn ANSI định nghĩa 4 level bằng cách liệt kê anomaly nào bị cấm:

| Level | Dirty read | Non-repeatable read | Phantom |
|---|---|---|---|
| READ UNCOMMITTED | Có thể | Có thể | Có thể |
| READ COMMITTED | Không | Có thể | Có thể |
| REPEATABLE READ | Không | Không | Có thể |
| SERIALIZABLE | Không | Không | Không |

Vấn đề: bảng này được viết với giả định ngầm rằng engine dùng **two-phase locking**. Khi MVCC ra đời, xuất hiện những anomaly mà bảng này không liệt kê — quan trọng nhất là **write skew** và **lost update**. Bài báo *"A Critique of ANSI SQL Isolation Levels"* (Berenson et al., 1995) chỉ ra chính xác điều này và đề xuất Snapshot Isolation như một level riêng nằm ngoài thang ANSI.

**Hệ quả thực tế:** `REPEATABLE READ` của PostgreSQL là Snapshot Isolation. `SERIALIZABLE` của Oracle cũng là Snapshot Isolation. Còn `REPEATABLE READ` của InnoDB **yếu hơn** Snapshot Isolation: nó đọc theo snapshot nhưng ghi lên bản mới nhất, và vẫn cho phép lost update (§7). Tên giống nhau, ngữ nghĩa khác nhau.

### 1.2 Danh sách anomaly đầy đủ

| Anomaly | Định nghĩa | Bị chặn bởi |
|---|---|---|
| **Dirty read** | Đọc dữ liệu của tx chưa commit | RC trở lên (mọi engine MVCC đều chặn mặc định) |
| **Non-repeatable read** | Đọc cùng row hai lần ra hai giá trị | RR / SI |
| **Phantom** | Đọc cùng *điều kiện* hai lần ra khác số row | RR trong MVCC (snapshot cố định); RR trong 2PL cần predicate lock |
| **Lost update** | Hai tx cùng đọc-sửa-ghi một row, một update biến mất | SI (first-updater-wins) hoặc `SELECT FOR UPDATE`. **Không** bị chặn bởi `REPEATABLE READ` của MySQL |
| **Write skew** | Hai tx đọc chung một tập, mỗi tx ghi row *khác nhau*, kết quả vi phạm ràng buộc trên tập đó | **Chỉ** serializable thật (SSI hoặc 2PL) |
| **Read-only anomaly** | Một tx chỉ đọc cũng có thể thấy trạng thái không serializable | Chỉ SSI |

Hai dòng cuối là phần mà đa số engineer chưa từng gặp trong tài liệu chính thức, và là nguồn của những bug "không thể tái hiện" trong hệ thống có concurrency cao.

---

## 2. Cơ chế

### 2.1 Serializability là gì, chính xác

**Định nghĩa:** một lịch trình (schedule) thực thi đồng thời là *serializable* nếu kết quả của nó tương đương với **một** lịch trình tuần tự nào đó của cùng tập transaction.

Chú ý hai điều thường bị hiểu sai:

- Không yêu cầu tương đương với thứ tự *thực tế* chúng bắt đầu. Chỉ cần tồn tại **một** thứ tự tuần tự nào đó cho ra kết quả tương đương.
- Serializable ≠ linearizable. Serializable nói về *thứ tự tương đương*, linearizable nói về *thời gian thực*. Một hệ serializable có thể trả về dữ liệu cũ. Gộp hai khái niệm này là nhầm lẫn phổ biến khi bước sang distributed systems (xem [`05-phan-tan/`](../05-phan-tan/README.md)).

### 2.2 Conflict serializability và precedence graph

Cách kiểm tra thực dụng: dựng đồ thị phụ thuộc.

- Mỗi transaction là một node.
- Vẽ cạnh `T1 → T2` nếu T1 thực hiện thao tác xung đột **trước** T2 trên cùng data item. Ba loại xung đột: `write-read` (rw của T2 đọc cái T1 ghi), `read-write`, `write-write`.

> Lịch trình là conflict-serializable ⟺ đồ thị **không có chu trình**.

Đây chính là nền tảng của SSI trong PostgreSQL: nó không xây đồ thị đầy đủ (quá tốn kém), mà phát hiện một cấu trúc con cần thiết cho chu trình.

### 2.3 Snapshot Isolation — cơ chế và lỗ hổng

**Cơ chế:**

1. Khi transaction bắt đầu (hoặc khi statement đầu tiên chạy), chụp một snapshot của DB tại một thời điểm logic.
2. Mọi lần đọc đều nhìn snapshot đó, bất kể ai ghi gì sau đó.
3. Khi ghi: nếu transaction khác đã sửa và commit **cùng row** đó sau snapshot của mình → abort. PostgreSQL kiểm tra ngay lúc `UPDATE` (first-updater-wins); định nghĩa gốc kiểm tra lúc commit (first-committer-wins).

**Chặn được:** dirty read, non-repeatable read, phantom (nhờ snapshot cố định), lost update (nhờ bước 3).

**Không chặn được write skew.** Vì cơ chế phát hiện xung đột ở bước 3 chỉ nhìn **write set**, không nhìn **read set**.

```
Ràng buộc: luôn có ít nhất 1 bác sĩ trực. Hiện có Alice và Bob.

T1: BEGIN;
    SELECT count(*) FROM doctors WHERE on_call = true;   -- thấy 2
    -- 2 > 1, an toàn, cho Alice nghỉ
T2:              BEGIN;
                 SELECT count(*) FROM doctors WHERE on_call = true;  -- cũng thấy 2
                 -- 2 > 1, an toàn, cho Bob nghỉ
T1: UPDATE doctors SET on_call = false WHERE name = 'Alice';
T2:              UPDATE doctors SET on_call = false WHERE name = 'Bob';
T1: COMMIT;      -- OK
T2:              COMMIT;   -- OK, vì row Bob không ai đụng
                 -- → 0 bác sĩ trực. Ràng buộc vỡ.
```

Không có write-write conflict vì hai row khác nhau. Cái bị vi phạm nằm ở *tập hợp* được đọc, mà SI không theo dõi.

### 2.4 SSI — cách PostgreSQL vá lỗ hổng

Serializable Snapshot Isolation (Cahill, 2008; PostgreSQL 9.1+) dựa trên một định lý:

> Trong mọi chu trình của đồ thị phụ thuộc dưới SI, luôn tồn tại **hai cạnh rw-dependency liên tiếp** — một transaction vừa là "pivot" nhận vào một cạnh rw và phát ra một cạnh rw.

Vậy thay vì dựng cả đồ thị, chỉ cần theo dõi **rw-dependency** (T1 đọc cái mà T2 sau đó ghi đè) và phát hiện cấu trúc `Tin → Tpivot → Tout`. Thấy cấu trúc đó → abort một trong ba.

Chi phí:

- Cần theo dõi read set → **predicate lock** (SIREAD lock) trên tuple/page/relation. PostgreSQL nâng cấp độ chi tiết (tuple → page → relation) khi số lock vượt ngưỡng — tương tự lock escalation, và làm tăng false positive.
- Điều kiện phát hiện là *cần* nhưng không *đủ* → có **false positive**: transaction bị abort dù thực ra vẫn serializable.

**Hệ quả bắt buộc cho application:** khi dùng `SERIALIZABLE` trên PostgreSQL, app **phải** có retry loop cho `SQLSTATE 40001`. Không phải "nên có". Đây là một phần của contract.

```java
@Retryable(
    retryFor = PessimisticLockingFailureException.class,   // lớp cha của CannotAcquireLockException
    maxAttempts = 5,
    backoff = @Backoff(delay = 20, multiplier = 2, random = true)
)
@Transactional(isolation = Isolation.SERIALIZABLE)
public void transfer(...) { ... }
```

`CannotSerializeTransactionException` trong nhiều ví dụ cũ đã bị đánh dấu lỗi thời từ Spring 6.0.3. Lab với Spring Boot 4.2 nhận `CannotAcquireLockException` cho cả lỗi 40001 ở `REPEATABLE READ` lẫn `SERIALIZABLE`.

Lưu ý: retry phải bọc **toàn bộ** transaction, kể cả phần đọc. Retry chỉ statement bị lỗi là vô nghĩa vì snapshot đã hỏng. Đây là lý do `@Retryable` phải nằm **ngoài** `@Transactional` về mặt thứ tự proxy — đặt sai thì retry chạy trong transaction đã abort và fail ngay.

### 2.5 Ba engine, ba câu trả lời

| | PostgreSQL | InnoDB | Oracle |
|---|---|---|---|
| Mặc định | READ COMMITTED | REPEATABLE READ | READ COMMITTED |
| RC hoạt động thế nào | Snapshot mới **mỗi statement** | Read view mới mỗi statement | Snapshot mỗi statement (SCN) |
| RR / SI | `REPEATABLE READ` = SI | Đọc theo snapshot, ghi lên bản mới nhất, thêm gap lock. **Yếu hơn SI** | không có level riêng |
| Level cao nhất | `SERIALIZABLE` = **SSI thật** | `SERIALIZABLE` = biến mọi SELECT thành shared lock (2PL) | `SERIALIZABLE` = **chỉ là SI** |
| Chặn write skew? | Có (có false positive) | Có (throughput sụp) | **Không** |
| App phải làm gì | Retry `40001` | Chấp nhận lock contention / deadlock | Tự dùng `SELECT FOR UPDATE` hoặc constraint |

**Ba điểm quan trọng nhất của bảng này:**

1. **Oracle `SERIALIZABLE` không serializable.** Nó là SI. Nếu bạn dựa vào cái tên, bạn sẽ viết code sai. Đây là bẫy lớn nhất khi chuyển từ PostgreSQL sang Oracle.

2. **InnoDB `REPEATABLE READ` không phải SI.** Hai transaction cùng đọc rồi cùng ghi một row thì cả hai đều commit, một lần cập nhật mất, không lỗi nào. MariaDB có `innodb_snapshot_isolation`: khi bật, transaction ghi lên dòng đã đổi sau snapshot sẽ nhận lỗi và bị rollback. Ngoài ra InnoDB bổ sung **gap lock / next-key lock** cho các câu đọc có khoá (`SELECT ... FOR UPDATE`, và mọi `UPDATE`/`DELETE`). Điều này chặn được một số phantom ở mức ghi, nhưng đổi lại sinh ra deadlock ở những chỗ hoàn toàn bất ngờ — xem [`01-05-locking-concurrency.md`](../01-truc-kien-truc/01-05-locking-concurrency.md).

3. **PostgreSQL RC tạo snapshot mới mỗi statement**, nên trong một transaction, hai `SELECT` giống hệt nhau có thể ra kết quả khác. Rất nhiều bug logic "chỉ xảy ra lúc tải cao" bắt nguồn từ chỗ này khi code giả định transaction = một cái nhìn nhất quán.

### 2.6 Cách xử lý write skew nếu không dùng SSI

Xếp theo thứ tự nên ưu tiên:

| Cách | Cơ chế | Khi nào dùng |
|---|---|---|
| **Constraint ở tầng DB** | `CHECK`, `UNIQUE`, `EXCLUDE USING gist` | Tốt nhất khi ràng buộc biểu diễn được. Không phụ thuộc isolation level. |
| **Materializing the conflict** | Tạo một row đại diện cho "tài nguyên bị tranh chấp" và khoá nó | Khi ràng buộc trải trên nhiều row (ví dụ: row `shift_20260827` để khoá cả ca trực) |
| **`SELECT ... FOR UPDATE`** trên toàn bộ read set | Biến read set thành write set → SI phát hiện được | Đơn giản, nhưng phải khoá *đúng* tập; sót một row là hỏng |
| **SERIALIZABLE + retry** | Để engine lo | PostgreSQL. Chi phí là abort rate, cần đo. |
| **Serialize ở tầng app** (advisory lock, Redis lock) | Đẩy ra ngoài DB | Chỉ khi các cách trên không khả thi; thêm một failure mode mới |

---

## 3. Observable

**Tái hiện write skew trên PostgreSQL** (2 session):

```sql
-- setup
CREATE TABLE doctors(name text PRIMARY KEY, on_call boolean);
INSERT INTO doctors VALUES ('alice', true), ('bob', true);

-- session 1                          -- session 2
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT count(*) FROM doctors
  WHERE on_call;                      BEGIN ISOLATION LEVEL REPEATABLE READ;
                                      SELECT count(*) FROM doctors
                                        WHERE on_call;
UPDATE doctors SET on_call=false
  WHERE name='alice';                 UPDATE doctors SET on_call=false
                                        WHERE name='bob';
COMMIT;                               COMMIT;   -- thành công!

SELECT count(*) FROM doctors WHERE on_call;   -- 0
```

Đổi `REPEATABLE READ` → `SERIALIZABLE` và chạy lại: session 2 nhận
`ERROR: could not serialize access due to read/write dependencies among transactions`.

**Đo chi phí SSI:** PostgreSQL không có bộ đếm riêng cho lỗi 40001. Đếm ở tầng ứng dụng theo SQLSTATE, và so với tổng rollback:
```sql
SELECT xact_commit, xact_rollback, deadlocks FROM pg_stat_database WHERE datname = current_database();
```

**InnoDB:**
```sql
SELECT * FROM performance_schema.data_locks;         -- thấy rõ gap lock
SELECT * FROM performance_schema.data_lock_waits;
SHOW ENGINE INNODB STATUS\G                          -- LATEST DETECTED DEADLOCK
```

**Oracle:**
```sql
-- Xác nhận SERIALIZABLE của Oracle KHÔNG chặn write skew: chạy lại kịch bản trên
ALTER SESSION SET ISOLATION_LEVEL = SERIALIZABLE;
-- cả hai tx commit thành công → tự tay chứng minh
```

---

## 4. Trade-off

| Lựa chọn | Được | Mất |
|---|---|---|
| READ COMMITTED | Throughput cao nhất, ít abort | Không nhất quán trong transaction; app phải tự lo |
| Snapshot Isolation | Đọc nhất quán, không chặn writer | Write skew |
| SSI (PostgreSQL) | Đúng theo lý thuyết, không cần khoá đọc | Abort rate; bắt buộc retry logic; tốn bộ nhớ theo dõi predicate |
| 2PL Serializable (InnoDB) | Đúng, dễ hiểu | Throughput sụp, deadlock nhiều |
| SI + `FOR UPDATE` thủ công | Kiểm soát chi tiết, chi phí thấp | Dễ sót; đúng/sai phụ thuộc kỷ luật của dev |
| Constraint ở DB | Không thể sai, không phụ thuộc isolation | Không phải ràng buộc nào cũng biểu diễn được |

---

## 5. Best practices

- **Mặc định READ COMMITTED**, nâng level chỉ cho những transaction thực sự cần. Nâng toàn cục là tối ưu hoá sai chỗ.
- **Ưu tiên constraint hơn isolation level.** `EXCLUDE USING gist` cho booking không chồng lấn mạnh hơn mọi mức isolation, và không có false positive.
- Nếu dùng `SERIALIZABLE` trên PostgreSQL: retry loop có exponential backoff **+ jitter**. Không có jitter thì các transaction bị abort sẽ retry đồng loạt và va nhau lần nữa.
- Trong Spring: đặt `@Retryable` ở tầng **ngoài** `@Transactional`. Nếu cùng một bean thì self-invocation làm proxy không chạy — bug kinh điển.
- Giữ transaction **ngắn**. Mọi cơ chế trên đều xấu đi theo độ dài transaction: SI giữ snapshot cản VACUUM/purge, SSI giữ predicate lock, 2PL giữ row lock.
- Viết ra **bất biến nghiệp vụ** (business invariant) một cách tường minh trước khi chọn isolation. Nếu không phát biểu được bất biến thì không thể biết mình có đang vi phạm nó không.

---

## 6. Lỗi thường gặp trong production

**6.1 Tin vào tên `SERIALIZABLE` của Oracle**
Code viết cho PostgreSQL SSI, port sang Oracle, giữ nguyên `SERIALIZABLE` → write skew âm thầm xảy ra, không có exception nào, dữ liệu sai dần. Đây là loại bug tệ nhất: không có tín hiệu.

**6.2 Kiểm tra rồi mới ghi (check-then-act)**
```java
if (accountRepo.getBalance(id) >= amount) {   // đọc
    accountRepo.withdraw(id, amount);          // ghi
}
```
Dưới RC, giữa hai dòng có thể có tx khác rút tiền. Sửa đúng: `UPDATE ... SET balance = balance - ? WHERE id = ? AND balance >= ?` rồi kiểm tra số row bị ảnh hưởng — biến check-then-act thành một thao tác nguyên tử ở tầng DB.

**6.3 `SELECT FOR UPDATE` không đủ rộng**
Khoá row A rồi kiểm tra điều kiện dựa trên A và B, nhưng không khoá B. Write skew vẫn xảy ra. Quy tắc: nếu quyết định dựa trên tập S, phải khoá toàn bộ S.

**6.4 Đặt `@Retryable` sai chỗ trong Spring**
```java
@Service
class X {
    @Transactional public void a() { b(); }        // proxy không áp dụng cho b()
    @Retryable  public void b() { ... }
}
```
Self-invocation → `@Retryable` bị bỏ qua hoàn toàn. Và ngay cả khi proxy chạy, retry *bên trong* transaction đã abort là vô nghĩa.

**6.5 Transaction dài trong tầng app**
```java
@Transactional
public void process() {
    var data = repo.load();
    var result = externalApi.call(data);   // 3 giây
    repo.save(result);
}
```
Transaction sống 3 giây, giữ snapshot 3 giây. Trên PostgreSQL: chặn VACUUM. Trên Oracle: tiêu tốn undo retention. Trên InnoDB: history list dài ra. Gọi HTTP bên trong transaction là anti-pattern độc lập với isolation level.

**6.6 Dùng RR để "cho an toàn hơn"**
Trên InnoDB, chuyển từ RC lên RR bật gap lock cho các câu ghi → deadlock rate tăng đột biến trên bảng có index thưa. "An toàn hơn" trên giấy, kém ổn định hơn trong thực tế.

---

## 7. Case production

### Jepsen kiểm tra MySQL và PostgreSQL

**Bối cảnh.** Jepsen chạy hàng loạt transaction ngẫu nhiên rồi dùng công cụ Elle dựng lại đồ thị phụ thuộc (§2.2) để tìm chu trình. Đây là phép thử độc lập cho lời hứa của database, không phải đọc tài liệu.

**MySQL 8.0.34 (12/2023).** Ở `REPEATABLE READ`, mức mặc định, họ tìm thấy trên một node khỏe mạnh:

- lost update;
- G-single và G2-item, tức các chu trình mà mức cùng tên theo định nghĩa của Adya phải cấm;
- vi phạm nhất quán nội bộ: một transaction đọc lại dữ liệu và thấy kết quả không khớp với chính những gì nó đã thấy trước đó.

**PostgreSQL 12.3 (06/2020).** Ở `SERIALIZABLE` họ tìm thấy một lỗi G2-item thật, đã được vá ở bản phụ kế tiếp. Ở `REPEATABLE READ`, hành vi đúng là Snapshot Isolation, tức cho phép write skew.

**Tái hiện trong lab** (Spring Boot, PostgreSQL 19):

| Kịch bản | Mức | Kết quả |
|---|---|---|
| Hai bên đọc 0 rồi ghi 1 | `READ COMMITTED` | Cả hai commit, mất một lần cập nhật |
| Như trên | `REPEATABLE READ` | Một bên nhận `CannotAcquireLockException` |
| Write skew | `REPEATABLE READ` | Cả hai commit, tổng thành -100 |
| Write skew | `SERIALIZABLE` | Một bên bị từ chối, tổng còn 50 |

**Áp vào hệ thống của bạn.** Tìm mọi chỗ code đọc một số, tính trong Java, rồi ghi lại. Với mỗi chỗ, trả lời: nếu hai request chạy cùng lúc thì ai bị từ chối? Không có câu trả lời nghĩa là đang mất dữ liệu lúc cao tải. Chọn một trong ba: `UPDATE ... SET x = x + ?`, `@Version`, hoặc `SELECT ... FOR UPDATE`.

Đội chuyển từ PostgreSQL sang MySQL cần lưu ý: code dựa vào `REPEATABLE READ` để chặn lost update sẽ **im lặng** ngừng hoạt động.

**Giới hạn.** Jepsen chứng minh được lỗi tồn tại, không chứng minh được là không còn lỗi.

---

## 8. Câu hỏi Senior/Architect

1. Vì sao Snapshot Isolation không chặn được write skew? Trả lời bằng cơ chế phát hiện xung đột, không bằng ví dụ.
2. SSI chỉ theo dõi rw-dependency chứ không dựng cả precedence graph. Định lý nào cho phép làm vậy, và cái giá của việc đơn giản hoá đó là gì?
3. Cho một hệ thống booking phòng họp không được trùng giờ. So sánh 4 giải pháp (SERIALIZABLE, `FOR UPDATE`, `EXCLUDE` constraint, distributed lock) theo đúng/sai, throughput, độ phức tạp vận hành, và hành vi khi có nhiều instance app.
4. `REPEATABLE READ` của PostgreSQL và của InnoDB khác nhau ở điểm nào? Đưa một câu SQL cho kết quả khác nhau giữa hai engine.
5. Vì sao PostgreSQL RC tạo snapshot mới mỗi statement mà không phải mỗi transaction? Điều đó làm gì hỏng nếu code giả định ngược lại?
6. Hệ thống dùng `SERIALIZABLE` có abort rate 15%. Chẩn đoán: những nguyên nhân nào có thể gây ra, và làm sao phân biệt false positive của SSI với xung đột thật?
7. Serializable và linearizable khác nhau chỗ nào? Cho một ví dụ mà hệ thống serializable trả về dữ liệu cũ một cách hợp lệ.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Jepsen, [MySQL 8.0.34](https://jepsen.io/analyses/mysql-8.0.34) (19/12/2023), [PostgreSQL 12.3](https://jepsen.io/analyses/postgresql-12.3)
- PostgreSQL 19, [Transaction Isolation](https://www.postgresql.org/docs/19/transaction-iso.html)
- MySQL 8.4, [InnoDB Transaction Isolation Levels](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/innodb-transaction-isolation-levels.html)
- MariaDB, [InnoDB System Variables](https://mariadb.com/docs/server/server-usage/storage-engines/innodb/innodb-system-variables) (`innodb_snapshot_isolation`)
