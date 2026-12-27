---
topic: verify-consumer-dlx
chapters: [3,4,5,6,10]
date: 2026-10-08
---

# Research: verification pass (consumer/DLX/quorum/Spring)

Note: WebFetch answers come from a small summarizer model; items marked medium had inconsistent summaries between fetches.

## Questions to answer
1. [x] VERIFIED (nuance): https://www.rabbitmq.com/docs/consumers - checked periodically at 1-minute intervals; values < 1 min unsupported (< 5 min not recommended). On timeout the CHANNEL is closed with PRECONDITION_FAILED; all deliveries on that channel (all consumers) are requeued. So "message returned to queue" is true only as a consequence of channel closure - rephrase.
2. [x] VERIFIED (medium): https://www.rabbitmq.com/docs/quorum-queues and https://www.rabbitmq.com/blog/2026/04/23/rabbitmq-4.3-release - 4.3 has two counters: acquired-count (every assignment/requeue) and delivery-count (failures only). Table: basic.reject incr delivery-count YES; basic.nack NO; AMQP1.0 rejected YES; modified delivery-failed=true YES; released / modified delivery-failed=false NO; client crash/connection loss YES; consumer timeout NO; intra-cluster partition NO. Delivery limit now based on delivery-count not acquired-count (4.3), so unlimited nack returns allowed. Header `x-acquired-count` exists. (One earlier fetch of the same page said consumer timeout increments; two later fetches said it doesn't - table version taken; re-check before writing timeout claim.)
3. [x] VERIFIED: same pages. `x-delayed-retry-type` values: disabled (default), all, returned, failed. Params `x-delayed-retry-min` (ms, required) and `x-delayed-retry-max` (ms, optional); policy keys delayed-retry-type/-min/-max. LINEAR backoff only: min(min*delivery_count, max) (e.g. 30s,60s,90s,cap 120s). NO exponential. AMQP 1.0 consumers may override delay per message via `x-opt-delivery-time` annotation on return.
4. [x] VERIFIED: https://www.rabbitmq.com/docs/consumer-prefetch - global limit is slower due to channel/queue coordination overhead (implicitly: per-consumer is faster; wording is "slower than the above examples", not an explicit "per-consumer performs better"). https://www.rabbitmq.com/docs/consumer-cancel - supported clients present consumer_cancel_notify capability by default.
5. [x] Quorum TTL at head: VERIFIED (https://www.rabbitmq.com/docs/ttl: quorum queues dead-letter expired messages when they reach the head). 4.3 priority+TTL: VERIFIED on https://www.rabbitmq.com/docs/priority (not on ttl page): expiry scans cover all priority levels, per level stopping at first unexpired message. TTL=0: VERIFIED (ttl page) expires on reaching queue unless immediately deliverable to a consumer; no basic.return; dead-lettered if DLX set. DLX cycle: VERIFIED (https://www.rabbitmq.com/docs/dlx) dropped if no rejection in the entire cycle. `x-opt-deaths` message annotation (array of maps) for AMQP 1.0: VERIFIED. `original-expiration` (AMQP 0.9.1; TTL header equivalent in AMQP 1.0): VERIFIED.
6. [x] VERIFIED: https://github.com/rabbitmq/rabbitmq-delayed-message-exchange/releases (API: .../releases) latest v4.2.0, 2025-11-04, built against 4.2.0; earlier v4.1.0 2025-04-18. README states mandatory flag NOT supported. README (fetched) says project ARCHIVED, no longer maintained (date given as 2026-09-24 by summarizer - unverified exact date) and recommends quorum-queue native delay ("4.4+" per summarizer; unverified) / DLX+TTL. Range "3.10-4.2" NOT confirmed; only 4.1/4.2 releases confirmed.
7. [x] VERIFIED: Spring AMQP 3.2 added MessageProperties.getRetryCount()/AmqpHeaders.RETRY_COUNT ("retry_count" header; incrementRetryCount() before republish) - via search snippet of https://docs.spring.io/spring-amqp/api/org/springframework/amqp/core/MessageProperties.html (medium; header literal name not read directly). CorrelationData.Confirm in 4.x: RECORD `Confirm(boolean ack, @Nullable String reason)`; accessors ack(), reason(); isAck()/getReason() deprecated since 4.0 for removal. https://docs.spring.io/spring-amqp/api/org/springframework/amqp/rabbit/connection/CorrelationData.Confirm.html
8. [~] AsyncRabbitTemplate default receiveTimeout 30000 ms; convertSendAndReceiveAsType with ParameterizedTypeReference requires RabbitTemplate with SmartMessageConverter; late replies rejected (AmqpRejectAndDontRequeueException; DLX can capture) - https://docs.spring.io/spring-amqp/reference/amqp/request-reply.html (verified). Jackson converter in 4.x: JacksonJsonMessageConverter (Jackson 3); Jackson2JsonMessageConverter/AbstractJackson2MessageConverter deprecated for removal - https://docs.spring.io/spring-amqp/reference/amqp/message-converters.html (verified). Spring Boot 4.1 auto-config of AsyncRabbitTemplate: UNVERIFIED (Boot 4.1 amqp docs mention only RabbitTemplate/RabbitStreamTemplate/factories; no AsyncRabbitTemplate found) - treat as NOT auto-configured, hedge.
9. [x] VERIFIED: https://www.rabbitmq.com/docs/priority - classic priority queues cycle through sub-queues (starvation protection statement as paraphrased by fetcher; exact "anti-starvation" wording not read verbatim, medium); quorum: strict priority, sustained high-priority stream delays lower ones indefinitely; recommends separate queues per priority class; recommends low single-digit priority count; quorum has 32 levels (0-31).
10. [x] VERIFIED: https://keda.sh/docs/2.18/scalers/rabbitmq-queue/ - useRegex=true requires protocol=http; `operation` sum/max/avg (default sum) aggregates across matched queues.
11. [x] PARTIAL: librdkafka v2.15.0 (2026-06-30) adds PREVIEW share consumer (rd_kafka_share_* API, not for production); confluent-kafka-python 2.15.0 released (share-consumer support in it NOT verified); confluent-kafka-go NOT verified. Broker side GA in Kafka 4.2.0. Source: search results incl. karafka.io/docs/Librdkafka-Changelog/ (snippet only, medium).
12. [x] VERIFIED: https://www.rabbitmq.com/docs/direct-reply-to - works across protocols incl. AMQP 1.0 requester + 0.9.1 responder; 0.9.1 requester consumes amq.rabbitmq.reply-to (no-ack) on same channel before publishing; AMQP 1.0 requester must attach receiving link and grant link credit before first request.
13. [x] VERIFIED: https://www.rabbitmq.com/blog/2019/11/11/rabbitmq-3-8-release-overview - quorum queues introduced with 3.8 (Nov 2019). Exact "3.8.0" patch label implied by 3.8 release.
14. [x] VERIFIED: https://docs.spring.io/spring-amqp/reference/amqp/connections.html - AbstractConnectionFactory emits ConnectionBlockedEvent and ConnectionUnblockedEvent (since 2.0) via BlockedListener.

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Consumer timeout increments delivery-count (4.3) | one fetch of quorum-queues page: yes | two later fetches: table says no | Use table (no); re-verify manually |

## Could not verify
- AsyncRabbitTemplate auto-configured by Boot 4.1 - queries: "Spring Boot 4.1 RabbitMQ AsyncRabbitTemplate auto-configuration" - write with hedging / say not auto-configured
- confluent-kafka-go / python share consumer status - recommend hedge
- Delayed exchange support range 3.10-4.2 and archive date - recommend say "releases track 4.1/4.2; project archived"

## Implications for the documentation
- Consumer timeout: describe as channel closure then requeue, not per-message return.
- nack does NOT count toward delivery limit in 4.3; reject does.
- Delayed retry is linear only.
- Delayed-message-exchange plugin is archived; steer to quorum-native delayed retry / DLX+TTL.
- Use JacksonJsonMessageConverter and Confirm.ack() in 4.x examples.
