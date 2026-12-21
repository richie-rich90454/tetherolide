# UI Component Inventory

Styling inventory for the JavaFX desktop UI, required by the UI redesign mandate.
It records what the stylesheets actually define, which states they cover, and
where each token, class and workspace sheet is consumed.

**Sources read for this document**

- `src/main/resources/styles/app.css` (2143 lines, dark theme + all component rules)
- `src/main/resources/styles/light.css` (token overrides only)
- `src/main/resources/styles/workspace-*.css` (11 files)
- `src/main/java/com/tetherolide/ui/components/*` (`Ui`, `DesignTokens`,
  `SectionCard`, `PageHeader`, `EmptyState`, `AppIcons`, `AppBrand`,
  `UiThreadFactory`)
- `src/main/java/com/tetherolide/ui/theme/*` (`ThemeManager`, `SystemTheme`)
- `docs/UI_DESIGN_SYSTEM.md`

**Method / accuracy note**

- Control names and states in table 1 come from the selectors in `app.css`.
- Class-to-view usage in tables 3 and 4 comes from searching the Java sources for
  the quoted style-class string. A class applied through a variable (for example
  status tones returned by a helper) is mapped to the file that contains the
  literal.
- No FXML exists in the project (all UI is built in Java), so the Java search is
  the complete call-site search.
- Anything that could not be confirmed from the files is marked **unconfirmed**.

---

## 1. JavaFX controls styled

`app.css` owns every rule below. `light.css` adds no component rules, and the
workspace sheets only refine (see section 4). States are JavaFX pseudo-classes
as written in the selectors.

