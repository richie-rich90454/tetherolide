# Third-Party Dependency Inventory

Compiled 2026-11-30 from the four exact artifacts in the local Maven cache and from official upstream sources. Versions agree with `pom.xml`. Verification used the published POMs, `*-sources.jar` file headers, and `META-INF` notices inside the shipped jars; Maven was not run to produce this inventory. No third-party code is modified.

## Summary

| Component | Version | Scope | SPDX | Source repository | Approval |
|---|---|---|---|---|---|
| H2 Database Engine | 2.5.252 | runtime | `MPL-2.0` elected (upstream `MPL-2.0 OR EPL-1.0`) | https://github.com/h2database/h2database | Pending: legal review, MPL election and binary disclaimer implementation |
| OpenJFX (javafx-controls / graphics / base) | 21.0.10 | runtime | `GPL-2.0-only WITH Classpath-exception-2.0` | https://github.com/openjdk/jfx | Pending: legal review and security-version review (see advisories) |
| Jackson Core | 2.23.0 | runtime | `Apache-2.0` plus embedded `MIT`, `BSL-1.0`, `BSD-2-Clause` | https://github.com/FasterXML/jackson-core | Approved, conditional on preserving all shipped notices |
| JUnit Jupiter | 5.14.5 | build/test only (`test` scope) | `EPL-2.0` | https://github.com/junit-team/junit-framework | Approved for test use; not shipped in runtime bundle |

## License texts stored here

| File | Contents | Origin |
|---|---|---|
| `h2-2.5.252-LICENSE.txt` | Mozilla Public License 2.0, complete | https://www.mozilla.org/media/MPL/2.0/index.txt (MPL steward) |
| `openjfx-21.0.10-LICENSE.txt` | GPLv2 followed by the Oracle "Classpath" exception | https://raw.githubusercontent.com/openjdk/jfx/master/LICENSE (official jfx repository) |
| `jackson-core-2.23.0-LICENSE.txt` | Apache License 2.0 | `META-INF/LICENSE` in `jackson-core-2.23.0.jar` |
| `jackson-core-2.23.0-NOTICE.txt` | Jackson attribution and bundled-code notices | `META-INF/NOTICE` in `jackson-core-2.23.0.jar` |
| `jackson-core-fastdoubleparser-LICENSE.txt` | MIT, FastDoubleParser | `META-INF/FastDoubleParser-LICENSE` in the same jar |
| `jackson-core-fastdoubleparser-thirdparty-LICENSE.txt` | BSL-1.0, MIT and BSD-2-Clause notices for fast_float and bigint | `META-INF/FastDoubleParser-ThirdParty-LICENSE` in the same jar |
| `jackson-core-schubfach-LICENSE.txt` | MIT, Schubfach | `META-INF/Schubfach-LICENSE` in the same jar |
| `junit-jupiter-5.14.5-LICENSE.txt` | Eclipse Public License 2.0 | `META-INF/LICENSE.md` in `junit-jupiter-5.14.5.jar` |
| `junit-jupiter-5.14.5-LICENSE-notice.md` | Subcomponent notice | `META-INF/LICENSE-notice.md` in the same jar |

The Jackson and JUnit texts were copied byte-for-byte from the pinned jars; the H2 and OpenJFX texts were downloaded verbatim from the license steward and the official project repository. Nothing in these files was authored or altered locally.

---

## H2 Database Engine 2.5.252

