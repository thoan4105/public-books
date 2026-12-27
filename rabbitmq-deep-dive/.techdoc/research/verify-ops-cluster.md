---
topic: verify-ops-cluster
chapters: [7, 8, 9]
date: 2026-10-08
---

# Research: verification pass (ops/cluster), RabbitMQ 4.3.x docs

## Questions to answer
- [x] 1 Prometheus — verified (60x; prefix rabbitmq_detailed_; return_per_object_metrics default false; queue_coarse_metrics). Scrape interval: doc-internal conflict (see conflicts).
- [x] 2 metrics.md names — verified all.
- [x] 3 node_health_check — verified (deprecated, no-op).
- [~] 4 K8s — v1beta1 verified; default plugins verified; persistence warning only partly; Topology >= 2.0.0 NOT verified (docs say 1.7.0+).
- [x] 5 oauth2/ldap/access-control/deprecated-features — verified (oauth2 format verified with `:` before vhost and `/` before resource).
- [~] 6 upgrade — path table verified; khepri_db-before-4.3 recommendation unverified; stable flag in 4.2 unverified.
- [~] 7 quorum — default interval verified 3600000; "3.13 introduced" unverified/likely false; truncation wording nuanced; rebalance verified.
- [x] 8 clustering latency — verified.
- [~] 9 Warm Standby — exists (Tanzu docs), docs.vmware.com URLs redirect to techdocs.broadcom.com.
- [x] 10 federation/shovel — verified.
- [ ] 11 list_queues items — unverified for node/leader/members.
- [~] 12 — 256 MiB verified; blocking/blocked verified (alarms); TCP buffers "dominate" NOT verified.
- [ ] 13 credit flow old vs new defaults — blog gives only 200/50; old default not stated.
- [x] 14 policies — verified.
- [x] 15 quorum-critical + drain — verified.

## Findings
### 1. docs/prometheus
- /metrics/detailed: "in some environments up to 60 times more efficient" than /metrics/per-object when only specific metric families are requested. VERIFIED.
- Prometheus page: production minimum scrape interval 15s and collect_statistics_interval 10000 ms.
- Grafana dashboards named: RabbitMQ overview, runtime memory allocators, inter-node communication (Erlang distribution), Raft metrics (page wording; exact dashboard titles not extracted). Partly verified.
- `prometheus.return_per_object_metrics` default false. VERIFIED.
- /metrics/detailed uses prefix `rabbitmq_detailed_`. VERIFIED. Family `queue_coarse_metrics` VERIFIED.
- Source: https://www.rabbitmq.com/docs/prometheus ; Confidence: high ; Accessed: 2026-10-08

### 2. metrics.md
- Verified exact: `rabbitmq_process_resident_memory_bytes`, `rabbitmq_queues`, `rabbitmq_raft_term` (NOT _total), `rabbitmq_global_messages_unroutable_dropped_total`, `rabbitmq_global_messages_unroutable_returned_total`, `rabbitmq_channel_messages_unroutable_dropped_total`, `rabbitmq_channel_messages_unroutable_returned_total`, `rabbitmq_global_messages_dead_lettered_{confirmed,delivery_limit,expired,maxlen,rejected}_total`.
- Source: https://github.com/rabbitmq/rabbitmq-server/blob/main/deps/rabbitmq_prometheus/metrics.md ; Confidence: medium-high (via page summarizer) ; Accessed: 2026-10-08

### 3. node_health_check
- Page says do not use; long deprecated, no-op in modern versions; will be removed. VERIFIED. Also: recommended production collection interval 30s (30-60s range), 5s acceptable for dev, not lower.
- Source: https://www.rabbitmq.com/docs/monitoring ; Confidence: high ; Accessed: 2026-10-08

