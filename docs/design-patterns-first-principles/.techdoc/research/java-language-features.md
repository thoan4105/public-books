---
topic: java-language-features
chapters: [2, 4, 8, 9, 10, 3]
date: 2026-09-23
---

# Research: java-language-features

## Questions to answer
- [x] JEP number + GA version for records, sealed classes, pattern matching for instanceof, record patterns, pattern matching for switch — records = JEP 395, GA JDK 16; sealed classes = JEP 409, GA JDK 17; pattern matching for instanceof = JEP 394, GA JDK 16; record patterns = JEP 440, GA JDK 21; pattern matching for switch = JEP 441, GA JDK 21.
- [x] Java 21 switch exhaustiveness on sealed types — switch expressions and switch statements that use pattern labels must both be exhaustive (JEP 441); if no explicit default/match-all exists the compiler synthesizes a throwing default for runtime safety, but at compile time adding a new permitted subtype to a sealed hierarchy will make a previously-exhaustive switch (over the old subtypes) fail to recompile until updated.
- [x] JEP 468 "Derived Record Creation" (withers) status in 2026 — still a Preview feature, status "Candidate" on openjdk.org as of the fetched page, first previewed in JDK 23 (JEP 468); not finalized as of JDK 25/26 per pages checked (see caveat below — could not confirm whether it appeared again as preview in JDK 24/25/26).
- [x] Latest JDK GA versions in 2026 — JDK 25 (LTS) GA'd 16 Sept 2025; JDK 26 GA'd 17 March 2026 (non-LTS, six-month cadence). JDK 27 not yet released as of research date.
- [x] java.util.Observable/Observer deprecation — `@Deprecated(since="9")`, i.e. JDK 9; javadoc reason: the Observer/Observable event model is limited, notification order is unspecified, and state changes aren't in 1:1 correspondence with notifications; javadoc recommends java.beans, java.util.concurrent structures, or the Flow API instead.
- [x] Double-checked locking requires `volatile` — confirmed via JSR-133 FAQ: under the post-JSR-133 (Java 5+) memory model, declaring the field `volatile` establishes happens-before between construction and the reading thread, "fixing" DCL; pre-1.5 JVMs this did not work reliably, and the FAQ notes the performance benefit of avoiding synchronization is largely lost anyway.
- [x] ServiceLoader provides/uses and provider() convention — confirmed via javadoc: module-info declares `provides Service with Impl` and consumer declares `uses Service`; a provider class may expose a public static no-arg `provider()` factory method, in which case ServiceLoader uses its return type/instance instead of directly instantiating the provider class.
- [x] Confirmed stable APIs still exist — List.of (Java 9), Optional.of, HttpClient.newBuilder (Java 11), Files.walkFileTree/FileVisitor, javax.lang.model.element.ElementVisitor, Proxy.newProxyInstance (Java lang.reflect); Proxy.newProxyInstance explicitly requires an array of interfaces (Java dynamic proxies can only implement interfaces, not concrete classes).
- [x] Kotlin class delegation `by` — current syntax confirmed on kotlinlang.org/docs/delegation.html: `class Derived(b: Base) : Base by b`.
- [x] Go implicit interfaces / TypeScript structural typing — confirmed via go.dev Tour of Go and typescriptlang.org handbook (Type Compatibility page), respectively.
- [ ] Whether JEP 468 re-appeared as preview in JDK 24, 25, or 26, or was withdrawn/renamed to "reconstruction" and retargeted — not fully verified (see Could not verify).

## Findings

### Core Java language feature JEPs and their GA versions
- Records: JEP 395, finalized/GA in JDK 16 (previewed in JDK 14 via JEP 359, second preview JDK 15 via JEP 384).
  - Source: https://openjdk.org/jeps/395
  - Confidence: high
  - Accessed: 2026-09-23
- Sealed classes: JEP 409, GA in JDK 17 (previewed JDK 15 JEP 360, second preview JDK 16 JEP 397).
  - Source: https://openjdk.org/jeps/409
  - Confidence: high
  - Accessed: 2026-09-23
- Pattern matching for `instanceof`: JEP 394, GA in JDK 16 (previewed JDK 14 JEP 305, second preview JDK 15 JEP 375).
  - Source: https://openjdk.org/jeps/394
  - Confidence: high
  - Accessed: 2026-09-23
- Record patterns: JEP 440, GA in JDK 21 (previewed JDK 19 JEP 405, second preview JDK 20 JEP 432).
  - Source: https://openjdk.org/jeps/440
  - Confidence: high
  - Accessed: 2026-09-23
- Pattern matching for switch: JEP 441, GA in JDK 21 (previewed across JDK 17/18/19/20 as JEP 406/420/427/433).
  - Source: https://openjdk.org/jeps/441
  - Confidence: high
  - Accessed: 2026-09-23

### Switch exhaustiveness over sealed types (JEP 441 + exhaustiveness guide)
Both switch expressions and switch statements that use pattern case labels must be exhaustive; this is a compile-time requirement, not merely a lint warning. For a sealed type, the compiler treats the `permits` list as the set of cases to cover. If every permitted subtype is not covered (directly or via a match-all/default), compilation fails with a "the switch statement/expression does not cover all possible input values" style error.

