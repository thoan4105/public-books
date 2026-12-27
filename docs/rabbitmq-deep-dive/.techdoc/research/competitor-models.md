---
topic: competitor-models
chapters: [1, 11, 12, 15]
date: 2026-10-07
---

# Research: Consumption & routing models of RabbitMQ competitors

## Questions to answer
- [x] Pulsar subscriptions/ack — four types (exclusive, shared, failover, key_shared); individual + cumulative ack (cumulative not allowed on shared/key_shared). Multi-tenancy, BookKeeper, tiered storage, geo-replication: foundational (see below).
- [x] NATS core vs JetStream — core is at-most-once subject pub/sub; JetStream adds persistence, push/pull consumers, ack, KV, Object store. MQTT 3.1.1, QoS 0/1/2 (QoS 2 since 2.10), needs JetStream.
- [x] Kafka no broker-side filtering — foundational: consumers read partitions and filter client-side.
- [x] Partition limits with KRaft — Confluent lab: 2M partitions/cluster; ZK era ~200K; practical per-broker guidance 10-20K is from a secondary source (low confidence).
- [x] Tiered storage GA — 3.9 (early access 3.6); no compaction support on tiered topics (secondary source).
- [x] Kafka 4.0 removes ZooKeeper — confirmed.
- [x] Redis Streams — consumer groups, PEL, XACK, XCLAIM/XAUTOCLAIM.
- [x] Confluent 2020 benchmark — Kafka 605 MB/s peak, Pulsar 305, RabbitMQ 38 (mirrored queues); StreamNative disputed.
- [x] Amazon MQ for RabbitMQ — 4.3, 4.2 (mq.m7g only) and 3.13; quorum default on 4.2; no streams.
- [x] Confluent RabbitMQ connector — commercial/enterprise licence, 30-day trial.
- [x] Artemis — multi-protocol, high-performance broker (positioning below).
- [ ] Spring Kafka ReplyingKafkaTemplate — not fetched; foundational only.
- [ ] Kafka transactions/EOS scope — not fetched; foundational only.

## Findings

### Kafka 4.0 removes ZooKeeper
Kafka 4.0 runs entirely without ZooKeeper (KRaft only). Same release: new consumer rebalance protocol GA (KIP-848, opt in via group.protocol=consumer); share groups (KIP-932, "queues for Kafka") early access; brokers/Connect/tools need Java 17, clients Java 11.
- Source: https://kafka.apache.org/blog/2025/03/18/apache-kafka-4.0.0-release-announcement/
- Confidence: high
- Accessed: 2026-10-07

### Kafka share groups are now a queue-like model (matters for RabbitMQ comparison)
Share groups: early access in 4.0, preview in 4.1, declared production-ready in Kafka 4.2 (Feb 2026). They give per-record acknowledgement and delivery-attempt counting, and several consumers can read the same partition. This weakens the old "Kafka has no queue semantics" claim. Still no broker-side routing/exchanges.
- Source: https://www.confluent.io/blog/apache-kafka-4-2-release/ (via search summary; primary announcement not fetched)
- Confidence: medium
- Accessed: 2026-10-07

### Kafka tiered storage
KIP-405: early access 3.6, declared production-ready in 3.9 (Nov 2024). Per secondary sources: not supported for compacted topics, and cannot be disabled once enabled (the latter may have changed in later releases; verify before stating).
- Source: https://kafka.apache.org/blog/2024/11/06/apache-kafka-3.9.0-release-announcement/ ; https://cwiki.apache.org/confluence/spaces/KAFKA/pages/97554472/KIP-405+Kafka+Tiered+Storage (not fetched; search summaries)
- Confidence: medium
- Accessed: 2026-10-07

### Kafka partition counts
Confluent states ZooKeeper-based clusters were practically bounded around 200K partitions, and ran a lab cluster of 2 million partitions on KRaft. That is a metadata-layer limit; broker disk/network/file handles still bound production. The 10-20K per broker guidance comes from a secondary site.
- Source: https://www.confluent.io/blog/apache-kafka-supports-200k-partitions-per-cluster/ ; https://docs.confluent.io/platform/current/kafka-metadata/kraft.md (search summaries)
- Confidence: medium
- Accessed: 2026-10-07

