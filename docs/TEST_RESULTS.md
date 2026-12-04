# Test Results

Last verified full-suite run: 2026-12-04, on the committed tree (workspace/integrations changes plus the screenshot refresh), Windows 11 x64, Oracle JDK 25.0.1 (HotSpot 64-bit), Apache Maven 3.9.14, JavaFX 21.0.13.1, JavaFX classifier `win`. Measured by `scripts/verification/prove.ps1` from the repository root with `JAVA_HOME=C:\Program Files\Java\jdk-25`; all nine steps exited 0 and the script printed `[prove] RESULT: PASS - 9 steps`. Historical 2026-11-30 attempts failed on concurrent source edits (a `this-escape` warning promoted by `-Werror`, missing symbols in `ChatView.java`, and a symlink-path backup test that was later removed); no check was weakened.

```text
$env:JAVA_HOME='C:\Program Files\Java\jdk-25'
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verification/prove.ps1
Tests run: 383, Failures: 0, Errors: 0, Skipped: 6
BUILD SUCCESS
```

The `mvn -B clean test` step took 133 s in the committed-tree proof run. Surefire counts skipped tests in `Tests run`: **383 is the full ordinary-suite count**, with zero failures and zero errors. The six skips are unchanged from earlier records. Test growth from the earlier, historical 368-test tree reflects deterministic tests for the workspace-scoping and integrations work: `tool.ScopedToolsTest`, `e2e.ScopedWorkspaceAgentTest`, `ui.agents.AgentsResumeWiringTest`, `ui.usage.UsageRefreshWiringTest`, `ui.integrations.IntegrationsWiringTest`, `mcp.McpManagerConfigTest`, `plugin.PluginDiscoveryTest`, and the HTTP MCP session-echo case in `mcp.http.HttpMcpClientTest`. Earlier growth came from the end-to-end `ApplicationEndToEndTest`, hardening tests such as `JsonRpcTransportHardeningTest` and `PathContainmentTest`, UI tests such as `UiStatusTest` and `ChatFlowWiringTest`, and other defect/error-path tests (`AgentRecoveryDefectTest`, `ErrorTextTest`, `ProviderErrorLeakTest`, `OutputDrainerTest`). SVG provenance and distribution notices remain structural checks, not JUnit assertions.

## The six skips

All six are JUnit assumption skips, not disabled tests and not failures.

| Test class | Skipped | Why |
|---|---:|---|
| `com.tetherolide.live.LiveModelDiscoveryTest` | 1 | Environment-gated live-provider test. Needs `TETHEROLIDE_LIVE_BASE_URL`, `TETHEROLIDE_LIVE_MODEL_ID`, `TETHEROLIDE_LIVE_CREDENTIAL_REF` and `TETHEROLIDE_LIVE_API_KEY`. |
| `com.tetherolide.live.LiveProviderSmokeTest` | 3 | Same four-variable live-provider gate; all three smoke cases skip when credentials are absent. |
| `com.tetherolide.failure.DiskFailureTest` | 1 | Requires a directory the process cannot write to. POSIX read-only permissions are unavailable on Windows (ACLs still permit writes), so the test aborts on an explicit assumption. Needs a POSIX host/user to execute. |
| `com.tetherolide.performance.BudgetProbeTest` | 1 | Gated by `-Dtetherolide.budget.enabled=true`; the 2,000-row / 64 MiB retained-heap probe is not measured in the ordinary run. |

No credential value is printed or written to reports by the live-provider gate. The skip categories are unchanged from earlier records.

### Which budget probe is actually in the run

Two gated probes exist, but only one belongs to `mvn -B clean test`:

- `com.tetherolide.performance.BudgetProbeTest.onePageStaysBoundedAgainstHeapCeiling` matches Surefire's default `*Test.java` include, so it is discovered and is the sixth skip. It counts as a passing test instead of a skip only when `-Dtetherolide.budget.enabled=true` is set, as `scripts/development/check-budget.ps1` does. It is run separately with that flag by `ci-benchmarks.ps1` and passed in the proof run; see `ACCEPTANCE_PROOF.md`.
- `com.tetherolide.stress.MemoryBudgetProbe.onePageDoesNotRetainTheWholeHistory` is gated by `-Dtetherolide.stress.memory=true`. Its filename does not match Surefire's default include patterns, so plain `mvn test` does not discover it; it is pulled in only by an explicit `-Dtest=MemoryBudgetProbe`, as `scripts/development/ci-benchmarks.ps1` does. It is neither in the 383 nor in the six skips.

Neither probe's heap threshold was measured in the ordinary 383-test run; the separate gated runs
are recorded below and in `ACCEPTANCE_PROOF.md`, with earlier probe history in `PERFORMANCE_RESULTS.md`.

## Proof script and compiler check

