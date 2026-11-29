$ErrorActionPreference = "Stop"

try {
    $versionText = (& java -version 2>&1 | Out-String)
}
catch {
    throw "JDK 25 is required but java was not found on PATH."
}
if ($versionText -notmatch 'version\s+"?25') {
    throw "JDK 25 is required for the build. Current version: $($versionText.Trim())"
}

# mvnw is checked in without the executable bit, so invoke it through bash on Unix.
$wrapper = if ($IsWindows -or $env:OS -eq "Windows_NT") { @(".\mvnw.cmd") } else { @("bash", "./mvnw") }

& $wrapper -B clean
if ($LASTEXITCODE -ne 0) {
    throw "Clean failed."
}

& $wrapper -B test
if ($LASTEXITCODE -ne 0) {
    throw "Tests failed."
}

& $wrapper -B package -DskipTests
if ($LASTEXITCODE -ne 0) {
    throw "Package failed."
}
