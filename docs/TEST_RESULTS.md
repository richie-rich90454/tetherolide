# Test Results

Latest local full-suite run: 2026-12-19, Windows 11 x64, Oracle JDK 25.0.1 (HotSpot 64-bit), Apache Maven 3.9.14, JavaFX 21.0.13.1, JavaFX classifier `win`. It completed with **1427 tests, 0 failures, 0 errors, and 10 assumption skips**, `BUILD SUCCESS`. The nine-step local proof was re-run on this tree and its result is recorded in `ACCEPTANCE_PROOF.md`. GitHub Actions run [47638508258](https://github.com/richie-rich90454/tetherolide/actions/runs/47638508258) verified an earlier 427-test tree; no hosted run exists for this tree yet, so hosted results are historical.

```text
$env:JAVA_HOME='C:\Program Files\Java\jdk-25'
.\mvnw.cmd -B clean test
Tests run: 1427, Failures: 0, Errors: 0, Skipped: 13
BUILD SUCCESS
```

Surefire includes skipped tests in `Tests run`: the local Windows suite contains 1427 cases with zero failures and errors and thirteen assumption skips. They are four live-provider cases (`LiveModelDiscoveryTest` 1, `LiveProviderSmokeTest` 3), the POSIX-only read-only-directory case (`DiskFailureTest` 1), two POSIX-only disk-pressure cases (`DiskPressureFailureTest`), the opt-in heap probe (`BudgetProbeTest` 1), the gated warm-idle benchmark (`WarmIdleBenchmarkTest` 1), the SecureDirectoryStream assertion that cannot run on the Windows provider (`SecurePathAccessTest` 1), and three POSIX-only permission checks (`PluginTrustStorePermissionsTest`). The suite covers unit, integration, storage/migration, provider protocol, security, AP CSA syntax, quality metrics, end-to-end application behavior, JavaFX interaction harness, stress and failure tests. SVG provenance and distribution notices remain structural checks, not JUnit assertions.

`.github/workflows/ci.yml` runs the full suite on Ubuntu and an additional Windows UI job. That UI job runs `ThemeStylesTest`, resolves selected, hover, focus, disabled, checkbox, dropdown, and dialog colors in both themes through JavaFX, captures all 27 light/dark and responsive views, and uploads them as a workflow artifact. The capture script fails if either theme-state result is missing.
Both workflow files also pass `actionlint` validation.

## Environment-gated skips

All reported skips are JUnit assumption skips, not disabled tests and not failures. Counts below are from the 2026-12-19 local Windows run; Ubuntu CI exercises different native cases (for example the Windows Credential Manager and RSS integration tests, and the POSIX disk cases it can run).

| Test class | Count | Why |
|---|---:|---|
| `com.tetherolide.live.LiveModelDiscoveryTest` | 1 | Environment-gated live-provider test; requires the configured provider URL, model, credential reference, and API key. |
| `com.tetherolide.live.LiveProviderSmokeTest` | 3 | Same live-provider credential gate. |
| `com.tetherolide.failure.DiskFailureTest` | 1 | Needs POSIX read-only permissions; Windows ACLs still allow writes. |
| `com.tetherolide.failure.DiskPressureFailureTest` | 2 | Same POSIX permission assumption. |
| `com.tetherolide.performance.BudgetProbeTest` | 1 | Gated by `-Dtetherolide.budget.enabled=true`; the probe runs separately in the benchmark workflow. |
| `com.tetherolide.performance.WarmIdleBenchmarkTest` | 1 | Gated by `-Dtetherolide.benchmark.enabled=true`. |
| `com.tetherolide.policy.SecurePathAccessTest` | 1 | The strict assertion requires SecureDirectoryStream, which the Windows provider lacks. |

No credential value is printed or written to reports by the live-provider gate.

### Which budget probe is actually in the run

Two gated probes exist, but only one belongs to `mvn -B clean test`:

- `com.tetherolide.performance.BudgetProbeTest.onePageStaysBoundedAgainstHeapCeiling` matches Surefire's default `*Test.java` include, so it is discovered and is the sixth skip. It counts as a passing test instead of a skip only when `-Dtetherolide.budget.enabled=true` is set, as `scripts/development/check-budget.ps1` does. It is run separately with that flag by `ci-benchmarks.ps1` and passed in the proof run; see `ACCEPTANCE_PROOF.md`.
- `com.tetherolide.stress.MemoryBudgetProbe.onePageDoesNotRetainTheWholeHistory` is gated by `-Dtetherolide.stress.memory=true`. Its filename does not match Surefire's default include patterns, so plain `mvn test` does not discover it; it is pulled in only by an explicit `-Dtest=MemoryBudgetProbe`, as `scripts/development/ci-benchmarks.ps1` does. It is neither in the ordinary suite nor in the six Windows skips.

Neither probe's heap threshold was measured in the ordinary full-suite run; the separate gated runs
are recorded below and in `ACCEPTANCE_PROOF.md`, with earlier probe history in `PERFORMANCE_RESULTS.md`.

## Proof script and compiler check

`scripts/verification/prove.ps1` is the reproducible entry point: it checks `JAVA_HOME`, runs
`mvn -B clean test`, resolves the test-scope Maven classpath, compiles all main and test sources
directly with `javac -Xlint:all -Werror`, then runs the benchmark, screenshot and Windows packaging
scripts. It stops on the first nonzero exit and prints a `[prove]` summary with one line per step.
The 2026-12-06 proof tree passed all nine proof steps: tests (112 s), classpath (4 s), strict lint (5 s),
benchmarks including the million-message test (612 s), screenshots (84 s), JAR (4 s), Windows
app-image (9 s), notice staging (1 s), and parity (1 s). Hosted CI run 47638508258 also verified
585 class files at Java 17 major version 61. JNA tests use a JDK 24+ activated native-access option; warnings from
separate JavaFX capture and Maven/Jansi tools are not compiler warnings.

## Gated memory-budget probe (CI benchmark)

The ordinary full-suite headline above does not include `MemoryBudgetProbe`: its filename misses Surefire's
default include patterns, so plain `mvn test` neither discovers nor skips it. It is gated by
`-Dtetherolide.stress.memory=true` and enabled by `scripts/development/ci-benchmarks.ps1`, which
`.github/workflows/ci.yml` calls as a named step. Exact command and result:

```text
mvn -q test -Dtest=MemoryBudgetProbe -Dtetherolide.stress.memory=true
BUILD SUCCESS
```

The probe inserts 100,000 indexed messages through `ConversationRepository.appendMessages`, loads
one 100-row page, runs GC after the load and discards the page before reading heap. In the latest
2026-12-06 GitHub Actions benchmark it passed the 20 MiB budget. Heap deltas depend on collection
timing; local proof measurements are recorded in `PERFORMANCE_RESULTS.md`.
Heap deltas vary with garbage collection and measurement noise; the configured ceiling is 20 MiB.
This is a gated CI-benchmark assertion, not part of the ordinary suite; all six benchmark and
budget tests passed with `Tests run: 6, Failures: 0, Errors: 0, Skipped: 0`. The same script then
passed the one-million-message indexed history workload described below. Details and other
measurements are in `ACCEPTANCE_PROOF.md` and `PERFORMANCE_RESULTS.md`.

## Million-message indexed history

The CI benchmark entry point runs `HistoryStressTest` with
`-Dtetherolide.stress.messages=1000000` after the six budget and benchmark probes. GitHub Actions
run [47638508258](https://github.com/richie-rich90454/tetherolide/actions/runs/47638508258) passed
this test on Ubuntu with Temurin JDK 25: 318.8 seconds to append, 3.20 seconds for the first page,
and 575.1 MiB observed heap delta. The latest full proof passed locally on Windows: 506.9 seconds
to append and 4.9 seconds for the first page (measured heap delta 673.2 MiB). Earlier hosted
measurements are historical. These are observed runtime measurements, not hard timing budgets; this test verifies
on-disk scale and bounded paging,
not the separate warm-idle heap/RSS targets.

## Coverage by area

| Area | Result |
|---|---|
| H2 migrations V1–V5, repositories (including projects), attachments, backup/restore manifest | pass |
| Provider protocols (OpenAI, Anthropic, Ollama), SSE/NDJSON, cancellation, credentials, profiles | pass — 21 fixture-based tests, including tool-call request serialization |
| Provider routing policy (`ProviderRoutingTest`) | pass — 5 tests |
| Provider compatibility matrix (`ProviderCompatibilityMatrixTest`) | pass — 1 test; discovery, one streaming completion and the error path recorded for every profile in `profiles.json` against a local fixture; results in `PROVIDER_COMPATIBILITY.md`. Adapter-family fixture PASS only, not live-provider verification. |
| Compatibility and profile support tests (`ProviderProfilesTest`, `RuntimeProfileTest`) | pass — profile loading/lookup (2 tests) and runtime-profile/bounded-executor selection (5 tests); their counts are already included in the provider-protocol (21) and platform-profile (11) rows below |
| OAuth2 PKCE, device authorization, refresh, token reference storage, OAuth UI | pass — 22 tests |
| Native credential-store selection, migration and platform adapters | pass — 9 credential tests: encrypted-store migration/fallback, Windows Credential Manager CRUD, and isolated Linux Secret Service command behavior; macOS Keychain and live Linux vault checks remain host gates |
| Permission engine, audit hash chain, filesystem/terminal/Git tools, Git conflict analysis | pass — 19 tests |
| Native agent loop, checkpoints, native subagent delegation, failure propagation | pass |
| Bounded native planning with dependency ordering and resume (`AgentPlannerTest`) | pass — 4 tests |
| Chat prompt persistence and regeneration through real conversation branches | pass — `ConversationPersistenceTest`, `ConversationBrancherTest` |
| Chat native tool loop, permission checks, cancellation and provider continuation | pass — `ChatToolRunnerTest`, `ToolOperationTest`, `ToolSchemaBuilderTest`, `ChatFlowWiringTest`, and serialization cases in all three adapter tests |
| JavaFX-thread I/O offloading and bounded stream buffers/queues (`ChatStreamCapTest`, `ProviderHttpBoundTest`) | pass — 3 tests |
| Context budgeting, token estimators and adapters, cache accounting, summarization, retrieval | pass — 46 tests (21 context incl. 9 summarization/retrieval, 23 token, 2 cache) |
| Indexed search, knowledge library, model comparison, prompt presets | pass — 24 tests; `SearchServiceTest` (9 tests) exercises the live indexer directly, including `diacriticsAndCaseDoNotAffectMatching`, `rankingUsesTermFrequencyAndInverseDocumentFrequency` and `quotedPhrasesRequireAdjacentTermsInOrder` |
| MCP stdio and HTTP/SSE protocol fixtures, untrusted tool denial, HTTP `Mcp-Session-Id` echo | pass — 16 tests; echo case in `HttpMcpClientTest.echoesAssignedSessionIdOnLaterRequests` |
| ACP and Codex adapters against local JSON-RPC fixtures | pass — Codex experimental and version-pinned |
| OpenCode HTTP and Claude Code CLI adapters against local fixtures | pass — 9 tests |
| Plugin manifests, integrity, tools and stdio/HTTP/WebSocket transports, trust enforcement, runtime `tools/list` discovery and start/stop control | pass — 40 tests in the earlier tree; added discovery coverage in `PluginDiscoveryTest` |
| Workspace-scoped native tools | pass — `tool.ScopedToolsTest`, `e2e.ScopedWorkspaceAgentTest` |
| Agents Resume / Usage Refresh / focused shell header | pass — `ui.agents.AgentsResumeWiringTest`, `ui.usage.UsageRefreshWiringTest`; wiring coverage verifies global run/model counters stay out of the shared header |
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
| Distribution notices and parity script | 2026-12-06 proof staged 19 notice files into each parity root; `verify-parity.ps1` compared 29 vs 29 tracked files and 10 jars, exit 0; not a JUnit assertion |

### Search indexer tests

The live `ConversationRepository` indexer, not a deleted `IndexUpdater`, now backs the search assertions: it normalizes with NFKD so accents and case fold to the same alphabet, and writes one positional posting per token occurrence. `SearchServiceTest` therefore covers diacritic-insensitive matching (`Café` matches `cafe`), TF-IDF ranking across documents, and quoted-phrase adjacency in order. Reindexing an edited message removes stale postings (`incrementalUpdateRemovesStalePostings`).

## Runtime and packaging checks on Windows

| Check | Result |
|---|---|
| JDK 25.0.1, classpath Launcher | healthy for 10 s, no exceptions, on JavaFX 21.0.13.1 (recorded 2026-11-30; see `RUNTIME_COMPATIBILITY.md`) |
| Temurin JRE 17.0.21.1, classpath Launcher | healthy for 10 s, no exceptions, on JavaFX 21.0.13.1 (recorded 2026-11-30; see `RUNTIME_COMPATIBILITY.md`) |
| jlink runtime and jpackage app-image under `target/dist/Tetherolide` | rebuilt by the proof script on Windows 2026-12-06; JDK 25 launcher includes native access, 19 notice files staged in both parity roots, and `verify-parity.ps1` compared 29 vs 29 files and 10 jars with `PARITY OK` (see `ACCEPTANCE_PROOF.md`) |
| JFR, heap and budget probes | executed and recorded in `PERFORMANCE_RESULTS.md`: 20 s JFR recording, `-Xmx256m` run, gated `BudgetProbeTest` passed (delta 0.02257537841796875 MiB against 64 MiB), latest `MemoryBudgetProbe` passed in the 2026-12-06 proof (delta -0.023 MiB against 20 MiB for 100,000 messages), packaged `-Xmx96m` run. The 100k/20 MiB target is VERIFIED; warm-idle heap/RSS targets remain unclaimed; proposed RSS revision in `DECISIONS.md`. |
| Cross-target bundles, Temurin JDK 17 image, scripted Windows installer | four portable bundles (linux-x64, linux-aarch64, mac-x64, mac-aarch64), a genuine Temurin JDK 17 jlink image and a scripted install/uninstall were produced and checked 2026-11-30; see `docs/DISTRIBUTION.md`. Not JUnit assertions. |

## Outstanding verification

No live provider call is made in the ordinary suite, and no signed installer is produced. CI now smoke-tests JavaFX startup on macOS x64, macOS ARM64, Linux ARM64, and Linux x64 under Xvfb, with JavaFX 21/JDK 17 and JavaFX 25/JDK 25; the Intel macOS JavaFX 25 smoke uses Prism software rendering because the hosted VM cannot provide a usable hardware pipeline. These are bounded startup checks, not visual or interactive acceptance on macOS/Linux, and physical GPU rendering remains unverified. JFR profiling is executed and recorded in `PERFORMANCE_RESULTS.md`; process RSS is reported on Windows through a bounded cached PowerShell probe and on Linux through `/proc`, with `RssProbeTest` covering cache and parsing behavior. The FULL_PLAN warm-idle heap/RSS targets are still not verified under controlled warm steady-state conditions, and a revised RSS target is proposed in `DECISIONS.md` for release review. Temurin is selected as the JDK vendor and the bundled runtime has been audited (`licenses/third-party/BUNDLED_JDK.md`), but the exact Temurin build is not pinned and professional legal review and trademark clearance remain release gates.
