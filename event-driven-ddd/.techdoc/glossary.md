# Glossary (canonical)

Source of truth for terminology. Phase 6 uses this file to detect drift.
Quy tắc chung: giữ thuật ngữ tiếng Anh, giải thích bằng tiếng Việt ở lần xuất hiện đầu. Không dịch nửa vời. Viết thường trong câu, trừ tên pattern có quy ước viết hoa (Bounded Context, Event Sourcing, CQRS, Outbox khi là tên pattern).

## domain event
**Dùng**: domain event
**Không dùng**: "sự kiện miền", "sự kiện nghiệp vụ miền"
**Định nghĩa**: Bản ghi bất biến về một điều có ý nghĩa nghiệp vụ đã xảy ra trong một bounded context, đặt tên bằng ubiquitous language ở thì quá khứ.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: integration event (hợp đồng công khai giữa các context); system event / telemetry (sự kiện kỹ thuật, không mang ý nghĩa nghiệp vụ).

## integration event
**Dùng**: integration event
**Không dùng**: "sự kiện tích hợp", "public domain event"
**Định nghĩa**: Event được phát ra ngoài bounded context như một hợp đồng công khai, có schema được quản lý, thường được dịch từ một hoặc nhiều domain event.
**Lần đầu xuất hiện**: chương 1 (định nghĩa đầy đủ ở chương 6)
**Dễ nhầm với**: domain event — khác ở người sở hữu và tốc độ được phép thay đổi.

## event
**Dùng**: event (khi nói chung); "sự kiện" chấp nhận trong văn xuôi
**Không dùng**: "biến cố"
**Định nghĩa**: Message khẳng định một sự thật đã xảy ra; bên nhận có thể bỏ qua nhưng không thể phủ nhận.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: command (yêu cầu, có thể bị từ chối).

## command
**Dùng**: command
**Không dùng**: "lệnh nghiệp vụ"
**Định nghĩa**: Message thể hiện ý định yêu cầu một bên cụ thể làm gì đó; có địa chỉ nhận xác định và có thể bị từ chối.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: event — command hướng tương lai, event hướng quá khứ.

## passive-aggressive event
**Dùng**: passive-aggressive event (Fowler gọi là passive-aggressive command)
**Không dùng**: "event thụ động"
**Định nghĩa**: Command đội lốt event: bên phát kỳ vọng bên nhận phải làm một việc cụ thể nhưng gửi dưới dạng thông báo sự kiện.
**Lần đầu xuất hiện**: chương 1 (danh mục anti-pattern ở chương 15)
**Dễ nhầm với**: event notification hợp lệ — bên phát thật sự không quan tâm ai phản ứng.

## Event Notification
**Dùng**: Event Notification
**Không dùng**: "thông báo sự kiện mỏng"
**Định nghĩa**: Pattern trong đó event chỉ báo "có gì đó thay đổi" với dữ liệu tối thiểu; consumer cần thêm dữ liệu thì gọi lại nguồn.
**Lần đầu xuất hiện**: chương 1 (chi tiết chương 6)
**Dễ nhầm với**: thin event — thin event là thuộc tính payload, Event Notification là pattern tích hợp.

## Event-Carried State Transfer
**Dùng**: Event-Carried State Transfer (viết tắt ECST sau lần đầu)
**Không dùng**: "event mang trạng thái"
**Định nghĩa**: Pattern trong đó event mang đủ trạng thái để consumer duy trì bản sao cục bộ mà không cần gọi lại nguồn.
**Lần đầu xuất hiện**: chương 1 (chi tiết chương 6)
**Dễ nhầm với**: Event Sourcing — ECST là cách tích hợp, ES là cách lưu trữ.

## Event Sourcing
**Dùng**: Event Sourcing (ES sau lần đầu trong chương)
**Không dùng**: "nguồn sự kiện"
**Định nghĩa**: Cách lưu trữ trong đó chuỗi event append-only là nguồn sự thật; trạng thái hiện tại được suy ra bằng cách fold các event.
**Lần đầu xuất hiện**: chương 1 (chi tiết chương 10)
**Dễ nhầm với**: event-driven architecture — ES là quyết định persistence nội bộ, không bắt buộc có broker.

## CQRS
**Dùng**: CQRS (Command Query Responsibility Segregation)
**Không dùng**: "tách đọc ghi"
**Định nghĩa**: Tách mô hình xử lý ghi (command) khỏi mô hình phục vụ đọc (query) trong một bounded context.
**Lần đầu xuất hiện**: chương 1 (chi tiết chương 11)
**Dễ nhầm với**: CQS (Meyer) — CQS ở mức method, CQRS ở mức model; read replica — cùng model, chỉ khác bản sao.

