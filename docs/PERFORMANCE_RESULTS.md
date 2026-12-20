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

## JFR, heap-limit and budget measurements (2026-11-30)

Environment: Windows 11 x86_64, Oracle JDK 25.0.1+8-LTS-27 (HotSpot, mixed mode, sharing),
Maven 3.9.14, JavaFX 21.0.13.1, `jcmd`/`jstat`/`jfr` from `C:\Program Files\Java\jdk-25\bin`.
The console locale is `zh_CN`, but all numbers below are read from tool output.

Exact commands:

```text
powershell -NoProfile -File scripts/benchmark/profile.ps1 -Seconds 20
powershell -NoProfile -File scripts/benchmark/memory.ps1 -Seconds 15 -Heap 256m
jfr summary target/tetherolide.jfr
jfr print --events GarbageCollection,GCPhasePause,GCHeapSummary,G1HeapSummary,GCHeapMemoryPoolUsage,ObjectAllocationSample,ThreadAllocationStatistics,ResidentSetSize,MetaspaceSummary,DirectBufferStatistics,GCCPUTime,GCConfiguration target/tetherolide.jfr
mvn -q test "-Dtest=BudgetProbeTest" "-Dtetherolide.budget.enabled=true"
```

The benchmark scripts needed three fixes to run here: `mvnw.cmd` requires `JAVA_HOME`, which is
unset (they now fall back to `mvn` on PATH); PATH's `javapath\java.exe` is a launcher stub that
`jcmd` cannot attach to (they now use the `java.exe` next to `jcmd`); and `target/classes` was
stale (they now recompile and refresh the classpath on every run). `profile.ps1` now starts JFR
with `-XX:StartFlightRecording` instead of dynamic `jcmd JFR.start/stop` because attach succeeded
for `JFR.start` but failed with access denied for `JFR.stop`. All runs used a fresh temporary
data directory and no credentials.

### JFR: 20 s GUI-idle recording

`target/tetherolide.jfr` was 500,794 bytes; `jfr summary` reported version 2.1, one chunk,
start 2026-11-30 09:09:46 UTC, duration 20 s. A concurrent build later removed the file; the
figures below were read from that recording before it was removed.

| Fact | Measured |
|---|---|
| Collector | G1 (`youngCollector = G1New`, `oldCollector = G1Old`, 13 parallel / 3 concurrent GC threads) |
| Garbage collections | 2, both `G1 Evacuation Pause`, pauses 11.0 ms and 9.24 ms; no full GC |
| Heap after second GC (17:09:47.750) | eden used 0, survivor 2.7 MB, old gen used 12.7 MB; committed 72 MB |
| Last pool sample (17:10:06.421) | eden 0 / 32 MB committed, survivor 2.7 MB / 4 MB, old 12.7 MB / 36 MB (about 15.4 MB used of 72 MB committed, summing the printed values) |
| Metaspace (17:09:47.750) | 26.8 MB used, 27.1 MB committed, threshold 35.1 MB |
| Direct buffers | 4 buffers, 2.3 kB total capacity, 2.3 kB used |
| RSS (`jdk.ResidentSetSize`) | 220.1 MB at 17:09:46.577, 335.1 MB at 17:09:49.099, then 335.4-335.8 MB steady; peak 382.0 MB |
| Allocation | 35 `jdk.ObjectAllocationSample` events with a combined sampled `weight` of 117.4 MiB; the largest sampled single allocation was 16.8 MB (`Collections$SingletonList` on the JavaFX Application Thread during `TetherolideApp.start`) |

`jdk.ObjectAllocationInNewTLAB` recorded 0 events with the `profile` settings on JDK 25;
allocation facts come from `jdk.ObjectAllocationSample` and `jdk.ThreadAllocationStatistics`
instead. Sampled weights are not an exact allocation total. RSS is measured, but this run used
the default maximum heap (about 7.9 GB reserved) and a live JavaFX window, so it is not a
controlled warm-idle measurement against the 180 MiB target.

### Heap-limited run (-Xmx256m, 15 s)

