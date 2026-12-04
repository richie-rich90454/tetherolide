# HANDOFF — Tetherolide

## 1. Where things stand

Repository: `C:\Users\rjian\Desktop\tetherolide` (Windows, PowerShell, JDK 25 at
`C:\Program Files\Java\jdk-25`, Maven 3.9.14, JavaFX 21.0.13.1, classifier `win`).

The application is a complete JavaFX desktop AI workspace built from `FULL_PLAN.md`.
The user's latest request was "make it fully functional and not the current toy it is".
Work in this session closed the concrete, evidence-backed gaps found by a static audit;
it did **not** add fake or demo functionality.

### Commits at handoff

```
02c10be docs(screenshots): refresh images after workspace and integrations changes
ca33e88 feat(workspace): scope agent tools to chosen project and make integrations actionable
3624f1d docs(screenshots): refresh final captured images
c6c6512 docs(proof): record final nine-step proof timings
ea99e44 build(proof): clear stale distribution output before clean to avoid OS file locks
```

At the moment of writing, these documentation files are **modified but uncommitted**:
`README.md`, `docs/ACCEPTANCE_PROOF.md`, `docs/CONTINUATION.md`,
`docs/IMPLEMENTATION_STATUS.md`, `docs/KNOWN_LIMITATIONS.md`,
`docs/RUNTIME_COMPATIBILITY.md`, `docs/TEST_RESULTS.md`, `docs/UI_GUIDE.md`.
A documentation subagent made those edits and then hit the usage limit before reporting;
review them, then commit. Java sources, `pom.xml`, scripts and screenshots are committed.

## 2. What changed in this session

1. **Workspace scoping (real defect fix).** `AppState.toolsFor(String)` builds fresh native
   filesystem/terminal/git tools rooted at the folder selected in Edit mode; MCP and plugin
   tools are reused. `EditView.run()` validates the folder and uses those tools. Previously
   the project chooser was cosmetic. Evidence: `app/AppState.java`, `ui/edit/EditView.java`,
   `tool/ScopedToolsTest.java`, `e2e/ScopedWorkspaceAgentTest.java`.
2. **Agent recovery is actionable.** `AgentsView` now has a Resume button for
   `PAUSED`, `WAITING_FOR_APPROVAL`, `CANCELLED` and `FAILED` runs, calls
   `AgentCoordinator.resume` on a bounded worker, and uses the run's own workspace-scoped
   tools. Evidence: `ui/agents/AgentsView.java`, `ui/agents/AgentsResumeWiringTest.java`.
3. **Live UI state.** `UsageView.refresh()` is public with a Refresh button; `MainShell`
   refreshes it on navigation and replaced the hardcoded "Ready" footer with live
   active-run and discovered-model counts. Evidence: `ui/usage/UsageView.java`,
   `ui/shell/MainShell.java`, `ui/usage/UsageRefreshWiringTest.java`.
4. **Integrations is a control surface.** Add/Test/Remove MCP servers with JSON persistence,
   plugin Rescan and Start/Stop, runtime `tools/list` discovery merged with declared `tool:`
   capabilities, and explicit start/discovery failure reasons on descriptors.
   Evidence: `ui/integrations/IntegrationsView.java`, `mcp/McpManager.java`,
   `mcp/McpJson.java`, `plugin/PluginRegistry.java`, `plugin/PluginDescriptor.java`,
   `mcp/McpManagerConfigTest.java`, `plugin/PluginDiscoveryTest.java`.
5. **External harnesses can actually run.** New `ui/integrations/HarnessRunPanel.java`
   calls `createSession`, `submit` and `cancel`, with bounded, credential-sanitized output.
   Evidence: `ui/integrations/HarnessRunPanel.java`, `ui/integrations/IntegrationsWiringTest.java`.
6. **One-click local provider setup.** `ProvidersView` has Ollama / LM Studio /
   LocalAI-llama.cpp / vLLM buttons that add or reuse an account and run discovery.
   Evidence: `ui/providers/ProvidersView.java`, `IntegrationsWiringTest.java`.
7. **HTTP MCP session stickiness.** `HttpMcpClient` captures `Mcp-Session-Id` on initialize
   and echoes it on later requests. Test: `HttpMcpClientTest.echoesAssignedSessionIdOnLaterRequests`.
8. **Concurrency hardening.** `SimpleToolRegistry` methods are synchronized because plugins
   can now register tools at runtime while agent threads read them.
9. The static `McpManager.forConfigPath` registry was replaced with a normal
   `AppState.getMcp()` accessor.

## 3. Verification facts (authoritative)

Run on committed code `ca33e88` plus the regenerated screenshots:

- `mvn -B clean test`: **383 tests, 0 failures, 0 errors, 6 skips**, BUILD SUCCESS.
- `mvn -B clean test-compile`: BUILD SUCCESS, **zero compiler warnings** under
  `-Xlint:all -Werror`.
