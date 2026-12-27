---
topic: martin-clean-architecture
chapters: []
date: 2026-10-07
---

# Research: Robert C. Martin's Clean Architecture writings

## Questions to answer
- [x] Q1 Title/date/ISBN — "Clean Architecture: A Craftsman's Guide to Software Structure and Design", Pearson (Robert C. Martin Series), 12 Sep 2017, 432 pp, print ISBN 978-0-13-449416-6 (eBook 978-0-13-449431-9).
- [x] Q2 Blog "The Clean Architecture" — 13 Aug 2012; circles are schematic, more than four allowed, Dependency Rule always applies.
- [x] Q3 Screaming Architecture — 30 Sep 2011, Clean Coder blog (blog.cleancoder.com).
- [~] Q4 Ch.1 data — book says "real data from a real company that wishes to remain anonymous" (via a Chinese translation repo; original not fetched). Presented as real, not verifiable.
- [x] Q5 Goal/options/policy/level — see Findings.
- [x] Q6 Services — see Findings (via secondary summary).
- [x] Q7 Partial Boundaries — Ch.24; Skip the Last Step, One-Dimensional Boundaries, Facades.
- [~] Q8 Missing Chapter — Ch.34 by Simon Brown; main argument found; original Brown page not fetched.
- [~] Q9 Ralph Johnson — Fowler "Who Needs an Architect?", IEEE Software, Sep/Oct 2003 (issue month: search says Sep 2003; PDF unreadable by fetch). Exact "hard to change" phrase attribution unclear, see conflicts.
- [x] Q10 Jacobson — see Findings.
- [x] Q11 Boundary Anatomy — five modes, see Findings.

## Findings
### Book bibliographic data
Title: Clean Architecture: A Customer's... NO — exact: "Clean Architecture: A Craftsman's Guide to Software Structure and Design". Publisher Pearson, 12 Sep 2017, 432 pages. Print ISBN 9780134494166; InformIT eBook page lists 978-0-13-449431-9 (EPUB/ebook variants have other ISBNs, e.g. 9780134494272 appears in the O'Reilly URL). TOC: Part I Intro (Ch1 What Is Design and Architecture?, Ch2 A Tale of Two Values); II Paradigms (3-6); III Design Principles SOLID (7-11); IV Component Principles (12-14); V Architecture (15-29); VI Details (30-34); Appendix A Architecture Archaeology. Ch15 What Is Architecture?, Ch18 Boundary Anatomy, Ch19 Policy and Level, Ch20 Business Rules, Ch21 Screaming Architecture, Ch24 Partial Boundaries, Ch25 Layers and Boundaries, Ch27 Services: Great and Small, Ch34 The Missing Chapter (chapter numbers from search snippets and the repo file names; Ch27 from O'Reilly URL ch27).
- Source: https://www.informit.com/store/clean-architecture-a-craftsmans-guide-to-software-structure-9780134494319 ; https://www.pearson.com/store/en-us/p/clean-architecture-a-craftsman-s-guide-to-software-structure-and-design/P200000009528/9780134494166
- Confidence: high (title/date/publisher), medium (chapter numbers)
- Accessed: 2026-10-07

### Blog "The Clean Architecture" (13 Aug 2012)
Date confirmed 13 Aug 2012. Dependency Rule (paraphrase/short quote): source code dependencies can only point inwards; nothing in an inner circle may know anything about something in an outer circle. On "only four circles?": the circles are schematic; you may need more; no rule requires exactly four; the Dependency Rule always applies. Intro lists prior architectures with the same objective (separation of concerns): Hexagonal (Cockburn), Onion (Palermo), Screaming Architecture, DCI (Coplien, Reenskaug), BCE (Jacobson).
- Source: https://blog.cleancoder.com/uncle-bob/2012/08/13/the-clean-architecture.html
- Confidence: high
- Accessed: 2026-10-07

