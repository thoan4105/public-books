---
topic: architecture-family
chapters: []
date: 2026-10-07
---

# Research: history and original definitions of Hexagonal, Onion, BCE, DCI, Vertical Slice, FCIS

## Questions to answer
- [x] Q1 Hexagonal article — 4 Sep 2005 (HaT Technical Report 2005.02, v0.9), alistair.cockburn.us/hexagonal-architecture/. Hexagon is only a drawing device, not six ports. Primary actors drive the app, secondary actors are driven by it. Intent: run the app without UI or DB, for automated regression tests.
- [~] Q2 Book — "Hexagonal Architecture Explained", Cockburn and Garrido de Paz, published 8 May 2024 (Humans and Technology Inc, about 202 pp); updated 1st edition 15 Apr 2025. The "configurator" is a key concept. The book text was not read, so no verified redefinition of port/adapter and no verified "what hexagonal is NOT" statements.
- [x] Q3 Onion — Palermo, part 1 on 29 Jul 2008; four parts (part 4 came years later). Tenets: dependencies point toward the center (Domain Model), infrastructure on the outside, relies on Dependency Inversion.
- [x] Q4 BCE — Jacobson's OOSE book, 1992. It originally used Entity-Interface-Control, later renamed Boundary. Entity holds data and its behaviour. Boundary translates between actor and system. Control glues objects for one use case.
- [x] Q5 DCI — Reenskaug and Coplien, "The DCI Architecture: A New Vision of Object-Oriented Programming", Artima, 20 Mar 2009 (earlier talks from 2008).
- [x] Q6 Vertical Slice — Bogard, 19 Apr 2018. Core claim: minimize coupling between slices, maximize coupling within a slice. Critiques rigid layered/clean rules and mock-heavy testing.
- [~] Q7 FCIS — Bernhardt's "Boundaries" talk is confirmed for RubyConf 2012 (via forum lead). The year of the DAS "Functional Core, Imperative Shell" screencast is unverified: the catalog page showed 2018, which may be a page date, not the original.
- [x] Q8 Comparisons — Seemann (2016) and Graça (2017) both treat these as the same core idea.

## Findings
### Hexagonal original article
Published 4 Sep 2005 as HaT Technical Report 2005.02 (v0.9). Goal: let the application work without a UI or database so it can be regression-tested automatically. The hexagon exists only to free the drawing from a one-dimensional layer picture and to leave room for as many ports as needed. It also removes the false top/bottom hierarchy. Primary actors initiate conversations (tests use adapters such as FIT). Secondary actors respond to the app (DB, external services; replaced by mocks in tests). A port is a purposeful conversation defined by an API. An adapter converts between the app's protocol and a technology-specific signal. The page notes 1990s Mac and Windows precedents. Cockburn is commonly said to have conceived it in the 1990s; that was not checked.
- Source: https://alistair.cockburn.us/hexagonal-architecture/
- Confidence: high
- Accessed: 2026-10-07

