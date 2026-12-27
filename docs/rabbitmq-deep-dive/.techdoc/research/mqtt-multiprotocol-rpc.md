---
topic: mqtt-multiprotocol-rpc
chapters: [12, 13]
date: 2026-10-07
---

# Research: RabbitMQ multi-protocol (MQTT/STOMP/AMQP 1.0), direct reply-to, MQTT broker comparison

## Questions to answer
- [x] Q1 Native MQTT version / memory — native MQTT in 3.12 (blog "Native MQTT", 2023-03-21; 1 Erlang process per connection vs 22 in 3.11). Numbers below.
- [x] Q2 MQTT 5.0 — since 3.13 (blog 2023-07-21 "coming in 3.13"; 3.13.0 released 2024-03-11). Feature list below.
- [x] Q3 QoS 2 — unsupported; MQTT 3.x client downgraded to QoS 1, MQTT 5 client disconnected with reason code 155.
- [x] Q4 Retained — node-local, not replicated; ETS (RAM) or DETS (disk, 2 GB limit per vhost).
- [x] Q5 Mapping — "/" <-> "."; default exchange amq.topic (mqtt.exchange). Wildcard mapping partly unverified (see below).
- [x] Q6 Queue types — QoS 0 + clean session: virtual queue type rabbit_mqtt_qos0_queue; QoS 1: classic by default, quorum via mqtt.durable_queue_type = quorum (new clusters only).
- [x] Q7 STOMP / Web STOMP / Web MQTT — active, shipped in core, no deprecation in 4.0-4.3 docs.
- [x] Q8 Native AMQP 1.0 numbers — see benchmark finding.
- [x] Q9 Direct reply-to — constraints below; AMQP 1.0 support added in 4.2.
- [x] Q10 EMQX/HiveMQ claims, Mosquitto — below (vendor claims).
- [x] Q11 Confluent MQTT Proxy deprecated since CP 7.9; reasons devices avoid Kafka below.
- [ ] Q12 RabbitMQ max MQTT connections tested — docs state no specific limit; only the blog's 1M / 3M-estimate figures.

## Findings

### Native MQTT (3.12) memory and latency
Blog compares 3.11 (plugin with 22 Erlang processes per connection) with 3.12 (1 process per connection). 3-node cluster:
- 1M connections: 3.11 = 301.1 GiB total (108.0+100.7+92.4); 3.12 = 18.7 GiB (6.1+6.3+6.3). ~94% reduction (~16x).
- 100k publishers + 100k subscribers: 3.11 = 64.8 GiB; 3.12 = 7.8 GiB (~88% less).
- Estimate: ~47 GB per node in a 3-node cluster for 3M total connections (1:1 topology).
- QoS 1, 100 client pairs, 1:1, 10,000 msgs per publisher: confirm latency 7.532 -> 5.550 ms; throughput 13,247 -> 17,995 msg/s (+36%); end-to-end latency 6.737 -> 2.880 ms.
- QoS 0 mean forward latency 7,260 ms -> 2,427 ms (-66%) (figure as reported by fetch; the absolute ms values look like a load scenario, hedge when quoting).
- Per-connection derived (my arithmetic, not in blog): 18.7 GiB / 1M ≈ 19 KiB per connection.
- Detailed hardware of the test was not captured by the fetch (not verified).
- Source: https://www.rabbitmq.com/blog/2023/03/21/native-mqtt
- Confidence: medium-high (numbers via page summarisation; re-check exact values before quoting)
- Accessed: 2026-10-07

