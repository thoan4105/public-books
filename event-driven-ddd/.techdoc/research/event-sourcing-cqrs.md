---
topic: event-sourcing-cqrs
chapters: [10, 11]
date: 2026-10-08
---

# Research: Event Sourcing, CQRS, DCB, GDPR, snapshots

## Questions to answer
- [x] Q1 DCB origin/spec/implementations/criticism — Pellegrini article "I am here to kill the aggregate" (Apr 2023) started it; dcb.events defines tags + query (types/tags) + append condition (failIfEventsMatch + optional after); implementations: Axon Server, EventSourcingDB, UmaDB, TamarackDB, Tephra; Axon Framework 5, Occurrent, sliceworkz. Criticism: performance/contention, mandatory scoping, retry discipline.
- [x] Q2 KurrentDB rename — company Event Store -> Kurrent announced 2024-12-18; EventStoreDB -> KurrentDB, first release 25.0; license ESLv2 -> KLv1 (source-available, not OSI).
- [x] Q3 Axon Framework 5 — 5.0.0 released 2025-11-19; DCB supported; 5.2.3 on 2026-08-04 (latest seen).
- [x] Q4 GDPR Art. 17 / crypto-shredding — text URL found; regulators have no explicit blessing for crypto-shredding of ordinary data; EDPB blockchain guidelines accept key destruction as a route in a blockchain context; ICO "beyond use" concerns backups and does not mention encryption.
- [x] Q5 Marten high water mark — documented.
- [~] Q6 Closing the books — no single original found; accounting-derived; Verraes/Young attribution unverified.
- [x] Q7 CQRS origin — Young "CQRS Documents" (Nov 2010); based on Meyer's CQS.
- [x] Q8 Fowler bliki — 2011-07-14; strong caution.
- [x] Q9 Snapshots — Axon 5 docs (policies), Oskar Dudycz/Kurrent blog (2021: design first, snapshots later).

## Findings

### DCB: origin and timeline
dcb.events credits Sara Pellegrini's April 2023 article "I am here to kill the aggregate" as the starting point. Timeline listed on the site: AxonIQ "Rethinking Microservices Architecture Through DCB" (Aug 2024); Milan Savic "Dynamic Consistency Boundaries" (Oct 2025); interview of Bastian Waidelich by Golo Roden (the native web), Dec 2025; Mateusz Nowak (Feb 2026); Waidelich "I would like to talk to you about Aggregates" (Jun 2026). Pellegrini and Savic also gave "The Aggregate is Dead. Long Live the Aggregate!" at JDriven Full Stack Conference 2023. The site lists the whole as a community effort (Discord, meetups); Waidelich (the native web / EventSourcingDB) is an active contributor. I could not confirm the exact term "Dynamic Consistency Boundary" was coined in the 2023 article versus later (AxonIQ 2024), and could not fetch the talk itself.
- Source: https://dcb.events/resources/articles/ ; https://dcb.events/
- Confidence: medium (timeline high; precise coinage of term medium)
- Accessed: 2026-10-08

### DCB: what the spec defines
Spec describes the "minimal feature set" an event store must offer to be DCB compliant. Read: filter events by event type and/or tags, optional start position. Append: atomically persist one or more events and fail if the append condition is violated. Append condition: a `failIfEventsMatch` query plus an optional `after` position (events at or before `after` are ignored in the check) - i.e. optimistic locking based on a query, not a stream version. Tags: domain-specific labels (e.g. `product:123`) so one event can belong to several "entities". Query items are OR-ed; within an item an event must match one listed type AND carry all listed tags. Implementations need not use these names, only equivalent functionality. The spec page states no version number or formal status (treat as a living community specification, not a standard).
- Source: https://dcb.events/specification/
- Confidence: high
- Accessed: 2026-10-08

### DCB: implementations
dcb.events lists DCB-compliant event stores: Axon Server (commercial, AxonIQ; DCB since Axon Server 2025.1/2025.2 per Axoniq blogs), EventSourcingDB (commercial, the native web, HTTP API), UmaDB (open source, gRPC, by John Bywater), TamarackDB (open source, Go, SQLite), Tephra (open source, Rust). Java libraries: Axon Framework (DCB since v5), Occurrent (CloudEvents-based, Spring Boot starters optional), @sliceworkz/eventstore (Java/PostgreSQL, LGPL). The list was rendered by a summarising fetch; verify names before printing.
- Source: https://dcb.events/resources/libraries/ ; https://www.axoniq.io/blog/axon-server-future-proof-event-store
- Confidence: medium-high
- Accessed: 2026-10-08

