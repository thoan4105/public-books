---
topic: streams-observability
chapters: [12, 14]
date: 2026-10-08
---

# Research: Stream processing and observability/testing/tooling

## Questions to answer
- [x] Flink / Kafka Streams versions — Flink 2.3.0 is latest stable per downloads page; Kafka latest 4.3.1 (2026-06-25); Flink 2.0 (Mar 2025) = disaggregated state (ForSt) + removal of DataSet/legacy APIs.
- [x] Kafka Streams processing.guarantee — at_least_once (default), exactly_once_v2; exactly_once / exactly_once_beta deprecated; EOS is atomic across Kafka input offsets, state stores (changelog) and output topics.
- [x] Canonical sources for stream-table duality — Kreps 2013 (LinkedIn Eng), Kleppmann DDIA 2e (March 2026), Kafka/Confluent Streams docs.
- [x] Flink watermark definition — Watermark(t) declares event time has reached t; no more elements with timestamp <= t expected.
- [x] OTel messaging semconv — still "Development" (not stable) as of fetch; attribute names confirmed.
- [x] W3C Trace Context — Recommendation, Level 1, 23 Nov 2021; traceparent + tracestate.
- [x] Testcontainers Kafka — KafkaContainer (apache/kafka, apache/kafka-native) and ConfluentKafkaContainer (cp-kafka 7.4.0+); old org.testcontainers.containers.KafkaContainer deprecated; @ServiceConnection supported since Boot 3.1.
- [x] Awaitility — maintained; 4.3.1 (2026-04-17) per GitHub.
- [x] EventCatalog — open-source architecture catalog; mixed license (MIT core + commercial for specific features).
- [x] Spring Kafka observation — off by default in Spring Kafka classes; yes, injects trace headers into record headers.

## Findings

### Flink current version
Flink downloads page lists 2.3.0 as latest stable; also 2.2.1 (2026-05-15), 2.1.3 (2026-06-14), 1.20.5 (LTS, 2026-06-03). Current and previous minor are supported with bugfixes. The page's note on "support end date 2026-06-25" for 2.3.0 looked odd/unclear; do not cite it. Docs stable page says "Version 2.3.0".
- Source: https://flink.apache.org/downloads/
- Confidence: medium (summary by fetch model; page truncated at 100k chars)
- Accessed: 2026-10-08

### Flink 2.0 headline changes
Released March 2025 (first major since 1.0; 165 contributors, 25 FLIPs). Headline: disaggregated state management (asynchronous state access, ForSt state backend on distributed file systems; Nexmark: 75-120% throughput vs local state for I/O-heavy stateful queries). Also materialized-table improvements, adaptive batch execution (dynamic broadcast join, skew mitigation). Breaking: DataSet API, legacy source/sink functions and deprecated Table abstractions removed; Java 8 dropped, Java 11 minimum.
- Source: https://flink.apache.org/2025/03/24/apache-flink-2.0.0-a-new-era-of-real-time-data-processing/
- Confidence: high
- Accessed: 2026-10-08

### Kafka / Kafka Streams version
Kafka downloads page: latest 4.3.1 (2026-06-25; includes fix for a Kafka Streams RocksDB native memory leak); also 4.2.2 (listed as 2026-09-29) and 4.1.2 (2026-03-17). Kafka Streams ships with Kafka, same version number. Release cadence ~3/year. Note the date ordering (4.2.2 newer than 4.3.1) is as the page was summarized; may be a patch-release schedule artifact. Check 4.4 status before publishing.
- Source: https://kafka.apache.org/community/downloads/
- Confidence: medium
- Accessed: 2026-10-08

### Kafka Streams processing.guarantee
Default at_least_once. Valid: at_least_once, exactly_once_v2 (needs brokers 2.5+); exactly_once (deprecated since 3.0) and exactly_once_beta (deprecated; renamed to v2 by KIP-732). EOS enabled changes default commit.interval.ms to 100 ms, consumers use isolation.level=read_committed, producers idempotent. Docs recommend replication factor 3 and min.insync.replicas=2. Core concepts: EOS means input offset commits, state-store updates and output writes complete atomically, i.e. Kafka-to-Kafka read-process-write; side effects on external systems (DB, HTTP) are NOT covered (foundational knowledge, consistent with doc wording "rather than treating Kafka as an external system"). KIP-447 (producer scalability for EOS via consumer group metadata) underlies v2 (foundational; not fetched).
- Source: https://kafka.apache.org/42/streams/developer-guide/config-streams/ ; https://kafka.apache.org/42/streams/core-concepts/
- Confidence: high
- Accessed: 2026-10-08

