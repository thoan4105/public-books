---
topic: queue-types
chapters: [3, 14]
date: 2026-10-07
---

# Research: RabbitMQ queue types (classic, quorum, stream) in 4.x

## Questions to answer
- [x] Q1 CQv1 removed / CQv2 default — CQv1 removed in 4.0 (CQv2 only; node fails to boot if classic_queue.default_version=1). CQv2 introduced 3.10; was NOT default in 3.13 (opt-in); effectively the only version from 4.0.
- [x] Q2 lazy ignored — since 3.12 (x-queue-mode ignored; classic queues behave lazy-like).
- [x] Q3 Mirrored classic queues — removed in 4.0; deprecation announced 2021-08-21 (removal planned for 4.0). Policy mirroring keys have no effect after 4.0 upgrade; queue lives with one replica.
- [x] Q4 Initial group size — default 3 (one member per node); arg x-quorum-initial-group-size. Cap-by-cluster-size behaviour NOT verified (likely min(3, cluster size)).
- [x] Q5 delivery-limit — default 20 since 4.0 (previously unlimited); dropped or dead-lettered when exceeded. Since 4.3, only failed deliveries increment delivery-count (nack/requeue and AMQP 1.0 modify with delivery_failed=false do not) -> effectively unlimited plain returns.
- [x] Q6 Priority — 4.0-4.2: two levels only (0-4 normal, >4 high; fair-share ~2:1 high:normal). 4.3: strict priority, 32 levels (0-31).
- [x] Q7 Unsupported — non-durable queues, exclusive queues, global QoS prefetch, server-named queues, exclusive consumers (use SAC). Also "not designed for high churn / transient" use.
- [x] Q8 Memory — docs feature matrix: quorum queues "never" keep messages in memory (4.x docs). Deprecation version of x-max-in-memory-length not found (page does not mention it).
- [x] Q9 Storage/confirm — WAL + segment files (Raft log); confirm issued after replication to a quorum (majority) of members. Defaults: wal_max_size_bytes=512MB, segment_max_size_bytes=64MB (doc). Explicit "majority fsync" wording not verified.
- [x] Q10 Streams — introduced 3.9 (blog/release); segment size default 500000000 bytes (500 MB); stream protocol port 5552 (TLS 5551); Osiris/Raft detail not found on docs pages.
- [x] Q11 Precedence — operator policy > user policy > client args generally, but for numeric limits (max-length, message-ttl) the more conservative (smaller) value wins; exceptions: client args beat user policy normally, but for stream/quorum overflow policies win.
- [~] Q12 Requeue — docs: returned messages are placed into a "returns" queue, requeued in the order returned, losing original priority. Front-vs-back placement not explicitly answered. Unverified.
- [~] Q13 Per-message TTL in QQ — supported in 4.x docs (queue TTL + per-queue message TTL + per-message TTL); introducing version not found (I recall 4.0 for per-message TTL; unverified).
- [x] Q14 New queue type — no new queue type in 4.0 release notes; MQTT plugin has rabbit_mqtt_qos0_queue (pseudo queue, subset of the connection process mailbox) for QoS 0 + ephemeral sessions; introduced with 3.12/4.0-era MQTT rework (exact version unverified). Also mqtt.durable_queue_type=quorum option.

## Findings
### CQv1/CQv2 and lazy
4.0 removed CQv1. CQv2 was introduced in 3.10; the plan to default it in 3.13 was reversed (stayed opt-in via x-queue-version=2 or classic_queue.default_version=2). Lazy mode ignored since 3.12.
- Source: https://www.rabbitmq.com/docs/classic-queues ; https://www.rabbitmq.com/docs/3.13/classic-queues ; https://github.com/rabbitmq/rabbitmq-server/blob/main/release-notes/4.0.1.md
- Confidence: high
- Accessed: 2026-10-07

### Mirroring removal
Deprecated by announcement 2021-08-21; removed in 4.0 ("after three years of deprecation").
- Source: https://www.rabbitmq.com/blog/2021/08/21/4.0-deprecation-announcements ; https://blog.rabbitmq.com/docs/4.0/whats-new
- Confidence: high
- Accessed: 2026-10-07

### Quorum queue defaults and limits
Group size 3; delivery-limit 20 since 4.0; priorities two-level in 4.0-4.2, strict 32 levels in 4.3; unsupported: non-durable, exclusive, global QoS, server-named, exclusive consumers. Recommended <=5 nodes per QQ, not >7.
- Source: https://www.rabbitmq.com/docs/quorum-queues ; https://www.rabbitmq.com/blog/2024/08/28/quorum-queues-in-4.0
- Confidence: high (medium for cluster-size cap)
- Accessed: 2026-10-07

### 4.3 delivery-count change
Pre-4.3 every requeue incremented delivery-count; 4.3 has acquired-count and delivery-count, only failed deliveries counted.
- Source: https://www.rabbitmq.com/blog/2026/04/23/rabbitmq-4.3-release (via search snippet) ; https://www.rabbitmq.com/docs/quorum-queues
- Confidence: medium
- Accessed: 2026-10-07

### Streams
3.9 introduction; segment size default 500 MB; plugin port 5552/5551 TLS; publisher unconfirmed default 50,000.
- Source: https://github.com/rabbitmq/rabbitmq-server/discussions/3228 ; https://www.rabbitmq.com/docs/streams ; https://www.rabbitmq.com/docs/stream
- Confidence: high (3.9); medium otherwise
- Accessed: 2026-10-07

### Policy precedence
- Source: https://www.rabbitmq.com/docs/policies
- Confidence: high
- Accessed: 2026-10-07

### MQTT QoS 0 queue type
- Source: https://www.rabbitmq.com/docs/mqtt
- Confidence: medium
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Streams introduced | 3.9 (release discussion #3228) | docs/streams fetch summary said 3.11 | Fetch summarizer likely wrong (3.11 = super streams); use 3.9 |
| QQ priorities | 4.3 docs: strict 32 levels | 4.0 blog: 2 levels | Not a conflict; version-dependent |

## Could not verify
- Requeue front/back placement in QQ — queries: docs fetch x2 — write with hedging (returns queue, order returned; see docs wording)
- x-max-in-memory-length deprecation version — drop or hedge (not in current docs)
- Per-message TTL in QQ introduced version — hedging
- Replica cap vs cluster size; Osiris replication details (Osiris log, not Raft, for stream data) — foundational knowledge only, unsourced
- Exact version of rabbit_mqtt_qos0_queue introduction

## Implications for the documentation
- Version-qualify quorum priorities (2 levels in 4.0-4.2, 32 strict in 4.3) and delivery-limit semantics (4.3 change).
- Doc set targets 4.x as of 4.3; avoid saying "quorum queues do not support priorities".
- Streams introduced in 3.9, not 3.11.
