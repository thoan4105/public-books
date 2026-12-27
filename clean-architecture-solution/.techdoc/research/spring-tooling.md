---
topic: spring-tooling
chapters: []
date: 2026-10-07
---

# Research: Java/Spring tooling versions and APIs for Clean Architecture enforcement

## Questions to answer
- [x] Q1 Spring Boot GA — 4.1.1 (spring.io), Spring Framework 7.0.9+ required, Java 17 min (compatible to 26), Hibernate ORM 7.4.5.Final in 4.1.1. Boot 4.0 shipped Framework 7.0, Hibernate 7.2, Spring Data 2025.1.
- [ ] Spring Data JPA exact version in Boot 4.1.1 — not found (BOM page only says "see Spring Data release").
- [x] Q2 Spring Modulith — GA 2.1.1; API confirmed (below).
- [x] Q3 ArchUnit — 1.5.1 (Maven Central latest); API confirmed.
- [x] Q4 jMolecules — status partly conflicting (see conflicts).
- [x] Q5 MapStruct — stable 1.6.3 (2024-11-09); 1.7.0.Beta2 is the latest pre-release (2026-06-27 on Maven Central). Records supported (1.6.x fixes mention records; supported since 1.4).
- [x] Q6 @Transactional — RuntimeException and Error roll back; checked exceptions do not. Spring 7 default unchanged; global opt-in `@EnableTransactionManagement(rollbackOn = ALL_EXCEPTIONS)` (introduced 6.2).
- [x] Q7 Slices still exist in Boot 4, but packages relocated.
- [x] Q8 Jason Taylor template targets .NET 10 on main; Ardalis template: see findings (some uncertainty).

## Findings
### Spring Boot / Framework / Java / Hibernate
- Spring Boot 4.1.1 is the current GA on spring.io. System requirements for 4.1.1: Java 17 minimum, up to Java 26; Spring Framework 7.0.9 or above; Maven 3.6.3+; Gradle 8.14+ and 9.x; Tomcat 11.0.x, Jetty 12.1.x (Servlet 6.1).
- Dependency versions managed by 4.1.1: hibernate-core 7.4.5.Final, Jakarta Persistence 3.2.0. Boot 4.0 release notes: Spring Framework 7.0, Hibernate 7.2, Spring Data 2025.1. The Spring Data JPA version for 4.1.x was not determined. ArchUnit, MapStruct and Spring Modulith are not in Boot's managed coordinates (Modulith is managed through its own BOM).
- Source: https://docs.spring.io/spring-boot/system-requirements.html ; https://docs.spring.io/spring-boot/appendix/dependency-versions/coordinates.html ; https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Release-Notes ; https://spring.io/projects/spring-boot
- Confidence: high (versions); Accessed: 2026-10-07

### Spring Modulith 2.1.1
- Current GA 2.1.1 (spring.io project page; the docs also reference 2.1.1). Release date not found.
- Module = each direct sub-package of the main (application class) package ("simple" module). Public types in the module's base package are its API; package-private and sub-package types are internal. "Advanced" module: sub-packages exist, the base package is the API, and sub-packages are internal and must not be referenced from outside. Also nested modules (`@ApplicationModule` on package-info) and `Type.OPEN` modules.
- Verification: `ApplicationModules.of(Application.class).verify();` (checks no cycles, no access to internals, and the allowedDependencies declarations). Exclusions via `ApplicationModules.of(Application.class, JavaClass.Predicates.resideInAPackage("..."))`.
- `@ApplicationModule(allowedDependencies = "order")` on package-info.java or a type in the module root package. Named interface syntax: `@NamedInterface("spi")` on a package-info, referenced as `"order :: spi"`.
- `@Modulithic(systemName, sharedModules, additionalPackages)` on the main class. Detection strategy property `spring.modulith.detection-strategy` (`explicitly-annotated` or a custom class).
- `@ApplicationModuleTest` (artifact `spring-modulith-starter-test`): bootstraps only the module whose package the test is in. Modes STANDALONE (default), DIRECT_DEPENDENCIES, ALL_DEPENDENCIES. Provides `Scenario`, `PublishedEvents` and `AssertablePublishedEvents`. The docs use `@MockitoBean`.
- `@ApplicationModuleListener` is shorthand for `@Async` + `@Transactional(REQUIRES_NEW)` + `@TransactionalEventListener`. Event publication registry: states PUBLISHED, PROCESSING, COMPLETED, FAILED, RESUBMITTED (2.0+). APIs: `CompletedEventPublications`, `IncompleteEventPublications`, `FailedEventPublications`. Properties: `spring.modulith.events.completion-mode` (UPDATE/DELETE/ARCHIVE), `spring.modulith.events.republish-outstanding-events-on-restart`, `spring.modulith.events.staleness.*`. Externalization with `@Externalized` (Kafka, AMQP, JMS, Spring Messaging).
- Documentation: `new Documenter(modules).writeModulesAsPlantUml().writeIndividualModulesAsPlantUml().writeModuleCanvases().writeAggregatingDocument()`. Output goes to the build folder under `spring-modulith-docs`. Styles C4 (default) or UML via `DiagramOptions.withStyle(DiagramStyle.UML)`.
- Source: https://spring.io/projects/spring-modulith ; https://docs.spring.io/spring-modulith/reference/fundamentals.html ; /testing.html ; /events.html ; /documentation.html (same base)
- Confidence: high; Accessed: 2026-10-07

