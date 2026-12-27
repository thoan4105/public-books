# Plan — Event-Driven DDD — Thiết kế hướng sự kiện từ mô hình đến production

output_language: vi   # tiếng Việt, giữ nguyên thuật ngữ kỹ thuật tiếng Anh (aggregate, outbox, idempotency, partition...)

Trạng thái plan: **đã duyệt** 2026-10-08 — người dùng chạy `/doc-build` sau gate; giữ nguyên outline 15 chương + phụ lục C, các điểm kém chắc theo phương án mặc định, không thêm chương security. Ngày lập: 2026-10-07.

## Ràng buộc

- **Chủ đề (diễn giải)**: Người dùng viết "event driven domain design". Diễn giải thành **Event-Driven Architecture kết hợp Domain-Driven Design**: mô hình hoá nghiệp vụ quanh domain event, rồi vận hành mô hình đó trên hệ phân tán. Mục tiêu "thấm nhuần để vận dụng cao": người đọc tự ra quyết định thiết kế được, không chỉ thuộc pattern.
- **Đối tượng đọc**: backend engineer 3–5 năm kinh nghiệm, viết Java.
- **Trình độ nền giả định**: biết DDD tactical cơ bản (Entity, Value Object, Repository, Service); đã dùng ít nhất một message broker (Kafka hoặc RabbitMQ) ở mức produce/consume; biết transaction, isolation level, optimistic locking ở mức khái niệm; biết Spring Boot. *Không* giả định đã làm Event Sourcing, CQRS, saga hay EventStorming.
- **Mục đích sử dụng**: vận dụng vào thiết kế hệ thống thật, đọc tuyến tính lần đầu và tra lại khi ra quyết định.
- **Quy mô**: ~15 chương + tổng quan + 3 phụ lục, mỗi chương ~2.000–3.500 từ, sâu tới cơ chế (outbox, idempotency, ordering, versioning). Tổng ~44.000 từ.
- **Phạm vi version/stack**: cấp pattern, không gắn với một version cụ thể. Chỉ trích version khi quyết định thiết kế phụ thuộc vào nó (vd Kafka transactions, Debezium outbox router, Spring `@TransactionalEventListener`). Mọi version / config key / default đều phải qua phase 2.
- **Stack cho code ví dụ**: Java 25 LTS (code chỉ dùng tính năng có từ Java 17), Spring Boot 4.1.x, Spring Modulith 2.1.x, PostgreSQL. **Kafka** là broker chính trong ví dụ, vì log + partition + replay là nền cho ordering, ECST, ES và stream processing. RabbitMQ chỉ dùng để đối chiếu ở các điểm có khác biệt quyết định, và trỏ sang bộ `docs/rabbitmq-deep-dive`. Baseline version Java/Spring Boot là [verified]. → Java 25 LTS + Spring Boot 4.1.x + Spring Modulith 2.1.x (spring-events.md)
- **Ngôn ngữ**: tiếng Việt, giữ thuật ngữ tiếng Anh.
- **Giả định tự quyết** (người dùng không trả lời trực tiếp, cần nêu khi trình outline):
  1. Diễn giải chủ đề như trên (EDA + DDD), không phải một phương pháp riêng tên "Event-Driven Domain Design".
  2. Kafka là broker chính trong ví dụ, RabbitMQ để đối chiếu.
  3. Ba mục người dùng **không** loại (stream processing, so sánh framework/vendor, hạ tầng microservices) được đưa vào **có giới hạn**:
     - Stream processing → một chương riêng (ch 12), góc nhìn domain, không vận hành.
     - So sánh framework/vendor → Phụ lục C, cộng tên công cụ trong bảng trade-off của từng chương.
     - Hạ tầng microservices → chỉ ở điểm giao với messaging (scale consumer theo lag ở ch 8, trace context qua message ở ch 14). Không có chương riêng.
  4. Case study xuyên suốt: một nền tảng giao đồ ăn hư cấu tên **Ăn Liền** (xem mục Case study).
  5. Theo yêu cầu người dùng, **không đọc các bộ docs có sẵn** trong `docs/`. Chỉ dùng tên thư mục `rabbitmq-deep-dive` làm đích cross-link; link cụ thể sẽ kiểm ở phase 6.

## Chiến lược phân rã

**Lai: layered cho nền tảng (ch 1–3) + decision-oriented theo vòng đời của một sự kiện (ch 4–15)**. Lý do:

- Mục đích là *vận dụng vào thiết kế thật*, nên mỗi chương phải ứng với một cụm quyết định người đọc thực sự gặp. Đó là decision-oriented.
- Rủi ro lớn nhất của decision-oriented là các chương trùng nội dung. Để chặn rủi ro đó, các chương quyết định được xếp theo **vòng đời của một sự kiện**: sinh ra trong aggregate (4) → được định hình (5) → vượt biên context (6) → được phát tin cậy (7) → được tiêu thụ (8) → điều phối quy trình (9) → được lưu làm nguồn sự thật (10) → được chiếu thành read model (11) → được suy ra từ luồng thô (12) → tiến hoá theo thời gian (13) → được kiểm thử và quan sát (14) → được đưa vào hệ thống thật (15). Nhờ thứ tự này, phụ thuộc gần như chỉ chạy về phía trước, và mỗi tranh chấp scope có tiêu chí phân xử: *nội dung thuộc về giai đoạn vòng đời nơi quyết định đó phát sinh*.
- Ch 1–3 là layered vì không thể ra quyết định thiết kế event khi chưa có ngôn ngữ chung (event vs command), ranh giới (bounded context) và cách khám phá domain.

## Case study xuyên suốt — *Ăn Liền*

Nền tảng giao đồ ăn hư cấu. Chọn vì domain quen với người đọc Việt Nam, nên tải nhận thức dồn vào pattern thay vì vào nghiệp vụ. Đồng thời domain này có đủ các tình huống khó:

| Bounded context (dự kiến) | Tình huống minh hoạ |
|---|---|
| Ordering | Aggregate `Order`, invariant về món và giá tại thời điểm đặt |
| Restaurant (Kitchen) | Nhà hàng phải xác nhận trong N phút (deadline), hot aggregate khi giờ cao điểm |
| Dispatch | Ghép tài xế, cạnh tranh tài nguyên, bù trừ khi tài xế huỷ |
| Payment | Side effect không idempotent với cổng thanh toán bên thứ ba, refund như compensating action |
| Courier Tracking | Luồng GPS khối lượng lớn, suy ra domain event `CourierArrivedAtRestaurant` (ch 12) |
| Promotion | Set validation (voucher dùng một lần), ứng viên cho DCB |
| Notification | Consumer thuần, at-least-once, gửi trùng |

Ranh giới cuối cùng sẽ được *khám phá* ở ch 3 (EventStorming), không áp đặt trước. Bảng trên chỉ là giả thuyết khởi đầu.

## Non-goals toàn bộ

