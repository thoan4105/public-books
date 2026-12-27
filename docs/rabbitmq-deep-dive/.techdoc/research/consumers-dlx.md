---
topic: consumers-dlx
chapters: [5, 6, 10]
date: 2026-10-07
---

# Research: Consumer flow control and failure handling (RabbitMQ 4.x, latest stable seen = 4.3.x)

## Questions to answer
- [x] Q1 global flag — RabbitMQ applies `global=false` per consumer (not per channel as AMQP says); `global=true` = shared per-channel limit; quorum queues do NOT support global QoS.
- [x] Q2 prefetch guidance — docs: 100-300 usually best throughput; 1 is most conservative but hurts throughput; quorum queue prefetch capped at 2000. Blog posts (3.3 / queueing theory) not fetched.
- [x] Q3 consumer_timeout — default 30 min; per-node `consumer_timeout` (ms), policy `consumer-timeout`, arg `x-consumer-timeout`; timeout -> channel closed PRECONDITION_FAILED (documented); from 4.3 only enforced on quorum queues. Introduction version (3.8.15) is foundational memory, unverified.
- [x] Q4 SAC `x-single-active-consumer=true` on classic and quorum; consumer priority `x-priority` (basic.consume arg, int, default 0, negatives ok). Quorum support for x-priority not stated on the page.
- [x] Q5 ordering — SAC doc ties in-order processing to a single consumer; requeue goes to original position if possible, else closer to head.
- [x] Q6 basic.get — docs call it highly inefficient, strongly discouraged except tests.
- [x] Q7 DL reasons rejected/expired/maxlen/delivery_limit; x-death structure documented; x-first/last-death-* documented. Client-republish behavior only from secondary sources.
- [x] Q8 at-least-once — quorum queues only; needs `dead-letter-strategy=at-least-once` + `overflow=reject-publish` + a DLX configured. Since-version not verified.
- [x] Q9 TTL — see findings.
- [x] Q10 Max length — see findings.
- [x] Q11 delayed message plugin — ARCHIVED 2026-09-24, unmaintained; see findings.
- [x] Q12 priorities — see findings.
- [x] Q13 consumer cancel — broker sends basic.cancel on queue deletion / node failure.

## Findings
### Prefetch and global flag
RabbitMQ deviates from AMQP 0-9-1: prefetch from basic.qos applies per consumer, not shared across the channel. Calling basic.qos with different `global` values lets you have both a per-consumer limit and a channel-wide shared limit (extra coordination overhead). Per-consumer limits perform better. 0 = unlimited. A default prefetch can be set in advanced.config: `{default_consumer_prefetch, {false,250}}`. Quorum queues reject global (channel-level) QoS; per-consumer prefetch is required.
- Source: https://www.rabbitmq.com/docs/consumer-prefetch ; https://www.rabbitmq.com/docs/quorum-queues
- Confidence: high
- Accessed: 2026-10-07

### Prefetch values
Confirms/acks doc: 100-300 usually gives optimal throughput without overwhelming consumers; higher values show diminishing returns; prefetch 1 is most conservative but significantly reduces throughput, especially with high latency. Quorum queues cap prefetch at 2000 (avoids runaway Raft log growth).
- Source: https://www.rabbitmq.com/docs/confirms
- Confidence: high (2000 cap: medium - single summary)
- Accessed: 2026-10-07

### Consumer delivery acknowledgement timeout
Default 30 min, `consumer_timeout` in rabbitmq.conf (ms), checked about every minute; values < 1 min unsupported. Per queue: policy key `consumer-timeout` or argument `x-consumer-timeout`. Docs: on timeout "its channel is closed with PRECONDITION_FAILED". Starting 4.3, timeout is enforced only by quorum queues. The quorum-queues page (4.3+) adds: AMQP 1.0 -> broker releases the message (disposition released) without detaching link; AMQP 0.9.1 -> consumer cancelled OR channel closed with precondition_failed. The 4.3 blog says 0.9.1 gets a server `basic.cancel` that cancels only the offending consumer, preserving the channel. Per-consumer, per-queue, policy and global settings exist.
- Source: https://www.rabbitmq.com/docs/consumers ; https://www.rabbitmq.com/docs/quorum-queues ; https://www.rabbitmq.com/blog/2026/04/23/rabbitmq-4.3-release
- Confidence: medium (4.3 0.9.1 behavior differs between pages; see conflicts)
- Accessed: 2026-10-07

