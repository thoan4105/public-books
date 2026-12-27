# 16 — Quyết định kiến trúc: khi nào dùng, khi nào không

File này dành cho vai trò Solution Architect: không phải "làm thế nào" mà là "**có nên không, và đánh đổi gì**".

## 1. Khung quyết định "có nên đưa vào Redis"

Trả lời tuần tự, dừng ở câu đầu tiên có câu trả lời "không tốt":

1. **Access pattern có phải point lookup theo key đã biết trước không?**
    Nếu cần query linh hoạt, range trên nhiều trường, join, aggregate → Redis sai. Dùng DB có index, hoặc Elasticsearch.

2. **Dữ liệu này có tái tạo được không?**
    Có → cache thuần, dễ. Không → bạn đang dùng Redis làm database, phải chấp nhận mô hình durability của nó và có kế hoạch cho mất dữ liệu.

3. **Nếu giá trị đọc ra bị cũ 5 giây thì ai đau?**
    Nếu câu trả lời liên quan đến tiền hoặc tuân thủ → không cache, hoặc cache với invalidation mạnh (CDC) và TTL rất ngắn.

4. **Kích thước tổng có vừa RAM với chi phí chấp nhận được không?**
    RAM đắt hơn SSD ~20–50 lần. 1TB dữ liệu trong Redis là quyết định tài chính, không phải kỹ thuật.

5. **Nếu Redis không phản hồi trong 10 phút, hệ thống làm gì?**
    Phải có câu trả lời cụ thể và đã được test.

## 2. Khi KHÔNG nên dùng Redis

| Tình huống | Vì sao | Dùng gì thay thế |
|---|---|---|
| Cần query linh hoạt/ad-hoc | Không có index secondary, không có query engine | PostgreSQL, Elasticsearch |
| Dữ liệu là system of record tài chính | Durability yếu, không ACID thật | PostgreSQL/Oracle |
| Event store cần retention dài | RAM quá đắt, không replay xa được | Kafka, EventStoreDB |
| Full-text search | Không có (trừ RediSearch module) | Elasticsearch, PG `tsvector` |
| Analytics / aggregate lớn | Single thread, không columnar | ClickHouse, DuckDB, DWH |
| Dataset >> RAM khả dụng | Không có disk spilling trong OSS | DB truyền thống, hoặc Redis Enterprise Flash |
| Cần strong consistency + failover không mất write | Async replication | etcd, Zookeeper, PostgreSQL sync replication, AWS MemoryDB |
| Chỉ để "cho có cache" mà chưa đo | Thêm một hệ thống có thể hỏng | Đo trước. Có thể chỉ cần index đúng hoặc Caffeine in-process |

**Trường hợp cuối là quan trọng nhất và hay bị bỏ qua.** Rất nhiều "vấn đề performance cần Redis" thực ra là một query thiếu index, hoặc N+1 query, hoặc thiếu connection pool. Thêm Redis vào một hệ thống chưa được tối ưu là chuyển vấn đề chứ không giải quyết vấn đề, và bạn phải trả giá bằng độ phức tạp vận hành mãi mãi.

**Cân nhắc Caffeine trước Redis:** nếu dữ liệu nhỏ (< vài trăm MB), ít thay đổi, và stale vài giây chấp nhận được → cache in-process nhanh hơn Redis **1000 lần** (nanosecond vs. microsecond + network), không có network failure, không có ops. Redis chỉ cần thiết khi bạn cần **chia sẻ trạng thái giữa các process**.

---

## 3. Chọn topology

```
Dataset vừa RAM 1 node? ─── không ──→ Cluster (hoặc client-side sharding)
        │ có
        ▼
Cần HA tự động? ─── không ──→ Single + replica (failover thủ công)
        │ có
        ▼
Write throughput > ~80k ops/s? ─── có ──→ Cluster
        │ không
        ▼
      Sentinel
```

Bổ sung:

- **Managed service** (ElastiCache, Memorystore, Azure Cache) đáng cân nhắc nếu team < 5 người hoặc không có SRE chuyên trách. Chi phí cao hơn nhưng loại bỏ toàn bộ nhóm sự cố vận hành.
- **AWS MemoryDB** khi bạn cần Redis API nhưng không được mất write — nó dùng distributed transaction log multi-AZ. Latency write cao hơn, giá cao hơn, nhưng là câu trả lời hợp lệ cho "Redis nhưng durable".
- **Tách instance theo workload**, không theo team:
    - Cache (evictable, `allkeys-lfu`, không persistence)
    - Lock/counter (`noeviction`, AOF everysec)
    - Queue/Stream (`noeviction`, memory lớn, monitor XLEN)
    Trộn ba loại này trong một instance nghĩa là một sự cố của loại này kéo theo hai loại kia.

---

## 4. Capacity planning

**Bước 1 — ước lượng bộ nhớ.** Không tính bằng tay, hãy **đo**:
```bash
# Nạp 10.000 bản ghi thật vào Redis trống
redis-cli INFO memory | grep used_memory:
# → chia cho 10.000 → byte/record, rồi nhân với số lượng thật
# nhân thêm hệ số 1.3 cho fragmentation và tăng trưởng
```
Đừng ước lượng theo kích thước JSON — overhead cấu trúc thường lớn hơn dữ liệu với record nhỏ (file 02).

