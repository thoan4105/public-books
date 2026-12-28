# 05-03: Sharding

Giữa năm 2020, VACUUM trên database của Notion bắt đầu đứng lại thường xuyên. Đĩa đầy thì mua thêm được. Cái đáng sợ hơn là cạn transaction ID, vì khi đó PostgreSQL từ chối mọi lệnh ghi. Tăng cỡ máy không giải quyết được.

Họ chia dữ liệu ra 480 shard. Sao lại 480, và vì sao sau này họ ước đã làm sớm hơn?

!!! info "Phiên bản"
    Hai case dựa trên bài của chính kỹ sư Notion (06/10/2021) và Figma (2024). Bài này không có lab: chia shard trên một máy cá nhân không cho thấy được phần khó.

---

## 1. Khi nào

Sharding lấy đi những thứ bạn đang dùng miễn phí: join tùy ý, khóa ngoại, unique toàn cục, transaction trên mọi bảng. Chỉ làm khi đã chạm một trong các trần mà replica và máy lớn không gỡ được:

- Lượng **ghi** vượt khả năng một primary (IOPS, WAL).
- Một bảng lớn tới mức VACUUM, tạo index hay đổi schema không còn chạy xong kịp.
- Cần cách ly dữ liệu theo vùng hoặc theo khách hàng.

Trước đó nên thử, theo thứ tự rẻ dần tới đắt dần: bỏ ghi thừa và index thừa; partition trong cùng database (giúp VACUUM và xóa dữ liệu cũ, không giúp trần ghi); **tách dọc**, tức chuyển từng nhóm bảng sang database khác.

Bắt đầu **trước khi** cần. Notion viết rằng vì đợi tới lúc DB đã quá tải nên họ không dùng được logical replication để di trú: nó không theo kịp lượng ghi.

## 2. Chọn khóa

Khóa tốt thỏa hai điều kéo ngược nhau:

- **Rải đều**: không shard nào nóng hơn hẳn.
- **Gom cụm**: đa số truy vấn và transaction chỉ chạm một shard.

| Khóa | Rải đều | Gom cụm | Ghi chú |
|---|---|---|---|
| `order_id` | Tốt | Kém | "Đơn của khách X" phải hỏi mọi shard |
| `customer_id` / `tenant_id` | Tùy | Tốt | Một khách khổng lồ thành shard nóng |
| Ngày tạo | Rất kém | Tốt cho báo cáo | Mọi lệnh ghi dồn vào shard mới nhất |
| `hash(tenant_id)` | Tốt | Tốt | Mất khả năng quét khoảng theo khóa |

Cách kiểm tra trước khi quyết: lấy các truy vấn chiếm 90% tổng thời gian trong `pg_stat_statements` và đánh dấu câu nào có sẵn khóa trong `WHERE`.

```sql
-- mức lệch: khách lớn nhất chiếm bao nhiêu
SELECT customer_id, count(*) AS so_dong,
       round(100.0 * count(*) / sum(count(*)) OVER (), 2) AS phan_tram
FROM   orders GROUP BY 1 ORDER BY 2 DESC LIMIT 10;
```

## 3. Logical shard khác máy vật lý

Đừng dùng `hash(key) % số_máy`: thêm một máy là gần như mọi dòng phải chuyển nhà. Chia thành nhiều logical shard cố định, rồi ánh xạ shard sang máy:

```
tenant_id ──hash──► logical shard (cố định, ví dụ 480) ──bảng ánh xạ──► máy (32, rồi 40, 48...)
```

Thêm máy chỉ là chuyển vài logical shard nguyên vẹn. Chọn con số có nhiều ước: 480 chia hết cho 32, 40, 48, 60, 80, 96... nên tăng máy từng bước nhỏ. Với 512, muốn chia đều chỉ có cách nhân đôi số máy.

## 4. Những thứ bạn phải tự làm lại

| Mất | Thay bằng |
|---|---|
| Transaction qua hai shard | Thiết kế để không cần; còn lại dùng [outbox](../../kafka/08-transactional-outbox-va-cdc.md) hoặc saga |
| Join qua hai shard | Đặt bảng liên quan cùng khóa; sao chép bảng danh mục nhỏ ra mọi shard |
| Unique toàn cục | Bảng tra riêng, hoặc đưa khóa shard vào ràng buộc |
| `sequence` | UUID v7 hoặc bộ sinh ID có mã shard |
| `count(*)`, báo cáo | Đẩy sang kho phân tích |
| Một lần chạy migration | N lần, phải chịu được trạng thái nửa cũ nửa mới |

**Vì sao tránh two-phase commit.** Sau bước `PREPARE`, mỗi shard giữ nguyên khóa và chờ điều phối viên. Điều phối viên chết là khóa nằm đó, horizon của VACUUM cũng đứng theo, cho tới khi có người vào xử lý.

Truy vấn không có khóa shard phải hỏi mọi shard rồi gộp (scatter-gather). Tải mà nó gây ra bằng lúc chưa chia, và độ trễ bằng shard chậm nhất.

## 5. Các bước di trú

1. **Ghi kép** vào cũ và mới. Notion dùng bảng nhật ký thay đổi và script áp lại, vì ghi thẳng hai nơi sẽ lệch khi một bên lỗi.
2. **Chép dữ liệu cũ**, bỏ qua dòng mà bên đích đã mới hơn.
3. **Kiểm tra**: so mẫu, và "đọc tối" (đọc cả hai, so kết quả, chỉ trả bên cũ).
4. **Chuyển**, có đường lùi đã thử.

---

## 6. Case production

### 6.1 Notion, 2021: 480 shard, định tuyến trong ứng dụng

