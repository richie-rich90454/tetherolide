param(
    [Parameter(Mandatory = $true)]
    [string]$AppImageDirectory,
    [Parameter(Mandatory = $true)]
    [string]$InstallRoot,
    [string]$Version,
    [switch]$Uninstall,
    [switch]$VerifyOnly
)

$ErrorActionPreference = "Stop"

$repo = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
function Resolve-Location([string]$path) {
    if ([IO.Path]::IsPathRooted($path)) { return [IO.Path]::GetFullPath($path) }
    return [IO.Path]::GetFullPath((Join-Path $repo $path))
}

$source = Resolve-Location $AppImageDirectory
$root = Resolve-Location $InstallRoot
$name = "Tetherolide"
$programs = Join-Path $env:APPDATA "Microsoft\Windows\Start Menu\Programs"
$shortcut = Join-Path $programs "$name.lnk"
$family = Join-Path $root $name
$uninstaller = Join-Path $family "uninstall.ps1"

if (-not $Version) {
    if (($Uninstall -or $VerifyOnly) -and (Test-Path -LiteralPath $family -PathType Container)) {
        $installedVersion = @(Get-ChildItem -LiteralPath $family -Directory -ErrorAction SilentlyContinue | Select-Object -First 1)
        if ($installedVersion.Count -gt 0) { $Version = $installedVersion[0].Name }
    }
    if (-not $Version -and (Test-Path -LiteralPath $source -PathType Container)) {
        $jar = Get-ChildItem -LiteralPath $source -Recurse -Filter "tetherolide-*.jar" -File | Select-Object -First 1
        if ($jar -and $jar.Name -match '^tetherolide-(.+)\.jar$') { $Version = $Matches[1] }
    }
    if (-not $Version) { throw "Cannot determine version; pass -Version explicitly." }
}
$installed = Join-Path $family $Version
$exeName = "$name.exe"

function Get-State {
    return [pscustomobject]@{
        Exe        = (Test-Path -LiteralPath (Join-Path $installed $exeName) -PathType Leaf)
        Installed  = (Test-Path -LiteralPath $installed -PathType Container)
        Shortcut   = (Test-Path -LiteralPath $shortcut -PathType Leaf)
        Uninstaller = (Test-Path -LiteralPath $uninstaller -PathType Leaf)
    }
}

if ($VerifyOnly) {
    $state = Get-State
    if ($Uninstall) {
        $ok = -not ($state.Exe -or $state.Installed -or $state.Shortcut -or $state.Uninstaller)
    } else {
        $ok = $state.Exe -and $state.Installed -and $state.Shortcut -and $state.Uninstaller
    }
    Write-Host ("VerifyOnly uninstall={0} exe={1} dir={2} shortcut={3} uninstaller={4}" -f $Uninstall.IsPresent, $state.Exe, $state.Installed, $state.Shortcut, $state.Uninstaller)
    if (-not $ok) { throw "Verification failed for requested state." }
    Write-Host "VERIFY OK"
    exit 0
}

if ($Uninstall) {
    if (Test-Path -LiteralPath $installed) { Remove-Item -LiteralPath $installed -Recurse -Force }
    if (Test-Path -LiteralPath $shortcut) { Remove-Item -LiteralPath $shortcut -Force }
    if (Test-Path -LiteralPath $uninstaller) { Remove-Item -LiteralPath $uninstaller -Force }
    if ((Test-Path -LiteralPath $family) -and @(Get-ChildItem -LiteralPath $family -Force).Count -eq 0) {
        Remove-Item -LiteralPath $family -Force
    }
    $state = Get-State
    Write-Host "Uninstalled $name $Version from $root"
    Write-Host ("exe={0} dir={1} shortcut={2} uninstaller={3}" -f $state.Exe, $state.Installed, $state.Shortcut, $state.Uninstaller)
    exit 0
}

if (-not (Test-Path -LiteralPath (Join-Path $source $exeName) -PathType Leaf)) {
    throw "App image is missing ${exeName}: $source"
}
New-Item -ItemType Directory -Force -Path $family | Out-Null
Copy-Item -LiteralPath $source -Destination $installed -Recurse -Force

$mainScript = Join-Path $PSScriptRoot "install-windows.ps1"
$script = @"
param([switch]`$VerifyOnly)
& '$mainScript' -AppImageDirectory '$source' -InstallRoot '$root' -Version '$Version' -Uninstall -VerifyOnly:`$VerifyOnly
"@
$script | Out-File -FilePath $uninstaller -Encoding utf8

$wsh = New-Object -ComObject WScript.Shell
$lnk = $wsh.CreateShortcut($shortcut)
$lnk.TargetPath = Join-Path $installed $exeName
$lnk.WorkingDirectory = $installed
$lnk.IconLocation = "$(Join-Path $installed $exeName),0"
$lnk.Description = "$name $Version"
$lnk.Save()

$state = Get-State
Write-Host "Installed $name $Version to $installed"
Write-Host ("exe={0} dir={1} shortcut={2} uninstaller={3}" -f $state.Exe, $state.Installed, $state.Shortcut, $state.Uninstaller)
Write-Host "Shortcut: $shortcut"
Write-Host "Uninstaller: $uninstaller"
