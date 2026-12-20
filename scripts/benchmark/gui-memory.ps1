param(
    [string]$LauncherPath = "",
    [string]$JavaCommand = "",
    [string]$ClasspathFile = "target/benchmark-classpath.txt",
    [string]$OverrideClasspath = "",
    [string]$MainClass = "com.tetherolide.bootstrap.Launcher",
    [string[]]$JvmOptions = @(),
    [string[]]$RemoveJvmOptions = @(),
    [switch]$ReplaceJvmOptions,
    [int]$WarmupSeconds = 12,
    [int]$WindowSeconds = 24,
    [int]$IntervalSeconds = 3,
    [int]$Samples = 0,
    [int]$Runs = 1,
    [int]$TimeoutSeconds = 180,
    [string]$Passphrase = "benchmark-passphrase",
    [switch]$UseClasspath,
    [switch]$CollectBeforeSample,
    [switch]$NativeMemory
)

# Bounded GUI memory probe: launches the real JavaFX app on an empty temp data
# directory, waits for a steady state, then samples heap and process RSS.
# Run from the repository root. Every wait has a deadline and the app is stopped
# in the finally block.
#
# With the packaged app image, -JvmOptions are applied by copying the image to a
# temp directory and rewriting Tetherolide.cfg, because the jpackage launcher
# passes its cfg options after any environment-based ones (the cfg always wins).
# -RemoveJvmOptions drops existing cfg options whose text starts with the given
# prefix, which is how the default hardware pipeline is tested without the
# packaged -Dprism.order=sw.

$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
Set-Location $repo

function Resolve-JavaExe {
    param([string]$Requested)
    if ($Requested) {
        $command = Get-Command $Requested -ErrorAction SilentlyContinue
        if ($null -eq $command) { throw "$Requested was not found on PATH." }
        return $command.Source
    }
    # The Oracle javapath java.exe is a stub that starts a child JVM; prefer the
    # real JDK binary next to jcmd so the sampled pid is the JVM itself.
    $jcmd = Get-Command jcmd -ErrorAction SilentlyContinue
    if ($null -ne $jcmd) {
        $jdkJava = Join-Path (Split-Path -Parent $jcmd.Source) "java.exe"
        if (Test-Path -LiteralPath $jdkJava -PathType Leaf) { return $jdkJava }
    }
    $java = Get-Command java -ErrorAction SilentlyContinue
    if ($null -eq $java) { throw "java was not found on PATH." }
    return $java.Source
}

function Resolve-Classpath {
    param([string]$File, [string]$Override)
    if (-not (Test-Path -LiteralPath $File -PathType Leaf)) {
        throw "Classpath file not found: $File (build with mvnw dependency:build-classpath)"
    }
    $dependencies = (Get-Content -LiteralPath $File -Raw).Trim()
    $classes = Join-Path $repo "target/classes"
    if (-not (Test-Path -LiteralPath $classes -PathType Container)) {
        throw "target/classes is missing; compile the project first."
    }
    $separator = [System.IO.Path]::PathSeparator
    $classpath = "$classes$separator$dependencies"
    if ($Override) {
        if (-not (Test-Path -LiteralPath $Override -PathType Container)) {
            throw "Override classpath directory not found: $Override"
        }
        $classpath = "$Override$separator$classpath"
    }
    return $classpath
}

function Get-Median {
    param([long[]]$Values)
    if ($Values.Count -eq 0) { return 0 }
    $sorted = @($Values | Sort-Object)
    $count = $sorted.Count
    if ($count % 2 -eq 1) { return [long]$sorted[[int](($count - 1) / 2)] }
    $low = [double]$sorted[$count / 2 - 1]
    $high = [double]$sorted[$count / 2]
    return [long][Math]::Round(($low + $high) / 2.0)
}

function Format-Mib {
    param([long]$Bytes)
    return [Math]::Round($Bytes / 1MB, 1)
}

