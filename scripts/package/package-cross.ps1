param(
    [string]$OutputDirectory = "target/dist",
    [string]$JdkCache = ""
)

$ErrorActionPreference = "Stop"

$repo = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
function Resolve-Location([string]$path) {
    if ([IO.Path]::IsPathRooted($path)) { return [IO.Path]::GetFullPath($path) }
    return [IO.Path]::GetFullPath((Join-Path $repo $path))
}

$out = Resolve-Location $OutputDirectory
if (-not $JdkCache) { $JdkCache = Join-Path ([IO.Path]::GetTempPath()) "tetherolide-cross-jdk" }
$cache = Resolve-Location $JdkCache
New-Item -ItemType Directory -Force -Path $cache | Out-Null

$pom = Get-Content -LiteralPath (Join-Path $repo "pom.xml") -Raw
if ($pom -notmatch '<javafx\.version>([^<]+)</javafx\.version>') { throw "javafx.version not found in pom.xml" }
$javafxVersion = $Matches[1].Trim()

$targets = @(
    [pscustomobject]@{ Name = "linux-x64";      Classifier = "linux";        Os = "linux";   Arch = "x64";      Launcher = "launch.sh" },
    [pscustomobject]@{ Name = "linux-aarch64"; Classifier = "linux-aarch64"; Os = "linux";   Arch = "aarch64";  Launcher = "launch.sh" },
    [pscustomobject]@{ Name = "mac-x64";       Classifier = "mac";          Os = "mac";     Arch = "x64";      Launcher = "launch.command" },
    [pscustomobject]@{ Name = "mac-aarch64";   Classifier = "mac-aarch64";   Os = "mac";     Arch = "aarch64";  Launcher = "launch.command" }
)
$fxArtifacts = @("javafx-base", "javafx-graphics", "javafx-controls", "javafx-swing")
$modules = "java.base,java.desktop,java.logging,java.sql,java.net.http,jdk.crypto.ec,javafx.base,javafx.graphics,javafx.controls,javafx.swing"

function Get-CrossJdk([pscustomobject]$target) {
    $archive = Join-Path $cache "jdk17-$($target.Name).tar.gz"
    $url = "https://api.adoptium.net/v3/binary/latest/17/ga/$($target.Os)/$($target.Arch)/jdk/hotspot/normal/eclipse"
    if (-not (Test-Path -LiteralPath $archive -PathType Leaf)) {
        Write-Host "Downloading Temurin JDK 17 ($($target.Name)) from $url"
        & curl.exe -sSL --fail --retry 2 -o $archive $url
        if ($LASTEXITCODE -ne 0) { throw "Download failed for $($target.Name)" }
    }
    $extract = Join-Path $cache "extracted-$($target.Name)"
    $jmods = @(Get-ChildItem -LiteralPath $extract -Recurse -Directory -Filter "jmods" -ErrorAction SilentlyContinue | Select-Object -First 1)
    if ($jmods.Count -eq 0) {
        if (Test-Path -LiteralPath $extract) { Remove-Item -Recurse -Force $extract }
        New-Item -ItemType Directory -Force -Path $extract | Out-Null
        & tar -xzf $archive -C $extract
        if ($LASTEXITCODE -ne 0) { throw "tar failed for $archive" }
        $jmods = @(Get-ChildItem -LiteralPath $extract -Recurse -Directory -Filter "jmods" | Select-Object -First 1)
    }
    if ($jmods.Count -eq 0) { throw "No jmods directory in $archive" }
    return $jmods[0].FullName
}

function Get-PlatformJars([pscustomobject]$target) {
    $jars = @()
    foreach ($artifact in $fxArtifacts) {
        $coordinates = "org.openjfx:$artifact`:$javafxVersion`:jar`:$($target.Classifier)"
        & mvn -q org.apache.maven.plugins:maven-dependency-plugin:3.8.1:get "-Dartifact=$coordinates"
        if ($LASTEXITCODE -ne 0) { throw "Maven could not resolve $coordinates" }
        $path = Join-Path $env:USERPROFILE ".m2\repository\org\openjfx\$artifact\$javafxVersion\$artifact-$javafxVersion-$($target.Classifier).jar"
        if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { throw "Missing classified artifact: $path" }
        # Classifier metadata: Maven coordinates, published SHA-1 sidecar, and platform native library names.
        $expectedSha = (Get-Content -LiteralPath "$path.sha1" -TotalCount 1).Trim()
        $actualSha = (Get-FileHash -Algorithm SHA1 -LiteralPath $path).Hash.ToLowerInvariant()
        if ($expectedSha -ne $actualSha) { throw "SHA-1 mismatch for $coordinates" }
        $entries = (& jar tf $path | Out-String)
        $native = [regex]::Matches($entries, '\.(so|dylib|dll)\b') | ForEach-Object { $_.Groups[1].Value.ToLowerInvariant() } | Select-Object -Unique
        $foreign = if ($target.Os -eq "linux") { @("dll", "dylib") } else { @("dll", "so") }
        if (@($native | Where-Object { $foreign -contains $_ }).Count -gt 0) {
            throw "$coordinates contains foreign native libraries: $($native -join ',')"
        }
        if ($artifact -eq "javafx-graphics") {
            $expected = if ($target.Os -eq "linux") { "so" } else { "dylib" }
            if ($native -notcontains $expected) { throw "$coordinates has no $expected native library" }
        }
        $jars += $path
        Write-Host "  verified $coordinates (sha1 $actualSha)"
    }
    return $jars
}

