# Known Limitations

These limitations are disclosed rather than hidden. A limitation is not a claim of completion.

1. External provider calls are not made in ordinary test runs. Protocol tests use local HTTP fixtures; live compatibility remains unverified for credentials that are not available.
2. Native OS credential stores (Windows Credential Manager, macOS Keychain, Linux Secret Service) are defined as interfaces but the shipped implementation is the encrypted file fallback. The fallback key is stored in local settings; this protects against casual inspection but not against an attacker with full user-profile access.
3. Markdown and syntax highlighting in Chat are currently plain text rendering. Streaming is batched and cancellation works.
4. MCP (stdio), ACP, Codex App Server, OpenCode server, and Claude Code CLI adapters are implemented but have only been tested against local protocol fixtures. HTTP MCP transport, plugin manifests, and live compatibility with real credentials are not verified.
5. Cross-platform verification is limited to the current Windows environment. macOS and Linux distributions are not verified.
6. Installers and portable bundles are not produced yet; scripts are pending.
7. Memory budgets and performance targets from the specification are provisional until the benchmark suite is run on a controlled machine.
8. A provider profile is a documented endpoint, not a verified integration. Only tested protocols may be described as compatible.
9. OAuth2 flows are implemented and tested in isolation but are not yet exposed in the Providers account form; no provider flow is enabled without documented support.
10. The Data environment performs backup and verification but restore is guidance only; there is no automated offline database replacement.
11. Conversation import and branching do not update the inverted search index; imported messages need an explicit reindex.
12. Model comparison runs its two sides sequentially, and its history is in-memory only.
13. HTTP MCP does not handle sticky `Mcp-Session-Id`, and plugin trust is manifest-declared rather than signed.
14. jlink/jpackage scripts exist but have not been executed; portable/installed parity is not verified.
