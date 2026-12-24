# Builds and starts the Windows pen spike (app-windows) directly with java.
#   .\scripts\run-windows-spike.ps1             # normal run; "Save to report" appends to .\tablet-report.txt
#   .\scripts\run-windows-spike.ps1 -SelfTest   # synthetic pen self-test, writes app-windows\build\selftest*.txt/png
param([switch]$SelfTest)
$root = Resolve-Path "$PSScriptRoot\.."
& "$PSScriptRoot\gw.ps1" :app-windows:writeClasspath --console=plain -q
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$cp = Get-Content "$root\app-windows\build\classpath.txt" -Raw
if ($SelfTest) {
    $env:ANOTELLY_SELFTEST = "1"
    $env:ANOTELLY_SELFTEST_OUT = "$root\app-windows\build\selftest.txt"
    $env:ANOTELLY_REPORT = "$root\app-windows\build\selftest-report.txt"
} else {
    $env:ANOTELLY_REPORT = "$root\tablet-report.txt"
}
java --enable-native-access=ALL-UNNAMED -cp $cp app.anotelly.windows.PenSpike
exit $LASTEXITCODE
