---
topic: aggregates-sagas
chapters: [4, 9]
date: 2026-10-08
---

# Research: Aggregates, sagas, process managers, workflow engines

## Questions to answer
- [x] Q1 Vernon Effective Aggregate Design — 3 parts, 2011, dddcommunity.org PDFs; four rules confirmed by name (exact wording only via secondary snippets); "Reasons to Break the Rules" exists (four reasons), list from memory, unverified
- [x] Q2 Helland — CIDR 2007 paper + ACM Queue 2016 abridged/updated version; entity = unit of serializability/atomicity; activities = inter-entity workflows
- [x] Q3 Reservation pattern — no single canonical authoritative source found; best: Axon "Set Based Consistency Validation" (2020) and Dudycz; Try-Confirm/Cancel is a related but different, distinct pattern
- [x] Q4 Sagas — Garcia-Molina & Salem, SIGMOD 1987, pp. 249-259, DOI 10.1145/38713.38742
- [x] Q5 Richardson countermeasures — confirmed via Microsoft Azure Architecture Center (same taxonomy); microservices.io only points to book ch. 4 §4.3
- [x] Q6 Process Manager URL — https://www.enterpriseintegrationpatterns.com/patterns/messaging/ProcessManager.html
- [x] Q7 Camunda 8 licensing — Camunda 8.6 (8 Oct 2024) first release under new model: production Self-Managed needs a paid/community license
- [x] Q8 Temporal Java SDK — v1.40.0 released 2026-09-29; Apache-2.0 (not MIT); Server MIT

## Findings

