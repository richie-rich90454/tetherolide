# HANDOFF - Tetherolide

## 1. Current state

Repository: `C:\Users\rjian\Desktop\tetherolide` on Windows, PowerShell, JDK 25
(`C:\Program Files\Java\jdk-25`), Maven 3.9.14, JavaFX 21.0.13.1, classifier `win`.

- Latest committed work: `0732b1b` (migration-statement fix and derived schema counts).
- Latest full suite: **1255 tests, 0 failures, 0 errors, 9 skips, BUILD SUCCESS**
  (`mvn -B test`).
- Migration probe through V11: `MIGRATION OK`.
- The nine-step proof (`scripts/verification/prove.ps1`) was re-run after this state;
  its result is recorded in `docs/ACCEPTANCE_PROOF.md`.

The application is a complete JavaFX desktop AI workspace built from `FULL_PLAN.md`:
Chat and Edit modes, a native agent harness, provider adapters, MCP/plugin/harness
integrations, H2 persistence, permissions, context optimization, packaging and tests.

## 2. What the last work pass changed

Dozens of batches were implemented in parallel, each with its own deterministic tests:

- Agent and workspace: project-scoped tools, resume from the Agents page, delegation
  checkpoints, persisted artifacts, run accounting, tool inspection.
- Providers: Responses, Gemini, generic HTTP, WebSocket, Bedrock Converse with SigV4,
  health, normalized errors, capability routing, structured deltas, lifecycle.
- MCP/plugins/harnesses: resources/prompts/notifications/reconnect, dependency
  resolution, tool ownership, permission enforcement, resource budgets, typed ACP events,
  JSON-RPC responses.
- Context and chat: untrusted-content envelopes, injection heuristics, file-identity
  dedup, tool compaction, cache plans, history paging, incremental streaming, message
  metadata, templates, tags, search and keyboard navigation.
- Data and UI: model metadata, manual model entry, saved comparisons, usage analytics,
  palette and global search, notifications, permissions management, retention, backups,
  self-test, crash reports, update check, SVG pipeline, accessibility labels.
- Storage and build: pooled connections, query timeouts, migration lock and recovery,
  hot-query indexes, versioned knowledge collections, zero quality exemptions, CI
  hardening (Dependabot, strict lint, license inventory, packaging matrix).

## 3. Verification commands

```powershell
$env:MAVEN_OPTS='-Duser.language=en -Duser.country=US'
mvn -B clean test

$env:JAVA_HOME='C:\Program Files\Java\jdk-25'
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verification/prove.ps1 -TimeoutSeconds 1800
```

`prove.ps1` clears generated distribution output before `clean` to avoid a locked
`Tetherolide.exe`. If `mvn clean` still cannot delete `target`, remove `target` manually.

## 4. Remaining work

`docs/GAP_INVENTORY.md` is the authoritative list. In summary:

- **EXTERNAL** (cannot be closed in this repository): live provider credentials,
  macOS/Linux visual acceptance and native vault verification, signed/notarized
  installers, Temurin artifact pinning, legal/trademark review, and release review of the
  warm-idle RSS target.
- **OPEN-CODE**: conversation search across all pages, plugin signing, OS-level sandbox,
  database-at-rest encryption, TOCTOU hardening.

## 5. Next actions

1. Read `docs/GAP_INVENTORY.md` and pick OPEN-CODE items.
2. Consult `architecture` + `plan-writing` before a large change, delegate to specialists
   in parallel with disjoint file ownership, and require deterministic tests.
3. Run `mvn -B clean test` and `prove.ps1` after every integrated batch; commit
   Conventional Commits as you go.
4. Do not push, publish, or claim live provider compatibility without credentials and
   target hardware.

## 6. Style constraints

Java 17 target, AP CSA-readable code: no lambdas, method references, `var`, streams,
switch expressions, records, sealed classes, pattern matching, text blocks, or custom
generic declarations. Named `Runnable`/`EventHandler` classes. `-Xlint:all -Werror` must
stay clean. `QUALITY_POLICY.md` documents the enforced rules.