| Control | States covered | Selector(s) | Owning stylesheet |
| --- | --- | --- | --- |
| Button | base, hover, pressed, armed, focused, disabled, default, cancel, default:hover, cancel:hover, default:focused, cancel:focused | `.button`, `.button:hover`, `:pressed`, `:armed`, `:focused`, `:disabled`, `:default`, `:cancel` | app.css |
| ToggleButton | base, hover, pressed, armed, focused, disabled, selected | `.toggle-button`, `:selected`, `:pressed`, `:armed` | app.css |
| MenuButton | base, hover, pressed, focused, disabled, showing | `.menu-button`, `:showing`, `.arrow-button`, `.arrow` | app.css |
| SplitMenuButton | base, hover, pressed, focused, disabled | `.split-menu-button`, `> .label`, `> .arrow-button` | app.css |
| Hyperlink | base, hover, visited, disabled, focused | `.hyperlink`, `:hover`, `:visited`, `:disabled` | app.css |
| Button variants | base + variant states below | `.primary-button`, `.send-button` (base/hover/pressed), `.ghost-button`, `.subtle-button` (base/hover), `.danger-button` (base/hover), `.stop-button` (base) | app.css |
| Nav button / overflow | base, hover, pressed, selected, focused, selected:focused | `.nav-button`, `.nav-more`, `.nav-more.nav-selected`, `.top-bar.compact …` | app.css base, workspace-shell.css refinement |
| Icon button | base, hover, pressed, focused | `.icon-button` | workspace-shell.css |
| MenuBar | base, focused | `.menu-bar`, `.app-menu-bar`, `.menu-bar > .container > .menu-button` | app.css (refined in workspace-shell.css) |
| Menu | base, hover, showing | `.app-menu-bar .menu:hover`, `:showing` | app.css |
| MenuItem | base, hover, focused, disabled, showing (arrow), checked (check/radio) | `.menu-item`, `:focused`, `:hover`, `:disabled`, `:showing > .right-container > .arrow`, `.radio-menu-item:checked`, `.check-menu-item:checked` | app.css |
| ContextMenu | base | `.context-menu` | app.css |
| Menu separator | base | `.separator.menu-item`, `.menu-item.separator` | app.css |
| TextField | base, hover, focused, invalid, disabled, read-only | `.text-field`, `:hover`, `:focused`, `:invalid`, `:disabled`, `.text-input:readonly`, `.text-input .caret` | app.css |
| PasswordField | base, hover, focused, invalid, disabled | `.password-field` (grouped with TextField) | app.css |
| SearchField | base, focused, disabled | `.search-field` | app.css |
| Field subclasses | base, disabled (inherited) | `.task-input`, `.budget-field`, `.composer-input` | app.css (composer-input refined in workspace-chat.css) |
| TextArea | base, content, text, caret, hover, focused, invalid, disabled, read-only | `.text-area`, `> .content`, `.text`, `:readonly`, `:disabled .content` | app.css |
| ComboBox | base, hover, focused, invalid, disabled, showing, editable | `.combo-box`, `> .list-cell`, `.arrow-button`, `.arrow`, `:editable .text-field`, `:showing`, `:disabled .list-cell` | app.css (sized in workspace-chat/library/usage) |
| ComboBox popup | base | `.combo-box-popup > .list-view` | app.css |
| ChoiceBox | base, hover, focused, invalid, disabled, showing | `.choice-box` (grouped) | app.css |
| DatePicker | base, hover, focused, invalid, disabled, showing, editable | `.date-picker`, `:editable .text-field`, `> .arrow-button` | app.css |
| DatePicker popup | base, day hover/selected/disabled, today, week-day | `.date-picker-popup`, `.month-year-pane`, `.calendar-grid`, `.day-cell`, `.today`, `.week-day-cell` | app.css |
| Spinner | base, hover, focused, invalid, disabled, arrow-button hover | `.spinner`, `.increment-arrow-button`, `.decrement-arrow-button`, `.increment-arrow`, `.decrement-arrow` | app.css |
| Slider | track, thumb, thumb:hover, focused thumb, disabled track/thumb, axis | `.slider .track`, `.slider .thumb`, `:hover`, `:focused`, `:disabled`, `.axis` | app.css |
| CheckBox | base, hover, focused, selected, indeterminate, disabled, disabled:selected, disabled:indeterminate, focused:selected, focused:indeterminate | `.check-box`, `.box`, `.mark` + pseudo-classes | app.css |
| RadioButton | base, hover, focused, selected, disabled, disabled:selected, focused:selected | `.radio-button`, `.radio`, `.dot` + pseudo-classes | app.css |
| ListView | base, virtual-flow, empty, placeholder | `.list-view`, `.virtual-flow`, `.placeholder .label` | app.css |
| ListCell | base, filled:hover, filled:selected, empty, filled:focused | `.list-cell` + pseudo-classes | app.css |
| TreeView | base, virtual-flow | `.tree-view` | app.css |
| TreeCell | base, filled:hover, filled:selected, disclosure arrow, expanded | `.tree-cell`, `> .tree-disclosure-node > .arrow`, `:expanded` | app.css |
| TableView | base, virtual-flow, column-header-background, column-header, column-header:hover, sort-order, placeholder | `.table-view`, `.column-header-background`, `.column-header`, `.filler`, `.sort-order` | app.css |
| TableRow / TableCell | odd, empty, filled:hover, selected, focused, cell text | `.table-row-cell`, `:odd`, `:empty`, `:filled:hover`, `:selected`, `:focused`, `.table-cell` | app.css |
| TreeTableView | base, row odd/selected/hover/empty, cell | `.tree-table-view`, `.tree-table-row-cell`, `.tree-table-cell` | app.css |
| TabPane | header area, header background, tab hover/selected/focused/disabled, tab-label, close-button hover, content area | `.tab-pane > .tab-header-area`, `.tab`, `.tab-label`, `.tab-close-button` + pseudo-classes | app.css |
| SplitPane | base, divider, horizontal, vertical, divider:hover, focused | `.split-pane`, `> .split-pane-divider`, `:horizontal`, `:vertical`, `:focused` | app.css |
| ScrollPane | base, viewport, focused | `.scroll-pane`, `> .viewport`, `:focused` | app.css |
| ScrollBar | horizontal/vertical sizes, thumb, thumb:hover, thumb:pressed, track, corner, increment/decrement buttons and arrows | `.scroll-bar`, `.thumb`, `.track`, `.corner`, `.increment-button`, `.decrement-button`, `.increment-arrow`, `.decrement-arrow` | app.css |
| ToolBar | base, button/toggle/menu hover, toggle:selected | `.tool-bar`, `.tool-bar .button`, `.toggle-button:hover`, `.toggle-button:selected` | app.css |
| TitledPane | title, text, arrow, content, expanded, collapsed, focused | `.titled-pane > .title`, `.content`, `:expanded`, `:collapsed`, `:focused` | app.css (refined per workspace) |
| Accordion | base | `.accordion > .titled-pane` | app.css |
| Pagination | base, page-information, control-box, control buttons, toggle:selected | `.pagination`, `.page-information`, `.control-box`, `.toggle-button:selected` | app.css |
| ProgressBar | base, indeterminate | `.progress-bar > .track`, `> .bar`, `:indeterminate` | app.css |
| ProgressIndicator | base, percentage, indeterminate | `.progress-indicator`, `.percentage`, `:indeterminate .spinner` | app.css |
| Tooltip | base, label | `.tooltip`, `.tooltip .label` | app.css |
| DialogPane | base, header panel, header label, content, label, button bar, default/cancel (hover, focused), graphic icon | `.dialog-pane` + child selectors | app.css |
| Separator | horizontal, vertical | `.separator .line`, `.separator:vertical .line` | app.css |

### Control styles that exist but are never instantiated

