param(
    [Parameter(Mandatory = $true)]
    [string]$FirstRoot,
    [Parameter(Mandatory = $true)]
    [string]$SecondRoot
)

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.IO.Compression.FileSystem

$repo = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path

function Resolve-Root([string]$path) {
    if ([IO.Path]::IsPathRooted($path)) { return [IO.Path]::GetFullPath($path) }
    return [IO.Path]::GetFullPath((Join-Path $repo $path))
}

function Get-Tracked([string]$dir) {
    $map = @{}
    $base = $dir.Replace('\', '/').Length
    foreach ($file in @(Get-ChildItem -LiteralPath $dir -Recurse -File -Force)) {
        $normalized = $file.FullName.Replace('\', '/')
        if ($normalized -match '/runtime/') { continue }
        $relative = $normalized.Substring($base).TrimStart('/')
        $isJar = $file.Extension -ieq '.jar'
        $isRootNotice = ($relative -ieq 'NOTICE') -or ($relative -ieq 'LICENSE')
        $isLicenseTree = $relative -like 'licenses/*'
        if (-not ($isJar -or $isRootNotice -or $isLicenseTree)) { continue }
        $key = if ($isJar) { $file.Name } else { $relative }
        if ($map.ContainsKey($key)) {
            throw "Duplicate tracked entry '$key' under $dir"
        }
        $map[$key] = $file.FullName
    }
    return $map
}

function Get-EntryCount([string]$jar) {
    $zip = [IO.Compression.ZipFile]::OpenRead($jar)
    try { return $zip.Entries.Count } finally { $zip.Dispose() }
}

function Get-Hash([string]$file) {
    return (Get-FileHash -Algorithm SHA256 -LiteralPath $file).Hash
}

$first = Resolve-Root $FirstRoot
$second = Resolve-Root $SecondRoot
foreach ($dir in @($first, $second)) {
    if (-not (Test-Path -LiteralPath $dir -PathType Container)) {
        throw "Not a directory: $dir"
    }
}

$mapA = Get-Tracked $first
$mapB = Get-Tracked $second
$mismatches = @()

$nameDiff = @(Compare-Object -ReferenceObject @($mapA.Keys | Sort-Object) -DifferenceObject @($mapB.Keys | Sort-Object))
foreach ($entry in $nameDiff) {
    $side = if ($entry.SideIndicator -eq '<=') { 'first' } else { 'second' }
    $mismatches += "file name only in $side root: $($entry.InputObject)"
}

$jarNames = @($mapA.Keys | Where-Object { $_ -like '*.jar' } | Sort-Object)
foreach ($name in $jarNames) {
    if (-not $mapB.ContainsKey($name)) { continue }
    $fileA = $mapA[$name]
    $fileB = $mapB[$name]
    if ((Get-Hash $fileA) -ne (Get-Hash $fileB)) {
        $mismatches += "SHA-256 mismatch: $name"
    }
    $countA = Get-EntryCount $fileA
    $countB = Get-EntryCount $fileB
    if ($countA -ne $countB) {
        $mismatches += "jar entry count mismatch: $name ($countA vs $countB)"
    }
}

foreach ($name in @('NOTICE')) {
    if ($mapA.ContainsKey($name) -and $mapB.ContainsKey($name)) {
        if ((Get-Hash $mapA[$name]) -ne (Get-Hash $mapB[$name])) {
            $mismatches += "SHA-256 mismatch: $name"
        }
    }
}

Write-Host "First root:    $first"
Write-Host "Second root:   $second"
Write-Host "Tracked files: $($mapA.Count) vs $($mapB.Count)"
Write-Host "Jars compared: $($jarNames.Count)"
if ($mismatches.Count -eq 0) {
    Write-Host "PARITY OK: file names, jar entry counts, and SHA-256 of jars and NOTICE match."
    exit 0
}
Write-Host "PARITY FAILED:"
foreach ($mismatch in $mismatches) { Write-Host "  $mismatch" }
exit 1
