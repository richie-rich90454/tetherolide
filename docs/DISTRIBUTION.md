# Distribution

## Latest recorded Windows distribution proof (2026-12-06, historical artifact evidence)

The 2026-12-06 `scripts/verification/prove.ps1 -TimeoutSeconds 1800` run passed all nine steps. It rebuilt the JAR and Windows app-image, regenerated and validated all 27 screenshots, staged 19 notice and license files into each parity root, and passed `verify-parity.ps1`: 29 tracked files and 10 jars matched. The JDK 25 app-image receives the native-access option required by JNA. This proves app-image versus classpath-staging parity and capture execution; it does not prove installer parity, code signing, notarization, or a final native installer. The image was built with the installed Oracle JDK 25.0.1 and must not be described as Temurin. The current dependency profile uses JavaFX 21.0.13.1 and JNA 5.19.1. GitHub Actions run [47638508258](https://github.com/richie-rich90454/tetherolide/actions/runs/47638508258) is historical (no hosted run exists for the current tree): it passed all five jobs on an earlier pushed tree, including hosted runtime and theme checks; run [47624857683](https://github.com/richie-rich90454/tetherolide/actions/runs/47624857683) is older history.

The detailed hashes, launch transcript, and dependency inventory below document a historical Windows package run from 2026-11-30. Their JavaFX 21.0.10 filenames, 15-notice set, and 24-file parity count are specific to that earlier run; use `ACCEPTANCE_PROOF.md` for the latest artifact evidence.

## Historical Windows package run (2026-11-30)

Status date: 2026-11-30 (this release run). Build machine facts rechecked during this run: Windows 11 x64, Oracle JDK 25.0.1 (`java -version`, `jpackage --version` both report 25.0.1), Maven 3.9.14 (`mvn -version`, home `C:\maven`, runtime `C:\Program Files\Java\jdk-25`), JavaFX 21.0.10 (staged jar names). No Maven profile flag was given, so the default profile was used.

Source had changed again since the previous package, so everything was rebuilt from the current tree with `mvn clean`; no earlier artifact was reused. `target/dist` did not exist before this run, so no stale distribution directory needed manual removal; `mvn clean` and the packaging script each remove/recreate the directories they own. Only the Windows app-image described below was built and launched here. macOS and Linux were not built or executed in that earlier run; see the later section for a WSL2 `linux-x64` execution. No support for macOS or Linux ARM64 execution is claimed. No installer, signing, deployment, or publish action was performed.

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

- Installer types: no MSI/EXE installer, file associations, DMG/PKG, DEB, or RPM were produced. A script-based Windows installer with a Start Menu shortcut and uninstaller was added later (see below); it is not an MSI/EXE package. Installer-versus-app-image parity is unverified; the PARITY OK above compares app-image against classpath staging only.
- macOS: no build, app-image, installer, runtime test, or notarization in that earlier run; see the "Additional release work" section for the later portable bundles. No macOS runtime verification was performed on this Windows host.
- Linux: no build, app-image, installer, or runtime test in that earlier run; see the "Additional release work" section for the later portable bundles. A later pass did execute the `linux-x64` bundle under WSL2 (see "Linux x64 runtime verification under WSL2"); no Linux ARM64 execution was performed.
- Signing: in that run there was no code signing and no signed release manifest; the app-image and executable are unsigned and the checksums were not signed. Later work added `release-manifest.ps1`, `verify-release.ps1` and `rollback-release.ps1` with optional signing through an environment-provided signer, but no signing material is available here, so produced artifacts remain unsigned.
- Bundled JDK vendor, OpenJFX security version, and trademark/legal clearance are open release gates recorded in `licenses/third-party/INVENTORY.md` and root `NOTICE`.
- `runtime-17` is a jlink image from the installed Oracle JDK 25; application bytecode targets `--release 17`. A separate JDK 17 runtime image was not built in that earlier run; see the "Additional release work" section for the later Temurin 17 image.
- The Maven `javafx25` profile was not built, packaged, or launched; the script stages dependencies from the default profile.
- Launch verification covered process liveness, stdout/stderr, and data-directory files only. Window rendering, the window icon's rendered appearance, user interactions, provider calls, backup/restore, migration behavior, and graceful window close through the UI were not exercised.
- Neither the negative-control test of `verify-parity.ps1` from an earlier version of this document nor any other fault-injection test was re-run in this release run.
- Other agents were modifying Java sources and documentation concurrently. The hashes above describe the artifacts produced by the build command at the time it ran; any later rebuild invalidates them.

## Additional release work (2026-11-30, packaging subagent)

This section records a later pass by the release subagent. Other agents rebuilt `target` concurrently during this pass, so the hashes in the earlier section describe an earlier jar and no longer match the current tree. All commands below were run from `C:\Users\rjian\Desktop\tetherolide` on the same Windows 11 x64 host. Nothing was committed, published, signed, or notarized.

### New scripts

| Script | Purpose |
| --- | --- |
| `scripts/package/package-java17.ps1` | Downloads Temurin JDK 17 (full JDK, not a JRE) from the Adoptium API into a temp cache, resolves JavaFX 21.0.10 `win` modules with Maven, runs that JDK's `jlink`, stages the app, calls `copy-notices.ps1`, and writes per-bundle SHA-256 sums. |
| `scripts/package/package-cross.ps1` | Downloads Temurin JDK 17 for each platform, resolves platform-classified JavaFX 21.0.10 jars with Maven, cross-links with the Windows Temurin 17 `jlink`, stages the app and launch scripts, calls `copy-notices.ps1`, and writes per-bundle SHA-256 sums. |
| `scripts/package/install-windows.ps1` | Script-based Windows install/uninstall using an app-image directory and a chosen install root; supports `-Uninstall` and `-VerifyOnly`. |

### Genuine Java 17 runtime image

Executed (the JDK archive was downloaded into `C:\Users\rjian\AppData\Local\Temp\opencode\tetherolide-cross-jdk`, outside the repository):

```
mvn -q package -DskipTests
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/package-java17.ps1 -JdkCache 'C:\Users\rjian\AppData\Local\Temp\opencode\tetherolide-cross-jdk'
```

Both exited 0. The downloaded JDK reported `openjdk version "17.0.21.1"`, `OpenJDK Runtime Environment Temurin-17.0.21.1+2`. `jlink` used the module list `java.base,java.desktop,java.logging,java.sql,java.net.http,jdk.crypto.ec,javafx.base,javafx.graphics,javafx.controls,javafx.swing`, `--strip-debug --no-header-files --no-man-pages --compress=2`. Note: JDK 17's `jlink` rejects `--compress=zip-6` with `Invalid compression level zip-6`, hence `--compress=2`.

Artifact: `target/dist/java17`, containing `runtime/`, `lib/` (app jar, `h2-2.5.252.jar`, `jackson-core-2.23.0.jar`), `resources/`, `launch.cmd`, `LICENSE`, `NOTICE`, `licenses/**` (16 notice files staged in total: LICENSE, NOTICE, 14 license-tree files), and `SHA256SUMS.txt` (308 entries). The generated `runtime/release` reports `JAVA_VERSION="17.0.21.1"` and lists `javafx.base`, `javafx.graphics`, `javafx.controls`, and `javafx.swing` among `MODULES`; `runtime/bin/java.exe -version` reports `17.0.21.1` / `Temurin-17.0.21.1+2`. This closes the "no true Java 17 runtime image" gap; it is a jlink runtime image, not a jpackage installer.

Key hashes from that pass (full list is in `target/dist/java17/SHA256SUMS.txt`):

```
1AFF3CCB20467802703E1385CED881A1C5D81E5CD606B94E8C7C08E4E7F194B2  lib/tetherolide-0.1.0-SNAPSHOT.jar
DED28C9810CDA35C9CEB7296A72F89B331F89C65329FD322128BB1E1158895FF  launch.cmd
95CE9B1575D8DBA9D0F14A2A017EE1B0F777F17B46008C1B01B9780162187B80  SHA256SUMS.txt
```

The bundled runtime was launched once from this host with an empty temp `--data-dir`; the process stayed alive through a 12-second bound, stderr was empty, `tetherolide.mv.db` plus a backup were created in that data directory, and `CloseMainWindow()` led to exit code 0. Window rendering and user interaction were not checked.

### Script-based Windows installer

No WiX Toolset or Inno Setup is installed, so `jpackage --type msi` and `--type exe` remain unavailable. This is a PowerShell script installer, not an MSI/EXE package and not a signed distribution.

Executed with the rebuilt app-image and a temp install root (never Program Files):

```
$root = 'C:\Users\rjian\AppData\Local\Temp\opencode\tetherolide-install-test'
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/install-windows.ps1 -AppImageDirectory target/dist/Tetherolide -InstallRoot $root
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/install-windows.ps1 -AppImageDirectory target/dist/Tetherolide -InstallRoot $root -VerifyOnly
powershell -NoProfile -ExecutionPolicy Bypass -File "$root\Tetherolide\uninstall.ps1"
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/install-windows.ps1 -AppImageDirectory target/dist/Tetherolide -InstallRoot $root -Uninstall -VerifyOnly
```

Install copied the app image to `C:\Users\rjian\AppData\Local\Temp\opencode\tetherolide-install-test\Tetherolide\0.1.0-SNAPSHOT` (version detected from the app jar), wrote `...\Tetherolide\uninstall.ps1`, and created `C:\Users\rjian\AppData\Roaming\Microsoft\Windows\Start Menu\Programs\Tetherolide.lnk` pointing to `...\0.1.0-SNAPSHOT\Tetherolide.exe`. Checks after install: `exe=True dir=True shortcut=True uninstaller=True`; `-VerifyOnly` printed `VERIFY OK` and exited 0. The generated `uninstall.ps1` removed the versioned directory, the shortcut, and itself, printing `exe=False dir=False shortcut=False uninstaller=False` and exiting 0; `-Uninstall -VerifyOnly` then printed `VERIFY OK` and exited 0. The temp root itself was left in place (empty). The main script's `-Uninstall` mode was exercised separately with the same result. No installer manifest, elevation, registry uninstall entry, or signature is produced. A `-VerifyOnly` negative control with `-Version 9.9.9` printed `exe=False dir=False shortcut=False uninstaller=False`, `Verification failed for requested state.`, and exited 1.

### Portable cross-target jlink bundles

`package-cross.ps1` reads the JavaFX version from `pom.xml` at run time. Another agent changed that property from `21.0.10` to `21.0.13.1` during this pass; the four bundles below were built with **21.0.13.1**, which is the current pom value. Maven `dependency:get` resolved platform-classified `javafx-base`, `javafx-graphics`, `javafx-controls`, and `javafx-swing` jars for classifiers `linux`, `linux-aarch64`, `mac`, and `mac-aarch64`. Classifier metadata was checked three ways for every jar: the Maven coordinate and local file name, the published `.sha1` sidecar versus the computed SHA-1, and the native library names inside the jar (`.so` for Linux, `.dylib` for macOS, with no foreign-platform natives).

Executed (JDK archives were downloaded into `C:\Users\rjian\AppData\Local\Temp\opencode\tetherolide-cross-jdk`, outside the repository):

```
mvn -q package -DskipTests
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/package/package-cross.ps1 -JdkCache 'C:\Users\rjian\AppData\Local\Temp\opencode\tetherolide-cross-jdk'
```

Both exited 0. The script used the Windows Temurin JDK 17 `jlink.exe` (`C:\Users\rjian\AppData\Local\Temp\opencode\tetherolide-cross-jdk\extracted\jdk-17.0.21.1+2\bin\jlink.exe`) with each target JDK's `jmods` directory on the module path, plus the four platform JavaFX jars. Module list, identical to the Java 17 image: `java.base,java.desktop,java.logging,java.sql,java.net.http,jdk.crypto.ec,javafx.base,javafx.graphics,javafx.controls,javafx.swing`; flags `--strip-debug --no-header-files --no-man-pages --compress=2`.

A first probe with the host Oracle JDK 25 `jlink` against JDK 17 jmods failed with `jlink version 25.0 and target java.base version 17.0 do not match`, so the script deliberately uses a version-17 `jlink`. In the final four-target run, jlink emitted **no cross-target warnings** (the script prints any jlink stderr; none was produced).

| Target | Bundle | Runtime image | Hash count | SHA-256 of `SHA256SUMS.txt` |
| --- | --- | --- | --- | --- |
| linux-x64 | `target/dist/linux-x64` | `runtime/` | 262 | `B916B78318986C0BC2E7CD034ED54BB11305C2C7D1816B36B795E867B58FAEDF` |
| linux-aarch64 | `target/dist/linux-aarch64` | `runtime/` | 262 | `65F5495EA81C632E67749AF8E969FE787E572CF5C94C881FED441FE0952060CD` |
| mac-x64 | `target/dist/mac-x64` | `runtime/` | 265 | `2E966EB337B9C34F89FCFD0D9E37BEE827F4976D5798EC40BDAB4A1A8F08ED1D` |
| mac-aarch64 | `target/dist/mac-aarch64` | `runtime/` | 265 | `9CFEA28ABD2851A089F91350EF6C879D3E1E95D67B0A39DF636B5C7EF5D1F33C` |

Each bundle contains `runtime/`, `lib/` (app jar, `h2-2.5.252.jar`, `jackson-core-2.23.0.jar`), `resources/`, `launch.sh` (Linux) or `launch.command` (macOS), `LICENSE`, `NOTICE`, `licenses/**` (16 notice files staged: LICENSE, NOTICE, 14 license-tree files), and an LF-terminated `SHA256SUMS.txt` covering every other file in the bundle. The app jar in all four bundles hashes to `1AFF3CCB20467802703E1385CED881A1C5D81E5CD606B94E8C7C08E4E7F194B2`; the Linux `launch.sh` files hash to `6A10CA4FA4F2EF8252FCE48D268F13B26856780FD121C7040290CB5AA1852AED`.

Static checks on the generated images: every `runtime/release` reports `JAVA_VERSION="17.0.21.1"` and includes all four `javafx.*` modules in `MODULES`; `runtime/bin/java` is an ELF x86-64 binary for `linux-x64`, an ELF AArch64 binary for `linux-aarch64`, a Mach-O x86-64 binary for `mac-x64`, and a Mach-O arm64 binary for `mac-aarch64`. JavaFX native libraries are present as module resources inside `runtime/lib/modules` (for example `libglass.so` / `libglass.dylib`). The launch scripts use LF line endings so they are not rejected by `/bin/sh`.

At the time of that packaging pass none of the four runtimes had been executed. A later pass executed the `linux-x64` bundle under WSL2 on this host (see "Linux x64 runtime verification under WSL2"); `linux-aarch64`, `mac-x64`, and `mac-aarch64` were not executed. Native macOS execution, GUI visual inspection, codesigning, notarization, and packaging into DMG/PKG/DEB/RPM remain to be done on the target operating systems.

## Linux x64 runtime verification under WSL2 (2026-11-30)

A genuine Linux x64 execution of `target/dist/linux-x64` was performed on this Windows 11 host through its WSL2 Ubuntu instance. Nothing was committed, published, signed, or notarized, and no Java, `pom.xml`, or other documentation file was changed by this verification pass.

### Host and WSL path

```
wsl -d Ubuntu -- bash -lc 'uname -a'
Linux laptop 6.6.87.2-microsoft-standard-WSL2 #1 SMP PREEMPT_DYNAMIC Thu Jun  5 18:30:46 UTC 2025 x86_64 x86_64 x86_64 GNU/Linux

wsl -d Ubuntu -- bash -lc 'command -v Xvfb; command -v xvfb-run; command -v setsid'
/usr/bin/Xvfb
/usr/bin/xvfb-run
/usr/bin/setsid
```

`Xvfb`, `xvfb-run`, and `setsid` were already installed in Ubuntu; no `apt-get update` or `apt-get install` was run and no network access was needed. `DISPLAY` was reported as `:0`; `xvfb-run -a` selected its own free display.

Windows-to-WSL path conversion (the exact form of the requested version command):

```
wsl -d Ubuntu -- bash -lc 'wslpath "C:\\Users\\rjian\\Desktop\\tetherolide\\target\\dist\\linux-x64" 2>&1; echo "EXIT=$?"'
/mnt/c/Users/rjian/Desktop/tetherolide/target/dist/linux-x64
EXIT=0
```

### 1. Runtime `java -version` from WSL

```
wsl -d Ubuntu -- bash -lc '/mnt/c/Users/rjian/Desktop/tetherolide/target/dist/linux-x64/runtime/bin/java -version 2>&1; echo "EXIT=$?"'
```

Exact output:

```
openjdk version "17.0.21.1" 2026-11-17
OpenJDK Runtime Environment Temurin-17.0.21.1+2 (build 17.0.21.1+2)
OpenJDK 64-Bit Server VM Temurin-17.0.21.1+2 (build 17.0.21.1+2, mixed mode)
EXIT=0
```

The bundle's `runtime/release` independently reports `JAVA_VERSION="17.0.21.1"` with `javafx.base`, `javafx.graphics`, `javafx.controls`, and `javafx.swing` in `MODULES`.

### 2. GUI launch under a virtual display

The core command (backgrounded with `setsid` so its process group could be bounded to 15 seconds, with stdout/stderr redirected to `/tmp/tetherolide-x64-verify-01.log` and `.err`):

```
xvfb-run -a /mnt/c/Users/rjian/Desktop/tetherolide/target/dist/linux-x64/launch.sh --data-dir=/tmp/tetherolide-x64-verify-01
```

The data directory did not exist before the launch and was created by the app. Exact captured evidence after a 15-second bound:

```
BUNDLE=/mnt/c/Users/rjian/Desktop/tetherolide/target/dist/linux-x64
DATADIR=/tmp/tetherolide-x64-verify-01
XVFB=/usr/bin/Xvfb
XVFB_RUN=/usr/bin/xvfb-run
SETSID=/usr/bin/setsid
PID=412
ALIVE_AT_15S=True
JAVA_PROCS=1
---STDERR_START---
---STDERR_END---
---STDOUT_START---
---STDOUT_END---
---DATADIR_START---
backups/backup-1796032161665/database.sql 560 bytes
backups/backup-1796032161665/manifest.txt 79 bytes
tetherolide.mv.db 110592 bytes
---DATADIR_END---
CLEANUP_DONE
```

No missing native library, display error, exception, stack trace, or any stderr/stdout output occurred. The JavaFX native libraries loaded far enough for the app to reach database initialization and stay alive for the full bound. Cleanup sent `SIGTERM` to the process group followed by `SIGKILL`; a subsequent check reported `ORPHAN_LAUNCHERS=0` and `ORPHAN_XVFB=0`.

### Scope of this verification

- Verified: WSL2 x86_64 kernel, WSL path conversion, bundled `java -version`, process liveness for 15 seconds under `xvfb-run`, empty stdout/stderr, and creation of the SQLite database plus a backup in the supplied `--data-dir`.
- Not verified: window rendering, the rendered window icon, any user interaction, provider calls, backup/restore behavior through the UI, graceful close through the UI, or a screenshot of the virtual display. Liveness plus database creation is the evidence; no visual confirmation was attempted.
- Not verified on any platform: `linux-aarch64`, `mac-x64`, and `mac-aarch64` execution; native macOS execution; installers; signing; notarization. No claim of macOS or Linux ARM64 execution is made.
