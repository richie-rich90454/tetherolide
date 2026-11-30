# Runs every benchmark and budget test in one Maven invocation: CI needs one
# script to call. Both budget probes are enabled here. The 100k-memory probe
# asserts the 20 MiB history budget but makes no wall-clock assertion.
#
# Usage, from the repository root:
#   powershell -File scripts/development/ci-benchmarks.ps1
#   pwsh -File scripts/development/ci-benchmarks.ps1

$ErrorActionPreference = "Stop"

# mvnw is checked in without the executable bit, so invoke it through bash on Unix.
$wrapper = if ($IsWindows -or $env:OS -eq "Windows_NT") { @(".\mvnw.cmd") } else { @("bash", "./mvnw") }
$tests = "ComplexityBenchmarkTest,MemoryBenchmarkTest,DatabaseBenchmarkTest,BudgetProbeTest,MemoryBudgetProbe"

& $wrapper -B test "-Dtest=$tests" "-Dtetherolide.budget.enabled=true" "-Dtetherolide.stress.memory=true"
if ($LASTEXITCODE -ne 0) {
    throw "Benchmark or budget test failed with exit code $LASTEXITCODE (see Maven output above)."
}

Write-Host "All benchmark and budget tests passed."
