# 04 — Idempotency

> Bài quan trọng nhất về mặt thực hành trong domain tài chính. Mọi thứ ở bài 03 dẫn tới đây.

!!! info "Phiên bản"
    Đã rà lại ngày 2026-12-29 theo các tài liệu gốc ghi ở cuối bài. Header `Idempotency-Key` hiện vẫn là bản nháp của IETF (bản 07, 10/2025), chưa phải chuẩn.

## 1. Khái niệm

### 1.1. Định nghĩa chính xác

Toán học: `f(f(x)) = f(x)`. Áp dụng lần thứ hai không thay đổi kết quả so với lần thứ nhất.

Trong hệ phân tán, định nghĩa hữu ích hơn:

> Một thao tác là **idempotent** nếu việc thực thi nó N lần (N ≥ 1) với **cùng một định danh** cho ra **cùng trạng thái hệ thống cuối cùng** và **cùng response** như thực thi 1 lần.

Hai vế "cùng trạng thái" và "cùng response" đều bắt buộc. Nhiều triển khai chỉ làm vế đầu: lần hai không tạo giao dịch trùng, nhưng trả về `409 Conflict`. Với client, `409` không phân biệt được với "request của tôi thất bại" → client lại rơi vào trạng thái UNKNOWN. **Idempotency đúng phải trả lại kết quả gốc.**

### 1.2. Bốn khái niệm bị nhầm lẫn

| Khái niệm | Nghĩa | Ví dụ |
|---|---|---|
| **Idempotent** | Lặp lại không đổi kết quả | `SET balance = 100` |
| **Commutative** | Đổi thứ tự không đổi kết quả | `+10` và `+20` |
| **Retry-safe** | An toàn để thử lại (thường vì idempotent, hoặc vì chắc chắn chưa xảy ra) | `Connection refused` → retry |
| **Deduplication** | Cơ chế *đạt được* idempotency bằng cách nhớ đã thấy request nào | Bảng `idempotency_key` |

`UPDATE balance = balance - 100` là **commutative nhưng không idempotent**. `UPDATE balance = 900` là **idempotent nhưng không commutative** (chạy sau một giao dịch khác sẽ ghi đè). Trong ledger, ta cần **cả hai**, đạt được bằng: append bút toán bất biến + unique constraint trên `transaction_ref`.

### 1.3. Bốn tầng đạt idempotency

Đây là khung phân tích tôi dùng khi review thiết kế. Chọn tầng thấp nhất khả thi.

| Tầng | Cơ chế | Ưu | Nhược |
|---|---|---|---|
| **1. Nghiệp vụ (natural)** | Thao tác vốn dĩ idempotent do bản chất state machine | Không cần hạ tầng | Không phải lúc nào cũng có |
| **2. Dữ liệu (constraint)** | `UNIQUE` trên business key, `INSERT ... ON CONFLICT DO NOTHING` | Đúng tuyệt đối, DB ép | Chỉ bảo vệ được INSERT; không lưu được response |
| **3. Ứng dụng (idempotency key)** | Bảng `idempotency_record` + claim atomic + lưu response | Tổng quát, trả lại response gốc | Phức tạp, cần TTL, cần xử lý race |
| **4. Vận chuyển** | HTTP method semantics, Kafka idempotent producer | Miễn phí | Phạm vi hẹp, không đủ |

**Tầng 1 — natural idempotency.** Ví dụ mạnh nhất và bị bỏ qua nhiều nhất:

```sql
-- Chuyển trạng thái có điều kiện: chạy N lần chỉ có tác dụng 1 lần
UPDATE loan
   SET status = 'DISBURSED', disbursed_at = now()
 WHERE id = :id AND status = 'APPROVED';
-- rowsAffected = 1 → lần đầu; = 0 → đã chuyển rồi (hoặc trạng thái không hợp lệ)
```

Một state machine với chuyển trạng thái **có điều kiện tiền đề** là idempotent miễn phí. Đây là lý do vì sao thiết kế domain bằng state machine tường minh có giá trị kỹ thuật, không chỉ giá trị mô hình hóa.