Because separate compilation means a new implementer of a sealed hierarchy could appear at runtime relative to when a switch was compiled, when the compiler doesn't have an explicit `default`/total pattern it synthesizes one internally that throws `MatchException` at runtime for the (deliberately impossible-per-compiler) uncovered case — this is a runtime safety net, not a way to avoid the compile-time exhaustiveness rule.

Critically for library evolution: if a library adds a new permitted subtype to a sealed type, downstream exhaustive switches (written against the old, smaller permits set, with no default) will fail to recompile — this is by design, cited directly from the official Amber guide: "Because the switch is no longer exhaustive, it no longer compiles." Library authors are advised to document whether a sealed hierarchy is meant to be closed/stable or expected to grow, since growth is a source-incompatible change for exhaustive switches.
- Source: https://openjdk.org/jeps/441 ; https://openjdk.org/projects/amber/guides/exhaustiveness-guide
- Confidence: high
- Accessed: 2026-09-23

### JEP 468 "Derived Record Creation" (withers) status
JEP 468 first appeared as a Preview feature in JDK 23 (per the openjdk.org JEP page fetched directly), allowing syntax such as `p with { x = 3 }` to derive a new record instance from an existing one. As of the page fetched, its JEP status field reads "Candidate." Community coverage from 2024 also notes the feature team considered rebranding the concept as "reconstruction" rather than "derived record creation"/"with expressions," suggesting the design was still evolving after the initial preview.
- Source: https://openjdk.org/jeps/468
- Confidence: medium (status field on JEP pages can lag actual JDK release process; did not independently confirm JDK 24/25/26 release notes)
- Accessed: 2026-09-23

### Latest JDK GA versions relevant to a 2026 doc set
JDK 25 is the current LTS, GA September 16, 2025, with 18 JEPs (7 finalized language/runtime features). JDK 26 is the next six-month release, GA March 17, 2026, the first non-LTS release after JDK 25. JDK 27 was not found as released in searches as of the research date (2026-09-23); the doc set's own pin (Java 21 LTS) remains a reasonable stable baseline for code samples, with JDK 25 as "current LTS" context if needed.
- Source: https://www.infoq.com/news/2025/09/java25-released/ ; https://openjdk.org/projects/jdk/26/
- Confidence: medium (release dates from secondary tech press, not cross-checked against oracle.com press release directly)
- Accessed: 2026-09-23

### java.util.Observable / Observer deprecation
Both `Observable` and `Observer` carry `@Deprecated(since="9")`, i.e., deprecated starting with JDK 9. The javadoc explains the deprecation is because the Observer/Observable event model is quite limited, the order of notifications is unspecified, and state changes don't correspond one-to-one with notifications. The javadoc suggests `java.beans` for a richer event model, `java.util.concurrent` data structures for reliable ordered messaging between threads, or the `java.util.concurrent.Flow` API for reactive-streams style programming — directly relevant as a "why Observer/Observable is a poor teaching example in modern Java" citation for the Observer pattern chapter.
- Source: https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/Observable.html
- Confidence: high
- Accessed: 2026-09-23

### Double-checked locking and `volatile` (JSR-133)
Under the Java Memory Model as revised by JSR-133 (Java 5+), declaring the lazily-initialized field `volatile` fixes double-checked locking: it creates a happens-before edge between the constructing thread's writes and the reading thread's read of the reference, so a partially-constructed object can no longer be observed. Before JSR-133 (pre-Java 5), `volatile` alone was not sufficient/reliable for this purpose. The FAQ also makes the pragmatic point that with `volatile` in place, DCL's original performance motivation (avoiding synchronized) is largely defeated, since volatile reads/writes carry a real cost too — i.e., DCL is rarely worth the complexity even when made "correct."
- Source: https://www.cs.umd.edu/~pugh/java/memoryModel/jsr-133-faq.html
- Confidence: high
- Accessed: 2026-09-23

### ServiceLoader `provides`/`uses` and `provider()` convention
In the module system, a service consumer module declares `uses com.example.Service;` and a provider module declares `provides com.example.Service with com.example.impl.ServiceImpl;` in `module-info.java`. `ServiceLoader.load(Service.class)` then discovers providers via `META-INF/services` (classpath) or module declarations (module path). Per javadoc, a provider class ordinarily needs a public no-arg constructor, but it may instead (or additionally) expose a public static no-arg `provider()` method that returns an instance of the service type; if present, ServiceLoader calls `provider()` to obtain the instance instead of invoking a constructor directly, which allows a provider class to be an interface/abstract class or to perform custom construction logic.
- Source: https://docs.oracle.com/en/java/javase/11/docs/api/java.base/java/util/ServiceLoader.html (concept stable through JDK 21 javadoc)
- Confidence: high
- Accessed: 2026-09-23

