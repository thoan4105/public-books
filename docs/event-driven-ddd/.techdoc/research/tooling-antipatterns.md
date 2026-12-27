---
topic: tooling-antipatterns
chapters: [appendix C, 15]
date: 2026-10-08
---

# Research: Tooling landscape and anti-pattern term sources

NOTE ON DATES: the WebFetch summarizer returned several release dates with the year "2024" for versions that can only be 2026 (e.g. KurrentDB 26.2.2, Axon FW 5.3.x, Temporal 1.32, Camunda 8.10.2). Treat all release DATES below as unreliable; version numbers are from the pages but should be re-checked on GitHub before publishing. Version-number-only claims are medium confidence.

## Questions to answer
- [x] Event stores — KurrentDB, Axon Server, EventSourcingDB, Java/PG option (FactCast, Essentials PostgreSQL Event Store), Marten (concept only) covered
- [x] Outbox/CDC — Debezium 3.7, Spring Modulith 2.1.x, Eventuate Tram 0.37 covered
- [x] Workflow — Temporal, Camunda 8, Conductor covered
- [~] Schema registry — Confluent, Apicurio, Karapace covered; Confluent version not verified
- [x] Frameworks — Axon FW 5 is GA (Oct 2025); Eventuate maintained at low cadence; jMolecules version only partly verified
- [x] Passive-aggressive commands — Fowler 2017 article
- [~] Pinball machine — attributed by Bernd Ruecker to Neal Ford / Phil Calcado; primary source not located. "Event soup" origin not found
- [x] Strangler Fig — Fowler bliki, updated Aug 2024
- [~] Distributed monolith — Newman concept confirmed via secondary sources; exact book page not verified

## Findings

### Part A — Event stores

#### KurrentDB (ex-EventStoreDB)
- What: purpose-built event-sourcing database (.NET server, gRPC clients incl. Java), rebranded from EventStoreDB in 2025 (25.0 was first release under new name).
- Version: v26.2.2 on GitHub releases (date unreliable). 26.2 announced for Q3 2026.
- License: Kurrent License v1 (KLv1): source-available, NOT OSI open source; forbids offering it as hosted/managed service to third parties. From 26.2: Free edition = single node, everything else incl. connectors (Kafka, RabbitMQ, etc.), auth, SQL via Arrow Flight SQL, K8s operator; Enterprise license needed for multi-node clustering/HA, read-only replicas, archiving, encryption at rest. 26.1 and earlier keep clustering free for their LTS period.
- Deployment: self-hosted; managed Kurrent Cloud also exists (not verified here).
- Status: active.
- Limitation: HA clustering requires a paid license from 26.2 onward (a change from earlier free clustering).
- Source: https://github.com/kurrent-io/KurrentDB/releases ; https://kurrentdb.kurrent.io/blog/licensing-in-kurrentdb-v26-2-and-beyond-what-s-free-and-what-s-licensed
- Confidence: medium (licensing blog said "details still being finalized"; check final 26.2 release notes)
- Accessed: 2026-10-08

#### Axon Server
- What: purpose-built event store plus message router for Axon Framework (commands/events/queries), gRPC.
- Version: Axon Server 2026.1.x (2026.0.0-2026.0.6 patch line before it). Calendar versioning.
- License/model: single artifact; Standard behaviour is free, Enterprise features activate with a license. 2026.0 introduced Platform License V2 with throughput-based limits enforced by license. Standard Edition described as "open-source" by docs summary; verify exact license text.
- Deployment: self-hosted or AxonIQ managed (Axon Cloud).
- Status: active. 2026.0 added DCB (Dynamic Consistency Boundary) context conversion and learner nodes; 2026.1 drops analytics nodes (replaced by Axoniq Insights) and adds multi-tier DCB.
- Limitation: tight coupling to Axon ecosystem/licensing; clustering and advanced features need Enterprise license; throughput limits now license-enforced.
- Source: https://docs.axoniq.io/axon-server-reference/v2026.1/rn-as-major-releases/
- Confidence: medium
- Accessed: 2026-10-08

