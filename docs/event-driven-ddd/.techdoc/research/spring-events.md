---
topic: spring-events
chapters: [5, 7, 15]
date: 2026-10-08
---

# Research: Spring events, Data domain events, jMolecules, Spring Modulith

## Questions to answer
- [x] Q1 versions — Java 25 is LTS (GA 2025-09-16); Boot 4.1.1 is the current GA (4.0.0 released 2025-11-20); Boot 4 min Java 17, supports up to 26; Framework 7.0.9+. Baseline recommendation: Java 25 + Boot 4.1.x.
- [x] Q2 @TransactionalEventListener — phases, default AFTER_COMMIT, fallbackExecution=false; resources still bound in after-completion phases.
- [x] Q3 Spring Data domain events — published on save/saveAll/delete*; NOT on deleteById.
- [x] Q4 jMolecules — both `@DomainEvent` annotation and `DomainEvent` interface exist; jmolecules-events 2.0.1.
- [x] Q5 Modulith registry — see findings; current 2.1.1; keys confirmed.
- [x] Q6 Modulith verify/Documenter — API names confirmed.

## Findings

### Versions (Q1)
- Spring Boot project page shows latest GA = 4.1.1. Boot 4.0.0 was released 2025-11-20, built on Spring Framework 7, baseline Java 17 with first-class Java 25 support.
- Boot 4.1.1 system requirements: Java 17 minimum, compatible up to Java 26; Spring Framework 7.0.9+; Maven 3.6.3+; Gradle 8.14+ / 9.x; Tomcat 11 / Jetty 12.1 (Servlet 6.1); GraalVM 25 for native.
- Java 25 GA 2025-09-16, LTS, succeeds Java 21. Next LTS: Java 29 expected Sept 2027 (per java.com/releases via search snippet; secondary).
- Recommendation: examples on Java 25 + Spring Boot 4.1.x (state "Java 17+ works"; records/sealed interfaces for events are fine on 17+). Avoid Java 25-only features in snippets.
- Source: https://spring.io/projects/spring-boot ; https://docs.spring.io/spring-boot/system-requirements.html ; https://spring.io/blog/2025/11/20/spring-boot-4-0-0-available-now
- Confidence: high (Boot), medium (Java LTS dates, from search results)
- Accessed: 2026-10-08

### @TransactionalEventListener (Q2)
- Phases: BEFORE_COMMIT, AFTER_COMMIT (default), AFTER_ROLLBACK, AFTER_COMPLETION (commit or rollback).
- fallbackExecution default false: if there is no active transaction, the event is discarded; set true to process anyway.
- Javadoc warning: in AFTER_COMMIT/AFTER_ROLLBACK/AFTER_COMPLETION the transaction has finished but transactional resources may still be bound; data-access code in the listener still participates in the original (completed) transaction, so its changes are NOT committed. Hence writes in the listener need a new transaction (`@Transactional(propagation = REQUIRES_NEW)`), the reasoning given by Javadoc; the explicit "use REQUIRES_NEW" advice comes from the known pattern, and Modulith's `@ApplicationModuleListener` is built on exactly it.
- Since 6.1: works with thread-bound (PlatformTransactionManager) and reactive (ReactiveTransactionManager; needs TransactionalEventPublisher with context in event) transactions. Supports @Order and SpEL `condition`, optional `id`.
- Reference doc cautions about combining with @Async (executes outside the transaction context, on another thread).
- Could not find a specific 7.0 change to the annotation semantic in fetched pages (see Could not verify). Note: Spring has historically rejected @Transactional on @TransactionalEventListener methods unless propagation is REQUIRES_NEW or NOT_SUPPORTED (validated in TransactionalEventListenerFactory/ 6.x); not confirmed this session.
- Source: https://docs.spring.io/spring-framework/reference/data-access/transaction/event.html ; https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/transaction/event/TransactionalEventListener.html
- Confidence: high (phases/defaults/warning), low (the @Transactional restriction)
- Accessed: 2026-10-08

### Spring Data domain events (Q3)
- `@DomainEvents` method (no args, returns one event or a collection) is invoked by repository `save(..)`, `saveAll(..)`, `delete(..)`, `deleteAll(..)`, `deleteAllInBatch(..)`, `deleteInBatch(..)`. `@AfterDomainEventPublication` callback runs after publishing, typically to clear the event list. `deleteById(..)` does NOT publish (aggregate may not be loaded).
- Events are published via ApplicationEventPublisher during the repository call, i.e. inside the surrounding transaction, which is why @TransactionalEventListener/Modulith registry work with them. `AbstractAggregateRoot` (`registerEvent`, `andEvent`) implements these annotations: foundational, not re-fetched this session.
- Source: https://docs.spring.io/spring-data/commons/reference/repositories/core-domain-events.html
- Confidence: high
- Accessed: 2026-10-08