- `scripts/verification/prove.ps1`: **`RESULT: PASS - 9 steps`**. Step times: tests 133 s,
  classpath 3 s, lint 5 s, benchmarks 80 s, screenshots 17 s, jar 4 s, package-windows 8 s,
  copy-notices 1 s, parity 1 s.
- Gated benchmark suite: **6/6 passed**; 100,000-message history delta `0.05455 MiB`
  against 20 MiB; `BudgetProbe` `0.03848 MiB` against 64 MiB.
- **14** headless PNG screenshots validated by signature, size and exact dimensions.
- Windows package built and hashed; **PARITY OK** (25 vs 25 tracked files, 9 jars).
- Six ordinary-suite skips: 4 live-provider env-gated (`LiveModelDiscoveryTest` 1,
  `LiveProviderSmokeTest` 3), 1 Windows read-only-directory assumption (`DiskFailureTest`),
  1 gated `BudgetProbeTest`. `MemoryBudgetProbe` is discovered only by `ci-benchmarks.ps1`,
  not plain `mvn test`.
- One intermediate run reported 383 tests with 1 failure; the identity was not captured.
  The next three consecutive runs and the nine-step proof run all passed with 0 failures.
  Treat it as a possible flake worth watching, not as a confirmed defect.

The proof was first run on code commit `ca33e88` (tests 133 s, benchmarks 80 s). After all
documentation was committed as `fe13b63`, it was run again on the final committed tree and
passed all nine steps again: tests 231 s, classpath 5 s, lint 7 s, benchmarks 144 s,
screenshots 24 s, jar 7 s, package-windows 17 s, copy-notices 2 s, parity 1 s. Two screenshots
were regenerated by that final run and committed separately. No code changed between the two
proof runs.

## 4. Commands

```powershell
# compile with warnings-as-errors
$env:MAVEN_OPTS='-Duser.language=en -Duser.country=US'
mvn -B clean test-compile

# full suite
mvn -B clean test

# one-command proof (includes tests, lint, benchmarks, screenshots, jar, package, parity)
$env:JAVA_HOME='C:\Program Files\Java\jdk-25'
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verification/prove.ps1
```

`prove.ps1` clears `target/dist` before `clean` to avoid a stale packaged `.exe` file lock.
If `mvn clean` ever fails to delete `target\dist\Tetherolide\Tetherolide.exe`, remove that
directory manually and retry.

## 5. Remaining honest gaps (do not claim these as done)

1. **No bundled local model / no live credentials.** Chat and Edit still require a configured
   provider or a local server the user runs. One-click setup helps, but there is no
   out-of-the-box inference. Live provider compatibility is unverified.
2. **Native harness still needs a model.** Independence is from Codex/OpenCode/Claude, not
   from an LLM endpoint.
3. **Chat tool calls are not executed.** `ChatView` renders tool-call chunks but does not
   build a tool loop; tool execution is a real feature of Edit mode only.
4. **Credential encryption key is stored in the same H2 database** the encrypted credential
   store protects; native OS credential stores are interface hooks only.
5. **Warm-idle heap/RSS targets** from FULL_PLAN 16.6 are not claimed; measured GUI RSS
   exceeds the provisional 180 MiB figure and a revised 384 MiB target awaits review.
6. **macOS and Linux ARM64 GUI execution unverified**; signed MSI/EXE/DMG/PKG/DEB/RPM and
   notarization were not produced.
7. **Legal review** (GPLv3, GPLv2+CE/OpenJFX, H2 MPL election, trademark clearance) is pending.
8. **Resumed runs deny protected operations** in `AgentsView` because that view has no
   interactive approval UI; use Edit mode for approvals.
9. Runtime plugin registration cannot unregister old tools; stale entries deny execution
   after their process is stopped, but they remain listed.
10. No live JavaFX interaction test was run for the new panels; they were compile-checked
    and covered by source-level wiring tests.

## 6. Next actions, in order

1. Done: documentation was reconciled to 383 tests and `HANDOFF.md` was written and
   committed (`fe13b63`).
2. Done: `scripts/verification/prove.ps1` passed 9/9 on the final committed tree.
3. If the user still considers the app a "toy", the highest-value remaining work is a real
   chat tool-execution loop (gap 3) and a genuine OS keychain backend (gap 4). Both are
   substantial; consult `architecture` + `plan-writing` before implementing, delegate to
   `backend-specialist`/`security-auditor`, and add deterministic tests.
4. Do not push, publish, or claim live provider compatibility without credentials and
   target hardware.

## 7. Style constraints still in force

Java 17 target, AP CSA-readable code: no lambdas, method references, `var`, streams,
switch expressions, records, sealed classes, pattern matching, text blocks, or custom
generic declarations. Named `Runnable`/`EventHandler` classes. `-Xlint:all -Werror`
must stay clean. No new dependencies. All work stays local; no external publishing.