Confirmed by searching the Java sources: `ProgressBar`, `ProgressIndicator`,
`Pagination`, `Accordion`, `DatePicker`, `Slider`, `Spinner`, `TreeView`,
`TreeTableView`, `SplitMenuButton`, `ChoiceBox`, `Hyperlink`, `RadioButton`
and `DialogPane` (dialogs use custom panes). The rules are dead weight today;
they are listed above because they are part of the styled surface.

---

## 2. Semantic tokens (`-t-*`)

Declared on `.root` in `app.css` (dark) and overridden in `light.css`. Every
token is declared exactly once in each sheet; the "consumers" column lists
stylesheets that reference it beyond the declaration (`light.css` is always
`1` = declaration only and is omitted).

| Token | Role | Dark | Light | Consumers |
| --- | --- | --- | --- | --- |
| `-t-canvas` | Window canvas | `#000000` | `#ffffff` | app.css (`.app-root`) |
| `-t-bg` | Workspace content background | `#000000` | `#f7f5f1` | app.css, workspace-chat.css |
| `-t-chrome` | Menu bar, top bar, sidebars, toolbars | `#171717` | `#ece9e3` | app.css, workspace-chat.css, workspace-integrations.css, workspace-settings.css, workspace-shell.css |
| `-t-panel` | Cards, tables, lists, popup surfaces | `#1a1a1a` | `#ffffff` | app.css, workspace-data.css, workspace-integrations.css, workspace-shell.css |
| `-t-surface` | Secondary surface, disabled fills | `#111111` | `#f5f5f5` | app.css, workspace-agents.css, workspace-chat.css, workspace-data.css, workspace-integrations.css, workspace-library.css, workspace-models.css, workspace-providers.css, workspace-shell.css |
| `-t-elevated` | Raised control and hover surface | `#1c1c1c` | `#ededed` | app.css, workspace-chat.css, workspace-library.css |
| `-t-input-bg` | Text fields and editable controls | `#0f0f0f` | `#ffffff` | app.css, workspace-chat.css, workspace-integrations.css |
| `-t-dialog` | Dialog window surface | `#000000` | `#ffffff` | app.css |
| `-t-hover` | Generic hover fill | `#262626` | `#e6e3dd` | app.css, workspace-integrations.css, workspace-settings.css |
| `-t-border` | Control and container borders | `#3a3a3a` | `#d0ccc4` | app.css, workspace-agents.css, workspace-chat.css, workspace-integrations.css, workspace-models.css, workspace-settings.css, workspace-shell.css, workspace-usage.css |
| `-t-separator` | Internal dividers, row lines | `#292929` | `#e2ded7` | app.css, every workspace sheet |
| `-t-text` | Primary text | `#f5f5f5` | `#1a1a1a` | app.css, workspace-chat.css, workspace-diagnostics.css, workspace-integrations.css, workspace-library.css, workspace-settings.css, workspace-shell.css |
| `-t-text-secondary` | Strong secondary text | `#c9c6c1` | `#3f3b35` | app.css, workspace-chat.css, workspace-diagnostics.css, workspace-integrations.css, workspace-settings.css |
| `-t-muted` | Metadata, hints, placeholders | `#a3a3a3` | `#686868` | app.css, workspace-chat.css, workspace-diagnostics.css, workspace-library.css, workspace-settings.css, workspace-shell.css, workspace-usage.css |
| `-t-disabled` | Disabled labels and icons | `#8a8782` | `#707070` | app.css |
| `-t-accent` | Brand gold | `#c2a066` | `#8c6a32` | app.css, workspace-chat.css, workspace-library.css, workspace-settings.css, workspace-shell.css |
| `-t-accent-hover` | Brand gold, hover | `#d8ba7d` | `#735426` | app.css |
| `-t-accent-strong` | Gold text on surfaces | `#d8ba7d` | `#735426` | app.css, workspace-chat.css, workspace-settings.css |
| `-t-accent-soft` | Selected / tinted background | `#2b2720` | `#f0e9db` | app.css, workspace-chat.css, workspace-integrations.css, workspace-library.css, workspace-models.css, workspace-settings.css, workspace-shell.css |
| `-t-strong-foreground` | Text and icons on accent fills | `#080808` | `#ffffff` | app.css, workspace-shell.css |
| `-t-selection-bg` | Text selection fill | `#3a3223` | `#8c6a32` | app.css |
| `-t-selection-fg` | Text selection foreground | `#f5f5f5` | `#ffffff` | app.css |
| `-t-focus` | Focus ring | `#c2a066` | `#8c6a32` | app.css, workspace-chat.css, workspace-settings.css, workspace-shell.css |
| `-t-error` | Error text and invalid border | `#d98a75` | `#993a2b` | app.css, workspace-chat.css, workspace-diagnostics.css, workspace-integrations.css |
| `-t-warning` | Warning text | `#d9b25e` | `#7a5410` | workspace-diagnostics.css only |
| `-t-success` | Success text | `#b9b47a` | `#5d5a1e` | app.css, workspace-diagnostics.css, workspace-integrations.css |
| `-t-action` | Alias: primary action fill | `#c2a066` | `#1a1a1a` | app.css |
| `-t-action-hover` | Alias: primary action hover | `#d8ba7d` | `#333333` | app.css |
| `-t-nav-selected` | Alias: selected navigation fill | `#c2a066` | `#1a1a1a` | app.css |
| `-t-library-selected` | Alias: Library selection fill | `#5c5c5c` | `#1a1a1a` | app.css |
| `-t-library-selected-foreground` | Alias: text on Library selection | `#f5f5f5` | `#ffffff` | app.css |
| `-t-message-user` | Alias: user message surface | `#1c1c1c` | `#f1f1f1` | app.css |
| `-t-approval-surface` | Alias: approval card surface | `#252525` | `#f4ecda` | app.css |
| `-t-row-alternate` | Alias: alternating table row | `#242424` | `#f1efeb` | app.css |
| `-t-positive` | Alias: positive tone | `#c8b07a` | `#6f612f` | **none** (declared only) |
| `-t-danger` | Alias: destructive tone | `#cc6a55` | `#8a3a2e` | app.css |
| `-t-shadow` | Alias: drop shadow color | `#00000055` | `#00000012` | app.css |
| `-t-overlay` | Palette overlay | `#00000099` | `#00000040` | app.css |
| `-t-hover-row` | Large-area row hover | `#6b6b64` | `#e6e3dd` | app.css |
| `-t-scrollbar-thumb` | Scrollbar thumb | `#6b6b6b` | `#b0aca4` | app.css |
| `-t-scrollbar-thumb-hover` | Scrollbar thumb hover | `#9a9a9a` | `#8a8782` | app.css |
| `-t-code-keyword` | Markdown keyword | `#e8a08a` | `#8a3a2e` | app.css |
| `-t-code-string` | Markdown string | `#c8c07a` | `#6b5a1e` | app.css |
| `-t-code-comment` | Markdown comment | `#a89f92` | `#6b6357` | app.css |
| `-t-code-number` | Markdown number | `#e0b07a` | `#7a4a1e` | app.css |

