# Runs the tests.
#   .\scripts\test.ps1                    # fast set: all JVM and Windows tests without the slow ones
#   .\scripts\test.ps1 core-ui            # fast set of one module (several may be named)
#   .\scripts\test.ps1 -Full              # end of a phase: every test, lint, the debug build and the
#                                         # Windows self-test (moves the mouse; about 3.5 minutes)
#   .\scripts\test.ps1 -Full -SkipSelfTest      # build, lint and tests without moving the mouse
#   .\scripts\test.ps1 -Perf                    # ON REQUEST ONLY, never in the normal run or -Full: the big-notebooks
#                                                 # timing run on this PC, printed next to docs\perf-baseline.md.
#                                                 # Needs the window up (it opens the app). Pass -PerfCommands to pick steps.
param(
    [Parameter(Position = 0, ValueFromRemainingArguments = $true)]
    [ValidateSet('core-model', 'core-ink', 'core-storage', 'core-ui', 'core-perf', 'app-windows')]
    [string[]]$Module,
    [switch]$Full, [switch]$SkipSelfTest,
    [switch]$Perf, [string]$PerfCommands = 'baseline'
)
if ($Perf) {
    & "$PSScriptRoot\perf-windows.ps1" -Commands $PerfCommands
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & "$PSScriptRoot\perf-windows.ps1" -Compare
    exit $LASTEXITCODE
}
if (-not $Full) {
    if ($Module) {
        $tasks = @($Module | ForEach-Object { if ($_ -eq 'app-windows') { ':app-windows:test' } else { ":${_}:jvmTest" } })
    } else {
        $tasks = @('jvmTest', ':app-windows:test')
    }
    & "$PSScriptRoot\gw.ps1" @tasks -Pfast --console=plain
    exit $LASTEXITCODE
}

& "$PSScriptRoot\gw.ps1" jvmTest :app-windows:test :core-storage:testAndroidHostTest :app-android:assembleDebug :app-android:lintDebug --console=plain
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if ($SkipSelfTest) { exit 0 }
$result = "$PSScriptRoot\..\app-windows\build\selftest\selftest.txt"
& "$PSScriptRoot\run-windows.ps1" -SelfTest
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
# The app can exit with 0 after a failed check, so the report decides.
if (-not (Select-String -Path $result -Pattern '^ALL PASSED' -Quiet)) {
    Write-Host "Windows self-test failed: see $result"
    exit 1
}

exit 0
