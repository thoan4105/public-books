---
topic: flow-control-clustering
chapters: [7, 8]
date: 2026-10-07
---

# Research: RabbitMQ flow control, alarms, clustering, Khepri, partitions, federation/shovel (4.x)

## Questions to answer
- [x] Q1 credit flow — chain reader -> channel -> queue process (-> msg store in older versions); each stage grants credit upstream; a blocked downstream withholds credit so the reader stops; connection shows `flow`.
- [x] Q2 watermark — default relative 0.6 (60% of RAM); absolute form supported; absolute strongly recommended in containers. No change found in 4.x.
- [x] Q3 disk_free_limit — default 50 MB; production: about equal to the memory watermark / installed RAM.
- [x] Q4 alarms cluster-wide — yes, one node's alarm blocks publishing connections on all nodes; `connection.blocked` notification to capable clients.
- [x] Q5 max_message_size — default 16777216 (16 MiB); max 536870912 (512 MiB).
- [x] Q6 raft.wal_max_size_bytes — default 512 MiB (per quorum-queues doc; exact key name not re-checked on the page).
- [ ] Q7 per-connection / per-queue memory figures — no official numeric figure found.
- [x] Q8 Khepri — experimental 3.13, supported 4.0, default for new clusters 4.2, ONLY metadata store in 4.3 (Mnesia removed).
- [x] Q9 partition handling — in 4.3+ the keys are accepted but have no effect; strategies removed. Relevant only for <=4.2 with Mnesia.
- [x] Q10 peer discovery — classic config, DNS (built in); AWS, Kubernetes, Consul, etcd (plugins). All supported in 4.3.
- [x] Q11 cluster size — odd: 1, 3, 5, 7; 2-node strongly discouraged; QQ not recommended on >7 nodes.
- [x] Q12 QQ membership — `rabbitmq-queues add_member/delete_member/grow/shrink`; CMR keys exist, default disabled.
- [x] Q13 federation/shovel — both active in 4.3; Shovel has AMQP 0.9.1, AMQP 1.0 and new "local" protocol (4.2).
- [x] Q14 upgrades — rolling preferred; blue-green alternative; enable all stable feature flags first; 4.3 reachable only from 4.2.
- [x] Q15 WAN — >100 ms or visible packet loss: not recommended for clustering; use Shovel/Federation.

## Findings

### Credit-based flow control
Flow control is automatic back pressure. Erlang processes on the publish path (reader -> channel -> queue process -> message store in older docs) each give the upstream sender a limited credit; the sender can send only while it has credit, and the receiver returns more after it has processed some messages. If a downstream process is slow, it withholds credit, the stall propagates up, and finally the connection's reader is blocked, which throttles the publisher via TCP. A connection flickering between blocked/unblocked several times per second is reported in state `flow`; to the client it looks like lower network bandwidth. The 2015 blog gives defaults `credit_flow_default_credit = {200, 50}` (initial credit, more-credit-after) for 3.5.5; raising them reduces throttling but raises RAM use. These values may differ in 4.x (not verified). The flow-control doc page itself is brief and only says channels/queues/others can apply flow control that propagates back to publishers. The "Finding bottlenecks with RabbitMQ 3.3" 2014 URL I tried (blog/2014/04/14/finding-bottlenecks-in-rabbitmq-3-3) returned 404; a search suggests the right slug is ...finding-bottlenecks-with-rabbitmq-3-3 (not fetched). Production checklist: use separate connections for publishers and consumers so flow control on publishing does not affect consumers.
- Source: https://www.rabbitmq.com/docs/flow-control ; https://www.rabbitmq.com/blog/2015/10/06/new-credit-flow-settings-on-rabbitmq-3-5-5 ; https://www.rabbitmq.com/docs/production-checklist
- Confidence: high (concept) / medium (defaults in 4.x)
- Accessed: 2026-10-07

### Memory watermark
Default: `vm_memory_high_watermark.relative = 0.6`. Docs for 4.3 say a node uses about 60% of detected RAM by default; absolute form (`vm_memory_high_watermark.absolute`) is highly recommended in containers/Kubernetes. Production checklist: tune within 0.4 to 0.7, above 0.7 needs careful monitoring, keep at least 256 MiB free for the OS.
- Source: https://www.rabbitmq.com/docs/memory ; https://www.rabbitmq.com/docs/production-checklist
- Confidence: high
- Accessed: 2026-10-07

