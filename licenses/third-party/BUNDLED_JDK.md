# Bundled JDK — vendor selection and jlink audit

Status date: 2026-11-30. This file records a vendor selection and an audit of runtime images that already exist under `target/dist`. It is factual documentation, not legal approval. No release gate is closed by this file.

## 1. Vendor selection

**Selected vendor: Eclipse Temurin, produced by the Eclipse Adoptium project (Eclipse Foundation).**

Reason for the selection: the verified JDK 17 runtime smoke check already uses Temurin. `.github/workflows/ci.yml` sets `distribution: temurin` and `java-version: '17'` for the "Runtime smoke on JDK 17" step, and `docs/TEST_RESULTS.md` records "Temurin JRE 17.0.21.1, classpath Launcher — healthy for 10 s, no exceptions (recorded earlier, not re-run in this session)". Adoptium publishes no-cost redistribution terms for these binaries (section 2). Temurin is therefore preferred over Oracle JDK, whose binary terms are materially different.

This is a selection decision only. No Temurin binary was downloaded, built, installed or legally reviewed in this session, and no Temurin license text has been captured from a binary.

## 2. Official sources verified 2026-11-30

| Source URL | Exact statement / fact verified here |
|---|---|
| https://adoptium.net/about/ | "OpenJDK code itself is licensed under GPL v2 with Classpath Exception (GPLv2+CE) and GPL v2 with Assembly Exception (GPLv2+Assembly)." The same page states that build scripts, website and build infrastructure are under Apache License 2.0. |
| https://adoptium.net/docs/faq/ | "The Eclipse Temurin binaries are provided at no cost to you by Adoptium to use, forever, under the terms of the 'GNU General Public License, version 2 with the Classpath Exception'. You may freely use, modify, and share the code as described in the licenses included in the download." |
| https://adoptium.net/temurin/releases/ | Canonical Temurin download page. It lists JDK 17 among the LTS offerings and points to the REST API at https://api.adoptium.net (Swagger: https://api.adoptium.net/q/swagger-ui/), the official Docker images, and the `setup-java` GitHub Action at https://adoptium.net/installation/github-actions — the distribution path used by this repository's CI. |
| https://github.com/adoptium/temurin17-binaries | Official release repository for Temurin 17 binaries; its README reads: "The home for releases and nightlies for all Temurin17 variants and platforms". |
| https://www.eclipse.org/legal/termsofuse.php | Eclipse Foundation Terms of Use (dated 15 February 2024) for the Eclipse Foundation website and related services. It states: "All logos and trademarks contained on this Website are and remain the property of their respective owners. No licences or other rights in or to such logos and/or trademarks are granted to you." These are website terms, not a license on OpenJDK code. |
| https://adoptium.net/ (site footer) | "Java and OpenJDK are trademarks or registered trademarks of Oracle and/or its affiliates. Other names may be trademarks of their respective owners." |
| https://openjdk.java.net/legal/gplv2+ce.html | The GPLv2+CE license URL linked from Adoptium's About page. A direct fetch of the modern host `https://openjdk.org/legal/gplv2+ce.html` returned HTTP 403 from this environment, so its text is not quoted here. The local file `licenses/third-party/openjfx-21.0.13.1-LICENSE.txt` contains GPLv2 plus the Oracle "Classpath" exception text; it is a reference copy for OpenJFX, not the verbatim legal file from a Temurin binary, and is not a substitute for one. |

License identifiers to record for Temurin: `GPL-2.0-with-Classpath-Exception` (deprecated SPDX form) / `GPL-2.0-only WITH Classpath-exception-2.0`. Adoptium additionally names GPL v2 with Assembly Exception for some OpenJDK code, and Apache-2.0 for build infrastructure. Eclipse Foundation site terms and trademark rules apply as applicable; no trademark licence is granted. The exact build, version and binary hash of the Temurin artifact to be shipped are **not yet pinned**.

## 3. Audit of the produced jlink runtime images

Scope inspected: `target/dist/runtime-17` and `target/dist/Tetherolide/runtime`. These are the only `runtime*` directories under `target/dist`; no cross-target runtime image (macOS, Linux, or a second Java version) exists. The two images are identical copies: 156 files each, and both `release` files have SHA-256 `4DD86DC9D592BD83DAD40B919F7D92BEA8BB89CC39D1853F0471787CD1C3B387`.

Exact content of `release` (two lines, verbatim):

```
JAVA_VERSION="25.0.1"
MODULES="java.base java.datatransfer java.xml java.prefs java.desktop java.logging java.management java.net.http java.security.sasl java.transaction.xa java.sql jdk.crypto.ec jdk.unsupported"
```

The stripped `release` file has no vendor or build field. The bundled legal files identify the vendor unambiguously:

- `legal/java.base/COPYRIGHT` begins `Copyright © 1993, 2025, Oracle and/or its affiliates.` and carries Oracle's U.S. Government, dangerous-application and trademark notices.
- `legal/java.base/LICENSE` is the **Oracle No-Fee Terms and Conditions (NFTC)**. It grants a "nonexclusive, nontransferable, limited license", permits redistribution only of the "unmodified Program" and only "provided that You do not charge Your licensees any fees associated with such distribution or use of the Program", and requires that Oracle's and licensors' markings and notices not be removed.

**Finding: the runtime images currently in `target/dist` are Oracle JDK 25.0.1 under Oracle NFTC — not Temurin, and not a JDK 17 runtime.** The directory name `runtime-17` is misleading: application bytecode targets `--release 17`, but the jlink image is JDK 25, consistent with `docs/DISTRIBUTION.md`. The Temurin selection in section 1 is not reflected in any built artifact. Do not distribute these images. Whether NFTC permits Tetherolide's intended distribution is a legal question that has not been answered; no claim of compliance is made here.

