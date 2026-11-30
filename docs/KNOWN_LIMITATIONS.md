# Known Limitations

These limitations are disclosed rather than hidden. A limitation is not a claim of completion. Verified subsystems are listed in `IMPLEMENTATION_STATUS.md`.

1. No live provider credentials are available here. Protocol and harness tests use local adapter-family fixtures; live compatibility with real accounts, OAuth tokens and provider-specific differences remains unverified. The four live-provider tests skip on an environment gate.
2. Native OS credential stores (Windows Credential Manager, macOS Keychain, Linux Secret Service) are interface hooks; the shipped implementation is the encrypted file fallback. Its key is stored in local settings: this resists casual inspection, not an attacker with full user-profile access.
3. No macOS or Linux distribution is produced or verified. Only a Windows jlink app-image has been built here; macOS/Linux runtime checks remain outstanding.
4. No signed installer is produced, and installer/portable parity is not verified. Packaging and signing are blocked on legal sign-off.
5. A provider profile is a documented endpoint, not a verified integration. Only adapter-family fixture results may be described as tested behavior.
6. Planning, projects persistence, Git conflict analysis, provider routing and OpenCode/Claude adapter tests are now covered by the suite; they are still fixture-based, not live-provider verified. Regeneration creates a new branch, so a superseded answer remains in stored history by design.
7. Memory budget thresholds from the specification are not claimed. Steady-state idle heap/RSS, allocation rate, GC pauses and history memory have not been measured against the provisional targets; the budget probe is opt-in and still in progress.
8. No JFR measurements have been recorded. Heap, allocation, GC pauses and streaming throughput remain unmeasured, so performance targets are provisional. The JavaFX 25 profile is compile-only here; the Java 17 runtime is exercised by classpath smoke checks only.
9. Legal sign-off is pending for the bundled JDK, H2, OpenJFX, fonts, bundled assets and trademarks before release.
10. HTTP MCP does not handle sticky `Mcp-Session-Id`, and plugin trust is manifest-declared rather than signed.
11. Context summarization/retrieval, additional SVG asset categories and distribution notices are being added in parallel; they are not covered by the current test result.
