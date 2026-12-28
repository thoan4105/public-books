# 05-01: Replication và read replica

Người dùng đổi địa chỉ giao hàng, bấm lưu, trang tải lại và hiện địa chỉ cũ. Họ sửa lần nữa. Lần này đúng. Log không có lỗi nào: lệnh ghi vào primary thành công, lệnh đọc từ replica cũng thành công.

Ở chiều ngược lại, OpenAI phục vụ hàng triệu truy vấn mỗi giây bằng đúng một primary và gần 50 replica. Cùng một công cụ; khác nhau ở chỗ biết câu nào được phép đọc dữ liệu cũ.

!!! info "Phiên bản"
    Đối chiếu tài liệu PostgreSQL 19 ngày 2026-12-28. Số đo lấy từ `labs/database/09-replica.sh`: hai container trên cùng một máy, nên độ trễ mạng gần bằng 0.

---

## 1. Vật lý và logic

| | Vật lý (streaming) | Logic (publication/subscription) |
|---|---|---|
| Gửi gì | WAL: thay đổi ở mức page | Thay đổi ở mức dòng, giải mã từ WAL |
| Phạm vi | Cả cụm | Từng bảng |
| Bên nhận | Giống hệt từng byte, chỉ đọc | Database độc lập, ghi được |
| Khác phiên bản lớn | Không | Có, nên dùng để nâng cấp gần như không dừng |
| Rủi ro riêng | Lỗi xóa nhầm được chép ngay | DDL không tự chép; ghi hai nơi có thể xung đột |

InnoDB/MySQL dùng binlog (mức dòng) kèm GTID; Oracle dùng Data Guard cho vật lý, GoldenGate cho logic.

## 2. Commit chờ tới đâu

`synchronous_commit` chỉ có ý nghĩa đầy đủ khi đã đặt `synchronous_standby_names`:

| Mức | Commit trả về khi | Primary chết hẳn thì mất gì | Lab |
|---|---|---|---|
| `off` | Chưa cần ghi đĩa | Tối đa khoảng 3 × `wal_writer_delay`, kể cả khi chỉ restart đột ngột | 0,08 ms |
| `local` | Primary đã flush | Phần standby chưa nhận | 5,0 ms |
| `remote_write` | Standby đã nhận và ghi vào OS | Chỉ mất nếu standby cũng sập hệ điều hành | 5,3 ms |
| `on` (mặc định) | Standby đã flush | Không mất | 6,1 ms |
| `remote_apply` | Standby đã áp, đọc là thấy | Không mất | 6,1 ms |

Phần lớn thời gian trong lab là flush đĩa. Trên mạng thật, từ `remote_write` trở xuống cộng thêm một vòng đi về: hai vùng cách nhau 60 ms thì mỗi commit ít nhất 60 ms.

Không có `synchronous_standby_names` thì `on` chỉ đảm bảo tới đĩa của primary. Rất nhiều hệ thống đang chạy như vậy mà tưởng là đồng bộ.

`synchronous_commit` đặt được theo từng transaction: `SET LOCAL synchronous_commit = off` cho log lượt xem, giữ `on` cho thanh toán.

### Một standby đồng bộ là một điểm chết

Lab tắt standby đồng bộ duy nhất rồi `INSERT` với `statement_timeout = 2s`:

```
sau 5 giây, statement_timeout=2s: active | SyncRep | INSERT INTO r VALUES (6001, 1)
WARNING:  canceling wait for synchronous replication due to user request
DETAIL:  The transaction has already committed locally, but might not have been replicated to the standby.
dòng 6001 trên primary: 1
```

Hai điều đáng nhớ:

- `statement_timeout` **không** cắt được lúc chờ này. Lần chạy đầu của lab đứng yên hơn 3 phút cho tới khi bị hủy bằng tay.
- Hủy chờ không có nghĩa là rollback. Dòng đã commit ở primary. Ứng dụng thử lại mà không có khóa idempotency thì ghi hai lần.

Dùng ít nhất hai ứng viên: `synchronous_standby_names = 'ANY 1 (a, b)'`.

## 3. Đọc lại dữ liệu vừa ghi

