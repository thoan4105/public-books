# 12 — Case Study: "Payment Service gọi Bank Service, request timeout. Làm sao biết giao dịch đã thành công hay chưa?"

> Bài hội tụ. Mọi công cụ từ bài 01–11 được dùng ở đây.

---

!!! info "Phiên bản"
    Đã rà lại ngày 2026-12-29 theo các tài liệu gốc ghi ở cuối bài. Kịch bản và code là ví dụ minh họa, không phải một sự cố cụ thể. Mốc thời gian và SLA phải lấy từ hợp đồng với ngân hàng của bạn.

## 1. Đọc lại câu hỏi

Câu hỏi này là một bài kiểm tra, và điều nó kiểm tra không phải là "bạn biết retry không". Nó kiểm tra ba thứ:

1. Bạn có hiểu **timeout ≠ thất bại** không?
2. Bạn có mô hình hóa trạng thái **UNKNOWN** trong domain không?
3. Bạn có nghĩ tới **vận hành và đối soát**, hay chỉ nghĩ tới code?

Câu trả lời sai điển hình: *"Retry vài lần, nếu vẫn lỗi thì rollback và báo thất bại."* Câu này sai ở cả ba điểm và trong hệ thống thật nó tạo ra giao dịch trùng hoặc tiền thất lạc.

### 1.1. Câu trả lời ngắn (nếu chỉ có 60 giây)

> Timeout nghĩa là **không biết**, không phải thất bại. Ba khả năng: request chưa tới, đã xử lý xong nhưng response mất, hoặc đang xử lý và sẽ xong sau khi tôi đã bỏ cuộc. Vì vậy tôi **không** kết luận, và **không** retry mù. Tôi chuyển giao dịch sang trạng thái `IN_DOUBT` và giải quyết bằng ba cơ chế theo thứ tự: (1) **query API** hỏi lại trạng thái theo mã tham chiếu của tôi; (2) nếu bank hỗ trợ **idempotency key**, retry an toàn với cùng key; (3) nếu cả hai không có, **reversal** hoặc chờ **file đối soát** cuối ngày. Trong suốt thời gian đó tiền được giữ ở trạng thái treo, khách hàng thấy "đang xử lý", và có hàng đợi vận hành với SLA để không giao dịch nào bị bỏ quên.

Phần còn lại của bài là chi tiết.

---

## 2. Phân tích trạng thái

### 2.1. Cây khả năng

```
Payment Service ──[1] gửi request──▶ Network ──[2]──▶ Bank Gateway ──[3]──▶ Core Banking
                                                                              │
                ◀──[6]── Network ◀──[5]── Gateway ◀──[4]── ghi sổ, trừ tiền ───┘
```

Timeout có thể xảy ra ở bất kỳ điểm nào:

