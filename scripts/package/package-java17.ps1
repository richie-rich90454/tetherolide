param(
    [string]$OutputDirectory = "target/dist",
    [string]$JdkCache = "",
    [string]$JdkUrl = "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse"
)

$ErrorActionPreference = "Stop"

$repo = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
function Resolve-Location([string]$path) {
    if ([IO.Path]::IsPathRooted($path)) { return [IO.Path]::GetFullPath($path) }
    return [IO.Path]::GetFullPath((Join-Path $repo $path))
}

$out = Resolve-Location $OutputDirectory
if (-not $JdkCache) { $JdkCache = Join-Path ([IO.Path]::GetTempPath()) "tetherolide-java17-jdk" }
$cache = Resolve-Location $JdkCache
New-Item -ItemType Directory -Force -Path $cache | Out-Null

$pom = Get-Content -LiteralPath (Join-Path $repo "pom.xml") -Raw
if ($pom -notmatch '<javafx\.version>([^<]+)</javafx\.version>') { throw "javafx.version not found in pom.xml" }
$javafxVersion = $Matches[1].Trim()

$zip = Join-Path $cache "jdk17-windows-x64.zip"
if (-not (Test-Path -LiteralPath $zip -PathType Leaf)) {
    Write-Host "Downloading Temurin JDK 17 from $JdkUrl"
    & curl.exe -sSL --fail --retry 2 -o $zip $JdkUrl
    if ($LASTEXITCODE -ne 0) { throw "Temurin JDK 17 download failed" }
}
$extract = Join-Path $cache "extracted"
if (-not (Test-Path -LiteralPath (Join-Path $extract "bin\jlink.exe") -PathType Leaf)) {
    if (Test-Path -LiteralPath $extract) { Remove-Item -Recurse -Force $extract }
    New-Item -ItemType Directory -Force -Path $extract | Out-Null
    Expand-Archive -LiteralPath $zip -DestinationPath $extract
}
$jdkHome = @(Get-ChildItem -LiteralPath $extract -Directory | Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName "bin\jlink.exe") } | Select-Object -First 1)[0]
if (-not $jdkHome) { throw "Temurin JDK 17 was not extracted with bin/jlink.exe" }
$javaExe = Join-Path $jdkHome.FullName "bin\java.exe"
$saved = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$versionText = (& $javaExe -version 2>&1 | Out-String)
$ErrorActionPreference = $saved
if ($versionText -notmatch 'version\s+"17(\.|")') { throw "Downloaded JDK is not Java 17: $($versionText.Trim())" }
Write-Host "JDK: $($jdkHome.FullName)"
Write-Host ($versionText.Trim() -replace "`n", " | ")

$modules = "java.base,java.desktop,java.logging,java.sql,java.net.http,jdk.crypto.ec,javafx.base,javafx.graphics,javafx.controls,javafx.swing"
$fxArtifacts = @("javafx-base", "javafx-graphics", "javafx-controls", "javafx-swing")
$fxJars = @()
foreach ($artifact in $fxArtifacts) {
    & mvn -q org.apache.maven.plugins:maven-dependency-plugin:3.8.1:get "-Dartifact=org.openjfx:$artifact`:$javafxVersion`:jar`:win"
    if ($LASTEXITCODE -ne 0) { throw "Maven could not resolve org.openjfx:$artifact`:$javafxVersion`:jar`:win" }
    $jar = Join-Path $env:USERPROFILE ".m2\repository\org\openjfx\$artifact\$javafxVersion\$artifact-$javafxVersion-win.jar"
    if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) { throw "Missing OpenJFX jar: $jar" }
    $fxJars += $jar
}

$bundle = Join-Path $out "java17"
if (Test-Path -LiteralPath $bundle) { Remove-Item -Recurse -Force $bundle }
New-Item -ItemType Directory -Force -Path $bundle | Out-Null
$runtime = Join-Path $bundle "runtime"
$modulePath = ($jdkHome.FullName + "\jmods" + ";" + ($fxJars -join ";"))
$saved = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$jlinkOutput = (& (Join-Path $jdkHome.FullName "bin\jlink.exe") --add-modules $modules --module-path $modulePath --strip-debug --no-header-files --no-man-pages --compress=2 --output $runtime 2>&1 | Out-String)
$code = $LASTEXITCODE
$ErrorActionPreference = $saved
if ($code -ne 0) { throw "jlink failed with exit $code : $jlinkOutput" }
if ($jlinkOutput.Trim()) { Write-Host "jlink output:"; Write-Host $jlinkOutput.Trim() }
Write-Host "jlink runtime: $runtime"

$appJar = @(Get-ChildItem -LiteralPath (Join-Path $repo "target") -Filter "tetherolide-*.jar" -File | Where-Object { $_.Name -notlike "*sources*" })
if ($appJar.Count -ne 1) { throw "Expected exactly one tetherolide jar in target; build with: mvn -q clean package -DskipTests" }
$lib = Join-Path $bundle "lib"
New-Item -ItemType Directory -Force -Path $lib | Out-Null
Copy-Item -LiteralPath $appJar[0].FullName -Destination $lib
& mvn -q -f (Join-Path $repo "pom.xml") org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies "-DincludeScope=runtime" "-DexcludeGroupIds=org.openjfx" "-DoutputDirectory=$lib"
if ($LASTEXITCODE -ne 0) { throw "Maven dependency staging failed" }
if (Test-Path -LiteralPath (Join-Path $repo "src\main\resources") -PathType Container) {
    Copy-Item -LiteralPath (Join-Path $repo "src\main\resources") -Destination (Join-Path $bundle "resources") -Recurse -Force
}
@(
    "@echo off",
    "`"%~dp0runtime\bin\java.exe`" -cp `"%~dp0lib\*`" com.tetherolide.bootstrap.Launcher %*"
) | Out-File -FilePath (Join-Path $bundle "launch.cmd") -Encoding ascii

& (Join-Path $PSScriptRoot "copy-notices.ps1") -DistributionRoot $bundle

$saved = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$bundleJava = (& (Join-Path $runtime "bin\java.exe") -version 2>&1 | Out-String)
$ErrorActionPreference = $saved
if ($bundleJava -notmatch 'version\s+"17(\.|")') { throw "jlink runtime is not Java 17: $($bundleJava.Trim())" }
Write-Host "Bundled runtime:" 
Write-Host ($bundleJava.Trim() -replace "`n", " | ")

$sum = Join-Path $bundle "SHA256SUMS.txt"
$lines = @()
foreach ($file in @(Get-ChildItem -LiteralPath $bundle -Recurse -File | Where-Object { $_.FullName -ne $sum } | Sort-Object FullName)) {
    $relative = $file.FullName.Substring($bundle.Length).TrimStart('\', '/').Replace('\', '/')
    $lines += "$((Get-FileHash -Algorithm SHA256 -LiteralPath $file.FullName).Hash)  $relative"
}
[IO.File]::WriteAllText($sum, (($lines -join "`n") + "`n"), [Text.UTF8Encoding]::new($false))
Write-Host "Bundle: $bundle"
Write-Host "Checksums: $sum ($($lines.Count) entries)"
