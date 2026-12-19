# Screenshots

All images in this directory are real JavaFX offscreen snapshots of Tetherolide running with a
temporary data directory. The capture seeds three synthetic knowledge records into that isolated
database so the table, favorite, tags, and counts are visible; product startup and user data are
untouched. No provider credentials, user accounts, or personal data are present. No GUI
interaction, mouse input, or keyboard input is used to produce them. All 27 listed images are
generated and checked for PNG signatures and exact dimensions, including light and dark captures
for every application workspace. The 27-image capture set was regenerated and validated
locally on 2026-12-06 and is revalidated by each proof run. The recorded set includes the corrected neutral active surface in the dark
Library sidebar, a Settings theme checkbox synchronized with the active mode, and completed
Windows RSS readings in both Diagnostics themes; all changed PNGs were committed individually.
CI run [47638508258](https://github.com/richie-rich90454/tetherolide/actions/runs/47638508258)
passed the theme job and regenerated and validated all 27 images. Earlier capture evidence is recorded in
[`ACCEPTANCE_PROOF.md`](ACCEPTANCE_PROOF.md). The Library, Chat, Providers, and secondary workspaces
were visually reviewed in both themes. Diagnostics captures wait for the real asynchronous sample
before snapshotting so light and dark images include current readings. Before saving the images,
the JavaFX capture process resolves and checks the selected-navigation and Library icons, primary and
disabled actions, hover, focus, checkbox, dropdown arrow, and dialog colors in both themes. A mismatch
fails capture instead of producing screenshots that look current while interactive states remain
unverified.

Regenerate everything from the repository root:

```text
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/screenshots/capture.ps1
```

The script rebuilds the Maven classpath, compiles `scripts/screenshots/Capture.java`, starts the
application with a fresh temporary data directory, waits for each scene to settle (and for the
Diagnostics sample to complete), snapshots it with `Scene.snapshot`, and verifies that every PNG
has the expected dimensions and signature.
It exits nonzero if any image is missing or invalid. CI runs the same capture on Windows and uploads
the 27 screenshots as a reviewable workflow artifact.

## Inventory

| File | Environment | Dimensions |
|---|---|---|
| `chat-dark-1440.png` | Chat, dark theme | 1440 x 900 |
| `edit-dark-1440.png` | Edit workbench | 1440 x 900 |
| `agents-dark-1440.png` | Agent center | 1440 x 900 |
| `models-dark-1440.png` | Model laboratory | 1440 x 900 |
| `library-dark-1440.png` | Populated knowledge library | 1440 x 900 |
| `library-light-1440.png` | Populated knowledge library, light theme | 1440 x 900 |
| `providers-dark-1440.png` | Provider center | 1440 x 900 |
| `integrations-dark-1440.png` | Tools and integrations | 1440 x 900 |
| `usage-dark-1440.png` | Usage and cache accounting | 1440 x 900 |
| `data-dark-1440.png` | Data management | 1440 x 900 |
| `diagnostics-dark-1440.png` | Diagnostics | 1440 x 900 |
| `agents-light-1440.png` | Agent center, light theme | 1440 x 900 |
| `models-light-1440.png` | Model laboratory, light theme | 1440 x 900 |
| `usage-light-1440.png` | Usage and cache accounting, light theme | 1440 x 900 |
| `data-light-1440.png` | Data management, light theme | 1440 x 900 |
| `diagnostics-light-1440.png` | Diagnostics, light theme | 1440 x 900 |
| `settings-dark-1440.png` | Settings | 1440 x 900 |
| `chat-light-1440.png` | Chat, light theme | 1440 x 900 |
| `edit-light-1440.png` | Edit workbench, light theme | 1440 x 900 |
| `providers-light-1440.png` | Provider center, light theme | 1440 x 900 |
| `integrations-light-1440.png` | Tools and integrations, light theme | 1440 x 900 |
| `settings-light-1440.png` | Settings, light theme | 1440 x 900 |
| `chat-narrow-700.png` | Chat with collapsed sidebar, dark theme | 700 x 620 |
| `chat-narrow-light-700.png` | Chat with collapsed sidebar, light theme | 700 x 620 |
| `library-narrow-700.png` | Populated knowledge library at a narrow width, dark theme | 700 x 620 |
| `library-narrow-light-700.png` | Populated knowledge library at a narrow width, light theme | 700 x 620 |
| `favicon-preview.png` | Rendered application mark | 256 x 256 |

## Chat

![Chat in the dark theme](screenshots/chat-dark-1440.png)

![Chat in the light theme](screenshots/chat-light-1440.png)

![Chat at a narrow window width](screenshots/chat-narrow-700.png)

![Chat at a narrow window width in the light theme](screenshots/chat-narrow-light-700.png)

![Knowledge library at a narrow window width](screenshots/library-narrow-700.png)

![Knowledge library at a narrow window width in the light theme](screenshots/library-narrow-light-700.png)

## Edit and agents

![Edit workbench](screenshots/edit-dark-1440.png)

![Edit workbench in the light theme](screenshots/edit-light-1440.png)

![Agent center](screenshots/agents-dark-1440.png)

![Agent center in the light theme](screenshots/agents-light-1440.png)

## Models and knowledge

![Model laboratory](screenshots/models-dark-1440.png)

![Model laboratory in the light theme](screenshots/models-light-1440.png)

![Knowledge library](screenshots/library-dark-1440.png)

![Knowledge library in the light theme](screenshots/library-light-1440.png)

## Providers and integrations

![Provider center](screenshots/providers-dark-1440.png)

![Provider center in the light theme](screenshots/providers-light-1440.png)

![Tools and integrations](screenshots/integrations-dark-1440.png)

![Tools and integrations in the light theme](screenshots/integrations-light-1440.png)

## Usage, data, diagnostics and settings

![Usage](screenshots/usage-dark-1440.png)

![Usage in the light theme](screenshots/usage-light-1440.png)

![Data management](screenshots/data-dark-1440.png)

![Data management in the light theme](screenshots/data-light-1440.png)

![Diagnostics](screenshots/diagnostics-dark-1440.png)

![Diagnostics in the light theme](screenshots/diagnostics-light-1440.png)

![Settings](screenshots/settings-dark-1440.png)

![Settings in the light theme](screenshots/settings-light-1440.png)

## Brand

![Rendered favicon mark](screenshots/favicon-preview.png)
