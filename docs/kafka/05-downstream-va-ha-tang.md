# 05 — Downstream và hạ tầng: thủ phạm thật sự

Năm 2017, database của Slack bị nghẽn. Job chạy chậm lại, hàng đợi trong Redis dài ra tới mức hết bộ nhớ. Sau đó database hồi phục, nhưng hàng đợi vẫn kẹt cứng.

Vì sao hết nguyên nhân mà sự cố chưa hết? Case ở [§8](#8-case-production). Bài này nói về những chỗ nằm **sau** consumer, nơi hay là nguyên nhân thật của lag.

!!! info "Phiên bản"
    Đối chiếu với Spring Boot 4.2, HikariCP và PgBouncer theo tài liệu ngày 2026-12-28.

Kafka hay bị nghi oan vì Kafka có backpressure tự nhiên: consumer chậm thì lag tăng, và lag là thứ được monitor. Còn DB chậm thì thường chỉ hiện lên ở p99 latency mà không ai nhìn.

---

## 1. Connection pool cạn — cái bẫy số học

### Kịch bản

```yaml
spring.kafka.listener.concurrency: 10     # 10 listener thread
spring.datasource.hikari.maximum-pool-size: 5
```

10 thread tranh nhau 5 connection ⇒ 5 thread luôn block ở `HikariPool.getConnection()`.

`connectionTimeout` của Hikari mặc định 30s. Nếu pool cạn kéo dài:

```
10 thread × chờ 30s + xử lý
→ vượt max.poll.interval.ms
→ rebalance
→ rebalance làm partition được gán lại
→ consumer mới lại tranh connection
→ vòng lặp
```

### Ràng buộc phải kiểm tra

```
hikari.maximum-pool-size  ≥  concurrency × (số connection mỗi record cần)
```

Và ở phía DB:

```
Σ (số_pod × pool_size)  <  max_connections của PostgreSQL
```

Đây là chỗ hay vỡ khi scale: 20 pod × pool 10 = 200 connection, trong khi PostgreSQL mặc định `max_connections=100`. Kết quả là pod mới không kết nối được, pod cũ vẫn chạy ⇒ triệu chứng "scale lên thì lag tăng".

Với số lượng pod lớn, cân nhắc PgBouncer ở chế độ transaction pooling. Với prepared statement của JDBC, PgBouncer hỗ trợ ở chế độ này từ bản 1.21 khi `max_prepared_statements` khác 0. Dùng bản **mới hơn 1.26.1**, vì từ 1.21.0 tới 1.26.1 có lỗ hổng CVE-2026-145681 đúng ở tính năng này. Bản cũ hơn 1.21 thì phải đặt `prepareThreshold=0` trong JDBC URL.

### Chẩn đoán

Thread dump là bằng chứng cứng:

```bash
jcmd 1 Thread.print | grep -A 5 "HikariPool"
```

Nhiều thread ở `WAITING (parking)` trong `HikariPool.getConnection` ⇒ đã rõ.

Metric: `hikaricp_connections_pending` > 0 kéo dài là dấu hiệu chắc chắn.

---

## 2. Lock contention trên DB — vì sao scale làm chậm hơn

### Kịch bản kinh điển

```java
@Transactional
public void process(PaymentEvent e) {
    // Mọi consumer đều update cùng một row tổng
    accountRepository.incrementBalance(e.getAccountId(), e.getAmount());
}
```

Nếu nhiều event cùng `accountId`, mọi transaction xếp hàng trên row lock.

### Toán học của contention

Với N consumer tranh cùng một lock:

```
throughput ≈ 1 / thời_gian_giữ_lock
```

Con số này **không phụ thuộc N**. Tăng N chỉ làm tăng:

- Thời gian chờ lock (mỗi transaction chờ lâu hơn)
- Số connection bị chiếm (làm cạn pool ở §1)
- Nguy cơ deadlock (nếu thứ tự lock không nhất quán)

> **Tăng consumer khi downstream là bottleneck sẽ làm hệ thống chậm hơn, không nhanh hơn.**

Đây là lỗi phản xạ phổ biến nhất khi thấy lag.

### Cách xác định bottleneck trước khi scale

Chạy thử nghiệm: đo throughput ở concurrency = 1, 2, 4, 8.

| Quan sát | Kết luận |
|---|---|
| Throughput tăng gần tuyến tính | Chưa bão hoà, scale được |
| Throughput phẳng, latency tăng tuyến tính | Đã bão hoà — **contention**, scale vô ích |
| Throughput **giảm** | Contention nặng hoặc pool cạn — scale có hại |

Trên PostgreSQL, kiểm tra trực tiếp:

```sql
SELECT wait_event_type, wait_event, count(*)
FROM pg_stat_activity
WHERE state = 'active'
GROUP BY 1, 2 ORDER BY 3 DESC;
```

`Lock / transactionid` chiếm đa số ⇒ xác nhận row lock contention.

### Hướng xử lý

| Cách | Cơ chế | Trade-off |
|---|---|---|
| Batch update | Gom N record thành 1 statement | Tăng latency, giảm lock time đáng kể |
| Đổi key partition = khoá lock | Cùng `accountId` ⇒ cùng partition ⇒ 1 consumer ⇒ không tranh | Nguy cơ hot partition |
| Aggregate trong memory rồi flush | Giảm số lần chạm DB | Mất dữ liệu nếu crash — cần cân nhắc kỹ |
| Chuyển sang append-only + tính tổng sau | Không còn lock | Đọc phức tạp hơn, cần materialized view |

Cách thứ hai đáng chú ý: **dùng partition key trùng với đơn vị khoá của DB** biến contention giữa các consumer thành ordering tự nhiên. Đây là một trong những kỹ thuật đẹp nhất khi thiết kế event-driven system, nhưng phải cẩn thận với skew.

---

## 3. HTTP client không timeout — treo cả partition

Một `RestTemplate`/`WebClient` không set timeout, gọi tới service đang bị network black hole ⇒ TCP không nhận RST, chờ tới `tcp_retries2` của kernel ⇒ có thể **15 phút**.

Trong 15 phút đó: 1 partition đứng im, `max.poll.interval` hết, rebalance, và consumer mới lại gọi đúng API đó.

**Nguyên tắc tuyệt đối: mọi lời gọi I/O trong listener phải có timeout tường minh.** Không có ngoại lệ.

Ba tầng bảo vệ nên có:

```java
// 1. Timeout ở client
.setReadTimeout(Duration.ofSeconds(5))

// 2. Circuit breaker — ngừng gọi khi downstream đã sập
@CircuitBreaker(name = "payment", fallbackMethod = "fallback")

// 3. Bulkhead — giới hạn số call đồng thời, tránh chiếm hết thread
@Bulkhead(name = "payment", type = Bulkhead.Type.SEMAPHORE)
```

Circuit breaker kết hợp với `container.pause()` là cách xử lý downstream sập tốt nhất — xem [06 §5](./06-chien-luoc-error-handling.md).

---

## 4. Redis latency spike

Nguyên nhân thường gặp:

- Lệnh `KEYS *` trong production (O(n), block toàn bộ Redis vì single-thread)
- Big key: một `HASH` vài trăm nghìn field, `HGETALL` mất hàng trăm ms
- `SCAN` với `COUNT` quá lớn
- Rehashing khi dictionary phình

Vì Redis single-threaded, một lệnh chậm block **tất cả** client. p99 của listener bùng nổ đồng loạt, và lại dẫn về `max.poll.interval.ms`.

Kiểm tra: `SLOWLOG GET 20`, và `redis-cli --bigkeys`.

---

## 5. Kubernetes: SIGTERM và graceful shutdown

Đây là nơi mất message trong lúc deploy — mỗi ngày, mỗi lần release, không ai để ý.

### Trình tự k8s khi xoá pod

```
1. Pod chuyển sang Terminating, bị gỡ khỏi Service endpoints
2. preStop hook chạy (nếu có)
3. SIGTERM gửi tới PID 1
4. Chờ terminationGracePeriodSeconds
5. SIGKILL — không thương lượng
```

### Ràng buộc phải thoả

```
terminationGracePeriodSeconds  >  spring.lifecycle.timeout-per-shutdown-phase
                                  >  thời gian xử lý batch cuối (p99)
```

Cấu hình đúng:

```yaml
# application.yml
spring.lifecycle.timeout-per-shutdown-phase: 60s
```

```yaml
# deployment.yaml
spec:
  terminationGracePeriodSeconds: 90     # > 60s ở trên
```

`server.shutdown=graceful` hay được khuyên thêm vào đây, nhưng nó chỉ điều khiển **web server** (và đã là mặc định ở Spring Boot hiện tại). Listener container dừng theo cơ chế lifecycle riêng của Spring, không phụ thuộc cấu hình đó.

Lỗi kinh điển: để `terminationGracePeriodSeconds` mặc định **30s** trong khi batch mất 45s ⇒ SIGKILL giữa chừng. Hậu quả tuỳ cách commit:

- Commit **sau** khi xử lý (mặc định của Spring Kafka) ⇒ batch dở được xử lý lại ⇒ **trùng lặp** mỗi lần deploy
- Đã commit **trước** khi xử lý xong, ví dụ đẩy việc sang thread khác ([04 §6](./04-consumer-side.md)) ⇒ **mất message**

### Vì sao khó phát hiện?

- Chỉ xảy ra lúc deploy
- Mỗi lần chỉ ảnh hưởng một batch
- Lag = 0 sau đó (nếu commit đã xảy ra) hoặc duplicate (nếu chưa) — cả hai đều không alert
- Không tái hiện được ở môi trường test vì test không rolling deploy

### Cách Spring Kafka shutdown đúng

Khi nhận SIGTERM, `ConcurrentMessageListenerContainer.stop()` sẽ:

1. Ngừng gọi `poll()` mới
2. Xử lý nốt batch hiện tại
3. Commit offset
4. Gửi `LeaveGroup` tới coordinator

Bước 4 quan trọng: nó trigger rebalance **ngay lập tức** thay vì chờ `session.timeout.ms`. Với static membership (`group.instance.id`), Kafka client sẽ **không** gửi LeaveGroup khi shutdown, để tránh rebalance khi rolling deploy — đây chính là lợi ích chính của static membership.

---

## 6. Thứ tự chẩn đoán khi nghi ngờ downstream

```
1. Thread dump (jcmd Thread.print)
   → Listener thread đang ở đâu?
      - SocketRead / SocketInputStream  → HTTP downstream
      - HikariPool.getConnection        → pool cạn
      - Object.wait / park              → deadlock hoặc lock contention
      - poll() idle                     → không phải downstream, quay lại broker/LSO

2. Metric downstream
   → hikaricp_connections_pending
   → http_client_requests p99
   → DB active connections, lock waits

3. Đo throughput theo concurrency
   → xác định bão hoà thật hay chưa

4. Chỉ scale sau khi đã loại trừ contention
```

---

## 7. Nguyên tắc rút ra

1. **Lag tăng thì nhìn downstream trước**, rồi mới tới Kafka.
2. **Mọi I/O trong listener phải có timeout.** Đây là điều kiện tồn tại của consumer.
3. **Đo trước khi scale.** Contention làm scale phản tác dụng.
4. **Graceful shutdown phải được kiểm chứng thật**, không phải giả định. Test bằng cách kill pod trong lúc có tải và đối chiếu số lượng.

---

## 8. Case production

### Slack: database đã khoẻ, hàng đợi vẫn kẹt

**Bối cảnh.** Hệ thống job của Slack, bài viết tháng 12/2017: 1,4 tỷ job mỗi ngày, cao điểm 33.000 job mỗi giây. Lúc đó hàng đợi nằm hoàn toàn trong Redis.

**Triệu chứng.** Database tranh chấp tài nguyên, job chạy chậm, hàng đợi dài ra tới khi Redis chạm giới hạn bộ nhớ. Từ đó không thêm được job mới. Database hồi phục rồi mà hàng đợi **vẫn không chạy**, phải can thiệp tay.

**Cơ chế.** Lấy job *ra* khỏi hàng đợi cũng cần một ít bộ nhớ Redis. Khi bộ nhớ đã hết, không vào được mà cũng không ra được. Hai điểm khác làm hệ thống khó cứu:

- Chi phí lấy job tăng theo độ dài hàng đợi, nên càng tồn càng chậm.
- Mỗi worker thêm vào lại tạo thêm tải cho Redis. Scale lên làm tình hình tệ hơn, đúng nguyên tắc ở §2.

**Cách xử lý.** Đặt Kafka **trước** Redis, không thay thế Redis:

```
ứng dụng → Kafkagate (HTTP → Kafka) → Kafka → JQRelay → Redis → worker
```

- Tồn đọng nằm trên đĩa của Kafka thay vì trong bộ nhớ Redis.
- JQRelay giới hạn tốc độ chuyển job, và chỉ commit offset **sau khi** ghi được vào Redis.
- Redis lỗi thì JQRelay thử lại vô hạn. Lỗi của riêng một job thì job đó được đưa lại vào Kafka để không chặn những job sau.
- Triển khai bằng cách ghi song song hai đường rồi so số lượng, và gửi một job kiểm tra vào từng partition mỗi phút.

**Áp vào hệ thống của bạn.**

- Với mỗi chỗ chứa có giới hạn (Redis, pool, queue trong bộ nhớ), hỏi: *khi nó đầy, việc lấy ra có còn chạy được không?*
- Đặt `maxmemory` của Redis và alert từ sớm, đừng đợi chạm trần.
- Tách hai loại lỗi như JQRelay: hạ tầng hỏng thì dừng và thử lại mãi ([06 §5](./06-chien-luoc-error-handling.md)), dữ liệu hỏng thì đẩy riêng ra.
- Job kiểm tra định kỳ trên từng partition phát hiện được cả stuck lẫn mất message mà không cần traffic thật.

**Giới hạn.** Họ chọn `acks` chỉ chờ leader và cho phép unclean leader election, tức chấp nhận mất một số job hiếm hoi để đổi lấy tính sẵn sàng. Đừng chép hai lựa chọn đó cho đơn hàng hay thanh toán ([03 §5](./03-broker-side.md)). Cấu hình trong bài là của Kafka 0.10.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-28.

- Slack: [Scaling Slack's Job Queue](https://slack.engineering/scaling-slacks-job-queue/)
- PgBouncer: [Configuration](https://www.pgbouncer.org/config.html) — `max_prepared_statements`
- Spring Boot: [Graceful Shutdown](https://docs.spring.io/spring-boot/reference/web/graceful-shutdown.html)

➡️ Tiếp theo: [06 — Chiến lược error handling](./06-chien-luoc-error-handling.md)
