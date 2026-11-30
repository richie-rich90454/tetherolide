param(
    [Parameter(Mandatory = $true)]
    [string]$DistributionRoot
)

$ErrorActionPreference = "Stop"

$repo = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
if ([IO.Path]::IsPathRooted($DistributionRoot)) {
    $dest = [IO.Path]::GetFullPath($DistributionRoot)
} else {
    $dest = [IO.Path]::GetFullPath((Join-Path $repo $DistributionRoot))
}

New-Item -ItemType Directory -Force -Path $dest | Out-Null

$staged = @()
foreach ($name in @("LICENSE", "NOTICE")) {
    $source = Join-Path $repo $name
    if (-not (Test-Path -LiteralPath $source -PathType Leaf)) {
        throw "Missing source file: $source"
    }
    $target = Join-Path $dest $name
    Copy-Item -LiteralPath $source -Destination $target -Force
    $staged += $target
}

$licenseRoot = Join-Path $repo "licenses"
$targetLicenseRoot = Join-Path $dest "licenses"
foreach ($file in @(Get-ChildItem -LiteralPath $licenseRoot -Recurse -File)) {
    $relative = $file.FullName.Substring($licenseRoot.Length).TrimStart('\', '/')
    $target = Join-Path $targetLicenseRoot $relative
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
    Copy-Item -LiteralPath $file.FullName -Destination $target -Force
    $staged += $target
}

foreach ($file in $staged) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) {
        throw "Staged file is missing: $file"
    }
}

Write-Host "Staged $($staged.Count) notice files into $dest"
Write-Host "  LICENSE"
Write-Host "  NOTICE"
Write-Host "  licenses/** ($($staged.Count - 2) files)"