### DCB: criticism and trade-offs
Found as honest trade-offs rather than a hostile debate. Mathias Beke (denbeke.be) lists: hot-spot contention if tags are too broad (a tag touching half of all writes behaves like one big stream); scoping required (empty or type-only queries disallowed in his design); read and append must be checked atomically against the same point of write or it degrades; handlers must follow read-decide-append-retry with idempotent logic; does not solve distribution - boundaries across partitions become distributed transactions. Recurring objection is performance; Beke published a Postgres benchmark of a Go DCB framework (figures not verified). Waidelich's June 2026 article and Nowak's Feb 2026 article (SourceCriteria vs AppendCriteria) are relevant further reading but not fetched.
- Source: https://denbeke.be/blog/?p=2376 ; https://denbeke.be/blog/?p=2368
- Confidence: medium
- Accessed: 2026-10-08

### EventStoreDB -> KurrentDB, Event Store -> Kurrent
Event Store announced its company rename to Kurrent on 2024-12-18 together with a $12M round (Crane Venture Partners lead, Creandum) and Kurrent Enterprise Edition; EventStoreDB becomes KurrentDB, Event Store Cloud becomes Kurrent Cloud. KurrentDB 25.0 is the first release under the new name (STS release; upgrade from 24.10/23.10/22.10; binary `kurrentd`, service `kurrentdb`, config/metrics prefixes renamed, clients authenticated by default). License moved from Event Store License v2 (ESLv2) to Kurrent License v1 (KLv1): source viewable, free to use, enterprise features gated by a license key, not OSI-approved. Earlier (2020-09-03) "Event Store" product was renamed EventStoreDB. Kurrent blog shows KurrentDB v26.2 and a "licensing" post in Aug 2026 - licence terms may have been updated since; check before stating.
- Source: https://bigdatawire.com/2024/12/18/event-store-changes-name-to-kurrent-raises-12m-to-unify-streams-and-databases ; https://docs.kurrent.io/server/v25.0/quick-start/upgrade-guide ; https://www.kurrent.io/releases/kurrentdb/25-0/ ; https://kurrentdb.kurrent.io/press/event-store-announces-eventstoredb-name-change/
- Confidence: high (rename date), medium (license wording came from search summary of the release page)
- Accessed: 2026-10-08

### Axon Framework 5
5.0.0 GA announced 2025-11-19 on the AxonIQ forum ("Axon Framework 5 is finally here"); migration tooling promised for 5.1.0. Later: 5.0.4 (2026-03-18), 5.0.5 (2026-04-28), 5.2.2 (2026-07-27), 5.2.3 (2026-08-04); docs for 5.3 exist. DCB is part of 5: events tagged, criteria-based sourcing; AxonServerEventStorageEngine (default with Axon Server) gives full DCB; Axon Server 2025.1+ supports DCB; Axon Server has a "one-button DCB migration" and docs describe event store migration paths. Company/product naming appears to have shifted to "Axoniq" platform ("Axon and Axoniq Framework - Release 5.2.3"). Whether DCB works on a plain RDBMS/JPA store in AF5 not verified.
- Source: https://discuss.axoniq.io/t/axon-framework-release-5-0-0/6511 ; https://discuss.axoniq.io/t/axon-and-axoniq-framework-release-5-2-3/6770 ; https://www.axoniq.io/blog/axon-server-future-proof-event-store ; https://docs.axoniq.io/axon-framework-reference/5.2/migration/paths/event-store/
- Confidence: high (dates), medium (storage-engine details)
- Accessed: 2026-10-08

