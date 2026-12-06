# Tetherolide Architecture Contract

Version 1.0. This document is the integration contract for all source added during
implementation. It deliberately records only decisions that other files depend on.

## Package namespace

`com.tetherolide` (no GitHub organization or domain was established in the repository).

## Layering

`ui` -> `app` -> `conversation` / `agent` / `context` / `policy` / `tool` / `knowledge` / `lab` / `search`
-> `provider` / `storage` -> JDK. Domain types live in `com.tetherolide.domain` and have no dependency
on JavaFX. Cross-cutting packages: `mcp`, `harness`, `plugin`, `platform`, `security`, `diagnostics`.

## Language policy

AP Computer Science A readable Java only: no lambdas, method references, `var`, streams,
switch expressions, records, sealed classes, pattern matching, text blocks, or custom
generic class declarations. JDK generic types (`List<String>`, `Map<String, String>`) are
allowed. Callbacks use named classes implementing interfaces. `src/test/java` is checked
by the same rule.

## Shared contracts

- `domain.Ids` creates and parses UUIDs; all entity ids are `java.util.UUID`.
- Timestamps are epoch milliseconds in `long`.
- Versioned provider-specific data is JSON text in `metadataJson` fields.
- `provider.ProviderAdapter` is asynchronous; all network work happens off the JavaFX
  application thread. `StreamListener` receives incremental chunks. `InferenceHandle`
  supports explicit cancellation.
- `policy.PermissionOutcome` is the single set of outcomes. Deny takes precedence.
- `tool.Tool` receives and returns JSON strings so tools stay independent of provider
  payload shapes.
- `storage.Database` owns JDBC access. Callers never open connections themselves.
- `storage.AgentStore` persists agent runs, append-only events, and checkpoints.

## File ownership during parallel implementation

- Storage subagent: `src/main/java/com/tetherolide/storage/**`,
  `src/main/resources/database/**`, `src/test/java/com/tetherolide/storage/**`.
- Provider subagent: `src/main/java/com/tetherolide/provider/**`,
  `src/main/java/com/tetherolide/security/**`,
  `src/main/resources/provider-profiles/**`,
  `src/test/java/com/tetherolide/provider/**`,
  `src/test/java/com/tetherolide/security/**`.
- Policy and tools subagent: `src/main/java/com/tetherolide/policy/**`,
  `src/main/java/com/tetherolide/tool/**`, `src/test/java/com/tetherolide/policy/**`,
  `src/test/java/com/tetherolide/tool/**`.
- Principal agent: `domain`, `app`, `ui`, `agent`, `context`, `conversation`, build,
  documentation, cross-subsystem integration.

Shared `domain` types are read-only to subagents. If a new shared type is needed, request
it instead of editing the contract files.

## Runtime

Compile with `--release 17` against JavaFX 21.0.13.1 on JDK 25. JavaFX platform classifier
is selected by Maven OS profiles. H2 is 2.5.252 under the selected MPL 2.0 option. Jackson
Core is 2.23.0 under Apache 2.0. JNA 5.19.1 provides the Windows Credential Manager,
macOS Keychain, and Linux Secret Service adapters; the encrypted file store remains the
fallback and migration source. JUnit Jupiter is 5.14.5 (test only).
