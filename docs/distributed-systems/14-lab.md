# 14 — Lab: tự gây lỗi và quan sát

Ba lab dưới đây chạy bằng JDK thuần, mỗi lab dưới nửa phút. Chúng mô phỏng *cơ chế* để bạn nhìn thấy con số thay vì phải tin lời kể.

!!! info "Đã chạy thật"
    Mọi output lấy từ lần chạy ngày 2026-12-29, Java 21 trên Windows 11, có rút gọn. Con số trên máy bạn sẽ lệch một chút; hình dạng thì không.

---

## Chuẩn bị

```bash
git clone https://github.com/thoan4105/public-books.git
cd public-books/labs/distributed
export JAVA_TOOL_OPTIONS=-Dstdout.encoding=UTF-8     # Windows, để hiện đúng tiếng Việt
```

---

## Lab 1: hỏng luôn dù nguyên nhân đã hết

**Câu hỏi:** database treo 3 giây rồi khỏe hẳn. Hệ thống đang chạy ở 50% công suất. Mấy giây sau thì mọi thứ bình thường?

Mô hình: database có 8 luồng, mỗi truy vấn 20 ms, tức 400 truy vấn/giây. Client gửi đều 200 yêu cầu/giây, chờ tối đa 200 ms. Database treo từ giây 3 tới giây 6.

**Đoán trước** cho từng cách rồi hãy chạy:

```bash
java RetryStorm.java 200
```

Mỗi cột là một giây, phần trong ngoặc vuông là lúc database treo:

```
1. không retry
   thành công/giây :   200  200  200 [    0    0    0 ]    0    0    0  170  200  200  200  200 ...
   truy vấn vào DB :   199  201  199 [  200  201  200 ]  200  199  200  200  200  200  201  199 ...
2. retry ở một tầng (3 lần gọi)
   thành công/giây :   200  200  200 [    0    0    0 ]    0    0    0    0    0    0    0    0 ...
   truy vấn vào DB :   200  200  200 [  471  607  603 ]  593  603  601  599  600  601  600  598 ...
3. retry ở cả hai tầng (3 x 3)
   thành công/giây :   200  200  200 [    0    0    0 ]    0    0    0    0    0    0    0    0 ...
   truy vấn vào DB :   199  201  199 [  593 1546 1825 ] 1766 1817 1804 1798 1799 1800 1798 1799 ...
4. như 2, retry tối đa 10%
   thành công/giây :   200  200  200 [    0    0    0 ]    0    0    0   19  200  200  200  200 ...
   truy vấn vào DB :   199  200  200 [  225  221  218 ]  221  220  220  221  203  199  201  200 ...
5. như 3, bỏ việc đã quá hạn
   thành công/giây :   200  200  200 [    0    4    3 ]    8    0    0    0    0    0    0    0 ...
   truy vấn vào DB :   200  200  200 [  596 1550 1807 ] 1737 1769 1800 1801 1806 1794 1800 1803 ...
6. như 3, bỏ việc không còn kịp làm
   thành công/giây :   200  200  200 [    0   57  184 ]  200  200  200  200  200  200  200  200 ...
   truy vấn vào DB :   199  201  199 [  593 1547 1809 ] 1044  254  199  200  201  199  201  199 ...
7. như 3, hàng đợi tối đa 40
   thành công/giây :   200  200  200 [    0    0    0 ]  193  200  200  200  200  200  200  200 ...
   truy vấn vào DB :   199  201  199 [ 1801 1800 1800 ]  256  200  200  199  201  199  201  200 ...
```

**Đọc kết quả:**

- **Cách 1** mất thêm khoảng 4 giây. Ngay cả khi không retry, hàng đợi tích lại trong lúc treo vẫn phải xử lý xong mới tới lượt việc mới.
- **Cách 2 và 3** không bao giờ dậy trong thời gian đo. Database chạy hết công suất, và làm toàn việc mà người gọi đã bỏ đi. Không có exception nào chỉ ra nguyên nhân.
- **Cách 5** là bất ngờ của lab. Bỏ việc đã quá hạn nghe rất hợp lý, nhưng việc được lấy ra luôn nằm *sát mép* hạn, làm xong thì trễ.
- **Cách 6** chỉ khác cách 5 ở một con số: đòi còn ít nhất 60 ms (ba lần thời gian xử lý) mới làm.
- **Cách 7** không biết gì về deadline cả. 40 việc × 20 ms ÷ 8 luồng = 100 ms chờ, nhỏ hơn timeout 200 ms, nên việc nào được nhận cũng kịp.

