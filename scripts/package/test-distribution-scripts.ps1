# Exercises the distribution scripts end to end in temp directories.
# Runs on any OS with PowerShell 7 (also used by CI on ubuntu-latest).
$ErrorActionPreference = "Stop"

$repo = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
$pwsh = (Get-Process -Id $PID).Path
$tempRoot = Join-Path ([IO.Path]::GetTempPath()) ("tetherolide-script-test-" + [Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force -Path $tempRoot | Out-Null
$failures = 0

function Invoke-Script([string]$script, [string[]]$arguments) {
    & $pwsh -NoProfile -File $script @arguments | Out-Host
    return $LASTEXITCODE
}

function Assert-Exit([int]$expected, [int]$actual, [string]$label) {
    if ($expected -ne $actual) {
        Write-Host "FAIL: $label (expected exit $expected, got $actual)"
        $script:failures++
    } else {
        Write-Host "PASS: $label (exit $actual)"
    }
}

function Write-Text([string]$path, [string]$content) {
    $parent = Split-Path -Parent $path
    if ($parent) { New-Item -ItemType Directory -Force -Path $parent | Out-Null }
    [IO.File]::WriteAllText($path, $content)
}

try {
    $parityScript = Join-Path $repo "scripts/package/verify-install-parity.ps1"
    $portable = Join-Path $tempRoot "portable"
    $installed = Join-Path $tempRoot "installed"
    Write-Text (Join-Path $portable "a.txt") "alpha"
    Write-Text (Join-Path $portable "sub/b.txt") "beta"
    Write-Text (Join-Path $installed "a.txt") "alpha"
    Write-Text (Join-Path $installed "sub/b.txt") "beta"
    Write-Text (Join-Path $installed "uninstall.ps1") "installer only"

    Assert-Exit 0 (Invoke-Script $parityScript @(
        "-PortableImage", $portable, "-InstalledDirectory", $installed,
        "-AllowList", "uninstall.ps1")) "parity with allow-list"
    Assert-Exit 1 (Invoke-Script $parityScript @(
        "-PortableImage", $portable, "-InstalledDirectory", $installed)) "parity without allow-list"
    Write-Text (Join-Path $installed "a.txt") "changed"
    Assert-Exit 1 (Invoke-Script $parityScript @(
        "-PortableImage", $portable, "-InstalledDirectory", $installed,
        "-AllowList", "uninstall.ps1")) "parity detects hash change"

    $release = Join-Path $tempRoot "release"
    Write-Text (Join-Path $release "artifact-one.txt") "one"
    Write-Text (Join-Path $release "nested/artifact-two.bin") "two"
    $manifest = Join-Path $release "release-manifest.txt"
    $manifestScript = Join-Path $repo "scripts/package/release-manifest.ps1"
    $verifyScript = Join-Path $repo "scripts/package/verify-release.ps1"

    Assert-Exit 0 (Invoke-Script $manifestScript @(
        "-DistributionRoot", $release, "-OutputFile", $manifest)) "manifest generation"
    Assert-Exit 0 (Invoke-Script $verifyScript @(
        "-DistributionRoot", $release, "-ManifestFile", $manifest)) "manifest verification"
    Write-Text (Join-Path $release "artifact-one.txt") "tampered"
    Assert-Exit 1 (Invoke-Script $verifyScript @(
        "-DistributionRoot", $release, "-ManifestFile", $manifest)) "manifest detects tampering"
    Write-Text (Join-Path $release "artifact-one.txt") "one"
    Write-Text (Join-Path $release "unexpected.txt") "extra"
    Assert-Exit 1 (Invoke-Script $verifyScript @(
        "-DistributionRoot", $release, "-ManifestFile", $manifest)) "manifest detects unlisted artifact"
} finally {
    $tempBase = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
    $resolved = [IO.Path]::GetFullPath($tempRoot)
    if ($resolved.StartsWith($tempBase) -and (Split-Path -Leaf $resolved).StartsWith("tetherolide-script-test-")) {
        Remove-Item -LiteralPath $resolved -Recurse -Force -ErrorAction SilentlyContinue
    }
}

if ($failures -gt 0) {
    throw "$failures distribution script self-test(s) failed."
}
Write-Host "Distribution script self-tests passed."
# The negative cases leave a non-zero $LASTEXITCODE; the self-test itself passed.
exit 0
