# Tầng 6 — Application layer: JDBC, pool, Spring

> Trạng thái: **KHUNG**. Tầng hay bị bỏ qua nhất, nhưng là nơi phần lớn bug thật sống.

---

## Luận điểm trung tâm

Rất nhiều "vấn đề database" thực ra là **vấn đề của tầng ứng dụng** biểu hiện ra ở database. Kiến thức internals chỉ có giá trị thực tiễn khi bạn nối được nó với hành vi của driver, pool và framework.

Ba ví dụ đã gặp trong các tầng trước:

- `idle in transaction` → gọi HTTP trong `@Transactional` ([`01-01`](../01-truc-kien-truc/01-01-process-connection-model.md))
- Hard parse / library cache contention → nối chuỗi SQL thay vì bind ([`01-07`](../01-truc-kien-truc/01-07-plan-stability.md))
- `prepared statement does not exist` → PgBouncer transaction mode + server-side prepare ([`01-01`](../01-truc-kien-truc/01-01-process-connection-model.md))

---

## Dàn ý

### 6.1 JDBC internals
- `Statement` vs `PreparedStatement`: client-side vs **server-side prepare**
    - pgjdbc: `prepareThreshold` (mặc định 5) — sau 5 lần mới chuyển sang server-side
    - MySQL Connector/J: `useServerPrepStmts`, `cachePrepStmts`
    - Oracle JDBC: implicit statement cache, `oracle.jdbc.implicitStatementCacheSize`
- `setFetchSize`: cursor và streaming
    - PostgreSQL: fetch size chỉ có tác dụng khi **autocommit = false**; không thì driver nạp toàn bộ result set vào RAM → OOM trên query lớn
    - MySQL: cần `useCursorFetch=true` hoặc `Integer.MIN_VALUE` để stream
- Batch: `addBatch`/`executeBatch` thực sự gửi gì xuống wire; pgjdbc `reWriteBatchedInserts=true` gộp nhiều INSERT thành một
- Autocommit boundary: mỗi statement là một transaction → mỗi statement là một `fsync`

### 6.2 Connection pool
- Sizing bằng Little's Law ([`01-01`](../01-truc-kien-truc/01-01-process-connection-model.md) §2.4)
- HikariCP: `maximumPoolSize`, `minimumIdle`, `connectionTimeout`, `maxLifetime`, `leakDetectionThreshold`, `validationTimeout`
- `maxLifetime` phải < timeout phía DB
- Vì sao `maximumPoolSize == minimumIdle` với DB có chi phí kết nối cao
- Pool riêng cho read/write, hoặc cho workload nặng vs nhẹ — cô lập tài nguyên

### 6.3 Spring internals
- `@Transactional`: proxy-based → **self-invocation không hoạt động**
- Propagation: `REQUIRED` / `REQUIRES_NEW` / `NESTED` — `NESTED` cần savepoint, không phải mọi driver hỗ trợ
- Isolation level đặt ở `@Transactional` được dịch thành lệnh `SET TRANSACTION ISOLATION LEVEL` gửi xuống DB
- `readOnly = true`: với Hibernate thì tắt dirty checking; với PostgreSQL còn phát `SET TRANSACTION READ ONLY` → có thể định tuyến sang replica
- Thứ tự proxy: `@Retryable` phải **ngoài** `@Transactional` ([`00-03`](../00-nen-tang/00-03-transaction-theory.md) §6.4)

### 6.4 ORM anti-pattern có gốc rễ ở internals
- **N+1 query**: 1 query + N lazy load. Phát hiện bằng `pg_stat_statements` (một digest có `calls` cực cao)
- **Open Session in View**: giữ connection suốt vòng đời request kể cả lúc render → pool cạn
- Lazy loading ngoài transaction → `LazyInitializationException`
- `@OneToMany` + `EAGER` → cartesian product khi join nhiều collection
- Batch insert bị vô hiệu hoá bởi `GenerationType.IDENTITY` (Hibernate không batch được vì cần ID ngay) → dùng `SEQUENCE` với allocation size

### 6.5 Cursor và transaction lifecycle
- Cursor giữ mở = transaction giữ mở = snapshot giữ mở → chặn VACUUM/purge
- Đọc cả result set rồi mới xử lý vs stream: đánh đổi RAM và độ dài transaction
- Pagination: `OFFSET` lớn là O(n) — dùng keyset pagination (`WHERE id > last_id ORDER BY id LIMIT n`)

---

## Câu hỏi dẫn đường

1. Vì sao `setFetchSize` không có tác dụng khi autocommit = true trên PostgreSQL? Truy về giao thức wire.
2. `reWriteBatchedInserts=true` tăng tốc bao nhiêu và vì sao? Nó đánh đổi cái gì?
3. `@Transactional(readOnly = true)` làm gì ở tầng Hibernate, tầng JDBC, và tầng PostgreSQL? Ba tác dụng khác nhau.
4. Self-invocation làm `@Transactional` không hoạt động. Giải thích bằng cơ chế proxy và liệt kê ba cách khắc phục.
5. `GenerationType.IDENTITY` vô hiệu hoá batch insert của Hibernate. Vì sao, và `SEQUENCE` với `allocationSize` giải quyết thế nào?
6. Keyset pagination nhanh hơn `OFFSET`. Chứng minh bằng execution plan. Nó mất khả năng gì?
7. Thiết kế chiến lược phát hiện N+1 tự động trong CI. Cần đo gì?
8. Một service có `maximumPoolSize = 50`, DB 16 core, 20 instance. Phân tích vấn đề và đề xuất cấu hình đúng.
