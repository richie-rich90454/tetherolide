param(
    [int]$Seconds = 20,
    [string]$JavaCommand = "java",
    [string]$Heap = "256m"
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
if ($null -ne $jcmdExe) {
    # The Oracle javapath java.exe is a stub whose child JVM cannot be attached to by jcmd.
    $jdkJava = Join-Path (Split-Path -Parent $jcmdExe.Source) $(if ($IsWindows -or $env:OS -eq "Windows_NT") { "java.exe" } else { "java" })
    if (Test-Path $jdkJava) {
        $JavaCommand = $jdkJava
    }
}

$javaExe = Get-Command $JavaCommand -ErrorAction SilentlyContinue
if ($null -eq $javaExe) {
    throw "$JavaCommand was not found on PATH."
}

New-Item -ItemType Directory -Force -Path "target" | Out-Null
$classpath = Get-BenchmarkClasspath

$dataDir = Join-Path ([System.IO.Path]::GetTempPath()) ("tetherolide-memory-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force -Path $dataDir | Out-Null

$arguments = @(
    "-Xmx$Heap",
    "-cp", $classpath,
    "-Dfile.encoding=UTF-8",
    "com.tetherolide.bootstrap.Launcher",
    "--data-dir=$dataDir"
)
Write-Host "[memory] command: $JavaCommand $($arguments -join ' ')"
# A clean temporary data directory means no stored credentials are read or written.
Write-Host "[memory] no credentials are supplied; the workload uses an empty temporary data directory."

$hasJcmd = $null -ne $jcmdExe
$hasJstat = $null -ne (Get-Command jstat -ErrorAction SilentlyContinue)

$process = Start-Process -FilePath $javaExe.Source -ArgumentList $arguments -PassThru
try {
    Start-Sleep -Seconds 3
    if ($process.HasExited) {
        throw "Launcher exited before the memory sample started (code $($process.ExitCode))."
    }
    $processId = $process.Id

    Write-Host "[memory] heap limit: -Xmx$Heap"
    if ($hasJcmd) {
        Write-Host "[memory] GC heap info before workload (jcmd GC.heap_info):"
        & jcmd $processId GC.heap_info 2>&1 | Out-String | Write-Host
    } else {
        Write-Host "[memory] jcmd unavailable; skipping heap info."
    }

    if ($hasJstat) {
        Write-Host "[memory] GC utilization during workload (jstat -gcutil, 3 samples):"
        & jstat -gcutil $processId 1000 3 2>&1 | Out-String | Write-Host
    } else {
        Write-Host "[memory] jstat unavailable; skipping GC utilization."
    }

    Start-Sleep -Seconds $Seconds

    if ($hasJcmd) {
        Write-Host "[memory] GC heap info after workload (jcmd GC.heap_info):"
        & jcmd $processId GC.heap_info 2>&1 | Out-String | Write-Host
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
