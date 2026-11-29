# Implementation Status

Updated 2026-11-29 after a clean full test run: 233 tests, 0 failures, 1 platform-assumption skip.
Status values: NOT STARTED, IN PROGRESS, IMPLEMENTED, VERIFIED, BLOCKED.

| Subsystem | Status | Location | Tests | Known issues |
|---|---|---|---|---|
| Maven build, wrapper, GPL license | VERIFIED | `pom.xml`, `mvnw`, `LICENSE` | compile + full suite | none |
| Shared domain contracts | VERIFIED | `domain` | full suite | none |
| AP CSA syntax enforcement | VERIFIED | `quality/ApCsaSyntaxTest` | 1 test | scans all Java sources |
| H2 migrations, repositories, attachments, backups | VERIFIED | `storage`, `database/migrations` | 10 tests | backup rotation deletes old backups beyond configured count |
| Provider protocol adapters and dynamic discovery | VERIFIED | `provider` | 15 tests | live providers not called; profiles are not verification claims |
| Credential encryption and OAuth2 flows | VERIFIED | `security`, `provider/auth` | 24 tests | native OS stores are hooks only; OAuth not yet attached to account UI |
| Chat environment | VERIFIED | `ui/chat`, `ui/markdown` | UI screenshot + support tests | regeneration keeps the superseded answer in stored history |
| Edit environment and native harness | VERIFIED | `ui/edit`, `agent` | 10 tests | external harnesses are optional |
| Native subagent delegation | VERIFIED | `agent/subagent` | 11 tests | bounds are per manager instance |
| Permission engine, audit, real tools | VERIFIED | `policy`, `tool` | 11 tests | no OS-level sandbox |
| Context, token, cache engine | VERIFIED | `context`, `token`, `cache` | 12 tests | estimates are marked inexact |
| JavaFX shell, design system, responsive views | VERIFIED | `ui`, `styles` | visual checks at 640/900/1280/1440 px | no macOS/Linux runtime check |
| MCP stdio + HTTP/SSE | VERIFIED | `mcp`, `mcp/http` | 11 tests | no sticky MCP session handling for HTTP |
| ACP, Codex, OpenCode, Claude Code adapters | VERIFIED | `harness` | 5 tests | Codex is experimental and pinned; adapters are not live-verified |
| Plugin architecture and transports | VERIFIED | `plugin` | 31 tests | trust is manifest-declared, not signed |
| Knowledge, search, model lab, presets | VERIFIED | `knowledge`, `search`, `lab`, `ui/library`, `ui/models` | 17 tests | lab history is in-memory |
| Conversation export, branching, flags | VERIFIED | `conversation/advanced` | 9 tests | imported messages need explicit search reindex |
| Data management environment | IMPLEMENTED | `ui/data` | UI only | restore is guidance only, not automated |
| Runtime platform profiles | VERIFIED | `platform` | 11 tests | virtual threads opt-in and bounded |
| SVG assets and provenance | IMPLEMENTED | `resources/icons`, `licenses/assets` | structural validation | abstract marks only, no official logos |
| Packaging and installers | NOT STARTED | `scripts/package` | none | scripts drafted, not executed |
| Cross-platform verification | NOT STARTED | `.github/workflows` | none | only Windows available here |
