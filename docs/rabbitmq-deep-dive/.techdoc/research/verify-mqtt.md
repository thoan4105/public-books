---
topic: verify-mqtt
chapters: [13]
date: 2026-10-08
---

# Research: verify-mqtt

## Questions to answer
- [x] 1 Native MQTT numbers — VERIFIED (22 -> 1 process; 13,247 -> 17,995 msg/s). https://www.rabbitmq.com/blog/2023/03/21/native-mqtt (100 pairs, sync QoS1, 1:1, 10,000 msgs each; ~36% gain)
- [x] 2 MQTT docs — VERIFIED: versions 3.1/3.1.1/5.0; mqtt.exchange default amq.topic; QoS0 queue type used when client subscribes QoS 0 AND (MQTT5 Session Expiry Interval 0 OR MQTT 3.1.1 CleanSession=1); "virtual" queue, not an Erlang process, not on disk, messages go straight to subscriber's connection process. mqtt.durable_queue_type=quorum only for new clusters before durable subscriptions (queue type can't change; mismatch error). Extra reason: quorum queues need >=3 replicas, unsuitable for high churn. https://www.rabbitmq.com/docs/mqtt
- [x] 3 Scaling tips — VERIFIED: decrease TCP buffer sizes; fewer topic levels perform better; increase max Erlang processes; management_agent.disable_metrics_collector = true. https://www.rabbitmq.com/docs/mqtt (paraphrase; exact wording as fetched via summarizer, re-check if quoting)
- [~] 4 QoS 2 — PARTLY VERIFIED: MQTT 3.x publish QoS2 downgraded to 1; MQTT 5 publish QoS2 -> disconnect with reason code 155 "QoS not supported". Docs page (via fetch) mention "subscribe or publish" but no explicit SUBSCRIBE granted-QoS text retrieved: UNVERIFIED for SUBSCRIBE (granted QoS 1 plausible). Max QoS=1: stated in MQTT5 blog (https://www.rabbitmq.com/blog/2023/07/21/mqtt5 "maximum QoS is 1"); CONNACK advertisement not explicitly confirmed on docs page.
- [x] 5 Retained store — VERIFIED: ETS (memory) and DETS (disk); DETS 2 GB per vhost; both node-local, not replicated/queried across nodes. https://www.rabbitmq.com/docs/mqtt
- [x] 6 MQTT5 features — VERIFIED (blog, written for 3.13): message expiry, subscription IDs, subscription options (No Local, Retain As Published, Retain Handling), reason codes, user properties, payload format/content type, request/response, assigned client ID, topic aliases (default max 16), Receive Maximum flow control, max packet size, server DISCONNECT, session expiry, will delay. Enhanced auth: blog does not list it; docs say re-authentication via AUTH packets unavailable -> treat as unsupported (docs wording on "enhanced authentication" itself not seen: hedge). Docs also mention OAuth 2.0 support for auth. https://www.rabbitmq.com/blog/2023/07/21/mqtt5 ; https://www.rabbitmq.com/docs/mqtt
- [x] 7 Shared subscriptions — VERIFIED unsupported in current docs page (fetched 2026-10-08). Blog said "planned for future". https://www.rabbitmq.com/docs/mqtt
- [x] 8 STOMP 1.0-1.2, port 61613, destinations /exchange, /queue, /amq/queue, /topic, /temp-queue — VERIFIED https://www.rabbitmq.com/docs/stomp . Web MQTT port 15675, path /ws — VERIFIED https://www.rabbitmq.com/docs/web-mqtt . (MQTT default 1883, TLS 8883.)
- [x] 9 Confluent — VERIFIED: MQTT Proxy deprecated in CP 7.9; use MQTT Source and Sink connectors with an MQTT broker. https://docs.confluent.io/platform/current/deprecations.html (only first 100k of 137k chars read; found the entry)
- [~] 10 Mosquitto clustering — No native clustering: supported by secondary sources only (EMQX blog, mosquitto-dev list, GitHub issue #1347 eclipse-mosquitto "cluster mode"; bridging is the alternative). mosquitto.org docs page did not state it. Status: VERIFIED via secondary / unverified from official docs. https://www.emqx.com/en/blog/mosquitto-mqtt-broker-pros-cons-tutorial-and-modern-alternatives ; https://github.com/eclipse/mosquitto/issues/1347
- [x] 11 EMQX — VERIFIED: fully compliant MQTT 5.0 and 3.x; QoS 0/1/2; shared subscriptions; native clustering. https://docs.emqx.com/en/emqx/latest/ (intro page URL tried returned 404). HiveMQ not checked.
- [x] 12 Plugins — VERIFIED individually: `rabbitmq-plugins enable rabbitmq_mqtt` and `rabbitmq-plugins enable rabbitmq_web_mqtt`; combined one-line form is valid CLI syntax (accepts multiple names) but docs show them separately.

## Could not verify
- SUBSCRIBE QoS2 granted QoS 1 behaviour and CONNACK Maximum QoS=1 on the 4.3 docs page — recommendation: hedge ("effectively max QoS 1") or fetch page directly.
- Mosquitto official statement on no clustering — recommend cite bridging docs / hedge.
- HiveMQ — not checked.

## Implications for the documentation
No outline change. Note shared subscriptions and QoS 2 are limits vs EMQX/HiveMQ; the Native-MQTT numbers are 3.11 -> 3.12 benchmarks (dated 2023) so label them as such.