Tương tự với version-based apply (chống cả duplicate lẫn out-of-order):

```sql
UPDATE loan SET status = :s, version = :v
 WHERE id = :id AND version < :v;
```

**Tầng 2 — unique constraint.** Nền tảng của ledger:

```sql
CREATE TABLE ledger_entry (
    id            BIGSERIAL PRIMARY KEY,
    account_id    BIGINT NOT NULL,
    amount        NUMERIC(19,4) NOT NULL,
    txn_ref       VARCHAR(64) NOT NULL,
    leg           SMALLINT NOT NULL,          -- 1 = debit, 2 = credit
    created_at    TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uk_ledger_txn UNIQUE (txn_ref, leg)
);
```

Dù có bao nhiêu retry, bút toán chỉ vào một lần. **Bất biến này được ép ở tầng không ai bypass được** — kể cả một script chạy tay lúc 2 giờ sáng.

---

## 2. Cơ chế: idempotency key làm cho đúng

### 2.1. Thiết kế key

| Câu hỏi | Trả lời đúng | Lý do |
|---|---|---|
| Ai sinh key? | **Client** | Server sinh thì retry của client sẽ mang key mới → vô nghĩa |
| Sinh lúc nào? | Khi **ý định** hình thành, không phải khi gửi request | Retry phải mang key cũ |
| Nội dung? | UUID v4/v7, hoặc business key ổn định (`loanId + "DISB" + attemptNo`) | Không được suy ra từ payload có thể đổi |
| Phạm vi? | Theo **endpoint + tenant/merchant**, không toàn cục | Tránh va chạm ngữ nghĩa giữa các API |
| TTL? | ≥ cửa sổ retry tối đa của mọi client + biên an toàn. Với ngân hàng: **24h–7 ngày** | Đối tác có thể retry sau khi hệ thống họ phục hồi |

**Sai lầm phổ biến:** sinh key bằng hash của payload. Nếu payload chứa `timestamp` hoặc `requestId` tự sinh, mỗi retry cho ra hash khác → hoàn toàn vô dụng. Nếu payload *không* chứa gì thay đổi, thì hai giao dịch hợp lệ giống hệt nhau (khách chuyển 100k hai lần liên tiếp) sẽ bị coi là trùng → **chặn nhầm giao dịch thật**. Hash payload là con dao hai lưỡi; chỉ dùng khi đã hiểu rõ cả hai lưỡi.

### 2.2. Race condition — phần bị làm sai nhiều nhất

Triển khai ngây thơ:

```java
// SAI
var existing = repo.findByKey(key);
if (existing != null) return existing.getResponse();
var result = doBusiness(req);        // hai request cùng vào đây
repo.save(new Record(key, result));
```

Hai request đồng thời (client timeout ở 3 s rồi retry ngay, request đầu vẫn đang chạy) đều thấy `existing == null` → **cùng thực thi nghiệp vụ**. Đây chính là kịch bản C ở bài 03, và nó xảy ra thường xuyên hơn người ta tưởng.

**Nguyên tắc: phải "chiếm chỗ" (claim) một cách atomic TRƯỚC khi làm nghiệp vụ.**

```sql
CREATE TABLE idempotency_record (
    tenant_id      VARCHAR(64)  NOT NULL,
    endpoint       VARCHAR(100) NOT NULL,
    idem_key       VARCHAR(255) NOT NULL,
    request_hash   VARCHAR(64)  NOT NULL,   -- phát hiện key bị tái dùng với payload khác
    status         VARCHAR(20)  NOT NULL,   -- IN_PROGRESS | SUCCEEDED | FAILED_PERMANENT | FAILED_TRANSIENT | UNKNOWN
    response_code  INT,
    response_body  JSONB,
    resource_id    VARCHAR(64),             -- id giao dịch đã tạo
    created_at     TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    expires_at     TIMESTAMPTZ NOT NULL,
    locked_until   TIMESTAMPTZ,             -- chống IN_PROGRESS kẹt vĩnh viễn
    PRIMARY KEY (tenant_id, endpoint, idem_key)   -- hai đối tác trùng key không ảnh hưởng nhau
);
```

