# 17 — Câu hỏi phỏng vấn Senior / Architect

Mỗi câu gồm: **điều người hỏi thực sự muốn nghe** và **khung trả lời**. Câu trả lời hay là câu thể hiện được **quá trình suy luận và nhận thức về trade-off**, không phải liệt kê kiến thức.

---

## A. Internals

**1. Vì sao Redis nhanh?**
*Bẫy:* trả lời "vì nó ở trong RAM" là câu trả lời mức junior.
*Khung:* (a) đường đi ngắn — không query planner, không MVCC, không constraint, không lock manager; (b) cấu trúc dữ liệu chuyên biệt và encoding tối ưu cho cache locality; (c) event loop non-blocking, không context switch; (d) protocol parse cực rẻ. Rồi **tự phản biện**: nhanh với payload nhỏ và lệnh O(1); chậm thảm hại với O(N) và bị giới hạn bởi một core.

**2. Redis single-threaded — nêu ưu, nhược và những chỗ nó không đúng.**
*Khung:* atomic miễn phí, không lock, không race trong engine, dễ suy luận. Nhược: một lệnh chậm chặn tất cả, không dùng hết core. Không hoàn toàn single-thread: io-threads, bio thread (fsync, lazy free), fork cho persistence.

**3. Giải thích tại sao Hash tiết kiệm bộ nhớ hơn nhiều String riêng lẻ.**
*Khung:* listpack encoding — không con trỏ, không bucket, không robj cho từng field, không entry trong expires dict. Rồi nêu ngưỡng chuyển đổi và cảnh báo về việc nâng ngưỡng quá cao gây O(N).

**4. Redis expire key như thế nào?**
*Khung:* lazy + active probabilistic sampling (mẫu 20 key, lặp lại khi tỉ lệ hết hạn còn cao, tối đa 25% CPU). Nêu hệ quả: key hết hạn vẫn chiếm RAM, replica không tự xoá. Đây là câu phân biệt người đã đọc source/doc kỹ với người chỉ dùng.

**5. LRU của Redis có phải LRU thật không?**
*Khung:* không — sampling + pool 16 ứng viên. Vì sao: LRU thật cần linked list toàn cục, tốn RAM và phải cập nhật mỗi truy cập. Nêu thêm LFU và bài toán cache pollution.

---

## B. Persistence & replication

**6. RDB vs AOF — chọn cái nào?**
*Khung:* không chọn theo mặc định mà theo câu hỏi "mất bao nhiêu dữ liệu là chấp nhận được". Trình bày bảng trade-off, nêu hybrid, nêu fork/COW/THP, và kết luận: nếu bạn cần `appendfsync always` thì có lẽ dữ liệu đó không nên ở Redis.

**7. Redis có mất dữ liệu khi failover không? Chứng minh.**
*Khung:* có, và đây là hệ quả của async replication, không phải bug. Vẽ timeline t0–t3 ([bài 06](06-replication-consistency.md)); nói được là đã tự tái hiện ([lab 2](18-lab.md)) thì càng tốt. Nêu `min-replicas-to-write` và `WAIT` giảm rủi ro nhưng không loại bỏ. Kết luận về việc không đặt correctness lên Redis.
*Đây là câu quan trọng nhất của phần Redis trong phỏng vấn architect.*

**8. `repl-backlog-size` mặc định 1MB có vấn đề gì?**
*Khung:* tính toán cụ thể: write 30MB/s → 1MB chịu được 33ms. Nêu death spiral của full resync loop.

---

## C. Cluster & HA

**9. Vì sao 16384 slot?**
*Khung:* kích thước bitmap trong gossip heartbeat (2KB vs 8KB), giới hạn thiết kế ~1000 node, đủ mịn để cân bằng.

**10. Phân biệt `quorum` và `majority` trong Sentinel.**
*Khung:* quorum để tuyên bố ODOWN, majority (của tổng số Sentinel) để được phép failover. Nêu ví dụ 5 Sentinel quorum 2 và tình huống partition.

**11. Chuyển từ single Redis sang Cluster — bạn mất gì?**
*Khung:* chỉ db 0 (Valkey 9 thì không bị), lệnh đa key chỉ trong slot, MULTI/Lua chỉ trong slot, pub/sub broadcast, SCAN/KEYS phải fan-out, `cluster-require-full-coverage`. Nhấn mạnh: đây là **thay đổi mô hình lập trình**, không phải thay đổi cấu hình. Nêu hash tag như công cụ thiết kế bắt buộc từ đầu.

**12. Cluster giải quyết được hot key không?**
*Khung:* không. Sharding phân tán key, không phân tán traffic của một key. Giải pháp: L1 cache, key replication, client-side caching RESP3.

---

## D. Patterns

**13. Thiết kế cache cho API có 50k QPS trên một key duy nhất.**
*Khung:* L1 Caffeine 1–5s + logical expiration ở L2 Redis + single-flight refresh + invalidation qua Pub/Sub hoặc RESP3 tracking. Tính ra số: L1 giữ 5 giây thì mỗi pod chỉ hỏi Redis một lần mỗi 5 giây, bất kể QPS.

**14. Cache-aside: update DB rồi delete cache, hay delete cache rồi update DB?**
*Khung:* update DB trước, delete sau (cửa sổ bất nhất nhỏ hơn). Mô tả race condition còn lại, nêu delayed double delete và CDC. Kết luận: **TTL là biện pháp tự chữa lành cho mọi race chưa nghĩ tới**.

**15. Distributed lock bằng Redis có an toàn không?**
*Khung:* phân biệt efficiency vs correctness ngay từ đầu — đây là điều người hỏi muốn nghe. Nêu ba vấn đề (process pause, clock drift, async replication), nêu fencing token, nêu tranh luận Kleppmann–antirez và **đưa ra chính kiến của mình**. Kết luận: correctness phải do storage layer đảm bảo.

