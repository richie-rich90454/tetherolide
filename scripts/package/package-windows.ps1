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
if (Test-Path $stage) {
    Remove-Item -Recurse -Force $stage
}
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
if (Test-Path $jlinkOutput) {
    Remove-Item -Recurse -Force $jlinkOutput
}
$modules = "java.base,java.desktop,java.logging,java.sql,java.net.http,java.management,java.xml,java.security.sasl,jdk.crypto.ec,jdk.unsupported"
& jlink --add-modules $modules --strip-debug --no-header-files --no-man-pages --compress=2 --output $jlinkOutput
if ($LASTEXITCODE -ne 0) {
    throw "jlink failed"
}

$imageDir = Join-Path $out "Tetherolide"
if (Test-Path $imageDir) {
    Remove-Item -Recurse -Force $imageDir
}
$javaOptions = @("--java-options", "-Dfile.encoding=UTF-8")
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

$lines = @()
foreach ($file in @($jar.FullName) + @(Get-ChildItem -Path $stage -Filter "*.jar" | ForEach-Object { $_.FullName }) + @($exe)) {
    $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $file).Hash
    $relative = $file.Substring($root.Length).TrimStart('\', '/').Replace('\', '/')
    $lines += "$hash  $relative"
}
$lines | Out-File -FilePath (Join-Path $out "SHA256SUMS.txt") -Encoding utf8

Write-Host "Runtime: $jlinkOutput"
Write-Host "App image: $imageDir"
Write-Host "Executable: $exe"
Write-Host "Checksums: $(Join-Path $out 'SHA256SUMS.txt')"