Claim atomic bằng chính DB:

```sql
INSERT INTO idempotency_record (tenant_id, endpoint, idem_key, request_hash, status, expires_at, locked_until)
VALUES (:tenant, :ep, :key, :hash, 'IN_PROGRESS', now() + interval '7 days', now() + interval '60 seconds')
ON CONFLICT (tenant_id, endpoint, idem_key) DO NOTHING
RETURNING idem_key;
```

- Trả về 1 dòng → **tôi là người đầu tiên**, tiến hành nghiệp vụ.
- Trả về 0 dòng → đã có người khác. Đọc bản ghi và xử lý theo `status`.

### 2.3. Máy trạng thái của idempotency record

```
                     ┌─────────────┐
   request mới ─────▶│ IN_PROGRESS │
                     └──────┬──────┘
                            │
              ┌─────────────┼──────────────┐
              ▼             ▼              ▼
        ┌───────────┐ ┌──────────┐  ┌──────────────┐
        │ SUCCEEDED │ │  FAILED  │  │ locked_until │
        └───────────┘ └──────────┘  │   hết hạn    │
              │             │       └──────┬───────┘
   replay response      replay lỗi         │
                        (hoặc cho retry)   ▼
                                    cần đối soát /
                                    cho phép claim lại
```

**Xử lý khi gặp bản ghi có sẵn:**

| Trạng thái | Trả về gì | Ghi chú |
|---|---|---|
| `SUCCEEDED` | Response gốc + `Idempotent-Replay: true` | Đây là mục tiêu chính |
| `FAILED` (lỗi nghiệp vụ, ví dụ số dư không đủ) | Response lỗi gốc | Retry cũng vô ích |
| `FAILED` (lỗi hạ tầng, **chắc chắn chưa có tác dụng**) | Cho phép claim lại | Ví dụ không kết nối được tới downstream |
| `UNKNOWN` (timeout, đứt kết nối giữa chừng) | `409`, đưa vào hàng đợi xác minh | **Không** cho claim lại: tiền có thể đã đi. Xem [bài 12](12-case-study-payment-timeout.md) |
| `IN_PROGRESS`, `locked_until` chưa hết | **`409` + `Retry-After`** | Không được chờ đồng bộ (giữ thread) |
| `IN_PROGRESS`, `locked_until` đã hết | Nguy hiểm: worker cũ có thể vẫn sống (GC pause). Xem 2.5 | |
| `request_hash` khác | **`422`** | Client dùng lại key cho payload khác — lỗi nghiêm trọng phía client |

**Điểm tinh tế về `FAILED`:** phải phân biệt *deterministic failure* (số dư không đủ, sai định dạng → retry vô nghĩa, replay lỗi cũ), *transient failure* (không kết nối được, chắc chắn chưa có gì xảy ra → cho thử lại) và *không biết* (downstream timeout → phải xác minh trước). Gộp chung các loại này là lỗi thiết kế: hoặc bạn chặn vĩnh viễn một giao dịch đáng lẽ thành công, hoặc tệ hơn, bạn chạy lại một giao dịch đã thành công.

**Mã trạng thái** ở bảng trên theo bản nháp IETF: `409` khi request gốc còn đang chạy, `422` khi key bị dùng lại với nội dung khác. Stripe chọn hơi khác: họ lưu cả mã lỗi lẫn body của lần đầu, và trả lại y nguyên, **kể cả lỗi 500**. Với Stripe, muốn thử lại thật sự sau lỗi thì client phải đổi key. Không cách nào sai; điều quan trọng là ghi rõ trong tài liệu API.

### 2.4. Vấn đề transaction boundary trong Spring — chỗ hay sai

Bản ghi idempotency và nghiệp vụ **không thể** nằm trong cùng một transaction nếu bạn muốn `IN_PROGRESS` hiển thị cho request song song. Transaction chưa commit thì không ai thấy.

