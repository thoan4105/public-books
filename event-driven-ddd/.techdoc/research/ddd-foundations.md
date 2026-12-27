---
topic: ddd-foundations
chapters: [1, 2, 3]
date: 2026-10-08
---

# Research: ddd-foundations

## Questions to answer
- [x] Q1 Fowler "What do you mean by Event-Driven?" — published 7 Feb 2017; four patterns: Event Notification, Event-Carried State Transfer, Event-Sourcing, CQRS; "passive-aggressive command" is in the article.
- [~] Q2 Origin of Domain Event — Fowler bliki "Domain Event" dated 12 Dec 2005 (verified); Evans' DDD Reference (March 2015) covers Domain Events as an addition (partly verified, PDF unreadable); Vernon IDDD 2013 not verified for this specific claim.
- [~] Q3 Event = fact / command can be refused — expressed in Greg Young's CQRS Documents (2010); no single "original" proven; Udi Dahan not checked.
- [x] Q4 Context map patterns — DDD Crew repo lists 9 (incl. Big Ball of Mud, credited to Foote and Yoder, not Evans).
- [ ] Q5 Evans' Bounded Context definition verbatim — PDF could not be parsed; not verified verbatim.
- [~] Q6 Subdomains — Khononov, Learning Domain-Driven Design, O'Reilly, October 2021 (confirmed); core/supporting/generic taxonomy confirmed in book summaries; Evans' own wording not verified.
- [~] Q7 EventStorming — Leanpub book still in progress (about 70%, last updated 26 Aug 2021 on the fetched page); three formats Big Picture / Process Modelling / Software Design (secondary sources); colors are convention, not formally verified from Brandolini.
- [x] Q8 Event Modeling — Adam Dymitruk (Adaptech Group); 2019 article; four patterns Command, View, Automation, Translation; vertical slices.

## Findings

### Q1 Fowler article
Title as listed: "What do you mean by 'Event-Driven'?" at the URL below, dated 07 February 2017. It separates four distinct patterns that people call "event-driven": Event Notification, Event-Carried State Transfer, Event-Sourcing, and CQRS. It warns about the "passive-aggressive command": the source expects the recipient to act, so it should send a command, but disguises the message as an event. Fowler's contrast: an event is something that happened in the past, a command is a request for something to happen in the future; disguising commands as events obscures intent and creates coupling that only looks decoupled. (The page title text itself was not echoed by the fetch; title taken from the user's brief.)
- Source: https://martinfowler.com/articles/201701-event-driven.html
- Confidence: high
- Accessed: 2026-10-08

### Q2 Domain Event origin
- Fowler's bliki/EAA-development page "Domain Event" is dated 12 Dec 2005. Definition: it "captures the memory of something interesting which affects the domain." Fowler's framing is event-processing/audit/event-sourcing foundation, not tactical DDD per se. Source: https://martinfowler.com/eaaDev/DomainEvent.html — Confidence: high — Accessed: 2026-10-08
- Evans' DDD Reference page says it summarises patterns from the 2003/2004 book plus three additional patterns Evans now considers part of DDD understanding. The page excerpt did not name them. A search result snippet associates the Reference and Evans' talks with Aggregates, Domain Events and Bounded Contexts (the CAP/DDD talk). The common claim that Domain Events were not a pattern in the original book is supported only by a search snippet, not primary text. Sources: https://www.domainlanguage.com/ddd/reference/ ; https://www.domainlanguage.com/wp-content/uploads/2016/05/DDD_Reference_2015-03.pdf (PDF, March 2015, CC BY 4.0). — Confidence: medium (low on "which three patterns") — Accessed: 2026-10-08
- Vernon, Implementing Domain-Driven Design (Addison-Wesley, 2013): retailer listings mention a Domain Events technique; Fowler's BoundedContext bliki recommends IDDD. Specific "first to popularise" claim not verified. Source: https://www.oreilly.com/library/view/implementing-domain-driven-design/9780133039900 — Confidence: low — Accessed: 2026-10-08

### Q3 Event as fact, command as refusable
The Greg Young "CQRS Documents" PDF (Nov 2010) states commands are requests that can be refused, and events are statements of fact about things that already happened (fetch tool returned a paraphrase/short quote; page-level citation not obtained). The idea is widely attributed to Young and the CQRS/Event Sourcing community; no single first source identified. Fowler's 2017 article echoes it (past vs future).
- Source: https://cqrs.wordpress.com/wp-content/uploads/2010/11/cqrs_documents.pdf
- Confidence: medium
- Accessed: 2026-10-08

### Q4 Context map patterns
DDD Crew repo lists nine: Open-host Service, Conformist, Anticorruption Layer, Shared Kernel, Partnership, Customer/Supplier Development, Published Language, Separate Ways, Big Ball of Mud. Eight are attributed to Evans' DDD Reference; Big Ball of Mud is credited to Brian Foote and Joseph Yoder (not Evans) and is listed as a pattern/label by the crew. No renames documented in repo README. Evans' own 2015 Reference list was not directly read (PDF unparseable), so "eight in Evans" relies on the repo's attribution. Note the repo uses "Open-host Service" while many sources write "Open Host Service".
- Source: https://github.com/ddd-crew/context-mapping
- Confidence: medium-high
- Accessed: 2026-10-08

