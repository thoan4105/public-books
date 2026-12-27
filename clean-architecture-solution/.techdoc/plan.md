---
title: "Clean Architecture: từ bản chất đến solution architecture"
slug: clean-architecture-solution
output_language: Vietnamese (thuật ngữ kỹ thuật giữ nguyên tiếng Anh)
phase: done
status: final
created: 2026-10-07
---

# Plan — Clean Architecture: từ bản chất đến solution architecture

output_language: vi   # mọi file dưới docs/ viết tiếng Việt, giữ thuật ngữ tiếng Anh (dependency rule, boundary, port, adapter, use case, bounded context…)

## 1. Ràng buộc (user trả lời "ok" → chấp nhận toàn bộ default)

| Ràng buộc | Giá trị |
|---|---|
| Người đọc | Backend engineer 3–6 năm, hướng tới tech lead / solution architect; đã làm Spring Boot layered (controller → service → repository), từng gặp service class phình to |
| Được bỏ qua | SOLID, DI là gì, pattern GoF — link sang `../design-patterns-first-principles/`, không giải thích lại |
| Không được bỏ qua | Dependency Rule ở mức cơ chế (compile-time dependency ngược runtime flow); policy vs detail; boundary có chi phí thật |
| Mục đích | (a) Thấm nhuần: tự suy ra quy tắc từ lực thiết kế, phân biệt Clean/Hexagonal/Onion/BCE và lõi chung; (b) vận dụng cùng nguyên lý ở tầng hệ thống: ranh giới module/service, modular monolith vs microservices, bounded context, tích hợp, dữ liệu, migrate legacy, ADR, fitness function; (c) phụ: ôn phỏng vấn Senior/Architect |
| "Solution architecture" | = áp dụng kiến trúc ở tầng hệ thống. **Không** phải toàn bộ vai trò Solution Architect (pre-sales, stakeholder, ước tính chi phí, TOGAF) |
| Độ sâu | Xuống code: package structure, mapping cost, transaction boundary, enforce bằng ArchUnit/Spring Modulith. Lên hệ thống: context map, kiểu tích hợp, topology triển khai |
| Kích thước | 15 chương + tổng quan + 3 phụ lục, 2000–2800 từ/chương (~36.000 từ, đọc ~3 giờ) |
| Stack | Java 21 + Spring Boot + Spring Modulith + ArchUnit (phiên bản chốt ở phase 2); đối chiếu ngắn với .NET (các clean architecture template); không gắn cloud vendor |
| output_language | Tiếng Việt, giữ thuật ngữ tiếng Anh |

## 2. Giả định Claude tự đặt (user chưa nói, cần biết)

1. **Đề xuất ban đầu ~14 chương, outline thực tế là 15.** Chương 14 (migrate legacy) tách riêng khỏi case study vì strangler fig / branch by abstraction là quyết định có trade-off riêng; nhét vào case study sẽ làm chương đó quá dài. Phương án thay thế: gộp 14 vào 15.
2. **Không dùng "sơ đồ bốn vòng tròn" làm trục.** Các vòng tròn chỉ là *một* cách vẽ Dependency Rule; số vòng không cố định. Trục thật là hướng phụ thuộc và vị trí boundary.
3. **Vertical Slice Architecture và Functional Core / Imperative Shell là đối trọng có mặt trong bộ** (chương 3 và 13), không phải non-goal. Lý do: người "thấm nhuần" phải biết trường phái phản biện mạnh nhất.
4. **Luận điểm từng chương là opinion có chủ đích.** Chương phải lập luận bảo vệ nó; phase 5 được đề xuất sửa nếu research phản bác.
5. **Ví dụ code dùng một domain xuyên suốt**: đặt lịch & thanh toán cho phòng khám (có rule nghiệp vụ thật, có tích hợp ngoài: cổng thanh toán, gửi thông báo), để chương 4–8 và 15 cộng dồn được.
6. **Không tự chạy benchmark.** Chi phí mapping/indirection nói định tính; số liệu phải có nguồn.
7. **Phụ lục C — bảng tra "quy tắc → cách enforce → chương sở hữu"**: dữ liệu lấy từ claim ledger, không phát sinh claim mới.
8. Scaffold bằng `.claude/scripts/init_doc_project.py`; phase 6 dùng `.claude/scripts/check_consistency.py`.

## 3. Chiến lược phân rã

**Lai: layered (01–03) → cơ chế trong một service (04–08) → decision-oriented ở tầng hệ thống (09–14) → capstone (15).**