```java
@Service
@RequiredArgsConstructor
public class IdempotentExecutor {

    private final IdempotencyRepository repo;
    private final TransactionTemplate requiresNew;   // PROPAGATION_REQUIRES_NEW

    public <T> IdemResult<T> execute(String key, String endpoint,
                                     String requestHash, Duration lockFor,
                                     Supplier<T> business) {

        // (1) CLAIM — transaction riêng, commit ngay
        boolean claimed = requiresNew.execute(s ->
            repo.tryClaim(key, endpoint, requestHash, lockFor) == 1);

        if (!claimed) {
            IdempotencyRecord r = repo.findByKey(key);           // đã commit nên đọc được
            if (!r.getRequestHash().equals(requestHash))
                throw new IdempotencyKeyReuseException(key);
            return switch (r.getStatus()) {
                case SUCCEEDED, FAILED_PERMANENT -> IdemResult.replay(r);
                case IN_PROGRESS, UNKNOWN -> throw new RequestInProgressException(key);
                case FAILED_TRANSIENT -> retryClaim(key, endpoint, requestHash, lockFor, business);
            };
        }

        // (2) NGHIỆP VỤ — transaction riêng
        try {
            T result = business.get();
            requiresNew.executeWithoutResult(s -> repo.markSucceeded(key, result));
            return IdemResult.fresh(result);
        } catch (BusinessRuleException e) {          // lỗi xác định
            requiresNew.executeWithoutResult(s -> repo.markFailedPermanent(key, e));
            throw e;
        } catch (NotExecutedException e) {           // chắc chắn chưa có tác dụng gì
            requiresNew.executeWithoutResult(s -> repo.markFailedTransient(key, e));
            throw e;
        } catch (Exception e) {                      // còn lại: KHÔNG BIẾT
            requiresNew.executeWithoutResult(s -> repo.markUnknown(key, e));
            throw e;                                 // job xác minh sẽ quyết định, không phải client
        }
    }
}
```

`NotExecutedException` là exception của bạn, chỉ ném khi chứng minh được (ví dụ `ConnectException` ở lần gọi duy nhất). Nghi ngờ thì để rơi xuống nhánh cuối. Code rút gọn: tham số tenant được lược đi, và nhánh `retryClaim` phải dùng `UPDATE ... WHERE status = 'FAILED_TRANSIENT'` để chỉ một request thắng.

**Ba điểm phải nhớ:**

1. `markSucceeded` chạy ở transaction khác với `business.get()`. Có cửa sổ: nghiệp vụ đã commit nhưng record vẫn `IN_PROGRESS` (process chết ở giữa). Khi đó `locked_until` hết hạn → phải có cơ chế **đối chiếu với dữ liệu nghiệp vụ** (xem 2.5), không được mù quáng cho claim lại.
2. **Cách tránh cửa sổ đó**: nếu nghiệp vụ nằm cùng DB, hãy `markSucceeded` **trong cùng transaction nghiệp vụ** (chỉ `tryClaim` là REQUIRES_NEW). Khi đó nghiệp vụ + kết quả idempotency là atomic. Đây là thiết kế tôi khuyến nghị khi cùng datasource.
3. Nếu nghiệp vụ gọi hệ thống ngoài (bank), không có transaction nào bao được → bắt buộc dùng cơ chế in-doubt của bài 12.

### 2.5. Chống `IN_PROGRESS` kẹt

`locked_until` hết hạn **không chứng minh** worker cũ đã chết (GC pause, bài 03). Ba cách xử lý, theo thứ tự an toàn giảm dần:

1. **Đối chiếu nguồn sự thật nghiệp vụ.** Trước khi cho claim lại, kiểm tra: đã có `ledger_entry` với `txn_ref = key` chưa? Nếu có → nghiệp vụ đã xong, chỉ là record chưa update → chữa record thành `SUCCEEDED`. Đây là cách đúng nhất vì nó không dựa vào thời gian.
2. **Fencing:** mỗi lần claim tăng `attempt_no`; nghiệp vụ ghi kèm `attempt_no`; unique constraint trên `(txn_ref)` (không có attempt) khiến worker cũ ghi thất bại.
3. **Chỉ dựa vào TTL** — chấp nhận rủi ro. Chỉ dùng cho thao tác mà trùng lặp là vô hại.