`light.css` also overrides the JavaFX base colors (`-fx-base`,
`-fx-background`, `-fx-accent`, `-fx-focus-color`, `-fx-selection-bar`,
`-fx-mark-color`, `-fx-hover-base`, `-fx-pressed-base`, …) so unstyled JavaFX
controls follow the theme.

---

## 3. Reusable style classes

Purpose is read from the rule; "used by" lists the Java classes that add the
class (from quoted-string search). A dash means no call site was found.

### Typography and text

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `page-title`, `workspace-title` | 22px/700 workspace title | app.css | `PageHeader` (`page-title`); `workspace-title` unused |
| `page-subtitle` | 12px muted subtitle | app.css | `PageHeader` |
| `card-title`, `section-heading` | 14px/600 section heading | app.css | `SectionCard`, `KeyboardGuide`, `ModelComparisonController`, `NotificationBell`; `section-heading` also `Ui`, `PermissionsSection`, `ProviderDetailController`, `LibraryEditor` |
| `text-body`, `body-text` | 13px body text | app.css | none |
| `text-table` | 12px table text | app.css | `ProviderAccountListController` |
| `text-menu` | 12px menu text | app.css | none |
| `text-metadata` | 11px muted metadata | app.css | `Ui`, `ProvidersView`, `ProviderAccountListController`, `KnowledgeTablePart` |
| `text-mono`, `monospace`, `md-inline-code`, `md-code-block` | Monospace code roles | app.css (`md-code-block` refined in workspace-chat.css) | `ModelDetailsPanel`, `ProviderDetailController`, `HarnessRunPanel`, `IntegrationDetailPane`, `McpDialogs`, `InlineTextBuilder`, `MarkdownRenderer` |
| `label-muted`, `card-hint`, `footer-hint`, `status-line`, `typing-dot`, `usage-label`, `composer-status` | 11px muted supporting text | app.css | `label-muted` in `AgentsView`, `ChatAttachments`, `ChatCore`, `ChatThread`, `ChatView`, `CommandPalette`, `EditView`, `IntegrationEntryCell`, `KeyboardGuide`, `KnowledgeTablePart`, `LibraryEditor`, `McpDetailRenderer`, `ModelsView`, `NotificationBell`, `ProviderAccountListController`, `ProviderDetailController`, `SettingsRows`, `TrustContent`, `Ui`; `footer-hint` in `DataView`, `DiagnosticsView`, `IntegrationsView`, `ProvidersView`; `typing-dot` in `ChatView`; `usage-label` and `composer-status` in `ChatSidebar` |
| `section-label` | 11px uppercase-style section caption | app.css | `ChatView`, `ChatPanels`, `McpDetailRenderer`, `SettingsNavigator` |
| `stat-value`, `stat-label` | Metric number / caption | app.css | `UsageView`, `DataView` |
| `status-success`, `status-error` | Semantic status text | app.css | `Ui`, `DiagnosticsView`, `IntegrationEntry`, `IntegrationEntryCell`, `LibraryEditor`, `McpDetailRenderer`, `McpDialogs`, `NotificationBell`, `ProviderAccountListController`, `ProvidersView`, `TrustContent`, `IntegrationDetailPane` |

