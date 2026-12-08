# RS6: the budgets of docs/ARCHITECTURE.md 15.2 measured again on the product, one after the other, on the performance
# cores (affinity 0xFFFF; every process started here inherits it). One load run at a time on this machine: the caller
# holds IdeaProjects\LOADRUN.lock and has announced the run. Results go to target/bench/<Label>/.
#   1. B-RS1, B-RS2 and B-RS7: bench/b-rs.ps1, rs0's driver against RESTEasy on Undertow and the bare servlets
#   2. B-RS3 and B-RS5: server-tests/bench.mjs on HotSpot, the native image and Node.js
#   3. B-RS4: `bench rs4-mixed`, the synchronous path with and without counterparts that wait, on four targets
#   4. B-RS9: `brs9`, the client's own time per call through a proxy, on HotSpot, Node.js and WebAssembly
# Needs, built before: `sbt serverCheck`, `sbt benchFiles`, `sbt serverTestsJS/fullLinkJS serverTestsWasm/fullLinkJS
# benchWasm/fullLinkJS`, and rs0's argument files (`RS0_BENCH_ROWS=none sbt exp6Load` in rs0/).
param([string]$Label = "rs6", [string]$Steps = "1,2,3,4", [int]$Mixed = 3)
$ErrorActionPreference = "Stop"
$self = [System.Diagnostics.Process]::GetCurrentProcess()
$self.ProcessorAffinity = [IntPtr]0xFFFF
$root = Split-Path -Parent $PSScriptRoot
$out  = Join-Path $root "target/bench/$Label"
New-Item -ItemType Directory -Force $out | Out-Null
$java = Join-Path $env:JAVA_HOME "bin/java.exe"
if (-not (Test-Path $java)) { $java = (Get-Command java).Source }
$sjs        = Join-Path $root "target/out/sjs1/scala-3.9.0"
$serverArgs = Join-Path $root "target/conformance/server/jvm.args"
$serverImg  = Join-Path $root "target/conformance/server/conformance-image.exe"
$serverJs   = Join-Path $sjs "scala-ee-jax-rs-server-tests/scala-ee-jax-rs-server-tests-opt/main.js"
$serverWasm = Join-Path $sjs "scala-ee-jax-rs-server-tests-wasm/scala-ee-jax-rs-server-tests-wasm-opt/main.mjs"
$benchArgs  = Join-Path $root "target/bench/bench-jvm.args"
$benchJs    = Get-Content (Join-Path $root "target/bench/bench-js.path")
$benchWasm  = Join-Path $sjs "scala-ee-jax-rs-bench-wasm/scala-ee-jax-rs-bench-wasm-opt/main.mjs"
$stepList = $Steps.Split(',') | ForEach-Object { $_.Trim() }

function Write-Step([string]$text) { "$(Get-Date -Format 'HH:mm:ss') $text" | Tee-Object -Append (Join-Path $out "steps.log") }

"processors $([Environment]::ProcessorCount), affinity 0x$('{0:X}' -f [int64]$self.ProcessorAffinity); java $java; node $(node --version)" |
  Out-File (Join-Path $out "environment.txt")

if ($stepList -contains "1") {
  Write-Step "1 B-RS1, B-RS2, B-RS7: bench/b-rs.ps1"
  & pwsh -NoProfile -File (Join-Path $PSScriptRoot "b-rs.ps1") -Label "$Label/b-rs"
}
if ($stepList -contains "2") {
  Write-Step "2 B-RS3, B-RS5: server-tests/bench.mjs"
  Push-Location $root
  node server-tests/bench.mjs $serverJs 7 *>&1 | Tee-Object (Join-Path $out "b-rs3-b-rs5.txt")
  Pop-Location
}
if ($stepList -contains "3") {
  Write-Step "3 B-RS4: bench rs4-mixed, $Mixed processes per target"
  $targets = @(
    @("HotSpot", $java, @("@$serverArgs")),
    @("native image", $serverImg, @()),
    @("JavaScript", "node", @($serverJs)),
    @("WebAssembly", "node", @($serverWasm))
  )
  foreach ($t in $targets) {
    for ($i = 1; $i -le $Mixed; $i++) {
      $text = & $t[1] @($t[2] + @("bench", "rs4-mixed")) 2>&1 | Out-String
      "== $($t[0]) $i`n$text" | Tee-Object -Append (Join-Path $out "b-rs4.txt")
    }
  }
}
if ($stepList -contains "4") {
  Write-Step "4 B-RS9: brs9"
  & $java "@$benchArgs" brs9 HotSpot 2>&1 | Tee-Object -Append (Join-Path $out "b-rs9.txt")
  node $benchJs brs9 "Node.js, JavaScript" 2>&1 | Tee-Object -Append (Join-Path $out "b-rs9.txt")
  node $benchWasm "Node.js, WebAssembly" 2>&1 | Tee-Object -Append (Join-Path $out "b-rs9.txt")
}
Write-Step "done"
