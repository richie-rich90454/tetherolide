# Distribution

Status date: 2026-11-30 (this release run). Build machine facts rechecked during this run: Windows 11 x64, Oracle JDK 25.0.1 (`java -version`, `jpackage --version` both report 25.0.1), Maven 3.9.14 (`mvn -version`, home `C:\maven`, runtime `C:\Program Files\Java\jdk-25`), JavaFX 21.0.10 (staged jar names). No Maven profile flag was given, so the default profile was used.

Source had changed again since the previous package, so everything was rebuilt from the current tree with `mvn clean`; no earlier artifact was reused. `target/dist` did not exist before this run, so no stale distribution directory needed manual removal; `mvn clean` and the packaging script each remove/recreate the directories they own. Only the Windows app-image described below was built and launched here. macOS and Linux were not built, executed, or verified; no support for them is claimed. No installer, signing, deployment, or publish action was performed.

## Commands executed

Run from `C:\Users\rjian\Desktop\tetherolide`, in this order:

```
mvn -q clean package -DskipTests
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/package-windows.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/copy-notices.ps1 -DistributionRoot target/dist
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/copy-notices.ps1 -DistributionRoot target/dist/Tetherolide
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/copy-notices.ps1 -DistributionRoot target/dist/staging-17
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/verify-parity.ps1 -FirstRoot target/dist/Tetherolide -SecondRoot target/dist/staging-17
```

All six commands exited 0. `mvn -q clean package -DskipTests` produced `tetherolide-0.1.0-SNAPSHOT.jar` (854,321 bytes). `package-windows.ps1` does not call `copy-notices.ps1`; notices were added in the three separate runs above (top-level distribution root, app-image root, and staging root).

## Artifacts

| Artifact | Path |
| --- | --- |
| Application jar | `C:\Users\rjian\Desktop\tetherolide\target\tetherolide-0.1.0-SNAPSHOT.jar` |
| jlink runtime image | `C:\Users\rjian\Desktop\tetherolide\target\dist\runtime-17` |
| jpackage app-image | `C:\Users\rjian\Desktop\tetherolide\target\dist\Tetherolide` |
| Executable | `C:\Users\rjian\Desktop\tetherolide\target\dist\Tetherolide\Tetherolide.exe` |
| Dependency staging directory | `C:\Users\rjian\Desktop\tetherolide\target\dist\staging-17` |
| Checksums | `C:\Users\rjian\Desktop\tetherolide\target\dist\SHA256SUMS.txt` |

`app\Tetherolide.cfg` sets `app.mainclass=com.tetherolide.bootstrap.Launcher`, `java-options=-Dfile.encoding=UTF-8`, and nine `app.classpath` entries: the application jar, `h2-2.5.252.jar`, `jackson-core-2.23.0.jar`, `javafx-base/graphics/controls-21.0.10.jar` and their `-win.jar` counterparts. The jlink module list is the one hard-coded in `package-windows.ps1`: `java.base,java.desktop,java.logging,java.sql,java.net.http,java.management,java.xml,java.security.sasl,jdk.crypto.ec,jdk.unsupported`.

## SHA-256 hashes

Full generated list (`SHA256SUMS.txt`, produced by the packaging script before notices were staged, so it covers the app jar, eight dependency jars, and the executable only; reproduced verbatim below):

```
7AE51960E08AD9B45987B1F64094DAB0EB3DA8A26050752DB076EF58457E888B  target/tetherolide-0.1.0-SNAPSHOT.jar
90B11DC413DA82070EF15FC943282C1408E6FFD34FA68998335FEA8603B5FF20  target/dist/staging-17/h2-2.5.252.jar
449798BEB4C4EC26DE9CC25B39CA2198036883FB905CA968CBEF7136D19A25D9  target/dist/staging-17/jackson-core-2.23.0.jar
527C8088E1BF106A73BA3005A512B656CC9F49E12E0186D16268DFB181141332  target/dist/staging-17/javafx-base-21.0.10-win.jar
0E079524684192C5F420E864CDA2F94F0CE1F6BB8A2ACB67DF351BF717C46EF7  target/dist/staging-17/javafx-base-21.0.10.jar
3ED969AEF4232E57AA12E574227C93287A7D75954EC5A53FE08ED747242659D2  target/dist/staging-17/javafx-controls-21.0.10-win.jar
B11DA19ECB6EA4B65F4630C9B8739E8EE1073D0120B38F745F66683C272A9F7A  target/dist/staging-17/javafx-controls-21.0.10.jar
9A2F35F836453F710EBC7F5E2A8D0D3BC08CEDEA9FA4B2FE8D0A178B51080A4E  target/dist/staging-17/javafx-graphics-21.0.10-win.jar
B4B6DCF6765EFC9B6096DF54A6C6330B50D10D57468FE6F0B9A44B79651D55D0  target/dist/staging-17/javafx-graphics-21.0.10.jar
7AE51960E08AD9B45987B1F64094DAB0EB3DA8A26050752DB076EF58457E888B  target/dist/staging-17/tetherolide-0.1.0-SNAPSHOT.jar
2CF7372FB736A34CC3BD918D2B0413C988D656707AC80843EAED8F7605FA0480  target/dist/Tetherolide/Tetherolide.exe
```

Additional hashes computed directly:

```
7AE51960E08AD9B45987B1F64094DAB0EB3DA8A26050752DB076EF58457E888B  target/dist/Tetherolide/app/tetherolide-0.1.0-SNAPSHOT.jar
BAB50DC2AAC32C6FBF1F240D50627AAF503166F66E5673B060F392FEDE5A7604  target/dist/SHA256SUMS.txt
2297ADD3DA3522F2F4C185C48362B94C1C9802F6B427CF0A53812E981708DFD5  NOTICE (in target/dist, app-image and staging-17)
3972DC9744F6499F0F9B2DBF76696F2AE7AD8AF9B23DDE66D6AF86C9DFB36986  LICENSE (in target/dist, app-image and staging-17)
```