### Q5 Bounded Context definition
Evans' verbatim wording not retrieved. Not verified from the PDF. Secondary: Fowler's bliki (15 Jan 2014) calls it a central pattern in DDD, attributes the "total unification is not feasible or cost-effective" insight to Evans, and says language/culture are the dominant boundary factors. Source: https://martinfowler.com/bliki/BoundedContext.html — Confidence: high (for Fowler's text) — Accessed: 2026-10-08. A frequently quoted Evans phrasing ("a description of a boundary ... within which a particular model is defined and applicable") appeared only in my query, not confirmed; do not quote it without checking the PDF.

### Q6 Subdomains
Khononov, Learning Domain-Driven Design: Aligning Software Architecture and Business Strategy, O'Reilly Media, October 2021. Book classifies subdomains as core (competitive advantage, highest value), supporting, and generic (same solutions usable across companies in an industry). Evans' term "Core Domain"/"Generic Subdomains" is from the 2003 book (foundational; not re-verified); "supporting" as a third category is popularised by later authors (Vernon/Khononov) — hedge.
- Source: https://www.oreilly.com/library/view/learning-domain-driven-design/9781098100124/app02.html (and search summary)
- Confidence: medium-high (year/publisher); medium (taxonomy attribution)
- Accessed: 2026-10-08

### Q7 EventStorming
- Leanpub "Introducing EventStorming": page says still in progress "after all these years", about 70% complete, last updated 26 Aug 2021. Not finished as of fetch. Source: https://leanpub.com/introducing_eventstorming — Confidence: medium (cached page, may be stale) — Accessed: 2026-10-08
- Formats: three flavours Big Picture, Process Modelling, Software Design (British spelling in DDD Europe/training sources). The official site eventstorming.com also now presents four "styles" (Improve, Envision, Explore, Design) and mentions starter kits for Big Picture and Process Modelling and Miro templates for Process Modelling and Software Design. Sources: https://2024.dddeurope.com/program/eventstorming-masterclass ; https://www.eventstorming.com/ ; https://www.eventstorming.com/resources/ — Confidence: medium — Accessed: 2026-10-08
- Colors (secondary sources, e.g. ThreeDots Academy): orange = domain events; blue = commands; lilac = policies; pink = external systems (and in Big Picture, pink = hotspots/problems); yellow = actors/people/systems (Big Picture) and aggregates in Process/Software design; green = read models. Conventions vary: one source says Big Picture uses only orange events, pink hotspots, yellow systems/people; pink is hotspot in one and external system in another. Brandolini's own legend not directly read. Sources: https://academy.threedots.tech/knowledge/process-level-event-storming/ ; https://barkingiguana.com/writing/the-workshop-event-storming-a-process/ — Confidence: medium — Accessed: 2026-10-08

### Q8 Event Modeling
Created by Adam Dymitruk (Adaptech Group); eventmodeling.org article dated 23 June 2019 ("what is event modeling"). Four patterns: Command (state change), View (state view/read model), Automation, Translation. Timeline of vertical slices (command -> event -> view) with no screen layering; slices enable parallel work. InfoQ covered it in Sept 2020. eventmodeling.org mentions a "specification patterns building blocks" cheat sheet. 2019 is the date of the article; Dymitruk's earlier work (~2018) not checked.
- Source: https://eventmodeling.org/posts/what-is-event-modeling/ ; https://eventmodeling.org/ ; https://www.cratis.io/event-modeling/ (secondary, four patterns list)
- Confidence: medium-high
- Accessed: 2026-10-08

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| EventStorming formats | Three: Big Picture, Process Modelling, Software Design (DDD Europe, trainers) | eventstorming.com lists four styles: Improve, Envision, Explore, Design | Likely marketing re-labelling; docs should use three classic names and mention the newer labels |
| Pink sticky | Hotspot/problem (Big Picture) | External system (Process level) | Convention varies by format and facilitator |
| Big Ball of Mud as context-map pattern | DDD Crew counts it among nine patterns | Evans' book describes it as a context-mapping reality (not a pattern); credited to Foote/Yoder | Not verified against Evans PDF |

## Could not verify
- Evans' verbatim Bounded Context definition in DDD Reference 2015 — queries: PDF fetch (two URLs, binary), phrase search — recommendation: write with paraphrase; or check PDF manually.
- Which three patterns Evans' Reference adds beyond the book, and exact Domain Events wording — recommendation: hedge ("Evans later incorporated Domain Events into his DDD Reference (2015)") after a manual check.
- Vernon IDDD 2013 as source of Domain Events popularity — queries: "Vernon IDDD Domain Events blue book" — hedge or drop.
- Udi Dahan's role in the command/event distinction — not searched; drop attribution.
- Brandolini's own color legend; "green = read model" and "yellow aggregate" — hedge as common convention.
- Whether Event Modeling was introduced before 2019 — hedge "around 2018-2019".

## Implications for the documentation
- Do not claim a single canonical EventStorming color legend; present the common convention with a note that Big Picture uses fewer colors and pink varies.
- Fowler's four patterns map neatly to chapter structure; the passive-aggressive command is a ready anti-pattern for the commands-vs-events section.
- Say "Domain Event, Fowler 2005 -> adopted into DDD proper by Evans' 2015 Reference and Vernon 2013" only with hedging; recommend a manual check of the PDF before publication.
- Big Ball of Mud: describe as listed by DDD Crew, originally Foote and Yoder.
- Event Modeling's four patterns (Command, View, Automation, Translation) can be contrasted with EventStorming elements.