### Single active consumer / consumer priority
`x-single-active-consumer: true` at queue declaration; classic and quorum queues, AMQP 0.9.1 and 1.0. If active consumer cancels/disconnects another takes over. Consumer priority: `x-priority` integer argument on basic.consume; default 0; higher gets messages while not blocked (prefetch full / network congestion); equal priorities round-robin; lower-priority consumers get messages only when higher ones are blocked.
- Source: https://www.rabbitmq.com/docs/consumers ; https://www.rabbitmq.com/docs/consumer-priority
- Confidence: high (queue-type support for x-priority not stated)
- Accessed: 2026-10-07

### Ordering and requeue
Requeued message returns to its original position if possible; with multiple consumers and concurrent acks it may land closer to head. Redelivered messages carry redelivered=true. Single consumer / SAC is the doc-recommended route for strict processing order.
- Source: https://www.rabbitmq.com/docs/confirms ; https://www.rabbitmq.com/docs/consumers
- Confidence: high
- Accessed: 2026-10-07

### basic.get
Docs: polling via basic.get is highly inefficient vs long-lived consumers (basic.consume); strongly discouraged except integration tests.
- Source: https://www.rabbitmq.com/docs/consumers
- Confidence: high
- Accessed: 2026-10-07

### Dead lettering
Reasons: rejected (nack/reject requeue=false), expired, maxlen, delivery_limit (quorum). Config via policy (recommended) `dead-letter-exchange`, `dead-letter-routing-key`, or args `x-dead-letter-exchange`, `x-dead-letter-routing-key` (hardcoded args discouraged). Cycles: message dropped if no rejection occurred in the whole cycle. x-death (0.9.1) array / `x-opt-deaths` (1.0): fields queue, reason, count, exchange, routing-keys, time (0.9.1; first-time/last-time in 1.0), optional ttl, original-expiration. Six headers added at first death: x-first-death-{queue,reason,exchange} (never modified) and x-last-death-{queue,reason,exchange} (updated each death). Classic queues dead-letter without internal publisher confirms (possible loss); quorum supports at-least-once.
- Source: https://www.rabbitmq.com/docs/dlx
- Confidence: high
- Accessed: 2026-10-07

### x-death on client republish (4.x)
Only secondary sources (GitHub discussion/blog posts): in 4.x a client republishing a message gets x-death counting restarted at 1 / broker keeps client-supplied headers; cycle detection depends on x-death. Official dlx page is silent on this.
- Source: https://github.com/rabbitmq/rabbitmq-server/discussions/12490 ; https://github.com/talaatmagdyx/queuelens/pull/43 (leads only)
- Confidence: low
- Accessed: 2026-10-07

### At-least-once dead lettering (quorum)
Quorum queue: `dead-letter-strategy` (arg `x-dead-letter-strategy`) default at-most-once; at-least-once requires strategy=at-least-once, `overflow=reject-publish`, and a DLX; DL'd messages retained in source until target queues confirm. Default x-delivery-limit is 20 since 4.0; counter tracks failures, not plain returns (4.3 adds separate x-acquired-count and delayed retry `x-delayed-retry-type`: disabled/all/returned/failed).
- Source: https://www.rabbitmq.com/docs/quorum-queues
- Confidence: medium-high
- Accessed: 2026-10-07

### TTL
`x-message-ttl` (queue arg/policy `message-ttl`), per-message `expiration` property (string ms); lowest of the two wins. Non-negative ms; 0 = expire unless immediately deliverable. `x-expires` = queue TTL, unused queue (no consumers), positive integer. Quorum queues dead-letter expired messages at head of queue (but per priority doc, scan all priority levels in 4.3); classic queues also on policy-change notification; classic expiry only at head, so per-message TTL behind a non-expired message is not removed.
- Source: https://www.rabbitmq.com/docs/ttl ; https://www.rabbitmq.com/docs/priority
- Confidence: high
- Accessed: 2026-10-07

