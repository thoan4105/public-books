# 15 — Sự cố Redis: chuyện đã xảy ra và chuyện dễ xảy ra

Bài này có ba phần. Khác biệt giữa A và B là quan trọng:

- **Phần A** là sự cố có thật, có tên tổ chức và bài gốc để đọc. Mỗi case kể đầy đủ ở một bài khác; ở đây chỉ xếp cạnh nhau để thấy điểm chung.
- **Phần B** là các kịch bản **tự dựng** để minh hoạ cơ chế. Không có công ty nào đứng sau, và con số nào không ghi nguồn hay lab thì chỉ là ví dụ.
- **Phần C** trả lời ba câu hay gặp trên diễn đàn.

!!! info "Phiên bản"
    Đối chiếu với Redis 8.10.3. Các phép đo ghi "lab" có mã chạy lại được ở [bài 18](18-lab.md).

---

## PHẦN A — SỰ CỐ CÓ THẬT

| Case | Chuyện gì xảy ra | Nguyên nhân nằm ở | Kể đầy đủ |
|---|---|---|---|
| Twilio, 2013 | Số dư về 0, thẻ bị trừ tiền nhiều lần | Khởi động lại master với cấu hình sai | [Bài 04](04-persistence-durability.md#7-case-production) |
| Grab, 2019 | Một replica chết, 95% lời gọi lỗi | Client xử lý pipeline | [Bài 07](07-ha-sentinel-va-cluster.md#f-case-production) |
| GitLab, 2022 | Cứ vài phút Redis đứng vài giây | TTL quá dài, bộ nhớ luôn đầy | [Bài 03](03-memory-eviction-expiration.md#7-case-production) |
| OpenAI, 2023 | Người này đọc được dữ liệu của người khác | Thư viện client dùng lại connection bẩn | [Bài 13](13-java-client-spring-data.md#6-case-production) |
| Slack | Hàng đợi job đầy RAM, không rút ra được | Hàng đợi không có giới hạn | [Kafka, bài 5](../kafka/05-downstream-va-ha-tang.md#8-case-production) |

### Đọc cả năm case cùng lúc thì thấy gì

**1. Không case nào do lỗi trong lõi Redis.** Hai case nằm ở client, hai case ở cấu hình và cách dùng, một case ở thao tác vận hành. Đội chỉ giám sát Redis sẽ bỏ sót một nửa.

**2. Sự cố nhỏ thành lớn vì bước xử lý.** Ở Twilio, mạng chớp chỉ làm master quá tải. Chính lần khởi động lại mới làm mất dữ liệu. Câu hỏi nên có sẵn trong runbook: *"khởi động lại node này thì nó đọc file cấu hình nào, và có gì trên đĩa?"*

**3. Dự phòng ở server không cứu được giả định ở client.** Grab có đủ replica. Client thì coi một lỗi nhỏ là lỗi toàn bộ.

**4. Chỗ nguy hiểm nhất là dữ liệu *trông có vẻ hợp lệ*.** Số dư bằng 0 và hồ sơ của người khác đều không gây exception. Cả Twilio lẫn OpenAI đều sửa bằng cách thêm một phép kiểm tra trên dữ liệu đọc ra.

### Ba phép kiểm tra rút ra từ đây

- [ ] Tắt một **replica** ở staging khi đang có tải. Tỉ lệ lỗi phải gần bằng 0.
- [ ] So `CONFIG GET *` của node đang chạy với file cấu hình trên đĩa, ở mọi node.
- [ ] Với dữ liệu cá nhân và tiền: value có ghi chủ sở hữu, và code phân biệt "không có key" với "bằng 0".

---

## PHẦN B — KỊCH BẢN MINH HOẠ

Mỗi kịch bản: **Triệu chứng → Cơ chế → Phòng ngừa**.

### B.1 Cache stampede làm sập database

**Triệu chứng:** DB CPU 100%, connection pool cạn. Redis vẫn khoẻ.
**Cơ chế:** một hot key hết hạn, mọi request cùng miss và cùng query DB. Cache-aside không tự giới hạn số luồng cùng nạp.
**Lab:** 200 luồng đọc, không bảo vệ thì DB nhận 1.000 lượt gọi trong 6 giây; trả giá trị cũ và làm mới ở nền thì còn 7.
**Phòng ngừa:** logical expiration, single-flight, bulkhead ở tầng DB, L1 cache. Xem [bài 08](08-caching-patterns.md).

### B.2 Mất toàn bộ dữ liệu sau khi master khởi động lại

**Triệu chứng:** Redis trống rỗng, cả master lẫn replica.
**Cơ chế:** persistence tắt. Master chết, systemd hoặc Kubernetes bật lại ngay, nhanh hơn thời gian Sentinel phát hiện. Master quay lại **rỗng**, replica đồng bộ theo và xoá dữ liệu của chính mình. Đây là hành vi đúng thiết kế, và tài liệu Redis cảnh báo rõ.
**Lab:** 100.000 key trên replica về 0.
**Phòng ngừa:** bật persistence trên master, hoặc không cho master tự khởi động lại; để Sentinel/Operator promote replica. `min-replicas-to-write` không giúp gì ở đây.

### B.3 Latency spike đều đặn do fork

**Triệu chứng:** spike theo chu kỳ, slowlog rỗng.
**Cơ chế:** BGSAVE gọi `fork()`, main thread đứng. Tài liệu Redis đo khoảng 9–13 ms cho mỗi GB trên máy hiện đại. THP làm phần sau fork chậm thêm.
**Phòng ngừa:** chuyển RDB sang replica, hoặc tắt nếu là cache thuần; tắt THP. Xem [bài 04](04-persistence-durability.md).

### B.4 OOMKilled trong Kubernetes

**Triệu chứng:** pod restart, exit code 137, log Redis không có gì.
**Cơ chế:** `maxmemory` không đặt hoặc bằng `limits.memory`. Redis chỉ evict khi biết `maxmemory`; output buffer của replica và COW còn nằm ngoài con số đó. Kernel gửi `SIGKILL`, không kịp save.
**Phòng ngừa:** `maxmemory` thấp hơn hẳn limit, ví dụ 60%, rồi chỉnh theo đỉnh RSS đo được.

### B.5 Full resync loop

**Triệu chứng:** băng thông tăng vọt, `sync_full` tăng liên tục.
**Cơ chế:** `repl-backlog-size` mặc định 1 MB. Ghi 30 MB/s thì chỉ chịu được khoảng 33 ms mất mạng → full resync → fork → chậm hơn → dễ mất kết nối hơn.
**Phòng ngừa:** tính backlog theo tốc độ ghi. Bản có thật của bước đầu tiên: Twilio.

### B.6 Hai tiến trình cùng giữ một lock

**Triệu chứng:** một việc chỉ được làm một lần lại chạy hai lần.
**Cơ chế:** master trả OK cho `SET NX`, chưa kịp gửi cho replica thì mất mạng. Replica lên thay, không biết gì về lock đó.
**Lab:** tái hiện được; `WAIT` trả về 0 là dấu hiệu duy nhất mà client có thể thấy.
**Phòng ngừa:** chốt chặn nằm ở database: `UPDATE ... WHERE status = 'APPROVED'`, ràng buộc UNIQUE, fencing token. Xem [bài 09](09-distributed-lock.md).

### B.7 Big key làm kẹt resharding

**Triệu chứng:** `MIGRATE` timeout, slot kẹt ở trạng thái `importing`.
**Cơ chế:** `MIGRATE` gói cả key và gửi đồng bộ, chặn hai node.
**Phòng ngừa:** giới hạn kích thước collection từ thiết kế; chạy `redis-cli --keystats` định kỳ; từ 8.4 dùng `CLUSTER MIGRATION` thay cho di chuyển từng key.

### B.8 Job quét đẩy hot set ra khỏi cache

**Triệu chứng:** hit rate tụt sau khi job đêm chạy.
**Cơ chế:** LRU coi mọi key vừa đọc là mới, không phân biệt đọc một lần với đọc nghìn lần.
**Phòng ngừa:** `allkeys-lfu`, hoặc `allkeys-lrm` (8.6+); hoặc cho job đọc từ database.

### B.9 Timeout quá dài kéo sập ứng dụng

**Triệu chứng:** Redis chậm, không chết → toàn bộ API trả 503.
**Cơ chế:** 200 thread Tomcat, mỗi thread chờ Redis 3 giây → vài trăm request là hết thread, kể cả cho request không dùng Redis. Lettuce mặc định chờ tới **60 giây**.
**Phòng ngừa:** timeout vài trăm mili giây, circuit breaker, bulkhead. Xem [bài 13](13-java-client-spring-data.md).

### B.10 Mất message do Pub/Sub

**Triệu chứng:** một số việc không được làm, log không có lỗi.
**Cơ chế:** Pub/Sub không lưu gì. Consumer đang restart thì message trong lúc đó biến mất.
**Phòng ngừa:** Stream với consumer group, hoặc Kafka. Nhớ cả bẫy ngược lại: Stream trim mất message **chưa ack**. Xem [bài 11](11-messaging-pubsub-list-stream.md).

### B.11 Script Lua làm treo Redis

**Triệu chứng:** mọi client nhận `BUSY Redis is busy running a script`.
**Cơ chế:** script lặp trên tập dữ liệu lớn. Nếu đã ghi thì `SCRIPT KILL` bị từ chối, chỉ còn chờ hoặc `SHUTDOWN NOSAVE`.
**Phòng ngừa:** script O(1) hoặc O(log N), thử với dữ liệu cỡ production. Xem [bài 12](12-transaction-lua-function.md).

### B.12 Hot key làm quá tải một shard

**Triệu chứng:** cluster nhiều shard, một shard CPU 100%, còn lại rảnh.
**Cơ chế:** sharding chia **key**, không chia **traffic của một key**.
**Phòng ngừa:** L1 cache trong ứng dụng; hoặc nhân key thành nhiều bản và đọc ngẫu nhiên; tìm thủ phạm bằng `HOTKEYS` (8.6+).

---

## PHẦN C — BA CÂU HỎI HAY GẶP

### "Redis từ chối ghi: MISCONF ... unable to persist to disk"

BGSAVE gần nhất thất bại và `stop-writes-on-bgsave-error yes` (mặc định) chặn ghi để bạn biết. Nhiều câu trả lời trên mạng khuyên đặt thành `no`. Làm vậy là **tắt chuông báo cháy**: ghi lại được, nhưng từ đó không còn snapshot mới nào.

Tìm nguyên nhân trước:

```bash
redis-cli INFO persistence | grep rdb_last_bgsave_status
df -h                                        # đĩa đầy?
cat /proc/sys/vm/overcommit_memory           # 0 → fork có thể bị từ chối
redis-cli CONFIG GET dir                     # Redis có quyền ghi vào thư mục này?
```

Nếu instance này là cache thuần và không cần snapshot: tắt hẳn bằng `save ""`, thay vì để nó hỏng trong im lặng.

### "Làm sao xoá mọi key theo mẫu?"

```bash
redis-cli --scan --pattern 'tmp:*' | xargs -L 500 redis-cli UNLINK
```

Không dùng `KEYS`. Lab với 2 triệu key: `KEYS` chặn 317 ms một lần; `SCAN` chia thành 2.000 bước, mỗi bước khoảng 0,24 ms. Trong Cluster phải chạy trên từng master. Key có dấu cách hoặc dấu nháy thì viết script bằng thư viện client.

Nếu phải làm việc này thường xuyên thì thiết kế đang thiếu thứ gì đó: TTL, hoặc số phiên bản trong tên key (`v7:product:123`, tăng số là cả lớp cũ hết tác dụng rồi tự hết hạn).

### "Có cần Redis không, khi đã có PostgreSQL?"

Thường là chưa. Xem [bài 16](16-architecture-decision.md).

---

## Checklist trước khi lên production

- [ ] `maxmemory` và `maxmemory-policy` đặt tường minh, thấp hơn RAM/limit đủ cho COW và buffer
- [ ] THP tắt, `vm.overcommit_memory=1`, không swap
- [ ] `repl-backlog-size` tính theo tốc độ ghi
- [ ] Giữ giới hạn `client-output-buffer-limit` cho replica và pubsub, không đặt về 0
- [ ] Persistence đúng mục đích, đã thử restore; master không tự bật lại với dữ liệu rỗng
- [ ] Timeout client vài trăm mili giây, có circuit breaker và fallback
- [ ] Không có lệnh O(N) trên tập lớn trong đường đi chính
- [ ] Collection nào cũng có giới hạn; key nào cũng có TTL, hoặc có lý do ghi rõ
- [ ] ACL chặn `@dangerous`, và `EVAL` nếu không dùng; phiên bản đã vá
- [ ] Alert: memory, `evicted_keys`, `sync_full`, `rejected_connections`, slowlog, và **tỉ lệ lỗi đo ở ứng dụng**
- [ ] Đã diễn tập ở staging: tắt master, tắt **replica**, tắt cả hai
- [ ] Trả lời được: "Redis chết 10 phút thì chuyện gì xảy ra?"

**Câu cuối** là bài kiểm tra thật sự. Nếu câu trả lời là "hệ thống dừng hoạt động", thì Redis của bạn không còn là cache. Nó là một database, và phải được vận hành như một database.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29. Nguồn của từng case nằm ở bài kể case đó.

- Redis, [Replication](https://redis.io/docs/latest/operate/oss_and_stack/management/replication/): cảnh báo về master không bật persistence
- Redis, [Diagnosing latency issues](https://redis.io/docs/latest/operate/oss_and_stack/management/optimization/latency/)
- Redis 8.10, [redis.conf](https://raw.githubusercontent.com/redis/redis/8.10/redis.conf): `stop-writes-on-bgsave-error`, `repl-backlog-size`, `client-output-buffer-limit`
