# Licensing

Tetherolide source is `GPL-3.0-only`; the complete text is in `LICENSE`.

## Third-party dependencies

Exact versions match `pom.xml`; texts and full records are in `licenses/third-party/INVENTORY.md`.

| Component | Version | Scope | SPDX | Full text | Approval |
|---|---|---|---|---|---|
| H2 Database Engine | 2.5.252 | runtime | `MPL-2.0` elected (upstream dual `MPL-2.0 OR EPL-1.0`) | `licenses/third-party/h2-2.5.252-LICENSE.txt` | Pending legal review |
| OpenJFX (controls / graphics / base) | 21.0.13.1 | runtime | `GPL-2.0-only WITH Classpath-exception-2.0` | `licenses/third-party/openjfx-21.0.13.1-LICENSE.txt` | Pending legal, native-component, and security-advisory review |
| Eclipse Temurin (Adoptium) JDK runtime | selected; build not pinned | intended bundled runtime / build toolchain | `GPL-2.0-with-Classpath-Exception` (`GPL-2.0-only WITH Classpath-exception-2.0`); Adoptium/Eclipse terms as applicable | official sources and audit in `licenses/third-party/BUNDLED_JDK.md` | Selected, not approved; current images are Oracle JDK 25.0.1 under Oracle NFTC |
| Jackson Core | 2.23.0 | runtime | `Apache-2.0` plus bundled `MIT` / `BSL-1.0` / `BSD-2-Clause` | `licenses/third-party/jackson-core-2.23.0-LICENSE.txt`, `-NOTICE.txt`, and three embedded license files | Approved with notice-retention requirement |
| Java Native Access (JNA) | 5.19.1 | runtime | `Apache-2.0` elected from upstream `Apache-2.0 OR LGPL-2.1-or-later` | `licenses/third-party/jna-5.19.1-APACHE-2.0.txt` and `jna-5.19.1-LICENSE-NOTICE.txt` | Pending final distribution review |
| JUnit Jupiter | 5.14.5 | test only, not shipped | `EPL-2.0` | `licenses/third-party/junit-jupiter-5.14.5-LICENSE.txt` | Approved for test use |
| Noto Sans variable font | bundled resource; upstream release not pinned | runtime asset | `OFL-1.1` | `licenses/fonts/OFL.txt` and `licenses/fonts/README.md` | Pending final asset attribution review |

No dependency is modified. H2's dual license was verified from the 2.5.252 POM and source headers; the MPL 2.0 option is selected and the required binary-distribution disclaimer is recorded in `licenses/third-party/INVENTORY.md`. JNA's upstream notice was copied from the pinned 5.19.1 jar and its complete Apache-2.0 text is included for the project election. Jackson and JUnit license texts were copied from the pinned jars; the H2 and OpenJFX texts came from the Mozilla license steward and the official OpenJFX repository. The bundled Noto Sans font is recorded separately in `licenses/fonts/README.md`. Temurin was selected from official Adoptium sources (https://adoptium.net/about/, https://adoptium.net/docs/faq/, https://adoptium.net/temurin/releases/, https://github.com/adoptium/temurin17-binaries); no Temurin binary was built here, so its verbatim license files are not yet recorded.

## Open release gates

- **Bundled JDK:** Eclipse Temurin is selected, but its exact build is not pinned and no Temurin runtime has been built. The images currently in `target/dist` are Oracle JDK 25.0.1 under Oracle NFTC, not Temurin; they must not be distributed. The 13 bundled modules, 156-file inventory and notice obligations are recorded in `licenses/third-party/BUNDLED_JDK.md`. A Temurin rebuild, re-audit and legal review remain required. See FULL_PLAN.md 21.4 and 26.
- **OpenJFX:** the current pin is 21.0.13.1. The old 21.0.10 finding is superseded, but native-component licensing and a current advisory/SCA review are still open; no automated SCA scan is recorded.
- **Assets:** SVG provenance is in `licenses/assets/MANIFEST.md` and `licenses/assets/SVG_CATALOG.md`; the bundled Noto Sans font and its OFL text are in `licenses/fonts/`.

Trademark clearance and professional legal review are **not** completed. This document is factual documentation, not a legal opinion.
