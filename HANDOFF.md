# HANDOFF - Tetherolide

## 1. Current state

Repository: `C:\Users\rjian\Desktop\tetherolide` on Windows, PowerShell, JDK 25
(`C:\Program Files\Java\jdk-25`), Maven 3.9.14, JavaFX 21.0.13.1, classifier `win`.

Verified on the merged tree (2026-12-19):

- `mvn -B clean test`: **1342 tests, 0 failures, 0 errors, 10 skips, BUILD SUCCESS**.
- `scripts/verification/prove.ps1 -TimeoutSeconds 1800`: **RESULT: PASS - 9 steps**
  (tests 107 s, classpath 2 s, lint 7 s, benchmarks 618 s, screenshots 83 s, jar 6 s,
  package-windows 15 s, copy-notices 4 s, parity 2 s), including `PARITY OK`.
- The ordinary suite's 10 skips are four live-provider cases, three POSIX-only disk
  cases, the gated budget probe, the gated warm-idle benchmark and the
  SecureDirectoryStream assertion that cannot run on Windows. None is a disabled test.

## 2. What this work pass delivered

The application is a complete JavaFX desktop AI workspace built from `FULL_PLAN.md`.
Recent batches added, among others:

- Provider breadth: OpenAI Responses, native Gemini, generic declarative HTTP,
  WebSocket transport, AWS Bedrock Converse with SigV4, health and normalized errors,
  capability-aware routing, request-side structured output (kept opt-in so tool calling
  is unaffected).
- MCP: resources, resource templates, prompts, notifications, bounded reconnect, version
  negotiation, tool schemas, session stickiness.
- Plugins and harnesses: Editable trust via Ed25519 signatures and a local trust store,
  dependency resolution, runtime tool discovery and deregistration, permission
  enforcement, resource budgets, typed ACP events, JSON-RPC server responses.
- Data: optional H2 encryption at rest with OS-vault/passphrase keys, encrypted backups
  and a migration/decrypt tool; pooled connections, query timeouts, cross-process
  migration locking, V12 conversation-search index.
- Conversation: collections, message editing by branch, typed parts, paging, saved
  message metadata (model, tokens, latency, finish reason), templates, tags, unread
  marks, export formats.
- Search and files: conversation-wide SQL search, TOCTOU-anchored file access.
- UI: command palette, global search, notification center, permission management,
  retention controls, self-test, update check, SVG icon pipeline, responsive layouts,
  accessibility labels.
- Quality: zero structural quality exemptions, AP CSA scan across `src` and `scripts`.

## 3. Remaining work

`docs/GAP_INVENTORY.md` is authoritative. Everything left is external to the
repository:

- live provider credentials for compatibility tests;
- macOS/Linux visual acceptance, physical GPU rendering and native vault verification;
- signed/notarized MSI/EXE/DMG/PKG/DEB/RPM (signing keys and release infrastructure);
- exact Temurin artifact pinning and re-audit;
- legal review and trademark clearance;
- release review of the warm-idle RSS target (heap passes; GUI RSS is dominated by
  JavaFX/Prism/glass native memory, and the launcher uses software rendering with
  `TETHEROLIDE_RENDER` as an override).

## 4. Verification commands

```powershell
$env:MAVEN_OPTS='-Duser.language=en -Duser.country=US'
mvn -B clean test

$env:JAVA_HOME='C:\Program Files\Java\jdk-25'
pwsh -NoProfile -File scripts/verification/prove.ps1 -TimeoutSeconds 1800
```

The proof selects the packaging runtime profile from `JAVA_HOME` (17 or 25) and keeps
the staged dependency set under `target/dist/parity` for the parity check. If `mvn clean`
cannot delete `target` because of a locked packaged `.exe`, remove `target` manually.

## 5. Style constraints

Java 17 target, AP CSA-readable code: no lambdas, method references, `var`, streams,
switch expressions, records, sealed classes, pattern matching, text blocks, or custom
generic declarations. Named `Runnable`/`EventHandler` classes. `-Xlint:all -Werror` must
stay clean; `docs/QUALITY_POLICY.md` documents the enforced rules.
