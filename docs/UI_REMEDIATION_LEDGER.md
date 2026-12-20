# UI Remediation Ledger

Inventory of every user-facing interface in the Tetherolide JavaFX client, so the
redesign can be tracked item by item.

**Scope inspected**

- `src/main/java/com/tetherolide/ui/**` — 91 Java files, 22,111 lines
- `src/main/java/com/tetherolide/TetherolideApp.java` (208 lines)
- `src/main/java/com/tetherolide/ui/shell/MainShell.java` (843 lines)
- `src/main/resources/styles/app.css` (1,012 lines) and `light.css` (35 lines)
- Inline styling, FXML (none exist), custom controls/cells, dialogs, responsive
  listeners, accessibility metadata and keyboard handlers

**Status legend**

- **Status** is `Pending` for every row: no remediation has started.
- **Verification evidence** is `Pending` until the redesign has been checked in
  both themes, at compact and wide widths, and with keyboard-only navigation.

---

## Inventory summary

| Measure | Count | Detail |
|---|---|---|
| UI Java files / lines | 91 / 22,111 | `src/main/java/com/tetherolide/ui` |
| FXML files | 0 | Confirmed: only the two CSS files exist under `src/main/resources/styles` |
| Stylesheets | 2 | `app.css` 1,012 lines; `light.css` 35 lines (token overrides only) |
| CSS rule blocks | 221 | `{` blocks in `app.css` |
| Custom `-t-` design tokens | 24 | Defined once in dark `:root` and re-mapped in `light.css` |
| Extra hex literals in `app.css` | 32 | Beyond the token block |
| `-fx-font-size` declarations | 50 | Values 9, 10, 11, 12, 13, 14, 15, 16, 17, 19, 20, 22, 25 px |
| Radius declarations | 2 | One global `*` rule sets 10px on every node (`app.css:40-45`) |
| Inline `setStyle(...)` calls | 5 | `CommandPalette.java:118, 125, 450, 451`; `MarkdownRenderer.java:327` |
| Hardcoded colors in Java | 7 | `AppBrand.java:24, 26, 29`; `MarkdownRenderer.java:335, 338, 341, 344` |
| `getStyleClass().add(...)` call sites | 308 | 130 distinct class names used from Java |
| `SectionCard` instances | 53 | Settings 8, Usage 7, Data 7, Integrations 6, Models 5, Edit 5, Diagnostics 5, Providers 4, Library 3, Agents 3 |
| Direct `"card"` style additions | 4 | Plus 3 tile cards, message cards and `list-card` rows |
| Dialog / alert sites | 36 | 15 `Alert`, 8 `Dialog`, 9 `TextInputDialog`, 3 `ChoiceDialog`, 1 secondary `Stage` |
| File/Directory choosers | 24 | 18 `FileChooser`, 6 `DirectoryChooser` |
| Fixed size calls (`setPref/Min/MaxWidth/Height`) | 105 | Hardcoded pixel layout throughout |
| `setAccessibleText/Role/Help` calls | 112 | Accessibility metadata is present but uneven |
| `FocusSupport.install(...)` calls | 68 | Accessible name + focus-border helper |
| Width / responsive listeners | 8 views | Plus 5 different breakpoint schemes |

**Control types used** (direct constructor calls): Label 117, TextField 52,
MenuItem 37, Button 35, ComboBox 24, TextArea 15, ScrollPane 12, Tooltip 12,
ListView 11, CheckBox 6, MenuButton 5, ContextMenu 4, ToggleButton 3, TextFlow 3,
PasswordField 2, TableView 2, SplitPane 2, MenuBar 1, Separator 1. No FXML, no
Spinner, Slider, ProgressBar, TabPane, DatePicker, TreeView or WebView.

---

## Shell and navigation

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Application window and scene | `TetherolideApp.java` | Fixed 1360x820 opening scene (`:72`); minimum 640x460 (`:78-79`); no startup size/position persistence; one scene for the whole app. | Restore last window size/position with sane bounds; define a responsive target range instead of a single fixed size. | Pending | Pending |
| Top navigation bar | `MainShell.java:230-262`, `app.css:51-124` | 6 primary `ToggleButton`s + "More" + bell crammed in a 48px bar; compact mode drops to 11px text and 5px gaps (`app.css:92-96`) but still shows every item; `navigationViewport` is a horizontal `ScrollPane` inside a bar (`:245-252`). | Collapse to an overflow pattern with a stable selected-state indicator; move secondary routes into a labelled menu; stop shrinking type below 12px. | Pending | Pending |
| Workspace switcher ("More" menu) | `MainShell.java:78-80, 264-276, 120-137` | Five workspaces (Agents, Models, Usage, Data, Diagnostics) are hidden in a `MenuButton`; when one is active the button only gets `.nav-selected`, its label stays "More" (`:126-136`), so the user cannot tell where they are. | Show the active secondary workspace name/icon in the trigger, or promote them into a two-level nav with a clear location indicator. | Pending | Pending |
| Application menu bar | `MainShell.java:171-200`, `app.css:61-74` | File/View/Help duplicate navigation and shortcuts; on macOS it becomes the system menu (`:193`) while the in-window nav stays, producing two navigation surfaces. | Keep one navigation model; on macOS hide the duplicate in-window affordances or make the menus the single source. | Pending | Pending |
| Notification bell and popup | `NotificationBell.java`, `app.css:721-725` | Popup is a `ContextMenu` with fixed 320px width (`:37, :95`) and no max height or scroll; severity is styled by reusing `status-error` / `status-success` / `chip` / `label-muted` (`:138-149`), so "Warning" looks like a chip and "Info" like muted text; opening marks everything read (`:174-180`). | Dedicated popover with scroll, consistent severity tokens, per-item read state and an empty state. | Pending | Pending |
| Command palette | `CommandPalette.java` | Inline styles override the stylesheet (`:118, :125-126`); panel radius is 8px while the documented system is 10px (`app.css:40-45`, `UI_GUIDE.md:12`); overlay duplicates `.palette-overlay`; 640px panel and 340px results are fixed (`:39, :139`); result cell uses inline bold/11px (`:450-451`). | Move all styling into `app.css`; use the shared radius and type tokens; size the panel relative to the window; add an empty/no-result state. | Pending | Pending |
| Workspace transitions | `MainShell.java:215-228` | 180ms fade + 6px slide runs on every workspace switch and new chat; honors `ui.reducedMotion` but reads it asynchronously so the first transitions can still animate. | Keep the reduced-motion path, resolve the preference before first paint, and animate only on meaningful navigation. | Pending | Pending |
| Startup passphrase dialog | `TetherolideApp.java:103-136` | Plain `Dialog` with a `VBox`, unstyled labels, default buttons; no inline validation, no "show passphrase" toggle, no status for a wrong passphrase. | Style it as a first-class surface, add reveal toggle and clear error feedback for a failed unlock. | Pending | Pending |
| Startup error alert | `TetherolideApp.java:138-145` | Raw exception message as content (`:143`); unthemed light mode (only `ThemeManager.install(alert)` without the `AppState` overload). | Human-readable error with a copyable detail block and a consistent themed alert. | Pending | Pending |
| About / keyboard shortcuts / update / confirm alerts | `MainShell.java:523-549` | `showInfo`/`showError`/`confirm` are generic `Alert`s with `headerText=null`; shortcuts are a plain newline string (`:585-591`); the update check reports through notifications only. | Dedicated About and Shortcuts surfaces (a searchable shortcut sheet), and confirmations that name the consequence instead of a generic OK/Cancel pair. | Pending | Pending |

