# Event-Driven DDD: ghi chú nghiên cứu

**Hiện trạng `docs/event-driven-ddd`**: 113 link ở phụ lục, case xuyên suốt *Ăn Liền* là hư cấu. Temporal/Cadence 6 file, Debezium 7, crypto-shredding 3.

## Case

- ✅ **Zapier, outbox (2026)** `[ed-zapier]` https://zapier.com/blog/lessons-from-using-outbox-pattern-at-scale
    - Outbox bằng SQLite trong pod, 50 shard. Vướng SQLITE_BUSY vì một writer mỗi file, EBS phình to. Sau đó bỏ outbox, dựa vào replay/redrive bằng S3 và SQS. Đây không phải outbox cùng transaction nghiệp vụ như bài 07, phải nói rõ khác biệt.
- ✅ **New York Times, Monolog** `[ed-nyt]` https://www.confluent.io/blog/publishing-apache-kafka-new-york-times/
    - Topic một partition giữ mọi nội dung từ 1851, là nguồn sự thật; service đọc lại từ đầu để dựng view. HN 2017: 369 điểm.
- ✅ **Nat Pryce, sai lầm với event sourcing** `[ed-pryce]` http://natpryce.com/articles/000819.html
    - Lưu trạng thái hiện tại không phải dưới dạng projection; dùng event store làm message bus. Phát hiện sớm nhờ review kiến trúc định kỳ.
- ✅ **Event Sourcing is Hard** `[ed-kiehl]` https://chriskiehl.com/article/event-sourcing-is-hard
    - Nhiều lớp phải viết thêm; "audit log miễn phí" thành việc viết projection. Bài quan điểm. HN: 485 điểm.
- ✅ **Debezium, outbox** `[ed-debezium]` https://debezium.io/blog/2019/02/19/reliable-microservices-data-exchange-with-the-outbox-pattern/
    - Có SMT định tuyến outbox sẵn dùng; không có thì mọi event dồn vào một topic.
- ⚠️ **Netflix Downloads** https://netflixtechblog.com/scaling-event-sourcing-for-netflix-downloads-episode-2-ce1b54d46eec (chưa có dữ kiện)
- ⚠️ **Wix, 5 cạm bẫy** https://medium.com/wix-engineering/event-driven-architecture-5-pitfalls-to-avoid-b3ebf885bdb1 (chưa có dữ kiện)
- ⚠️ **DoorDash, Cadence dự phòng** https://careersatdoordash.com/blog/building-reliable-workflows-cadence-as-a-fallback-for-event-driven-processing/ (chưa có dữ kiện; hợp bài 09)

## Tham khảo

https://github.com/ddd-crew/ddd-starter-modelling-process `[ed-dddcrew]` · https://github.com/ddd-by-examples/library `[ed-esbyex]`

## Câu hỏi forum (Stack Overflow, số vote)

327 Kafka làm event store (17708489) · 137 RDBMS làm event store (7065045) · 85 username duy nhất (9495985) · 66 nhược điểm (33279680) · 50 CQRS không có ES (9199670)