### Buttons

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `primary-button` | Filled gold primary action | app.css | `ChatView`, `DataView`, `EditView`, `HarnessRunPanel`, `HarnessSettings`, `IntegrationsView`, `LibraryEditor`, `LibraryView`, `McpDialogs`, `ModelsView`, `PermissionsSection`, `ProvidersView`, `UpdateSettings` |
| `send-button` | Primary send action | app.css | `ChatView` |
| `ghost-button` | Transparent bordered secondary | app.css | `AgentsView`, `ChatPanels`, `ChatSidebar`, `ChatThread`, `ChatView`, `DataView`, `EditView`, `LibraryEditor`, `ModelComparisonController`, `UsageView` |
| `subtle-button` | Transparent secondary | app.css | `ChatPanels`, `DataView`, `DiagnosticsView`, `IntegrationsView`, `LibraryPageController`, `ModelsView`, `PermissionsSection`, `PluginActionPanel`, `ProvidersView`, `RetentionSettings`, `TokenizerSettings`, `UpdateSettings`, `UsageView` |
| `danger-button` | Destructive outline | app.css | `AgentsView`, `EditView`, `HarnessRunPanel`, `PermissionsSection`, `ProvidersView`, `RetentionSettings` |
| `stop-button` | Stop-streaming action | app.css (refined in workspace-chat.css) | `ChatView` |
| `nav-button` | Top navigation tab | app.css + workspace-shell.css | `MainShell` |
| `nav-more` | Overflow navigation trigger | app.css + workspace-shell.css | `MainShell`, `LibraryView` (as overflow in library header) |
| `icon-button` | Quiet icon control | workspace-shell.css | `NotificationBell` |
| `match-nav-button` | Small search-match navigation | workspace-chat.css | `ChatView` |

### Chips, badges, status

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `chip` | Soft gold pill | app.css (refined in chat/integrations) | `Ui`, `ChatThread`, `IntegrationEntryCell`, `IntegrationDetailPane`, `KeyboardGuide`, `NotificationBell`, `ProviderDetailController` |
| `badge` | Compact pill | app.css | `AgentsView`, `HarnessSection`, `LibrarySidebar` |
| `badge-experimental` | Muted badge variant | app.css | `HarnessSection` |
| `notification-badge` | Accent count bubble | workspace-shell.css | `NotificationBell` |
| `status-pill` | Edit-workspace status pill | app.css | `EditView` |

### Surfaces, layout and cards

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `app-root` | Window root on canvas | app.css | `MainShell` |
| `content-surface` | Workspace content background | app.css | `MainShell` |
| `page`, `page-inner`, `page-scroll` | Page container and scrolling | app.css | `AgentsView`, `DataView`, `DiagnosticsView`, `EditView`, `IntegrationsView`, `KeyboardGuide`, `ModelsView`, `ProvidersView`, `SettingsView`, `UsageView`; `page-scroll` also `ModelComparisonController`, `ModelInspectorController` |
| `page-header` | Page header spacing | app.css | `PageHeader` |
| `workspace-columns`, `workspace-column` | Column layout | app.css | `workspace-column` in `IntegrationsView`, `ProvidersView`; `workspace-columns` unused |
| `card`, `card-heading` | Bordered surface group | app.css (flattened in settings) | `SectionCard`, `KeyboardGuide`, `LibraryEditor`, `ChatThread` |
| `list-card` | Compact list surface | app.css (refined in integrations) | `HarnessSection` |
| `empty-state`, `empty-icon`, `empty-title` | Shared empty state | app.css (refined in chat) | `EmptyState` |

### Navigation, shell and palette

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `top-bar`, `nav-group`, `nav-cluster`, `command-bar` | Shell chrome layout | app.css + workspace-shell.css | `MainShell` |
| `palette-overlay`, `palette-panel`, `palette-field`, `palette-results`, `palette-result-title`, `palette-result-detail` | Command palette | app.css + workspace-shell.css | `CommandPalette` |
| `compact` | Compact top-bar state | app.css + workspace-shell.css | `MainShell` |
| `nav-selected` | Marks the overflow trigger active | workspace-shell.css | `MainShell` |