**Bối cảnh.** Một PostgreSQL trên RDS phục vụ 5 năm, dữ liệu tăng bốn bậc độ lớn. Mọi thứ xoay quanh bảng `block`.

**Triệu chứng.** CPU tăng vọt đánh thức người trực, migration chỉ sửa catalog cũng không còn an toàn, VACUUM đứng lại và nguy cơ cạn XID.

**Quyết định.**

- Chia mọi bảng nối tới `block` qua khóa ngoại, để những bản ghi liên quan luôn cùng một nơi.
- Khóa là workspace ID: mỗi block thuộc đúng một workspace, và người dùng thường làm việc trong một workspace mỗi lúc.
- 480 logical shard, mỗi cái là một schema, trên 32 database. Tự đặt trần 500 GB mỗi bảng và 10 TB mỗi database.
- Tự định tuyến trong ứng dụng, sau khi cân nhắc Citus và Vitess, vì muốn kiểm soát cách phân bố dữ liệu.

**Di trú.** Ghi kép qua nhật ký thay đổi; chép dữ liệu cũ mất khoảng 3 ngày trên máy 96 CPU; so mẫu và đọc tối. Người viết phần di trú và người viết phần kiểm tra là hai người khác nhau. Dừng 5 phút để chuyển.

**Họ ước đã làm khác.** Chia sớm hơn. Đầu tư thêm để không phải dừng. Gộp khóa shard vào khóa chính, thay vì phải truyền thêm `space_id` khắp ứng dụng.

### 6.2 Figma, 2022–2024: tách "logic" khỏi "vật lý"

**Bối cảnh.** Đã tách dọc xong, nhưng có bảng nhiều TB, hàng tỷ dòng; VACUUM bắt đầu ảnh hưởng độ ổn định và bảng ghi nhiều nhất sắp vượt trần IOPS của RDS. Tách dọc không giúp được nữa vì đơn vị nhỏ nhất là một bảng. Đổi sang CockroachDB, TiDB, Spanner hay Vitess thì phải chuyển kho dữ liệu, trong khi chỉ còn vài tháng dư địa.

**Quyết định.**

- Không ép một khóa chung. Dùng vài khóa (`UserID`, `FileID`, `OrgID`), các bảng cùng khóa tạo thành một "colo": trong colo thì join và transaction theo một khóa vẫn dùng được.
- Định tuyến theo **hash** của khóa, vì nhiều ID tăng dần theo thời gian sẽ tạo điểm nóng.
- Chia logic trước: tạo view cho từng shard ngay trên database cũ, cho lưu lượng thật đi qua. Lỗi thì đổi cấu hình là quay lại. Chỉ khi ổn mới tách vật lý. Họ đo view tốn thêm dưới 10% ở trường hợp xấu nhất.
- Viết `DBProxy` phân tích SQL và định tuyến. Chạy thử trên lưu lượng thật để chọn tập cú pháp phủ 90% truy vấn thay vì hỗ trợ tất cả.

**Kết quả.** Chín tháng cho bảng đầu tiên. Lần chuyển vật lý tháng 9/2023 chỉ gây 10 giây ảnh hưởng một phần trên primary.

### 6.3 Áp vào hệ thống của bạn

| Câu hỏi | Notion | Figma | Bạn |
|---|---|---|---|
| Trần nào chạm trước | VACUUM, XID | IOPS, VACUUM | ? |
| Khóa | Một, theo workspace | Vài khóa theo nhóm bảng | ? |
| Ai định tuyến | Ứng dụng | Proxy tự viết | ? |
| Đường lùi | Nhật ký ngược về DB cũ | Tắt cờ, view trỏ về bảng gốc | ? |

Nếu chưa chia, có hai việc rẻ làm được ngay: đưa `tenant_id` vào **mọi** bảng và mọi truy vấn, và ngừng tạo join xuyên tenant. Phần tốn công nhất của Notion là khóa chưa có sẵn trong bảng cũ.

**Giới hạn.** Cả hai chọn tự viết vì áp lực thời gian và kinh nghiệm sẵn có với RDS. Figma nói sẽ đánh giá lại lựa chọn đó khi có thời gian. Đội nhỏ nên xét Citus, Vitess hoặc database phân tán có sẵn trước khi tự viết proxy.

---

## 7. Câu hỏi tự kiểm

1. Vì sao partition trong cùng một database không giải quyết được trần ghi?
2. SaaS có một khách chiếm 30% dữ liệu. Shard theo `tenant_id` thì xử lý khách này thế nào?
3. Vì sao 480 tiện hơn 512?
4. Cần "email là duy nhất trên toàn hệ thống" sau khi chia theo `tenant_id`. Làm thế nào?

??? note "Gợi ý"
    1. Mọi partition vẫn dùng chung một primary, một luồng WAL.
    2. Cho khách đó logical shard riêng trên máy riêng; bảng ánh xạ cho phép ngoại lệ. Hash thuần thì không.
    3. Có nhiều ước hơn nên thêm máy được từng bước nhỏ mà vẫn chia đều.
    4. Bảng tra `email → tenant` với unique index, đặt ở một database chung hoặc chia theo `hash(email)`; ghi vào đó trước.

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Notion, [Herding elephants: Lessons learned from sharding Postgres](https://www.notion.com/blog/sharding-postgres-at-notion)
- Figma, [How Figma's databases team lived to tell the scale](https://www.figma.com/blog/how-figmas-databases-team-lived-to-tell-the-scale/)
- PostgreSQL 19, [PREPARE TRANSACTION](https://www.postgresql.org/docs/19/sql-prepare-transaction.html)
