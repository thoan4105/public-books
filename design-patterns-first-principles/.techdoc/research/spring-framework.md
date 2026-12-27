---
topic: spring-framework
chapters: [3, 5, 6, 10]
date: 2026-09-23
---

# Research: spring-framework

## Questions to answer
- [x] Current GA versions of Spring Framework/Boot, Java baseline, which version to pin — Framework 7.0 (latest patch 7.0.9) / Boot 4.1 (latest patch 4.1.1, GA 2026-06-10) are the current stable GA pairing; Framework 7.1 / Boot 4.2 are upcoming (~Nov 2026, in milestone). Java 17 minimum baseline, Java 25 recommended.
- [x] Proxy defaults: core AOP JDK dynamic proxy vs CGLIB; Boot's `spring.aop.proxy-target-class` — Confirmed unchanged in Framework 7: JDK dynamic proxy is default when target implements an interface, CGLIB otherwise; Boot sets `spring.aop.proxy-target-class=true` by default since Boot 2.0.
- [x] Repackaged CGLIB vs ByteBuddy, CGLIB limitations — Spring still repackages CGLIB 3.3 as `org.springframework.cglib` (internal-only); no switch to ByteBuddy. Final classes/methods, private methods, and cross-package package-private methods cannot be proxied/advised by CGLIB.
- [x] Official doc on self-invocation limitation — docs.spring.io AOP proxying page and transaction docs both describe it; recommends AspectJ mode (weaving) or self-injection instead of self-calls.
- [x] Official guidance on constructor injection — docs.spring.io DI collaborators page: Spring team "generally advocates" constructor injection for mandatory deps; setter injection reserved for optional deps.
- [x] @TransactionalEventListener defaults & @EventListener async — Default phase AFTER_COMMIT; fallbackExecution defaults to false (event dropped if no active transaction); @EventListener is synchronous/same-thread by default, made async via @Async + @EnableAsync.
- [x] JdbcClient version, JdbcTemplate/TransactionTemplate status — JdbcClient introduced in Spring Framework 6.1 (paired with Boot 3.2); JdbcTemplate/NamedParameterJdbcTemplate still fully supported (needed for batch ops, stored procedures); TransactionTemplate remains current, unaffected.
- [x] ApplicationEventPublisher + rollback: plain @EventListener vs @TransactionalEventListener — Plain @EventListener fires synchronously inline with the transaction (before commit/rollback is known), so it still runs even if the transaction later rolls back; @TransactionalEventListener defers execution to the chosen transaction phase (default AFTER_COMMIT), so it is skipped on rollback (unless phase=AFTER_ROLLBACK).
- [x] Spring Security filter chain naming — Confirmed: DelegatingFilterProxy (servlet-container-registered filter) → FilterChainProxy (bean `springSecurityFilterChain`) → one or more SecurityFilterChain beans, each a chain of ordinary Servlet Filters.
- [ ] Did Framework 7 change core AOP default proxying mechanism away from JDK/CGLIB choice — not found as changed; only additive change is a new `@Proxyable` annotation for bean-level proxy-type hints (mentioned in a fetched snippet, not independently cross-verified against the official 7.0 release notes — see Could not verify).

## Findings