function Get-HeapSample {
    param([string]$JcmdPath, [int]$ProcessId)
    $text = (& $JcmdPath $ProcessId GC.heap_info 2>&1 | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) { throw "jcmd GC.heap_info failed for pid $ProcessId : $text" }
    $usedKiB = [int64]0
    $committedKiB = [int64]0
    if ($text -match 'garbage-first heap') {
        if ($text -match 'committed\s+(\d+)\s*K, used\s+(\d+)\s*K') {
            $committedKiB = [int64]$Matches[1]
            $usedKiB = [int64]$Matches[2]
        } elseif ($text -match 'used\s+(\d+)\s*K') {
            $usedKiB = [int64]$Matches[1]
        } else {
            throw "Could not parse G1 heap from jcmd output: $text"
        }
    } else {
        # Serial and Parallel GC print one "total N K, used M K" line per generation.
        $generations = [regex]::Matches($text, 'total\s+(\d+)\s*K,\s+used\s+(\d+)\s*K')
        foreach ($generation in $generations) {
            $committedKiB += [int64]$generation.Groups[1].Value
            $usedKiB += [int64]$generation.Groups[2].Value
        }
        if ($generations.Count -eq 0) {
            if ($text -match 'used\s+(\d+)\s*K') {
                $usedKiB = [int64]$Matches[1]
            } else {
                throw "Could not parse heap used from jcmd output: $text"
            }
        }
    }
    return @{ UsedKiB = $usedKiB; CommittedKiB = $committedKiB; Text = $text }
}

function Wait-ForDataFile {
    param([string]$DataDirectory, [System.Diagnostics.Process]$Process, [int]$Seconds)
    $database = Join-Path $DataDirectory "tetherolide.mv.db"
    $clock = [System.Diagnostics.Stopwatch]::StartNew()
    while ($clock.Elapsed.TotalSeconds -lt $Seconds) {
        if (Test-Path -LiteralPath $database) { return $clock.Elapsed.TotalSeconds }
        if ($Process.HasExited) {
            throw "Launcher exited before the data file appeared (code $($Process.ExitCode))."
        }
        Start-Sleep -Milliseconds 100
    }
    throw "The data file did not appear within $Seconds s."
}

function Get-JvmProcessId {
    param([System.Diagnostics.Process]$Process, [bool]$AppImage)
    if (-not $AppImage) { return $Process.Id }
    $clock = [System.Diagnostics.Stopwatch]::StartNew()
    while ($clock.Elapsed.TotalSeconds -lt 20) {
        $children = @(Get-CimInstance Win32_Process -Filter "ParentProcessId = $($Process.Id)" -ErrorAction SilentlyContinue)
        if ($children.Count -gt 0) { return [int]$children[0].ProcessId }
        if ($Process.HasExited) {
            throw "The app-image parent exited before a JVM child appeared (code $($Process.ExitCode))."
        }
        Start-Sleep -Milliseconds 250
    }
    throw "No JVM child of the app-image parent appeared within 20 s."
}

function Stop-LauncherProcess {
    param([System.Diagnostics.Process]$Process)
    if ($null -eq $Process) { return }
    if (-not $Process.HasExited) {
        # Graceful first: taskkill without /F posts WM_CLOSE to the process windows.
        & taskkill.exe /PID $Process.Id 2>$null | Out-Null
        if (-not $Process.WaitForExit(5000)) {
            & taskkill.exe /PID $Process.Id /T /F 2>$null | Out-Null
            $Process.WaitForExit(5000) | Out-Null
        }
    }
    $children = @(Get-CimInstance Win32_Process -Filter "ParentProcessId = $($Process.Id)" -ErrorAction SilentlyContinue)
    foreach ($child in $children) {
        & taskkill.exe /PID $child.ProcessId /T /F 2>$null | Out-Null
    }
}

function Remove-DirectoryWithRetry {
    param([string]$Directory)
    if (-not (Test-Path -LiteralPath $Directory)) { return }
    for ($attempt = 1; $attempt -le 10; $attempt++) {
        try {
            Remove-Item -LiteralPath $Directory -Recurse -Force
            return
        } catch {
            Start-Sleep -Milliseconds 300
        }
    }
    Write-Warning "Could not remove $Directory"
}

function Get-EffectiveOptions {
    param([string[]]$Existing)
    $kept = New-Object 'System.Collections.Generic.List[string]'
    if (-not $ReplaceJvmOptions) {
        foreach ($option in $Existing) {
            $remove = $false
            foreach ($prefix in $RemoveJvmOptions) {
                if ($option.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase)) {
                    $remove = $true
                    break
                }
            }
            if (-not $remove) { $kept.Add($option) }
        }
    }
    foreach ($option in $JvmOptions) { $kept.Add($option) }
    return $kept.ToArray()
}

