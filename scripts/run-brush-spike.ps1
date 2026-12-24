# Brush engine spike (docs/brush-engine-spike.md): replays synthetic pen strokes through the
# stamp brush engine on the Windows canvas, measures frame cost and app-side latency, and saves
# screenshots and results to app-windows\build\brush-spike\. Not part of the app.
#   .\scripts\run-brush-spike.ps1          # runs all passes, then exits
param([switch]$Stay)
$root = Resolve-Path "$PSScriptRoot\.."
& "$PSScriptRoot\gw.ps1" :app-windows:writeClasspath --console=plain -q
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$cp = Get-Content "$root\app-windows\build\classpath.txt" -Raw
$env:BRUSH_SPIKE_AUTO = if ($Stay) { "0" } else { "1" }
$env:BRUSH_SPIKE_OUT = "$root\app-windows\build\brush-spike"
java --enable-native-access=ALL-UNNAMED -cp $cp app.anotelly.windows.spike.BrushSpikeKt
exit $LASTEXITCODE