---

## Chat workspace

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Chat workspace frame | `ChatView.java:231-308`, `app.css:530-615` | `SplitPane` with sidebar + center; sidebar width 270 and composer 960 are defined in Java (`ChatCore.java:120-122`) *and* in CSS (`.composer` max-width 960, `.thread` 900) — two sources of truth; thread/composer/search panels inserted in one `VBox` (`ChatView.java:274-275`). | Single layout source, with CSS tokens for widths; keep the composer anchored and the thread scroll independent. | Pending | Pending |
| Conversation sidebar | `ChatSidebar.java:116-147, 246-265`, `ChatView.java:246-265` | Six stacked controls plus "New chat" and the list in a 270px column (`ChatView.java:247-264`); two filter `ComboBox`es, a tag field and a search field with no grouping; fixed 10px gaps. | Group search/filters into one collapsible filter row; show the active filter set as removable chips; keep "New chat" pinned. | Pending | Pending |
| Conversation list cell | `ChatSidebar.java:607-652` | Unread/pinned/archived are concatenated into one `chip` string (`:634-646`); no date, message count, or active-conversation emphasis beyond list selection; no context menu in the cell itself. | Structured two-line row (title + metadata), separate status indicators, inline actions on hover/focus. | Pending | Pending |
| Chat header | `ChatView.java:281-294`, `app.css:531-542` | Title + 2 chips + 4 buttons (`conversations`, `context`, `instructions`, `more`) in one `HBox`; chips compete with buttons for space; model/account are chips but not interactive. | Make account/model selectors real controls, collapse Context/Instructions into an overflow, keep the title truncating. | Pending | Pending |
| Thread search bar | `ChatThread.java:130-142` | Always-visible `TextField` + Previous/Next + match count above the thread; no close affordance and no search highlighting summary. | Collapsible find bar (Ctrl/Cmd+F), match highlight, count and close button. | Pending | Pending |
| Context panel | `ChatPanels.java:116-195` | Toggled `VBox` with padding set in Java (`:123`), rows built as `Label`s with `list-subtitle` style, totals in one dense line (`:185-191`). | Compact token breakdown with aligned numbers and a clear empty state. | Pending | Pending |
| System instruction panel | `ChatPanels.java:120-143, 225-278` | `TextArea` capped at 120px (`:131`), label not styled as a field label (`:139-141`), Save button + status in one row; secret-looking content is rejected with a status line. | Field label, character counter, clearer validation, and a save state that does not crowd the editor. | Pending | Pending |
| Message thread and message cards | `ChatThread.java:116-188, 269-294, 370-420` | Every message is a `card` + `message-card` (`:177`) inside an `HBox`; user cards are fixed 620px (`:275`); role label is repeated in every card; attachment and metadata rows are appended into the card; a "More" button is added to every message (`:214-221`). | Lighter message surface hierarchy (flat thread, subtle card only where needed), compact role/metadata, actions revealed on hover/focus. | Pending | Pending |
| Streaming bubble | `ChatThread.java:381-399` | Deltas append `Text` nodes into a `TextFlow` inside another card; card is focusable but has no cancel affordance of its own. | Keep the performant append, add inline stop, and unify with the final message rendering. | Pending | Pending |
| Message actions | `ChatThread.java:206-222`, `ChatActions.java:213-239` | Right-click context menu plus a visible "More" ghost button; edit uses a single-line `TextInputDialog` for multi-line message text (`ChatActions.java:232`). | One menu, multi-line editor dialog for edits, keyboard shortcut, and consistent destructive styling. | Pending | Pending |
| Attachment chips and previews | `ChatThread.java:224-267, 315-351`, `ChatAttachments.java:195-218` | Chips are `Button`s styled as `chip`; media preview is a label + toggle; image preview `Dialog` has no owner (`ChatAttachments.java:211-216`); preview max 480px. | Consistent attachment row with file type, size and remove; preview dialog owned, sized and accessible. | Pending | Pending |
| Composer and composer bar | `ChatPanels.java:537-573`, `app.css:609-624` | 15 children in one `HBox`: 4 `ComboBox`es, 4 preset/template buttons, tools checkbox, attach, streaming label, usage label, stop and send (`:542-572`); preset/template controls are hidden below 900px (`ChatSidebar.java:526+`) but the checkbox/labels remain. | Two tiers: prompt editor with attach/send/stop, and a compact options row (account, model, tools, presets) that overflows into a menu. | Pending | Pending |
| Tool approval alert | `ChatApprovalHandler.java:114-153` | Modal `Alert` with a long detail string, Allow/Deny custom buttons; dismissed from another thread via `Platform.runLater` (`:146-152`); 120s wait semantics live in Edit, not here. | Non-blocking approval surface with structured request details, clear once/always/deny choices and a visible countdown. | Pending | Pending |
| Model comparison window | `ChatActions.java:122-136` | Opens a second `ModelsView` in a 1040x760 modal `Stage`, duplicating the Models workspace wholesale. | A focused comparison surface (or reuse the Models view with a preset context) instead of a full duplicate window. | Pending | Pending |
| Chat menus and dialogs | `ChatView.java:202-229`, `ChatActions.java:162, 232, 315, 375, 420, 469` | One "More" `MenuButton` holds 13 items (`ChatView.java:203-215`) mixing regenerate, pin/archive, collections, compare and four export/import entries; multiple `TextInputDialog`/`ChoiceDialog` flows for tags, collections and presets. | Split into contextual menus (conversation, message, export) and use purpose-built dialogs for tags/collections. | Pending | Pending |

