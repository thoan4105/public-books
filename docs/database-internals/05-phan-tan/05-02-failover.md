# 05-02: Failover

22:52 UTC ngày 21/10/2018, một lần thay thiết bị quang làm trung tâm dữ liệu chính của GitHub mất kết nối trong 43 giây. Hệ thống failover tự động làm đúng những gì nó được cấu hình. GitHub mất 24 giờ 11 phút để trở lại bình thường.

Một năm trước đó, GoCardless gặp điều ngược lại: ổ đĩa của primary hỏng thật, có sẵn replica đồng bộ, và cụm tự động **không chịu** chuyển. Cả hai câu chuyện ở [§5](#5-case-production).

!!! info "Phiên bản"
    Lab `labs/database/11-failover.sh` chạy trên PostgreSQL 19.0 ngày 2026-12-28. GitHub dùng MySQL với Orchestrator, GoCardless dùng PostgreSQL với Pacemaker; phiên bản cụ thể không được nêu trong bài gốc.

---

## 1. Failover gồm năm việc

1. **Phát hiện** primary đã chết. Từ xa, "chết" và "mất mạng" trông giống nhau.
2. **Quyết định** ai có quyền ra lệnh chuyển: phải là đa số (quorum), không phải một máy.
3. **Cô lập** primary cũ (fencing) để nó không nhận ghi nữa.
4. **Chọn và promote** replica đầy đủ dữ liệu nhất.
5. **Chuyển hướng** ứng dụng, rồi dựng lại replica mới.

Bỏ bước 3 là có split brain. Quên bước 5 thì database đã sống mà ứng dụng vẫn chết: pool còn giữ kết nối tới máy cũ.

## 2. Split brain, thu nhỏ

Lab ngắt mạng giữa hai node, cho primary cũ nhận thêm 40 dòng, promote standby rồi ghi 25 dòng vào đó:

```
primary cũ:   truoc su co | 100     primary cu  | 40
primary mới:  truoc su co | 100     primary moi | 25
timeline: cũ 1, mới 2
```

ID 101–125 tồn tại ở cả hai nơi với nội dung khác nhau. ID 126–140 chỉ có ở máy cũ. Không có lệnh nào của PostgreSQL gộp hai bên lại. `pg_rewind` đưa máy cũ về làm replica bằng cách **bỏ** 40 dòng của nó, nên phải trích chúng ra trước.

Với replication bất đồng bộ, lỗi này xảy ra ngay cả khi failover đúng quy trình: phần chưa kịp gửi ở lại trên máy cũ. Đó chính là RPO.

## 3. Các mảnh cần có

| Mảnh | Vai trò | Ví dụ |
|---|---|---|
| Kho đồng thuận | Giữ một sự thật duy nhất: ai là primary | etcd, Consul, ZooKeeper |
| Agent trên từng node | Giữ hợp đồng thuê có hạn; mất liên lạc thì tự hạ primary | Patroni |
| Fencing | Chắc chắn máy cũ không ghi | Watchdog, tắt nguồn, thu hồi đĩa |
| Định tuyến | Đưa client tới đúng máy | Proxy, DNS TTL ngắn, `targetServerType=primary` của pgjdbc |

Ứng dụng JDBC nên khai cả hai địa chỉ và đặt timeout. `socketTimeout` của pgjdbc mặc định là 0, tức chờ vô hạn; khi máy cũ mất điện mà không kịp gửi tín hiệu đóng kết nối, thread sẽ treo tới khi hệ điều hành bỏ cuộc:

```
jdbc:postgresql://db1,db2/app?targetServerType=primary&connectTimeout=3&socketTimeout=60
```

`socketTimeout` phải dài hơn truy vấn hợp lệ lâu nhất.

## 4. Có nên tự động hoàn toàn

| | Tự động | Người bấm nút |
|---|---|---|
| Hỏng máy đơn lẻ, cùng vùng | Nên | Chậm vô ích |
| Mất kết nối giữa hai vùng | Dễ chuyển nhầm | Nên có người xem |
| Nghi hỏng dữ liệu | Không | Bắt buộc |

RPO = 0 và RTO = 30 giây giữa hai trung tâm cách nhau 800 km: làm được về nguyên tắc, nhưng cần commit đồng bộ xuyên vùng (cộng ít nhất một vòng mạng vào mỗi commit) và một điểm bỏ phiếu thứ ba. Thường rẻ hơn là đồng bộ trong vùng, bất đồng bộ ra ngoài vùng, và chấp nhận RPO vài giây khi mất cả vùng.

---

## 5. Case production

### 5.1 GitHub, 21/10/2018: chuyển được, nhưng tới chỗ không dùng được

**Bối cảnh.** Nhiều cụm MySQL từ vài trăm GB tới gần 5 TB, mỗi cụm có thể có hàng chục replica đọc. Orchestrator dựa trên Raft lo việc failover, các node của nó nằm ở bờ Đông, bờ Tây và cloud.

**Triệu chứng.** Mạng đứt 43 giây. Sau khi nối lại, trang chậm và hiển thị dữ liệu cũ, không nhất quán. Topology chỉ còn máy ở bờ Tây.

**Cơ chế.** Trong lúc đứt, Orchestrator ở bờ Tây và cloud bờ Đông tạo thành đa số, rồi promote primary ở bờ Tây. Đúng theo Raft. Nhưng:

- Primary bờ Đông có vài giây ghi chưa kịp sao chép. Bờ Tây nhận gần 40 phút ghi mới trước khi nhóm trực nắm được tình hình. Hai bên đều có dữ liệu bên kia không có, nên không chuyển ngược lại được.
- Ứng dụng nằm ở bờ Đông, mỗi truy vấn ghi giờ phải đi xuyên nước Mỹ. Ứng dụng không chịu nổi độ trễ đó.

**Cách xử lý.** Chọn bảo toàn dữ liệu thay vì tốc độ: tạm dừng webhook và GitHub Pages, khôi phục bờ Đông từ backup, sao chép tiếp từ bờ Tây, rồi chuyển về. Khôi phục nhiều TB mất hàng giờ. Sau khi primary đã về bờ Đông, hàng chục replica vẫn trễ nhiều giờ, và vì tải đang tăng nên độ trễ giảm chậm dần chứ không theo đường thẳng; ước tính "còn 2 giờ" bị sai. Thêm replica mới giúp giảm tải để bắt kịp. Cuối cùng còn hơn 5 triệu webhook và 80 nghìn bản build phải xử lý, trong đó khoảng 200 nghìn webhook bị bỏ vì quá hạn nội bộ. Số ghi không sao chép được khá nhỏ: một trong các cụm bận nhất có 954 lệnh.

**Bài học.** Họ cấu hình Orchestrator không promote qua ranh giới vùng. Công cụ failover chỉ biết database nào sống, không biết ứng dụng có chạy được với database đó không.

### 5.2 GoCardless, 10/10/2017: đủ điều kiện chuyển, mà không chuyển

**Bối cảnh.** Ba node PostgreSQL: primary, một replica đồng bộ, một bất đồng bộ. Pacemaker lo failover và giữ các địa chỉ IP ảo. Bình thường chuyển mất 1–2 phút.

**Triệu chứng.** 15:09, bộ điều khiển RAID của primary mất ba đĩa cùng lúc. API và dashboard ngừng. Cụm không promote ai. Suốt một giờ, mọi cách sửa cấu hình tay đều bị Pacemaker đưa trở lại trạng thái cũ. 16:18 họ đặt cụm vào chế độ bảo trì, tự cấu hình và khởi động replica làm primary, trỏ ứng dụng thẳng tới IP của nó. 16:59 hệ thống sống lại, sau 1 giờ 50 phút.

**Cơ chế.** Họ dựng cụm trong Docker và thử lặp lại cho tới khi tìm ra. Cần **đủ ba** điều kiện:

1. `default-resource-stickiness` khác 0, để hạn chế di chuyển tài nguyên.
2. Một IP ảo dành cho backup, kèm luật "không bao giờ nằm cùng primary". Lúc đó nó đang nằm đúng trên replica đồng bộ.
3. Một tiến trình con của PostgreSQL trên replica đồng bộ bị crash gần như cùng lúc với primary.

Bỏ bất kỳ điều kiện nào thì failover chạy bình thường. Lỗi "WAL không hợp lệ" trông rất đáng ngờ trong log hóa ra không liên quan.

**Cách xử lý.** Viết ngược luật lại: thay vì "backup tránh xa primary", ghi "backup ở cùng một replica". Về nghĩa thì như nhau, về hành vi thì khác. Sau đó dựng cụm mới, tập chuyển nhiều lần rồi mới làm thật.

### 5.3 Áp vào hệ thống của bạn

Hai case trái ngược dẫn tới cùng một kết luận: **failover chưa diễn tập thì chưa biết nó làm gì.** Danh sách diễn tập tối thiểu, trên môi trường giống production:

| Thử | Quan sát |
|---|---|
| Tắt nguồn primary | Bao lâu thì ghi lại được, đo từ phía ứng dụng |
| Cắt mạng primary, giữ máy sống | Primary cũ có tự ngừng nhận ghi không |
| Cắt mạng giữa hai vùng | Có bị chuyển sang vùng mà ứng dụng không chịu được không |
| Tắt primary và làm crash một tiến trình trên replica | Kịch bản GoCardless |
| Chuyển xong, giữ nguyên ứng dụng | Pool có tự bỏ kết nối cũ không |

Viết sẵn quy trình promote **bằng tay**, gồm cả cách tắt phần tự động. GoCardless mất một giờ đầu vì vừa sửa vừa bị công cụ ghi đè.

**Giới hạn.** Cả hai hệ thống tự vận hành và đã cũ. Dịch vụ managed ẩn phần lớn cơ chế này, nhưng vẫn cần đo thời gian chuyển và hành vi của pool, và vẫn phải tự trả lời chuyện chuyển sang vùng khác.

---

## 6. Câu hỏi tự kiểm

1. Orchestrator ở GitHub hoạt động đúng thuật toán. Vậy lỗi nằm ở đâu?
2. Cụm hai node, không có node thứ ba. Vì sao không thể tự động failover an toàn?
3. Vì sao GitHub không chuyển ngược về bờ Đông ngay khi mạng nối lại?
4. Failover xong trong 20 giây, ứng dụng vẫn lỗi 10 phút. Kiểm tra gì?

??? note "Gợi ý"
    1. Ở giả định trong cấu hình: mọi vùng đều có thể làm primary, trong khi ứng dụng không chạy được với độ trễ xuyên vùng.
    2. Mất liên lạc thì mỗi bên đều thấy bên kia chết và không ai có đa số.
    3. Cả hai bên đều có ghi mà bên kia không có; chuyển ngược là chấp nhận mất một phần.
    4. `socketTimeout`, `maxLifetime` của pool, cache DNS của JVM, và địa chỉ mà proxy đang trỏ tới.

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- GitHub, [October 21 post-incident analysis](https://github.blog/news-insights/company-news/oct21-post-incident-analysis/) (30/10/2018)
- GoCardless, [Incident review: API and Dashboard outage on 10 October 2017](https://gocardless.com/blog/incident-review-api-and-dashboard-outage-on-10th-october/)
- PostgreSQL 19, [Failover](https://www.postgresql.org/docs/19/warm-standby-failover.html), [pg_rewind](https://www.postgresql.org/docs/19/app-pgrewind.html)
- pgJDBC, [Connecting to the Database](https://jdbc.postgresql.org/documentation/use/)