function New-ImageCopy {
    param([string]$SourceExe)
    $imageRoot = Split-Path -Parent $SourceExe
    $copyRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("tetherolide-image-" + [guid]::NewGuid().ToString("N"))
    Copy-Item -LiteralPath $imageRoot -Destination $copyRoot -Recurse
    $exeName = Split-Path -Leaf $SourceExe
    $copyExe = Join-Path $copyRoot $exeName
    $cfg = Join-Path $copyRoot "app/Tetherolide.cfg"
    if (-not (Test-Path -LiteralPath $cfg -PathType Leaf)) {
        throw "Tetherolide.cfg not found in the copied image: $cfg"
    }
    $lines = @(Get-Content -LiteralPath $cfg)
    $application = New-Object 'System.Collections.Generic.List[string]'
    $existing = New-Object 'System.Collections.Generic.List[string]'
    $inApplication = $false
    foreach ($line in $lines) {
        if ($line -match '^\[(.+)\]$') {
            $inApplication = ($Matches[1] -eq 'Application')
            continue
        }
        if ($inApplication -and $line.Trim().Length -gt 0) { $application.Add($line) }
        if ($line -like 'java-options=*') {
            $existing.Add($line.Substring('java-options='.Length))
        }
    }
    $effective = Get-EffectiveOptions -Existing $existing.ToArray()
    $output = New-Object 'System.Collections.Generic.List[string]'
    $output.Add('[Application]')
    foreach ($line in $application) { $output.Add($line) }
    $output.Add('')
    $output.Add('[JavaOptions]')
    foreach ($option in $effective) { $output.Add("java-options=$option") }
    [IO.File]::WriteAllLines($cfg, $output.ToArray(), [Text.UTF8Encoding]::new($false))
    Write-Host "[gui] effective java options: $($effective -join ' ')"
    return @{ Root = $copyRoot; Exe = $copyExe }
}

$javaExe = Resolve-JavaExe -Requested $JavaCommand
$jcmdCommand = Get-Command jcmd -ErrorAction SilentlyContinue
if ($null -eq $jcmdCommand) { throw "jcmd was not found on PATH; a full JDK is required." }
$jcmd = $jcmdCommand.Source

$appImage = $LauncherPath
if (-not $appImage) { $appImage = Join-Path $repo "target/dist/Tetherolide/Tetherolide.exe" }
if ($LauncherPath -and -not (Test-Path -LiteralPath $LauncherPath -PathType Leaf)) {
    throw "Launcher not found: $LauncherPath"
}
$useAppImage = -not $UseClasspath -and (Test-Path -LiteralPath $appImage -PathType Leaf)

$imageCopy = $null
$launcherFile = $appImage
if ($useAppImage -and ($JvmOptions.Count -gt 0 -or $RemoveJvmOptions.Count -gt 0 -or $ReplaceJvmOptions)) {
    $imageCopy = New-ImageCopy -SourceExe (Resolve-Path $appImage).Path
    $launcherFile = $imageCopy.Exe
}

$sampleCount = $Samples
if ($sampleCount -le 0) {
    $sampleCount = [Math]::Max(1, [int][Math]::Ceiling($WindowSeconds / [double]$IntervalSeconds))
}
$windowDescription = if ($Samples -gt 0) { "$sampleCount samples x ${IntervalSeconds}s" } else { "${WindowSeconds}s window" }
if ($useAppImage) {
    Write-Host "[gui] launcher: $launcherFile"
} else {
    Write-Host "[gui] classpath launch: $MainClass"
}
Write-Host "[gui] runs: $Runs, warm-up: ${WarmupSeconds}s, window: $windowDescription, hard timeout: ${TimeoutSeconds}s per run"

$allUsed = New-Object 'System.Collections.Generic.List[long]'
$allCommitted = New-Object 'System.Collections.Generic.List[long]'
$allRss = New-Object 'System.Collections.Generic.List[long]'
$allPrivate = New-Object 'System.Collections.Generic.List[long]'