- **Broker internals**: vận hành, tuning, HA, cấu hình client chi tiết của Kafka/RabbitMQ. Chỉ cross-link sang `docs/rabbitmq-deep-dive` khi cần. *(người dùng chọn loại)*
- DDD tactical cơ bản (Entity, Value Object, Repository, Factory): giả định người đọc đã biết.
- "Event" theo nghĩa khác: reactive programming (Reactor, RxJava), event loop (Node.js, Netty), GUI/frontend events.
- Hạ tầng microservices chung (service mesh, API gateway, Kubernetes, service discovery), ngoại trừ các điểm giao đã nêu ở giả định 3.
- Vận hành chi tiết Flink / Kafka Streams / Debezium / Kafka Connect / workflow engine (state store tuning, HA, upgrade).
- Pipeline analytics / data warehouse / data mesh.
- Hướng dẫn cài đặt công cụ; benchmark hiệu năng.
- Quản trị thay đổi tổ chức, change management (chỉ nhắc Conway ở ch 2).
- Hệ sinh thái ngoài JVM (.NET, Go, Node). Chỉ nhắc tên khi đó là nguồn khái niệm gốc (vd Marten).

## Các chương

### Chương 0 — Tổng quan
- Viết cuối cùng (phase 7) theo `structure-contract.md` §3. Không cần scope contract riêng.

---

### Chương 1 — Tư duy hướng sự kiện: event, command và bốn nghĩa của "event-driven"
- **File**: `01-event-centric-thinking.md`
- **Luận điểm**: Phần lớn giá trị của event-driven đến từ việc mô hình hoá đúng *"điều đã xảy ra"* trong nghiệp vụ, không phải từ việc dùng message broker. Một hệ thống có broker nhưng phát event mang ngữ nghĩa CRUD chỉ nhận thêm độ phức tạp mà không thêm giá trị.
- **Câu hỏi trung tâm**: Mô hình hoá hệ thống quanh *những gì đã xảy ra* khác gì so với quanh *trạng thái hiện tại*, và khi nào sự khác biệt đó đáng cái giá phải trả?
- **Scope**:
  - Phân biệt event / command / query / message / document: fact vs intent, ai sở hữu quyết định.
  - Tính chất của event: bất biến, thì quá khứ, có thể bị bỏ qua nhưng không thể bị từ chối.
  - Temporal decoupling khác logical coupling: tách thời gian không có nghĩa là tách phụ thuộc.
  - Bốn nghĩa của "event-driven" theo Fowler (Event Notification, Event-Carried State Transfer, Event Sourcing, CQRS), dùng làm *bản đồ* trỏ tới ch 6, 10, 11.
  - Chi phí của EDA: eventual consistency, luồng khó đọc từ code, debug khó, vận hành nặng.
  - **Tiêu chí khi nào KHÔNG nên đi event-driven** (chương này sở hữu nội dung này).
  - Giới thiệu case study *Ăn Liền*.
- **Non-goals**: chi tiết từng nghĩa trong bốn nghĩa (ECST → ch 6, ES → ch 10, CQRS → ch 11); bounded context (ch 2); thiết kế tên và payload event (ch 5); reactive programming / event loop (ngoài bộ).
- **Câu hỏi cần research**:
  - [verified] Năm xuất bản và cách phân loại chính xác trong bài "What do you mean by 'Event-Driven'?" (Martin Fowler).
  - [verified] Nguồn gốc thuật ngữ "domain event" trong DDD: không có trong Blue Book 2003, được bổ sung sau? Kiểm tra *DDD Reference* (Evans, 2015) và các bài của Evans / Vernon.
  - [verified] Nguồn của phát biểu "event có thể bị bỏ qua nhưng không bị từ chối" (Greg Young? Udi Dahan?). Tìm nguồn gốc, nếu không có thì ghi là derived. → Greg Young, CQRS Documents 2010 (medium); không gán cho Udi Dahan
- **Phụ thuộc**: không.
- **Sau chương này người đọc làm được**: phân loại đúng một message là event hay command trong thiết kế; chỉ ra hệ thống đang cần nghĩa nào của "event-driven"; từ chối EDA khi nó không đáng.
- **Độ dài ước lượng**: ~2.000 từ.

### Chương 2 — Bounded Context, Context Map và sự kiện ở biên
- **File**: `02-bounded-context-and-events.md`
- **Luận điểm**: Ranh giới bounded context quyết định hình dạng sự kiện, chứ không ngược lại. Phải vẽ context map trước khi thiết kế event, nếu không event sẽ trở thành kênh rò rỉ mô hình giữa các team.
- **Câu hỏi trung tâm**: Ranh giới bounded context đặt ở đâu, và quan hệ giữa các context (upstream/downstream, quyền lực giữa các team) quyết định hình dạng sự kiện trao đổi ra sao?
- **Scope**:
  - Ubiquitous language và tính cục bộ của nghĩa: "Order" ở Ordering khác "Order" ở Kitchen và Dispatch.
  - Subdomain (core / supporting / generic) và mức đầu tư mô hình hoá tương ứng.
  - Bounded context khác microservice khác module: quan hệ 1-n, n-1.
  - Các pattern của context map (Partnership, Shared Kernel, Customer/Supplier, Conformist, Anticorruption Layer, Open Host Service, Published Language, Separate Ways) **áp vào giao tiếp bằng event**: ai định nghĩa schema, ai phải dịch.
  - Event như Published Language.
  - Conway's law ở mức ảnh hưởng tới ranh giới.
  - Context map giả thuyết cho *Ăn Liền*.
- **Non-goals**: kỹ thuật *khám phá* ranh giới (ch 3); schema, contract và cơ chế dịch domain → integration event (ch 6); Team Topologies chi tiết (chỉ nhắc).
- **Câu hỏi cần research**:
  - [verified] Danh sách chính thức hiện hành của context map patterns (DDD Crew `context-mapping` repo, *DDD Reference*): có thay đổi tên hay thêm pattern nào sau 2015?
  - [verified] Định nghĩa bounded context của Evans trong *DDD Reference*. → đã đọc PDF (manual-pdf-checks.md)
  - [verified] Cách phân loại core / supporting / generic subdomain (Evans, và Vlad Khononov *Learning DDD* 2021).
- **Phụ thuộc**: ch 1.
- **Sau chương này người đọc làm được**: vẽ context map cho hệ thống của mình và suy ra từ đó context nào sở hữu schema event nào, ở đâu cần ACL.
- **Độ dài ước lượng**: ~2.500 từ.

### Chương 3 — Khám phá domain bằng EventStorming và Event Modeling
- **File**: `03-eventstorming-discovery.md`
- **Luận điểm**: Sự kiện tốt được *khám phá* từ ngôn ngữ của domain expert theo trục thời gian, không suy ra từ schema database. Bỏ qua bước khám phá thì hệ thống gần như chắc chắn phát CRUD events.
- **Câu hỏi trung tâm**: Làm sao tìm ra đúng sự kiện nghiệp vụ và đúng ranh giới từ hiểu biết domain, thay vì đoán từ bảng dữ liệu?
- **Scope**:
  - EventStorming ba cấp: Big Picture → Process Level → Software Design Level. Ký hiệu: event, command, actor, policy, read model, external system, hotspot, aggregate.
  - Pivotal event và swimlane như tín hiệu ranh giới context.
  - Event Modeling (Adam Dymitruk): các pattern cơ bản, khái niệm slice, timeline.
  - So sánh hai kỹ thuật: mục đích, đầu ra, khi nào dùng cái nào.
  - Heuristic chuyển kết quả workshop thành bounded context, aggregate, policy và read model.
  - Chạy một phiên cho *Ăn Liền*: luồng đặt món → giao xong.
  - **Chương này sở hữu khái niệm "policy" ở mức khám phá.**
