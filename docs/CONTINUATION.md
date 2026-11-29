# Continuation

## Current state

`mvn clean test` passes: 233 tests, 0 failures, 1 platform-assumption skip. JDK 25 and JRE 17
classpath launches both stayed healthy for 10 seconds on Windows. The UI was captured and
visually checked at 640, 900, 1280, and 1440 pixels wide; the narrow layout collapses the
conversation sidebar into a header toggle and the Edit split becomes vertical.

All major subsystems from `FULL_PLAN.md` now have real implementations and tests: persistence,
migrations, attachments, backup; providers, discovery, credentials, OAuth2, context/token/cache;
native agent loop with tools, permissions, checkpoints and subagents; MCP, ACP, Codex, OpenCode,
Claude Code, plugins; knowledge, search, lab, conversation advanced features; responsive JavaFX UI.

## Exact next actions

1. Execute `scripts/package/package-windows.ps1` and verify a jlink/jpackage image launches.
2. Run the same packaging on macOS and Linux runners; do not claim support before execution.
3. Attach OAuth2 flows to account creation in `ProvidersView` for providers with documented endpoints.
4. Add a real restore operation (offline database replacement with verification) to `DataView`.
5. Add conversation import UI and search reindex after import/branch.
6. Replace per-side sequential model comparison with a bounded parallel implementation.
7. Run JFR-based profiling and record heap/RSS/allocation numbers in `PERFORMANCE_RESULTS.md`.
8. Complete legal review of bundled JDK, H2, OpenJFX, fonts, and trademarks before release.

## Active branches

All work is on the default branch. No unmerged branches.

## Last successful build

`mvn clean test` on JDK 25.0.1, Windows: 233 tests passed, 1 skipped.