| Cách | Ưu | Nhược |
|---|---|---|
| Đọc primary trong N giây sau khi ghi | Đơn giản, đủ cho đa số | N là phỏng đoán; lag vượt N là sai |
| Đọc primary cho màn hình của chính người vừa ghi | Đúng ngữ nghĩa | Phải phân loại từng truy vấn |
| `remote_apply` | Ứng dụng không phải sửa | Mọi commit chờ replica chậm nhất trong nhóm đồng bộ |
| Chờ theo LSN | Chính xác, chỉ chờ khi cần | Phải truyền LSN theo phiên người dùng |

Từ PG19 cách cuối có sẵn trong SQL:

```sql
-- primary, ngay sau khi commit
SELECT pg_current_wal_insert_lsn();       -- lưu vào session/cookie, ví dụ 0/5A3F2B0

-- replica, trước khi đọc
WAIT FOR LSN '0/5A3F2B0' WITH (MODE 'standby_replay', TIMEOUT '200ms', NO_THROW);
-- success → đọc ở đây;  timeout → chuyển sang primary
```

Lab tạm dừng replica: đọc ngay thấy 0 dòng, `WAIT FOR` trả `timeout` sau 1 giây; cho chạy tiếp thì trả `success` và đọc được 1 dòng. Trước PG19, so `pg_last_wal_replay_lsn()` trong ứng dụng.

Còn một bẫy nữa: hai lần đọc rơi vào hai replica khác nhau có thể **đi lùi thời gian**, bình luận vừa hiện lại biến mất. Gắn mỗi phiên vào một replica để tránh.

Với Spring, `@Transactional(readOnly = true)` thường được dùng làm tín hiệu chọn replica. Đừng để một phương thức `readOnly` được gọi ngay sau khi ghi mà không có một trong các cách trên.

## 4. Truy vấn dài trên standby

Standby phải áp WAL dọn dẹp của primary. Nếu một truy vấn trên standby còn cần dòng sắp bị dọn thì một bên phải nhường. Mặc định standby chờ `max_standby_streaming_delay` = 30 giây rồi hủy truy vấn:

```
ERROR:  canceling statement due to conflict with recovery
DETAIL:  User query might have needed to see row versions that must be removed.
```

| Lựa chọn | Giá phải trả |
|---|---|
| Để bị hủy, ứng dụng thử lại | Báo cáo dài có thể không bao giờ xong |
| Tăng `max_standby_streaming_delay` | Replica đó tụt lại đúng bằng thời gian truy vấn |
| `hot_standby_feedback = on` (mặc định `off`) | Truy vấn trên replica chặn VACUUM ở primary, y như một transaction dài tại chỗ ([01-04](../01-truc-kien-truc/01-04-mvcc.md)) |
| Replica riêng cho báo cáo | Thêm máy. Thường là cách sạch nhất |

## 5. Slot giữ WAL

Slot đảm bảo primary không xóa WAL mà replica chưa nhận. Replica chết thì primary giữ **mãi**. Lab tắt standby rồi ghi 3 triệu dòng:

```
slot_name | active | giu_lai | wal_status
standby1  | f      | 104 kB  | reserved
standby1  | f      | 459 MB  | reserved       ← sau khi ghi
standby1  | t      | 0 bytes | reserved       ← standby quay lại, bắt kịp
```

Không có slot thì ngược lại: WAL bị xóa sớm, replica phải dựng lại từ đầu. Đó là khởi đầu chuỗi sự cố GitLab 2017 ([04-02](../04-van-hanh/04-02-backup-va-khoi-phuc.md)). Giải pháp là slot **có trần**:

| Tham số | Mặc định | Tác dụng |
|---|---|---|
| `max_slot_wal_keep_size` | -1, không giới hạn | Vượt trần thì bỏ slot, cứu primary, hy sinh replica |
| `idle_replication_slot_timeout` (PG18+) | 0, tắt | Vô hiệu slot không dùng quá lâu, xét khi checkpoint |

Người quên slot thường không phải replica mà là connector CDC đã gỡ từ quý trước. Mỗi slot cần một người chịu trách nhiệm.

---

## 6. Case production

### OpenAI, 01/2026: một primary, gần 50 replica