### 2.6. Redis hay PostgreSQL?

| | PostgreSQL | Redis |
|---|---|---|
| Atomic claim | `INSERT ... ON CONFLICT` | `SET key val NX PX ttl` |
| Bền vững | **Có** (WAL, fsync) | Có điều kiện (AOF `everysec` → mất khoảng 1 giây cuối; RDB → mất nhiều hơn) |
| Cùng transaction với nghiệp vụ | **Được** (nếu cùng DB) | Không bao giờ |
| Lưu response lớn | Tốt (JSONB) | Tốn RAM |
| TTL tự động | Cần job dọn / partition | **Tự động** |
| Latency | Thấp, gồm một lần fsync | Thấp hơn |
| Failover | Không mất nếu replication đồng bộ; async thì **có thể mất** | **Redis Sentinel/Cluster: replication bất đồng bộ → có thể mất key khi failover** |

**Quan điểm của tôi:** với giao dịch tiền, dùng **PostgreSQL** làm nguồn sự thật cho idempotency. Điểm quyết định không phải latency mà là: (a) có thể atomic với nghiệp vụ, (b) không mất khi failover. Redis phù hợp làm **tầng lọc nhanh phía trước** (giảm tải DB cho các request replay), nhưng quyết định cuối cùng vẫn ở DB.

Nếu bắt buộc dùng Redis đơn lẻ cho idempotency: hiểu rằng bạn đang chấp nhận một cửa sổ mất mát khi failover, và phải có đối soát bù.

### 2.7. Idempotency cho Kafka consumer (inbox pattern)

```java
@KafkaListener(topics = "loan.disbursed")
@Transactional                                  // một transaction duy nhất
public void onDisbursed(ConsumerRecord<String, LoanDisbursed> rec) {
    String eventId = header(rec, "event-id");   // do outbox sinh, ổn định qua mọi lần gửi lại
    if (inboxRepo.insertIfAbsent(eventId) == 0) return;   // đã xử lý → bỏ qua
    crmService.upsertCustomer(rec.value());     // nghiệp vụ, cùng transaction
}
```

`insertIfAbsent` = `INSERT ... ON CONFLICT DO NOTHING`. Vì cả hai nằm trong một transaction PostgreSQL, việc đánh dấu đã xử lý và tác dụng nghiệp vụ là **atomic**. Offset commit vào Kafka ở ngoài transaction đó — nếu crash sau commit DB trước commit offset, message được đọc lại và bị inbox chặn. Đúng như thiết kế.

**Lưu ý:** `event-id` phải do **producer** sinh và ổn định. Nếu dùng `topic-partition-offset` làm dedup key thì sẽ hỏng khi topic được replay hoặc mirror sang cluster khác.

---

## 3. Ví dụ trong domain

### 3.1. API giải ngân

```
POST /v1/disbursements
Idempotency-Key: 018f3c2a-7b41-7c9e-b2d1-9f8a6e5d4c3b
Content-Type: application/json

{ "loanId": 992301, "amount": 50000000, "bankAccount": "0123456789", "bankCode": "VCB" }
```

Phản hồi lần 1: `201 Created` + `{ "disbursementId": "DSB-2026-0001", "status": "PROCESSING" }`
Phản hồi lần 2 (cùng key): **cùng mã `201`, cùng body** + header `Idempotent-Replay: true`

Chú ý `status: PROCESSING` — không phải `SUCCESS`. Vì thời điểm này ta chưa biết bank đã hạch toán chưa. Đây là mô hình hóa trạng thái UNKNOWN một cách tường minh (bài 12).

### 3.2. Ghi nhận thanh toán từ file đối soát

File đối soát cuối ngày từ ngân hàng, chạy lại nhiều lần (do lỗi parse, do file được gửi lại). Không cần idempotency key tầng ứng dụng — dùng **tầng 2**:

```sql
INSERT INTO repayment (loan_id, amount, bank_txn_ref, value_date)
VALUES (...)
ON CONFLICT (bank_txn_ref) DO NOTHING;
```

`bank_txn_ref` là business key tự nhiên do bank cấp. Đơn giản hơn nhiều so với dựng idempotency layer. **Luôn tìm business key tự nhiên trước khi dựng cơ chế mới.**

### 3.3. Gọi bureau tín dụng (CIC/PCB)

Truy vấn là **read-only** → tự nhiên idempotent → retry thoải mái. Nhưng: mỗi truy vấn **tốn phí** và bị **tính vào số lần hỏi tín dụng** của khách. Vậy nên vẫn cần dedup — nhưng dedup ở đây là để **tiết kiệm chi phí**, không phải để bảo vệ tính đúng đắn. Giải pháp: cache kết quả theo `(cccd, ngày)` với TTL, không cần idempotency key.

*Bài học:* xác định rõ idempotency đang bảo vệ điều gì — tính đúng đắn, chi phí, hay trải nghiệm. Mức độ nghiêm ngặt khác nhau.

---

## 4. Trade-off

| Phương án | Chi phí ghi | Bảo vệ được gì | Trả lại response gốc | Khi nào chọn |
|---|---|---|---|---|
| Natural (conditional update) | 0 | Chuyển trạng thái | Không | **Ưu tiên đầu tiên** — luôn hỏi "có làm được không?" |
| Unique constraint trên business key | 0 | INSERT trùng | Không | Khi có key tự nhiên (bank ref, file line id) |
| Idempotency record (DB) | +1 INSERT, +1 UPDATE | Mọi thứ | **Có** | API công khai, đối tác bên ngoài |
| Redis SETNX | +1 round trip | Mọi thứ | Có (nếu lưu response) | Throughput rất cao, chấp nhận mất khi failover |
| Kafka idempotent producer | 0 | Trùng do retry mạng | Không áp dụng | Luôn bật |
| Inbox pattern | +1 INSERT | Trùng do at-least-once | Không áp dụng | Mọi consumer có side effect |

**Chi phí lưu trữ:** với 1 triệu giao dịch/ngày và TTL 7 ngày, bảng idempotency có 7 triệu dòng. Không lớn, nhưng phải: (a) dọn định kỳ. Cẩn thận với partition theo ngày: PostgreSQL bắt khóa chính chứa cột partition, nên key gửi lại sau nửa đêm rơi vào partition khác và **không bị chặn** ([bài 10](10-partitioning.md), mục 2.6). An toàn hơn là `DELETE` theo lô nhỏ, hoặc partition theo hash của key, (b) không index thừa, (c) không lưu response body quá lớn.

---

## 5. Best practices

1. **Ưu tiên natural idempotency.** Nhiều đội dựng cả tầng idempotency cho một thao tác vốn đã có thể viết thành conditional update.
2. **Claim atomic trước, nghiệp vụ sau.** Không bao giờ `check-then-act`.
3. **Lưu và replay response gốc**, kèm header cho client biết đây là replay.
4. **Phân biệt FAILED tạm thời và FAILED vĩnh viễn.**
5. **Kiểm tra `request_hash`** để bắt lỗi client tái dùng key với payload khác — đây là bug phía client mà bạn phải phát hiện hộ họ, nếu không bạn sẽ trả nhầm response.
6. **TTL ≥ cửa sổ retry dài nhất của đối tác.** Hỏi rõ trong hợp đồng tích hợp. Đừng đoán: có đối tác gửi lại theo lô vào hôm sau.
7. **Idempotency key phải xuất hiện trong log và trace** (`MDC`, span attribute). Khi có sự cố, đây là thứ đầu tiên ops cần để lần theo.
8. **Dọn bảng idempotency đều đặn theo lô nhỏ.** Không partition theo ngày nếu ngày không nằm trong key.
9. **Đối soát bằng nguồn sự thật nghiệp vụ**, không chỉ bằng TTL, khi xử lý `IN_PROGRESS` kẹt.
10. **Ghi vào tài liệu API:** key format, TTL, hành vi khi replay, hành vi khi `IN_PROGRESS`. Nếu đối tác không biết bạn hỗ trợ idempotency, họ sẽ không gửi key.

