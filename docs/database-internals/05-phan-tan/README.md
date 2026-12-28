# Tầng 5: Replication, HA, sharding

> Tiên quyết: [00-02](../00-nen-tang/00-02-durability-wal.md) và [01-06](../01-truc-kien-truc/01-06-wal-redo-recovery.md). Replication vật lý chính là WAL được gửi sang máy khác.

Mọi tính chất của hệ nhiều node suy ra từ hai câu hỏi: **gửi cái gì**, và **chờ tới đâu thì báo commit thành công**.

| Bài | Nội dung | Case production |
|---|---|---|
| [05-01 Replication và read replica](05-01-replication-va-read-replica.md) | Đồng bộ hay không, đọc lại dữ liệu vừa ghi, slot, xung đột trên standby | OpenAI: một primary, gần 50 replica |
| [05-02 Failover](05-02-failover.md) | Split brain, quorum, fencing, vì sao tự động chuyển vẫn sập | GitHub 21/10/2018, GoCardless 10/10/2017 |
| [05-03 Sharding](05-03-sharding.md) | Khi nào chia, chọn khóa, logical shard, di trú | Notion, Figma |

Thứ tự nên thử trước khi chia shard: tối ưu truy vấn và index → tăng máy → cache → read replica → tách bảng sang database khác → shard.

Lý thuyết chung về đồng thuận, CAP và PACELC nằm ở bộ [Distributed Systems](../../distributed-systems/README.md).