### JDK modules actually bundled (13, from `release`)

`java.base`, `java.datatransfer`, `java.xml`, `java.prefs`, `java.desktop`, `java.logging`, `java.management`, `java.net.http`, `java.security.sasl`, `java.transaction.xa`, `java.sql`, `jdk.crypto.ec`, `jdk.unsupported`.

`scripts/package/package-windows.ps1` passes 10 modules to `jlink` (`java.base,java.desktop,java.logging,java.sql,java.net.http,java.management,java.xml,java.security.sasl,jdk.crypto.ec,jdk.unsupported`); jlink resolved three additional transitive modules into the image: `java.datatransfer`, `java.prefs`, `java.transaction.xa`. No JavaFX module is in the runtime image; JavaFX is shipped as separate jars in `app/` under its own license.

### File inventory (per image)

| Area | Files | Notes |
|---|---|---|
| `bin/` | 72 | `java.exe`, `javaw.exe`, `keytool.exe`, `server/jvm.dll`, the Windows API-set and CRT DLLs, and native libraries (`awt.dll`, `fontmanager.dll`, `freetype.dll`, `java.dll`, `javajpeg.dll`, `jawt.dll`, `jimage.dll`, `jli.dll`, `jsound.dll`, `lcms.dll`, `management.dll`, `mlib_image.dll`, `net.dll`, `nio.dll`, `prefs.dll`, `splashscreen.dll`, `syslookup.dll`, `verify.dll`, `zip.dll`). |
| `conf/` | 12 | Includes `security/java.security`, `security/cacerts`-related policy files, `net.properties`, `logging.properties`, `sound.properties`, `jaxp.properties`. |
| `legal/` | 56 | 13 module directories, each with `COPYRIGHT` and `LICENSE` (26 files), plus 30 third-party notice `.md` files (listed below). |
| `lib/` | 15 | Includes `modules`, `classlist`, `jrt-fs.jar`, `jvm.cfg`, `jvm.lib`, `jawt.lib`, `tzdb.dat`, `tzmappings`, `fontconfig.bfc`, `fontconfig.properties.src`, and `security/cacerts`, `security/blocked.certs`, `security/public_suffix_list.dat`. |
| `release` | 1 | Verbatim content quoted above. |
| **Total** | **156** | |

Third-party notices under `legal/`:

- `java.base/` (9): `aes.md`, `c-libutl.md`, `cldr.md`, `icu.md`, `public_suffix.md`, `siphash.md`, `unicode.md`, `wepoll.md`, `zlib.md`.
- `java.desktop/` (8): `colorimaging.md`, `freetype.md`, `giflib.md`, `harfbuzz.md`, `jpeg.md`, `lcms.md`, `libpng.md`, `mesa3d.md`.
- `java.xml/` (13): `bcel.md`, `dom.md`, `jcup.md`, `schema10part1.md`, `schema10part2.md`, `xalan.md`, `xerces.md`, `xhtml10.md`, `xhtml10schema.md`, `xhtml11.md`, `xhtml11schema.md`, `xmlspec.md`, `xmlxsd.md`.

No Temurin-specific files or Adoptium "Extras" can be identified in this image because the image is Oracle's; a Temurin rebuild must be inspected for any such additions separately.

## 4. Notice obligations

**For the currently produced Oracle NFTC image (not approved for distribution):** if it were redistributed at all, NFTC requires unmodified binaries, no fees tied to the distribution or use, retention of Oracle's and licensors' markings and notices, and compliance with export-control restrictions. The bundled `legal/**/COPYRIGHT` and `legal/**/LICENSE` files and the `*.md` notices must be preserved. These obligations are recorded as facts, not as a conclusion that NFTC permits this product's distribution.

**For the selected Temurin path, when the runtime is rebuilt:**

1. Download Temurin from an official source in section 2; record the exact version/build, the `JAVA_VERSION` and vendor fields in the resulting `release` file, and the SHA-256 of the downloaded archive and of the generated image.
2. Re-run `jlink` and repeat the audit in section 3 on the new image; replace this inventory with the Temurin results. Do not reuse the Oracle figures above.
3. Ship the complete GPLv2 text with the Classpath Exception and the copyright notices generated under `legal/java.base/` and every other `legal/<module>/` directory. Do not strip, summarize or replace them with this document.
4. Retain all 30 (or however many the new build generates) `legal/**/*.md` third-party notices, including ICU, zlib, FreeType, libpng, HarfBuzz, LCMS and JPEG notices.
5. Satisfy GPLv2 source-availability obligations (including the written offer / source location in the GPL text) and keep the Classpath Exception notice intact.
6. Record any bundled item that is not OpenJDK code under its own terms; Adoptium's About page distinguishes Apache-2.0 build infrastructure and GPL v2 with Assembly Exception.
7. Use `Eclipse Temurin` / `Adoptium` / `Java` / `OpenJDK` names only in a factual, non-endorsement statement until trademark clearance is obtained; the Eclipse Terms of Use grant no trademark rights and Adoptium notes that Java and OpenJDK are Oracle trademarks.

## 5. Human release gates (not satisfied)

- Rebuild the bundled runtime from Temurin and re-audit it; the current artifact is Oracle JDK 25.0.1 under NFTC.
- Professional legal review of GPLv2+CE redistribution alongside the GPL-3.0-only application, the H2 MPL-2.0 election and the OpenJFX GPLv2+CE / native-component terms.
- Trademark clearance for Tetherolide branding and for any reference to Eclipse Temurin, Adoptium, Java or OpenJDK marks.

No legal approval is claimed by this document.
