# B-RS4 (docs/ARCHITECTURE.md 15.2, docs/rs3/report.md): the synchronous path on RS3's runtime against RS2's, which had
# no counterparts that wait, and on RS3's with and without them in the application. Per target the processes run in turn,
# RS2's and RS3's alternating, the side that goes first alternating too, pinned to logical processors 0 to 15 (the
# performance cores of the i7-14700KF; the processes inherit the affinity). Each starts once the machine is quiet, and
# every other process above half a processor while one runs is logged with it; bench-rs4-summary.mjs reads the log.
#
#   -Older   the root of RS2's tree (git archive 2a9eace, with server-tests' BenchRs4.scala, Bench.scala and Host.scala
#            copied in), where `sbt serverCheck; serverTestsJS/fullLinkJS; serverTestsWasm/fullLinkJS` has run; the same
#            in this repository
#   -Pairs   processes per target and side; -Mixed processes of `bench rs4-mixed` per target, on RS3's runtime
#   -Targets among HotSpot (with its default JIT, on Oracle GraalVM the Graal compiler), native image, JavaScript,
#            WebAssembly and 'C2 without escape analysis', whose bytes per request keep what an escape analysis would
#            remove and whose times are not B-RS4's
#   -Out     the log, one line per process
#   -NotBefore  the time of day before which nothing starts, such as 20:05, when another load on the machine is announced
param(
  [Parameter(Mandatory = $true)] [string] $Older,
  [int] $Pairs = 5,
  [int] $Mixed = 3,
  [string] $Targets = 'HotSpot,native image,JavaScript,WebAssembly',
  [string] $Out = (Join-Path $PSScriptRoot '..\target\bench-rs4\rs4.txt'),
  [datetime] $NotBefore = [datetime]::MinValue
)
$self = [System.Diagnostics.Process]::GetCurrentProcess()
$self.ProcessorAffinity = [IntPtr]0xFFFF
$newer = Resolve-Path (Join-Path $PSScriptRoot '..')
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { 'java' }
New-Item -ItemType Directory -Force (Split-Path $Out) | Out-Null

function Get-Command-For([string] $root, [string] $target) {
  $server = Join-Path $root 'target\conformance\server'
  $sjs = Join-Path $root 'target\out\sjs1\scala-3.9.0'
  switch ($target) {
    'HotSpot' { @($java, "@$(Join-Path $server 'jvm.args')") }
    # Bytes per request with C2 and its escape analysis off, as RS0 counted them (exp4.md 4.4). This distribution's JIT
    # is the Graal compiler, which C2's flags do not reach: without -XX:-UseJVMCICompiler they change nothing.
    'C2 without escape analysis' { @($java, '-XX:-UseJVMCICompiler', '-XX:-DoEscapeAnalysis', '-XX:-OptimizeStringConcat', "@$(Join-Path $server 'jvm.args')") }
    'native image' { @(Join-Path $server 'conformance-image.exe') }
    'JavaScript' { @('node', (Join-Path $sjs 'scala-ee-jax-rs-server-tests\scala-ee-jax-rs-server-tests-opt\main.js')) }
    'WebAssembly' { @('node', (Join-Path $sjs 'scala-ee-jax-rs-server-tests-wasm\scala-ee-jax-rs-server-tests-wasm-opt\main.mjs')) }
  }
}

# The processes this script started, and theirs.
function Get-Tree([int[]] $roots) {
  $all = Get-CimInstance Win32_Process -Property ProcessId, ParentProcessId
  $tree = [System.Collections.Generic.HashSet[int]]::new()
  foreach ($r in $roots) { [void]$tree.Add($r) }
  do {
    $added = $false
    foreach ($p in $all) { if ($tree.Contains([int]$p.ParentProcessId) -and $tree.Add([int]$p.ProcessId)) { $added = $true } }
  } while ($added)
  ,$tree
}