### Stream-table duality sources
Kafka Streams core concepts: stream = changelog of a table (replay rebuilds table); table = snapshot of latest value per key of a stream; used for elasticity, fault-tolerant state, interactive queries. Confluent docs host the same text (platform 7.x streams/concepts page). Kreps, "The Log: What every software engineer should know about real-time data's unifying abstraction", LinkedIn Engineering, 16 Dec 2013 (URL below; the direct fetch returned 404 but search confirms the URL). Kafka log compaction doc (Confluent) supports the changelog/compacted-topic angle.
- Source: https://engineering.linkedin.com/distributed-systems/log-what-every-software-engineer-should-know-about-real-time-datas-unifying ; https://docs.confluent.io/platform/7.9/streams/concepts.html ; https://docs.confluent.io/kafka/design/log_compaction.html
- Confidence: high (Kreps URL: medium, fetch 404 on a guessed variant but search result gives this canonical URL)
- Accessed: 2026-10-08

### DDIA 2nd edition
Published: O'Reilly, Kleppmann and Chris Riccomini; Kleppmann's own page says "O'Reilly Media, March 2026", ~670 pages. A search snippet says Feb 2026 (early release/ebook likely) and print 6 Mar 2026. 1st edition: 2017. ISBN paperback 9781098119065.
- Source: https://martin.kleppmann.com/2026/03/24/designing-data-intensive-applications-2e.html
- Confidence: high (month: March 2026)
- Accessed: 2026-10-08

### Flink watermark and event time
Docs (stable = 2.3.0): Watermark(t) declares that event time in the stream has reached t, i.e. no further elements with timestamp t' <= t should arrive. Event time = time each event occurred at its producer, embedded in the record. Watermarks flow inline; with multiple input streams, operator uses minimum; late elements (arriving after watermark) can be handled with configuration (allowed lateness is a window concept; exact API not fetched in this pass).
- Source: https://nightlies.apache.org/flink/flink-docs-stable/docs/concepts/time/
- Confidence: high
- Accessed: 2026-10-08

### OpenTelemetry messaging semantic conventions
Status: messaging spans and registry attributes are marked "Development" (not stable). Instrumentations should keep backward compatibility, with OTEL_SEMCONV_STABILITY_OPT_IN for migration. operation.type values: create, send, receive, process, settle. Span kinds: create/send (producer) = PRODUCER; send (client) / receive / settle = CLIENT; process = CONSUMER. Span links are the default producer-consumer correlation mechanism (works for batches). Attributes: messaging.system ("kafka"), messaging.destination.name, messaging.operation.name, messaging.operation.type, messaging.message.id, messaging.batch.message_count, messaging.client.id, messaging.consumer.group.name, messaging.destination.partition.id, messaging.kafka.message.key, messaging.kafka.message.tombstone, messaging.kafka.offset, messaging.kafka.cluster.id. Note newer names: consumer group is messaging.consumer.group.name (older: messaging.kafka.consumer.group); older messaging.kafka.destination.partition replaced by messaging.destination.partition.id.
- Source: https://opentelemetry.io/docs/specs/semconv/messaging/messaging-spans/ ; https://opentelemetry.io/docs/specs/semconv/messaging/kafka/ ; https://opentelemetry.io/docs/specs/semconv/registry/attributes/messaging/
- Confidence: high for names/status at fetch time; medium on "linking" nuance for process spans (summary only)
- Accessed: 2026-10-08

### W3C Trace Context
W3C Recommendation, "Trace Context" (Level 1), published 23 Nov 2021. traceparent: version, trace-id, parent-id, trace-flags (fixed-length). tracestate: optional vendor-specific key/value list. Level 2 exists as a separate draft/CR track (not confirmed in this pass); the fetched page presented only Level 1 as Recommendation.
- Source: https://www.w3.org/TR/trace-context/
- Confidence: high
- Accessed: 2026-10-08

### Testcontainers Kafka and @ServiceConnection
Testcontainers Kafka module: KafkaContainer (apache/kafka and apache/kafka-native images; KRaft) and ConfluentKafkaContainer (confluentinc/cp-kafka 7.4.0+); the old org.testcontainers.containers.KafkaContainer (Zookeeper-era) is deprecated. Docs show artifact org.testcontainers:testcontainers-kafka 2.0.5 (Testcontainers 2.x; module artifact names changed in 2.x - verify package org.testcontainers.kafka.* in code). Spring Boot docs: @ServiceConnection for Kafka supports KafkaContainer, ConfluentKafkaContainer, RedpandaContainer; requires spring-boot-testcontainers. @ServiceConnection introduced in Spring Boot 3.1 (ConnectionDetails beans).
- Source: https://java.testcontainers.org/modules/kafka/ ; https://docs.spring.io/spring-boot/reference/testing/testcontainers.html ; https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-3.1-Release-Notes
- Confidence: high
- Accessed: 2026-10-08

