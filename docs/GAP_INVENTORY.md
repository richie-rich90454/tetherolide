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
| Warm-idle RSS target | Measured GUI RSS exceeds the provisional 180 MiB; a 384 MiB revision needs release review. Heap is within 96 MiB. | `DECISIONS.md`, `PERFORMANCE_RESULTS.md` |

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

## 3. Open code-level items

| Item | Status | Notes |
|---|---|---|
| Conversation-list search across all pages | OPEN-CODE | Search currently filters the loaded page; SQL-backed search across the full list would be better. |
| Plugin signing | OPEN-CODE | Trust is manifest-declared and hash-checked; a real signature scheme with key management is a design decision. |
| OS-level sandbox | OPEN-CODE | App checks are not an OS sandbox (FULL_PLAN 13.4); platform sandboxing is not implemented. |
| Database at rest encryption | OPEN-CODE | The H2 file is unencrypted; credentials are separately protected. |
| TOCTOU between path check and open | OPEN-CODE | Theoretical for a single-user desktop app; `SecureDirectoryStream` would close it. |
| JavaFX visual acceptance on this host | EXTERNAL | A headless interaction harness drives real controls, but visual inspection needs a display. |
| Preferred-construct style adherence | OPEN-CODE | Syntax is enforced; subjective style is documented in `QUALITY_POLICY.md` rather than measured. |

## 4. Verification evidence

See `ACCEPTANCE_PROOF.md` for the reproducible proof commands and `TEST_RESULTS.md` for the
current suite result. CI runs the same suite on JDK 25 and startup smoke checks on JDK 17/25
across Windows, macOS and Linux architectures.