`scripts/verification/prove.ps1` is the reproducible entry point: it checks `JAVA_HOME`, runs
`mvn -B clean test`, resolves the test-scope Maven classpath, compiles all main and test sources
directly with `javac -Xlint:all -Werror`, then runs the benchmark, screenshot and Windows packaging
scripts. It stops on the first nonzero exit and prints a `[prove]` summary with one line per step.
The final-tree run passed all nine steps. A separate `mvn -B clean test-compile` also succeeded with
zero compiler warnings; `pom.xml` compiles with `-Xlint:all -Werror -showWarnings`, and both compilers
reported zero warnings. Runtime native-access warnings from JavaFX and Maven/Jansi are not compiler
warnings and were not suppressed.

## Gated memory-budget probe (CI benchmark)

The 383-test headline above does not include `MemoryBudgetProbe`: its filename misses Surefire's
default include patterns, so plain `mvn test` neither discovers nor skips it. It is gated by
`-Dtetherolide.stress.memory=true` and enabled by `scripts/development/ci-benchmarks.ps1`, which
`.github/workflows/ci.yml` calls as a named step. Exact command and result:

```text
mvn -q test -Dtest=MemoryBudgetProbe -Dtetherolide.stress.memory=true
BUILD SUCCESS
```

The probe inserts 100,000 indexed messages through `ConversationRepository.appendMessages`, loads
one 100-row page, runs GC after the load and discards the page before reading heap. In the proof run
it asserted the 20 MiB budget with heap 6.0704193115234375 MiB before history,
6.124969482421875 MiB after and a delta of 0.0545501708984375 MiB against a 20.0 MiB ceiling.
This is a gated CI-benchmark assertion, not part of the ordinary suite; all six benchmark and
budget tests passed with `Tests run: 6, Failures: 0, Errors: 0, Skipped: 0`. Details and the other
five measurements are in `ACCEPTANCE_PROOF.md`.

## Coverage by area

| Area | Result |
|---|---|
| H2 migrations V1–V3, repositories (including projects), attachments, backup/restore manifest | pass — 19 tests |
| Provider protocols (OpenAI, Anthropic, Ollama), SSE/NDJSON, cancellation, credentials, profiles | pass — 18 fixture-based tests |
| Provider routing policy (`ProviderRoutingTest`) | pass — 5 tests |
| Provider compatibility matrix (`ProviderCompatibilityMatrixTest`) | pass — 1 test; discovery, one streaming completion and the error path recorded for every profile in `profiles.json` against a local fixture; results in `PROVIDER_COMPATIBILITY.md`. Adapter-family fixture PASS only, not live-provider verification. |
| Compatibility and profile support tests (`ProviderProfilesTest`, `RuntimeProfileTest`) | pass — profile loading/lookup (2 tests) and runtime-profile/bounded-executor selection (5 tests); their counts are already included in the provider-protocol (18) and platform-profile (11) rows below |
| OAuth2 PKCE, device authorization, refresh, token reference storage, OAuth UI | pass — 22 tests |
| Permission engine, audit hash chain, filesystem/terminal/Git tools, Git conflict analysis | pass — 19 tests |
| Native agent loop, checkpoints, native subagent delegation, failure propagation | pass |
| Bounded native planning with dependency ordering and resume (`AgentPlannerTest`) | pass — 4 tests |
| Chat prompt persistence and regeneration through real conversation branches | pass — `ConversationPersistenceTest`, `ConversationBrancherTest` |
| JavaFX-thread I/O offloading and bounded stream buffers/queues (`ChatStreamCapTest`, `ProviderHttpBoundTest`) | pass — 3 tests |
| Context budgeting, token estimators and adapters, cache accounting, summarization, retrieval | pass — 46 tests (21 context incl. 9 summarization/retrieval, 23 token, 2 cache) |
| Indexed search, knowledge library, model comparison, prompt presets | pass — 24 tests; `SearchServiceTest` (9 tests) exercises the live indexer directly, including `diacriticsAndCaseDoNotAffectMatching`, `rankingUsesTermFrequencyAndInverseDocumentFrequency` and `quotedPhrasesRequireAdjacentTermsInOrder` |
| MCP stdio and HTTP/SSE protocol fixtures, untrusted tool denial, HTTP `Mcp-Session-Id` echo | pass — 16 tests; echo case in `HttpMcpClientTest.echoesAssignedSessionIdOnLaterRequests` |
| ACP and Codex adapters against local JSON-RPC fixtures | pass — Codex experimental and version-pinned |
| OpenCode HTTP and Claude Code CLI adapters against local fixtures | pass — 9 tests |
| Plugin manifests, integrity, tools and stdio/HTTP/WebSocket transports, trust enforcement, runtime `tools/list` discovery and start/stop control | pass — 40 tests in the earlier tree; added discovery coverage in `PluginDiscoveryTest` |
| Workspace-scoped native tools | pass — `tool.ScopedToolsTest`, `e2e.ScopedWorkspaceAgentTest` |
| Agents Resume / Usage Refresh / live shell footer wiring | pass — `ui.agents.AgentsResumeWiringTest`, `ui.usage.UsageRefreshWiringTest` |
| Integrations control surface: persisted MCP config, plugins, harness prompt run, local provider setup | pass — `mcp.McpManagerConfigTest`, `plugin.PluginDiscoveryTest`, `ui.integrations.IntegrationsWiringTest` |
| Diagnostics sources, credential-safe bounded error history | pass — `DiagnosticsTest` (4 tests) |
| Cached process RSS probe (`RssProbeTest`) | pass — 5 tests: fresh-reading cache reuse, 10-second expiry, invalid-reading rejection and retry, and `WorkingSet64` text parsing |
| Recovery notices on startup and interruption (`AppStateRecoveryTest`, `AgentCoordinatorRecoveryTest`) | pass — 5 tests; `AgentsView` renders the notices |
| Conversation export/import, branching, flags, Markdown rendering | pass |
| Platform runtime profiles and bounded executors | pass — 11 tests |
| UI accessibility and shortcuts | pass — 12 tests |
| AP CSA syntax enforcement across main, test, and example sources | pass — 1 test |
| Stress, restart recovery, failure injection and bounded concurrency | pass |
| Complexity, database and memory benchmarks | pass — 4 benchmarks; `BudgetProbeTest` skipped here (gated); `MemoryBudgetProbe` not discovered (gated, CI benchmark above) |
| SVG assets and provenance | present and catalogued — 12 categories / 119 files in `licenses/assets/SVG_CATALOG.md`; structural/provenance check, not a JUnit assertion |
| Distribution notices and parity script | proof run staged 16 notice files into each parity root; `verify-parity.ps1` compared 25 vs 25 tracked files and 9 jars, exit 0; not a JUnit assertion |