---

## Edit workspace

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Edit workbench page | `EditView.java:154-187` | Uses only the `page` class with 20px padding (`:157`) while other workspaces use `page-inner` with 24-30px; header card + split work area; both columns are card stacks. | Adopt the shared page frame; make the split the primary surface and demote configuration to a toolbar/sidebar. | Pending | Pending |
| Project bar | `EditView.java:192-204` | Project `ComboBox` + New / From workspace / Rename / Delete in one row; delete is `danger-button` next to neutral actions; project names come from `TextInputDialog` (`:378-391`). | Project selector with a single overflow menu for CRUD; destructive action separated and confirmed. | Pending | Pending |
| Workspace bar | `EditView.java:206-215`, `app.css:646-650` | Path `TextField` + folder icon button in a `workspace-bar` card-like strip; path editable directly. | Read-only display with a change action, or validate inline; keep the strip visually flat. | Pending | Pending |
| Run controls and status | `EditView.java:217-234` | Model `ComboBox` + spacer + Run + Cancel; status is a `status-pill` (`:122`) unlike the shared status line elsewhere; selection summary and "Status" labels duplicate state. | One run control cluster with a single status surface; Cancel only while running. | Pending | Pending |
| Task and budget card | `EditView.java:239-259` | `TextArea` grows, then three budget fields each capped at 120px (`:254`); validation errors go to a separate status label. | Inline per-field validation, clearer units, and budget presets. | Pending | Pending |
| Permissions (approval) card | `EditView.java:268-279, 490-505` | `approval-card` class is toggled on the same `SectionCard`; Allow/Deny visible even when nothing is pending; pending tool text and buttons share one stack. | Show the card only when pending; render the proposed operation as a reviewable block with once/always/deny. | Pending | Pending |
| Event timeline | `EditView.java:281-286, 650-692`, `app.css:659-666` | `ListView` of custom `TimelineRow`s; each row is a `VBox` + time label + `chip` type + wrapped message; capped at 500 events; no filtering or severity styling. | Filterable, severity-colored timeline with structured event rows and auto-follow. | Pending | Pending |
| Summary card | `EditView.java:288-294, 750-768` | Both `summaryOutput` and the `EmptyState` placeholder are always children; visibility is toggled later; output is one unbounded `Label`. | Show either the empty state or the result, with scrollable output and copy. | Pending | Pending |
| Project name and delete dialogs | `ProjectWorkbench.java:74-135`, `EditView.java:378-391` | `TextInputDialog` for names; confirmation `Alert` for delete. Both themed. | Fine functionally; align copy and button order with the rest of the app. | Pending | Pending |

---

## Agents workspace

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Agents page | `AgentsView.java:72-99` | `VBox(18)` + `page-inner` + maxWidth 1100 + `Insets(24)` (`:82-85`) duplicating CSS metrics; three stacked `SectionCard`s plus status; no responsive behavior. | Shared page frame, responsive cards, and a primary/secondary split (runs first, recovery secondary). | Pending | Pending |
| Overview card | `AgentsView.java:73-75` | Two `chip`s ("Active runs", "Persisted runs") as the whole overview; no empty state. | Compact stat row with values, not just chips. | Pending | Pending |
| Agent runs list and cell | `AgentsView.java:76-80, 388-420` | `ListView` inside a card; cell = badge + title + run UUID; no timestamps, state color, or actions; empty state replaces the list (`:128-132`). | Two-line row with state color, time, model, and inline actions; keep the empty state inside the list. | Pending | Pending |
| Startup recovery card | `AgentsView.java:78-80, 137-146` | Plain muted labels per notice; no action per notice. | Per-notice row with "open run" / "dismiss". | Pending | Pending |
| Status line | `AgentsView.java:51, 92` | Shared `Ui.status` at the bottom of the page, far from the buttons that change it. | Put status next to the action it describes, or use a toast. | Pending | Pending |

---

## Models workspace

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Models page | `ModelsView.java:229-268` | Five `SectionCard`s stacked vertically (catalog, manual, details, compare, results) with maxWidth 1100 + `Insets(24)`; everything is one long scroll. | Tabbed or split layout: catalog + details side by side, comparison as a dedicated mode. | Pending | Pending |
| Catalog filter row | `ModelsView.java:230-233` | `TextField` + 4 `subtle-button`s in a `StackRow`; filter grows, buttons do not collapse into a menu. | Search-first row with an overflow menu for catalog actions. | Pending | Pending |
| Model catalog list and cell | `ModelsView.java:80-81, 875-899` | `ListView` of models; cell = display name + "provider / id"; no capability badges, no empty state, no grouping despite the copy saying "Grouped by provider account" (`:236`). | Grouped list with capability indicators and an empty state that points to Providers. | Pending | Pending |
| Manual model entry | `ModelsView.java:237-238, 287-293` | Account + id + display name + Add in one row; validation text below. | Progressive disclosure (a "can't find your model?" expander) instead of a permanent card. | Pending | Pending |
| Model details panel | `ModelDetailsPanel.java` | ~26 key/value rows appended flat into a `VBox` (`:41-95`), no grouping, separators or grid; comparison differences are plain labels (`:128-168`). | Grouped definition list (identity, pricing, capabilities, health) with aligned values and a capability matrix. | Pending | Pending |
| Live comparison form | `ModelsView.java:241-243, 270-285` | Two account/model pairs + prompt + preset row + five action buttons in nested `VBox`/`StackRow`s; no guidance on empty selections. | Step-based comparison setup with clear empty states and a single primary action. | Pending | Pending |
| Comparison results and diff | `ModelsView.java:244-246, 694-787` | Metric rows built from `stat-value`/`stat-label`; diff rows are two wrapped labels with `~ ` prefix (`:781-786`); capped at 200 rows. | Side-by-side metric table and a real diff presentation (line-level, aligned, collapsible). | Pending | Pending |
| Stored comparisons | `ModelsView.java:244-246` | `storedArea` inside the results card; stored rows capped at 5 (`:73`); no per-entry actions in the layout read. | A history list with open/export/delete. | Pending | Pending |

