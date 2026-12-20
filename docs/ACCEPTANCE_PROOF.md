# Acceptance Proof

This document records evidence for `FULL_PLAN.md` section 26 and the repository's reproducible verification workflow. A passing fixture test proves only the behavior exercised; it does not establish live vendor compatibility or satisfy a legal release gate.

## Current verification

**Latest local verification:** 2026-12-19 · **Host:** Windows 11 x64 · **JDK:** Oracle 25.0.1 · **Maven:** 3.9.14 · **JavaFX:** 21.0.13.1 (`win`).

The merged tree passed the full suite with **1425 tests, 0 failures, 0 errors, and 13 assumption skips** (`BUILD SUCCESS`), then the nine-step proof:

```text
[prove] PASS tests exit=0 164s
[prove] PASS classpath exit=0 3s
[prove] PASS lint exit=0 19s
[prove] PASS benchmarks exit=0 742s
[prove] PASS screenshots exit=0 87s
[prove] PASS jar exit=0 11s
[prove] PASS package-windows exit=0 12s
[prove] PASS copy-notices exit=0 1s
[prove] PASS verify-parity exit=0 1s
[prove] RESULT: PASS - 9 steps
```

The benchmark step includes the budget and memory checks plus the one-million-message on-disk history workload; exact figures are recorded in [`PERFORMANCE_RESULTS.md`](PERFORMANCE_RESULTS.md). The 100,000-message history probe remains inside its 20 MiB budget.

Hosted GitHub Actions run [47638508258](https://github.com/richie-rich90454/tetherolide/actions/runs/47638508258) verified an earlier 427-test tree; no hosted run exists for this tree. Hosted results are historical and do not substitute for the local proof above. Skip details are in [`TEST_RESULTS.md`](TEST_RESULTS.md).

## Screenshots

The capture script regenerated and validated **all 27 PNGs** in `docs/screenshots` on 2026-12-19 from the local JavaFX application, checking PNG signature, minimum size, and exact dimensions. Diagnostic captures now wait for the asynchronous local sample to complete, so both themes show real measurements. Every changed image was committed individually. The light and dark captures for Library, Chat, Edit, Providers, Tools, Settings, and secondary workspaces were visually reviewed; the narrow Chat and Library layouts were also checked. The captures use an isolated temporary database with synthetic Library entries and do not read or modify user data.

| File | Dimensions | Bytes |
|---|---:|---:|
| `agents-dark-1440.png` | 1440x900 | 34385 |
| `agents-light-1440.png` | 1440x900 | 33576 |
| `chat-dark-1440.png` | 1440x900 | 48608 |
| `chat-light-1440.png` | 1440x900 | 47157 |
| `chat-narrow-700.png` | 700x620 | 28308 |
| `chat-narrow-light-700.png` | 700x620 | 27661 |
| `data-dark-1440.png` | 1440x900 | 40941 |
| `data-light-1440.png` | 1440x900 | 39873 |
| `diagnostics-dark-1440.png` | 1440x900 | 43635 |
| `diagnostics-light-1440.png` | 1440x900 | 41756 |
| `edit-dark-1440.png` | 1440x900 | 52055 |
| `edit-light-1440.png` | 1440x900 | 51004 |
| `favicon-preview.png` | 256x256 | 2935 |
| `integrations-dark-1440.png` | 1440x900 | 57564 |
| `integrations-light-1440.png` | 1440x900 | 56442 |
| `library-dark-1440.png` | 1440x900 | 72563 |
| `library-light-1440.png` | 1440x900 | 72188 |
| `library-narrow-700.png` | 700x620 | 36441 |
| `library-narrow-light-700.png` | 700x620 | 35756 |
| `models-dark-1440.png` | 1440x900 | 41357 |
| `models-light-1440.png` | 1440x900 | 40709 |
| `providers-dark-1440.png` | 1440x900 | 53344 |
| `providers-light-1440.png` | 1440x900 | 52474 |
| `settings-dark-1440.png` | 1440x900 | 57135 |
| `settings-light-1440.png` | 1440x900 | 55127 |
| `usage-dark-1440.png` | 1440x900 | 39735 |
| `usage-light-1440.png` | 1440x900 | 38377 |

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
- Native Windows Credential Manager, macOS Keychain, and Linux Secret Service adapters are implemented. Windows CRUD is verified on the Windows host, while Linux command behavior has an isolated fake-process contract test; live Linux Secret Service and macOS Keychain operations still need native-host verification. The encrypted-file fallback now requires a user-supplied passphrase that is never persisted, so it no longer stores its key beside the ciphertext; a full-profile attacker while the app runs is still out of scope.
- Bounded JavaFX 21/JDK 17 and JavaFX 25/JDK 25 startup passed on hosted macOS x64, macOS ARM64, and Linux ARM64; Linux x64 also passed under Xvfb. Visual and interactive macOS/Linux acceptance and physical GPU rendering remain unverified. The Intel macOS JavaFX 25 smoke uses Prism software rendering due to the hosted VM's Metal/ES2 limitations.
- Warm-idle heap (96 MiB) and RSS (180 MiB) targets have not been measured under controlled steady-state conditions. GUI RSS was previously measured above 180 MiB; the proposed 384 MiB revision in `DECISIONS.md` requires release review. `FULL_PLAN.md` is unchanged.
- Exact Temurin build/hash pinning, runtime rebuild, and re-audit remain open.
- MSI/EXE, DMG/PKG, DEB/RPM, signing, notarization, and installed-versus-portable parity require release infrastructure and signing keys.
- Professional license review and trademark clearance require human sign-off. No local model weights are bundled; provider setup targets an external local runtime.

The current successful local proof does not close these external gates. Track them in [`KNOWN_LIMITATIONS.md`](KNOWN_LIMITATIONS.md) and [`IMPLEMENTATION_STATUS.md`](IMPLEMENTATION_STATUS.md).

