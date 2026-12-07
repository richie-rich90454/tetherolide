param(
    [Parameter(Mandatory = $true)]
    [string]$PortableImage,
    [Parameter(Mandatory = $true)]
    [string]$InstalledDirectory,
    # Installer-only artifacts (uninstaller, shortcuts copied into the tree, ...).
    # Wildcards are allowed and match the relative path with '/' separators.
    [string[]]$AllowList = @(),
    [string]$AllowListFile
)

$ErrorActionPreference = "Stop"

function Resolve-Root([string]$path) {
    return [IO.Path]::GetFullPath($path)
}

function Get-FileMap([string]$directory) {
    $map = @{}
    foreach ($file in @(Get-ChildItem -LiteralPath $directory -Recurse -File -Force)) {
        $relative = [IO.Path]::GetRelativePath($directory, $file.FullName).Replace('\', '/')
        if ($map.ContainsKey($relative)) { throw "Duplicate relative path '$relative' under $directory" }
        $map[$relative] = (Get-FileHash -Algorithm SHA256 -LiteralPath $file.FullName).Hash
    }
    return $map
}

$portable = Resolve-Root $PortableImage
$installed = Resolve-Root $InstalledDirectory
foreach ($directory in @($portable, $installed)) {
    if (-not (Test-Path -LiteralPath $directory -PathType Container)) {
        throw "Not a directory: $directory"
    }
}

$patterns = @($AllowList)
if ($AllowListFile) {
    if (-not (Test-Path -LiteralPath $AllowListFile -PathType Leaf)) {
        throw "Allow-list file not found: $AllowListFile"
    }
    foreach ($line in @(Get-Content -LiteralPath $AllowListFile)) {
        $trimmed = $line.Trim()
        if ($trimmed.Length -gt 0 -and -not $trimmed.StartsWith("#")) { $patterns += $trimmed }
    }
}

function Test-Allowed([string]$relative) {
    foreach ($pattern in $patterns) {
        if ($relative -like $pattern) { return $true }
    }
    return $false
}

$portableFiles = Get-FileMap $portable
$installedFiles = Get-FileMap $installed
$problems = @()
$matched = 0
$allowed = 0

foreach ($relative in @($portableFiles.Keys | Sort-Object)) {
    if (Test-Allowed $relative) { $allowed++; continue }
    if (-not $installedFiles.ContainsKey($relative)) {
        $problems += "missing from installed directory: $relative"
        continue
    }
    if ($portableFiles[$relative] -ne $installedFiles[$relative]) {
        $problems += "SHA-256 mismatch: $relative"
        continue
    }
    $matched++
}

foreach ($relative in @($installedFiles.Keys | Sort-Object)) {
    if (Test-Allowed $relative) {
        if (-not $portableFiles.ContainsKey($relative)) { $allowed++ }
        continue
    }
    if (-not $portableFiles.ContainsKey($relative)) {
        $problems += "only in installed directory: $relative"
    }
}

Write-Host "Portable image: $portable ($($portableFiles.Count) files)"
Write-Host "Installed dir:  $installed ($($installedFiles.Count) files)"
Write-Host "Matched: $matched  Allow-listed: $allowed  Patterns: $($patterns.Count)"
if ($problems.Count -eq 0) {
    Write-Host "INSTALL PARITY OK: every non-allow-listed file name and SHA-256 matches."
    exit 0
}
Write-Host "INSTALL PARITY FAILED:"
foreach ($problem in $problems) { Write-Host "  $problem" }
exit 1
