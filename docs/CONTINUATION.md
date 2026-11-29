# Continuation

## Current state

All implemented subsystems compile on JDK 25 with `--release 17` and pass the full suite:
`mvn clean test` -> 71 tests, 0 failures, 0 errors. The AP CSA syntax check passes.

Implemented: build and wrapper; domain contracts; H2 migrations, repositories, attachments and backups; OpenAI-compatible, Anthropic and Ollama adapters with SSE/NDJSON streaming and encrypted credential references; permission engine with audit chain and real filesystem, terminal and Git tools; context/token/cache engine; bounded native agent engine with checkpoints; JavaFX shell with Chat, Edit, Agents, Models, Library, Providers, Integrations, Usage, Diagnostics and Settings; MCP stdio client; ACP, Codex, OpenCode and Claude Code adapters.

## Exact next actions

1. Verify startup on an actual JDK 17 runtime and record it in `TEST_RESULTS.md`.
2. Execute the drafted jlink/jpackage script and verify a packaged build on Windows.
3. Add HTTP/SSE MCP transport and out-of-process plugin manifest loading.
4. Add subagent delegation with bounded parallelism and separate budgets.
5. Add Markdown rendering, code highlighting, conversation branching/export, and virtualization in Chat.
6. Add failure-injection tests, memory regression thresholds, and JFR-based profiling.
7. Verify macOS and Linux distributions; do not claim support before execution.
8. Complete legal review of bundled JDK, H2 and OpenJFX notices before release.

## Active branches

All work is on the default branch. No isolated branches remain unmerged.

## Last successful build

`mvn clean test`, JDK 25.0.1, Windows, 71 tests passed.
