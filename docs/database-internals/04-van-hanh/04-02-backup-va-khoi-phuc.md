# 04-02: Backup và khôi phục

Tối 31/01/2017, một kỹ sư GitLab gõ lệnh xóa thư mục dữ liệu trên máy mà mình tin là secondary. Đó là primary. Dừng tay sau một hai giây thì khoảng 300 GB đã mất. Chuyện đó vẫn cứu được: họ có `pg_dump` hằng ngày, có LVM snapshot, có secondary.

Rồi họ mở bucket S3 chứa backup. Bucket rỗng. Diễn biến ở [§5](#5-case-production).

!!! info "Phiên bản"
    Đối chiếu tài liệu PostgreSQL 19 ngày 2026-12-28. Quy trình PITR trong bài đã chạy thật bằng `labs/database/12-pitr.sh`.

---

## 1. Replica không phải backup

Replica chép lại **mọi** thay đổi, kể cả `DROP TABLE` và `UPDATE` quên `WHERE`, thường trong chưa đầy một giây. Nó bảo vệ khỏi hỏng máy, không bảo vệ khỏi hỏng tay.

| Rủi ro | Replica | Base backup + WAL | `pg_dump` hằng ngày |
|---|---|---|---|
| Hỏng đĩa, mất máy | Có | Có, chậm hơn | Mất tới 24 giờ dữ liệu |
| Xóa nhầm, bug ghi sai dữ liệu | Không | Có, về đúng giây trước đó | Mất tới 24 giờ dữ liệu |
| Mất cả vùng hoặc tài khoản cloud | Chỉ khi ở vùng khác | Có, nếu lưu ở nơi tách biệt | Như bên trái |
| Lấy lại một bảng | Không | Khôi phục cả cụm rồi trích | Dễ |
| Chuyển phiên bản lớn | Không | Không | Có |

Hai con số cần chốt với nghiệp vụ trước khi chọn công cụ: **RPO**, được mất bao nhiêu dữ liệu, và **RTO**, được dừng bao lâu.

## 2. PITR hoạt động thế nào

WAL là bản ghi mọi thay đổi theo thứ tự ([01-06](../01-truc-kien-truc/01-06-wal-redo-recovery.md)). Có một bản chép dữ liệu tại thời điểm A và toàn bộ WAL từ A trở đi thì dựng lại được trạng thái ở bất kỳ thời điểm nào sau A.

```
base backup (Chủ nhật 01:00) ──WAL──WAL──WAL──► dừng ở 14:02:59, ngay trước DROP TABLE
```

RPO phụ thuộc vào WAL rời khỏi máy nhanh thế nào:

- `archive_command` chỉ gửi khi đầy một segment (mặc định 16 MB). Hệ thống ít ghi thì segment có thể nằm lại rất lâu; đặt `archive_timeout`.
- `pg_receivewal` nhận WAL theo dòng liên tục, RPO thường tính bằng giây.

Nếu một segment WAL ở giữa bị thiếu, mọi thứ sau nó vô dụng. Theo dõi `pg_stat_archiver.failed_count` và `last_archived_time`.

Trên thực tế đừng tự viết script: pgBackRest, Barman, WAL-G lo phần nén, kiểm tra, giữ bản cũ. Với RDS, Cloud SQL hay Azure thì PITR có sẵn, việc của bạn là kiểm tra thời gian lưu và **thử khôi phục**.

## 3. Tự làm một lần

Lab `labs/database/12-pitr.sh` tạo base backup, thêm 500 dòng, `DROP TABLE`, rồi khôi phục về ngay trước lúc drop:

```
base backup: 7 giây, 474M
backup successfully verified
mốc khôi phục: 2026-12-28 16:35:26.521248+00; sau đó bảng bị DROP
LOG:  recovery stopping before commit of transaction 145967, time 2026-12-28 16:35:27.91796+00
LOG:  last completed transaction was at log time 2026-12-28 16:35:25.174225+00
khôi phục xong sau 2 giây, số dòng: 1500
```

Phần cấu hình quyết định:

```
restore_command = 'cp /tmp/wal/%f %p'
recovery_target_time = '2026-12-28 16:35:26.521248+00'
recovery_target_action = 'promote'
```

cộng một file rỗng tên `recovery.signal` trong thư mục dữ liệu.

Ba điều rút ra khi làm thật:

- **Khôi phục sang máy khác**, không đè lên máy đang hỏng. Máy hỏng còn có thể chứa dữ liệu cứu được.
- **Cần biết thời điểm.** Không biết chính xác thì khôi phục với `recovery_target_action = 'pause'`, kiểm tra rồi dời mốc tới dần. Mốc chỉ dời về phía trước được, muốn lùi phải làm lại từ base backup.
- Sau khi khôi phục, cụm sang **timeline mới**. Dữ liệu ghi từ lúc drop tới lúc phát hiện nằm ở timeline cũ; phải quyết định gộp lại thế nào.

## 4. Backup chưa khôi phục thử thì chưa phải backup

Một lịch tối thiểu:

| Việc | Tần suất | Tự động |
|---|---|---|
| Kiểm tra backup mới nhất tồn tại, đúng tuổi, đúng kích thước | Mỗi giờ | Có, cảnh báo khi **thiếu tín hiệu** |
| `pg_verifybackup` hoặc lệnh kiểm tra của công cụ | Mỗi bản | Có |
| Khôi phục vào máy tạm, chạy vài câu đếm, so với production | Hằng ngày hoặc hằng tuần | Có |
| Diễn tập có người: từ báo động tới lúc ứng dụng chạy lại | Mỗi quý | Không, và bấm giờ |

Chữ "thiếu tín hiệu" quan trọng. Job lỗi thì có thể gửi email; job không chạy thì không gửi gì. Hãy để job **báo thành công** ra ngoài, và cảnh báo khi quá hạn mà không thấy báo.

Thời gian khôi phục thực tế = tải về + giải nén + áp WAL + làm nóng cache. Đo đủ bốn phần: ở sự cố 2018, GitHub test khôi phục hằng ngày, biết chắc quy trình chạy được, mà riêng nhiều TB dữ liệu vẫn mất nhiều giờ ([05-02](../05-phan-tan/05-02-failover.md)).

---

## 5. Case production

### GitLab.com, 31/01/2017

**Bối cảnh.** PostgreSQL 9.6, một primary, một secondary chỉ để dự phòng, không lưu trữ WAL. Trên giấy có bốn lớp bảo vệ: `pg_dump` lên S3 mỗi 24 giờ, LVM snapshot mỗi 24 giờ, Azure disk snapshot, và replication.

**Triệu chứng.** Khoảng 19:00 UTC tải tăng do spam và do một job đang xóa dữ liệu của một nhân viên bị báo cáo nhầm. Khoảng 23:00, secondary tụt lại, WAL nó cần đã bị primary xóa, replication dừng. Kỹ sư xóa dữ liệu secondary để chép lại bằng `pg_basebackup`, nhưng lệnh đứng im không báo gì. Sau nhiều lần thử, một người xóa thư mục dữ liệu lần nữa, lần này trên primary.

**Cơ chế.** Từng lớp bảo vệ hỏng vì một lý do riêng, và không lý do nào lộ ra trước hôm đó:

| Lớp | Vì sao không dùng được |
|---|---|
| Secondary | Vừa bị xóa để dựng lại |
| `pg_dump` | Chạy bằng bản 9.2 trên database 9.6 nên lỗi ngay. Job chạy ở application server, nơi không có thư mục dữ liệu để dò phiên bản |
| Cảnh báo job lỗi | Gửi qua email, bị máy chủ nhận từ chối vì thiếu DMARC |
| Azure disk snapshot | Không bật cho máy database, vì nghĩ các lớp khác đã đủ |
| LVM snapshot | Dùng được. Bản gần nhất do một kỹ sư tình cờ tạo tay 6 giờ trước để thử việc khác |

Còn `pg_basebackup` đứng im là hành vi bình thường: nó đang chờ primary bắt đầu gửi dữ liệu. Tài liệu nội bộ và tài liệu chính thức lúc đó đều không nói.

**Cách xử lý.** Khôi phục từ LVM snapshot nằm ở máy staging. Đĩa ở đó chậm, khoảng 60 Mbps, nên chép mất chừng 18 giờ. Mất dữ liệu ghi sau 17:20 UTC: ước tính 5.000 dự án, 5.000 bình luận, 700 tài khoản. Trước khi mở lại, họ cộng 100.000 vào mọi sequence để không cấp lại ID đã dùng. Sau đó: snapshot mỗi giờ, giám sát backup, tự động khôi phục thử, đổi dấu nhắc lệnh để phân biệt máy, và giao một người chịu trách nhiệm về độ bền dữ liệu.

**Áp vào hệ thống của bạn.** Trả lời bằng bằng chứng, không bằng trí nhớ:

1. Lần khôi phục thử thành công gần nhất là ngày nào? Ai xem kết quả?
2. Nếu job backup ngừng chạy từ tối nay, bao lâu thì có người biết, và qua kênh nào?
3. Bản backup nằm ở tài khoản và vùng nào? Quyền xóa production có xóa luôn được backup không?
4. Dấu nhắc lệnh trên primary có khác hẳn secondary không?
5. `pg_wal` có đủ cho replica nằm ngoài một đêm không ([05-01](../05-phan-tan/05-01-replication-va-read-replica.md))?

**Giới hạn.** Đây là PostgreSQL 9.6 tự vận hành trên máy ảo. Dịch vụ managed loại được lỗi lệch phiên bản và lỗi xóa thư mục. Nó không loại được câu hỏi 1, 2 và 3.

---

## 6. Trước khi chạy lệnh nguy hiểm

- Chạy `SELECT pg_is_in_recovery(), inet_server_addr(), current_database();` để chắc mình đang ở đâu.
- **Đổi tên thay vì xóa**: `mv data data.hong` hoặc `ALTER TABLE x RENAME TO x_bo_20261228`. Xóa thật sau vài ngày.
- `BEGIN;` trước mọi `UPDATE`/`DELETE` gõ tay, xem số dòng rồi mới `COMMIT`. Đừng để transaction mở khi đi hỏi người khác.
- Ghi lệnh vào kênh sự cố trước khi chạy, để người thứ hai đọc. Vụ GitLab xảy ra lúc gần nửa đêm, sau nhiều giờ xử lý sự cố.

## 7. Câu hỏi tự kiểm

1. Có hai replica ở hai vùng. Vì sao vẫn cần backup?
2. `UPDATE` sai chạy lúc 14:03, phát hiện lúc 16:00. Khôi phục về 14:02 thì mất gì, và lấy lại phần đó thế nào?
3. Vì sao cảnh báo "job backup lỗi" chưa đủ?

??? note "Gợi ý"
    1. Lệnh xóa cũng được chép sang cả hai.
    2. Mất mọi thay đổi đúng từ 14:02 tới 16:00. Cách ít đau hơn: khôi phục sang cụm riêng, trích những dòng bị sửa sai rồi sửa lại trên production.
    3. Job không chạy, hoặc kênh báo lỗi hỏng, đều cho cùng kết quả: im lặng.

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- GitLab, [Postmortem of database outage of January 31](https://about.gitlab.com/blog/postmortem-of-database-outage-of-january-31/) (10/02/2017)
- PostgreSQL 19, [Continuous Archiving and Point-in-Time Recovery](https://www.postgresql.org/docs/19/continuous-archiving.html)
- PostgreSQL 19, [pg_receivewal](https://www.postgresql.org/docs/19/app-pgreceivewal.html), [pg_verifybackup](https://www.postgresql.org/docs/19/app-pgverifybackup.html)
- GitHub, [October 21 post-incident analysis](https://github.blog/news-insights/company-news/oct21-post-incident-analysis/)