---

## Library workspace

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Library workspace frame | `LibraryView.java:163-193` | `BorderPane` + `HBox` columns + `StackPane` header composition; root padding set in Java (`:181`) and again by the width listener (`LibraryChrome.java:119`); right rail fixed 280-310px (`:521-523`). | One responsive frame with a documented rail width and a single padding source. | Pending | Pending |
| Library header | `LibraryView.java:379-396` | `StackPane` overlays a decorative branch image on the `PageHeader` (`:383-395`), hidden below 1100px by the listener; `PageHeader` padding is overridden in Java (`:382`). | Remove decorative art or integrate it deliberately; don't overlay interactive header content. | Pending | Pending |
| Library sidebar | `LibrarySidebar.java:148-199`, `app.css:838-891` | Fixed 168/188px widths (`:167-168, 175-176, 183-184`); navigation is a stack of `Button`s whose `active` class is managed by hand (`:201-225`); tags/collections rebuilt by clearing children; decorative mountain image at the bottom (`:155-181`). | `ToggleButton`/list-based navigation with a proper selection model, collapsible sections, and no decorative filler. | Pending | Pending |
| Library toolbar | `LibraryView.java:398-432` | Filter `MenuButton`, two `ToggleButton` tabs, Bulk `MenuButton`, spacer, search control, Add button; many `setMinWidth` calls (`:408-426`); the search control duplicates the sidebar search concept. | One search field, segmented Items/Conversations, and an overflow for bulk actions. | Pending | Pending |
| Knowledge form | `LibraryView.java:448-492`, `app.css:942-961` | Four-column `GridPane` with fixed 62px label columns and 320/250px value columns (`:452-465`); content area 126px; save/clear right-aligned. | Two-column responsive form, auto-growing editor, and explicit mode (create vs edit). | Pending | Pending |
| Knowledge table and cells | `KnowledgeTablePart.java:108-167, 280-460` | Column widths fixed in Java (`:108-167`); cells build buttons and menus per row; favorite/actions are icon `Button`s; row menu recreated per open. | Keep the table, but move shared row actions into one context menu and define column resize policy. | Pending | Pending |
| Conversation table | `ConversationTablePart.java:71-90` | Fixed result column 560px (`:79`), role 90, date 120; Enter opens the hit. | Let result column flex; add date grouping and snippet highlighting. | Pending | Pending |
| Right rail (quick actions, stats) | `LibraryView.java:501-552` | Two `SectionCard`s in a fixed rail; actions are full-width `Button`s styled as rows; stats use `Line` separators and 17px values (`app.css:979-983`). | Collapse to a toolbar or an info panel; cards are doing the job of a simple list. | Pending | Pending |
| Knowledge preview dialog | `LibraryDialogs.java:50-90` | 680px fixed width (`:71`), read-only 16-row `TextArea`, paging row, related hits as non-clickable `library-tag` labels (`:126-132`). | A proper document viewer with metadata header, searchable body and clickable related items. | Pending | Pending |
| Conversation message dialog | `LibraryDialogs.java:202-219` | Information `Alert` containing a 12-row `TextArea`; truncation explained inside the body text. | A styled detail dialog consistent with the knowledge preview. | Pending | Pending |
| Bulk action menus and dialogs | `LibraryBulk.java:67, 137, 178` | Bulk `MenuButton` plus confirmation `Alert`, tag `TextInputDialog`, collection `ChoiceDialog`; no selection count in the trigger. | Show selection count, disable impossible actions, and use one bulk-action sheet. | Pending | Pending |
| Collection dialogs | `LibrarySidebar.java:291-305, 385` | Context menu on collection buttons; `TextInputDialog` for names. | Inline rename and a consistent confirm for delete. | Pending | Pending |
| Import / export flows | `LibraryView.java:715+`, `LibraryTransfer.java` | File choosers and status text; import parses before writing (good); progress limited to status labels. | Show a progress surface for long imports/exports and a summary when done. | Pending | Pending |

---

## Providers workspace

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Providers page | `ProvidersView.java:196-228` | Two-column workspace (`Connect an account` vs `Configured accounts` + `Discovered models`) built from `SectionCard`s; stacks below 900px via a local `StackRow`. | Clear primary flow: account list first, add/edit as a drawer or dialog. | Pending | Pending |
| Local runtimes row | `ProvidersView.java:205-207` | Four buttons (Ollama, LM Studio, LocalAI, vLLM) in a plain `HBox`; no status per runtime. | Runtime cards with detected/not-detected state and one-click connect. | Pending | Pending |
| Connect account form | `ProvidersView.java:230-277` | `GridPane` with label column and a field column; fields swap when auth type changes; 10+ fields for OAuth; unstyled field labels (`:273-277`); action buttons in one row at the bottom. | Auth-type segmented control, only relevant fields, inline validation, and a sticky primary action. | Pending | Pending |
| Accounts list | `ProvidersView.java:67, 188, 190` | Fixed 180px `ListView` of display names; selection drives the models list; no account state (configured/expired/error) in the row. | Rich rows with provider, auth state, health and inline actions. | Pending | Pending |
| Discovered models list | `ProvidersView.java:69-70, 189, 191` | Fixed 180px `ListView` of model ids; no capabilities or search. | Searchable list with capability chips and a count. | Pending | Pending |
| OAuth sign-in dialogs | `ProvidersView.java:433-500` | Read-only URL dialog with a `TextArea`, then a `TextInputDialog` for the code (`:440-446`); state mismatch explained via status line (`:449-454`); device-code flow also present. | A guided sign-in panel: copy/open button, paste field with validation, progress and retry. | Pending | Pending |
| Delete account confirmation | `ProvidersView.java:627+` | Standard `Alert` confirmation. | Name the account and its models in the confirmation. | Pending | Pending |

