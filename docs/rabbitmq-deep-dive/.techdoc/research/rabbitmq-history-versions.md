---
topic: rabbitmq-history-versions
chapters: [1, 8]
date: 2026-10-07
---

# Research: RabbitMQ history, licensing, versions, process model; AMQP 1.0 standardization

## Questions to answer
- [x] Q1 Origin and ownership — Started 2007 (Rabbit Technologies, a JV of LShift and CohesiveFT); SpringSource/VMware acquired it April 2010; Pivotal 2013 (May); VMware again Dec 2019; Broadcom is now listed as developer (Broadcom acquired VMware, closed Nov 2023; that year is NOT verified here).
- [x] Q2 Licence — MPL 2.0 for server and tier-1 plugins; migrated from MPL 1.1 in 2020 (green light 9 Jun 2020, milestone 3.8.6). First exact release unconfirmed.
- [x] Q3 Latest GA — 4.3.6 (16 Sep 2026) in series 4.3 (4.3.0 on 23 Apr 2026). Series table below. Community patches go only to the newest series.
- [x] Q4 Process model wording — memory-use doc: "Every queue is backed by an Erlang process. If a queue is replicated, each replica is a separate Erlang process"; quorum-queues doc: each quorum queue is its own Raft group (leader plus followers) implemented with the Ra library.
- [~] Q5 Smart/dumb phrase — widely used in comparisons; original coiner NOT found. Do not attribute.
- [x] Q6 AMQP 1.0 — OASIS Standard 31 Oct 2012; ISO/IEC 19464:2014 (approved April 2014). 0-9-1 and 1.0 are different protocols.
- [x] Q7 Upgrade — all stable feature flags must be enabled before upgrade; minor skipping is limited to the documented path table (see below).
- [x] Q8 Headline changes per 4.x — see Findings.

## Findings
### Origin and ownership chain
Per Wikipedia: first emerged 2007, developed by Rabbit Technologies Ltd (JV of LShift and CohesiveFT). April 2010 acquired by SpringSource (a VMware division); May 2013 moved to Pivotal Software; December 2019 VMware completed its purchase of Pivotal, so RabbitMQ returned to VMware; Broadcom is now the listed developer. Secondary source; the 2007 year and the Broadcom acquisition year deserve a primary check before they go in print.
- Source: https://en.wikipedia.org/wiki/RabbitMQ
- Confidence: medium
- Accessed: 2026-10-07

### Licence
Server and tier-1 plugins are under MPL 2.0; the earlier licence was MPL 1.1. GitHub umbrella issue #2372 records the go-ahead on 9 Jun 2020 and milestone 3.8.6; a Google Groups announcement says it was expected after 3.8.5. Which exact release shipped it was not confirmed. The Ra library has its own LICENSE in its repo (not read).
- Source: https://github.com/rabbitmq/rabbitmq-server/issues/2372 ; https://github.com/rabbitmq/rabbitmq-server/blob/main/LICENSE ; https://groups.google.com/g/rabbitmq-users/c/Ex8a2vHTw7I
- Confidence: medium
- Accessed: 2026-10-07

### Release series table (as of 2026-10-07)
| Series | First release | Latest patch (date) | Community support ends | Extended (commercial) ends |
|---|---|---|---|---|
| 4.3 | 23 Apr 2026 | 4.3.6 (16 Sep 2026) | 30 Nov 2026 | 30 Apr 2028 |
| 4.2 | 28 Oct 2025 | 4.2.10 (17 Aug 2026) | 31 Jul 2026 | 30 Jun 2030 |
| 4.1 | 15 Apr 2025 | 4.1.8 (22 Jan 2026) | 31 Jan 2026 | 30 Apr 2027 |
| 4.0 | 18 Sep 2024 | 4.0.9 (14 Apr 2025) | 30 Apr 2025 | 30 Sep 2026 |
| 3.13 | 22 Feb 2024 | 3.13.7 (26 Aug 2024) | 30 Sep 2024 | 31 Dec 2029 |

