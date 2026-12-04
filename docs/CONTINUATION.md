# Continuation

## Current state

Last verified run: 2026-12-04, on the committed tree — commit `ca33e88` (workspace/integrations changes) plus the screenshot refresh `02c10be` — Windows 11 x64, Oracle JDK 25.0.1, Maven 3.9.14, JavaFX 21.0.13.1, classifier `win`. `scripts/verification/prove.ps1`, run from the repository root with `JAVA_HOME=C:\Program Files\Java\jdk-25`, completed all nine steps with exit 0 and `[prove] RESULT: PASS - 9 steps`: tests 133 s, classpath 3 s, lint 5 s, benchmarks 80 s, screenshots 17 s, jar 4 s, package-windows 8 s, copy-notices 1 s, parity 1 s. Its Maven step ran `mvn -B clean test`: **383 tests, 0 failures, 0 errors, 6 skips, BUILD SUCCESS**. A separate `mvn -B clean test-compile` also succeeded with zero compiler warnings under `-Xlint:all -Werror`. The six skips are four environment-gated live-provider tests (`LiveModelDiscoveryTest` 1, `LiveProviderSmokeTest` 3), one Windows read-only-directory assumption (`DiskFailureTest`), and one gated budget probe (`BudgetProbeTest`, `-Dtetherolide.budget.enabled=true`); details and the `MemoryBudgetProbe` discovery caveat are in `TEST_RESULTS.md`. Earlier 2026-11-30 proof attempts failed during concurrent source edits (a `-Werror` promotion of a `this-escape` warning, missing symbols in `ChatView.java`, and a symlink-path backup test later removed); those are historical and none weakened a check.

JavaFX is pinned to the latest stable 21.x (21.0.13.1): both the default and `javafx25` profiles compile, and JDK 25.0.1 and Temurin JRE 17.0.21.1 classpath launches of the default profile stayed alive 10 seconds with no exceptions (`RUNTIME_COMPATIBILITY.md`). Earlier visual checks at 640, 900, 1280 and 1440 pixels are recorded from a prior pass. The proof run rebuilt a Windows jlink runtime and jpackage app-image under `target/dist/Tetherolide`, staged 16 notice files into each parity root, and passed `verify-parity.ps1` with 25 vs 25 tracked files and 9 jars compared (`ACCEPTANCE_PROOF.md`).

## Verified since the previous audit

Chat prompt persistence and regeneration through real branches; persisted projects with Edit workspace selection and V3 migration; bounded native planning with resume; bounded Git conflict analysis; provider routing policy tests; OpenCode HTTP and Claude Code CLI adapter tests; JavaFX-thread I/O offloading with bounded stream buffers and queues. Verified in the current 383-test run: HTTP MCP and stdio (16 tests), plugins with tools and stdio/HTTP/WebSocket transports (40 tests in the earlier tree, with new discovery coverage), diagnostics sources and credential-safe bounded error history (4 tests, sampling moved off the FX thread), startup recovery notices in state and `AgentsView` (5 tests), context summarization/retrieval wired into `ContextBuilder`, `ChatView` and `AgentExecutionTask` (9 tests), UI accessibility helpers wired into `MainShell`, plugin `tokenReference` resolution into remote transports, off-thread unreferenced-attachment cleanup, and the live `ConversationRepository` indexer with NFKD folding and token positions (`SearchServiceTest`, 9 tests). The SVG catalog covers all 12 FULL_PLAN §18.1 categories (119 files), and distribution notices plus the parity script are recorded as verified.

Newly verified since the last docs pass:

- Reproducible proof script — `scripts/verification/prove.ps1` checks `JAVA_HOME`, runs `mvn -B clean test`, resolves the test-scope classpath, compiles all main and test sources with direct `javac -Xlint:all -Werror`, then runs the benchmark, screenshot and Windows packaging scripts with bounded waits and a compact `[prove]` exit summary. Its final-tree run passed 9/9 steps; `ACCEPTANCE_PROOF.md` records the exact commands and output. A separate `mvn -B clean test-compile` also succeeded; no compiler warnings were reported by Maven or javac.
- Screenshots — `capture.ps1` regenerated and validated 14 PNGs (11 dark 1440x900 views, one light 1440x900, one 700x620 narrow chat and one 256x256 favicon preview) by signature, minimum size and exact dimensions. This is a file-level check, not a visual review.
- Per-profile compatibility matrix — `ProviderCompatibilityMatrixTest` runs for every profile in `profiles.json` against a local fixture (discovery, streaming completion, error path); results in `PROVIDER_COMPATIBILITY.md`. Adapter-family fixture PASS only, not live-provider verification.
- Cached process RSS — `CachedRssProbe` and `PlatformRssSource` report process RSS on Windows via a bounded cached PowerShell probe and on Linux via `/proc`, with `RssProbeTest` (5 tests) covering cache reuse, 10-second expiry, invalid-reading rejection/retry and `WorkingSet64` parsing.
- JFR and heap measurements — executed and recorded in `PERFORMANCE_RESULTS.md` (20 s JFR recording, `-Xmx256m` run, gated `BudgetProbeTest` passed, packaged `-Xmx96m` run). A revised 384 MiB RSS target is proposed in `DECISIONS.md`; FULL_PLAN is unchanged.
- 100,000-message / 20 MiB memory budget (VERIFIED) — the proof run's gated benchmark step ran `mvn -q test -Dtest=MemoryBudgetProbe -Dtetherolide.stress.memory=true` and passed: heap 6.0704193115234375 MiB before history, 6.124969482421875 MiB after inserting 100,000 indexed messages through `ConversationRepository.appendMessages` and loading one 100-row page (GC after load, page discarded), delta 0.0545501708984375 MiB against a 20.0 MiB budget. The other five gated benchmarks also passed (6 tests total). Enabled in `scripts/development/ci-benchmarks.ps1`, a named step in `.github/workflows/ci.yml`; exact numbers in `ACCEPTANCE_PROOF.md`.
- Distribution — portable bundles for `linux-x64`, `linux-aarch64`, `mac-x64` and `mac-aarch64`, a genuine Temurin JDK 17 jlink image, and a scripted Windows installer whose install/uninstall and `-VerifyOnly` paths were checked in earlier passes (`docs/DISTRIBUTION.md`). `linux-x64` was launched under WSL2 with 15-second liveness and database creation as evidence. The current proof run rebuilt only the Windows app-image and compared it with classpath staging: `PARITY OK`, 25 vs 25 tracked files, 9 jars. No installer parity was re-checked in this run.
- JDK vendor — Temurin selected and the bundled runtime audited in `licenses/third-party/BUNDLED_JDK.md` (selection and audit only, not legal approval).

Newly verified on the committed tree (`ca33e88` + screenshot refresh) in the 383-test / 9-step PASS run:

- Workspace scoping — `AppState.toolsFor` and `EditView.run` scope native filesystem, terminal and Git tools to the folder chosen in the UI; previously that folder was cosmetic. Evidence: `tool.ScopedToolsTest`, `e2e.ScopedWorkspaceAgentTest`.
- Agents and usage controls — `AgentsView` has a real Resume action calling `AgentCoordinator.resume` for paused/waiting/cancelled/failed runs with the run's own workspace-scoped tools; `UsageView` has Refresh and `MainShell` footer shows live active-run and discovered-model counts instead of hardcoded "Ready". Evidence: `ui.agents.AgentsResumeWiringTest`, `ui.usage.UsageRefreshWiringTest`.
- Integrations control surface — add/test/remove MCP servers with persisted config, rescan plugins and start/stop stdio plugins; plugins call `tools/list` after handshake, merge discovered with declared tools and record failures visibly. Evidence: `IntegrationsView`, `McpManager`, `McpJson`, `PluginRegistry`, `PluginDescriptor`, `mcp.McpManagerConfigTest`, `plugin.PluginDiscoveryTest`.
- External harness prompt run — `HarnessRunPanel` calls createSession/submit/cancel with bounded, sanitized output. Evidence: `ui.integrations.IntegrationsWiringTest`.
- Local provider setup — `ProvidersView` adds or reuses an account and runs discovery for Ollama, LM Studio, LocalAI/llama.cpp and vLLM. Evidence: `ui.integrations.IntegrationsWiringTest`.
- HTTP MCP session stickiness — `HttpMcpClient` captures `Mcp-Session-Id` on initialize and echoes it on later requests; `mcp.http.HttpMcpClientTest.echoesAssignedSessionIdOnLaterRequests` passes.
- Runtime tool registration — `SimpleToolRegistry` is synchronized because plugins register tools while agents read them.

Statuses are in `IMPLEMENTATION_STATUS.md`.

## In progress / not yet verified

1. FULL_PLAN 16.6 memory targets — warm idle heap at or below 96 MiB and warm idle RSS at or below 180 MiB are not verified under controlled warm steady-state conditions; the at-most-20-MiB-extra-for-100,000-messages target is now VERIFIED again in the proof run (delta 0.0545501708984375 MiB vs 20.0 MiB budget, gated `MemoryBudgetProbe`). The proposed 384 MiB RSS revision in `DECISIONS.md` awaits release review. Verify the remaining targets by: controlled warm-idle measurement, recorded in `PERFORMANCE_RESULTS.md`.
2. macOS and Linux GUI execution — portable bundles exist and `linux-x64` had a liveness run under WSL2, but no GUI rendering, visual check or user interaction was performed on any non-Windows host, and the three other targets were not executed. Verify by: native target-host launches and a visual check.
3. Signing and notarization, and installer types beyond the scripted Windows installer — no signed installer, MSI/EXE, DMG/PKG, DEB or RPM, and installer-versus-portable parity unverified. Blocked on legal sign-off; see `docs/DISTRIBUTION.md`.
4. Chat tool calls — the native agent loop executes tools, but the chat loop does not; no chat-turn tool invocation is claimed. Verify by: a chat-turn fixture that requests and executes a scoped tool.
5. No bundled local model — one-click local provider setup configures an external runtime and runs discovery, but ships no weights. Verify by: a credentialed/weights-present local runtime run.

