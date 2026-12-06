# Tetherolide

**A local-first desktop workspace for AI chat, knowledge, and native agents.**

[![CI](https://github.com/richie-rich90454/tetherolide/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/richie-rich90454/tetherolide/actions/workflows/ci.yml)
[![License: GPL-3.0-only](https://img.shields.io/badge/license-GPL--3.0--only-lightgrey.svg)](LICENSE)
[![Java 17 target](https://img.shields.io/badge/Java-bytecode%2017-orange.svg)](docs/RUNTIME_COMPATIBILITY.md)

Tetherolide brings model chat, a searchable knowledge library, and a native agent workbench into one JavaFX application. Conversations, projects, attachments, and saved knowledge use a local H2 data directory; model requests go to the providers you configure.

<p align="center">
  <a href="docs/screenshots/library-dark-1440.png"><img src="docs/screenshots/library-dark-1440.png" width="48%" alt="Knowledge Library in the dark theme"></a>
  <a href="docs/screenshots/library-light-1440.png"><img src="docs/screenshots/library-light-1440.png" width="48%" alt="Knowledge Library in the light theme"></a>
</p>
<p align="center"><em>The same knowledge workspace in both themes. Captures use synthetic data in an isolated temporary database.</em></p>

See the [full screenshot gallery](docs/SCREENSHOTS.md) for Chat, Edit, Providers, Tools, Settings, and narrow-window views.

## What you can do

- **Chat**: keep multiple conversations, stream provider responses, save prompts, branch and regenerate answers, and optionally let the model use workspace-scoped native tools with explicit approval; tool calls and results persist with the conversation
- **Edit and Agents**: run native plans against a selected workspace, review permission requests, inspect events, and resume supported runs
- **Library**: search saved knowledge, organize tags, favorite or archive entries, import and export files, and capture content from conversations
- **Providers and Models**: configure provider accounts, discover models, add models manually, and compare two models
- **Tools and Integrations**: use workspace-scoped native tools, configure MCP servers, and connect optional external harnesses or plugins
- **Settings and Data**: manage themes, shortcuts, workspaces, local storage, backups, and diagnostics

Tetherolide includes its own agent loop. External agent applications are optional adapters. Tool execution uses permission checks and a tamper-evident audit log; it is not an operating-system sandbox.

## Build and test

Use JDK 25 to build the project. The application targets Java 17 bytecode, and CI checks runtime compatibility on JDK 17 and JDK 25. The checked-in Maven Wrapper downloads the required Maven version.

On Linux or macOS:

```bash
git clone https://github.com/richie-rich90454/tetherolide.git
cd tetherolide
bash ./mvnw -B test
bash ./mvnw -B package
```

On Windows:

```powershell
git clone https://github.com/richie-rich90454/tetherolide.git
cd tetherolide
.\mvnw.cmd -B test
.\mvnw.cmd -B package
```

The package goal creates the application JAR. For a platform app-image, follow the [distribution guide](docs/DISTRIBUTION.md). No stable release or signed installer is published yet.

## Verification

GitHub Actions runs the full test suite, benchmark and memory-budget probes, a one-million-message indexed-history workload, Java 17 bytecode checks, JDK 17/JavaFX 21 and JDK 25/JavaFX 25 startup checks, and Windows light/dark desktop captures. Hosted platform jobs also smoke-test both JavaFX profiles on macOS x64, macOS ARM64, and Linux ARM64. These bounded startup checks verify database creation and absence of startup exceptions; they do not replace visual or interactive review on those operating systems. The Windows capture job regenerates all 27 documented PNGs and uploads them as a workflow artifact.

The latest local Windows full suite passed **427 tests** with 0 failures, 0 errors, and 6 host-specific assumption skips; all **16 theme tests** passed. The nine-step local proof also passed, including Windows app-image packaging and app-image/classpath parity. The capture workflow regenerates and validates all 27 desktop and narrow light/dark screenshots, and checks computed colors for selected icons, actions, hover, focus, disabled controls, checkboxes, dropdown arrows, and dialogs in both themes. GitHub Actions run [47638508258](https://github.com/richie-rich90454/tetherolide/actions/runs/47638508258) passed all five jobs on the pushed tree: 427 tests, eight host/environment-gated skips, benchmark and budget checks, the million-message history workload, Java 17 bytecode verification, JDK 17/JavaFX 21 and JDK 25/JavaFX 25 runtime checks, the 27-image theme capture, and macOS/Linux startup checks. See [test results](docs/TEST_RESULTS.md) for skip reasons and verification limits.

## Project status

Tetherolide is under active development and has no stable release. The test suite uses local fixtures; it does not verify live provider accounts or external agent services. Cross-platform CI verifies bounded startup, not macOS/Linux visual interaction or physical GPU rendering. The project bundles no model weights; signed installers, notarization, controlled idle-memory targets, exact Temurin runtime pinning, and legal review remain release gates. Read [known limitations](docs/KNOWN_LIMITATIONS.md) before relying on an unverified integration.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Provider setup and compatibility](docs/PROVIDERS.md) · [fixture matrix](docs/PROVIDER_COMPATIBILITY.md)
- [Agent engine](docs/AGENT_ENGINE.md) · [permissions](docs/PERMISSIONS.md)
- [Screenshots](docs/SCREENSHOTS.md) · [UI guide](docs/UI_GUIDE.md)
- [Security posture](docs/SECURITY.md) · [security policy](SECURITY.md)
- [Implementation status](docs/IMPLEMENTATION_STATUS.md) · [known limitations](docs/KNOWN_LIMITATIONS.md)
- [Distribution](docs/DISTRIBUTION.md) · [licensing](docs/LICENSING.md)

## Contribute

Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request. Use the issue templates for reproducible bugs, feature requests, and provider reports. Follow the [code of conduct](CODE_OF_CONDUCT.md). Report vulnerabilities privately through the process in [SECURITY.md](SECURITY.md).

If Tetherolide is useful to you, [star the project](https://github.com/richie-rich90454/tetherolide) and share feedback in [GitHub Discussions](https://github.com/richie-rich90454/tetherolide/discussions).

## License

Tetherolide is licensed under [GPL-3.0-only](LICENSE). Third-party notices and license details are documented in [docs/LICENSING.md](docs/LICENSING.md).
