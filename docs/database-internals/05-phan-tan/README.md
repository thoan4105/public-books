# Tầng 5 — Replication, HA, scale-out

> Trạng thái: **KHUNG**. Tiên quyết: [`00-02`](../00-nen-tang/00-02-durability-wal.md), [`01-06`](../01-truc-kien-truc/01-06-wal-redo-recovery.md) (WAL/redo là nền của mọi replication).

---

## Luận điểm trung tâm

Replication không phải tính năng riêng biệt — nó là **WAL/redo được gửi đi nơi khác**. Mọi tính chất của replication (độ trễ, RPO, khả năng đọc trên standby, xung đột) đều suy ra được từ *cái gì* được gửi và *khi nào* commit được xác nhận.

Và ngay khi có nhiều node, một khái niệm mới xuất hiện mà tầng đơn node không có: **replication lag là một nguồn inconsistency mà application phải xử lý**, không phải vấn đề của DBA.

---

## Dàn ý

### 5.1 Physical vs logical replication
| | Physical | Logical |
|---|---|---|
| Gửi cái gì | Byte-level thay đổi của page | Thay đổi ở mức row/statement |
| PostgreSQL | Streaming replication (WAL) | Logical decoding, publication/subscription |
| MariaDB | — | Binlog (statement / row / mixed) + GTID |
| Oracle | Data Guard (physical standby) | Data Guard logical standby, GoldenGate |
| Standby ghi được | Không | Có |
| Khác version/schema | Không | Có |
| Chi phí | Thấp | Cao hơn (phải decode + apply logic) |
| Rủi ro | Standby là bản sao chính xác, kể cả corruption | Xung đột, mất thứ tự, DDL không tự động |

### 5.2 Đồng bộ hay không
- Async: RPO > 0, không ảnh hưởng commit latency
- Sync: RPO = 0, commit latency += RTT
- PostgreSQL `synchronous_commit`: `off` / `local` / `remote_write` / `on` / `remote_apply` — **năm mức, mỗi mức một ngữ nghĩa RPO khác nhau**
- MariaDB semi-sync + `rpl_semi_sync_master_wait_point`
- Oracle Data Guard protection mode: Maximum Performance / Availability / Protection
- Vì sao sync cross-region gần như luôn không khả thi cho OLTP (xem latency stack ở [`00-01`](../00-nen-tang/00-01-storage-io-reality.md))

### 5.3 Failover và split-brain
- Quorum, fencing, STONITH
- Vì sao "promote standby khi mất kết nối" là công thức của split-brain
- Patroni (PG) dùng DCS (etcd/Consul) làm nguồn sự thật; MHA/Orchestrator (MySQL); Data Guard Broker + Observer (Oracle)
- RPO/RTO thực tế vs trên giấy: đo bằng diễn tập, không bằng tài liệu

### 5.4 Read replica và các bẫy ở tầng application
- **Read-your-writes**: ghi vào primary, đọc từ replica ngay sau → không thấy dữ liệu của chính mình
- Cách xử lý: sticky routing sau ghi, đọc primary trong N giây, hoặc so LSN/GTID
- `hot_standby_feedback = on` → chống query bị huỷ trên standby, nhưng **kéo xmin horizon của primary** → bloat (nối lại với [`01-04`](../01-truc-kien-truc/01-04-mvcc.md))
- Monotonic read: hai lần đọc liên tiếp từ hai replica khác nhau có thể lùi thời gian

### 5.5 Shared-disk vs shared-nothing
- **Oracle RAC**: nhiều instance chung một storage. Cache Fusion chuyển block qua interconnect. Wait event `gc buffer busy`, `gc cr block busy`. Vì sao RAC **không** cho throughput ×N: hot block trở thành điểm nghẽn toàn cluster.
- **Galera** (MariaDB): certification-based, write set replication. Commit là thao tác toàn cluster → hot row gây contention khắp cluster. Không phải multi-master thật theo nghĩa scale ghi.
- Cả hai đều: **scale đọc tốt, scale ghi kém**. Lý do gốc giống nhau — ghi cần đồng thuận.

### 5.6 Sharding
- Citus (PG), Vitess (MySQL), Oracle Sharding
- Chọn shard key: phân bố đều vs locality của truy vấn — hai mục tiêu xung đột
- Cross-shard transaction: 2PC và vì sao nên tránh (blocking coordinator, latency, failure mode phức tạp)
- **Outbox pattern** thay cho distributed transaction
- Rebalancing: chi phí thật khi phải chia lại shard

### 5.7 Kết nối với lý thuyết phân tán
- CAP: phát biểu chính xác (chỉ nói về hành vi khi *partition*), và vì sao "chọn CP hay AP" là cách diễn đạt thô
- PACELC: bổ sung chiều "khi không có partition thì chọn latency hay consistency" — hữu ích hơn CAP trong thực tế
- Serializable vs linearizable (nối với [`00-03`](../00-nen-tang/00-03-transaction-theory.md) §2.1)
- Idempotency, exactly-once là ảo tưởng, at-least-once + dedup là thực tế

---

## Câu hỏi dẫn đường

1. Năm mức của `synchronous_commit` trong PostgreSQL tương ứng năm mức RPO nào? Mất dữ liệu gì ở mỗi mức khi primary chết?
2. `hot_standby_feedback = on` chống query bị huỷ trên standby nhưng gây bloat trên primary. Truy chuỗi nhân quả đầy đủ và đề xuất ba cách khác.
3. Vì sao RAC không cho throughput ×N khi thêm node? Cơ chế nào giới hạn?
4. Galera là "multi-master" nhưng không scale ghi. Giải thích bằng certification protocol.
5. Thiết kế read-your-writes cho hệ thống có 1 primary + 3 replica, lag trung bình 200ms, p99 2s. So sánh ba phương án.
6. Vì sao nên tránh 2PC giữa các shard? Outbox pattern đánh đổi cái gì để tránh nó?
7. Phát biểu CAP cho chính xác. Vì sao "MongoDB là CP, Cassandra là AP" là cách nói gây hiểu nhầm?
8. Hệ thống yêu cầu RPO = 0 và RTO = 30s, hai DC cách nhau 800km. Khả thi không? Nếu không, phải nhượng bộ ở đâu?
