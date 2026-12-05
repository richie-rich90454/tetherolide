# Continuation

## Current verified state

The 2026-12-05 Windows 11 x64 worktree was verified with Oracle JDK 25.0.1, Maven 3.9.14, and JavaFX 21.0.13.1 (`win`). The latest local suite reported **406 tests, 0 failures, 0 errors, 6 assumption skips**. The exact CI benchmark script passed all six benchmark/budget checks and the million-message history workload; all 22 screenshots were regenerated and validated. [GitHub Actions run 47523414486](https://github.com/richie-rich90454/tetherolide/actions/runs/47523414486) passed both jobs: 406 Ubuntu tests (5 environment-gated skips), one million indexed messages, Java 17 bytecode verification, JDK 17 and 25 JavaFX startup under Xvfb, and all Windows JavaFX captures.

The current `scripts/verification/prove.ps1 -TimeoutSeconds 1800` run completed all nine steps: tests 176 s, classpath 2 s, strict lint 5 s, benchmarks plus one-million-message history 645 s, screenshots 41 s, JAR 3 s, Windows app-image 10 s, notice staging 1 s, and parity 1 s. It rebuilt the current app-image and verified 26 tracked files on each parity side and 9 matching JARs. The proof runner gives the long history benchmark its own 30-minute timeout.

## Newly completed in this pass

- Chat native tool-call and result history is persisted as versioned typed content, reconstructed into subsequent provider requests after reopening a conversation, and exposed through expandable details. Tests cover a database close/reopen round-trip, Chat wiring, and the bounded completion timeout.
- CI now runs a real million-message on-disk indexed-history workload; the 2026-12-05 GitHub run passed with a 3.4-second first page after the insert. Both supported JDKs also pass JavaFX startup under Xvfb, with application database creation and no startup exceptions.
- Screenshot capture now invokes the selected `JAVA_HOME` executables directly; all 22 light, dark, and narrow-window images were regenerated and validated against their dimensions.
- Chat can opt into scoped native tools when the selected model supports them or its capability is unknown. It sends provider-shaped function schemas, parses tool calls, and continues the model turn with matching tool results for OpenAI-compatible, Anthropic, and Ollama adapters.
- Chat uses the same tool registry and permission engine as Edit. Writes, commands, network actions, Git staging, and commits require the existing permission decision flow and a one-time approval prompt. The prompt names the workspace and action target. Outside-workspace paths are denied before approval; Git read actions remain read-only.
- The Chat tool loop has bounded turns, calls, response time, and tool output; cancellation reaches the active inference request and pending approval.
- Provider model capabilities now distinguish reported support from unknown support and persist that knowledge through migration V5. The Chat control is opt-in when support is unknown, and known unsupported models cannot enable it.
- Added tests for tool schemas, bounded runner behavior, permission mapping, outside-workspace denial, persisted capability knowledge, and request/response serialization for all three provider protocols.
- Regenerated and validated all 22 screenshots. Light/dark Library and Chat captures were visually reviewed.

## Remaining requirements and real-world gates

These are still open and are not represented as complete:

1. Live provider and live harness verification requires real accounts and credentials. Current protocol and compatibility evidence is fixture-based.
2. Native Credential Manager, Keychain, and Secret Service integrations remain interface hooks; the encrypted-file fallback keeps its key in local settings and does not protect against an attacker with full user-profile access.
3. The `javafx25` runtime launch/performance profile and macOS/Linux GUI interaction remain unverified. Linux ARM64 and macOS target hosts are not available in this environment.
4. Warm idle heap (96 MiB) and RSS (180 MiB) targets have not been measured under controlled steady-state conditions. The measured GUI RSS is above the provisional RSS target; a 384 MiB revision is proposed in `DECISIONS.md` and still needs release review. `FULL_PLAN.md` has not been weakened.
5. The current Windows app-image is built from the installed Oracle JDK, not a pinned Temurin artifact. Exact Temurin build/hash, rebuild, and re-audit remain open.
6. MSI/EXE, DMG/PKG, DEB/RPM, signing, notarization, and installed-versus-portable parity require release infrastructure and keys. Only the scripted Windows installer and app-image paths have been checked previously; this proof compared the app-image with classpath staging.
7. Professional license review and trademark clearance are human decisions required before distribution. No local model weights are bundled; local setup configures an external runtime.

## Next actions

1. Commit the verified source, documentation, and refreshed screenshots one file per detailed Conventional Commit, then push the branch and poll GitHub Actions with `gh`.
2. Close the credentialed provider tests when credentials and provider accounts are available; never include credential values in reports.
3. Use native macOS/Linux hosts for GUI checks, pin and audit the release JDK, and obtain legal/trademark sign-off before producing signed release installers.
4. Resolve the provisional warm-idle target through controlled measurement or release review, without editing `FULL_PLAN.md` to hide a miss.

The application work in the repository remains active until the pushed CI result and the available local verification are confirmed. External gates remain explicitly tracked in `KNOWN_LIMITATIONS.md` and `IMPLEMENTATION_STATUS.md`.