The application jar hash changed again (from `E7F3429D…` in the previous version of this document to `7AE51960…`) because the source tree changed again and everything was rebuilt with `clean package`. The eight dependency jar hashes and the executable hash are unchanged from the previous run.

## Notice staging and window icon asset

`copy-notices.ps1` reported `Staged 15 notice files` for each of the three roots: `LICENSE`, `NOTICE`, and 13 files under `licenses/**`. Presence, the two hashes above, and the 13-file count were rechecked in `target/dist`, `target/dist/Tetherolide`, and `target/dist/staging-17`. The app-image also contains JDK-generated `LICENSE` files under `runtime/legal/`; those are runtime files, not the project notice set.

`jar tf` on `target\tetherolide-0.1.0-SNAPSHOT.jar` showed exactly one `icons/interface/favicon.svg` entry and exactly one `com/tetherolide/ui/components/AppBrand.class` entry; the jar has 665 entries total (up from 654 in the previous run). Per `AppBrand.java`, the JavaFX window icon is drawn from vector shapes at runtime and is intended to match `favicon.svg`; the SVG is present in the jar, but no visual comparison of the rendered window icon was performed.

## Launch evidence (current app-image)

Executed:

```
$exe = 'C:\Users\rjian\Desktop\tetherolide\target\dist\Tetherolide\Tetherolide.exe'
$dataDir = 'C:\Users\rjian\AppData\Local\Temp\opencode\tetherolide-release-03ce5be5b01e4aed'
$p = Start-Process -FilePath $exe -ArgumentList "--data-dir=$dataDir" `
  -RedirectStandardOutput <temp stdout log> -RedirectStandardError <temp stderr log> -PassThru
```

- `$dataDir` did not exist before launch (`PREEXISTS=False`) and was created by the packaged app.
- PID 59376 was still alive at the end of the bounded 15-second wait (`ALIVE_AT_BOUND=True`); no early exit code was recorded.
- Stdout log was empty. Stderr contained no exception, stack trace, or fatal error; it contained the JavaFX "Unsupported JavaFX configuration: classes were loaded from 'unnamed module'" notice, JDK warnings about `java.lang.System::load` and `sun.misc.Unsafe::allocateMemory` from `javafx-graphics-21.0.10-win.jar`, and the related native-access/deprecation notices.
- The specified `--data-dir` was used: it received `tetherolide.mv.db` (110,592 bytes) and `backups\backup-1796027905768\database.sql` (560 bytes) plus `manifest.txt` (79 bytes), so the packaged app reached database initialization.
- Shutdown observation: `CloseMainWindow()` returned `False`; the process then exited within the subsequent 10-second `WaitForExit` with exit code 0, and `Stop-Process -Force` was not needed. No window interaction or UI close-button click was performed, so graceful close through the UI is not verified.

## Parity result

```
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/verify-parity.ps1 -FirstRoot target/dist/Tetherolide -SecondRoot target/dist/staging-17
```

Exit code 0. Exact output:

```
First root:    C:\Users\rjian\Desktop\tetherolide\target\dist\Tetherolide
Second root:   C:\Users\rjian\Desktop\tetherolide\target\dist\staging-17
Tracked files: 24 vs 24
Jars compared: 9
PARITY OK: file names, jar entry counts, and SHA-256 of jars and NOTICE match.
```

The script keys jars by file name (the app-image keeps them under `app/`), keys `NOTICE`/`LICENSE`/`licenses/**` by relative path, and ignores the generated `runtime/` tree. Jar entry counts in the app-image: `h2-2.5.252.jar` 1073, `jackson-core-2.23.0.jar` 286, `javafx-base-21.0.10.jar` 2, `javafx-base-21.0.10-win.jar` 694, `javafx-controls-21.0.10.jar` 2, `javafx-controls-21.0.10-win.jar` 1538, `javafx-graphics-21.0.10.jar` 2, `javafx-graphics-21.0.10-win.jar` 3343, `tetherolide-0.1.0-SNAPSHOT.jar` 665.

## Not verified / limitations

- Installer types: no MSI/EXE installer, shortcuts, uninstaller, file associations, DMG/PKG, DEB, or RPM were produced. Installer-versus-app-image parity is unverified; the PARITY OK above compares app-image against classpath staging only.
- macOS: no build, app-image, installer, runtime test, or notarization; no support claimed.
- Linux: no build, app-image, installer, or runtime test; no support claimed.
- Signing: no code signing and no signed release manifest; the app-image and executable are unsigned. Checksums were generated but not signed.
- Bundled JDK vendor, OpenJFX security version, and trademark/legal clearance are open release gates recorded in `licenses/third-party/INVENTORY.md` and root `NOTICE`.
- `runtime-17` is a jlink image from the installed Oracle JDK 25; application bytecode targets `--release 17`. A separate JDK 17 runtime image was not built, so "Java 17 runtime verified" is not claimed.
- The Maven `javafx25` profile was not built, packaged, or launched; the script stages dependencies from the default profile.
- Launch verification covered process liveness, stdout/stderr, and data-directory files only. Window rendering, the window icon's rendered appearance, user interactions, provider calls, backup/restore, migration behavior, and graceful window close through the UI were not exercised.
- Neither the negative-control test of `verify-parity.ps1` from an earlier version of this document nor any other fault-injection test was re-run in this release run.
- Other agents were modifying Java sources and documentation concurrently. The hashes above describe the artifacts produced by the build command at the time it ran; any later rebuild invalidates them.