### Screaming Architecture
Posted 30 Sep 2011 on Martin's Clean Coder blog. Argument: top-level structure should reveal the system's purpose (use cases/domain), not the framework; frameworks are details to be deferred/replaced; business logic should be testable without framework/DB.
- Source: https://blog.cleancoder.com/uncle-bob/2011/09/30/Screaming-Architecture.html
- Confidence: high
- Accessed: 2026-10-07

### Ch.1 productivity/cost data
The chapter presents engineering-staff growth vs. productivity (LOC) and cost per line graphs, described as real data from a real company that wants to remain anonymous. No further provenance (no study, no citation). So: presented as empirical anecdote, unreplicable; safe to describe as "an anecdotal case study by Martin". Goal statement (Ch.1): the goal of software architecture is to minimize the human resources required to build and maintain the required system. Slogan: the only way to go fast is to go well. Caveat: obtained via Chinese-translation repo summary, not the English original.
- Source: https://github.com/liaokongVFX/Clean-Architecture-zh/blob/master/docs/ch1.md
- Confidence: medium
- Accessed: 2026-10-07

### Ch.15 policy vs details, keeping options open; Ch.19 level
Architecture serves the system lifecycle (develop, deploy, operate, maintain); good architecture makes the system easy to understand, develop, maintain, deploy. Policy = business rules/procedures (the system's real value); details = I/O devices, DB, web, frameworks, which don't affect behavior. The strategy: leave as many options open as possible, for as long as possible (defer decisions about details). Ch.19: "level" is defined as distance from inputs and outputs; policies farther from I/O are higher level, change less often; source dependencies should point toward higher-level policy. Ch.20: use cases are closer to I/O (lower level) than Entities.
- Source: https://github.com/liaokongVFX/Clean-Architecture-zh/blob/master/docs/ch15.md ; .../ch19.md ; .../ch20.md
- Confidence: medium (translation repo, English wording fragments)
- Accessed: 2026-10-07

### Ch.27 Services: Great and Small
Services are a deployment/decoupling pattern, not architecture; architecture is defined by boundaries and dependencies crossing them. Decoupling fallacy: services are only partly decoupled because they remain coupled via shared data and behavior. Independent development/deployment fallacy: likewise only partly true; coupled services need coordination. Kitty problem: a new cross-cutting feature (kitty example) hits all functionally decomposed services; boundaries run through services, dividing them into components. Based on secondary summary of the O'Reilly chapter (ch27 URL; direct fetch not attempted successfully).
- Source: https://www.oreilly.com/library/view/clean-architecture-a/9780134494272/ch27.xhtml (via search snippet); https://www.shortform.com/pdf/clean-architecture-pdf-robert-c-martin
- Confidence: medium
- Accessed: 2026-10-07

### Ch.24 Partial Boundaries
Three strategies: (1) Skip the Last Step: do full design with reciprocal interfaces and boundary data structures but keep them in one component (no multi-component versioning/release overhead; risk: dependencies cross the wrong way over time; FitNesse example). (2) One-Dimensional Boundaries: Strategy-pattern interface (ServiceBoundary implemented by ServiceImpl), inversion in one direction only; relies on discipline. (3) Facades: simplest; Facade class forwards to hidden service classes; no dependency inversion; transitive dependency on all services; backchannels easy.
- Source: https://github.com/liaokongVFX/Clean-Architecture-zh/blob/master/docs/ch24.md
- Confidence: high on names (also confirmed in search), medium on details
- Accessed: 2026-10-07

### Ch.18 Boundary Anatomy
Five boundary-crossing forms: (1) monolith (source-level, single executable, one address space, disciplined segregation; cheapest, function calls); (2) deployment components (DLL/JAR/shared libs, binary, still function calls); (3) threads (not boundaries themselves, scheduling mechanism; can lie within or across components); (4) local processes (separate address spaces, sockets/OS IPC, moderately expensive, limit chattiness); (5) services (network, slowest, ms to seconds). In all, dependencies point toward higher-level components, low-level as plugins.
- Source: https://github.com/liaokongVFX/Clean-Architecture-zh/blob/master/docs/ch18.md
- Confidence: medium-high
- Accessed: 2026-10-07

### Ch.34 The Missing Chapter (Simon Brown)
Four ways to organize code: package by layer, by feature, ports and adapters, package by component (component = related functionality behind a clean interface within an execution environment). Main thesis: names of styles mean little unless enforced; if every type is public, all four collapse into the same thing. Use language access modifiers (package-private implementations, public interfaces) so the compiler enforces boundaries; "the devil is in the implementation details".
- Source: https://github.com/liaokongVFX/Clean-Architecture-zh/blob/master/docs/ch34.md
- Confidence: medium
- Accessed: 2026-10-07

### Ralph Johnson / Fowler
Fowler's IEEE Software column "Who Needs an Architect?" (Sep/Oct 2003 issue; PDF at martinfowler.com/ieeeSoftware/whoNeedsArchitect.pdf, content not machine-readable by fetch) reports Johnson's views: architecture is the shared understanding expert developers have of the system design; "the important stuff, whatever that is"; and decisions you wish you could get right early (rather than merely early decisions). Fowler's "hard to change" phrasing: the thing people perceive as hard to change (Fowler's own gloss in the same article, per search snippet), not clearly Johnson's wording.
- Source: https://martinfowler.com/architecture/ ; https://martinfowler.com/ieeeSoftware/whoNeedsArchitect.pdf
- Confidence: medium
- Accessed: 2026-10-07

