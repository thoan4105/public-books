---
topic: ddd-strategic
chapters: []
date: 2026-10-07
---

# Research: DDD, Conway's law, Team Topologies

## Questions to answer
- [x] Evans/Vernon book years — Evans 2003, Vernon 2013, Evans "DDD Reference" 2015 (foundational/bibliographic, unsourced here; Reference is CC-licensed summary of pattern language).
- [~] Which context-map patterns were in 2003 vs later — ddd-crew lists 9 patterns, attributes to DDD Reference, no 2003/later split. From memory (medium): 2003 had Shared Kernel, Customer/Supplier, Conformist, ACL, Separate Ways, Open Host Service, Published Language (and Big Ball of Mud discussed in ch.14); "Partnership" appears as a named pattern in the 2015 Reference. Hedge it.
- [x] Fowler AnemicDomainModel — 2003-11-25; anti-pattern: objects with only data, all logic in services; Fowler's Bounded Context bliki — 2014-01-15.
- [~] Persistence ignorance origin — Nilsson 2006 covers "PI" in depth, but earliest coinage not verified.
- [x] PEAA — 2002 (foundational, unsourced).
- [x] Conway — 1968; Inverse Conway Maneuver — ThoughtWorks Radar, last updated 2015-01-28 (Trial).
- [x] Team Topologies — 2019 (IT Revolution announcement 2019-08-20), 4 team types, 3 interaction modes.
- [x] EventStorming — invented 2013 by Brandolini; "Introducing EventStorming" on Leanpub, unfinished (~70% per Leanpub listing).

## Findings
### Context mapping patterns (nine)
ddd-crew lists: Open-host Service, Conformist, Anticorruption Layer, Shared Kernel, Partnership, Customer/Supplier Development, Published Language, Separate Ways, Big Ball of Mud. Attributed to Evans' DDD Reference; the page does not distinguish 2003 vs later.
- Source: https://github.com/ddd-crew/context-mapping
- Confidence: high (list), low (2003-vs-2015 split, from memory only)
- Accessed: 2026-10-07

### Anemic Domain Model
Published 2003-11-25. Fowler calls it an anti-pattern: domain objects are getter/setter bags, logic lives in services, which is procedural style that pays the cost of an ORM/domain mapping with none of the OO benefits. Service Layer should stay thin.
- Source: https://martinfowler.com/bliki/AnemicDomainModel.html
- Confidence: high
- Accessed: 2026-10-07

### Bounded Context bliki
Published 2014-01-15. Total unification of one model across a large organization is not feasible; split into contexts each with its own consistent model, with explicit mappings between them (example: "meter" meaning differs by department).
- Source: https://martinfowler.com/bliki/BoundedContext.html
- Confidence: high
- Accessed: 2026-10-07

### Persistence ignorance
Definition: domain classes should not be shaped or polluted by how they are persisted; design reflects the business problem. Nilsson's 2006 book (Applying DDD and Patterns, C#/.NET) discusses "PI" classes in its infrastructure chapter. Origin of the term before this was not confirmed (circulated in .NET/ORM community mid-2000s).
- Source: https://www.deviq.com/principles/persistence-ignorance/ ; https://www.dddcommunity.org/book/nilsson_2006/
- Confidence: medium
- Accessed: 2026-10-07

### PEAA (foundational, unsourced)
Fowler, Patterns of Enterprise Application Architecture, 2002. Defines Unit of Work, Repository, Data Mapper, Service Layer (plus Domain Model, Table Data Gateway, Active Record, etc.).
- Confidence: high (well known; not re-fetched)

### Conway's law and Inverse Conway Maneuver
Conway, "How Do Committees Invent?", Datamation, April 1968 (from memory, not re-fetched; medium-high). Gist of the law: organizations designing a system produce a design that copies their communication structure. Inverse Conway Maneuver: deliberately shape team/org structure to promote the desired architecture; ThoughtWorks Radar entry last updated 2015-01-28, rated Trial, no longer on current Radar.
- Source: https://thoughtworks.com/radar/techniques/inverse-conway-maneuver
- Confidence: high (Radar), medium (Conway venue/date)
- Accessed: 2026-10-07

### Team Topologies
Skelton and Pais, IT Revolution, 2019. Four types: stream-aligned, complicated-subsystem, platform, enabling. Three interaction modes: collaboration, X-as-a-Service, facilitating (third mode from foundational knowledge; search excerpt cut off). Cognitive load is the central design constraint on team scope (foundational, not re-verified here).
- Source: https://devops.com/it-revolution-announces-new-book-team-topologies-organizing-business-and-technology-teams-for-fast-flow/
- Confidence: high (types, year), medium (third mode, cognitive load)
- Accessed: 2026-10-07

### EventStorming
Invented by Brandolini in 2013 within the DDD community; book "Introducing EventStorming" is a long-running unfinished Leanpub book.
- Source: https://en.wikipedia.org/wiki/Event_storming ; https://leanpub.com/introducing_eventstorming
- Confidence: medium-high
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Pattern origin 2003 vs 2015 | ddd-crew: no split | memory: Partnership added in Reference | unresolved |

## Could not verify
- Which context-map patterns are 2003 vs 2015 — queries: ddd-crew page only — recommendation: write "patterns catalogued in Evans' 2003 book and consolidated in the 2015 Reference" without per-pattern dating.
- Earliest coinage of "persistence ignorance" — query: "persistence ignorance term origin Nilsson" — recommendation: write with hedging ("popularized in the .NET DDD community, e.g. Nilsson 2006").
- Conway's original quote and Datamation April 1968 — not fetched — recommendation: paraphrase, cite year/venue.

## Implications for the documentation
- Avoid claiming Partnership/other patterns are "2003" or "2015" specifically.
- Fowler's Bounded Context bliki is 2014, not 2003; do not conflate with AnemicDomainModel (2003).
- Use the three modes: collaboration, X-as-a-Service, facilitating.