## Blocked or not started

1. Live provider compatibility — no credentials. Verify by: a credentialed run setting `TETHEROLIDE_LIVE_BASE_URL`, `TETHEROLIDE_LIVE_MODEL_ID`, `TETHEROLIDE_LIVE_CREDENTIAL_REF` and `TETHEROLIDE_LIVE_API_KEY`.
2. Temurin rebuild and re-audit — the vendor is selected, but the exact build/hash is not pinned and the images currently under `target/dist` are Oracle JDK 25.0.1 under NFTC, not Temurin. Verify by: rebuilding from an official Temurin artifact and repeating the audit in `licenses/third-party/BUNDLED_JDK.md`.
3. Professional legal review (Temurin GPLv2+CE with the GPL-3.0-only application, H2 MPL-2.0 election, OpenJFX terms, fonts and assets) and trademark clearance for Tetherolide branding and any Temurin/Adoptium/Java/OpenJDK reference. Verify by: recorded legal review; required before release.
4. `javafx25` runtime profile — compile-only here. Verify by: a runtime smoke check and benchmark on that profile (JDK 23+ required).
5. Live Codex App Server compatibility — experimental, version-pinned interface; fixture verification only.

## Human-only gates

These cannot be closed in this environment and require people or external systems:

- Professional legal review of JDK, H2, OpenJFX, fonts and assets redistribution terms (`licenses/third-party/BUNDLED_JDK.md`, `docs/LICENSING.md`).
- Trademark clearance for Tetherolide branding and for Temurin/Adoptium/Java/OpenJDK mark references.
- Code signing and macOS notarization with keys held outside this repository.
- Credentialed live-provider runs, including OAuth flows, with real accounts.
- Native macOS and Linux ARM64 execution plus GUI visual inspection on target hosts.
- Release review of the proposed RSS target change in `DECISIONS.md`; FULL_PLAN.md is not to be weakened or edited as part of that decision.

## Exact next actions

1. Obtain and record legal sign-off, complete trademark clearance, pin the exact Temurin build/hash, then rebuild the bundled runtime from Temurin and re-audit it. Only then produce signed installers and run portable/installed parity checks.
2. Run the credentialed live-provider tests and record provider-specific results in `PROVIDER_COMPATIBILITY.md`.
3. Set up native macOS/Linux (including ARM64) hosts for GUI launch and visual checks; no cross-platform GUI claim until they pass.
4. Confirm the remaining FULL_PLAN 16.6 targets (warm idle heap at or below 96 MiB and idle RSS at or below 180 MiB) under controlled warm steady-state conditions, or accept the `DECISIONS.md` RSS proposal through release review without changing FULL_PLAN.md. The 20 MiB / 100,000-message target is already verified.
5. The HTTP MCP session echo, plugin `tools/list` and re-registration, agents Resume, Integrations controls, Usage Refresh and live shell footer, workspace-scoped tools, harness prompt runs and local provider setup are implemented and verified; they are no longer open actions. Keep chat-loop tool calls and bundled local weights disclosed in `KNOWN_LIMITATIONS.md`.
6. The one-command proof has already been run against the committed tree (`RESULT: PASS - 9 steps`, 383 tests). The counts and step timings above describe that tree; no re-run is pending.

## Active branches

All work is on the default branch; no unmerged branches. Earlier parallel-agent commits covered diagnostics, distribution, JavaFX pinning, performance measurement, compatibility, legal audit and RSS reporting. The current committed tree adds `ca33e88` (workspace-scoped tools, actionable integrations and the related UI wiring) and `02c10be` (screenshot refresh). This documentation pass changed only the eight docs named in its scope; it did not commit, modify Java sources, `pom.xml`, scripts, screenshots or workflows, and did not re-run Maven.

## Last successful build

`powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verification/prove.ps1` with `JAVA_HOME=C:\Program Files\Java\jdk-25` on JDK 25.0.1, Windows, 2026-12-04, on the committed tree — 9/9 steps, `RESULT: PASS`; its `mvn -B clean test` step reported 383 tests, 0 failures, 0 errors, 6 skips, BUILD SUCCESS (133 s). The same run verified zero compiler warnings (`-Xlint:all -Werror`, also via a separate `mvn -B clean test-compile`), 6/6 gated benchmarks (80 s), 14 PNG screenshots (17 s), Windows app-image packaging and `PARITY OK`. Benchmark values, screenshot byte sizes and the jar hash printed in `ACCEPTANCE_PROOF.md` are from the historical 2026-11-30 run. The four portable bundles, the Temurin JDK 17 image and the scripted installer were verified in those earlier 2026-11-30 passes recorded in `docs/DISTRIBUTION.md`.