- **Non-goals**: quy tắc thiết kế aggregate (ch 4); cài đặt policy trong code (ch 5 cho trong context, ch 9 cho xuyên context); facilitation chi tiết (logistics, tâm lý nhóm), chỉ nêu tối thiểu; Domain Storytelling và Example Mapping chỉ nhắc tên trong bảng trade-off.
- **Câu hỏi cần research**:
  - [verified] Tình trạng sách *Introducing EventStorming* (Alberto Brandolini, Leanpub): đã hoàn thành chưa? Tên chính thức của ba cấp.
  - [verified] Bảng màu sticky note "chuẩn" có thống nhất không, hay mỗi nguồn một kiểu?
  - [verified] Event Modeling: năm ra đời, số pattern (3 hay 4: command, view, automation, translation?), tài liệu gốc (eventmodeling.org).
- **Phụ thuộc**: ch 1, ch 2.
- **Sau chương này người đọc làm được**: tự chạy một phiên EventStorming hoặc Event Modeling cho một luồng nghiệp vụ, và đọc ra ứng viên bounded context, aggregate và policy từ kết quả.
- **Độ dài ước lượng**: ~2.500 từ.

### Chương 4 — Aggregate và ranh giới nhất quán
- **File**: `04-aggregate-consistency-boundary.md`
- **Luận điểm**: Aggregate nên nhỏ và chỉ bao những invariant thực sự cần nhất quán tức thì. Phần lớn "quy tắc" mà team tưởng là invariant thực ra là policy, chịu được eventual consistency, nếu hỏi domain expert về độ trễ chấp nhận được.
- **Câu hỏi trung tâm**: Invariant nào bắt buộc nhất quán tức thì trong một transaction, invariant nào chấp nhận eventual consistency, và vẽ ranh giới aggregate theo đó như thế nào?
- **Scope**:
  - Invariant khác business rule khác policy.
  - Bốn quy tắc của Vernon (*Effective Aggregate Design*).
  - Aggregate là đơn vị transaction và concurrency: optimistic locking, version.
  - Hot aggregate và contention (nhà hàng giờ cao điểm).
  - Set-based validation (unique, voucher dùng một lần): unique constraint, reservation pattern, chấp nhận rồi bù trừ.
  - Domain event làm cầu nối giữa các aggregate *trong cùng context*.
  - "Eventual consistency có hạn mức": hỏi domain expert về độ trễ và chi phí sai lệch.
  - Pat Helland, *Life beyond Distributed Transactions*: entity là đơn vị tuyến tính hoá.
  - Chỉ dẫn sang DCB như lựa chọn thay thế (forward reference ch 10).
- **Non-goals**: lưu aggregate bằng event (ch 10); DCB chi tiết (ch 10); điều phối nhiều bước giữa các context (ch 9); Entity / Value Object cơ bản (giả định đã biết); cấu trúc và dispatch domain event (ch 5).
- **Câu hỏi cần research**:
  - [verified] Nội dung chính xác của bốn quy tắc và năm xuất bản bộ bài *Effective Aggregate Design* (Vaughn Vernon).
  - [verified] Năm và phiên bản bài của Pat Helland (CIDR 2007; bản cập nhật ACM Queue 2016?).
  - [verified] Nguồn mô tả "reservation pattern" cho set validation, để không tự đặt tên. → KHÔNG có nguồn chính thống; viết là kỹ thuật cộng đồng (AxonIQ 2020, Dudycz)
- **Phụ thuộc**: ch 2, ch 3.
- **Sau chương này người đọc làm được**: vẽ lại ranh giới aggregate của một mô hình hiện có, tách invariant thật khỏi policy, chọn chiến lược cho set validation và hot aggregate.
- **Độ dài ước lượng**: ~3.500 từ.

### Chương 5 — Thiết kế Domain Event: tên, độ hạt, payload và thời điểm dispatch
- **File**: `05-domain-event-design.md`
- **Luận điểm**: Domain event phải mang *ý định nghiệp vụ* (vì sao thay đổi), không chỉ *kết quả* (cái gì đã đổi). Nó phải được dispatch theo thời điểm commit, không phải lúc gọi method.
- **Câu hỏi trung tâm**: Một domain event tốt có tên gì, độ hạt bao nhiêu, mang dữ liệu gì, và được raise / dispatch trong process ra sao để side effect không chạy sai thời điểm?
- **Scope**:
  - Đặt tên theo ngôn ngữ nghiệp vụ, ở thì quá khứ.
  - Độ hạt: **anti-pattern CRUD events** (`OrderUpdated`) — chương này sở hữu phần giải thích; event mang ý định (`OrderCancelledByCustomer` vs `OrderCancelledByRestaurant`).
  - Payload tối thiểu vs đủ hiểu *trong nội bộ context*.
  - Metadata: eventId, occurredAt vs recordedAt, aggregateId, aggregate version, correlationId, causationId.
  - Raise từ aggregate: collect-then-dispatch vs static publisher.
  - Dispatch in-process trước vs sau commit (Spring `@TransactionalEventListener` và các phase); handler cùng transaction hay transaction riêng.
  - Code Java: records + sealed interface cho event hierarchy.
- **Non-goals**: dịch sang integration event và contract công khai (ch 6); vượt ranh giới process (ch 7–8); versioning (ch 13); lưu event làm nguồn sự thật (ch 10); cách test (ch 14).
- **Câu hỏi cần research**:
  - [verified] Danh sách phase và giá trị mặc định của `@TransactionalEventListener`; hành vi khi không có transaction (`fallbackExecution`).
  - [verified] Hành vi hiện tại của Spring Data `AbstractAggregateRoot` / `@DomainEvents` / `@AfterDomainEventPublication`.
  - [verified] Baseline version cho code ví dụ: Java 21 hay 25 (LTS)? Spring Boot 3.5.x hay 4.x? Có breaking change nào liên quan tới event không?
  - [verified] jMolecules có annotation `@DomainEvent` không, và trạng thái hiện tại.
- **Phụ thuộc**: ch 1, ch 4.
- **Sau chương này người đọc làm được**: review một danh sách event và chỉ ra event nào là CRUD trá hình; thiết kế event hierarchy cho một aggregate; chọn đúng thời điểm dispatch.
- **Độ dài ước lượng**: ~2.500 từ.

### Chương 6 — Integration Event và hợp đồng giữa các context
- **File**: `06-integration-events-contracts.md`
- **Luận điểm**: Không bao giờ nên xuất bản domain event thẳng ra ngoài context. Một lớp dịch sang integration event là cái giá rẻ nhất để giữ quyền thay đổi mô hình nội bộ.
- **Câu hỏi trung tâm**: Sự kiện nào được phép rời khỏi context, dưới hình dạng nào, và ai sở hữu hợp đồng khi có nhiều consumer?
- **Scope**:
  - Domain event (private) vs integration event (public): lý do tách, translation layer.
  - Event Notification vs Event-Carried State Transfer: coupling, dữ liệu thừa, callback storm, cache cũ.
  - Thin vs fat event ở biên.
  - ACL phía consumer.
  - Quy tắc "không đưa PII không cần thiết vào integration event" (chi tiết crypto-shredding ở ch 10).
  - Schema làm contract: chọn format (Avro / Protobuf / JSON Schema) — **chương này sở hữu quyết định chọn format**; schema registry ở mức khái niệm.
  - CloudEvents như envelope chuẩn.
  - AsyncAPI để tài liệu hoá.
  - Consumer-driven contract cho message *ở mức khái niệm và quyền sở hữu*.
  - Thiết kế topic: một topic cho mỗi event type vs một topic cho mỗi aggregate / stream.
