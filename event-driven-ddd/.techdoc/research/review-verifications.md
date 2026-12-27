---
topic: review-verifications
chapters: [5, 7, 8, 9, 12]
date: 2026-10-09
---

# Research: review-verifications

## Questions to answer
- [x] 1 DLPR default topic/partition — `<originalTopic>-dlt` (NOT `.DLT`), same partition; DLT needs >= partitions of original (high)
- [x] 2 DefaultErrorHandler defaults — FixedBackOff(0,9) = 10 attempts, then recoverer (default logs); DeserializationException is fatal; ErrorHandlingDeserializer required (high)
- [x] 3 Backoff vs max.poll — default handler suspends (sleeps in) consumer thread; ContainerPausingBackOffHandler since 2.9; no explicit "total < max.poll.interval" sentence found (medium-high)
- [x] 4 Spring Data events — published inside repo-proxy tx (by source ordering); save()'s own tx suffices (medium-high, derived from source)
- [x] 5 Streams grace — late = after windowEnd + grace; delay = stream_time - record_ts (high)
- [x] 6 Versioned stores — yes, get(key, streamRecordTimestamp); Kafka 3.5; API confirmed (high)
- [x] 7 Co-partitioning — same partition count required; TopologyException at assignment (with caveat) (medium-high)
- [x] 8 KIP-848 — yes, incremental, no global sync barrier; GA in 4.0 (high)
- [x] 9 Temporal determinism — confirmed (high)
- [x] 10 Debezium — syntax is `column:placement:alias`; confirmed (high)
- [x] 11 Modulith — republish default false; externalization default mode is native listener-based ("module-listener" in appendix); not auto-poll (high/medium)
- [ ] 12 EDPB PDF — PDF downloaded but could not be read (no pdftoppm; WebFetch gave binary garbage). Only secondary sources confirm (medium-low for exact wording)

## Findings

### 1. DeadLetterPublishingRecoverer defaults
Docs: "By default, the dead-letter record is sent to a topic named `<originalTopic>-dlt` (the original topic name suffixed with `-dlt`) and to the same partition as the original record." Therefore with the default resolver "the dead-letter topic must have at least as many partitions as the original topic." Custom resolver can return a TopicPartition (docs example uses `r.topic() + ".failures"`) or null partition to let the producer choose. Note: the `-dlt` suffix is Spring Kafka 2.x/3.x/4.x style (older 2.2-era docs used `.DLT`); trust current doc.
- Source: https://docs.spring.io/spring-kafka/reference/kafka/annotation-error-handling.html
- Confidence: high
- Accessed: 2026-10-09

### 2. DefaultErrorHandler defaults
Default BackOff is `FixedBackOff(0L, 9)` = 10 total deliveries (1 + 9 retries), no delay. After exhaustion the recoverer is called; default recoverer logs the record (and the offset is committed, i.e. record skipped). Fatal (not retried) exceptions by default: DeserializationException, MessageConversionException, ConversionException, MethodArgumentResolutionException, NoSuchMethodException, ClassCastException ("unlikely to be resolved on a retried delivery"). Without ErrorHandlingDeserializer, the deserializer throws inside `poll()`, so Spring has no way to handle it through the normal error handler; with it, the failure becomes null value + DeserializationException header, container calls the error handler, and the record is NOT passed to the listener.
- Source: https://docs.spring.io/spring-kafka/reference/kafka/annotation-error-handling.html ; ErrorHandlingDeserializer page was fetched via https://docs.spring.io/spring-kafka/reference/kafka/serdes.html
- Confidence: high (the "default recoverer logs and skips" is from the doc summary; the 10-attempts arithmetic is documented)
- Accessed: 2026-10-09

