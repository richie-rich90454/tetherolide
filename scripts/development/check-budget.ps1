# Runs the gated memory-budget probe and fails on a nonzero Maven exit.
#
# Usage, from the repository root:
#   powershell -File scripts/development/check-budget.ps1
#   pwsh -File scripts/development/check-budget.ps1
#
# The probe is skipped unless -Dtetherolide.budget.enabled=true is set; this
# script sets it. It loads one 100-row page from a 2000-row H2 corpus and
# asserts a 64 MiB retained-heap ceiling plus the bounded-page invariant.
# Measured [budget] lines are echoed below. No wall-clock time is asserted.

$ErrorActionPreference = "Stop"

# mvnw is checked in without the executable bit, so invoke it through bash on Unix.
$wrapper = if ($IsWindows -or $env:OS -eq "Windows_NT") { @(".\mvnw.cmd") } else { @("bash", "./mvnw") }

# Maven streams the test's [budget] measurement lines to this console.
& $wrapper -B test "-Dtest=BudgetProbeTest" "-Dtetherolide.budget.enabled=true"
if ($LASTEXITCODE -ne 0) {
    throw "Budget probe failed with exit code $LASTEXITCODE (see Maven output above)."
}

Write-Host "Budget probe passed: heap delta <= 64 MiB and only the 100-row page was retained."