**Bối cảnh.** ChatGPT và API dùng một Azure PostgreSQL làm nơi ghi duy nhất, gần 50 replica ở nhiều vùng, hàng triệu truy vấn mỗi giây, tải tăng hơn 10 lần trong một năm. Bài do kỹ sư của họ công bố ngày 22/01/2026.

**Triệu chứng.** Nhiều sự cố nghiêm trọng có cùng kịch bản: cache hỏng, một truy vấn join nặng tăng đột biến, hoặc tính năng mới ghi dồn dập; DB bão hòa, truy vấn timeout, client thử lại, tải càng tăng.

**Cơ chế.** Replica nhân được khả năng đọc, không nhân được khả năng ghi: mọi replica đều phải áp lại toàn bộ lượng ghi. Và primary phải gửi WAL cho từng replica, nên thêm replica cũng tốn CPU và băng thông của primary.

**Cách xử lý.**

- Giữ primary rảnh: đẩy mọi truy vấn đọc có thể sang replica; việc ghi nhiều và chia được thì chuyển sang hệ khác (Cosmos DB). Bảng mới không được tạo ở cụm này.
- Tách replica theo mức ưu tiên, để tính năng phụ không kéo sập tính năng chính.
- PgBouncer đặt cùng vùng với client và replica: thời gian mở kết nối trung bình từ 50 ms xuống 5 ms.
- Khi cache hụt, chỉ một request được đi lấy dữ liệu cho mỗi khóa, các request khác chờ.
- Giới hạn tốc độ ở nhiều tầng, chặn được từng mẫu truy vấn. Đổi schema có timeout 5 giây và không được viết lại bảng.
- Đang thử cascading replication để vượt mốc 50 replica.

**Kết quả họ công bố.** p99 phía client ở mức hơn chục mili giây, độ sẵn sàng năm số 9, một sự cố SEV-0 liên quan PostgreSQL trong 12 tháng.

**Áp vào hệ thống của bạn.** Phân loại 20 truy vấn đọc nặng nhất: câu nào chịu được dữ liệu cũ 1 giây, câu nào không, câu nào nằm trong transaction ghi. Rồi thử câu hỏi: primary chết 10 phút thì màn hình nào vẫn dùng được? OpenAI chuyển được các luồng đọc quan trọng sang replica nên mất primary không còn là sự cố cao nhất.

**Giới hạn.** Tải của họ nghiêng hẳn về đọc, và nhà cung cấp cloud cùng tham gia xử lý. Hệ thống ghi nhiều sẽ chạm trần sớm hơn nhiều; xem [05-03](05-03-sharding.md).

---

## 7. Câu hỏi tự kiểm

1. Ứng dụng nhận timeout khi `COMMIT` với standby đồng bộ. Dữ liệu đã ghi chưa?
2. Một primary, ba replica, lag trung bình 200 ms, p99 2 giây. Thiết kế đọc lại dữ liệu vừa ghi thế nào?
3. Bật `hot_standby_feedback` xong bảng ở primary phình lên. Nối các mắt xích.
4. Ghi tăng gấp đôi, thêm replica có giúp không?

??? note "Gợi ý"
    1. Không biết được. Phải thiết kế để thử lại an toàn: khóa idempotency hoặc đọc lại trạng thái.
    2. Truyền LSN và chờ tối đa vài trăm ms, quá thì đọc primary. "Đọc primary trong 2 giây" vẫn sai ở 1% trường hợp.
    3. Truy vấn dài trên replica → gửi xmin về primary → horizon đứng yên → VACUUM không dọn được → bloat.
    4. Không. Mỗi replica cũng phải áp lượng ghi gấp đôi.

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- OpenAI, [Scaling PostgreSQL to power 800 million ChatGPT users](https://openai.com/index/scaling-postgresql/)
- PostgreSQL 19, [Write Ahead Log: synchronous_commit](https://www.postgresql.org/docs/19/runtime-config-wal.html)
- PostgreSQL 19, [Replication settings](https://www.postgresql.org/docs/19/runtime-config-replication.html)
- PostgreSQL 19, [Hot Standby](https://www.postgresql.org/docs/19/hot-standby.html), [WAIT FOR](https://www.postgresql.org/docs/19/sql-wait.html)
