# Continuation

## Current verified state

The latest local verification (2026-12-20, Windows 11 x64, Oracle JDK 25.0.1, Maven 3.9.14, JavaFX 21.0.13.1) passed the full suite with **1427 tests, 0 failures, 0 errors, and 13 assumption skips**. The nine-step local proof passed on the same tree: tests 164 s, classpath 3 s, strict lint 19 s, benchmarks 742 s, screenshots 87 s, JAR 11 s, Windows app-image 12 s, notice staging 1 s, and parity 1 s.

GitHub Actions push run [50634669408](https://github.com/richie-rich90454/tetherolide/actions/runs/50634669408) passed every push job on 2026-12-20: the Ubuntu build and full suite, the security scan, the full suite on Windows x64, macOS ARM64 and macOS x64, the Linux JavaFX interaction harness under Xvfb, and the distribution-script tests. The heavy matrices (packaging for every platform and runtime profile, runtime smoke on macOS/Linux, theme capture, benchmark and million-message workloads) run nightly, on tags, on demand, or with the `full-ci` label. Manual full run [50637674825](https://github.com/richie-rich90454/tetherolide/actions/runs/50637674825) passed every job on 2026-12-20, including all ten packaging combinations, runtime smoke on macOS x64/ARM64 and Linux ARM64, the theme capture, the benchmark and memory-budget checks, and the million-message workload. Hosted run [47638508258](https://github.com/richie-rich90454/tetherolide/actions/runs/47638508258) covered an earlier 427-test tree and is historical.

## Newly completed in this pass

- Chat native tool-call and result history is persisted as versioned typed content, reconstructed into subsequent provider requests after reopening a conversation, and exposed through expandable details. Tests cover a database close/reopen round-trip, Chat wiring, and the bounded completion timeout.
- CI now runs a real million-message on-disk indexed-history workload; the 2026-12-05 GitHub run passed with a 3.4-second first page after the insert. Both supported JDKs also pass JavaFX startup under Xvfb, with application database creation and no startup exceptions.
- Screenshot capture now invokes the selected `JAVA_HOME` executables directly; all 27 light, dark, and narrow-window images were regenerated and validated against their dimensions.
- Chat can opt into scoped native tools when the selected model supports them or its capability is unknown. It sends provider-shaped function schemas, parses tool calls, and continues the model turn with matching tool results for OpenAI-compatible, Anthropic, and Ollama adapters.
- Chat uses the same tool registry and permission engine as Edit. Writes, commands, network actions, Git staging, and commits require the existing permission decision flow and a one-time approval prompt. The prompt names the workspace and action target. Outside-workspace paths are denied before approval; Git read actions remain read-only.
- The Chat tool loop has bounded turns, calls, response time, and tool output; cancellation reaches the active inference request and pending approval.
- Provider model capabilities now distinguish reported support from unknown support and persist that knowledge through migration V5. The Chat control is opt-in when support is unknown, and known unsupported models cannot enable it.
- Added tests for tool schemas, bounded runner behavior, permission mapping, outside-workspace denial, persisted capability knowledge, and request/response serialization for all three provider protocols.
- Audited the actual light and dark captures across every workspace. Fixed selected More menu text/arrow contrast, explicit popup label foregrounds, light-theme empty table row bands, and the curved Library Stats separators; retained the prior disabled checkbox/tool toggle contrast fixes. The expanded `ThemeStylesTest` now has 16 passing theme contracts.
- Fixed Diagnostics' initial blank metrics with a visible pending mark and made the capture script wait for the real asynchronous sample. Dark and light captures now show actual local readings in both themes.
- Matched the dark Library sidebar selection to the reference hierarchy by using a neutral elevated surface distinct from the accented global Library tab; added a theme contract for its text and icon contrast. Increased the bounded Windows PowerShell RSS probe timeout to accommodate cold starts, added a live process integration check, and extended capture retries so both Diagnostics screenshots show real RSS values. All 27 screenshots were regenerated and validated; seven updated artifacts are committed individually.
- Regenerated the complete 27-image set for all workspaces, both themes, narrow Chat/Library, and the application icon. Reviewed Library, Chat, Edit, Providers, Tools, Models, Data, Diagnostics, Usage, Settings, and secondary workspaces in both themes; committed each changed screenshot in its own Conventional Commit.
- Added a JavaFX-rendered state audit for selected module and Library icons, primary and disabled actions, hover, focus, checkbox, dropdown arrow, and dialog surfaces; the capture script requires both dark and light audit results before accepting the 27 images.
- Implemented native credential storage through Windows Credential Manager, macOS Keychain, and Linux Secret Service with verified read-back migration and encrypted fallback. Windows CRUD passes on the Windows host; Linux command handling has an isolated fake-process contract test. Added a native-store selection and migration test suite, a bounded `secret-tool` input limit, packaged JDK 24+ native-access options, and distribution license records for JNA and bundled Noto Sans.

## Remaining requirements and real-world gates

These are still open and are not represented as complete:

1. Live provider and live harness verification requires real accounts and credentials. Current protocol and compatibility evidence is fixture-based.
2. The native Credential Manager, Keychain, and Secret Service adapters are implemented. Windows CRUD is verified; live Linux Secret Service behavior and macOS Keychain operations still need native-host checks. The encrypted fallback requires an operator-supplied passphrase (`TETHEROLIDE_CREDENTIAL_PASSPHRASE` or `-Dtetherolide.credential-passphrase`) that is never persisted, so it is not stored in local settings.
3. Hosted JavaFX startup smoke checks pass on macOS x64/ARM64 and Linux x64/ARM64, including JavaFX 25/JDK 25. macOS/Linux visual interaction and physical GPU rendering remain unverified; a native macOS host is unavailable here.
4. Warm idle heap (96 MiB) and RSS (180 MiB) targets have not been measured under controlled steady-state conditions. The measured GUI RSS is above the provisional RSS target; a 384 MiB revision is proposed in `DECISIONS.md` and still needs release review. `FULL_PLAN.md` has not been weakened.
5. The current Windows app-image is built from the installed Oracle JDK, not a pinned Temurin artifact. Exact Temurin build/hash, rebuild, and re-audit remain open.
6. MSI/EXE, DMG/PKG, DEB/RPM, signing, notarization, and installed-versus-portable parity require release infrastructure and keys. Only the scripted Windows installer and app-image paths have been checked previously; this proof compared the app-image with classpath staging.
7. Professional license review and trademark clearance are human decisions required before distribution. No local model weights are bundled; local setup configures an external runtime.

## Next actions

1. Close the credentialed provider tests when credentials and provider accounts are available; never include credential values in reports.
2. Use native macOS/Linux hosts to verify GUI behavior and native vault CRUD, pin and audit the release JDK, and obtain legal/trademark sign-off before producing signed release installers.
3. Resolve the provisional warm-idle target through controlled measurement or release review, without editing `FULL_PLAN.md` to hide a miss.


The latest corrections described above passed the 1427-test local suite, all nine proof steps, both rendered-state palette audits, and all 27 screenshot validations. Hosted CI run [47638508258](https://github.com/richie-rich90454/tetherolide/actions/runs/47638508258) is historical (an earlier 427-test tree) and does not cover the current tree. The broader product plan remains active because real-provider, native macOS/Linux, release-toolchain, legal/trademark, installer-signing, visual macOS/Linux acceptance, and warm-idle measurement gates are still open; those are tracked in `KNOWN_LIMITATIONS.md` and `IMPLEMENTATION_STATUS.md`.
