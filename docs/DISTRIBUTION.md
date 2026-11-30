# Distribution

Status date: 2026-11-30. Build machine: Windows 11 x64, Oracle JDK 25.0.1, Maven 3.9.14, JavaFX 21.0.10 (default Maven profile).

Only the Windows app-image distribution described below was built and executed on this machine. macOS and Linux distributions were not built, executed, or verified here; no support for them is claimed. No installer, signing, or release action was performed.

## Commands executed

```
cd C:\Users\rjian\Desktop\tetherolide
mvn -q clean package -DskipTests
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/package-windows.ps1
```

The first invocation of the script failed before these fixes were applied: JDK 25 renamed `jpackage --runtime` to `--runtime-image`, the input directory was the unstaged `target` tree, runtime dependencies were not bundled, and checksum generation used a .NET API unavailable in Windows PowerShell 5.1. The script was corrected and the commands above then completed with exit code 0. `jlink` succeeded with the module list in the script; no missing-module iteration was needed.

## Artifacts

| Artifact | Path |
| --- | --- |
| Application jar (classpath build) | `C:\Users\rjian\Desktop\tetherolide\target\tetherolide-0.1.0-SNAPSHOT.jar` |
| jlink runtime image | `C:\Users\rjian\Desktop\tetherolide\target\dist\runtime-17` |
| jpackage app-image | `C:\Users\rjian\Desktop\tetherolide\target\dist\Tetherolide` |
| Executable | `C:\Users\rjian\Desktop\tetherolide\target\dist\Tetherolide\Tetherolide.exe` |
| Dependency staging directory | `C:\Users\rjian\Desktop\tetherolide\target\dist\staging-17` |
| Checksums | `C:\Users\rjian\Desktop\tetherolide\target\dist\SHA256SUMS.txt` |

The app-image `app` directory contains `Tetherolide.cfg` with `app.mainclass=com.tetherolide.bootstrap.Launcher` and nine jars on `app.classpath`: the application jar, `h2-2.5.252.jar`, `jackson-core-2.23.0.jar`, and `javafx-base/graphics/controls-21.0.10.jar` plus their `-win.jar` native/classes counterparts. The jlink module list is `java.base,java.desktop,java.logging,java.sql,java.net.http,java.management,java.xml,java.security.sasl,jdk.crypto.ec,jdk.unsupported`.

Key SHA-256 values (full list in `SHA256SUMS.txt`):

```
31DC77E99DF0F5F748EAF7E178A4D901E886863C39C2378193B5663B4AD88F52  target/tetherolide-0.1.0-SNAPSHOT.jar
31DC77E99DF0F5F748EAF7E178A4D901E886863C39C2378193B5663B4AD88F52  target/dist/staging-17/tetherolide-0.1.0-SNAPSHOT.jar
2CF7372FB736A34CC3BD918D2B0413C988D656707AC80843EAED8F7605FA0480  target/dist/Tetherolide/Tetherolide.exe
```

## Verified

Launch check used the temporary data directory `C:\Users\rjian\AppData\Local\Temp\opencode\tetherolide-verify-64fe4efd8fdd437e8205e7482bd66481`:

```
Start-Process -FilePath 'C:\Users\rjian\Desktop\tetherolide\target\dist\Tetherolide\Tetherolide.exe' `
  -ArgumentList '--data-dir=C:\Users\rjian\AppData\Local\Temp\opencode\tetherolide-verify-64fe4efd8fdd437e8205e7482bd66481' `
  -RedirectStandardOutput ... -RedirectStandardError ... -PassThru
```

- Process (PID 52744) was still alive at the check within 15 seconds; it was then closed with `CloseMainWindow()` and exited.
- Stderr contained no exception or fatal error. It contained a JavaFX "classes were loaded from 'unnamed module'" notice and JDK 25 restricted-native-access warnings for `java.lang.System::load` from `javafx-graphics-21.0.10-win.jar`.
- The specified data directory was used: it received `tetherolide.mv.db` and two files under `backups\`, showing that the packaged app reached database initialization rather than only starting the launcher.

Feature-parity check (evidence, not an assumption):

- `jar tf` on `target\tetherolide-0.1.0-SNAPSHOT.jar` and on the same-named jar inside the app-image: 527 entries each, `Compare-Object` difference count 0.
- Resource entries (migrations, SVG icons, `provider-profiles/profiles.json`, `styles/app.css`, `styles/light.css`): 71 each, difference count 0.
- SHA-256 of the app jar in both locations is identical (value above).
- Jar names in `staging-17` and in the app-image `app` directory: 9 each, difference count 0.

## Not verified / limitations

- No MSI/EXE installer, shortcuts, uninstaller, or file associations were produced; only the jpackage app-image and its jlink runtime.
- No macOS or Linux build or runtime test; no support claimed for those platforms.
- The `runtime-17` directory is a jlink image built from the installed JDK 25; application bytecode is `--release 17`. A separate JDK 17 runtime image was not built or tested, so "Java 17 runtime verified" is not claimed.
- The Maven `javafx25` profile was not packaged or launched here; the script stages dependencies from the default Maven profile. Running the script after building with `-P javafx25` would need matching dependency staging.
- Only process liveness, stderr, and data-directory creation were checked. Window rendering, user interactions, provider calls, backup/restore, and migration behavior were not exercised through the packaged executable.
- Checksums were generated; signed release manifests were not.
- Other agents were modifying Java sources and `pom.xml` concurrently. The hashes above describe the jar produced by the build command at the time it ran; a later rebuild invalidates them.
