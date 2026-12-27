---
topic: kafka-delivery
chapters: [7, 8]
date: 2026-10-08
---

# Research: Kafka delivery, outbox/CDC, EOS, consumer scaling

## Questions to answer
- [x] Q1 Debezium version + EventRouter — stable docs/releases page shows 3.7 (2026-09-29); class io.debezium.transforms.outbox.EventRouter; defaults below.
- [x] Q2 EOS KIPs — KIP-98 (0.11), KIP-447 (2.6), KIP-890 (4.0 announcement lists server-side defenses), KIP-939 config present in 4.1 and 4.2 docs; latest Kafka 4.3.1 (2026-06-25); enable.idempotence default true.
- [x] Q3 Polling pitfall — documented in PG docs (sequences non-transactional) and event-driven.io; fixes below.
- [x] Q4 max_slot_wal_keep_size — added in PG 13, default -1 (unlimited).
- [x] Q5 Partitioner — confirmed (keyed = hash; unkeyed = KIP-794 uniform sticky, Kafka 3.3). murmur2 not shown in fetched pages (foundational).
- [x] Q6 KIP-848 — GA in Kafka 4.0; group.protocol=consumer (default classic).
- [x] Q7 KIP-932 — early access 4.0, preview 4.1, production-ready 4.2; ordering only within a batch.
- [x] Q8 @RetryableTopic — suffixes -retry / -dlt, default 3 attempts, 1000 ms fixed; ordering lost.
- [x] Q9 RabbitMQ SAC / consistent hash / super streams — confirmed.
- [x] Q10 KEDA — type `kafka`, lagThreshold default 10.

## Findings

### Debezium version
Debezium releases page lists 3.7 as latest stable (released 2026-09-29); the stable reference docs are 3.7. A web-search summary pointed to 3.6.2.Final (2026-09-01) as latest, which is just earlier than 3.7. Use "3.x (3.7 as of Oct 2026)".
- Source: https://debezium.io/releases/ ; https://debezium.io/documentation/reference/stable/transformations/outbox-event-router.html
- Confidence: high (releases page) 
- Accessed: 2026-10-08

### Outbox Event Router SMT (docs v3.7)
Class: `io.debezium.transforms.outbox.EventRouter`. Defaults:
- table.field.event.id = `id`; table.field.event.key = `aggregateid`; table.field.event.payload = `payload`; table.field.event.timestamp = none (optional)
- table.expand.json.payload = `false`; table.json.payload.null.behavior = `ignore`; table.json.payload.empty.array.behavior = `ignore`
- table.op.invalid.behavior = `warn` (what to do on UPDATE; warn/error/fatal); table.field.additional.missing = `error`
- table.fields.additional.placement: none (add columns to header/envelope)
- route.by.field = `aggregatetype`; route.topic.replacement = `outbox.event.${routedByValue}`; route.topic.regex = `(?<routedByValue>.*)`; route.tombstone.on.empty.payload = `false`
- tracing.span.context.field = `tracingspancontext`; tracing.operation.name = `debezium-read`
Recommended outbox columns: `id` (uuid, becomes message header), `aggregatetype` (varchar, topic routing), `aggregateid` (varchar, message key -> partition ordering), `type` (varchar), `payload` (jsonb). Only inserts are expected to be meaningful (updates trigger warn by default); deletes are ignored.
- Source: https://debezium.io/documentation/reference/stable/transformations/outbox-event-router.html
- Confidence: high
- Accessed: 2026-10-08

### Latest Kafka version
Latest supported release is 4.3.1 (2026-06-25); 4.2.0 was released 2026-02-17 (38 KIPs); 4.2.1 on 2026-05-30; 4.1.2 on 2026-03-17.
- Source: https://kafka.apache.org/community/downloads/
- Confidence: high (4.3.1 per downloads page as of access; a newer release after June is not seen)
- Accessed: 2026-10-08

### Idempotence default
Producer config docs (4.2): enable.idempotence default `true`; requires acks=all, retries>0, max.in.flight<=5, otherwise ConfigException if explicitly conflicting. Exact "since 3.0" claim not verified in these fetched pages (foundational knowledge: KIP-679, Kafka 3.0).
- Source: https://kafka.apache.org/42/configuration/producer-configs/
- Confidence: high (default), medium (3.0 version)
- Accessed: 2026-10-08

