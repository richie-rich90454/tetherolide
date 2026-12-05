# Acceptance Proof

This document records evidence for `FULL_PLAN.md` section 26 and the repository's reproducible verification workflow. A passing fixture test proves only the behavior exercised; it does not establish live vendor compatibility or satisfy a legal release gate.

## Verified worktree

**Date:** 2026-12-05 · **Host:** Windows 11 x64 · **JDK:** Oracle 25.0.1 · **Maven:** 3.9.14 · **JavaFX:** 21.0.13.1 (`win`).

`scripts/verification/prove.ps1 -TimeoutSeconds 1200` completed all nine steps with exit 0. The helper prefers PowerShell 7 when available, matching CI and the project scripts.

```text
[prove] PASS tests exit=0 201s
[prove] PASS classpath exit=0 3s
[prove] PASS lint exit=0 8s
[prove] PASS benchmarks exit=0 118s
[prove] PASS screenshots exit=0 47s
[prove] PASS jar exit=0 5s
[prove] PASS package-windows exit=0 9s
[prove] PASS copy-notices exit=0 1s
[prove] PASS verify-parity exit=0 1s
[prove] RESULT: PASS - 9 steps
```

## Tests and compiler

The full ordinary suite reported **403 tests, 0 failures, 0 errors, and 6 assumption skips**. Skips are four live-provider cases that require real credentials, one POSIX-only read-only-directory case unavailable on Windows ACLs, and the opt-in heap probe. The complete output and coverage map are in [`TEST_RESULTS.md`](TEST_RESULTS.md).

The benchmark step separately passed all six probes, including the opt-in heap probe and the 100,000-message / 20 MiB history budget. Direct `javac --release 17 -Xlint:all -Werror` compiled main and test sources with no warnings.

The 2026-12-05 benchmark observations were:

```text
[budget] heap before page: 5.751197814941406 MiB
[budget] heap after page: 5.773895263671875 MiB
[budget] heap delta: 0.02269744873046875 MiB (64 MiB ceiling)
[benchmark] hash lookup: 0.3159 ms; linear scan: 34.2835 ms
[benchmark] context assembly (10000 messages, 20 runs): 3.263735 ms/run
[benchmark] append (2000 rows): 302.3529 ms
[benchmark] indexed pagination: 120.2576 ms cold; 132.801295 ms warm average
[benchmark] inverted search: 133.6516 ms cold; 122.172105 ms warm average
[benchmark] memory benchmark: 0.00264739990234375 MiB measured delta; 51.636 s
[memory] 100000 indexed messages and one 100-row page: -0.06304168701171875 MiB net heap delta; 20.0 MiB budget
```

Heap deltas are noisy measurements, especially after GC; they are reported as observed and are not substituted for the separate controlled warm-idle requirements. The 100,000-message assertion passed under 20 MiB.

## Screenshots

The capture script regenerated and validated **all 22 PNGs** in `docs/screenshots`, checking PNG signature, minimum size, and exact dimensions. The light and dark Library and Chat captures were visually inspected.

| File | Dimensions | Bytes |
|---|---:|---:|
| `chat-dark-1440.png` | 1440x900 | 37144 |
| `edit-dark-1440.png` | 1440x900 | 46659 |
| `agents-dark-1440.png` | 1440x900 | 28679 |
| `models-dark-1440.png` | 1440x900 | 32709 |
| `library-dark-1440.png` | 1440x900 | 63735 |
| `library-light-1440.png` | 1440x900 | 64023 |
| `providers-dark-1440.png` | 1440x900 | 46330 |
| `integrations-dark-1440.png` | 1440x900 | 51931 |
| `usage-dark-1440.png` | 1440x900 | 28127 |
| `data-dark-1440.png` | 1440x900 | 38994 |
| `diagnostics-dark-1440.png` | 1440x900 | 35436 |
| `settings-dark-1440.png` | 1440x900 | 46578 |
| `chat-light-1440.png` | 1440x900 | 36317 |
| `edit-light-1440.png` | 1440x900 | 45986 |
| `providers-light-1440.png` | 1440x900 | 44373 |
| `integrations-light-1440.png` | 1440x900 | 51422 |
| `settings-light-1440.png` | 1440x900 | 46754 |
| `library-narrow-700.png` | 700x620 | 33660 |
| `library-narrow-light-700.png` | 700x620 | 33417 |
| `chat-narrow-700.png` | 700x620 | 21859 |
| `chat-narrow-light-700.png` | 700x620 | 21333 |
| `favicon-preview.png` | 256x256 | 2935 |

Captures use synthetic knowledge records in a fresh temporary database. They contain no provider credentials or user data; they are file/rendering evidence and do not simulate mouse or keyboard interaction.

## Windows distribution proof

The proof built the JAR and Windows app-image, generated `target/dist/SHA256SUMS.txt`, staged **17** license/notice files in both comparison roots, and passed parity:

```text
First root:    target/dist/Tetherolide
Second root:   target/dist/staging-17
Tracked files: 26 vs 26
Jars compared: 9
PARITY OK: file names, jar entry counts, and SHA-256 of jars and NOTICE match.
```

This is app-image versus classpath-staging parity. It does not establish installer parity or signed distribution. The runtime built in this environment uses the installed Oracle JDK; it must not be described or distributed as Temurin.

## Requirement evidence

| Requirement | Evidence |
|---|---|
| Application-wide design system, themes, responsive layout | `ui/shell`, `ui/theme`, shared styles, `ThemeStylesTest`, 22 regenerated screenshots |
| Knowledge Library and search | `ui.library.LibraryView`, `KnowledgeTest`, `SearchServiceTest`, screenshot pair |
| Chat persistence, regeneration, and scoped tool execution | `ConversationPersistenceTest`, `ConversationBrancherTest`, `ChatToolRunnerTest`, `ChatFlowWiringTest` |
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
- Native Windows Credential Manager, macOS Keychain, and Linux Secret Service integrations are not implemented; the encrypted-file key remains in local settings.
- The `javafx25` runtime profile and native macOS/Linux GUI interactions (including Linux ARM64) remain unverified.
- Warm-idle heap (96 MiB) and RSS (180 MiB) targets have not been measured under controlled steady-state conditions. GUI RSS was previously measured above 180 MiB; the proposed 384 MiB revision in `DECISIONS.md` requires release review. `FULL_PLAN.md` is unchanged.
- Exact Temurin build/hash pinning, runtime rebuild, and re-audit remain open.
- MSI/EXE, DMG/PKG, DEB/RPM, signing, notarization, and installed-versus-portable parity require release infrastructure and signing keys.
- Professional license review and trademark clearance require human sign-off. No local model weights are bundled; provider setup targets an external local runtime.

The current successful local proof does not close these external gates. Track them in [`KNOWN_LIMITATIONS.md`](KNOWN_LIMITATIONS.md) and [`IMPLEMENTATION_STATUS.md`](IMPLEMENTATION_STATUS.md).