### MQTT plugin behaviour (docs, version 4.3)
- Versions 3.1, 3.1.1, 5.0; plugin in core distribution. QoS 0 and 1 only.
- Topic "cities/london" becomes routing key "cities.london". Default exchange amq.topic (key mqtt.exchange; exchange must exist before clients publish).
- Subscription queue naming: mqtt-subscription-<client-id>qos[0|1].
- QoS 0 + clean session: queue type rabbit_mqtt_qos0_queue, not a process and not on disk; messages go straight to the connection process.
- QoS 1: classic queues by default; mqtt.durable_queue_type = quorum for quorum, only safe on a new cluster before clients connect.
- Retained store: mqtt.retained_message_store = rabbit_mqtt_retained_msg_store_ets or _dets; both node-local; retained messages neither replicated nor queried from other nodes. Wildcard subscriptions reportedly do not receive retained messages per the page summary (verify wording before writing).
- Shared subscriptions unsupported (also in 4.2 results).
- Scaling tips in docs: disable management metrics collector, prefer QoS 0, smaller TCP buffers, fewer topic levels, raise Erlang process limit. No documented max connections.
- Source: https://www.rabbitmq.com/docs/mqtt
- Confidence: high (except retained wildcard nuance: medium)
- Accessed: 2026-10-07

### MQTT 5.0 features
Supported (3.13 blog): message expiry, subscription identifiers, subscription options (No Local, Retain As Published, Retain Handling 0/1/2), reason codes, user properties, payload format indicator / content type, request-response (response topic, correlation data), assigned client id, topic aliases (default max 16), receive maximum flow control, maximum packet size, server DISCONNECT, session expiry, will delay. Server advertises Maximum QoS = 1 and shared subscriptions unavailable. Not supported: shared subscriptions (planned at the time), enhanced authentication (not listed as supported), will message that is both delayed and retained is not retained.
- Source: https://www.rabbitmq.com/blog/2023/07/21/mqtt5 ; GA in 3.13.0 https://www.rabbitmq.com/blog/2024/03/11/rabbitmq-3.13.0-announcement
- Confidence: medium-high
- Accessed: 2026-10-07

### STOMP / Web STOMP / Web MQTT
STOMP plugin: STOMP 1.0-1.2, port 61613 (TLS 61614), queue types via x-queue-type (classic, quorum, stream), destinations /exchange, /queue, /amq/queue, /topic, /temp-queue. Docs list it for 4.0-4.3 with no deprecation notice. Web MQTT: rabbitmq_web_mqtt, port 15675, path /ws; guest only from localhost. Web STOMP is referenced as sibling plugin, no deprecation noted.
- Source: https://www.rabbitmq.com/docs/stomp ; https://www.rabbitmq.com/docs/web-mqtt
- Confidence: medium-high (absence of deprecation inferred from docs)
- Accessed: 2026-10-07

### Native AMQP 1.0 in 4.0 benchmarks
Setup: Intel NUC 11 (8 cores, 32 GB), RabbitMQ 4.0.0-beta.5 vs 3.13.6, Erlang/OTP 27.0.1, single node, 3 schedulers, clients on same machine; 1M messages, 12-byte payload.
- Classic queue AMQP 1.0: 4.0 = 99,413 msg/s, p99 2 ms; 3.13 = 21,790 msg/s, p99 24,780 ms. AMQP 0.9.1 in 4.0 = ~88,534 msg/s receive.
- Quorum queue AMQP 1.0 4.0 = 83,181 msg/s, p99 61 ms; 0.9.1 = 70,067 msg/s; 3.13 AMQP 1.0 failed (receiver timeout).
- Stream AMQP 1.0 4.0 = 112,196 msg/s end-to-end (sender 136,705); 0.9.1 = 88,912 msg/s.
- 40,000 connections / 80,000 sessions: 4.0 AMQP 1.0 = 5.33 GB total; 3.13 = 12.07 GB; 0.9.1 (channels) = 5.41 GB.
- Native AMQP 1.0 blog: 1 Erlang process per session vs 15 in 3.13; gives no numbers itself.
- Source: https://www.rabbitmq.com/blog/2024/08/21/amqp-benchmarks ; https://www.rabbitmq.com/blog/2024/08/05/native-amqp
- Confidence: medium-high (beta build, single machine; not production numbers)
- Accessed: 2026-10-07

