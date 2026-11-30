# Context Engine

`ContextBuilder` places stable instructions and tool schemas in a deterministic prefix to preserve prompt-cache eligibility, then selects recent history under a token budget with hash-based duplicate elimination. Token counts from providers are marked exact; estimates are marked inexact and are deliberately conservative.

`CacheMetrics` records cached, uncached, cache-creation, and completion tokens. Server-side cache retention is controlled by the provider and is never guaranteed. Conversation summarization and retrieval (`IncrementalSummarizer`, `ContextRetriever`) are being added in parallel and are not yet part of the verified suite.