### Lists, tables and timeline

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `list-title`, `list-subtitle` | List row title / caption | app.css | `AgentsView`, `ChatPanels`, `HarnessSection`, `IntegrationDetailPane`, `IntegrationEntryCell`, `ModelDetailsPanel`, `ModelsTasks` |
| `timeline-row`, `timeline-time` | Timeline rows | app.css (row refined in agents) | `AgentsView`, `EditView` |
| `diff-changed`, `diff-same` | Diff emphasis | app.css (refined in models) | `ModelComparisonController`, `ModelDetailsPanel` |

### Chat workspace

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `chat-sidebar`, `chat-filter-row`, `chat-tag-filter`, `chat-header`, `chat-title`, `chat-header-button` | Sidebar and header chrome | app.css + workspace-chat.css | `ChatView`, `ChatSidebar` |
| `thread-scroll`, `thread`, `message-card`, `message-user`, `message-assistant`, `message-tool`, `message-role`, `message-text` | Thread and message rows | app.css + workspace-chat.css | `ChatThread`, `ChatCore` |
| `message-actions`, `message-details-toggle`, `message-metadata`, `message-metadata-row`, `streaming-card` | Message footer and streaming state | workspace-chat.css | `ChatThread` |
| `conversation-list`, `conversation-row`, `conversation-row-content`, `conversation-title`, `conversation-title-row`, `conversation-meta`, `conversation-unread-dot`, `conversation-flag`, `conversation-flag-pinned`, `conversation-flag-archived` | Conversation list rows | app.css + workspace-chat.css | `ChatSidebar` |
| `load-more-button`, `load-earlier`, `load-earlier-row` | Paging controls | workspace-chat.css | `ChatSidebar`, `ChatThread` |
| `thread-search-bar`, `thread-search-hit` | Thread search | workspace-chat.css | `ChatThread` |
| `composer`, `composer-wrapper`, `composer-input`, `composer-bar`, `composer-primary`, `composer-toolbar`, `composer-select`, `composer-option-button`, `composer-icon-button`, `composer-streaming` | Composer composition | app.css + workspace-chat.css | `ChatView`, `ChatPanels`, `ChatShortcuts` |
| `composer-attachments`, `composer-attachment`, `composer-attachment-name`, `composer-attachment-remove` | Attachment chips | workspace-chat.css | `ChatAttachments` |
| `context-panel`, `instruction-panel`, `instruction-actions`, `chat-field-label` | Context / instruction panels | workspace-chat.css | `ChatPanels` |
| `empty-actions`, `empty-action` | Empty-state quick actions | workspace-chat.css | `ChatThread` |
| `workspace-tool-toggle` | Composer tool checkbox | app.css | `ChatShortcuts` |

### Edit workspace (no dedicated stylesheet)

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `workspace-bar` | Task/options bar | app.css | `EditView` |
| `approval-card` | Tool approval card | app.css | `EditView` |
| `timeline` | Timeline container | app.css | `EditView` |

### Library workspace

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `library-root`, `library-columns` | Workspace root and columns | app.css (root refined) | `LibraryView` |
| `library-sidebar`, `library-sidebar-scroll`, `library-sidebar-inner`, `library-nav-item`, `library-home`, `active` | Sidebar navigation | app.css | `LibrarySidebar` (`active` also `PlanStep`) |
| `library-tab` | Items / conversations tab | app.css | `LibraryView` |
| `library-header` | Compact header row | app.css (refined) | `LibraryView` |
| `library-search-control`, `library-search-input`, `library-search-shortcut` | Search box | app.css | `LibraryView` |
| `library-filter-choice`, `library-narrow-filter`, `library-sort-choice` | Filter and sort controls | app.css | `LibrarySidebar`, `LibraryView` |
| `library-form`, `library-form-card`, `library-field-label`, `library-rail-card` | Editor form / inspector | app.css (form/flat refined) | `LibraryEditor` |
| `library-results`, `library-status` | Results area and status line | app.css | `LibraryView` |
| `library-statistics`, `library-stat`, `library-stat-value`, `library-stat-label`, `library-stat-separator` | Statistics row | app.css (refined) | `LibraryPageController`; `library-stat-separator` unused |
| `library-tag`, `library-source-tag`, `library-tag-overflow` | Tags | app.css | `library-tag` in `LibraryDialogs`; the other two unused |
| `library-favorite-button`, `library-row-action` | Row actions | app.css | `library-favorite-button` in `KnowledgeTablePart`; `library-row-action` unused |
| `library-title-label`, `library-action-row`, `library-branch-art`, `library-mountain-art` | Decorative / label helpers | app.css | none |

