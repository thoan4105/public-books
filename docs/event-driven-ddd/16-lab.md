---
title: Lab — tự gây lỗi với outbox, saga và event store
chapter: 16
status: final
updated: 2026-12-29
---

# 16. Lab — tự gây lỗi với outbox, saga và event store

Tám thí nghiệm ngắn. Mỗi cái dựng một lỗi mà các chương trước mô tả, rồi chạy bản đã sửa để so.

!!! info "Kết quả dưới đây lấy từ đâu"
    Chạy ngày 2026-12-29 với **PostgreSQL 19**, JDK 21, Spring Modulith 2.2.0 và Avro 1.12.0 trên một máy Windows cá nhân. Lab 1, 2 và 5 chạy bốn lần trở lên, số trong bài là khoảng gặp được. Lab 4 và 6 cũng chạy lại, kết luận không đổi. Lab 3 và 7 mô phỏng process chết theo thứ tự cố định. Thứ cần nhìn là **có lỗi hay không**, không phải tốc độ.

Mã nằm ở [`labs/event-driven-ddd/`](https://github.com/thoan4105/public-books/tree/main/labs/event-driven-ddd). Chỉ cần JDK 21 và Maven. PostgreSQL thật được tải qua Maven, chạy trong thư mục tạm và tắt khi lab xong, nên không cần Docker và không đụng tới PostgreSQL bạn đã cài.

```bash
cd labs/event-driven-ddd
mvn -q compile exec:exec -Dlab=Lab1OutboxGap      # tương tự cho các lab khác
mvn -q compile exec:exec -Dlab=shop.Lab7Modulith  # lab 7 nằm trong package shop
```

Phần lớn thời gian chờ là lúc PostgreSQL khởi tạo.

## Lab 1: outbox bỏ sót event {#lab-1}

**Câu hỏi:** relay đọc `WHERE seq > :lastSeen` có thấy đủ mọi event không?

Tám worker ghi 4.000 event. Mỗi transaction giữ thêm 0–7 ms sau khi `INSERT`. Hai cách đọc chạy cùng lúc trên cùng dữ liệu.

| Cách đọc | Event bị bỏ sót |
|---|---|
| Theo `seq` | **1.543–1.732** trên 4.000 |
| Theo `(txid, seq)` và `pg_snapshot_xmin` | 0 |

Tỷ lệ này cao vì lab cố ý quét liên tục và giữ transaction mở. Ngoài đời hiếm hơn nhiều, và vì hiếm nên khó phát hiện.

Phần hai xem cái gì làm cách `xid8` đứng lại. Một transaction khác đang mở, rồi ghi một event mới:

| Transaction đang mở | Relay thấy event mới? |
|---|---|
| Báo cáo chỉ đọc, `REPEATABLE READ` | Có |
| Đã ghi, cùng database | **Không, relay đứng** |
| Đã ghi, ở database khác | **Không, relay đứng** |

Lý thuyết ở [7.2.2](./07-reliable-publishing-outbox.md).

## Lab 2: relay song song làm đảo thứ tự {#lab-2}

**Câu hỏi:** bốn relay dùng `SKIP LOCKED`. Event của một đơn có ra đúng thứ tự không?

20 đơn, mỗi đơn 20 event.

| Cách chọn dòng | Số lần đảo thứ tự |
|---|---|
| `SKIP LOCKED` | 93–131 |
| `SKIP LOCKED`, **rồi** khoá theo aggregate | **1–3** |
| `SKIP LOCKED`, chỉ dòng cũ nhất chưa gửi của mỗi aggregate | 0 |

Dòng giữa nguy hiểm nhất. Nó gần đúng, nên test thường qua, và nó còn chậm hơn hẳn hai cách kia vì các worker phải chờ nhau.

## Lab 3: deadline bốc hơi {#lab-3}

**Câu hỏi:** job quét deadline chết giữa batch. Các đơn còn lại có được huỷ sau khi khởi động lại không?

100 đơn quá hạn, job chết sau khi xử lý 30.

| Cách làm | Đã huỷ | Deadline còn | Đơn treo mãi |
|---|---|---|---|
| Xoá cả batch, commit, rồi xử lý từng cái | 30 | 0 | **70** |
| Xoá và xử lý trong cùng transaction | 100 | 0 | 0 |

Để ý cột giữa: ở cả hai dòng, bảng deadline đều trống. Metric "deadline quá hạn cũ nhất" sẽ báo mọi thứ bình thường. Xem [9.3](./09-saga-process-manager.md).

## Lab 4: tiêu tiền trong tháng đã khoá sổ {#lab-4}

**Câu hỏi:** `UNIQUE (stream_id, stream_version)` bảo vệ được những gì?

Nó bảo vệ tốt chuyện ghi đồng thời: ví 1.000 đồng, 20 lệnh trừ 100 cùng lúc, lần nào cũng đúng 10 lệnh thành công và số dư về 0.

Nó **không** biết tháng đã khoá sổ. Một node đồng hồ chậm đọc stream tháng cũ sau khi có `MonthClosed`, rồi trừ 300:

| `pay` có kiểm tra `closed`? | Kết quả | Số dư đầu tháng mới |
|---|---|---|
| Không | Ghi được, version hợp lệ | 1.000, **sai**: đáng lẽ còn 700 |
| Có | Từ chối, đọc lại stream tháng mới | 1.000, đúng vì chưa trừ gì |

## Lab 5: append condition của DCB trên PostgreSQL {#lab-5}

**Câu hỏi:** `INSERT ... WHERE NOT EXISTS (...)` là một câu lệnh. Vậy có nguyên tử không?

Hai phiên tranh lượt voucher cuối cùng, cả hai `INSERT` trước khi phiên nào commit:

| Isolation | Phiên B |
|---|---|
| `READ COMMITTED` | Ghi 1 dòng, **commit được** |
| `SERIALIZABLE` | Bị huỷ với lỗi `40001`, phải thử lại |

Khi chạy tải với 16 worker, voucher tối đa 100 lượt:

| Cách làm | Số lượt đã dùng | Số lần thử lại |
|---|---|---|
| `READ COMMITTED` | **100–106** | 0–57 |
| `SERIALIZABLE` | 100 | 114–1.274 |
| `READ COMMITTED` + advisory lock theo tag, lấy trước khi đọc | 100 | 0 |

Bản sai có lần chạy ra đúng 100. Test tải qua một lần không chứng minh được gì; bảng hai phiên ở trên mới là bằng chứng. Khi mọi yêu cầu đều tranh **cùng** một tag, khoá trước rẻ hơn thử lại.

## Lab 6: hoàn tiền hai lần, hoặc không lần nào {#lab-6}

**Câu hỏi:** mỗi event đến hai consumer cùng lúc. Tiền được hoàn mấy lần?

| Cách chống trùng | 200 event, số lần hoàn tiền |
|---|---|
| `SELECT` xem đã có chưa, rồi `INSERT` | **398–400** |
| `INSERT ... ON CONFLICT DO NOTHING`, cùng transaction với việc hoàn tiền | 200 |

Rồi process chết ngay sau khi ghi bảng inbox, broker giao lại:

| Inbox và hoàn tiền | Số lần hoàn tiền cho 1 event |
|---|---|
| Hai transaction riêng | **0**: lần giao lại bị coi là trùng |
| Cùng transaction | 1 |

## Lab 7: Spring Modulith không tự gửi lại {#lab-7}

**Câu hỏi:** process chết giữa `@ApplicationModuleListener`. Khởi động lại thì sao?

Mỗi lần "chạy ứng dụng" là một JVM riêng, chết bằng `Runtime.halt()`.

| Bước | Trạng thái publication |
|---|---|
| Đặt đơn, chết trong listener | `PROCESSING` |
| Khởi động lại, cấu hình mặc định, chờ 5 giây | `PROCESSING`, listener **không** được gọi |
| Khởi động lại với `republish-outstanding-events-on-restart=true` | `COMPLETED`, sau 2 lần thử |

Với nhiều instance, đừng chỉ bật thuộc tính này; xem [7.2.4](./07-reliable-publishing-outbox.md).

## Lab 8: schema registry không thấy gì {#lab-8}

**Câu hỏi:** thư viện Avro nói gì về các thay đổi hay gặp?

| Thay đổi | Avro trả lời |
|---|---|
| v2 thêm `feeVnd` có mặc định, đọc dữ liệu v1 | Tương thích |
| v3 bỏ giá trị mặc định, đọc dữ liệu v2 | Tương thích |
| v3 đọc dữ liệu **v1** | **Không** tương thích |
| Đổi tên field | Không tương thích |
| Đổi tên, có `aliases` | Tương thích |
| Giữ tên, **đổi nghĩa** từ "không gồm phí giao" sang "có gồm phí giao" | **Tương thích** |

Ba dòng đầu là lý do topic giữ dữ liệu lâu cần mode `BACKWARD_TRANSITIVE`. Dòng cuối là lý do phải đổi tên khi đổi nghĩa, như [Knight Capital](./13-event-versioning.md#case-knight) đã học.

## Điều lab này không chứng minh

- Không có Kafka. "Gửi" ở lab 2 chỉ là ghi vào danh sách trong bộ nhớ sau một khoảng chờ.
- Lab 3 và 6 mô phỏng process chết bằng cách dừng giữa chừng và đóng connection, không giết process thật. Lab 7 thì giết thật.
- Mới chạy trên Windows x64. `pom.xml` có profile cho Mac và Linux ARM nhưng chưa được thử.
- Một PostgreSQL, một máy, dữ liệu nhỏ. Đừng dùng số lần thử lại hay thời gian để ước lượng năng lực hệ thống của bạn.
