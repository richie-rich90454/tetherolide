# Performance Results

Measured on Windows, JDK 25.0.1, during `mvn test` with
`src/test/java/com/tetherolide/performance/ComplexityBenchmarkTest.java`.
Timings are informational, not hard CI assertions.

| Workload | Conditions | Measured |
|---|---|---|
| Context assembly | 10,000 messages, 20 builds, 8,000-token budget | ~3.5-4.7 ms per build |
| Hash lookup vs linear scan | 20,000 entries, 2,000 lookups | ~0.3 ms vs ~38-59 ms |

Interpretation: hash-based deduplication and indexed retrieval avoid the large constant
factors of repeated linear scans. The context builder keeps the stable prefix unchanged
so provider-side prompt-cache prefixes remain reusable.

Not yet measured: heap/RSS at idle, 100,000-message history memory, allocation rate, GC
pauses, streaming throughput, database latency under stress, and cold/warm startup.
Provisional targets in `FULL_PLAN.md` remain unclaimed.