### ArchUnit
- Maven Central latest and release is 1.5.1 (metadata updated 2026-09-25; the GitHub tag page says "September 25" without a year in the fetched summary; a first fetch of the releases page summary said 2024, which is probably a summariser error because Maven metadata says 2026). Release content: bug fixes (`java.lang.IO` in ACCESS_STANDARD_STREAMS, caught exception types as dependencies), publishes `archunit-junit-relocation`.
- API (user guide): `onionArchitecture().domainModels("..domain.model..").domainServices("..domain.service..").applicationServices("..application..").adapter("rest", "..adapter.rest..")` — method names confirmed. `layeredArchitecture().consideringAllDependencies().layer("X").definedBy("..x..").whereLayer("X").mayNotBeAccessedByAnyLayer()/mayOnlyBeAccessedByLayers(...)`. `@AnalyzeClasses(packages=...)` on the class plus `@ArchTest public static final ArchRule`. `FreezingArchRule.freeze(rule)` stores existing violations and reports only new ones. `noClasses().that().resideInAPackage(..).should().dependOnClassesThat().resideInAPackage(..)` is standard (foundational, not re-verified on the page).
- Source: https://repo1.maven.org/maven2/com/tngtech/archunit/archunit/maven-metadata.xml ; https://github.com/TNG/ArchUnit/releases/tag/v1.5.1 ; https://www.archunit.org/userguide/html/000_Index.html
- Confidence: high (API), medium (release year); Accessed: 2026-10-07

### jMolecules
- The GitHub README fetched says current version 1.9.0 (probably stale). Maven Central `jmolecules-bom` shows 2025.0.2 (2025-12-19), preceded by 2025.0.0 and RC1-RC5. The GitHub releases page showed 2.0.1 (a November date, year not given; it says it lowered the JDK requirement to 11 and added stereotype metadata/jStereotype).
- Architecture annotations (README): layered `@DomainLayer`, `@ApplicationLayer`, `@InfrastructureLayer`, `@InterfaceLayer` (the last not shown in the fetched summary; foundational); onion ring annotations; hexagonal `@Application`, `@Port`, `@PrimaryPort`, `@SecondaryPort`, `@Adapter`, `@PrimaryAdapter`, `@SecondaryAdapter` (the README listed `@Application`, `@PrimaryAdapter`, `@SecondaryPort`). ArchUnit rules are shipped in the `jmolecules-archunit` artifact. Spring Modulith can detect modules and use jMolecules annotations.
- Source: https://github.com/xmolecules/jmolecules ; https://repo1.maven.org/maven2/org/jmolecules/jmolecules-bom/maven-metadata.xml ; https://github.com/xmolecules/jmolecules/releases
- Confidence: medium; Accessed: 2026-10-07

