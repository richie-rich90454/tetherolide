param(
    [string]$RuntimeProfile = "17",
    [string]$OutputDirectory = "target/dist"
)

$ErrorActionPreference = "Stop"

$root = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
$pom = Join-Path $root "pom.xml"
if ([IO.Path]::IsPathRooted($OutputDirectory)) {
    $out = [IO.Path]::GetFullPath($OutputDirectory)
} else {
    $out = [IO.Path]::GetFullPath((Join-Path $root $OutputDirectory))
}

function Remove-GeneratedDirectory([string]$path) {
    $base = [IO.Path]::GetFullPath($out).TrimEnd([IO.Path]::DirectorySeparatorChar,
        [IO.Path]::AltDirectorySeparatorChar) + [IO.Path]::DirectorySeparatorChar
    $target = [IO.Path]::GetFullPath($path)
    if (-not $target.StartsWith($base, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to remove a path outside the distribution output directory: $target"
    }
    if (Test-Path -LiteralPath $target) {
        Remove-Item -LiteralPath $target -Recurse -Force
    }
}

$jars = @(Get-ChildItem -Path (Join-Path $root "target") -Filter "tetherolide-*.jar" | Where-Object { $_.Name -notlike "*sources*" })
if ($jars.Count -ne 1) {
    throw "Expected exactly one tetherolide jar in target; found $($jars.Count). Build with: mvn -q clean package -DskipTests"
}
$jar = $jars[0]

if ($RuntimeProfile -notin @("17", "25")) {
    throw "RuntimeProfile must be 17 or 25; received '$RuntimeProfile'"
}

function Get-JavaFeature([string]$command) {
    $savedPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    $versionText = (& $command --version 2>&1 | Out-String)
    $exitCode = $LASTEXITCODE
    $ErrorActionPreference = $savedPreference
    if ($exitCode -ne 0 -or $versionText -notmatch '(?:version\s+")?(\d+)(?=\.|\")') {
        throw "Could not determine the Java feature version for $command`: $($versionText.Trim())"
    }
    return [int]$Matches[1]
}

$jlinkCommand = Get-Command "jlink" -ErrorAction Stop
$jpackageCommand = Get-Command "jpackage" -ErrorAction Stop
$jdkBin = Split-Path -Parent $jlinkCommand.Source
if ((Split-Path -Parent $jpackageCommand.Source) -ne $jdkBin) {
    throw "jlink and jpackage must come from the same JDK installation"
}
$javaExe = Join-Path $jdkBin "java.exe"
if (-not (Test-Path -LiteralPath $javaExe -PathType Leaf)) {
    throw "The selected jlink installation does not contain java.exe: $jdkBin"
}
$javaFeature = Get-JavaFeature $javaExe
$jlinkFeature = Get-JavaFeature $jlinkCommand.Source
$jpackageFeature = Get-JavaFeature $jpackageCommand.Source
foreach ($tool in @(@{ Name = "java"; Feature = $javaFeature },
        @{ Name = "jlink"; Feature = $jlinkFeature },
        @{ Name = "jpackage"; Feature = $jpackageFeature })) {
    if ($tool.Feature -ne [int]$RuntimeProfile) {
        throw "RuntimeProfile $RuntimeProfile requires a matching JDK, but $($tool.Name) is Java $($tool.Feature)"
    }
}

New-Item -ItemType Directory -Force -Path $out | Out-Null

# jpackage bundles every file in --input, so stage only the app jar and its runtime dependencies.
$stage = Join-Path $out "staging-$RuntimeProfile"
Remove-GeneratedDirectory $stage
New-Item -ItemType Directory -Force -Path $stage | Out-Null
Copy-Item -LiteralPath $jar.FullName -Destination $stage

$maven = Join-Path $root "mvnw.cmd"
$profileArguments = @()
if ($RuntimeProfile -eq "25") {
    $profileArguments += "-Pjavafx25"
}
$savedJavaHome = $env:JAVA_HOME
$env:JAVA_HOME = Split-Path -Parent $jdkBin
try {
    & $maven -q -f $pom @profileArguments org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies "-DincludeScope=runtime" "-DoutputDirectory=$stage"
    $mavenExitCode = $LASTEXITCODE
} finally {
    $env:JAVA_HOME = $savedJavaHome
}
if ($mavenExitCode -ne 0) {
    throw "Maven dependency staging failed"
}

$jlinkOutput = Join-Path $out "runtime-$RuntimeProfile"
Remove-GeneratedDirectory $jlinkOutput
$modules = "java.base,java.desktop,java.logging,java.sql,java.net.http,java.management,java.xml,java.security.sasl,jdk.crypto.ec,jdk.unsupported"
& jlink --add-modules $modules --strip-debug --no-header-files --no-man-pages --compress=2 --output $jlinkOutput
if ($LASTEXITCODE -ne 0) {
    throw "jlink failed"
}

$imageDir = Join-Path $out "Tetherolide"
Remove-GeneratedDirectory $imageDir
$javaOptions = @("--java-options", "-Dfile.encoding=UTF-8")
# Bounded memory profile measured by scripts/benchmark/gui-memory.ps1:
# Serial GC keeps GC native memory near zero, and the software Prism pipeline
# keeps warm-idle RSS near the 180 MiB budget instead of roughly 330 MiB.
$javaOptions += @("--java-options", "-Xms32m")
$javaOptions += @("--java-options", "-Xmx192m")
$javaOptions += @("--java-options", "-XX:+UseSerialGC")
$javaOptions += @("--java-options", "-XX:MaxMetaspaceSize=96m")
$javaOptions += @("--java-options", "-XX:ReservedCodeCacheSize=64m")
$javaOptions += @("--java-options", "-XX:ActiveProcessorCount=2")
$javaOptions += @("--java-options", "-Xss512k")
# C1-only compilation trims code cache and compiler native memory: warm idle
# dropped from 187.4 to 172.0 MiB working set and 160.1 to 148.4 MiB private
# bytes in scripts/benchmark/gui-memory.ps1. Trade-off: no C2 peak throughput.
$javaOptions += @("--java-options", "-XX:TieredStopAtLevel=1")
$javaOptions += @("--java-options", "-Dprism.order=sw")
if ($jlinkFeature -ge 24) {
    $javaOptions += @("--java-options", "--enable-native-access=ALL-UNNAMED")
}
& jpackage --type app-image --name Tetherolide --app-version 0.1.0 `
    --input $stage --main-jar $jar.Name `
    --main-class com.tetherolide.bootstrap.Launcher `
    --runtime-image $jlinkOutput --dest $out @javaOptions
if ($LASTEXITCODE -ne 0) {
    throw "jpackage failed"
}

$exe = Join-Path $imageDir "Tetherolide.exe"
if (-not (Test-Path $exe)) {
    throw "jpackage did not produce $exe"
}

& (Join-Path $PSScriptRoot "copy-notices.ps1") -DistributionRoot $imageDir
# Keep the staged dependency set for parity verification, outside the deliverable tree.
$parityStage = Join-Path $out "parity/staging-$RuntimeProfile"
Remove-GeneratedDirectory $parityStage
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $parityStage) | Out-Null
Move-Item -LiteralPath $stage -Destination $parityStage
Remove-GeneratedDirectory $jlinkOutput

$lines = @()
foreach ($file in @(Get-ChildItem -LiteralPath $imageDir -Recurse -File | Sort-Object FullName)) {
    $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $file.FullName).Hash
    $relative = [IO.Path]::GetRelativePath($out, $file.FullName).Replace('\', '/')
    $lines += "$hash  $relative"
}
$sum = Join-Path $out "SHA256SUMS.txt"
[IO.File]::WriteAllText($sum, (($lines -join "`n") + "`n"), [Text.UTF8Encoding]::new($false))

Write-Host "App image: $imageDir"
Write-Host "Executable: $exe"
Write-Host "Checksums: $sum ($($lines.Count) packaged files)"

