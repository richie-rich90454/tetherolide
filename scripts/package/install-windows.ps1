param(
    [Parameter(Mandatory = $true)]
    [string]$AppImageDirectory,
    # Per-user install root; the app lives in <InstallRoot>\Tetherolide\<version>.
    # No elevation is required because files stay under the user profile and the
    # file association is written to HKCU.
    [string]$InstallRoot = (Join-Path $env:LOCALAPPDATA "Programs"),
    [string]$Version,
    [switch]$Uninstall,
    [switch]$VerifyOnly,
    # Skips the HKCU file association and the Start menu/desktop shortcuts so a
    # throwaway install can be verified without touching the real user profile.
    [switch]$SkipShellIntegration,
    # Data directory used by -PurgeData; defaults to the OS application-data location.
    [string]$DataDirectory,
    # Only valid with -Uninstall: removes the data directory after the app files.
    [switch]$PurgeData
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
$startMenuShortcut = Join-Path $programs "$name.lnk"
$desktop = [Environment]::GetFolderPath([Environment+SpecialFolder]::DesktopDirectory)
if (-not $desktop) { $desktop = Join-Path $env:USERPROFILE "Desktop" }
$desktopShortcut = Join-Path $desktop "$name.lnk"
$family = Join-Path $root $name
$uninstaller = Join-Path $family "uninstall.ps1"

if (-not $DataDirectory) {
    if ($env:APPDATA) {
        $DataDirectory = Join-Path $env:APPDATA $name
    } else {
        $DataDirectory = Join-Path $env:USERPROFILE "AppData\Roaming\$name"
    }
}
$dataRoot = [IO.Path]::GetFullPath($DataDirectory)
if ($PurgeData -and -not $Uninstall) {
    throw "-PurgeData is only valid together with -Uninstall."
}

# .tethel holds an exported conversation JSON document (see ConversationExporter).
$associationExtension = ".tethel"
$progId = "Tetherolide.Conversation"
$extensionKey = "HKCU:\Software\Classes\$associationExtension"
$progIdKey = "HKCU:\Software\Classes\$progId"
$commandKey = Join-Path $progIdKey "shell\open\command"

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
$exePath = Join-Path $installed $exeName
$associationCommand = '"{0}" "%1"' -f $exePath

function Get-State {
    $associated = $false
    if ((Test-Path -LiteralPath $extensionKey) -and (Test-Path -LiteralPath $commandKey)) {
        $extensionValue = (Get-ItemProperty -LiteralPath $extensionKey -ErrorAction SilentlyContinue).'(default)'
        $commandValue = (Get-ItemProperty -LiteralPath $commandKey -ErrorAction SilentlyContinue).'(default)'
        $associated = ($extensionValue -eq $progId) -and ($commandValue -eq $associationCommand)
    }
    return [pscustomobject]@{
        Exe             = (Test-Path -LiteralPath $exePath -PathType Leaf)
        Installed       = (Test-Path -LiteralPath $installed -PathType Container)
        Shortcut        = (Test-Path -LiteralPath $startMenuShortcut -PathType Leaf)
        DesktopShortcut = (Test-Path -LiteralPath $desktopShortcut -PathType Leaf)
        Association     = $associated
        Uninstaller     = (Test-Path -LiteralPath $uninstaller -PathType Leaf)
    }
}

function New-AppShortcut([string]$shortcutPath) {
    $parent = Split-Path -Parent $shortcutPath
    New-Item -ItemType Directory -Force -Path $parent | Out-Null
    $wsh = New-Object -ComObject WScript.Shell
    $lnk = $wsh.CreateShortcut($shortcutPath)
    $lnk.TargetPath = $exePath
    $lnk.WorkingDirectory = $installed
    $lnk.IconLocation = "$exePath,0"
    $lnk.Description = "$name $Version"
    $lnk.Save()
}

if ($VerifyOnly) {
    $state = Get-State
    if ($Uninstall) {
        $ok = if ($SkipShellIntegration) {
            -not ($state.Exe -or $state.Installed -or $state.Uninstaller)
        } else {
            -not ($state.Exe -or $state.Installed -or $state.Shortcut -or
                $state.DesktopShortcut -or $state.Association -or $state.Uninstaller)
        }
    } else {
        $shell = if ($SkipShellIntegration) {
            $true
        } else {
            $state.Shortcut -and $state.DesktopShortcut -and $state.Association
        }
        $ok = $state.Exe -and $state.Installed -and $state.Uninstaller -and $shell
    }
    Write-Host ("VerifyOnly uninstall={0} exe={1} dir={2} startMenu={3} desktop={4} association={5} uninstaller={6}" -f `
        $Uninstall.IsPresent, $state.Exe, $state.Installed, $state.Shortcut,
        $state.DesktopShortcut, $state.Association, $state.Uninstaller)
    if (-not $ok) { throw "Verification failed for requested state." }
    Write-Host "VERIFY OK"
    exit 0
}

if ($Uninstall) {
    if (Test-Path -LiteralPath $installed) { Remove-Item -LiteralPath $installed -Recurse -Force }
    if (-not $SkipShellIntegration) {
        if (Test-Path -LiteralPath $startMenuShortcut) { Remove-Item -LiteralPath $startMenuShortcut -Force }
        if (Test-Path -LiteralPath $desktopShortcut) { Remove-Item -LiteralPath $desktopShortcut -Force }
        # Only remove the extension key when it still points at this install's progid.
        if (Test-Path -LiteralPath $extensionKey) {
            $extensionValue = (Get-ItemProperty -LiteralPath $extensionKey -ErrorAction SilentlyContinue).'(default)'
            if ($extensionValue -eq $progId) { Remove-Item -LiteralPath $extensionKey -Recurse -Force }
        }
        if (Test-Path -LiteralPath $progIdKey) { Remove-Item -LiteralPath $progIdKey -Recurse -Force }
    }
    if (Test-Path -LiteralPath $uninstaller) { Remove-Item -LiteralPath $uninstaller -Force }
    if ((Test-Path -LiteralPath $family) -and @(Get-ChildItem -LiteralPath $family -Force).Count -eq 0) {
        Remove-Item -LiteralPath $family -Force
    }
    $dataPreserved = Test-Path -LiteralPath $dataRoot
    if ($PurgeData) {
        $volumeRoot = [IO.Path]::GetPathRoot($dataRoot)
        if ($dataRoot.TrimEnd('\') -eq $volumeRoot.TrimEnd('\')) {
            throw "Refusing to purge a volume root: $dataRoot"
        }
        if ($dataPreserved) { Remove-Item -LiteralPath $dataRoot -Recurse -Force }
        $dataPreserved = $false
    }
    $state = Get-State
    Write-Host "Uninstalled $name $Version from $root"
    Write-Host ("exe={0} dir={1} startMenu={2} desktop={3} association={4} uninstaller={5}" -f `
        $state.Exe, $state.Installed, $state.Shortcut, $state.DesktopShortcut,
        $state.Association, $state.Uninstaller)
    Write-Host ("Data directory: {0} (exists={1})" -f $dataRoot, $dataPreserved)
    exit 0
}

if (-not (Test-Path -LiteralPath (Join-Path $source $exeName) -PathType Leaf)) {
    throw "App image is missing ${exeName}: $source"
}
New-Item -ItemType Directory -Force -Path $family | Out-Null
Copy-Item -LiteralPath $source -Destination $installed -Recurse -Force

$mainScript = Join-Path $PSScriptRoot "install-windows.ps1"
$skipArgument = if ($SkipShellIntegration) { " -SkipShellIntegration" } else { "" }
$script = @"
param([switch]`$VerifyOnly)
& '$mainScript' -AppImageDirectory '$source' -InstallRoot '$root' -Version '$Version' -Uninstall$skipArgument -VerifyOnly:`$VerifyOnly
"@
$script | Out-File -FilePath $uninstaller -Encoding utf8

if (-not $SkipShellIntegration) {
    # Idempotent: every write overwrites the previous value.
    New-Item -Path $extensionKey -Force | Out-Null
    New-Item -Path $commandKey -Force | Out-Null
    Set-ItemProperty -LiteralPath $extensionKey -Name "(default)" -Value $progId
    Set-ItemProperty -LiteralPath $progIdKey -Name "(default)" -Value "Tetherolide conversation"
    Set-ItemProperty -LiteralPath $commandKey -Name "(default)" -Value $associationCommand

    New-AppShortcut $startMenuShortcut
    New-AppShortcut $desktopShortcut
}

$state = Get-State
Write-Host "Installed $name $Version to $installed"
Write-Host ("exe={0} dir={1} startMenu={2} desktop={3} association={4} uninstaller={5}" -f `
    $state.Exe, $state.Installed, $state.Shortcut, $state.DesktopShortcut,
    $state.Association, $state.Uninstaller)
if ($SkipShellIntegration) {
    Write-Host "Shell integration: skipped (no shortcuts or file association written)"
} else {
    Write-Host "Start menu: $startMenuShortcut"
    Write-Host "Desktop:    $desktopShortcut"
    Write-Host "Association: $associationExtension -> $progId"
}
Write-Host "Uninstaller: $uninstaller"
