# Runtime Compatibility

- Development JDK: 25.0.1 (Windows 11, Maven 3.9.14).
- Shared source target: Java 17 (`maven.compiler.release=17`) in both profiles.
- Default profile: JavaFX 21.0.10, the Java 17 compatibility profile.
- Optional `javafx25` profile: JavaFX 25.0.5.1, the same shared source; no second application implementation.
- Java 18-24: best effort, not individually verified.

## Version selection

The version was read from `https://repo1.maven.org/maven2/org/openjfx/javafx-controls/maven-metadata.xml` (`lastUpdated` 2026-11-17). Stable 25.x entries listed there are 25, 25.0.1, 25.0.2, 25.0.3, 25.0.4, 25.0.5 and 25.0.5.1. All `-ea` entries were ignored, as were the 26, 27 and 28 lines. `25.0.5.1` is the latest stable 25.x release and is pinned explicitly in the `javafx25` profile. The default property remains `21.0.10`.

## Verified builds

| Command | Result |
| --- | --- |
| `mvn -q -Pjavafx25 -DskipTests clean compile` | exit 0 |
| `mvn -q -DskipTests clean compile` | exit 0 |

The first profile attempt failed while deleting `target` because a VS Code Java language server held a file lock; an immediate retry succeeded. No source change was needed.

`mvn -q -Pjavafx25 dependency:tree` resolved `org.openjfx:javafx-controls:jar:25.0.5.1` together with transitive `javafx-controls`, `javafx-graphics` and `javafx-base` `win` classifier jars at 25.0.5.1. OS classifier selection still works under the profile. The classifier jars come from OS activation inside the OpenJFX POM; the local `javafx.platform` property is not consumed by the dependency declaration.

## Runtime requirement for JavaFX 25

JavaFX 25 is compiled with `--release 23` and requires JDK 23 or later to run, according to the official JavaFX 25 release notes. This was checked directly: `javafx.scene.control.Control` in `javafx-controls-25.0.5.1-win.jar` has class-file major version 67 (Java 23), while the same class in JavaFX 21.0.10 has major version 61 (Java 17). The `javafx25` profile is therefore not usable on Java 17. The default JavaFX 21 profile remains the Java 17 compatibility path; common source stays at `--release 17`, so Java 17 compatibility is unchanged.

## What was not verified

Neither check launched the application. Both were compile-only with tests skipped. Compiling against JavaFX 25 does not show that the application starts on JDK 23 or JDK 25 with JavaFX 25, nor that performance improved. The runtime smoke checks in `TEST_RESULTS.md` used the default JavaFX 21 profile on JDK 25 and JRE 17, not the `javafx25` profile. Startup and performance claims for JavaFX 25 remain unverified.
