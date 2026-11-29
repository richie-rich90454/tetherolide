# Harness Integration

The native Tetherolide harness is the default execution engine. External harness adapters must expose a descriptor, capabilities, session creation, input submission, event streaming, cancellation, approval interaction, artifacts, and error reporting. Unknown upstream events must be preserved.

Current build: adapters for ACP, Codex App Server, OpenCode server, and Claude Code CLI are implemented and tested against local JSON-RPC fixtures. Codex is marked experimental and version-pinned because its upstream interface is experimental. A configured adapter is not a claim of live compatibility; see `KNOWN_LIMITATIONS.md`.