---

## 6. Lỗi production thường gặp

**1. Check-then-act không atomic** → hai giải ngân cho cùng một hồ sơ. Lỗi kinh điển, tốn tiền thật, và chỉ xuất hiện dưới tải cao nên test không bắt được.

**2. Trả `409` cho request replay.** Client coi `409` là lỗi, hiển thị "giao dịch thất bại" trong khi tiền đã chuyển. Khách khiếu nại. Đây là lỗi *đúng về mặt kỹ thuật, sai về mặt hợp đồng*.

**3. Idempotency key sinh phía server.** Mỗi lần client retry là một key mới. Toàn bộ cơ chế trở thành trang trí.

**4. Key sinh từ hash payload có timestamp.** Cùng vấn đề, khó phát hiện hơn.

**5. TTL 1 giờ, đối tác retry sau 6 giờ.** Bản ghi đã bị dọn → xử lý như request mới → giao dịch trùng. Rất hay gặp khi tích hợp với hệ thống ngân hàng có batch reconciliation.

**6. `@Transactional` bao cả claim lẫn nghiệp vụ.** `IN_PROGRESS` không bao giờ hiển thị cho request song song vì chưa commit → mất tác dụng chống đồng thời. Vẫn còn tác dụng chống retry *tuần tự*, nên bug này rất dễ lọt qua review.

**7. Redis dùng làm idempotency store, failover mất key.** Sentinel promote replica chưa nhận key mới nhất → request retry ngay sau đó tạo giao dịch trùng. Xác suất thấp, hậu quả cao.

**8. Consumer idempotent nhưng side effect thì không.** Consumer chặn được duplicate ở DB, nhưng **email/SMS đã gửi** trước khi check. Nguyên tắc: kiểm tra dedup **trước** mọi side effect, kể cả side effect "vô hại".

**9. Không idempotent ở tầng compensation.** Saga rollback được retry → hoàn tiền hai lần. Bù trừ cũng phải idempotent, thường bị quên vì nó nằm ở nhánh lỗi ít được test.

**10. Bảng idempotency không được dọn** → 200 triệu dòng, index không vừa buffer cache, mỗi INSERT chậm dần. Hiệu năng suy giảm âm thầm trong nhiều tháng.

---

## 7. Case production

### Stripe: một header cho mọi lệnh ghi

**Bối cảnh.** Khách hàng của Stripe gọi API trừ tiền qua Internet. Stripe chia lỗi mạng làm ba: không kết nối được, đứt giữa lúc server đang làm, và làm xong nhưng câu trả lời không về. Ở hai trường hợp sau, client không thể biết tiền đã bị trừ chưa.

**Thiết kế.** Client sinh một khóa ngẫu nhiên cho mỗi *ý định*, gửi trong header `Idempotency-Key`, và gửi lại đúng khóa đó khi thử lại. Server ghép khóa với kết quả đã có:

- Chưa thấy khóa bao giờ: xử lý bình thường.
- Lần trước dở dang: làm tiếp, hoặc làm lại từ đầu nếu transaction đã rollback sạch.
- Lần trước đã xong: trả lại kết quả đã lưu.

Thư viện client của họ tự retry, với backoff tăng dần và jitter, dùng lại đúng khóa.

**Những chi tiết đáng chép lại**, lấy từ tài liệu API v1:

| Quyết định | Stripe chọn |
|---|---|
| Lưu gì | Mã trạng thái và body của lần đầu, kể cả lỗi 500 |
| Bắt đầu lưu khi nào | Sau khi endpoint bắt đầu chạy. Sai tham số hoặc đụng request đang chạy thì không lưu, thử lại được |
| Cùng khóa, khác tham số | Báo lỗi |
| Giữ bao lâu | Ít nhất 24 giờ. Sau đó khóa bị xóa, gửi lại là request **mới** |
| Khóa | Tối đa 255 ký tự, không chứa dữ liệu nhạy cảm |