| Điểm hỏng | Tiền đã chuyển? | Client thường thấy gì |
|---|---|---|
| [1] request chưa rời khỏi máy | ❌ Chưa | Lỗi DNS, connection refused |
| [2] mất trên đường đi | ❌ Chưa | Read timeout |
| [3] gateway nhận, còn nằm trong hàng đợi | ⏳ Chưa, nhưng **có thể sẽ** | Read timeout |
| [4] core đang xử lý, chưa commit | ⏳ Chưa xác định | Read timeout |
| [4'] core đã commit | ✅ **Rồi** | Read timeout |
| [5] response mất ở gateway | ✅ **Rồi** | Read timeout hoặc 5xx |
| [6] response mất trên đường về | ✅ **Rồi** | Read timeout, connection reset |

**Nhìn cột cuối:** sáu trong bảy dòng cho cùng một kết quả là read timeout. Từ phía client, không có cách nào phân biệt chúng.

Tỉ lệ giữa các nhánh thì tùy lúc. Bank chạy bình thường mà mạng chớp tắt: nhiều khả năng tiền đã đi. Bank đang quá tải: request có thể còn nằm trong hàng đợi và sẽ được xử lý *sau khi* bạn đã bỏ cuộc. Muốn biết con số của mình, lấy các ca in-doubt tháng trước và đếm kết quả đối soát.

Vì vậy "timeout → báo thất bại cho khách" là một lần đoán, và đoán sai thì mất tiền.

### 2.2. Phân biệt loại lỗi để định hướng xử lý

| Lỗi | Đã tới bank? | Hành động |
|---|---|---|
| `UnknownHostException`, `ConnectException` | ❌ Chưa, **nếu client không tự retry** | **FAILED** thật, an toàn để hủy |
| `ConnectTimeoutException` | ❌ Gần như chắc chưa | FAILED, retry an toàn |
| `SocketTimeoutException` (read) | ⚠️ **KHÔNG BIẾT** | **IN_DOUBT** |
| HTTP 5xx từ gateway | ⚠️ Không biết (gateway có thể đã forward) | IN_DOUBT |
| HTTP 400, 422 (validate lỗi) | ❌ Chưa xử lý | FAILED thật |
| HTTP 408, 409, 429 | ⚠️ Tùy tài liệu của bank | 409 có thể nghĩa là "giao dịch này đã có": hỏi lại trạng thái |
| HTTP 200 với mã lỗi nghiệp vụ | ❌ Đã từ chối | FAILED thật |
| Kết nối bị reset giữa chừng | ⚠️ Không biết | IN_DOUBT |

**Bẫy của dòng đầu.** Nhiều HTTP client tự thử lại ngầm. Lần một gửi được rồi đứt, lần hai không kết nối được, và bạn chỉ thấy `ConnectException` của lần hai. Tắt retry tự động trên client gọi bank thì dòng đầu mới đúng.

**Đây là bảng cần được mã hóa vào code**, không phải để trong đầu. Trong thực tế đa số hệ thống gộp tất cả vào `catch (Exception e)` và đó là gốc rễ của vấn đề.

---

## 3. Máy trạng thái đúng

### 3.1. Trạng thái

```
                    ┌───────────┐
                    │ INITIATED │  (đã ghi ý định, chưa gọi bank)
                    └─────┬─────┘
                          │ gọi bank
                    ┌─────▼─────┐
              ┌─────│ SUBMITTED │─────┐
              │     └─────┬─────┘     │
     200 + OK │           │ timeout / │ 200 + REJECT
              │           │ 5xx       │  hoặc 4xx
        ┌─────▼─────┐ ┌───▼─────┐ ┌───▼────┐
        │ SUCCEEDED │ │IN_DOUBT │ │ FAILED │
        └───────────┘ └───┬─────┘ └────────┘
                          │
              ┌───────────┼──────────────┬─────────────┐
     query=OK │  query=NOT_FOUND         │ query=FAIL  │ hết SLA
        ┌─────▼─────┐ ┌───▼─────────┐ ┌──▼─────┐ ┌─────▼──────────┐
        │ SUCCEEDED │ │  RETRYABLE  │ │ FAILED │ │ MANUAL_REVIEW  │
        └───────────┘ └─────────────┘ └────────┘ └────────────────┘
```

**Điểm cốt lõi: `IN_DOUBT` là một trạng thái hạng nhất trong domain model.** Nếu enum trạng thái của bạn chỉ có `SUCCESS` và `FAILED`, hệ thống đã sai từ mô hình, và không có lượng code nào cứu được.

Trong ngân hàng, thuật ngữ chuẩn cho trạng thái này là **in-doubt transaction** hoặc **pending settlement**. Nó tồn tại trong mọi chuẩn thanh toán (ISO 8583 có `reversal advice` cho chính tình huống này).

### 3.2. Tiền ở đâu trong lúc IN_DOUBT

Đây là câu hỏi nghiệp vụ mà kỹ sư hay bỏ qua. Không được:

- Ghi nhận là đã chi (sổ sách sai nếu thực ra bank từ chối)
- Ghi nhận là chưa chi (khách có thể yêu cầu chi lại → chi hai lần)

Đúng: dùng **tài khoản trung gian (suspense account)**. Bút toán:

```
Lúc INITIATED:   Nợ  Cho vay khách hàng                  50,000,000
                 Có  Tiền giải ngân đang chuyển          50,000,000

Khi SUCCEEDED:   Nợ  Tiền giải ngân đang chuyển          50,000,000
                 Có  Tiền gửi tại ngân hàng đối tác      50,000,000

Khi FAILED:      Nợ  Tiền giải ngân đang chuyển          50,000,000
                 Có  Cho vay khách hàng                  50,000,000   (đảo)
```

Tiền rời khỏi ngân hàng nên tài khoản tiền gửi (tài sản) được ghi **Có**. Tên và số hiệu tài khoản thật phải do kế toán chốt; có nơi chỉ ghi nhận dư nợ khi tiền đã đi.

Số dư của tài khoản trung gian ở bất kỳ thời điểm nào = tổng giá trị các giao dịch đang treo. **Đây là chỉ số vận hành quan trọng nhất**: nếu nó tăng dần và không về gần 0 mỗi ngày, hệ thống đang tích tụ giao dịch không được giải quyết.

---

## 4. Ba cơ chế giải quyết, theo thứ tự ưu tiên

### 4.1. Cơ chế 1 — Query API (tốt nhất)

Hỏi bank: *"Giao dịch với mã tham chiếu `PMT-20260828-000123` của tôi có tồn tại không, trạng thái gì?"*

**Điều kiện tiên quyết:** mã tham chiếu phải do **bạn** sinh và gửi trong request gốc. Nếu bạn chỉ dựa vào mã do bank trả về, thì khi timeout bạn không có gì để hỏi.

> **Đây là điều khoản tích hợp quan trọng nhất cần đàm phán với ngân hàng, quan trọng hơn cả throughput hay SLA latency.** Nếu hợp đồng tích hợp không có query-by-my-reference, mọi thứ còn lại là chắp vá.

```java
public InquiryResult inquire(String myRef) {
    // gọi API truy vấn — đây là thao tác READ, an toàn để retry nhiều lần
    var resp = bankClient.inquireByPartnerRef(myRef);
    return switch (resp.getStatus()) {
        case "SUCCESS"   -> InquiryResult.succeeded(resp.getBankRef(), resp.getAmount());
        case "FAILED", "REJECTED" -> InquiryResult.failed(resp.getReason());
        case "PROCESSING", "PENDING" -> InquiryResult.stillPending();
        case "NOT_FOUND" -> InquiryResult.notFound();     // ← cẩn thận, xem bên dưới
        default -> InquiryResult.unknown();
    };
}
```

**Cạm bẫy lớn với `NOT_FOUND`:** nó **không** đồng nghĩa với "chưa xảy ra". Có thể request đang trên đường tới core banking, hoặc đang trong hàng đợi nội bộ của bank, hoặc index truy vấn của bank là eventual consistent (bài 01 — bank cũng có read replica!).

**Quy tắc an toàn: chỉ kết luận `NOT_FOUND` là "chưa xảy ra" sau khi đã hỏi lại nhiều lần trong một cửa sổ đủ dài** (thường 5–15 phút, tùy hợp đồng), và lý tưởng là có xác nhận từ file đối soát cuối ngày.

**Lịch truy vấn (polling schedule):**

| Lần | Sau khi timeout | Lý do |
|---|---|---|
| 1 | +10 giây | Bắt các trường hợp response chỉ mất trên đường về |
| 2 | +30 giây | |
| 3 | +2 phút | Bắt các trường hợp core đang xử lý chậm |
| 4 | +10 phút | |
| 5 | +30 phút | |
| 6 | +2 giờ | |
| — | Cuối ngày | Đối soát file |
| — | Hết SLA (T+1) | Chuyển `MANUAL_REVIEW`, cảnh báo ops |

Backoff tăng dần với jitter (bài 03). Không poll dày đặc — bạn đang hỏi một hệ thống có thể đang gặp sự cố.

### 4.2. Cơ chế 2 — Retry với idempotency key

Chỉ áp dụng khi **bank hỗ trợ idempotency**. Cách kiểm tra trong tài liệu tích hợp: có trường như `partnerTransactionId`, `clientRequestId`, `traceNumber`, hoặc header `Idempotency-Key`, và tài liệu nói rõ rằng gửi lại cùng giá trị sẽ trả về kết quả cũ chứ không tạo giao dịch mới.

Trong ISO 8583, cơ chế tương đương là **STAN (System Trace Audit Number)** + **RRN (Retrieval Reference Number)**, và message `0400 Reversal` cho phép hủy giao dịch trong nghi vấn.

```java
// CHỈ khi đã xác nhận bank hỗ trợ
public PaymentResult submitWithRetry(Payment p) {
    return Retry.decorateSupplier(
        Retry.of("bank-submit", RetryConfig.custom()
            .maxAttempts(3)
            .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(
                Duration.ofSeconds(2), 2.0, 0.5))
            .retryOnException(this::isRetryableAtBank)     // xem bảng ở 2.2
            .build()),
        () -> bankClient.submit(p, p.getIdempotencyKey())  // KEY KHÔNG ĐỔI giữa các lần
    ).get();
}
```

**Điều tuyệt đối không được làm:** sinh idempotency key mới cho mỗi lần retry. Nghe hiển nhiên, nhưng nó xảy ra khi key được sinh trong tầng client thay vì được gắn với ý định nghiệp vụ (bài 04).

### 4.3. Cơ chế 3 — Reversal / Cancellation

Khi không thể xác định và không thể chờ, gửi lệnh **hủy** với mã tham chiếu gốc:

- Nếu giao dịch tồn tại → bị hủy → trạng thái xác định là `FAILED`
- Nếu không tồn tại → bank trả "không tìm thấy". Cẩn thận: lệnh gốc có thể đến **sau** lệnh hủy. Hỏi rõ bank có nhớ lệnh hủy để chặn lệnh gốc đến muộn không

Reversal có ràng buộc thời gian nghiêm ngặt (thường trong ngày, trước cut-off) và **bản thân reversal cũng có thể timeout** — nên nó cũng cần idempotency và cũng có thể rơi vào in-doubt. Đây là đệ quy, và nó dừng ở đối soát.

### 4.4. Cơ chế cuối — Đối soát (reconciliation)

**Đây là cơ chế duy nhất đảm bảo tính đúng đắn cuối cùng.** Ba cơ chế trên là tối ưu hóa để giải quyết nhanh; đối soát là mạng lưới an toàn không thể thiếu.

Quy trình chuẩn:

1. Cuối ngày (sau cut-off), bank gửi file giao dịch (SFTP, hoặc API).
2. Job đối soát so khớp theo `partnerRef` (mã của bạn) và/hoặc `bankRef`.
3. Phân loại kết quả:

| Trường hợp | Ý nghĩa | Hành động |
|---|---|---|
| Có ở cả hai, khớp số tiền/trạng thái | Bình thường | Đánh dấu `RECONCILED` |
| Có ở bank, hệ thống ta là `IN_DOUBT` | **Đã thành công** | Chuyển `SUCCEEDED`, hạch toán |
| Có ở bank, hệ thống ta là `FAILED` | **Nguy hiểm** — ta đã báo thất bại nhưng tiền đã đi | Báo động cao, xử lý thủ công, có thể phải thu hồi |
| Không có ở bank, ta là `IN_DOUBT` | Chưa xảy ra | Chuyển `FAILED`, hoàn trả trạng thái |
| Không có ở bank, ta là `SUCCEEDED` | **Rất nguy hiểm** — ta ghi nhận nhưng tiền không đi | Báo động cao |
| Số tiền lệch | Lỗi nghiêm trọng | Dừng, xử lý thủ công |

4. Mọi chênh lệch tạo **case** trong hệ thống vận hành, có người phụ trách và SLA.

**Nguyên tắc thiết kế:** đối soát không phải là một script chạy tay khi có sự cố. Nó là **một thành phần của kiến trúc**, có monitoring, có alert, có báo cáo tuổi nợ (aging report) cho các case chưa đóng.

---

## 5. Thiết kế đầy đủ

### 5.1. Schema

```sql
CREATE TABLE payment_transaction (
    id                  BIGSERIAL PRIMARY KEY,
    partner_ref         VARCHAR(64)  NOT NULL,          -- mã ta sinh, gửi cho bank
    idempotency_key     VARCHAR(128) NOT NULL,          -- key khách hàng gửi cho ta
    loan_id             BIGINT       NOT NULL,
    amount              NUMERIC(19,4) NOT NULL,
    beneficiary_acct    VARCHAR(32)  NOT NULL,
    bank_code           VARCHAR(16)  NOT NULL,

    status              VARCHAR(24)  NOT NULL,          -- INITIATED|SUBMITTED|IN_DOUBT|SUCCEEDED|FAILED|MANUAL_REVIEW
    bank_ref            VARCHAR(64),                    -- mã bank trả về
    failure_reason      VARCHAR(255),

    submitted_at        TIMESTAMPTZ,
    resolved_at         TIMESTAMPTZ,
    next_inquiry_at     TIMESTAMPTZ,                    -- lịch poll
    inquiry_count       INT NOT NULL DEFAULT 0,
    sla_deadline        TIMESTAMPTZ,                    -- quá hạn → MANUAL_REVIEW

    version             INT NOT NULL DEFAULT 0,         -- optimistic lock
    created_at          TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uk_partner_ref     UNIQUE (partner_ref),
    CONSTRAINT uk_idempotency_key UNIQUE (idempotency_key)
);

-- index cho worker quét giao dịch cần hỏi lại
CREATE INDEX idx_pending_inquiry ON payment_transaction (next_inquiry_at)
    WHERE status IN ('SUBMITTED', 'IN_DOUBT');

-- audit đầy đủ mọi lần gọi bank — bằng chứng khi có tranh chấp
CREATE TABLE payment_attempt (
    id              BIGSERIAL PRIMARY KEY,
    transaction_id  BIGINT NOT NULL REFERENCES payment_transaction(id),
    attempt_type    VARCHAR(16) NOT NULL,        -- SUBMIT | INQUIRY | REVERSAL
    request_body    JSONB,
    response_body   JSONB,
    http_status     INT,
    error_class     VARCHAR(128),
    duration_ms     INT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
```

Chú ý `partial index` với `WHERE status IN (...)`: bảng có hàng chục triệu dòng nhưng chỉ vài trăm dòng đang treo. Partial index giữ index nhỏ và nằm trong buffer cache.

### 5.2. Luồng gửi

```java
@Service
@RequiredArgsConstructor
public class PaymentSubmissionService {

    private final PaymentTransactionRepository repo;
    private final BankClient bankClient;
    private final LedgerService ledger;
    private final TransactionTemplate tx;

    /** Bước 1: ghi ý định TRƯỚC khi gọi bank. Không thương lượng. */
    @Transactional
    public PaymentTransaction initiate(DisbursementCommand cmd) {
        var txn = PaymentTransaction.builder()
                .partnerRef(refGenerator.next())          // ta sinh, ổn định qua mọi retry
                .idempotencyKey(cmd.getIdempotencyKey())
                .loanId(cmd.getLoanId())
                .amount(cmd.getAmount())
                .status(Status.INITIATED)
                .slaDeadline(OffsetDateTime.now().plusHours(24))
                .build();
        repo.save(txn);
        ledger.postToSuspense(txn);       // bút toán treo, cùng transaction
        return txn;
    }

    /** Bước 2: gọi bank. Ngoài transaction DB. */
    public void submit(Long txnId) {
        var txn = repo.findById(txnId).orElseThrow();

        // commit TRƯỚC khi gọi. Đặt luôn next_inquiry_at = now() + 60s: nếu process chết
        // ngay sau dòng này, worker vẫn tìm thấy giao dịch. Để NULL là bị bỏ quên mãi mãi.
        boolean mine = tx.execute(s -> repo.markSubmitted(txnId, Duration.ofSeconds(60)) == 1);
        if (!mine) return;                                         // đã có người gửi rồi

        try {
            var resp = bankClient.submit(toRequest(txn));          // timeout 30s
            if (resp.isAccepted()) {
                tx.executeWithoutResult(s -> {
                    repo.markSucceeded(txnId, resp.getBankRef());
                    ledger.settleFromSuspense(txn, resp.getBankRef());
                });
            } else {
                tx.executeWithoutResult(s -> {
                    repo.markFailed(txnId, resp.getReason());
                    ledger.reverseSuspense(txn);
                });
            }
        } catch (Exception e) {
            if (isDefinitelyNotSent(e)) {              // ConnectException, UnknownHost...
                tx.executeWithoutResult(s -> {
                    repo.markFailed(txnId, e.getMessage());
                    ledger.reverseSuspense(txn);
                });
            } else {
                // SocketTimeout, 5xx, connection reset → KHÔNG BIẾT
                tx.executeWithoutResult(s ->
                    repo.markInDoubt(txnId, e.getClass().getSimpleName(),
                                     OffsetDateTime.now().plusSeconds(10)));
            }
        }
    }
}
```

Mọi hàm `mark...` là một câu `UPDATE` có điều kiện trạng thái, và **chỉ hạch toán khi nó đổi đúng một dòng**. Luồng gửi và worker có thể cùng kết luận về một giao dịch; thiếu điều kiện này thì bút toán bị ghi hai lần:

```sql
UPDATE payment_transaction
   SET status = 'SUCCEEDED', bank_ref = :ref, resolved_at = now(), version = version + 1
 WHERE id = :id AND status IN ('SUBMITTED', 'IN_DOUBT');
-- 0 dòng: người khác đã chốt, KHÔNG gọi ledger
```

Trong code trên, chỗ này được lược đi cho dễ đọc.

Còn một khe nữa: process chết **giữa** `initiate` và `submit` để lại dòng `INITIATED`. Dòng này chưa gửi đi đâu nên gửi tiếp là an toàn; cho một job quét `INITIATED` cũ hơn vài phút và gọi lại `submit`.

**Ba điểm thiết kế cần chú ý:**

1. **`markSubmitted` commit trước khi gọi bank.** Nếu process chết ngay sau khi gọi, ta vẫn có bản ghi ở trạng thái `SUBMITTED` để worker phát hiện và hỏi lại. Nếu ghi sau khi gọi, ta có thể mất hoàn toàn dấu vết một giao dịch đã đi.
2. **Không có `@Transactional` bao quanh `submit()`.** Giữ transaction DB mở trong lúc gọi mạng 30 giây là cách chắc chắn nhất để cạn connection pool (bài 11) và tạo lock kéo dài.
3. **`isDefinitelyNotSent` phải bảo thủ.** Khi nghi ngờ, chọn `IN_DOUBT`. Sai lầm theo hướng "in-doubt thừa" tốn công đối soát; sai lầm theo hướng "kết luận thất bại nhầm" tốn tiền.

### 5.3. Worker giải quyết in-doubt

```java
@Scheduled(fixedDelay = 5_000)
public void resolveInDoubt() {
    List<PaymentTransaction> due = repo.claimDueForInquiry(20);   // câu SQL bên dưới

    for (var txn : due) {
        try {
            var result = bankClient.inquire(txn.getPartnerRef());
            switch (result.getKind()) {
                case SUCCEEDED -> settle(txn, result.getBankRef());
                case FAILED    -> fail(txn, result.getReason());
                case PENDING   -> scheduleNextInquiry(txn);
                case NOT_FOUND -> {
                    // KHÔNG kết luận vội
                    if (txn.getInquiryCount() >= 5
                        && Duration.between(txn.getSubmittedAt(), now()).toMinutes() > 15) {
                        markLikelyNotSent(txn);      // vẫn chờ đối soát xác nhận
                    } else {
                        scheduleNextInquiry(txn);
                    }
                }
                case UNKNOWN   -> scheduleNextInquiry(txn);
            }
        } catch (Exception e) {
            scheduleNextInquiry(txn);                 // bank cũng đang có vấn đề
        }

        if (now().isAfter(txn.getSlaDeadline())) {
            escalateToManualReview(txn);              // tạo case + alert
        }
    }
}
```

Câu lấy việc phải **nhận** luôn việc đó. Nếu chỉ `SELECT ... FOR UPDATE SKIP LOCKED` rồi commit, khóa được nhả ngay, và instance khác lấy lại đúng những dòng ấy trong lúc bạn đang chờ bank. Còn giữ transaction mở suốt lúc gọi bank thì cạn connection pool. Cách gọn là dời lịch hỏi ngay lúc lấy:

```sql
UPDATE payment_transaction t
   SET next_inquiry_at = now() + interval '2 minutes',   -- tạm giữ; quá hạn thì người khác nhận
       inquiry_count   = inquiry_count + 1
 WHERE id IN (SELECT id FROM payment_transaction
               WHERE status IN ('SUBMITTED', 'IN_DOUBT') AND next_inquiry_at <= now()
               ORDER BY next_inquiry_at
               LIMIT 20
                 FOR UPDATE SKIP LOCKED)
RETURNING t.*;
```

Nhiều instance chạy song song được, không cần thêm khóa phân tán. Thời gian giữ (2 phút) phải dài hơn thời gian xử lý cả lô trong trường hợp xấu nhất: 20 giao dịch với timeout 5 giây mỗi câu hỏi là 100 giây.

### 5.4. Hợp đồng với client (LOS / mobile app)

Client gọi API giải ngân của bạn cũng phải xử lý cùng bài toán này ở tầng của họ. Vì vậy API của bạn phải:

```
POST /v1/disbursements          → 202 Accepted
{ "disbursementId": "DSB-...", "status": "PROCESSING", "pollUrl": "/v1/disbursements/DSB-.../status" }

GET  /v1/disbursements/{id}/status  → trạng thái hiện tại
```

**Trả `202` + polling/webhook thay vì `200` đồng bộ** là quyết định kiến trúc quan trọng: nó khiến trạng thái "đang xử lý" trở thành hợp đồng tường minh thay vì một tình huống ngoại lệ. Client không bao giờ phải đoán.

Nếu bắt buộc đồng bộ (yêu cầu UX), vẫn phải trả về `PROCESSING` như một trạng thái hợp lệ, không phải lỗi.

---

## 6. Trade-off

| Phương án | Chính xác | Latency giải quyết | Yêu cầu từ bank | Chi phí |
|---|---|---|---|---|
| Query API | **Cao** | Giây–phút | API truy vấn theo partner ref | Thấp |
| Retry + idempotency key | Cao | Giây | Bank hỗ trợ idempotency | Thấp |
| Reversal | Trung bình | Phút | API hủy, trong cut-off | Trung bình |
| Đối soát file | **Tuyệt đối** | **T+1** | File cuối ngày | Trung bình (cần job + ops) |
| Không làm gì, báo thất bại | **Sai** | Ngay | Không | **Rất cao** (tiền thất lạc, khiếu nại) |

**Kết luận thực dụng:** cần **cả bốn cơ chế đầu**. Query API cho tốc độ, idempotency cho retry an toàn, reversal cho trường hợp cần dứt điểm, đối soát cho tính đúng đắn cuối cùng. Không cái nào thay thế được cái nào.

---

## 7. Best practices

1. **Ghi ý định vào DB trước khi gọi ra ngoài.** Đây là bất biến số một.
2. **Mã tham chiếu do bạn sinh, gửi trong request, dùng để truy vấn sau.** Đàm phán điều này vào hợp đồng tích hợp.
3. **`IN_DOUBT` là trạng thái hạng nhất**, không phải nhánh `catch`.
4. **Phân loại exception thành "chắc chắn chưa gửi" và "không biết".** Bảo thủ về phía "không biết".
5. **Tài khoản trung gian cho tiền đang treo**, và giám sát số dư của nó.
6. **Không giữ transaction DB trong lúc gọi mạng.**
7. **Poll với backoff và SLA deadline; hết SLA thì escalate cho người.**
8. **Đối soát hàng ngày, tự động, có báo cáo tuổi nợ và alert.**
9. **Audit đầy đủ mọi request/response** — đây là bằng chứng khi tranh chấp với bank.
10. **API của bạn trả `202 + PROCESSING`**, đừng ép trạng thái không xác định vào mô hình đồng bộ.
11. **Test bằng cách giả lập timeout thật** (proxy chèn độ trễ), không chỉ giả lập lỗi.

---

## 8. Lỗi production thường gặp

**1. `catch (Exception e) { markFailed(); }`.** Gộp mọi lỗi thành thất bại. Tiền đã đi nhưng hệ thống nói chưa. Khách được giải ngân lại. Mất tiền thật.

**2. Retry mù không có idempotency key.** Hai giao dịch. Cùng hậu quả, hướng ngược lại.

**3. Không có mã tham chiếu của mình** → không thể truy vấn → chỉ còn cách chờ đối soát T+1 cho mọi timeout → hàng đợi thủ công phình to.

**4. Coi `NOT_FOUND` là "chưa xảy ra" ngay lần hỏi đầu.** Bank đang xử lý chậm, ta kết luận thất bại và cho giải ngân lại. Hai lần chuyển tiền.

**5. Giữ `@Transactional` khi gọi bank 30 giây.** Connection pool cạn, lock giữ lâu, cascading failure (bài 11).

**6. Ghi bản ghi giao dịch SAU khi gọi bank.** Process chết giữa chừng → giao dịch đã đi nhưng không có dấu vết nào trong hệ thống. Chỉ phát hiện qua đối soát, và không biết thuộc về khách nào.

**7. Đối soát chỉ chạy khi có sự cố.** Chênh lệch tích tụ nhiều tháng, tới lúc chạy thì có hàng nghìn case và không ai xử lý nổi.

**8. Không có SLA cho case in-doubt.** Giao dịch treo vô thời hạn. Khách gọi lên tổng đài, CSKH không biết trả lời gì.

**9. Poll quá dày** (mỗi giây) → làm nặng thêm hệ thống bank đang có sự cố → kéo dài sự cố.

**10. Idempotency key trên hệ thống của bạn có TTL ngắn hơn cửa sổ retry của client.** Client retry sau 2 giờ, key đã bị dọn, tạo giao dịch mới (bài 04).

**11. Không lưu request/response gốc.** Khi bank nói "chúng tôi không nhận được", bạn không có bằng chứng.

**12. Webhook từ bank không được xác thực và không idempotent.** Bank gửi lại webhook (họ cũng at-least-once) → xử lý hai lần → hạch toán trùng.

---

## 9. Case production

### Shopify, 2022: những thứ một đội thanh toán lớn thật sự dùng

**Bối cảnh.** Bart de Water làm hạ tầng thanh toán ở Shopify năm năm, rồi viết lại mười điều anh hay phải giải thích cho người mới vào đội. Ở quy mô của họ, chuyện một phần triệu xảy ra nhiều lần mỗi ngày.

**So với thiết kế trong bài này:**

| Vấn đề | Shopify làm gì | Ở bài này |
|---|---|---|
| Lời gọi thanh toán bị timeout | Thử lại với idempotency key của lần thử đó. Dịch vụ trung tâm nhớ từng bước đã xong và chỉ gửi **một** lệnh tới đối tác | 4.2 |
| Hai bên lệch sổ | Đối soát từng giao dịch và cả số dư tổng. Lệch thì ghi thành một bản ghi *anomaly* có tên loại, ví dụ "trạng thái capture không khớp" | 4.4 |
| Sửa lệch | Tự động khi được, và vẫn lưu lại vết đã sửa. Còn lại thì lập trình viên điều tra | 4.4 |
| Timeout | Khởi điểm: 1 giây để kết nối, 5 giây để đọc, vì có người đang ngồi chờ | Q3 |
| Bank chậm hoặc chết | Circuit breaker, chia nhỏ tới mức **từng quốc gia**, để lỗi ở một nước không chặn các nước khác | Q8 |
| Test | Gateway giả có độ trễ giống thật, vì môi trường test của đối tác không giống production | 7.11 |

**Hai chỗ khác nhau đáng nghĩ.**

- *Timeout ngắn hay dài?* Bài này nghiêng về 30–60 giây cho lệnh chuyển tiền, Shopify bắt đầu ở 5 giây. Khác biệt nằm ở chi phí của một ca "không biết". Đối tác hỗ trợ idempotency thì thử lại rẻ, cứ cắt sớm. Đối tác không hỗ trợ thì mỗi ca là công việc cho người vận hành.
- *Kiểu khóa.* Họ dùng ULID thay cho UUID ngẫu nhiên, và ở một hệ thống tải cao, thời gian `INSERT` giảm một nửa, vì khóa tăng dần hợp với B-tree hơn. Với Java, UUIDv7 cho cùng tác dụng; PostgreSQL 18 trở lên có sẵn `uuidv7()`.

**Áp vào hệ thống của bạn.** Bắt đầu từ bảng anomaly, vì đó là thứ hay thiếu nhất:

```sql
CREATE TABLE payment_anomaly (
    id             BIGSERIAL PRIMARY KEY,
    kind           VARCHAR(64) NOT NULL,      -- BANK_SUCCESS_LOCAL_FAILED, AMOUNT_MISMATCH, ...
    transaction_id BIGINT,
    bank_ref       VARCHAR(64),
    detail         JSONB       NOT NULL,
    detected_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at    TIMESTAMPTZ,
    resolved_by    VARCHAR(64)                -- 'auto' hoặc người xử lý
);

-- Hai con số cho dashboard: còn treo bao nhiêu, và cái cũ nhất bao nhiêu tuổi
SELECT kind, count(*), now() - min(detected_at) AS cu_nhat
  FROM payment_anomaly WHERE resolved_at IS NULL GROUP BY kind;
```

**Giới hạn.** Đây là bài chia sẻ kinh nghiệm, không phải postmortem. Shopify không kể một lần trừ tiền trùng cụ thể nào.

**Chưa đọc được.** Bài của Airbnb về tránh thanh toán hai lần (*Avoiding Double Payments in a Distributed Payments System*) hay được dẫn cho chủ đề này. Tôi chưa mở được bản gốc nên không tóm tắt ở đây.

---

## 10. Câu hỏi Senior / Architect

**Q1. (Câu gốc) Payment service gọi bank, timeout. Làm sao biết đã thành công chưa?**
Xem mục 1.1. Điểm phân loại: ứng viên có nói **"tôi không biết, và tôi mô hình hóa việc không biết đó"** hay không.

**Q2. Bank không có API truy vấn trạng thái. Bạn làm gì?**
(a) Đây là rủi ro tích hợp cấp kiến trúc — nêu rõ với stakeholder và ghi vào risk register. (b) Giảm thiểu: giữ `IN_DOUBT` cho tới đối soát T+1, không bao giờ tự động thử lại. (c) Nếu có API reversal, dùng nó để ép trạng thái về xác định. (d) Rút ngắn chu kỳ đối soát nếu bank cho phép (intraday file). (e) Tăng timeout để giảm tần suất in-doubt — nhưng đánh đổi với việc giữ tài nguyên (bài 11).

**Q3. Timeout 30 giây có phải quá dài không?**
Đánh đổi hai chiều: timeout ngắn → nhiều in-doubt hơn → nhiều công đối soát hơn; timeout dài → giữ thread/connection lâu → rủi ro cạn tài nguyên. Với thanh toán, tôi thiên về **timeout dài hơn bình thường** (30–60 s) **kết hợp với bulkhead** giới hạn số cuộc gọi đồng thời tới bank — thay vì timeout ngắn không có bulkhead. Lý do: mỗi in-doubt tốn công vận hành thật, còn tài nguyên có thể bảo vệ bằng giới hạn đồng thời.

**Q4. Có nên dùng distributed transaction (2PC/XA) với bank không?**
Không, và không phải vì lý do kỹ thuật thuần túy: bank không tham gia làm resource manager trong transaction của bạn. Ngay cả trong nội bộ, 2PC có coordinator là SPOF và giữ lock qua nhiều hệ thống. Thay thế đúng: **saga với bù trừ** (reversal) + in-doubt + đối soát. Đây chính là những gì ngành ngân hàng đã làm từ trước khi có microservice.

**Q5. Saga và bù trừ ở đây trông thế nào?**
Bước forward: tạo giao dịch (suspense) → gọi bank → hạch toán. Bù trừ: reversal ở bank → đảo bút toán suspense → cập nhật trạng thái khoản vay. Ba điểm quan trọng: (a) **bù trừ cũng phải idempotent**; (b) bù trừ có thể **thất bại** và cũng có in-doubt của riêng nó — phải có điểm dừng, và điểm dừng là hàng đợi thủ công; (c) một số hành động **không bù trừ được** (SMS đã gửi, tiền đã ra khỏi hệ thống sau cut-off) — thiết kế phải đặt các hành động không hoàn tác được ở **cuối** chuỗi.

**Q6. Làm sao đảm bảo không giải ngân hai lần cho một khoản vay?**
Nhiều lớp: (a) unique index **một phần** trên `payment_transaction (loan_id) WHERE status <> 'FAILED'`: mỗi khoản vay chỉ có tối đa một lần giải ngân chưa thất bại, kể cả đang in-doubt. Chỉ chặn trên các dòng *thành công* là chưa đủ, vì lệnh thứ hai đã được gửi đi trước khi lệnh đầu có kết quả; (b) idempotency key ở API; (c) state machine với conditional update (`WHERE status = 'APPROVED'`); (d) đối soát phát hiện nếu vẫn lọt. Lớp (a) là lớp quan trọng nhất vì nó đúng kể cả khi mọi lớp khác sai.

**Q7. Số dư tài khoản trung gian tăng dần theo tuần. Bạn kết luận gì?**
Các giao dịch in-doubt không được giải quyết dứt điểm. Nguyên nhân có thể: worker poll không chạy, đối soát không đóng case, bank thay đổi định dạng file, hoặc SLA escalation không có người xử lý. Đây là **chỉ số sức khỏe tổng hợp** của toàn bộ cơ chế — nó nên nằm trên dashboard chính và có alert theo ngưỡng cả về giá trị lẫn về tuổi của case cũ nhất.

**Q8. Trong lúc bank có sự cố kéo dài 2 giờ, hệ thống bạn nên làm gì?**
(a) Circuit breaker mở → ngừng gọi, không tích tụ thêm in-doubt; (b) các yêu cầu mới được **nhận và xếp hàng** ở trạng thái `INITIATED` (chưa gọi bank), không phải từ chối — vì đây là công việc bền vững, không phải request đọc; (c) thông báo trạng thái degrade cho client và CSKH; (d) khi breaker đóng lại, **giải phóng hàng đợi có rate limit** để không dội tải lên bank vừa hồi phục; (e) đồng thời chạy worker giải quyết các in-doubt đã tích tụ, với ưu tiên riêng. Điểm phân loại ở đây là (d) — nhiều người quên và tạo ra sự cố thứ hai ngay sau khi sự cố thứ nhất kết thúc.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Shopify, [10 Tips for Building Resilient Payment Systems](https://shopify.engineering/building-resilient-payment-systems), 28/07/2022
- Stripe, [Designing robust and predictable APIs with idempotency](https://stripe.com/blog/idempotency) (xem [bài 04](04-idempotency.md#7-case-production))

---

**Tiếp theo:** [`13-architect-playbook.md`](./13-architect-playbook.md)
