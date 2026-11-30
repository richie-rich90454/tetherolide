# Implementation Status

Last recorded full-suite run: 2026-11-29, Windows — 233 tests, 0 failures, 1 platform-assumption skip. The result of the latest full-suite run is pending confirmation by the principal; no newer result is asserted here.

Status values: NOT STARTED, IN PROGRESS, IMPLEMENTED, VERIFIED, BLOCKED. "Verification pending" means the implementation exists but is not claimed as verified.

| Subsystem | Status | Location | Tests | Known issues |
|---|---|---|---|---|
| Maven build, wrapper, GPL license | VERIFIED | `pom.xml`, `mvnw`, `LICENSE` | compile + full suite | none |
| Shared domain contracts | VERIFIED | `domain` | full suite | none |
| AP CSA syntax enforcement | VERIFIED | `quality/ApCsaSyntaxTest` | 1 test | scans all Java sources |
| H2 migrations, repositories, attachments, backups | VERIFIED | `storage`, `database/migrations` | 10 tests | backup rotation deletes old backups beyond configured count |
| Projects persistence | IN PROGRESS (pending integration) | `storage`, `domain` | none | not integrated; not claimed |
| Provider protocol adapters and dynamic discovery | VERIFIED | `provider` | 15 tests | live providers not called; profiles are not verification claims |
| Provider routing tests | IN PROGRESS (pending integration) | `app/ProviderRouter` | none | routing logic exists; tests not integrated |
| Credential encryption and OAuth2 flows | VERIFIED | `security`, `provider/auth` | 24 tests | native OS stores are hooks only; live OAuth with real credentials unverified |
| Chat environment | IMPLEMENTED (verification pending) | `ui/chat`, `ui/markdown` | UI screenshot + support tests | pending fixes await principal confirmation; regeneration keeps the superseded answer in stored history |
| Edit environment and native harness | IMPLEMENTED (verification pending) | `ui/edit`, `agent` | 10 tests | pending fixes await principal confirmation; external harnesses are optional |
| Native subagent delegation | VERIFIED | `agent/subagent` | 11 tests | bounds are per manager instance |
| Planning and task decomposition | IN PROGRESS (pending integration) | `agent` | none | under implementation by another agent |
| Permission engine, audit, real tools | VERIFIED | `policy`, `tool` | 11 tests | no OS-level sandbox |
| Git conflict analysis | IN PROGRESS (pending integration) | `tool/GitTool` | none | conflict analysis not integrated |
| Context, token, cache engine | VERIFIED | `context`, `token`, `cache` | 12 tests | estimates are marked inexact |
| JavaFX shell, design system, responsive views | VERIFIED | `ui`, `styles` | visual checks at 640/900/1280/1440 px | no macOS/Linux runtime check |
| MCP stdio + HTTP/SSE | VERIFIED | `mcp`, `mcp/http` | 11 tests | no sticky MCP session handling for HTTP |
| ACP and Codex harness adapters | VERIFIED (local fixtures) | `harness` | local JSON-RPC fixture tests | Codex is experimental and pinned; not live-verified |
| OpenCode and Claude Code harness adapters | IMPLEMENTED (verification pending) | `harness` | none for these adapters | adapter-specific tests pending from the parallel test agent; not live-verified |
| Harness adapter tests | IN PROGRESS (pending integration) | `harness` | ACP/Codex fixture tests only | OpenCode/Claude tests pending integration |
| Plugin architecture and transports | VERIFIED | `plugin` | 31 tests | trust is manifest-declared, not signed |
| Knowledge, search, model lab, presets | VERIFIED | `knowledge`, `search`, `lab`, `ui/library`, `ui/models` | 17 tests | lab history is in-memory |
| Conversation export, branching, flags | VERIFIED | `conversation/advanced` | 9 tests | imported messages are indexed on import and branch |
| Data management environment | IMPLEMENTED | `ui/data` | UI only | restore writes a verified backup into a separate folder |
| Runtime platform profiles | VERIFIED | `platform` | 11 tests | virtual threads opt-in and bounded; JavaFX 25 profile is compile-only |
| SVG assets and provenance | IMPLEMENTED | `resources/icons`, `licenses/assets` | structural validation | abstract marks only, no official logos |
| Packaging and installers | NOT STARTED | `scripts/package` | none | Windows script drafted, not executed; no signing |
| Cross-platform verification | NOT STARTED | `.github/workflows` | none | only Windows available here |

Chat and Edit become IMPLEMENTED-VERIFIED only after the principal confirms the pending fixes.
