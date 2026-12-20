# TetherOlide UI Design System

The desktop UI is a token-driven JavaFX design system. `app.css` owns the dark
theme and every component rule; `light.css` overrides only the semantic tokens
on `.root`. Views never choose colors, radii or type sizes directly - they add
style classes and let the system decide.

The visual reference is a mature desktop tool (IntelliJ IDEA, Finder, VS Code,
Office, Affinity, Lightroom): dense, flat, keyboard-first, with chrome that is
visually separate from content. TetherOlide's own identity is a warm graphite
palette with a single gold brand accent used for focus, selection and primary
actions - not as decoration.

## 1. Theme philosophy

- **Dark is the default.** The workspace canvas is true black, and every
  surface above it is a layered warm neutral: chrome `#171717`, panel
  `#1a1a1a`, elevated `#1c1c1c`. The lightest surface is the one closest to the
  user; nothing is pure white text on pure black without a layer between.
- **Light is not an inversion.** Content sits on warm paper (`#f7f5f1`), raised
  surfaces are white (`#ffffff`), and the chrome band (`#ece9e3`) is visibly
  greyer than both. This gives navigation, content and popovers three distinct
  planes.
- **Gold is intentional.** `-t-accent` marks focus, the current destination and
  primary actions. It never fills large decorative areas.
- **Both themes are first-class.** Every control listed below is styled in
  both themes, including hover, pressed, focused, selected, disabled, armed,
  editable, read-only, indeterminate, empty, filled, expanded, collapsed and
  invalid states.

## 2. Semantic tokens

Tokens are JavaFX looked-up colors declared on `.root`. Components reference
them with `-t-...`; a literal hex value outside `.root` is a test failure.

| Token | Role | Dark | Light |
| --- | --- | --- | --- |
| `-t-canvas` | Window canvas behind everything | `#000000` | `#ffffff` |
| `-t-bg` | Workspace content background | `#000000` | `#f7f5f1` |
| `-t-chrome` | Menu bar, top bar, sidebars, toolbars | `#171717` | `#ece9e3` |
| `-t-panel` | Cards, tables, lists, popup surfaces | `#1a1a1a` | `#ffffff` |
| `-t-surface` | Secondary surface, disabled fills | `#111111` | `#f5f5f5` |
| `-t-elevated` | Raised control and hover surface | `#1c1c1c` | `#ededed` |
| `-t-input-bg` | Text fields and editable controls | `#0f0f0f` | `#ffffff` |
| `-t-dialog` | Dialog window surface | `#000000` | `#ffffff` |
| `-t-hover` | Generic hover fill | `#262626` | `#e6e3dd` |
| `-t-border` | Control and container borders | `#3a3a3a` | `#d0ccc4` |
| `-t-separator` | Internal dividers, row lines | `#292929` | `#e2ded7` |
| `-t-text` | Primary text | `#f5f5f5` | `#1a1a1a` |
| `-t-text-secondary` | Strong secondary text | `#c9c6c1` | `#3f3b35` |
| `-t-muted` | Metadata, hints, placeholders | `#a3a3a3` | `#686868` |
| `-t-disabled` | Disabled labels and icons | `#8a8782` | `#707070` |
| `-t-accent` | Brand gold | `#c2a066` | `#8c6a32` |
| `-t-accent-hover` | Brand gold, hover | `#d8ba7d` | `#735426` |
| `-t-accent-strong` | Gold text on surfaces | `#d8ba7d` | `#735426` |
| `-t-accent-soft` | Selected / tinted background | `#2b2720` | `#f0e9db` |
| `-t-strong-foreground` | Text and icons on accent fills | `#080808` | `#ffffff` |
| `-t-selection-bg` | Text selection fill | `#3a3223` | `#8c6a32` |
| `-t-selection-fg` | Text selection foreground | `#f5f5f5` | `#ffffff` |
| `-t-focus` | Focus ring | `#c2a066` | `#8c6a32` |
| `-t-error` | Error text and invalid border | `#d98a75` | `#993a2b` |
| `-t-warning` | Warning text | `#d9b25e` | `#7a5410` |
| `-t-success` | Success text | `#b9b47a` | `#5d5a1e` |

Legacy aliases (`-t-action`, `-t-nav-selected`, `-t-library-selected`,
`-t-library-selected-foreground`, `-t-message-user`, `-t-approval-surface`,
`-t-row-alternate`, `-t-positive`, `-t-danger`, `-t-shadow`) remain because the
workspace views and the screenshot harness use them. New code should prefer the
semantic names above.

### Palette contract

The earlier test required every color to be warm (`red >= green >= blue`). That
ordering was a proxy for "no cool AI-purple palette", but it rejects legitimate
neutral greys and near-neutral tints that a desktop UI needs. The contract is
now:

1. A color passes when it is **warm** (`red >= green >= blue`) **or neutral**
   (the largest channel spread is at most 24).
2. Saturated cool hues - especially purple, violet and indigo - still fail,
   because their spread is large and blue exceeds red.
3. Contrast checks, token completeness and per-control state checks are
   unchanged and still enforced.

