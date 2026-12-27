---
topic: streams-ordering
chapters: [3, 14]
date: 2026-10-07
---

# Research: RabbitMQ Streams, super streams, consistent hash exchange, ordering per key (vs Kafka)

## Questions to answer
- [x] Q1 Consistent hash exchange — routing key by default; `hash-header` or `hash-property` (message_id, correlation_id, timestamp), mutually exclusive; binding key = numeric weight (number of ring buckets); bundled, must be enabled.
- [x] Q2 Super streams — introduced 3.11; partition streams + direct exchange; SAC preserves order within partition; clients (Java etc.) hide the complexity.
- [~] Q3 Stream filtering — introduced 3.13 (release search result); per-chunk Bloom filter with possible false positives; client-side post-filtering required. 4.3 adds AMQP filter expressions (property and SQL).
- [x] Q4 Throughput — see findings (4M msg/s single stream, 17M across five streams with sub-entry batching; delivery-optimization test setup).
- [x] Q5 Compaction — not supported (retention by size/age only). Tiered storage — not offered in docs; Tanzu/commercial claim unverified.
- [x] Q6 Official clients: Java, Go, .NET, Rust, Python; community: NodeJS, C++, C, Elixir, Erlang.
- [~] Q7 Offset tracking — broker-side tracking stored in the stream as non-message data; x-stream-offset values first/last/number/timestamp/interval verified (AMQP 0.9.1). The stream-protocol specs "next" and the exact naming are from foundational knowledge (unverified in this session).
- [x] Q8 Dedup — producer name + strictly increasing publishing ID; plugin only.
- [x] Q9 AMQP 0.9.1 needs per-consumer QoS prefetch and manual acks; stream protocol is "highly recommended" for best throughput. Core/AMQP: hundreds of thousands msg/s vs plugin millions msg/s (docs comparison).
- [~] Q10 SAC + hash exchange — documented as a pattern (modulus-hash blog) and community articles; the consistent hash README does not prescribe it. Caveats below.
- [x] Q11 Kafka gaps — confirmed by official compare page: compaction, ecosystem, tiered storage; transactions replaced by dedup ("effectively-once").

## Findings

### Consistent hash exchange
Plugin `rabbitmq_consistent_hash_exchange` is shipped with the broker (since 3.7.8) but must be enabled with rabbitmq-plugins. Default hash is on routing key; the `hash-header` exchange argument hashes a named header; `hash-property` hashes message_id, correlation_id or timestamp. The two are mutually exclusive. The binding key must be a numeric string = weight = number of ring buckets for that queue; one bucket per queue is recommended. Guarantee: a message goes to at most one queue (on average exactly one); distribution proportional to weights. Caveats: the ring is rebuilt from bindings (e.g. after node restart) and when bindings change, so key-to-queue locality is NOT stable; only distribution is consistent. Assumes a single binding per queue/exchange pair.
- Source: https://github.com/rabbitmq/rabbitmq-server/tree/main/deps/rabbitmq_consistent_hash_exchange (README fetched via raw.githubusercontent.com)
- Confidence: high
- Accessed: 2026-10-07

### Modulus hash exchange (built-in alternative)
`x-modulus-hash` is a built-in exchange type (no plugin) hashing the routing key modulo queue count; binding keys ignored; adding/removing queues reshuffles almost all keys. Blog (docs "next", unreleased) presents N queues + SAC per queue as the ordered per-key pattern. Version in which it appeared not stated; verify before claiming 4.x availability.
- Source: https://blog.rabbitmq.com/docs/next/modulus-hash-exchange
- Confidence: medium
- Accessed: 2026-10-07

### Hash exchange + SAC pattern
Pattern: exchange -> N queues (one per partition) -> SAC enabled on each queue -> many consumer instances; ordering per key within a queue, failover via SAC. Drawback (Jack Vanlightly talk): no automatic queue-to-consumer assignment, and key locality not stable on topology change (so ordering can break at rescale). Super streams are the integrated, client-assisted equivalent.
- Source: https://blog.rabbitmq.com/docs/next/modulus-hash-exchange ; https://www.cloudamqp.com/blog/the-consistent-hash-exchange-making-rabbitmq-a-better-broker.html (search snippet only)
- Confidence: medium
- Accessed: 2026-10-07

### Super streams
Available since 3.11. A logical stream composed of partition streams, built from a direct exchange + partition streams + bindings; created via `rabbitmq-streams add_super_stream` or client APIs. Client libraries make it look like one stream (producers route by key hash/route; consumers attach to all partitions). Integrates with single active consumer so order is preserved per partition. Docs warn they add complexity and are not the default; use only after limits of a single stream.
- Source: https://www.rabbitmq.com/docs/streams
- Confidence: high
- Accessed: 2026-10-07