### 3. Backoff mechanics vs max.poll.interval.ms
Failed record + unprocessed records are re-fetched via seeks (example: listener fails on 4th of 6 records -> commit first 3, seek partitions to the unprocessed offsets, next poll returns them). Since 2.9 `seekAfterError=false` avoids seeking: handler builds a new ConsumerRecords of the unprocessed records and resubmits to listener. Waiting for the back off: "The default handler simply suspends the thread until the back off time passes (or the container is stopped)" (short sleep loop checking for stop). Hence the consumer thread is not polling during back off. `ContainerPausingBackOffHandler` (since 2.9): "pauses the listener container until the back off time passes and then resumes the container. This is useful when the delays are longer than the `max.poll.interval.ms` consumer property." I did NOT find an explicit sentence "total/individual back off must be less than max.poll.interval.ms" in the fetched text; only the implied guidance above. Inference (not doc-stated): with default handler, each individual blocking delay (and the processing of the batch incl. delays, since the sleep happens between polls) must fit under max.poll.interval.ms, otherwise the member is kicked from group.
- Source: https://docs.spring.io/spring-kafka/reference/kafka/annotation-error-handling.html
- Confidence: medium-high
- Accessed: 2026-10-09

### 4. Spring Data domain events and transactions
Docs page (core-domain-events) says nothing about transactions; events are triggered by save/saveAll/delete/deleteAll/deleteAllInBatch/deleteInBatch, not deleteById, and only when the aggregate instance is passed. Source: EventPublishingMethodInterceptor calls `invocation.proceed()` first, then publishes events, then calls the @AfterDomainEventPublication method. Ordering: in TransactionalRepositoryFactoryBeanSupport.createRepositoryFactory() the exception-translation and tx post-processors are added to the factory; EventPublishingRepositoryProxyPostProcessor is added later in RepositoryFactoryBeanSupport.afterPropertiesSet() (`factory.addRepositoryProxyPostProcessor(new EventPublishingRepositoryProxyPostProcessor(publisher))`) after createRepositoryFactory(). Each post-processor does `factory.addAdvice(...)`, which appends, so tx interceptor is outer and event interceptor inner => events are published inside the repository method's transaction (for repository methods that are transactional, e.g. SimpleJpaRepository.save is @Transactional). Consequence (inference from this ordering + Spring Framework semantics): if the caller has no surrounding @Transactional, save()'s own transaction is the active one when events are published, so a `@TransactionalEventListener(AFTER_COMMIT)` still fires, right after save() returns/commits. If the caller has no transaction AND repository method is not transactional, `@TransactionalEventListener` does not fire unless `fallbackExecution=true` (Spring Framework documented behaviour; not re-fetched). Note: my fetch tool summarised via a small model; the order claim is derived from reading code snippets, not an explicit doc statement.
- Source: https://docs.spring.io/spring-data/commons/reference/repositories/core-domain-events.html ; https://github.com/spring-projects/spring-data-commons (EventPublishingRepositoryProxyPostProcessor.java, RepositoryFactoryBeanSupport.java, TransactionalRepositoryFactoryBeanSupport.java, RepositoryFactorySupport.java on main)
- Confidence: medium-high
- Accessed: 2026-10-09

### 5. Kafka Streams stream time / grace
Kafka Streams has no explicit watermark; "stream time" is the max record timestamp seen so far (foundational). Javadoc TimeWindows: window close "after which any incoming records are considered late and will be rejected, is defined as `windowEnd + afterWindowEnd`"; delay = stream_time - record_timestamp. `ofSizeAndGrace(size, grace)` gives tumbling windows (advance = size). Late records past grace are dropped (and counted in the dropped-records metric - foundational, not re-verified). Stream time advances per-task by record timestamps, not wall clock.
- Source: https://kafka.apache.org/42/javadoc/org/apache/kafka/streams/kstream/TimeWindows.html
- Confidence: high
- Accessed: 2026-10-09

