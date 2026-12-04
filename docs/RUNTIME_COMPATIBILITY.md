# Runtime Compatibility

- Development JDK: 25.0.1 (Windows 11, Maven 3.9.14).
- Shared source target: Java 17 (`maven.compiler.release=17`) in both profiles.
- Default profile: JavaFX 21.0.13.1, the Java 17 compatibility profile.
- Optional `javafx25` profile: JavaFX 25.0.5.1, the same shared source; no second application implementation.
- Java 18-24: best effort, not individually verified.

## Version selection

Versions were read from `https://repo1.maven.org/maven2/org/openjfx/javafx-controls/maven-metadata.xml` (`lastUpdated` 2026-11-17) and cross-checked against the directory listing at `https://repo1.maven.org/maven2/org/openjfx/javafx-controls/`.

For the 21.x line, the stable entries are 21, 21.0.1, 21.0.2, 21.0.3, 21.0.4, 21.0.5, 21.0.6, 21.0.7, 21.0.8, 21.0.9, 21.0.10, 21.0.11, 21.0.12, 21.0.13 and 21.0.13.1. Every `-ea` build was ignored, as were the 22+ lines. The metadata lists `21.0.13.1` just before `21.0.13`, so the directory timestamps decide which is newer: `21.0.13` was published 2026-10-20 14:54, while `21.0.13.1` was published 2026-11-17 17:40. `21.0.13.1` is also the higher version under Maven comparison. It is the latest stable 21.x release and is now the default `javafx.version`. The previous pin, `21.0.10` (published 2026-01-20 17:13), is superseded; that is the version flagged by the license audit.

For the 25.x line, the stable entries are 25, 25.0.1, 25.0.2, 25.0.3, 25.0.4, 25.0.5 and 25.0.5.1. `25.0.5.1` (published 2026-11-17 19:19) is the latest stable 25.x release and remains pinned in the `javafx25` profile. The `-ea`, 26, 27 and 28 entries were ignored.

## Verified builds

| Command | Result |
| --- | --- |
| `mvn -B clean test` | exit 0; 383 tests, 0 failures, 0 errors, 6 skipped on the committed tree |
| `mvn -B clean test-compile` | exit 0; zero compiler warnings under `-Xlint:all -Werror -showWarnings` |
| `mvn -q -DskipTests clean compile` | exit 0 |
| `mvn -q -Pjavafx25 -DskipTests clean compile` | exit 0 |
| `scripts/verification/prove.ps1` | exit 0; 9/9 steps PASS on the committed tree (2026-12-04): tests 133 s, classpath 3 s, lint 5 s, benchmarks 80 s, screenshots 17 s, jar 4 s, package-windows 8 s, copy-notices 1 s, parity 1 s; see `ACCEPTANCE_PROOF.md` |

Historical 2026-11-30 conditions: the first `clean` attempts were blocked by a read-only `target\dist\Tetherolide\Tetherolide.exe` left by a jpackage build; clearing that attribute on the build output, not on source, let `clean` proceed. One earlier test run failed with 274 `NoClassDefFoundError` because other agents were running Maven builds against the same `target/` at the same time, and one later re-run failed a single timing-sensitive test (`ModelLabServiceTest.compareCapturesOutputUsageLatencyAndErrors`, "Comparison cancelled") under the same concurrent load. The results above are from the committed-tree re-run after those transient conditions cleared. No source change was needed for those failures, and neither is related to the JavaFX version.

`mvn -q dependency:tree` resolved `org.openjfx:javafx-controls:jar:21.0.13.1` together with transitive `javafx-controls`, `javafx-graphics` and `javafx-base` `win` classifier jars at 21.0.13.1. `mvn -q -Pjavafx25 dependency:tree` resolved the same three artifacts and their `win` classifier jars at 25.0.5.1. OS classifier selection therefore still works in both profiles. The classifiers come from OS activation inside the OpenJFX POM; the local `javafx.platform` property is not consumed by the dependency declaration.

## Runtime verification: default profile (JavaFX 21.0.13.1)

Both launches used the plain classpath: `target/classes` plus the dependency classpath written by `mvn -q dependency:build-classpath -Dmdep.outputFile=C:\Users\rjian\AppData\Local\Temp\opencode\jfx-gap-cp-default.txt`. The entry point was `com.tetherolide.bootstrap.Launcher`, with an isolated data directory under the system temp folder passed as `--data-dir=<path>`. Each process was bounded to 10 seconds and killed if still alive.

| Runtime | Data directory | Result |
| --- | --- | --- |
| JDK 25.0.1 (`C:\Program Files\Java\jdk-25\bin\java.exe`) | `C:\Users\rjian\AppData\Local\Temp\tetherolide-jfxgap-jdk25-48a0e3b9` | Alive after 10 s, killed, kill confirmed; `tetherolide.mv.db` created; no exceptions |
| Temurin JRE 17.0.21.1 (`C:\Users\rjian\AppData\Local\Temp\jre17\jdk-17.0.21.1+2-jre\bin\java.exe`) | `C:\Users\rjian\AppData\Local\Temp\tetherolide-jfxgap-jre17-956716ed` | Alive after 10 s, killed, kill confirmed; `tetherolide.mv.db` created; no exceptions |

The exact launch form was `<java> -cp <target/classes + resolved dependency jars> com.tetherolide.bootstrap.Launcher --data-dir=<temp dir>`. Neither run produced an exception. Both logged only the classpath-mode notice `Unsupported JavaFX configuration: classes were loaded from 'unnamed module ...'` from `PlatformImpl`; JDK 25 additionally warned about `System::load` native access and deprecated `sun.misc.Unsafe::allocateMemory`. Those are warnings about classpath mode, not startup failures.

`javap -verbose` on `javafx.scene.control.Control` in `javafx-controls-21.0.13.1-win.jar` reports class-file major version 61 (Java 17), consistent with the successful JRE 17 launch.

## Runtime requirement for JavaFX 25

JavaFX 25 is compiled with `--release 23` and requires JDK 23 or later to run, according to the official JavaFX 25 release notes. This was checked directly earlier: `javafx.scene.control.Control` in `javafx-controls-25.0.5.1-win.jar` has class-file major version 67 (Java 23), while the same class in JavaFX 21.0.13.1 has major version 61 (Java 17). The `javafx25` profile is therefore not usable on Java 17. The default JavaFX 21 profile remains the Java 17 compatibility path; common source stays at `--release 17`, so Java 17 compatibility is unchanged.

## What was not verified

The `javafx25` check was compile-only with tests skipped; no application was launched with JavaFX 25. Compiling against JavaFX 25 does not show that the application starts on JDK 23 or JDK 25 with JavaFX 25, nor that performance improved. The two runtime smoke checks above used the default JavaFX 21.0.13.1 profile, not the `javafx25` profile. Startup and performance claims for JavaFX 25 remain unverified. The published advisories themselves were not reproduced; the version change is based on the audit flag and on moving the pin to the latest stable 21.x release.