### Awaitility
GitHub: latest 4.3.1 (2026-04-17), Apache-2.0, ~4k stars, active. Maven metadata fetched showed 4.3.0 (Feb 2025) - likely stale/cached.
- Source: https://github.com/awaitility/awaitility
- Confidence: medium
- Accessed: 2026-10-08

### EventCatalog
Open-source, self-hosted architecture documentation/catalog for domains, services, events/commands/queries, schemas (AsyncAPI, OpenAPI, Avro, Protobuf, JSON Schema), flows; generators for Kafka, Confluent, EventBridge; MCP server and AI chat. Repo ~2.9k stars; license is mixed: MIT for most code plus an EventCatalog Commercial License for specific features; enterprise/paid options exist. Actively developed (~1.8k commits).
- Source: https://github.com/event-catalog/eventcatalog ; https://www.eventcatalog.dev/
- Confidence: medium (license split not verified in LICENSE file)
- Accessed: 2026-10-08

### Spring Kafka observation
Since Spring Kafka 3.0. KafkaTemplate.setObservationEnabled(boolean) and ContainerProperties.setObservationEnabled(boolean): disabled by default (field is plain boolean, javadoc "Set to true to enable observation via Micrometer"); when enabled, the legacy Micrometer Timers are replaced by observations. Context propagation: KafkaRecordSenderContext carrier writes to ProducerRecord headers (propagator-driven, so traceparent for the W3C propagator in Micrometer Tracing/OTel bridge); receiver side reads from record headers. Batch listeners create no observations by default; containerProperties.setRecordObservationsInBatch(true) creates one per record (not propagated to listener method). Spring Boot properties spring.kafka.template.observation-enabled and spring.kafka.listener.observation-enabled exist; Boot's KafkaProperties source shows default false.
- Source: https://docs.spring.io/spring-kafka/reference/kafka/micrometer.html ; https://raw.githubusercontent.com/spring-projects/spring-kafka/main/spring-kafka/src/main/java/org/springframework/kafka/core/KafkaTemplate.java ; https://raw.githubusercontent.com/spring-projects/spring-boot/main/module/spring-boot-kafka/src/main/java/org/springframework/boot/kafka/autoconfigure/KafkaProperties.java
- Confidence: high on defaults (source); medium on exact header names (propagator-dependent; not verified)
- Accessed: 2026-10-08

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Boot observation-enabled default | Boot 4.1.1 properties appendix (via fetch summary): true | KafkaProperties source on main: false; Spring Kafka KafkaTemplate: false | Likely summary error; write "off by default, must be enabled" and tell readers to check their Boot version |
| Awaitility latest | GitHub: 4.3.1 (Apr 2026) | Maven metadata: 4.3.0 (Feb 2025) | Prefer GitHub; recheck Maven Central before pinning version |
| DDIA 2e date | Kleppmann page: March 2026 | Search snippet: Feb 2026 | Use "2026" / March 2026 |

## Could not verify
- Kreps URL fetched directly (404 on one variant) — use search-confirmed URL, hedge.
- Exact header names written by Spring Kafka observation (traceparent vs b3) — recommend write with hedging: depends on configured propagator.
- Flink allowed-lateness doc text — not fetched; recommend consult DataStream windows doc if cited.
- Whether Kafka 4.4 exists (downloads summary only listed 4.3.1/4.2.2/4.1.2) — recheck before publishing.
- W3C Trace Context Level 2 status — not checked.
- KIP-447 page not fetched (foundational).

## Implications for the documentation
- Flink is now 2.x (2.3.0); do not describe DataSet API/SourceFunction as usable; use Flink 2.x API examples and mention 1.20 LTS only for legacy.
- OTel messaging conventions are still Development: state this explicitly and pin an instrumentation/semconv version; note attribute renames.
- Spring Kafka observation must be enabled explicitly (do not claim default-on); batch listeners need extra property.
- Testcontainers: use new KafkaContainer (apache/kafka) or ConfluentKafkaContainer; do not use the deprecated Zookeeper-era class; check Testcontainers 2.x package/artifact names.
- DDIA 2e (2026) now exists: cite 2e with 1e (2017) as historical.
- EOS must be framed as Kafka-to-Kafka only; pair with outbox/idempotent consumers for external side effects.
