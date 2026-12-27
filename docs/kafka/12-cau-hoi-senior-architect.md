# 12 — Câu hỏi Senior/Architect + phân tích

Mỗi câu có gợi ý về **điều người phỏng vấn thật sự muốn nghe**, không chỉ đáp án đúng.

---

## Q1. Lag = 0 nhưng khách hàng báo thiếu đơn hàng. Bạn debug theo trình tự nào?

**Điều họ muốn nghe:** bạn không tin lag một cách mù quáng.

Điểm khởi đầu đúng: *"Lag = 0 chỉ chứng minh offset đã commit, không chứng minh logic đã chạy."* Từ đó chia hai nhánh:

1. **Xác định message có trong Kafka không** — `kafka-console-consumer` với offset/timestamp quanh thời điểm nghi ngờ.
    - Có ⇒ loại C (skipped)
    - Không ⇒ loại D (never arrived)

2. **Nhánh C** — tìm chỗ commit sớm hơn logic: `enable.auto.commit=true`, `executor.submit()` không `join()`, try-catch nuốt exception, retention + `auto.offset.reset=latest`, rolling deploy với grace period quá ngắn.

3. **Nhánh D** — tìm chỗ producer mất: `send()` không callback, `acks=1` + leader failover, dual-write không có outbox.

4. **Phòng ngừa lâu dài** — reconciliation job đối chiếu outbox ↔ processed_events, vì không có metric Kafka nào bắt được hai loại này.

**Câu trả lời yếu:** đi thẳng vào chỉnh config mà không phân loại trước.

---

## Q2. Tăng consumer từ 6 lên 12 trên topic 12 partition mà throughput lại **giảm**. Vì sao?

**Điều họ muốn nghe:** bạn hiểu bottleneck không nằm ở Kafka.

Bốn nguyên nhân có thể, nên nêu cả bốn:

1. **Connection pool cạn** — 12 consumer × concurrency tranh nhau pool nhỏ, hoặc tổng connection vượt `max_connections` của DB.
2. **Lock contention** — nhiều transaction tranh cùng row. Throughput bị chặn bởi `1 / thời_gian_giữ_lock`, không phụ thuộc N; tăng N chỉ tăng thời gian chờ.
3. **Rebalance khi scale** — nếu dùng eager assignor, việc thêm 6 member gây stop-the-world.
4. **Downstream đã bão hoà** — p99 tăng tuyến tính theo concurrency.

Điểm cộng: nói rõ **cách xác minh trước khi scale** — đo throughput ở concurrency 1/2/4/8, nếu throughput phẳng mà latency tăng tuyến tính thì đã bão hoà.

---

## Q3. Phân biệt `max.poll.interval.ms` và `session.timeout.ms`

**Điều họ muốn nghe:** bạn biết có hai thread.

| | `session.timeout.ms` | `max.poll.interval.ms` |
|---|---|---|
| Thread duy trì | Heartbeat thread (background) | Main thread |
| Phát hiện | Process/network chết | Xử lý quá lâu |
| Mặc định | 45s | 300s |

Điểm mấu chốt để nói: **consumer treo trong business logic vẫn gửi heartbeat bình thường** — nên nó bị kick vì `max.poll.interval`, không phải `session.timeout`. Do đó tăng `session.timeout.ms` không bao giờ sửa được rebalance loop do xử lý chậm.

Bối cảnh lịch sử (điểm cộng): trước 0.10.1 chỉ có một timeout, heartbeat gửi trong `poll()`. Tách ra để phân biệt liveness của process và liveness của việc xử lý.

---

## Q4. Consumer dùng `read_committed`, `LOG-END-OFFSET` vẫn tăng nhưng consumer không nhận gì và không có lỗi. Chuyện gì xảy ra?

**Đáp án:** hanging transaction chặn LSO.

Cần giải thích được ba con trỏ: `LSO ≤ HW ≤ LEO`. Consumer `read_committed` chỉ đọc tới LSO. Một transaction mở tại offset X làm LSO đứng tại X, **chặn cả những message đã commit sau đó**, vì Kafka phải giữ ordering.