### Direct reply-to
- AMQP 0.9.1: pseudo-queue amq.rabbitmq.reply-to; requester must consume in auto-ack (no-ack) mode, and use the same connection and channel to consume and publish the request; replies are not fault-tolerant and are dropped if the requester disconnects. (Order "consume before publish" is a long-standing documented requirement; not re-confirmed in this fetch - hedge.)
- AMQP 1.0: supported from 4.2 (search result summarising release notes); replies only on same connection and session where the receiving link attached; cross-protocol (1.0 requester with 0.9.1 responder and vice versa) works.
- Source: https://www.rabbitmq.com/docs/direct-reply-to ; https://github.com/rabbitmq/rabbitmq-server/releases/tag/v4.2.0
- Confidence: high (constraints), medium (4.2 version; confirm in release notes)
- Accessed: 2026-10-07

### Vendor scale claims (label as vendor claims)
- EMQX 5.0: 100M connections on 23 nodes (3 core + 20 replicant), c6g.metal ARM64, 50M pub / 50M sub, 16,000 conn/s, ~1M msg/s, 256-byte payload, publish every 90 s; paired pub/sub on same broker (unrealistic). Replicant nodes ~113 GiB RAM each, ~97% CPU. Source: https://www.emqx.com/en/blog/reaching-100m-mqtt-connections-with-emqx-5-0
- HiveMQ: 200M connections (March 2023), 40-node AWS cluster, HiveMQ 4.11, 20M publishers / 180M subscribers, ramp 37 min, peak 1M PUBLISH/s. Source: https://www.hivemq.com/news/hivemq-achieves-200-million-concurrent-connections-mqtt-platform/
- Mosquitto: single-node, single-threaded event loop, no native clustering; reported saturation tens of thousands msg/s (45K cited by a third-party comparison). Source: https://www.emqx.com/en/blog/mosquitto-mqtt-broker-pros-cons-tutorial-and-modern-alternatives (EMQX is a competitor; HiveMQ's comparison page also available: https://www.hivemq.com/blog/hivemq-vs-mosquitto-an-mqtt-broker-comparison/). Mosquitto official docs page did not state threading.
- Confidence: medium (vendor-reported)
- Accessed: 2026-10-07

### Kafka and MQTT
Confluent MQTT Proxy deprecated since Confluent Platform 7.9, removal in a future version; recommended replacement is MQTT Source/Sink connectors with a real MQTT broker. Source: https://docs.confluent.io/platform/current/deprecations.html. Why devices do not talk to Kafka directly (engineering/vendor blogs, leads): heavy client (partitions, offsets, rebalances), costly connections making millions of clients impractical, poor fit for flaky networks, no LWT/retained/QoS semantics. Sources: https://www.hivemq.com/blog/streaming-iot-data-and-mqtt-messages-to-apache-kafka/ , https://www.cedalo.com/blog/mqtt-vs-kafka-comparative-guide
- Confidence: high (deprecation), medium (reasons)
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Mosquitto throughput ceiling | 45K msg/s (search summary) | ~10K msg/s on 1 vCPU/2 GB | Different hardware; avoid a single figure |

## Could not verify
- Wildcard mapping + -> * and # -> # — not stated in fetched summary; foundational AMQP topic-exchange semantics (* = one word, # = zero or more); queries: mqtt docs fetch. Recommendation: write as foundational, hedge on edge cases (e.g. "#" matches parent level differently in MQTT vs AMQP).
- Hardware of the native MQTT blog test — recommendation: omit.
- RabbitMQ max MQTT connections tested beyond 1M (blog) — docs give none; drop claims.
- Whether native MQTT in 3.12 was "default" for all (older plugin removed) — write with hedging.
- Whether 4.x added MQTT features beyond 4.2 (e.g. shared subscriptions) — docs for 4.3 still say unsupported.

## Implications for the documentation
- Use per-connection ~19 KiB (derived) only if labelled as derived; QoS 1 is the practical ceiling, QoS 2 is a notable gap vs EMQX/HiveMQ.
- Retained messages being node-local is a key limitation in clusters: devices reconnecting to another node will not see retained values. Strong point for the comparison chapter.
- Direct reply-to now works over AMQP 1.0 only from 4.2; chapter on RPC should version-gate this.
- Mosquitto/EMQX/HiveMQ numbers must be flagged as vendor claims with test-setup caveats.