### MapStruct
- Latest stable 1.6.3 (2024-11-09); 1.7.0.Beta1 (2026-02-01 per Maven? the releases page said 2024-02-01) and 1.7.0.Beta2 (Maven Central metadata updated 2026-06-27). Requires Java 8+. 1.7 adds JSpecify nullness support. Record mapping supported (constructor-based mapping; 1.6.3 notes mention record fixes).
- Source: https://repo1.maven.org/maven2/org/mapstruct/mapstruct/maven-metadata.xml ; https://github.com/mapstruct/mapstruct/releases ; https://mapstruct.org/documentation/stable/reference/html/
- Confidence: medium-high (the summariser's year for the 1.7.0 betas is inconsistent); Accessed: 2026-10-07

### @Transactional rollback
- Reference docs: a RuntimeException or Error triggers rollback; a checked Exception does not. Since Spring 6.2 you can change the global default with `@EnableTransactionManagement(rollbackOn = RollbackOn.ALL_EXCEPTIONS)` (or `AnnotationTransactionAttributeSource.addDefaultRollbackRule`). The docs recommend ALL_EXCEPTIONS unless you rely on EJB-style commit-on-business-exception, notably for Kotlin. The default has not changed in Spring 7.
- Source: https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html
- Confidence: high; Accessed: 2026-10-07

### Boot 4 test slices
- `@WebMvcTest`, `@DataJpaTest`, `@JsonTest`, `@RestClientTest` still exist. Packages moved with modularization: `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest`, `org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest`, `org.springframework.boot.test.autoconfigure.json.JsonTest` (unchanged). Test starters follow `spring-boot-starter-<tech>-test`. `@SpringBootTest` no longer provides MockMvc automatically: add `@AutoConfigureMockMvc` (`org.springframework.boot.webmvc.test.autoconfigure`), and `@AutoConfigureRestTestClient` / `@AutoConfigureTestRestTemplate` for the clients. `@MockBean`/`@SpyBean` were removed; use `@MockitoBean`/`@MockitoSpyBean` (`org.springframework.test.context.bean.override.mockito`). New `RestTestClient`, `MockMvcTester`.
- Source: https://docs.spring.io/spring-boot/reference/testing/spring-boot-applications.html ; https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide
- Confidence: high; Accessed: 2026-10-07

### .NET templates
- Jason Taylor `jasontaylordev/CleanArchitecture`: main branch targets .NET 10 SDK; older versions on branches for .NET 9, 8, 7, 6, 5, Core 3.1; NuGet `Clean.Architecture.Solution.Template`; ~20.6k stars; 957 commits; docs at cleanarchitecture.jasontaylor.dev. Last commit date not retrieved.
- Ardalis `ardalis/CleanArchitecture`: the releases page summary lists v11.x targeting .NET 10 (the dates in the summary look wrong: v11.1.1 listed as April 2024, which is impossible for .NET 10, so dates are unreliable); the repo main page summary said .NET 9 with NuGet 10.x. Conflict, see below. Variants `clean-arch` and `min-clean`; ~18.5k stars.
- Source: https://github.com/jasontaylordev/CleanArchitecture ; https://github.com/ardalis/CleanArchitecture ; https://github.com/ardalis/CleanArchitecture/releases
- Confidence: medium (Taylor), low-medium (Ardalis); Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| jMolecules current version | README: 1.9.0 | releases page: 2.0.1; Maven BOM 2025.0.2 (Dec 2025) | Likely 2.x line with the new year-based BOM; verify in pom before pinning |
| Ardalis target .NET | Repo main page: .NET 9, NuGet 10.x | Releases page: v11.x targets .NET 10 | Not resolved; hedge |
| ArchUnit 1.5.1 date | Maven metadata: 2026-09-25 | GitHub release summary once said 2024-09-25 | Maven metadata preferred |

## Could not verify
- Spring Data JPA exact version in Boot 4.1.x — queries tried: dependency coordinates page, Boot 4.0 release notes — recommendation: write "Spring Data 2025.1 for Boot 4.0; check the BOM for 4.1"
- Spring Modulith 2.1.1 release date — recommendation: omit the date
- jMolecules exact current version and `@InterfaceLayer`/`@Port` names — recommendation: hedge, or fetch the README annotation list before use
- Ardalis template exact .NET target and last release date — recommendation: hedge ("recent .NET LTS")
- Jason Taylor last commit date — recommendation: omit

## Implications for the documentation
- Write test-slice code with the Boot 4 package names, `@MockitoBean`, and `@AutoConfigureMockMvc` (old Boot 3 imports and `@MockBean` would break).
- Baseline is Boot 4.1.x / Framework 7 / Java 17+ (Java 21 or 25 suggested as the target), and Hibernate 7.x.
- Spring Modulith is complementary to ArchUnit: modules are direct sub-packages, so a hexagonal layout by layer packages (domain/application/infrastructure) is not Modulith's default module model. Use ArchUnit `onionArchitecture()` for layer rules and Modulith for feature-module rules.
- Document the `@Transactional` checked-exception pitfall with a `rollbackOn = ALL_EXCEPTIONS` option.
- Do not state the MapStruct version as 1.7 stable; use 1.6.3 and mention the 1.7 betas.
