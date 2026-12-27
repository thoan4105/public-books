---
topic: operations
chapters: [9, 10, 11]
date: 2026-10-07
---

# Research: RabbitMQ operations (monitoring, security, Kubernetes), 4.x

## Questions to answer
- [x] Q1 Prometheus port/endpoints — 15692 (HTTP), 15691 (TLS); /metrics aggregated, /metrics/per-object per entity, /metrics/detailed filtered by family/vhost/queue.
- [~] Q2 Metric names — ready/unacked/global counters/fds/raft confirmed; alarm names confirmed only via third-party; quorum "member count" metric NOT found.
- [x] Q3 Health checks — staged ladder (ping -> status -> check_running + check_local_alarms -> check_port_connectivity -> check_virtual_hosts); Operator uses TCP readiness on AMQP port, no liveness probe.
- [~] Q4 Mgmt metrics collection — keys are management_agent.disable_metrics_collector and management.disable_stats; Prometheus is "recommended". Not deprecated/disabled by default per docs; `management_metrics_collection` deprecated-feature name not verified.
- [x] Q5 OAuth2 plugin rabbitmq_auth_backend_oauth2, multi-IdP since 3.13.0; LDAP plugin rabbitmq_auth_backend_ldap; x509 via rabbitmq_auth_mechanism_ssl + EXTERNAL.
- [x] Q6 loopback_users — guest only from loopback by default; `loopback_users = none` lifts it (strongly discouraged).
- [x] Q7 Limits commands — see below.
- [x] Q8 CRDs — RabbitmqCluster (Cluster Operator); Topology Operator list below.
- [x] Q9 FD limit — docs: min 50K, formula, up to 500K for production. (Not 65536.)
- [~] Q10 Deprecated features — mechanism verified; per-feature 4.x status list not verified.
- [x] Q11 KEDA — modes verified; more than 2 modes exist.
- [x] Q12 Production checklist — below.

## Findings

### Prometheus plugin endpoints
Plugin `rabbitmq_prometheus` listens on 15692 (HTTP) and 15691 (TLS). `/metrics` returns metrics aggregated by name (constant output size regardless of object count; recommended default). `/metrics/per-object` returns one series per queue/connection/channel (huge payloads at scale; avoid). `prometheus.return_per_object_metrics = true` makes `/metrics` behave per-object (not recommended at scale). `/metrics/detailed` takes query params `family` (e.g. `queue_coarse_metrics`, `node_metrics`), `vhost`, `queue` (regex) for selective scrape; docs claim up to 60x more efficient than per-object for targeted queries. `prometheus.authentication.enabled = true` turns on auth. Official Grafana dashboards: RabbitMQ-Overview, Erlang-Distribution, RabbitMQ-Raft. Recommended scrape interval 30s (30-60s range); 5s only for dev.
- Source: https://www.rabbitmq.com/docs/prometheus ; https://www.rabbitmq.com/docs/monitoring
- Confidence: high
- Accessed: 2026-10-07

### Metric names
Confirmed in the official metrics.md: `rabbitmq_queue_messages_ready`, `rabbitmq_queue_messages_unacked`, `rabbitmq_queue_messages_published_total`, `rabbitmq_global_messages_received_total`, `rabbitmq_global_messages_confirmed_total`, `rabbitmq_global_messages_delivered_total`, `rabbitmq_global_messages_redelivered_total`, `rabbitmq_global_messages_acknowledged_total`, `rabbitmq_process_open_fds`, `rabbitmq_process_max_fds`, `rabbitmq_process_resident_memory_bytes`, `rabbitmq_resident_memory_limit_bytes`, `rabbitmq_disk_space_available_bytes`, `rabbitmq_connections`, `rabbitmq_channels`, `rabbitmq_queues`, `rabbitmq_identity_info`, Raft: `rabbitmq_raft_commit_index`, `rabbitmq_raft_last_written_index`, `rabbitmq_raft_term`; Erlang: `erlang_vm_memory_bytes_total` etc.
Seen only in third-party alert rules (consistent with plugin naming, not in the metrics.md excerpt retrieved): `rabbitmq_alarms_memory_used_watermark`, `rabbitmq_alarms_free_disk_space_watermark`, `rabbitmq_disk_space_available_limit_bytes`, `rabbitmq_queue_consumers`, `rabbitmq_queue_head_message_timestamp`, `rabbitmq_connections_opened_total`, `rabbitmq_connections_closed_total`, `rabbitmq_channel_messages_unroutable_returned_total`/`_dropped_total`, `rabbitmq_build_info`, `rabbitmq_partitions`, `rabbitmq_running`. The alarm gauge is 1 when alarm active. Note: aggregated /metrics sums `rabbitmq_queue_messages_ready` across queues; per-queue labels need per-object or /metrics/detailed (family queue_coarse_metrics, whose metrics are prefixed `rabbitmq_detailed_queue_*` - prefix not verified).
- Source: https://github.com/rabbitmq/rabbitmq-server/blob/main/deps/rabbitmq_prometheus/metrics.md ; https://samber.github.io/awesome-prometheus-alerts/rules/message-brokers/rabbitmq/
- Confidence: high for first list, medium for second
- Accessed: 2026-10-07

