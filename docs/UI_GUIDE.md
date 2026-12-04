# UI Guide

Tetherolide uses one JavaFX shell with a four-part layout that stays predictable on every screen size:

1. A narrow icon rail for the eleven environments.
2. A contextual header showing the current environment and a one-line purpose.
3. A content surface that never exceeds a comfortable reading width.
4. A status footer with local-first and keyboard hints.

## Chat

- The conversation list is on the left with its own search and New chat action.
- The thread is centered and capped at 840 px so messages stay readable on ultrawide monitors.
- The composer is always visible at the bottom; Ctrl/Cmd+Enter sends and Escape stops.
- While a response streams, Send is disabled and a labeled Stop button appears with a
  "Thinking..." status line. The composer keeps its focus and any draft text; pressing Stop
  cancels the inference handle and leaves the draft untouched.
- The status line below the composer also shows the last prompt, completion, and cached token
  counts. Narrow screens hide the duplicate chips in the header and the wide-screen usage label,
  but keep the status line and the full composer.
- A More button in the chat header exposes regenerate, pin, archive, export, and import without
  cluttering the composer. The same actions stay available on each message's context menu.
- Regeneration creates a branch so the superseded answer is preserved. Stop and Escape work
  during regeneration as well.
- Below 820 px the conversation list collapses into a Conversations button in the header; at
  900 px the preset controls are hidden but sending, stopping, and the status line remain.

## Edit

- The workspace path, selected project, and selected model are summarized in the run
  configuration card. Project and model pickers show explicit prompts when nothing is selected.
- The chosen folder is not cosmetic: filesystem, terminal and Git tools are scoped to it for that
  run, through `AppState.toolsFor` and `EditView.run`.
- Run is disabled while a run is active; Cancel is enabled only then. Completion or error turns
  Run back on and stamps the shared status line with a success or error tone.
- Task text and hard budgets are on the left; the event timeline and summary are on the right.
- The permissions card names the tool awaiting approval, its operation, and whether the request
  is destructive. Allow once and Deny stay disabled until a request arrives, and the agent
  thread waits on a bounded latch rather than the JavaFX thread.
- Below 900 px the columns stack vertically and the page scrolls.

## Other environments

Models, Library, Providers, Integrations, Data, Usage, Diagnostics, Agents, and Settings all use
the same page/card structure with `PageHeader` and `SectionCard`, so controls land in the same
places. Each environment follows the same flow rules:

- Agents has a real Resume action for paused, waiting, cancelled and failed runs; resuming uses that
  run's own workspace-scoped tools.
- Usage has a Refresh action, and the shell footer shows live active-run and discovered-model
  counts instead of a fixed "Ready" label.
- Providers offers one-click setup for Ollama, LM Studio, LocalAI/llama.cpp and vLLM; it adds or
  reuses an account and runs discovery. No local model is bundled.
- Integrations is a control surface: add, test and remove MCP servers with persisted config; rescan
  plugins and start/stop stdio plugins. Plugin `tools/list` results are merged with declared tools
  and start failures are shown. A harness panel can submit a prompt through createSession/submit/
  cancel with bounded, sanitized output. A configured adapter is still not a verified connection.

- An empty state says what is missing and the next action.
- Buttons that start background work are disabled until it finishes, and never accept a second
  click while busy.
- The shared status line reports "in progress", success, and failure in distinct tones instead of
  leaving the user to infer the outcome.
- Catalog and run reads (models, agent runs, library search, settings, backups, and provider
  discovery) execute on bounded, named worker pools and post results to the JavaFX thread.
- Integrations and Data distinguish local configuration from live verification. A configured
  adapter is not described as a working connection, and a backup is called verified only after
  its hashes have actually been checked.

## Theme and accessibility

The theme button in the header toggles light and dark without restarting. Primary buttons in
Chat, Edit, Providers, Models, Library, Data, and Settings carry accessible names through
`FocusSupport`; the focus border is visible only while a control owns keyboard focus. Keyboard
shortcuts are listed in Settings.

## Visual rules

- Sentence case, Noto Sans with system fallbacks.
- Muted neutral palette with one accent color; no gradients or glow.
- Cards and separators use one consistent border color and radius scale.
- Empty states always state what is missing and what to do next.
- Status colors come from the success and danger tokens; neutral messages stay muted.
