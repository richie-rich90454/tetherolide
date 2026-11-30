# Continuation

## Current state

Last full-suite run: 2026-11-30, Windows 11 (10.0.26200), Oracle JDK 25.0.1, Maven 3.9.14, JavaFX classifier `win`. The principal's `mvn test` returned **333 tests, 0 failures, 0 errors, 6 skips, BUILD SUCCESS**. No Maven run was performed while writing this update. The six skips are four environment-gated live-provider tests (`LiveModelDiscoveryTest` 1, `LiveProviderSmokeTest` 3), one Windows read-only-directory assumption (`DiskFailureTest`), and one gated budget probe (`BudgetProbeTest`, `-Dtetherolide.budget.enabled=true`); details and the `MemoryBudgetProbe` discovery caveat are in `TEST_RESULTS.md`. The 333 includes every ordinary deterministic test — none failed or errored. JDK 25 and JRE 17 classpath launches were previously observed healthy for 10 seconds; the UI was visually checked at 640, 900, 1280 and 1440 pixels. A Windows jlink runtime and jpackage app-image were rebuilt from the current tree under `target/dist/Tetherolide`, with notices staged and the local parity script passing (`docs/DISTRIBUTION.md`).

## Verified since the previous audit

Chat prompt persistence and regeneration through real branches; persisted projects with Edit workspace selection and V3 migration; bounded native planning with resume; bounded Git conflict analysis; provider routing policy tests; OpenCode HTTP and Claude Code CLI adapter tests; JavaFX-thread I/O offloading with bounded stream buffers and queues. Now also verified in the 333-test run: HTTP MCP and stdio (16 tests), plugins with tools and stdio/HTTP/WebSocket transports (40 tests), diagnostics sources and credential-safe bounded error history (4 tests, sampling moved off the FX thread), startup recovery notices in state and `AgentsView` (5 tests), and context summarization/retrieval wired into `ContextBuilder`, `ChatView` and `AgentExecutionTask` (9 tests). Also verified since the last pass: UI accessibility helpers wired into the `MainShell` rail and theme controls with helper tests; plugin `tokenReference` values resolved through `AppState`'s `CredentialTokenSource` into remote transports; unreferenced-attachment cleanup wired into `DataView` and run off-thread; and the live `ConversationRepository` indexer folding accents/case with NFKD and storing token positions, so `SearchServiceTest` (9 tests) covers phrase adjacency, TF-IDF ranking and diacritics without the deleted `IndexUpdater`. The SVG catalog now covers all 12 FULL_PLAN §18.1 categories (119 files), and distribution notices plus the parity script are recorded as verified by the distribution agent. Statuses are in `IMPLEMENTATION_STATUS.md`.

## In progress / not yet verified

1. Memory budget thresholds and JFR profiles — the opt-in `BudgetProbeTest` is skipped in the ordinary run, and neither it nor `MemoryBudgetProbe` has produced a recorded threshold result. Verify by: `scripts/development/check-budget.ps1` on a controlled machine and JFR capture, recorded in `PERFORMANCE_RESULTS.md`. RSS on Windows remains unmeasured.
2. Sticky-session support for HTTP MCP (`Mcp-Session-Id`) — not implemented. Verify by: a fixture that returns a session id and requires it on follow-up requests.
3. Plugin gaps — runtime `tools/list`, visible notices for failed starts and re-registration after startup. (Token references for remote endpoints are now closed: `AppState` injects a `CredentialTokenSource` and the HTTP/WebSocket transports apply manifest `tokenReference` values.) Verify by: integration tests against a fixture plugin that exercises each remaining case.
4. Installers and signing — blocked on legal sign-off and JDK vendor selection. Verify by: signed installer build and installed-vs-portable parity check.

## Blocked or not started

1. Live provider compatibility — no credentials. Verify by: a credentialed run setting `TETHEROLIDE_LIVE_BASE_URL`, `TETHEROLIDE_LIVE_MODEL_ID`, `TETHEROLIDE_LIVE_CREDENTIAL_REF` and `TETHEROLIDE_LIVE_API_KEY`.
2. macOS and Linux distributions and runtime checks — Windows environment only. Verify by: packaging and launch on macOS/Linux runners.
3. Legal sign-off for the bundled JDK, H2, OpenJFX, fonts, assets and trademarks; bundled JDK vendor/build not selected. Verify by: recorded legal review; required before release.
4. JavaFX 25 runtime profile — compile-only here. Verify by: runtime smoke check and benchmark on that profile.
5. Live Codex App Server compatibility — experimental, version-pinned interface; fixture verification only.

## Exact next actions

1. Obtain and record legal sign-off and select the bundled JDK vendor; only then produce signed installers and run portable/installed parity checks.
2. Set up macOS/Linux runners for packaging and runtime smoke checks; no cross-platform claim until they pass.
3. Run the opt-in budget probe and JFR profiling on a controlled machine; record measured results in `PERFORMANCE_RESULTS.md`, leaving provisional targets unchanged until evidence supports a change.
4. Run the four live-provider tests with real credentials and record provider-specific results in `PROVIDER_COMPATIBILITY.md`.
5. Refresh `KNOWN_LIMITATIONS.md` item 11, which still claims remote plugin endpoints have no token reference, then close the remaining plugin and HTTP MCP gaps there only if they are implemented; otherwise keep them disclosed.

## Active branches

All work is on the default branch; no unmerged branches. The diagnostics-view and distribution-record changes from parallel agents were committed while this update was being written (`perf(ui): sample diagnostics off the JavaFX thread...`, `docs(release): record final Windows package hashes...`). This documentation agent did not commit or modify code.

## Last successful build

`mvn test` on JDK 25.0.1, Windows, 2026-11-30 — 333 tests, 0 failures, 0 errors, 6 skips, BUILD SUCCESS (principal's run; no duration recorded). Separately, the Windows app-image and notice staging were rebuilt and verified on 2026-11-30 as recorded in `docs/DISTRIBUTION.md`.