---

## Integrations workspace

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Integrations page | `IntegrationsView.java:106-158` | Six `SectionCard`s across two stacked columns plus a run column; relies on CSS page metrics (no max width override); workspace path printed at the bottom (`:149-151`). | A hub layout with tabs or an anchor nav (Tools / MCP / Plugins / Harness / Trust) instead of one long page. | Pending | Pending |
| Built-in tools card | `IntegrationsView.java:118-120`, `HarnessSection.java:19-27` | Two muted paragraphs; no list of actual tools. | Enumerate tools from the registry with description and risk level. | Pending | Pending |
| Execution adapters card | `IntegrationsView.java:121-123`, `HarnessSection.java:29-66` | Each adapter is a `list-card` row with name + chips + detail (`:44-66`); "Configured" is not distinguishable from "available" beyond text. | Adapter cards with status dot, configure action and a clear "not verified" treatment. | Pending | Pending |
| MCP servers card and detail | `IntegrationsView.java:127-128, 165-175`, `McpDetailRenderer.java` | 160px list (`:95`), two `StackRow`s of actions (add/test/remove; reconnect/read/prompt/refresh) plus a detail `VBox` (`:168-174`); no per-server status in the list. | List with status per server, actions in one menu, and a structured detail panel. | Pending | Pending |
| Plugins card | `IntegrationsView.java:129-132, 372-400` | Rows of name + three chips + detail text (`:387-400`); rescan and trusted keys in a row above. | Plugin rows with trust state as a distinct indicator and per-plugin enable/disable. | Pending | Pending |
| Harness run panel | `HarnessRunPanel.java:89-102` | Prompt is a single-line `TextField` (`:41, :73`); harness `ComboBox`, run and cancel share one row; output is a 6-row `TextArea`; no accessible text on the fields; padding set in Java (`:100`). | Multi-line prompt editor, labelled fields, run controls separated from output, accessible names. | Pending | Pending |
| Protocols and trust card | `IntegrationsView.java:144-146`, `TrustContent.java:31-50` | Six muted paragraphs of policy prose. | Short summary with expandable detail and links to Settings. | Pending | Pending |
| Add MCP server dialog | `McpDialogs.java:46-138` | Grid of 7 fields always visible (id, name, transport, command, args, endpoint, token) regardless of transport; trust checkbox at the bottom; validation through an OK event filter (`:55-57`). | Transport-first progressive form, field-level errors, and a required trust step with clear consequences. | Pending | Pending |
| Read resource dialog | `McpDialogs.java:172-205` | Editable `ComboBox` + error label in a `VBox`. | List of known resources with a URI fallback field. | Pending | Pending |
| Run prompt dialog | `McpDialogs.java:207-245` | Prompt `ComboBox` + 4-row JSON `TextArea`, validated only on OK. | Prompt picker, schema-driven argument fields, and live JSON validation. | Pending | Pending |
| MCP result dialog | `McpDialogs.java:247-261` | Read-only `TextArea` with 20,000 char truncation, 14 rows, 60 columns. | Structured result rendering with copy and expand. | Pending | Pending |
| Trusted keys dialog | `McpDialogs.java:324-435` | 160px list, import/remove buttons, 4-row key input, status label; removal confirmation is a separate alert (`:417-424`). | Key list with fingerprint and import date, inline import validation, and a clear remove confirmation. | Pending | Pending |

---

## Usage workspace

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Usage page | `UsageView.java:85-127` | Four top-level `SectionCard`s; page metrics overridden (`:109-112`); status at the top of stored usage; custom `StackRow` re-implements responsiveness (`:440-475`). | Shared page frame and a dashboard grid instead of stacked cards. | Pending | Pending |
| Token counters and cache tiles | `UsageView.java:134-165, 301-308` | Five tiles then four more, each a `VBox` of `stat-value` + `stat-label`; values are plain text; no chart. | A metric strip with deltas and a small sparkline/bar chart. | Pending | Pending |
| Stored usage (nested cards) | `UsageView.java:91-100` | A `SectionCard` "Stored usage" contains three more `SectionCard`s (`:94-97`) — card inside card inside card. | One flat section with subheadings instead of nested card borders. | Pending | Pending |
| Breakdown grids | `UsageView.java:235-268` | Hand-built `GridPane` per model/provider/conversation, six columns, header labels styled `stat-label` only; no sorting, no empty illustration, no totals row. | A sortable, scrollable table with shared columns and a totals row. | Pending | Pending |
| About these numbers card | `UsageView.java:101-107` | A full card containing one prose paragraph. | A collapsible note or tooltip, not a card. | Pending | Pending |
| Range selector and exports | `UsageView.java:58-64, 92, 270-291` | `ComboBox` of ranges + Refresh + 2 export buttons in one row; exports disabled until a load completes; `FileChooser` for CSV/JSON. | One range control and an export menu; keep disabled states explained by tooltip. | Pending | Pending |

---

