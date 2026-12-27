---
topic: contracts-versioning
chapters: [6, 13]
date: 2026-10-08
---

# Research: Event contracts and versioning

## Questions to answer
- [x] CloudEvents version/status/attributes/Kafka binding — latest release v1.0.2 (2024-02-06), main is 1.0.3-wip; CNCF Graduated 2024-01-25; required id/source/specversion/type; Kafka binary vs structured, `ce_` prefix, partitionkey extension.
- [x] AsyncAPI — 3.0.0 (2023-12-05), latest 3.1.0 (2026-01-31); operations decoupled from channels, `action` send/receive.
- [x] Kleppmann article — 2018-01-18, ordering argument; 3 subject name strategies, TopicNameStrategy default.
- [x] Compatibility types — default BACKWARD; upgrade order below.
- [~] Avro/Protobuf/JSON Schema rules — partly verified from Confluent docs (summary level); details from foundational knowledge, flagged.
- [x] Pact on JVM — maintained (4.6.x / 4.7.x lines active into 2026); message interactions V3, V4 "asynchronous message".
- [x] Domain vs integration event — Microsoft .NET Microservices guide (eShop).
- [x] Fowler TolerantReader — 2011-05-09.
- [x] Greg Young book — Leanpub, last updated 2017-04-09 (book listed 90% complete).
- [x] Apicurio Registry — 3.x (3.3.0 seen), Apache-2.0.

## Findings

### CloudEvents spec version and status
Latest tagged release is ce@v1.0.2 (2024-02-06); spec text on main is labelled 1.0.3-wip. The `specversion` attribute value remains "1.0". CNCF: accepted 2018-05-15, incubating 2019-10-24, graduated 2024-01-25.
- Source: https://github.com/cloudevents/spec/releases ; https://github.com/cloudevents/spec/blob/main/cloudevents/spec.md ; https://www.cncf.io/projects/cloudevents/
- Confidence: high
- Accessed: 2026-10-08

### CloudEvents attributes
Required: `id` (source+id must be unique per event), `source` (non-empty URI-reference), `specversion`, `type` (reverse-DNS style recommended). Optional: `subject`, `time` (RFC 3339), `datacontenttype`, `dataschema` (URI). Extension attributes allowed (e.g. `partitionkey`).
- Source: https://github.com/cloudevents/spec/blob/main/cloudevents/spec.md
- Confidence: high
- Accessed: 2026-10-08

### CloudEvents Kafka binding
Binary mode: `data` goes in the Kafka record value as-is, content type declared via the content-type header, all other attributes mapped to headers with `ce_` prefix (`ce_id`, `ce_time`, `ce_specversion`...). Structured mode: whole event (attributes + data) serialized in the value using an event format (e.g. JSON). The spec recommends implementations offer an opt-in "key mapper" mapping the `partitionkey` extension attribute to the Kafka record key; the mapping must not remove it from the event.
- Source: https://github.com/cloudevents/spec/blob/main/cloudevents/bindings/kafka-protocol-binding.md
- Confidence: high
- Accessed: 2026-10-08

### AsyncAPI
3.0.0 released 2023-12-05 (breaking); 3.0.1 is flagged INVALID on the releases page (dependency-only); 3.1.0 released 2026-01-31 (adds ROS 2 bindings). 2.x -> 3.0: operations are top-level and reference channels via `$ref`; `publish`/`subscribe` replaced by `action: send|receive` (from the application's own perspective); channels have an `address` and a `messages` map; server `url` split into host/pathname/protocol. Request/reply (a `reply` object on operations) was introduced in 3.0 — stated from memory/foundational; the migration page fetched did not mention it explicitly.
- Source: https://github.com/AsyncAPI/spec/releases ; https://www.asyncapi.com/docs/migration/migrating-to-v3
- Confidence: high (versions, decoupling); medium (request/reply)
- Accessed: 2026-10-08

### Kleppmann: several event types in one topic
Published 2018-01-18 on the Confluent blog. Core rule: events that must stay in a fixed order (typically about the same entity) must go in the same topic/partition with the same key. Other criteria: related entities may share a topic; compound events recorded atomically first; watch which topics consumers read together; keep Kafka Streams changelog topics separate; only fall back to per-schema topics when none applies. Introduced the RecordNameStrategy / TopicRecordNameStrategy options.
- Source: https://www.confluent.io/blog/put-several-event-types-kafka-topic/
- Confidence: high
- Accessed: 2026-10-08

### Subject name strategies
TopicNameStrategy (default): subject `<topic>-key`/`<topic>-value`, one schema per topic. RecordNameStrategy: subject is the fully-qualified record name, allows several types per topic. TopicRecordNameStrategy: `<topic>-<recordName>`. ksqlDB supports only TopicNameStrategy.
- Source: https://docs.confluent.io/platform/current/schema-registry/fundamentals/serdes-develop/index.html
- Confidence: high
- Accessed: 2026-10-08

### Compatibility types and upgrade order
Types: BACKWARD (default), BACKWARD_TRANSITIVE, FORWARD, FORWARD_TRANSITIVE, FULL, FULL_TRANSITIVE, NONE. Non-transitive = checked against latest version only; transitive = against all versions. Upgrade order: BACKWARD(_TRANSITIVE) -> consumers first, then producers; FORWARD(_TRANSITIVE) -> producers first (and old data consumed), then consumers; FULL(_TRANSITIVE) -> any order; NONE -> coordinate manually. BACKWARD is the default because consumers can then rewind to the topic start. Kafka Streams supports only BACKWARD. Note: with plain BACKWARD (non-transitive), consumers replaying older history should use BACKWARD_TRANSITIVE — foundational/Confluent guidance.
- Source: https://docs.confluent.io/platform/current/schema-registry/fundamentals/schema-evolution.html
- Confidence: high
- Accessed: 2026-10-08

### Format-specific rules
Avro: adding a field with a default is backward compatible (new reader reads old data); adding a field without default breaks backward; removing a field without default breaks forward. Protobuf: identity is the field number, not the name; never reuse numbers; use `reserved` for removed numbers/names; adding/removing optional fields is safe. JSON Schema: compatibility depends on the content model: open (additionalProperties allowed) vs closed (additionalProperties false); closed models make adding properties not forward/backward-friendly in the same way and Confluent's checker is the most restrictive. Docs fetched confirmed these only at summary level; the Avro/Protobuf specifics are foundational and not re-verified verbatim.
- Source: https://docs.confluent.io/platform/current/schema-registry/fundamentals/schema-evolution.html
- Confidence: medium
- Accessed: 2026-10-08

### Pact on JVM
pact-jvm is still maintained: 4.6.x (4.6.18 on 2025-11-11 per search snippet) and 4.7.x (4.7.3 latest seen in search); GitHub releases page fetch showed 4.7.5 (2024-08-10), which conflicts with the search snippet chronology (see conflicts). The pact.io specification page lists pact-jvm as v1-v3, which appears stale; V4 (incl. "asynchronous message" and synchronous message types, plugins) is supported by pact-jvm 4.x per its docs (foundational, not re-verified). Message pacts: V3 introduced message interactions; V4 types are `Synchronous/HTTP`, `Asynchronous/Messages`, `Synchronous/Messages`.
- Source: https://github.com/pact-foundation/pact-jvm/releases ; https://docs.pact.io/getting_started/specification
- Confidence: medium
- Accessed: 2026-10-08

### Domain vs integration events
Microsoft's .NET Microservices guide: semantically both are "something happened" notifications, but domain events are dispatched in-process (sync or async) within one domain/bounded context, while integration events must be async, published only after the transaction commits, to other microservices/bounded contexts. Domain event handlers may create integration events. Page cites Vaughn Vernon (Effective Aggregate Design Part II: eventual consistency across aggregates) and Evans; eShop is the reference app. The Microsoft guide popularised the distinction; I did not verify whether it originates earlier (Vernon's IDDD uses "domain event" only).
- Source: https://learn.microsoft.com/en-us/dotnet/architecture/microservices/microservice-ddd-cqrs-patterns/domain-events-design-implementation
- Confidence: high (content); low (claim of "origin")
- Accessed: 2026-10-08

