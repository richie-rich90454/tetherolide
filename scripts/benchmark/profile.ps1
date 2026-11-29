param(
    [int]$Seconds = 30,
    [string]$JavaCommand = "java"
)

$ErrorActionPreference = "Stop"

# Resolve dependency jars from the checked-in wrapper instead of hardcoding versions.
function Get-BenchmarkClasspath {
    $wrapper = if ($IsWindows -or $env:OS -eq "Windows_NT") { @(".\mvnw.cmd") } else { @("bash", "./mvnw") }
    $classpathFile = Join-Path "target" "benchmark-classpath.txt"
    if (-not (Test-Path $classpathFile)) {
        & $wrapper -B -q compile "dependency:build-classpath" "-Dmdep.outputFile=$classpathFile"
        if ($LASTEXITCODE -ne 0) {
            throw "Could not resolve the application classpath."
        }
    }
    $dependencies = (Get-Content $classpathFile -Raw).Trim()
    $separator = [System.IO.Path]::PathSeparator
    return "target/classes$separator$dependencies"
}

$javaExe = Get-Command $JavaCommand -ErrorAction SilentlyContinue
if ($null -eq $javaExe) {
    throw "$JavaCommand was not found on PATH."
}
if ($null -eq (Get-Command jcmd -ErrorAction SilentlyContinue)) {
    throw "jcmd was not found on PATH; a full JDK is required for JFR."
}

New-Item -ItemType Directory -Force -Path "target" | Out-Null
$classpath = Get-BenchmarkClasspath
$recording = [System.IO.Path]::GetFullPath((Join-Path "target" "tetherolide.jfr"))
if (Test-Path $recording) {
    Remove-Item $recording -Force
}

$dataDir = Join-Path ([System.IO.Path]::GetTempPath()) ("tetherolide-profile-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force -Path $dataDir | Out-Null

$arguments = @(
    "-cp", $classpath,
    "-Dfile.encoding=UTF-8",
    "com.tetherolide.bootstrap.Launcher",
    "--data-dir=$dataDir"
)
Write-Host "[profile] command: $JavaCommand $($arguments -join ' ')"
# A clean temporary data directory means no stored credentials are read or written.
Write-Host "[profile] no credentials are supplied; profiling uses an empty temporary data directory."

$process = Start-Process -FilePath $javaExe.Source -ArgumentList $arguments -PassThru
try {
    Start-Sleep -Seconds 3
    if ($process.HasExited) {
        throw "Launcher exited before profiling started (code $($process.ExitCode))."
    }

    Write-Host "[profile] starting JFR: JFR.start settings=profile filename=$recording"
    $startOutput = & jcmd $process.Id JFR.start "settings=profile" "filename=$recording" 2>&1 | Out-String
    Write-Host $startOutput.Trim()

    Start-Sleep -Seconds $Seconds

    $stopOutput = & jcmd $process.Id JFR.stop 2>&1 | Out-String
    Write-Host $stopOutput.Trim()
} finally {
    if (-not $process.HasExited) {
        $process.CloseMainWindow() | Out-Null
        if (-not $process.WaitForExit(5000)) {
            $process.Kill()
            $process.WaitForExit()
        }
    }
    if (Test-Path $dataDir) {
        Remove-Item -Recurse -Force $dataDir
    }
}

if (Test-Path $recording) {
    $bytes = (Get-Item $recording).Length
    Write-Host "[profile] recording written to: $recording"
    Write-Host "[profile] recording size: $bytes bytes"
} else {
    Write-Host "[profile] no recording was produced; see the jcmd output above."
}