## Data workspace

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Data page | `DataView.java:138-175` | Seven `SectionCard`s stacked (backup, verify, automatic, rotation, manifest, import/export, restore) plus a footer note; maxWidth 1100 + `Insets(24)` (`:144-145`). | Group into Backup / Restore / Housekeeping with a stepper for the destructive path. | Pending | Pending |
| Backup card | `DataView.java:149-151, 177-191` | Destination field + two buttons + a `card` tile for encryption + a warning paragraph + result area + status (`:182-189`). | Destination picker, one primary action, result summary; move the warning into help. | Pending | Pending |
| Verify card | `DataView.java:152-153, 193-203` | Path field + two buttons + explanatory paragraph + status. | Same pattern as backup: pick, verify, show a hash summary. | Pending | Pending |
| Automatic backup card | `DataView.java:154-156, 217-230` | Interval field + save + two `card` tiles (last backup/result) + note + status. | Toggle + interval control, last-run summary, and no nested cards. | Pending | Pending |
| Backup rotation card | `DataView.java:157-158, 205-215` | Two prose paragraphs only. | Merge into automatic backup as a one-line policy with a "prune now" action. | Pending | Pending |
| Attachment manifest card | `DataView.java:159-161, 255-269` | Three paragraphs + cleanup button + status. | Explain via help, keep one destructive action with a count. | Pending | Pending |
| Import/export card | `DataView.java:162-163, 271-280` | Two paragraphs of guidance; actual actions live in the File menu. | Put the actions here (import/export buttons) or drop the card. | Pending | Pending |
| Restore card | `DataView.java:164-165, 282-296` | Target field + chooser + typed `RESTORE` confirmation + restore button + status; warning and cleanup alerts follow (`:438-472`). | A guided, reversible-where-possible restore flow with explicit target and a final review step. | Pending | Pending |
| Restore / cleanup alerts | `DataView.java:438-450, 465-475` | Themed `Alert`s; restore names the target and irreversibility. | Keep, but align button order (`CANCEL, OK`) across every alert. | Pending | Pending |

---

## Diagnostics workspace

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Diagnostics page | `DiagnosticsView.java:103-137` | Five `SectionCard`s, maxWidth 1100 + `Insets(24)` (`:110-111`); a long note paragraph at the bottom; samples every 2s while mounted (`:90-97, 473-484`). | A compact status dashboard with a pause control and freshness indicator. | Pending | Pending |
| Health tile grid | `DiagnosticsView.java:114-116, 139-162` | Fixed two-column `GridPane` (`:143-151`); each tile is a `VBox` with the `card` class (`:155-161`) inside a card; values are bare labels with no tone. | Responsive metric grid with tone (ok/warn/error) and no nested card borders. | Pending | Pending |
| Providers and tools tile grid | `DiagnosticsView.java:117-119` | Same fixed grid and card-in-card pattern. | Same as above. | Pending | Pending |
| Storage and extensions card | `DiagnosticsView.java:120-121, 164-177` | Ten key/value rows built as `HBox` with muted caption + spacer + value (`:190-192`); provider health lines appended as muted labels. | Definition list with wrapping long values (data directory!) and copy buttons. | Pending | Pending |
| Self-test card | `DiagnosticsView.java:122-123, 186-188, 317-420` | Button + status + results list; result lines are labels styled `label-muted` plus success/error classes (`:393-405`). | Structured pass/fail list with duration and expandable detail. | Pending | Pending |
| Error history card | `DiagnosticsView.java:124-125, 179-184, 300-309` | Count + last error + a list of muted labels; capped at 10. | Timestamped, severity-coded entries with copy and clear. | Pending | Pending |
| Sample status | `DiagnosticsView.java:81, 133, 204-217, 468` | Writes "Sample updated." every two seconds, which becomes visual noise. | Show a quiet "updated 2s ago" indicator instead of a status sentence. | Pending | Pending |

---

## Settings workspace

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Settings page | `SettingsView.java:132-165` | Eight `SectionCard`s plus the keyboard guide card, all in one scroll; relies on CSS page metrics; no section navigation. | Grouped settings with an anchor nav or tabs, and a search field. | Pending | Pending |
| Appearance card | `SettingsView.java:140-141, 174-181`, `ThemeManager.java:78-105` | Theme is two `CheckBox`es ("Use light theme", "Follow the operating system theme") that can express contradictory states; `ThemeManager` only supports `CheckBox`, and registers controls in a static weak map (`:22-24`). | A three-state control (System / Light / Dark) as radio cards or a segmented control, with a single source of truth. | Pending | Pending |
| Model routing card | `SettingsView.java:142-144, 183-190` | One `CheckBox` + one paragraph. | Fine; keep as a toggle row with a short description. | Pending | Pending |
| Permissions card | `SettingsView.java:145-147`, `PermissionsSection.java` | Embeds a large section (rule list, audit list, 11-row add form) inside a settings card (`:81-123`); three buttons use the undefined `secondary-button` class (`:54-61`); the confirm `Alert` is not themed (`:196-203`); fixed 180/150px lists (`:74-75`); unstyled field labels (`:126`). | Move permissions to its own workspace or an expandable panel; fix button classes; theme every dialog; group the rule form behind "Add rule". | Pending | Pending |
| Optional harnesses card | `SettingsView.java:148-149, 192-215` | Four path/URL fields in a `GridPane` with label column (`:202-209`); save button + status + error inside the grid; restart requirement stated in a muted line. | One row per harness with browse/pick actions, validation state and a "restart needed" banner. | Pending | Pending |
| Tokenization card | `SettingsView.java:150-152, 793-803` | Two fields + save + status; explanatory paragraph. | Path picker and a family suggestion list. | Pending | Pending |
| Updates card | `SettingsView.java:153-155, 217-232` | Manifest URL field + save, status, version label, check button + result in rows; check button uses `secondary-button` (`:73-74`). | One "Check for updates" action with version and result summary; URL under an advanced disclosure. | Pending | Pending |
| Data retention card | `SettingsView.java:156-158, 234-249` | `ComboBox` of ages + pinned checkbox + dry run/apply + status all in one row group; apply opens an unthemed confirmation (`:734-745`). | Clear destructive flow: range, preview count, then confirm in a themed dialog. | Pending | Pending |
| Data and privacy card | `SettingsView.java:159-160, 302-313` | Five muted paragraphs including full data and workspace paths. | Show paths in a copyable, truncating field rather than prose. | Pending | Pending |
| Keyboard guide | `SettingsView.java:161`, `KeyboardGuide.java:13-45` | A `card` with chip + hint rows; duplicates the Help > Keyboard shortcuts dialog (`MainShell.java:582-592`) with different content (the dialog lists Ctrl+K and Ctrl+1..0; the guide does not). | One shortcut reference, generated from the actual accelerators. | Pending | Pending |

---

## Shared components and system

