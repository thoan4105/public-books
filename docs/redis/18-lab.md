# 18 — Lab: tự gây lỗi với Redis

Tám thí nghiệm ngắn để thấy tận mắt những điều các bài trước nói. Bảy cái chạy bằng Docker, một cái chỉ cần JDK 21.

!!! info "Kết quả dưới đây lấy từ đâu"
    Chạy ngày 2026-12-29 trên một máy Windows cá nhân, image `redis:8.10.3`, mỗi lab một lần. Con số tuyệt đối trên máy bạn sẽ khác. Thứ cần nhìn là **tỉ lệ** và **hình dạng**.

Mã nằm ở [`labs/redis/`](https://github.com/thoan4105/public-books/tree/main/labs/redis). Lab dùng hai container riêng, cổng 16379 chỉ mở cho máy bạn, và không đụng tới Redis nào khác.

```bash
cd labs/redis
bash 01-master-rong.sh      # và tương tự cho các file khác
docker compose down -v      # dọn dẹp khi xong
```

---

## Lab 1: master khởi động lại với dữ liệu rỗng

**Câu hỏi:** có một replica đủ dữ liệu, master chết rồi tự bật lại. Có mất gì không?

| Thời điểm | Master | Replica |
|---|---|---|
| Trước sự cố | 100.000 key | 100.000 key |
| Master vừa chết | – | 100.000 key |
| Master bật lại, persistence tắt | 0 | **0** |

Dữ liệu vẫn còn nguyên trên replica cho tới đúng lúc master "hồi phục". Thứ tự khởi động lại xoá sạch bản sao cuối cùng. Lý thuyết ở [bài 04](04-persistence-durability.md) và [bài 06](06-replication-consistency.md).

---

## Lab 2: hai tiến trình cùng giữ một lock

**Câu hỏi:** `SET NX` đã trả OK thì có chắc chỉ mình tôi giữ lock không?

1. Ngắt mạng giữa master và replica.
2. Tiến trình A xin lock trên master: `OK`. Ngay sau đó `WAIT 1 500` trả về **0**.
3. Replica được đưa lên làm master.
4. Tiến trình B xin **cùng lock** trên master mới: `OK`.

Cả hai đều đã nhận `OK`. `WAIT` trả về 0 là dấu hiệu duy nhất A có thể thấy, và nó cũng chỉ nói "chưa có bản sao", không thu hồi được lock.

Một cái bẫy gặp khi viết lab: gọi `WAIT` trên **connection khác** với lệnh `SET` thì nó trả về 1. `WAIT` chỉ tính các lệnh ghi của chính connection đó. Lý thuyết ở [bài 09](09-distributed-lock.md).

---

## Lab 3: đầy bộ nhớ, bốn chính sách

**Câu hỏi:** `maxmemory` 50 MB, ghi 60.000 key × 1 KB. Chuyện gì xảy ra?

| Policy | Ghi được | Bị evict |
|---|---|---|
| `noeviction` | 47.595 | 0 |
| `volatile-lru`, key **không** có TTL | 47.594 | **0** |
| `volatile-lru`, key có TTL | 60.000 | 13.561 |
| `allkeys-lru` | 60.000 | 12.471 |

Dòng hai là bẫy: đặt tên policy có chữ "lru" nhưng không key nào có TTL, nên không có gì để loại. Ứng dụng nhận `OOM command not allowed when used memory > 'maxmemory'`. Lệnh đọc vẫn chạy. Lý thuyết ở [bài 03](03-memory-eviction-expiration.md).

---

## Lab 4: `KEYS` và `SCAN` trên 2 triệu key

| Cách | Số lệnh | Mỗi lệnh chặn | Tổng |
|---|---|---|---|
| `KEYS *` | 1 | **317 ms** | 317 ms |
| `SCAN ... COUNT 1000` | 2.000 | 0,24 ms | 483 ms |
| Xoá bằng `UNLINK`, 500 key mỗi lần | 4.000 | 0,28 ms | – |

`SCAN` tốn **nhiều** thời gian hơn tính tổng. Nó tốt hơn vì client khác chen vào được giữa các bước, còn `KEYS` bắt mọi người chờ 317 ms. Lý thuyết ở [bài 05](05-threading-latency-performance.md).

---

## Lab 5: cùng dữ liệu, bốn cách lưu

100.000 khách hàng, mỗi khách 15 field ngắn.

| Cách lưu | Byte cho mỗi khách | So với tốt nhất |
|---|---|---|
| 15 key String | 1.047 | 3,5 lần |
| Hash, encoding hashtable | 647 | 2,1 lần |
| Một String chứa JSON | 367 | 1,2 lần |
| Hash, encoding listpack | 303 | 1 |

Hai Hash ở trên chứa cùng dữ liệu. Chỉ cần một value vượt 64 byte là Hash chuyển sang hashtable và không quay lại. Lý thuyết ở [bài 02](02-data-structures-internals.md).

---

## Lab 6: rate limit bị lách ở mép cửa sổ

**Câu hỏi:** giới hạn 5 lượt mỗi 10 giây có thật là 5 lượt mỗi 10 giây?

- Gửi 7 lượt ngay trước mép: lọt 5.
- Gửi 7 lượt ngay sau mép: lọt 5.
- **10 lượt lọt trong 320 ms.**

Phần thứ hai thử `INCREX` khi đã chạm trần: trả về `5 0` (giá trị 5, đã cộng 0), và TTL cũ giữ nguyên. Lệnh bị từ chối không kéo dài thời gian phạt. Lý thuyết ở [bài 10](10-rate-limiting-va-counter.md).

---

## Lab 7: evict liên tục có làm Redis chậm không

**Câu hỏi:** GitLab gặp spike vì eviction. Tự làm lại được không? 100 client, `SET` 1 KB.

| Tình huống | Lệnh/giây | p99 |
|---|---|---|
| Còn nhiều chỗ | 165 nghìn | 1,06 ms |
| Sát trần, `allkeys-lru`, evict 323 nghìn key | 156 nghìn | 1,37 ms |
| Sát trần, `allkeys-lfu` | 187 nghìn | 0,75 ms |

**Không làm lại được**, và đó là kết quả đáng giữ. Chênh lệch giữa ba dòng nhỏ hơn dao động giữa các lần chạy; đừng kết luận LFU nhanh hơn LRU từ đây.

Sự cố của GitLab cần cả ba điều kiện: bộ nhớ đầy, main thread gần bão hoà, và nhiều client. Lab chỉ có điều kiện đầu. Vì vậy, thấy `evicted_keys` tăng không đủ để kết luận Redis đang gặp nạn. Case ở [bài 03](03-memory-eviction-expiration.md#7-case-production).

---

## Lab 8: stampede

**Câu hỏi:** 200 luồng cùng đọc một key, nạp lại từ DB mất 200 ms. Chạy 6 giây, ba cách.

```bash
docker compose up -d a
java Stampede.java
```

| Cách | Số lần gọi DB | Đồng thời nhiều nhất | p99 người đọc | Chậm nhất |
|---|---|---|---|---|
| Không bảo vệ | **1.000** | 200 | 206 ms | – |
| Single-flight, người khác chờ | 5 | 1 | 205 ms | 298 ms |
| Trả giá trị cũ, làm mới ở nền | 7 | 1 | **27 ms** | 64 ms |

Hai cách dưới bảo vệ database như nhau. Chỉ cách cuối bảo vệ cả người đọc, đổi lại họ có thể thấy giá trị cũ thêm một chút. Lý thuyết ở [bài 08](08-caching-patterns.md).

---

## Lab này không cho thấy điều gì

- Client và Redis nằm cùng một máy, nên gần như không có độ trễ mạng. Lợi ích của pipeline ngoài thực tế thường **lớn hơn** những gì bạn đo ở đây.
- Failover ở lab 2 làm bằng tay, không có Sentinel. Thời gian phát hiện và bầu chọn không được đo.
- Mỗi lab chạy một lần. Muốn dùng số để quyết định thì chạy lại nhiều lần trên phần cứng giống production.