### Disk free limit
Default 50 MB, enough only for development. Recommended: about the same as the memory watermark (or installed RAM), e.g. `disk_free_limit.absolute = 4G` for 4 GB. Reason: under memory pressure even transient messages are paged to disk. Checked at least every 10 s, up to 10 times/s near the limit. Changeable at runtime with `rabbitmqctl set_disk_free_limit`.
- Source: https://www.rabbitmq.com/docs/disk-alarms ; https://www.rabbitmq.com/docs/production-checklist
- Confidence: high
- Accessed: 2026-10-07

### Alarms are cluster-wide
Memory and disk alarms are cluster-wide: if one node trips, all nodes block publishing connections (TCP reads paused); consume-only connections are not affected. Management shows `blocking` (not currently publishing) vs `blocked` (publisher paused). Clients that support the `connection.blocked`/`connection.unblocked` extension get notified. Publishes may eventually time out or fail, so use publisher confirms.
- Source: https://www.rabbitmq.com/docs/alarms
- Confidence: high
- Accessed: 2026-10-07

### max_message_size
Default 16777216 bytes (16 MiB), hard maximum 536870912 (512 MiB); larger messages cause a channel exception (4.3 config page).
- Source: https://www.rabbitmq.com/docs/configure
- Confidence: high
- Accessed: 2026-10-07

### Quorum queue WAL, membership
WAL size limit default 512 MiB; when reached the WAL is flushed to segment files per member and memory released. Continuous membership reconciliation (CMR) keys: `quorum_queue.continuous_membership_reconciliation.enabled` (default false), `.interval` (default 3,600,000 ms), `.trigger_interval` (default 10,000 ms), plus `consumer_disconnected_timeout` (60,000 ms). CLI: `rabbitmq-queues add_member`, `delete_member`, `grow`, `shrink`. Default QQ size 3; performance drops above 5 replicas; not recommended on more than 7 nodes. Note: 4.3 also halves memory for QQ messages up to 32 KiB (blog).
- Source: https://www.rabbitmq.com/docs/quorum-queues ; https://www.rabbitmq.com/blog/2026/04/23/rabbitmq-4.3-release
- Confidence: medium-high (key `raft.wal_max_size_bytes` itself not shown by the page summary; verify literal name)
- Accessed: 2026-10-07

### Memory per connection
No numeric per-connection/per-queue figures found in official docs. Known qualitative: TCP buffer size drives per-connection RAM; since 4.1 connections auto-adjust buffers by message rate/size so manual tuning matters much less. Doc examples: 192 KiB (196608) buffers for throughput, 32 KiB for high connection counts. FD limit guidance: connections x 1.5.
- Source: https://www.rabbitmq.com/docs/networking
- Confidence: medium
- Accessed: 2026-10-07

### Khepri / Mnesia timeline
Experimental in 3.13; fully supported from 4.0; default for new clusters in 4.2; in 4.3 (released 2026-04-23) Khepri is the only supported metadata store and Mnesia is removed. The metadata-store page still says "Mnesia support will be removed in a future version" (stale wording vs 4.3 blog). Khepri is Raft-based, with a replica on every cluster node; majority of nodes must be online for availability. Recommended: enable `khepri_db` feature flag before upgrading to 4.3, otherwise the node migrates Mnesia->Khepri at boot.
- Source: https://www.rabbitmq.com/docs/metadata-store ; https://www.rabbitmq.com/blog/2026/04/23/rabbitmq-4.3-release ; https://rabbitmq.substack.com/p/khepri-will-become-the-only-supported
- Confidence: high
- Accessed: 2026-10-07

### Partition handling
Partitions doc (4.3): `cluster_partition_handling` and `cluster_partition_handling.pause_if_all_down.*` are accepted for backward compatibility but have no effect; modes ignore/pause_minority/autoheal no longer exist; Raft majority rules apply. For 4.0-4.2 on Mnesia, the modes still applied; with Khepri enabled they are not the mechanism for metadata (minority side of Raft cannot make metadata changes). Details of 4.0-4.2 behaviour with Khepri not verified here.
- Source: https://www.rabbitmq.com/docs/partitions
- Confidence: high (4.3) / low (4.0-4.2 interplay)
- Accessed: 2026-10-07