### Settings workspace

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `settings-layout`, `settings-nav`, `settings-category-list`, `settings-content-scroll`, `settings-content` | Two-pane layout | workspace-settings.css | `SettingsView`, `SettingsNavigator` |
| `settings-search-row`, `settings-search` | Search row | workspace-settings.css | `SettingsNavigator` |
| `settings-group`, `settings-group-title`, `settings-group-hint`, `settings-rows` | Group containers | workspace-settings.css | `SettingsGroup` |
| `settings-row`, `settings-row-text`, `settings-row-label`, `settings-row-description`, `settings-row-field`, `settings-row-toggle`, `settings-inline-actions`, `settings-note`, `settings-path`, `settings-retention-age` | Preference rows | workspace-settings.css | `SettingsRows`, `SettingsView` |
| `permissions-section`, `permission-hint`, `permission-header`, `permission-table`, `audit-table`, `permission-form`, `permission-form-cell`, `permission-form-actions`, `field-caption` | Permissions and audit tables | workspace-settings.css | `PermissionsSection` |

### Diagnostics metrics

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `diagnostics-section`, `metrics-groups`, `metric-group`, `metric-group-title`, `metric-caption`, `metric-value` | Health metric layout | workspace-diagnostics.css | `DiagnosticsView` |
| `metric-ok`, `metric-warn`, `metric-error` | Metric tones | workspace-diagnostics.css | `DiagnosticsView` |

### Markdown

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `md-heading-1` … `md-heading-6`, `md-paragraph`, `md-list`, `md-quote`, `md-bold`, `md-italic`, `md-link`, `md-text`, `md-expand`, `md-expand-row`, `md-expanded`, `md-rule` | Rendered markdown blocks | app.css | `MarkdownRenderer`, `InlineTextBuilder` |
| `md-code-keyword`, `md-code-string`, `md-code-comment`, `md-code-number`, `md-code-lang` | Code block highlighting | app.css (lang refined in chat) | `MarkdownRenderer` |

### Icons and focus

| Class | Purpose | Owning sheet | Used by |
| --- | --- | --- | --- |
| `icon`, `icon-stroke`, `icon-fill` | Drawn icon parts | app.css (refined in shell/library) | `AppIcons`, `SvgIconParser`, `NotificationBell` |
| `focus-border`, `focus-visible` | Focus ring reservation and visible state | app.css | `FocusSupport`, `FocusVisibilityListener`, `ChatThread` |

---

## 4. Workspace stylesheets

All 11 sheets are loaded into **every** scene by `ThemeManager.applyStylesheets`
(`WORKSPACE_STYLES`), so "owner" is the workspace a sheet was written for, not a
runtime scope. Only sheets that scope by node id are actually isolated.

| File | Owner workspace | Views | Classes it adds (not in app.css) | Shared classes it refines |
| --- | --- | --- | --- | --- |
| `workspace-shell.css` | Main shell | `MainShell`, `NotificationBell`, `CommandPalette` | `command-bar`, `icon-button`, `nav-cluster`, `nav-selected`, `notification-badge`, `palette-field`, `palette-result-title`, `palette-result-detail`, `palette-results` | `app-menu-bar`, `top-bar`, `compact`, `nav-button`, `nav-more`, `palette-panel`, `icon-stroke`, `icon-fill`, `label` |
| `workspace-chat.css` | Chat | `ChatView`, `ChatThread`, `ChatSidebar`, `ChatPanels`, `ChatAttachments`, `ChatShortcuts` | 40 classes (sidebar, conversation row, composer, message actions, panels, empty actions, see section 3) | `chat-header`, `chat-title`, `chip`, `combo-box`, `message-card`, `message-user`, `message-assistant`, `message-role`, `message-text`, `conversation-list`, `conversation-row`, `composer`, `composer-input`, `composer-bar`, `thread`, `empty-state`, `md-code-block`, `md-code-lang`, `md-inline-code`, `button`, `primary-button`, `send-button`, `stop-button`, `text-field`, `section-label`, `accent` tokens |
| `workspace-library.css` | Library | `LibraryView`, `LibrarySidebar`, `LibraryEditor`, `LibraryPageController` | none (refinement only) | `library-*` family, `titled-pane`, `table-view`, `column-header`, `table-row-cell`, `table-cell`, `badge`, `icon-stroke` |
| `workspace-providers.css` | Providers | `ProvidersView` | none (id-scoped layout) | `list-cell` under `#providers-account-list`, `titled-pane` under `#providers-inspector` |
| `workspace-integrations.css` | Integrations | `IntegrationsView`, `IntegrationDetailPane`, `HarnessSection`, `HarnessRunPanel` | none (all rules under `#ids`) | `tool-bar`, `menu-button`, `list-view`, `list-cell`, `chip`, `list-card`, `section-heading`, `monospace`, `status-error`, `status-success` |
| `workspace-settings.css` | Settings | `SettingsView`, `SettingsNavigator`, `SettingsGroup`, `SettingsRows`, `PermissionsSection` | 30 classes (settings layout/rows, permissions, see section 3) | `card`, `shortcut-row`, `section-label`, `list-cell`, `viewport` |
| `workspace-data.css` | Data | `DataView` | none | `table-row-cell` (`#data-history`), `column-header-background`, `stat-label`, `stat-value` |
| `workspace-diagnostics.css` | Diagnostics | `DiagnosticsView` | 9 metric classes | `table-view`, `list-view` |
| `workspace-models.css` | Models | `ModelsView`, `ModelComparisonController`, `ModelDetailsPanel` | none (id-scoped layout) | `split-pane-divider`, `tab-content-area`, `titled-pane`, `diff-changed`, `table-view` |
| `workspace-usage.css` | Usage | `UsageView` | none | `combo-box`, `stat-value`, `stat-label`, `table-view`, `titled-pane`, `label` |
| `workspace-agents.css` | Agents | `AgentsView` | none | `split-pane-divider`, `table-view`, `list-view`, `timeline-row` |