- **Maven coordinates:** `com.h2database:h2:2.5.252`
- **Version:** exactly 2.5.252 (release dated 2026-09-23)
- **Source repository:** https://github.com/h2database/h2database (POM `<scm>`), project site https://h2database.com
- **SPDX:** `MPL-2.0` elected from upstream dual licensing `MPL-2.0 OR EPL-1.0`
- **Copyright notices:** `Copyright 2004-2026 H2 Group. Multiple-Licensed under the MPL 2.0, and the EPL 1.0 (https://h2database.com/html/license.html). Initial Developer: H2 Group`. Verified verbatim in the 2.5.252 sources jar (for example `org/h2/server/package-info.java`). POM lists Thomas Mueller as developer.
- **Redistribution conditions (MPL 2.0):** keep MPL notices intact (section 3.4); make Covered Software source available when distributing executable form (3.2); distributions with modifications must remain under MPL and modified files must be published (3.1); a Larger Work may use other terms (3.3); preserve the warranty and liability disclaimers (sections 6 and 7).
- **Modifications:** none. H2 is consumed as the unmodified published jar.
- **Runtime or build-only:** runtime, compile scope in `pom.xml`.
- **Known vulnerabilities:** no public advisory found that affects 2.5.252 in the sources checked on 2026-11-30 (GitHub/OSV advisory data, Veracode SCA database, NVD, OpenJDK/H2 release notes). Historical advisories CVE-2021-42392 (9.8), CVE-2022-23221 and CVE-2022-45868 affect older releases (up to 2.0.204 or 2.1.214) and are fixed well before 2.5.252. The 2.5.252 release notes contain security hardening included in this release (PR #4412 deserialization filter, PR #4381 URL injection). Debian's tracker still marks CVE-2022-45868 open for its own `2.5.252-2` package entry; this is packaging metadata, not an upstream advisory against this version. No automated SCA scan was run for this inventory.
- **Approval status:** pending final legal review. The MPL election, retained notices and the binary-distribution disclaimer below must be implemented in the distribution package before approval.

### Dual-license verification

The exact pinned release declares both licenses in `h2-2.5.252.pom`:

```
<licenses>
    <license>
        <name>MPL 2.0</name>
        <url>https://www.mozilla.org/en-US/MPL/2.0/</url>
        <distribution>repo</distribution>
    </license>
    <license>
        <name>EPL 1.0</name>
        <url>https://opensource.org/licenses/eclipse-1.0.php</url>
        <distribution>repo</distribution>
    </license>
</licenses>
```

Every inspected source file carries the multiple-license header shown above, and the official H2 license page (https://h2database.com/html/license.html) states: "H2 is dual licensed and available under the MPL 2.0 (Mozilla Public License Version 2.0) or under the EPL 1.0 (Eclipse Public License)." The dual-license claim is therefore verified for this exact release, not assumed. The full EPL 1.0 text is available at that official H2 page; only the elected MPL 2.0 text is stored here.

### MPL 2.0 election

Tetherolide elects MPL 2.0 for H2 under FULL_PLAN.md section 21.2, subject to verification of compatibility with the project's GPL-3.0-only source license. MPL 2.0 section 3.3 permits a Larger Work under terms of choice provided the MPL-covered files keep their own terms. H2's files are not marked "Incompatible With Secondary Licenses" in the inspected headers, so the secondary-license path is not excluded, but the final compatibility conclusion is a legal decision and is **not** settled by this inventory. Do not distribute until that review is complete.

### Required binary-distribution disclaimer

H2's official license page requires a disclaimer for binary distributions. Its prescribed text is reproduced verbatim:

```
This software contains unmodified binary redistributions for
H2 database engine (https://h2database.com/),
which is dual licensed and available under the MPL 2.0
(Mozilla Public License) or under the EPL 1.0 (Eclipse Public License).
An original copy of the license agreement can be found at:
https://h2database.com/html/license.html
```

The page also directs distributors to place this in a `3rdparty_license.txt` alongside the jars (or equivalent distribution notice). Because Tetherolide elects MPL 2.0, counsel should confirm the final wording; the text above is H2's own published example and is recorded without alteration.

---

## OpenJFX 21.0.10

- **Maven coordinates:** `org.openjfx:javafx-controls:21.0.10`, which pulls `javafx-graphics` and `javafx-base` at the same version; platform-native classifier jars (`-win`, `-linux`, `-mac`, `-mac-aarch64`) are selected per distribution profile.
- **Version:** exactly 21.0.10 (released 2026-01-20).
- **Source repository:** https://github.com/openjdk/jfx; POM URL is https://openjdk.java.net/projects/openjfx/.
- **SPDX:** `GPL-2.0-only WITH Classpath-exception-2.0` (the older SPDX id `GPL-2.0-with-classpath-exception` is deprecated).
- **Copyright notices:** GPLv2 text carries `Copyright (C) 1989, 1991 Free Software Foundation, Inc.`. Source headers are per-file, e.g. `Copyright (c) 2012, 2017, Oracle and/or its affiliates. All rights reserved.`, and include the designation: "Oracle designates this particular file as subject to the \"Classpath\" exception as provided by Oracle in the LICENSE file that accompanied this code." Verified in 311 files of `javafx-base-21.0.10-sources.jar` alone; years and holders vary by file, so the shipped per-file headers must be preserved rather than replaced with a single summary.
- **Redistribution conditions:** GPLv2 applies to the library; the Classpath Exception permits linking with independent modules and distributing the resulting executable under terms of choice, provided each linked module's own terms are met and any GPL-required source for the library is made available. Preserve the GPL notices, the Oracle exception designations and the disclaimers. The license of the native components in each platform runtime must be verified separately (FULL_PLAN.md 21.3); that verification is **not** complete.
- **Modifications:** none. Official published artifacts are used.
- **Runtime or build-only:** runtime; the platform jars are bundled with the application.
- **Known vulnerabilities:** the pinned 21.0.10 is behind current security updates. OpenJDK advisories published after its release list "21.0.10 and earlier" as affected, including CVE-2026-20652 (`javafx/web`, CVSS 7.5, fixed in 21.0.11), CVE-2026-47013 (`javafx/graphics`, 5.3, fixed in 21.0.12), and later advisories covering `javafx/graphics` CVE-2026-91402 (3.1), `javafx/web` CVE-2026-43660 (7.5) and CVE-2026-86144 (7.5). The application declares only `javafx-controls`, so `javafx-web` and `javafx-media` are not bundled; the graphics-path advisories do concern a bundled module and many of the reported issues require sandboxed untrusted code. Sources: https://openjdk.org/groups/vulnerability/advisories/2026-04-21, /2026-07-21, /2026-10-20, /2026-11-17. A version bump to a current 21.x update should be evaluated before release. No automated SCA scan was run for this inventory.
- **Approval status:** pending final legal review **and** the security-version review above. Not approved for release as pinned.

---

## Jackson Core 2.23.0

- **Maven coordinates:** `com.fasterxml.jackson.core:jackson-core:2.23.0` (released 2026-11-08).
- **Source repository:** https://github.com/FasterXML/jackson-core (POM `<scm>`, tag `jackson-core-2.23.0`).
- **SPDX:** `Apache-2.0` for the artifact; bundled code adds `MIT` (FastDoubleParser, Schubfach, fast_float), `BSL-1.0` (fast_float Java port) and `BSD-2-Clause` (bigint).
- **Copyright notices (from `META-INF/NOTICE` in the pinned jar):** `Copyright 2007-, Tatu Saloranta (tatu.saloranta@iki.fi)`; `Copyright (c) 2024 Werner Randelshofer, Switzerland` (FastDoubleParser); `Copyright 2018-2020 Raffaello Giulietti` (Schubfach). The third-party notice file additionally records `Copyright (c) Daniel Lemire`, `Copyright (c) 2021 The fast_float authors` and `Copyright 2020/2022 Tim Buktu`.
- **Redistribution conditions:** Apache 2.0 sections 4(a)-4(d): include the license, mark modified files, retain copyright/patent/trademark/attribution notices, and reproduce the NOTICE content. The embedded MIT, BSL-1.0 and BSD-2-Clause notices must be retained with the jar.
- **Modifications:** none.
- **Runtime or build-only:** runtime, compile scope in `pom.xml`.
- **Known vulnerabilities:** no advisory detected for 2.23.0 in the sources checked on 2026-11-30 (deps.dev/OpenSSF and Veracode both report 2.23.0 as current with no applicable advisories). Recent jackson-core advisories (for example GHSA-7hhh-6rmp-j9qf / CVE-2026-89425, GHSA-p6pp-m3f8-5c89, GHSA-649p-m576-vr99) are fixed in 2.22.3 or earlier releases and do not apply to 2.23.0; some are flagged actively exploited on those older versions only. No automated SCA scan was run for this inventory.
- **Approval status:** approved for use, conditional on shipping the retained LICENSE/NOTICE and embedded license files listed above.

---

## JUnit Jupiter 5.14.5

- **Maven coordinates:** `org.junit.jupiter:junit-jupiter:5.14.5` (published 2026-11-27). The aggregator pulls `junit-jupiter-api`, `junit-jupiter-params` and `junit-jupiter-engine` at the same version.
- **Source repository:** https://github.com/junit-team/junit-framework (POM `<scm>`).
- **SPDX:** `EPL-2.0`.
- **Copyright notices:** source headers in `junit-jupiter-api-5.14.5-sources.jar`, e.g. `org/junit/jupiter/api/Test.java`, read `Copyright 2015-2026 the original author or authors.` with an EPL v2.0 pointer. The shipped `META-INF/LICENSE-notice.md` notes that subcomponents may carry separate notices.
- **Redistribution conditions:** EPL 2.0 section 3: make source available, include a copy of the agreement, and do not remove copyright, patent, trademark, attribution, warranty or liability notices. In practice JUnit is not redistributed in the application bundle.
- **Modifications:** none.
- **Runtime or build-only:** build/test only. The `pom.xml` declares this dependency with `<scope>test</scope>`; it is not part of the shipped runtime bundle.
- **Known vulnerabilities:** no public advisory found affecting 5.14.5 in the sources checked on 2026-11-30. CVE-2025-53103 (Git credential leakage in OpenTest Reporting XML) affects 5.12.0 through 5.13.1 and was fixed in 5.13.2. No automated SCA scan was run for this inventory.
- **Approval status:** approved for test use; no distribution notice obligation arises from the runtime bundle.

---

## Bundled JDK licensing — unresolved release gate

FULL_PLAN.md sections 21.4 and 26 require the bundled Java runtime to be selected and reviewed before release. **No vendor has been selected in this inventory and no assumption is made.** Temurin (Eclipse Adoptium, GPLv2 with Classpath Exception plus the Adoptium licence terms for any bundled Extras) and Oracle JDK (different terms for commercial use and redistribution) are not interchangeable. The gate remains open:

1. Choose a redistributable OpenJDK distribution with documented licensing.
2. Audit the actual files produced by `jlink` for that distribution, including any bundled native libraries and data files.
3. Record the vendor, exact build, licence and the generated file list in this directory.
4. Obtain legal review of those terms before distribution.

Until steps 1-4 are complete, bundled-JDK licensing is **unresolved** and is a release blocker.

## Asset provenance references

- SVG assets: see `licenses/assets/MANIFEST.md` and the per-file catalogue in `licenses/assets/SVG_CATALOG.md`. Provider logos are intentionally not bundled.
- Fonts: see `licenses/fonts/README.md`. No font binaries are bundled; Noto Sans is requested with local fallbacks. If a font is bundled later, its licence notice must be added there.

## Not completed

- Trademark clearance for the project name and branding is **not** completed (FULL_PLAN.md 21.6).
- Professional legal review of distribution, GPL-3.0/MPL-2.0 compatibility, OpenJFX native components and the bundled JDK is **not** completed.
- This inventory is factual documentation, not a legal opinion, and does not by itself satisfy the Legal acceptance criteria in FULL_PLAN.md section 26.