This is a documented widening of the rule, not a removal: the check still runs
over every hex value in both stylesheets.

## 3. Typography roles

JavaFX CSS has no size variables, so each role is a documented rule. The UI font
is the bundled Noto Sans; code uses the documented monospace stack.

| Role | Size | Weight | Classes |
| --- | --- | --- | --- |
| Workspace title | 22px | 700 | `.page-title`, `.workspace-title` |
| Section heading | 14px | 600 | `.card-title`, `.section-heading` |
| Body | 13px | 400 | `.text-body`, default labels |
| Table | 12px | 400 | table cells |
| Menu / toolbar | 12px | 400 | menus, toolbar buttons |
| Metadata | 11px | 400 | `.label-muted`, `.text-metadata`, hints, timestamps |
| Code | 12px | 400 | `.text-mono`, `.monospace`, `.md-inline-code`, `.md-code-block` |

Rules of thumb: one title per workspace, section headings never compete with
it, metadata is always muted, and code is always monospace.

## 4. Spacing, radii, heights and icons

`DesignTokens.java` holds the canonical numbers:

- **Spacing:** 4 / 8 / 12 / 16 / 24 / 32 (`SPACE_1` ... `SPACE_8`).
- **Radii:** 3 small (tags), 4 standard controls, 6 cards and popups, 8 dialogs.
  Structural regions - toolbars, menus, tables, tab headers, split panes,
  navigation - are square.
- **Control heights:** 28 compact, 32 standard, 36 large; 34 for table rows and
  32 for navigation rows.
- **Icons:** 14 / 16 / 20 (`ICON_SMALL`, `ICON_MEDIUM`, `ICON_LARGE`).
- **Chrome:** 44px top bar, 30px table header, 12px scrollbars.

`Ui` exposes helpers so views do not re-invent them: `Ui.row`, `Ui.column`,
`Ui.heading`, `Ui.metadata`, `Ui.fixHeight`, `Ui.fixWidth`, plus the existing
button, chip, status and spacer helpers.

## 5. Control coverage

Every control below has base, hover, pressed/armed, focused, selected,
disabled and (where meaningful) editable, read-only, indeterminate, empty,
filled, expanded, collapsed and invalid rules in `app.css`:

- **Buttons:** Button, ToggleButton, MenuButton, SplitMenuButton, Hyperlink.
  Variants: `.primary-button`, `.send-button`, `.ghost-button`,
  `.subtle-button`, `.danger-button`, `.stop-button`, `.nav-button`, `.nav-more`.
  Dialog buttons respond to `:default` and `:cancel`.
- **Menus:** MenuBar, Menu, MenuItem, check/radio menu items, accelerators,
  ContextMenu, submenu arrows, separators.
- **Text input:** TextField, TextArea, PasswordField, ComboBox (including the
  editable field and popup list), ChoiceBox, DatePicker (including the calendar
  popup), Spinner, Slider.
- **Selection:** CheckBox (`:selected`, `:indeterminate`), RadioButton.
- **Data:** ListView, TreeView, TableView, TreeTableView - headers, rows,
  alternating rows, empty rows, hover, selection, focus, cells and disclosure
  arrows.
- **Containers:** TabPane (tab header, selected tab, close button), SplitPane
  divider, ScrollPane, ScrollBar (thumb, track, hidden arrow buttons), ToolBar,
  TitledPane (`:expanded`, `:collapsed`), Accordion, Pagination, ProgressBar,
  ProgressIndicator.
- **Overlays:** Tooltip, DialogPane (header, content, button bar), Separator.

Internal nodes are styled through documented selectors such as
`.combo-box-popup > .list-view`, `.table-view .column-header-background`,
`.scroll-bar .thumb`, `.tab-pane > .tab-header-area > .tab-header-background`,
`.titled-pane > .title`, `.menu-item .accelerator-text` and
`.text-input .caret`.

## 6. How views consume the system

1. Add an existing style class (`"primary-button"`, `"card"`, `"library-tag"`)
   instead of setting colors or sizes inline.
2. For a new visual role, add a rule to `app.css` that references tokens, then
   add the class name to the view. `ViewStylesTest` fails when a view uses a
   class that has no rule.
3. Use `DesignTokens` constants for spacing, heights, radii and icon sizes in
   Java code; never hardcode a one-off pixel value.
4. Use `Ui` helpers for rows, columns, headings, metadata and fixed sizes.
5. Never hardcode a hex color outside `.root`; `ThemeStylesTest` enforces it.

## 7. Verification

- `ThemeStylesTest` - token completeness, palette contract, contrast, radius
  and typography contracts.
- `ViewStylesTest` - every class used by a view is styled, shared contrast
  pairs stay readable in both themes.
- `StatusToneTest`, `UiStatusTest`, `ViewAccessibilitySourceTest` - status tones,
  focus selectors and helper behavior.
- `scripts/screenshots/capture.ps1` renders 27 real PNGs and verifies the
  resolved colors of navigation, Library selection, primary actions, hover,
  focus, disabled controls, checkbox, dropdown and dialog in both themes.