## event-driven architecture
**Dùng**: event-driven architecture (EDA sau lần đầu)
**Không dùng**: "kiến trúc hướng biến cố"
**Định nghĩa**: Kiến trúc trong đó các thành phần giao tiếp chủ yếu bằng event bất đồng bộ.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: Event Sourcing.

## ubiquitous language
**Dùng**: ubiquitous language
**Không dùng**: "ngôn ngữ phổ quát", "ngôn ngữ chung toàn hệ thống"
**Định nghĩa**: Ngôn ngữ chung giữa domain expert và developer, chỉ có nghĩa nhất quán bên trong một bounded context.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: glossary toàn công ty — ubiquitous language không có tính toàn cục.

## bounded context
**Dùng**: bounded context (BC chỉ dùng trong bảng)
**Không dùng**: "ngữ cảnh giới hạn"
**Định nghĩa**: Ranh giới tường minh trong đó một model và ngôn ngữ của nó được áp dụng nhất quán.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: microservice (đơn vị deploy), subdomain (vùng bài toán, không phải ranh giới giải pháp).

## subdomain
**Dùng**: subdomain; core subdomain, supporting subdomain, generic subdomain
**Không dùng**: "miền con"
**Định nghĩa**: Một vùng của bài toán nghiệp vụ, phân loại theo giá trị cạnh tranh.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: bounded context.

## context map
**Dùng**: context map
**Không dùng**: "bản đồ ngữ cảnh"
**Định nghĩa**: Sơ đồ quan hệ giữa các bounded context, kèm pattern quan hệ (Customer/Supplier, Conformist, ACL...).
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: sơ đồ triển khai service.

## Anticorruption Layer
**Dùng**: Anticorruption Layer (ACL sau lần đầu)
**Không dùng**: "lớp chống hỏng", "anti-corruption layer"
**Định nghĩa**: Lớp dịch phía downstream chuyển model của context khác sang model của mình, ngăn rò rỉ khái niệm.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: adapter kỹ thuật thuần.

## Published Language
**Dùng**: Published Language
**Không dùng**: "ngôn ngữ công bố"
**Định nghĩa**: Định dạng trao đổi được tài liệu hoá, dùng chung giữa các context; schema integration event là một dạng Published Language.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: Shared Kernel (chia sẻ code/model, coupling chặt hơn).

## EventStorming
**Dùng**: EventStorming
**Không dùng**: "Event-Storming"
**Định nghĩa**: Kỹ thuật workshop của Alberto Brandolini, mô hình hoá domain bằng chuỗi domain event trên trục thời gian.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: Event Modeling.

## Event Modeling
**Dùng**: Event Modeling
**Không dùng**: "event modelling"
**Định nghĩa**: Phương pháp của Adam Dymitruk mô tả hệ thống bằng timeline các slice gồm command, event, view.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: EventStorming.

## policy
**Dùng**: policy
**Không dùng**: "chính sách phản ứng"
**Định nghĩa**: Quy tắc phản ứng dạng "khi event X xảy ra thì phát command Y".
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: invariant (phải đúng tức thì); process manager (policy có trạng thái).

## hotspot
**Dùng**: hotspot
**Không dùng**: "điểm nóng"
**Định nghĩa**: Đánh dấu trong EventStorming cho chỗ có mâu thuẫn, câu hỏi mở hoặc rủi ro.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: hot aggregate.

## pivotal event
**Dùng**: pivotal event
**Không dùng**: "sự kiện then chốt"
**Định nghĩa**: Domain event đánh dấu chuyển pha lớn của quy trình, thường gợi ý ranh giới bounded context.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: pivot transaction (khái niệm saga).

## aggregate
**Dùng**: aggregate; aggregate root
**Không dùng**: "tập hợp", "khối tổng hợp"
**Định nghĩa**: Cụm đối tượng được coi là một đơn vị nhất quán; mọi thay đổi đi qua aggregate root và được commit trong một transaction.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: entity (aggregate có thể gồm nhiều entity).

## invariant
**Dùng**: invariant
**Không dùng**: "bất biến nghiệp vụ"
**Định nghĩa**: Quy tắc nghiệp vụ phải luôn đúng tại mọi thời điểm được quan sát, đòi hỏi nhất quán transactional.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: policy / business rule chịu được eventual consistency.

