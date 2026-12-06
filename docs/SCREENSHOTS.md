# Screenshots

All images in this directory are real JavaFX offscreen snapshots of Tetherolide running with a
temporary data directory. The capture seeds three synthetic knowledge records into that isolated
database so the table, favorite, tags, and counts are visible; product startup and user data are
untouched. No provider credentials, user accounts, or personal data are present. No GUI
interaction, mouse input, or keyboard input is used to produce them. All 22 listed images were
regenerated and dimension/signature checked on 2026-12-06 by the successful Windows capture job in
[GitHub Actions run 47584447900](https://github.com/richie-rich90454/tetherolide/actions/runs/47584447900).
The tracked files were refreshed individually from that artifact; the light and dark Library and
Chat captures were also visually reviewed.

Regenerate everything from the repository root:

```text
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/screenshots/capture.ps1
```

The script rebuilds the Maven classpath, compiles `scripts/screenshots/Capture.java`, starts the
application with a fresh temporary data directory, waits for each scene to settle, snapshots it
with `Scene.snapshot`, and verifies that every PNG has the expected dimensions and signature.
It exits nonzero if any image is missing or invalid. CI runs the same capture on Windows and uploads
the 22 screenshots as a reviewable workflow artifact.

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

## Models and knowledge

![Model laboratory](screenshots/models-dark-1440.png)

![Knowledge library](screenshots/library-dark-1440.png)

![Knowledge library in the light theme](screenshots/library-light-1440.png)

## Providers and integrations

![Provider center](screenshots/providers-dark-1440.png)

![Provider center in the light theme](screenshots/providers-light-1440.png)

![Tools and integrations](screenshots/integrations-dark-1440.png)

![Tools and integrations in the light theme](screenshots/integrations-light-1440.png)

## Usage, data, diagnostics and settings

![Usage](screenshots/usage-dark-1440.png)

![Data management](screenshots/data-dark-1440.png)

![Diagnostics](screenshots/diagnostics-dark-1440.png)

![Settings](screenshots/settings-dark-1440.png)

![Settings in the light theme](screenshots/settings-light-1440.png)

## Brand

![Rendered favicon mark](screenshots/favicon-preview.png)
