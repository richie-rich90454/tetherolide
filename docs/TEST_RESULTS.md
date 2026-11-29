# Test Results

Last full run: 2026-11-29, Windows, JDK 25.0.1, Maven 3.9.14, JavaFX classifier `win`.

```text
mvn clean test
Tests run: 71, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS (12.8 s)
```

Coverage by area:

| Area | Tests | Result |
|---|---|---|
| Domain, agent state and tool-call parsing | 3 | pass |
| Context budgeting, token accounting, cache metrics | 9 | pass |
| Native agent execution with a tool call | 1 | pass |
| H2 migrations, repositories, attachments, backup | 10 | pass |
| Provider profiles, OpenAI/Anthropic/Ollama protocols, SSE, cancellation, credentials | 15 | pass |
| Permission engine, audit chain, filesystem/terminal/git tools | 11 | pass |
| MCP configuration, untrusted denial and stdio JSON-RPC protocol | 4 | pass |
| Harness descriptors, ACP and Codex local protocol sessions | 5 | pass |
| Composition root and credential non-leakage | 2 | pass |
| AP CSA syntax enforcement | 1 | pass |
| Complexity benchmarks | 2 | pass |

Live provider services were not called. Local HTTP servers and child-process JSON-RPC fixtures provide deterministic protocol coverage. Git tool test uses a temporary repository.

Outstanding verification: Java 17 startup, Java 25 packaged startup, macOS and Linux runtime tests, installer/portable parity, and live-provider compatibility with real credentials.
