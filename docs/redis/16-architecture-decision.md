# 16 — Quyết định kiến trúc: khi nào dùng, khi nào không

File này dành cho vai trò Solution Architect: không phải "làm thế nào" mà là "**có nên không, và đánh đổi gì**".

!!! info "Phiên bản"
    Đối chiếu với Redis 8.10.3 và Valkey 9. Từ Redis 8, các tính năng Search, JSON, time series và Bloom filter nằm sẵn trong bản mã nguồn mở.

## 1. Khung quyết định "có nên đưa vào Redis"

Trả lời tuần tự, dừng ở câu đầu tiên có câu trả lời "không tốt":

1. **Access pattern có phải point lookup theo key đã biết trước không?**
    Nếu cần query linh hoạt, range trên nhiều trường, join, aggregate → Redis sai. Dùng DB có index, hoặc Elasticsearch.

2. **Dữ liệu này có tái tạo được không?**
    Có → cache thuần, dễ. Không → bạn đang dùng Redis làm database, phải chấp nhận mô hình durability của nó và có kế hoạch cho mất dữ liệu.

3. **Nếu giá trị đọc ra bị cũ 5 giây thì ai đau?**
    Nếu câu trả lời liên quan đến tiền hoặc tuân thủ → không cache, hoặc cache với invalidation mạnh (CDC) và TTL rất ngắn.

4. **Kích thước tổng có vừa RAM với chi phí chấp nhận được không?**
    RAM đắt hơn SSD rất nhiều; lấy bảng giá của nhà cung cấp bạn dùng mà nhân ra. 1TB dữ liệu trong Redis là quyết định tài chính, không phải kỹ thuật.

5. **Nếu Redis không phản hồi trong 10 phút, hệ thống làm gì?**
    Phải có câu trả lời cụ thể và đã được test.

## 2. Khi KHÔNG nên dùng Redis

| Tình huống | Vì sao | Dùng gì thay thế |
|---|---|---|
| Cần query linh hoạt/ad-hoc | Lõi Redis không có index phụ. Redis 8 có sẵn Redis Search, nhưng index cũng nằm trong RAM và không thay được SQL | PostgreSQL, Elasticsearch |
| Dữ liệu là system of record tài chính | Durability yếu, không ACID thật | PostgreSQL/Oracle |
| Event store cần retention dài | RAM quá đắt, không replay xa được | Kafka, EventStoreDB |
| Full-text search là tính năng chính | Redis Search làm được với tập dữ liệu vừa RAM; ngoài ra hãy so với công cụ chuyên dụng | Elasticsearch, PG `tsvector` |
| Analytics / aggregate lớn | Single thread, không columnar | ClickHouse, DuckDB, DWH |
| Dataset >> RAM khả dụng | Không có disk spilling trong OSS | DB truyền thống, hoặc Redis Enterprise Flash |
| Cần strong consistency + failover không mất write | Async replication | etcd, Zookeeper, PostgreSQL sync replication, AWS MemoryDB |
| Chỉ để "cho có cache" mà chưa đo | Thêm một hệ thống có thể hỏng | Đo trước. Có thể chỉ cần index đúng hoặc Caffeine in-process |

**Trường hợp cuối là quan trọng nhất và hay bị bỏ qua.** Nhiều "vấn đề performance cần Redis" thực ra là một query thiếu index, hoặc N+1 query, hoặc thiếu connection pool. Thêm Redis vào một hệ thống chưa được tối ưu là chuyển vấn đề chứ không giải quyết vấn đề, và bạn phải trả giá bằng độ phức tạp vận hành mãi mãi.

**Cân nhắc Caffeine trước Redis:** nếu dữ liệu nhỏ (< vài trăm MB), ít thay đổi, và stale vài giây chấp nhận được → cache in-process nhanh hơn hẳn vì không qua mạng, không có network failure, không có ops. Redis chỉ cần thiết khi bạn cần **chia sẻ trạng thái giữa các process**.

### 2.1 "Đã có PostgreSQL thì có cần Redis không?"

Câu hỏi này được bàn đi bàn lại trên các diễn đàn, và câu trả lời phụ thuộc từng việc:

| Việc | PostgreSQL làm được bằng | Chuyển sang Redis khi |
|---|---|---|
| Hàng đợi job | `SELECT ... FOR UPDATE SKIP LOCKED` | Bảng hàng đợi gây bloat và tranh chấp đo được |
| Lock | Advisory lock, `FOR UPDATE` | Tài nguyên cần khoá nằm **ngoài** database |
| Thông báo | `LISTEN/NOTIFY` | Nhiều người nghe, hoặc đi qua connection pooler |
| Cache | Index đúng, materialized view | Cùng một kết quả đắt được đọc rất nhiều lần |
| Rate limit, bộ đếm | `UPDATE ... SET n = n + 1` | Một dòng bị cập nhật dồn dập, hoặc cần TTL ngắn |

Dùng PostgreSQL trước có một lợi thế lớn: job và dữ liệu nằm **trong cùng transaction**, nên không phải lo chuyện ghi được bên này mà hỏng bên kia. Đây là thứ Redis không cho bạn. Chi tiết về các cơ chế này ở [bộ Database Internals](../database-internals/README.md).

---

## 3. Chọn topology

```
Dataset vừa RAM 1 node? ─── không ──→ Cluster (hoặc client-side sharding)
        │ có
        ▼
Cần HA tự động? ─── không ──→ Single + replica (failover thủ công)
        │ có
        ▼
Ghi vượt công suất 1 core (đã đo)? ── có ──→ Cluster
        │ không
        ▼
      Sentinel
```