- **Non-goals**: tiến hoá schema, upcasting, compatibility mode (ch 13); cách viết contract test (ch 14); cơ chế phát tin cậy (ch 7); ordering và partition key (ch 8); cấu hình broker và registry.
- **Câu hỏi cần research**:
  - [verified] Version hiện hành của CloudEvents spec và danh sách required attributes; Kafka protocol binding.
  - [verified] Version hiện hành của AsyncAPI (3.x?) và thay đổi chính so với 2.x.
  - [verified] Bài Kleppmann / Confluent "Should you put several event types in the same Kafka topic?" (năm, lập luận) và `TopicRecordNameStrategy`.
  - [verified] Pact message contract trên JVM: còn được duy trì, phiên bản spec (V3/V4)? → còn duy trì; KHÔNG nêu số version (nguồn mâu thuẫn)
  - [verified] Nguồn gốc phân biệt domain event / integration event (Microsoft .NET microservices guide, Vernon?).
- **Phụ thuộc**: ch 2, ch 5.
- **Sau chương này người đọc làm được**: thiết kế lớp dịch ở biên context; chọn Notification hay ECST cho từng luồng có lý do; chọn format và cấu trúc topic.
- **Độ dài ước lượng**: ~3.000 từ.

### Chương 7 — Phát hành sự kiện tin cậy: dual write, Transactional Outbox, CDC
- **File**: `07-reliable-publishing-outbox.md`
- **Luận điểm**: Không có cách nào phát event tin cậy mà không đưa event vào *cùng transaction* với state change, dù qua outbox hay event store. Mọi phương án "ghi DB rồi publish" đều sẽ mất hoặc phát nhầm event khi gặp lỗi thật.
- **Câu hỏi trung tâm**: Khi database và broker là hai hệ thống tách rời, làm sao đảm bảo "state đã đổi" và "event đã phát" không bao giờ lệch nhau?
- **Scope**:
  - Bài toán dual write và các kịch bản hỏng: crash giữa hai lệnh, rollback sau khi đã publish.
  - Transactional outbox: thiết kế bảng; polling publisher vs log-tailing CDC (Debezium outbox event router).
  - Ordering trong outbox: global order, gap khi dùng sequence trong transaction đồng thời.
  - Dọn outbox; listen-to-yourself.
  - Spring Modulith Event Publication Registry như outbox dạng library.
  - Kafka transactions / EOS: phạm vi thực (read-process-write trong Kafka) và giới hạn khi có DB ngoài.
  - Producer at-least-once nghĩa là trách nhiệm dedup chuyển sang consumer (handoff sang ch 8).
  - Event store như outbox tự nhiên: một đoạn ngắn, link ch 10.
- **Non-goals**: phía consumer (ch 8); vận hành Debezium / Kafka Connect (HA, tuning, replication slot ops) — ngoài bộ; broker internals; dispatch in-process (ch 5).
- **Câu hỏi cần research**:
  - [verified] Version hiện hành của Debezium và tên config keys của outbox event router SMT (`table.field.event.id`, `route.by.field`, ...).
  - [verified] Trạng thái các KIP liên quan EOS trong Kafka 4.x: KIP-98, KIP-447, KIP-890, KIP-939 (two-phase commit với hệ ngoài).
  - [verified] Spring Modulith Event Publication Registry: version, config keys (`spring.modulith.events.*`), khả năng externalize sang Kafka, hành vi retry khi restart.
  - [verified] Vấn đề "commit order khác sequence order" trong PostgreSQL khi polling outbox theo id tăng dần: nguồn mô tả và cách xử lý chuẩn.
  - [verified] Rủi ro replication slot giữ WAL khi CDC dừng: tên config giới hạn (`max_slot_wal_keep_size`), version PostgreSQL áp dụng.
- **Phụ thuộc**: ch 5, ch 6.
- **Sau chương này người đọc làm được**: chọn và cài outbox (polling vs CDC vs library) cho service của mình, biết rõ guarantee nhận được và những gì vẫn phải làm ở consumer.
- **Độ dài ước lượng**: ~3.000 từ.

### Chương 8 — Phía consumer: idempotency, ordering, retry và DLQ
- **File**: `08-consumer-idempotency-ordering.md`
- **Luận điểm**: Ở mức nghiệp vụ không tồn tại exactly-once delivery giữa các hệ thống. Tính đúng đắn đến từ consumer idempotent cộng với ordering theo key, và đó là trách nhiệm thiết kế, không phải cấu hình broker.
- **Câu hỏi trung tâm**: Với at-least-once delivery, làm sao consumer vẫn xử lý đúng khi message bị trùng, đến sai thứ tự hoặc liên tục lỗi?
- **Scope**:
  - Delivery semantics (at-most / at-least / effectively-once).
  - Idempotent consumer: idempotency tự nhiên, bảng dedup / inbox, kiểm tra theo version.
  - **Ordering (chương này sở hữu)**: partition key = aggregate id, ordering theo key vs toàn cục, khi nào sai thứ tự là vô hại.
  - Xử lý out-of-order: version check, buffering, last-writer-wins, update có tính giao hoán.
  - Retry ngay vs trễ, backoff, retry topic; poison message, DLQ, replay từ DLQ.
  - Competing consumers và ảnh hưởng tới ordering; rebalance.
  - Consumer lag làm tín hiệu; autoscale theo lag ở mức quyết định (điểm giao với hạ tầng).
  - Side effect không idempotent (email, cổng thanh toán): idempotency key với bên thứ ba.
- **Non-goals**: cấu hình client / broker chi tiết (prefetch, `max.poll.records`, ack mode tuning) → ngoài bộ / `rabbitmq-deep-dive`; điều phối nhiều bước (ch 9); rebuild projection (ch 11); thiết kế topic (ch 6).
- **Câu hỏi cần research**:
  - [verified] Default partitioner hiện tại của Kafka producer khi có key (murmur2?) và khi không có key (sticky / built-in partitioner, KIP-480 / KIP-794).
  - [verified] KIP-848 (consumer rebalance protocol mới): GA ở version nào, ảnh hưởng tới xử lý in-flight khi rebalance.
  - [verified] KIP-932 (share groups / queues for Kafka): trạng thái hiện tại, ảnh hưởng tới lựa chọn competing consumer vs ordering.
  - [verified] Spring Kafka `@RetryableTopic`: naming mặc định của retry / DLT topic, có giữ ordering không.
  - [verified] RabbitMQ Single Active Consumer và consistent hash exchange cho ordering theo key (để đối chiếu, link sang `rabbitmq-deep-dive`).
  - [verified] KEDA Kafka scaler: tên scaler, metric lag.
- **Phụ thuộc**: ch 7.
- **Sau chương này người đọc làm được**: thiết kế consumer chịu được trùng, sai thứ tự và lỗi kéo dài; chọn partition key; viết chiến lược retry / DLQ có lý do.
- **Độ dài ước lượng**: ~3.500 từ.