$savedPassphrase = $env:TETHEROLIDE_DB_PASSPHRASE
try {
    for ($run = 1; $run -le $Runs; $run++) {
        $dataDir = Join-Path ([System.IO.Path]::GetTempPath()) ("tetherolide-gui-memory-" + [guid]::NewGuid().ToString("N"))
        New-Item -ItemType Directory -Force -Path $dataDir | Out-Null

        $arguments = @()
        $filePath = $javaExe
        if ($useAppImage) {
            $filePath = (Resolve-Path $launcherFile).Path
            $arguments += "--data-dir=$dataDir"
        } else {
            $classpath = Resolve-Classpath -File $ClasspathFile -Override $OverrideClasspath
            foreach ($option in $JvmOptions) { $arguments += $option }
            $arguments += @("-cp", $classpath, "-Dfile.encoding=UTF-8",
                $MainClass, "--data-dir=$dataDir")
        }

        $stdout = Join-Path $dataDir "stdout.log"
        $stderr = Join-Path $dataDir "stderr.log"
        Write-Host "[gui] run $run/${Runs}: $filePath $($arguments -join ' ')"

        $env:TETHEROLIDE_DB_PASSPHRASE = $Passphrase
        $process = Start-Process -FilePath $filePath -ArgumentList $arguments -PassThru `
            -RedirectStandardOutput $stdout -RedirectStandardError $stderr
        if ($null -eq $savedPassphrase) { Remove-Item Env:TETHEROLIDE_DB_PASSPHRASE -ErrorAction SilentlyContinue }
        else { $env:TETHEROLIDE_DB_PASSPHRASE = $savedPassphrase }

        # Hard timeout: a detached watchdog kills the process tree when the deadline passes.
        $watchdog = Start-Process -FilePath "powershell.exe" -PassThru -WindowStyle Hidden -ArgumentList @(
            "-NoLogo", "-NoProfile", "-NonInteractive", "-Command",
            "Start-Sleep -Seconds $TimeoutSeconds; taskkill.exe /PID $($process.Id) /T /F 2>`$null | Out-Null")
        try {
            $deadline = [System.Diagnostics.Stopwatch]::StartNew()
            $readySeconds = Wait-ForDataFile -DataDirectory $dataDir -Process $process -Seconds ([Math]::Max(30, $WarmupSeconds))
            Write-Host ("[gui] data file ready after {0:F2}s" -f $readySeconds)
            $remaining = $WarmupSeconds - $readySeconds
            if ($remaining -gt 0) { Start-Sleep -Milliseconds ([int][Math]::Ceiling($remaining * 1000)) }
            if ($process.HasExited) { throw "Launcher exited during warm-up (code $($process.ExitCode))." }

            $jvmPid = Get-JvmProcessId -Process $process -AppImage $useAppImage
            Write-Host "[gui] jvm pid: $jvmPid"

            if ($CollectBeforeSample) {
                Write-Host "[gui] requesting one full collection before sampling"
                & $jcmd $jvmPid GC.run 2>&1 | Out-Null
                Start-Sleep -Seconds 2
            }

            $heapUsed = New-Object 'System.Collections.Generic.List[long]'
            $heapCommitted = New-Object 'System.Collections.Generic.List[long]'
            $rssValues = New-Object 'System.Collections.Generic.List[long]'
            $privateValues = New-Object 'System.Collections.Generic.List[long]'
            $clock = [System.Diagnostics.Stopwatch]::StartNew()
            for ($sample = 1; $sample -le $sampleCount; $sample++) {
                if ($deadline.Elapsed.TotalSeconds -ge $TimeoutSeconds) { throw "Hard timeout reached during sampling." }
                if ($process.HasExited) { throw "Launcher exited during sampling (code $($process.ExitCode))." }
                $heap = Get-HeapSample -JcmdPath $jcmd -ProcessId $jvmPid
                $processInfo = Get-Process -Id $jvmPid
                $rss = [int64]$processInfo.WorkingSet64
                # Working set can be trimmed, so the private committed bytes are
                # sampled too; an option that only lowers RSS by paging is not a win.
                $private = [int64]$processInfo.PrivateMemorySize64
                $heapUsed.Add($heap.UsedKiB)
                $heapCommitted.Add($heap.CommittedKiB)
                $rssValues.Add($rss)
                $privateValues.Add($private)
                $allUsed.Add($heap.UsedKiB)
                $allCommitted.Add($heap.CommittedKiB)
                $allRss.Add($rss)
                $allPrivate.Add($private)
                Write-Host ("[gui] sample {0:D2}/{1:D2} heap_used_mib={2} heap_committed_mib={3} rss_mib={4} private_mib={5}" -f `
                    $sample, $sampleCount, (Format-Mib ($heap.UsedKiB * 1KB)), (Format-Mib ($heap.CommittedKiB * 1KB)), (Format-Mib $rss), (Format-Mib $private))
                if ($sample -lt $sampleCount) {
                    $remaining = ($sample * $IntervalSeconds) - $clock.Elapsed.TotalSeconds
                    if ($remaining -gt 0) { Start-Sleep -Milliseconds ([int][Math]::Ceiling($remaining * 1000)) }
                }
            }

            $usedArray = $heapUsed.ToArray()
            $committedArray = $heapCommitted.ToArray()
            $rssArray = $rssValues.ToArray()
            $privateArray = $privateValues.ToArray()
            $usedStats = $usedArray | Measure-Object -Minimum -Maximum
            $committedStats = $committedArray | Measure-Object -Minimum -Maximum
            $rssStats = $rssArray | Measure-Object -Minimum -Maximum
            $privateStats = $privateArray | Measure-Object -Minimum -Maximum
            $runLine = ("run={0} heap_used_mib min={1} median={2} max={3} heap_committed_mib min={4} median={5} max={6} rss_mib min={7} median={8} max={9} private_mib min={10} median={11} max={12}" -f `
                $run, (Format-Mib ($usedStats.Minimum * 1KB)), (Format-Mib ((Get-Median $usedArray) * 1KB)), (Format-Mib ($usedStats.Maximum * 1KB)),
                (Format-Mib ($committedStats.Minimum * 1KB)), (Format-Mib ((Get-Median $committedArray) * 1KB)), (Format-Mib ($committedStats.Maximum * 1KB)),
                (Format-Mib $rssStats.Minimum), (Format-Mib (Get-Median $rssArray)), (Format-Mib $rssStats.Maximum),
                (Format-Mib $privateStats.Minimum), (Format-Mib (Get-Median $privateArray)), (Format-Mib $privateStats.Maximum))
            Write-Host "[gui] $runLine"

            if ($NativeMemory) {
                $nmt = (& $jcmd $jvmPid VM.native_memory summary 2>&1 | Out-String).Trim()
                Write-Host "[gui] native memory summary:"
                Write-Host $nmt
            }
        } finally {
            if ($null -ne $watchdog -and -not $watchdog.HasExited) {
                Stop-Process -Id $watchdog.Id -Force -ErrorAction SilentlyContinue
                $watchdog.WaitForExit(3000) | Out-Null
            }
            Stop-LauncherProcess -Process $process
            Start-Sleep -Milliseconds 500
            Remove-DirectoryWithRetry -Directory $dataDir
        }
    }

    $usedArray = $allUsed.ToArray()
    $committedArray = $allCommitted.ToArray()
    $rssArray = $allRss.ToArray()
    $privateArray = $allPrivate.ToArray()
    $usedStats = $usedArray | Measure-Object -Minimum -Maximum
    $committedStats = $committedArray | Measure-Object -Minimum -Maximum
    $rssStats = $rssArray | Measure-Object -Minimum -Maximum
    $privateStats = $privateArray | Measure-Object -Minimum -Maximum
    Write-Host ("[gui] overall runs={0} samples={1} heap_used_mib min={2} median={3} max={4} heap_committed_mib min={5} median={6} max={7} rss_mib min={8} median={9} max={10} private_mib min={11} median={12} max={13}" -f `
        $Runs, $usedArray.Count, (Format-Mib ($usedStats.Minimum * 1KB)), (Format-Mib ((Get-Median $usedArray) * 1KB)), (Format-Mib ($usedStats.Maximum * 1KB)),
        (Format-Mib ($committedStats.Minimum * 1KB)), (Format-Mib ((Get-Median $committedArray) * 1KB)), (Format-Mib ($committedStats.Maximum * 1KB)),
        (Format-Mib $rssStats.Minimum), (Format-Mib (Get-Median $rssArray)), (Format-Mib $rssStats.Maximum),
        (Format-Mib $privateStats.Minimum), (Format-Mib (Get-Median $privateArray)), (Format-Mib $privateStats.Maximum))
} finally {
    if ($null -eq $savedPassphrase) { Remove-Item Env:TETHEROLIDE_DB_PASSPHRASE -ErrorAction SilentlyContinue }
    else { $env:TETHEROLIDE_DB_PASSPHRASE = $savedPassphrase }
    if ($null -ne $imageCopy) { Remove-DirectoryWithRetry -Directory $imageCopy.Root }
}