Pinned latest GA: RabbitMQ 4.3.x, latest patch 4.3.6. The WebFetch summary was model-generated, so re-verify the dates manually if they are quoted. Policy: since the 31 May 2024 announcement, community patches go only to the latest release series; older series get patches only under a commercial licence. Note 4.3's community window ends 30 Nov 2026, so a 4.4 may arrive soon; the doc set should say "as of Oct 2026".
- Source: https://www.rabbitmq.com/release-information ; https://www.rabbitmq.com/blog/2024/05/31/new-community-support-policy
- Confidence: medium-high (table); high (policy)
- Accessed: 2026-10-07

### Process model wording
memory-use doc: every queue is backed by one Erlang process, and each replica of a replicated queue is a separate process on a different node. This is why per-queue ordering and fair scheduling work. The classic-queues doc does not state the process-per-queue idea explicitly, so cite memory-use. Quorum queues doc: "durable, replicated queue based on the Raft consensus algorithm"; each quorum queue is its own Raft group with one leader and zero or more followers; publisher confirms are issued after replication to a quorum; implemented by the Ra library.
- Source: https://www.rabbitmq.com/docs/memory-use ; https://www.rabbitmq.com/docs/quorum-queues
- Confidence: high
- Accessed: 2026-10-07

### Smart broker / dumb consumer
Many vendor and blog comparisons describe RabbitMQ as "smart broker, dumb consumer" and Kafka as "dumb broker, smart consumer". Searches did not find the original coiner. Jakub Korab's book "Understanding Message Brokers" (O'Reilly 2017) covers the topic, but nothing found attributes the phrase to him. Recommendation: describe it as a common industry shorthand with no attribution.
- Source: https://www.oreilly.com/library/view/understanding-message-brokers/9781492049296/titlepage01.html (book exists only; not an attribution)
- Confidence: low (origin)
- Accessed: 2026-10-07

### AMQP 1.0 standardization
OASIS members approved AMQP 1.0 as an OASIS Standard on 31 Oct 2012 (spec finalised 29 Oct 2012). It was approved as ISO/IEC 19464 in April 2014 (published as ISO/IEC 19464:2014). AMQP 1.0 is a different protocol from 0-9-1: it is a peer-to-peer wire and transport protocol that does not define exchanges, queues or bindings, whereas 0-9-1 defines that model (foundational knowledge; the "different protocols" point is not sourced to a page here). Before 4.0, RabbitMQ supported 1.0 through a plugin; 4.0 made it native.
- Source: https://www.oasis-open.org/news/pr/amqp-1-0-approval/ ; https://www.oasis-open.org/standard/amqp/ ; https://www.normservis.cz/download/view/iec/info_isoiec19464%7Bed1.0%7Den.pdf
- Confidence: high
- Accessed: 2026-10-07

### Upgrade path 3.13 to 4.x
The upgrade doc says all stable feature flags must be enabled before upgrading, or the upgrade may fail. Allowed paths (table): 3.13.x to 4.0, 4.1 or 4.2; 4.0.x to 4.1 or 4.2; 4.1.x to 4.2; 4.2.x to 4.3. 4.3.x is reachable only from 4.2.x, so 3.13 users must go 3.13 to 4.2 to 4.3. So some skipping is allowed (3.13 to 4.2 skips 4.0 and 4.1), but not to 4.3. 3.13 with Khepri enabled cannot be upgraded to 4.x; use blue-green migration. Before 4.3, enabling `khepri_db` is recommended to avoid metadata migration at boot.
- Source: https://www.rabbitmq.com/docs/upgrade ; https://www.rabbitmq.com/blog/2026/04/23/rabbitmq-4.3-release
- Confidence: medium-high (the fetch tool wrongly summarised this as "no skipping"; the table itself shows skipping)
- Accessed: 2026-10-07