### Health checks and probes
Docs ladder: (1) `rabbitmq-diagnostics ping` (runtime up; near-zero false positives); (2) `status`; (3) `check_running` + `check_local_alarms`; (4) `check_port_connectivity` (TCP to all enabled listeners); (5) `check_virtual_hosts`. CLI checks join Erlang distribution (costly) and assume a fully booted, rejoined node, so docs advise against them as liveness probes. Docs state the Operator uses a TCP check on the AMQP port as readinessProbe and defines no livenessProbe. `rabbitmq-diagnostics node_health_check` is a deprecated no-op. Cluster Operator doc says for RabbitMQ 4.2.4+ deployments use an HTTP startup probe on `/api/health/checks/reached-target-cluster-size` (older versions use legacy probe config via annotations) - exact operator version/mechanics not fully verified. Monitor FD usage of beam.smp vs limit.
- Source: https://www.rabbitmq.com/docs/monitoring ; https://www.rabbitmq.com/kubernetes/operator/using-operator
- Confidence: high (ladder, readiness), medium (4.2.4 startup probe)
- Accessed: 2026-10-07

### Management plugin stats
Management plugin (port 15672 HTTP / 15671 HTTPS) collects stats by default. Docs describe disabling: `management_agent.disable_metrics_collector = true` (turn off collection) or `management.disable_stats = true` (disable aggregation, keep HTTP API). Prometheus is called the "recommended option" for long-term storage, alerting, charts. No evidence in fetched pages that collection is removed/disabled by default in 4.x.
- Source: https://www.rabbitmq.com/docs/management
- Confidence: medium
- Accessed: 2026-10-07

### AuthN/AuthZ
- guest: created on first boot (guest/guest, full perms on `/`); `loopback_users` defaults to include guest => loopback only; `loopback_users = none` allows remote (strongly discouraged). Checklist: delete guest.
- Permissions: per-vhost triple of regexes (configure/write/read); topic permissions on topic exchanges with variable expansion (username, vhost, client_id).
- OAuth2: plugin `rabbitmq_auth_backend_oauth2`; keys `auth_oauth2.resource_server_id`, `auth_oauth2.issuer`, `auth_oauth2.jwks_uri`, `additional_scopes_key`, scope pattern `<resource_server_id>.<permission>:<vhost>/<resource>` (e.g. `rabbitmq.read:*/*`, `rabbitmq.tag:administrator`), scope aliases; multiple resource servers `auth_oauth2.resource_servers.<id>` and multiple IdPs `auth_oauth2.oauth_providers.<id>` introduced in 3.13.0; management UI: `management.oauth_enabled`, `management.oauth_client_id`, `management.oauth_scopes`. Tokens need signature, `exp` (configurable), `aud` match (unless verify_aud=false). Docs page now versioned at 4.3.
- LDAP: plugin `rabbitmq_auth_backend_ldap`; `auth_backends.1 = ldap`; `auth_ldap.servers`, `.port` (389), `.user_dn_pattern`, `.dn_lookup_bind`; authz via `vhost_access_query`, `resource_access_query`, `topic_access_query`, `tag_queries`; TLS `auth_ldap.use_ssl`/`use_starttls`; pair with `rabbitmq_auth_backend_cache` (15-60 s TTL recommended).
- x509: plugin `rabbitmq_auth_mechanism_ssl`; `auth_mechanisms.1 = EXTERNAL` (can combine with PLAIN); client must opt in to EXTERNAL; password ignored. `ssl_cert_login_from` key not verified on page fetched.
- Source: https://www.rabbitmq.com/docs/access-control ; https://www.rabbitmq.com/docs/oauth2 ; https://www.rabbitmq.com/docs/ldap ; https://github.com/rabbitmq/rabbitmq-server/discussions/10595 (3.13 multi-IdP)
- Confidence: high
- Accessed: 2026-10-07

### Limits
```
rabbitmqctl set_vhost_limits -p <vhost> '{"max-connections": 256}'
rabbitmqctl set_vhost_limits -p <vhost> '{"max-queues": 1024}'
rabbitmqctl list_vhost_limits -p <vhost>
rabbitmqctl clear_vhost_limits -p <vhost> '{"max-connections": 256}'   # per docs example
rabbitmqctl set_user_limits <user> '{"max-connections": 10, "max-channels": 20}'
rabbitmqctl clear_user_limits <user> max-connections | all
```
vhost max-connections 0 blocks all connections; -1 = unlimited (in rabbitmq.conf default vhost limits via pattern). User max-channels is total across all of user's connections so should be >= max-connections.
- Source: https://www.rabbitmq.com/docs/vhosts ; https://www.rabbitmq.com/docs/user-limits
- Confidence: high (clear_vhost_limits syntax per docs snippet; medium)
- Accessed: 2026-10-07

