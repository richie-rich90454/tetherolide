param(
    [string]$ClasspathFile = 'target/analysis-classpath.txt',
    [string]$InventoryFile = 'licenses/third-party/INVENTORY.md',
    [string]$NoticeFile = 'NOTICE'
)

$ErrorActionPreference = 'Stop'

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path

function Resolve-RepoPath([string]$Path) {
    if ([IO.Path]::IsPathRooted($Path)) { return $Path }
    return (Join-Path $repoRoot $Path)
}

$classpathPath = Resolve-RepoPath $ClasspathFile
if (-not (Test-Path -LiteralPath $classpathPath -PathType Leaf)) {
    throw "Classpath file not found: $classpathPath. Resolve it first with: mvnw dependency:build-classpath -Dmdep.outputFile=$ClasspathFile -Dmdep.includeScope=test"
}

$inventoryPath = Resolve-RepoPath $InventoryFile
$noticePath = Resolve-RepoPath $NoticeFile
foreach ($required in @($inventoryPath, $noticePath)) {
    if (-not (Test-Path -LiteralPath $required -PathType Leaf)) {
        throw "Required file not found: $required"
    }
}

$inventory = Get-Content -LiteralPath $inventoryPath -Raw
$notice = Get-Content -LiteralPath $noticePath -Raw

# Maps a resolved artifact to the inventory entry that covers it. Transitive
# modules of an aggregator share that aggregator's license record.
function Get-InventoryKey([string]$ArtifactId) {
    if ($ArtifactId -like 'javafx-*') { return 'javafx-controls' }
    if ($ArtifactId -like 'junit-*' -or $ArtifactId -eq 'opentest4j' -or $ArtifactId -eq 'apiguardian-api') {
        return 'junit-jupiter'
    }
    if ($ArtifactId -eq 'jackson-core') { return 'jackson-core' }
    if ($ArtifactId -eq 'h2') { return 'h2' }
    if ($ArtifactId -eq 'jna') { return 'jna' }
    return $ArtifactId
}

$separator = [regex]::Escape([string][IO.Path]::PathSeparator)
$entries = @((Get-Content -LiteralPath $classpathPath -Raw).Trim() -split $separator)
$missing = New-Object System.Collections.Generic.List[string]
$seen = New-Object System.Collections.Generic.HashSet[string]
$checked = 0

foreach ($entry in $entries) {
    $jar = $entry.Trim()
    if ([string]::IsNullOrWhiteSpace($jar)) { continue }
    if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) {
        $missing.Add("resolved classpath entry does not exist: $jar")
        continue
    }
    # Maven repository layout: .../<artifact>/<version>/<artifact>-<version>[-classifier].jar
    $version = Split-Path -Parent $jar | Split-Path -Leaf
    $artifactId = Split-Path -Parent (Split-Path -Parent $jar) | Split-Path -Leaf
    if ([string]::IsNullOrWhiteSpace($artifactId) -or [string]::IsNullOrWhiteSpace($version)) {
        $missing.Add("cannot derive coordinates from: $jar")
        continue
    }
    $key = Get-InventoryKey $artifactId
    $identity = "$key@$version"
    if (-not $seen.Add($identity)) { continue }
    $checked++
    if ($inventory -notmatch [regex]::Escape($key)) {
        $missing.Add("no inventory entry for $artifactId $version (looked for '$key')")
    }
}

# The pinned direct versions must appear in the inventory text. Only the first
# occurrence of each property is checked; profiles may override them.
$pomText = Get-Content -LiteralPath (Join-Path $repoRoot 'pom.xml') -Raw
$versionPattern = '<(javafx|h2|jackson|junit|jna)\.version>([^<]+)</'
$checkedProperties = New-Object System.Collections.Generic.HashSet[string]
foreach ($match in [regex]::Matches($pomText, $versionPattern)) {
    $name = $match.Groups[1].Value
    if (-not $checkedProperties.Add($name)) { continue }
    $version = $match.Groups[2].Value.Trim()
    if ($inventory -notmatch [regex]::Escape($version)) {
        $missing.Add("inventory does not mention pinned version $version ($name.version)")
    }
}

# Bundled runtime components must be referenced by NOTICE.
$bundled = @('H2 Database Engine', 'OpenJFX', 'Jackson Core', 'Java Native Access', 'Noto Sans')
foreach ($component in $bundled) {
    if ($notice -notmatch [regex]::Escape($component)) {
        $missing.Add("NOTICE does not reference bundled component: $component")
    }
}

if ($missing.Count -gt 0) {
    Write-Host "License inventory check FAILED ($($missing.Count) problem(s)):"
    foreach ($problem in $missing) { Write-Host "  - $problem" }
    exit 1
}

Write-Host "License inventory check passed: $checked artifact record(s) matched INVENTORY.md; NOTICE references all bundled components."