### Headline changes per 4.x release
- 4.0 (18 Sep 2024): AMQP 1.0 native and always on (plugin becomes a no-op), reported more than 2x peak throughput versus 3.13; classic queue mirroring removed after 3 years of deprecation (classic queues are now non-replicated); quorum queues gain priorities (per the third-party/Tanzu summary); AMQP 1.0 clients can manage topology. Khepri is experimental/preview in 4.0 (not confirmed in a primary fetch).
  Source: https://www.rabbitmq.com/blog/2024/08/05/native-amqp ; https://blogs.vmware.com/tanzu/introducing-vmware-tanzu-rabbitmq-4-0/ ; https://www.rabbitmq.com/blog/2024/08/28/quorum-queues-in-4.0
- 4.1 (15 Apr 2025): quorum queue log reads offloaded to channels (better consumer throughput); AMQP 1.0 filter expressions (properties and application-properties filters) for streams; some required feature flags auto-enabled on boot; rabbitmqadmin v2.
  Source: https://www.rabbitmq.com/blog/2025/04/15/rabbitmq-4.1.0-is-released ; https://www.rabbitmq.com/blog/2025/04/08/4.1-performance-improvements
- 4.2 (28 Oct 2025): Khepri feature flag now stable and Khepri the default metadata store for new clusters; scheduled/delayed messages; Federation and Shovel over AMQP 1.0; SQL message selectors for streams; message interceptors; Streams browser. The official 4.2 post URL was not found; this comes from search results (CloudAMQP, Tanzu).
  Source: https://blogs.vmware.com/tanzu/introducing-vmware-tanzu-rabbitmq-4-2/ ; https://www.cloudamqp.com/blog/cloudamqp-announcing-rabbitmq-version-4-2.html
- 4.3 (23 Apr 2026): Khepri the only supported metadata store (Mnesia removed); quorum queue 32 strict priority levels, delayed retries, queue-level consumer timeouts, about 50% less memory for messages up to 32 KiB; AMQP 1.0 rejection reasons and consumer-activity flow properties; minimum Erlang 27 is mentioned for 4.2.9 and later by an unreliable summary.
  Source: https://www.rabbitmq.com/blog/2026/04/23/rabbitmq-4.3-release
- Confidence: high for 4.0 mirroring/AMQP, 4.1, 4.3; medium for 4.2
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| 4.2.0 release date | release-information: 28 Oct 2025 | search snippet (versionlog): 27 Oct 2025 | Use the official page (28 Oct), or say "late Oct 2025" |
| Skipping minor versions | upgrade doc: table lists 3.13 to 4.2 | the tool summary said "not permitted" | Read the table; skipping is allowed only along the listed paths |
| GitHub releases page | WebFetch gave 4.3.x with 2024 dates | release-information gives 2026 dates | The GitHub fetch summary was unreliable; discard it |

## Could not verify
- Year Broadcom completed the VMware acquisition (Nov 2023, from general knowledge) — not searched — write with hedging or check.
- First release shipped under MPL 2.0 — queries: "RabbitMQ server license MPL 2.0", issue #2372 — write "from 2020 (3.8.x)".
- Origin of "smart broker / dumb consumer" — queries tried: two — drop attribution.
- Official 4.2 release blog post and 4.0 what's-new page (404) — write with hedging, cite Tanzu/CloudAMQP or the release notes on GitHub.
- Erlang minimum for 4.3 — unreliable summary; check https://www.rabbitmq.com/docs/which-erlang.

## Implications for the documentation
- The pinned latest is 4.3.x, not 4.2 or earlier; Mnesia is gone, so every chapter must assume Khepri as the metadata store. Mirrored queues were removed in 4.0, so do not teach them except as history.
- Upgrade from 3.13 requires hopping through 4.2 to reach 4.3, with all stable feature flags enabled.
- Community support covers only the newest series (4.3 until 30 Nov 2026), so state "as of 2026-10" and expect 4.4.
- Use the memory-use page for the "queue = Erlang process" claim, not the classic-queues page.