### EOS KIPs
- KIP-98 (idempotent producer + transactions, Kafka 0.11): foundational, not re-fetched. Confidence: high (unsourced).
- KIP-447: status Adopted in 2.6.0; adds sendOffsetsToTransaction(offsets, ConsumerGroupMetadata) so one transactional producer can serve dynamically assigned partitions (no producer-per-partition); fencing uses group generation; transaction.timeout default dropped from 60s to 10s (KIP text; check current client default before stating); new PendingTransactionException. "EOS v2" (Streams exactly_once_v2) is the Streams adoption of this (2.5 brokers / 2.6 clients, foundational).
  Source: https://cwiki.apache.org/confluence/display/KAFKA/KIP-447%3A+Producer+scalability+for+exactly+once+semantics — Confidence: high
- KIP-890 (server-side defense): wiki status Approved. Part 1 = broker verifies partition is in the transaction (AddPartitionsToTxn verifyOnly) for old clients; Part 2 = epoch bump after every commit/abort and implicit partition add on first produce, gated by a transaction protocol feature version. Kafka 4.0 announcement lists KIP-890 server-side defenses as reducing zombie transactions. Exact split of which part ships in which release not verified.
  Sources: https://cwiki.apache.org/confluence/display/KAFKA/KIP-890%3A+Transactions+Server-Side+Defense ; https://kafka.apache.org/blog/2025/03/18/apache-kafka-4.0.0-release-announcement/ — Confidence: medium
- KIP-939 (participation in external 2PC): wiki status Accepted, target Kafka 4.1 (per Conduktor KIP explorer). Producer config `transaction.two.phase.commit.enable` (default false; transactions never expire) is documented in both 4.1 and 4.2 producer config pages, so the producer-side support exists in 4.1+. New producer API prepareTransaction()/completeTransaction(), new TWO_PHASE_COMMIT ACL. Intended use: atomic dual write Kafka + DB. Not mentioned in 4.1/4.2 announcement; treat as advanced, niche; no mainstream framework (Spring) support verified. Note: KIP-1310 "General Transaction Session" seen in search (not read).
  Sources: https://cwiki.apache.org/confluence/display/KAFKA/KIP-939%3A+Support+Participation+in+2PC ; https://kafka.apache.org/41/configuration/producer-configs/ ; https://kafka-options-explorer.conduktor.io/kip/939/ — Confidence: medium
- Accessed: 2026-10-08

### Outbox polling pitfall (PostgreSQL)
PG docs: nextval values are never returned on rollback and sequences cannot give gapless numbering (also gaps with ON CONFLICT DO NOTHING, and crashes). Because the value is assigned at insert, not commit, tx A (id 10) may commit after tx B (id 11); a poller that already read 11 and stored last_seen=11 never sees 10. Fixes (event-driven.io, Oskar Dudycz): (1) gapless counter table with locking — serializes writers, poor throughput; (2) gap detection with delay/high-water mark and tombstones (Marten style) — complex; (3) store `xid8` (pg_current_xact_id()) in the row and read only rows with xid < pg_snapshot_xmin(pg_current_snapshot()), ordering by (xid, position) — no lost rows since all lower xids are finished. PG docs confirm pg_snapshot_xmin = lowest still-active xid, xid8 is 64-bit non-wrapping. Other fix (foundational/standard): use log-based CDC (Debezium reads WAL in commit order), or single writer / advisory lock (reduces concurrency). Caveats on xid approach: long-running transactions hold back xmin and stall the outbox (also stalls vacuum); prepared transactions likewise.
- Sources: https://www.postgresql.org/docs/current/functions-sequence.html ; https://www.postgresql.org/docs/current/functions-info.html ; https://event-driven.io/en/ordering_in_postgres_outbox/
- Confidence: high
- Accessed: 2026-10-08

