$ErrorActionPreference = "Stop"

$previousPreference = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$versionText = (& java -version 2>&1 | Out-String)
$ErrorActionPreference = $previousPreference
if ($LASTEXITCODE -ne 0 -or -not $versionText) {
    throw "JDK 25 is required but java was not found on PATH."
}
if ($versionText -notmatch 'version\s+"?25') {
    throw "JDK 25 is required for the build. Current version: $($versionText.Trim())"
}

# The wrapper needs JAVA_HOME on Windows; derive it from the running JDK when unset.
if (-not $env:JAVA_HOME) {
    $settingsPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    $settings = (& java -XshowSettings:properties -version 2>&1 | Out-String)
    $ErrorActionPreference = $settingsPreference
    $homeLine = ($settings -split "`n" | Where-Object { $_ -match 'java\.home\s*=' } | Select-Object -First 1)
    if ($homeLine -match 'java\.home\s*=\s*(.+)') {
        $env:JAVA_HOME = $Matches[1].Trim()
    }
    else {
        throw "JAVA_HOME is unset and the active JDK home could not be determined."
    }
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