## consistency boundary
**Dùng**: consistency boundary
**Không dùng**: "biên nhất quán"
**Định nghĩa**: Phạm vi dữ liệu được đảm bảo nhất quán tức thì trong một transaction.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: bounded context (ranh giới ngôn ngữ, lớn hơn nhiều).

## eventual consistency
**Dùng**: eventual consistency
**Không dùng**: "nhất quán cuối cùng", "nhất quán sau cùng"
**Định nghĩa**: Đảm bảo rằng nếu không có cập nhật mới, các bản sao sẽ hội tụ về cùng trạng thái sau một khoảng trễ.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: "không nhất quán" — eventual consistency có giới hạn và có thể đo được.

## optimistic concurrency
**Dùng**: optimistic concurrency (optimistic locking chấp nhận khi nói về JPA @Version)
**Không dùng**: "khoá lạc quan"
**Định nghĩa**: Phát hiện xung đột khi ghi bằng cách so sánh version kỳ vọng với version hiện tại.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: pessimistic locking.

## hot aggregate
**Dùng**: hot aggregate
**Không dùng**: "aggregate nóng"
**Định nghĩa**: Aggregate instance nhận lượng ghi đồng thời cao, gây xung đột version liên tục.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: hotspot.

## reservation pattern
**Dùng**: reservation pattern
**Không dùng**: "mẫu đặt chỗ"
**Định nghĩa**: Kỹ thuật cộng đồng cho set validation: ghi một bản giữ chỗ (có hạn) cho giá trị cần duy nhất trước khi thực hiện thao tác nghiệp vụ.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: Try-Confirm/Cancel.

## Dynamic Consistency Boundary
**Dùng**: Dynamic Consistency Boundary (DCB sau lần đầu)
**Không dùng**: "ranh giới nhất quán động"
**Định nghĩa**: Cách tiếp cận Event Sourcing trong đó consistency boundary được xác định theo từng quyết định bằng query trên type và tag của event, thay vì cố định theo stream của aggregate.
**Lần đầu xuất hiện**: chương 4 (nhắc), chương 10 (chi tiết)
**Dễ nhầm với**: aggregate stream.

## correlation id
**Dùng**: correlationId (trong code/metadata), correlation id (trong văn xuôi)
**Không dùng**: "mã tương quan"
**Định nghĩa**: Định danh chung cho mọi message thuộc cùng một luồng nghiệp vụ gốc.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: causation id.

## causation id
**Dùng**: causationId (trong code/metadata), causation id (trong văn xuôi)
**Không dùng**: "mã nguyên nhân"
**Định nghĩa**: Id của message trực tiếp gây ra message hiện tại.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: correlation id.

## transactional outbox
**Dùng**: transactional outbox (outbox sau lần đầu)
**Không dùng**: "hộp thư đi", "out-box"
**Định nghĩa**: Ghi event vào bảng outbox trong cùng transaction với thay đổi trạng thái, rồi một relay riêng đẩy sang broker.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: inbox (phía consumer, dùng cho dedup).

## dual write
**Dùng**: dual write
**Không dùng**: "ghi kép"
**Định nghĩa**: Ghi vào hai hệ thống (DB và broker) không có transaction chung, có thể lệch khi lỗi xảy ra giữa hai lần ghi.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: replication.

## change data capture
**Dùng**: change data capture (CDC sau lần đầu)
**Không dùng**: "bắt thay đổi dữ liệu"
**Định nghĩa**: Đọc log giao dịch của database (WAL với PostgreSQL) để phát các thay đổi đã commit theo thứ tự commit.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: polling publisher.

## at-least-once delivery
**Dùng**: at-least-once delivery; at-most-once; effectively-once
**Không dùng**: "ít nhất một lần" (đứng riêng không kèm thuật ngữ)
**Định nghĩa**: Đảm bảo message không bị mất nhưng có thể được giao nhiều lần.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: exactly-once semantics của Kafka (chỉ trong phạm vi Kafka).

## idempotent consumer
**Dùng**: idempotent consumer; idempotency
**Không dùng**: "tính lũy đẳng", "luỹ đẳng"
**Định nghĩa**: Consumer xử lý cùng một message nhiều lần cho kết quả như xử lý một lần.
**Lần đầu xuất hiện**: chương 7 (chi tiết chương 8)
**Dễ nhầm với**: deduplication ở broker.

## inbox
**Dùng**: inbox (bảng inbox)
**Không dùng**: "hộp thư đến"
**Định nghĩa**: Bảng phía consumer ghi id message đã xử lý trong cùng transaction với side effect, để loại bản trùng.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: outbox.