### Vernon, "Effective Aggregate Design" (Parts I-III)
Published 2011 on dddcommunity.org (library page "vernon_2011"), three PDFs:
Part I https://www.dddcommunity.org/wp-content/uploads/files/pdf_articles/Vernon_2011_1.pdf ; Part II .../Vernon_2011_2.pdf ; Part III .../Vernon_2011_3.pdf.
The PDFs could not be text-extracted by my fetch tool (compressed streams), so exact wording was NOT read from the originals. Rule titles per secondary snippets (O'Reilly IDDD ch.10 / InfoQ, same rules reprinted in the book *Implementing Domain-Driven Design*, 2013, ch. 10): "Model True Invariants in Consistency Boundaries" (the ones in snippet say "Protect true invariants..."; exact verb unverified), "Design Small Aggregates", "Reference Other Aggregates By Identity", "Use Eventual Consistency Outside the Boundary". Core idea: one transaction modifies one aggregate instance; other aggregates updated in separate transactions, e.g. triggered by domain events. A "Reasons to Break the Rules" section exists (IDDD ch.10 snippet: practitioner may persist multiple aggregates in one transaction "only with good reason"; four reasons). From my memory (unverified here): UI convenience, lack of technical mechanisms (messaging/async), global transactions mandated, query performance (direct references).
- Source: https://www.dddcommunity.org/library/vernon_2011/ ; https://www.oreilly.com/library/view/implementing-domain-driven-design/9780133039900/ch10lev1sec9.html (search snippet only; fetch 403)
- Confidence: high (year, URLs, rule themes); low-medium (exact wording, break reasons)
- Accessed: 2026-10-08

### Helland, "Life beyond Distributed Transactions: an Apostate's Opinion"
Original: CIDR 2007 (Third Biennial Conference on Innovative Data Systems Research, Asilomar, CA, Jan 7-10, 2007), PDF mirrored at https://ics.uci.edu/~cs223/papers/cidr07p15 (binary; not text-read). Updated/abridged: ACM Queue 2016 (vol. 14 issue 5, per my memory; unverified) https://queue.acm.org/detail.cfm?id=3025012 (fetch returned 403; existence/URL confirmed via search). Concepts (via Adrian Colyer summary): an entity is a uniquely identified, disjoint chunk of data living on one machine at a time; it is the boundary of atomicity (unit of serializability), so transactions never span entities; scale-agnostic programming hides physical placement; "activities" are the per-partner state-tracking workflows among entities that reach decisions without distributed atomicity; cross-entity communication is by messages (at-least-once, so idempotence needed).
- Source: https://blog.acolyer.org/2014/11/20/life-beyond-distributed-transactions/ ; https://queue.acm.org/detail.cfm?id=3025012
- Confidence: high (citation), medium (concept details via secondary)
- Accessed: 2026-10-08

### Reservation pattern for set-based validation
No canonical, authoritative named source found (not in Vernon's papers, not on microservices.io, not an official Microsoft pattern). Used in the event-sourcing community: write a (time-limited) reservation for the value (key in a stream/RDBMS/Redis) before the domain operation; alternatives are an aggregate per unique value (actor-model) or DB unique constraint in a same-transaction projection. Sources: AxonIQ "Set Based Consistency Validation" (2020) https://www.axoniq.io/blog/2020set-based-consistency-validation ; Oskar Dudycz https://event-driven.io/en/uniqueness-in-event-sourcing/ . Try-Confirm/Cancel (TCC) is a separate, related reservation-like protocol (not verified here). Recommend writing it as "a commonly used technique (called the reservation pattern in Axon/event-sourcing literature)" not as a canonical pattern.
- Confidence: medium
- Accessed: 2026-10-08

### Sagas (1987)
Hector Garcia-Molina and Kenneth Salem, "Sagas", Proc. 1987 ACM SIGMOD International Conference on Management of Data, pp. 249-259, DOI 10.1145/38713.38742 (also SIGMOD Record 16(3), Dec 1987).
- Source: https://dblp.l3s.de/d2r/resource/publications/conf/sigmod/Garcia-MolinaS87 (found via search; DOI from search result summary)
- Confidence: high
- Accessed: 2026-10-08

### Richardson saga countermeasures and transaction types
microservices.io saga page says developers must use countermeasures and points to *Microservices Patterns* (Manning, Oct 2018) chapter 4, section 4.3 ("Using countermeasures to deal with the lack of isolation", per liveBook TOC; 4.2 = choreography/orchestration). The page and liveBook excerpt do not enumerate them. The same taxonomy is listed in Microsoft Azure Architecture Center Saga page (updated 2026-06): semantic lock, commutative updates, pessimistic view, reread values, version files, "risk-based concurrency based on value" (Richardson: "by value"). Microsoft also defines compensable (Richardson: compensatable), pivot, and retryable (Richardson: retriable) transactions. Anomalies named: lost updates, dirty reads, fuzzy/nonrepeatable reads. Richardson's own spelling "compensatable/retriable" is from memory of the book; not confirmed in fetched pages.
- Source: https://learn.microsoft.com/en-us/azure/architecture/patterns/saga ; https://microservices.io/patterns/data/saga.html ; https://livebook.manning.com/book/microservices-patterns/chapter-4/143
- Confidence: high for list (via Microsoft), medium for attributing exact terms to Richardson
- Accessed: 2026-10-08

### Process Manager (EIP, 2003)
Problem: how to route a message through multiple processing steps when required steps are not known at design time and may not be sequential. Solution: a central processing unit (process manager) keeps state of the sequence and decides the next step from intermediate results (hub-and-spoke); contrasted with Routing Slip; trade-off: potential bottleneck. Book: Hohpe & Woolf, Enterprise Integration Patterns, Addison-Wesley, 2003.
- Source: https://www.enterpriseintegrationpatterns.com/patterns/messaging/ProcessManager.html
- Confidence: high
- Accessed: 2026-10-08

### Camunda 8 licensing
April 2024 announcement: Camunda 8.6 (released 8 Oct 2024) is the first version under the new model; 8.5 (April 2024) is the last under the old model (maintained ~18 months). From 8.6 all Self-Managed components (Zeebe, Operate, Tasklist, Optimize, Identity, Console, Connectors, Web Modeler) are under Camunda License 1.0: free for development/testing, a production license (key; Helm `global.licenseKey`) required for production. Without a key they run with a "Non-Production License" warning (Web Modeler limited to 5 users). Production licenses: commercial (starter from EUR 99/month as of announcement) or free community programs for non-profits, academia, personal/non-commercial. Unchanged: bpmn.io, Desktop Modeler, Connector SDK. Previously Zeebe was free in production. Note: the question's "enterprise license" wording matches Camunda's docs ("Self-Managed Enterprise Edition") but free community licenses exist. Not checked: any further changes after 8.6 up to 8.10 (search showed the same rule still holds).
- Source: https://camunda.com/blog/2024/04/licensing-update-camunda-8-self-managed/ ; https://camunda.com/blog/2024/10/camunda-licensing-what-you-need-to-know/ ; https://docs.camunda.io/docs/reference/announcements-release-notes/860/860-announcements
- Confidence: high
- Accessed: 2026-10-08

### Temporal
Java SDK latest release found: v1.40.0, 2026-09-29 (GitHub releases page; earlier 1.36-1.38 added standalone activities preview, stable virtual threads on JVM 21+, Workflow Streams preview). License of sdk-java: Apache-2.0 per GitHub API (SPDX) and README. Temporal Server (temporalio/temporal): MIT per GitHub. So "MIT" is right for the server, wrong for the Java SDK.
- Source: https://github.com/temporalio/sdk-java/releases ; https://api.github.com/repos/temporalio/sdk-java/license ; https://github.com/temporalio/temporal
- Confidence: high (license), medium-high (version; release page text)
- Accessed: 2026-10-08

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Temporal Java SDK license | Assumed MIT (question) | GitHub API: Apache-2.0 | Server is MIT, SDK Apache-2.0 |
| Richardson terms | Richardson: compensatable/retriable (memory) | Microsoft: compensable/retryable | Use Richardson's terms when citing the book |

## Could not verify
- Exact wording of Vernon's four rules and the four "reasons to break" from the original PDFs — queries tried: fetch of all three PDFs (binary), O'Reilly IDDD pages (403), search for rule titles — recommendation: paraphrase, or quote only after reading the PDFs manually.
- Helland ACM Queue citation details (volume/issue/pages) and verbatim text — queue.acm.org 403 — recommendation: cite title + ACM Queue 2016 + URL only.
- Richardson's exact definitions in the book (chapter 4 text not accessible) — recommendation: paraphrase with Microsoft as corroboration.
- Reservation pattern canonical source / TCC link — recommendation: hedge.
- Camunda changes after 8.6 to 8.10 in docs — recommendation: link to current licensing doc rather than state details.

## Implications for the documentation
- Do not call the reservation pattern an established named pattern with a canonical source; present it as a community technique (Axon/Dudycz) and contrast with TCC.
- State Temporal license correctly: SDK Apache-2.0, Server MIT. Java SDK current ~1.40 (Sept 2026); avoid pinning numbers in prose.
- Camunda: lead with "free for dev, production needs a license since 8.6 (Oct 2024); free community licenses exist"; do not say "enterprise-only".
- Use Richardson's term spellings (compensatable, retriable) when attributing; Microsoft's Saga page is a good freely linkable reference for readers.
