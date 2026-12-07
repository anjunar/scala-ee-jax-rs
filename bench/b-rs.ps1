# RS4: B-RS1, B-RS2 and B-RS7 on the product (docs/rs4/report.md, section on the budgets). rs0's exp6-bench drives the
# product's bench server (`sbt --server benchFiles`) against RESTEasy on Undertow and the bare servlets, on the
# performance cores (affinity 0xFFFF; its child processes inherit it). The argument files of RESTEasy and the driver
# come from rs0: `$env:RS0_BENCH_ROWS='none'; sbt --server exp6Load` in rs0/ writes them without measuring.
# One load run at a time on this machine; the results go to target/bench/<label>.
param([string]$Label = "run")
$root = Split-Path -Parent $PSScriptRoot
$out  = Join-Path $root "target/bench/$Label"
$rs0  = Join-Path $root "rs0/target/rs0/exp6"
$ours = Join-Path $root "target/bench/bench-jvm.args"
$js   = Get-Content (Join-Path $root "target/bench/bench-js.path")
$java = Join-Path $env:JAVA_HOME "bin/java.exe"
if (-not (Test-Path $java)) { $java = (Get-Command java).Source }
$cmd  = "`"$java`" @`"$rs0/exp6-bench.args`" `"$out`" `"$ours`" `"$rs0/exp6-resteasy.args`" `"$js`""
cmd /c "start `"b-rs`" /affinity FFFF /wait /b $cmd"
exit $LASTEXITCODE
