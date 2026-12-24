# Runs the self-test on the packaged app, each time as a first start: a new copy of the app image
# and an empty data folder. Build the image first:
#   .\scripts\gw.ps1 :app-windows:createDistributable
#   .\scripts\selftest-packaged.ps1             # one run (about 2.5 min)
#   .\scripts\selftest-packaged.ps1 -Runs 10
# It moves the real mouse and types: do not touch them. Reports and screenshots are kept in
# app-windows\build\selftest-runs\run<N>. Exit code: number of failed runs.
param([int]$Runs = 1)
$root = Resolve-Path "$PSScriptRoot\.."
$image = "$root\app-windows\build\compose\binaries\main\app\Anotelly"
if (-not (Test-Path "$image\Anotelly.exe")) { Write-Error "No packaged app at $image"; exit 1 }
$all = "$root\app-windows\build\selftest-runs"
Remove-Item -Recurse -Force $all -ErrorAction SilentlyContinue
$failed = 0
$env:ANOTELLY_SELFTEST = "1"
$env:ANOTELLY_SELFTEST_ONLY = ""
$env:ANOTELLY_FIXTURES = "$root\core-storage\src\commonTest\resources\crossplatform"
for ($i = 1; $i -le $Runs; $i++) {
    $out = "$all\run$i"
    New-Item -ItemType Directory -Force $out | Out-Null
    Copy-Item -Recurse $image "$out\app"
    $env:ANOTELLY_SELFTEST_OUT = $out
    $env:ANOTELLY_HOME = "$out\data"
    $p = Start-Process "$out\app\Anotelly.exe" -PassThru
    if (-not $p.WaitForExit(600000)) { $p.Kill() }
    Remove-Item -Recurse -Force "$out\app" -ErrorAction SilentlyContinue
    $report = "$out\selftest.txt"
    if (Test-Path $report) {
        $lines = Get-Content $report -Encoding UTF8
        $passes = @($lines | Where-Object { $_ -like "PASS *" }).Count
        $summary = "$($lines[-1]), $passes checks passed"
        if ($lines[-1] -ne "ALL PASSED") { $failed++ }
        "run ${i}: $summary"
        $lines | Where-Object { $_ -match "^FAIL|REAL INPUT|LOST focus|^ready after" } | ForEach-Object { "    $_" }
    } else {
        $failed++
        "run ${i}: no report (the app did not finish)"
    }
}
"$failed of $Runs runs failed"
exit $failed