### Kafka foundational points (unsourced)
- No broker-side content filtering: broker serves partition byte ranges; consumers filter. Topics/partitions are the only routing primitive (key hash selects partition).
- Consumer group: each partition assigned to at most one consumer in a group; offset commit instead of per-message ack; rebalancing.
- Log compaction: keeps latest record per key; tombstones delete.
- Transactions: atomic multi-partition writes plus consumer offset commit (read-process-write within Kafka); EOS holds only inside Kafka topics, with read_committed consumers; external side effects not covered.
- Spring Kafka ReplyingKafkaTemplate: request-reply built over two topics using correlation id and reply-topic headers; not native broker feature (contrast with RabbitMQ direct reply-to).

### Pulsar
Official docs confirm four subscription types: Exclusive (one consumer), Shared (round-robin, any message to one consumer), Failover (master plus standbys), Key_Shared (same key to same consumer). Acks: individual and cumulative; cumulative not usable on Shared/Key_Shared. Key_Shared needs batching disabled or key-based batching.
- Source: https://pulsar.apache.org/docs/next/concepts-messaging/
- Confidence: high
- Accessed: 2026-10-07

Foundational (unsourced here): tenant/namespace/topic hierarchy for multi-tenancy; brokers are stateless, data stored in Apache BookKeeper (bookies) giving compute/storage separation; tiered storage (offload to S3/GCS etc.) and geo-replication are built into the broker. Verify exact feature tiers if stating specifics.

### NATS core and JetStream
JetStream docs: adds persistence over core NATS (at-least-once, replay); streams bind to subject patterns, memory or file storage, replication; consumers are server-side stateful views, pull or push, explicit ack with redelivery; KV store and Object store are built on it. Raft replication, wildcards (`*` one token, `>` tail match), subject mapping, inbox-based request-reply are foundational/standard NATS knowledge (not re-fetched; Raft not stated on the fetched page).
- Source: https://docs.nats.io/nats-concepts/jetstream
- Confidence: high (fetched parts), medium (rest)
- Accessed: 2026-10-07

### NATS MQTT
Server implements most of MQTT 3.1.1 (not 5). QoS 0/1/2 supported; QoS 2 arrived in nats-server 2.10. Account must have JetStream enabled; sessions and retained messages persisted in JetStream; replicas limited to 3.
- Source: https://github.com/nats-io/nats-server/blob/main/server/README-MQTT.md ; https://docs.nats.io/release-notes/whats_new/whats_new_210 (search snippet)
- Confidence: high
- Accessed: 2026-10-07

### Redis Streams
Append-only log with IDs `ms-seq`. Consumer groups: XGROUP CREATE, XREADGROUP with `>`; Pending Entries List tracks delivered-but-unacked entries per consumer; XACK removes; XPENDING inspects; XCLAIM / XAUTOCLAIM (6.2+) reassign stuck entries. Newer: XACKDEL/XDELEX (8.2+), XNACK (8.8+ per docs). Trimming via MAXLEN/XTRIM.
- Source: https://redis.io/docs/latest/develop/data-types/streams/
- Confidence: high
- Accessed: 2026-10-07

### AWS SQS
Managed queue: standard (at-least-once) and FIFO (exactly-once processing, high-throughput mode). Visibility timeout instead of ack/nack: message stays in queue, hidden while processed, consumer deletes it. Retention default 4 days, max 14. DLQs supported. No pub/sub in SQS itself; fanout via SNS. AWS positions SQS/SNS for new apps and Amazon MQ for migrating JMS/AMQP/MQTT brokers.
- Source: https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/welcome.html
- Confidence: high
- Accessed: 2026-10-07

