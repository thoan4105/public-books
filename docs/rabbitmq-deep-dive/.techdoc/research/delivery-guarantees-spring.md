---
topic: delivery-guarantees-spring
chapters: [4, 5, 6, 12]
date: 2026-10-07
---

# Research: RabbitMQ delivery guarantees and Spring AMQP / Boot config

## Questions to answer
- [x] Q1 confirm timing — classic: after all queues accepted (persistent+durable: after persisted to disk); quorum: after quorum of replicas confirmed to leader; unroutable: confirmed once exchange determines no route (bas言 mandatory return comes BEFORE the ack).
- [x] Q2 basic.nack — only on internal error in the Erlang process responsible for a queue (rare). (Other documented nack cause not checked: e.g. queue overflow reject-publish; see Could not verify.)
- [x] Q3 tx — docs: throughput drops by a factor of 250 vs confirms.
- [x] Q4 transient msgs in quorum queues — persisted to disk regardless of delivery mode.
- [x] Q5 Boot keys — all listed keys exist (Boot 4.1.1 docs); see below. Caveat on retry.
- [x] Q6 AUTO — container acks after listener returns normally; exception -> nack/reject (requeue per defaultRequeueRejected, default true); AmqpRejectAndDontRequeueException forces no requeue.
- [x] Q7 default prefetch 250 (since Spring AMQP 2.0; was 1).
- [x] Q8 retry — Spring AMQP 4.0 dropped Spring Retry for Spring Framework 7 core retry; class names retained.
- [x] Q9 request-reply — default reply timeout 5000 ms, returns null; direct reply-to by default.
- [~] Q10 x-delivery-count — since quorum queues (3.8.0); value 0 on first delivery per secondary sources, official page only says "included with any redelivered message".
- [x] Q11 outbox URL — https://microservices.io/patterns/data/transactional-outbox.html
- [x] Q12 Java client 4.0.0+: automatic recovery enabled by default, topology recovery too; BlockedListener via Connection.addBlockedListener.

## Findings
### Versions pinned (as of 2026-10-07)
- Spring Boot docs current: 4.1.1. Spring AMQP: 4.1.1 current stable (4.1.0 released 2026-06-09/10; 4.0.5 on 2026-08-21; 4.2.0-M2 preview). Java client 5.x (API docs 5.26.0 seen).
- 4.1 headline feature: new spring-amqp-client module (generic AMQP 1.0).
- Source: https://docs.spring.io/spring-amqp/reference/whats-new.html ; https://spring.io/blog/2026/06/09/spring-amqp-4-1-0-available/
- Confidence: high | Accessed: 2026-10-07

### Publisher confirms (Q1, Q2, Q3)
- Classic: confirm once all queues accepted msg; for persistent msg in durable queue, after written to disk. Quorum: after a quorum of replicas accepted and confirmed to leader. Unroutable: confirmed when exchange finds no queue; with mandatory, basic.return precedes basic.ack. nack: only on internal error of queue process. Tx: throughput lower by factor of 250.
- Source: https://www.rabbitmq.com/docs/confirms
- Confidence: high | Accessed: 2026-10-07

### Quorum queues (Q4, Q10)
- All messages persisted regardless of delivery mode (transient or persistent); confirms only after replication to quorum.
- x-delivery-count: since 3.8.0 poison message handling. Docs wording: included with redelivered messages; first-delivery value 0 is from secondary sources, not confirmed on official page. RabbitMQ 4.0+: default delivery-limit 20 (3.13: unlimited; -1 restores). RabbitMQ 4.3+: limit based on delivery-count (only real failures: reject/requeue=true after consumer crash, channel crash, AMQP1.0 modified delivery_failed), new x-acquired-count header counts all assignments; plain nack/requeue no longer counts toward limit.
- redelivered flag: set true by broker on redelivery; false for first delivery (confirms page).
- Source: https://www.rabbitmq.com/docs/quorum-queues ; https://www.rabbitmq.com/docs/confirms
- Confidence: medium-high (4.3 details from fetch summary; re-check before quoting) | Accessed: 2026-10-07

### Spring Boot properties (Q5)
- Keys present in Boot 4.1.1 reference: spring.rabbitmq.publisher-confirm-type (NONE|SIMPLE|CORRELATED), spring.rabbitmq.publisher-returns, spring.rabbitmq.template.mandatory, spring.rabbitmq.template.reply-timeout, spring.rabbitmq.listener.simple.acknowledge-mode (NONE|MANUAL|AUTO), .prefetch, .concurrency, .max-concurrency, .default-requeue-rejected, .retry.enabled/max-attempts/initial-interval/multiplier/max-interval, spring.rabbitmq.template.retry.*. Exact defaults (retry max-attempts 3, initial 1000ms, multiplier 1, max-interval 10000ms) come from a fetch summary; verify against page. Same keys under listener.direct.*.
- Note: Boot GitHub issue #47122 ("Adapt RabbitRetryTemplateCustomizer now that Spring AMQP no longer relies on Spring Retry") shows Boot's retry customizer was reworked for Boot 4; listener retry config may be RetryPolicy-based customizers. Property keys remained in the 4.1.1 reference per fetch.
- Source: https://docs.spring.io/spring-boot/appendix/application-properties/index.html ; https://github.com/spring-projects/spring-boot/issues/47122
- Confidence: medium | Accessed: 2026-10-07

