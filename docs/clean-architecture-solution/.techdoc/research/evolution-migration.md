---
topic: evolution-migration
chapters: []
date: 2026-10-07
---

# Research: modular monolith, architecture evolution, ADR, fitness functions, legacy migration

## Questions to answer
- [x] 1 Shopify — Westeinde, "Deconstructing the Monolith", 2019-02-21; modular monolith = single deployable, strictly enforced domain boundaries. Packwerk: latest release found v3.3.1 (2024-08-26), no deprecation notice seen.
- [x] 2 MonolithFirst — Fowler, 2015-06-03; Tilkov "Don't start with a monolith", 2015-06-09.
- [~] 3 Distributed monolith — Newman's meaning confirmed via secondary summary only; primary O'Reilly page returned 403.
- [x] 4 Nygard ADR — 2011-11-15; sections Title, Status, Context, Decision, Consequences.
- [~] 5 BEA fitness function — definition confirmed via O'Reilly snippet; edition years not verified by fetch.
- [~] 6 ISO/IEC 25010 — 2023 edition exists; full list of nine not verified from an accessible source (see below).
- [~] 7 Strangler Fig — 2001 Queensland trip, renamed, page dated 2024-08-22; the 2004 original date not confirmed.
- [x] 8 Branch by Abstraction — Fowler bliki 2014-01-07; term from Paul Hammant, concept credited to Stacy Curl.
- [x] 9 Seam — definition confirmed (Feathers 2004).
- [x] 10 Big Ball of Mud — Foote and Yoder, PLoP '97 (1997).
- [~] 11 ATAM — SEI/CMU, risk-mitigation/trade-off evaluation method; year not verified.

## Findings
### Shopify modular monolith
Westeinde's post (Shopify Engineering, 2019-02-21): about a decade-old Rails monolith with 1000+ engineers, high coupling between domains (billing, shipping, inventory). Shopify rejected microservices (multiple pipelines, infra overhead, latency, harder cross-service refactoring). Reorganised ~6,000 classes by business domain into components, kept a single deployment unit, and built an internal tool ("Wedge") to track isolation and flag violations. Short definition from the post: a system with all code in one application and strictly enforced boundaries between domains.
Follow-up: "Under Deconstruction: The State of Shopify's Monolith" (Philip Müller, 2020-09-16): 2.8M lines of Ruby; Packwerk (static constant-reference analysis, runs in PR workflow, minutes instead of an hour for the earlier call-graph tool) replaced the earlier tooling; Rails Engines used; Sorbet for contracts; 37 components with public entrypoints, Packwerk protecting ~one third; initial dependency graph so dense each component depended on over half of the others.
Packwerk status: GitHub releases page shows v3.3.1 dated 2024-08-26 as latest the fetch found, no deprecation notice; repo not shown as archived. I did not verify releases after Aug 2024 (page may be cached) - hedge as "maintained as of the last release checked".
- Source: https://shopify.engineering/deconstructing-monolith-designing-software-maximizes-developer-productivity ; https://shopify.engineering/shopify-monolith ; https://github.com/Shopify/packwerk/releases
- Confidence: high (articles), medium (Packwerk current status)
- Accessed: 2026-10-07

### MonolithFirst vs Tilkov
Fowler (2015-06-03): successful microservice systems typically began as large monoliths; greenfield microservices often ran into trouble. Reasons: YAGNI (is the product even useful yet?) and service boundaries are hard to get right early; a monolith lets you discover them. Options: well-modular monolith, extract edge services, rewrite, or coarse-grained services first. Credits Tilkov's feedback.
Tilkov (2015-06-09): do not start with a monolith if you aim for microservices; monoliths couple via shared platform, domain objects and persistence, and later decomposition is hard; best case is a second version of a well-understood system; avoid simplistic recipes.
- Source: https://martinfowler.com/bliki/MonolithFirst.html ; https://martinfowler.com/articles/dont-start-monolith.html
- Confidence: high
- Accessed: 2026-10-07