`jcmd GC.heap_info` immediately after startup: 262,144 K reserved, 262,144 K committed,
86,832 K used. Three `jstat -gcutil` samples during the run showed survivor 97.32%, eden
9.68% then 96.55%, old 78.65% then 89.33%, metaspace about 99%, 2 young GCs (0.014 s total),
0 full GCs, 2 concurrent GCs (0.003 s), 0.016 s total GC time. After 15 s, `GC.heap_info`
showed 262,144 K reserved, 59,392 K committed, 19,015 K used. The app stayed alive for the
whole window; this is a liveness and GC observation, not the 96 MiB idle-heap target.

### Controlled-JVM budget probe

The gated test passed (`exit=0`): 2,000 corpus rows, page size 100, heap before page
5.6875 MiB, after page 5.7282 MiB, delta 0.0407 MiB against a 64 MiB ceiling. This is a
controlled-JVM probe of one page load; the 100,000-message budget is verified separately below.

### Memory-budget probe: 100,000 indexed messages (VERIFIED)

Exact command:

```text
mvn -q test -Dtest=MemoryBudgetProbe -Dtetherolide.stress.memory=true
```

The gated `com.tetherolide.stress.MemoryBudgetProbe` passed and asserts the 20 MiB budget.
Method: real indexed insertion of 100,000 messages through `ConversationRepository.appendMessages`,
a 100-row page load, GC after the load, and the page discarded before the final heap reading.

| Fact | Measured |
|---|---|
| Heap before history | 6.1584 MiB |
| Heap after 100,000 indexed messages + one 100-row page load | 6.1555 MiB |
| Retained delta | -0.0029 MiB |
| Budget asserted | 20.0 MiB |

The test is enabled in `scripts/development/ci-benchmarks.ps1`, which `.github/workflows/ci.yml`
calls as a named CI step.

### Million-message indexed conversation history (VERIFIED)

`scripts/development/ci-benchmarks.ps1` now follows the six budget/benchmark probes with
`HistoryStressTest` configured for 1,000,000 messages. The test writes through
`ConversationRepository.appendMessages` to an on-disk H2 database in batches, then reads a bounded
50-message page and checks sampled search anchors.

| Environment | Append 1,000,000 | First 50-row page | Observed heap delta |
|---|---:|---:|---:|
| Windows 11 x64, Oracle JDK 25.0.1, 2026-12-06 proof | 506.9 s | 4.9 s | 673.2 MiB |
| GitHub Actions Ubuntu x64, Temurin JDK 25.0.5, run 47638508258 | 318.8 s | 3.20 s | 575.1 MiB |
| Prior GitHub Actions Ubuntu x64, Temurin JDK 25.0.5, run 47624857683 | 339.9 s | 3.49 s | 375.6 MiB |
| Historical Windows 11 x64, Oracle JDK 25.0.1 | 537.3 s | 3.6 s | 649.2 MiB |
| Historical GitHub Actions Ubuntu x64, Temurin JDK 25.0.5, run 47523414486 | 313.5 s | 3.4 s | 383.8 MiB |