**16. Tại sao `MULTI/EXEC` không đủ cho rate limiting?**
*Khung:* không đọc được giá trị để quyết định giữa chừng. Nêu Lua là lựa chọn chung, rủi ro blocking của Lua, và từ Redis 8.8 bộ đếm đơn giản chỉ cần `INCREX`.

**17. Pub/Sub, List hay Stream cho hàng đợi tác vụ?**
*Khung:* bảng so sánh delivery semantics. Pub/Sub at-most-once → loại. List cần tự implement reliable pattern. Stream có consumer group + PEL + XAUTOCLAIM; nhớ nêu bẫy `MAXLEN` xoá cả message chưa ack. Rồi mở rộng: khi nào phải chuyển sang Kafka.

---

## E. Vận hành & sự cố

**18. Redis chậm nhưng slowlog rỗng — bạn làm gì?**
*Khung:* trình bày **cây quyết định** (file 14): intrinsic latency → swap → fork → fsync → eviction → expire cycle → client buffer → mạng → GC phía client. Người hỏi đánh giá **phương pháp luận**, không phải câu trả lời.

**19. Redis trong K8s bị OOMKilled — nguyên nhân?**
*Khung:* `maxmemory` không set hoặc bằng limit; không có chỗ cho COW/buffer/fragmentation; OOMKill là SIGKILL nên mất dữ liệu. Nêu cả CPU limit gây CFS throttling.

**20. Thiết kế bộ alert cho Redis production.**
*Khung:* memory ratio, evicted_keys, sync_full, rejected_connections, latest_fork_usec, slowlog rate, replication lag, hit rate theo cache. Giải thích ngưỡng và **vì sao** mỗi cái quan trọng.

---

## F. Kiến trúc (câu hỏi mức Architect)

**21. Khi nào bạn từ chối dùng Redis?**
*Khung:* bảng ở file 16. Nhấn mạnh trường hợp "chưa đo mà đã muốn thêm cache" và việc Caffeine thường là câu trả lời đúng hơn.

**22. Redis chết 30 phút — hệ thống của bạn ra sao?**
*Khung:* đi qua từng chức năng: cache → degrade sang DB với bulkhead; rate limit → fail-open hay fail-close tuỳ loại; lock → chuyển sang DB lock hoặc dừng job nền; queue → tích luỹ ở producer hoặc từ chối. Người hỏi muốn thấy bạn **đã nghĩ trước**, không phải bạn có giải pháp hoàn hảo.

**23. Chi phí thật của việc thêm Redis vào kiến trúc?**
*Khung:* không chỉ tiền RAM: thêm một failure mode, thêm bài toán invalidation, thêm nhất quán yếu, thêm kiến thức team phải có, thêm on-call. Đối chiếu với lợi ích **đo được**.

**24. Thiết kế hệ thống chống double disbursement.**
*Khung:* đây là câu tổng hợp. Trình bày phòng thủ nhiều lớp: idempotency key (UNIQUE trong DB) → Redis lock (giảm contention) → conditional update trong DB (chốt chặn) → idempotency key gửi core banking → outbox pattern → job đối soát. Chỉ rõ **lớp nào đảm bảo tính đúng đắn** và lớp nào chỉ để tối ưu. Nếu bạn nói "Redis lock đảm bảo", bạn trượt.

---

## G. Từ sự cố có thật

Kể được một sự cố công khai, và nói được *hệ thống của mình có bị vậy không*, thuyết phục hơn nhiều so với thuộc định nghĩa.

**25. Một replica trong cluster chết. Người dùng có thấy gì không?**
*Khung:* về lý thuyết là không. Ở Grab năm 2019, khoảng 95% lời gọi thất bại trong một phút, vì client coi một lệnh lỗi là hỏng cả pipeline ([bài 07](07-ha-sentinel-va-cluster.md#f-case-production)). Câu trả lời hay kết thúc bằng: "nên tôi thử tắt replica ở staging".

**26. Cache trả về dữ liệu của người khác. Lỗi có thể ở đâu?**
*Khung:* key thiếu tenant hoặc user; dùng chung Redis giữa các môi trường; connection bị dùng lại khi chưa đọc hết, như OpenAI năm 2023 ([bài 13](13-java-client-spring-data.md#6-case-production)). Biện pháp chung cho cả ba: lưu chủ sở hữu trong value và kiểm tra khi đọc.

**27. Redis cứ vài phút lại chậm vài giây. Slowlog rỗng. Đoán xem?**
*Khung:* hai nghi phạm có chu kỳ là fork và eviction. Phân biệt bằng `latest_fork_usec` và `evicted_keys` ở độ phân giải giây. Kể GitLab năm 2022: nguyên nhân gốc là TTL hai tuần ([bài 03](03-memory-eviction-expiration.md#7-case-production)).

**28. Redis quá tải. Bạn có khởi động lại nó không?**
*Khung:* chỉ sau khi trả lời được: trên đĩa có gì, node sẽ đọc file cấu hình nào, replica sẽ làm gì khi nó quay lại. Kể Twilio năm 2013 ([bài 04](04-persistence-durability.md#7-case-production)).

---

## Ba nguyên tắc để trả lời tốt

1. **Luôn nêu trade-off.** Câu trả lời không có trade-off là câu trả lời chưa đủ sâu.
2. **Phân biệt "đảm bảo" và "giảm rủi ro".** Đây là ranh giới giữa Senior và Architect.
3. **Có chính kiến, nhưng nêu rõ giả định.** "Trong ngữ cảnh fintech với yêu cầu X, tôi chọn Y vì Z; nếu ngữ cảnh là W thì tôi chọn khác."
