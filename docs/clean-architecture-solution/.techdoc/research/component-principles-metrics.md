---
topic: component-principles-metrics
chapters: []
date: 2026-10-07
---

# Research: Martin's component principles, stability metrics, Meyer's CQS

## Questions to answer
- [x] Q1 Full names — REP Reuse/Release Equivalence; CCP Common Closure; CRP Common Reuse; ADP Acyclic Dependencies; SDP Stable Dependencies; SAP Stable Abstractions. Origin: "Granularity" (C++ Report, Nov-Dec 1996) confirmed; "Stability" (1997) and the 2002 book are not confirmed by a fetched page.
- [x] Q2 Formulas — I = Ce/(Ca+Ce); A = Na/Nc; D = |A+I-1| (normalized, range 0..1); unnormalized D = |A+I-1|/sqrt(2). Paper dated 28 Oct 1994 (venue not verified).
- [~] Q3 Main sequence / zones — "main sequence" is from the 1994 paper (foundational). "Zone of uselessness" is in Clean Architecture (per a secondary source). "Zone of pain" is not verified from a primary source.
- [x] Q4 Tension triangle — in Clean Architecture; REP and CCP are inclusive (components get bigger), CRP is exclusive (components get smaller). Confirmed only by secondary sources.
- [x] Q5 Tools — JDepend is effectively dormant (last release 2.10, March 2020); Structure101 was acquired by Sonar in 2024. jQAssistant could not be verified.
- [x] Q6 CQS — Meyer, Object-Oriented Software Construction; Fowler bliki URL verified.

## Findings
### Names of the six principles (foundational, unsourced)
Cohesion: REP Reuse/Release Equivalence Principle, CCP Common Closure Principle, CRP Common Reuse Principle. Coupling: ADP Acyclic Dependencies Principle, SDP Stable Dependencies Principle, SAP Stable Abstractions Principle.
- Confidence: high (well-known)

### Where first defined
"Granularity" appeared in C++ Report, Nov-Dec 1996, per a search-result snippet. The principles were later collected in "Agile Software Development: Principles, Patterns, and Practices" (2002) and restated in "Clean Architecture" (2017). The "Stability" C++ Report article (1997) was not verified. Treat the 1996-97 dates as likely and hedge them.
- Source: search snippets only (e.g. https://www.cs.wm.edu/~dcschmidt/editorial-14.html for C++ Report context)
- Confidence: medium
- Accessed: 2026-10-07

### Metrics formulas and the original paper
Ca (afferent coupling, fan-in) is the number of types outside a package that depend on types inside it. Ce (efferent coupling, fan-out) is the number of types inside the package that depend on types outside it. Instability I = Ce/(Ca+Ce). Abstractness A = abstract types / total types (Na/Nc). Normalized distance D' = |A+I-1|. Raw distance from the main sequence D = |A+I-1|/sqrt(2). Note that some tools and books call the 0..1 variant "D" (Clean Architecture and JDepend do), so watch the naming. The paper "OO Design Quality Metrics: An Analysis of Dependencies" is by Robert Martin and dated 28 October 1994. Its venue is not confirmed; it circulated as a PDF from Object Mentor, and it is not clear it was formally published.
- Source: https://weblogs.asp.net/spano/dependencies-metrics ; https://bccdev.ime.usp.br/tccs/2010/lucianna-joao/arquivos/referencias/oodmetrc.pdf (found by search, fetch failed; date from snippet)
- Confidence: high for formulas, medium for the paper date
- Accessed: 2026-10-07

### Main sequence and zones
The main sequence is the line A + I = 1. A package near (0,0) (stable and concrete) is in the zone of pain. A package near (1,1) (abstract with no dependents) is in the zone of uselessness. Martin's 1994 paper used the term "zone of exclusion", which I could not confirm from a fetched page. The secondary source attributes "zone of uselessness" to Clean Architecture.
- Source: search result https://www.goodreads.com/notes/36239393-clean-architecture/6591213-mark-lennox/ca411d62-57a7-4afc-a0f9-e8e10e3a9496
- Confidence: medium
- Accessed: 2026-10-07

### Tension triangle
In Clean Architecture, the cohesion principles pull against each other in a triangle. REP and CCP are inclusive and make components larger. CRP is exclusive and makes components smaller. The architect picks a point inside the triangle. Martin advises favouring CCP early in a project, because ease of development matters more than reuse then. Only secondary summaries were checked, not the book.
- Source: https://www.besthub.dev/articles/key-takeaways-from-clean-architecture-a-practical-summary-31fabde23583 (and search results)
- Confidence: medium
- Accessed: 2026-10-07

### Tools
- JDepend (https://github.com/clarkware/jdepend): MIT licence, 28 commits, 9 open issues. The last commits are from 6 March 2020 ("Release 2.10", then a docs fix). It has had no release in more than five years, so treat it as unmaintained but stable. It reports Ca, Ce, A, I, D and cycles. Confidence: high.
- Structure101: acquired by SonarSource in 2024 (Matheson law firm announcement). Its core now sits behind SonarQube's architecture feature, which was in beta on SonarQube Cloud. Standalone Structure101 status in 2026 is unverified. Source: https://www.matheson.com/experience-highlights/sonarsource-sa-on-its-acquisition-of-structure101/ . Confidence: medium.
- jQAssistant: could not verify that it computes I/A/D (see below).
- ArchUnit does not compute these metrics (foundational knowledge, but it can enforce cycle-freeness and layer rules).
- Accessed: 2026-10-07

### CQS
Fowler credits Bertrand Meyer, who coined the term in "Object-Oriented Software Construction" (1st ed. 1988, 2nd ed. 1997; the edition years are foundational and unsourced). Queries return a result and have no observable side effects. Commands (modifiers) change state and return no value. Fowler notes that Meyer is strict about this, and that pragmatic exceptions exist, for example popping from a stack.
- Source: https://martinfowler.com/bliki/CommandQuerySeparation.html
- Confidence: high
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Name of normalized distance | asp.net blog: D' = abs(A+I-1), D = that / sqrt(2) | Clean Architecture and JDepend call the 0..1 value "D" | Naming varies; define explicitly in the docs |

## Could not verify
- Venue and publication status of the 1994 paper, and the "zone of exclusion" wording — queries tried: "OO Design Quality Metrics An Analysis of Dependencies", direct PDF fetch (connection refused/404) — recommendation: write with hedging ("dated 1994")
- "Zone of pain" wording attributed to a primary source — queries: "zone of pain" "zone of uselessness" Martin — recommendation: write with hedging, attribute to Clean Architecture ch. 14
- "Stability" C++ Report article (1997) and the 2002 book's coverage — queries: "Martin Stability C++ Report 1997" — recommendation: hedge
- jQAssistant support for these metrics, and a SonarQube plugin — query: "jQAssistant Java dependency metrics instability abstractness" — recommendation: drop, or mention only generically
- Standalone Structure101 availability in 2026 — recommendation: hedge ("acquired by Sonar in 2024")
- Whether a JDepend Maven plugin is current (a search snippet said jdepend-maven-plugin 2.2.0 had dependency updates; not verified) — recommendation: hedge

## Implications for the documentation
- Warn readers that "D" has two definitions, and use D = |A+I-1| (0..1) explicitly.
- Present JDepend as a stable but dormant tool (last release 2020). Suggest computing the metrics with a script, or leaning on ArchUnit cycle checks, rather than depending on a maintained tool.
- Do not claim ArchUnit computes the metrics.
