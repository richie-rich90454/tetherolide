# Runs every benchmark and budget test, followed by the one-million-message
# persistence workload. CI needs one script to call. Both budget probes are
# enabled here. The 100k-memory probe asserts its 20 MiB budget without timing.
#
# Usage, from the repository root:
#   powershell -File scripts/development/ci-benchmarks.ps1
#   pwsh -File scripts/development/ci-benchmarks.ps1

$ErrorActionPreference = "Stop"

$tests = "ComplexityBenchmarkTest,MemoryBenchmarkTest,DatabaseBenchmarkTest,BudgetProbeTest,MemoryBudgetProbe,StartupBenchmarkTest,AgentThroughputBenchmarkTest,StreamingThroughputBenchmarkTest,ExecutorRuntimeBenchmarkTest,AttachmentProcessingBenchmarkTest,AllocationGcBenchmarkTest,OverheadAttributionBenchmarkTest,WarmIdleBenchmarkTest"

if ($IsWindows -or $env:OS -eq "Windows_NT") {
    & .\mvnw.cmd -B test "-Dtest=$tests" "-Dtetherolide.budget.enabled=true" "-Dtetherolide.stress.memory=true" "-Dtetherolide.benchmark.enabled=true"
}
else {
    # Keep bash as the executable and pass ./mvnw as its argument. A combined
    # command string is interpreted as one unresolvable command name by pwsh.
    & bash ./mvnw -B test "-Dtest=$tests" "-Dtetherolide.budget.enabled=true" "-Dtetherolide.stress.memory=true" "-Dtetherolide.benchmark.enabled=true"
}
if ($LASTEXITCODE -ne 0) {
    throw "Benchmark or budget test failed with exit code $LASTEXITCODE (see Maven output above)."
}

Write-Host "All benchmark and budget tests passed."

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
