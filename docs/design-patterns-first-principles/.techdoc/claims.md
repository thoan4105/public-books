# Claim Ledger

Loại: `fact-external` (cần nguồn) | `fact-stable` | `derived` | `opinion`
Trạng thái: `verified` | `unverified` | `reasoned` | `opinion`

Mã nguồn [Sxx] tương ứng bảng nguồn cuối file — phase 7 sinh appendix-b từ đây.

| # | Claim | Loại | Nguồn | Chương | Trạng thái |
|---|-------|------|-------|--------|------------|
| 1 | Câu định nghĩa pattern "Each pattern describes a problem which occurs over and over again…" là của Alexander trong *A Pattern Language* (1977), GoF trích ở chương 1 | fact-external | S01, S03 | 1 | verified |
| 2 | Parnas 1972 (CACM 15(12)) đề xuất phân rã module theo quyết định thiết kế dễ thay đổi (information hiding), thay vì theo bước xử lý | fact-external | S02 | 1 | verified |
| 3 | GoF phát hành 10/1994, trang copyright ghi 1995; 4 tác giả Gamma, Helm, Johnson, Vlissides | fact-external | S03 | 1 | verified |
| 4 | GoF định nghĩa pattern gồm 4 yếu tố: name, problem, solution, consequences | fact-external | S03 | 1 | verified |
| 5 | "Program to an interface, not an implementation" và "Favor object composition over class inheritance" nằm trong phần "How Design Patterns Solve Design Problems" chương 1 GoF | fact-external | S03 | 1, 2 | verified |
| 6 | Norvig 1996: 16/23 pattern GoF có cách hiện thực đơn giản hơn về chất trong Lisp/Dylan, ít nhất với một số cách dùng | fact-external | S04 | 2 | verified (medium — chưa đối chiếu từng chữ slide gốc) |
| 7 | Norvig phân loại theo cơ chế: first-class types (Abstract Factory, Flyweight, Factory Method, State, Proxy, Chain), first-class functions (Command, Strategy, Template Method, Visitor), macro (Interpreter, Iterator) | fact-external | S04 | 2 | verified (medium) |
| 8 | Thuật ngữ fragile base class được nghiên cứu hệ thống bởi Mikhajlov & Sekerinski, ECOOP'98 | fact-external | S05 | 2 | verified |
| 9 | Effective Java 3e Item 18 "Favor composition over inheritance", ví dụ InstrumentedHashSet đếm sai vì `addAll` gọi `add` | fact-external | S06 | 2 | verified |
| 10 | Effective Java 3e Item 19 "Design and document for inheritance or else prohibit it" | fact-external | S06 | 2, 5 | verified |
| 11 | Records: JEP 395, GA JDK 16 | fact-external | S10 | 2 | verified |
| 12 | Sealed classes: JEP 409, GA JDK 17 | fact-external | S11 | 2, 8, 9 | verified |
| 13 | Pattern matching for instanceof: JEP 394, GA JDK 16 | fact-external | S12 | 2 | verified |
| 14 | Record patterns: JEP 440, GA JDK 21 | fact-external | S13 | 2, 9 | verified |
| 15 | Pattern matching for switch: JEP 441, GA JDK 21; switch expression và switch statement dùng pattern đều phải exhaustive | fact-external | S14 | 2, 8, 9 | verified |
| 16 | Thêm permitted subtype mới vào sealed type làm switch exhaustive (không có default) cũ ngừng compile — đây là thiết kế có chủ đích | fact-external | S14, S15 | 8, 9 | verified |
| 17 | Compiler sinh default ngầm ném `MatchException` khi runtime gặp subtype không biết (separate compilation) | fact-external | S14 | 8, 9 | verified |
| 18 | JEP 468 (derived record creation / withers) tồn tại; đã vào bản JDK nào (kể cả preview) không xác nhận được — nguồn research nói JDK 23, reviewer phản bác | fact-external | S16 | 4 | unverified — chỉ nêu JEP tồn tại, không nêu phiên bản |
| 19 | JDK 25 là LTS hiện hành (GA 09/2025); JDK 26 GA 03/2026 | fact-external | S17 | 2 | verified (medium) |
| 20 | `java.util.Observable`/`Observer` deprecated since 9; lý do: event model hạn chế, thứ tự notify không xác định, state change không tương ứng 1-1 với notification | fact-external | S18 | 10 | verified |
| 21 | Double-checked locking chỉ đúng với `volatile` dưới memory model JSR-133 (Java 5+); lợi ích hiệu năng phần lớn mất đi | fact-external | S19 | 4 | verified |
| 22 | `ServiceLoader`: `uses`/`provides … with` trong module-info, hoặc `META-INF/services` trên classpath; provider có thể có static `provider()` | fact-external | S20 | 3 | verified |
| 23 | `Proxy.newProxyInstance` chỉ proxy được interface | fact-external | S21 | 6 | verified |
| 24 | `List.of` từ Java 9, `HttpClient.newBuilder` từ Java 11 | fact-external | S22 | 4 | verified |
| 25 | Kotlin class delegation `class Derived(b: Base) : Base by b` | fact-external | S23 | 2, 6 | verified |
| 26 | Go: type thỏa interface ngầm, không có `implements` | fact-external | S24 | 2 | verified |
| 27 | TypeScript: tương thích kiểu theo cấu trúc (structural) | fact-external | S25 | 2 | verified |
| 28 | Expression problem: Wadler, email java-genericity 12/11/1998 — thêm case và thêm hàm mà không biên dịch lại code cũ, giữ static type safety | fact-external | S07 | 9 | verified |
| 29 | Intent của Visitor theo GoF: định nghĩa operation mới mà không đổi class của element | fact-external | S03 | 9 | verified |
| 30 | Bản hiện hành: Spring Framework 7.0.x + Spring Boot 4.1.x; baseline Java 17 | fact-external | S30, S31 | 3, 5, 6, 10 | verified (medium) |
| 31 | Spring Framework 7.1 / Boot 4.2 dự kiến ~11/2026 | fact-external | — | — | unverified — không nêu ngày |
| 32 | Spring core AOP: JDK dynamic proxy nếu target có interface, không thì CGLIB | fact-external | S32 | 6 | verified |
| 33 | Spring Boot mặc định `spring.aop.proxy-target-class=true` (từ Boot 2.0) → CGLIB | fact-external | S33 | 6 | verified |
| 34 | Spring repackage CGLIB dưới `org.springframework.cglib`; CGLIB không proxy được final class, không advise final/private method | fact-external | S32, S34 | 6 | verified |
| 35 | `@Proxyable` annotation mới trong Spring 7.0 | fact-external | — | — | unverified — bỏ, không đề cập |
| 36 | Self-invocation bỏ qua proxy → `@Transactional` không có hiệu lực; docs khuyên tách bean, hoặc AspectJ mode; self-inject/`AopContext` là không khuyến khích | fact-external | S32, S35 | 6 | verified |
| 37 | Spring team "generally advocates" constructor injection cho dependency bắt buộc (lý do: bất biến, không null, khởi tạo đầy đủ); setter cho dependency tùy chọn; constructor quá dài là code smell | fact-external | S36 | 3 | verified |
| 38 | `@TransactionalEventListener` mặc định phase AFTER_COMMIT; `fallbackExecution=false` → không chạy nếu không có transaction | fact-external | S37 | 10 | verified |
| 39 | `@EventListener` đồng bộ, cùng thread; async qua `@Async` + `@EnableAsync` | fact-external | S37, S38 | 10 | verified |
| 40 | `@EventListener` thường chạy trước khi biết commit/rollback → có thể xử lý dữ liệu sẽ bị rollback | derived | từ #39 + cơ chế transaction | 10 | reasoned |
| 41 | `JdbcClient` giới thiệu ở Spring Framework 6.1; `JdbcTemplate`/`TransactionTemplate` vẫn được hỗ trợ | fact-external | S39 | 5 | verified (medium — nguồn thứ cấp) |
| 42 | Spring Security: `DelegatingFilterProxy` → `FilterChainProxy` (bean `springSecurityFilterChain`) → một hoặc nhiều `SecurityFilterChain` | fact-external | S40 | 6 | verified |
| 43 | Martin 2000 "Design Principles and Design Patterns" nêu 5 nguyên lý sau thành SOLID | fact-external | S50 | 3 | verified |
| 44 | Acronym "SOLID" do Michael Feathers đặt ~2004 | fact-external | S51 | 3 | unverified — viết "thường được cho là" |
| 45 | DIP: Martin, C++ Report 05/1996, hai phát biểu (high-level không phụ thuộc low-level; abstraction không phụ thuộc detail) | fact-external | S52 | 3 | verified |
| 46 | Fowler 2004: Service Locator và DI đều hợp lệ; khác nhau ở ai khởi xướng việc nối; DI phù hợp hơn cho code tái sử dụng | fact-external | S53 | 3 | verified |
| 47 | Seemann 2010: Service Locator là anti-pattern vì giấu dependency khỏi API công khai, lỗi thiếu dependency thành lỗi runtime | fact-external | S54 | 3 | verified |
| 48 | Effective Java 3e Item 1 static factory, Item 2 builder, Item 3 singleton private ctor / enum | fact-external | S06 | 4 | verified |
| 49 | Kerievsky 2004: tiến tới pattern bằng chuỗi refactoring nhỏ; refactor ra khỏi pattern cũng hợp lệ | fact-external | S55 | 11, 12 | verified |
| 50 | Catalog Refactoring 2e có: Replace Superclass with Delegate, Replace Subclass with Delegate, Inline Class, Replace Conditional with Polymorphism, Replace Type Code with Subclasses, Collapse Hierarchy; hai refactoring "with Delegate" mới ở 2e (động cơ của Fowler: không khẳng định) | fact-external | S56 | 8, 11 | verified |
| 51 | SLF4J = Simple Logging Facade for Java; từ 2.0.0 tìm `SLF4JServiceProvider` qua ServiceLoader thay cho `StaticLoggerBinder` của 1.7.x; provider 1.7.x và API 2.x không tương thích nhau; không có provider thì rơi về NOP | fact-external | S57 | 7 | verified |
| 52 | JDBC DriverManager/Driver là ví dụ Bridge | fact-external | — | 7 | unverified — không dùng |
| 53 | `Collections.unmodifiableList` là Decorator hay Proxy — các nguồn bất đồng, không có nguồn authoritative | fact-external | S58 (xung đột) | 6 | verified-as-contested — trình bày như ví dụ cho luận điểm "cùng cấu trúc, khác ý định" |
| 54 | YAGNI xuất phát từ cộng đồng XP; Fowler kể Kent Beck nói trong dự án C3; Wikipedia gắn với nhóm sáng lập XP gồm Ron Jeffries | fact-external | S59, S60 | 11 | verified (attribution cá nhân: hedge) |
| 55 | Fowler phân biệt presumptive feature (YAGNI chống) với enabling practice như refactoring/test (YAGNI không chống) | fact-external | S59 | 11 | verified |
| 56 | `java.io` stream wrapping (`BufferedInputStream` quanh `FileInputStream`) là Decorator | fact-stable | — | 6 | reasoned (cấu trúc cùng interface + forward + thêm hành vi) |
| 57 | Inheritance là dạng coupling mạnh nhất giữa hai class vì subclass phụ thuộc cả chi tiết cài đặt của lớp cha | derived | từ #8, #9 | 2 | reasoned |
| 58 | Sealed + switch exhaustive giải phía "thêm operation" của expression problem, Visitor giải phía đó trong ngôn ngữ không có sum type | derived | từ #15, #16, #28 | 9 | reasoned |
| 59 | Luận điểm 12 chương (plan.md) | opinion | — | 1–12 | opinion |
| 60 | Từ Spring Boot 2.6 circular reference bị cấm mặc định; bật lại bằng `spring.main.allow-circular-references=true` | fact-external | S61 | 3 | verified (phase 5) |
| 62 | JEP 361: switch expression final ở JDK 14; switch expression trên enum phải phủ mọi hằng (compiler chèn default ngầm cho thay đổi lúc runtime) | fact-external | S63 | 2 | verified (phase 5) |
| 63 | `TransactionSynchronization.afterCommit`: data access lúc này vẫn "tham gia" transaction gốc, không commit nữa — dùng REQUIRES_NEW; RuntimeException lan về caller | fact-external | S64 | 10 | verified (phase 5) |
| 64 | `beforeCommit`: exception lan về commit caller và gây rollback | fact-external | S64 | 10 | verified (phase 5) |
| 65 | TransactionPhase: BEFORE_COMMIT, AFTER_COMMIT (mặc định), AFTER_ROLLBACK, AFTER_COMPLETION | fact-external | S37 | 10 | verified (phase 5) |
| 66 | `@Async` trên listener có hiệu lực vì listener được gọi qua proxy của bean (suy từ cơ chế chương 6); tài liệu transaction events không bàn tổ hợp này | derived | từ #32, #39 | 10 | reasoned |
| 61 | Jakarta Persistence: không có `@Enumerated` hoặc không chỉ định thì EnumType mặc định là ORDINAL | fact-external | S63 | JEP 361: Switch Expressions | https://openjdk.org/jeps/361 | 2026-09-23 |
| S64 | Spring javadoc — `TransactionSynchronization` | https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/transaction/support/TransactionSynchronization.html | 2026-09-23 |
| S62 | 5 | verified (phase 5) |

