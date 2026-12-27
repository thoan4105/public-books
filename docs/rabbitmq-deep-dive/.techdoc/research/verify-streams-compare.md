---
topic: verify-streams-compare
chapters: [14, 15]
date: 2026-10-08
---

# Research: verification of streams / comparison claims

## Questions to answer
- [x] 1 Consistent hash README — verified (4 of 5 points); see findings
- [x] 2 Modulus hash exchange — URL exists at /docs/modulus-hash-exchange (4.3 docs) and /docs/next/...; release version not stated
- [x] 3 Streams docs — partly verified; murmur3 is in Java client docs, not streams page
- [x] 4 Stream filtering — verified
- [x] 5 Read-ahead blog — verified
- [x] 6 Kafka compare — verified
- [x] 7 Dedup/publishingId — verified (explicit, optional)
- [x] 8 Auto offset tracking — verified (every 10,000 msgs + 5 s flush)
- [x] 9 StreamNative — verified, paraphrase
- [x] 10 Amazon MQ — local random verified; stream behaviour NOT in page
- [ ] 11 Confluent 2M partitions — figure verified in Confluent docs; original blog URL not confirmed
- [x] 12 Quorum queues 3.8 — verified (2019)

## Findings
### 1. Consistent hash exchange README
Source: https://github.com/rabbitmq/rabbitmq-server/blob/main/deps/rabbitmq_consistent_hash_exchange/README.md (Confidence high; accessed 2026-10-08)
- 3.7.8: README says the hash function was CHANGED as of 3.7.8 to the Lamping & Veach algorithm. It does NOT say the plugin "shipped since 3.7.8" -> that phrasing is FALSE/misleading; plugin is older.
- hash-property values: message_id, correlation_id, timestamp. Verified.
- hash-header and hash-property are mutually exclusive: verified (explicit sentence).
- Recommendation: equal weight of 1 for all bindings (one bucket per queue) is recommended and sufficient for most cases. Verified.
- Ring change: ring is stored in memory and rebuilt from the exchange bindings on node boot; relative queue positions are not preserved, so a routing key may map to a different queue after restart, though distribution stays uniform. Verified.

