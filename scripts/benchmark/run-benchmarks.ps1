$ErrorActionPreference = "Stop"

$tests = "ComplexityBenchmarkTest,StartupBenchmarkTest,AgentThroughputBenchmarkTest,StreamingThroughputBenchmarkTest,AttachmentProcessingBenchmarkTest,AllocationGcBenchmarkTest,OverheadAttributionBenchmarkTest,WarmIdleBenchmarkTest"

& .\mvnw.cmd -q test "-Dtest=$tests" "-Dtetherolide.benchmark.enabled=true"
if ($LASTEXITCODE -ne 0) {
    throw "Benchmark test failed"
}