**Áp vào hệ thống của bạn.** Bốn kiểm tra, mỗi cái viết được thành integration test:

1. Hai request cùng khóa gửi **song song**: đúng một bút toán, request kia nhận `409` hoặc kết quả gốc.
2. Gửi lại sau khi xong: cùng mã, cùng body.
3. Cùng khóa, khác số tiền: `422`.
4. Giết process giữa `business.get()` và `markSucceeded`: bản ghi kẹt được job xác minh xử lý, không sinh bút toán thứ hai.

Trên production, đếm bản ghi kẹt:

```sql
SELECT status, count(*), min(created_at) AS cu_nhat
  FROM idempotency_record
 WHERE status IN ('IN_PROGRESS', 'UNKNOWN') AND locked_until < now()
 GROUP BY status;
```

**Giới hạn.** Đây là bài giới thiệu thiết kế, không phải postmortem; Stripe không nêu sự cố hay số liệu. Khóa của Stripe chỉ che được đoạn từ client tới Stripe.

---

## 8. Câu hỏi Senior / Architect

**Q1. Thiết kế idempotency cho API chuyển tiền.**
Khung trả lời: (a) client sinh key, gửi qua header; (b) claim atomic bằng `INSERT ON CONFLICT` với `IN_PROGRESS`; (c) nghiệp vụ, lý tưởng là commit cùng transaction với việc đánh dấu `SUCCEEDED`; (d) lưu response, replay khi gặp lại; (e) kiểm tra request hash; (f) TTL theo cửa sổ retry của đối tác; (g) xử lý `IN_PROGRESS` bằng `409 + Retry-After`; (h) đối soát cho các bản ghi kẹt. Nếu ứng viên không nhắc tới bước (b) atomic hoặc bước (d) replay, họ chưa từng vận hành thứ này.

**Q2. Idempotency key nên do client hay server sinh?**
Client. Lý do đã nêu. Câu hỏi phụ hay: *"Nếu đối tác từ chối gửi key thì sao?"* → dùng business key tự nhiên (mã giao dịch của họ), hoặc chấp nhận hash payload + cửa sổ thời gian ngắn và ghi rõ hạn chế trong tài liệu.

**Q3. `INSERT ... ON CONFLICT DO NOTHING` có đủ để chống trùng không?**
Đủ cho *tính đúng đắn của dữ liệu*, không đủ cho *hợp đồng API* — bạn biết là trùng nhưng không có response gốc để trả lại. Và nó không bảo vệ các side effect ngoài DB.

**Q4. Retry và idempotency, cái nào phải có trước?**
Idempotency. Bật retry trên một thao tác chưa idempotent là chủ động tạo ra duplicate. Trong review kiến trúc, mọi cấu hình retry đều phải kèm câu trả lời "thao tác này idempotent nhờ cơ chế nào".

**Q5. Có tình huống nào không cần idempotency không?**
Có: thao tác read-only không tốn phí; thao tác mà trùng lặp là vô hại theo nghiệp vụ (cập nhật last-seen); và các luồng at-most-once có chủ đích (metrics). Ngoài ra, trong domain tài chính, giả định mặc định là **cần**.

**Q6. Idempotency có giải quyết được vấn đề timeout khi gọi bank không?**
Chỉ một nửa. Nó cho phép bạn **retry an toàn** — nếu bank có hỗ trợ idempotency key. Nếu bank không hỗ trợ (rất thường gặp với core banking cũ), bạn không được retry; bạn phải dùng **query API + reconciliation**. Đây là điểm chuyển sang bài 12.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Stripe, [Designing robust and predictable APIs with idempotency](https://stripe.com/blog/idempotency)
- Stripe API v1, [Idempotent requests](https://docs.stripe.com/api/idempotent_requests)
- IETF, [The Idempotency-Key HTTP Header Field, draft-07](https://datatracker.ietf.org/doc/html/draft-ietf-httpapi-idempotency-key-header-07), 15/10/2025

---

**Tiếp theo:** [`05-distributed-lock.md`](./05-distributed-lock.md)