### Search indexer tests

The live `ConversationRepository` indexer, not a deleted `IndexUpdater`, now backs the search assertions: it normalizes with NFKD so accents and case fold to the same alphabet, and writes one positional posting per token occurrence. `SearchServiceTest` therefore covers diacritic-insensitive matching (`Café` matches `cafe`), TF-IDF ranking across documents, and quoted-phrase adjacency in order. Reindexing an edited message removes stale postings (`incrementalUpdateRemovesStalePostings`).

## Runtime and packaging checks on Windows

| Check | Result |
|---|---|
| JDK 25.0.1, classpath Launcher | healthy for 10 s, no exceptions, on JavaFX 21.0.13.1 (recorded 2026-11-30; see `RUNTIME_COMPATIBILITY.md`) |
| Temurin JRE 17.0.21.1, classpath Launcher | healthy for 10 s, no exceptions, on JavaFX 21.0.13.1 (recorded 2026-11-30; see `RUNTIME_COMPATIBILITY.md`) |
| jlink runtime and jpackage app-image under `target/dist/Tetherolide` | rebuilt by the proof script on Windows 2026-11-30; notices staged and `verify-parity.ps1` exited 0 with `PARITY OK` (see `ACCEPTANCE_PROOF.md`) |
| JFR, heap and budget probes | executed and recorded in `PERFORMANCE_RESULTS.md`: 20 s JFR recording, `-Xmx256m` run, gated `BudgetProbeTest` passed (delta 0.0407 MiB against 64 MiB), gated `MemoryBudgetProbe` passed again in the proof run (delta 0.0545501708984375 MiB against 20 MiB for 100,000 messages), packaged `-Xmx96m` run. The 100k/20 MiB target is VERIFIED; warm-idle heap/RSS targets remain unclaimed; proposed RSS revision in `DECISIONS.md`. |
| Cross-target bundles, Temurin JDK 17 image, scripted Windows installer | four portable bundles (linux-x64, linux-aarch64, mac-x64, mac-aarch64), a genuine Temurin JDK 17 jlink image and a scripted install/uninstall were produced and checked 2026-11-30; see `docs/DISTRIBUTION.md`. Not JUnit assertions. |

## Outstanding verification

No live provider call is made in the ordinary suite, and no signed installer is produced. macOS GUI execution is unverified; Linux verification is limited to one `linux-x64` liveness run under WSL2, with no other target executed and no GUI inspection. JFR profiling is executed and recorded in `PERFORMANCE_RESULTS.md`; process RSS is now reported on Windows through a bounded cached PowerShell probe and on Linux through `/proc`, with `RssProbeTest` covering cache and parsing behavior. The FULL_PLAN warm-idle heap/RSS targets are still not verified under controlled warm steady-state conditions, and a revised RSS target is proposed in `DECISIONS.md` for release review. Temurin is selected as the JDK vendor and the bundled runtime has been audited (`licenses/third-party/BUNDLED_JDK.md`), but the exact Temurin build is not pinned and professional legal review and trademark clearance remain release gates.
