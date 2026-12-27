---
topic: task-queue-competitors
chapters: [10, 15]
date: 2026-10-07
---

# Research: Task-queue / job-processing competitors to RabbitMQ

## Questions to answer
- [x] Q1 Share groups (KIP-932) status — Early Access in 4.0 (Mar 2025), Preview in 4.1, production-ready/GA in 4.2.0 (released ~17 Feb 2026); 4.3.0 (22 May 2026) added tuning configs. DLQ (KIP-1191) targets 4.4, not 4.2/4.3.
- [x] Q2 Classic consumer group: one partition is consumed by exactly one consumer in a group; extra consumers idle; parallelism bounded by partitions.
- [x] Q3 Celery: RabbitMQ and Redis are the only "stable" brokers; SQS/Kafka/etc. experimental. Docs do not name RabbitMQ the sole default.
- [x] Q4 Sidekiq: basic fetch loses the job on crash; super_fetch is Pro-only.
- [x] Q5 BullMQ: stalled-job detection via lock renewal; lockDuration default 30 s; maxStalledCount default 1. Redis persistence caveat is partly foundational (see below).
- [x] Q6 SQS limits: confirmed; max message size is now 1 MiB (Aug 2025).
- [x] Q7 SNS filter policies: attribute-based and payload-based; limits found.
- [x] Q8 Redis Streams: consumer groups, PEL, XAUTOCLAIM; appendfsync everysec default.

## Findings

### Share groups timeline and status
- 4.0 (March 2025): Early Access. 4.1: Preview. 4.2.0: production-ready (Confluent blog dated 20 Feb 2026; Kafka 4.2.0 released 17 Feb 2026 per search summary). 4.3.0 released 22 May 2026 (25 KIPs); share-group items there: KIP-1240 (new broker/group configs, e.g. lock duration, max in-flight, delivery attempts) and KIP-1263 (assignment efficiency).
- Staged rollout (EA/Preview/GA) is from secondary sources (search summaries) plus the Confluent 4.2 blog for the GA claim; I did not open the kafka.apache.org 4.0/4.1 posts.
- The KIP-932 cwiki page still shows state "Accepted" (the KIP page is not updated to say "released"), so cite release notes/blogs for GA, not the KIP state.
- Source: https://www.confluent.io/blog/apache-kafka-4-2-release/ ; https://kafka.apache.org/blog/2026/05/22/apache-kafka-4.3.0-release-announcement/ ; https://cwiki.apache.org/confluence/display/KAFKA/KIP-932%3A+Queues+for+Kafka
- Confidence: high for 4.2 GA; medium for exact 4.0/4.1 labels
- Accessed: 2026-10-07

### Share group semantics and limitations
- Consumers cooperatively consume without exclusive partition assignment (can have more consumers than partitions). Per-record acknowledgement: Accept, Release (redeliver), Reject (no more delivery); 4.2 added RENEW (KIP-1222) to extend acquisition lock. Implicit vs explicit ack modes.
- At-least-once only; records may be delivered out of order, no strict ordering; delivery count is approximate; default max delivery attempts 5, after which the record is archived (dropped from delivery). No static membership; no fetch-from-follower (per KIP text).
- KIP-1206 (4.2): ShareAcquireMode batch_optimized (soft limit) vs record_limit (strict).
- In-flight cap: share.partition.max.record.locks default ~2000 per partition (Aiven blog; secondary source). Only the Java client supported at time of Aiven article (Spring Kafka added share consumer in 4.0, Oct 2025 blog); other-language clients unverified.
- DLQ: KIP-1191 adds DLQ topic per share group (share.version=2; group config errors.deadletterqueue.topic.name etc.). cwiki state "Accepted", search results say targeted at 4.4.0. Not in 4.2/4.3.
- Source: https://cwiki.apache.org/confluence/display/KAFKA/KIP-932%3A+Queues+for+Kafka ; https://cwiki.apache.org/confluence/display/KAFKA/KIP-1191:+Dead-Letter+Queues+for+Share+Groups ; https://aiven.io/blog/apache-kafka-share-groups-are-not-true-queues
- Confidence: high (KIP-932 limits), medium (in-flight default, DLQ target version)
- Accessed: 2026-10-07