function Write-Sums([string]$bundle) {
    $sum = Join-Path $bundle "SHA256SUMS.txt"
    $lines = @()
    foreach ($file in @(Get-ChildItem -LiteralPath $bundle -Recurse -File | Where-Object { $_.FullName -ne $sum } | Sort-Object FullName)) {
        $relative = $file.FullName.Substring($bundle.Length).TrimStart('\', '/').Replace('\', '/')
        $lines += "$((Get-FileHash -Algorithm SHA256 -LiteralPath $file.FullName).Hash)  $relative"
    }
    [IO.File]::WriteAllText($sum, (($lines -join "`n") + "`n"), [Text.UTF8Encoding]::new($false))
    return $lines.Count
}

# Cross-linking needs a jlink whose version matches the target java.base (17), so run the Windows Temurin 17 jlink.
$winZip = Join-Path $cache "jdk17-windows-x64.zip"
if (-not (Test-Path -LiteralPath $winZip -PathType Leaf)) {
    Write-Host "Downloading Temurin JDK 17 (windows-x64) for jlink"
    & curl.exe -sSL --fail --retry 2 -o $winZip "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse"
    if ($LASTEXITCODE -ne 0) { throw "Download failed for windows-x64 jlink" }
}
$winExtract = Join-Path $cache "extracted"
$jlink = @(Get-ChildItem -LiteralPath $winExtract -Recurse -Filter "jlink.exe" -File -ErrorAction SilentlyContinue | Select-Object -First 1)
if ($jlink.Count -eq 0) {
    if (Test-Path -LiteralPath $winExtract) { Remove-Item -Recurse -Force $winExtract }
    New-Item -ItemType Directory -Force -Path $winExtract | Out-Null
    Expand-Archive -LiteralPath $winZip -DestinationPath $winExtract
    $jlink = @(Get-ChildItem -LiteralPath $winExtract -Recurse -Filter "jlink.exe" -File | Select-Object -First 1)
}
if ($jlink.Count -eq 0) { throw "Temurin JDK 17 jlink.exe not found" }
$jlinkExe = $jlink[0].FullName
Write-Host "Cross jlink: $jlinkExe"

$appJar = @(Get-ChildItem -LiteralPath (Join-Path $repo "target") -Filter "tetherolide-*.jar" -File | Where-Object { $_.Name -notlike "*sources*" })
if ($appJar.Count -ne 1) { throw "Expected exactly one tetherolide jar in target; build with: mvn -q clean package -DskipTests" }

foreach ($target in $targets) {
    $bundle = Join-Path $out $target.Name
    Write-Host "=== $($target.Name) ==="
    if (Test-Path -LiteralPath $bundle) { Remove-Item -Recurse -Force $bundle }
    New-Item -ItemType Directory -Force -Path $bundle | Out-Null

    $jars = @()
    try {
        $jars = @(Get-PlatformJars $target)
    } catch {
        Write-Host "BLOCKED: $($target.Name): $($_.Exception.Message)" -ForegroundColor Yellow
        "BLOCKED: $($_.Exception.Message)`n" | Out-File -FilePath (Join-Path $bundle "BLOCKED.txt") -Encoding utf8
        continue
    }

    $jmods = Get-CrossJdk $target
    Write-Host "JDK jmods: $jmods"
    $runtime = Join-Path $bundle "runtime"
    $modulePath = "$jmods;" + ($jars -join ";")
    $saved = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    $jlinkOutput = (& $jlinkExe --add-modules $modules --module-path $modulePath --output $runtime --strip-debug --no-header-files --no-man-pages --compress=2 2>&1 | Out-String)
    $code = $LASTEXITCODE
    $ErrorActionPreference = $saved
    if ($jlinkOutput.Trim()) { Write-Host "jlink output:"; Write-Host $jlinkOutput.Trim() }
    if ($code -ne 0) {
        Write-Host "FAILED: $($target.Name): jlink exit $code" -ForegroundColor Yellow
        "jlink exit $code`n$jlinkOutput" | Out-File -FilePath (Join-Path $bundle "FAILED.txt") -Encoding utf8
        continue
    }

    $lib = Join-Path $bundle "lib"
    New-Item -ItemType Directory -Force -Path $lib | Out-Null
    Copy-Item -LiteralPath $appJar[0].FullName -Destination $lib
    & mvn -q -f (Join-Path $repo "pom.xml") org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies "-DincludeScope=runtime" "-DexcludeGroupIds=org.openjfx" "-DoutputDirectory=$lib"
    if ($LASTEXITCODE -ne 0) { throw "Maven dependency staging failed for $($target.Name)" }
    if (Test-Path -LiteralPath (Join-Path $repo "src\main\resources") -PathType Container) {
        Copy-Item -LiteralPath (Join-Path $repo "src\main\resources") -Destination (Join-Path $bundle "resources") -Recurse -Force
    }
    $launch = @(
        "#!/bin/sh",
        'DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)',
        'exec "$DIR/runtime/bin/java" -cp "$DIR/lib/*" com.tetherolide.bootstrap.Launcher "$@"'
    )
    [IO.File]::WriteAllText((Join-Path $bundle $target.Launcher), (($launch -join "`n") + "`n"), [Text.UTF8Encoding]::new($false))

    & (Join-Path $PSScriptRoot "copy-notices.ps1") -DistributionRoot $bundle
    $count = Write-Sums $bundle
    Write-Host "Built $($target.Name): $bundle ($count hashed files)"
}
