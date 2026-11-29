$ErrorActionPreference = "Stop"
& .\mvnw.cmd -q test "-Dtest=ComplexityBenchmarkTest"
if ($LASTEXITCODE -ne 0) {
    throw "Benchmark test failed"
}