## partition key
**Dùng**: partition key
**Không dùng**: "khoá phân vùng"
**Định nghĩa**: Giá trị quyết định partition của record; các record cùng key vào cùng partition nên giữ thứ tự với nhau.
**Lần đầu xuất hiện**: chương 6 (chi tiết chương 8)
**Dễ nhầm với**: message id.

## dead letter queue
**Dùng**: dead letter queue (DLQ); trong Spring Kafka gọi là DLT (dead-letter topic)
**Không dùng**: "hàng đợi thư chết"
**Định nghĩa**: Nơi chứa message không xử lý được sau số lần retry quy định.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: retry topic.

## poison message
**Dùng**: poison message
**Không dùng**: "message độc"
**Định nghĩa**: Message luôn làm consumer lỗi dù retry bao nhiêu lần.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: lỗi tạm thời (transient failure).

## consumer lag
**Dùng**: consumer lag
**Không dùng**: "độ trễ tiêu thụ"
**Định nghĩa**: Số record (hoặc thời gian) consumer group đang chậm so với đầu log.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: end-to-end latency.

## saga
**Dùng**: saga
**Không dùng**: "giao dịch dài"
**Định nghĩa**: Chuỗi local transaction ở nhiều participant, mỗi bước có compensating action để bù trừ khi bước sau thất bại.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: process manager (cơ chế điều phối có trạng thái; một cách cài saga).

## process manager
**Dùng**: process manager
**Không dùng**: "trình quản lý quy trình"
**Định nghĩa**: Thành phần có trạng thái lưu trữ, nhận event và quyết định command kế tiếp cho một quy trình nhiều bước.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: saga orchestrator (thường dùng như đồng nghĩa trong thực tế).

## choreography
**Dùng**: choreography
**Không dùng**: "biên đạo"
**Định nghĩa**: Điều phối phi tập trung: mỗi participant phản ứng với event của bên khác, không ai giữ toàn cảnh.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: orchestration.

## orchestration
**Dùng**: orchestration
**Không dùng**: "điều phối tập trung" (đứng riêng không kèm thuật ngữ)
**Định nghĩa**: Một orchestrator gửi command tới từng participant và theo dõi kết quả.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: choreography.

## compensating action
**Dùng**: compensating action
**Không dùng**: "hành động bù", "rollback nghiệp vụ"
**Định nghĩa**: Thao tác nghiệp vụ ngược nghĩa để vô hiệu hoá tác động của một bước đã commit.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: rollback (huỷ thay đổi chưa commit).

## pivot transaction
**Dùng**: pivot transaction; compensatable transaction; retriable transaction
**Không dùng**: "giao dịch xoay"
**Định nghĩa**: Bước "điểm không quay lại" của saga: sau khi nó commit, các bước còn lại phải retry tới khi thành công thay vì bù trừ.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: pivotal event.

## event store
**Dùng**: event store
**Không dùng**: "kho sự kiện"
**Định nghĩa**: Hệ lưu trữ append-only cho event, hỗ trợ đọc theo stream và ghi có điều kiện (expected version hoặc append condition).
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: Kafka topic (log, không có optimistic concurrency theo stream).

## stream
**Dùng**: stream (event stream của một aggregate trong event store)
**Không dùng**: "luồng sự kiện" (khi nói về stream trong event store)
**Định nghĩa**: Chuỗi event có thứ tự thuộc một định danh (thường là một aggregate instance).
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: data stream trong stream processing (chương 12 dùng "luồng dữ liệu").

## snapshot
**Dùng**: snapshot
**Không dùng**: "ảnh chụp trạng thái"
**Định nghĩa**: Trạng thái đã fold sẵn tại một version, dùng để rút ngắn rehydrate.
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: closing the books (giải pháp mô hình hoá).

## rehydrate
**Dùng**: rehydrate
**Không dùng**: "tái hydrat"
**Định nghĩa**: Dựng lại trạng thái aggregate bằng cách áp lần lượt các event trong stream.
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: replay projection.

## crypto-shredding
**Dùng**: crypto-shredding
**Không dùng**: "xé mã hoá"
**Định nghĩa**: Mã hoá dữ liệu cá nhân bằng khoá riêng cho từng chủ thể, rồi huỷ khoá để dữ liệu không còn đọc được.
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: Forgettable Payloads (giữ PII ngoài event store).

