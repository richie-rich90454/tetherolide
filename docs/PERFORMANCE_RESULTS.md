# Performance Results

Measured on Windows, JDK 25.0.1, during `mvn test` with
`src/test/java/com/tetherolide/performance/ComplexityBenchmarkTest.java`.
Timings are informational, not hard CI assertions.

| Workload | Conditions | Measured |
|---|---|---|
| Context assembly | 10,000 messages, 20 builds, 8,000-token budget | ~3.5-4.7 ms per build |
| Hash lookup vs linear scan | 20,000 entries, 2,000 lookups | ~0.3 ms vs ~38-59 ms |
| Bulk message append | 2,000 messages, one batched transaction | 106,497 ms before, 651 ms after (about 160x) |

Interpretation: hash-based deduplication and indexed retrieval avoid the large constant
factors of repeated linear scans. The context builder keeps the stable prefix unchanged
so provider-side prompt-cache prefixes remain reusable. Bulk writes now use one transaction
and reusable prepared statements instead of one disk sync per message; single-message
appends remain durable for chat.

Additional reproducible workloads were added:

```text
.\mvnw.cmd test "-Dtest=MemoryBenchmarkTest,DatabaseBenchmarkTest"
powershell -File scripts/benchmark/profile.ps1 -Seconds 30
powershell -File scripts/benchmark/memory.ps1 -Seconds 20 -Heap 256m
```

The stress suite also reports a 50-message indexed page read in roughly 24 ms on this machine
(`-Dtetherolide.stress.messages` controls corpus size).

Not yet measured: steady-state idle heap/RSS, allocation rate, GC pauses, streaming throughput,
cold/warm startup, and packaged-runtime overhead. Provisional targets in `FULL_PLAN.md` remain
unclaimed until those measurements exist.
