# Compares the current [benchmark] output with the recorded baseline.
#
# A metric counts as a regression when it is slower than the baseline mean by
# more than the percentage limit, and - when the baseline records a non-zero
# standard deviation - also by more than the deviation limit. Requiring both
# keeps noisy microbenchmarks from failing on ordinary variance while still
# catching a large, statistically significant slowdown. Without variance data
# only the percentage limit applies.
#
# Usage, from the repository root:
#   pwsh -File scripts/development/compare-benchmarks.ps1
#   pwsh -File scripts/development/compare-benchmarks.ps1 -Current path/to/benchmark-output.txt
#   pwsh -File scripts/development/compare-benchmarks.ps1 -WriteBaseline
#
# -Current accepts a file or a directory (surefire reports are a directory).
# -WriteBaseline records the current metrics with stdev 0 for later runs.

[CmdletBinding()]
param(
    [string]$Current = "target/surefire-reports",
    [string]$Baseline = "scripts/development/performance-baseline.json",
    [double]$DeviationLimit = 3.0,
    [double]$PercentLimit = 0.20,
    [switch]$WriteBaseline
)

$ErrorActionPreference = 'Stop'

function Get-BenchmarkLines([string]$Path) {
    if (-not (Test-Path -LiteralPath $Path)) {
        throw "Benchmark input not found: $Path"
    }
    $item = Get-Item -LiteralPath $Path
    if ($item.PSIsContainer) {
        $files = Get-ChildItem -LiteralPath $Path -Recurse -File -Include 'TEST-*.xml', '*.txt'
    }
    else {
        $files = @($item)
    }
    $lines = New-Object System.Collections.ArrayList
    foreach ($file in $files) {
        foreach ($line in (Get-Content -LiteralPath $file.FullName)) {
            if ($line -match '\[benchmark\]') {
                [void]$lines.Add($line)
            }
        }
    }
    return $lines
}

function Get-BenchmarkMetrics([string]$Path) {
    $metrics = [ordered]@{}
    foreach ($line in (Get-BenchmarkLines $Path)) {
        $content = $line.Substring($line.IndexOf('[benchmark]') + '[benchmark]'.Length)
        $content = $content -replace '\]\]>.*$', '' -replace '<[^>]+>', ''
        foreach ($segment in ($content -split ';')) {
            $match = [regex]::Match($segment.Trim(),
                '^(?<name>.+):\s*(?<value>[0-9]+(?:\.[0-9]+)?)\s*(?<unit>ms/run|ms|MiB/run|MiB)$')
            if (-not $match.Success) {
                continue
            }
            $unit = $match.Groups['unit'].Value
            if ($unit -notlike 'ms*') {
                continue
            }
            $name = $match.Groups['name'].Value.Trim()
            if ($metrics.Contains($name)) {
                throw "Duplicate benchmark metric '$name' in $Path; give each probe a unique name."
            }
            $metrics[$name] = [pscustomobject]@{
                value = [double]$match.Groups['value'].Value
                unit  = $unit
            }
        }
    }
    if ($metrics.Count -eq 0) {
        throw "No [benchmark] millisecond metrics found in $Path"
    }
    return $metrics
}

function Compare-BenchmarkMetrics($BaselineMetrics, $CurrentMetrics) {
    $failures = New-Object System.Collections.ArrayList
    foreach ($name in $CurrentMetrics.Keys) {
        $measured = [double]$CurrentMetrics[$name].value
        $property = $BaselineMetrics.PSObject.Properties[$name]
        if ($null -eq $property) {
            Write-Host ("NEW   {0} = {1} {2} (no baseline)" -f $name, $measured, $CurrentMetrics[$name].unit)
            continue
        }
        $mean = [double]$property.Value.mean
        $stdev = [double]$property.Value.stdev
        $delta = $measured - $mean
        $change = 0.0
        if ($mean -ne 0) {
            $change = ($delta / [Math]::Abs($mean)) * 100
        }
        $significant = $false
        $reason = ''
        $percentExceeded = $delta -gt ($PercentLimit * [Math]::Abs($mean))
        if ($stdev -gt 0) {
            # With variance data, require both a large relative and a statistical change;
            # otherwise sub-millisecond metrics fail on ordinary noise.
            if ($percentExceeded -and $delta -gt ($DeviationLimit * $stdev)) {
                $significant = $true
                $reason = "more than $([int]($PercentLimit * 100))% and $DeviationLimit standard deviations slower"
            }
        }
        elseif ($percentExceeded) {
            $significant = $true
            $reason = "more than $([int]($PercentLimit * 100))% slower"
        }
        if ($significant) {
            Write-Host ("FAIL  {0} = {1} {2} (baseline {3} +/- {4}, {5:0.0}%: {6})" -f
                $name, $measured, $CurrentMetrics[$name].unit, $mean, $stdev, $change, $reason)
            [void]$failures.Add($name)
        }
        else {
            Write-Host ("ok    {0} = {1} {2} (baseline {3}, {4:0.0}%)" -f
                $name, $measured, $CurrentMetrics[$name].unit, $mean, $change)
        }
    }
    foreach ($property in $BaselineMetrics.PSObject.Properties) {
        if (-not $CurrentMetrics.Contains($property.Name)) {
            Write-Host "SKIP  $($property.Name) (baseline metric not in this run)"
        }
    }
    return $failures
}

$currentMetrics = Get-BenchmarkMetrics -Path $Current

if ($WriteBaseline) {
    $metrics = [ordered]@{}
    foreach ($name in ($currentMetrics.Keys | Sort-Object)) {
        $metrics[$name] = [ordered]@{
            mean  = $currentMetrics[$name].value
            stdev = 0.0
            unit  = $currentMetrics[$name].unit
        }
    }
    $document = [ordered]@{
        version    = 1
        recordedAt = (Get-Date -Format 'yyyy-MM-dd')
        source     = "$Current (recorded run)"
        note       = "mean and stdev use each metric's unit; stdev 0 means no variance data yet, so only the percentage limit applies"
        metrics    = $metrics
    }
    $document | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $Baseline -Encoding UTF8
    Write-Host "Wrote baseline with $($metrics.Count) metrics to $Baseline"
    exit 0
}

if (-not (Test-Path -LiteralPath $Baseline)) {
    throw "Baseline not found: $Baseline (run with -WriteBaseline once)"
}

$baselineDocument = Get-Content -LiteralPath $Baseline -Raw | ConvertFrom-Json
$failures = Compare-BenchmarkMetrics -BaselineMetrics $baselineDocument.metrics -CurrentMetrics $currentMetrics
if ($failures.Count -gt 0) {
    throw "$($failures.Count) benchmark regression(s) exceeded the limits."
}

Write-Host "No significant benchmark regression."