Cách xác minh: đọc lại bằng `isolation.level=read_uncommitted`. Thấy message ⇒ xác nhận.

Cách xử lý: chờ `transaction.timeout.ms`, hoặc `kafka-transactions.sh abort`.

Điểm cộng — bài học kiến trúc: `read_committed` gắn availability của consumer vào sức khoẻ của producer. Chỉ bật khi thật sự dùng transaction.

---

## Q5. Retry topic phá vỡ guarantee nào? Khi nào chấp nhận được?

**Đáp án:** ordering trong partition.

```
t=0  OrderCreated(id=1) lỗi → đẩy sang retry-5s
t=1  OrderUpdated(id=1) xử lý ngay, thành công
t=5  OrderCreated(id=1) retry thành công
→ UPDATE chạy trước CREATE
```

Chấp nhận được khi thoả **cả ba**: event độc lập không có invariant theo key; downstream có lỗi tạm thời kéo dài hơn ngân sách `max.poll.interval`; team đủ năng lực vận hành thêm topic.

Điểm cộng — nêu phương án thay thế cho domain cần ordering: retry in-place ngắn → circuit breaker + `container.pause()` khi downstream sập → DLQ cho lỗi vĩnh viễn. Nguyên tắc: *chấp nhận dừng partition còn hơn xử lý sai thứ tự.*

---

## Q6. Vì sao `CooperativeStickyAssignor` giảm downtime? Cái giá là gì?

**Cơ chế:** eager revoke **tất cả** partition của **tất cả** consumer trước khi assign lại (stop-the-world). Cooperative chỉ revoke những partition sẽ di chuyển; các partition khác tiếp tục được xử lý.

**Cái giá:**

- Cần **2 vòng** rebalance ⇒ tổng thời gian có thể **dài hơn**
- Không thể migrate trực tiếp: phải deploy 2 giai đoạn với danh sách `[RangeAssignor, CooperativeSticky]` trước, rồi mới bỏ RangeAssignor

**Điểm quan trọng:** cooperative không nhanh hơn, nó **không chặn**. Cái bạn được là throughput không về 0.

---

## Q7. Đảm bảo atomicity giữa "ghi DB" và "publish Kafka" mà không dùng distributed transaction?

**Đáp án:** transactional outbox hoặc CDC.

Nguyên lý cần nói rõ: **biến hai lần ghi thành một lần ghi.** Event trở thành một phần state của DB, được bảo vệ bởi cùng transaction ACID. Publish sang Kafka trở thành thao tác retry được vô hạn vì nguồn chân lý nằm trong DB.

Nêu được vì sao **không** dùng 2PC: Kafka không hỗ trợ XA; coordinator là SPOF; blocking protocol; throughput sụp.

So sánh polling vs CDC:

| | Polling | CDC |
|---|---|---|
| Độ trễ | 100ms–vài giây | ~10–100ms |
| Hạ tầng | Không thêm | Kafka Connect cluster |
| Rủi ro đặc thù | Job chết | **Replication slot đầy ⇒ sập DB** |

**Điểm cộng lớn:** nói rõ rằng outbox **vẫn là at-least-once** ⇒ consumer vẫn phải idempotent. Outbox giải quyết "mất event", không giải quyết "duplicate". Rất nhiều ứng viên nhầm hai thứ này.

---

## Q8. Một partition bị poison pill chặn 3 tiếng. Skip message đó mà không mất dữ liệu, không downtime?

Thứ tự các bước:

1. **Xác định chính xác offset lỗi** từ log (`topic-partition@offset` trong exception của Spring).
2. **Đọc và lưu message đó lại** trước khi skip — `kafka-console-consumer` với `--offset X --max-messages 1`, ghi ra file. Đây là bước không được bỏ: skip mà không lưu = mất dữ liệu.
3. **Skip**: hai cách
    - Đúng nhất: deploy `ErrorHandlingDeserializer` + `DefaultErrorHandler` với DLQ ⇒ message tự vào DLT, consumer đi tiếp. Không cần can thiệp thủ công.
    - Nhanh nhất (nếu không kịp deploy): dừng consumer, `kafka-consumer-groups.sh --reset-offsets --to-offset X+1 --execute`, khởi động lại. Nhưng phải chắc chắn đã lưu message ở bước 2.
