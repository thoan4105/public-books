---
topic: practice-sources
chapters: [3, 4, 6, 7, 11]
date: 2026-09-23
---

# Research: practice-sources (books/articles/libraries used as references in "Design Pattern từ bản chất")

## Questions to answer
- [x] SOLID origin (Martin 2000 paper, Feathers ~2004 acronym) and DIP 1996 article — verified, see findings.
- [x] Fowler "IoC Containers and the DI pattern" (Jan 2004) — URL, stance on Service Locator vs DI — verified.
- [x] Mark Seemann "Service Locator is an Anti-Pattern" (2010) — URL and core argument — verified.
- [x] Effective Java 3rd ed. item numbers/titles (1, 2, 3, 18, 19) — verified.
- [x] Kerievsky "Refactoring to Patterns" (2004) core thesis — verified.
- [x] Fowler "Refactoring" 2nd ed. catalog names (6 refactorings) — verified, all present with exact spelling.
- [x] SLF4J 2.x ServiceLoader mechanism, NOP fallback, "facade" framing — verified.
- [ ] JDBC Bridge pattern — only medium-confidence sources found (one book: Metsker's "Design Patterns Java Workbook"); no GoF-level authority confirms it explicitly.
- [ ] Collections.unmodifiableList as Decorator vs Proxy — sources conflict and none are top-tier authoritative (mostly blogs/Medium).
- [x] YAGNI origin (XP community, Kent Beck at C3 project per Fowler; Ron Jeffries is a co-founder of XP and separately credited by other sources) and martinfowler.com/bliki/Yagni.html (2015) distinction — verified with a nuance (see below).

## Findings

### SOLID principles: origin and acronym
Robert C. Martin's 2000 paper "Design Principles and Design Patterns" (self-published, available on his site and mirrored at objectmentor.com and utu.fi) introduced the five principles that would later become SOLID, framing them as a response to "software rot" — code that becomes rigid, fragile, and hard to change over time. The paper itself does not use the word "SOLID"; multiple secondary sources (Wikipedia "SOLID" article, Michael Feathers' own recollection cited in blog secondary sources) state that Michael Feathers coined the acronym "SOLID" around 2004 after noticing the five principle names' initials spelled it out. I could not fetch Feathers' primary statement directly (no dated original post found), so this attribution rests on Wikipedia and derivative-source consensus rather than a fetched primary source.

The Dependency Inversion Principle specifically was first published by Martin as "The Dependency Inversion Principle," a column in the C++ Report, May 1996 (the third of his "Engineering Notebook" columns). Its two classic statements are:
1. High-level modules should not depend on low-level modules. Both should depend on abstractions.
2. Abstractions should not depend on details. Details should depend on abstractions.
- Source: https://staff.cs.utu.fi/~jounsmed/doos_06/material/DesignPrinciplesAndPatterns.pdf ; https://www.cs.utexas.edu/~downing/papers/DIP-1996.pdf ; https://en.wikipedia.org/wiki/SOLID
- Confidence: high (2000 paper and 1996 DIP article, both located as PDFs of the original text); medium (Feathers/2004 acronym attribution, based on secondary sources only)
- Accessed: 2026-09-23

### Martin Fowler — "Inversion of Control Containers and the Dependency Injection pattern"
Published 23 January 2004 at martinfowler.com/articles/injection.html. Fowler treats both Service Locator and Dependency Injection as legitimate decoupling techniques — both remove a hard-wired dependency on a concrete implementation. The distinguishing factor is who initiates the wiring: with Service Locator, the consuming class actively asks a locator object for the service it needs (an explicit dependency on the locator itself); with Dependency Injection, the class never asks for anything — the needed collaborator is handed to it from outside, which is why Fowler frames DI as an instance of "Inversion of Control." Fowler's own leaning at the time was mild: he found Service Locator simpler for application code, but recommended DI for reusable/framework code that must not impose a locator dependency on unknown consumers.
- Source: https://martinfowler.com/articles/injection.html
- Confidence: high
- Accessed: 2026-09-23