### Hexagonal Architecture Explained (book)
Cockburn and Garrido de Paz, published 8 May 2024; an updated 1st edition is dated 15 Apr 2025 (the author's site has a "v1.1b" diff file dated 2025-04-20). Contents: pattern definition, Java and Ruby code, FAQ (what/how, related concepts), the original articles. A search snippet says the "configurator" is introduced as a key element alongside actors. The book's own text was not fetched.
- Source: https://www.goodreads.com/en/book/show/213172609-hexagonal-architecture-explained ; https://alistaircockburn.com/hexarch%20v1.1b%20DIFFS%2020250420-1012%20paper+epub.docx.pdf
- Confidence: medium (metadata only)
- Accessed: 2026-10-07

### Onion Architecture
Palermo, part 1 dated 29 Jul 2008. Four parts in total, part 4 published about four years later. All code depends toward the center (Domain Model). Infrastructure (DB, UI, files) sits on the outer edge. Rests on Dependency Inversion. Contrasts with classic layering, where UI, business and data access are coupled top to bottom.
- Source: https://jeffreypalermo.com/2008/07/the-onion-architecture-part-1/
- Confidence: high (date, tenets); medium (part count, from a summarised fetch)
- Accessed: 2026-10-07

### BCE / ECB
Jacobson's 1992 book "Object-Oriented Software Engineering: A Use Case Driven Approach" introduced the Entity, Interface (later Boundary) and Control split. Entity: data plus naturally coupled behaviour. Boundary: translates actor input into system events and system events into something presentable. Control: glue for one use case, short-lived. Wikipedia is the source; the book itself was not accessed.
- Source: https://en.wikipedia.org/wiki/Entity%E2%80%93control%E2%80%93boundary
- Confidence: medium
- Accessed: 2026-10-07

### DCI
Artima article dated 20 Mar 2009. Data: "dumb" domain objects holding stable structure. Context: maps objects to roles for a use case. Interaction: algorithms expressed via roles that implement the use-case scenario.
- Source: https://www.artima.com/articles/the-dci-architecture-a-new-vision-of-object-oriented-programming
- Confidence: high
- Accessed: 2026-10-07

### Vertical Slice Architecture
Bogard, 19 Apr 2018. Organises code per request rather than per horizontal layer. Couple along the axis of change: minimize coupling between slices, maximize coupling inside a slice. Each slice may choose its own approach (start with transaction script, refactor toward DDD when code smells appear). Critique: layered/clean architectures impose rigid dependency rules, mock-heavy tests and controller-service-repository pipelines regardless of need. Caveat: needs a team that can spot smells and refactor.
- Source: https://www.jimmybogard.com/vertical-slice-architecture/
- Confidence: high
- Accessed: 2026-10-07

### Functional Core, Imperative Shell
Bernhardt split an app into a pure functional core (no side effects, easy to test) and a thin imperative shell (I/O, state). "Boundaries" was a live talk at RubyConf 2012 covering mostly the same idea. The screencast date was not verified.
- Source: https://elixirforum.com/t/boundaries-by-gary-bernhardt-ruby-conf-2012/13145 (lead only) ; https://www.destroyallsoftware.com/screencasts/catalog/functional-core-imperative-shell
- Confidence: medium (talk), low (screencast year)
- Accessed: 2026-10-07

### Comparisons showing a shared core
Seemann (18 Mar 2016): layered, onion and hexagonal architecture all aim at decoupling business logic from technical detail. In OO this takes constant discipline. In Haskell, IO-typed impurity makes the same shape a "pit of success", since pure code cannot call impure code. This links FCIS to Ports and Adapters. Graça (Nov 2017, updated Mar 2020): hexagonal ports and adapters, onion layering inside the core, and clean-architecture inversion all converge on isolating the application core from delivery and infrastructure. Graça's synthesis adds DDD, CQRS and a shared kernel.
- Source: https://blog.ploeh.dk/2016/03/18/functional-architecture-is-ports-and-adapters/ ; https://herbertograca.com/2017/11/16/explicit-architecture-01-ddd-hexagonal-onion-clean-cqrs-how-i-put-it-all-together/
- Confidence: high
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| FCIS screencast date | Commonly cited as about 2012 (unverified recall) | DAS catalog page shows 2018 | Unresolved; cite only the 2012 "Boundaries" talk |

## Could not verify
- Book's formal redefinition of port, adapter, configurator, and its "what hexagonal is NOT" statements — queries tried: "Hexagonal Architecture Explained ... configurator", Goodreads fetch — recommendation: write with hedging, or read the book PDF/FAQ before claiming.
- FCIS screencast original year — queries tried: "Bernhardt Functional Core Imperative Shell 2012", DAS catalog fetch — recommendation: cite the RubyConf 2012 talk only.
- BCE via the primary source (Jacobson 1992 text) — only secondary sources used.
- Why "hexagon is not six ports" is supported, but Cockburn's 1994 conception date was not checked — drop or hedge.

## Implications for the documentation
- The "hexagon means six ports" misconception is directly refuted by the original article.
- Vertical Slice is a counter-position to layered/clean ("couple by change axis"), not just a variant. Present it as a contrast, but its per-slice flexibility still allows a hexagon-like core inside a slice.
- Hexagonal (2005), BCE (1992), DCI (2009), Onion (2008) and FCIS (2012) have different intents. The shared core is isolating business logic from I/O. Say "same family", not "identical".
- Avoid claiming "Cockburn's book says hexagonal is not layers" until the text is checked.