### Distributed monolith
Newman (as summarised in secondary coverage of his talks): many services that must be deployed together; complexity of distribution without independent deployability; independent deployability is the key goal; he calls modular monolith underrated. Primary text (Monolith to Microservices ch.1, O'Reilly) could not be fetched (403). Recommend citing the book generally ("Monolith to Microservices", 2019, ch.1; "Building Microservices" 2nd ed., 2021) without page-specific quotes.
- Source: https://oreilly.com/content/sam-newman-on-moving-from-monolith-systems-to-microservices ; https://www.infoq.com/news/2020/05/monolith-decomposition-newman/ (search snippets only)
- Confidence: medium
- Accessed: 2026-10-07

### ADR (Nygard)
Post dated 2011-11-15. Fetched summary lists Context, Decision, Status (proposed/accepted/deprecated/superseded), Consequences; the post also has a Title (ADR heading, "ADR N: ..."). Advice: short (1-2 pages), sequentially numbered in VCS (e.g. doc/arch/adr-NNN.md), numbers never reused, reversed decisions marked superseded, Decision written in active voice ("We will ...").
- Source: https://www.cognitect.com/blog/2011/11/15/documenting-architecture-decisions
- Confidence: high
- Accessed: 2026-10-07

### Fitness function / Building Evolutionary Architectures
Definition (O'Reilly BEA ch.2): an architectural fitness function gives an objective integrity assessment of some architectural characteristic(s). 2nd edition (O'Reilly ISBN 9781492097532) extends to data, applications and platforms and governance. Authors: Neal Ford, Rebecca Parsons, Patrick Kua; 2nd ed. adds Pramod Sadalage (foundational/search knowledge; years 2017 and 2022 not verified by fetch - O'Reilly page 403).
- Source: https://oreilly.com/library/view/building-evolutionary-architectures/9781492097532/ch02.html (via search snippet); https://www.thoughtworks.com/en-br/insights/books/building-evolutionaryarchitectures-second-edition
- Confidence: medium
- Accessed: 2026-10-07

### ISO/IEC 25010:2023
Standard exists as ISO/IEC 25010:2023 (product quality model, nine characteristics; ISO page 78176, 403 on fetch, confirmed via search results). The iso25000.com page confirms the renamed "Interaction capability" (sub-characteristics: appropriateness recognizability, learnability, operability, user error protection, user engagement, inclusivity, user assistance, self-descriptiveness) but I could only read page 1 of 2. From background knowledge (unverified here): the nine are Functional suitability, Performance efficiency, Compatibility, Interaction capability (was Usability), Reliability, Security, Maintainability, Flexibility (was Portability), Safety (new). The iso25000 fetch summariser output "Portability" and "Risk Mitigation" for items 8-9 but flagged them as inferred, so ignore. 2011 edition had eight (Usability, Portability, no Safety).
- Source: https://iso25000.com/index.php/en/iso-25000-standards/iso-25010 ; https://store.sfs.fi/en/isoiec-25010-2023
- Confidence: medium (list), high (existence of 2023 edition)
- Accessed: 2026-10-07

### Strangler Fig
Fowler's page (dated 2024-08-22 on the bliki) says the metaphor came from seeing strangler figs in Queensland rainforest in 2001; original post titled "Strangler Application", later retitled "Strangler Fig Application" to stress the botanical metaphor. Original 2004 post date and the year of the rename not stated in fetched text.
- Source: https://martinfowler.com/bliki/StranglerFigApplication.html
- Confidence: high (renaming, 2001 trip), low (2004, rename year)
- Accessed: 2026-10-07

### Branch by Abstraction
Fowler bliki 2014-01-07: technique for large changes in small steps while still releasing regularly. Term popularised by Paul Hammant (Trunk Based Development), concept credited to Stacy Curl. The 2007 date is not in the fetched text.
- Source: https://martinfowler.com/bliki/BranchByAbstraction.html
- Confidence: high (2014, credits), low (2007)
- Accessed: 2026-10-07

### Seam (Feathers)
"A seam is a place where you can alter behavior in your program without editing in that place." Each seam has an enabling point. Source book: Working Effectively with Legacy Code (2004, foundational). Confirmed via quote aggregators and article snippets, not a primary scan.
- Source: https://www.goodreads.com/quotes/12207770-a-seam-is-a-place-where-you-can-alter-behavior ; https://understandlegacycode.com/blog/key-points-of-working-effectively-with-legacy-code/
- Confidence: high
- Accessed: 2026-10-07

### Big Ball of Mud
Foote and Yoder, PLoP '97 (1997). A haphazardly structured, sprawling system whose organisation is driven by expediency over design, with unregulated growth and repeated expedient repair. They argue it is a common outcome of time/cost pressure and changing requirements, not incompetence; related patterns include Piecemeal Growth, Keep It Working, Reconstruction.
- Source: http://www.laputan.org/mud/
- Confidence: high
- Accessed: 2026-10-07

### ATAM
Developed at CMU's Software Engineering Institute: a stakeholder-driven, scenario-based method for evaluating an architecture against competing quality attributes, revealing trade-offs, sensitivity points and risks. Year not verified (background: SEI technical report by Kazman, Klein, Clements circa 2000; do not state without check).
- Source: https://en.wikipedia.org/wiki/Architecture_tradeoff_analysis_method
- Confidence: medium
- Accessed: 2026-10-07

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Shopify "Deconstructing the Monolith" | Westeinde, 2019-02-21 (introduces Wedge) | Müller, 2020-09-16 (Packwerk, status update) | Different articles; Packwerk belongs to the 2020 one, not 2019 |
| Monolith-first vs microservices-first | Fowler 2015-06-03 | Tilkov 2015-06-09 | Genuine industry split; record both |

## Could not verify
- Strangler Application original date 2004 and rename year 2019 — queries: fetch of bliki page — write with hedging (say "originally 'Strangler Application'; renamed later"; date of rename unverified).
- Branch by Abstraction by Hammant 2007 — drop year or hedge.
- ISO 25010:2023 full list of nine and sub-characteristics — queries: fetch iso25000, iso.org, search — write list with hedging or buy/consult the standard.
- BEA edition years (2017, 2022), Sadalage as co-author — hedge.
- ATAM year — hedge.
- Packwerk activity after Aug 2024 — hedge.
- Newman primary quote on distributed monolith — cite book generally.

## Implications for the documentation
- Do not attribute Packwerk to the 2019 Westeinde post; cite the 2020 Müller post for Packwerk.
- Present MonolithFirst and Tilkov as a genuine debate, not consensus.
- The ISO 25010 section should name 2023 edition and note renamed/new characteristics, with hedging until the list is verified.
- Strangler Fig: use the current name, mention former name, avoid a hard 2004/2019 date unless verified.
