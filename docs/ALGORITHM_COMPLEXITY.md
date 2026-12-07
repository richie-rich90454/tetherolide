# Algorithm Complexity Register

Every non-trivial algorithm records its inputs, cost, limits, and the reason it
was chosen. Notation: `n` rows, `V` vocabulary, `P` postings, `C` candidate
documents, `k` page size, `B` bytes or characters, `S` statements, `I`
iterations.

Recorded timings live in `scripts/development/performance-baseline.json` and are
checked by `scripts/development/compare-benchmarks.ps1`. Treat the numbers in
this document as design claims; the baseline file holds the measurements.

---

## Indexed search and ranking

- **Algorithm**: Parse the query, scan postings for its terms, accumulate one
  record per document, score with TF-IDF, filter, keep a bounded top window in a
  min-heap, then read snippets only for the page that is returned.
- **Location**: `search.SearchService.search`, `collectCandidates`,
  `documentFrequencies`, `topPage`, `fillSnippets`; `search.DocumentAccumulator`.
- **Inputs**: query terms `T`, postings `P`, candidate documents `C`, page size
  `k`, offset `o`, window `w = o + k`.
- **Time**:
  - best: `O(log V + P + C log w)` when the terms are rare.
  - average: `O(log V + P + C·T + C log w + k·L)` with `L` the snippet length.
  - worst: `O(P_cap + C·T + C log w + k·L)`, bounded by the 5000-candidate cap
    and the 30-second query timeout.
  - amortized: document count is cached for 5 seconds, so repeated queries in a
    burst pay `O(1)` for the count instead of a table scan.
- **Space**: `O(C·T + w + k·L)`.
- **Bottlenecks**: the postings join, scoring every candidate, and CLOB reads
  for snippets. Snippets are fetched only for kept hits.
- **Alternatives considered**: rank entirely in SQL (less testable, hard to cap
  memory); scan message text per query (unbounded CLOB reads).
- **Decision**: cap candidates to bound memory and accept a documented recall
  limit on very large result sets; the heap keeps the worst hit at the root so
  memory stays at the page window.
- **Benchmark**: `DatabaseBenchmarkTest` "inverted search before (cold)" and
  "after (warm avg)".

## Query parsing

- **Algorithm**: One left-to-right pass over the raw query; quoted spans become
  the single phrase, everything else becomes plain terms, duplicates dropped by
  a `HashSet`.
- **Location**: `search.QueryParser.parse`.
- **Inputs**: raw query length `Q`.
- **Time**: best, average, and worst `O(Q)`; amortized `O(1)` per character.
- **Space**: `O(Q + T)` for the working buffer and term list.
- **Bottlenecks**: `substring` allocation for each quoted phrase and the second
  tokenization pass over the unquoted remainder.
- **Alternatives considered**: a regex split (less readable and allocates more);
  a full query language with field operators (not required).
- **Decision**: one phrase and plain terms match the UI, and dedupe keeps the
  postings query small.
- **Benchmark**: not benchmarked separately; exercised by the search benchmark.

## Snippet generation

- **Algorithm**: Tokenize the message to find the first query term, center a
  window on it, then trim the window so ellipses fit inside the maximum length.
- **Location**: `search.SnippetGenerator.create`.
- **Inputs**: text length `L`, query terms `T`, maximum snippet `M`.
- **Time**: best, average, and worst `O(L)`; the full span list is built before
  the first match is used.
- **Space**: `O(T + S + M)` with `S` spans.
- **Bottlenecks**: tokenizing the whole message even though only the first match
  is needed.
- **Alternatives considered**: `indexOf` per term (skips Unicode normalization);
  reusing posting positions from the index (would avoid tokenizing again).
- **Decision**: reuse the same tokenizer as indexing so a hit is always
  reproducible from the query.
- **Benchmark**: not benchmarked.

## Search tokenization

- **Algorithm**: NFKD normalize, drop combining marks, lowercase once, then emit
  spans of letter-or-digit runs.
