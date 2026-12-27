---
title: Design Pattern từ bản chất
slug: design-patterns-first-principles
output_language: Vietnamese (thuật ngữ kỹ thuật giữ nguyên tiếng Anh)
phase: done
status: approved
created: 2026-09-23
---

# Plan — Design Pattern từ bản chất

## 1. Ràng buộc (đã chốt với user — chấp nhận toàn bộ default)

| Ràng buộc | Giá trị |
|---|---|
| Người đọc | Backend engineer 2–5 năm, OOP thành thạo (Java/Kotlin/C#), đã dùng Spring hoặc DI framework tương tự; biết tên vài pattern GoF nhưng chỉ ở mức nhận ra |
| Được bỏ qua | Cú pháp OOP cơ bản, class/interface là gì |
| Không được bỏ qua | Dynamic dispatch, vì sao composition linh hoạt hơn inheritance, closure như object |
| Mục đích | Hiểu đủ sâu để tự suy ra pattern + ôn phỏng vấn Senior |
| Độ sâu | Xuống tầng ngôn ngữ/runtime (vtable/dispatch, closure, JDK dynamic proxy vs CGLIB); không xuống bytecode/JIT |
| Kích thước | 12 chương + tổng quan + 2 phụ lục (+ phụ lục C bảng tra pattern), 1500–2500 từ/chương |
| Stack | Java 21 là ngôn ngữ chính (JDK 25 là LTS hiện hành — nhắc khi cần); đối chiếu ngắn Kotlin / TypeScript / Go; ví dụ framework: Spring Framework 7.0 / Boot 4.1 + JDK standard library |
| output_language | Tiếng Việt, giữ thuật ngữ tiếng Anh |

## 2. Giả định Claude tự đặt (user chưa nói, cần biết)

1. **Không dùng phân loại creational/structural/behavioral của GoF làm trục chương.** Pattern được nhóm theo *vấn đề thiết kế* nó giải quyết. Hệ quả: một chương có thể chứa pattern thuộc nhiều nhóm GoF.
2. **Có phụ lục C — bảng tra 23 pattern GoF**: mỗi pattern một dòng, trỏ tới chương có nó hoặc ghi "không đề cập sâu" (Flyweight, Interpreter, Memento, Prototype…).
3. **Không có benchmark số liệu tự chạy.** Chi phí của indirection/dispatch chỉ nói định tính; nếu dẫn số thì phải có nguồn.
4. **Phiên bản Spring (chốt ở phase 2)**: ví dụ pin vào **Spring Framework 7.0 / Spring Boot 4.1** (bản GA hiện hành, Java 17 baseline). Không nhắc ngày ra 7.1/4.2 (chưa xác minh). Không nhắc `@Proxyable` (chưa xác minh).
5. **Chương case study (12) dùng một domain duy nhất xuyên suốt** (đề xuất: hệ thống tính giá + gửi thông báo cho đơn hàng) để cho thấy pattern *xuất hiện* dưới áp lực yêu cầu thay đổi, thay vì được áp từ đầu.
6. Scaffold tạo bằng `.claude/scripts/init_doc_project.py` (chạy ở scratchpad, chỉ copy file còn thiếu để không ghi đè plan/state/README). Phase 6 dùng `.claude/scripts/check_consistency.py`. Luận điểm từng chương là **opinion có chủ đích** — chương phải lập luận bảo vệ nó, và phase 5 được phép đề xuất sửa luận điểm nếu research phản bác.

## 3. Chiến lược phân rã

**Lai: layered (01–03) + decision-oriented (04–11) + capstone (12).**

Lý do:
- "Từ bản chất" nghĩa là pattern phải được *suy ra* từ lực thiết kế và cơ chế ngôn ngữ. Nếu người đọc chưa có hai nền đó, mọi chương sau lại quay về kiểu học thuộc catalog. Vì vậy 01–03 đọc tuần tự.
- Mục đích phỏng vấn Senior + tự thiết kế → các chương sau theo **câu hỏi thiết kế** ("hành vi thay đổi thì đặt ở đâu?", "bọc thêm hành vi mà không sửa code?"), mỗi chương một cụm trade-off, đọc độc lập được.
- Chương 11 (khi pattern là vấn đề) và 12 (case study) tổng hợp, phụ thuộc toàn bộ.

**Quy tắc phân xử ranh giới (dùng ở phase 3/6):** một pattern có "nhà" duy nhất là chương mà *câu hỏi trung tâm* của chương đó là lý do chính pattern tồn tại. Các chương khác chỉ được nhắc tên + link, không giải thích lại cơ chế.

## 4. Scope contract từng chương

### Chương 0 — Tổng quan
- **Luận điểm**: — (chương điều hướng, không có luận điểm)
- **Central question**: Bộ tài liệu này dạy cách nghĩ gì, đọc theo đường nào?
- **Scope**: người đọc, bản đồ khái niệm (lực → cơ chế → pattern), đường đọc (tuần tự / ôn phỏng vấn / đang refactor code thật), phạm vi & non-goals, quy ước
- **Non-goals**: bất kỳ nội dung kỹ thuật nào — chỉ điều hướng
- **Needs research**: —
- **Depends on**: tất cả (viết ở phase 7)
- **Estimated length**: ~900 từ

### Chương 1 — Pattern là gì thật sự: lực thiết kế, trục thay đổi, và cái giá của indirection
- **Luận điểm**: Mọi pattern là một khoản vay indirection; nó chỉ đáng khi trả được bằng một trục thay đổi có thật, không phải trục tưởng tượng.
- **Central question**: Một pattern giải quyết *lực* nào, và làm sao biết lúc nào indirection đáng giá hơn chi phí của nó?
- **Scope**: định nghĩa pattern theo Alexander (bối cảnh – lực – lời giải); coupling & cohesion như đại lượng đo được (ai phải sửa khi X đổi); trục thay đổi (axis of change); information hiding; indirection và chi phí của nó (đọc code khó hơn, debug nhiều tầng); "pattern là tên gọi cho lời giải lặp lại, không phải mục tiêu"
- **Non-goals**: SOLID và DIP (chương 3); cơ chế ngôn ngữ (chương 2); anti-pattern/over-engineering chi tiết (chương 11)
- **Needs research**: [verified] trích dẫn chính xác định nghĩa pattern của Alexander, *A Pattern Language* (năm xuất bản); [verified] Parnas 1972 "On the Criteria To Be Used in Decomposing Systems into Modules" — tên bài, năm, luận điểm chính; [verified] năm xuất bản GoF *Design Patterns* và câu "program to an interface, not an implementation" / "favor object composition over class inheritance" nằm ở đâu trong sách
- **Depends on**: —
- **Estimated length**: ~1800 từ

### Chương 2 — Nguyên liệu ngôn ngữ: dispatch, composition, closure, sum type
- **Luận điểm**: Phần lớn *hình dạng class* của pattern GoF là hệ quả giới hạn của C++ thời 1994; với lambda và sealed type, cái còn lại của nhiều pattern là ý tưởng, không phải cấu trúc. *(Sửa ở phase 5: bỏ "Smalltalk" — Smalltalk đã có block/closure.)*
- **Central question**: Pattern được lắp từ những cơ chế ngôn ngữ nào, và khi ngôn ngữ có sẵn cơ chế đó thì pattern co lại hay biến mất ra sao?
- **Scope**: static vs dynamic dispatch, vtable (mô hình khái niệm), single vs double dispatch; inheritance vs composition — vì sao inheritance là coupling mạnh nhất (fragile base class); interface: nominal (Java) vs structural (Go, TypeScript); first-class function & closure như "object một method"; sum type (sealed interface + record) và pattern matching; luận điểm "pattern là dấu hiệu thiếu feature ngôn ngữ" và giới hạn của nó
- **Non-goals**: chi tiết JIT/inline cache/megamorphic call site (ngoài bộ); Visitor & expression problem đầy đủ (chương 9); Strategy cụ thể (chương 5)
- **Needs research**: [verified] JEP và phiên bản GA của sealed classes, record, record patterns, pattern matching for switch (dự kiến Java 17 / 16 / 21 / 21 — cần xác minh số JEP); [verified] Norvig 1996 "Design Patterns in Dynamic Languages" — con số "16/23 pattern" chính xác; [verified] fragile base class problem — nguồn gốc thuật ngữ; [verified] Kotlin class delegation (`by`) — cú pháp hiện hành
- **Depends on**: chương 1
- **Estimated length**: ~2400 từ

### Chương 3 — Hướng phụ thuộc: Dependency Inversion, Dependency Injection, Service Locator
- **Luận điểm**: Hướng phụ thuộc quan trọng hơn cơ chế nối phụ thuộc: DIP là quyết định thiết kế, DI container chỉ là tiện ích thực thi nó.
- **Central question**: Ai được phụ thuộc vào ai, và ai chịu trách nhiệm nối các phụ thuộc lại với nhau?
- **Scope**: dependency direction & stable abstraction; DIP (khác DI); constructor/setter/field injection; composition root; DI container làm gì (lifecycle, scope singleton/prototype/request — ở mức cơ chế); Service Locator và vì sao bị coi là anti-pattern (và khi nào vẫn chấp nhận được: `ServiceLoader`, plugin); testability như hệ quả; SOLID như *hệ quả* của lực ở chương 1, trình bày ngắn
- **Non-goals**: Singleton pattern (chương 4); proxy mà container sinh ra (chương 6); cấu hình Spring chi tiết (ngoài bộ); hexagonal/clean architecture (non-goal toàn bộ)
- **Needs research**: [verified] SOLID — Martin 2000 (claim #43); [unverified] acronym do Feathers ~2004 → viết "thường được cho là" (claim #44); [verified] Fowler "Inversion of Control Containers and the Dependency Injection pattern" — năm, luận điểm về Service Locator; [verified] Spring khuyến nghị constructor injection từ phiên bản nào, tài liệu chính thức nói gì; [verified] cơ chế `java.util.ServiceLoader` hiện hành (module-info `provides/uses`)
- **Depends on**: chương 1, 2
- **Estimated length**: ~2000 từ

### Chương 4 — Tạo object: Factory Method, Abstract Factory, Builder, Singleton
- **Luận điểm**: Trong ứng dụng có DI container, Singleton tự viết hầu như luôn là dấu hiệu thiết kế sai, Abstract Factory chỉ đáng viết khi họ object được chọn theo dữ liệu của từng request; static factory và Builder thì vẫn đáng dùng. *(Thu hẹp ở phase 5.)*
- **Central question**: Khi nào `new` trở thành coupling có hại, và mỗi cách tách việc khởi tạo trả giá bằng gì?
- **Scope**: static factory method vs constructor; Factory Method (tạo qua subclass) vs Abstract Factory (họ sản phẩm); Builder vs telescoping constructor vs record + compact constructor; Singleton: các cách cài (enum, holder idiom, double-checked locking) và vì sao DI scope thay thế nó trong app hiện đại; Prototype chỉ nhắc một dòng
- **Non-goals**: DI container và scope (chương 3 — chỉ link); Template Method nói chung (chương 5); object pool (concurrency, ngoài bộ)
- **Needs research**: [verified] Effective Java 3rd ed. — item số mấy cho static factory, builder, enum singleton; [verified] double-checked locking cần `volatile` từ JSR-133/Java 5 — xác minh; [unverified] trạng thái JEP 468 (withers) — preview từ JDK 23, không xác nhận được hiện trạng → nhắc với hedge, không dùng trong code (claim #18); [verified] ví dụ JDK: `List.of`, `Optional.of`, `HttpClient.newBuilder()` — API hiện hành
- **Depends on**: chương 2, 3
- **Estimated length**: ~2200 từ

### Chương 5 — Hành vi thay đổi được: Strategy, Template Method, Command
- **Luận điểm**: Trong Java hiện đại, mặc định đặt phần thay đổi vào function; chỉ nâng lên object khi hành vi cần danh tính, trạng thái hoặc metadata; Template Method là lựa chọn cuối cùng.
- **Central question**: Khi một thuật toán có phần thay đổi, đặt phần thay đổi đó vào đâu — subclass, object, hay function?
- **Scope**: Strategy dưới ba hình thức (class, enum, lambda); Template Method và inversion of control qua inheritance, hook method; so sánh Strategy vs Template Method theo trục coupling; Command = hành động được vật thể hóa (queue, undo, log, retry); Command vs lambda — khi nào cần object thật (metadata, serialize, undo); ví dụ JDK/Spring: `Comparator`, `JdbcTemplate` + callback, `Runnable`
- **Non-goals**: State pattern (chương 8 — dù cấu trúc giống Strategy); Chain of Responsibility (chương 6); Observer/event (chương 10); Factory Method như trường hợp riêng của Template Method (chương 4, chỉ link)
- **Needs research**: [verified] `JdbcTemplate` / `TransactionTemplate` còn là API được khuyến nghị trong Spring bản hiện hành hay `JdbcClient` thay thế (phiên bản giới thiệu `JdbcClient`)
- **Depends on**: chương 2
- **Estimated length**: ~2200 từ

### Chương 6 — Bọc thêm hành vi: Decorator, Proxy, Chain of Responsibility
- **Luận điểm**: Decorator và Proxy là cùng một cấu trúc; khác biệt đáng quan tâm là proxy do framework sinh ra, và loại bug khó chẩn đoán nhất nằm ở chỗ người viết quên rằng lời gọi có thể không đi qua proxy. *(Sửa ở phase 5: "phần lớn bug" là định lượng không có cơ sở.)*
- **Central question**: Làm sao thêm hành vi (log, cache, transaction, auth) quanh một object mà không sửa nó, và mỗi cách bọc giấu những rủi ro gì?
- **Scope**: Decorator (cùng interface, xếp chồng — `java.io` streams); Proxy (kiểm soát truy cập: lazy, remote, protection) — khác Decorator ở ý định, không ở cấu trúc; dynamic proxy: `java.lang.reflect.Proxy` vs subclass-based (CGLIB/ByteBuddy); Spring AOP như ứng dụng: vì sao `@Transactional` gọi nội bộ (self-invocation) không chạy, final method/class; Chain of Responsibility: Servlet Filter, Spring Security filter chain, middleware; thứ tự trong chain là coupling ẩn
- **Non-goals**: AspectJ weaving compile/load-time (chỉ nhắc tồn tại); Adapter (chương 7); cách viết Spring Security config (ngoài bộ)
- **Needs research**: [verified] Spring Framework core: default JDK proxy khi có interface, còn Spring Boot mặc định `proxyTargetClass=true` — xác minh cho phiên bản đã chốt; [verified] Spring dùng CGLIB repackaged hay đã chuyển ByteBuddy ở bản hiện hành; [verified] tài liệu chính thức về self-invocation limitation; [verified] `Collections.unmodifiableList` — các nguồn bất đồng, không có nguồn authoritative → dùng làm minh họa cho luận điểm "cùng cấu trúc, khác ý định" (claim #53)
- **Depends on**: chương 2, 3
- **Estimated length**: ~2500 từ

### Chương 7 — Ranh giới giữa các hệ: Adapter, Facade, Bridge
- **Luận điểm**: Adapter ở ranh giới với code bạn không sở hữu là indirection rẻ nhất mà lợi nhất; Facade và Bridge thì phải có lý do cụ thể mới đáng dựng.
- **Central question**: Khi hai phần code không khớp nhau (interface, độ phức tạp, hai trục thay đổi độc lập), tách chúng ở đâu để thay đổi bên này không lan sang bên kia?
- **Scope**: Adapter (object vs class adapter) — bọc thư viện bên thứ ba, khác Decorator/Proxy ở chỗ *đổi interface*; Facade — che độ phức tạp, rủi ro thành god object; Bridge — hai trục thay đổi độc lập, tránh bùng nổ subclass (N×M); SLF4J như case study (Facade về tên gọi, provider cắm qua ServiceLoader, adapter module cho backend)
- **Non-goals**: Decorator/Proxy (chương 6 — chỉ bảng phân biệt); Anti-Corruption Layer của DDD (non-goal toàn bộ); Mediator (chương 10)
- **Needs research**: [verified] kiến trúc SLF4J 2.x (provider qua ServiceLoader thay binding cũ) — xác minh; [out-of-scope] JDBC như Bridge — chỉ có nguồn tutorial, bỏ ví dụ này (claim #52)
- **Depends on**: chương 2, 6
- **Estimated length**: ~1600 từ

### Chương 8 — Hành vi theo trạng thái: State pattern và state machine
- **Luận điểm**: Với Java 21, sealed type + switch exhaustive nên là mặc định thay cho State pattern kiểu GoF; State pattern chỉ thắng khi mỗi trạng thái mang nhiều hành vi dài hoặc dữ liệu thay đổi được suốt vòng đời. *(Làm rõ ở phase 5.)*
- **Central question**: Khi hành vi của object phụ thuộc trạng thái và trạng thái chuyển đổi theo quy tắc, nên mã hóa bằng `if/switch`, State pattern, hay state machine tường minh?
- **Scope**: vấn đề "switch rải khắp nơi"; State pattern — ai sở hữu transition (context hay state); State vs Strategy (ai chọn, có transition hay không); sealed interface + pattern matching như lựa chọn thứ ba (exhaustiveness check của compiler); state machine dạng bảng/transition table; lưu trạng thái vào DB — pattern ảnh hưởng persistence ra sao
- **Non-goals**: Spring Statemachine / thư viện workflow (chỉ nhắc); Saga/workflow phân tán (non-goal toàn bộ); Strategy (chương 5)
- **Needs research**: [verified] compiler Java 21 check exhaustiveness cho switch trên sealed type — hành vi chính xác khi thêm subtype mới (lỗi compile ở đâu)
- **Depends on**: chương 2, 5
- **Estimated length**: ~1600 từ

### Chương 9 — Cấu trúc cây và phép toán trên nó: Composite, Visitor, Iterator
- **Luận điểm**: Visitor là lời giải cho một giới hạn ngôn ngữ phần lớn đã được gỡ; trong Java 21, phần còn sống của nó là callback duyệt do thư viện điều khiển (kiểu `FileVisitor`), còn Visitor đầy đủ với `accept` chỉ đáng khi phía gọi không thấy kiểu node cụ thể hoặc không dùng được sealed type. *(Sửa lần 2 ở phase 5: `FileVisitor` không dùng double dispatch. Sửa ở phase 4: bản cũ nói "hierarchy đóng nhưng bên ngoài cần thêm operation" — sai, vì sealed type public cho phép bên ngoài tự viết switch với cùng bảo đảm exhaustiveness.)*
- **Central question**: Khi dữ liệu có dạng cây và số phép toán trên nó tăng dần, làm sao thêm phép toán hoặc thêm loại node mà không sửa mọi chỗ?
- **Scope**: Composite — xử lý lá và nhánh đồng nhất, trade-off type safety vs transparency; expression problem (thêm type vs thêm operation); Visitor = double dispatch giả lập, chi phí khi thêm node; sealed + pattern matching như lời giải hiện đại cho phía "thêm operation"; Iterator — tách duyệt khỏi cấu trúc, internal vs external iteration (`Iterator` vs `forEach`/Stream)
- **Non-goals**: Interpreter pattern (phụ lục C); Stream API chi tiết (ngoài bộ); cơ chế dispatch cơ bản (chương 2 — chỉ link)
- **Needs research**: [verified] Wadler 1998 — nguồn gốc thuật ngữ "expression problem"; [verified] ví dụ Visitor trong JDK (`javax.lang.model` `ElementVisitor`, `FileVisitor`) — API hiện hành
- **Depends on**: chương 2
- **Estimated length**: ~2000 từ

### Chương 10 — Phản ứng với sự kiện: Observer, Mediator, event bus nội bộ
- **Luận điểm**: Observer đổi coupling tĩnh (dễ thấy) lấy coupling động (khó thấy); chỉ dùng khi người phát thật sự không được biết người nhận.
- **Central question**: Khi một thay đổi cần kích hoạt nhiều phản ứng, tách người phát khỏi người nhận đến mức nào thì vừa, và decoupling đó giấu đi những gì?
- **Scope**: Observer — push vs pull, đồng bộ vs bất đồng bộ; coupling theo thời gian và thứ tự; memory leak do listener không hủy; exception trong listener; Mediator — tập trung tương tác N×N; in-process event bus (Spring `ApplicationEventPublisher`, `@EventListener`, `@TransactionalEventListener`) — sự kiện phát trong transaction bị rollback thì sao; ranh giới: vượt process là message broker, ngoài bộ
- **Non-goals**: message broker (Kafka/RabbitMQ), event sourcing, CQRS (non-goal toàn bộ); reactive streams/backpressure (non-goal toàn bộ); Command (chương 5)
- **Needs research**: [verified] `java.util.Observable` deprecated từ Java 9 — xác minh và lý do chính thức; [verified] ngữ nghĩa `@TransactionalEventListener` (phase mặc định `AFTER_COMMIT`, hành vi khi không có transaction); [verified] `@EventListener` mặc định đồng bộ, cách bật async trong bản Spring đã chốt
- **Depends on**: chương 3, 5
- **Estimated length**: ~1800 từ

### Chương 11 — Khi pattern là vấn đề: over-engineering, anti-pattern, refactor ra khỏi pattern
- **Luận điểm**: Pattern thừa gây hại lâu dài hơn pattern thiếu: thiếu thì refactor thêm vào được, thừa thì hiếm ai dám gỡ.
- **Central question**: Làm sao nhận ra một pattern đang gây hại, và gỡ nó ra thế nào mà không phá hệ thống?
- **Scope**: dấu hiệu over-engineering (interface một implementation, factory của factory, indirection không có trục thay đổi thật); YAGNI vs chuẩn bị cho thay đổi — cách phân xử bằng lịch sử thay đổi thực tế; anti-pattern hay gặp: god object, Singleton như global state, anemic abstraction; refactoring toward và away from pattern (inline class, replace inheritance with delegation); phe bất đồng: "pattern-first" vs "refactor-to-pattern"
- **Non-goals**: code smell catalog đầy đủ (chỉ phần liên quan pattern); kỹ thuật refactoring tổng quát không gắn pattern; architecture anti-pattern (non-goal toàn bộ)
- **Needs research**: [verified] Kerievsky *Refactoring to Patterns* — năm, luận điểm chính; [verified] Fowler *Refactoring* 2nd ed. — tên chính xác các refactoring được dẫn (Replace Superclass with Delegate, Inline Class…)
- **Depends on**: chương 1–10
- **Estimated length**: ~1600 từ

### Chương 12 — Case study: để pattern tự xuất hiện
- **Luận điểm**: Nếu thiết kế theo lực thay đổi thật, pattern xuất hiện muộn hơn và ít hơn người ta tưởng.
- **Central question**: Bắt đầu từ code đơn giản nhất, dưới một chuỗi yêu cầu thay đổi thực tế, pattern nào xuất hiện ở bước nào và vì lực nào?
- **Scope**: một domain duy nhất (tính giá đơn hàng + gửi thông báo); 5–7 bước yêu cầu thay đổi, mỗi bước: yêu cầu → code hiện tại đau ở đâu → lựa chọn → pattern (nếu có) → cái giá; ít nhất một bước mà quyết định đúng là *không* dùng pattern
- **Non-goals**: giới thiệu pattern mới chưa có ở 03–10; giải thích lại cơ chế pattern (chỉ link về chương nhà); kiến trúc toàn hệ thống
- **Needs research**: — (toàn bộ nội dung là derived; code tự viết)
- **Depends on**: chương 1–11
- **Estimated length**: ~2500 từ

### Phụ lục
- **A. Thuật ngữ** — từ `glossary.md`
- **B. Nguồn tham khảo** — từ `claims.md` + nguồn các chương
- **C. Bảng tra 23 pattern GoF** — pattern → vấn đề → chương nhà (hoặc "không đề cập sâu" + lý do một dòng)

## 5. Phán quyết tranh chấp scope
| Nội dung | Ứng viên | Thuộc về | Lý do |
|---|---|---|---|
| State vs Strategy | 5, 8 | 8 (phân biệt) | Khác biệt nằm ở *transition* — khái niệm chỉ chương 8 sở hữu; chương 5 chỉ link |
| Factory Method | 4, 5 | 4 | Câu hỏi "tách việc khởi tạo" là lý do chính nó tồn tại; 5 chỉ nhắc nó là dạng đặc biệt của Template Method |
| Singleton vs scope container | 3, 4 | scope → 3, Singleton → 4 | 3 sở hữu lifecycle; 4 giải thích vì sao scope thay Singleton tự viết |
| Decorator vs Proxy vs Adapter | 6, 7 | 6 (Decorator/Proxy), 7 (Adapter + bảng phân biệt) | 7 không giải thích lại cơ chế bọc |
| Dynamic proxy / Spring AOP | 3, 6 | 6 | 3 chỉ nói container *có* sinh proxy |
| Facade vs Mediator | 7, 10 | 7 (Facade), 10 (Mediator) | Facade che độ phức tạp một chiều; Mediator điều phối tương tác nhiều chiều |
| Double dispatch | 2, 9 | cơ chế → 2, Visitor → 9 | 2 định nghĩa, 9 ứng dụng |
| God object / Singleton như global state | 4, 7, 11 | 11 | Anti-pattern xuyên chương; 4 và 7 chỉ cảnh báo + link |
| SOLID | 1, 3 | 3 | Trình bày như hệ quả của lực ở chương 1, gắn với DIP |

## 6. Tự kiểm tra (1.4)

| Kiểm tra | Kết quả |
|---|---|
| Overlap | Rủi ro cao nhất: Strategy (5) vs State (8) — đã khóa: 8 sở hữu khái niệm *transition*, 5 không nói về trạng thái. Decorator/Proxy (6) vs Adapter (7) — 7 chỉ có bảng phân biệt, không giải thích lại 6. Singleton (4) vs DI scope (3) — 3 sở hữu scope, 4 sở hữu pattern Singleton. Factory Method (4) vs Template Method (5) — 4 là nhà của Factory Method. Mediator (10) vs Facade (7) — 7 là che độ phức tạp một chiều, 10 là điều phối tương tác nhiều chiều. |
| Gaps | Đi 1 → 12 không có bước nhảy: lực (1) → cơ chế (2) → hướng phụ thuộc (3) → các cụm pattern (4–10) → phản biện (11) → tổng hợp (12). |
| Thứ tự phụ thuộc | Không có phụ thuộc ngược. Chương 0 viết cuối (phase 7) dù đánh số đầu — đúng theo pipeline. |
| Cân bằng | Dài nhất 2500 (6, 12) / ngắn nhất 1600 (7, 8, 11) ≈ 1.6× — trong ngưỡng 3×. Chương 0 (900) là điều hướng, không tính. |
| "So what" | Mỗi chương kết thúc bằng một quyết định người đọc tự làm được: 1 — đánh giá indirection có đáng không; 2 — nhận ra pattern nào ngôn ngữ đã làm thay; 3 — thiết kế hướng phụ thuộc + composition root; 4 — chọn cách khởi tạo; 5 — đặt phần thay đổi vào subclass/object/lambda; 6 — chọn cách bọc và tránh bẫy proxy; 7 — đặt ranh giới với code bên ngoài; 8 — chọn switch/State/state machine; 9 — giải expression problem theo hướng cần; 10 — quyết định mức decoupling sự kiện; 11 — gỡ pattern thừa; 12 — tự suy ra pattern từ yêu cầu. |

## 7. Chương kém chắc chắn nhất & phương án đã cân nhắc

- **Chương 7 (Adapter/Facade/Bridge)** — ghép hơi gượng; Bridge ít dùng. Phương án: nhập Adapter vào chương 6 ("bọc object"), bỏ Bridge xuống phụ lục C, Facade vào chương 11 (rủi ro god object). Giữ riêng vì câu hỏi "ranh giới với code bên ngoài" là quyết định rất hay gặp.
- **Chương 11 (anti-pattern)** — có thể rải vào mục 5/6 của từng chương thay vì chương riêng. Giữ riêng vì "khi nào gỡ pattern" là câu hỏi xuyên chương, và là câu phỏng vấn Senior phổ biến.
- **Chương 12 (case study)** — tốn công nhất, có thể bỏ nếu muốn gọn. Nhưng đây là chương duy nhất thực sự kiểm chứng tiêu chí "từ bản chất".
- **SOLID** — cân nhắc làm chương riêng; chọn nhét gọn vào chương 3 để không thành chương liệt kê nguyên lý.

## 8. Concept map (phase 3 — dùng cho 00-overview mục 0.2)

```mermaid
flowchart TD
  F["Lực thiết kế<br/>trục thay đổi (1)"] --> C["coupling / cohesion<br/>information hiding (1)"]
  C --> I["indirection (1)"]
  L["Cơ chế ngôn ngữ (2)<br/>dispatch · composition · closure · sum type"] --> I
  I --> D["Hướng phụ thuộc (3)<br/>DIP · DI · composition root"]
  D --> K["Tạo object (4)"]
  I --> B["Hành vi thay đổi (5)<br/>Strategy · Template Method · Command"]
  I --> W["Bọc hành vi (6)<br/>Decorator · Proxy · Chain"]
  W --> R["Ranh giới (7)<br/>Adapter · Facade · Bridge"]
  B --> S["Trạng thái (8)<br/>State · state machine"]
  L --> T["Cấu trúc cây (9)<br/>Composite · Visitor · Iterator"]
  B --> E["Sự kiện (10)<br/>Observer · Mediator"]
  K & B & W & R & S & T & E --> X["Khi pattern gây hại (11)"]
  X --> Z["Case study (12)"]
  I -. "trade-off: linh hoạt ↔ dễ đọc / dễ debug" .- X
  W -. "trade-off: không sửa code ↔ hành vi ẩn" .- D
  E -. "trade-off: decoupling tĩnh ↔ coupling thời gian/thứ tự ẩn" .- B
  S -. "trade-off: exhaustiveness ↔ mở rộng từ bên ngoài" .- T
```

Trục trade-off lặp lại xuyên bộ (khung cho mọi mục N.4): **linh hoạt thay đổi ↔ độ dễ đọc/debug** · **coupling tĩnh (thấy được) ↔ coupling động (ẩn)** · **thêm case ↔ thêm operation** · **compile-time safety ↔ runtime flexibility**.

## 9. Kết quả rà outline sau research (3.5)
- Không chương nào thành thừa; không cần chương mới. Thứ tự phụ thuộc giữ nguyên.
- Chỉnh nhỏ: chương 7 bỏ ví dụ JDBC-Bridge (nguồn yếu), dùng SLF4J làm case study ranh giới; ví dụ Bridge tự viết (thông báo × kênh gửi).
- Chương 6 dùng `Collections.unmodifiableList` làm ví dụ cho luận điểm "cùng cấu trúc, khác ý định", trình bày cả hai cách xếp loại (claim #53).
- Chương 4 nhắc JEP 468 với hedge, không dùng trong code.
