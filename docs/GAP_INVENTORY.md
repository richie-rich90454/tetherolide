# Gap Inventory

This file lists what FULL_PLAN.md asks for that is not yet fully closed, plus
production-quality gaps found by security, performance, UI and backend audits that go
beyond FULL_PLAN.md. It is maintained honestly: a closed item names its evidence, an open
item says exactly what is missing and who must supply it.

Statuses: **CLOSED** (implemented and verified), **OPEN-CODE** (implementable in this
repository), **EXTERNAL** (needs credentials, hardware, signing material or a human decision).

## 1. External prerequisites (cannot be closed from this repository alone)

These are the only remaining FULL_PLAN acceptance items after the code work.

| Item | Why it cannot be closed here | Where it is tracked |
|---|---|---|
| Live provider compatibility (OpenCode Go and others) | No provider accounts or credentials are available. Four live tests skip on the environment gate. | `KNOWN_LIMITATIONS.md` 1, `LiveConfig` |
| macOS/Linux visual and interactive acceptance, physical GPU rendering | No native macOS host and no interactive desktop on the CI runners; only bounded startup smoke checks run. | `KNOWN_LIMITATIONS.md` 3 |
| macOS Keychain and live Linux Secret Service verification | Requires native hosts with unlocked vaults. | `KNOWN_LIMITATIONS.md` 2 |
| Signed MSI/EXE/DMG/PKG/DEB/RPM, notarization | Requires signing keys, certificates and release infrastructure. | `KNOWN_LIMITATIONS.md` 4 |
| Exact Temurin build pinning and rebuild | Requires the official release artifact and a release decision; local images are Oracle JDK. | `KNOWN_LIMITATIONS.md` 8 |
| Legal review (GPLv3, OpenJFX GPLv2+CE, H2 MPL) and trademark clearance | Human legal decisions. | `KNOWN_LIMITATIONS.md` 8 |
| Warm-idle RSS target | The user decided to keep 180 MiB and continue optimizing. Packaged GUI RSS measured 186.7-188.2 MiB; heap is within 96 MiB. | `DECISIONS.md`, `PERFORMANCE_RESULTS.md` |

## 2. Closed in this work

Each entry was implemented and covered by a deterministic test or a recorded proof step.

- Agent tools honor the project folder chosen in Edit mode (`AppState.toolsFor`).
- Resume action for persisted runs, using the run's own workspace.
- Integrations control surface: MCP add/test/remove, plugin rescan/start/stop.
- External harness execution panel with bounded output.
- One-click local runtime setup (Ollama, LM Studio, LocalAI/llama.cpp, vLLM).
- HTTP MCP sticky sessions (`Mcp-Session-Id`).
- Tool deregistration when plugins or MCP servers stop.
- Plugin dependency resolution, `tools/list` discovery, visible start failures.
- MCP resources, resource templates, prompts, notifications, reconnect and version negotiation.
- JSON-RPC `jsonrpc` field, server request responses, pending-request failure on exit, stderr drain.
- Typed ACP events and approval round-trips.
- Harness permission enforcement and per-session resource budgets.
- Provider adapters: OpenAI Responses, native Gemini, generic declarative HTTP, WebSocket transport, AWS Bedrock Converse with SigV4, provider health and normalized errors, capability-aware routing.
- Browser (loopback) OAuth, custom auth headers, per-account auth state.
- Structured output: typed parts, structured deltas, lifecycle tracking, request-side response formats that stay opt-in so tool calling is unaffected.
- Context engine: file-identity deduplication, tool-output compaction, task profiles, model-aware budgets, canonical prefix text, multimodal estimates, cache-key invalidation reasons.
- Untrusted-content envelopes and injection heuristics, with permission escalation for untrusted origins.
- Chat: incremental streaming, history paging, message search, keyboard navigation, metadata persistence, templates, tags, unread marks, export formats, expandable long answers.
- Model catalog metadata (modalities, pricing, cache behavior) with manual entry; saved comparisons with diff and export.
- Usage analytics with per-model/provider/conversation breakdown and CSV/JSON export; cache savings reporting.
- Command palette and global search; notification center; in-app update check.
- Knowledge library: PDF/text import, collections, paged detail, streaming export, bulk actions.
- Permission rule management and audit viewer in Settings; saved rules reload at startup.
- Data retention controls; scheduled verified backups; self-test runner; local crash reports.
- Message metadata carried through branch, export and import.
- SVG icon pipeline with a bounded cache.
- Database connection pooling, query timeouts, clean shutdown, cross-process migration lock, interrupted-migration recovery.
- Hot-query indexes for conversation paging and resumable runs.
- Knowledge collection schema versioned as V11.
- AP CSA policy enforced over `src` and `scripts`; zero structural quality exemptions remain.
- Replicate and IBM watsonx adapters; 53 documented provider profiles with a per-profile compatibility matrix.
- Multimodal message parts sent to every adapter that supports them, with honest skip notes elsewhere.
- Conversation-wide SQL search, conversation collections, message editing by branch, typed parts.
- Optional H2 database encryption with OS-vault or passphrase keys, encrypted backups and a migration/decrypt tool.
- TOCTOU-anchored file access via `SecureDirectoryStream` with a `NOFOLLOW_LINKS` fallback.
- Ed25519 plugin signing with a permission-verified trust store; plugin manifests load dependencies in order.
- Local BPE tokenizer from a user-supplied `tokenizer.json`, configured in Settings.
- Cross-platform GitHub Actions coverage (Linux, Windows, macOS ARM64 and Intel; JavaFX capture and interaction harness under Xvfb on Linux).
- Installed-versus-portable runtime parity verified end to end.
- JavaFX interaction harness driving real controls headlessly.

## 4. Decisions taken

- The illustrative `workspace/` and `acp/` subpackages are not created: workspace logic lives in `tool`/`policy`/`storage` and ACP in `harness`, which satisfies the feature-oriented package requirement without moving working code.
- JDK 18-24 remain best effort, as the specification allows; only 17 and 25 are guaranteed and tested.
- The warm-idle target stays at 180 MiB per the user's decision, with ongoing optimization recorded in `PERFORMANCE_RESULTS.md`.

## 3. Open code-level items

All four previously open code-level items are now implemented and covered by tests:
conversation-wide SQL search, Ed25519 plugin signing, optional database-at-rest
encryption, and TOCTOU-anchored file access. See `KNOWN_LIMITATIONS.md` items 11-17 for
their honest residual limits.

| Item | Status | Notes |
|---|---|---|
| OS-level sandbox | EXTERNAL | App checks are not an OS sandbox (FULL_PLAN 13.4); platform sandboxing is an operating-system feature. |
| JavaFX visual acceptance on this host | EXTERNAL | A headless interaction harness drives real controls, but visual inspection needs a display. |
| Preferred-construct style adherence | OPEN-SUBJECTIVE | Syntax is enforced and `QUALITY_POLICY.md` documents the rules; "preferred construct" adherence is not mechanically measurable. |

## 4. Verification evidence

See `ACCEPTANCE_PROOF.md` for the reproducible proof commands and `TEST_RESULTS.md` for the
current suite result. CI runs the same suite on JDK 25 and startup smoke checks on JDK 17/25
across Windows, macOS and Linux architectures.
