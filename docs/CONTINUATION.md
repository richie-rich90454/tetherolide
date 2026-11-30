# Continuation

## Current state

Last recorded full-suite run: 2026-11-29, Windows — 233 tests, 0 failures, 1 platform-assumption skip. The result of the latest full-suite run is pending confirmation by the principal; no newer result is claimed in `docs/`. JDK 25 and JRE 17 classpath launches both stayed healthy for 10 seconds on Windows. The UI was captured and visually checked at 640, 900, 1280, and 1440 pixels wide.

## Pending from the final acceptance audit

1. Latest full-suite result — principal to confirm the actual `mvn clean test` outcome; do not restate the 2026-11-29 numbers as current. Verify by: principal's run output.
2. Chat and Edit pending fixes — principal to confirm; they become IMPLEMENTED-VERIFIED only on that confirmation. Verify by: principal sign-off in `IMPLEMENTATION_STATUS.md`.
3. OpenCode and Claude Code adapter tests — parallel test agent to add adapter-specific tests. Until then the docs say "no adapter-specific tests yet". Verify by: new tests plus a full-suite run.
4. Projects persistence — IN PROGRESS, pending integration. Verify by: integration and tests in `storage`/`domain`.
5. Planning and task decomposition — under implementation by another agent, pending integration. Verify by: integration and tests in `agent`.
6. Git conflict analysis — IN PROGRESS, pending integration. Verify by: integration and tests in `tool`.
7. Provider routing tests — IN PROGRESS, pending integration. Verify by: tests for `app/ProviderRouter` plus a full-suite run.
8. Harness adapter tests — IN PROGRESS; only ACP/Codex local fixtures exist. Verify by: OpenCode/Claude tests plus a full-suite run.
9. No live provider credentials — live compatibility unverified. Verify by: a credentialed run against real providers.
10. No macOS or Linux distributions — Windows environment only. Verify by: packaging and launch on macOS/Linux runners.
11. No installer or signing — no signed installer or portable/installed parity check. Verify by: signed installer build and parity test.
12. No memory budget thresholds claimed — provisional targets unmeasured. Verify by: controlled-machine measurements recorded in `PERFORMANCE_RESULTS.md`.
13. No JFR measurements — heap, allocation, GC pauses and streaming throughput unmeasured. Verify by: JFR profiles recorded in `PERFORMANCE_RESULTS.md`.
14. Legal sign-off pending for the bundled JDK, H2, OpenJFX, fonts, assets and trademarks. Verify by: recorded legal review.
15. JavaFX 25 profile is compile-only — not run or benchmarked. Verify by: runtime smoke check and benchmark on that profile.

## Exact next actions

1. Obtain the principal's confirmation of the latest full-suite result and the Chat/Edit fixes; update `IMPLEMENTATION_STATUS.md` and `TEST_RESULTS.md` only after that.
2. Take the OpenCode/Claude adapter tests from the parallel test agent, integrate them, and rerun the full suite.
3. Integrate projects persistence, planning/decomposition, Git conflict analysis, provider routing tests and harness adapter tests; raise their statuses only after tests pass.
4. Produce and launch macOS/Linux distributions; verify installer/portable parity and signing.
5. Run JFR profiling and controlled-machine memory measurements; record results in `PERFORMANCE_RESULTS.md`.
6. Complete legal review before release.

## Active branches

All work is on the default branch. No unmerged branches.

## Last successful build

Recorded, not current: `mvn clean test` on JDK 25.0.1, Windows, 2026-11-29 — 233 tests passed, 1 skipped. Latest result awaits principal confirmation.
