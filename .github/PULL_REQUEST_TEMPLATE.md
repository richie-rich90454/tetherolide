## Summary

What changed and why. Link the related issue if there is one.

## Scope

- [ ] This change is the smallest one that solves the problem.
- [ ] No unrelated refactor, dependency addition, or configuration change is hidden here.

## Verification

- [ ] `./mvnw test` (or `.\mvnw.cmd test`) passes; I report the real counts below.
- [ ] `./mvnw package` passes.
- [ ] `ApCsaSyntaxTest` passes; no lambdas, method references, `var`, streams, switch expressions, records, sealed classes, pattern matching, text blocks, or custom generic class declarations were added.
- [ ] Java 17 compatibility is preserved; no post-17 API was added to common code.
- [ ] Budget or benchmark scripts were run if the change affects context, storage, streaming, or memory behavior.

Recorded result:

```text
Tests run:   , Failures:   , Errors:   , Skipped:
Command(s):
```

## Documentation and claims

- [ ] [docs/IMPLEMENTATION_STATUS.md](../docs/IMPLEMENTATION_STATUS.md) and [docs/KNOWN_LIMITATIONS.md](../docs/KNOWN_LIMITATIONS.md) are updated if a status or limitation changed.
- [ ] No claim of live provider or harness verification is made from fixture tests.
- [ ] No claim of GUI, cross-platform, signing, notarization, or legal verification is made without evidence.
- [ ] No external gate is described as complete, and no fabricated URL, email, or badge was added.
- [ ] Documentation and UI text use American English.

## Safety and hygiene

- [ ] No credential, token, API key, local data directory, or generated build output is included.
- [ ] Logs or error text attached here have secrets redacted.
- [ ] New tools, endpoints, or plugin paths respect the existing permission, audit, and trust rules.
- [ ] Commit messages use Conventional Commits.

## UI changes

- [ ] Screenshots under `docs/screenshots/` were updated to the exact filenames in [docs/SCREENSHOTS.md](../docs/SCREENSHOTS.md), if the change affects a documented view.
