# Security Policy

## Scope and supported versions

Tetherolide has not published a stable release. Security fixes target the `main` development line.

| Version | Supported |
|---|---|
| `0.1.0-SNAPSHOT` on `main` | Yes |
| Older commits or unverified local builds | No |

Because there is no released binary, there is no supported older branch. Packaged artifacts in `target/dist` are build outputs, not supported releases; see [docs/DISTRIBUTION.md](docs/DISTRIBUTION.md) for their verification status.

## Reporting a vulnerability

Do not open a public issue for a suspected vulnerability, and do not include a working secret, API key, or token in a report.

If GitHub private vulnerability reporting is enabled for this repository, use the **Report a vulnerability** button on the Security tab. That is the preferred channel because it keeps the report private by default. If it is not enabled, contact the maintainers privately through GitHub, for example by requesting a private conversation with a repository maintainer or through the contact options on a maintainer's GitHub profile. No dedicated security email address is published for this project, and none is invented here.

Include the affected version or commit, the component involved, reproduction steps, impact, and any suggested fix. Redact credentials and personal conversation data before sending anything.

## Response expectations

This is an early, volunteer-maintained project, so no response-time SLA is promised. Maintainers will acknowledge a private report as soon as they reasonably can, keep its contents confidential to the extent the reporting channel allows, confirm or reject the reported scope, track a fix, and coordinate disclosure timing with the reporter. Credit in release notes is possible but not guaranteed. If a report is out of scope, maintainers will explain why.

Do not publish details of an unfixed issue before a fix or an agreed disclosure date. Use public issues only for problems that are already safe to discuss.

## Credential handling

- Credentials are held by reference through Windows Credential Manager, macOS Keychain, or Linux Secret Service when available. The encrypted AES-256-GCM file fallback uses PBKDF2 key derivation and remains authoritative when native storage is unavailable or migration cannot be verified. Windows CRUD is verified on Windows; Linux command behavior has an isolated fake-process contract test; live Linux vault and macOS Keychain operations still need native-host verification.
- Never commit credentials, tokens, local data directories, or generated build output. Test credentials belong in local, untracked configuration, not in fixtures or source.
- Credentials are never written to prompts, logs, diagnostics exports, or conversation records. Diagnostics rejects credential-bearing error strings such as `api_key=...` and `Authorization: Bearer ...` before adding them to its bounded error history, and `recentErrors()` returns a copy.
- A plugin manifest `tokenReference` is resolved through the injected `CredentialTokenSource` for HTTP and WebSocket transports, so the secret stays referenced rather than embedded. Plugin trust is manifest-declared and hash-checked, not signed.
- File tools reject traversal and symlink escape. Terminal tools use explicit executable and argument lists with a minimal environment, timeouts, and bounded output. Permission decisions are appended to a tamper-evident audit chain.
- The ordinary test suite calls no live provider or harness and needs no credentials; live tests are environment-gated. Keep new tests credential-free unless they are explicitly gated.

## Known security boundaries

Public documentation is not a security audit. External harness adapters are tested against local fixtures only, some native credential-store paths still need host verification, and no distribution is signed or notarized. See [docs/SECURITY.md](docs/SECURITY.md), [docs/KNOWN_LIMITATIONS.md](docs/KNOWN_LIMITATIONS.md), and [docs/PERMISSIONS.md](docs/PERMISSIONS.md) for the current details and open gaps.