### Current versions and Java baseline
Spring Framework 7.0 reached GA on 2025-11-13 (per spring.io blog announcement), alongside Spring Boot 4.0. As of today (2026-09-23) the latest patch releases are Spring Framework 7.0.9 and Spring Boot 4.1.1 (released 2026-08-20); Spring Boot 4.1.0 GA'd 2026-06-10. Spring Boot 4.1.x still depends on the Spring Framework 7.0.x line (Boot's own upgrade-tracking issues show Boot 4.1 pulling Framework 7.0.9, while Framework 7.1.0-M1 is being integrated only starting with Boot 4.2.0-M1). So the current released, non-milestone pairing is **Spring Framework 7.0.x + Spring Boot 4.1.x**; Framework 7.1 / Boot 4.2 are still pre-GA as of this writing (Framework 7.1.0 wiki release notes exist as a working draft, commonly cited as targeting November 2026).
Java baseline: Spring Framework 7.x requires JDK 17 minimum, with JDK 25 (current LTS) recommended for production.
Recommendation for the doc: pin examples to **Spring Boot 4.1 / Spring Framework 7.0**, and add a footnote that 7.1/4.2 is the next line arriving around Nov 2026.
- Source: https://spring.io/blog/2025/11/13/spring-framework-7-0-general-availability/ ; https://spring.io/blog/2026/06/10/spring-boot-4/ ; https://spring.io/blog/2026/08/20/spring-boot-4-1-1-available-now/ ; https://github.com/spring-projects/spring-boot/issues/51240 ; https://github.com/spring-projects/spring-boot/issues/51123
- Confidence: medium (patch/pairing details triangulated from GitHub issue titles and blog dates rather than one single authoritative compatibility matrix page)
- Accessed: 2026-09-23

### AOP proxy defaults (Framework core vs Boot)
Spring Framework core AOP still auto-selects the proxy type: if the target bean implements at least one interface, a JDK dynamic proxy is created for those interfaces; if it implements no interface, a CGLIB subclass proxy is created. This is unchanged in Framework 7.0 per the current reference doc. Spring Boot's autoconfiguration overrides this default: `spring.aop.proxy-target-class` defaults to `true` in Spring Boot (since Boot 2.0), forcing CGLIB (class-based) proxies everywhere unless explicitly set to `false`.
- Source: https://docs.spring.io/spring-framework/reference/core/aop/proxying.html ; https://docs.spring.io/spring-boot/reference/features/aop.html ; https://github.com/spring-projects/spring-boot/issues/8786
- Confidence: high
- Accessed: 2026-09-23

### CGLIB still used, repackaged; not switched to ByteBuddy
Spring still bundles a repackaged, patched copy of CGLIB 3.3 under `org.springframework.cglib.*` inside spring-core, explicitly for internal use, to avoid classpath conflicts with app-level or third-party CGLIB. No evidence of a switch to ByteBuddy was found in current Framework 7 javadoc/reference docs. CGLIB limitations documented: cannot proxy final classes, cannot advise final methods, cannot advise private methods, and cannot advise package-private methods inherited from a different package; the Java Module System also blocks CGLIB proxying of JDK-internal (`java.lang`) types without `--add-opens`.
- Source: https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/cglib/core/package-summary.html ; https://docs.spring.io/spring-framework/reference/core/aop/proxying.html
- Confidence: high
- Accessed: 2026-09-23

### Self-invocation limitation (proxy-based AOP)
Both the general AOP proxying reference page and the declarative transaction management reference page document the same underlying limitation: because Spring AOP is proxy-based, only calls arriving through the proxy (external calls) are intercepted; a method calling another method on `this` inside the same object bypasses the proxy, so advice (including `@Transactional`) silently does not apply. The transaction docs explicitly quote: "self-invocation ... does not lead to an actual transaction at runtime even if the invoked method is marked with @Transactional." Official recommendations, in order of preference: (1) restructure code to avoid self-invocation (e.g., split into a separate collaborator bean), (2) switch to AspectJ mode (`@EnableTransactionManagement(mode = AdviceMode.ASPECTJ)`) which weaves bytecode instead of proxying, or (3) as a last resort, inject a self-reference or use `AopContext.currentProxy()` (docs explicitly call this "discouraged" and a coupling to the framework).
- Source: https://docs.spring.io/spring-framework/reference/core/aop/proxying.html ; https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html
- Confidence: high
- Accessed: 2026-09-23