#### EventSourcingDB (thenativeweb)
- What: purpose-built event-sourcing DB (single binary / Docker, HTTP API, client SDKs incl. JS; Java SDK not verified).
- Version: latest stable seen 1.2.0 per Docker Hub snippet (+ preview tag); unverified, GitHub repo URL guessed returned 404.
- License: proprietary freemium: free up to 25,000 events per instance (commercial use allowed), paid license beyond.
- Deployment: self-hosted (binary, Docker, Kubernetes), no external broker. Managed offering not verified.
- Status: active (young project).
- Limitation: free tier capped at 25,000 events; no public source repo found at the guessed URL.
- Source: https://docs.eventsourcingdb.io/ ; https://hub.docker.com/r/thenativeweb/eventsourcingdb
- Confidence: low-medium
- Accessed: 2026-10-08

#### PostgreSQL-based Java options
- FactCast: "good enough" event store on PostgreSQL, Java client (low-level) + Factus (aggregates/projections). Source: https://docs.factcast.org/about/ . Version/license not verified.
- Essentials Components PostgreSQL Event Store (dk.cloudcreate.essentials.components, Spring support available). Source: https://central.sonatype.com/artifact/dk.cloudcreate.essentials.components/postgresql-event-store . Version/license not verified.
- Occurrent (Java/Kotlin, CloudEvents-based, Mongo/others) was surfaced; language/storage not verified here.
- Eventuous is .NET (confirmed), Marten is .NET on PostgreSQL (concept reference only; not re-verified).
- Confidence: low-medium. Recommend naming FactCast and "plain PostgreSQL table + optimistic concurrency" as the Java options, with hedging.
- Accessed: 2026-10-08

### Part A — Outbox/CDC

#### Debezium
- Latest stable 3.7 (released 2026-09-29 per releases page); 3.6 on 2026-09-18. Requires Java 17+ for connectors, Java 21+ for Debezium Server/Operator/Outbox/Quarkus extension; Kafka Connect 3.1+.
- License: Apache 2.0 (foundational, not re-checked this session). Self-hosted (Kafka Connect, Debezium Server, Operator). Managed variants exist from vendors.
- Status: very active, Red Hat-led, frequent releases.
- Limitation: operational weight (Kafka Connect/connector plus DB log config such as replication slots/WAL retention); at-least-once delivery so consumers need idempotency.
- Source: https://debezium.io/releases/
- Confidence: high (version), medium (license, limitation foundational)
- Accessed: 2026-10-08

#### Spring Modulith (event publication registry)
- Latest stable seen: 2.1.1 (2.0.8 and 1.4.13 maintenance lines; 2.2 M1 targets Spring Boot 4.2 M1 / Framework 7.1 M1). Dates unreliable.
- License: Apache 2.0 (foundational). Library, self-hosted by definition. Spring team (Broadcom/VMware).
- Status: active.
- Limitation: registry persists publication state in the application DB and re-submits incomplete publications; not a CDC relay, so cross-process delivery still needs an externalization to a broker, at-least-once semantics.
- Source: https://github.com/spring-projects/spring-modulith/releases
- Confidence: medium
- Accessed: 2026-10-08

#### Eventuate Tram
- Version: eventuate-tram-spring-events 0.37.0.RELEASE on Maven Central (about 6 months old at access); GitHub repo has no GitHub Releases entries; Apache 2.0 (per Maven Central); 1.2k stars; supports Spring Boot, Micronaut, Quarkus, .NET; MySQL/PostgreSQL/SQL Server; Kafka/ActiveMQ/RabbitMQ/Redis. Eventuate CDC service is the separate relay. Paid support via eventuate.io.
- Status: maintained at a modest cadence by Eventuate Inc. (Chris Richardson); not abandoned, but release dates/commit recency not precisely verified.
- Limitation: pre-1.0 version numbering, small community, own relay (CDC) service to operate; sagas are orchestrated in-app.
- Source: https://github.com/eventuate-tram/eventuate-tram-core ; https://central.sonatype.com/artifact/io.eventuate.tram.core/eventuate-tram-spring-events
- Confidence: medium
- Accessed: 2026-10-08

### Part A — Workflow