The Edit workspace has no workspace stylesheet; it relies on `app.css` only.

---

## 5. Known gaps and duplicates

### Duplicates (same class defined in more than one sheet)

Because all sheets load together, the later sheet wins globally, not just in its
workspace.

| Class | Sheets | Effect |
| --- | --- | --- |
| `palette-panel` | app.css (radius 8, padding 12) and workspace-shell.css (radius 6, padding 14) | Shell values win everywhere |
| `top-bar` | app.css (padding `4 16`) and workspace-shell.css (padding `0 10`) | Shell values win |
| `nav-button`, `nav-more`, `compact` | app.css (min-height 32) and workspace-shell.css (min-height 42) | Shell values win |
| `message-card`, `message-user`, `message-assistant`, `message-role`, `message-text`, `thread`, `chat-header`, `chat-title` | app.css and workspace-chat.css | Chat sheet redefines the shared rules globally |
| `empty-state` | app.css (padding 36/38) and workspace-chat.css (padding 48) | Chat padding applies to every empty state |
| `composer`, `composer-input`, `composer-bar`, `conversation-list`, `conversation-row` | app.css and workspace-chat.css | Chat sheet redefines globally |
| `md-code-lang` | app.css (11px) and workspace-chat.css (10px) | 10px wins everywhere |
| `md-code-block`, `md-inline-code` | app.css and workspace-chat.css | Code-block surface/fill from chat sheet |
| `chip` | app.css, workspace-chat.css (`chat-header .chip`), workspace-integrations.css (`#integrations-workspace .chip`) | Integration/chat rules are scoped to parent selectors |
| `library-*` family | app.css and workspace-library.css | Library refinement is scoped under `.library-root` / `.library-sidebar` |
| `stat-value`, `stat-label` | app.css and workspace-usage.css / workspace-data.css | Scoped by id |

### Gaps

- **Unstyled class added at runtime:** `ThemeManager` adds `theme-mode-toggle`
  to theme checkboxes, but no stylesheet defines `.theme-mode-toggle`.
- **Dead style classes (no call site):** `library-action-row`,
  `library-branch-art`, `library-form-card`, `library-home`,
  `library-mountain-art`, `library-row-action`, `library-source-tag`,
  `library-stat-separator`, `library-tag-overflow`, `library-title-label`,
  `workspace-columns`, `workspace-title`, `text-body`, `body-text`, `text-menu`.
- **Unused token:** `-t-positive` is declared in both themes and referenced
  nowhere.
- **Barely used token:** `-t-warning` is used only in `workspace-diagnostics.css`.
- **Styled but never instantiated controls:** `ProgressBar`, `ProgressIndicator`,
  `Pagination`, `Accordion`, `DatePicker`, `Slider`, `Spinner`, `TreeView`,
  `TreeTableView`, `SplitMenuButton`, `ChoiceBox`, `Hyperlink`, `RadioButton`,
  `DialogPane`.
- **Focus indicator removed in Library:** `workspace-library.css` sets
  `.library-root .table-row-cell:focused { -fx-border-color: transparent; -fx-border-width: 0; }`,
  which suppresses the shared focus outline on Library table rows.
- **Nominal workspace scoping:** only `workspace-integrations.css`,
  `workspace-usage.css`, `workspace-models.css`, `workspace-providers.css`,
  `workspace-data.css`, `workspace-diagnostics.css` (partly) and
  `workspace-agents.css` scope rules by node id. The class-scoped refinements in
  `workspace-chat.css` and `workspace-library.css` apply to every workspace.

### Unconfirmed

- Whether every `.conversation-row` / `.library-nav-item` active state is
  reached at runtime depends on view logic that was not executed; the selectors
  and call sites exist, but runtime state coverage was not verified here.
- The screenshot harness (`scripts/screenshots/capture.ps1`) claims 27 captured
  states; it was not run for this inventory.
