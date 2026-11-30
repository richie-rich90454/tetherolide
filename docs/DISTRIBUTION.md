# Distribution

Status date: 2026-11-30. Build machine: Windows 11 x64, Oracle JDK 25.0.1, Maven 3.9.14, JavaFX 21.0.10 (default Maven profile).

Only the Windows app-image distribution described below was built on this machine; an earlier build of it was also executed here, but the current rebuild was not re-launched. macOS and Linux distributions were not built, executed, or verified here; no support for them is claimed. No installer, signing, or release action was performed.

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

Key SHA-256 values for the current rebuild (full jar list in `SHA256SUMS.txt`):

```
16632A5D5E0DF45724B1E042710238922AAF4DECC266FB78AE89DEC253C47B93  target/tetherolide-0.1.0-SNAPSHOT.jar
16632A5D5E0DF45724B1E042710238922AAF4DECC266FB78AE89DEC253C47B93  target/dist/Tetherolide/app/tetherolide-0.1.0-SNAPSHOT.jar
16632A5D5E0DF45724B1E042710238922AAF4DECC266FB78AE89DEC253C47B93  target/dist/staging-17/tetherolide-0.1.0-SNAPSHOT.jar
2297ADD3DA3522F2F4C185C48362B94C1C9802F6B427CF0A53812E981708DFD5  target/dist/Tetherolide/NOTICE
2297ADD3DA3522F2F4C185C48362B94C1C9802F6B427CF0A53812E981708DFD5  target/dist/staging-17/NOTICE
2CF7372FB736A34CC3BD918D2B0413C988D656707AC80843EAED8F7605FA0480  target/dist/Tetherolide/Tetherolide.exe
```

The jar hash differs from the earlier snapshot recorded here because Java sources changed and the artifacts were rebuilt during release work; the executable hash is unchanged.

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

- `jar tf` on `target\tetherolide-0.1.0-SNAPSHOT.jar` and on the same-named jar inside the app-image: 564 entries each, `Compare-Object` difference count 0 (current rebuild; the earlier build had 527).
- Resource entries matching migrations, SVG icons, `provider-profiles/profiles.json`, `styles/app.css` and `styles/light.css`: 63 each, difference count 0.
- SHA-256 of the app jar in both locations is identical (value above).
- Jar names in `staging-17` and in the app-image `app` directory: 9 each, difference count 0.

## Notice staging and cross-distribution parity

`target/dist` did not exist at the start of this release work, so the artifacts were rebuilt with `mvn -q package -DskipTests` and `scripts/package/package-windows.ps1`; both exited 0. The launch check above was performed on the earlier build and was not repeated after the rebuild.

Notices were staged into both distribution roots with `scripts/package/copy-notices.ps1` (exit 0 for each root). Each root received 15 files: `LICENSE`, `NOTICE`, and 13 files under `licenses/**`. The app-image also contains JDK-generated `LICENSE` files under `runtime/legal/`; those are runtime files, not the project notice set.

Parity was checked with `scripts/package/verify-parity.ps1`:

```
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/verify-parity.ps1 `
  -FirstRoot target/dist/Tetherolide -SecondRoot target/dist/staging-17
```

Exit code 0. Output: `Tracked files: 24 vs 24`, `Jars compared: 9`, `PARITY OK: file names, jar entry counts, and SHA-256 of jars and NOTICE match.` The script compares jar names by file name (the app-image keeps them under `app/`), compares `NOTICE`/`LICENSE` and `licenses/**` by relative path, and ignores the generated `runtime/` tree. Jar entry counts on both sides: `h2-2.5.252.jar` 1073, `jackson-core-2.23.0.jar` 286, `javafx-base-21.0.10.jar` 2, `javafx-base-21.0.10-win.jar` 694, `javafx-controls-21.0.10.jar` 2, `javafx-controls-21.0.10-win.jar` 1538, `javafx-graphics-21.0.10.jar` 2, `javafx-graphics-21.0.10-win.jar` 3343, `tetherolide-0.1.0-SNAPSHOT.jar` 564.

A negative check against two temporary roots with a changed `NOTICE` and a jar with one extra entry exited 1 and reported `SHA-256 mismatch: sample.jar`, `jar entry count mismatch: sample.jar (3 vs 4)` and `SHA-256 mismatch: NOTICE`.

Root `NOTICE` records the project's GPL-3.0-only notice, H2's verbatim binary-distribution disclaimer, and pointers to the OpenJFX, Jackson and JUnit texts in `licenses/third-party/`. It also states that no bundled JDK vendor has been selected and trademark clearance is pending; those remain release gates, not resolved items.

## Not verified / limitations

- Installer types: no MSI/EXE installer, shortcuts, uninstaller, or file associations were produced; only the jpackage app-image and its jlink runtime. DMG/PKG, DEB and RPM were not produced either. Portable-to-installer parity is therefore **not** verified; the parity result above covers app-image versus classpath staging only.
- macOS: no build, app-image, installer, or runtime test on macOS; no notarization performed; no support claimed.
- Linux: no build, app-image, installer, or runtime test on Linux; no support claimed.
- Signing: no code signing or signed release manifest was performed. The app-image and executable are unsigned.
- Notice staging is a separate step: `scripts/package/package-windows.ps1` does not invoke `scripts/package/copy-notices.ps1`. Re-running the packaging script alone would omit `NOTICE` and `licenses/**` from a fresh distribution root.
- Bundled JDK vendor, OpenJFX security version, and trademark/legal clearance remain open release gates recorded in `licenses/third-party/INVENTORY.md` and root `NOTICE`.
- The `runtime-17` directory is a jlink image built from the installed JDK 25; application bytecode is `--release 17`. A separate JDK 17 runtime image was not built or tested, so "Java 17 runtime verified" is not claimed.
- The Maven `javafx25` profile was not packaged or launched here; the script stages dependencies from the default Maven profile. Running the script after building with `-P javafx25` would need matching dependency staging.
- Only process liveness, stderr, and data-directory creation were checked. Window rendering, user interactions, provider calls, backup/restore, and migration behavior were not exercised through the packaged executable.
- Checksums were generated; signed release manifests were not.
- Other agents were modifying Java sources and `pom.xml` concurrently. The hashes above describe the jar produced by the build command at the time it ran; a later rebuild invalidates them.
