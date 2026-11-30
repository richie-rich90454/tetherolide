# Known Limitations

These limitations are disclosed rather than hidden. A limitation is not a claim of completion.

1. No live provider credentials are available here. Protocol tests use local adapter-family fixtures; live compatibility with real accounts, OAuth tokens and provider-specific differences remains unverified.
2. Native OS credential stores (Windows Credential Manager, macOS Keychain, Linux Secret Service) are defined as interfaces but the shipped implementation is the encrypted file fallback. The fallback key is stored in local settings; this protects against casual inspection but not against an attacker with full user-profile access.
3. No macOS or Linux distributions are produced or verified. Only Windows packaging has been exercised in this environment; macOS and Linux runtime checks remain outstanding.
4. No signed installer is produced. Installer/portable parity is not verified, and no signing or notarization is in place.
5. A provider profile is a documented endpoint, not a verified integration. Only adapter-family fixture results may be described as tested behavior.
6. Memory budget thresholds from the specification are not claimed. Steady-state idle heap/RSS, allocation rate, GC pauses and history memory have not been measured against the provisional targets.
7. No JFR measurements have been recorded. Heap, allocation, GC pauses and streaming throughput remain unmeasured, so performance targets are provisional.
8. Planning and task decomposition are under implementation by another agent; they are not integrated or claimed here.
9. Projects persistence and Git conflict analysis are pending integration; neither is claimed as verified.
10. Legal sign-off is pending for the bundled JDK, H2, OpenJFX, fonts, bundled assets and trademarks before release.
11. The JavaFX 25 performance profile is compile-only here; it has not been run or benchmarked. The Java 17 runtime is exercised by classpath smoke checks only.
12. HTTP MCP does not handle sticky `Mcp-Session-Id`, and plugin trust is manifest-declared rather than signed.