Bổ sung:

- **Managed service** (ElastiCache, Memorystore, Azure Cache) đáng cân nhắc nếu team nhỏ hoặc không có người chuyên trách. Chi phí cao hơn nhưng bớt được nhiều việc vận hành. Không bớt được tất cả: [sự cố của Grab](07-ha-sentinel-va-cluster.md#f-case-production) xảy ra trên ElastiCache, vì lỗi ở client.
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
`-P 16` là pipeline 16 lệnh; nếu ứng dụng của bạn không pipeline thì bỏ tham số này, vì nó làm con số đẹp lên nhiều lần. Trên máy lab, `SET` 100 byte đạt khoảng 185 nghìn lệnh/giây không pipeline và 1,6 triệu với `-P 16`.

**Bước 3 — sizing node.**
```
RAM node ≥ maxmemory / 0.6   (nếu có persistence)
CPU: 2–4 core là đủ cho 1 instance (1 main + io/bio + hệ điều hành)
Mạng: ops/s × payload, tính riêng từng chiều. 100k ops/s × 4KB ≈ 400MB/s ≈ 3,2 Gbit/s mỗi chiều
```
**Băng thông mạng thường là ràng buộc bị quên.** Với payload lớn, bạn chạm trần NIC trước khi chạm trần CPU.

**Bước 4 — chi phí.** So sánh tổng chi phí (RAM + ops + rủi ro) với lợi ích đo được (giảm bao nhiêu ms, tiết kiệm bao nhiêu DB instance). Nếu cache tiết kiệm 30ms trên API 2 giây, nó không đáng.

**Bước 5 — Redis hay Valkey?** Đây là quyết định về giấy phép và nhà cung cấp nhiều hơn là kỹ thuật:

| | Redis 8 | Valkey 9 |
|---|---|---|
| Giấy phép | Chọn một trong RSALv2, SSPLv1, AGPLv3 | BSD |
| Search, JSON, time series, Bloom | Có sẵn | Cài thêm module |
| Đi từ Redis 7.2 trở xuống | Nâng cấp thẳng | Tương thích |
| Đi từ Redis 7.4 trở lên | Nâng cấp thẳng | **File dữ liệu không tương thích**, phải chuyển bằng cách khác |

Hai dự án đã tách xa nhau từ 7.2. Lệnh mới có thể khác tên (`DELEX ... IFEQ` và `DELIFEQ`) hoặc chỉ có ở một bên. Hãy thử trên đúng bản bạn sẽ chạy.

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

## 7. Case production

Các quyết định trong bài này đối chiếu với case ở bài khác:

| Quyết định | Case đáng đọc |
|---|---|
| Có để dữ liệu tiền trong Redis không | [Twilio, 2013](04-persistence-durability.md#7-case-production): cứu được là nhờ có sổ kép riêng trong cơ sở dữ liệu quan hệ |
| Tách instance theo workload | [GitLab, 2022](03-memory-eviction-expiration.md#7-case-production): cache nằm ở cụm riêng, và một trong các cách sửa là tách thêm một nhóm key sang instance khác |
| Hàng đợi đặt ở đâu | [Slack](../kafka/05-downstream-va-ha-tang.md#8-case-production): thêm Kafka phía trước, giữ Redis phía sau |
| Mất cache thì DB chịu nổi không | [Facebook, 2013](08-caching-patterns.md#7-case-production): dành riêng máy dự phòng cho lúc cache hỏng |

**Kiểm tra ngay trên hệ thống của bạn:** liệt kê từng loại key đang có trong Redis thành một bảng ba cột: *mất thì sao, ai là nguồn gốc, TTL bao lâu*. Dòng nào có cột đầu là "mất tiền" hoặc cột hai là "chính Redis" thì cần một cuộc họp.

---

## 8. Câu hỏi tự kiểm tra (mức Architect)

1. Team đề xuất thêm Redis để "tăng tốc API". Bạn hỏi những câu gì trước khi đồng ý?
2. So sánh chi phí và rủi ro giữa: (a) thêm Redis cache, (b) thêm index và tối ưu query, (c) thêm read replica cho PostgreSQL. Khi nào chọn cái nào?
3. Hệ thống cần 500GB dữ liệu truy cập nóng với latency < 5ms. Đề xuất kiến trúc và phân tích chi phí.
4. Thiết kế chiến lược cache cho hệ thống LOS có 8 microservice cùng đọc/ghi bảng `customer`. Ai chịu trách nhiệm invalidation?
5. Giám đốc hỏi "tại sao chúng ta cần 3 cụm Redis thay vì 1?". Trả lời bằng ngôn ngữ rủi ro và chi phí.
6. Redis chết hoàn toàn 30 phút. Viết kịch bản degradation cho từng chức năng trong hệ thống của bạn.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

- Redis, [Licenses](https://redis.io/legal/licenses/) và [8.0 release notes](https://redis.io/docs/latest/operate/oss_and_stack/stack-with-enterprise/release-notes/redisce/redisos-8.0-release-notes/)
- Valkey, [Migration from Redis](https://valkey.io/topics/migration/) và [Introducing Valkey 9.0](https://valkey.io/blog/introducing-valkey-9/)
- AWS, [What is MemoryDB](https://docs.aws.amazon.com/memorydb/latest/devguide/what-is-memorydb.html)
