# Architectural Decisions

| Decision | Rationale | Date |
|---|---|---|
| Package namespace `com.tetherolide` | No GitHub organization or domain was established in the repository. | 2026-11-29 |
| Single Maven project, `--release 17`, JavaFX 21 | Guarantees Java 17 compatibility while developing on JDK 25; JavaFX 21 is the specified Java 17 baseline. | 2026-11-29 |
| Pin JavaFX 21.0.13.1 as the current 21.x baseline | Supersedes the initial 21.0.10 pin and its stale security-version finding; retain a fresh advisory review as a release gate. | 2026-12-06 |
| JavaFX platform classifier via OS Maven profiles | OpenJFX publishes separate native artifacts; no second UI implementation is introduced. | 2026-11-29 |
| H2 2.5.252 (MPL 2.0 option) | Version pinned by the specification; dual-license notices preserved in `licenses/`. | 2026-11-29 |
| Jackson Core only | Streaming JSON satisfies memory goals without databind footprint. | 2026-11-29 |
| JUnit Jupiter 5.14.5 | Latest stable line compatible with Java 17; milestones excluded. | 2026-11-29 |
| Named callback classes instead of lambdas | Mandatory AP CSA syntax policy; enforced by `ApCsaSyntaxTest`. | 2026-11-29 |
| Provider profiles are data, not Java enums | New models must never require a software update. | 2026-11-29 |
| Encrypted credential fallback | Keep a recoverable encrypted store for unavailable native vaults and failed migrations; plaintext is never persisted. | 2026-11-29 |
| Native credential adapters | Use Windows Credential Manager, macOS Keychain, and Linux Secret Service through JNA or `secret-tool`; migrate only after native read-back succeeds and retain the encrypted fallback on failure. | 2026-12-06 |
| Native harness is the default | External harnesses are optional adapters, never prerequisites. | 2026-11-29 |
| Icon rail with contextual header and centered thread | Gives every environment a predictable, responsive shape without a second UI implementation; verified at 640-1440 px. | 2026-11-29 |
| Markdown rendered with JavaFX TextFlow | Avoids WebView and browser engines while still supporting code, lists, links, and headings. | 2026-11-29 |
| OAuth endpoints are user-supplied | No provider flow is enabled without documented URLs; avoids inventing proprietary auth behavior. | 2026-11-29 |
| Import and branch operations write search postings atomically | Keeps indexed search consistent with stored conversations without a second transaction. | 2026-11-29 |
| Model comparison is bounded at two concurrent sides | Improves latency without unbounded thread or queue growth. | 2026-11-29 |
| Restore requires a distinct target directory and verified manifest | Prevents overwriting a live database with unverified files. | 2026-11-29 |
| Propose revising warm GUI RSS target from 180 MiB to 384 MiB on Windows/JDK 25/JavaFX 21 | Two independent measurements (JFR and working set) showed 220-382 MiB for a live JavaFX window; the original figure is not achievable with these runtime components without arbitrary JVM flags. Evidence in `PERFORMANCE_RESULTS.md`; requires release review. A later 30-sample warm-idle run measured 305.695-305.746 MiB working set, again above 180 MiB and below 384 MiB; the proposal is unchanged. A 2026-12-19 run of the packaged image with the current launcher options (Serial GC, `-Xmx192m`, software Prism) measured 186.7-188.2 MiB working set over 5 runs (median 187.5) and 41.2-41.6 MiB heap used: the 96 MiB heap target is met, and 180 MiB is missed by 6.7-8.2 MiB, outside the at-most-1.5 MiB run spread. `-XX:ActiveProcessorCount=1` (-0.7 MiB), `-Xmx128m` (-0.5 MiB), `-Xms16m` (+4.8 MiB) and the hardware pipeline (+114.9 MiB) did not help. Recommendation: keep the current launcher options and retain 384 MiB as the proposed Windows target; do not force 180 MiB with arbitrary flags. | 2026-11-30 |
| Do not adopt the official Java MCP SDK | The repository's own bounded MCP client already implements the required JSON-RPC surface (stdio, HTTP/SSE, resources, prompts, notifications, reconnect) with explicit size limits and no new dependency; the SDK was evaluated and would add a transitive dependency tree without a capability the product lacks. Revisit if a future MCP revision needs features only the SDK implements. | 2026-12-19 |
| Claude Code is integrated through its headless CLI, not the Agent SDK | The Agent SDK is a Node/Python library and this is a Java application; the documented headless CLI is the supported, version-checked interface and keeps the integration out-of-process. Revisit only if Anthropic publishes an official Java SDK. | 2026-12-19 |
