# Distributed Systems: ghi chú nghiên cứu

**Hiện trạng `docs/distributed-systems`** (14 file): 0 link nguồn. Chưa có metastable failure, control plane, static stability, Jepsen. Đã có jitter (5 file), fencing (8), gray failure (3), HLC (3).

## Case

- ✅ **AWS DynamoDB, 10/2025** `[ds-aws25]` https://aws.amazon.com/message/101925/
    - Race condition trong hệ quản lý DNS tạo ra bản ghi rỗng cho endpoint us-east-1, tự động hoá không tự sửa được. Ba DNS Enactor chạy độc lập ở ba AZ. Một cái chậm bất thường nên kết quả kiểm tra "plan mới hơn" đã cũ lúc ghi.
    - Cách gọi "retry storm" cho sự cố này chỉ thấy ở blog thứ cấp, không dùng.
- ✅ **AWS Kinesis, 11/2020** `[ds-kinesis]` https://aws.amazon.com/message/11201/
    - Mỗi front-end tạo thread tới mọi front-end khác. Thêm máy làm vượt giới hạn thread của OS, shard-map hỏng. Khởi động lại từ từ. Hướng lâu dài: chia cell.
- ✅ **Cloudflare, 02/11/2020** `[ds-cf-byz]` https://blog.cloudflare.com/a-byzantine-failure-in-the-real-world/
    - Switch hỏng một phần: node 1 không tới được leader (node 3) nhưng tới được node 2. Node 1 liên tục đòi bầu cử, etcd chỉ còn đọc.
- ✅ **Cloudflare, 18/11/2025** `[ds-cf-nov25]` https://blog.cloudflare.com/18-november-2025-outage/
    - Đổi quyền database làm truy vấn trả gấp đôi dòng, feature file phình to, vượt giới hạn 200 (bình thường khoảng 60), code Rust `unwrap()` lỗi và panic, trả 5xx.
- ✅ **Slack, 04/01/2021** `[ds-slack]` https://slack.engineering/slacks-outage-on-january-4th-2021/
    - Transit Gateway quá tải, autoscaler lại giảm web tier, sau đó provision-service quá tải nên không thêm máy kịp.
- ✅ **Roblox, 28–31/10/2021** `[roblox]` https://blog.roblox.com/2022/01/roblox-return-to-service-10-28-10-31-2021/
    - Consul: tính năng streaming tranh chấp khi nhiều stream và churn cao, cộng với freelist của BoltDB phình to. Con số 73 giờ lấy từ danh mục của Dan Luu.
- ✅ **Stripe, idempotency** `[ds-stripe]` https://stripe.com/blog/idempotency
    - Idempotency key cho endpoint ghi; client Ruby tự retry với backoff tăng dần và jitter.
- 🔎 **Metastable Failures, HotOS 2021** `[ds-metastable.pdf]` https://sigops.org/s/conferences/hotos/2021/papers/hotos21-s11-bronson.pdf
- ⚠️ **Airbnb, tránh thanh toán hai lần** https://medium.com/airbnb-engineering/avoiding-double-payments-in-a-distributed-payments-system-2981f6b070bb (chưa có dữ kiện)

## Khoá học, tham khảo

- MIT 6.5840 `[ds-mit]`: lab MapReduce, Raft; mỗi buổi một paper.
- Kleppmann, Cambridge `[ds-kleppmann.pdf]` · Google SRE, Cascading Failures `[ds-sre]` · AWS Builders' Library `[ds-awsbl]` · Jepsen `[ds-jepsen]`
- Danh mục postmortem `[postmortems]`: còn ZooKeeper split-brain, Discord Redis failover, chưa khai thác.

## Câu hỏi forum (Stack Overflow, số vote)

127 bulkhead (30391809) · 75 vì sao RDBMS là "CA" (36404765) · 54 top percentile (17435438) · 34 hệ CA có tồn tại không (47539213)