- **Location**: `search.SearchTokenizer.normalize`, `spans`, `terms`.
- **Inputs**: text length `B`.
- **Time**: best, average, and worst `O(B)`; amortized `O(1)` per character.
- **Space**: `O(B)` for the normalized string plus `O(S)` spans.
- **Bottlenecks**: one normalized substring per token and the intermediate span
  list that `terms` copies.
- **Alternatives considered**: `\p{L}+` regex (slower and allocation-heavy);
  storing raw text (accented and unaccented forms would not match).
- **Decision**: a single normalization path shared by indexing and querying, so
  "Café" and "cafe" are the same term.
- **Benchmark**: measured indirectly by the database search benchmark.

## Token estimation

- **Algorithm**: Walk the text once; whitespace advances, letter-or-digit runs
  cost `ceil(length / 4)`, every other character costs one.
- **Location**: `token.TokenEstimator.count`.
- **Inputs**: text length `B`.
- **Time**: best, average, and worst `Theta(B)`; amortized `O(1)` per character.
- **Space**: `O(1)` auxiliary.
- **Bottlenecks**: the per-character loop is the lower bound; there is no
  intermediate string.
- **Alternatives considered**: regex splitting (allocates per token); an exact
  provider tokenizer (accurate but needs a vocabulary table or a network call).
- **Decision**: deliberately conservative overestimate; a provider-reported
  count always replaces it (`TokenEstimator.exact`).
- **Benchmark**: included in `ComplexityBenchmarkTest` "context assembly".

## Inverted indexing per message

- **Algorithm**: Delete the document's old postings, upsert its document row,
  tokenize, then for each span find-or-create its term id and merge the posting.
- **Location**: `conversation.advanced.ConversationIndexer.index`,
  `findOrCreateTerm`.
- **Inputs**: text `B`, spans `S`, distinct terms `V`.
- **Time**: best, average, and worst `O(B + S + V log V)` database work; each new
  term costs one indexed lookup plus one insert, each posting one merge.
- **Space**: `O(S + V)` for spans and the term-id cache.
- **Bottlenecks**: one statement execution per posting; the term-id cache avoids
  repeating the lookup for repeated terms.
- **Alternatives considered**: batch the postings (the append path does this);
  an external full-text engine (another dependency).
- **Decision**: runs inside the caller's transaction so imports and branches stay
  atomic, and the delete makes reindexing idempotent.
- **Benchmark**: `DatabaseBenchmarkTest` append and search phases.

## Batched message append

- **Algorithm**: One transaction; resolve the next sequence per conversation,
  insert messages, tokenize, cache term ids, and insert postings through seven
  reused prepared statements.
- **Location**: `storage.ConversationRepository.appendMessages`,
  `loadNextSequences`.
- **Inputs**: `N` messages, `P` postings, `V` distinct terms.
- **Time**: best, average, and worst `O(N + P + V)` plus one commit; amortized to
  a single transaction per batch.
- **Space**: `O(V + N)` for the term cache and sequence map.
- **Bottlenecks**: the single writer lock and the one commit for the whole batch.
- **Alternatives considered**: one transaction per message (more commits and
  fsyncs); bulk copy (more code for the same gain at this scale).
- **Decision**: one transaction, with term ids cached because uncommitted rows
  are not visible to later lookups inside the same transaction.
- **Benchmark**: `DatabaseBenchmarkTest` "append".

## Message pagination

- **Algorithm**: Keyset pagination by descending sequence for a conversation;
  offset pagination for the conversation list.
- **Location**: `storage.ConversationRepository.messages`,
  `ConversationRepository.list`.
- **Inputs**: page size `k`, cursor sequence, offset `o`, `n` rows.
- **Time**: `messages` is `O(log n + k)` on the `(conversation_id, sequence_no)`
  index at best, average, and worst. `list` is `O(o + k)` because `OFFSET`
  discards `o` rows.
