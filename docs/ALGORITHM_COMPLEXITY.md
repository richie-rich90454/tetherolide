# Algorithm Complexity Register

| Algorithm | Location | Inputs | Time | Space | Decision |
|---|---|---|---|---|---|
| Context assembly | `context.ContextBuilder` | k selected messages | O(k) average; dedupe via HashSet expected O(1) per item | O(k) | Newest-first scan bounded by token budget; deterministic prefix preserved for cache reuse |
| Token estimation | `token.TokenEstimator` | B characters | Theta(B) | O(1) auxiliary | Single pass, no intermediate strings |
| Cache metrics | `cache.CacheMetrics` | one usage record | O(1) | O(1) | Synchronized counters avoid listener races |
| Agent event append | `storage.AgentRepository` | one event | O(log n) index append | O(1) auxiliary | Transactional max(sequence)+1 under one writer |
| Message pagination | `storage.ConversationRepository` | page size k | O(log n + k) on indexed sequence | O(k) | Avoids full-history loads |
| Attachment hashing | `storage.AttachmentStore` | B bytes | Theta(B) | O(1) heap | Incremental SHA-256 over a stream |
| Inverted-index search | `storage.ConversationRepository` | vocabulary V, postings P | O(log V + P) | O(P) | Incremental index instead of text scans |
| Tool lookup | `tool.SimpleToolRegistry` | tool count t | O(1) average | O(t) | HashMap by name |
| Permission rule match | `policy.DefaultPermissionEngine` | rule count r | O(r) worst case | O(r) | Bounded rule list; deny short-circuits |
| Stream decoding | `provider.SseEventReader` | c chunks | O(c), bounded buffers | O(1) | Incremental parse with 256 KiB line cap |
| Agent scheduling | `agent.AgentCoordinator` | active runs | O(1) map operations | O(1) | Bounded 4 workers, 32-slot `ArrayBlockingQueue`; virtual-thread opt-in capped at 64 |
| Batched message append | `storage.ConversationRepository.appendMessages` | N messages, P postings, V distinct terms | O(N + P + V); one commit, 7 reused prepared statements | O(V) | Term ids are cached because batched inserts are not visible to later lookups in the same transaction |
| Bounded stream lines | `provider.BoundedLineReader` | B bytes per line | O(B), capped at 256 KiB per line | O(256 KiB) | Shared by SSE and NDJSON; an oversized line fails instead of growing the buffer |
| Bounded I/O reads | `mcp.http.HttpMcpClient`, `plugin.transports.*` | response, SSE event and line bytes | O(B), capped at 64 KiB–256 KiB by component | O(256 KiB) | Fixed caps prevent unbounded buffering |

Complexity targets from the specification are tracked here as implementation proceeds; measured results belong in `PERFORMANCE_RESULTS.md`.
