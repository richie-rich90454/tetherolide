param(
    [string]$RuntimeProfile = "17",
    # App image produced by package-windows.ps1 or package-unix.ps1.
    [string]$AppImageDirectory = "target/dist/Tetherolide",
    [string]$OutputDirectory = "target/installers",
    [string]$AppVersion = "0.1.0",
    # Empty means every native installer type supported by the current OS.
    [string[]]$InstallerTypes = @(),
    [string]$LinuxMaintainer = "maintainers@tetherolide.org",
    # Keep going when a platform tool is missing; the default fails clearly instead.
    [switch]$AllowMissingTools
)

$ErrorActionPreference = "Stop"

$repo = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
function Resolve-Location([string]$path) {
    if ([IO.Path]::IsPathRooted($path)) { return [IO.Path]::GetFullPath($path) }
    return [IO.Path]::GetFullPath((Join-Path $repo $path))
}

$onWindows = [Runtime.InteropServices.RuntimeInformation]::IsOSPlatform(
    [Runtime.InteropServices.OSPlatform]::Windows)
$onMac = [Runtime.InteropServices.RuntimeInformation]::IsOSPlatform(
    [Runtime.InteropServices.OSPlatform]::OSX)
$onLinux = [Runtime.InteropServices.RuntimeInformation]::IsOSPlatform(
    [Runtime.InteropServices.OSPlatform]::Linux)

$jpackage = Get-Command "jpackage" -ErrorAction SilentlyContinue
if (-not $jpackage) {
    throw "jpackage was not found on PATH. Install a JDK that includes jpackage."
}

$appImage = Resolve-Location $AppImageDirectory
if (-not (Test-Path -LiteralPath $appImage -PathType Container)) {
    throw "App image not found: $appImage. Build it first with scripts/package/package-windows.ps1 or scripts/build/package-unix.ps1."
}
$launcher = if ($onMac) {
    Join-Path $appImage "Contents/MacOS/Tetherolide"
} elseif ($onWindows) {
    Join-Path $appImage "Tetherolide.exe"
} else {
    Join-Path $appImage "bin/Tetherolide"
}
if (-not (Test-Path -LiteralPath $launcher -PathType Leaf)) {
    throw "App image at $appImage does not contain the expected launcher: $launcher"
}

$out = Resolve-Location $OutputDirectory
New-Item -ItemType Directory -Force -Path $out | Out-Null

if ($InstallerTypes.Count -eq 0) {
    if ($onWindows) { $InstallerTypes = @("msi", "exe") }
    elseif ($onMac) { $InstallerTypes = @("dmg", "pkg") }
    elseif ($onLinux) { $InstallerTypes = @("deb", "rpm") }
    else { throw "Unsupported operating system for native installers." }
}

# Tool required by jpackage for each installer type.
function Get-RequiredTools([string]$type) {
    switch ($type) {
        "msi" { return @("candle", "light") }
        "exe" { return @("candle", "light") }
        "dmg" { return @("hdiutil") }
        "pkg" { return @("productbuild") }
        "deb" { return @("dpkg-deb", "fakeroot") }
        "rpm" { return @("rpmbuild") }
        default { throw "Unknown installer type '$type'. Use msi, exe, dmg, pkg, deb, or rpm." }
    }
}

function Add-PlatformArguments([string]$type, [System.Collections.Generic.List[string]]$arguments) {
    switch ($type) {
        "msi" {
            $arguments.AddRange([string[]]@("--win-menu", "--win-shortcut", "--win-per-user-install",
                "--win-menu-group", "Tetherolide", "--win-dir-chooser"))
        }
        "exe" {
            $arguments.AddRange([string[]]@("--win-menu", "--win-shortcut", "--win-per-user-install",
                "--win-menu-group", "Tetherolide", "--win-dir-chooser"))
        }
        "dmg" { $arguments.AddRange([string[]]@("--mac-package-name", "Tetherolide")) }
        "pkg" {
            $arguments.AddRange([string[]]@("--mac-package-name", "Tetherolide",
                "--mac-package-identifier", "com.tetherolide.app"))
        }
        "deb" {
            $arguments.AddRange([string[]]@("--linux-shortcut", "--linux-menu-group", "Utility",
                "--linux-package-name", "tetherolide", "--linux-deb-maintainer", $LinuxMaintainer))
        }
        "rpm" {
            $arguments.AddRange([string[]]@("--linux-shortcut", "--linux-menu-group", "Utility",
                "--linux-package-name", "tetherolide", "--linux-rpm-license-type", "GPL-3.0-only"))
        }
    }
}

$built = @()
$skipped = @()
foreach ($type in $InstallerTypes) {
    $missing = @()
    foreach ($tool in @(Get-RequiredTools $type)) {
        if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) { $missing += $tool }
    }
    if ($missing.Count -gt 0) {
        $message = "Cannot build '$type' installer: missing $($missing -join ', ')."
        if (-not $AllowMissingTools) {
            throw "$message Install the tool or pass -AllowMissingTools to skip."
        }
        Write-Warning "$message Skipped."
        $skipped += $type
        continue
    }

    $arguments = [System.Collections.Generic.List[string]]::new()
    $arguments.AddRange([string[]]@("--type", $type, "--name", "Tetherolide",
        "--app-version", $AppVersion, "--app-image", $appImage, "--dest", $out,
        "--vendor", "Tetherolide"))
    Add-PlatformArguments $type $arguments

    Write-Host "jpackage $($arguments -join ' ')"
    & $jpackage.Source $arguments.ToArray()
    if ($LASTEXITCODE -ne 0) {
        throw "jpackage failed for installer type '$type' with exit code $LASTEXITCODE"
    }
    $built += $type
}

Write-Host "Runtime profile: Java $RuntimeProfile"
Write-Host "Built installers: $($built -join ', ')"
if ($skipped.Count -gt 0) { Write-Host "Skipped installers: $($skipped -join ', ')" }
Write-Host "Output: $out"
Write-Host "These packages were produced by jpackage; they are not verified until installed and launched."
