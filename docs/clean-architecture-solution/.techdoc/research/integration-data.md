---
topic: integration-data
chapters: []
date: 2026-10-07
---

# Research: integration and data patterns across service/module boundaries

## Questions to answer
- [x] Sagas — sequence of local transactions + compensating transactions; Garcia-Molina & Salem, SIGMOD 1987, pp. 249-259; choreography = services react to each other's domain events, orchestration = central orchestrator tells participants what to run.
- [x] Transactional outbox / idempotent consumer — outbox solves the dual write; relay = transaction log tailing or polling publisher; relay may duplicate, so consumers must be idempotent.
- [x] EIP — Hohpe & Woolf, 2003 (year from background knowledge, not fetched); Command/Event/Document Message definitions captured.
- [x] Consumer-driven contracts — Ian Robinson, martinfowler.com, 12 June 2006. Pact: Specification v4 is latest per GitHub repo.
- [x] CQRS — Fowler bliki 14 July 2011; warning quoted; follows CQS vocabulary; Greg Young origin (CQRS Documents, Nov 2010).
- [x] Event Sourcing — Fowler 12 Dec 2005; 5 caveats listed.
- [x] Database per service vs shared database — trade-offs listed.
- [x] Domain vs integration events — Microsoft .NET microservices eBook.
- [x] Coupling dimensions — Hohpe, "The Many Facets of Coupling" (2024): 8 dimensions.

## Findings

### Saga
A saga is a sequence of local transactions; each step updates its own database and publishes an event or message that triggers the next step. On failure, compensating transactions undo earlier steps. Choreography: participants publish domain events and others react, with no central control. Orchestration: a central orchestrator tells participants which local transaction to run. Drawbacks listed by Richardson: compensations must be designed by hand, there is no ACID isolation (so countermeasures are needed against anomalies), and each step must update the DB and publish atomically.
- Source: https://microservices.io/patterns/data/saga.html
- Confidence: high
- Accessed: 2026-10-07

### Sagas original paper
Garcia-Molina & Salem, "Sagas", Proc. ACM SIGMOD 1987, pp. 249-259. It addresses long-lived transactions (LLTs) that hold resources a long time and delay short transactions. An LLT is a saga if it can be written as a sequence of transactions interleavable with others. The DBMS guarantees that either all the transactions complete or compensating transactions are run to amend a partial execution. (Original 1987 context was databases, not microservices.)
- Source: https://www.cs.princeton.edu/research/techreps/598 (tech report; via search snippet), https://scite.ai/reports/sagas-DXa9ad
- Confidence: high (bibliographic data from search snippets, not the PDF)
- Accessed: 2026-10-07

### Transactional outbox
Problem: a service must update its DB and send a message atomically. 2PC across DB and broker is unreliable/coupling. Without it, a message might be sent while the transaction later fails to commit, or the service might crash after commit without sending. Solution: write the message to an outbox table in the same local transaction as the business change. A separate relay then publishes it to the broker. Relay options: transaction log tailing or polling publisher. Drawbacks: a developer might forget to write the outbox record; duplicates are possible (relay crashes after publish but before marking done), so consumers must be idempotent; extra operational component.
- Source: https://microservices.io/patterns/data/transactional-outbox.html
- Confidence: high
- Accessed: 2026-10-07

### Idempotent consumer
At-least-once brokers can deliver a message more than once. A consumer must be idempotent: processing the same message repeatedly gives the same outcome as processing it once. Implementation: record processed message IDs (a PROCESSED_MESSAGES table, or a column on the business entity) in the same DB transaction as the business update. A duplicate insert (key = subscriber ID + message ID) means discard.
- Source: https://microservices.io/patterns/communication-style/idempotent-consumer.html
- Confidence: high
- Accessed: 2026-10-07

### EIP message types
Book: Hohpe & Woolf, Enterprise Integration Patterns, Addison-Wesley, 2003 (year: foundational knowledge, not verified in fetch).
- Command Message: an application needs to invoke functionality in another application and wants to use messaging rather than RPC. The message carries the command to invoke a procedure.
- Event Message: how messaging can transmit events (notifications of something that happened, often simple signals of state change) from one application to another.
- Document Message: reliably transfer a data structure between applications, as an alternative to File Transfer or Shared Database. The receiver decides what to do with the data.
- Sources: https://www.enterpriseintegrationpatterns.com/patterns/messaging/CommandMessage.html , .../EventMessage.html , .../DocumentMessage.html
- Confidence: high
- Accessed: 2026-10-07

### Consumer-driven contracts and Pact
Ian Robinson's article was published 12 June 2006. The provider derives its contract from the expectations of its consumers. This shows the provider which parts of the contract matter, so it can evolve and spot breaking changes before release. Pact: the GitHub pact-specification repo lists v1, v1.1, v2, v3 (adds message-queue pacts) and v4 as the current latest. docs.pact.io/specification returned 404 and I did not check release dates or maintenance status (project status "current" is therefore only partly verified).
- Source: https://martinfowler.com/articles/consumerDrivenContracts.html ; https://github.com/pact-foundation/pact-specification
- Confidence: high (CDC date), medium (Pact v4 latest)
- Accessed: 2026-10-07