4. **Xử lý message đã lưu** riêng, hoặc replay sau khi fix.
5. **Root cause**: vì sao message này lọt vào? Thường là schema evolution không tương thích ⇒ cần Schema Registry với `compatibility=BACKWARD`.

**Câu trả lời yếu:** reset offset ngay mà không lưu message lại.

---

## Q9. Rolling deploy trên k8s làm mất message. Kể ít nhất 3 nguyên nhân.

1. **`terminationGracePeriodSeconds` quá ngắn** so với thời gian xử lý batch ⇒ SIGKILL giữa chừng ⇒ mất (nếu đã commit) hoặc duplicate (nếu chưa).
2. **Offload sang thread pool không `join()`** ⇒ offset đã commit, việc còn trong queue ⇒ queue bốc hơi khi shutdown.
3. **`enable.auto.commit=true`** ⇒ offset commit theo timer, không theo logic.
4. **Không có `server.shutdown: graceful`** ⇒ Spring không đợi listener xử lý xong.
5. **Rebalance storm** khi nhiều pod restart gần nhau với eager assignor ⇒ `CommitFailedException` hàng loạt.

**Điểm cộng:** nêu ràng buộc số học `terminationGracePeriodSeconds > timeout-per-shutdown-phase > p99 batch time`, và nói rằng lỗi này **không tái hiện được ở môi trường test** vì test không rolling deploy — nên cần chủ động test bằng cách kill pod trong lúc có tải.

---

## Q10. Kafka có exactly-once. Vì sao vẫn cần idempotency?

**Đáp án:** EOS chỉ đúng cho luồng **Kafka → Kafka**.

Cơ chế của EOS: `sendOffsetsToTransaction()` đưa offset commit vào **cùng transaction** với output record. Đó là toàn bộ phép màu — và nó chỉ hoạt động vì `__consumer_offsets` cũng là một Kafka topic.

Ngay khi listener gọi HTTP hoặc ghi DB ngoài, guarantee sụp đổ: payment gateway không nằm trong Kafka transaction.

Ngoài ra, `enable.idempotence=true` ở producer chỉ chống duplicate **trong một session**; app restart ⇒ PID mới ⇒ retry sau restart vẫn tạo duplicate.

**Kết luận nên nói:** at-least-once + idempotent consumer cho kết quả tương đương về hiệu ứng, với chi phí thấp hơn, ít điểm gãy hơn, và hoạt động với mọi downstream.

---

## Q11. Thiết kế idempotency cho consumer xử lý payment. So sánh phương án.

| Kỹ thuật | Chống duplicate | Chống out-of-order | Chi phí |
|---|---|---|---|
| Unique constraint trên `event_id` | Có | **Không** | 1 insert + storage |
| Upsert / absolute value | Có | Không | Rất thấp |
| State machine guard | Có | **Có** | Thấp |
| Version check | Có | **Có** | Thấp |
| Redis SETNX | Có (có TTL) | Không | Thấp, nhưng không an toàn |

Với payment, nên kết hợp:

- Bảng `processed_events (event_id, consumer_group)` PK, insert **cùng transaction** với business logic
- State machine guard cho transition
- `Idempotency-Key` phía payment gateway cho side effect ra ngoài

Nêu được vì sao Redis SETNX một mình là **sai**: không nguyên tử với DB write (set Redis xong DB fail ⇒ mất vĩnh viễn), và TTL làm replay từ DLQ sau vài ngày lọt duplicate.

---

## Q12. Chọn số partition thế nào? Vì sao không cứ đặt thật nhiều?

Công thức: `throughput_đỉnh_2_năm × 2 / throughput_1_consumer_thread`.

Chi phí của partition nhiều:

- **Không thể giảm** — quyết định một chiều
- **Hỏng ordering theo key**: `hash(key) % N` đổi khi N đổi
- File handle + memory trên broker
- Leader election lâu hơn khi broker chết
- Batch nhỏ hơn ⇒ end-to-end latency tăng

