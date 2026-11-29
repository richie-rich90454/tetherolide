# Tetherolide

A local-first desktop AI workspace and independent autonomous agent harness built with JavaFX, H2, and JDK 25 (Java 17 compatible).

Status: early implementation. See `docs/IMPLEMENTATION_STATUS.md` and `docs/KNOWN_LIMITATIONS.md` before assuming a feature is complete.

## Build and test

Development JDK: 25. Target bytecode: Java 17.

```text
./mvnw test
./mvnw package
```

Optional portable data directory:

```text
java -cp "target/classes;<dependencies>" com.tetherolide.bootstrap.Launcher --data-dir=./data
```

## Architecture

- `domain` - provider-independent entities
- `provider`, `security` - protocol adapters and credential references
- `storage` - H2, migrations, attachments, repositories
- `agent`, `policy`, `tool` - native harness, permissions, real tools
- `context`, `token`, `cache` - budgeted context and prompt-cache accounting
- `ui` - JavaFX environments with a responsive icon rail, conversation sidebar and centered reading canvas
- `app` - composition root
- `knowledge`, `search`, `lab` - library, indexed search and model comparison
- `mcp`, `harness`, `plugin` - optional integrations with explicit trust boundaries
- `platform`, `diagnostics` - bounded executors and live health

Keyboard: Ctrl/Cmd+Enter sends a message, Escape cancels, Ctrl/Cmd+1..0 switches environments, and Ctrl/Cmd+N starts a new chat.

All Java source follows the AP Computer Science A readable syntax policy documented in `FULL_PLAN.md`; `ApCsaSyntaxTest` enforces it in CI.

## License

GPL-3.0-only for Tetherolide source. Third-party notices are in `licenses/`.