### 4. Kubernetes operator
- apiVersion `rabbitmq.com/v1beta1`; default plugins rabbitmq_peer_discovery_k8s, rabbitmq_prometheus, rabbitmq_management. VERIFIED.
- Storage: page notes setting persistent storage capacity to 0 disables persistence (for CI/test). An explicit "quorum/streams" warning was NOT found on the page; do not attribute it.
- Topology Operator: install page says it needs Cluster Operator "1.7.0+"; a search snippet claimed 2.0.0. UNVERIFIED for 2.0.0. GitHub README says only "tested with latest Cluster Operator".
- Cluster Operator README: Kubernetes 1.31+, default RabbitMQ 4.3.4, cert-manager required for Cluster Operator 2.20+.
- Sources: https://www.rabbitmq.com/kubernetes/operator/using-operator ; https://www.rabbitmq.com/kubernetes/operator/install-topology-operator ; https://github.com/rabbitmq/cluster-operator ; Confidence: medium ; Accessed: 2026-10-08
- Note: /docs/kubernetes/operator/... paths return 404; real path is /kubernetes/operator/...

### 5. Auth
- OAuth2 scope: `<resource_server_id>.<permission>:<vhost_pattern>/<name_pattern>[/<routing_key_pattern>]`, e.g. `rabbitmq.read:*/*`. VERIFIED. https://www.rabbitmq.com/docs/oauth2
- LDAP page recommends combining with `rabbitmq_auth_backend_cache`. VERIFIED. https://www.rabbitmq.com/docs/ldap
- Variable expansion: `{username}`, `{vhost}`, `{client_id}` (client_id MQTT only). VERIFIED. https://www.rabbitmq.com/docs/access-control
- `GET /api/deprecated-features/used` VERIFIED. https://www.rabbitmq.com/docs/deprecated-features
- Confidence: high ; Accessed: 2026-10-08

### 6. Upgrade
- Table: 3.13->4.0, 4.1, 4.2; 4.0->4.1, 4.2; 4.1->4.2; 4.2->4.3. 3.13.x must go to 4.2.x first, then 4.3.x. VERIFIED. 3.13 with Khepri enabled cannot be upgraded to 4.x (blue-green instead).
- Recommendation to enable khepri_db before 4.3: NOT found on upgrade page. UNVERIFIED.
- Feature flags page: khepri_db listed with 4.0 as introduced version; summarizer described it as stable, but "stable in 4.2" and "required" wording not confirmed.
- Source: https://www.rabbitmq.com/docs/upgrade ; https://www.rabbitmq.com/docs/feature-flags ; Confidence: high (table), low (khepri) ; Accessed: 2026-10-08

