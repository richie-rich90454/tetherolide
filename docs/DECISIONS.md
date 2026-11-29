# Architectural Decisions

| Decision | Rationale | Date |
|---|---|---|
| Package namespace `com.tetherolide` | No GitHub organization or domain was established in the repository. | 2026-11-29 |
| Single Maven project, `--release 17`, JavaFX 21.0.10 | Guarantees Java 17 compatibility while developing on JDK 25; JavaFX 21 is the specified Java 17 baseline. | 2026-11-29 |
| JavaFX platform classifier via OS Maven profiles | OpenJFX publishes separate native artifacts; no second UI implementation is introduced. | 2026-11-29 |
| H2 2.5.252 (MPL 2.0 option) | Version pinned by the specification; dual-license notices preserved in `licenses/`. | 2026-11-29 |
| Jackson Core only | Streaming JSON satisfies memory goals without databind footprint. | 2026-11-29 |
| JUnit Jupiter 5.14.5 | Latest stable line compatible with Java 17; milestones excluded. | 2026-11-29 |
| Named callback classes instead of lambdas | Mandatory AP CSA syntax policy; enforced by `ApCsaSyntaxTest`. | 2026-11-29 |
| Provider profiles are data, not Java enums | New models must never require a software update. | 2026-11-29 |
| Encrypted credential fallback | Native OS credential services require platform-specific dependencies and are kept as explicit hooks; plaintext is never persisted. | 2026-11-29 |
| Native harness is the default | External harnesses are optional adapters, never prerequisites. | 2026-11-29 |