### Use case and Jacobson
Book Ch.21 (Screaming Architecture): Martin tells readers to go back to Jacobson's Object Oriented Software Engineering and notes its subtitle, "A Use Case Driven Approach", to argue architecture should be organized around use cases, not frameworks. Blog: lists Jacobson's BCE (Boundary-Control-Entity) among predecessor architectures; use case layer = application-specific business rules/interactors.
- Source: https://github.com/liaokongVFX/Clean-Architecture-zh/blob/master/docs/ch21.md ; https://blog.cleancoder.com/uncle-bob/2012/08/13/the-clean-architecture.html
- Confidence: medium-high
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| "Hard to change" origin | Fowler: Johnson's definition = decisions you wish you could get right early | Search snippet: architecture = things people perceive as hard to change (Fowler's gloss) | Attribute "important stuff" and "wish you could get right early" to Johnson via Fowler; treat "hard to change" as Fowler's gloss unless the PDF is read directly |
| ISBN | 978-0-13-449416-6 (print) | 978-0-13-449431-9 (InformIT eBook) | Different formats, not a true conflict |

## Could not verify
- Exact IEEE Software issue month for "Who Needs an Architect?" — queries: "Ralph Johnson decisions hard to change Fowler Who Needs an Architect"; PDF unreadable — write as "IEEE Software, 2003 (July/Aug or Sep/Oct issue; vol. 20 no. 5, Sep/Oct, per commonly cited citation, unconfirmed)". Hedge.
- English original wording of book chapters (read via Chinese translation repo and summaries; O'Reilly returned 403) — quote nothing verbatim from the book without checking a print copy.
- Whether Martin gives any provenance of Ch.1 data beyond "anonymous" — none found.
- Exact quote of "keep options open" page numbers — not checked.

## Implications for the documentation
- Describe Ch.1 graphs as "a case study Martin reports from an unnamed company", not as peer-reviewed evidence.
- Four circles are explicitly not mandatory; documentation should frame the Dependency Rule as the invariant.
- Use "Boundary Anatomy" five forms for deployment-level discussion; note threads are not boundaries.
- Services chapter supports the claim that microservices are a deployment choice, not an architecture.
- Ch.1 goal and the "level = distance from I/O" definition are safe, citable ideas; attribute "important stuff" to Johnson via Fowler.
