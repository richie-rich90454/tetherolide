param(
    [string]$RuntimeProfile = "17",
    [string]$OutputDirectory = "target/dist"
)

$ErrorActionPreference = "Stop"
$jar = "target/tetherolide-0.1.0-SNAPSHOT.jar"
if (-not (Test-Path $jar)) {
    throw "Build the application first with the Maven wrapper package goal"
}

New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$jlinkOutput = Join-Path $OutputDirectory "runtime-$RuntimeProfile"
& jlink --add-modules java.base,java.desktop,java.logging,java.sql,java.net.http,jdk.crypto.ec --strip-debug --no-header-files --no-man-pages --compress=2 --output $jlinkOutput
if ($LASTEXITCODE -ne 0) {
    throw "jlink failed"
}

$jlinkVersion = (& jlink --version | Out-String).Trim()
$jlinkFeature = [int]($jlinkVersion -split '\.')[0]
$javaOptions = @("--java-options", "-Dfile.encoding=UTF-8")
if ($jlinkFeature -ge 24) {
    $javaOptions += @("--java-options", "--enable-native-access=ALL-UNNAMED")
}
& jpackage --type app-image --name Tetherolide --app-version 0.1.0 `
    --input target --main-jar (Split-Path $jar -Leaf) `
    --main-class com.tetherolide.bootstrap.Launcher `
    --runtime $jlinkOutput --dest $OutputDirectory @javaOptions
if ($LASTEXITCODE -ne 0) {
    throw "jpackage failed"
}

Get-ChildItem -Path $jar | Get-FileHash -Algorithm SHA256 |
    ForEach-Object { "$($_.Hash)  $($_.Path)" } |
    Out-File -FilePath (Join-Path $OutputDirectory "SHA256SUMS.txt") -Encoding utf8