## Bảng nguồn

| Mã | Nguồn | URL | Truy cập |
|---|---|---|---|
| S01 | Alexander, Ishikawa, Silverstein — *A Pattern Language*, Oxford UP, 1977 | (sách; trích qua S03) | — |
| S02 | Parnas — "On the Criteria To Be Used in Decomposing Systems into Modules", CACM 15(12), 1972 | https://dl.acm.org/doi/10.1145/361598.361623 | 2026-09-23 |
| S03 | Gamma, Helm, Johnson, Vlissides — *Design Patterns*, Addison-Wesley, 1994 (chương 1) | https://www.cs.virginia.edu/~horton/cs494/info/gof-chap1.pdf | 2026-09-23 |
| S04 | Norvig — "Design Patterns in Dynamic Languages", 1996 | https://norvig.com/design-patterns/ | 2026-09-23 |
| S05 | Mikhajlov, Sekerinski — "A Study of the Fragile Base Class Problem", ECOOP'98 | https://link.springer.com/chapter/10.1007/BFb0054099 | 2026-09-23 |
| S06 | Bloch — *Effective Java*, 3rd ed., 2018 | https://www.oreilly.com/library/view/effective-java-3rd/9780134686097/ | 2026-09-23 |
| S07 | Wadler — "The Expression Problem", 1998 | https://homepages.inf.ed.ac.uk/wadler/papers/expression/expression.txt | 2026-09-23 |
| S10 | JEP 395: Records | https://openjdk.org/jeps/395 | 2026-09-23 |
| S11 | JEP 409: Sealed Classes | https://openjdk.org/jeps/409 | 2026-09-23 |
| S12 | JEP 394: Pattern Matching for instanceof | https://openjdk.org/jeps/394 | 2026-09-23 |
| S13 | JEP 440: Record Patterns | https://openjdk.org/jeps/440 | 2026-09-23 |
| S14 | JEP 441: Pattern Matching for switch | https://openjdk.org/jeps/441 | 2026-09-23 |
| S15 | Project Amber — Exhaustiveness guide | https://openjdk.org/projects/amber/guides/exhaustiveness-guide | 2026-09-23 |
| S16 | JEP 468: Derived Record Creation (Preview) | https://openjdk.org/jeps/468 | 2026-09-23 |
| S17 | OpenJDK JDK 26 project page | https://openjdk.org/projects/jdk/26/ | 2026-09-23 |
| S18 | Javadoc `java.util.Observable` | https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/Observable.html | 2026-09-23 |
| S19 | Manson, Pugh — JSR-133 FAQ | https://www.cs.umd.edu/~pugh/java/memoryModel/jsr-133-faq.html | 2026-09-23 |
| S20 | Javadoc `java.util.ServiceLoader` | https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/ServiceLoader.html | 2026-09-23 |
| S21 | Javadoc `java.lang.reflect.Proxy` | https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/reflect/Proxy.html | 2026-09-23 |
| S22 | Javadoc `java.util.List`, `java.net.http.HttpClient` | https://docs.oracle.com/en/java/javase/21/docs/api/java.net.http/java/net/http/HttpClient.html | 2026-09-23 |
| S23 | Kotlin docs — Delegation | https://kotlinlang.org/docs/delegation.html | 2026-09-23 |
| S24 | A Tour of Go — Interfaces are implemented implicitly | https://go.dev/tour/methods/10 | 2026-09-23 |
| S25 | TypeScript Handbook — Type Compatibility | https://www.typescriptlang.org/docs/handbook/type-compatibility.html | 2026-09-23 |
| S30 | Spring blog — Spring Framework 7.0 GA | https://spring.io/blog/2025/11/13/spring-framework-7-0-general-availability/ | 2026-09-23 |
| S31 | Spring blog — Spring Boot 4.1.1 | https://spring.io/blog/2026/08/20/spring-boot-4-1-1-available-now/ | 2026-09-23 |
| S32 | Spring Framework reference — Proxying Mechanisms | https://docs.spring.io/spring-framework/reference/core/aop/proxying.html | 2026-09-23 |
| S33 | Spring Boot reference — AOP | https://docs.spring.io/spring-boot/reference/features/aop.html | 2026-09-23 |
| S34 | Spring javadoc — `org.springframework.cglib` | https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/cglib/core/package-summary.html | 2026-09-23 |
| S35 | Spring reference — Using @Transactional | https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html | 2026-09-23 |
| S36 | Spring reference — Dependency Injection | https://docs.spring.io/spring-framework/reference/core/beans/dependencies/factory-collaborators.html | 2026-09-23 |
| S37 | Spring reference — Transaction-bound Events | https://docs.spring.io/spring-framework/reference/data-access/transaction/event.html | 2026-09-23 |
| S38 | Spring javadoc — `@EventListener` | https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/context/event/EventListener.html | 2026-09-23 |
| S39 | Baeldung — Spring 6.1 JdbcClient API | https://www.baeldung.com/spring-6-jdbcclient-api | 2026-09-23 |
| S40 | Spring Security reference — Servlet Architecture | https://docs.spring.io/spring-security/reference/servlet/architecture.html | 2026-09-23 |
| S50 | Martin — "Design Principles and Design Patterns", 2000 | https://staff.cs.utu.fi/~jounsmed/doos_06/material/DesignPrinciplesAndPatterns.pdf | 2026-09-23 |
| S51 | Wikipedia — SOLID | https://en.wikipedia.org/wiki/SOLID | 2026-09-23 |
| S52 | Martin — "The Dependency Inversion Principle", C++ Report, 1996 | https://www.cs.utexas.edu/~downing/papers/DIP-1996.pdf | 2026-09-23 |
| S53 | Fowler — "Inversion of Control Containers and the Dependency Injection pattern", 2004 | https://martinfowler.com/articles/injection.html | 2026-09-23 |
| S54 | Seemann — "Service Locator is an Anti-Pattern", 2010 | https://blog.ploeh.dk/2010/02/03/ServiceLocatorisanAnti-Pattern/ | 2026-09-23 |
| S55 | Kerievsky — *Refactoring to Patterns*, 2004 | https://www.industriallogic.com/papers/rtp015.pdf | 2026-09-23 |
| S56 | Fowler — Refactoring catalog (2nd ed.) | https://refactoring.com/catalog/ | 2026-09-23 |
| S57 | SLF4J FAQ | https://www.slf4j.org/faq.html | 2026-09-23 |
| S58 | (xung đột, không có nguồn authoritative — xem research/practice-sources.md) | — | 2026-09-23 |
| S59 | Fowler — "Yagni", 2015 | https://martinfowler.com/bliki/Yagni.html | 2026-09-23 |
| S60 | Wikipedia — You aren't gonna need it | https://en.wikipedia.org/wiki/You_aren%27t_gonna_need_it | 2026-09-23 |
| S61 | Spring Boot 2.6 Release Notes | https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-2.6-Release-Notes | 2026-09-23 |
| S63 | JEP 361: Switch Expressions | https://openjdk.org/jeps/361 | 2026-09-23 |
| S64 | Spring javadoc — `TransactionSynchronization` | https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/transaction/support/TransactionSynchronization.html | 2026-09-23 |
| S62 | Jakarta Persistence 3.1 javadoc — `@Enumerated` | https://jakarta.ee/specifications/persistence/3.1/apidocs/jakarta.persistence/jakarta/persistence/enumerated | 2026-09-23 |
