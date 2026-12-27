---
topic: amqp-routing
chapters: [2, 11]
date: 2026-10-07
---

# Research: RabbitMQ AMQP 0-9-1 routing model (4.x)

## Questions to answer
- [x] Q1 routing key length / wildcards — shortstr max 255 bytes (protocol); `*` = exactly one dot-separated word, `#` = zero or more words.
- [x] Q2 x-match — four values: all, any, all-with-x, any-with-x; version introduced NOT verified (docs/discussion tested on 3.10+ and 4.1.0).
- [x] Q3 immediate/mandatory — immediate removed in 3.0; mandatory=true returns unroutable message via basic.return.
- [x] Q4 alternate exchange — arg `alternate-exchange`; also a policy key; argument overrides policy.
- [x] Q5 e2e bindings — RabbitMQ extension (exchange.bind); unidirectional, cycle-safe, one copy per queue.
- [x] Q6 x-local-random — exists in core since 4.0; for RPC; local queue only.
- [x] Q7 channel_max = 2047 default; frame_max = 131072 default; 4.1.0 raised minimum initial frame size 4096 -> 8192.
- [x] Q8 AMQP 1.0 address v2 — confirmed formats.
- [~] Q9 topic trie — trie confirmed (secondary sources); no official perf note found.
- [x] Q10 fan-out storage — classic: shared store for large msgs, small msgs (<4096 B) embedded per queue in CQv2; quorum: per-queue copy.
- [x] Q11 Spring AMQP — project page lists 4.1.1 as current; 4.0.0 GA Nov 2025; RabbitAdmin and Declarables exist.
- [x] Q12 connection/channel guidance — confirmed.

## Findings
### Routing key limit and topic wildcards
AMQP 0-9-1 encodes the routing key as a shortstr (one length byte), so max 255 octets UTF-8, no NUL. Client libs reject longer keys (Java: "Short string too long"); broker raises a framing error. Management plugin can exceed it (direct client) but that is not a supported route. Foundational + mailing list sources. Topic: key split on dots; `*` matches exactly one word; `#` matches zero or more. Official examples: `regions.na.cities.*` matches `regions.na.cities.toronto` but not `regions.na.cities`; `audit.events.#` matches `audit.events` and deeper keys.
- Source: https://www.rabbitmq.com/docs/exchanges ; https://groups.google.com/g/rabbitmq-users/c/wSjzUiWYfTE
- Confidence: high (wildcards), medium-high (255; rests on protocol definition + list thread)
- Accessed: 2026-10-07

### Headers exchange x-match
Values: `all`, `any` (headers starting with `x-` are ignored in matching) and `all-with-x`, `any-with-x` (x- headers are included). The amqp-concepts page lists them. Version of introduction not found.
- Source: https://www.rabbitmq.com/tutorials/amqp-concepts ; https://github.com/rabbitmq/rabbitmq-server/discussions/13934
- Confidence: high (values), unknown (since-version)
- Accessed: 2026-10-07

### immediate removed; mandatory + basic.return
`immediate` was removed in RabbitMQ 3.0 (blog "Breaking things with RabbitMQ 3.0", 2012); it complicated mirrored queues. Alternatives: queue TTL 0, or DLX. Publishers guide: mandatory=false -> unroutable message is dropped (or sent to alternate exchange); mandatory=true -> returned to publisher through basic.return, client needs a return handler. Messages routed through an AE count as routed for mandatory.
- Source: https://www.rabbitmq.com/blog/2012/11/19/breaking-things-with-rabbitmq-3-0 ; https://www.rabbitmq.com/docs/publishers ; https://www.rabbitmq.com/docs/ae
- Confidence: high
- Accessed: 2026-10-07

### Alternate exchange
Argument `alternate-exchange` on exchange.declare, or policy key `alternate-exchange`; if both, the argument wins. When the exchange cannot route a message to any queue, the channel republishes it to the AE; chains continue; cycles detected. Cannot be applied to the default exchange. Permissions: configure on the exchange, read on it and write on the AE.
- Source: https://www.rabbitmq.com/docs/ae
- Confidence: high
- Accessed: 2026-10-07

### Exchange-to-exchange bindings
RabbitMQ extension to AMQP 0-9-1 (`exchange.bind`; Java `Channel#exchangeBind`). Semantics same as queue bindings, unidirectional, binding key and exchange type behave normally. Routing detects cycles and each queue gets one copy regardless of topology. Auto-delete exchange is removed when bindings where it is the source are removed, not as destination.
- Source: https://www.rabbitmq.com/docs/e2e
- Confidence: high
- Accessed: 2026-10-07

### x-local-random
Core exchange type since 4.0 (not a plugin). Aimed at RPC/request-reply: delivers to a randomly chosen queue on the publisher's connected node; if none local, message dropped. Binding key not allowed/ignored. Assumes at least one consumer queue per node (exclusive queues recommended).
- Source: https://www.rabbitmq.com/docs/local-random-exchange
- Confidence: high
- Accessed: 2026-10-07