### GDPR Article 17 text
Title "Right to erasure ('right to be forgotten')". Paragraph 1 grounds: data no longer necessary, consent withdrawn, objection, unlawful processing, legal obligation to erase, child's data (information society services). Art. 17(3) exceptions (legal obligation, public interest, legal claims) are relevant to retention in event stores (not fetched in detail; read before citing).
- Source: https://gdpr-info.eu/art-17-gdpr/ (official text: https://eur-lex.europa.eu/eli/reg/2016/679/oj)
- Confidence: high
- Accessed: 2026-10-08

### Crypto-shredding and regulators
Verraes's patterns describe crypto-shredding (per-subject keys, delete key) and "Forgettable Payloads" (keep personal data outside the log, reference it). The article itself carries a commenter's legal warning that encrypted personal data is still personal data and deleting the key may not satisfy erasure; Verraes treats Forgettable Payloads as the safer GDPR route. EDPB Guidelines 02/2025 (blockchain; initial version adopted 2025-04-08, final version reportedly 2026-07-07) accept in principle erasing off-chain data or destroying keys so that on-chain data can no longer be linked/identified, and ask controllers to design this in up front; per search summaries they treat data not reasonably re-identifiable as potentially outside personal data. This is blockchain-specific, not event-store-specific. ICO right-to-erasure guidance: the "beyond use" concept appears only for backups (data must not be used, no access to others, secured, deleted when it is overwritten); the page does not mention encryption or key deletion. Conclusion: no regulator explicitly endorses crypto-shredding for event stores; defensible when keys are truly destroyed everywhere, encryption is strong, and no other route to re-identification (metadata, correlation IDs, projections/read models, backups) remains. Legal advice is advisable.
- Source: https://verraes.net/2019/05/eventsourcing-patterns-throw-away-the-key/ ; https://verraes.net/2019/05/eventsourcing-patterns-forgettable-payloads/ ; https://www.edpb.europa.eu/documents/guideline/guidelines-022025-on-processing-of-personal-data-through-blockchain_en ; https://ico.org.uk/for-organisations/uk-gdpr-guidance-and-resources/individual-rights/individual-rights/right-to-erasure/
- Confidence: medium (EDPB details from search snippets; PDF not read; final-version date from one snippet)
- Accessed: 2026-10-08

### PostgreSQL global ordering: Marten high water mark
Postgres sequence values are allocated at insert but become visible at commit, so a later-numbered event can commit before an earlier one, and rolled-back transactions leave permanent gaps. Marten's async daemon keeps a "high water mark": the highest sequence such that everything at or below it can be safely processed in order. Gaps: "active" ones fill within milliseconds; "dead" ones come from rollbacks/concurrency failures. The daemon checks whether any open transaction could still claim the missing numbers; if none, it skips the gap. Escape hatches: `SkipStaleGapsDespiteLiveTransactionsAfter` timeout and `AdvanceHighWaterMarkToLatestAsync()`. (Foundational, unsourced: other approaches are transaction-id based reads using `pg_snapshot_xmin`/`xid8`, or advisory locks to serialise appends.)
- Source: https://martendb.io/events/projections/async-daemon.html
- Confidence: high
- Accessed: 2026-10-08

### Closing the books
The pattern is borrowed from accounting: end a period with a summary event holding the carried-forward state and open a new stream from it (e.g. cashier shift: ShiftOpened, transactions, ShiftClosed; next shift starts from the closing float). Presented as the modelling alternative to snapshots. Oskar Dudycz (event-driven.io) attributes it to accounting practice, not a person, and calls it essence of ES modelling. Greg Young's "Versioning in an Event Sourced System" and an old EventStore forum thread ("Split of streams by time-frame (closing the books/end of year)") discuss it; I could not verify that Verraes or Young is the original author or find a canonical page.
- Source: https://event-driven.io/en/closing_the_books_in_practice/ ; https://discuss.kurrent.io/t/split-of-streams-by-time-frame-closing-the-books-end-of-year/3724
- Confidence: medium (concept), low (original attribution)
- Accessed: 2026-10-08