### 6. Versioned state stores
KIP-914 (DSL semantics for versioned stores), proposed for Kafka 3.5: stream-table join processor "performs a `get(key, timestamp)` instead, where `timestamp` is the stream-side record's timestamp"; if timestamp older than store history retention, inner join emits nothing, left join emits null table value. API: `Stores.persistentVersionedKeyValueStore(String name, Duration historyRetention)` and overload with `Duration segmentInterval`, returns `VersionedBytesStoreSupplier`. historyRetention also bounds the grace for out-of-order writes. Introduced in Kafka 3.5 (KIP-889 via Confluent blog/search; KIP-914 page "proposed for 3.5"). Used with `Materialized.as(Stores.persistentVersionedKeyValueStore(...))` on the KTable (foundational; Confluent tutorial exists).
- Source: https://cwiki.apache.org/confluence/display/KAFKA/KIP-914%3A+DSL+Processor+Semantics+for+Versioned+Stores ; https://cwiki.apache.org/confluence/display/KAFKA/KIP-889%3A+Versioned+State+Stores ; https://kafka.apache.org/42/javadoc/org/apache/kafka/streams/state/Stores.html
- Confidence: high (3.5 version from KIP text + Confluent blog; 3.5 release notes page not directly fetched)
- Accessed: 2026-10-09

### 7. Co-partitioning
Requirement: join inputs must have the same number of partitions and same partitioning strategy. Docs (Confluent mirror of Kafka docs): during partition assignment Kafka Streams checks partition counts and throws an exception if they differ (old text says `TopologyBuilderException`; current exception class is `TopologyException`). Kafka cannot verify partitioning strategy. Exceptions: KStream-GlobalKTable and KTable-KTable foreign-key joins. Caveat from a secondary source (Conduktor, not verified against code): since 3.2 the check is skipped when the topology has no repartition topics. Treat as lead only.
- Source: https://docs.confluent.io/platform/current/streams/developer-guide/dsl-api.html (apache kafka.apache.org docs pages were not fetchable by the tool) ; secondary: https://www.conduktor.io/kafka-streams/joins
- Confidence: medium-high for requirement; low for the 3.2 caveat
- Accessed: 2026-10-09

### 8. KIP-848
Quote: "The protocol should be truly incremental and cooperative and should not rely on a global synchronization barrier anymore." Also: "The consumer rebalance protocol with server side assignors is GA in Apache Kafka 4.0." Members reconcile their assignments independently; only partitions that move are revoked. (Client opt-in: `group.protocol=consumer` - foundational/not re-verified here; Spring Kafka support of it not checked.)
- Source: https://cwiki.apache.org/confluence/display/KAFKA/KIP-848%3A+The+Next+Generation+of+the+Consumer+Rebalance+Protocol
- Confidence: high
- Accessed: 2026-10-09

### 9. Temporal determinism
Quote: "Any time your Workflow code is executed it makes the same Workflow API calls in the same sequence, given the same input." Non-deterministic work (API calls, DB queries, LLM calls) belongs in Activities; Commands must not be reordered/added/removed without versioning.
- Source: https://docs.temporal.io/workflow-definition
- Confidence: high
- Accessed: 2026-10-09

### 10. Debezium EventRouter additional fields
Key: `transforms.outbox.table.fields.additional.placement`; value is a comma-separated list of `columnName:placement:alias`, placement is `header` or `envelope`, alias optional. Doc example: `eventType:header:type` -> header key `type`, value from column `eventType`. So `type:header:eventType` means column `type` goes into header named `eventType` (column first, alias last). Defaults: `aggregateid` is key, `payload` is value, topic `outbox.event.${routedByValue}` from `aggregatetype`.
- Source: https://debezium.io/documentation/reference/stable/transformations/outbox-event-router.html
- Confidence: high
- Accessed: 2026-10-09

