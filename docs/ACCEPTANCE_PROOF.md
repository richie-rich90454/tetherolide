# Acceptance Proof

This document records evidence for `FULL_PLAN.md` section 26 and the repository's reproducible verification workflow. A passing fixture test proves only the behavior exercised; it does not establish live vendor compatibility or satisfy a legal release gate.

## Current verification

**Latest local verification:** 2026-12-06 · **Host:** Windows 11 x64 · **JDK:** Oracle 25.0.1 · **Maven:** 3.9.14 · **JavaFX:** 21.0.13.1 (`win`).

The latest local full suite passed with **427 tests, 0 failures, 0 errors, and 6 assumption skips**. GitHub Actions run [47624857683](https://github.com/richie-rich90454/tetherolide/actions/runs/47624857683) passed the prior **420-test** Ubuntu suite; that run predates the native credential-store and packaging updates in this proof, so a fresh hosted run is pending. The six local skips are four live-provider cases requiring credentials, one POSIX-only read-only-directory case unavailable under Windows ACLs, and the opt-in heap probe; hosted Ubuntu had the same total, with the POSIX-only case running and the Windows-only RSS integration check skipped. Full skip details are in [`TEST_RESULTS.md`](TEST_RESULTS.md).

The 2026-12-06 local `scripts/verification/prove.ps1 -TimeoutSeconds 1800` run completed all nine steps:

```text
[prove] PASS tests exit=0 112s
[prove] PASS classpath exit=0 4s
[prove] PASS lint exit=0 5s
[prove] PASS benchmarks exit=0 612s
[prove] PASS screenshots exit=0 84s
[prove] PASS jar exit=0 4s
[prove] PASS package-windows exit=0 9s
[prove] PASS copy-notices exit=0 1s
[prove] PASS verify-parity exit=0 1s
[prove] RESULT: PASS - 9 steps
```

The proof includes all six budget/benchmark checks and the one-million-message on-disk history workload. Its 100,000-message probe observed -0.023 MiB net post-GC heap delta against the 20 MiB limit. The Windows million-message run appended in 506.9 seconds and returned its first 50-row page in 4.9 seconds. These observations do not establish the separate warm-idle heap or RSS targets.

After the local proof, the full suite passed with 427 tests and zero failures or errors. Its Windows-only RSS integration test reads the current process working set through PowerShell with a bounded cold-start timeout. The refreshed screenshot capture validated all 27 PNGs and resolved interactive JavaFX colors in both themes, including the selected module and Library icons, primary and disabled actions, hover, focus, checkbox, dropdown arrow, and dialog surface. The dark Library selection uses a neutral sidebar surface, the Settings theme checkbox follows the applied stylesheet, and both Diagnostics themes show a completed local RSS sample.

GitHub Actions run [47624857683](https://github.com/richie-rich90454/tetherolide/actions/runs/47624857683) passed every job on the prior tree. The Ubuntu full suite passed with 420 tests and six skips; all six benchmark/budget probes and the one-million-message history workload passed. The workflow verified Java 17 bytecode and launched JavaFX 21 on JDK 17 and JavaFX 25 on JDK 25 under Xvfb, creating the application database without startup exceptions. Hosted matrix jobs launched both profiles on macOS x64, macOS ARM64, and Linux ARM64. The Windows job passed all 16 theme tests, resolved selected and interactive control states in both palettes, and regenerated all 27 JavaFX captures. The new native credential-store and packaging changes still await this hosted matrix. These are bounded startup and capture checks; they do not establish visual or interactive acceptance on macOS/Linux.

The one-million-message heap deltas (673.2 MiB on the 2026-12-06 Windows proof and 375.6 MiB on the prior Ubuntu CI run) are observed process measurements, not assertions. This scale test verifies on-disk insertion and paged history behavior; it does not substitute for the separate warm-idle heap or RSS targets.

## Screenshots

The capture script regenerated and validated **all 27 PNGs** in `docs/screenshots` on 2026-12-06 from the local JavaFX application, checking PNG signature, minimum size, and exact dimensions. Diagnostic captures now wait for the asynchronous local sample to complete, so both themes show real measurements. Every changed image was committed individually. The light and dark captures for Library, Chat, Edit, Providers, Tools, Settings, and secondary workspaces were visually reviewed; the narrow Chat and Library layouts were also checked. The captures use an isolated temporary database with synthetic Library entries and do not read or modify user data.

| File | Dimensions | Bytes |
|---|---:|---:|
| `agents-dark-1440.png` | 1440x900 | 32216 |
| `agents-light-1440.png` | 1440x900 | 31416 |
| `chat-dark-1440.png` | 1440x900 | 40344 |
| `chat-light-1440.png` | 1440x900 | 39617 |
| `chat-narrow-700.png` | 700x620 | 24151 |
| `chat-narrow-light-700.png` | 700x620 | 23608 |
| `data-dark-1440.png` | 1440x900 | 43525 |
| `data-light-1440.png` | 1440x900 | 43007 |
| `diagnostics-dark-1440.png` | 1440x900 | 39315 |
| `diagnostics-light-1440.png` | 1440x900 | 37939 |
| `edit-dark-1440.png` | 1440x900 | 52607 |
| `edit-light-1440.png` | 1440x900 | 51710 |
| `favicon-preview.png` | 256x256 | 2935 |
| `integrations-dark-1440.png` | 1440x900 | 58919 |
| `integrations-light-1440.png` | 1440x900 | 58072 |
| `library-dark-1440.png` | 1440x900 | 69389 |
| `library-light-1440.png` | 1440x900 | 69173 |
| `library-narrow-700.png` | 700x620 | 37212 |
| `library-narrow-light-700.png` | 700x620 | 36788 |
| `models-dark-1440.png` | 1440x900 | 36314 |
| `models-light-1440.png` | 1440x900 | 35660 |
| `providers-dark-1440.png` | 1440x900 | 51664 |
| `providers-light-1440.png` | 1440x900 | 49373 |
| `settings-dark-1440.png` | 1440x900 | 52347 |
| `settings-light-1440.png` | 1440x900 | 52027 |
| `usage-dark-1440.png` | 1440x900 | 31144 |
| `usage-light-1440.png` | 1440x900 | 30448 |

Captures use synthetic knowledge records in a fresh temporary database. They contain no provider credentials or user data; they are file/rendering evidence and do not simulate mouse or keyboard interaction.

## Windows distribution proof

The proof built the JAR and Windows app-image, generated `target/dist/SHA256SUMS.txt`, staged **19** notice and license files in both comparison roots, and passed parity:

```text
First root:    target/dist/Tetherolide
Second root:   target/dist/staging-17
Tracked files: 29 vs 29
Jars compared: 10
PARITY OK: file names, jar entry counts, and SHA-256 of jars and NOTICE match.
```

This is app-image versus classpath-staging parity. It does not establish installer parity or signed distribution. The runtime built in this environment uses the installed Oracle JDK; it must not be described or distributed as Temurin.

## Requirement evidence

| Requirement | Evidence |
|---|---|
| Application-wide design system, themes, responsive layout | `ui/shell`, `ui/theme`, shared styles, `ThemeStylesTest` (16 theme contracts), 27 regenerated screenshots |
| Knowledge Library and search | `ui.library.LibraryView`, `KnowledgeTest`, `SearchServiceTest`, screenshot pair |
| Chat persistence, typed tool calls/results, regeneration, and scoped tool execution | `ConversationPersistenceTest` (including close/reopen), `ConversationBrancherTest`, `ChatToolRunnerTest`, `ChatFlowWiringTest` |
| Provider tool-call protocol round-trips | `OpenAiAdapterTest`, `AnthropicAdapterTest`, `OllamaAdapterTest` request serialization tests |
| Provider schema formats and capability knowledge | `ToolSchemaBuilderTest`, model capability assertions, `AccountRepositoryTest`, migration V5 |
| Tool permissions, Git risk mapping, audit | `ToolOperationTest`, `DefaultPermissionEngineTest`, `AuditLogTest`, `ChatToolRunnerTest` |
| Native agent, planning, workspace-scoped tools | `AgentEngineTest`, `AgentPlannerTest`, `ScopedToolsTest`, `ScopedWorkspaceAgentTest` |
| Provider compatibility profiles | `ProviderCompatibilityMatrixTest` across documented profiles, using local fixtures only |
| MCP, plugins, external harnesses | `mcp.*Test`, `plugin.*Test`, harness adapter fixture tests |
| Database migration, backup and recovery | `MigrationTest`, repository tests, `BackupServiceTest`, recovery tests |
| Java 17 bytecode and zero-warning source lint | `pom.xml`, `verify-java17.ps1`, direct `javac -Xlint:all -Werror` proof step |
| Windows package and notices | `package-windows.ps1`, `copy-notices.ps1`, `verify-parity.ps1` |

## Open external and release gates

These are still requirements to close before making broader release claims:

- Live provider, OAuth, and harness tests need real accounts and credentials. Current results are fixture-based.
- Native Windows Credential Manager, macOS Keychain, and Linux Secret Service adapters are implemented. Windows CRUD is verified on the Windows host, while Linux command behavior has an isolated fake-process contract test; live Linux Secret Service and macOS Keychain operations still need native-host verification. The encrypted-file fallback key remains in local settings, so fallback protection does not cover a full-profile attacker.
- Bounded JavaFX 21/JDK 17 and JavaFX 25/JDK 25 startup passed on hosted macOS x64, macOS ARM64, and Linux ARM64; Linux x64 also passed under Xvfb. Visual and interactive macOS/Linux acceptance and physical GPU rendering remain unverified. The Intel macOS JavaFX 25 smoke uses Prism software rendering due to the hosted VM's Metal/ES2 limitations.
- Warm-idle heap (96 MiB) and RSS (180 MiB) targets have not been measured under controlled steady-state conditions. GUI RSS was previously measured above 180 MiB; the proposed 384 MiB revision in `DECISIONS.md` requires release review. `FULL_PLAN.md` is unchanged.
- Exact Temurin build/hash pinning, runtime rebuild, and re-audit remain open.
- MSI/EXE, DMG/PKG, DEB/RPM, signing, notarization, and installed-versus-portable parity require release infrastructure and signing keys.
- Professional license review and trademark clearance require human sign-off. No local model weights are bundled; provider setup targets an external local runtime.

The current successful local proof does not close these external gates. Track them in [`KNOWN_LIMITATIONS.md`](KNOWN_LIMITATIONS.md) and [`IMPLEMENTATION_STATUS.md`](IMPLEMENTATION_STATUS.md).