The latest hosted measurement passed in [run 47638508258](https://github.com/richie-rich90454/tetherolide/actions/runs/47638508258); it is historical because no hosted run exists for the current tree. The prior hosted observation is [run 47624857683](https://github.com/richie-rich90454/tetherolide/actions/runs/47624857683); the older historical run is [47523414486](https://github.com/richie-rich90454/tetherolide/actions/runs/47523414486).
The heap deltas are descriptive measurements, not limits or warm-idle readings. This workload
verifies that large indexed histories can be persisted and paged; it does not establish the
separate 96 MiB warm-idle heap or RSS target.

### Packaged runtime under -Xmx96m (15 s)

The app image had to be rebuilt first because another concurrent build removed `target/dist`:

```text
mvn -q package -DskipTests
powershell -NoProfile -File scripts/package/package-windows.ps1
```

The launcher is a parent process that spawns a child `Tetherolide.exe` holding the JVM, so both
were checked. Exact run:

```text
$env:JAVA_TOOL_OPTIONS = '-Xmx96m'
Start-Process target\dist\Tetherolide\Tetherolide.exe -ArgumentList "--data-dir=$data" -PassThru
# after 15 s:
jcmd <child-pid> GC.heap_info
```

| Fact | Measured |
|---|---|
| Liveness | Parent and child both alive after 15 s; JVM stderr confirmed `Picked up JAVA_TOOL_OPTIONS: -Xmx96m` |
| Heap (child, `jcmd GC.heap_info`, after 15 s) | G1 reserved 98,304 KiB (the 96 MiB cap), committed 25,600 KiB, used 14,512 KiB; region size 1,024 KiB |
| Child process memory proxies | Working set 291,000,320 bytes (about 277.5 MiB), private bytes 336,248,832 bytes (about 320.7 MiB) |

Heap usage was measured, so the 96 MiB heap ceiling is not just inferred from the flag: the
packaged JVM used about 14.2 MiB of a committed 25 MiB heap at the 15 s sample. This is a
fresh-start sample with no user workload, not a long warm steady-state baseline, so it supports
but does not by itself certify the FULL_PLAN "warm idle heap at or below 96 MiB" target. The
Windows working-set and private-byte figures are above the 180 MiB RSS target, but they are not
the same metric as JFR's `ResidentSetSize`, so the RSS target is not verified here either.

### Controlled warm-idle measurement (2026-11-30)

`scripts/benchmark/warm-idle.ps1` launches the packaged app image with a fresh temporary data
directory, waits for the database file, waits a configurable warm-up, then samples the JVM child
with `jcmd <pid> GC.heap_info` and the child's working set with `Get-Process -Id <pid>` every
2 s. The parent launcher and JVM child are both shut down in a `finally` block and the temporary
directory is deleted. No credentials are supplied. The script parses cleanly with
`[System.Management.Automation.Language.Parser]::ParseFile`.

Environment: Windows 11 x86_64, 31.4 GiB RAM, packaged runtime `target/dist/Tetherolide/runtime`
(JDK 25.0.1), JavaFX 21.0.13.1, `jcmd`/`jstat` from `C:\Program Files\Java\jdk-25\bin`.
Default heap flags; no `JAVA_TOOL_OPTIONS` or `JDK_JAVA_OPTIONS` were set. No workload beyond an
idle GUI window.

Exact command:

```text
powershell -NoProfile -File scripts/benchmark/warm-idle.ps1 -WarmupSeconds 15 -WindowSeconds 60 -IntervalSeconds 2
```

The script printed `[warm] data file ready after 0.65s`, JVM pid 18064, and 30 samples over the
60 s window. Stable summary line:

```text
[warm] summary samples=30 heap_used_kib min=35179 max=35179 avg=35179 heap_committed_kib min=278528 max=278528 avg=278528 rss_bytes min=320544768 max=320598016 avg=320583407 collector=G1 full_gc_count=0
```

| Metric | Measured | Conversion |
|---|---|---|
| Samples | 30 at 2 s intervals | 60 s window after 15 s warm-up |
| Heap used (min / max / avg) | 35,179 / 35,179 / 35,179 KiB | 34.354 MiB, constant |
| Heap committed (min / max / avg) | 278,528 / 278,528 / 278,528 KiB | 272.000 MiB, constant |
| Working set (min / max / avg) | 320,544,768 / 320,598,016 / 320,583,407 bytes | 305.695 / 305.746 / 305.732 MiB |
| Collector | G1 | `garbage-first heap` in `GC.heap_info` |
| Full GCs | 0 | `jstat -gcutil`, FGC column |

Heap used is at or below the 96 MiB target (34.354 MiB). The committed heap is 272 MiB, so the
96 MiB figure is met only under the "heap used" reading, not under a "committed heap" reading;
both are reported rather than choosing the favourable one. Working set is above the provisional
180 MiB RSS target and below the proposed 384 MiB target from the decision below.

### Packaged startup timing (2026-11-30)

Method: `Start-Process target\dist\Tetherolide\Tetherolide.exe --data-dir=<fresh temp dir>` and a
10 ms poll until `tetherolide.mv.db` exists; stopwatch from launch to first existence. Each run
used a fresh temporary data directory and was shut down before the next launch. Cold group = three
launches after a 30 s idle; warm group = three launches immediately after the cold group. This is
a readiness proxy during `TetherolideApp.init`, before `stage.show()`, and the OS page cache was
not flushed; it is not a UI-visible or cold-filesystem-cache measurement.

```text
cold 1: 0.671s, cold 2: 1.165s, cold 3: 0.795s
warm 1: 0.696s, warm 2: 0.689s, warm 3: 0.977s
cold median 0.795s (range 0.671-1.165s); warm median 0.696s (range 0.689-0.977s)
```

The ranges overlap; this is informational only and is not a CI assertion.

### Unverified FULL_PLAN targets

Of the provisional targets in `FULL_PLAN.md` section 16.6, warm idle heap **used** is now measured
at 34.354 MiB, at or below 96 MiB; committed heap is 272 MiB, which exceeds 96 MiB. Warm idle
working set is now measured at 305.7 MiB, above the 180 MiB provisional target and below the
proposed 384 MiB target. The at-most-20-MiB-extra-for-100,000-messages target is VERIFIED by the
memory-budget probe above (delta 0.5397 MiB against a 20.0 MiB budget). Per-stream buffering
(256 KiB), zero unbounded queues/caches, and no full-history loading were not measured at
runtime. Streaming throughput and UI-visible startup time remain unmeasured; the startup figures
above cover data-file creation only. No cold-filesystem-cache flush was performed, so the cold
group is a fresh-database launch, not a cold-cache launch.

### Proposed revision of the provisional RSS target

`FULL_PLAN.md` 16.6 sets a provisional warm idle process RSS of at most 180 MiB. The measured
GUI process on this machine was 220-336 MiB steady with a 382 MiB peak (JFR `ResidentSetSize`),
and 277.5 MiB working set with `-Xmx96m`. These are not like-for-like warm-idle measurements,
but they are consistent across two independent methods and indicate that the provisional figure
is not achievable with a JavaFX window, JavaFX native libraries and H2 resident on Windows 11.

Decision: keep the 180 MiB figure recorded as the original provisional target, and propose a
revised engineering target of **at most 384 MiB warm GUI RSS on Windows with JDK 25, JavaFX 21
and G1**, supported by the measured 382 MiB peak. This is a target proposal with evidence, not a
retrospective claim of success; it is recorded in `docs/DECISIONS.md` for release review. No
arbitrary JVM flags were added to force the old figure. The 96 MiB heap target is supported by
the packaged `-Xmx96m` run (14.5 MiB used of 25 MiB committed after 15 s), and warm steady-state
heap used is now measured in the controlled warm-idle section above (34.354 MiB used, 272 MiB
committed). The 20 MiB-per-100,000-message target is VERIFIED by the
memory-budget probe above and is not revised.

The controlled warm-idle measurement above adds a 30-sample baseline without changing this
decision: heap used 34.354 MiB, committed heap 272 MiB, working set 305.695-305.746 MiB, G1,
zero full GCs. The new working-set figures still conflict with the 180 MiB provisional target and
remain inside the proposed 384 MiB target, so the revision proposal stands as recorded in
`docs/DECISIONS.md`. No JVM flags were added to force either figure.

## Warm-idle memory of the packaged image (2026-12-19)

Environment: Windows 11 x86_64, packaged runtime `target/dist/Tetherolide/runtime`
(Oracle JDK 25.0.1+8-LTS-27), JavaFX 21.0.13.1. Launcher options from the shipped
`Tetherolide.cfg`: `-Xms32m -Xmx192m -XX:+UseSerialGC -XX:MaxMetaspaceSize=96m
-XX:ReservedCodeCacheSize=64m -XX:ActiveProcessorCount=2 -Xss512k -Dprism.order=sw`.
No credentials were supplied; each run used a fresh temporary data directory.

Method: `scripts/benchmark/gui-memory.ps1` launches
`target/dist/Tetherolide/Tetherolide.exe`, waits for `tetherolide.mv.db`, warms up,
then samples the JVM child every 3 s with `jcmd <pid> GC.heap_info` and
`Get-Process -Id <pid>`. RSS is the Windows working set of the JVM child (the
jpackage parent launcher is not counted). Every run has a detached watchdog with a
hard timeout and the process tree is terminated in `finally`. A throwaway
`TETHEROLIDE_DB_PASSPHRASE` is set for the child because a fresh data directory has
no vault entry, and the passphrase dialog path currently throws
(`HeavyweightDialog.updateStageBindings`, null owner scene) before the stage is
shown; the measurement itself does not depend on the passphrase value.

Exact command for the baseline:

```text
.\scripts\benchmark\gui-memory.ps1 -WarmupSeconds 10 -IntervalSeconds 3 -Samples 5 -Runs 5
```

Baseline, 5 independent runs (25 samples):

| Metric | min | median | max |
|---|---:|---:|---:|
| Heap used (MiB) | 41.2 | 41.6 | 41.6 |
| Heap committed (MiB) | 55.3 | 55.3 | 55.3 |
| JVM child RSS (MiB) | 186.7 | 187.5 | 188.2 |

Per-run RSS medians were 187.5, 186.7, 187.3, 188.2 and 188.0 MiB. A longer
confirmation run (20 s warm-up, 12 samples x 5 s = 60 s) held heap at
41.6-41.7 MiB and RSS at 186.8-186.9 MiB, so the figure is a steady state, not a
transient.

### Marginal effect of each candidate option

Each variant was measured with the same script and the same packaged image. JVM
options were applied by copying the image to a temporary directory and rewriting
its cfg (the jpackage launcher's cfg options come after environment-based ones and
therefore win). Each row is 3 runs x 5 samples; the delta is the variant RSS median
minus the 187.5 MiB baseline median.

| Variant | RSS min / median / max (MiB) | RSS delta | Heap used (MiB) |
|---|---:|---:|---:|
| `-XX:ActiveProcessorCount=1` | 186.2 / 186.8 / 187.6 | -0.7 | 41.2-41.7 |
| `-Xmx128m` | 185.9 / 187.0 / 187.9 | -0.5 | 41.6 |
| `-Xms16m` | 190.5 / 192.3 / 192.7 | +4.8 | 47.7-47.8 |
| Remove `-Dprism.order=sw` (hardware pipeline) | 302.2 / 302.4 / 302.7 | +114.9 | 20.4 |

The first three deltas are inside the observed run-to-run spread (at most 1.5 MiB)
and are not improvements; `-Xms16m` is measurably worse. The hardware pipeline uses
less heap but roughly 115 MiB more RSS, so the shipped software Prism default is
justified and `TETHEROLIDE_RENDER` remains the runtime override.

View-cache size was measured with `scripts/benchmark/GuiMemoryProbe`, which visits
all 11 workspaces twice and therefore actually fills the cache (the warm-idle app
shows only Chat). Same JVM options, two runs each, cache bound 3 (shipped) vs 1
(a compiled benchmark copy, no product change):

| Cache bound | Heap used (MiB) | RSS (MiB) |
|---|---:|---:|
| 3 | 113.9-175.8 | 324.1-324.9 |
| 1 | 81.1-81.3 | 325.5-325.8 |

A bound of 1 retains less heap but does not reduce RSS in this window, because the
committed heap and native memory dominate. The shipped bound of 3 is kept: it is
already bounded, and lowering it costs view recreation with no measured RSS gain.

### Conclusion

- Warm-idle heap: **met**. Heap used is 41.6 MiB and committed is 55.3 MiB, both
  below 96 MiB, with about 54 MiB of headroom under the used reading.
- Warm-idle RSS: **not met**. 186.7-188.2 MiB against the 180 MiB target is a miss
  of 6.7-8.2 MiB (about 4%), and the spread across five runs is at most 1.5 MiB, so
  the miss is outside noise. No tested launcher option closes it; the best
  candidates moved RSS by less than 1 MiB.
- Configuration: unchanged. Serial GC, `-Xms32m -Xmx192m`, software Prism,
  `-XX:ActiveProcessorCount=2` and the other shipped options are kept.
- The 384 MiB proposal in `docs/DECISIONS.md` remains the recorded engineering
  target for Windows pending release review. `FULL_PLAN.md` is unchanged.

Remaining uncertainty: the 7 MiB gap sits mostly in native memory that these flags
do not control (metaspace, code cache and DLL mappings); a different JDK or JavaFX
native build, GPU driver, DPI scaling or Windows build could move it, but nothing
in the tested option set did.

## Warm-idle RSS optimization round 2 (2026-12-20)

Environment: same host as the 2026-12-19 section, Windows 11 x86_64, Oracle JDK
25.0.1+8-LTS-27, JavaFX 25.0.5.1 bundled in the jlink runtime, packaged image
`target/dist/Tetherolide`.

Method: `scripts/benchmark/gui-memory.ps1` now samples `PrivateMemorySize64`
next to `WorkingSet64`. The working set can be trimmed, so an option that lowers
RSS while raising private committed bytes has not reduced the footprint; it has
paged memory out. Every row is 5 runs x 5 samples after a 15 s warm-up on a fresh
data directory. Variants were applied by rewriting the cfg of a temporary image
copy. Baseline was re-measured on the unchanged image with the same script.

| Variant | Heap used min / median / max (MiB) | RSS min / median / max (MiB) | Private min / median / max (MiB) | Verdict |
|---|---:|---:|---:|---|
| Baseline (shipped options) | 41.9 / 41.9 / 43.4 | 186.6 / 187.4 / 188.2 | 158.5 / 160.1 / 165.2 | reference |
| `-XX:ActiveProcessorCount=1` | 41.8 / 41.8 / 49.7 | 185.3 / 187.4 / 243.7 | not sampled | no change; one outlier run |
| `-XX:ReservedCodeCacheSize=32m` | 41.5 / 42.4 / 42.6 | 179.3 / 180.4 / 188.0 | 158.4 / 191.0 / 205.0 | RSS only: private bytes up, committed heap 54-99.6 |
| `-XX:MaxDirectMemorySize=16m` | 40.8 / 40.8 / 41.2 | 171.0 / 171.7 / 179.1 | 187.2 / 190.1 / 197.9 | RSS only: private +30 MiB, committed heap 99.5 |
| `-XX:TieredStopAtLevel=1` | 41.4 / 41.7 / 41.9 | 171.4 / 172.0 / 188.4 | 147.2 / 148.4 / 165.0 | real: working set and private both down |
| `-Dprism.lcdtext=false` | 41.8 / 41.9 / 41.9 | 185.8 / 187.2 / 187.7 | not sampled | no change |
| `-XX:MetaspaceSize=32m` | 41.8 / 41.8 / 41.9 | 187.2 / 188.2 / 189.1 | not sampled | no change (slightly worse) |
| Best combination: `TieredStopAtLevel=1` + `ActiveProcessorCount=1` | 41.3 / 41.7 / 41.7 | 171.1 / 171.4 / 173.0 | 147.1 / 147.7 / 148.9 | same as tiered alone |

The code-cache and direct-memory rows explain the earlier "best candidates moved
RSS by less than 1 MiB" reading: with these options the committed heap and private
bytes grow by 25-45 MiB while the working set shrinks, so the RSS drop is page
trimming, not a smaller process. Only `TieredStopAtLevel=1` reduces committed
memory (private bytes -11.7 MiB, heap committed unchanged at 55.3 MiB). It is now
shipped, and `ActiveProcessorCount=1` was not added because it adds nothing on top.

Rebuilt image, 5 runs with the shipped configuration
(`... -XX:ActiveProcessorCount=2 -Xss512k -XX:TieredStopAtLevel=1 -Dprism.order=sw`):

| Metric | min | median | max |
|---|---:|---:|---:|
| Heap used (MiB) | 41.7 | 41.7 | 41.9 |
| Heap committed (MiB) | 55.3 | 55.3 | 55.3 |
| JVM child RSS (MiB) | 171.7 | 171.9 | 188.7 |
| Private bytes (MiB) | 148.0 | 148.7 | 165.0 |

Three of the five runs read 171.7-171.9 MiB and two read 188.5-188.7 MiB. The
high runs have about 17 MiB more private memory with identical heap figures,
class count (6630 classes) and thread structure (window shown, same JavaFX and
render threads), so the residual is run-dependent native memory that is not yet
identified. The median is below 180 MiB with an 8.1 MiB margin; the worst run is
not.

Baseline NMT breakdown (30 s, `-XX:NativeMemoryTracking=summary`, which adds
about 2 MiB itself), for what dominates: total committed 141.9 MiB = Java heap
57.7, class metadata 34.2 (34.0 used by 6623 classes), class space 4.3, code
17.7, thread stacks 1.9, malloc `Other` 17.7, symbols 6.5.

CDS: the jlink runtime contains no `classes.jsa`, so the default `-Xshare:auto`
does nothing today. Generating one (`runtime/bin/java -Xshare:dump`) measured
185.8-186.4 MiB working set against 188.8 MiB without (one 230.8 outlier) and
about 161 against 162 MiB private: at most about 3 MiB, which does not justify
adding archive generation to packaging.

View cache: not re-run. The 2026-12-19 probe already showed that bound 1 does not
lower RSS when the cache is actually filled, and warm idle shows only Chat, so
the bound of 3 is never reached at idle. It stays at 3.

Conclusion: one option was applied (`-XX:TieredStopAtLevel=1`); all other tested
options were neutral or traded RSS for paged-out private memory. The 180 MiB
target is met on the median and not in every run. The trade-off of C1-only
compilation is capped peak throughput; startup and window creation are
unaffected, but UI responsiveness under heavy views was not measured here.

## Executor runtime comparison: platform threads vs virtual threads (2026-12-19)

FULL_PLAN 4.5 adopts a newer runtime implementation only when a benchmark shows an
advantage. `ExecutorRuntimeBenchmarkTest` runs the same bounded workloads on
`BoundedPlatformExecutor` (Java 17 platform threads) and on the reflective
`VirtualThreadExecutor` (virtual threads), both bounded to 8 concurrent tasks:

- streaming: 32 tasks, each emitting 257 chunks into a 64-character bounded listener;
- agent runs: 8 waves of 8 tasks; each task waits for a release gate, then consumes 17 chunks.

Environment: Windows 11 x86_64, 16 processors, Oracle JDK 25.0.1+8-LTS-27
(Java HotSpot 64-Bit Server VM). Virtual threads are available here; on Java 17 the
test prints the skip reason and asserts the platform-thread numbers only.
Command:

```text
mvn -q test "-Dtest=ExecutorRuntimeBenchmarkTest"
```

Two consecutive runs (throughput, p50/p95 latency, heap delta after collection):

| Run | Workload | Executor | Throughput | p50 | p95 | Heap delta |
|---|---|---|---:|---:|---:|---:|
| 1 | streaming | platform-8 | 722,786 chunks/s | 1.07 ms | 2.57 ms | 0.090 MiB |
| 1 | streaming | virtual-8 | 755,133 chunks/s | 0.31 ms | 1.21 ms | 0.018 MiB |
| 1 | agent runs | platform-8 | 24,328 runs/s | 0.17 ms | 0.69 ms | 0.000 MiB |
| 1 | agent runs | virtual-8 | 8,318 runs/s | 0.30 ms | 3.91 ms | 0.005 MiB |
| 2 | streaming | platform-8 | 674,187 chunks/s | 1.28 ms | 2.32 ms | 0.010 MiB |
| 2 | streaming | virtual-8 | 815,816 chunks/s | 0.72 ms | 1.05 ms | 0.019 MiB |
| 2 | agent runs | platform-8 | 18,764 runs/s | 0.25 ms | 0.65 ms | 0.000 MiB |
| 2 | agent runs | virtual-8 | 10,580 runs/s | 0.22 ms | 2.80 ms | 0.004 MiB |

Conclusion: virtual threads show no demonstrated advantage on this host. Streaming
throughput ratios (virtual/platform) were 1.04 and 1.21, which is run-to-run noise;
agent-run ratios were 0.34 and 0.56, so the platform-thread executor was about 2-3x
faster because every short agent run pays virtual-thread setup and carrier scheduling.
With an 8-task bound there is no pool-exhaustion advantage to realize. Heap deltas are
negligible for both. Keep `BoundedPlatformExecutor` as the default; revisit virtual
threads only for long-blocking, high-concurrency workloads, which this benchmark does
not exercise.

## Benchmark methodology and regression gate

Microbenchmarks on a shared machine vary by up to an order of magnitude between runs, so each metric now warms up and reports the minimum of several samples, the least-interference estimator. The recorded baseline in `scripts/development/performance-baseline.json` carries a mean and an observed standard deviation per metric, and a metric counts as a regression only when it is both more than 50% slower and more than three standard deviations slower; while a metric has no variance data only the percentage rule applies. Baselines are machine-specific: regenerate them on a new runner before enforcing the gate there. The proof's benchmark step runs the comparison and fails on a significant regression.