### Kafka classic consumer group constraints
- Each partition is consumed by exactly one consumer within a group at a time; with more consumers than partitions the extras are idle, so partition count caps useful parallelism. Because a partition is processed sequentially by one consumer, a slow/poison record blocks all later records in that partition (head-of-line blocking) — this follows from the above (foundational reasoning; no source phrased it as "head-of-line blocking" explicitly). Share groups were designed to remove this.
- Source: https://docs.confluent.io/kafka/design/consumer-design.html (summary via fetch); secondary blogs.
- Confidence: high for the constraint; medium for the HoL wording
- Accessed: 2026-10-07
- Note: KIP-1274 in 4.3 logs a message recommending the new consumer rebalance protocol over "classic"; classic protocol to be deprecated in future (not the same as consumer-group semantics).

### Celery brokers
- Celery docs: RabbitMQ and Redis are the only stable brokers; Amazon SQS, Zookeeper, Kafka, Google Pub/Sub are experimental. RabbitMQ and Redis both support monitoring and remote control; SQS does not. Docs note RabbitMQ is feature-complete and stable; Redis can lose data on abrupt termination or power failure (as I recall from the docs page; not shown in fetched summary — treat as unverified wording). The docs do not call RabbitMQ the "default"; no default broker is built in (broker_url must be set; if unset, falls back to amqp://, i.e. RabbitMQ — unverified here).
- Source: https://docs.celeryq.dev/en/stable/getting-started/backends-and-brokers/index.html
- Confidence: high (stable vs experimental), low (default fallback)
- Accessed: 2026-10-07

### Sidekiq fetch reliability
- Basic fetch (OSS) uses BRPOP: the job is removed from Redis when fetched; if the process crashes mid-job it is lost. Super fetch (Pro) uses LMOVE to keep a private copy, recovers orphans via heartbeat (60 s expiry) and an hourly full check; a job that kills the process 3 times in 72h is treated as poison and sent to the Dead set. Wiki also says super_fetch polls rather than blocks. (Note: Sidekiq 7.x OSS changed some things? Not verified; wiki page is current as fetched. Sidekiq OSS also retries jobs that fail with exceptions, but not hard crashes/kill -9.)
- Source: https://github.com/sidekiq/sidekiq/wiki/Reliability
- Confidence: high
- Accessed: 2026-10-07

### BullMQ stalled jobs
- Worker holds a lock on an active job and renews it; if it cannot (crash, blocked event loop), the job is detected as stalled and moved back to wait, or to failed once stalled count exceeds maxStalledCount (default 1). lockDuration default 30000 ms; stalledInterval controls check frequency. QueueScheduler no longer needed since BullMQ 2.0.
- Persistence depends on Redis (BullMQ stores all state in Redis, so Redis persistence/AOF and eviction policy `noeviction` matter) — BullMQ docs recommend `maxmemory-policy noeviction`; not fetched here, treat as medium.
- Source: https://docs.bullmq.io/guide/jobs/stalled
- Confidence: high (stalled), medium (Redis persistence note)
- Accessed: 2026-10-07

### SQS limits
- Max message size: 1,048,576 bytes (1 MiB), raised from 256 KiB on 4 Aug 2025, for standard and FIFO; larger via Extended Client Library with S3 (up to 2 GB).
- Retention: default 4 days, min 60 s, max 14 days. Visibility timeout: default 30 s, max 12 h. Delay: max 15 min. Long polling max 20 s. Batch: 10 messages, up to 10 message attributes.
- FIFO: 300 TPS per API action per partition without high throughput mode; up to 3,000 msg/s with batching (300 calls x 10). High throughput mode, region-dependent: up to 70,000 TPS non-batched (700,000 msg/s batched) in us-east-1, us-west-2, eu-west-1; 19,000 (190,000) in us-east-2 and eu-central-1; 9,000 (90,000) in several APAC/eu-south-2; 4,500 (45,000) London/Sao Paulo; 2,400 (24,000) elsewhere. Standard queues: nearly unlimited throughput.
- Also: standard queues now support fair queues via MessageGroupId.
- Source: https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/quotas-messages.html ; https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/sqs-short-and-long-polling.html ; https://www.amazonaws.cn/en/new/2025/amazon-sqs-increases-maximum-message-payload-size-to-1mib/
- Confidence: high
- Accessed: 2026-10-07

### SNS filter policies
- Two scopes via FilterPolicyScope: MessageAttributes (default) and MessageBody (payload-based; supports nested keys). Attribute-based does not accept nested policies; supports String, String.Array, Number attributes; Binary ignored.
- Limits: max 5 keys per policy (only leaf keys counted for nested body policies); total value combinations <= 150 (product of array sizes); policy size 256 KB; default 200 filter policies per topic, 10,000 per account (raisable); numeric range -10^9 to 10^9; wildcard complexity <= 100 points, <= 3 wildcards per pattern. Policy changes take up to 15 min to fully take effect (eventual consistency).
- Operators: AND/OR, exists, numeric equals/anything-but/range, string exact/anything-but/prefix/suffix/equals-ignore-case, IP address matching, wildcard.
- Source: https://docs.aws.amazon.com/sns/latest/dg/subscription-filter-policy-constraints.html ; https://docs.aws.amazon.com/sns/latest/dg/sns-subscription-filter-policies.html
- Confidence: high
- Accessed: 2026-10-07
- Note: the constraints page says 256 KB; older docs said 256 KB too; fine.

### Redis Streams and durability
- Consumer groups: load-balance entries across consumers (XREADGROUP), Pending Entries List tracks delivered-but-unacked entries until XACK; XCLAIM/XAUTOCLAIM reassign entries from failed consumers; multiple independent groups per stream. Newer: Redis 8.2 added XACKDEL/XDELEX; 8.6 added idempotent producer (IDMP) per redis.io streams page.
- Persistence: AOF `appendfsync` options always / everysec / no. everysec is the default and recommended; at most about 1 second of writes can be lost on crash. RDB-only can lose minutes. Redis docs suggest RDB + AOF for PostgreSQL-like safety. Replication is asynchronous (foundational; not in fetched page) so failover can also lose acked writes.
- Source: https://redis.io/docs/latest/develop/data-types/streams/ ; https://redis.io/docs/latest/operate/oss_and_stack/management/persistence/
- Confidence: high
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Kafka 4.4.0 released? | Search tool summary: release plan "no earlier than Sept 9, 2026" and says "not released yet" | Today is 2026-10-07, so it may have shipped | Unresolved; check kafka.apache.org/downloads before writing |
| KIP-932 state | cwiki page "Accepted" | Release blogs: GA in 4.2 | Not a real conflict; the wiki status is not updated to "Released" |

## Could not verify
- Whether Kafka 4.4.0 has been released and whether it includes KIP-1191 DLQ — queries: "Kafka 4.3 release share groups dead letter queue KIP-1191", "Apache Kafka 4.4.0 release date" — recommendation: write "targeted for 4.4" with hedging, or check downloads page.
- Exact EA/Preview labels in 4.0/4.1 from official Kafka release posts — recommendation: hedge or confirm from kafka.apache.org/blog.
- Celery default broker fallback and the Redis data-loss note — recommendation: hedge.
- BullMQ docs on Redis persistence/noeviction — recommendation: hedge or cite BullMQ "Going to production" page after verification.
- Share group client support beyond Java (librdkafka etc.) — recommendation: hedge.
- Kafka docs page with explicit "head-of-line blocking" wording — recommendation: present as reasoning.

## Implications for the documentation
- Do not describe share groups as "early access/preview"; they are GA since 4.2 (Feb 2026). But keep caveats: no strict ordering, at-least-once, approximate delivery counts, DLQ only via KIP-1191 (4.4 target), limited client support.
- SQS 1 MiB size limit (not 256 KiB) should be used; mention region-dependent FIFO high-throughput numbers.
- Celery: say RabbitMQ and Redis are the only stable brokers rather than "RabbitMQ is the default".