### 11. Spring Modulith
- `spring.modulith.events.republish-outstanding-events-on-restart` default `false`; appendix warns it is usually not recommended with multiple instances (others may still be processing). Docs: "Automatic re-publication ... can be enabled via" this property. So NOT resubmitted automatically by default; manual via `IncompleteEventPublications.resubmitIncompletePublications(...)` / `FailedEventPublications.resubmit(...)` (since 2.0).
- `spring.modulith.events.externalization.mode`: appendix says default `module-listener` (externalized via an @ApplicationModuleListener-style native listener); alternative `outbox` (Namastack / JobRunr). The user's guess "direct" is NOT the documented value. Docs note the default "lacks critical features" of a real outbox.
- Registry: writes publication entries (one per transactional listener) in the original business transaction; listeners then invoked via @TransactionalEventListener (after commit; @ApplicationModuleListener = @Async + REQUIRES_NEW + @TransactionalEventListener). Dispatch is event-driven right after commit, not polling. The only scheduled component is the optional Staleness Monitor (since 2.0, active only when a staleness duration is non-zero) which marks old PUBLISHED/PROCESSING/RESUBMITTED as FAILED; it does not resubmit. Status values: PUBLISHED, PROCESSING, COMPLETED, FAILED, RESUBMITTED. Default completion mode UPDATE.
- Source: https://docs.spring.io/spring-modulith/reference/events.html ; https://docs.spring.io/spring-modulith/reference/appendix.html
- Confidence: high for republish default and mechanism; medium for externalization default name (small-model summary of appendix; the events page describes it as "native implementation based on async listeners")
- Accessed: 2026-10-09

### 12. EDPB Guidelines 02/2025
Could not read the PDF (https://www.edpb.europa.eu/system/files/2025-04/edpb_guidelines_202502_blockchain_en.pdf is the consultation draft, downloaded but WebFetch returned binary; Read tool needs pdftoppm which is absent). EDPB page indicates the consultation version is marked obsolete and a final version exists (not located; one search snippet claimed "v2.0 adopted July 2026" - unverified). Secondary sources (law-firm summaries via search, ppc.land, CMS) consistently say: the EDPB recommends rendering data effectively unidentifiable, e.g. erasing off-chain components or destroying encryption keys; where on/off-chain design was planned from outset, erasing off-chain data can prevent future identification though the on-chain record persists; storing personal data on-chain should be avoided; encryption may be overtaken by time. McCann FitzGerald summary quotes "the rights to erasure, objection and rectification must be complied with by design". Exact wording of guidelines not verified.
- Source: https://www.edpb.europa.eu/our-work-tools/documents/public-consultations/2025/guidelines-022025-processing-personal-data_en ; secondary: https://www.mccannfitzgerald.com/knowledge/data-privacy-and-cyber-risk/considering-using-blockchain-with-personal-data-the-edpb-has-provided-guidance-open-for-public-consultation-until-9-june-2025 ; https://ppc.land/european-data-watchdog-issues-blockchain-processing-guidelines/
- Confidence: medium-low (secondary only)
- Accessed: 2026-10-09

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Join non-copartition exception | Confluent-mirrored docs: TopologyBuilderException (old name) | Conduktor: TopologyException, skipped since 3.2 if no repartition topic | Use TopologyException; hedge on caveat |
| Modulith externalization default | Appendix: `module-listener` | Events page: "native" async-listener implementation | Consistent in substance; "direct" is not a documented value |

## Could not verify
- Exact EDPB wording on erasure/key destruction, and final-vs-draft version status — queries: PDF fetch, Read, searches — recommendation: write with hedging, cite as "EDPB guidelines recommend rendering data unidentifiable (e.g. erasing off-chain data/keys)", or read PDF manually.
- Explicit doc statement that total back off must be < max.poll.interval.ms — recommendation: write as consequence/inference, not as a quote.
- Kafka 3.5 release-note confirmation for versioned stores (kafka.apache.org pages unreadable by tool) — recommendation: write 3.5 (KIP-914 text + Confluent blog agree).
- Conduktor claim on 3.2 co-partition check change — recommendation: drop or hedge.
- Spring Framework @TransactionalEventListener fallbackExecution behaviour not re-fetched (foundational).

## Implications for the documentation
- DLT name must be `-dlt` suffix, not `.DLT`.
- Modulith: do not claim "direct" externalization mode; default is `module-listener`; republish on restart is off by default; delivery is post-commit dispatch, not polling, so incomplete publications need explicit resubmission (or the property, with multi-instance caveat).
- Debezium placement syntax is column:placement:alias, so examples must put the column name first.
- Spring Data events: publish occurs inside the repository tx; safe to rely on AFTER_COMMIT even without caller @Transactional for save(), but deleteById does not publish.
- EDPB claim should be hedged or verified manually before final text.
