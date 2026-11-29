param(
    [string]$ClassesDirectory = "target/classes",
    [int]$ExpectedMajorVersion = 61
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path $ClassesDirectory)) {
    throw "Compiled classes were not found at '$ClassesDirectory'. Run the Maven wrapper compile goal first."
}

$classFiles = @(Get-ChildItem -Path $ClassesDirectory -Recurse -Filter *.class -File)
if ($classFiles.Count -eq 0) {
    throw "No .class files were found under '$ClassesDirectory'. Run the Maven wrapper compile goal first."
}

try {
    $javapOutput = (& javap -verbose $classFiles.FullName 2>&1 | Out-String)
}
catch {
    throw "javap was not found on PATH. Run this script with a JDK on PATH. $_"
}
if ($LASTEXITCODE -ne 0) {
    throw "javap failed while inspecting compiled classes. $javapOutput"
}

$versions = [regex]::Matches($javapOutput, 'major version:\s*(\d+)')
$failures = @()
foreach ($match in $versions) {
    $version = [int]$match.Groups[1].Value
    if ($version -ne $ExpectedMajorVersion) {
        $failures += "major version $version (expected $ExpectedMajorVersion)"
    }
}
if ($versions.Count -ne $classFiles.Count) {
    $failures += "javap reported $($versions.Count) class versions for $($classFiles.Count) class files"
}

if ($failures.Count -gt 0) {
    $detail = ($failures | Select-Object -First 20) -join [Environment]::NewLine
    throw "Java 17 bytecode verification failed:`n$detail"
}

Write-Host "Java 17 bytecode verified: $($versions.Count) class files at major version $ExpectedMajorVersion."