### Length limits
`x-max-length`, `x-max-length-bytes`, `x-overflow` = drop-head (default), reject-publish, reject-publish-dlx. Only ready messages count. Publisher receives basic.nack with confirms when rejecting. Quorum queues support max-length (docs show quorum examples); per-value matrix for quorum (esp. reject-publish-dlx) not verified.
- Source: https://www.rabbitmq.com/docs/maxlength
- Confidence: medium
- Accessed: 2026-10-07

### Priority queues
Classic: opt-in `x-max-priority` 1-255 (priorities 0-255), docs recommend 2-4 levels; anti-starvation cycling; expiry only at head. Quorum (4.3+): always on, 32 levels (0-31), strict ordering, ignores x-max-priority, default priority 4 (classic 0), starvation risk; suggest separate queues per class. Prefetch + manual ack needed for priorities to matter.
- Source: https://www.rabbitmq.com/docs/priority ; https://www.rabbitmq.com/blog/2026/04/23/rabbitmq-4.3-release
- Confidence: high
- Accessed: 2026-10-07

### Consumer cancel notification
Broker sends async basic.cancel on unexpected cancellation (queue deleted, queue's node fails, replicated-queue leadership change if consumer requested). Client opts in via capability `consumer_cancel_notify=true` (official clients do by default).
- Source: https://www.rabbitmq.com/docs/consumer-cancel
- Confidence: high
- Accessed: 2026-10-07

### Delayed message exchange plugin
Repo rabbitmq/rabbitmq-delayed-message-exchange was archived 2026-09-24, read-only; "no longer maintained" by Team RabbitMQ. Reason: depends on Mnesia, removed completely in RabbitMQ 4.3.0 (Khepri sole metadata store). Last release v4.2.0 (2024-11-04 per release page), supports 3.10-4.2. README says RabbitMQ 4.4+ quorum queues natively support delivery delay (alternatives: quorum delayed features, DLX+TTL, or Khepri/RocksDB reimplementation). Limitations: one Mnesia disk replica per node (node loss = message loss), not for 100k-millions of delayed messages, no mandatory flag, delayed messages lost if plugin disabled. Related shipped in 4.3: quorum queue delayed retry (not a publish-with-delay). Enterprise Tanzu has a Message Scheduler.
- Source: https://github.com/rabbitmq/rabbitmq-delayed-message-exchange ; https://raw.githubusercontent.com/rabbitmq/rabbitmq-delayed-message-exchange/main/README.md ; https://github.com/rabbitmq/rabbitmq-delayed-message-exchange/releases
- Confidence: high (archive), medium (4.4 claim: no 4.4 release found)
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| 4.3 consumer timeout on 0.9.1 | consumers page: channel closed PRECONDITION_FAILED | 4.3 blog: basic.cancel of only that consumer, channel kept; quorum page: "cancelled or channel closes" | Docs likely not fully updated; hedge |
| Native delay in quorum queues | Plugin README: 4.4+ | Releases page: no 4.4 found; only 4.3 delayed retry | 4.4 is forward-looking at 2026-10-07 |
| Consumer timeout scope | confirms page implies quorum only | consumers page: 4.3+ quorum only; earlier all queue types | Consistent for 4.3 |

## Could not verify
- Exact introduction version of consumer_timeout (3.8.15) and default change — recommend foundational note, hedge.
- Prefetch blog posts ("Finding bottlenecks with RabbitMQ 3.3", queueing theory) — not fetched; drop or cite loosely.
- x-death behavior on client republish in 4.x officially — queries "x-death client republish 4.0"; write with hedging or check 4.0 release notes.
- Version in which at-least-once DL was introduced (3.10 from memory) — hedge.
- Quorum queue support for each overflow mode; quorum x-priority consumer priority — hedge.
- Whether 4.4 exists/ships delay — no release found.

## Implications for the documentation
- Delayed message plugin chapter must say: archived 2026-09-24, Mnesia gone in 4.3, do not recommend for new deployments; recommend DLX+TTL (with head-of-queue caveat) or quorum delayed retry (4.3) / native delay (4.4+, not yet released).
- Consumer timeout: 4.3 changed enforcement to quorum-only and possibly consumer-level cancel; write version-conditional text.
- Quorum priorities are now 32 strict levels (4.3), diverging from classic 0-255 advice; also default delivery limit 20.
- Global QoS must be flagged as unsupported on quorum queues.
