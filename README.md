# Tetherolide

A local-first desktop AI workspace and independent autonomous agent harness built with JavaFX and H2.

![CI](../../actions/workflows/ci.yml/badge.svg)
![License: GPL-3.0-only](https://img.shields.io/badge/license-GPL--3.0--only-lightgrey.svg)
![Java: 17 target](https://img.shields.io/badge/Java-17%20target-orange.svg)

Tetherolide is an early implementation, not a finished release. Read [Implementation status](docs/IMPLEMENTATION_STATUS.md) and [Known limitations](docs/KNOWN_LIMITATIONS.md) before assuming any feature is complete.

![Tetherolide Chat in the dark theme](docs/screenshots/chat-dark-1440.png)

If the screenshots do not render, the image set may still be generating. See [docs/SCREENSHOTS.md](docs/SCREENSHOTS.md) for the inventory and capture notes.

## Why Tetherolide

- **Local-first:** conversations, projects, and attachments are stored in a local H2 database under a data directory you choose.
- **Native agent independence:** the built-in harness plans, calls real tools, respects permissions, and writes checkpoints without requiring Codex, OpenCode, Claude Code, or DeepSeek.
- **Dynamic providers:** provider, account, and model are separate entities; models are discovered at run time or entered manually, with no model enum.
- **Token and cache awareness:** context is built in a deterministic prefix, token counts distinguish exact values from conservative estimates, and cache tokens are accounted for explicitly.
- **Bounded resources:** streaming buffers, queues, tool budgets, and executors are bounded, and permission decisions go to a hash-chained audit log.
- **AP CSA-readable Java:** common source uses plain Java 17 syntax that a first-year computer science student can read; `ApCsaSyntaxTest` enforces the policy in CI.

## Features

| Environment | What it does | Example |
|---|---|---|
| Chat | Multiple conversations with model selection, streaming, prompt persistence, branching, and regeneration | [Dark view](docs/screenshots/chat-dark-1440.png) |
| Edit | A local workspace, bounded plans, approval requests, an event timeline, and resumable runs; native tools are scoped to the project folder chosen in the UI | [Dark view](docs/screenshots/edit-dark-1440.png) |
| Agents | Running and recovered agent sessions with bounded concurrency, startup notices, and a Resume action for paused, waiting, cancelled, and failed runs | [Dark view](docs/screenshots/agents-dark-1440.png) |
| Models | Dynamic model discovery, manual entries, and side-by-side model comparison | [Dark view](docs/screenshots/models-dark-1440.png) |
| Library | Searchable knowledge with favorites, tags, archive, sorting, import/export, and conversation capture | [Dark view](docs/screenshots/library-dark-1440.png) · [Light view](docs/screenshots/library-light-1440.png) |
| Providers | Provider profiles, accounts, credential references, routing policy, and one-click setup for Ollama, LM Studio, LocalAI/llama.cpp and vLLM | [Dark view](docs/screenshots/providers-dark-1440.png) |
| Integrations | Add/test/remove MCP servers, run an external harness prompt, rescan and start/stop stdio plugins, and discover plugin tools at runtime with explicit trust boundaries | [Dark view](docs/screenshots/integrations-dark-1440.png) |
| Data | Local database, attachments, verified backup restore, and off-thread cleanup | [Dark view](docs/screenshots/data-dark-1440.png) |
| Diagnostics | Health sources, bounded credential-safe error history, and process RSS | [Dark view](docs/screenshots/diagnostics-dark-1440.png) |
| Settings | Credentials, theme, keyboard shortcuts, and workspace options | [Dark view](docs/screenshots/settings-dark-1440.png) |

More views: [usage](docs/screenshots/usage-dark-1440.png), [Edit in light theme](docs/screenshots/edit-light-1440.png), [Providers in light theme](docs/screenshots/providers-light-1440.png), [Tools in light theme](docs/screenshots/integrations-light-1440.png), [Settings in light theme](docs/screenshots/settings-light-1440.png), and [Library at 700 px](docs/screenshots/library-narrow-700.png).

Keyboard shortcuts: Ctrl/Cmd+Enter sends a message, Escape cancels, Ctrl/Cmd+1 through Ctrl/Cmd+0 switch environments, and Ctrl/Cmd+N starts a new chat. See [UI guide](docs/UI_GUIDE.md).

## Quick start

Development JDK: 25 (required by `scripts/build/build.ps1` and CI). Target bytecode: Java 17.

From the repository root:

```text
./mvnw test
./mvnw package
```

On Windows, use `.\mvnw.cmd` instead, or run the full build script:

```text
powershell -File scripts/build/build.ps1
```

The checked-in Maven Wrapper is the supported entry point; a globally installed Maven is not required. Java 17 runtime compatibility is verified by bytecode inspection and bounded classpath launches on both JDK 17 and JDK 25; see [Runtime compatibility](docs/RUNTIME_COMPATIBILITY.md). Packaged and portable builds are described in [Distribution](docs/DISTRIBUTION.md).

## Architecture snapshot

Layering runs from `ui` to `app`, then to the engines, and finally to adapters and the JDK:

- `domain` - provider-independent entities with no JavaFX dependency
- `conversation`, `context`, `token`, `cache` - threads, deterministic context, token budgets, and cache accounting
- `agent`, `policy`, `tool` - native harness, permission engine, and real tools
- `knowledge`, `search`, `lab` - library, indexed search, and model comparison
- `provider`, `security` - protocol adapters, dynamic discovery, and credential references
- `storage` - H2, migrations, attachments, and repositories
- `ui` - JavaFX environments with a shared horizontal shell, warm-neutral design system, and responsive workspaces
- `mcp`, `harness`, `plugin` - optional integrations with explicit trust boundaries
- `platform`, `diagnostics` - bounded executors, runtime profiles, and health
- `app`, `bootstrap` - composition root and launcher

The full contract, including shared types and file ownership, is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Verification

Recorded on 2026-12-04 on the committed tree (workspace/integrations changes plus the screenshot refresh) on Windows with Oracle JDK 25.0.1 and JavaFX 21.0.13.1. These are documented results, not a claim that every gate has passed.

| Check | Recorded result |
|---|---|
| Full suite (`mvn -B clean test`) | 383 tests, 0 failures, 0 errors, 6 skips |
| One-command proof (`scripts/verification/prove.ps1`) | 9/9 steps PASS: tests 133 s, zero-warning `-Xlint:all -Werror` compile, 6/6 gated benchmarks, 14 PNGs, `PARITY OK`; the jar hash and 25-vs-25/9-jar counts are from the earlier 2026-11-30 tree |
| Windows jpackage app-image | Built and launched under `target/dist/Tetherolide`; notices staged; parity script passed |
| Linux x64 portable bundle | Launched under WSL2 with Xvfb: 15 seconds alive, empty stdout and stderr, database and backup created |
| 100,000-message memory budget | 0.05455 MiB heap delta against a 20 MiB budget |
| Java 17 and Java 25 | Bytecode major version 61; bounded classpath launches of the Launcher on both JDKs |
| JavaFX | 21.0.13.1, latest stable 21.x line |

Details: [Test results](docs/TEST_RESULTS.md), [Performance results](docs/PERFORMANCE_RESULTS.md), [Distribution](docs/DISTRIBUTION.md), [Runtime compatibility](docs/RUNTIME_COMPATIBILITY.md). The six skips are four environment-gated live-provider tests, one read-only-directory assumption, and one gated budget probe; the 100,000-message probe runs only in the CI benchmark script.

## Limitations

- No live provider or external harness account is called in the ordinary test suite. Protocol tests use local fixtures, and a profile describes a documented endpoint, not a verified integration.
- No local model is bundled. One-click local setup configures an external Ollama, LM Studio, LocalAI/llama.cpp or vLLM runtime and runs discovery; it does not ship model weights.
- Tool calls are executed by the native agent loop, not wired into the chat composer; the credential file's key is stored in local settings, so it resists casual inspection but not an attacker with full user-profile access.
- macOS execution is unverified, and Linux GUI rendering is unverified. Only `linux-x64` was launched, for liveness under Xvfb; `linux-aarch64`, `mac-x64`, and `mac-aarch64` were not executed.
- There is no signed MSI, EXE, DMG, PKG, DEB, or RPM. The Windows installer is a PowerShell script, and the app-image is unsigned.
- Warm-idle heap and RSS targets are not verified under controlled steady-state conditions. Only the 20 MiB-per-100,000-messages budget is verified.
- Professional legal review and trademark clearance are pending, the bundled Temurin build is not pinned, and current images built from Oracle JDK 25.0.1 under NFTC must not be distributed.
- External release gates are not complete. Do not read this project as 100% finished; see [Known limitations](docs/KNOWN_LIMITATIONS.md) and [Licensing](docs/LICENSING.md).

## Documentation

- [Agent engine](docs/AGENT_ENGINE.md) - bounded native loop, states, concurrency, and idempotency
- [Algorithm complexity](docs/ALGORITHM_COMPLEXITY.md) - complexity notes for hot paths
- [Architecture](docs/ARCHITECTURE.md) - layering, package namespace, and shared contracts
- [Context engine](docs/CONTEXT_ENGINE.md) - deterministic context, token budgets, and cache accounting
- [Continuation](docs/CONTINUATION.md) - latest status summary and remaining work
- [Decisions](docs/DECISIONS.md) - recorded architecture decisions and open proposals
- [Distribution](docs/DISTRIBUTION.md) - packaging, notices, and platform launch evidence
- [Harness integration](docs/HARNESS_INTEGRATION.md) - external adapter contract and fixture coverage
- [Implementation status](docs/IMPLEMENTATION_STATUS.md) - per-subsystem status table
- [Known limitations](docs/KNOWN_LIMITATIONS.md) - what is not verified or not implemented
- [Licensing](docs/LICENSING.md) - dependency licenses and open release gates
- [Performance](docs/PERFORMANCE.md) - targets and measurement method
- [Performance results](docs/PERFORMANCE_RESULTS.md) - probes, heap, and JFR results
- [Permissions](docs/PERMISSIONS.md) - dimensions, outcomes, and the audit log
- [Product](docs/PRODUCT.md) - product scope and the two primary environments
- [Provider compatibility](docs/PROVIDER_COMPATIBILITY.md) - profile-by-profile local fixture matrix
- [Providers](docs/PROVIDERS.md) - provider, account, and model separation and protocol adapters
- [Runtime compatibility](docs/RUNTIME_COMPATIBILITY.md) - JavaFX and JDK version checks and smoke runs
- [Screenshots](docs/SCREENSHOTS.md) - screenshot inventory and capture notes
- [Security](docs/SECURITY.md) - credential handling and security posture
- [Storage](docs/STORAGE.md) - H2 storage and migrations
- [Test results](docs/TEST_RESULTS.md) - full-suite counts and coverage notes
- [UI guide](docs/UI_GUIDE.md) - layout, theme, and accessibility
- [Security policy](SECURITY.md) - supported versions and private vulnerability reporting

The integration plan and its target numbers are in [FULL_PLAN.md](FULL_PLAN.md).

## Contributing and community

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) for the build, syntax, and honesty rules, and [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) for community expectations. Report bugs, request features, or file provider compatibility issues in [GitHub Issues](https://github.com/richie-rich90454/tetherolide/issues), and open a change for review through [pull requests](https://github.com/richie-rich90454/tetherolide/pulls). Vulnerability reports should follow [SECURITY.md](SECURITY.md) instead of a public issue.

## License

Tetherolide source is licensed under [GPL-3.0-only](LICENSE). Third-party notices are in `licenses/` and summarized in [docs/LICENSING.md](docs/LICENSING.md).