- **Space**: `O(k)`.
- **Bottlenecks**: deep offsets in the conversation list; message paging has no
  such cost.
- **Alternatives considered**: offset for messages (slow deep in history);
  keyset for conversations (possible, not needed at current sizes).
- **Decision**: a sequence cursor for messages avoids loading full history; the
  offset list is acceptable because it is bounded by the UI page size.
- **Benchmark**: `DatabaseBenchmarkTest` "indexed pagination before (cold)" and
  "after (warm avg)".

## Context assembly

- **Algorithm**: Build the stable prefix from named components, apply the budget
  plan, add the summary and retrieved items, then scan history newest-first and
  keep each item that fits, deduplicated by hash.
- **Location**: `context.ContextBuilder.build`, `StablePrefix`, `CachePlan`;
  `context.ToolOutputCompactor`.
- **Inputs**: `h` history messages, `r` retrieved items, `f` files, `B` total
  text length, budget `T`.
- **Time**: best, average, and worst `O(B + h + r + f)` for counting and hashing,
  plus `O(components log components)` for the prefix signature map. Every byte
  is counted once, so amortized per byte it is `O(1)`.
- **Space**: `O(k)` selected strings, `O(h)` signatures in the seen set, plus the
  prefix text.
- **Bottlenecks**: token counting per message, hashing long text, and compacting
  large tool outputs. The prefix is re-serialized on every build.
- **Alternatives considered**: tokenize once and cache counts per message
  (possible future optimization); trust the provider total (supported through
  `knownPromptTokens`); summarize old history (the agent loop already does this
  past 12 messages with `IncrementalSummarizer`).
- **Decision**: deterministic prefix for prompt-cache reuse, newest-first
  selection, and hash dedupe; the budget is enforced before a message is added.
- **Benchmark**: `ComplexityBenchmarkTest` "context assembly (10000 messages,
  20 runs)".

## Agent loop

- **Algorithm**: A bounded loop: check cancel and deadline, build context, call
  the model, stream the answer, extract tool calls, authorize and execute each
  one (or delegate it to a subagent), checkpoint, repeat until the model returns
  no tool calls.
- **Location**: `agent.AgentExecutionTask.run`, `loadResumeState`,
  `authorizeAndExecute`, `saveCheckpoint`.
- **Inputs**: `I` iterations, `M` messages, `C` tool calls, timeout `t`.
- **Time**: best `O(B)` for a single turn with no tool calls; average
  `O(I·(B + M) + C·tool)`; worst is bounded by the budget's iteration, tool-call,
  and timeout limits. Model latency dominates and is not counted here.
- **Space**: `O(M + checkpoint)` plus the event log on disk.
- **Bottlenecks**: model round trips, rebuilding context every turn, and one
  checkpoint append per iteration. Summarization kicks in above 12 messages.
- **Alternatives considered**: a persistent context object (budgets change per
  turn); parallel tool execution (calls are sequential today); replanning every
  turn (the plan skeleton is stable for the run).
- **Decision**: hard budgets, resume by replaying the event log once, and
  idempotency keys that prevent a resumed run from repeating a tool call.
- **Benchmark**: no dedicated timing benchmark; covered by the end-to-end and
  coordinator tests.

## Subagent scheduling

- **Algorithm**: A fixed pool with a bounded queue; each submission becomes a
  tracked child handle that is completed exactly once, and the parent aggregates
  all child results under one lock.
- **Location**: `agent.subagent.SubagentManager.submit`, `cancel`, `aggregate`,
  `waitForIdle`; `agent.AgentCoordinator.submit`.
- **Inputs**: `S` submissions, `W = 4` workers, queue `Q = 16` (subagents) or
  `32` (agent runs), depth `d <= 2`.
- **Time**: best and average `O(1)` per submission; worst `O(S)` for aggregation
  and `cancelAll`; waiting is a blocking condition wait, not a spin.