## projection
**Dùng**: projection; read model
**Không dùng**: "phép chiếu", "mô hình đọc"
**Định nghĩa**: Projection là quá trình biến chuỗi event thành read model; read model là cấu trúc dữ liệu tối ưu cho truy vấn.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: materialized view của database.

## read-your-own-writes
**Dùng**: read-your-own-writes
**Không dùng**: "đọc được cái mình ghi"
**Định nghĩa**: Đảm bảo người dùng thấy ngay thay đổi do chính mình tạo ra.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: strong consistency toàn hệ thống.

## stream processing
**Dùng**: stream processing; stream processor
**Không dùng**: "xử lý dòng"
**Định nghĩa**: Xử lý liên tục luồng record không giới hạn, có thể có trạng thái và cửa sổ thời gian.
**Lần đầu xuất hiện**: chương 12
**Dễ nhầm với**: consumer thường.

## event time
**Dùng**: event time; processing time
**Không dùng**: "thời gian sự kiện"
**Định nghĩa**: Event time là thời điểm sự việc xảy ra tại nguồn; processing time là thời điểm hệ thống xử lý record.
**Lần đầu xuất hiện**: chương 12
**Dễ nhầm với**: occurredAt vs recordedAt (chương 5) — cùng ý tưởng ở mức metadata.

## watermark
**Dùng**: watermark
**Không dùng**: "thuỷ ấn"
**Định nghĩa**: Khẳng định của stream processor rằng event time đã tiến tới t, không còn chờ record có timestamp ≤ t.
**Lần đầu xuất hiện**: chương 12
**Dễ nhầm với**: high water mark (Marten, thứ tự ghi trong DB).

## upcasting
**Dùng**: upcasting; upcaster
**Không dùng**: "nâng cấp event"
**Định nghĩa**: Biến đổi event dạng cũ sang dạng mới tại thời điểm đọc, không sửa dữ liệu đã lưu.
**Lần đầu xuất hiện**: chương 13
**Dễ nhầm với**: copy-and-transform migration (sửa dữ liệu đã lưu).

## backward compatibility
**Dùng**: backward compatibility; forward compatibility; full compatibility
**Không dùng**: "tương thích ngược" (đứng riêng không kèm thuật ngữ)
**Định nghĩa**: Theo nghĩa Schema Registry: backward = consumer dùng schema mới đọc được dữ liệu cũ; forward = consumer dùng schema cũ đọc được dữ liệu mới.
**Lần đầu xuất hiện**: chương 13
**Dễ nhầm với**: semantic compatibility.

## tolerant reader
**Dùng**: tolerant reader
**Không dùng**: "người đọc khoan dung"
**Định nghĩa**: Consumer chỉ đọc field cần thiết và bỏ qua field lạ, để chịu được thay đổi không phá vỡ.
**Lần đầu xuất hiện**: chương 13
**Dễ nhầm với**: weak schema.

## contract test
**Dùng**: contract test; consumer-driven contract
**Không dùng**: "kiểm thử hợp đồng" (đứng riêng không kèm thuật ngữ)
**Định nghĩa**: Test xác nhận producer phát message đúng kỳ vọng mà consumer đã ghi lại.
**Lần đầu xuất hiện**: chương 6 (cách viết ở chương 14)
**Dễ nhầm với**: integration test end-to-end.

## modular monolith
**Dùng**: modular monolith
**Không dùng**: "nguyên khối mô-đun"
**Định nghĩa**: Một đơn vị deploy được chia thành module có ranh giới tường minh, giao tiếp qua API hoặc event in-process.
**Lần đầu xuất hiện**: chương 15
**Dễ nhầm với**: distributed monolith.

## distributed monolith
**Dùng**: distributed monolith
**Không dùng**: "monolith phân tán"
**Định nghĩa**: Hệ nhiều service nhưng phải deploy và thay đổi cùng nhau, có chi phí phân tán mà không có tính độc lập.
**Lần đầu xuất hiện**: chương 15
**Dễ nhầm với**: modular monolith.

## Strangler Fig
**Dùng**: Strangler Fig
**Không dùng**: "cây đa bóp cổ"
**Định nghĩa**: Thay thế hệ cũ dần dần bằng cách chặn và chuyển từng phần chức năng sang hệ mới.
**Lần đầu xuất hiện**: chương 15
**Dễ nhầm với**: big-bang rewrite.

## Ăn Liền
**Dùng**: *Ăn Liền* (in nghiêng)
**Không dùng**: "AnLien", "An Lien"
**Định nghĩa**: Nền tảng giao đồ ăn hư cấu dùng làm case study xuyên suốt.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: —
