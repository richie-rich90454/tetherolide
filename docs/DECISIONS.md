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
| Keep the 180 MiB warm GUI RSS target and continue optimizing; the 384 MiB proposal is withdrawn | User decision on 2026-12-20: keep 180 MiB instead of raising the target. Re-measurement of the packaged image (5 runs x 5 samples per variant) showed most launcher options only lower the working set by paging private memory out: `-XX:MaxDirectMemorySize=16m` gave 171.7 MiB RSS but 190.1 MiB private bytes (baseline 187.4 / 160.1), and `-XX:ReservedCodeCacheSize=32m` gave 180.4 MiB RSS but 191.0 MiB private. `-XX:TieredStopAtLevel=1` was the only real reduction (172.0 MiB RSS, 148.4 MiB private) and is now shipped; the rebuilt image measures 171.9 MiB median (three of five runs at 171.5, two at 188.5). `-XX:ActiveProcessorCount=1`, `-Dprism.lcdtext=false`, `-XX:MetaspaceSize=32m` and CDS (the jlink runtime has no archive; dumping one saves about 3 MiB) gave no further gain, and the view-cache bound stays at 3. The 96 MiB heap target remains met (41.7 MiB used). The RSS target is met on the median, not in every run; evidence in `PERFORMANCE_RESULTS.md`. | 2026-12-20 |
| Do not adopt the official Java MCP SDK | The repository's own bounded MCP client already implements the required JSON-RPC surface (stdio, HTTP/SSE, resources, prompts, notifications, reconnect) with explicit size limits and no new dependency; the SDK was evaluated and would add a transitive dependency tree without a capability the product lacks. Revisit if a future MCP revision needs features only the SDK implements. | 2026-12-19 |
| Claude Code is integrated through its headless CLI, not the Agent SDK | The Agent SDK is a Node/Python library and this is a Java application; the documented headless CLI is the supported, version-checked interface and keeps the integration out-of-process. Revisit only if Anthropic publishes an official Java SDK. | 2026-12-19 |