### Container semantics (Q6, Q7)
- prefetchCount default 250 (since 2.0, previously 1). acknowledgeMode default AUTO: container acks unless listener throws. NONE = broker autoAck (no acks, unsafe). MANUAL = listener calls channel.basicAck. defaultRequeueRejected default true. AmqpRejectAndDontRequeueException: never requeue regardless of setting; ImmediateRequeueAmqpException: always requeue (2.1+). Default recoverer for retry is RejectAndDontRequeueRecoverer. 
- Source: https://docs.spring.io/spring-amqp/reference/amqp/containerAttributes.html ; https://docs.spring.io/spring-amqp/reference/amqp/resilience-recovering-from-errors-and-broker-failures.html
- Confidence: high | Accessed: 2026-10-07

### Retry in Spring AMQP 4.x (Q8)
- PR #3167 replaced Spring Retry with Spring Framework 7 core retry (org.springframework.core.retry). Interceptor factory beans take a RetryPolicy instead of RetryTemplate; RetryInterceptorBuilder (org.springframework.amqp.rabbit.config) still exists in 4.0.2 API, StatefulRetryOperationsInterceptor / StatelessRetryOperationsInterceptor are Spring AMQP classes now; new MessageRecoveryCallback replaces MethodInvocationRecoverer; RabbitTemplate retry via RetryTemplate callback still exists. Behavior change: core default "3 retries" excludes the initial attempt (Spring Retry counted 3 total attempts). RepublishMessageRecoverer retained (headers with exception info, original exchange/routing key; RepublishMessageRecovererWithConfirms since 2.3.3).
- Broker-side alternative: RabbitMQ 4.0 ignores client-set x-* headers; Spring AMQP 3.2+ offers retry_count header (MessageProperties.getRetryCount/incrementRetryCount).
- Source: https://github.com/spring-projects/spring-amqp/pull/3167 ; https://docs.spring.io/spring-amqp/api/org/springframework/amqp/rabbit/config/RetryInterceptorBuilder.html
- Confidence: medium-high | Accessed: 2026-10-07

### Request-reply (Q9)
- convertSendAndReceive applies MessageConverter both ways; replyTimeout default 5000 ms, returns null on timeout. Direct reply-to (amq.rabbitmq.reply-to) used by default since Spring AMQP 1.4.1 / RabbitMQ 3.4; setUseTemporaryReplyQueues(true) disables. AsyncRabbitTemplate (1.6+) returns CompletableFuture (RabbitConverterFuture) in current versions. Late replies rejected (AmqpRejectAndDontRequeueException).
- Source: https://docs.spring.io/spring-amqp/reference/amqp/request-reply.html
- Confidence: high | Accessed: 2026-10-07

### Outbox (Q11)
- Canonical: Pattern: Transactional outbox, Chris Richardson. https://microservices.io/patterns/data/transactional-outbox.html (also companion: Transaction log tailing, Polling publisher).
- Confidence: high | Accessed: 2026-10-07

### Java client (Q12)
- Since client 4.0.0 automatic connection recovery enabled by default, with topology recovery. Disable: factory.setAutomaticRecoveryEnabled(false) / setTopologyRecoveryEnabled(false). Blocked: connection.addBlockedListener(BlockedListener{handleBlocked(String reason), handleUnblocked()}); broker sends connection.blocked to publishing connections on resource alarm.
- Source: https://www.rabbitmq.com/client-libraries/java-api-guide ; https://www.rabbitmq.com/docs/connection-blocked
- Confidence: high | Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Retry basis in Spring AMQP resilience reference | Fetched current resilience page text still talks of "Spring Retry" interceptors | PR #3167 / API 4.0.2: core retry | Likely page wording/summarizer artefact; trust PR + API docs, class names persist |
| x-delivery-count on first delivery | Official quorum page: "included with any redelivered message" | Secondary: 0 on first delivery | Write hedged: absent/0 on first delivery |

## Could not verify
- Other documented basic.nack causes (e.g. overflow reject-publish, queue length limit) — not searched; recommend one more fetch of /docs/maxlength before claiming.
- Exact current Spring Boot 4.1 retry property defaults/behaviour — queries "spring boot 4 rabbitmq retry properties" — write with hedging.
- Fsync detail for classic queue confirms (docs say "persisted to disk", not necessarily fsync per message) — write hedged.

## Implications for the documentation
- Retry: do NOT cite Spring Retry (org.springframework.retry) for Spring AMQP 4.x; use core retry (RetryPolicy). Code samples from older blogs break (RetryTemplate to RetryPolicy, off-by-one attempts).
- Pin: Boot 4.1.1 / Spring AMQP 4.1.1 (4.0.5 on older line). RabbitMQ 4.3 changes delivery-limit/x-acquired-count semantics; version-gate the quorum poison-message text.
- Prefetch 250 default in Spring is much higher than typical RabbitMQ guidance; flag in chapter.
