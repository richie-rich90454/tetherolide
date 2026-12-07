param(
    [Parameter(Mandatory = $true)]
    [string]$DistributionRoot,
    [string]$OutputFile = "release-manifest.txt",
    [string]$SignatureFile,
    # Optional signer command. Defaults to $env:TETHEROLIDE_SIGNER. No key material
    # is stored here; the signer gets its key from the environment or an agent.
    [string]$SignerExecutable,
    # Tokens {manifest} and {signature} are replaced. Defaults to: <manifest> <signature>.
    [string[]]$SignerArguments = @()
)

$ErrorActionPreference = "Stop"

$root = [IO.Path]::GetFullPath($DistributionRoot)
if (-not (Test-Path -LiteralPath $root -PathType Container)) {
    throw "Not a directory: $root"
}
$manifestPath = [IO.Path]::GetFullPath($OutputFile)
if (-not $SignatureFile) { $SignatureFile = "$manifestPath.sig" }
$signaturePath = [IO.Path]::GetFullPath($SignatureFile)

$excluded = @($manifestPath, $signaturePath)
$lines = @("# Tetherolide release manifest v1")
$count = 0
foreach ($file in @(Get-ChildItem -LiteralPath $root -Recurse -File -Force | Sort-Object FullName)) {
    $full = [IO.Path]::GetFullPath($file.FullName)
    if ($excluded -contains $full) { continue }
    $relative = [IO.Path]::GetRelativePath($root, $full).Replace('\', '/')
    $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $full).Hash.ToLowerInvariant()
    $lines += "$hash  $relative"
    $count++
}
[IO.File]::WriteAllText($manifestPath, (($lines -join "`n") + "`n"), [Text.UTF8Encoding]::new($false))
Write-Host "Manifest: $manifestPath ($count artifacts)"

if (-not $SignerExecutable) { $SignerExecutable = $env:TETHEROLIDE_SIGNER }
if (-not $SignerExecutable) {
    Write-Host "No signer configured. Set TETHEROLIDE_SIGNER or pass -SignerExecutable to sign."
    exit 0
}
if (-not (Test-Path -LiteralPath $SignerExecutable -PathType Leaf) -and
        -not (Get-Command $SignerExecutable -ErrorAction SilentlyContinue)) {
    throw "Signer command not found: $SignerExecutable"
}

$arguments = @()
foreach ($argument in $SignerArguments) {
    $arguments += $argument.Replace("{manifest}", $manifestPath).Replace("{signature}", $signaturePath)
}
if ($arguments.Count -eq 0) { $arguments = @($manifestPath, $signaturePath) }

& $SignerExecutable @arguments
if ($LASTEXITCODE -ne 0) {
    throw "Signer failed with exit code $LASTEXITCODE"
}
if (-not (Test-Path -LiteralPath $signaturePath -PathType Leaf)) {
    throw "Signer exited 0 but produced no signature at $signaturePath"
}
Write-Host "Signature: $signaturePath"