### channel_max / frame_max
`channel_max` default 2047 (0 = unlimited, discouraged). `frame_max` server default 131072 (128 KiB); docs recommend not overriding. 4.1.0 breaking change: minimum initial (pre-tuning) frame size raised 4096 -> 8192 (for JWT); clients negotiating frame_max 4096 (e.g. amqplib) fail with "lower than minimum allowed value (8192)". `max_message_size` default 16777216 (16 MiB). Config page (4.3) does not list frame_max itself; value from maintainer statement + secondary.
- Source: https://www.rabbitmq.com/docs/configure ; https://github.com/rabbitmq/rabbitmq-server/discussions/13616 ; https://www.rabbitmq.com/blog/2025/04/15/rabbitmq-4.1.0-is-released
- Confidence: high (channel_max), medium-high (frame_max)
- Accessed: 2026-10-07

### AMQP 1.0 address format v2
Targets: `/exchanges/:exchange/:routing-key`, `/exchanges/:exchange` (empty key), `/queues/:queue` (queue must exist; internally uses default exchange), or null target with per-message `to` ("anonymous terminus"). Source: only `/queues/:queue`. Names/keys must be RFC 3986 percent-encoded (`/` -> `%2F`). v1 deprecated.
- Source: https://www.rabbitmq.com/docs/amqp
- Confidence: high
- Accessed: 2026-10-07

### Topic exchange implementation
Binding keys stored in a trie keyed by words; routing walks the trie. Only secondary sources (Medium benchmark article) mention degradation with very many bindings / wildcard-heavy patterns; the claim "O(B x M) over all bindings" in one snippet contradicts the trie model and should not be repeated. No official performance note found.
- Source: https://medium.com/@lkumar94/the-computational-complexity-of-topic-exchanges-in-rabbitmq-benchmarks-pathologies-and-design-467dd1e3387a (lead only)
- Confidence: low-medium
- Accessed: 2026-10-07

### Fan-out message storage
Classic queues v2: size decides; messages below 4096 B (default, incl. headers) are stored in the per-queue store (so copied per queue); larger ones go to the per-vhost shared message store (stored once, referenced). Quorum queues: each queue has its own Raft log, so a message is written per queue per replica (10 QQs x 5 replicas = 50 copies, per Vanlightly/CloudAMQP discussion); in-memory sharing only.
- Source: https://www.rabbitmq.com/docs/classic-queues ; https://jack-vanlightly.com/blog/2018/11/20/quorum-queues-making-rabbitmq-more-competitive
- Confidence: high (CQv2 threshold), medium (QQ, 2018 blog/secondary; verify against current quorum-queues doc if exact claim needed)
- Accessed: 2026-10-07

### Spring AMQP
spring.io project page: current version 4.1.1. 4.0.0 GA announced 2025-11-19 (Spring Boot 4.0 ships Spring AMQP 4.0; Jackson 3, JSpecify, retry moved to Spring Framework core, new spring-rabbitmq-client module for AMQP 1.0). RabbitAdmin and Declarables still documented. Spring Boot 4.1 released ~June 2026. Release page fetch returned inconsistent dates, so patch numbers are unreliable.
- Source: https://spring.io/projects/spring-amqp ; https://spring.io/blog/2025/11/19/spring-amqp-4-0-0-available/ ; https://docs.spring.io/spring-amqp/reference/amqp/broker-configuration.html
- Confidence: medium
- Accessed: 2026-10-07

### Connection and channel guidance
Connections and channels are long-lived; opening one per message is inefficient (a channel open is a network round-trip). One channel per thread; do not share channels across threads (concurrent publishing on a shared channel can corrupt framing). Channel churn consistently above ~100/s suggests poor connection management. Many publishers: thread pool; few: one thread per publisher.
- Source: https://www.rabbitmq.com/docs/publishers ; https://www.rabbitmq.com/docs/channels
- Confidence: high
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Topic routing cost | Trie, walk by words | Snippet: O(B x M) across all bindings | Secondary only; prefer trie, hedge perf claims |
| Spring AMQP release dates | spring.io: 4.1.1 current | GitHub releases fetch showed 2024 dates | GitHub fetch likely garbled |

## Could not verify
- Version in which all-with-x/any-with-x were added — queries: "x-match all-with-x any-with-x added version" — recommendation: write without version ("current docs list four values").
- Official perf note on topic trie with many bindings — recommendation: hedge or drop.
- Exact latest Spring AMQP patch and Spring Boot 4.1 pairing — recommendation: say "4.x (4.0 GA Nov 2025; 4.1.x current per project page)".
- Current quorum queue doc statement on per-queue storage — only 2018 blog/secondary.

## Implications for the documentation
- Document 4 x-match values, not 2.
- x-local-random is core in 4.0+, include in exchange-type list.
- Fan-out storage: do not claim "stored once" generally; it depends on queue type and (CQv2) size threshold.
- frame_max note: 4.1+ rejects clients with 4096 initial frame size; mention in 4.x troubleshooting.
- Spring section: target Spring AMQP 4.x / Boot 4.x; RabbitAdmin and Declarables remain valid.
