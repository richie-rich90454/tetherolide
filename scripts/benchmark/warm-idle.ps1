param(
    [int]$WarmupSeconds = 15,
    [int]$WindowSeconds = 60,
    [int]$IntervalSeconds = 2,
    [string]$JavaCommand = "java"
)

$ErrorActionPreference = "Stop"

function Get-BenchmarkClasspath {
    $wrapper = if ($env:OS -eq "Windows_NT") { @(".\mvnw.cmd") } else { @("bash", "./mvnw") }
    if (-not $env:JAVA_HOME -and (Get-Command mvn -ErrorAction SilentlyContinue)) {
        $wrapper = @("mvn")
    }
    $classpathFile = Join-Path "target" "benchmark-classpath.txt"
    & $wrapper -B -q compile "dependency:build-classpath" "-Dmdep.outputFile=$classpathFile"
    if ($LASTEXITCODE -ne 0) {
        throw "Could not compile the application or resolve its classpath."
    }
    $dependencies = (Get-Content $classpathFile -Raw).Trim()
    return "target/classes$([System.IO.Path]::PathSeparator)$dependencies"
}

function Get-LauncherCommand {
    param([string]$DataDirectory)

    $appImage = "target/dist/Tetherolide/Tetherolide.exe"
    $dataArgument = "--data-dir=$DataDirectory"
    if (Test-Path $appImage) {
        return @{
            FilePath = (Resolve-Path $appImage).Path
            Arguments = @("`"$dataArgument`"")
            JavaExe = (Resolve-Path $appImage).Path
            AppImage = $true
        }
    }

    $javaExe = Get-Command $JavaCommand -ErrorAction SilentlyContinue
    if ($null -eq $javaExe) {
        throw "$JavaCommand was not found on PATH and no packaged app image exists."
    }
    $classpath = Get-BenchmarkClasspath
    return @{
        FilePath = $javaExe.Source
        Arguments = @("-cp", $classpath, "-Dfile.encoding=UTF-8",
            "com.tetherolide.bootstrap.Launcher", "`"$dataArgument`"")
        JavaExe = $javaExe.Source
        AppImage = $false
    }
}

function Wait-ForDataFile {
    param(
        [string]$DataDirectory,
        [System.Diagnostics.Process]$Process,
        [int]$TimeoutSeconds
    )

    $database = Join-Path $DataDirectory "tetherolide.mv.db"
    $clock = [System.Diagnostics.Stopwatch]::StartNew()
    while ($clock.Elapsed.TotalSeconds -lt $TimeoutSeconds) {
        if (Test-Path $database) {
            return $clock.Elapsed.TotalSeconds
        }
        if ($Process.HasExited) {
            throw "Launcher exited before the data file appeared (code $($Process.ExitCode))."
        }
        Start-Sleep -Milliseconds 100
    }
    throw "The data file did not appear within $TimeoutSeconds s."
}

function Get-JvmProcessId {
    param(
        [System.Diagnostics.Process]$Process,
        [bool]$AppImage
    )

    if (-not $AppImage) {
        return $Process.Id
    }
    $clock = [System.Diagnostics.Stopwatch]::StartNew()
    while ($clock.Elapsed.TotalSeconds -lt 20) {
        # jpackage's child command line does not repeat the main class, so match by parent only.
        $children = @(Get-CimInstance Win32_Process -Filter "ParentProcessId = $($Process.Id)" -ErrorAction SilentlyContinue)
        if ($children.Count -gt 0) {
            return [int]$children[0].ProcessId
        }
        if ($Process.HasExited) {
            throw "The app-image parent exited before a JVM child appeared (code $($Process.ExitCode))."
        }
        Start-Sleep -Milliseconds 250
    }
    throw "No JVM child of the app-image parent appeared within 20 s."
}

function Get-HeapSample {
    param(
        [string]$JcmdPath,
        [int]$ProcessId
    )

    $text = (& $JcmdPath $ProcessId GC.heap_info 2>&1 | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) {
        throw "jcmd GC.heap_info failed for pid $ProcessId : $text"
    }
    $usedKiB = [int64]0
    if ($text -match 'used\s+(\d+)\s*K') {
        $usedKiB = [int64]$Matches[1]
    } elseif ($text -match 'used\s+(\d+)\s*B') {
        $usedKiB = [int64][Math]::Round(([double]$Matches[1] / 1024))
    } else {
        throw "Could not parse heap used from jcmd output: $text"
    }
    $committedKiB = [int64]0
    if ($text -match 'committed\s+(\d+)\s*K') {
        $committedKiB = [int64]$Matches[1]
    }
    $collector = "unknown"
    if ($text -match 'garbage-first') {
        $collector = "G1"
    } elseif ($text -match 'parallel scavenge') {
        $collector = "Parallel GC"
    } elseif ($text -match 'serial\)') {
        $collector = "Serial GC"
    }
    return @{ UsedKiB = $usedKiB; CommittedKiB = $committedKiB; Collector = $collector }
}

function Get-FullGcCount {
    param(
        [string]$JstatPath,
        [int]$ProcessId
    )

    if ([string]::IsNullOrEmpty($JstatPath)) {
        return "unavailable"
    }
    $lines = @(& $JstatPath -gcutil $ProcessId 1000 2 2>&1 |
        Where-Object { "$_" -match '\S' -and "$_" -notmatch '^\s*S0\s' })
    if ($LASTEXITCODE -ne 0 -or $lines.Count -eq 0) {
        return "unavailable"
    }
    $fields = $lines[-1].Trim() -split '\s+'
    if ($fields.Count -lt 9 -or $fields[8] -notmatch '^\d+$') {
        return "unavailable"
    }
    return $fields[8]
}

function Stop-LauncherProcess {
    param([System.Diagnostics.Process]$Process)

    if ($null -eq $Process) {
        return
    }
    if (-not $Process.HasExited) {
        $Process.CloseMainWindow() | Out-Null
        if (-not $Process.WaitForExit(5000)) {
            $Process.Kill()
            $Process.WaitForExit(5000) | Out-Null
        }
    }
    $children = @(Get-CimInstance Win32_Process -Filter "ParentProcessId = $($Process.Id)" -ErrorAction SilentlyContinue)
    foreach ($child in $children) {
        Stop-Process -Id $child.ProcessId -Force -ErrorAction SilentlyContinue
    }
}

function Format-WarmSummary {
    param(
        [int]$Samples,
        [long[]]$HeapValues,
        [long[]]$CommittedValues,
        [long[]]$RssValues,
        [string]$Collector,
        [string]$FullGcCount
    )

    return "[warm] summary samples=$Samples heap_used_kib min=$(($HeapValues | Measure-Object -Minimum).Minimum) max=$(($HeapValues | Measure-Object -Maximum).Maximum) avg=$([Math]::Round((($HeapValues | Measure-Object -Average).Average))) heap_committed_kib min=$(($CommittedValues | Measure-Object -Minimum).Minimum) max=$(($CommittedValues | Measure-Object -Maximum).Maximum) avg=$([Math]::Round((($CommittedValues | Measure-Object -Average).Average))) rss_bytes min=$(($RssValues | Measure-Object -Minimum).Minimum) max=$(($RssValues | Measure-Object -Maximum).Maximum) avg=$([Math]::Round((($RssValues | Measure-Object -Average).Average))) collector=$Collector full_gc_count=$FullGcCount"
}

$jcmd = Get-Command jcmd -ErrorAction SilentlyContinue
if ($null -eq $jcmd) {
    throw "jcmd was not found on PATH; a full JDK is required for heap sampling."
}
$jstat = Get-Command jstat -ErrorAction SilentlyContinue
$jstatPath = if ($null -eq $jstat) { "" } else { $jstat.Source }

$dataDir = Join-Path ([System.IO.Path]::GetTempPath()) ("tetherolide-warm-idle-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force -Path $dataDir | Out-Null
$launcher = Get-LauncherCommand -DataDirectory $dataDir
Write-Host "[warm] command: $($launcher.JavaExe) $($launcher.Arguments -join ' ')"
Write-Host "[warm] no credentials are supplied; the workload uses an empty temporary data directory."
Write-Host "[warm] warm-up: ${WarmupSeconds}s, window: ${WindowSeconds}s, interval: ${IntervalSeconds}s"

$process = Start-Process -FilePath $launcher.FilePath -ArgumentList $launcher.Arguments -PassThru
try {
    $readySeconds = Wait-ForDataFile -DataDirectory $dataDir -Process $process -TimeoutSeconds ([Math]::Max(30, $WarmupSeconds))
    Write-Host ("[warm] data file ready after {0:F2}s" -f $readySeconds)
    $remainingWarmup = $WarmupSeconds - $readySeconds
    if ($remainingWarmup -gt 0) {
        Start-Sleep -Milliseconds ([int][Math]::Ceiling($remainingWarmup * 1000))
    }
    if ($process.HasExited) {
        throw "Launcher exited during warm-up (code $($process.ExitCode))."
    }

    $jvmPid = Get-JvmProcessId -Process $process -AppImage $launcher.AppImage
    Write-Host "[warm] jvm pid: $jvmPid"

    $sampleCount = [Math]::Max(1, [int][Math]::Ceiling($WindowSeconds / [double]$IntervalSeconds))
    $heapValues = New-Object 'System.Collections.Generic.List[long]'
    $committedValues = New-Object 'System.Collections.Generic.List[long]'
    $rssValues = New-Object 'System.Collections.Generic.List[long]'
    $collector = "unknown"
    $clock = [System.Diagnostics.Stopwatch]::StartNew()
    for ($sample = 1; $sample -le $sampleCount; $sample++) {
        $heap = Get-HeapSample -JcmdPath $jcmd.Source -ProcessId $jvmPid
        $collector = $heap.Collector
        $rssBytes = [int64](Get-Process -Id $jvmPid).WorkingSet64
        $heapValues.Add($heap.UsedKiB)
        $committedValues.Add($heap.CommittedKiB)
        $rssValues.Add($rssBytes)
        Write-Host ("[warm] sample {0:D2}/{1:D2} heap_used_kib={2} heap_committed_kib={3} rss_bytes={4}" -f $sample, $sampleCount, $heap.UsedKiB, $heap.CommittedKiB, $rssBytes)
        if ($sample -lt $sampleCount) {
            $remaining = ($sample * $IntervalSeconds) - $clock.Elapsed.TotalSeconds
            if ($remaining -gt 0) {
                Start-Sleep -Milliseconds ([int][Math]::Ceiling($remaining * 1000))
            }
        }
    }

    $fullGcCount = Get-FullGcCount -JstatPath $jstatPath -ProcessId $jvmPid
    Write-Host (Format-WarmSummary -Samples $sampleCount -HeapValues $heapValues.ToArray() -CommittedValues $committedValues.ToArray() -RssValues $rssValues.ToArray() -Collector $collector -FullGcCount $fullGcCount)
} finally {
    Stop-LauncherProcess -Process $process
    if (Test-Path $dataDir) {
        Remove-Item -Recurse -Force $dataDir
    }
}