**Thử thêm:** giảm một nửa tải.

```bash
java RetryStorm.java 100
```

Cách 2 giờ tự dậy, nhưng mất khoảng 11 giây sau khi database đã khỏe. Cách 3 vẫn không. Hệ thống này chạy ở **25% công suất** mà vẫn có thể ngã luôn.

Tìm bằng tay mức tải lớn nhất mà cách 3 còn tự dậy được, rồi so với ước lượng 400 ÷ 9. Lý thuyết ở [bài 11, mục 2.10](11-backpressure.md#210-metastable-failure-hỏng-luôn-dù-nguyên-nhân-đã-hết).

---

## Lab 2: kiểm tra xong rồi mới ghi

**Câu hỏi:** một worker đã kiểm tra "bản của tôi mới hơn", rồi mới ghi. Vì sao vẫn ghi đè bản mới bằng bản cũ?

Đây là bản rút gọn của [sự cố DynamoDB 10/2025](03-failure-modes.md#71-aws-dynamodb-1920102025-kiểm-tra-xong-rồi-mới-ghi). Thứ tự các bước được cố định để lần nào chạy cũng ra lỗi.

```bash
java StaleCheck.java
```

Chương trình chạy hai lượt với cùng thứ tự sự kiện:

| Bước | Kiểm tra lúc bắt đầu | Kiểm tra ngay lúc ghi |
|---|---|---|
| Worker chậm kiểm tra plan 2 so với plan đang dùng | Mới hơn, đúng | Mới hơn, đúng |
| Worker nhanh ghi plan 9 | Được | Được |
| Worker chậm ghi plan 2 | **Được**, đè lên plan 9 | **Bị từ chối** |
| Worker nhanh dọn plan cũ hơn thế hệ 8 | Xóa luôn plan đang dùng | Không có gì để xóa |
| Endpoint cuối cùng | **Rỗng** | Plan 9 |

Không worker nào chạy sai code của mình. Bước dọn dẹp cũng đúng, nếu xét riêng nó.

**Áp vào hệ thống của bạn:** tìm trong code mẫu `if (repo.find...()...) { ...; repo.save(...) }` mà ở giữa có lời gọi mạng. Sửa bằng cách đưa điều kiện vào câu ghi:

```sql
UPDATE endpoint_plan SET generation = :g, ips = :ips
 WHERE name = :name AND generation < :g;
```

---

## Lab 3: jitter

**Câu hỏi:** 5.000 client cùng mất kết nối một lúc và cùng retry 4 lần. Exponential backoff đã đủ chưa?

```bash
java Jitter.java
```

| Cách chờ | Số request trong 100 ms đông nhất |
|---|---|
| Cố định 1 giây | 5.000 |
| Exponential, không jitter | **5.000** |
| Exponential, jitter ±50% | 522 |
| Exponential, full jitter | 785 |

Exponential không có jitter chỉ làm các đợt sóng *thưa* hơn, còn mỗi đợt vẫn cao nguyên, vì mọi client tính ra cùng một con số.

Full jitter thua ±50% trong phép đo này: nó cho phép chờ gần 0 giây, nên lần retry đầu dồn lại sớm. Đổi lại nó hoàn thành nhanh hơn. Chọn cách nào không quan trọng bằng việc **có** jitter. Lý thuyết ở [bài 03](03-failure-modes.md).

---

## Lab này không cho thấy điều gì

- Không có mạng thật, connection pool thật hay GC. Hệ thống thật có thêm nhiều cách để ngã.
- Con số 200 hay 400 chỉ đúng cho mô hình này. Thứ mang về được là *tỉ lệ*: hệ số khuếch đại so với phần công suất còn dư.
- Muốn thử trên service của mình: dùng [Toxiproxy](https://github.com/Shopify/toxiproxy) làm downstream treo vài giây trong lúc bơm tải, rồi gỡ ra và xem đường thành công có quay lại không.

---

← [Về trang giới thiệu](README.md)