**Bước 2 — throughput.** `redis-benchmark` với command và payload **giống production**:
```bash
redis-benchmark -t get,set -n 200000 -d 512 -c 50 -P 16
```
Nhớ trần kiến trúc: ~100k–200k ops/s cho một core với payload nhỏ, giảm mạnh khi payload lớn hoặc dùng lệnh O(N).

**Bước 3 — sizing node.**
```
RAM node ≥ maxmemory / 0.6   (nếu có persistence)
CPU: 2–4 core là đủ cho 1 instance (1 main + io/bio + hệ điều hành)
Mạng: ops/s × payload × 2 (request+response). 100k ops/s × 4KB = 800MB/s → cần 10Gbps
```
**Băng thông mạng thường là ràng buộc bị quên.** Với payload lớn, bạn chạm trần NIC trước khi chạm trần CPU.

**Bước 4 — chi phí.** So sánh tổng chi phí (RAM + ops + rủi ro) với lợi ích đo được (giảm bao nhiêu ms, tiết kiệm bao nhiêu DB instance). Nếu cache tiết kiệm 30ms trên API 2 giây, nó không đáng.

---

## 5. Kiến trúc tham chiếu cho hệ thống lending

```
                    ┌─────────────────────────────────┐
   API Gateway ────▶│ Redis-RateLimit (nhỏ, noeviction)│
                    └─────────────────────────────────┘
        │
        ▼
  ┌───────────┐   L1 Caffeine (1–5s, hot key)
  │ LOS/CRM   │───────────────┐
  │ Service   │               ▼
  └───────────┘   ┌────────────────────────────────────┐
        │         │ Redis-Cache (lớn, allkeys-lfu,     │
        │         │ no persistence, Sentinel 3 AZ)     │
        │         └────────────────────────────────────┘
        │
        ├────────▶ Redis-Lock/Counter (nhỏ, noeviction, AOF everysec)
        │
        ├────────▶ Redis-Stream (job queue nội bộ, MAXLEN)
        │
        ├────────▶ Kafka (event liên bounded context, CDC, audit)
        │
        └────────▶ PostgreSQL (system of record) ──Debezium──▶ Kafka ──▶ cache invalidation
```

Nguyên tắc thể hiện trong sơ đồ:

- **Ba Redis khác nhau** cho ba đặc tính workload khác nhau.
- **L1 Caffeine** đứng trước Redis cho hot key — bảo vệ Redis và cả khi Redis chết.
- **Kafka cho event nghiệp vụ**, Redis Stream chỉ cho job nội bộ ngắn hạn.
- **CDC invalidation** thay vì tin vào việc mọi code path đều nhớ xoá cache.
- **PostgreSQL là chốt chặn tính đúng đắn** cho mọi thứ liên quan đến tiền.

---

## 6. Roadmap học tiếp (Senior → Architect)

Sau Redis, theo thứ tự ưu tiên cho vai trò kiến trúc trong fintech:

1. **Distributed systems foundations** — CAP/PACELC, consistency models (linearizability vs sequential vs causal), consensus (Raft chi tiết), failure detection, logical clock. Đây là nền tảng giúp bạn *tự suy ra* mọi kết luận trong series này. Tài liệu: *Designing Data-Intensive Applications* (Kleppmann), chương 5, 7, 9.
2. **Kafka internals** — ISR, `acks`, exactly-once semantics, transaction, log compaction, rebalance protocol. Bổ sung trực tiếp cho file 11.
3. **PostgreSQL internals** — MVCC, WAL, lock, execution plan, replication. Vì mọi thứ bạn không đặt vào Redis đều nằm ở đây.
4. **Idempotency & Outbox/Saga patterns** — cách đảm bảo tính đúng đắn liên service mà không cần distributed transaction. Đây là kỹ năng phân biệt Senior với Architect trong fintech.
5. **JVM performance** — GC, memory model, profiling. Vì rất nhiều "sự cố Redis" là sự cố JVM.
6. **Observability như một thiết kế**, không phải add-on — SLI/SLO, error budget, distributed tracing.

## 7. Câu hỏi tự kiểm tra (mức Architect)

1. Team đề xuất thêm Redis để "tăng tốc API". Bạn hỏi những câu gì trước khi đồng ý?
2. So sánh chi phí và rủi ro giữa: (a) thêm Redis cache, (b) thêm index và tối ưu query, (c) thêm read replica cho PostgreSQL. Khi nào chọn cái nào?
3. Hệ thống cần 500GB dữ liệu truy cập nóng với latency < 5ms. Đề xuất kiến trúc và phân tích chi phí.
4. Thiết kế chiến lược cache cho hệ thống LOS có 8 microservice cùng đọc/ghi bảng `customer`. Ai chịu trách nhiệm invalidation?
5. Giám đốc hỏi "tại sao chúng ta cần 3 cụm Redis thay vì 1?". Trả lời bằng ngôn ngữ rủi ro và chi phí.
6. Redis chết hoàn toàn 30 phút. Viết kịch bản degradation cho từng chức năng trong hệ thống của bạn.