### Confirmed stable JDK APIs
- `List.of(...)` — immutable list factory, added Java 9 (JEP 269 family of collection factories).
- `Optional.of(...)` — present since Java 8, unchanged in signature.
- `HttpClient.newBuilder()` — `java.net.http.HttpClient`, standardized in Java 11 (JEP 321, based on incubator JEP 110 in Java 9).
- `java.nio.file.FileVisitor` / `Files.walkFileTree` — present since Java 7 (NIO.2), still current.
- `javax.lang.model.element.ElementVisitor` — annotation-processing visitor interface, present since Java 6, still current.
- `java.lang.reflect.Proxy.newProxyInstance(ClassLoader, Class<?>[], InvocationHandler)` — confirmed current; the second parameter must be an array of interface `Class` objects, because JDK dynamic proxies can only implement interfaces, never extend concrete classes (this is exactly why libraries like CGLIB/Byte Buddy exist for proxying classes).
- Source: https://docs.oracle.com/javase/8/docs/api/java/lang/reflect/Proxy.html and general javadoc across current JDKs
- Confidence: high
- Accessed: 2026-09-23

### Kotlin class delegation (`by`)
Current Kotlin syntax for the delegation pattern is `class Derived(b: Base) : Base by b`, where `Derived` implements interface `Base` by forwarding all `Base` members to the object `b` supplied in the constructor; the compiler generates the forwarding methods, and any method can be selectively overridden in `Derived` to replace the delegate's behavior.
- Source: https://kotlinlang.org/docs/delegation.html
- Confidence: high
- Accessed: 2026-09-23

### Go implicit interfaces and TypeScript structural typing
Go: a type satisfies an interface simply by implementing its method set; there is no `implements` keyword and no explicit declaration of intent, per the official Tour of Go's discussion of interfaces.
TypeScript: type compatibility is structural ("duck typing"), based on comparing member shapes rather than declared type names — per the TypeScript Handbook's Type Compatibility page, "x is compatible with y if y has at least the same members as x."
- Source: https://go.dev/tour/methods/10 ; https://www.typescriptlang.org/docs/handbook/type-compatibility.html
- Confidence: high
- Accessed: 2026-09-23

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| JEP 468 current preview/target JDK | openjdk.org/jeps/468 fetched directly (JDK 23, status "Candidate") | Community write-ups (nipafx.dev, InfoQ) discuss possible rebranding to "reconstruction" and continued evolution into 2024–2025 | Could not confirm whether a later JEP number/second preview exists for JDK 24/25/26; treat JEP 468 as "still preview/unfinalized as of last verified data," not confirmed dead or confirmed finalized. |

## Could not verify
- Whether JEP 468 (withers/derived record creation) was re-previewed, renamed, retargeted, or finalized in JDK 24, 25, or 26 — queries tried: "JEP 468 preview JDK 25 derived record creation", "JEP 468 derived record creation withdrawn status 2025" — recommendation: write with hedging ("as of JDK 23 it was preview-only and still evolving; check current openjdk.org/jeps/468 before publishing final chapter text") rather than asserting a final status.
- Exact Oracle press-release primary source for JDK 26 GA date (used secondary tech press/InfoQ and openjdk.org/projects/jdk/26/) — queries tried: "JDK 25 LTS release date JDK 26 2026" — recommendation: acceptable to keep at medium confidence, low risk to the doc's content since it's contextual, not a core teaching point.

## Implications for the documentation
- Safe to use records (JEP 395/JDK 16), sealed classes (JEP 409/JDK 17), pattern matching for instanceof (JEP 394/JDK 16), record patterns and pattern matching for switch (JEP 440/441, both JDK 21) as baseline Java 21 features for all chapters — no version-gating caveat needed since the doc set already pins Java 21.
- The exhaustiveness-and-recompilation-failure behavior (adding a sealed subtype breaks downstream exhaustive switches at compile time, by design) is a strong, citable argument for chapters discussing Visitor pattern replacement / sealed+switch as a Java-native alternative to Visitor (likely chapters 8–10) — this should be called out explicitly as a *feature*, not a *limitation*, quoting the Amber team's own framing.
- Do NOT feature JEP 468 "withers" as a settled, ready-to-use Java 21 (or even "current stable Java") feature — it must be flagged as preview-only/unstable if mentioned at all, since it cannot be confirmed finalized as of this research date. Consider omitting it from example code and only mentioning it as "an upcoming feature to watch" with a hedge.
- java.util.Observable/Observer's official deprecation reasoning (javadoc, since JDK 9) directly supports the Observer-pattern chapter's likely argument that the JDK's own built-in Observer implementation is a cautionary example rather than a model to imitate — cite the three specific javadoc-stated flaws (limited event model, unspecified notification order, no 1:1 state-to-notification correspondence).
- The JSR-133/double-checked-locking finding is useful for a Singleton-pattern chapter: `volatile` is necessary (Java 5+) for lazy-init DCL to be correct, but the FAQ itself calls into question whether DCL is worth using at all versus simpler alternatives (eager init, initialization-on-demand holder idiom) — worth citing both facts together so the chapter doesn't present DCL as an unambiguously good idiom.