**Điểm cộng:** nêu trade-off với ordering. Key có cardinality cao ⇒ cân bằng tốt nhưng ordering hẹp; key cardinality thấp ⇒ ordering rộng nhưng hot partition. Câu hỏi cần trả lời trước là *"đơn vị ordering thật sự mà nghiệp vụ cần là gì?"* — rất nhiều hệ thống dùng `tenantId` trong khi chỉ cần `orderId`.

---

## Q13. `CommitFailedException` xuất hiện. Ý nghĩa và hệ quả?

Consumer đã bị kick khỏi group **trước khi** kịp commit — gần như luôn do vượt `max.poll.interval.ms`.

Hệ quả quan trọng cần nói: **những message trong batch đó đã được xử lý rồi**, nhưng offset không commit ⇒ sẽ được xử lý lại. Nếu có side effect ra ngoài, side effect đó **đã xảy ra** và sẽ xảy ra lần nữa.

Đây là bằng chứng trực tiếp cho thấy idempotency không phải tuỳ chọn.

Fix: giảm `max.poll.records`, thêm timeout downstream. Tăng `max.poll.interval.ms` chỉ là băng dán.

---

## Q14. Thiết kế hệ thống xử lý 100k events/s với yêu cầu không mất dữ liệu và ordering theo customer.

Khung trả lời:

**Producer**: `acks=all`, `enable.idempotence=true`, key = `customerId`, outbox pattern nếu có DB write đi kèm.

**Topic**: partition ≈ 200 (100k/s ÷ ~500 msg/s per consumer thread × biên 2), RF=3, minISR=2.

**Vấn đề phải chủ động nêu — skew**: `customerId` có thể lệch nặng nếu có khách hàng lớn. Phương án: tách topic riêng cho top N customer, hoặc composite key nếu nghiệp vụ cho phép.

**Consumer**: `CooperativeStickyAssignor` + static membership, `max.poll.records` tính từ p99, idempotency table partition theo ngày.

**Bottleneck thật sự sẽ ở DB, không ở Kafka**: 100k insert/s vượt xa năng lực một PostgreSQL instance. Cần batch insert, hoặc sharding, hoặc chuyển sang store phù hợp hơn.

**Điểm cộng lớn:** nhận ra rằng bottleneck nằm ở downstream chứ không phải Kafka, và nói ra điều đó **trước khi** được hỏi.

---

## Q15. Lag tăng đều 2 tiếng nay. Hành động đầu tiên của bạn?

**Câu trả lời đúng bắt đầu bằng:** *"Phân loại trước — Stuck hay Slow."*

Chạy `--describe` hai lần cách 30s, so `CURRENT-OFFSET`.

- Không đổi ⇒ Stuck ⇒ scale out **vô ích hoặc có hại**
- Tăng chậm ⇒ Slow ⇒ tìm bottleneck **trước khi** scale

Câu hỏi thứ hai: *"lag này tương đương bao nhiêu giây?"* — lag 1 triệu trên topic 100k/s là 10 giây, không phải sự cố.

**Câu trả lời yếu:** "scale thêm consumer" — đây là bẫy của câu hỏi.

---

## Tổng kết: 5 điều phân biệt Senior với Middle

1. **Không tin một metric duy nhất.** Lag = 0 không có nghĩa là ổn.
2. **Phân loại trước khi hành động.** Stuck và Slow cần cách xử lý ngược nhau.
3. **Biết Kafka thường không phải thủ phạm.** Bottleneck ở downstream.
4. **Hiểu trade-off, không thuộc lòng best practice.** Retry topic đánh đổi ordering; static membership đánh đổi thời gian phát hiện lỗi; EOS đánh đổi throughput và rủi ro hanging transaction.
5. **Thiết kế cho failure, không cho happy path.** Idempotency, outbox và reconciliation là ba lớp bảo vệ độc lập, không thay thế nhau.

---

➡️ Tiếp theo: [13 — Roadmap](./13-roadmap-tiep-theo.md)