### max_slot_wal_keep_size
Introduced in PG 13 (release notes: "Allow WAL storage for replication slots to be limited by max_slot_wal_keep_size"). Default -1 = unlimited retention. If set and a slot's restart_lsn lags beyond the limit at checkpoint, WAL is removed and the slot is invalidated (wal_status `lost`, unusable; consumer such as Debezium must re-snapshot). Units default MB. Only in postgresql.conf/command line (reload suffices — not re-verified). Without a limit, an inactive/slow slot retains WAL until pg_wal fills the disk and the primary stops. Monitor via pg_replication_slots (wal_status, restart_lsn, inactive_since in newer versions). Debezium docs mention heartbeat.interval.ms and slot.drop.on.stop as related (details of the WAL growth section were not read).
- Sources: https://www.postgresql.org/docs/current/runtime-config-replication.html ; https://www.postgresql.org/docs/13/release-13.html ; https://www.postgresql.org/docs/current/view-pg-replication-slots.html
- Confidence: high
- Accessed: 2026-10-08

### Producer default partitioner
Config partitioner.class default null: built-in logic. Keyed records: hash of key (murmur2 mod partition count — foundational, not stated in fetched page) unless partitioner.ignore.keys=true (default false). Unkeyed: KIP-794 strictly-uniform sticky partitioner (Kafka 3.3): sticks to a partition until batch.size bytes produced, then switches; partitioner.adaptive.partitioning.enable default true biases toward faster brokers (partitioner.availability.timeout.ms exists, not fetched). KIP-794 states keyed behaviour unchanged. KIP-480 (sticky, 2.4) was the predecessor, superseded. Release 3.3 confirmed via Kafka 3.3 coverage (search snippet).
- Sources: https://kafka.apache.org/42/configuration/producer-configs/ ; https://cwiki.apache.org/confluence/display/KAFKA/KIP-794%3A+Strictly+Uniform+Sticky+Partitioner
- Confidence: high
- Accessed: 2026-10-08
- Implication: changing partition count remaps keys (foundational).

### KIP-848 next-gen consumer protocol
GA in Kafka 4.0 (announcement 2025-03-18: "now generally available"). Client opt-in: `group.protocol=consumer` (default still `classic` in 4.2 consumer docs); server-side assignors via group.remote.assignor (null -> first of broker group.consumer.assignors). Heartbeat/session timeouts become broker-controlled under the new protocol.
- Sources: https://kafka.apache.org/blog/2025/03/18/apache-kafka-4.0.0-release-announcement/ ; https://kafka.apache.org/42/configuration/consumer-configs/
- Confidence: high
- Accessed: 2026-10-08
- Note: Spring Kafka support for group.protocol=consumer not verified.

### KIP-932 share groups
Early access in 4.0, "preview, not ready for production" in 4.1, declared production-ready in 4.2.0 (Feb 2026; adds RENEW ack type KIP-1222, adaptive batching KIP-1224, lag metrics KIP-1226). KafkaShareConsumer is a separate API. Ordering: records inside one delivered batch are in increasing offset order; no ordering guarantee across batches (redelivery after failure/timeout reorders). Multiple consumers can process the same partition concurrently with per-record ack and delivery counts. So share groups are unsuitable where per-aggregate ordering matters (typical domain events). Wiki page status "Accepted" (page updated Jan 2026).
- Sources: https://kafka.apache.org/blog/2026/02/17/apache-kafka-4.2.0-release-announcement/ ; https://kafka.apache.org/blog/2025/09/04/apache-kafka-4.1.0-release-announcement/ ; https://cwiki.apache.org/confluence/display/KAFKA/KIP-932%3A+Queues+for+Kafka
- Confidence: high (status), high (ordering)
- Accessed: 2026-10-08