### Chương 9 — Quy trình nghiệp vụ dài: Saga, Process Manager, choreography vs orchestration
- **File**: `09-saga-process-manager.md`
- **Luận điểm** *(opinion, chương sẽ biện luận)*: Choreography hợp với luồng ngắn, ít bước. Khi luồng có nhiều bước có bù trừ hoặc có deadline nghiệp vụ, cần một process manager giữ trạng thái tường minh. Nếu không, trạng thái quy trình chỉ tồn tại ngầm trong log của nhiều service và không ai trả lời được câu "đơn này đang ở đâu".
- **Câu hỏi trung tâm**: Khi một nghiệp vụ kéo dài qua nhiều context mà không có distributed transaction, ai giữ trạng thái quy trình, ai quyết định bước tiếp theo, và thất bại được bù trừ thế nào?
- **Scope**:
  - Saga theo nghĩa gốc (Garcia-Molina & Salem) và cách dùng hiện nay.
  - Choreography vs orchestration: coupling, khả năng quan sát, chi phí thay đổi luồng.
  - Process manager (Hohpe & Woolf) như state machine được lưu trữ.
  - Compensating action vs rollback; pivot transaction; bước retriable vs compensatable.
  - Thiếu isolation và các countermeasure (semantic lock, ...).
  - **Deadline / timeout nghiệp vụ (chương này sở hữu)**: nhà hàng không xác nhận trong N phút.
  - Workflow engine (Temporal, Camunda) như một lựa chọn: khi nào đáng.
  - Luồng đặt món → thanh toán → bếp → giao của *Ăn Liền*.
  - **Chương này sở hữu cài đặt policy xuyên context.**
- **Non-goals**: cơ chế outbox / consumer (ch 7–8); 2PC / XA chi tiết, chỉ nêu lý do loại; vận hành workflow engine; so sánh sâu giữa các workflow engine (phụ lục C); test saga (ch 14).
- **Câu hỏi cần research**:
  - [verified] Trích dẫn chính xác: Garcia-Molina & Salem, "Sagas", SIGMOD 1987.
  - [verified] Danh sách countermeasures và thuật ngữ pivot / retriable / compensatable trong *Microservices Patterns* (Chris Richardson, 2018).
  - [verified] Định nghĩa Process Manager trong *Enterprise Integration Patterns* (2003).
  - [verified] Trạng thái license của Camunda 8 (thay đổi 2024–2025?) và Temporal Java SDK, vì ảnh hưởng tới khuyến nghị.
- **Phụ thuộc**: ch 4, ch 7, ch 8.
- **Sau chương này người đọc làm được**: chọn choreography hay orchestration cho một luồng cụ thể có lý do; thiết kế bước bù trừ và deadline; quyết định khi nào cần workflow engine.
- **Độ dài ước lượng**: ~3.500 từ.

### Chương 10 — Event Sourcing: sự kiện làm nguồn sự thật
- **File**: `10-event-sourcing.md`
- **Luận điểm**: Event Sourcing là lựa chọn *lưu trữ* cho từng aggregate hoặc context có nhu cầu audit và temporal query thật, không phải kiến trúc cho toàn hệ thống. Áp dụng mặc định sẽ biến versioning và GDPR thành chi phí vĩnh viễn.
- **Câu hỏi trung tâm**: Khi nào lưu trạng thái dưới dạng chuỗi sự kiện đáng chi phí, và cần những cơ chế gì để nó chạy ổn định ở production?
- **Scope**:
  - ES không phải EDA: ES là quyết định persistence nội bộ.
  - Mô hình event store: stream, append-only, expected version, optimistic concurrency.
  - Rehydrate (fold / apply); snapshot (khi nào cần, chiến lược).
  - Thiết kế stream: stream per aggregate, stream dài, "closing the books".
  - **Dynamic Consistency Boundary (DCB) — chương này sở hữu**: bài toán nó giải, so sánh với aggregate-centric stream.
  - **GDPR / right to erasure — chương này sở hữu**: crypto-shredding, tách PII.
  - Event store tự làm trên PostgreSQL vs store chuyên dụng: cơ chế, không review vendor.
  - Event store như outbox tự nhiên.
  - Khi nào KHÔNG nên dùng ES.
- **Non-goals**: thiết kế read model / projection (ch 11); upcasting / versioning (ch 13); review từng vendor (phụ lục C); event store internals của từng sản phẩm.
- **Câu hỏi cần research**:
  - [verified] DCB: người đề xuất (Sara Pellegrini? Bastian Waidelich?), năm, trạng thái spec (dcb.events), event store / framework hỗ trợ (Axon Framework 5? EventSourcingDB? khác?).
  - [verified] EventStoreDB đổi tên thành KurrentDB: năm, thay đổi license.
  - [verified] Axon Framework 5: trạng thái phát hành.
  - [verified] Nội dung GDPR Article 17 và cách các nguồn uy tín đánh giá crypto-shredding (đủ để coi là "erasure"?).
  - [verified] Bài toán global ordering khi dùng PostgreSQL làm event store (sequence vs commit order): giải pháp của Marten / các implementation phổ biến.
  - [unverified] Nguồn "closing the books" pattern (Greg Young? Mathias Verraes?). → không gán tác giả; nói "mượn từ kế toán"
- **Phụ thuộc**: ch 4, ch 5.
- **Sau chương này người đọc làm được**: quyết định có dùng ES cho một context cụ thể không, có lý do; thiết kế stream, snapshot và chiến lược xoá PII nếu dùng.
- **Độ dài ước lượng**: ~3.500 từ.

### Chương 11 — CQRS và Read Model
- **File**: `11-cqrs-read-models.md`
- **Luận điểm**: CQRS là quyết định về *mô hình* (tách mô hình ghi khỏi mô hình đọc), không bắt buộc ES hay database riêng. Eventual consistency của read model là bài toán UX phải được thiết kế, không thể giấu đi.
- **Câu hỏi trung tâm**: Tách mô hình ghi và đọc giải quyết bài toán gì, và cái giá eventual consistency ở phía người dùng được trả thế nào?
- **Scope**:
  - CQRS không cần ES.
  - Các mức tách: cùng DB khác model → schema riêng → store riêng.
  - **Projection (khái niệm chung — chương này sở hữu)**: sync vs async, checkpoint, projection idempotent.
  - Rebuild / replay, blue-green projection.
  - Read-your-own-writes và chiến lược UI: optimistic UI, trả version cho client, chờ theo version.
  - Read model tổng hợp từ nhiều context bằng ECST.
  - Khi nào CQRS là over-engineering.
- **Non-goals**: event store internals (ch 10); stream processor làm projection engine (ch 12); search engine / Elasticsearch tooling; cơ chế idempotent consumer tổng quát (ch 8, chương này chỉ áp dụng).
- **Câu hỏi cần research**:
  - [verified] Nguồn gốc thuật ngữ CQRS (Greg Young ~2010, tài liệu "CQRS Documents") và quan hệ với CQS (Bertrand Meyer).
  - [verified] Bài bliki CQRS của Fowler (2011) và cảnh báo "most systems don't need it".
- **Phụ thuộc**: ch 5, ch 8, ch 10 (phụ thuộc mềm: CQRS không cần ES, nhưng phần rebuild dùng khái niệm stream).
- **Sau chương này người đọc làm được**: quyết định mức tách read/write phù hợp; thiết kế projection rebuild được; xử lý read-your-own-writes ở UI.
- **Độ dài ước lượng**: ~2.500 từ.

