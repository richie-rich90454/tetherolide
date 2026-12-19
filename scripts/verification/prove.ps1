param(
    [int]$TimeoutSeconds = 900
)

$ErrorActionPreference = 'Stop'

$script:RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$script:Results = New-Object System.Collections.Generic.List[string]
$script:Failure = $null
# Packaging needs a runtime image matching the JDK; only 17 and 25 are supported.
$script:RuntimeProfile = '17'

function Write-Prove([string]$Message) {
    Write-Host "[prove] $Message"
}

function Format-Argument([string]$Argument) {
    if ($Argument -match '[\s"]') {
        return '"' + $Argument.Replace('"', '\"') + '"'
    }
    return $Argument
}

function Invoke-TimedProcess([string]$Name, [string]$FileName, [string[]]$Arguments, [int]$LimitSeconds = $TimeoutSeconds) {
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $FileName
    $startInfo.Arguments = (($Arguments | ForEach-Object { Format-Argument $_ }) -join ' ')
    $startInfo.WorkingDirectory = $script:RepoRoot
    $startInfo.UseShellExecute = $false
    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $startInfo
    $process.Start() | Out-Null
    if (-not $process.WaitForExit($LimitSeconds * 1000)) {
        $process.Kill()
        $process.WaitForExit(10000) | Out-Null
        Write-Prove "TIMEOUT $Name after $LimitSeconds s"
        return 124
    }
    return $process.ExitCode
}

function Invoke-PowerShellScript([string]$Name, [string]$RelativePath, [string[]]$Arguments = @(), [int]$LimitSeconds = $TimeoutSeconds) {
    # CI and the project scripts use PowerShell 7; prefer it when both shells exist.
    $command = Get-Command pwsh -ErrorAction SilentlyContinue
    if (-not $command) { $command = Get-Command powershell -ErrorAction Stop }
    $argsList = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $RelativePath) + $Arguments
    return Invoke-TimedProcess $Name $command.Source $argsList $LimitSeconds
}

function Invoke-Maven([string]$Name, [string[]]$Arguments) {
    $savedOptions = $env:MAVEN_OPTS
    try {
        $env:MAVEN_OPTS = "$savedOptions -Duser.language=en -Duser.country=US".Trim()
        if ($IsWindows -or $env:OS -eq 'Windows_NT') {
            return Invoke-TimedProcess $Name $env:ComSpec (@('/c', 'mvn') + $Arguments)
        }
        return Invoke-TimedProcess $Name 'mvn' $Arguments
    }
    finally {
        $env:MAVEN_OPTS = $savedOptions
    }
}

function Assert-RepoRoot() {
    if (-not (Test-Path -LiteralPath (Join-Path $script:RepoRoot 'pom.xml') -PathType Leaf)) {
        throw "Repository root was not resolved: $script:RepoRoot has no pom.xml"
    }
    Write-Prove "root = $script:RepoRoot"
}

function Assert-JavaHome() {
    $javaHome = $env:JAVA_HOME
    if ([string]::IsNullOrWhiteSpace($javaHome)) {
        throw 'JAVA_HOME is unset. Set it to a JDK 17+ home before running this proof.'
    }
    if (-not (Test-Path -LiteralPath $javaHome -PathType Container)) {
        throw "JAVA_HOME does not exist: $javaHome"
    }
    $separator = [IO.Path]::DirectorySeparatorChar
    foreach ($tool in @('java', 'javac')) {
        $exe = Join-Path $javaHome "bin$separator$tool"
        if ($IsWindows -or $env:OS -eq 'Windows_NT') { $exe += '.exe' }
        if (-not (Test-Path -LiteralPath $exe -PathType Leaf)) {
            throw "JAVA_HOME is missing $tool : $exe"
        }
    }
    $releaseFile = Join-Path $javaHome 'release'
    if (Test-Path -LiteralPath $releaseFile -PathType Leaf) {
        $line = Select-String -Path $releaseFile -Pattern '^JAVA_VERSION="(\d+)' | Select-Object -First 1
        if ($line -and [int]$line.Matches[0].Groups[1].Value -ge 25) {
            $script:RuntimeProfile = '25'
        }
    }
    Write-Prove "JAVA_HOME = $javaHome (runtime profile $script:RuntimeProfile)"
}

function Invoke-Step([string]$Key, [string]$Description, [scriptblock]$Body) {
    Write-Prove "START $Key - $Description"
    $watch = [Diagnostics.Stopwatch]::StartNew()
    try {
        $code = & $Body
        if ($null -eq $code) { throw "$Key did not report an exit code" }
        $code = [int]$code
        $watch.Stop()
        if ($code -ne 0) {
            $script:Results.Add("FAIL $Key exit=$code")
            throw "$Key exited with code $code"
        }
        $elapsed = [int]$watch.Elapsed.TotalSeconds
        $script:Results.Add(("PASS {0} exit=0 {1}s" -f $Key, $elapsed))
        Write-Prove ("PASS {0} exit=0 {1}s" -f $Key, $elapsed)
    }
    catch {
        $watch.Stop()
        if (-not $script:Failure) { $script:Failure = $_.Exception.Message }
        Write-Prove "FAIL $Key - $($_.Exception.Message)"
        throw
    }
}

function Clear-GeneratedDistribution() {
    # Maven clean cannot delete a packaged .exe that an OS handle still holds.
    $distribution = Join-Path $script:RepoRoot 'target/dist'
    for ($attempt = 0; $attempt -lt 4; $attempt++) {
        if (-not (Test-Path -LiteralPath $distribution)) { return }
        try {
            Remove-Item -LiteralPath $distribution -Recurse -Force -ErrorAction Stop
            return
        }
        catch {
            Start-Sleep -Milliseconds 400
        }
    }
    Write-Prove "WARN could not remove stale $distribution before clean"
}

