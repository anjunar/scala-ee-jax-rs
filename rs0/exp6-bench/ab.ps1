# Experiment 6, Servlet's S5 against its S6 (docs/rs0/exp6.md 4.1): exp6-bench's JVM rows run in turn with two class
# paths of the REST servlet's server, in one session, pinned to logical processors 0 to 15 (the performance cores of
# the i7-14700KF; every process the bench starts inherits the affinity). Each run starts once the machine is quiet, and
# every other process that uses more than half a processor while a run goes on is logged with the row it fell on, for
# ab-summary.mjs. Throwaway, like the rest of rs0/.
#
#   -OlderArgs  the server's JVM argument file with the older Servlet's jars: a copy of <Target>/exp6-jvm.args with the
#               jars of scala-ee-http, scala-ee-servlet-api and scala-ee-servlet replaced by those of the older commit,
#               built outside Servlet's repository (`git -C <servlet> archive <commit> | tar -x -C <dir>`, then
#               `sbt package` in <dir>)
#   -Runs       comma-separated names; those that begin with "s5" take -OlderArgs, the others <Target>/exp6-jvm.args
#   -Target     rs0/target/rs0/exp6, where `sbt exp6Load` wrote its argument files; each run writes bench-ab-<name>
#   -Main       exp6's Node.js program (fullLinkJS)
#   -Log        the log of other processes; ab-summary.mjs reads it
param(
  [Parameter(Mandatory = $true)] [string] $OlderArgs,
  [string] $Runs = 's6-1,s5-1,s6-2,s5-2',
  [string] $Java = 'java',
  [string] $Target = (Join-Path $PSScriptRoot '..\target\rs0\exp6'),
  [string] $Main = (Join-Path $PSScriptRoot '..\target\out\sjs1\scala-3.9.0\rs0-exp6\rs0-exp6-opt\main.js'),
  [string] $Log = (Join-Path $PSScriptRoot '..\target\rs0\exp6\ab-foreign.txt')
)
$runList = $Runs -split ','
$self = [System.Diagnostics.Process]::GetCurrentProcess()
$self.ProcessorAffinity = [IntPtr]0xFFFF
$env:RS0_BENCH_ROUNDS = '64,64,64'
$env:RS0_BENCH_ROWS = 'rs0-servlet entity,rs0-servlet string,scala-ee-servlet bare,resteasy entity'

# The processes this script started, and theirs.
function Get-Tree([int[]] $roots) {
  $all = Get-CimInstance Win32_Process -Property ProcessId, ParentProcessId
  $tree = [System.Collections.Generic.HashSet[int]]::new()
  foreach ($r in $roots) { [void]$tree.Add($r) }
  do {
    $added = $false
    foreach ($p in $all) { if ($tree.Contains([int]$p.ParentProcessId) -and $tree.Add([int]$p.ProcessId)) { $added = $true } }
  } while ($added)
  $tree
}

# Every other process above half a processor.
function Get-Foreign([int[]] $roots) {
  $tree = Get-Tree $roots
  Get-CimInstance Win32_PerfFormattedData_PerfProc_Process -Property Name, IDProcess, PercentProcessorTime |
    Where-Object { $_.Name -ne '_Total' -and $_.Name -ne 'Idle' -and $_.PercentProcessorTime -gt 50 -and -not $tree.Contains([int]$_.IDProcess) } |
    Sort-Object PercentProcessorTime -Descending
}

function Format-Foreign($list) { ($list | ForEach-Object { "$($_.Name)($($_.IDProcess)) $($_.PercentProcessorTime)%" }) -join ', ' }

foreach ($run in $runList) {
  $jvmArgs = if ($run -like 's5*') { $OlderArgs } else { Join-Path $Target 'exp6-jvm.args' }
  # Quiet: three samples in a row, 5 s apart, with no other process above two processors and all together below three.
  $quiet = 0
  $waited = 0
  while ($quiet -lt 3 -and $waited -lt 1800) {
    $f = @(Get-Foreign @($PID))
    $sum = ($f | Measure-Object PercentProcessorTime -Sum).Sum
    if (($f | Where-Object { $_.PercentProcessorTime -gt 200 }) -or $sum -gt 300) {
      $quiet = 0
      "$(Get-Date -Format HH:mm:ss) waiting before $run`: $(Format-Foreign $f)" | Add-Content $Log
    } else { $quiet++ }
    Start-Sleep 5
    $waited += 5
  }
  "== $run $(Get-Date -Format HH:mm:ss) $jvmArgs (waited $waited s)"
  "== $run $(Get-Date -Format HH:mm:ss) start" | Add-Content $Log
  $out = Join-Path $Target "ab-$run.out"
  $p = Start-Process -FilePath $Java -ArgumentList @("@$(Join-Path $Target 'exp6-bench.args')", (Join-Path $Target "bench-ab-$run"), $jvmArgs, (Join-Path $Target 'exp6-resteasy.args'), $Main) `
    -NoNewWindow -PassThru -RedirectStandardOutput $out -RedirectStandardError (Join-Path $Target "ab-$run.err")
  $null = $p.Handle # without it, ExitCode stays empty
  while (-not $p.HasExited) {
    Start-Sleep 10
    # The rows done so far: the lines of the measured rows, which begin with "round" in lower case.
    $rows = @(Select-String -CaseSensitive -Path $out -Pattern '^round ' -ErrorAction SilentlyContinue).Count
    $f = @(Get-Foreign @($PID, $p.Id))
    if ($f.Count -gt 0) { "$(Get-Date -Format HH:mm:ss) rows done $rows; $(Format-Foreign $f)" | Add-Content $Log }
  }
  $p.WaitForExit()
  "exit $($p.ExitCode)"
  "== $run $(Get-Date -Format HH:mm:ss) end, exit $($p.ExitCode)" | Add-Content $Log
}
"== done $(Get-Date -Format HH:mm:ss)"