### Chương 12 — Stream processing gặp domain: từ luồng thô đến domain event
- **File**: `12-stream-processing-domain.md`
- **Luận điểm**: Domain event và telemetry / fact stream là hai loại dữ liệu khác nhau. Stream processor là nơi đúng để *phát hiện* sự kiện nghiệp vụ từ luồng thô, nhưng *quyết định* nghiệp vụ vẫn thuộc về aggregate.
- **Câu hỏi trung tâm**: Khi nguồn sự kiện là luồng khối lượng lớn (GPS, click, sensor), làm sao biến nó thành domain event có nghĩa nghiệp vụ, và khi nào nên dùng stream processor thay cho consumer thường?
- **Scope**:
  - Domain event vs telemetry / fact stream: tần suất, ngữ nghĩa, vòng đời.
  - Derived event: phát hiện `CourierArrivedAtRestaurant` từ luồng GPS.
  - Stateful processing, windowing, event-time vs processing-time, watermark, late event — ở mức đủ để ra quyết định.
  - Stream–table duality.
  - **Kafka Streams / Flink làm projection engine hoặc ECST materializer (chương này sở hữu)**.
  - Ranh giới: logic domain đặt trong stream processor hay trong aggregate.
  - Trade-off vận hành của stateful stream processing so với consumer + DB.
- **Non-goals**: tuning / vận hành Flink, Kafka Streams (state store, checkpoint config); CEP engine chi tiết; analytics / data warehouse; deadline nghiệp vụ (ch 9); khái niệm projection chung (ch 11).
- **Câu hỏi cần research**:
  - [verified] Version hiện hành của Kafka Streams và Apache Flink (Flink 2.x?), thay đổi lớn ảnh hưởng tới lựa chọn.
  - [verified] Kafka Streams exactly-once v2 (KIP-447): phạm vi guarantee.
  - [verified] Nguồn kinh điển cho stream–table duality (Kleppmann *DDIA*, Confluent / Jay Kreps "The Log").
  - [verified] Định nghĩa watermark trong Flink docs hiện hành.
- **Phụ thuộc**: ch 6, ch 8, ch 11.
- **Sau chương này người đọc làm được**: quyết định một luồng dữ liệu nên đi qua stream processor hay consumer thường; thiết kế điểm chuyển từ telemetry sang domain event.
- **Độ dài ước lượng**: ~2.500 từ.

### Chương 13 — Versioning và tiến hoá schema sự kiện
- **File**: `13-event-versioning.md`
- **Luận điểm**: Tương thích về schema không có nghĩa là tương thích về ngữ nghĩa. Versioning an toàn đòi hỏi quy tắc về ý nghĩa và thứ tự deploy, không chỉ compatibility check của registry.
- **Câu hỏi trung tâm**: Làm sao thay đổi hình dạng sự kiện khi đã có hàng triệu event được lưu và hàng chục consumer đang đọc chúng?
- **Scope**:
  - Phân loại thay đổi: thêm field, đổi nghĩa, tách / gộp event, đổi tên.
  - Compatibility backward / forward / full / transitive và hệ quả cho thứ tự deploy producer / consumer.
  - Tolerant reader, weak schema.
  - Versioned event type; upcasting khi đọc; copy-and-transform migration cho event store.
  - Thay đổi ngữ nghĩa là breaking change dù schema vẫn compatible.
  - Deprecation và sunset integration event.
  - Khác biệt giữa versioning private event (ES) và public event (integration).