### Confluent 2020 benchmark
Published Aug 2020 ("Benchmarking Apache Kafka, Apache Pulsar, and RabbitMQ: Which is the Fastest?"). Built on OpenMessaging Benchmark (OMB), with Confluent's fixes to the framework. Hardware: i3en.2xlarge (8 vCPU, 64 GB, 2x NVMe). Versions: Kafka 2.6, Pulsar 2.6, RabbitMQ 3.8.5. 100 partitions, 1 KB messages, 4 producers/4 consumers, 3x replication; RabbitMQ used mirrored queues. Results: Kafka 605 MB/s peak, p99 5 ms at 200 MB/s; Pulsar 305 MB/s, p99 25 ms at 200 MB/s; RabbitMQ about 38 MB/s peak (latency about 1 ms at reduced 30 MB/s). Criticism (StreamNative): Pulsar durability defaults (journal sync) stronger than Kafka's no-fsync default, so not equal; StreamNative published its own report claiming Pulsar wins with matched durability. Note vendor-authored on both sides; RabbitMQ results predate quorum queues/streams (3.8 mirrored queues), so not representative of 4.x.
- Source: https://www.confluent.io/blog/kafka-fastest-messaging-system/ ; https://streamnative.io/blog/perspective-on-pulsars-performance-compared-to-kafka
- Confidence: high (Confluent), medium (criticism, snippet)
- Accessed: 2026-10-07

### Amazon MQ for RabbitMQ
Supported: RabbitMQ 4.3 and 4.2 (mq.m7g only) and 3.13 (t3, m5, m7g). Default queue type on 4.2 is quorum. In-place upgrade 3.13 to 4.2 and 4.2 to 4.3. Streams NOT supported (creating one causes data loss). Not supported on 4: local random exchange, message interceptors, per-queue CloudWatch metrics. Cluster deployment (3-node) is foundational/unfetched here; nodes sit behind a network load balancer.
- Source: https://docs.aws.amazon.com/amazon-mq/latest/developer-guide/rabbitmq-version-management.html ; https://docs.aws.amazon.com/amazon-mq/latest/developer-guide/rabbitmq-4.html
- Confidence: high
- Accessed: 2026-10-07

### Confluent RabbitMQ connectors
Source connector (AMQP, RabbitMQ queue to Kafka topic) is under the Confluent enterprise/commercial licence: 30-day trial without key, then connector subscription. Sink connector not fetched (assume same; unverified).
- Source: https://docs.confluent.io/kafka-connectors/rabbitmq-source/current/overview.html
- Confidence: high (source), low (sink)
- Accessed: 2026-10-07

### ActiveMQ Artemis
Apache Artemis markets itself as a multi-protocol messaging system with high throughput/low latency. Foundational: JMS 2.0/Jakarta Messaging broker, supports AMQP, MQTT, STOMP, OpenWire, Core; successor to ActiveMQ Classic / HornetQ lineage (Red Hat AMQ is built on it). Positioning: JMS-centric smart broker in the same family as RabbitMQ.
- Source: https://artemis.apache.org/components/artemis/
- Confidence: medium
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Pulsar vs Kafka throughput/latency | Confluent: Kafka 605 vs Pulsar 305 MB/s | StreamNative: Pulsar better with equal durability | Vendor-authored; present as disputed |

## Could not verify
- Spring Kafka ReplyingKafkaTemplate details — not searched — write from foundational knowledge, hedge versions.
- Kafka transactions scope — not fetched — write foundational, cite Kafka docs later.
- Confluent RabbitMQ Sink connector licence — queries tried: none specific — hedge.
- Amazon MQ cluster mode details (3-node) — not fetched — hedge.
- NATS Raft, subject mapping specifics — not fetched — foundational.
- Pulsar tenant/BookKeeper/tiered/geo-replication specifics — foundational.
- Tiered storage "cannot be disabled" — may be outdated; drop or hedge.

## Implications for the documentation
- Kafka share groups (GA in 4.2, Feb 2026) mean the chapter must not say Kafka lacks queue semantics with per-message ack; frame as "now available, but no exchange/binding routing".
- The 2020 benchmark used RabbitMQ 3.8 mirrored queues; flag as dated for a 4.x deep dive.
- Amazon MQ lacks streams and defaults to quorum on 4.2; relevant to hosted-RabbitMQ comparison.
- NATS MQTT is 3.1.1 with QoS 2 from 2.10, relevant to RabbitMQ MQTT plugin comparison.