Lý do:
- "Thấm nhuần" nghĩa là quy tắc phải được *suy ra*. 01–03 dựng nền: kiến trúc tối ưu cho cái gì, Dependency Rule từ cơ chế compile-time, và họ kiến trúc chung một lõi. Đọc tuần tự.
- 04–08 đi theo **những quyết định gặp khi viết một service thật**: use case đặt ở đâu, domain model giàu hay nghèo, ORM có được chạm domain không, transaction mở ở đâu, enforce bằng gì.
- 09–14 là phần "vận dụng mức solution": **mỗi chương một cụm trade-off ở tầng hệ thống**, đọc độc lập được.
- 15 tổng hợp, phụ thuộc toàn bộ.

**Quy tắc phân xử ranh giới (dùng ở phase 3/6):** một khái niệm có "nhà" duy nhất là chương mà *câu hỏi trung tâm* của chương đó là lý do chính khái niệm tồn tại. Chương khác chỉ nhắc tên + link.

## 4. Non-goals toàn bộ

- Kiến trúc frontend / mobile / Android — bộ này chỉ backend
- Pattern GoF và SOLID — link `../design-patterns-first-principles/`
- Nội tại message broker — link `../rabbitmq-deep-dive/`
- Triển khai đầy đủ event sourcing / CQRS (event store, projection) — chỉ bàn như lựa chọn kiến trúc
- DDD tactical chi tiết (thiết kế, sizing aggregate) — chỉ tới mức "cái gì nằm ở lớp entity"
- Hạ tầng: Kubernetes, service mesh, cấu hình API gateway
- TOGAF, framework enterprise architecture, chứng chỉ; vai trò SA ngoài kỹ thuật (pre-sales, stakeholder, ước tính chi phí)

## 5. Scope contract từng chương

### Chương 0 — Tổng quan
- **Luận điểm**: — (chương điều hướng)
- **Central question**: Bộ tài liệu dạy cách nghĩ gì, đọc theo đường nào?
- **Scope**: người đọc; bản đồ khái niệm (lực → dependency rule → boundary ở tầng code → boundary ở tầng hệ thống); đường đọc (tuần tự / đang refactor một service / đang thiết kế hệ thống mới / ôn phỏng vấn); phạm vi & non-goals; quy ước
- **Non-goals**: mọi nội dung kỹ thuật — chỉ điều hướng
- **Needs research**: —
- **Depends on**: tất cả (viết ở phase 7)
- **Estimated length**: ~900 từ

