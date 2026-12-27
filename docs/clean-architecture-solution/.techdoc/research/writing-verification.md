---
topic: writing-verification
chapters: []
date: 2026-10-09
---

# Research: writing-verification

## Questions to answer
- [x] 1 spring.jpa.open-in-view — verified (default true; Boot docs list it; warning when unset per secondary source)
- [x] 2 JdbcClient — verified, but package is org.springframework.jdbc.core.simple (docs page says core; see conflicts)
- [x] 3 TransactionTemplate.executeWithoutResult — verified (default method on TransactionOperations, inherited by TransactionTemplate)
- [x] 4 ProblemDetail — verified
- [x] 5 Modulith — verified
- [x] 6 ArchUnit — mostly verified; onionArchitecture identifiers verified via syntax rules
- [x] 7 Boundaries — verified, SCNA 2012
- [x] 8 PoEAA — verified, 2002
- [x] 9 MapStruct — verified
- [x] 10 RestClient — verified
- [x] 11 LazyInitializationException / EXCLUDE USING gist — verified (gist via PG docs; exception name foundational)

## Findings
### 1 open-in-view
Property exists, default true. Boot application-properties appendix: "Register OpenEntityManagerInViewInterceptor". Warning "spring.jpa.open-in-view is enabled by default..." is logged only when property unset (explicit true silences it). Warning text sourced from secondary snippets, not source code (GitHub raw fetch 404).
- Source: https://docs.spring.io/spring-boot/appendix/application-properties/index.html
- Confidence: high (property/default), medium (warning wording)
- Accessed: 2026-10-09

### 2 JdbcClient
Spring docs confirm: `sql(..).param(v)`, `.param("name", v)`, `.query(Class).single()`, `.optional()`, `.list()`, `.update()`, `.paramSource(..)`. Since 6.1. Package: reference page says org.springframework.jdbc.core; the class actually lives in org.springframework.jdbc.core.simple (the user's form; from foundational knowledge, not confirmed in this session). Recommend using `org.springframework.jdbc.core.simple.JdbcClient`.
- Source: https://docs.spring.io/spring-framework/reference/data-access/jdbc/core.html
- Confidence: high (API), medium (package)
- Accessed: 2026-10-09

### 3 executeWithoutResult
`default void executeWithoutResult(Consumer<TransactionStatus>)` on TransactionOperations (since 5.2); TransactionTemplate implements it.
- Source: https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/transaction/support/TransactionOperations.html
- Confidence: high
- Accessed: 2026-10-09

### 4 ProblemDetail
Framework 7.0.9 javadoc: `static forStatusAndDetail(HttpStatusCode, @Nullable String)`, `setProperty(String, @Nullable Object)`. Properties rendered top-level with Jackson. @RestControllerAdvice returning ProblemDetail: foundational/commonly documented (not separately fetched).
- Source: https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/http/ProblemDetail.html
- Confidence: high
- Accessed: 2026-10-09

### 5 Modulith
`ApplicationModules` is `org.springframework.modulith.core` (source package line). `@ApplicationModule` is `org.springframework.modulith`, @Target PACKAGE and TYPE, has `allowedDependencies` (e.g. "order", "order :: spi", `{}` = none). Docs example uses it on package-info.java. Note: default allowedDependencies is an open token = unrestricted.
- Source: https://docs.spring.io/spring-modulith/reference/fundamentals.html ; https://github.com/spring-projects/spring-modulith (ApplicationModules.java, ApplicationModule.java)
- Confidence: high
- Accessed: 2026-10-09

### 6 ArchUnit
- `allowEmptyShould(true)` on rules: verified in user guide (also global `archRule.failOnEmptyShould=false`).
- Package identifiers: `*` = exactly one package segment (non-empty, no dots); `..` = any number of segments. So "com.clinic.*.domain.." is valid.
- `FreezingArchRule.freeze(rule)` verified; package com.tngtech.archunit.library.freeze not explicitly shown in the fetched text (javadoc fetch 404) - well-known, medium-high.
- `.because(String)` verified.
- Source: https://www.archunit.org/userguide/html/000_Index.html
- Confidence: high / medium for freeze package
- Accessed: 2026-10-09

### 7 Boundaries
URL valid; page states "Gary Bernhardt from SCNA 2012" (Software Craftsmanship North America). Not RubyConf.
- Source: https://www.destroyallsoftware.com/talks/boundaries
- Confidence: high
- Accessed: 2026-10-09

### 8 PoEAA
Valid; book page, 2002, Fowler with Rice, Foemmel, Hieatt, Mee, Stafford.
- Source: https://martinfowler.com/books/eaa.html
- Confidence: high
- Accessed: 2026-10-09

### 9 MapStruct
`@Mapper(unmappedTargetPolicy = ReportingPolicy.ERROR)` valid (default WARN). Reference v1.6.3 (latest stable at fetch).
- Source: https://mapstruct.org/documentation/stable/reference/html/
- Confidence: high
- Accessed: 2026-10-09

### 10 RestClient
Framework 7.0.9 docs: `RestClient.builder().baseUrl(..).build()`; `post().uri(..).header(k,v).contentType(..).body(obj).retrieve().body(Class)` valid. Note `RestClient.Builder.baseUrl` exists. Add `.contentType(APPLICATION_JSON)` if no converter-inferred type is wanted explicitly (optional).
- Source: https://docs.spring.io/spring-framework/reference/integration/rest-clients.html
- Confidence: high
- Accessed: 2026-10-09

### 11 Hibernate / PostgreSQL
`org.hibernate.LazyInitializationException` (foundational, unsourced here). PostgreSQL: `EXCLUDE USING GIST (during WITH &&)`; with btree_gist for `room WITH =`.
- Source: https://www.postgresql.org/docs/current/rangetypes.html
- Confidence: high
- Accessed: 2026-10-09

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| JdbcClient package | Spring ref page: org.springframework.jdbc.core | Known class location: org.springframework.jdbc.core.simple | Page summary likely imprecise; use .simple (not confirmed via javadoc this session) |

## Could not verify
- Exact open-in-view warning text from Boot 4.1 source — queries: GitHub raw DataJpaWebAutoConfiguration (404) — write with hedging or paraphrase.
- JdbcClient fully qualified package via javadoc; FreezingArchRule package via javadoc (404) — low risk.

## Implications for the documentation
No outline change. Nothing found wrong; only caveat is to keep JdbcClient import as org.springframework.jdbc.core.simple.JdbcClient and paraphrase the OSIV warning.