### 7. Quorum queues
- CMR config: `quorum_queue.continuous_membership_reconciliation.{enabled (default false), interval (default 3600000 ms = 60 min), target_group_size, auto_remove (default false)}`. VERIFIED on 4.3 page.
- "Introduced in 3.13": NOT verified. Evidence: a 4.0.3 bug-fix note mentions CMR (issue #12578), so exists by 4.0; a search snippet attributing it to 3.13 was unreliable. Likely 4.0. Hedge.
- Truncation: 4.3 page says previously a single unacked message could block log truncation (unbounded disk growth); newer compaction lets space be reclaimed anyway, though a low delivery-ack timeout is still recommended. So the old claim is outdated for 4.3.
- `rabbitmq-queues rebalance quorum` VERIFIED.
- Source: https://www.rabbitmq.com/docs/quorum-queues ; https://github.com/rabbitmq/rabbitmq-server/discussions/12340 (snippet) ; Confidence: medium ; Accessed: 2026-10-08

### 8. Clustering latency
- 10-100 ms: "viable" across DCs/regions (monitor for unnecessary leader elections); >100 ms: not recommended, use Shovel/Federation. VERIFIED. Also: stability/p99 matter more than average.
- Source: https://www.rabbitmq.com/docs/clustering ; Confidence: high ; Accessed: 2026-10-08

### 9. Warm Standby Replication
- Exists as a VMware/Tanzu RabbitMQ feature (replicates schema and messages from upstream to downstream cluster; promote_warm_standby command). Original docs.vmware.com URLs redirect to techdocs.broadcom.com; final URL not fetched. Search-listed: https://docs.vmware.com/en/VMware-Tanzu-RabbitMQ-for-Kubernetes/3.13/tanzu-rabbitmq-kubernetes/standby-replication.html ; https://www.rabbitmq.com/tanzu
- Confidence: medium ; Accessed: 2026-10-08

### 10. Federation / Shovel
- Federation: brokers may run different RabbitMQ and Erlang versions and be in different admin domains; links are opened by the downstream to upstream like a client (downstream initiates). VERIFIED. https://www.rabbitmq.com/docs/federation
- Shovel ack-mode: on-confirm (default), on-publish, no-ack. VERIFIED. https://www.rabbitmq.com/docs/shovel-dynamic
- `rabbitmqctl shovel_status` VERIFIED. https://www.rabbitmq.com/docs/shovel
- Confidence: high.

### 11. list_queues
- Man-page fetch returned a list that included mirror_pids (old) and lacked node/leader/members; summarizer output looks stale/incomplete. UNVERIFIED; recommend `rabbitmqctl help list_queues` check on a 4.3 node. `type` appears valid.
- Source: https://www.rabbitmq.com/docs/man/rabbitmqctl.8 ; Confidence: low

### 12. Memory/networking/alarms
- production-checklist: nodes should have at least 256 MiB memory available at all times; above 0.7 watermark leave OS >= 30%. VERIFIED (wording is "available", not strictly "free for OS"). https://www.rabbitmq.com/docs/production-checklist
- alarms page: connections show as `blocking` (have not published, can continue) or `blocked` (published and paused). VERIFIED. https://www.rabbitmq.com/docs/alarms
- networking page: larger TCP buffers increase RAM per connection; "dominate" NOT verified. https://www.rabbitmq.com/docs/networking

### 13. Credit flow blog
- Blog states defaults 200 initial / 50 more-credit-after (and 2000/500 for message store). It does not state old vs new. UNVERIFIED for "new defaults". Source: https://www.rabbitmq.com/blog/2015/10/06/new-credit-flow-settings-on-rabbitmq-3-5-5 . Note the 3.5.5 change was the settings becoming configurable.

### 14. Policies
- "At most one policy matches a queue or exchange" (highest priority wins). VERIFIED.
- Operator policy keys: delivery-limit, expires, max-in-memory-bytes, max-in-memory-length, max-length, max-length-bytes, message-ttl, overflow, queue-version, target-group-size. dead-letter-exchange NOT allowed.
- Source: https://www.rabbitmq.com/docs/policies ; Confidence: medium-high

### 15. Upgrade commands
- `rabbitmq-diagnostics check_if_node_is_quorum_critical` VERIFIED on upgrade page (also listed in rabbitmq-diagnostics man page, delegating to rabbitmq-queues man). Not on quorum-queues page. `rabbitmq-upgrade drain` VERIFIED.
- Source: https://www.rabbitmq.com/docs/upgrade ; https://www.rabbitmq.com/docs/man/rabbitmq-diagnostics.8

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Scrape interval | monitoring: 30s recommended (30-60s), 5s dev | prometheus: minimum 15s + collect_statistics_interval 10000 | Present both |
| Topology Op needs Cluster Op | install page: 1.7.0+ | search snippet: 2.0.0 | 2.0.0 unconfirmed |
| CMR introduced | search snippet: 3.13 | 4.0.3 bug-fix note | unresolved |

## Could not verify
- Topology Operator >= Cluster Operator 2.0.0 - queries: install-topology-operator, GitHub READMEs - drop or write 1.7.0 per docs page with hedging.
- khepri_db recommended before 4.3 and stable status in 4.2 - upgrade, feature-flags pages - hedge.
- CMR introduced in 3.13 - hedge ("4.0 or earlier").
- list_queues node/leader/members items - verify on a live node.
- Credit flow old default - drop.
- TCP buffers dominate per-connection memory - soften.
- K8s warning re quorum/streams non-persistent storage - not on page; drop attribution.
- Broadcom techdocs final URL for Warm Standby.

## Implications for the documentation
- Use rabbitmq_raft_term (no _total).
- Quorum-queue docs: unacked message blocking truncation is a pre-4.3 behaviour; do not state it as current.
- Drop "CMR introduced in 3.13" and "Topology Operator needs Cluster Operator 2.0.0".
- Operator policy dead-letter-exchange claim is confirmed false (not allowed).
