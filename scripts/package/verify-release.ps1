param(
    [Parameter(Mandatory = $true)]
    [string]$DistributionRoot,
    [Parameter(Mandatory = $true)]
    [string]$ManifestFile,
    [string]$SignatureFile,
    # Optional verifier command. Defaults to $env:TETHEROLIDE_VERIFIER.
    [string]$VerifierExecutable,
    # Tokens {manifest} and {signature} are replaced. Defaults to: <manifest> <signature>.
    [string[]]$VerifierArguments = @()
)

$ErrorActionPreference = "Stop"

$root = [IO.Path]::GetFullPath($DistributionRoot)
if (-not (Test-Path -LiteralPath $root -PathType Container)) {
    throw "Not a directory: $root"
}
$manifestPath = [IO.Path]::GetFullPath($ManifestFile)
if (-not (Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
    throw "Manifest not found: $manifestPath"
}

$listed = @{}
$problems = @()
foreach ($line in @(Get-Content -LiteralPath $manifestPath)) {
    $trimmed = $line.Trim()
    if ($trimmed.Length -eq 0 -or $trimmed.StartsWith("#")) { continue }
    $parts = $trimmed -split '\s{2,}', 2
    if ($parts.Count -ne 2 -or $parts[0] -notmatch '^[0-9a-fA-F]{64}$') {
        $problems += "malformed manifest line: $trimmed"
        continue
    }
    $expected = $parts[0].ToLowerInvariant()
    $relative = $parts[1].Replace('\', '/')
    if ([IO.Path]::IsPathRooted($relative) -or $relative.Split('/') -contains "..") {
        $problems += "unsafe path in manifest: $relative"
        continue
    }
    if ($listed.ContainsKey($relative)) {
        $problems += "duplicate manifest entry: $relative"
        continue
    }
    $listed[$relative] = $expected
    $file = Join-Path $root $relative.Replace('/', [IO.Path]::DirectorySeparatorChar)
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) {
        $problems += "missing artifact: $relative"
        continue
    }
    $actual = (Get-FileHash -Algorithm SHA256 -LiteralPath $file).Hash.ToLowerInvariant()
    if ($actual -ne $expected) {
        $problems += "SHA-256 mismatch: $relative"
    }
}

$signaturePath = if ($SignatureFile) { [IO.Path]::GetFullPath($SignatureFile) } else { $null }
foreach ($file in @(Get-ChildItem -LiteralPath $root -Recurse -File -Force)) {
    $full = [IO.Path]::GetFullPath($file.FullName)
    if ($full -eq $manifestPath -or ($signaturePath -and $full -eq $signaturePath)) { continue }
    $relative = [IO.Path]::GetRelativePath($root, $full).Replace('\', '/')
    if (-not $listed.ContainsKey($relative)) {
        $problems += "unlisted artifact: $relative"
    }
}

if ($problems.Count -gt 0) {
    Write-Host "RELEASE VERIFICATION FAILED:"
    foreach ($problem in $problems) { Write-Host "  $problem" }
    exit 1
}

if ($signaturePath) {
    if (-not (Test-Path -LiteralPath $signaturePath -PathType Leaf)) {
        throw "Signature not found: $signaturePath"
    }
    if (-not $VerifierExecutable) { $VerifierExecutable = $env:TETHEROLIDE_VERIFIER }
    if (-not $VerifierExecutable) {
        throw "A signature was supplied but no verifier is configured. Set TETHEROLIDE_VERIFIER or pass -VerifierExecutable."
    }
    $arguments = @()
    foreach ($argument in $VerifierArguments) {
        $arguments += $argument.Replace("{manifest}", $manifestPath).Replace("{signature}", $signaturePath)
    }
    if ($arguments.Count -eq 0) { $arguments = @($manifestPath, $signaturePath) }
    & $VerifierExecutable @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Signature verification failed with exit code $LASTEXITCODE"
    }
    Write-Host "Signature verified: $signaturePath"
}

Write-Host "RELEASE VERIFIED: $($listed.Count) artifacts match the manifest."