### Peer discovery
Built in: classic config file, DNS (A/AAAA). Plugins: AWS (EC2 tags / autoscaling), Kubernetes, Consul, etcd (v3 API). All "actively supported" in 4.3; plugin backends need to be enabled offline before first start.
- Source: https://www.rabbitmq.com/docs/cluster-formation
- Confidence: high
- Accessed: 2026-10-07

### Cluster size and WAN
Odd numbers 1, 3, 5, 7 highly recommended; 2-node clusters highly discouraged (no majority); 4 or 6 nodes offer the same fault tolerance as 3 or 5. For multi-DC, use at least 3 sites. Latency: 10-100 ms viable with care; above 100 ms or any visible packet loss "not recommended for clustering" - use Shovel or Federation instead.
- Source: https://www.rabbitmq.com/docs/clustering ; https://www.rabbitmq.com/docs/production-checklist
- Confidence: high
- Accessed: 2026-10-07

### Federation and Shovel
Federation (exchange and queue): async, assumes links fail, designed for WAN, loosely coupled across DCs/versions/admin domains, no O(n^2) links; set up via upstreams (runtime parameters) + policies. Federated queues pull from upstream only when local consumers have capacity/no remote consumers. Shovel: unidirectional message pump, protocols AMQP 0.9.1, AMQP 1.0 and "local" (new in 4.2); uses consumer acks and publisher confirms; at-least-once; rejected messages requeued for 0.9.1 and local shovels; dynamic (runtime parameters) vs static (advanced.config). Shovel moves messages unconditionally, unlike queue federation. Ack mode names (on-confirm, on-publish, no-ack) not re-verified on page in this run - well known from docs but not fetched.
- Source: https://www.rabbitmq.com/docs/federation ; https://www.rabbitmq.com/docs/shovel
- Confidence: high (summary) / medium (ack modes)
- Accessed: 2026-10-07

### Upgrades
Rolling upgrade preferred; blue-green when rolling is not feasible (can abort and revert). Grow-then-shrink discouraged for whole-cluster upgrades. Before upgrade: all stable feature flags enabled, no alarms, backup data dirs, keep quorum (3 nodes: at least 2 up). 4.3.x reachable only from 4.2.x (3.13 must go to 4.2 first). 3.13 with Khepri enabled cannot be upgraded to 4.x - blue-green required. Clients should have connection recovery and topology recovery.
- Source: https://www.rabbitmq.com/docs/upgrade
- Confidence: high
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Mnesia status | metadata-store page: "will be removed in a future version" | 4.3 blog / partitions page: already removed in 4.3 | Docs page wording stale; treat 4.3 as removed |
| credit_flow defaults | 2015 blog: {200,50} | other memory recalls {400,200} | Unverified for 4.x; hedge |

## Could not verify
- Per-connection / per-queue memory in bytes - queries tried: networking page, memory page - recommendation: drop numbers or hedge as "measure yourself".
- Current credit_flow_default_credit in 4.x - recommendation: write with hedging.
- Literal key name `raft.wal_max_size_bytes` on page and 4.x default - recommendation: write 512 MiB with hedging.
- Shovel ack modes (on-confirm etc.) and AMQP 1.0 shovel behavior changes beyond "local" protocol - recommendation: hedge.
- Behaviour of cluster_partition_handling for 4.0-4.2 with khepri_db enabled - recommendation: hedge.

## Implications for the documentation
- Big outline change: as of 4.3 (April 2026) Mnesia and the ignore/pause_minority/autoheal strategies are gone. The partitions section must be framed as: historical (<=4.2) vs current (Raft majority only). Do not teach autoheal as current.
- Upgrade path chapter: 3.13 -> 4.2 -> 4.3 only, enable khepri_db before 4.3; 3.13+Khepri needs blue-green.
- Cluster-size guidance should be tied to Raft quorum (3/5/7) and QQ replica limits.
