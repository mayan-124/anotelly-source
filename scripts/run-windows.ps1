# Builds and starts the Windows app (app-windows) directly with java, without packaging.
#   .\scripts\run-windows.ps1                    # data in %LOCALAPPDATA%\Anotelly
#   .\scripts\run-windows.ps1 -DataDir C:\tmp\a  # data in another folder (ANOTELLY_HOME)
#   .\scripts\run-windows.ps1 -SelfTest          # end-to-end self-test in a fresh data folder;
#                                                # writes app-windows\build\selftest\selftest.txt and screenshots.
#                                                # It moves the real mouse: do not touch it (about 40 s).
#   .\scripts\run-windows.ps1 -SelfTest -Only sticker  # only the self-test steps whose name contains "sticker"
param([string]$DataDir, [switch]$SelfTest, [string]$Only)
$root = Resolve-Path "$PSScriptRoot\.."
& "$PSScriptRoot\gw.ps1" :app-windows:writeClasspath --console=plain -q
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$cp = Get-Content "$root\app-windows\build\classpath.txt" -Raw
if ($SelfTest) {
    $out = "$root\app-windows\build\selftest"
    Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force $out | Out-Null
    $env:ANOTELLY_SELFTEST = "1"
    $env:ANOTELLY_SELFTEST_OUT = $out
    $env:ANOTELLY_SELFTEST_ONLY = $Only
    $env:ANOTELLY_FIXTURES = "$root\core-storage\src\commonTest\resources\crossplatform"
    $DataDir = "$out\data"
}
if ($DataDir) { $env:ANOTELLY_HOME = $DataDir }
$jvm = @(Get-Content "$root\app-windows\jvm.options" | Where-Object { $_ -and $_ -notmatch '^#' })
java --enable-native-access=ALL-UNNAMED @jvm -cp $cp app.anotelly.windows.app.AnotellyMainKt
exit $LASTEXITCODE
