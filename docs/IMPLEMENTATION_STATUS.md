# Implementation Status

Updated 2026-11-29 after a clean full test run (71 tests, all passing).
Status values: NOT STARTED, IN PROGRESS, IMPLEMENTED, VERIFIED, BLOCKED.

| Subsystem | Status | Location | Tests | Known issues |
|---|---|---|---|---|
| Maven build and wrapper | VERIFIED | `pom.xml`, `mvnw` | compile + full suite | JavaFX classifier selected by OS profile |
| Shared domain contracts | VERIFIED | `src/main/java/com/tetherolide/domain` | full suite | none |
| AP CSA syntax enforcement | VERIFIED | `src/test/java/com/tetherolide/quality` | 1 JUnit test | scans main and test sources |
| H2 persistence and migrations | VERIFIED | `src/main/java/com/tetherolide/storage` | 10 tests | backup rotation deletes older backups beyond configured count |
| Content-addressed attachments | VERIFIED | `src/main/java/com/tetherolide/storage` | attachment test | unreferenced files retained for 24 hours |
| Provider protocol adapters | VERIFIED | `src/main/java/com/tetherolide/provider` | 15 tests | live providers not called; profiles are not verification claims |
| Credential storage | VERIFIED | `src/main/java/com/tetherolide/security` | credential test | native OS stores are hooks only |
| Chat environment | IMPLEMENTED | `src/main/java/com/tetherolide/ui/chat` | UI not automated | Markdown rendered as text |
| Native agent engine | VERIFIED | `src/main/java/com/tetherolide/agent` | 3 engine tests | subagent delegation not yet implemented |
| Permission engine and tools | VERIFIED | `src/main/java/com/tetherolide/policy`, `.../tool` | 11 tests | no OS-level sandbox |
| Context, token, cache engine | VERIFIED | `src/main/java/com/tetherolide/context`, `.../token`, `.../cache` | 9 tests | estimates are marked inexact |
| JavaFX shell and environments | IMPLEMENTED | `src/main/java/com/tetherolide/ui` | startup not automated | no cross-platform runtime verification |
| MCP stdio client | VERIFIED | `src/main/java/com/tetherolide/mcp` | 4 tests | untrusted tools denied; no HTTP MCP transport yet |
| ACP / Codex / OpenCode / Claude Code adapters | IMPLEMENTED | `src/main/java/com/tetherolide/harness` | 5 tests | Codex marked experimental and pinned |
| Packaging and installers | NOT STARTED | `scripts/package` | none | script drafted, not executed |
| Cross-platform verification | NOT STARTED | CI | none | only Windows available here |
| Java 17 and 25 startup verification | NOT STARTED | CI | none | compilation target is Java 17 |