### Deprecated features
Four phases: permitted by default -> denied by default -> disconnected -> removed. Config `deprecated_features.permit.<feature_name> = true|false` (false = test as if already removed). Detection: `rabbitmq-diagnostics list_deprecated_features`, UI Admin > Deprecated Features, `GET /api/deprecated-features/used`. Classic mirroring usage is detectable; global QoS detection uncertain.
- Source: https://www.rabbitmq.com/docs/deprecated-features
- Confidence: high (mechanism)
- Accessed: 2026-10-07

### Kubernetes operators
RabbitmqCluster: `apiVersion: rabbitmq.com/v1beta1`, `kind: RabbitmqCluster`, spec: `replicas` (odd numbers; even strongly discouraged), `persistence.{storageClassName,storage}`, `resources`, `rabbitmq.additionalConfig`, `rabbitmq.additionalPlugins`. Default-enabled plugins: Kubernetes peer discovery, Prometheus, management. Messaging Topology Operator CRDs (all `rabbitmq.com/v1beta1`): Queue, Exchange, Binding, User, Permission, TopicPermission, Policy, OperatorPolicy, Vhost, Shovel, Federation, SchemaReplication. It requires Cluster Operator >= 2.0.0; Secrets referenced must carry label `rabbitmq.com/topology-operator: "true"` (since v1.20.0). cert-manager prerequisite not confirmed by page.
- Source: https://www.rabbitmq.com/kubernetes/operator/using-operator ; https://www.rabbitmq.com/kubernetes/operator/using-topology-operator
- Confidence: high
- Accessed: 2026-10-07

### KEDA RabbitMQ scaler
Trigger type `rabbitmq`. `protocol`: auto (default), amqp, http. `mode`: `QueueLength` (messages in queue), `MessageRate` (publish rate), plus `DeliverGetRate`, `PublishedToDeliveredRatio`, `ExpectedQueueConsumptionTime`. All modes except QueueLength need `http` (management API) protocol; regex (`useRegex`, with `operation` sum/max/avg) and `excludeUnacknowledged` are HTTP-only. Fields: `host`/`hostFromEnv`, `queueName`, `vhostName`, `value`, `activationValue` (default 0), `unsafeSsl`; auth via TriggerAuthentication (username/password, tls ca/cert/key, OAuth2, Azure WI).
- Source: https://keda.sh/docs/latest/scalers/rabbitmq-queue/
- Confidence: high
- Accessed: 2026-10-07

### Production checklist
Min 4 cores/4 GiB per node, no colocation with other heavy services; FD limit min 50K, formula = 2 x p95 concurrent connections + number of queues, up to 500K; delete guest; TLS with peer verification; vhost per tenant/env; memory `vm_memory_high_watermark.relative` 0.4-0.7 (default 0.6 per page; docs elsewhere cite 0.4 historically), keep >=256 MiB free; disk low watermark >= memory threshold, overprovision disks for QQ/streams; durable storage for QQ/streams (transient storage forces full sync); 3-node (odd 3/5/7) clusters; NTP; long-lived connections, few channels, avoid basic.get polling, separate publisher/consumer connections; monitoring is mandatory.
- Source: https://www.rabbitmq.com/docs/production-checklist
- Confidence: high (default watermark value conflict below)
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Default memory watermark | production-checklist fetch: default 60% | third-party blog: default 40% | RabbitMQ default is 0.6 per my knowledge (4.x docs); 0.4 is the old (pre-3.x/older) default. Prefer 0.6; verify on /docs/memory before writing. |
| FD recommendation | user prompt: 65536+ | docs: min 50K, up to 500K | use docs figures. |

## Could not verify
- Quorum queue member-count metric name — queries tried: metrics.md fetch x2 — recommendation: drop specific name; use `rabbitmq_raft_*` and `rabbitmqctl`/HTTP API for members, or hedge.
- Official presence of `rabbitmq_alarms_*_watermark` in metrics.md — queries tried: metrics.md, web search — recommendation: write with hedging (widely used; confirm).
- Status of `management_metrics_collection` deprecated feature in 4.x and list of 4.x deprecated features — queries tried: deprecated-features page — recommendation: hedge or drop.
- `/metrics/detailed` family metric prefix `rabbitmq_detailed_*` — recommendation: hedge.
- Exact Operator version where HTTP startup probe appears (page says RabbitMQ 4.2.4+) — recommendation: hedge.
- `ssl_cert_login_from` and cert-manager requirement — recommendation: hedge.

## Implications for the documentation
- Use FD guidance 50K min / up to 500K with formula, not "65536+".
- KEDA has five modes, not two; only QueueLength works over AMQP; others require management HTTP API (so management plugin must be enabled and reachable).
- Operator readiness is TCP on AMQP, no liveness probe; do not advise `rabbitmq-diagnostics` in liveness probes.
- Multi-IdP OAuth2 dates from 3.13.0 (not 4.x).
- Do not present `management_metrics_collection` as a verified 4.x key; use the documented `management_agent.disable_metrics_collector` / `management.disable_stats`.
