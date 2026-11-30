# Contributing to Tetherolide

Tetherolide is an early implementation. Before changing code, read [FULL_PLAN.md](FULL_PLAN.md), [docs/IMPLEMENTATION_STATUS.md](docs/IMPLEMENTATION_STATUS.md), and [docs/KNOWN_LIMITATIONS.md](docs/KNOWN_LIMITATIONS.md). Do not turn an implementation into a verified claim without evidence.

## Development setup

- Use JDK 25 to build. `scripts/build/build.ps1` checks for it and CI installs it explicitly.
- Use the checked-in Maven Wrapper. Do not require a globally installed Maven and do not edit the wrapper to relax a check.
- Target Java 17 bytecode (`maven.compiler.release=17`). Do not use APIs newer than Java 17 in common code; third-party dependencies must stay on the Java 17 compatibility path.
- On Windows use `.\mvnw.cmd`; on Unix use `bash ./mvnw`. The wrapper is checked in without the executable bit on some systems.

## Java syntax policy

All Java source, including `src/test/java`, follows the AP Computer Science A readable syntax policy in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md):

- No lambdas, method references, `var`, streams, switch expressions, records, sealed classes, pattern matching, text blocks, or custom generic class declarations.
- JDK generic types such as `List<String>` and `Map<String, String>` are allowed.
- Use explicit types, traditional loops, and named callback classes.

`ApCsaSyntaxTest` is the single source of truth. Run it directly with:

```text
powershell -File scripts/development/check-syntax.ps1
```

Do not bypass it, add an exclusion, or duplicate its rules in another script.

## Tests and local checks

Run the full suite before every pull request:

```text
./mvnw test
./mvnw package
```

Additional checks used by CI and release work:

| Command | Purpose |
|---|---|
| `powershell -File scripts/development/check-syntax.ps1` | AP CSA syntax policy |
| `powershell -File scripts/development/verify-java17.ps1` | Bytecode major version check (requires a JDK for `javap`) |
| `powershell -File scripts/development/check-budget.ps1` | Gated bounded-page heap probe |
| `powershell -File scripts/development/ci-benchmarks.ps1` | All benchmark and budget probes, including the 100,000-message budget |
| `powershell -File scripts/benchmark/run-benchmarks.ps1` | Complexity benchmark test |
| `powershell -File scripts/benchmark/memory.ps1` | Bounded memory sampling of a running Launcher |
| `powershell -File scripts/benchmark/profile.ps1` | JFR recording of a running Launcher (requires a full JDK) |
| `powershell -File scripts/build/build.ps1` | Clean, test, and package on JDK 25 |

Benchmark and memory scripts use an empty temporary data directory and supply no credentials. Keep that property if you change them.

## Screenshots

Screenshots live in `docs/screenshots/` and are catalogued in [docs/SCREENSHOTS.md](docs/SCREENSHOTS.md). Regenerate the set from the repository root with `powershell -File scripts/screenshots/capture.ps1`; the script writes the PNGs and checks their dimensions. If you add or replace an image, keep the exact filename in the catalog and update the catalog in the same change. Never capture a window containing real credentials, conversation data from a personal data directory, or private workspace paths.

## Commit messages

Use [Conventional Commits](https://www.conventionalcommits.org/): `feat:`, `fix:`, `docs:`, `test:`, `refactor:`, `perf:`, `build:`, `ci:`, or `chore:`. Write in American English, in the imperative mood, and keep the subject line short. One logical change per commit.

## Adding a provider

1. Add a JSON profile under `src/main/resources/provider-profiles`. A profile documents an endpoint; it is not a verification claim.
2. Implement the adapter against `provider.ProviderAdapter`. Network work stays off the JavaFX application thread, streaming uses bounded buffers, and `InferenceHandle` supports explicit cancellation.
3. Add protocol tests with local fixtures. The ordinary suite must not call a live endpoint or need credentials.
4. Handle secrets through `security` credential references. Never write a key, token, or Authorization header into a prompt, log, diagnostics export, or conversation record.
5. Update `docs/PROVIDERS.md` and `docs/PROVIDER_COMPATIBILITY.md` with exactly what was tested, and state what remains unverified.

## Adding an external harness

1. Follow the contract in [docs/HARNESS_INTEGRATION.md](docs/HARNESS_INTEGRATION.md): descriptor, capabilities, session creation, input submission, event streaming, cancellation, approval interaction, artifacts, and error reporting. Preserve unknown upstream events.
2. Keep the native Tetherolide harness the default. An external adapter is optional, not a prerequisite.
3. Test against local JSON-RPC or CLI fixtures. Mark experimental upstream interfaces as experimental and version-pinned, as the Codex adapter is.
4. Update `docs/HARNESS_INTEGRATION.md` and `docs/IMPLEMENTATION_STATUS.md`. Fixture results must not be described as live compatibility.

## Honesty requirements

- Distinguish IMPLEMENTED, VERIFIED, IN PROGRESS, and BLOCKED. Use the status vocabulary in `docs/IMPLEMENTATION_STATUS.md`.
- Report real test counts and real measured numbers. Do not round a result into a stronger claim, and do not claim a gate passed because a script exists.
- Never claim live provider or harness compatibility from fixture tests, GUI verification from a headless launch, or completion of external gates such as signing, notarization, or legal review.
- Do not fabricate repository URLs, maintainer emails, badges, quotes, or results.
- Do not weaken, skip, or exclude a test to make a build green. If a test is environment-gated, say so in the change and in the relevant doc.
- Keep `docs/KNOWN_LIMITATIONS.md` and `docs/IMPLEMENTATION_STATUS.md` in sync with any change that affects a claim.
- Never commit credentials, local data, generated build output, or signed material. Redact tokens and Authorization headers from logs pasted into issues or pull requests.

Use American English in source, docs, UI text, commit messages, and issue templates. Follow [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) and report security issues through [SECURITY.md](SECURITY.md), not a public issue.