### Chương 1 — Kiến trúc tối ưu cho cái gì: chi phí thay đổi, policy vs detail
- **Luận điểm**: Kiến trúc không phải cấu trúc thư mục mà là quyết định *trì hoãn được cái gì*; kiến trúc tốt giữ detail (DB, framework, UI) ở trạng thái thay được với chi phí thấp.
- **Central question**: Kiến trúc phần mềm thực sự tối ưu đại lượng nào, và vì sao layered "controller-service-repository" thất bại với đại lượng đó?
- **Scope**: chi phí thay đổi theo thời gian; policy vs detail và "mức" (level) của policy; giữ option mở / trì hoãn quyết định; vì sao layered truyền thống làm domain phụ thuộc DB; Screaming Architecture; kiến trúc vs thiết kế (không có ranh giới cứng)
- **Non-goals**: Dependency Rule chi tiết (chương 2); so sánh các họ kiến trúc (chương 3); quality attribute / NFR (chương 13)
- **Needs research**: [verified #4] Martin "Screaming Architecture" — năm, nơi đăng; [verified #6 — giai thoại] đồ thị chi phí thay đổi trong *Clean Architecture* chương 1 — dữ liệu thực nghiệm hay minh họa; [verified #1] năm xuất bản chính xác của *Clean Architecture: A Craftsman's Guide to Software Structure and Design*; [verified #9; 'khó thay đổi' unverified #10] định nghĩa architecture "the important stuff" / "decisions hard to change" — Fowler hay Ralph Johnson, nguồn gốc
- **Depends on**: —
- **Estimated length**: ~2000 từ

### Chương 2 — Dependency Rule từ cơ chế: compile-time, runtime và component principles
- **Luận điểm**: Dependency Rule không phải quy ước vẽ vòng tròn mà là hệ quả trực tiếp của câu hỏi *ai phải recompile/redeploy khi X đổi*; stability metrics biến nó thành thứ đo được.
- **Central question**: Vì sao source-code dependency phải hướng vào policy, làm sao đảo nó ngược chiều runtime flow, và đo mức tuân thủ bằng gì?
- **Scope**: flow of control vs source-code dependency; đảo ngược qua interface do tầng trong sở hữu (ownership của interface); dữ liệu đi qua boundary (DTO đơn giản, không đẩy entity/row ra ngoài); component cohesion (REP, CCP, CRP — ngắn) và component coupling (ADP, SDP, SAP); metric I, A, D; zone of pain / zone of uselessness
- **Non-goals**: DIP ở mức class và DI container (link `design-patterns-first-principles` chương 3); cấu trúc package cụ thể (chương 8); boundary giữa service (chương 9)
- **Needs research**: [verified #27] công thức chính xác I = Ce/(Ca+Ce), A = Na/Nc, D = |A+I−1| và bài gốc (Martin 1994 "OO Design Quality Metrics"?); [unverified #26 nguồn gốc; tên: fact-stable #25] tên đầy đủ REP/CCP/CRP/ADP/SDP/SAP và nơi định nghĩa lần đầu; [verified #31 #32 #33] công cụ đo các metric này cho Java còn được duy trì (JDepend?)
- **Depends on**: chương 1
- **Estimated length**: ~2600 từ

### Chương 3 — Một lõi, nhiều tên: Hexagonal, Onion, Clean, BCE — và trường phái phản biện
- **Luận điểm**: Hexagonal, Onion và Clean là một họ — cùng bất biến "lõi không biết I/O" — nhưng sinh ra từ ý định khác nhau (testability, domain model, use case); hiểu ý định mới chọn đúng chỗ cần chặt chẽ. *(Chỉnh ở phase 3: "một họ, khác ý định" thay cho "giống hệt" — theo research #16–#24.)*
- **Central question**: Các kiến trúc này bất biến ở điểm gì, khác nhau ở điểm gì thực sự ảnh hưởng quyết định thiết kế, và trường phái nào phản biện chúng?
- **Scope**: lịch sử: BCE (Jacobson), Hexagonal / Ports & Adapters (Cockburn) — tính đối xứng driving/driven, Onion (Palermo), Clean (Martin), DCI (nhắc ngắn); bảng bất biến vs khác biệt; hiểu sai phổ biến ("Clean = 4 layer", "hexagon = 6 port"); đối trọng: Vertical Slice Architecture, Functional Core / Imperative Shell — lõi chung và điểm bất đồng thật
- **Non-goals**: cách tổ chức code cho từng kiểu (chương 8); khi nào chọn kiểu nào (chương 13); DDD (chương 5, 10)
- **Needs research**: [verified #16] năm & nơi đăng bài Hexagonal Architecture của Cockburn (2005?) và sách *Hexagonal Architecture Explained* (Cockburn & Garrido de Paz, 2024?) — có định nghĩa lại "port" không; [verified #18] Palermo "The Onion Architecture" — năm (2008?), số phần; [verified #2] blog "The Clean Architecture" của Martin — ngày đăng (2012?); [verified #19] BCE trong *Object-Oriented Software Engineering* (Jacobson, 1992?); [verified #21] Vertical Slice Architecture — Bogard, năm; [verified #22 — talk 2012; năm screencast unverified] "Functional Core, Imperative Shell" — Bernhardt, năm, screencast/talk nào
- **Depends on**: chương 1, 2
- **Estimated length**: ~2600 từ

### Chương 4 — Use case là đơn vị kiến trúc: interactor, port vào/ra, presenter
- **Luận điểm**: Use case — không phải entity hay controller — là đơn vị mà kiến trúc nên "hét lên"; mỗi use case là một ranh giới giao dịch và một ranh giới test.
- **Central question**: Application business rule nằm ở đâu, giao tiếp với thế giới ngoài qua hợp đồng nào, và bao nhiêu hình thức (input port, output port, presenter) là đủ?
- **Scope**: application vs enterprise business rules; interactor; input port / output port; request/response model; presenter & view model — khi nào cần, khi nào trả về trực tiếp là đủ; command/query tách ở mức use case (CQS, không phải CQRS); orchestration vs logic trong use case; use case gọi use case — được không
- **Non-goals**: entity & domain model (chương 5); adapter phía DB/web (chương 6); transaction & lỗi (chương 7); CQRS ở tầng hệ thống (chương 12)
- **Needs research**: [verified #15] Martin dùng khái niệm "use case" theo Jacobson ra sao, dẫn chiếu nào; [verified #34] CQS — Meyer, cuốn nào, năm
- **Depends on**: chương 2, 3
- **Estimated length**: ~2400 từ

### Chương 5 — Entity và domain model: rule nghiệp vụ cốt lõi sống ở đâu
- **Luận điểm**: Lớp entity đáng tồn tại chỉ khi chứa rule nghiệp vụ thật; domain model "anemic" + use case béo vẫn có thể là lựa chọn đúng — miễn là cố ý.
- **Central question**: Rule nào thuộc entity, rule nào thuộc use case, và khi nào rich domain model đáng chi phí của nó?
- **Scope**: enterprise business rules; rich vs anemic — trade-off chứ không phải đạo đức; value object, invariant, domain service ở mức "cái gì nằm ở lớp entity"; domain event trong-process; persistence ignorance và giá phải trả
- **Non-goals**: thiết kế / sizing aggregate (non-goal toàn bộ); bounded context (chương 10); ORM mapping (chương 6); event sourcing (chương 12)
- **Needs research**: [verified #50] Fowler "AnemicDomainModel" — năm, luận điểm; [verified #48] Evans *Domain-Driven Design* — năm; [verified #52 — có rào đón] "persistence ignorance" — nguồn gốc thuật ngữ
- **Depends on**: chương 4
- **Estimated length**: ~2200 từ

### Chương 6 — Adapter và framework là detail: persistence, web, messaging
- **Luận điểm**: "Framework là detail" đúng về hướng phụ thuộc nhưng sai nếu hiểu thành "viết như không có framework"; chi phí mapping là khoản trả thật và phải được chọn có ý thức.
- **Central question**: Làm sao giữ DB, web và messaging ở vòng ngoài mà không trả giá mapping/boilerplate quá lớn, và chỗ nào chấp nhận cho framework "rò" vào trong?
- **Scope**: repository port vs Spring Data repository; JPA entity vs domain entity — tách hay gộp (ba chiến lược + chi phí); web adapter (controller mỏng, validation cú pháp); messaging adapter (listener → use case); adapter cho dịch vụ ngoài (payment gateway); mapping thủ công vs MapStruct; annotation trong domain (`@Entity`, `@Transactional`) — vạch ranh giới chấp nhận được
- **Non-goals**: transaction boundary (chương 7); ACL giữa bounded context (chương 10); cấu hình Spring Data/JPA chi tiết (ngoài bộ); nội tại broker (link `rabbitmq-deep-dive`)
- **Needs research**: [verified #35 #36] phiên bản GA hiện hành của Spring Boot / Spring Data JPA / Hibernate; [verified #44] MapStruct phiên bản hiện hành, mức hỗ trợ record
- **Depends on**: chương 2, 4, 5
- **Estimated length**: ~2600 từ

### Chương 7 — Xuyên boundary: transaction, lỗi, validation và cross-cutting concern
- **Luận điểm**: Transaction thuộc về use case, không thuộc repository hay controller; phần lớn "Clean Architecture khó làm" thực ra là khó đặt các concern xuyên tầng.
- **Central question**: Transaction, lỗi, validation, security và logging đi qua các boundary thế nào mà không phá Dependency Rule?
- **Scope**: transaction boundary ở use case — dùng `@Transactional` mà không để Spring vào lõi (hoặc chấp nhận có ý thức); unit of work; lỗi: domain exception vs result type, dịch lỗi ở adapter; validation nhiều lớp (cú pháp ở adapter, nghiệp vụ ở domain); authN ở adapter vs authZ như rule nghiệp vụ; logging/metrics/tracing — decorator, AOP, hay chấp nhận ở lõi
- **Non-goals**: transaction phân tán / saga (chương 11); cơ chế AOP proxy (link `design-patterns-first-principles` chương 6); cấu hình Spring Security (ngoài bộ)
- **Needs research**: [verified #45] hành vi rollback mặc định của Spring `@Transactional` với checked exception trên bản hiện hành; [verified #53] "Unit of Work" trong *PoEAA* — năm
- **Depends on**: chương 4, 5, 6
- **Estimated length**: ~2400 từ

### Chương 8 — Tổ chức code, enforce và test: biến quy tắc thành thứ máy kiểm tra
- **Luận điểm**: Kiến trúc không được máy enforce sẽ mục trong vài sprint; package-by-component + `package-private` + kiểm tra tự động đáng tin hơn mọi tài liệu kiến trúc.
- **Central question**: Cấu trúc package/module nào làm cho vi phạm Dependency Rule *khó viết ra*, và kiểm tra tự động thế nào?
- **Scope**: package by layer / by feature / ports & adapters / by component (Simon Brown) — bảng so sánh; visibility của Java (`package-private`, JPMS, Gradle/Maven multi-module) như công cụ kiến trúc; ArchUnit rules; Spring Modulith (module verification); jMolecules (nhắc); chiến lược test theo tầng: unit test lõi không cần Spring, adapter test, test slice, end-to-end
- **Non-goals**: component metrics (chương 2); fitness function như khái niệm tiến hóa kiến trúc (chương 13); module boundary ở tầng hệ thống (chương 9)
- **Needs research**: [verified #37–#42, #46] phiên bản ArchUnit, Spring Modulith GA hiện hành và API chính (`ApplicationModules.of(...).verify()`?); [verified #14] Simon Brown "package by component" / "The Missing Chapter" trong *Clean Architecture*; [verified #43 — không nêu version] jMolecules — trạng thái, các annotation kiến trúc hiện có
- **Depends on**: chương 2, 6, 7
- **Estimated length**: ~2600 từ

### Chương 9 — Từ component đến service: mức boundary, modular monolith và khi nào tách
- **Luận điểm**: Service là một *cách triển khai* boundary, không phải kiến trúc; modular monolith là mặc định đúng cho đa số hệ thống cho đến khi có lực tách cụ thể. *(Opinion — trình bày cả hai phe: Fowler MonolithFirst vs Tilkov, claim #71.)*
- **Central question**: Một boundary nên được hiện thực ở mức nào — source, deployment hay service — và tín hiệu nào cho thấy đã đến lúc tách?
- **Scope**: các mức tách (source-level, deployment-level, service-level) và chi phí từng mức; "services are not architecture" — service vẫn có thể vi phạm Dependency Rule; modular monolith: định nghĩa, ví dụ công nghiệp; lực tách thật (scale độc lập, team độc lập, cô lập lỗi, chu kỳ release) vs lực giả; distributed monolith như triệu chứng
- **Non-goals**: cách tìm ranh giới domain (chương 10); kiểu tích hợp (chương 11); dữ liệu (chương 12); hạ tầng microservices (non-goal toàn bộ)
- **Needs research**: [verified #12] chương "Services: Great and Small" trong *Clean Architecture* — luận điểm chính xác; [verified #69 #70] Shopify modular monolith — bài, năm; [verified #71 — hai phe] Fowler "MonolithFirst" — năm; [verified #72] "distributed monolith" — nguồn thuật ngữ
- **Depends on**: chương 2, 8
- **Estimated length**: ~2400 từ

### Chương 10 — Tìm ranh giới: bounded context, context map và Conway's Law
- **Luận điểm**: Ranh giới module/service đúng đến từ ngôn ngữ nghiệp vụ và cấu trúc đội, không đến từ danh từ trong database; Dependency Rule ở tầng này chính là hướng của context map.
- **Central question**: Làm sao tìm ranh giới cho module/service, và quan hệ giữa các ranh giới nên có hướng phụ thuộc nào?
- **Scope**: bounded context; ubiquitous language; context map patterns (customer-supplier, conformist, ACL, shared kernel, open host service / published language, separate ways); ACL như adapter ở tầng hệ thống; Conway's Law & inverse Conway maneuver; Team Topologies ở mức đủ (stream-aligned, cognitive load); Event Storming — nhắc như công cụ khám phá
- **Non-goals**: DDD tactical (chương 5); kiểu tích hợp kỹ thuật (chương 11); hướng dẫn chạy workshop Event Storming (ngoài bộ)
- **Needs research**: [verified #49 — không gán năm từng pattern] danh sách context map pattern chuẩn hiện hành (Evans 2003 vs bổ sung sau như "partnership", "big ball of mud"); [verified #54] Conway 1968 — tên bài, nơi đăng, câu gốc; [verified #56] *Team Topologies* — tác giả, năm; [verified #57] Event Storming — Brandolini, năm
- **Depends on**: chương 5, 9
- **Estimated length**: ~2600 từ

### Chương 11 — Tích hợp giữa các boundary: sync, async, event, saga
- **Luận điểm**: Event là port ở tầng hệ thống; chọn sync hay async là chọn *ai phụ thuộc ai về thời gian* — quyết định kiến trúc, không phải chọn công nghệ.
- **Central question**: Hai boundary nên nói chuyện với nhau thế nào để hướng phụ thuộc, coupling thời gian và nhất quán dữ liệu đều chấp nhận được?
- **Scope**: coupling theo không gian / thời gian / định dạng; sync (REST/gRPC) vs async (message/event); command vs event vs document message; domain event vs integration event; transactional outbox; idempotent consumer; saga — choreography vs orchestration ở mức kiến trúc; contract & versioning (consumer-driven contract, schema evolution — mức nguyên lý)
- **Non-goals**: nội tại broker (link `rabbitmq-deep-dive`); dữ liệu & CQRS (chương 12); saga framework cụ thể (Temporal, Axon — chỉ nhắc)
- **Needs research**: [verified #58 #59] Saga — Garcia-Molina & Salem 1987, tên bài; [verified #60 #61] transactional outbox — nguồn mô tả chuẩn (microservices.io); [verified #62] *Enterprise Integration Patterns* — năm, phân loại command/event/document message; [verified #63] consumer-driven contracts — tác giả, năm; Pact hiện hành
- **Depends on**: chương 9, 10
- **Estimated length**: ~2600 từ

### Chương 12 — Dữ liệu ở tầng hệ thống: sở hữu dữ liệu, CQRS, event sourcing như lựa chọn
- **Luận điểm**: Database dùng chung là dependency ẩn mạnh nhất giữa các boundary; CQRS và event sourcing là lựa chọn kiến trúc đắt tiền, chỉ đáng khi có lực cụ thể.
- **Central question**: Ai sở hữu dữ liệu nào, các boundary đọc dữ liệu của nhau thế nào, và khi nào tách mô hình đọc/ghi hoặc lưu bằng event?
- **Scope**: data ownership; shared database vs schema per module vs database per service (bảng); đọc chéo: API, replicated read model, reporting store; CQRS — định nghĩa hẹp, các mức (cùng DB, tách DB); event sourcing — khi nào đáng, cái giá (schema event, rebuild, xóa dữ liệu cá nhân) — **chỉ ở mức lựa chọn kiến trúc**; eventual consistency từ góc nhìn nghiệp vụ
- **Non-goals**: outbox / saga (chương 11); event store, projection chi tiết (non-goal toàn bộ); thiết kế schema/index (ngoài bộ)
- **Needs research**: [verified #64] CQRS — Greg Young, năm/nguồn định nghĩa; Fowler "CQRS" bliki; [verified #65] Fowler "Event Sourcing" — năm; [verified #66] "database per service" — nguồn chuẩn
- **Depends on**: chương 9, 10, 11
- **Estimated length**: ~2400 từ

### Chương 13 — Bao nhiêu kiến trúc là đủ: quality attribute, partial boundary, ADR, fitness function
- **Luận điểm**: Áp đủ mọi vòng của Clean Architecture cho mọi service là over-engineering; mức boundary phải tỷ lệ với lực thay đổi đo được, và quyết định đó phải được ghi lại và kiểm tra liên tục.
- **Central question**: Với một hệ thống cụ thể, nên áp Clean Architecture đến mức nào, ghi lại quyết định ra sao, và làm sao biết kiến trúc đang mục?
- **Scope**: quality attribute (maintainability, testability, deployability, performance…) như lực chọn mức kiến trúc; partial boundary (skip last step, one-dimensional boundary, facade); khi nào Clean Architecture là sai: CRUD mỏng, script, prototype, service rất nhỏ; Vertical Slice như lựa chọn thay thế (link chương 3); ADR — cấu trúc, vòng đời; fitness function & evolutionary architecture; nợ kỹ thuật ở mức kiến trúc
- **Non-goals**: công cụ ArchUnit cụ thể (chương 8); migrate legacy (chương 14); ATAM (chỉ nhắc); TOGAF (non-goal toàn bộ)
- **Needs research**: [verified #13] chương "Partial Boundaries" trong *Clean Architecture* — ba chiến lược chính xác; [verified #73] Nygard "Documenting Architecture Decisions" — năm (2011?); [verified #74 — không nêu năm] *Building Evolutionary Architectures* — tác giả, năm bản 1 và bản 2, định nghĩa fitness function; [verified #75 một phần; danh sách đủ unverified] ISO/IEC 25010 — phiên bản hiện hành (2023?) và tên các đặc tính
- **Depends on**: chương 3, 8, 9
- **Estimated length**: ~2400 từ

### Chương 14 — Migrate legacy về boundary rõ ràng: seam, branch by abstraction, strangler fig
- **Luận điểm**: Không có "rewrite sang Clean Architecture"; chỉ có dịch chuyển từng boundary một, mỗi bước đều deploy được.
- **Central question**: Làm sao đưa một codebase layered / big ball of mud về các boundary rõ ràng mà không dừng giao tính năng?
- **Scope**: chẩn đoán: đo dependency hiện trạng (dùng metric chương 2), tìm seam; thứ tự ưu tiên (bắt đầu từ vùng thay đổi nhiều nhất); kỹ thuật: extract use case khỏi service class, đưa port vào trước DB, branch by abstraction, strangler fig ở tầng code và tầng hệ thống, parallel run; tách module khỏi monolith trước khi tách service; rủi ro & tín hiệu dừng
- **Non-goals**: kỹ thuật refactoring tổng quát không gắn kiến trúc (ngoài bộ); migrate dữ liệu chi tiết (chỉ nguyên lý, link chương 12); case study đầy đủ (chương 15)
- **Needs research**: [verified #76 — không nêu năm] Fowler "StranglerFigApplication" — năm bài gốc và năm đổi tên; [verified #77] branch by abstraction — Hammant, năm; [verified #78] "seam" — Feathers, *Working Effectively with Legacy Code*, năm; [verified #79] "Big Ball of Mud" — Foote & Yoder, năm
- **Depends on**: chương 2, 8, 9, 13
- **Estimated length**: ~2200 từ

### Chương 15 — Case study: phòng khám từ layered đến modular monolith rồi tách một service
- **Luận điểm**: — (capstone; kiến trúc *xuất hiện* dưới áp lực thay đổi có thật, không được áp từ đầu)
- **Central question**: Áp các nguyên lý trên vào một hệ thống cụ thể qua nhiều giai đoạn thì trông ra sao, và quyết định nào được ra ở đâu?
- **Scope**: domain xuyên suốt (đặt lịch + thanh toán + thông báo); giai đoạn 1: layered CRUD và triệu chứng; giai đoạn 2: use case + port, enforce bằng ArchUnit/Spring Modulith; giai đoạn 3: modular monolith theo bounded context; giai đoạn 4: tách payment thành service, outbox, ACL với cổng thanh toán; ADR cho từng quyết định; những chỗ cố ý *không* làm sạch
- **Non-goals**: khái niệm mới chưa có ở 01–14; giải thích lại cơ chế (chỉ link về chương nhà); hạ tầng triển khai
- **Needs research**: — (chỉ dùng claim đã xác minh ở các chương trước)
- **Depends on**: 01–14
- **Estimated length**: ~2800 từ

## 6. Phụ lục

- **A. Thuật ngữ** — sinh từ `glossary.md`
- **B. Nguồn tham khảo** — sinh từ claim ledger
- **C. Bảng tra quy tắc → cách enforce → chương sở hữu**

## 7. Phán quyết tranh chấp scope

| Nội dung | Ứng viên | Thuộc về | Lý do |
|---|---|---|---|
| Component principles & metric I/A/D | 2, 8, 14 | 2 | Là cơ chế đo Dependency Rule; 8 chỉ dùng công cụ, 14 chỉ áp dụng |
| ACL | 6, 10 | 10 | ACL tồn tại vì có hai bounded context; 6 chỉ nói adapter trong một service |
| Transactional outbox | 11, 12 | 11 | Giải bài toán tích hợp tin cậy, không phải bài toán sở hữu dữ liệu |
| Fitness function | 8, 13 | 13 | Khái niệm tiến hóa kiến trúc; 8 chỉ trình bày ArchUnit như công cụ |
| Vertical Slice | 3, 13 | 3 (định nghĩa), 13 (khi nào chọn) | 3 so sánh lõi tư tưởng; 13 là quyết định áp dụng |
| CQS vs CQRS | 4, 12 | CQS → 4, CQRS → 12 | Khác tầng: một ở mức method/use case, một ở mức mô hình dữ liệu |
| Rule ở use case hay entity | 4, 5 | 4: hình thức & luồng; 5: nội dung rule | Rủi ro chồng lấn cao nhất — phase 3 kiểm tra lại |

## 8. Tự kiểm tra (1.4)

| Kiểm tra | Kết quả |
|---|---|
| Chồng lấn | Đã phân xử ở mục 7. Cặp còn rủi ro: 4 ↔ 5 |
| Lỗ hổng | 08 → 09 là bước nhảy từ code sang hệ thống; chương 9 mở bằng "mức boundary" để nối liền |
| Thứ tự phụ thuộc | Không có phụ thuộc ngược. Chương 3 nhắc Vertical Slice trước chương 13 — tham chiếu xuôi, chấp nhận |
| Cân bằng | 2000–2800 từ, tỷ lệ 1.4× |
| "So what" | Mỗi chương có central question gắn với một quyết định cụ thể |

## 9. Synthesis (phase 3)

### 9.1 Concept map (đưa vào 00-overview mục 0.2)

```mermaid
flowchart TB
  CC["Chi phí thay đổi (ch1)"] --> PD["Policy vs detail, level (ch1)"]
  PD --> DR["Dependency Rule (ch2)"]
  DR --> FAM["Họ kiến trúc: Hexagonal / Onion / Clean (ch3)"]
  DR --> UC["Use case + port (ch4)"]
  UC --> EN["Entity / domain model (ch5)"]
  UC --> AD["Adapter (ch6)"]
  UC --> XB["Transaction, lỗi, cross-cutting (ch7)"]
  AD --> ENF["Đóng gói + enforce (ch8)"]
  DR -. "cùng nguyên lý, mức khác" .-> SVC["Mức boundary: module / service (ch9)"]
  SVC --> BC["Bounded context (ch10)"]
  BC --> INT["Tích hợp (ch11)"]
  BC --> DATA["Sở hữu dữ liệu (ch12)"]
  ENF --> HOW["Bao nhiêu là đủ (ch13)"]
  HOW --> MIG["Migrate legacy (ch14)"]
  AD <-->|"trade-off: độc lập ↔ chi phí mapping"| EN
  SVC <-->|"trade-off: deploy độc lập ↔ chi phí phân tán"| INT
  HOW <-->|"trade-off: boundary đầy đủ ↔ tốc độ ban đầu"| FAM
```

Các cạnh trade-off chính (khung cho mục N.4):
- Độ cô lập của lõi ↔ chi phí mapping/boilerplate (ch6, ch13)
- Boundary đầy đủ ↔ tốc độ giao tính năng ban đầu (ch13)
- Mức boundary cao hơn (service) ↔ chi phí phân tán, nhất quán (ch9, ch11, ch12)
- Rich domain model ↔ đơn giản của transaction script (ch5)
- Coupling thời gian (sync) ↔ eventual consistency (async) (ch11)

### 9.2 Phán quyết scope bổ sung

| Nội dung | Ứng viên | Thuộc về | Lý do |
|---|---|---|---|
| Domain event vs integration event | 5, 11 | domain event → 5; integration event → 11 | Domain event là hành vi trong lõi; integration event là bài toán tích hợp |
| Boundary Anatomy (5 mức) | 2, 9 | 9 | Trả lời trực tiếp câu hỏi trung tâm của 9 |
| Screaming Architecture | 1, 4, 8 | 1 định nghĩa; 4 dùng để biện hộ use case; 8 cách đóng gói | Mỗi chương một góc, không giải thích lại |
| Spring Modulith event publication registry | 8, 11 | 11 | Nó là outbox ở mức module; 8 chỉ dùng phần verify |
| Chiến lược test theo tầng | 8, 4 | 8 | Testability là hệ quả, công cụ thuộc 8 |
| JDepend / đo metric | 2, 14 | 2 | 14 chỉ áp dụng kết quả đo |
| Strangler fig ở tầng code vs hệ thống | 14, 15 | 14 | 15 chỉ minh họa |
| Monolith-first vs microservices-first | 9, 13 | 9 | Câu hỏi "khi nào tách" |
| `@Transactional` rollback với checked exception | 6, 7 | 7 | Transaction thuộc 7 |
| Boot 4 test slice & `@MockitoBean` | 8 | 8 | — |

### 9.3 Quy ước ví dụ code (để chương 4–8, 15 cộng dồn)

- Domain: phòng khám — `Appointment` (lịch hẹn), `Doctor`, `TimeSlot` (value object), `Money`; use case `BookAppointment`, `CancelAppointment`, `PayForAppointment`; tích hợp ngoài: payment gateway, notification.
- Package gốc: `com.clinic`. Module (theo Spring Modulith): `com.clinic.scheduling`, `com.clinic.payment`, `com.clinic.notification`.
- Bên trong một module: `domain`, `application` (use case + port), `adapter.in.web`, `adapter.out.persistence`, `adapter.out.payment`.
- Stack: Java 21, Spring Boot 4.1.x, Spring Modulith 2.1.x, ArchUnit 1.5.x, MapStruct 1.6.x. Test dùng `@MockitoBean`, package test slice của Boot 4.

### 9.4 Rà outline sau research

- Không chương nào thừa; không cần chương mới.
- Không đổi thứ tự phụ thuộc.
- Thay đổi nhỏ: luận điểm chương 3 và 9 (xem mục 5). Chương 2 phải định nghĩa rõ D (claim #27) và nói JDepend đã ngưng phát triển (#31).