### CQRS origin and CQS
Greg Young's "CQRS Documents" PDF was posted in November 2010 (the URL path has 2010/11). CQRS builds on Bertrand Meyer's Command-Query Separation (from Object-Oriented Software Construction, 1988 first edition; 1997 2nd ed.) - same definitions of command and query - but applies it at the level of objects/services/models, splitting them into separate read and write models. Fowler credits Young. The PDF fetch returned binary; I did not read its text, so claims about its contents are from secondary sources. The Meyer year 1988 is foundational knowledge, not sourced here.
- Source: https://cqrs.wordpress.com/wp-content/uploads/2010/11/cqrs_documents.pdf (local copy at C:\Users\Admin\.claude\projects\c--Users-Admin-Desktop-allinone\1e80e8a9-41f5-4e80-928c-1cb237e1117c\tool-results\webfetch-1791467740556-qitwx6.pdf)
- Confidence: medium
- Accessed: 2026-10-08

### Fowler's CQRS bliki
Published 2011-07-14. Credits Greg Young, relates to CQS vocabulary. Warns to be "very cautious"; most cases he has met were not good; adding CQRS to a domain suited to CRUD "can add significant complexity" and reduce productivity and increase risk. Suitable for complex domains with divergent command/query logic or disparate read/write loads, and applied to a specific bounded context, not the whole system.
- Source: https://martinfowler.com/bliki/CQRS.html
- Confidence: high
- Accessed: 2026-10-08

### Snapshots
Axon Framework 5: snapshots are optional; replay from full stream is always the fallback. Policies: `SnapshotPolicy.afterEvents(n)`, `whenSourcingTimeExceeds(Duration)`, event-triggered, composable with `.or()`; one snapshot per entity retained; recommends measuring actual events loaded per command via Axoniq Platform. No universal numeric threshold given by Axon (the 5 in the docs example is illustrative). Kurrent-hosted blog (Oskar Dudycz, 2021-05-20): snapshots are for when replay length hurts; first re-examine stream design (shorter lifecycles, closing the books); snapshots add schema-versioning/migration burden and can hurt write performance if taken every event. Rules of thumb like "<100 events no snapshot, >1000 consider" came from a third-party blog (innovecs) - treat as lead only.
- Source: https://docs.axoniq.io/axon-framework-reference/5.2/tuning/snapshotting/ ; https://kurrentdb.kurrent.io/blog/snapshots-in-event-sourcing
- Confidence: high (Axon, Kurrent), low (numeric rules of thumb)
- Accessed: 2026-10-08

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Is deleting keys enough for GDPR erasure? | EDPB blockchain guidelines (via summaries): key destruction/off-chain deletion can render data non-identifiable | Verraes article comment: encrypted data is still personal data, key deletion alone may not comply | Context differs; no authoritative event-store ruling. Hedge. |

## Could not verify
- Exact coinage of the term "Dynamic Consistency Boundary" and Pellegrini's talk date - tried "Killing the Aggregate" search, dcb.events articles - write with hedging (2023 article, April).
- Original source of "closing the books" in event sourcing - tried Verraes, Young searches - drop attribution to any person; say it is borrowed from accounting.
- Full text of Young's CQRS Documents (PDF unreadable via fetch) - quote nothing.
- EDPB final guideline date (2026-07-07) and text on key destruction - only snippets; read the PDF before citing.
- KLv1 licence precise terms and any Aug 2026 licensing change - recommend checking kurrent.io licence page.
- Axon AF5 DCB on non-Axon-Server stores - not checked.
- Beke benchmark numbers - not read.

## Implications for the documentation
- DCB is now a real, multi-vendor spec (dcb.events) with no PostgreSQL-first mainstream implementation except small libraries (sliceworkz) and Axon Server/EventSourcingDB; Chapter 10/11 should present DCB as an emerging alternative to aggregate-per-stream, with the contention and retry caveats, and not as settled standard.
- Use "Kurrent/KurrentDB" naming with "formerly EventStoreDB" note; license is source-available (KLv1), not open source - affects tool recommendations for a Spring/PostgreSQL stack.
- Axon Framework 5 is GA (Nov 2025) with DCB; any Axon 4 aggregate-centric examples need a version note.
- Do not claim crypto-shredding is regulator-approved; pair it with Forgettable Payloads and legal caveats.
- Closing the books: present as accounting-derived modelling technique, no personal attribution; link it to the snapshot discussion (design first, snapshots second).
- For Postgres global ordering, include the sequence-vs-commit gap problem and Marten's high-water-mark approach as the reference solution.