| Interface (class and user-facing name) | Primary file(s) | Original problems found | Intended improvements | Status | Verification evidence |
|---|---|---|---|---|---|
| Design tokens and global rules | `app.css:1-45`, `light.css` | One flat token set; a global `*` rule sets 10px radius and font on every node (`app.css:40-45`), so table cells, scroll thumbs and inner tiles are all rounded; 32 hex literals exist outside the token block; no spacing or type-scale tokens (50 font-size declarations, ~25 distinct paddings). | Introduce surface/elevation, spacing, type, radius and state tokens; apply radius per component instead of globally. | Pending | Pending |
| Light/dark theme path | `ThemeManager.java`, `light.css` | `light.css` only overrides `.root` tokens; views that set inline colors (`CommandPalette.java:118-126`, `AppBrand.java:24-29`) or draw artwork with `ColorAdjust` (`LibraryChrome.java:73-89`) need manual per-theme handling; theme controls are `CheckBox`-only. | Full token parity, no inline colors, and a theme API that supports any control type. | Pending | Pending |
| SectionCard | `SectionCard.java`, `app.css:165-186` | Every surface is this card: 53 instances, plus it nests inside itself; padding/spacing are set both in Java (`:20-21`) and CSS (`.card`). | Define explicit hierarchy levels (page section, panel, tile) instead of one card everywhere. | Pending | Pending |
| PageHeader | `PageHeader.java`, `app.css:140-163` | Title + subtitle + optional actions in a `VBox`; padding overridden in Java (`:13`) while CSS also sets padding (`:141`); no breadcrumb or back affordance. | One header component with consistent padding and an optional breadcrumb/actions slot. | Pending | Pending |
| EmptyState | `EmptyState.java`, `app.css:686-705` | Icon + title + 420px-max message; some callers append buttons to it (Chat suggestions, `ChatThread.java:152-157`), others put it inside lists. | Standard slots for a primary action and secondary hint. | Pending | Pending |
| Ui helpers, chips, badges, statuses | `Ui.java`, `app.css:188-203, 652-657, 707-733` | `chip`, `badge`, `status-pill`, `library-tag` and `library-source-tag` are the same visual concept with different names; `Ui.status` mutates style classes in place (`Ui.java:57-75`); no tone enum. | One tag/pill component with tone and size variants; a typed status tone. | Pending | Pending |
| Field-label conventions | 5 variants | Plain label in `ProvidersView.java:273-277`, `IntegrationsView.java:256-260`, `SettingsView.java:168-172`, `PermissionsSection.java:126`; `label-muted` in `EditView.java:261-266`; `footer-hint` in `DataView.java:298-303`; `library-field-label` in `LibraryView.java:494-499`. | One `field-label` class everywhere. | Pending | Pending |
| StackRow (responsive row) | `UsageView.java:440-475`, `providers/StackRow.java`, `integrations/StackRow.java`, `ModelsView.java:838-873` | Four identical copies differing only in which `stacked()` they call; reparents children on resize (`row` ⇄ `column`), which can drop focus and scroll state. | One shared responsive container (or a `FlowPane`/`TilePane`) in the components package. | Pending | Pending |
| Responsive breakpoints | 5 schemes | 820 in `MainShell.java:739` and `ChatCore.java:119`; 900 in `UsageView.java:47`, `ProvidersView.java:62`, `ModelsView.java:74`, `IntegrationsView.java:57`, `EditView.java:65`, and the chat sidebar (`ChatSidebar.java:526+`); 1180/760/680 in `LibraryChrome.java:95-99`. | One documented breakpoint scale. | Pending | Pending |
| Markdown renderer | `MarkdownRenderer.java`, `app.css:750-771` | Bounded (4000 chars / 400 nodes) and dependency-free, but code blocks use `"Noto Sans"` instead of a monospace family (`app.css:761-765`); the "Show full answer" toggle is a mouse-only `Text` (`:98-112`); headings scale 22→12px with no shared type scale. | Monospace code styling, keyboard-operable expansion, and code-block chrome (language label, copy). | Pending | Pending |
| Icons | `AppIcons.java`, `SvgIconCatalog.java`, `SvgIconParser.java`, `SvgIconLoader.java` | Custom SVG pipeline with stroke/fill style classes; the bell is hand-drawn from `Arc`/`Line`/`Circle` (`NotificationBell.java:151-172`); no size variants in the API. | Keep the pipeline, standardize icon sizes and fallback. | Pending | Pending |
| Focus and accessibility layer | `FocusSupport.java`, `FocusVisibilityListener.java`, `AccessibleActions.java`, `Shortcuts.java` | Solid foundation (accessible names, focus-visible class, Enter/Space activation, Escape cancel, platform modifier). Gaps: focus border is a style class toggled on focus rather than the `:focused` pseudo-class (double-border risk with CSS focus rules at `app.css:226-243`); no `AccessibleRole` on most custom containers; 112 metadata calls across 91 files. | Keep the layer; audit every interactive custom node for role, name, keyboard path and focus order. | Pending | Pending |
| Stylesheet test coverage | `ViewStylesTest.java:150-167` | The style-class/icon/dialog/contrast guards only cover library, models, providers, theme, agents, data, usage and integrations — Settings, Permissions, Chat, Edit and Shell are not checked, which is why the undefined `secondary-button` class survives. | Extend the guard to every UI source and assert no undefined style classes. | Pending | Pending |

---

## Top 10 systemic problems

1. **Everything is a card, often nested.** `SectionCard` is instantiated 53 times,
   and card-in-card is literal in Diagnostics (`DiagnosticsView.java:114-116` →
   `:155-161`), Data (`DataView.java:149-165` → `:305-313`) and Usage
   (`UsageView.java:86-100`). Chat messages are cards too (`ChatThread.java:177`).
   The result is uniform visual weight: nothing reads as primary, and borders
   multiply.

2. **The page frame is duplicated and contradictory.** CSS defines
   `.page-inner` with `max-width: 1480`, `padding: 26 30 32 30` and `spacing: 20`
   (`app.css:130-138`), but five views override it in Java to
   `maxWidth(1100)`, `Insets(24)`, `VBox(18)` (`AgentsView.java:82-85`,
   `ModelsView.java:248-251`, `UsageView.java:109-112`, `DataView.java:142-145`,
   `DiagnosticsView.java:108-111`); Edit uses `Insets(20)` and no `page-inner`
   (`EditView.java:155-157`); Integrations, Providers and Settings use the CSS
   values; Library and Chat use their own. Workspaces therefore do not align.

