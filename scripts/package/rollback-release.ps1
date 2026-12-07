param(
    # Same root passed to install-windows.ps1; the app lives in <InstallRoot>\Tetherolide\<version>.
    [Parameter(Mandatory = $true)]
    [string]$InstallRoot,
    # A copy of the previous app-image (must contain Tetherolide.exe).
    [Parameter(Mandatory = $true)]
    [string]$BackupDirectory,
    [Parameter(Mandatory = $true)]
    [string]$Version,
    # Required to replace an existing installation directory.
    [switch]$Force
)

$ErrorActionPreference = "Stop"

$root = [IO.Path]::GetFullPath($InstallRoot)
$backup = [IO.Path]::GetFullPath($BackupDirectory)
$family = Join-Path $root "Tetherolide"
$installed = Join-Path $family $Version

if (-not (Test-Path -LiteralPath $backup -PathType Container)) {
    throw "Backup app-image not found: $backup"
}
if (-not (Test-Path -LiteralPath (Join-Path $backup "Tetherolide.exe") -PathType Leaf)) {
    throw "Backup is not a Windows app-image; missing Tetherolide.exe: $backup"
}
if ((Test-Path -LiteralPath $installed) -and -not $Force) {
    throw "Installation exists at $installed. Pass -Force to replace it with the backup."
}

New-Item -ItemType Directory -Force -Path $family | Out-Null
$previous = $null
if (Test-Path -LiteralPath $installed) {
    $stamp = Get-Date -Format "yyyyMMdd-HHmmss"
    $previous = "$installed.failed-$stamp"
    Move-Item -LiteralPath $installed -Destination $previous
}
Copy-Item -LiteralPath $backup -Destination $installed -Recurse -Force

if (-not (Test-Path -LiteralPath (Join-Path $installed "Tetherolide.exe") -PathType Leaf)) {
    throw "Rollback copy is incomplete; Tetherolide.exe missing at $installed"
}

Write-Host "Restored $installed from $backup"
if ($previous) { Write-Host "Previous image kept at $previous" }
Write-Host "Re-run install-windows.ps1 -VerifyOnly to check shortcuts and file associations."