### CQRS
Fowler's bliki entry is dated 14 July 2011. It describes using a different model to update information than to read it. Warning quoted: "for most systems CQRS adds risky complexity." It follows the vocabulary of Command Query Separation (CQS, Bertrand Meyer's method-level principle: a method either changes state or returns data). CQRS lifts that into separate models. Greg Young is credited as the originator; his "CQRS Documents" PDF is dated Nov 2010 (URL pattern cqrs.files.wordpress.com/2010/11/cqrs_documents.pdf, seen only in a search snippet; the PDF was not opened). The CQS description is foundational knowledge, unsourced.
- Source: https://martinfowler.com/bliki/CQRS.html
- Confidence: high (Fowler), medium (Young date)
- Accessed: 2026-10-07

### Event Sourcing
Fowler, 12 Dec 2005: capture all changes to application state as a sequence of events. Caveats from the article: the event-per-change style is awkward for many; interacting with non-event-sourced external systems is hard (gateways must handle replay without side effects); replaying a long log is slow, so you need snapshots/caches; evolving code against historical events is hard; replicated read streams can lag, causing inconsistency. Greg Young popularised ES together with CQRS (foundational, not re-verified).
- Source: https://martinfowler.com/eaaDev/EventSourcing.html
- Confidence: high
- Accessed: 2026-10-07

### Database per service vs shared database
Database per service. Forces: loose coupling and autonomy, cross-service transactions, cross-service queries, differing storage needs. Benefits: loose coupling (a schema change affects no other service) and a per-service choice of DB technology. Drawbacks: multi-service transactions are complex (use sagas, avoid distributed transactions), cross-DB joins are hard (use API composition or CQRS), and operating several DB technologies is harder.
Shared database. Pros: familiar ACID transactions; a single DB is simpler to operate. Cons: development-time coupling (schema changes need coordination), runtime interference (e.g. long transactions block other services), and one DB may not fit every service's needs.
- Source: https://microservices.io/patterns/data/database-per-service.html ; https://microservices.io/patterns/data/shared-database.html
- Confidence: high
- Accessed: 2026-10-07

### Domain events vs integration events
Microsoft's .NET Microservices eBook (page dated 2018, updated 2024): semantically both are notifications that something happened, but they are implemented differently. Domain events are raised inside a domain/bounded context and dispatched in-process (e.g. an in-memory mediator), synchronously or asynchronously, to handlers in the application layer. They may be processed zero to n times. Integration events propagate committed changes to other microservices, bounded contexts or external systems. They must always be asynchronous, via an event bus, and should be published only if the entity was persisted successfully. A domain event handler may publish an integration event. The page also contrasts dispatch before commit (single transaction) with after commit (eventual consistency, needing compensation).
- Source: https://learn.microsoft.com/en-us/dotnet/architecture/microservices/microservice-ddd-cqrs-patterns/domain-events-design-implementation
- Confidence: high
- Accessed: 2026-10-07

### Coupling dimensions
Hohpe, "The Many Facets of Coupling" (10 June 2024) lists eight dimensions: technology, location, topology, data format and type, semantic, conversation, order, temporal. He says coupling is a spectrum, not binary. The common "temporal / spatial (location) / format" triad is a subset of these. The search snippet suggests earlier EIP-era text names four: technology, location, temporal, data format.
- Source: https://www.enterpriseintegrationpatterns.com/ramblings/coupling_facets.html
- Confidence: high
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Number of coupling dimensions | Hohpe 2024: 8 | Search snippet summarising earlier EIP-era text: 4 | Not a real conflict; the 2024 article extends the list. Cite 2024 page. |

## Could not verify
- Pact project maintenance status and release dates in 2026 — queries tried: fetch docs.pact.io/specification (404), GitHub pact-specification repo — recommendation: write "v4 is the latest published spec version" with hedging, or re-check the repo.
- EIP publication year 2003 — not fetched (book metadata; widely known) — recommendation: write it; low risk.
- Exact date of Greg Young's CQRS Documents (Nov 2010) — only a search snippet URL — recommendation: write "around 2010".
- Original Sagas PDF not read directly — recommendation: cite the bibliographic data only.

## Implications for the documentation
- Coupling: cite Hohpe's eight facets rather than a three-way "temporal/spatial/format" split. The three can be presented as a simplified subset.
- Domain events must be kept separate from integration events. Domain events stay in-process inside the module or bounded context. Integration events cross the boundary, are async, and are published through an outbox, so the outbox and idempotent consumer should be taught as a pair.
- Sagas: note the original 1987 paper concerned DB long-lived transactions. The microservices form is Richardson's adaptation.
- CQRS and event sourcing need an explicit "do not default to this" warning, citing Fowler's quote and the ES caveats.