### Stream filtering
Introduced in 3.13 (release summaries). Publisher assigns an optional string filter value per message; before writing a chunk, broker builds a Bloom filter of the values (default 16 bytes). False positives possible, no false negatives, so clients must post-filter (stage 3); 4.3 docs describe three stages: Bloom (chunk level), AMQP filter expressions (property/SQL, message level, no false positives), client-side. SQL+Bloom reported >4M msg/s filtering in selective scenarios.
- Source: https://www.rabbitmq.com/docs/stream-filtering ; search result for https://github.com/rabbitmq/rabbitmq-server/releases/v3.13.0/
- Confidence: high (mechanism), medium (version 3.13, from search snippet)
- Accessed: 2026-10-07

### Throughput figures
- Official Kafka comparison: single stream above 4M msg/s end-to-end with sub-entry batching, five streams above 17M msg/s; "no structural speed advantage" vs Kafka. (Test setup not on that page; originates from older stream blog/perf tests - setup not verified.)
- Delivery optimization blog (2025-09-26): 3-node cluster on AWS m7i.4xlarge, 3M messages per stream, PerfTest (AMQP 0.9.1, QoS 200) and Stream PerfTest (credits 50); with 12-byte messages, 1-message chunks 16,000 -> 134,000 msg/s with read-ahead (chunks < 4096 bytes; `stream.read_ahead` default true). Several million msg/s at chunk size 300, ~200k at chunk size 15 (search summary).
- AMQP 1.0 stream benchmark (2024): ~136,705 sent / ~112,587 received msg/s (search summary; setup unverified).
- "First application" blog: 1M messages published in 1,440 ms, consumed in 732 ms; no hardware given — not a benchmark.
- Source: https://www.rabbitmq.com/docs/compare/kafka ; https://www.rabbitmq.com/blog/2025/09/26/stream-delivery-optimization ; https://www.rabbitmq.com/blog/2021/07/19/rabbitmq-streams-first-application
- Confidence: medium
- Accessed: 2026-10-07

### Compaction, tiered storage
Streams retain by `max-age` and `max-length-bytes` only; no compaction. GitHub issue #8677/discussion #8678: no plans, non-trivial. Official Kafka comparison says streams are bounded by local disk (no tiered storage). Docs for 4.3 mention neither.
- Source: https://www.rabbitmq.com/docs/compare/kafka ; https://github.com/rabbitmq/rabbitmq-server/issues/8677
- Confidence: high
- Accessed: 2026-10-07

### Clients
Official: Java, Go, .NET, Rust, Python. Community: NodeJS, C++, C, Elixir, Erlang. Stream protocol port 5552.
- Source: https://www.rabbitmq.com/docs/stream
- Confidence: high
- Accessed: 2026-10-07

### Offset tracking, dedup
Broker-side offset tracking stores consumer offsets inside the stream as non-message data (stream plugin; core has no built-in server-side support). Dedup: named producer + monotonically increasing publishing ID; broker remembers highest ID per producer per stream, drops duplicates and still confirms. Dedup, super streams, SAC are plugin-only (not in AMQP core streams).
- Source: https://www.rabbitmq.com/docs/streams ; https://www.rabbitmq.com/docs/stream-core-plugin-comparison
- Confidence: high
- Accessed: 2026-10-07

### AMQP 0.9.1 consumption
Requires per-consumer QoS prefetch (no global QoS), manual acks (acts as credit), `x-stream-offset` arg. Messages stored as AMQP 1.0 so complex header types may not convert from 0.9.1. Stream protocol recommended for best throughput and full features.
- Source: https://www.rabbitmq.com/docs/streams
- Confidence: high
- Accessed: 2026-10-07

### Kafka comparison
Per official page: Kafka wins on compaction, ecosystem (Flink, Spark, Iceberg, ksqlDB, Connect-type integration), tiered storage; EOS via transactions vs "effectively-once" with publishing-ID dedup; super stream ~ topic, stream ~ partition; SAC ~ consumer group.
- Source: https://www.rabbitmq.com/docs/compare/kafka
- Confidence: high
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Filtering intro version | Release summaries: 3.13 | An old blog URL guess (3.9 stream filtering) returned 404 | Treat 3.13 as correct; no conflict found |

## Could not verify
- Tiered storage commercial (Tanzu) availability — queries: "RabbitMQ streams log compaction tiered storage not supported" — recommendation: write with hedging ("not in open source docs").
- Stream-protocol offset spec list (first, last, next, offset, timestamp) from official page — recommendation: confirm in Java client reference before writing exact names.
- Modulus hash exchange first release version — recommendation: hedge.
- Original test setup for 4M/17M msg/s numbers — recommendation: cite as "official comparison page", no setup.
- Kafka Connect for RabbitMQ streams specifically — not found; docs mention Spark connector only.

## Implications for the documentation
- Do not present consistent hash exchange as a guarantee of per-key ordering across restarts/rebinding; ring rebuild breaks locality. Offer modulus-hash (static) or super streams as alternatives.
- Super streams + SAC is the closest Kafka partition analog; stress it needs stream-protocol clients (plugin-only features).
- Throughput comparison: say "comparable" per the official page; use delivery-optimization blog for chunk-size sensitivity (batching matters).
- Docs version is 4.3 now (stream-filtering page covers 4.3 with SQL filters); adjust "4.x" claims accordingly.
