# Redis: ghi chú nghiên cứu

**Đã viết xong 2026-12-29** theo Redis 8.10.3; case nằm ở bài nào xem bảng trong `docs/redis/README.md`.

**Bài học khi kiểm chứng:** mặc định hay bị chép sai từ bài cũ (listpack 512 chứ không phải 128, Jedis timeout 2 giây và Lettuce 60 giây, Lettuce 7 bật sẵn adaptive refresh). ZSet không lưu member hai lần. Cache Redis của Spring ghi bất đồng bộ khi dùng Lettuce. `XTRIM MAXLEN` xoá cả entry chưa ack.

**Hiện trạng trước khi sửa** (18 file): 0 link nguồn. Bài 15 "12 sự cố kinh điển" không dẫn sự cố thật. Redis 8, Valkey, HEXPIRE mỗi mục 1 file. Hot key 9 file, pipeline 4, chống stampede 3.

## Case

- ✅ **OpenAI, 20/03/2023** `[rd-openai]` https://openai.com/index/march-20-chatgpt-outage/
    - redis-py asyncio: request bị huỷ sau khi gửi mà chưa nhận trả lời làm connection lệch, request sau nhận dữ liệu của người khác. Một thay đổi phía server làm số lần huỷ tăng vọt. Ảnh hưởng thông tin thanh toán của 1,2% thuê bao Plus hoạt động trong khung 9 giờ.
    - Khi viết phần Lettuce/Jedis: không suy ra chúng có cùng lỗi, phải kiểm chứng riêng.
- ✅ **Grab, Apollo, 15/02/2019** `[rd-grab]` https://engineering.grab.com/preventing-pipeline-calls-from-crashing-redis-clusters
    - Cụm 3 shard, mỗi shard 2 slave. Một slave hỏng, chỉ khoảng 1/21 lời gọi thành công. Pipeline HMGET trả lỗi phía client, bản thân cluster vẫn xử lý được node hỏng.
- ✅ **GitLab, spike do eviction** `[rd-gitlab]` https://about.gitlab.com/blog/how-we-diagnosed-and-resolved-redis-latency-spikes/
    - Chạm maxmemory → đợt xoá 300–500MB, có request chậm 1 giây, giai đoạn bão hoà 6–8 giây. `maxmemory` dùng chung cho key và buffer client. Ghi nhận trên Redis 6.2. Bài dài, dùng BPF.
- ✅ **Twilio billing, 18/07/2013** `[rd-twilio]` https://www.twilio.com/en-us/blog/company/communications/billing-incident-post-mortem-breakdown-analysis-and-root-cause-html
    - Mất mạng → mọi slave resync cùng lúc → master quá tải. Restart đọc sai cấu hình: tìm AOF không tồn tại thay vì snapshot, và tự làm slave của chính nó (chỉ đọc). 1,4% khách bị ảnh hưởng.
- ✅ **Figma, rate limiter (2017)** `[rd-figma]` https://www.figma.com/blog/an-alternative-approach-to-rate-limiting/
    - So token bucket, fixed window, sliding log (sorted set lớn dần theo số request). Chọn sliding window counter lưu trong hash.
- ✅ **Stripe, rate limiter** `[rd-stripe]` https://stripe.com/blog/rate-limiters
    - Tách rate limiter với load shedder. Dành sẵn một phần năng lực cho request quan trọng; chia 4 nhóm ưu tiên.
- ✅ **Facebook, Scaling Memcache (NSDI 2013)** đã đọc trọn paper: https://www.usenix.org/system/files/conference/nsdi13/nsdi13-final170_update.pdf
    - Lease 64 bit, mỗi key một vé mỗi 10 giây; DB đỉnh 17K/s → 1,3K/s; Gutter ~1% server; mcsqueal đọc commit log để xoá cache.
- Slack job queue: xem `kafka.md`.

## Tranh luận Redlock

- Kleppmann `[rd-kleppmann]`: phân biệt khoá để hiệu quả và khoá để đúng; Redlock không sinh fencing token nên không dùng khi cần đúng.
- antirez `[rd-antirez]`: phản biện dựa trên token ngẫu nhiên duy nhất và so sánh khi ghi.

## Câu hỏi forum

Stack Overflow: 1480 Memcached hay Redis (10558465) · 832 xoá key theo pattern (4006324) · 793 lấy mọi key (5252099, 1,2 triệu lượt xem) · 696 lỗi MISCONF (19581059)
HN: "Do you need Redis? PostgreSQL does queuing, locking, and pub/sub" https://spin.atomicobject.com/redis-postgresql/
