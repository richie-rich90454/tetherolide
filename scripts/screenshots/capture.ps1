param(
    [string]$OutputDirectory = "docs/screenshots",
    [int]$TimeoutSeconds = 240
)

$ErrorActionPreference = "Stop"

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
$startInfo.Arguments = '-cp "' + $runClasspath + '" Capture "' + $resolvedOutput + '"'
$startInfo.WorkingDirectory = $repoRoot
$startInfo.UseShellExecute = $false
$startInfo.RedirectStandardOutput = $true
$startInfo.RedirectStandardError = $true
$process = New-Object System.Diagnostics.Process
$process.StartInfo = $startInfo
$process.Start() | Out-Null
if (-not $process.WaitForExit($TimeoutSeconds * 1000)) {
    $process.Kill()
    throw "Capture exceeded the $TimeoutSeconds second timeout."
}
$outputText = $process.StandardOutput.ReadToEnd()
$errorText = $process.StandardError.ReadToEnd()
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

$expected = @(
    @{ Name = "chat-dark-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "edit-dark-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "agents-dark-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "models-dark-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "library-dark-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "library-light-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "providers-dark-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "integrations-dark-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "usage-dark-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "data-dark-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "diagnostics-dark-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "agents-light-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "models-light-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "usage-light-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "data-light-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "diagnostics-light-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "settings-dark-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "chat-light-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "edit-light-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "providers-light-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "integrations-light-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "settings-light-1440.png"; Width = 1440; Height = 900; Minimum = 8192 },
    @{ Name = "library-narrow-700.png"; Width = 700; Height = 620; Minimum = 8192 },
    @{ Name = "library-narrow-light-700.png"; Width = 700; Height = 620; Minimum = 8192 },
    @{ Name = "chat-narrow-700.png"; Width = 700; Height = 620; Minimum = 8192 },
    @{ Name = "chat-narrow-light-700.png"; Width = 700; Height = 620; Minimum = 8192 },
    @{ Name = "favicon-preview.png"; Width = 256; Height = 256; Minimum = 1024 }
)

$capturedFiles = [regex]::Matches($outputText, "(?m)^CAPTURED ")
if ($capturedFiles.Count -ne $expected.Count) {
    throw "Capture produced $($capturedFiles.Count) images; expected $($expected.Count)."
}

$failures = @()
foreach ($item in $expected) {
    $path = Join-Path $resolvedOutput $item.Name
    if (-not (Test-Path $path)) {
        $failures += "missing: $($item.Name)"
        continue
    }
    $info = Get-Item $path
    if ($info.Length -lt $item.Minimum) {
        $failures += "too small ($($info.Length) bytes): $($item.Name)"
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
        $failures += "not a PNG: $($item.Name)"
        continue
    }
    $width = ($bytes[16] * 16777216) + ($bytes[17] * 65536) + ($bytes[18] * 256) + $bytes[19]
    $height = ($bytes[20] * 16777216) + ($bytes[21] * 65536) + ($bytes[22] * 256) + $bytes[23]
    if ($width -ne $item.Width -or $height -ne $item.Height) {
        $failures += "wrong dimensions ${width}x${height}: $($item.Name)"
        continue
    }
    Write-Host ("OK {0,-28} {1}x{2} {3} bytes" -f $item.Name, $width, $height, $info.Length)
}

if ($failures.Count -gt 0) {
    foreach ($failure in $failures) {
        Write-Error $failure
    }
    throw "$($failures.Count) screenshot check(s) failed."
}

Write-Host "Verified $($expected.Count) real PNG screenshots in $resolvedOutput"