### Spring Kafka @RetryableTopic (docs for 4.1.1)
Default suffixes -retry and -dlt; topics suffixed with delay by default (my-topic-retry-1000 ...) or index (SUFFIX_WITH_INDEX_VALUE); how-it-works page example uses -retry-1000, -2000, -4000 and -dlt. Since 4.1 default reuses a single retry topic for same-interval delays (SINGLE_TOPIC) — check before stating generally (prior versions created per-attempt topics). Default attempts 3 (first attempt counts), FixedBackOff 1000 ms; no global timeout; retry all exceptions; auto-created topics: partitions 1, replication -1 (broker default) since 3.0 (so retry topics have 1 partition by default unless configured). Docs explicitly state: using this strategy loses Kafka ordering guarantees for the topic. Not supported with batch listeners; cannot combine with container transactions. Pause/resume of partition used for backoff.
- Sources: https://docs.spring.io/spring-kafka/reference/retrytopic/topic-naming.html ; .../how-the-pattern-works.html ; .../features.html ; https://docs.spring.io/spring-kafka/reference/retrytopic.html
- Confidence: high
- Accessed: 2026-10-08

### RabbitMQ SAC, consistent hash, super streams
- Single Active Consumer: queue argument `x-single-active-consumer=true`; only one consumer receives from the queue at a time, others standby for automatic failover; preserves order; cannot be set via policy (only declare args).
- Consistent hash exchange plugin: distributes messages across queues by hashing routing key (or header/property); same key always goes to same queue (while topology stable), giving per-key affinity; README does not discuss ordering/SAC. Common pattern (foundational): consistent-hash exchange + SAC per queue = Kafka-like partitioned ordered consumption.
- Streams: SAC supported on streams since RabbitMQ 3.11; super streams = partitioned streams, integrate with SAC to give ordering per partition with one active consumer per partition.
- Sources: https://www.rabbitmq.com/docs/consumers ; https://github.com/rabbitmq/rabbitmq-server/blob/main/deps/rabbitmq_consistent_hash_exchange/README.md ; https://www.rabbitmq.com/docs/streams
- Confidence: high
- Accessed: 2026-10-08

### KEDA Kafka scaler
Trigger type `kafka`. lagThreshold default 10 (target total lag, summed over partitions); activationLagThreshold 0; allowIdleConsumers false (replicas capped at partition count); limitToPartitionsWithLag false; scaleToZeroOnInvalidOffset false; offsetResetPolicy latest.
- Source: https://keda.sh/docs/latest/scalers/apache-kafka/
- Confidence: high
- Accessed: 2026-10-08

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Debezium latest stable | debezium.io/releases: 3.7 (2026-09-29) | web-search summary (apievangelist): 3.6.2 (2026-09-01) | 3.7 is newer; trust official page |
| KIP-939 release | Wiki: Accepted, no target; explorer: target 4.1 | Producer config present in 4.1 docs | Implemented in 4.1 per docs; not mentioned in release announcements |

## Could not verify
- KIP-890 part 1 vs part 2 exact release versions (4.0 vs earlier 3.x) — queries: fetched KIP page and 4.0 announcement — recommendation: write "server-side defenses in 4.0 / transaction protocol v2" with hedging
- Debezium doc text on WAL growth/inactive slots (page >300k chars, partially read) — recommendation: cite PG docs instead, or fetch further
- KIP-480 release number (2.4) and KIP-98 (0.11), idempotence default since 3.0 — foundational, not fetched
- murmur2 in default partitioner — not stated on fetched page; foundational knowledge, write as such
- Spring Kafka support for KIP-848 group.protocol=consumer and share groups — not checked
- Current default transaction.timeout.ms and which Spring Kafka version corresponds to which Kafka client — not checked

## Implications for the documentation
- Debezium examples should target 3.x (3.7); EventRouter defaults match the outline assumptions (route.topic.replacement default confirmed). `table.field.event.key` default is `aggregateid`.
- KIP-932 is now production-ready (4.2) — outline claiming "preview" would be outdated; but its ordering relaxation means not for aggregate-ordered event streams.
- KIP-939 exists in 4.1+, so "Kafka cannot participate in 2PC" claims should be softened; still not an outbox replacement for typical Spring apps.
- @RetryableTopic breaks ordering — pair with per-key blocking retries or park-and-continue discussion; retry topics default 1 partition.
- Latest Kafka is 4.3.1; KIP-848 GA since 4.0 but opt-in (default classic).
- Polling outbox: recommend xid8 watermark option as alternative to CDC; warn about long transactions.
