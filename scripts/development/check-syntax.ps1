$ErrorActionPreference = "Stop"

# mvnw is checked in without the executable bit, so invoke it through bash on Unix.
$wrapper = if ($IsWindows -or $env:OS -eq "Windows_NT") { @(".\mvnw.cmd") } else { @("bash", "./mvnw") }

# The test classes are the single source of truth; no regex rules are duplicated here.
# ApCsaSyntaxTest checks the permitted language subset, QualityMetricsTest the
# structural rules documented in docs/QUALITY_POLICY.md.
& $wrapper -B test "-Dtest=ApCsaSyntaxTest,QualityMetricsTest"
if ($LASTEXITCODE -ne 0) {
    throw "AP CSA syntax or quality check failed (see the Maven output above). Fix the reported violations; do not bypass this check."
}

Write-Host "AP CSA syntax and quality checks passed."