### Constructor vs setter injection guidance
The official DI reference doc states the Spring team "generally advocates" constructor injection for mandatory collaborators, citing: components can be implemented as immutable objects, required dependencies are never null, and objects are returned to client code fully initialized. It further treats an excessively long constructor parameter list as a code smell signalling too many responsibilities. Setter injection is reserved for optional dependencies with sensible defaults, or cases needing later reconfiguration (e.g., JMX MBeans). The guidance frames it as pragmatic, not absolute: use whichever DI style fits the class, noting that some third-party classes without setters force constructor injection anyway.
- Source: https://docs.spring.io/spring-framework/reference/core/beans/dependencies/factory-collaborators.html
- Confidence: high
- Accessed: 2026-09-23

### @TransactionalEventListener and async @EventListener
`@TransactionalEventListener` binds an event listener to a phase of the surrounding transaction; the default phase is `AFTER_COMMIT`. Other phases: `BEFORE_COMMIT`, `AFTER_ROLLBACK`, `AFTER_COMPLETION` (fires regardless of outcome). If the event is published with no transaction currently active, the listener is **not** invoked by default — this is controlled by the `fallbackExecution` attribute, which defaults to `false`; setting it `true` makes the listener run immediately (in-line) when there is no transaction.
Plain `@EventListener` methods run synchronously, in the same thread as the publisher, as part of the normal call stack — so a slow listener blocks the publishing code. To make a listener asynchronous, annotate the listener method with `@Async` and add `@EnableAsync` on a configuration class (optionally naming a specific executor, e.g. `@Async("myExecutor")`). One documented caveat found in secondary sources: combining `@Async` with `@TransactionalEventListener` is risky if the listener needs the original transaction's context (e.g., lazily-loaded entities), since the async thread no longer has that transactional/thread-bound context.
No Framework 7-specific behavior change to these annotations was found in the sources checked; the mechanism appears stable across 6.x → 7.0.
- Source: https://docs.spring.io/spring-framework/reference/data-access/transaction/event.html ; https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/context/event/EventListener.html
- Confidence: medium (the @Async/@EventListener interaction caveat and "no Framework 7 change" conclusion rely partly on secondary blog sources, not a single official page)
- Accessed: 2026-09-23

