# Runtime Compatibility

- Development JDK: 25.0.1.
- Compiled target: Java 17 (`maven.compiler.release=17`).
- JavaFX API baseline: 21.0.10, with platform classifiers selected by Maven OS profiles.
- Java 18-24: best effort, not individually verified.
- Java 25 performance profile: shared source; no second application implementation.

Verification status: compilation on JDK 25 is performed; actual startup on JDK 17 and JDK 25 is recorded in `TEST_RESULTS.md` once executed. Compilation alone is not a compatibility claim.