3. **One 10px radius on every node, with no scale.** A global `*` selector sets
   `-fx-background-radius: 10` and `-fx-border-radius: 10` on every node
   (`app.css:40-45`), so inputs, chips, table rows, scrollbar thumbs and inner
   tiles are all equally rounded. The documented system says this is intentional
   (`docs/UI_GUIDE.md:12`), yet the command palette overrides itself to 8px inline
   (`CommandPalette.java:125-126`). There is no radius vocabulary (sharp / small /
   medium / pill).

4. **Responsive behavior is reimplemented four times with five breakpoints.**
   `StackRow` exists as four near-identical copies (`UsageView.java:440-475`,
   `providers/StackRow.java`, `integrations/StackRow.java`,
   `ModelsView.java:838-873`), and breakpoints are 820 (`MainShell.java:739`,
   `ChatCore.java:119`), 900 (six views), and 1180/760/680
   (`LibraryChrome.java:95-99`). Each copy reparents nodes on resize, risking
   lost focus and selection.

5. **Typography is unmanaged.** 50 `-fx-font-size` declarations span 9–25px
   with no scale, and the same role varies by view: field labels are plain
   (`ProvidersView.java:273`), `label-muted` (`EditView.java:261`), `footer-hint`
   (`DataView.java:300`) or `library-field-label` (`LibraryView.java:496`).
   Code blocks are set in the UI sans font (`app.css:761-765`). The base is 13px
   (`app.css:3`) but most controls override to 11–12px.

6. **Button and tag vocabulary is inconsistent, with undefined classes.**
   `secondary-button` is used six times (`SettingsView.java:61, 73, 74, 79, 80`;
   `PermissionsSection.java:54, 56, 60`) but has no CSS rule, so those buttons
   silently fall back to the default `.button` style. `chip`, `badge`,
   `status-pill`, `library-tag` and `library-source-tag` are the same idea under
   five names (`app.css:193-203, 652-657, 984-991`).

7. **Navigation hides workspaces without showing location.** Six primaries plus
   a "More" menu holding five workspaces (`MainShell.java:78-80, 264-276`); when
   one of those is open the trigger only gains a selected background, and its
   label stays "More" (`MainShell.java:126-136`). The bar squeezes everything
   into 48px and drops to 11px text at narrow widths (`app.css:92-96`).

8. **The Chat composer is overloaded.** Fifteen children in one `HBox`
   (`ChatPanels.java:542-572`): four combo boxes, four preset/template buttons,
   a tools checkbox, attach, streaming label, usage label, stop and send. Only
   the preset/template controls collapse below 900px (`ChatSidebar.java:526+`);
   there is no grouping or overflow.

9. **Fixed pixel geometry everywhere.** 105 `setPref/Min/MaxWidth/Height` calls:
   library rail 280–310 (`LibraryView.java:521-523`), palette 640/340
   (`CommandPalette.java:39, 139`), notification popup 320
   (`NotificationBell.java:37`), provider lists 180 (`ProvidersView.java:188-189`),
   permission lists 180/150 (`PermissionsSection.java:74-75`), chat sidebar 270
   and composer 960 (`ChatCore.java:120-122`). Widths also exist simultaneously
   in CSS and Java, so they drift.

10. **Dialogs and status surfaces are fragmented.** 36 dialog sites across 17
    files, with inconsistent theming (`PermissionsSection.java:196-203` and
    `SettingsView.java:734-745` open unthemed alerts; Data, Library and MCP dialogs
    are themed), inconsistent owners (`ChatAttachments.java:211-216` sets none),
    and one `TextInputDialog` used to edit a whole message
    (`ChatActions.java:232`). Status uses `status-line`, `status-pill`
    (`EditView.java:122`) and `footer-hint` interchangeably, and some views
    (Data, Diagnostics) keep five or more status labels on one page.

### Also worth tracking (not in the top 10)

- Decorative artwork in Library (`LibraryView.java:383-395`,
  `LibrarySidebar.java:155-181`) requires `ColorAdjust` theme patching
  (`LibraryChrome.java:73-89`).
- The markdown expansion toggle is mouse-only (`MarkdownRenderer.java:98-112`).
- `HarnessRunPanel` fields lack accessible names (`HarnessRunPanel.java:40-46`).
- Fixed two-column diagnostic grids never reflow (`DiagnosticsView.java:139-153`).
- Theme controls are limited to `CheckBox` (`ThemeManager.java:78-105`).

---

## Surfaces that look fine

These were inspected and do not need structural rework; only consistency polish.

- **Inline style discipline** is genuinely good: only 5 `setStyle` calls exist in
  22k lines, and 7 hardcoded colors (the window icon and syntax-highlight palette).
  The problem is concentrated in the stylesheet, not scattered in Java.
- **Theme tokenization**: both themes define the same 24 `-t-` tokens; `light.css`
  changes only the palette, never layout.
- **Markdown rendering** is dependency-free and bounded by character and node
  budgets (`MarkdownRenderer.java:20-22`) with a graceful fallback in Chat
  (`ChatThread.java:190-204`).
- **Keyboard model**: platform-aware modifiers (`Shortcuts.java`), Enter/Space
  activation and Escape cancel (`ActivateHandler.java`, `CancelHandler.java`),
  Ctrl/Cmd+Enter send, Escape cancel, Ctrl/Cmd+K palette and Ctrl/Cmd+1..0 routes
  (`TetherolideApp.java:147-161`, `MainShell.java:768-797`).
- **Accessibility foundation**: 112 accessible metadata calls, 68
  `FocusSupport.install` sites, visible focus styling, and `labelFor` on many
  form fields.
- **Async and safety patterns** in the views (bounded executors, `Platform.runLater`
  hand-offs, typed RESTORE confirmation, request-id guards) are sound; the
  redesign should not change them.