### Tolerant Reader / Postel's law
Fowler bliki, 2011-05-09. Read only the data you need, avoid strict schema binding, tolerant path expressions, isolate payload-reading code, share reader tests with provider. Quotes Postel's law: be conservative in what you send, liberal in what you accept. (Pact's spec page also invokes Postel's law.)
- Source: https://martinfowler.com/bliki/TolerantReader.html
- Confidence: high
- Accessed: 2026-10-08

### Greg Young, Versioning in an Event Sourced System
Leanpub (https://leanpub.com/esversioning), last updated 2017-04-09, listed as ~90% complete (initial publication year likely 2016-2017; not verified). Topics: immutability, type-based (versioned types), weak schema, negotiation, compensating actions, stream boundaries, internal vs external models, process manager versioning. Upcasting and copy-transform are NOT in the page's topic list (copy-transform appears in the book as "copy and replace" - unverified); do not attribute upcasting by name to the book.
- Source: https://leanpub.com/esversioning
- Confidence: medium
- Accessed: 2026-10-08

### Apicurio Registry
GitHub shows version 3.3.0 tags (3.x major), license Apache-2.0, under LF Projects; page text describes it as a CNCF Sandbox project (claim from the page; not cross-checked).
- Source: https://github.com/Apicurio/apicurio-registry
- Confidence: medium
- Accessed: 2026-10-08

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Latest pact-jvm | GitHub releases fetch: 4.7.5 (2024-08-10) | Search snippet: 4.7.3 latest, 4.6.18 on 2025-11-11 | Likely stale/inconsistent; check Maven Central before naming a version. Write "4.6.x/4.7.x, actively maintained". |
| Pact-jvm spec support | docs.pact.io: v1-v3 | pact-jvm 4.x supports V4 (unverified) | docs page appears outdated |
| CloudEvents version | Releases: v1.0.2 | main: 1.0.3-wip | Not a conflict; cite 1.0.2 as latest release |

## Could not verify
- Request/reply explicitly in AsyncAPI 3.0 changes (migration page fetched did not list it) — recommendation: write with hedging or verify at asyncapi.com release notes 3.0.
- Greg Young book original publication year and mention of upcasting/copy-transform — recommendation: write "2017 (last updated)", don't name upcasting as the book's term.
- Exact Avro/Protobuf/JSON Schema compatibility tables (page was 150k chars, summarized) — recommendation: cite the Confluent page generally.
- Current pact-jvm exact latest version — recommendation: drop version number.
- "Origin" of the domain/integration event split — recommendation: say "popularised in the Microsoft .NET guide".

## Implications for the documentation
- Use CloudEvents "1.0.2" as latest release, graduated Jan 2024; mention `partitionkey` extension is opt-in.
- AsyncAPI: cite 3.0 (Dec 2023) with 3.1.0 (Jan 2026) as current; avoid the 3.0.1 version.
- Compatibility table: pair BACKWARD with consumers-first, FORWARD with producers-first; stress default BACKWARD and that replay needs TRANSITIVE.
- Apicurio is 3.x, Apache-2.0.
- Pact docs-page staleness: do not claim JVM is limited to V3.