### jMolecules (Q4)
- jmolecules-events has both: `org.jmolecules.event.types.DomainEvent` (marker interface, @Stereotype) and `org.jmolecules.event.annotation.DomainEvent` (annotation, RUNTIME, TYPE, attributes `namespace` and `name`). Latest jmolecules-events on Maven Central: 2.0.1 (2025-11-20); jmolecules-bom latest 2025.0.2 (2025-12-19). Metadata checked 2026-10-08 via maven-metadata.xml (may have newer after fetch caching).
- Source: https://github.com/xmolecules/jmolecules ; raw DomainEvent.java sources ; https://repo.maven.apache.org/maven2/org/jmolecules/jmolecules-events/maven-metadata.xml
- Confidence: high
- Accessed: 2026-10-08

### Spring Modulith event publication registry (Q5)
- Current version on project page: 2.1.1. 2.0 GA released 2025-11-21 (baseline Boot 4 / Framework 7; parallel 1.4.5 and 1.3.11 maintenance releases). 2.0 added a publication lifecycle, Jackson 3 serialization, serialized externalization, startup structure verification, module-specific Flyway migrations.
- `@ApplicationModuleListener` = `@Async` + `@Transactional(REQUIRES_NEW)` + `@TransactionalEventListener`.
- Mechanism: on publication within the transaction, the registry writes one entry per interested transactional listener (status PUBLISHED); on listener execution status goes PROCESSING; success -> COMPLETED; failure -> remains/FAILED for retry. States per current docs: PUBLISHED, PROCESSING, COMPLETED, FAILED, RESUBMITTED.
- Config keys (current docs): `spring.modulith.events.completion-mode` = UPDATE (default) | DELETE | ARCHIVE; `spring.modulith.events.republish-outstanding-events-on-restart` (true to enable); `spring.modulith.events.staleness.published|processing|resubmitted` (durations, 0 = disabled; stale entries marked FAILED); `spring.modulith.events.registry-trigger-annotation`; `spring.modulith.events.externalization.mode` = direct | outbox; `spring.modulith.events.externalization.serialize-externalization`.
- APIs (spring-modulith-events-api): `CompletedEventPublications`, `IncompleteEventPublications`, `FailedEventPublications` (2.0+); `ResubmissionOptions` (batch size, min age, filter).
- Externalization: `@Externalized("target::routingKey")` (SpEL allowed in key); artifacts spring-modulith-events-kafka / -amqp / -jms / -messaging; `EventExternalizationConfiguration.externalizing()` builder. Outbox mode via starters `spring-modulith-starter-namastack` or `-jobrunr`. Starters: spring-modulith-starter-jpa/jdbc/mongodb/neo4j.
- Source: https://docs.spring.io/spring-modulith/reference/events.html ; https://spring.io/blog/2025/11/21/spring-modulith-2-0-ga-1-4-5-and-1-3-11-released/ ; https://spring.io/projects/spring-modulith
- Confidence: high (keys, states from current docs); medium (which feature arrived in 1.3 vs 1.4; not verified, see below)
- Accessed: 2026-10-08

### Modulith verification and documentation (Q6)
- `ApplicationModules.of(Application.class).verify()`; programmatic: `.detectViolations().filter(..).throwIfPresent()`; `VerificationOptions.defaults().withAdditionalVerifications(...)`; jMolecules ArchUnit rules via `JMoleculesArchitectureRules.ensureHexagonal(VerificationDepth.STRICT)`. Rules: no cycles, access via API packages only, optional `allowedDependencies`.
- Documenter: `new Documenter(modules)` with `writeModulesAsPlantUml()`, `writeIndividualModulesAsPlantUml()`, `writeModuleCanvases()`, `writeDocumentation()` (all + all-docs.adoc), `writeAggregatingDocument()`; `DiagramOptions.defaults().withStyle(DiagramStyle.UML)` (C4 default). Output in `spring-modulith-docs` under build dir.
- Module detection: direct sub-packages of main package; `@ApplicationModule`, `@NamedInterface`, `@Modulithic`, open modules, nested modules (1.3+).
- Source: https://docs.spring.io/spring-modulith/reference/verification.html ; .../documentation.html ; .../fundamentals.html
- Confidence: high
- Accessed: 2026-10-08

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Next Java LTS | java.com/releases snippet: Java 29, Sept 2027 | some sources mention 27 | Two-year cadence implies 29; avoid mentioning in docs |

## Could not verify
- Spring Framework 7 specific changes to @TransactionalEventListener (e.g. @Async/@Transactional restrictions) — queries: "Java 25 LTS Spring Boot 4.0 release Spring Framework 7 transactional event listener changes" — recommendation: write with hedging, cite Javadoc warning only.
- Which feature landed in Modulith 1.3 vs 1.4 (staleness, resubmission) — wiki release notes page returned only home content — recommendation: attribute only to "2.0+" what docs state (FailedEventPublications, lifecycle states); avoid version attribution for others.
- Default Modulith registry table schema/other 2.1 changes — not checked.
- AbstractAggregateRoot method names — foundational, not re-fetched.

## Implications for the documentation
- Baseline is Boot 4.x / Framework 7 / Modulith 2.x (package changes like Jackson 3 apply); do not use Boot 3.x or Modulith 1.x property/behaviour descriptions without labelling them.
- Registry states (PUBLISHED/PROCESSING/FAILED/RESUBMITTED) are new in 2.0; older text saying "incomplete = no completion date" is outdated.
- Present `@DomainEvent` (jMolecules) as optional; both annotation and interface exist.
- Warn that deleteById does not publish domain events.
