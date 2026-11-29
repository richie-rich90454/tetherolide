# UI Guide

Tetherolide uses one JavaFX shell with a four-part layout that stays predictable on every screen size:

1. A narrow icon rail for the eleven environments.
2. A contextual header showing the current environment and a one-line purpose.
3. A content surface that never exceeds a comfortable reading width.
4. A status footer with local-first and keyboard hints.

## Chat

- The conversation list is on the left with its own search and New chat action.
- The thread is centered and capped at 840 px so messages stay readable on ultrawide monitors.
- The composer is always visible at the bottom; Ctrl/Cmd+Enter sends and Escape cancels.
- Below 820 px the conversation list collapses into a Conversations button in the header.
- Each message has a menu for copy, regeneration, pin, archive, and JSON export.

## Edit

- The workspace path and model selector sit in the run configuration card.
- Task text and hard budgets are on the left; the event timeline and summary are on the right.
- Below 900 px the columns stack vertically and the page scrolls.
- Approval requests appear in the permissions card; the agent thread waits, the UI never does.

## Other environments

Models, Library, Providers, Integrations, Data, Usage, Diagnostics, and Settings all use the same
page/card structure with `PageHeader` and `SectionCard`, so controls land in the same places.

## Theme and accessibility

The theme button in the header toggles light and dark without restarting. Keyboard shortcuts are
listed in Settings. Focus borders are visible for keyboard navigation.

## Visual rules

- Sentence case, Noto Sans with system fallbacks.
- Muted neutral palette with one accent color; no gradients or glow.
- Cards and separators use one consistent border color and radius scale.
- Empty states always state what is missing and what to do next.
