---
name: Bug report
about: Report reproducible incorrect behavior
title: "[Bug]: "
labels: bug
assignees: ''
---

## Summary

One sentence describing what went wrong.

## Environment

- Tetherolide version or commit:
- Operating system and version:
- JDK used to build and to run:
- JavaFX version (see `pom.xml`):
- Packaged build, app-image, or classpath launch:

## Steps to reproduce

1.
2.
3.

## Expected behavior

What should have happened.

## Actual behavior

What happened instead. Include exact error text with any token, API key, or Authorization header redacted.

## Evidence

Logs, screenshots, or a minimal data directory that reproduces the issue. Do not attach real credentials or private conversation data.

## Checks before filing

- [ ] I ran `./mvnw test` (or `.\mvnw.cmd test`) on the current `main`.
- [ ] I checked [Implementation status](../../docs/IMPLEMENTATION_STATUS.md) and [Known limitations](../../docs/KNOWN_LIMITATIONS.md) to see whether this is already known.
- [ ] I searched existing issues for a duplicate.
- [ ] I removed secrets and personal data from everything attached here.
