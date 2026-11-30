# Test Results

Last recorded full run: 2026-11-29, Windows, JDK 25.0.1, Maven 3.9.14, JavaFX classifier `win`. The result of the latest full-suite run is pending confirmation by the principal; no newer result is asserted here.

```text
mvn clean test
Tests run: 233, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

The single skipped test is `DiskFailureTest`, which requires a POSIX read-only directory and is skipped by an explicit assumption on Windows. It is not a disabled test.

Coverage by area:

| Area | Result |
|---|---|
| H2 migrations (V1 + V2), repositories, attachments, backup/restore manifest | pass |
| Provider protocols (OpenAI, Anthropic, Ollama), SSE/NDJSON, cancellation, credentials | pass |
| OAuth2 PKCE, device authorization, refresh, token reference storage | pass |
| Permission engine, audit hash chain, filesystem/terminal/Git tools | pass |
| Native agent loop, checkpoints, native subagent delegation, failure propagation | pass |
| Context budgeting, token estimators and adapters, cache accounting | pass |
| Indexed search, knowledge library, model comparison, prompt presets | pass |
| MCP stdio and HTTP/SSE protocol fixtures, untrusted tool denial | pass |
| ACP and Codex adapters against local JSON-RPC fixtures | pass |
| OpenCode and Claude Code adapters | no adapter-specific tests yet; parallel test agent to add them |
| Plugin manifests, integrity, stdio/HTTP/WebSocket transports, trust enforcement | pass |
| Conversation export/import, branching, flags, Markdown rendering | pass |
| AP CSA syntax enforcement across main, test, and example sources | pass |
| Stress, restart recovery, failure injection and bounded concurrency | pass |
| Complexity benchmarks | pass |

Runtime smoke checks on Windows:

| Runtime | Result |
|---|---|
| JDK 25.0.1, classpath Launcher | healthy for 10 s, no exceptions |
| Temurin JRE 17.0.21.1, classpath Launcher | healthy for 10 s, no exceptions |

Outstanding verification: principal confirmation of the latest full-suite result and of the pending Chat/Edit fixes; OpenCode and Claude Code adapter tests from the parallel test agent; jlink/jpackage distributions and installer/portable parity; macOS and Linux runtime tests; live provider compatibility with real credentials. No live paid provider call is made in the ordinary suite, and no signed installer is produced.