#### Temporal
- Server v1.32.0 (standalone activities GA, standalone Nexus operations, worker versioning improvements). License MIT. Self-hosted or Temporal Cloud. Active.
- Limitation: workflow code must be deterministic (versioning/replay constraints); history size limits; operating server needs a persistence DB (+ Elasticsearch/SQL visibility).
- Source: https://github.com/temporalio/temporal/releases ; https://github.com/temporalio/temporal
- Confidence: medium (version), high (MIT)
- Accessed: 2026-10-08

#### Camunda 8 (Zeebe)
- Latest 8.10.2 (8.10.1 had a bug, superseded). Since 8.6 (Oct 2024) licensing: source under Camunda License v1; self-managed binaries are free for non-production only, production requires Enterprise license. SaaS also available. Active.
- Limitation: production self-managed needs paid license (Zeebe no longer Apache-style free in prod); BPMN-centric modelling model.
- Source: https://github.com/camunda/camunda/releases ; https://docs.camunda.io/docs/reference/licenses/ ; https://camunda.com/blog/2024/04/licensing-update-camunda-8-self-managed/
- Confidence: high (licensing), medium (version)
- Accessed: 2026-10-08

#### Conductor (Netflix origin, now Orkes-maintained)
- Repo conductor-oss/conductor, stable v3.32.5, v3.33.0-rc series pre-release. Apache 2.0. Orkes is primary maintainer and sells a managed enterprise platform; Netflix original repo is no longer the active line (archive status not verified here). Self-hosted OSS or Orkes cloud.
- Limitation: JSON-defined workflows (DSL), less code-first than Temporal; some enterprise features only in Orkes.
- Source: https://github.com/conductor-oss/conductor
- Confidence: medium
- Accessed: 2026-10-08

### Part A — Schema registries

- Confluent Schema Registry: repo uses Confluent Community License for the server; client/serde/schema modules Apache 2.0. Self-hosted or Confluent Cloud. Active. Limitation: CCL forbids offering it as a competing SaaS; tied to Kafka (stores schemas in a Kafka topic). Version not verified (no GitHub releases). Source: https://github.com/confluentinc/schema-registry . Confidence: medium. Accessed: 2026-10-08
- Apicurio Registry: latest 3.3.3 (page showed September; year not shown). Apache 2.0 (foundational). Red Hat-backed; self-hosted, supports multiple storage backends, Confluent-compatible API. Limitation: v2 to v3 API migration; not verified further. Source: https://github.com/Apicurio/apicurio-registry/releases . Confidence: medium. Accessed: 2026-10-08
- Karapace (Aiven): latest seen 6.2.4 (date unreliable); drop-in replacement for Confluent Schema Registry and REST proxy; Apache 2.0 (foundational); self-hosted or via Aiven for Kafka. Limitation: Python implementation, Kafka-topic-backed; full parity with Confluent not guaranteed. Source: https://github.com/aiven-open/karapace/releases . Confidence: medium-low. Accessed: 2026-10-08

### Part A — Frameworks

- Axon Framework: 5.0 GA announced 2025-10-15 (Allard Buijze blog); releases 5.3.3 and 5.4.0-RC1 seen on GitHub. License Apache 2.0 (foundational). Notable: 5.x reworks configuration API, adds DCB-oriented event sourcing. Limitation: 4.x to 5.x is a major migration with API breaks; best experience requires Axon Server (optional). Sources: https://axoniq.io/blog ; https://github.com/AxonFramework/AxonFramework/releases . Confidence: medium-high (GA date from blog via fetch summarizer). Accessed: 2026-10-08
- Spring Modulith: see above.
- jMolecules: 2.0.1 seen (date unreliable); library of annotations/interfaces for DDD/architectural stereotypes (Apache 2.0, foundational); repo at xmolecules/jmolecules. Limitation: provides vocabulary and tooling only, no runtime behaviour itself. Source: https://github.com/xmolecules/jmolecules/releases . Confidence: low-medium (version may be stale). Accessed: 2026-10-08
- Eventuate: see Tram; still maintained (eventuate-common has 1,022 commits, 67 open issues) but low community momentum. Source: https://github.com/eventuate-foundation/eventuate-common . Confidence: medium.

### Part B — Anti-pattern term sources

