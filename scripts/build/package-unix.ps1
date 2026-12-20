param(
    [string]$RuntimeProfile = "17",
    [string]$OutputDirectory = "target/dist"
)

$ErrorActionPreference = "Stop"

$repo = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
if ($RuntimeProfile -notin @("17", "25")) {
    throw "RuntimeProfile must be 17 or 25; received '$RuntimeProfile'"
}

if ([IO.Path]::IsPathRooted($OutputDirectory)) {
    $out = [IO.Path]::GetFullPath($OutputDirectory)
} else {
    $out = [IO.Path]::GetFullPath((Join-Path $repo $OutputDirectory))
}

function Remove-GeneratedDirectory([string]$path) {
    $base = [IO.Path]::GetFullPath($out).TrimEnd([IO.Path]::DirectorySeparatorChar,
        [IO.Path]::AltDirectorySeparatorChar) + [IO.Path]::DirectorySeparatorChar
    $target = [IO.Path]::GetFullPath($path)
    $comparison = if ($IsWindows) {
        [StringComparison]::OrdinalIgnoreCase
    } else {
        [StringComparison]::Ordinal
    }
    if (-not $target.StartsWith($base, $comparison)) {
        throw "Refusing to remove a path outside the distribution output directory: $target"
    }
    if (Test-Path -LiteralPath $target) {
        Remove-Item -LiteralPath $target -Recurse -Force
    }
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
$javaName = if ($IsWindows) { "java.exe" } else { "java" }
$javaExe = Join-Path $jdkBin $javaName
if (-not (Test-Path -LiteralPath $javaExe -PathType Leaf)) {
    throw "The selected jlink installation does not contain $javaName`: $jdkBin"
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

$jars = @(Get-ChildItem -LiteralPath (Join-Path $repo "target") -Filter "tetherolide-*.jar" -File |
    Where-Object { $_.Name -notlike "*sources*" -and $_.Name -notlike "*javadoc*" })
if ($jars.Count -ne 1) {
    throw "Expected exactly one tetherolide application jar in target; found $($jars.Count). Build with the Maven Wrapper first."
}
$jar = $jars[0]

New-Item -ItemType Directory -Force -Path $out | Out-Null
$stage = Join-Path $out "staging-$RuntimeProfile"
Remove-GeneratedDirectory $stage
New-Item -ItemType Directory -Force -Path $stage | Out-Null
Copy-Item -LiteralPath $jar.FullName -Destination $stage

$pom = Join-Path $repo "pom.xml"
$maven = if ($IsWindows) { Join-Path $repo "mvnw.cmd" } else { Join-Path $repo "mvnw" }
$profileArguments = @()
if ($RuntimeProfile -eq "25") {
    $profileArguments += "-Pjavafx25"
}
$savedJavaHome = $env:JAVA_HOME
$env:JAVA_HOME = Split-Path -Parent $jdkBin
try {
    if ($IsWindows) {
        & $maven -q -f $pom @profileArguments `
            org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies `
            "-DincludeScope=runtime" "-DoutputDirectory=$stage"
    } else {
        # mvnw is checked in without the executable bit, so bash runs it on Unix.
        & bash $maven -q -f $pom @profileArguments `
            org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies `
            "-DincludeScope=runtime" "-DoutputDirectory=$stage"
    }
    $mavenExitCode = $LASTEXITCODE
} finally {
    $env:JAVA_HOME = $savedJavaHome
}
if ($mavenExitCode -ne 0) {
    throw "Maven runtime dependency staging failed"
}

$jlinkOutput = Join-Path $out "runtime-$RuntimeProfile"
Remove-GeneratedDirectory $jlinkOutput
$modules = "java.base,java.desktop,java.logging,java.sql,java.net.http,java.management,java.xml,java.security.sasl,jdk.crypto.ec,jdk.unsupported"
& $jlinkCommand.Source --add-modules $modules --strip-debug --no-header-files `
    --no-man-pages --compress=2 --output $jlinkOutput
if ($LASTEXITCODE -ne 0) {
    throw "jlink failed for Java $RuntimeProfile"
}

$imageName = if ($IsMacOS) { "Tetherolide.app" } else { "Tetherolide" }
$imageDir = Join-Path $out $imageName
Remove-GeneratedDirectory $imageDir
# macOS rejects an app version whose first number is zero, so it gets 1.0.0.
$appVersion = if ($IsMacOS) { "1.0.0" } else { "0.1.0" }
$javaOptions = @("--java-options", "-Dfile.encoding=UTF-8")
# Keep launcher memory bounds in parity with the Windows app image; the render
# pipeline can be overridden at runtime with TETHEROLIDE_RENDER.
$javaOptions += @("--java-options", "-Xms32m")
$javaOptions += @("--java-options", "-Xmx192m")
$javaOptions += @("--java-options", "-XX:+UseSerialGC")
$javaOptions += @("--java-options", "-XX:MaxMetaspaceSize=96m")
$javaOptions += @("--java-options", "-XX:ReservedCodeCacheSize=64m")
$javaOptions += @("--java-options", "-XX:ActiveProcessorCount=2")
$javaOptions += @("--java-options", "-Xss512k")
# C1-only compilation trims code cache and compiler native memory; see
# docs/PERFORMANCE_RESULTS.md for the measured working-set and private-byte drop.
$javaOptions += @("--java-options", "-XX:TieredStopAtLevel=1")
$javaOptions += @("--java-options", "-Dprism.order=sw")
if ($jlinkFeature -ge 24) {
    $javaOptions += @("--java-options", "--enable-native-access=ALL-UNNAMED")
}
& $jpackageCommand.Source --type app-image --name Tetherolide --app-version $appVersion `
    --input $stage --main-jar $jar.Name --main-class com.tetherolide.bootstrap.Launcher `
    --runtime-image $jlinkOutput --dest $out @javaOptions
if ($LASTEXITCODE -ne 0) {
    throw "jpackage failed for Java $RuntimeProfile"
}

$launcher = if ($IsMacOS) {
    Join-Path $imageDir "Contents/MacOS/Tetherolide"
} else {
    Join-Path $imageDir "bin/Tetherolide"
}
if (-not (Test-Path -LiteralPath $launcher -PathType Leaf)) {
    throw "jpackage did not produce the expected app-image launcher: $launcher"
}
& (Join-Path $repo "scripts/package/copy-notices.ps1") -DistributionRoot $imageDir
Remove-GeneratedDirectory $stage
Remove-GeneratedDirectory $jlinkOutput

$sum = Join-Path $out "SHA256SUMS.txt"
$lines = @()
foreach ($file in @(Get-ChildItem -LiteralPath $imageDir -Recurse -File | Sort-Object FullName)) {
    $relative = $file.FullName.Substring($out.Length).TrimStart('\', '/').Replace('\', '/')
    $lines += "$((Get-FileHash -Algorithm SHA256 -LiteralPath $file.FullName).Hash)  $relative"
}
[IO.File]::WriteAllText($sum, (($lines -join "`n") + "`n"), [Text.UTF8Encoding]::new($false))

Write-Host "Runtime profile: Java $RuntimeProfile"
Write-Host "Runtime image: $jlinkOutput"
Write-Host "App image: $imageDir"
Write-Host "Launcher: $launcher"
Write-Host "Checksums: $sum ($($lines.Count) files)"

