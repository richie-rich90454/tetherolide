---
name: Provider compatibility report
about: Report whether a provider profile works against a real or fixture endpoint
title: "[Provider]: "
labels: ''
assignees: ''
---

## Provider

- Provider or vendor name:
- Profile file under `src/main/resources/provider-profiles/`:
- Model or model family:
- Protocol or adapter family (OpenAI Chat Completions, Anthropic Messages, Ollama, generic OpenAI-compatible HTTP, or other):

## What was tested

- [ ] Local fixture only
- [ ] Live endpoint with credentials supplied locally

Do not paste keys, tokens, Authorization headers, account identifiers, or conversation content into this issue.

## Build and environment

- Tetherolide version or commit:
- Operating system and JDK:
- Test command used, for example `./mvnw test -Dtest=ProviderCompatibilityMatrixTest`:

## Result

- What passed:
- What failed:
- Exact error text, with secrets redacted:
- Streaming, discovery, and cancellation behavior observed:

## Documentation impact

- Should [docs/PROVIDERS.md](../../docs/PROVIDERS.md) or [docs/PROVIDER_COMPATIBILITY.md](../../docs/PROVIDER_COMPATIBILITY.md) be updated?
- Is this an adapter-family fixture result only, or a genuine live-endpoint result? State it plainly.

A provider profile documents a known endpoint. It is not proof that the integration was verified. Live compatibility must be named as such and must not be inferred from fixture tests.