#### 1. Passive-aggressive events/commands
Martin Fowler, "What do you mean by 'Event-Driven'?", 7 Feb 2017. Describes the trap where a source expects the recipient to do something (should use a command) but disguises the message as an event. Four patterns discussed: Event Notification, Event-Carried State Transfer, Event Sourcing, CQRS. Note: it is in the article, not specifically the GOTO talk (the GOTO 2017 talk "The Many Meanings of Event-Driven Architecture" covers same material; talk not fetched).
- Source: https://martinfowler.com/articles/201701-event-driven.html
- Confidence: high
- Accessed: 2026-10-08

#### 2. Pinball machine architecture / event soup
- "Pinball machine architecture": Bernd Ruecker (Camunda) used it widely (tweet 2020-04-20: pure choreographed event-driven systems end up as a pinball machine; recognise it by counting "what the hell just happened" moments) and credits Neal Ford and Phil Calcado (@pcalcado) for the metaphor. Search results tie it to Calcado's QCon NYC 2019 material. NOT Mark Richards or Fowler as far as found. Primary source (Calcado talk) not located.
- Sources: https://twitter.com/berndruecker/status/1252225715035975682 ; https://www.infoq.com/presentations/event-flow-systems/ (Ruecker, related talk)
- Confidence: medium (attribution via Ruecker); coiner = low-medium.
- "Event soup": no authoritative origin found; only blogs (e.g. https://codeopinion.com/beware-anti-patterns-in-event-driven-architecture/ and Medium) using it loosely. Recommend: cite as informal/community term, or avoid attribution.
- Accessed: 2026-10-08

#### 3. Strangler Fig
Fowler bliki "Strangler Fig", page dated 22 Aug 2024 (rewritten with co-authors; original 2004 "StranglerApplication", renamed later). Four activities: understand outcomes, decompose, deliver parts, change organisation; stresses seams and transitional architecture. The URL path is StranglerFigApplication.html (still resolves).
- Source: https://martinfowler.com/bliki/StranglerFigApplication.html
- Confidence: high (2024 date), medium (2004 original date is from memory)
- Accessed: 2026-10-08

#### 4. Distributed monolith
Sam Newman: services that must be deployed together / lack independent deployability, giving microservice complexity without the benefits. Secondary quotes attributed to him: "if you have a full-time release coordination manager, chances are you have a distributed monolith". Books: Building Microservices (2nd ed., 2021), Monolith to Microservices (2019), both O'Reilly. Exact chapter/page not verified; the samnewman.io URL guessed returned 404.
- Sources: https://oreilly.com/content/sam-newman-on-moving-from-monolith-systems-to-microservices ; https://samnewman.io
- Confidence: medium
- Accessed: 2026-10-08

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Release dates | Fetch summaries say "2024" | Version numbers imply 2026 | Fetcher year unreliable; do not print dates without re-check |
| Axon Server Standard "open-source" | AxonIQ docs summary | Platform License V2 / throughput limits in 2026.0 | Free tier exists but is license-governed; hedge wording |

## Could not verify
- EventSourcingDB current version, source/repo URL, Java client existence — queries: "EventSourcingDB thenativeweb license latest version 2026" — write with hedging
- Confluent Schema Registry current version, jMolecules current version (2.0.1 may be stale), Spring Modulith current patch — recommend writing "version as of access" or omit numbers
- Coiner of "event soup" — drop attribution
- Original Phil Calcado/Neal Ford source for pinball machine — hedge ("popularised by Ruecker, credited to Ford and Calcado")
- Netflix Conductor original repo archive status — drop
- Exact page in Newman's books for "distributed monolith" — cite generally
- Eventuate Tram exact last-release date — hedge "maintained, low cadence"

## Implications for the documentation
- KurrentDB is no longer fully free for clustering from 26.2; "free OSS event store" claims must be avoided. KLv1 is source-available, not open source.
- Axon Framework 5 is GA (Oct 2025): book examples should target 5.x, not 4.x; mention DCB.
- Pinball machine should be attributed to Ruecker/Ford/Calcado, not Fowler or Mark Richards; "event soup" should be labelled informal.
- Passive-aggressive commands come from Fowler's 2017 article (event-driven patterns), safe to cite.
- Avoid printing release dates; only versions with "as of Oct 2026".
- Camunda 8 and KurrentDB/Axon Server both have licence constraints for production; add a "licence" column in appendix C.
