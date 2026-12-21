param(
    [string]$OutputDirectory = "docs/screenshots",
    [ValidateSet("fast", "full")]
    [string]$Mode = "fast",
    [int]$TimeoutSeconds = 0,
    [int]$HeapMegabytes = 1024
)

$ErrorActionPreference = "Stop"

if ($TimeoutSeconds -le 0) {
    if ($Mode -eq "full") { $TimeoutSeconds = 600 } else { $TimeoutSeconds = 240 }
}

$isWindowsHost = $IsWindows -or $env:OS -eq "Windows_NT"
$pathSeparator = [System.IO.Path]::PathSeparator

$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
if ([System.IO.Path]::IsPathRooted($OutputDirectory)) {
    $resolvedOutput = $OutputDirectory
}
else {
    $resolvedOutput = Join-Path $repoRoot $OutputDirectory
}
$resolvedOutput = [System.IO.Path]::GetFullPath($resolvedOutput)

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

$classpathFile = Join-Path (Join-Path $repoRoot "target") "classpath.txt"
if ($isWindowsHost) {
    & .\mvnw.cmd -B dependency:build-classpath "-Dmdep.outputFile=target/classpath.txt" "-Dmdep.includeScope=test"
} else {
    & bash (Join-Path $repoRoot "mvnw") -B dependency:build-classpath "-Dmdep.outputFile=target/classpath.txt" "-Dmdep.includeScope=test"
}
if ($LASTEXITCODE -ne 0) {
    throw "Could not rebuild the Maven classpath."
}

$mavenClasspath = (Get-Content $classpathFile -Raw).Trim()
$classes = Join-Path (Join-Path $repoRoot "target") "screenshots-classes"
if (Test-Path $classes) {
    Remove-Item -Recurse -Force $classes
}
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$sources = @(Get-ChildItem -Path $PSScriptRoot -Filter "*.java" -File | ForEach-Object { $_.FullName })
$buildClasspath = (Join-Path (Join-Path $repoRoot "target") "classes") + $pathSeparator + $mavenClasspath
$javaCommand = Join-Path (Join-Path $env:JAVA_HOME "bin") $(if ($isWindowsHost) { "java.exe" } else { "java" })
$javacCommand = Join-Path (Join-Path $env:JAVA_HOME "bin") $(if ($isWindowsHost) { "javac.exe" } else { "javac" })
if (-not (Test-Path -LiteralPath $javaCommand -PathType Leaf) -or -not (Test-Path -LiteralPath $javacCommand -PathType Leaf)) {
    throw "JAVA_HOME does not contain both java and javac executables: $env:JAVA_HOME"
}
& $javacCommand -encoding UTF-8 -cp $buildClasspath -d $classes $sources
if ($LASTEXITCODE -ne 0) {
    throw "Capture sources did not compile."
}

$runClasspath = $classes + $pathSeparator + $buildClasspath
$startInfo = New-Object System.Diagnostics.ProcessStartInfo
$startInfo.FileName = $javaCommand
$startInfo.Arguments = '-Xmx' + $HeapMegabytes + 'm -cp "' + $runClasspath + '" Capture "' + $resolvedOutput + '" ' + $Mode
$startInfo.WorkingDirectory = $repoRoot
$startInfo.UseShellExecute = $false
$startInfo.RedirectStandardOutput = $true
$startInfo.RedirectStandardError = $true
$process = New-Object System.Diagnostics.Process
$process.StartInfo = $startInfo
$process.Start() | Out-Null
# why: drain both pipes while waiting, or a full buffer blocks the capture's write.
$outputTask = $process.StandardOutput.ReadToEndAsync()
$errorTask = $process.StandardError.ReadToEndAsync()
if (-not $process.WaitForExit($TimeoutSeconds * 1000)) {
    $process.Kill()
    throw "Capture exceeded the $TimeoutSeconds second timeout."
}
$outputText = $outputTask.Result
$errorText = $errorTask.Result
Write-Host $outputText
Write-Host $errorText
if ($process.ExitCode -ne 0) {
    Write-Warning $errorText
    throw "Capture process exited with code $($process.ExitCode)."
}
if (($outputText + "`n" + $errorText) -match 'CAPTURE FAILED|WRITE FAILED|SNAPSHOT FAILED') {
    Write-Warning $errorText
    throw "Capture reported a failure; see the messages above."
}

$darkStatesVerified = $outputText -match '(?m)^THEME_STATES_VERIFIED dark\b'
$lightStatesVerified = $outputText -match '(?m)^THEME_STATES_VERIFIED light\b'
if (-not $darkStatesVerified -or -not $lightStatesVerified) {
    throw "Capture did not verify interactive states in both themes."
}

# Capture prints the manifest it will produce, so the expected set lives in one place.
$planned = [regex]::Matches($outputText, "(?m)^SHOT (\S+) (\d+)x(\d+)")
$captured = [regex]::Matches($outputText, "(?m)^CAPTURED (\S+) (\d+)x(\d+) (\d+) bytes")
if ($planned.Count -eq 0) {
    throw "Capture printed no shot manifest."
}
if ($captured.Count -ne $planned.Count) {
    throw "Capture produced $($captured.Count) images; expected $($planned.Count)."
}
$capturedNames = @{}
foreach ($entry in $captured) {
    $capturedNames[$entry.Groups[1].Value] = $true
}

$failures = @()
$seen = @{}
foreach ($item in $planned) {
    $name = $item.Groups[1].Value
    $width = [int]$item.Groups[2].Value
    $height = [int]$item.Groups[3].Value
    if ($seen.ContainsKey($name)) {
        $failures += "duplicate: $name"
        continue
    }
    $seen[$name] = $true
    if (-not $capturedNames.ContainsKey($name)) {
        $failures += "not reported as captured: $name"
        continue
    }
    $minimum = if ($name -eq "favicon-preview.png") { 1024 } else { 8192 }
    $path = Join-Path $resolvedOutput $name
    if (-not (Test-Path $path)) {
        $failures += "missing: $name"
        continue
    }
    $info = Get-Item $path
    if ($info.Length -lt $minimum) {
        $failures += "too small ($($info.Length) bytes): $name"
        continue
    }
    $bytes = [System.IO.File]::ReadAllBytes($path)
    $pngSignature = [byte[]]@(137, 80, 78, 71, 13, 10, 26, 10)
    $validSignature = $true
    for ($at = 0; $at -lt 8; $at++) {
        if ($bytes[$at] -ne $pngSignature[$at]) {
            $validSignature = $false
        }
    }
    if (-not $validSignature) {
        $failures += "not a PNG: $name"
        continue
    }
    $actualWidth = ($bytes[16] * 16777216) + ($bytes[17] * 65536) + ($bytes[18] * 256) + $bytes[19]
    $actualHeight = ($bytes[20] * 16777216) + ($bytes[21] * 65536) + ($bytes[22] * 256) + $bytes[23]
    if ($actualWidth -ne $width -or $actualHeight -ne $height) {
        $failures += "wrong dimensions ${actualWidth}x${actualHeight}: $name"
        continue
    }
    Write-Host ("OK {0,-44} {1}x{2} {3} bytes" -f $name, $width, $height, $info.Length)
}

if ($failures.Count -gt 0) {
    foreach ($failure in $failures) {
        Write-Error $failure
    }
    throw "$($failures.Count) screenshot check(s) failed."
}

Write-Host "Verified $($planned.Count) real PNG screenshots ($Mode set) in $resolvedOutput"