function Invoke-MavenTests() {
    Clear-GeneratedDistribution
    return Invoke-Maven 'mvn clean test' @('-B', 'clean', 'test')
}

function Invoke-ClasspathResolution() {
    return Invoke-Maven 'mvn build-classpath' @(
        '-B', 'dependency:build-classpath', '-Dmdep.outputFile=target/prove-classpath.txt', '-Dmdep.includeScope=test'
    )
}

function Invoke-LintCompile() {
    $classpathFile = Join-Path $script:RepoRoot 'target/prove-classpath.txt'
    if (-not (Test-Path -LiteralPath $classpathFile -PathType Leaf)) {
        throw 'Maven classpath file was not produced.'
    }
    $classpath = (Get-Content -LiteralPath $classpathFile -Raw).Trim().Replace('\', '/')
    if (-not $classpath) { throw 'Maven classpath is empty.' }

    $sourceDirectories = @((Join-Path $script:RepoRoot 'src/main/java'), (Join-Path $script:RepoRoot 'src/test/java'))
    $sources = @(Get-ChildItem -Path $sourceDirectories -Recurse -File -Filter '*.java' |
        ForEach-Object { $_.FullName.Substring($script:RepoRoot.Length + 1).Replace('\', '/') })
    if ($sources.Count -eq 0) { throw 'No Java sources were found under src/main/java and src/test/java.' }

    $classes = Join-Path $script:RepoRoot 'target/prove-classes'
    if (Test-Path -LiteralPath $classes) { Remove-Item -Recurse -Force $classes }
    New-Item -ItemType Directory -Force -Path $classes | Out-Null

    # javac @argfile avoids the Windows command-line length limit for the 400+ source paths.
    $arguments = @('-encoding', 'UTF-8', '--release', '17', '-Xlint:all', '-Werror', '-cp', ('"' + $classpath + '"'), '-d', 'target/prove-classes') + $sources
    [IO.File]::WriteAllLines((Join-Path $script:RepoRoot 'target/prove-args.txt'), [string[]]$arguments, (New-Object Text.UTF8Encoding($false)))

    $javac = Join-Path $env:JAVA_HOME (Join-Path 'bin' 'javac')
    if ($IsWindows -or $env:OS -eq 'Windows_NT') { $javac += '.exe' }
    $savedOptions = $env:JAVA_TOOL_OPTIONS
    try {
        $env:JAVA_TOOL_OPTIONS = '-Duser.language=en -Duser.country=US'
        return Invoke-TimedProcess 'javac -Xlint:all -Werror' $javac @('@target/prove-args.txt')
    }
    finally {
        $env:JAVA_TOOL_OPTIONS = $savedOptions
    }
}

function Invoke-JarBuild() {
    return Invoke-Maven 'mvn package -DskipTests' @('-B', 'package', '-DskipTests')
}

function Write-Summary() {
    Write-Prove 'SUMMARY'
    foreach ($line in $script:Results) { Write-Prove "  $line" }
    if ($script:Failure) {
        Write-Prove "RESULT: FAIL - $script:Failure"
        return 1
    }
    Write-Prove "RESULT: PASS - $($script:Results.Count) steps"
    return 0
}

try {
    Assert-RepoRoot
    Assert-JavaHome
    Invoke-Step 'tests' 'mvn -B clean test' { Invoke-MavenTests }
    Invoke-Step 'classpath' 'resolve test-scope Maven classpath' { Invoke-ClasspathResolution }
    Invoke-Step 'lint' 'javac -Xlint:all -Werror over main and test sources' { Invoke-LintCompile }
    Invoke-Step 'benchmarks' 'scripts/development/ci-benchmarks.ps1' {
        # The million-message persistence run is intentionally slower than the
        # short benchmark probes and needs its own bounded, 30-minute budget.
        Invoke-PowerShellScript 'benchmarks' 'scripts/development/ci-benchmarks.ps1' @() 1800
    }
    Invoke-Step 'screenshots' 'scripts/screenshots/capture.ps1' { Invoke-PowerShellScript 'screenshots' 'scripts/screenshots/capture.ps1' @() 360 }
    Invoke-Step 'jar' 'mvn -B package -DskipTests' { Invoke-JarBuild }
    Invoke-Step 'package-windows' 'scripts/package/package-windows.ps1' {
        Invoke-PowerShellScript 'package-windows' 'scripts/package/package-windows.ps1' @(
            '-RuntimeProfile', $script:RuntimeProfile
        )
    }
    Invoke-Step 'copy-notices' 'scripts/package/copy-notices.ps1 on both parity roots' {
        $first = Invoke-PowerShellScript 'copy-notices app-image' 'scripts/package/copy-notices.ps1' @('-DistributionRoot', 'target/dist/Tetherolide')
        if ($first -ne 0) { return $first }
        return Invoke-PowerShellScript 'copy-notices staging' 'scripts/package/copy-notices.ps1' @('-DistributionRoot', "target/dist/parity/staging-$script:RuntimeProfile")
    }
    Invoke-Step 'verify-parity' 'scripts/package/verify-parity.ps1' {
        Invoke-PowerShellScript 'verify-parity' 'scripts/package/verify-parity.ps1' @(
            '-FirstRoot', 'target/dist/Tetherolide', '-SecondRoot', "target/dist/parity/staging-$script:RuntimeProfile"
        )
    }
}
catch {
    if (-not $script:Failure) { $script:Failure = $_.Exception.Message }
    Write-Prove "FAIL - $script:Failure"
}
exit (Write-Summary)