### JdbcClient, JdbcTemplate, TransactionTemplate
`JdbcClient` was introduced in Spring Framework 6.1 (paired with Spring Boot 3.2) as a fluent facade unifying `JdbcTemplate` and `NamedParameterJdbcTemplate` behind a chainable API (`.sql(...).param(...).query(...)` style). It does not replace `JdbcTemplate`: batch operations and stored-procedure calls still require the older `JdbcTemplate`/`NamedParameterJdbcTemplate` APIs. `TransactionTemplate` is unaffected by this change and remains the current programmatic-transaction API in Framework 7.
- Source: https://www.baeldung.com/spring-6-jdbcclient-api ; general corroboration from multiple independent blog posts (foojay.io, sivalabs.in) describing the same Spring 6.1 introduction date
- Confidence: medium (no docs.spring.io reference/javadoc page was directly fetched for JdbcClient's introduction version; corroborated across several independent secondary sources but not an official Spring blog/release note)
- Accessed: 2026-09-23

### Events and transaction rollback: plain vs transactional listener
A plain `@EventListener` handler executes synchronously and immediately when the event is published, as part of the same call stack as the code that published it — this typically happens *before* the enclosing transaction's outcome (commit or rollback) is known. Consequently, if the transaction later rolls back, a plain listener has already run and cannot be "undone" — it may act on data that never actually gets persisted. `@TransactionalEventListener` addresses this by registering the event to fire only once the transaction reaches a chosen phase; with the default `AFTER_COMMIT` phase, the listener is guaranteed to run only if the transaction actually committed, and will not run at all if the transaction rolls back (unless `AFTER_ROLLBACK` or `AFTER_COMPLETION` phase is chosen instead).
- Source: https://docs.spring.io/spring-framework/reference/data-access/transaction/event.html
- Confidence: high
- Accessed: 2026-09-23

### Spring Security filter chain architecture
Confirmed terminology and layering from the official Spring Security reference: Spring Security's servlet support is built entirely on standard Servlet `Filter`s. `DelegatingFilterProxy` is a plain servlet filter (registered with the container, e.g. via Boot autoconfiguration) that delegates to a Spring-managed bean implementing `Filter` — this lets Spring beans participate in the servlet filter chain despite being created after the container's filter registration phase. Spring Boot registers a bean named `springSecurityFilterChain`, which is of type `FilterChainProxy`. `FilterChainProxy` is itself a `Filter` that delegates further to one or more `SecurityFilterChain` beans, each of which defines an ordered list of Spring Security filters and a request matcher deciding whether that chain applies; an application can define multiple `SecurityFilterChain`s for different URL patterns.
- Source: https://docs.spring.io/spring-security/reference/servlet/architecture.html
- Confidence: high
- Accessed: 2026-09-23

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Which Framework version Boot 4.1 actually ships with | GitHub issue "Upgrade to Spring Framework 7.0.9" (#51240, spring-boot repo) implies Boot 4.1.x → Framework 7.0.9 | GitHub issue "Upgrade to Spring Framework 7.1.0-M1" (#51123) is filed against Boot 4.2.0-M1, not 4.1 | No conflict once read carefully — both agree Boot 4.1 = Framework 7.0.x, Boot 4.2 (future) = Framework 7.1. Listed here because an initial search summary implied 7.1 might already ship with 4.1; that was wrong on first read and had to be corrected via issue numbers/milestones. |

## Could not verify
- Existence and exact semantics of a new `@Proxyable(INTERFACES/TARGET_CLASS)` bean-level annotation "added in Spring 7.0" for per-bean proxy-type control — appeared only in one WebFetch summary of the AOP proxying reference page and was not independently cross-checked against the official Spring Framework 7.0 release notes or Javadoc. Queries tried: "Spring Framework 7 minimum Java version baseline Java 17" (incidental hit only), no dedicated second-angle query was run due to budget (one lookup per question policy). Recommendation: drop from the doc, or mention only with explicit hedging ("reportedly added in 7.0, unverified") and a TODO to check the official 7.0 release notes page directly before publishing.
- Exact GA/scheduled date for Spring Framework 7.1.0 / Spring Boot 4.2.0 (commonly cited informally as "November 2026" in secondary sources, but no official spring.io blog announcement was fetched confirming a fixed date as of 2026-09-23). Queries tried: "Spring Framework 7.1 release notes 2026". Recommendation: write with hedging ("expected around Nov 2026, unconfirmed") or omit a specific date entirely.

## Implications for the documentation
- The doc should pin all code examples to **Spring Boot 4.1 / Spring Framework 7.0** (Java 17 baseline, mentioning Java 25 as the recommended runtime) rather than assuming 7.1/4.2 are already GA — this corrects an initial assumption in the brief that 7.1/4.1 might already be current; in fact 4.1 is current but still pairs with Framework 7.0.x, not 7.1.
- For the AOP/proxy chapter (likely ch. 3 or 5), it's worth explicitly separating "Spring Framework core default" (JDK proxy if interface present, else CGLIB) from "Spring Boot's opinionated default" (`spring.aop.proxy-target-class=true`, i.e., CGLIB-first) — many readers conflate the two, and this is a good opportunity to illustrate "framework mechanism vs. opinionated starter default" as a design-pattern-adjacent lesson.
- The self-invocation limitation is a strong concrete illustration for a Proxy-pattern chapter (probably ch. 5 or 6) — it directly demonstrates the proxy pattern's structural limitation (calls to `this` never pass through the wrapper), independent of Spring, and is officially documented for both generic AOP and `@Transactional` specifically, so it can be cited with confidence.
- The events chapter (likely ch. 6 or 10, Observer pattern) should clearly contrast plain `@EventListener` (synchronous, transaction-unaware, potential "acts on data that may be rolled back" bug) against `@TransactionalEventListener` (phase-bound, default AFTER_COMMIT, silently dropped if no transaction and fallbackExecution=false) — this fallbackExecution default-false gotcha is a good "hidden default" callout for the doc's design-pattern-caveats style.
