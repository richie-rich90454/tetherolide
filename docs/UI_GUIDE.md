# UI Guide

Tetherolide uses a compact horizontal application bar above each workspace. Chat, Edit, Library,
Providers, Tools, and Settings stay directly available; the More menu keeps Agents, Models, Usage,
Data, and Diagnostics available without crowding the primary navigation. “Tools” opens the existing
Tools & integrations environment. The selected workspace has a restrained warm-neutral treatment.
The shell has no product wordmark, runtime chip, or synthetic activity counters.

## Shared design system

- The JavaFX application bundles and loads Noto Sans. It is the only application typeface.
- Every styled node uses the shared 10 px background and border radius from `styles/app.css`.
- Light mode uses pure white primary surfaces; dark mode uses pure black primary surfaces. Both
  use neutral grays and a restrained bronze accent. The preference is persisted in Settings and
  applies to the complete scene and dialogs.
- Shared tokens in `app.css` define surfaces, text, borders, focus, accent, typography, spacing,
  and component geometry. `light.css` supplies the light palette without changing layout.
- Buttons and fields share heights, spacing, focus treatment, and alignment. Tables use consistent
  headers and row heights; contextual actions stay in menus or adjacent work areas.

## Library

Library is the reference workspace for the shared system. Its compact left rail contains Library,
All items, Favorites, Tags, and Archived. The central workspace receives most of the width, with
Quick actions and backed statistics in a secondary right rail. The right rail collapses at narrower
widths; when the left rail collapses, a compact filter menu keeps those filters available.

- Browse All items, Favorites, Archived, or a real tag. Counts reflect stored entries and tags.
- Switch between All items and indexed Conversations. Search finds knowledge titles, content, and
  indexed tags; conversation search uses the existing indexed message search. Ctrl/Cmd+K focuses
  Library search while the Library is active.
- Add or edit an entry with its title, source type, content, and comma-separated tags. Save persists
  the entry and refreshes its search index. Clear resets the form.
- Sort by updated date, title, source, or creation date; choose oldest-first ordering. Results are
  paginated, with source, tags, favorite state, and update date aligned in a table.
- Open a full entry in a dialog, or edit it, favorite or unfavorite it, archive or restore it, and
  delete it from the row menu. The star in each row toggles favorites directly. Deletion asks for
  confirmation.
- Import plain text, Markdown, or a Tetherolide Library JSON export. Export includes active and
  archived entries with source, tags, favorite, and archive state. Imports are parsed before a
  single indexed batch write; exports replace the destination after the complete file is written.
- From conversation opens indexed message search. Save a selected result to create a knowledge
  entry that retains the source message id and full message text.
- The Items, Favorites, and Tags statistics are read from the local library. Empty libraries show
  an empty state instead of sample values.

## Other workspaces

- **Chat** keeps conversation search and history on the left, the conversation in the center, and
  the composer at the bottom. It retains account/model/preset selection, attachments, streaming,
  stop/cancel, message menus, import/export, and Ctrl/Cmd+Enter and Escape actions.
- **Edit** keeps project and run configuration beside the task editor, with permissions and the
  event timeline visible in the work area. Project selection continues to scope native tools.
- **Providers** retains provider/account setup, credentials, model discovery, OAuth, and connection
  management in a configuration-first layout.
- **Tools & integrations** brings built-in tools, execution adapters, MCP servers, plugins, and the
  external-harness run panel into one workspace. Configuration is not presented as proof of a live
  connection.
- **Settings** groups appearance, shortcuts, workspace behavior, harness settings, and data/privacy
  controls. Its theme switch applies the persisted preference throughout the application.
- Agents, Models, Usage, Data, and Diagnostics retain their own information architecture under
  More; they use the same palette, typography, spacing, and component geometry.

## Keyboard and accessibility

Ctrl/Cmd+1 through Ctrl/Cmd+0 switch the established workspaces, Ctrl/Cmd+N starts a new chat,
Ctrl/Cmd+K focuses Library search while Library is open, Ctrl/Cmd+Enter sends in Chat, and Escape
cancels a running response. Settings lists the application shortcuts. Primary controls have
accessible names and visible focus states; dialogs, context menus, and popups use the active theme.
