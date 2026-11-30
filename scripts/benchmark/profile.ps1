param(
    [int]$Seconds = 30,
    [string]$JavaCommand = "java"
)

$ErrorActionPreference = "Stop"

# Resolve dependency jars from the checked-in wrapper instead of hardcoding versions.
function Get-BenchmarkClasspath {
    $wrapper = if ($IsWindows -or $env:OS -eq "Windows_NT") { @(".\mvnw.cmd") } else { @("bash", "./mvnw") }
    # mvnw needs JAVA_HOME; fall back to a system Maven when that variable is absent.
    if (-not $env:JAVA_HOME -and (Get-Command mvn -ErrorAction SilentlyContinue)) {
        $wrapper = @("mvn")
    }
    $classpathFile = Join-Path "target" "benchmark-classpath.txt"
    & $wrapper -B -q compile "dependency:build-classpath" "-Dmdep.outputFile=$classpathFile"
    if ($LASTEXITCODE -ne 0) {
        throw "Could not compile the application or resolve its classpath."
    }
    $dependencies = (Get-Content $classpathFile -Raw).Trim()
    $separator = [System.IO.Path]::PathSeparator
    return "target/classes$separator$dependencies"
}

$jcmdExe = Get-Command jcmd -ErrorAction SilentlyContinue
if ($null -eq $jcmdExe) {
    throw "jcmd was not found on PATH; a full JDK is required for JFR."
}
# The Oracle javapath java.exe is a stub whose child JVM cannot be attached to by jcmd.
$jdkJava = Join-Path (Split-Path -Parent $jcmdExe.Source) $(if ($IsWindows -or $env:OS -eq "Windows_NT") { "java.exe" } else { "java" })
if (Test-Path $jdkJava) {
    $JavaCommand = $jdkJava
}

$javaExe = Get-Command $JavaCommand -ErrorAction SilentlyContinue
if ($null -eq $javaExe) {
    throw "$JavaCommand was not found on PATH."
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
    # Startup recording avoids dynamic attach, which fails against the javapath launcher.
    "-XX:StartFlightRecording=settings=profile,filename=$recording,delay=3s,duration=$($Seconds)s",
    "com.tetherolide.bootstrap.Launcher",
    "--data-dir=$dataDir"
)
Write-Host "[profile] command: $JavaCommand $($arguments -join ' ')"
# A clean temporary data directory means no stored credentials are read or written.
Write-Host "[profile] no credentials are supplied; profiling uses an empty temporary data directory."

$process = Start-Process -FilePath $javaExe.Source -ArgumentList $arguments -PassThru
try {
    Start-Sleep -Seconds ($Seconds + 6)
    if ($process.HasExited) {
        Write-Host "[profile] launcher exited during profiling (code $($process.ExitCode))."
    }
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
    Write-Host "[profile] no recording was produced."
}