- **Non-goals**: chọn format serialization (ch 6); vận hành schema registry; contract test (ch 14).
- **Câu hỏi cần research**:
  - [verified] Greg Young, *Versioning in an Event Sourced System* (Leanpub): năm, các kỹ thuật chính.
  - [verified] Danh sách chính xác compatibility types của Confluent Schema Registry và giá trị mặc định.
  - [verified] Quy tắc thêm / xoá / đổi field cho Avro và Protobuf (reserved field, default value). → mức tổng quát qua Confluent docs; chi tiết là kiến thức nền
  - [verified] Nguồn "tolerant reader" (Fowler bliki, Postel's law).
- **Phụ thuộc**: ch 6, ch 10.
- **Sau chương này người đọc làm được**: phân loại một thay đổi là breaking hay không (cả schema lẫn ngữ nghĩa); lập kế hoạch deploy an toàn; chọn upcast hay migrate.
- **Độ dài ước lượng**: ~3.000 từ.

### Chương 14 — Kiểm thử và quan sát hệ thống hướng sự kiện
- **File**: `14-testing-observability.md`
- **Luận điểm**: Một hệ thống event-driven không quan sát được nếu correlation / causation id và trace context không nằm trong contract của sự kiện ngay từ đầu. Thêm vào sau gần như không khả thi vì phải sửa mọi producer và consumer cùng lúc.
- **Câu hỏi trung tâm**: Làm sao biết hệ thống event-driven đang đúng, cả khi test trước deploy lẫn khi chạy production với luồng nghiệp vụ trải qua nhiều consumer bất đồng bộ?
- **Scope**:
  - Test aggregate kiểu Given-When-Then (event vào → command → event ra hoặc lỗi).
  - Test projection; test process manager với đồng hồ giả lập.
  - **Cách viết contract test cho message (chương này sở hữu)**.
  - Integration test với broker thật (Testcontainers) và assertion bất đồng bộ (Awaitility).
  - Observability: correlation / causation id, propagate trace context qua header (W3C `traceparent`, OpenTelemetry messaging semantic conventions).
  - Metric nghiệp vụ (đơn kẹt ở một trạng thái, tỉ lệ saga timeout) vs metric kỹ thuật (consumer lag, DLQ size, outbox backlog).
  - Event catalog: trả lời "event này ai phát, ai nghe".
- **Non-goals**: hạ tầng logging / metrics chung (ELK, Prometheus setup); load test; chaos engineering chi tiết; định nghĩa metadata event (ch 5, chương này chỉ dùng).
- **Câu hỏi cần research**:
  - [verified] Trạng thái ổn định của OpenTelemetry messaging semantic conventions và tên attribute hiện hành.
  - [verified] W3C Trace Context: version của spec, header names.
  - [verified] Testcontainers Kafka module và Spring Boot `@ServiceConnection`: version hỗ trợ.
  - [verified] Công cụ EventCatalog: trạng thái, license.
  - [verified] Spring Kafka / Micrometer observation có tự propagate trace qua record header không, cần bật config gì.
- **Phụ thuộc**: ch 5, ch 8, ch 9, ch 11.
- **Sau chương này người đọc làm được**: viết bộ test nhiều tầng cho một context event-driven; thiết lập trace xuyên async và dashboard phát hiện quy trình bị kẹt.
- **Độ dài ước lượng**: ~3.000 từ.

### Chương 15 — Áp dụng vào hệ thống thật: lộ trình, anti-pattern và khung quyết định
- **File**: `15-adoption-antipatterns.md`
- **Luận điểm**: Lộ trình an toàn nhất là modular monolith với in-process domain event trước, tách context thành service sau. Đi thẳng vào microservices + broker gần như chắc chắn cho ra distributed monolith.
- **Câu hỏi trung tâm**: Từ một hệ thống CRUD / monolith đang chạy, đưa event-driven DDD vào theo lộ trình nào, và nhận diện sớm những anti-pattern nào trước khi chúng thành nợ kiến trúc?
- **Scope**:
  - Lộ trình: modular monolith + in-process event → tách context (strangler fig) → bắt event ở biên khi tách service.
  - Spring Modulith như công cụ cho giai đoạn modular monolith.
  - **Anti-pattern xuyên chương (chương này sở hữu)**: passive-aggressive event (command đội lốt event), event soup / pinball architecture, distributed monolith qua event, shared event library (coupling qua code), request-reply qua broker ở mọi nơi, ES khắp nơi, dùng event cho dữ liệu cần nhất quán mạnh.
  - Anti-pattern riêng của từng chương **chỉ liệt kê và link**, không giải thích lại.
  - Khung quyết định tổng hợp (decision tree) từ ch 1–14.
  - Nhìn lại *Ăn Liền* end-to-end.
- **Non-goals**: quản trị thay đổi tổ chức; chi phí cloud; giải thích lại nội dung các chương trước (chỉ tham chiếu); tiêu chí "khi nào không nên dùng EDA" (ch 1).
- **Câu hỏi cần research**:
  - [verified] Nguồn của thuật ngữ "passive-aggressive events" (Fowler, khoảng 2017?).
  - [unverified] Nguồn của "pinball machine architecture" / "event soup". → pinball: Ruecker phổ biến, ghi công Ford/Calcado; "event soup" là thuật ngữ không chính thức, không gán nguồn
  - [verified] Bài Strangler Fig Application của Fowler (2004, có bản cập nhật?).
  - [verified] Spring Modulith: verify khả năng kiểm tra ranh giới module, tài liệu hoá event.
- **Phụ thuộc**: ch 1–14.
- **Sau chương này người đọc làm được**: lập lộ trình đưa event-driven DDD vào hệ thống hiện tại; review một thiết kế và gọi tên anti-pattern kèm hướng sửa.
- **Độ dài ước lượng**: ~3.000 từ.

---

### Phụ lục C — Bản đồ công cụ trên JVM
- **File**: `appendix-c-tooling-landscape.md` (phụ lục, không theo skeleton 7 mục; vẫn bắt buộc có bảng so sánh và ngày truy cập)
- **Câu hỏi trung tâm**: Với từng nhu cầu (event store, outbox / CDC, workflow / saga, schema registry, framework DDD), JVM có những lựa chọn nào, và tiêu chí chọn là gì?
- **Scope**: bảng so sánh theo nhóm, gồm license, mô hình vận hành (self-host / managed), độ trưởng thành, mức lock-in và các trường hợp không nên chọn:
  - Event store: KurrentDB, Axon Server, EventSourcingDB, PostgreSQL tự làm, ...
  - Outbox / CDC: Debezium, Spring Modulith, tự viết.
  - Workflow: Temporal, Camunda 8, ...
  - Schema registry: Confluent, Apicurio.
  - Framework: Axon Framework, Spring Modulith, jMolecules, Eventuate.
- **Non-goals**: hướng dẫn cài đặt; benchmark; hệ sinh thái ngoài JVM (chỉ nhắc Marten như tham chiếu khái niệm); khuyến nghị một vendor duy nhất.
- **Câu hỏi cần research**: [verified] **gần như toàn bộ**: version, license, trạng thái duy trì của từng công cụ tại 2026-10. Đây là phần dễ lỗi thời nhất, mọi dòng phải có ngày truy cập. → tooling-antipatterns.md; KHÔNG in ngày phát hành, chỉ version "tính đến 10/2026"
- **Phụ thuộc**: ch 6, 7, 9, 10.
- **Độ dài ước lượng**: ~2.500 từ.

### Phụ lục A — Thuật ngữ · Phụ lục B — Nguồn tham khảo
- Sinh ở phase 3 / 7 theo template.

## Đường đọc dự kiến (chốt ở phase 7)

- **Tuyến tính (lần đầu)**: 0 → 1 → 15.
- **Đang thiết kế service mới**: 1 → 2 → 4 → 5 → 6 → 7 → 8.
- **Đang có sự cố production** (mất event, trùng, sai thứ tự, saga kẹt): 7 → 8 → 9 → 14.
- **Cân nhắc Event Sourcing / CQRS**: 1 → 4 → 10 → 11 → 13.

## Phán quyết tranh chấp scope

Tiêu chí mặc định: nội dung thuộc về giai đoạn vòng đời sự kiện nơi quyết định phát sinh.

| Nội dung | Ứng viên | Thuộc về | Lý do |
|---|---|---|---|
| Tiêu chí "khi nào không nên dùng EDA" | 1, 15 | 1 | Là quyết định cấp khái niệm, đứng trước mọi lựa chọn; ch 15 chỉ link |
| Policy ("whenever X then Y") | 3, 5, 9 | 3 khám phá · 5 handler trong context · 9 xuyên context | Ba quyết định khác nhau tại ba giai đoạn |
| Anti-pattern CRUD events | 5, 15 | 5 | Phát sinh khi đặt tên / chọn độ hạt; ch 15 chỉ link |
| Anti-pattern xuyên chương (passive-aggressive, event soup, distributed monolith) | 15, nhiều | 15 | Không gắn với một giai đoạn duy nhất |
| DCB | 4, 10 | 10 | DCB đòi event store truy vấn theo tag, chỉ có nghĩa trong bối cảnh ES; ch 4 forward reference |
| Event store làm outbox tự nhiên | 7, 10 | 10 | ch 7 chỉ một đoạn + link |
| Dispatch in-process (`@TransactionalEventListener`) | 5, 7 | 5 | ch 7 bắt đầu từ ranh giới process |
| PII trong event, crypto-shredding | 6, 10 | 10 | Cơ chế xoá chỉ thành vấn đề khi event là nguồn sự thật; ch 6 chỉ nêu quy tắc tối thiểu hoá PII + link |
| Chọn format serialization | 6, 13 | 6 | Quyết định khi định nghĩa contract; ch 13 chỉ dùng |
| Consumer-driven contract | 6, 14 | 6 khái niệm và quyền sở hữu · 14 cách viết test | |
| Ordering, partition key | 6, 8 | 8 | Ordering là guarantee phía consumer; ch 6 chỉ chọn granularity topic |
| Deadline / timeout nghiệp vụ | 9, 12 | 9 | ch 12 chỉ nói event-time window, không phải deadline nghiệp vụ |
| Projection (khái niệm) vs projection bằng stream processor | 11, 12 | 11 khái niệm · 12 engine | |
| Metadata correlation / causation id | 5, 14 | 5 định nghĩa · 14 dùng để quan sát | |
| AsyncAPI / event catalog | 6, 14 | 6 tài liệu hoá contract · 14 truy vết runtime | |
| So sánh vendor | các chương, phụ lục C | Phụ lục C | Chương chỉ nêu tên công cụ trong bảng trade-off |
| Autoscale consumer theo lag | 8, 15 | 8 | Điểm giao duy nhất với hạ tầng microservices |

## Self-check phase 1

1. **Overlap**: 5/6, 7/10, 10/11, 11/12 và 6/13 có rủi ro trùng; đã khoá ranh giới bằng bảng phân xử ở trên. Không có hai chương chung câu hỏi trung tâm.
2. **Gap**: đi 1 → 15 không thấy bước nhảy. Chỗ có thể hụt là *security / authorization của consumer* (ai được nghe topic nào), hiện không có chỗ. Ghi nhận như ứng viên bổ sung nếu người dùng muốn.
3. **Thứ tự phụ thuộc**: hai forward reference có chủ ý: ch 4 → ch 10 (DCB) và ch 7 → ch 10 (event store làm outbox). Ch 1 tham chiếu tới nhiều chương vì nó là bản đồ.
4. **Cân bằng**: dài nhất 3.500 / ngắn nhất 2.000 = 1,75×, dưới ngưỡng 3×.
5. **"So what"**: mỗi chương có mục "Sau chương này người đọc làm được".

## Chương kém chắc chắn nhất (đưa ra khi trình outline)

- **Ch 12 (stream processing)**: thêm vì người dùng không loại. Phương án khác: gộp thành một mục trong ch 11, hoặc đẩy ra phụ lục.
- **Ch 5 / ch 6 tách đôi**: phương án khác là gộp thành một chương "Thiết kế sự kiện" ~5.000 từ, nhưng sẽ phá cân bằng và trộn hai quyết định khác chủ (nội bộ context vs hợp đồng công khai).
- **Ch 3 (EventStorming / Event Modeling)**: nếu người dùng chỉ cần chiều sâu kỹ thuật, có thể rút thành một mục trong ch 2.
- **Vị trí DCB**: ở ch 10 hay tách thành chương riêng (`10a`), vì đây là chủ đề mới và đang tranh luận về việc thay thế aggregate.
- **Phụ lục C**: dễ lỗi thời nhất. Phương án khác là bỏ phụ lục, chỉ nêu công cụ trong bảng trade-off từng chương.

## Bổ sung sau research và synthesis (phase 2–3, 2026-10-08)

Outline **không đổi** về số chương và thứ tự. Các điều chỉnh nhỏ, do research mang lại:

- Baseline code: Java 25 LTS + Spring Boot 4.1.x + Spring Modulith 2.1.x. Code chỉ dùng tính năng có từ Java 17.
- Ch 7: KIP-939 (Kafka tham gia 2PC với hệ ngoài) đã có từ 4.1. Không được viết "Kafka không thể tham gia 2PC"; thay vào đó viết "có nhưng mới, ít framework hỗ trợ, không thay outbox cho ứng dụng Spring điển hình".
- Ch 7: thêm phương án polling outbox an toàn bằng `xid8` + `pg_snapshot_xmin` bên cạnh CDC.
- Ch 8: share groups (KIP-932) production-ready từ Kafka 4.2. Nêu như lựa chọn competing consumer *không* giữ thứ tự theo key; `@RetryableTopic` làm mất ordering.
- Ch 9: Camunda 8 cần license cho production self-managed từ 8.6; Temporal Server MIT, Java SDK Apache-2.0.
- Ch 10: DCB trình bày như hướng mới nổi (spec cộng đồng dcb.events, chưa phải chuẩn); KurrentDB là source-available; crypto-shredding *không* được cơ quan quản lý xác nhận, đi cặp với Forgettable Payloads.
- Ch 12: Flink 2.x (bỏ DataSet API); DDIA bản 2 (2026).
- Ch 14: OTel messaging semconv vẫn ở trạng thái Development; Spring Kafka observation tắt mặc định.
- Ch 15 / Phụ lục C: không in ngày phát hành, chỉ ghi version "tính đến 10/2026"; thêm cột license.

## Phán quyết tranh chấp scope bổ sung (phase 3)

| Nội dung | Ứng viên | Thuộc về | Lý do |
|---|---|---|---|
| Bài toán sequence vs commit order trên PostgreSQL | 7, 10 | 7 (cơ chế, cách sửa bằng xid8) · 10 chỉ nêu Marten high water mark + link | Gặp lần đầu ở outbox; ch 10 dùng lại |
| Kafka EOS / transactions | 7, 12 | 7 (phạm vi guarantee) · 12 chỉ nêu `processing.guarantee` của Kafka Streams | Quyết định "EOS có thay outbox được không" phát sinh ở ch 7 |
| KIP-939 (2PC) | 7, 9 | 7 | Là phương án thay dual write; ch 9 chỉ nhắc khi loại 2PC |
| Share groups (KIP-932) | 8, 12 | 8 | Là lựa chọn competing consumer |
| Snapshot vs closing the books | 10 | 10 | Cùng bài toán stream dài |
| Reservation pattern | 4, 9 | 4 | Là chiến lược set validation; ch 9 link nếu cần bù trừ |
| Spring Modulith như outbox | 7, 15 | 7 (cơ chế registry) · 15 (dùng cho modular monolith) | |
| Licence của công cụ | các chương, C | C | Chương chỉ nêu khi nó đổi khuyến nghị (Camunda ở ch 9) |

## Concept map (dùng cho 00-overview §0.2)

```mermaid
flowchart LR
  UL[ubiquitous language] -->|part-of| BC[bounded context]
  BC -->|part-of| CM[context map]
  ES_W[EventStorming / Event Modeling] -->|discovers| BC
  ES_W -->|discovers| DE[domain event]
  AGG[aggregate] -->|emits| DE
  INV[invariant] -->|defines| AGG
  DE -->|translated into| IE[integration event]
  IE -->|crosses| CM
  DE -->|persisted by| OUT[transactional outbox]
  OUT -->|delivers at-least-once| CON[idempotent consumer]
  CON -->|feeds| PM[saga / process manager]
  CON -->|feeds| PRJ[projection / read model]
  DE -->|source of truth in| EVS[Event Sourcing]
  EVS -->|feeds| PRJ
  STR[stream processing] -->|derives| DE
  IE -->|evolves via| VER[versioning]
  EVS -->|evolves via| VER

  AGG <-.trade-off: size vs contention.-> PM
  IE <-.trade-off: ECST coupling vs Notification callbacks.-> CON
  EVS <-.trade-off: audit vs versioning/GDPR cost.-> VER
  PRJ <-.trade-off: read scaling vs staleness.-> CON
```

Các cạnh trade-off (nét đứt) là khung cho các mục N.4:
- Aggregate nhỏ ↔ nhiều phối hợp eventual (ch 4, 9).
- ECST ↔ Event Notification (ch 6).
- Polling ↔ CDC (ch 7).
- Ordering ↔ parallelism (ch 8).
- Choreography ↔ orchestration (ch 9).
- ES audit ↔ chi phí versioning/GDPR (ch 10, 13).
- Read scaling ↔ staleness (ch 11).
- Stateful stream ↔ consumer + DB (ch 12).

## Exit check phase 3
- Glossary: 60 thuật ngữ, gồm mọi thuật ngữ trong scope các chương.
- Mỗi chương có đúng một luận điểm (mục "Luận điểm").
- Mọi tranh chấp đã có phán quyết (hai bảng).
- Concept map đã vẽ.

## Forward promises (phase 4) — phase 6 kiểm tra
- Ch 1 → ch 5, 6, 7, 9, 10, 11, 13, 14, 15 (bản đồ): đã viết.
- Ch 4 → ch 10 (DCB): có ở 10.2.5.
- Ch 7 → ch 10 (event store là outbox tự nhiên; high water mark): có ở 10.2.3–10.2.4.
- Ch 6 → ch 10 (PII/xoá dữ liệu): có ở 10.2.6.
- Ch 5, 9 → ch 15 (anti-pattern CRUD, pinball): có ở 15.2.2–15.2.3.
- Ch 8, 2 → bộ `rabbitmq-deep-dive` (link ngoài bộ, chỉ kiểm tra file tồn tại).
- Ch 9 → phụ lục C.

## Điều chỉnh scope sau review (phase 5)
- Ch 7: "listen-to-yourself" chuyển thành non-goal của chương (không đổi quyết định outbox/CDC).
- Ch 12: thêm 12.2.5 "Stream processor làm read model" (scope đã có trong plan, trước đó thiếu).
- Ch 13: thêm 13.2.5 "Phát song song và sunset"; khuyến nghị mode chuyển sang FULL_TRANSITIVE cho integration event có consumer ngoài tầm kiểm soát (đồng bộ ch 15).
