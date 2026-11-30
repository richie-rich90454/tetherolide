# Runs every benchmark and budget test in one Maven invocation: CI needs one
# script to call. BudgetProbeTest is enabled here; the heavier 100k-memory
# probe stays gated by tetherolide.stress.memory and is skipped by default.
# No wall-clock assertion runs on shared CI.
#
# Usage, from the repository root:
#   powershell -File scripts/development/ci-benchmarks.ps1
#   pwsh -File scripts/development/ci-benchmarks.ps1

$ErrorActionPreference = "Stop"

# mvnw is checked in without the executable bit, so invoke it through bash on Unix.
$wrapper = if ($IsWindows -or $env:OS -eq "Windows_NT") { @(".\mvnw.cmd") } else { @("bash", "./mvnw") }
$tests = "ComplexityBenchmarkTest,MemoryBenchmarkTest,DatabaseBenchmarkTest,BudgetProbeTest,MemoryBudgetProbe"

& $wrapper -B test "-Dtest=$tests" "-Dtetherolide.budget.enabled=true"
if ($LASTEXITCODE -ne 0) {
    throw "Benchmark or budget test failed with exit code $LASTEXITCODE (see Maven output above)."
}

Write-Host "All benchmark and budget tests passed."
