# Runs every benchmark and budget test, compares the results with the recorded
# baseline, then runs the one-million-message persistence workload. CI needs one
# script to call. Both budget probes are enabled here; the 100k-memory probe
# asserts its 20 MiB budget without timing.
#
# The baseline is only read here: -WriteBaseline belongs to manual runs and is
# never passed in CI.
#
# Usage, from the repository root:
#   powershell -File scripts/development/ci-benchmarks.ps1
#   pwsh -File scripts/development/ci-benchmarks.ps1
#   pwsh -File scripts/development/ci-benchmarks.ps1 -PercentLimit 0.50 -DeviationLimit 4

[CmdletBinding()]
param(
    # Allowed slowdown over the baseline mean before a metric counts as a regression.
    [double]$PercentLimit = 0.50,
    # Allowed slowdown in baseline standard deviations (only applies when stdev > 0).
    [double]$DeviationLimit = 3.0
)

$ErrorActionPreference = "Stop"

$tests = "ComplexityBenchmarkTest,MemoryBenchmarkTest,DatabaseBenchmarkTest,BudgetProbeTest,StartupBenchmarkTest,AgentThroughputBenchmarkTest,StreamingThroughputBenchmarkTest,ExecutorRuntimeBenchmarkTest,AttachmentProcessingBenchmarkTest,AllocationGcBenchmarkTest,OverheadAttributionBenchmarkTest,WarmIdleBenchmarkTest"

function Invoke-MavenTest([string[]]$Arguments) {
    # Out-Host keeps Maven's output off the function pipeline, so the caller
    # receives only the exit code.
    if ($IsWindows -or $env:OS -eq "Windows_NT") {
        & .\mvnw.cmd -B test @Arguments | Out-Host
    }
    else {
        # Keep bash as the executable and pass ./mvnw as its argument. A combined
        # command string is interpreted as one unresolvable command name by pwsh.
        & bash ./mvnw -B test @Arguments | Out-Host
    }
    return $LASTEXITCODE
}

if ((Invoke-MavenTest @("-Dtest=$tests", "-Dtetherolide.budget.enabled=true", "-Dtetherolide.stress.memory=true", "-Dtetherolide.benchmark.enabled=true")) -ne 0) {
    throw "Benchmark or budget test failed (see Maven output above)."
}

# A fixed heap keeps H2's page cache from scaling with the runner's RAM, so the
# 20 MiB history budget is measured under the same conditions everywhere.
if ((Invoke-MavenTest @("-Dtest=MemoryBudgetProbe", "-Dtetherolide.stress.memory=true", "-DargLine=-Xmx384m")) -ne 0) {
    throw "Memory budget probe failed (see Maven output above)."
}

Write-Host "All benchmark and budget tests passed."

# Statistical comparison against the recorded baseline. A metric fails when it
# is slower than the baseline mean beyond the percentage limit, or beyond the
# deviation limit when the baseline records a non-zero standard deviation.
& (Join-Path $PSScriptRoot "compare-benchmarks.ps1") `
    -Current "target/surefire-reports" `
    -Baseline (Join-Path $PSScriptRoot "performance-baseline.json") `
    -PercentLimit $PercentLimit `
    -DeviationLimit $DeviationLimit
if ($LASTEXITCODE -ne 0) {
    throw "Benchmark regression check failed with exit code $LASTEXITCODE (see comparison output above)."
}

if ($IsWindows -or $env:OS -eq "Windows_NT") {
    & .\mvnw.cmd -B test "-Dtest=HistoryStressTest" "-Dtetherolide.stress.messages=1000000"
}
else {
    & bash ./mvnw -B test "-Dtest=HistoryStressTest" "-Dtetherolide.stress.messages=1000000"
}
if ($LASTEXITCODE -ne 0) {
    throw "One-million-message persistence stress test failed with exit code $LASTEXITCODE (see Maven output above)."
}

Write-Host "One-million-message persistence stress test passed."
