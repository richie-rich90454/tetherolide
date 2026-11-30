# Test Results

Last recorded full-suite run: 2026-11-30, Windows 11 (build 10.0.26200), Oracle JDK 25.0.1 (HotSpot 64-bit), Apache Maven 3.9.14, JavaFX classifier `win`. The principal's `mvn clean test` run and this documentation agent's confirmation run both produced the result below.

```text
mvn test
Tests run: 296, Failures: 0, Errors: 0, Skipped: 5
BUILD SUCCESS
Total time: 01:51 min
```

## The five skips

All five are JUnit assumption skips, not disabled tests. None indicates a failure.

| Test class | Skipped | Why |
|---|---:|---|
| `com.tetherolide.failure.DiskFailureTest` | 1 | Requires a directory the process cannot write to. POSIX read-only permissions are unavailable on Windows (ACLs still permit writes), so the test aborts on an explicit assumption. Needs a POSIX host/user to execute. |
| `com.tetherolide.live.LiveModelDiscoveryTest` | 1 | Environment-gated live-provider test. Requires `TETHEROLIDE_LIVE_BASE_URL`, `TETHEROLIDE_LIVE_MODEL_ID`, `TETHEROLIDE_LIVE_CREDENTIAL_REF` and `TETHEROLIDE_LIVE_API_KEY`. |
| `com.tetherolide.live.LiveProviderSmokeTest` | 3 | Same four-variable live-provider gate; all three smoke cases skip when credentials are absent. |

No credential value is printed or written to reports by the live-provider gate.

## Coverage by area

| Area | Result |
|---|---|
| H2 migrations V1–V3, repositories (including projects), attachments, backup/restore manifest | pass — 19 tests |
| Provider protocols (OpenAI, Anthropic, Ollama), SSE/NDJSON, cancellation, credentials | pass — fixture-based, 21 tests |
| Provider routing policy (`ProviderRoutingTest`) | pass — 5 tests |
| OAuth2 PKCE, device authorization, refresh, token reference storage | pass — 22 tests |
| Permission engine, audit hash chain, filesystem/terminal/Git tools, Git conflict analysis | pass — 19 tests |
| Native agent loop, checkpoints, native subagent delegation, failure propagation | pass |
| Bounded native planning with dependency ordering and resume (`AgentPlannerTest`) | pass — 4 tests |
| Chat prompt persistence and regeneration through real conversation branches | pass — `ConversationPersistenceTest`, `ConversationBrancherTest` |
| JavaFX-thread I/O offloading and bounded stream buffers/queues (`ChatStreamCapTest`, `ProviderHttpBoundTest`) | pass — 3 tests |
| Context budgeting, token estimators and adapters, cache accounting | pass — 33 tests |
| Indexed search, knowledge library, model comparison, prompt presets | pass — 24 tests |
| MCP stdio and HTTP/SSE protocol fixtures, untrusted tool denial | pass — 11 tests |
| ACP and Codex adapters against local JSON-RPC fixtures | pass |
| OpenCode HTTP and Claude Code CLI adapters against local fixtures | pass — 9 tests |
| Plugin manifests, integrity, stdio/HTTP/WebSocket transports, trust enforcement | pass — 31 tests |
| Conversation export/import, branching, flags, Markdown rendering | pass — 11 tests |
| AP CSA syntax enforcement across main, test, and example sources | pass — 1 test |
| Stress, restart recovery, failure injection and bounded concurrency | pass |
| Complexity, database and memory benchmarks | pass — 4 tests (benchmarks, not threshold claims) |

## Runtime and packaging checks on Windows

| Check | Result |
|---|---|
| JDK 25.0.1, classpath Launcher | healthy for 10 s, no exceptions (recorded earlier, not re-run in this session) |
| Temurin JRE 17.0.21.1, classpath Launcher | healthy for 10 s, no exceptions (recorded earlier, not re-run in this session) |
| jlink runtime and jpackage app-image under `target/dist/Tetherolide` | produced on Windows 2026-11-30 |

## Outstanding verification

No live provider call is made in the ordinary suite, and no signed installer is produced. macOS and Linux runtimes, installer/portable parity, signing, JFR profiles and memory-budget thresholds are unverified. Work added in parallel — context summarization/retrieval, additional SVG asset categories, the opt-in budget probe and distribution notices — is IN PROGRESS and is not covered by the 296-test result above.