- **Space**: `O(S + Q)` for handles and queued work.
- **Bottlenecks**: the single lock around the submission list and aggregation,
  and the bounded queue which rejects rather than growing.
- **Alternatives considered**: an unbounded cached pool (memory risk); one
  future per child (harder to cancel and aggregate); virtual threads (an opt-in
  elsewhere, capped at 64).
- **Decision**: fail fast when the queue is full, bound recursion by depth, and
  propagate the first child failure to the parent.
- **Benchmark**: `SubagentManagerTest` and `SubagentManagerBoundedResultsTest`.

## Streaming event decoding

- **Algorithm**: Read one UTF-8 line at a time into a bounded buffer, split each
  SSE line on its first colon, and assemble `event` and `data` fields until a
  blank line ends the event.
- **Location**: `provider.SseEventReader.nextEvent`,
  `provider.BoundedLineReader.readLine`.
- **Inputs**: stream bytes `C`, line length `l <= 256 KiB`.
- **Time**: best, average, and worst `O(C)`; amortized `O(1)` per byte because
  the underlying stream is buffered.
- **Space**: `O(256 KiB)` for a line or event plus an 8 KiB pushback buffer.
- **Bottlenecks**: byte-at-a-time `read()` on a buffered stream (amortized
  constant) and UTF-8 decoding per line.
- **Alternatives considered**: read everything then split (unbounded); a
  `Reader` with a char buffer (no byte-level cap).
- **Decision**: fixed caps fail loudly instead of growing memory; the same
  reader serves SSE and NDJSON.
- **Benchmark**: `BoundedLineReader` unit tests; no timing benchmark.

## Attachment storage

- **Algorithm**: Stream the source into a temp file while hashing with SHA-256,
  derive a content-addressed key, deduplicate by hash under a writer lock, move
  atomically, and record metadata in one transaction.
- **Location**: `storage.AttachmentStore.store`, `hash`, `deleteUnreferenced`.
- **Inputs**: file bytes `B`, `A` attachment rows, `F` files.
- **Time**: `store` and `hash` are `O(B)`; the dedupe lookup is `O(log A)` on the
  hash index. Garbage collection is `O(A log A + F)`.
- **Space**: `O(64 KiB)` buffer for streaming; `O(A + F)` during collection.
- **Bottlenecks**: disk I/O (the bytes are written once to a temp file and moved
  once) and the writer lock that covers dedupe, move, and insert together.
- **Alternatives considered**: load the file into memory to hash (rejected for
  large files); write directly to the target then dedupe (a concurrent garbage
  collector could delete the file).
- **Decision**: content-addressed, streamed, atomic move, collection under the
  writer lock, and path checks against the attachments root.
- **Benchmark**: `AttachmentProcessingBenchmarkTest` (large attachment within
  bounds).

## Schema migrations

- **Algorithm**: Load the ordered manifest, read applied versions and
  checksums, verify them, back up the database if anything is pending, then run
  each pending script in a transaction and record its version and checksum.
- **Location**: `storage.MigrationRunner.migrate`, `loadScripts`, `apply`,
  `idempotent`, `splitStatements`.
- **Inputs**: `V` scripts, `B` total SQL bytes, `S` statements, database size
  `D`.
- **Time**: best `O(B + V log V)` when nothing is pending (load and verify
  only); average and worst `O(B + V log V + D + S)` once a backup and the
  statements run.
- **Space**: `O(B + V)` for script text and version maps.
- **Bottlenecks**: the backup copy `O(D)`, SHA-256 checksums `O(B)`, and the
  per-statement idempotent rewrite.
- **Alternatives considered**: Flyway or Liquibase (extra dependency); one
  transaction for all scripts (H2 auto-commits DDL anyway).
- **Decision**: ordered manifest with sequential versions, checksum verification,
  idempotent DDL rewriting for interrupted runs, and a backup before pending
  work.
- **Benchmark**: `MigrationTest` and `MigrationPartialRecoveryTest`; no timing
  benchmark.
