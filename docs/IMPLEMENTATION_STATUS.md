# Implementation Status

Last recorded full-suite run: 2026-11-30, Windows, JDK 25.0.1 — 296 tests, 0 failures, 0 errors, 5 assumption skips (4 live-provider, 1 read-only-directory). Result confirmed by the principal and re-run by this documentation agent; see `TEST_RESULTS.md`.

Status values: NOT STARTED, IN PROGRESS, IMPLEMENTED, VERIFIED, BLOCKED. "Verification pending" means the implementation exists but is not claimed as verified.

| Subsystem | Status | Location | Tests | Known issues |
|---|---|---|---|---|
| Maven build, wrapper, GPL license | VERIFIED | `pom.xml`, `mvnw`, `LICENSE` | compile + full suite | none |
| Shared domain contracts | VERIFIED | `domain` | full suite | none |
| AP CSA syntax enforcement | VERIFIED | `quality/ApCsaSyntaxTest` | 1 test | scans all Java sources |
| H2 migrations V1–V3, repositories, attachments, backups | VERIFIED | `storage`, `database/migrations` | 19 tests | backup rotation deletes old backups beyond configured count |
| Projects persistence and workspace selection | VERIFIED | `storage`, `domain`, `ui/edit`, V3 migration | `ProjectRepositoryTest`, `AppStateTest`, `MigrationTest` | none |
| Provider protocol adapters and dynamic discovery | VERIFIED | `provider` | 21 tests | live providers not called; profiles are not verification claims |
| Provider routing policy | VERIFIED | `app/ProviderRouter` | `ProviderRoutingTest` (5 tests) | fixture-based policy checks only |
| Credential encryption and OAuth2 flows | VERIFIED | `security`, `provider/auth` | 22 tests | native OS stores are hooks only; live OAuth with real credentials unverified |
| Chat persistence, prompt storage and regeneration | VERIFIED | `ui/chat`, `conversation` | `ConversationPersistenceTest`, `ConversationBrancherTest` | regeneration creates a new branch; the superseded answer remains in stored history by design |
| Edit environment and native harness | VERIFIED | `ui/edit`, `agent` | agent engine and failure tests | external harnesses are optional and fixture-tested |
| Native subagent delegation | VERIFIED | `agent/subagent` | 11 tests | bounds are per manager instance |
| Planning and task decomposition | VERIFIED | `agent/AgentPlanner`, `AgentPlan`, `PlanStep` | `AgentPlannerTest` (4 tests) | bounded plan size and resume support; no live-provider planning run |
| Permission engine, audit, real tools | VERIFIED | `policy`, `tool` | 19 tests | no OS-level sandbox |
| Git conflict analysis | VERIFIED | `tool/GitTool` | `GitToolTest` (4 tests) | bounded stage entries; no live repository mutation testing |
| Context, token, cache engine | VERIFIED | `context`, `token`, `cache` | 33 tests | estimates are marked inexact; summarization/retrieval additions below are not included |
| JavaFX shell, design system, responsive views | VERIFIED | `ui`, `styles` | visual checks at 640/900/1280/1440 px | no macOS/Linux runtime check |
| FX-thread blocking I/O removal and bounded buffers/queues | VERIFIED | `provider/ProviderHttp`, `ui/chat`, `ui/data`, `ui/library`, `ui/providers`, `ui/settings` | `ChatStreamCapTest`, `ProviderHttpBoundTest` (3 tests) | bounds are tested; no JFR evidence of freeze-free behavior |
| MCP stdio + HTTP/SSE | VERIFIED | `mcp`, `mcp/http` | 11 tests | no sticky MCP session handling for HTTP |
| ACP and Codex harness adapters | VERIFIED (local fixtures) | `harness` | `HarnessProtocolTest`, `HarnessRegistryTest` | Codex is experimental and pinned; not live-verified |
| OpenCode and Claude Code harness adapters | VERIFIED (local fixtures) | `harness` | `OpenCodeHarnessAdapterTest` (4), `ClaudeCodeHarnessAdapterTest` (5) | local HTTP/CLI fixtures only; not live-verified |
| Plugin architecture and transports | VERIFIED | `plugin` | 31 tests | trust is manifest-declared, not signed |
| Knowledge, search, model lab, presets | VERIFIED | `knowledge`, `search`, `lab`, `ui/library`, `ui/models` | 24 tests | lab history is in-memory |
| Conversation export, branching, flags | VERIFIED | `conversation/advanced` | 11 tests | imported messages are indexed on import and branch |
| Data management environment | IMPLEMENTED | `ui/data` | UI + off-thread I/O changes | restore writes a verified backup into a separate folder |
| Runtime platform profiles | VERIFIED | `platform` | 11 tests | virtual threads opt-in and bounded; JavaFX 25 profile is compile-only |
| SVG assets and provenance | IN PROGRESS | `resources/icons`, `licenses/assets` | structural validation | abstract marks only; additional categories being added by a parallel agent |
| Windows jlink runtime and app-image | VERIFIED (build) | `target/dist/Tetherolide` | produced 2026-11-30 | installer, signing and portable/installed parity not verified |
| Distribution notices and installer/parity scripts | IN PROGRESS | `NOTICE`, `scripts/package` | none | owned by the distribution agent; `docs/DISTRIBUTION.md` is its record |
| Context summarization and retrieval | IN PROGRESS | `context/IncrementalSummarizer`, `ContextRetriever`, `ContextSnapshot`, `RetrievedItem` | none integrated | not in the 296-test result; no claim of verified behavior |
| Memory budget probe | IN PROGRESS | `performance/BudgetProbeTest`, `scripts/development/check-budget.ps1` | opt-in only (`-Dtetherolide.budget.enabled=true`) | skipped in the ordinary suite; thresholds not established |
| Packaging, installers and signing | BLOCKED | `scripts/package` | none | legal sign-off pending; no signed installer |
| Live provider compatibility | NOT STARTED | `live` | 4 env-gated skips | no credentials here; see `PROVIDER_COMPATIBILITY.md` |
| macOS and Linux verification | NOT STARTED | `.github/workflows` | none | Windows environment only |
| Memory and JFR threshold claims | NOT STARTED | `performance/BudgetProbeTest`, `PERFORMANCE_RESULTS.md` | benchmarks only | provisional targets unmeasured |
| Legal sign-off (JDK, H2, OpenJFX, fonts, assets, trademarks) | BLOCKED | `licenses`, `NOTICE` | none | recorded legal review required before release |

External harness results are from local fixtures, not live provider or harness accounts.
