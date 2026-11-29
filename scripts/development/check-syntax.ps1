$ErrorActionPreference = "Stop"

# mvnw is checked in without the executable bit, so invoke it through bash on Unix.
$wrapper = if ($IsWindows -or $env:OS -eq "Windows_NT") { @(".\mvnw.cmd") } else { @("bash", "./mvnw") }

# ApCsaSyntaxTest is the single source of truth; no regex rules are duplicated here.
& $wrapper -B test "-Dtest=ApCsaSyntaxTest"
if ($LASTEXITCODE -ne 0) {
    throw "AP CSA syntax check failed (see the Maven output above). Fix the reported violations; do not bypass this check."
}

Write-Host "AP CSA syntax check passed."