### Mark Seemann — "Service Locator is an Anti-Pattern"
Published 3 February 2010 on Seemann's ploeh blog. Core argument: Service Locator hides a class's true dependencies — the class's constructor/API signature no longer reveals what it needs, because at runtime it reaches into the locator to pull out collaborators. This breaks the principle that dependencies should be explicit and discoverable from a type's public API, and makes missing dependencies a runtime failure instead of a compile-time one. Seemann recommends Dependency Injection (constructor injection) instead, and suggests an injected Abstract Factory for cases needing short-lived/dynamically parameterized objects, since a factory is strongly typed (you can only ask for the specific types it is declared to produce) unlike a generic locator.
- Source: https://blog.ploeh.dk/2010/02/03/ServiceLocatorisanAnti-Pattern/
- Confidence: high
- Accessed: 2026-09-23

### Effective Java, 3rd Edition (Joshua Bloch, 2018) — relevant item numbers
- Item 1: "Consider static factory methods instead of constructors."
- Item 2: "Consider a builder when faced with many constructor parameters."
- Item 3: "Enforce the singleton property with a private constructor or an enum type."
- Item 18: "Favor composition over inheritance" — warns that implementation inheritance breaks encapsulation because a subclass depends on the superclass's internal implementation details, which can change across releases and silently break the subclass; recommends composition + forwarding (wrapper classes) instead.
- Item 19: "Design and document for inheritance or else prohibit it" — a class must document precisely how its public/protected methods use overridable methods (order, effects) if it is meant to be safely subclassed; otherwise inheritance should be prevented (e.g., via `final` or private constructors with static factories).
- Source: publisher/O'Reilly table of contents (https://www.oreilly.com/library/view/effective-java-3rd/9780134686097/contents.xhtml) cross-checked against multiple item-by-item community summaries
- Confidence: high (item numbers/titles are consistent across the O'Reilly TOC and independent chapter-by-chapter summaries)
- Accessed: 2026-09-23

### Joshua Kerievsky — "Refactoring to Patterns" (2004)
Core thesis: design patterns should generally be reached incrementally, through a sequence of small, safe refactorings applied to working code, rather than designed in up front. Kerievsky calls these "pattern-directed refactorings" and explicitly treats the relationship as bidirectional: code can be refactored *toward* a pattern as new requirements justify its flexibility, and just as validly refactored *away from* a pattern when it turns out to be unnecessary overhead (over-engineering). This directly complements the GoF catalog by giving a process (evolutionary, refactoring-driven) for introducing or removing patterns, instead of treating patterns as decisions made only at initial design time.
- Source: https://www.industriallogic.com/papers/rtp015.pdf (excerpt/paper by Kerievsky); publisher page: Addison-Wesley/Pearson (https://www.pearson.com — book: Refactoring to Patterns, ISBN 0321213351)
- Confidence: high
- Accessed: 2026-09-23

### Martin Fowler, "Refactoring," 2nd Edition (2018) — catalog names
All six refactoring names requested are present with the exact stated spelling in the online catalog that accompanies the 2nd edition:
"Replace Superclass with Delegate," "Replace Subclass with Delegate," "Inline Class," "Replace Conditional with Polymorphism," "Replace Type Code with Subclasses," "Collapse Hierarchy." Note: "Replace Superclass with Delegate" and "Replace Subclass with Delegate" are new/renamed refactorings introduced in the 2nd edition (replacing older, more inheritance-centric refactorings from the 1999 1st edition), reflecting Fowler's own updated preference for composition over inheritance in that edition.
- Source: https://refactoring.com/catalog/
- Confidence: high
- Accessed: 2026-09-23

### SLF4J 2.x provider discovery and "facade" framing
SLF4J's project name expands to "Simple Logging Facade for Java," and the project explicitly describes itself as a facade that lets the actual logging framework (Logback, java.util.logging, Log4j, etc.) be plugged in at deployment time without changing calling code — this is the textbook Facade-pattern framing used throughout slf4j.org's own materials.
As of SLF4J 2.0.0, the discovery mechanism changed: slf4j-api no longer uses the old `StaticLoggerBinder` static-binding mechanism (used in the 1.7.x line); instead it uses `java.util.ServiceLoader` to locate an implementation of `SLF4JServiceProvider`, declared via `META-INF/services/org.slf4j.spi.SLF4JServiceProvider`. This was true since SLF4J 1.6 in spirit (a "no provider found" fallback existed) and is confirmed to continue in the 2.0.x line: if no provider is found via ServiceLoader, slf4j-api falls back to a no-operation (NOP) implementation rather than throwing an error — logging calls become silent no-ops. Note that 1.7.x-only providers are incompatible with the 2.0.x api and vice versa, because the discovery mechanisms differ.
- Source: https://www.slf4j.org/faq.html
- Confidence: high
- Accessed: 2026-09-23

### JDBC DriverManager/Driver as a Bridge-pattern example
This attribution appears widely in secondary/tutorial-quality sources (blogs, tutorial sites) describing JDBC's DriverManager/Driver separation as decoupling an abstraction (the JDBC API surface an application codes against) from its implementation (vendor-specific Driver implementations), which matches the definition of the Bridge pattern. I found one book-level source explicitly using JDBC to teach the Bridge pattern: Steven John Metsker, "Design Patterns Java Workbook" (Addison-Wesley), whose chapter on "responsibility patterns" reportedly uses JDBC as its running example for Bridge. However, I could not confirm this by fetching the book's actual text (only a publisher/Amazon description was found), and I found no reference to JDBC-as-Bridge in the GoF book itself (unsurprising, since JDBC postdates GoF) or in Oracle's own JDBC architecture documentation.
- Source: https://www.amazon.com/Design-Patterns-Workbook-Steven-Metsker/dp/0201743973 (book existence/description only, not full text); multiple tutorial sites (lower authority, not individually cited here)
- Confidence: low-medium — the "textbook" claim rests on a book description, not a fetched excerpt; the pattern-fit reasoning itself (decoupling abstraction from implementation) is sound and matches Bridge's canonical definition.
- Accessed: 2026-09-23

### java.util.Collections.unmodifiableList — Decorator or Proxy?
Sources disagree, and none of the sources found are top-tier authoritative (no GoF citation, no official Java documentation, no recognized pattern-book citation was located; all found sources were blogs, Medium articles, or dev community posts). One line of reasoning classifies it as Decorator because it wraps a `List` and returns another `List` adding behavior (structurally identical to a Decorator). Another line of reasoning classifies it as (protection) Proxy because its purpose is to *restrict* access (block mutation) rather than to *add* new behavior, and because a Proxy's typical role is controlling access to an object rather than layering on responsibilities. Given the reasoning invoked in both cases is intent-based rather than structural (Decorator and Proxy are structurally nearly identical in the GoF UML), and given no authoritative source resolves it, this should be treated as an open/contested classification rather than fact.
- Source: none of sufficient authority found — see "Could not verify"
- Confidence: low
- Accessed: 2026-09-23

### YAGNI origin
On martinfowler.com/bliki/Yagni.html (published 26 May 2015), Fowler attributes the coining of the phrase to Kent Beck on the C3 (Chrysler Comprehensive Compensation) project — the original Extreme Programming project — recounting that Chet Hendrickson would propose future capabilities and Kent Beck would respond "you aren't going to need it." Fowler does not, in this specific article, credit Ron Jeffries with coining the term; however, Ron Jeffries is one of the three founders of Extreme Programming (with Kent Beck and Ward Cunningham) and is independently credited elsewhere (Wikipedia's "You aren't gonna need it" article, and the co-authored book "Extreme Programming Installed" by Jeffries, Anderson, and Hendrickson) as having articulated and popularized the principle. So: YAGNI is unambiguously an XP-community principle; the specific "who said it first" attribution varies between Kent Beck (per Fowler) and the broader XP founding group including Jeffries (per other sources) — treat as a shared/joint origin within XP rather than a single named inventor.

On the presumptive-features distinction: Fowler states YAGNI applies specifically to capability built in anticipation of a future, presumed need — not to the general practice of keeping code easy to change. He explicitly separates "enabling practices" (refactoring, self-testing code, continuous delivery, i.e., investments that keep the cost of future change low) from "presumptive features" (functionality built speculatively ahead of an actual current requirement). Investing in the former is not a YAGNI violation — in fact it's what makes YAGNI safe to practice — while building the latter is what YAGNI advises against.
- Source: https://martinfowler.com/bliki/Yagni.html ; https://en.wikipedia.org/wiki/You_aren%27t_gonna_need_it
- Confidence: high (article content); medium (single-inventor attribution, since sources vary between Beck and Jeffries/XP group)
- Accessed: 2026-09-23

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Who coined/first said YAGNI | martinfowler.com/bliki/Yagni.html — Kent Beck (recounted anecdote with Chet Hendrickson on C3) | Wikipedia "You aren't gonna need it" / "Extreme Programming Installed" (Jeffries, Anderson, Hendrickson) — associates the phrase with XP's founding trio, esp. Ron Jeffries | Treat as joint/XP-community origin; do not name a single sole inventor without hedging |
| Collections.unmodifiableList classification | Several dev blogs — "Decorator" (wraps List, forwards calls) | Several other dev blogs — "Proxy" (restricts/controls access, doesn't add behavior) | No authoritative (GoF/official docs) source found either way; present as an open/contested classification, not fact |

## Could not verify
- Michael Feathers personally coining "SOLID" in ~2004, from a primary source in his own words — queries tried: "Michael Feathers coined SOLID acronym", (attempted direct search for a dated Feathers blog/post but none surfaced) — recommendation: write with hedging ("thường được cho là", i.e., "commonly attributed to") and cite Wikipedia rather than presenting as an established primary-sourced fact.
- JDBC DriverManager/Driver as a canonical, book-verified Bridge-pattern example — queries tried: "JDBC DriverManager Driver Bridge pattern example", "\"Design Patterns\" JDBC Bridge pattern real-world example book" — recommendation: usable with hedging (cite Metsker's book by title/description, note it is a commonly cited teaching example) but do not claim GoF or Oracle endorse this framing.
- Collections.unmodifiableList as specifically Decorator (or specifically Proxy) — queries tried: "Collections.unmodifiableList Decorator pattern Java", "\"unmodifiableList\" Proxy pattern not decorator" — recommendation: drop the strong claim; if mentioned in the doc, present both views and note the ambiguity is intrinsic (Decorator and Proxy share structure; only intent differs, and intent here is genuinely debatable).

## Implications for the documentation
- The SOLID "Feathers coined the acronym" claim and the "single inventor of YAGNI" claim should both be phrased as commonly-repeated attributions rather than hard facts, since neither was traceable to a fetched primary source.
- The JDBC-as-Bridge and unmodifiableList-as-Decorator/Proxy examples are popular in tutorials but are not GoF- or vendor-documented; if chapter 6/7 use them as illustrative "spot the pattern in the JDK" examples, they should be flagged as illustrative/debatable rather than canonical, or replaced with a more unambiguous JDK example (e.g., `java.io` stream wrapping is a much more solidly-sourced Decorator example, and `java.sql.Connection`/vendor-Driver split is the safer framing for Bridge than DriverManager specifically).
- Nothing found here overturns the assumption that Fowler (DI/Yagni/Refactoring), Bloch (Effective Java), Kerievsky, Martin (SOLID/DIP), Seemann, and SLF4J's own docs are legitimate primary references for the doc set's chapters 3, 4, 6, 7, 11 — all core citations for those authors/works check out.