# Every other process above half a processor.
function Get-Foreign([int[]] $roots) {
  $tree = Get-Tree $roots
  Get-CimInstance Win32_PerfFormattedData_PerfProc_Process -Property Name, IDProcess, PercentProcessorTime |
    Where-Object { $_.Name -ne '_Total' -and $_.Name -ne 'Idle' -and $_.PercentProcessorTime -gt 50 -and -not $tree.Contains([int]$_.IDProcess) } |
    Sort-Object PercentProcessorTime -Descending
}

function Format-Foreign($list) { ($list | ForEach-Object { "$($_.Name)($($_.IDProcess)) $($_.PercentProcessorTime)%" }) -join ', ' }

# Quiet: three samples in a row, 3 s apart, with no other process above two processors and all together below three.
function Wait-Quiet([string] $label) {
  $quiet = 0
  $waited = 0
  while ($quiet -lt 3 -and $waited -lt 1800) {
    $f = @(Get-Foreign @($PID))
    $sum = ($f | Measure-Object PercentProcessorTime -Sum).Sum
    if (($f | Where-Object { $_.PercentProcessorTime -gt 200 }) -or $sum -gt 300) { $quiet = 0 } else { $quiet++ }
    Start-Sleep 3
    $waited += 3
  }
  if ($quiet -lt 3) { "$waited s, never quiet" } else { "$waited s" }
}

function Invoke-Bench([string] $target, [string] $side, [string] $root, [string[]] $benchArgs) {
  $command = @(Get-Command-For $root $target)
  $waited = Wait-Quiet "$target $side"
  $tmp = [System.IO.Path]::GetTempFileName()
  $rest = @($command | Select-Object -Skip 1) + @('bench') + $benchArgs
  $seen = [System.Collections.Generic.List[string]]::new()
  $p = $null
  $failure = ''
  try { $p = Start-Process -FilePath $command[0] -ArgumentList $rest -NoNewWindow -PassThru -RedirectStandardOutput $tmp -RedirectStandardError "$tmp.err" -ErrorAction Stop }
  catch { $failure = "FAILED to start $($command[0]): $($_.Exception.Message)" }
  if ($p) {
    $null = $p.Handle
    while (-not $p.HasExited) {
      Start-Sleep 2
      $f = @(Get-Foreign @($PID, $p.Id))
      if ($f.Count -gt 0) { $seen.Add((Format-Foreign $f)) }
    }
    $p.WaitForExit()
    $line = (Get-Content $tmp | Where-Object { $_ -like 'rs4*' } | Select-Object -Last 1)
    if (-not $line) { $line = "FAILED exit $($p.ExitCode): $((Get-Content "$tmp.err") -join ' ')" }
  } else { $line = $failure }
  Remove-Item $tmp, "$tmp.err" -ErrorAction SilentlyContinue
  $row = "$target`t$side`t$(Get-Date -Format HH:mm:ss)`twaited $waited`t$line`t$($seen -join ' | ')"
  Add-Content $Out $row
  $row
}

if ($NotBefore -gt (Get-Date)) { Start-Sleep -Seconds ([int][Math]::Ceiling(($NotBefore - (Get-Date)).TotalSeconds)) }
"processors $([Environment]::ProcessorCount), affinity 0x$('{0:X}' -f [int64]$self.ProcessorAffinity); RS2 $Older; RS3 $newer" | Tee-Object -Append $Out
foreach ($target in $Targets -split ',') {
  for ($i = 1; $i -le $Pairs; $i++) {
    $sides = if ($i % 2 -eq 1) { @('RS2', 'RS3') } else { @('RS3', 'RS2') }
    foreach ($side in $sides) {
      $root = if ($side -eq 'RS2') { $Older } else { $newer }
      Invoke-Bench $target $side $root @('rs4')
    }
  }
  for ($i = 1; $i -le $Mixed; $i++) { Invoke-Bench $target 'RS3 mixed' $newer @('rs4-mixed') }
}