### 2. Modulus hash exchange
- https://www.rabbitmq.com/docs/modulus-hash-exchange (shown as 4.3 docs; no "introduced in" version stated) and https://www.rabbitmq.com/docs/next/modulus-hash-exchange (header: unreleased documentation for "Next"). Search snippet also lists blog.rabbitmq.com copy.
- Contradictory signals: both a release-series page and a "next" page exist. The released-version question is UNVERIFIED; check the 4.3.0 release notes (https://github.com/rabbitmq/rabbitmq-server/releases) before claiming. Confidence low-medium.
- Semantics (search snippet): hash(routing key) mod N bound queues, binding keys ignored, stable across restarts while bindings unchanged.

### 3. Streams docs / comparison
- https://www.rabbitmq.com/docs/stream-core-plugin-comparison : offset tracking: core = external store; plugin = built-in server-side (plus optional external). Super streams: core "Not supported", plugin supported. Throughput row: core "hundreds of thousands/s", plugin "millions/s". Verified.
- https://www.rabbitmq.com/docs/streams : server-side offset tracking via stream plugin, offsets stored in the stream as non-message data. Super-streams-not-default warning verified (paraphrase: add complexity; consider only after reaching limits of a single stream). Binary protocol "highly recommended", "best possible throughput"; NO numbers for AMQP 0.9.1 slower — claim of specific slowness numbers is unverified/false on this page.
- add_super_stream: https://www.rabbitmq.com/docs/man/rabbitmq-streams.8 . Synopsis flags: --vhost, --partitions, --binding-keys, --max-length-bytes, --max-age, --stream-max-segment-size-bytes, --leader-locator (client-local | balanced default), --initial-cluster-size. --max-age uses ISO 8601 duration (e.g. PT10M30S, P5DT8H) — NOT the Y/M/D/h/m/s format of x-max-age (that format is for queue/stream argument). Note: the flag is binding-keys, not routing-keys.
- Partitions fixed / no add-partition command: man page documents no command to add partitions; Java client docs describe count at creation. Absence only; medium confidence. Hedge ("no documented command").
- Murmur3: https://rabbitmq.github.io/rabbitmq-stream-java-client/stable/htmlsingle/ : Java client uses 32-bit MurmurHash3 by default on the routing key, then modulo number of partitions. Verified (not stated on docs/streams page). Confidence high.

### 4. Stream filtering
https://www.rabbitmq.com/docs/stream-filtering (high). AMQP filter expressions (property filters, SQL filters) are Stage 2: evaluated at message level after reading from disk into memory, before delivery; false positives "None". AMQP 1.0 only (not stream protocol, not 0.9.1). Bloom filters (Stage 1) are chunk-level, false positives possible, available in AMQP 1.0, 0.9.1, stream protocol, STOMP. Verified.

### 5. Read-ahead
https://www.rabbitmq.com/blog/2025/09/26/stream-delivery-optimization (high). stream.read_ahead enabled by default; disable with false. ~16,000 msg/s (4.1.4) -> ~134,000 msg/s (4.2.0-beta.3) for single-message chunks of 12-byte messages via stream protocol; benefit shrinks as chunks grow, limit 4,096 bytes read-ahead. Verified.

### 6. Kafka comparison
https://www.rabbitmq.com/docs/compare/kafka (high). Wording: "Neither has a structural speed advantage over the other here" (streaming; same ballpark on throughput/latency). Single stream several million msg/s with well-filled chunks; sub-entry batching >4M msg/s on one stream; five streams >17M msg/s. Verified.

### 7. Java client deduplication
https://rabbitmq.github.io/rabbitmq-stream-java-client/stable/htmlsingle/ (high). Needs a producer name (one publisher per name, single thread). Publishing ID can be assigned explicitly via messageBuilder().publishingId(value), strictly increasing (gaps ok). After restart use Producer#getLastPublishingId() to resume from last confirmed ID +1. Explicit assignment is the way to control IDs; with name only and no explicit IDs the client auto-sequences (not confirmed in fetched excerpt; hedge).

### 8. Offset tracking
Same source (high). Automatic strategy is default: stores offset every 10,000 messages by default, plus flush interval 5 s. Configurable via autoTrackingStrategy().messageCountBeforeStorage(..).flushInterval(..). Manual: context.storeOffset(). Redelivery after failover follows logically (offsets stored periodically, so messages since last store can be redelivered) — inference, not quoted.

### 9. StreamNative response
https://streamnative.io/blog/perspective-on-pulsars-performance-compared-to-kafka (medium-high, summarised). Claims: Confluent's settings gave Pulsar sync durability but Kafka async durability (unequal); Confluent had limited Pulsar knowledge; narrow test parameters; Kafka acks before fsync, and strict-fsync Kafka setups are rarely seen in production. Note the vendor is an interested party.

### 10. Amazon MQ
https://docs.aws.amazon.com/amazon-mq/latest/developer-guide/rabbitmq-4.html (high). Not supported: Local Random exchanges ("since nodes are behind a network load balancer"), message interceptors, per-queue CloudWatch metrics. Supports 4.3 and 4.2 on mq.m7g only; default queue type quorum on 4.2. The page says NOTHING about streams being blocked or data loss -> that claim is UNVERIFIED; do not write.

### 11. Confluent 2M partitions
Verified figure: https://docs.confluent.io/platform/current/kafka-metadata/kraft.html : lab experiment on 2 million partitions, 10x the ZooKeeper max; controlled shutdown 135 s (ZK) vs 32 s (quorum); uncontrolled recovery 503 s vs 37 s (those numbers from search snippet of docs; ~200K ZK bound). Docs page cites no blog. Search result suggests original is "Kafka without ZooKeeper: a sneak peek" (https://www.confluent.io/blog/kafka-without-zookeeper-a-sneak-peek/) but the live English fetch returned unrelated Kafka 4.0 content, so blog attribution is UNVERIFIED. Cite the docs URL.

### 12. Quorum queues 3.8.0
https://www.rabbitmq.com/blog/2019/11/11/rabbitmq-3-8-release-overview (high): quorum queues available from 3.8 (released Nov 2019). Verified.

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Modulus hash exchange released? | /docs/modulus-hash-exchange (4.3 docs) | /docs/next/... "unreleased" | check 4.3 release notes |

## Could not verify
- Modulus exchange first release version — queries: "modulus hash exchange RabbitMQ" — hedge/verify via release notes
- Amazon MQ stream-creation behaviour — page silent — drop
- Original Confluent blog for 2M partitions — hedge, cite docs
- AMQP 0-9-1 vs stream protocol consumption numbers — not on docs/streams — drop numbers
- Adding partitions to super stream — no documented command; hedge

## Implications for the documentation
- Do not say consistent hash exchange "shipped in 3.7.8"; say hash algorithm changed in 3.7.8.
- --max-age on add_super_stream is ISO 8601, differing from x-max-age units.
- Remove claims about Amazon MQ stream blocking and quantified AMQP 0-9-1 slowdown.
- AMQP filter expressions need AMQP 1.0 clients.
