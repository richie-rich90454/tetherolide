# Implementation Status

Last recorded full-suite run: 2026-11-30, Windows, JDK 25.0.1 — 333 tests, 0 failures, 0 errors, 6 assumption skips (4 live-provider, 1 read-only-directory, 1 gated budget probe). Measured by the principal; see `TEST_RESULTS.md`.

Status values: NOT STARTED, IN PROGRESS, IMPLEMENTED, VERIFIED, BLOCKED. "Verification pending" means the implementation exists but is not claimed as verified.

| Subsystem | Status | Location | Tests | Known issues |
|---|---|---|---|---|
| Maven build, wrapper, GPL license | VERIFIED | `pom.xml`, `mvnw`, `LICENSE` | compile + full suite | none |
| Shared domain contracts | VERIFIED | `domain` | full suite | none |
| AP CSA syntax enforcement | VERIFIED | `quality/ApCsaSyntaxTest` | 1 test | scans all Java sources |
| H2 migrations V1–V3, repositories, attachments, backups | VERIFIED | `storage`, `database/migrations` | 19 tests | backup rotation deletes old backups beyond configured count |
| Projects persistence and workspace selection | VERIFIED | `storage`, `domain`, `ui/edit`, V3 migration | `ProjectRepositoryTest`, `AppStateTest`, `MigrationTest` | none |
| Provider protocol adapters and dynamic discovery | VERIFIED | `provider` | 18 tests | live providers not called; profiles are not verification claims |
| Provider routing policy | VERIFIED | `app/ProviderRouter` | `ProviderRoutingTest` (5 tests) | fixture-based policy checks only |
| Credential encryption and OAuth2 flows | VERIFIED | `security`, `provider/auth`, `ui/providers` | 22 tests | native OS stores are hooks only; live OAuth with real credentials unverified |
| Chat persistence, prompt storage and regeneration | VERIFIED | `ui/chat`, `conversation` | `ConversationPersistenceTest`, `ConversationBrancherTest` | regeneration creates a new branch; the superseded answer remains in stored history by design |
| Edit environment and native harness | VERIFIED | `ui/edit`, `agent` | agent engine and failure tests | external harnesses are optional and fixture-tested |
| Native subagent delegation | VERIFIED | `agent/subagent` | 11 tests | bounds are per manager instance |
| Planning and task decomposition | VERIFIED | `agent/AgentPlanner`, `AgentPlan`, `PlanStep` | `AgentPlannerTest` (4 tests) | bounded plan size and resume support; no live-provider planning run |
| Permission engine, audit, real tools | VERIFIED | `policy`, `tool` | 19 tests | no OS-level sandbox |
| Git conflict analysis | VERIFIED | `tool/GitTool` | `GitToolTest` (4 tests) | bounded stage entries; no live repository mutation testing |
| Context, token and cache engine | VERIFIED | `context`, `token`, `cache` | 46 tests (21 context, 23 token, 2 cache) | estimates are marked inexact |
| Context summarization and retrieval | VERIFIED | `context/IncrementalSummarizer`, `ContextRetriever`, `ContextSnapshot`, `RetrievedItem`; wired into `ContextBuilder`, `ChatView`, `AgentExecutionTask` | `IncrementalSummarizerTest` (5), `ContextRetrieverTest` (4) | deterministic bounded local summaries and ranked/deduplicated retrieval, not a live-model summary |
| Diagnostics sources and bounded error history | VERIFIED | `diagnostics`, `ui/diagnostics/DiagnosticsView` | `DiagnosticsTest` (4 tests) | credential-bearing errors are rejected; `recentErrors()` returns a copy; the view samples off-thread and applies on the FX thread |
| Recovery notices on startup | VERIFIED | `app/AppState`, `ui/agents/AgentsView`, `agent/AgentCoordinator` | `AppStateRecoveryTest` (1), `AgentCoordinatorRecoveryTest` (4) | notices are rendered in `AgentsView` with no dedicated UI test; interrupted runs are cancelled, never auto-resumed |
| JavaFX shell, design system, responsive views | VERIFIED | `ui`, `styles` | visual checks at 640/900/1280/1440 px | no macOS/Linux runtime check |
| UI accessibility helpers | VERIFIED | `ui/accessibility`, `ui/shell/MainShell`, `ui/settings/SettingsView` | `ShortcutsTest`, `AccessibleActionsTest`, `FocusSupportTest` | accessible names, visible focus state and disposers are wired into rail buttons and theme actions; no screen-reader run |
| FX-thread blocking I/O removal and bounded buffers/queues | VERIFIED | `provider/ProviderHttp`, `ui/chat`, `ui/data`, `ui/library`, `ui/providers`, `ui/settings` | `ChatStreamCapTest`, `ProviderHttpBoundTest` (3 tests) | bounds tested; no JFR evidence of freeze-free behavior |
| MCP HTTP + stdio | VERIFIED | `mcp`, `mcp/http`, `app/McpManager` | 16 tests | no sticky `Mcp-Session-Id` handling for HTTP |
| ACP and Codex harness adapters | VERIFIED (local fixtures) | `harness` | `HarnessProtocolTest`, `HarnessRegistryTest` | Codex interface is experimental and version-pinned; not live-verified |
| OpenCode and Claude Code harness adapters | VERIFIED (local fixtures) | `harness` | `OpenCodeHarnessAdapterTest` (4), `ClaudeCodeHarnessAdapterTest` (5) | local HTTP/CLI fixtures only; not live-verified |
| Plugins: manifests, integrity, tools and transports | VERIFIED | `plugin`, `plugin/transports`, `app/AppState` | 40 tests | manifest-declared tools only, no runtime `tools/list`; manifest `tokenReference` values resolve through `AppState`'s `CredentialTokenSource` into HTTP/WebSocket transports; failed starts skipped silently; registration is startup-only; trust is manifest-declared and hash-checked, not signed |
| Knowledge, search, model lab, presets | VERIFIED | `knowledge`, `search`, `conversation/advanced/ConversationIndexer`, `storage/ConversationRepository`, `lab`, `ui/library`, `ui/models` | 24 tests; `SearchServiceTest` (9 tests) | lab history is in-memory; the live indexer folds accents/case with NFKD and stores token positions, so phrase, TF-IDF and diacritic tests pass without `IndexUpdater` |
| Conversation export, branching, flags | VERIFIED | `conversation/advanced` | 11 tests | imported messages are indexed on import and branch |
| Data management environment | VERIFIED | `ui/data/DataView`, `storage/AttachmentStore` | UI + off-thread I/O changes, `AttachmentStoreTest` | restore writes a verified backup into a separate folder; unreferenced-attachment cleanup is wired into `DataView` and runs off-thread with a confirmation and status result |
| Runtime platform profiles | VERIFIED | `platform` | 11 tests | virtual threads opt-in and bounded; JavaFX 25 profile is compile-only |
| SVG assets and provenance | VERIFIED (structural) | `resources/icons`, `licenses/assets/SVG_CATALOG.md` | all 12 catalogued categories / 119 files, including the new `agent-tools`, `file-formats` and `mcp-integrations` | abstract marks only; trademark clearance is still a release gate |
| Windows jlink runtime and app-image | VERIFIED (build) | `target/dist/Tetherolide` | rebuilt 2026-11-30 | installer, signing and installed-vs-portable parity not verified |
| Distribution notices and parity script | VERIFIED | root `NOTICE`, `scripts/package/copy-notices.ps1`, `scripts/package/verify-parity.ps1` | staged into all three distribution roots; parity script exited 0 (see `docs/DISTRIBUTION.md`) | owned by the distribution agent; no signed installer |
| Memory budget probe | IMPLEMENTED (opt-in) | `performance/BudgetProbeTest`, `scripts/development/check-budget.ps1` | 1 gated test, skipped in the ordinary suite (`-Dtetherolide.budget.enabled=true`) | thresholds not established; `MemoryBudgetProbe` is gated by a different property and is outside Surefire's default discovery |
| Packaging, installers and signing | BLOCKED | `scripts/package` | none | legal sign-off pending; no signed installer |
| Live provider compatibility | NOT STARTED | `live` | 4 env-gated skips | no credentials here; see `PROVIDER_COMPATIBILITY.md` |
| macOS and Linux verification | NOT STARTED | `.github/workflows` | none | Windows environment only |
| Memory and JFR threshold claims, RSS on Windows | NOT STARTED | `performance/BudgetProbeTest`, `stress/MemoryBudgetProbe`, `PERFORMANCE_RESULTS.md` | benchmarks only | provisional targets unmeasured; no RSS measurement recorded on Windows |
| JDK vendor selection (Temurin vs Oracle) | BLOCKED | `licenses/third-party/INVENTORY.md`, `docs/LICENSING.md` | none | vendor and build not selected; jlink output must be audited before release |
| Legal sign-off (JDK, H2, OpenJFX, fonts, assets, trademarks) | BLOCKED | `licenses`, `NOTICE` | none | recorded legal review required before release |

External harness results are from local fixtures, not live provider or harness accounts. The 333-test result is from the principal's `mvn test` run; this documentation update did not re-run Maven.
