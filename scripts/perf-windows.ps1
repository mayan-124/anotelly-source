# Big-notebooks measurements on this PC (docs/features/big-notebooks.md, Phase 0).
# Starts the Windows app in its developer measuring mode (ANOTELLY_PERF), in a FRESH data folder
# (build\perf\data) so no real notebook is touched, and writes build\perf\perf-windows.txt.
#   .\scripts\perf-windows.ps1                      # the standard set (about an hour, moves nothing but needs the window up)
#   .\scripts\perf-windows.ps1 -Commands "measure:small,store:small"
#   .\scripts\perf-windows.ps1 -Compare             # after a run: print the figures next to docs\perf-baseline.md
# Commands: clean, gen:<shape>, measure:<shape>, search:<shape>, export:<shape>, store:<shape>, library, baseline.
# Shapes: small dense large huge textured pictures pdf old.
param([string]$Commands = 'baseline', [switch]$Compare, [switch]$KeepData, [string]$Heap = '')
$root = Resolve-Path "$PSScriptRoot\.."
$out = "$root\build\perf"
$result = "$out\perf-windows.txt"

if ($Compare) {
    $base = "$root\docs\perf-baseline.md"
    if (-not (Test-Path $result)) { Write-Host "No run yet: $result"; exit 1 }
    $old = @{}
    $in = $false
    foreach ($l in Get-Content $base) {
        if ($l -match '^```perf-data:windows\s*$') { $in = $true; continue }
        if ($in -and $l -match '^```') { break }
        if ($in -and $l -match '^(.+?) \| (.+?) \| (.*)$') { $old["$($Matches[1]) | $($Matches[2])"] = $Matches[3] }
    }
    foreach ($l in Get-Content $result) {
        if ($l -match '^(.+?) \| (.+?) \| (.*)$') {
            $k = "$($Matches[1]) | $($Matches[2])"
            $was = if ($old.ContainsKey($k)) { $old[$k] } else { '(new)' }
            Write-Host "$k"
            Write-Host "    now : $($Matches[3])"
            Write-Host "    base: $was"
        }
    }
    exit 0
}

New-Item -ItemType Directory -Force $out | Out-Null
if (-not $KeepData) { Remove-Item -Recurse -Force "$out\data", "$out\work", "$out\perf-windows.log" -ErrorAction SilentlyContinue }
& "$PSScriptRoot\gw.ps1" :app-windows:writeClasspath --console=plain -q
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$cp = Get-Content "$root\app-windows\build\classpath.txt" -Raw
$env:ANOTELLY_HOME = "$out\data"
$env:ANOTELLY_PERF_OUT = $out
$env:ANOTELLY_PERF_COMMIT = (git -C $root rev-parse --short HEAD) + $(if (git -C $root status --porcelain -- core-perf app-windows core-ui core-storage) { '+uncommitted perf changes' } else { '' })
Write-Host "Measuring on this PC; log: $out\perf-windows.log, result: $result"
# Groups separated by ';' each run in a fresh process (memory figures then do not carry over); the data folder is shared.
$all = "$out\perf-windows-all.txt"
Remove-Item $all -ErrorAction SilentlyContinue
$n = 0
$code = 0
if ($Commands -eq 'baseline') { $Commands = 'store:small,store:dense,store:large,store:huge,store:textured,store:pictures,store:pdf,store:old,library;gen:small;measure:small;clean;gen:dense;measure:dense;clean;gen:large;measure:large;clean;gen:huge;measure:huge;search:huge;export:huge;clean;gen:textured;measure:textured;clean;gen:pictures;measure:pictures;clean;gen:pdf;measure:pdf;search:pdf;clean;gen:old;measure:old;clean' }
foreach ($group in ($Commands -split ';')) {
    $n++
    $env:ANOTELLY_PERF = $group
    # -Heap 256m runs the app with the tablet's heap limit, to show a big notebook cannot fill the heap.
    $jvm = @('--enable-native-access=ALL-UNNAMED') + @(Get-Content "$root\app-windows\jvm.options" | Where-Object { $_ -and $_ -notmatch '^#' }); if ($Heap) { $jvm += "-Xmx$Heap" }
    java @jvm -cp $cp app.anotelly.windows.app.AnotellyMainKt *>> "$out\perf-windows.log"
    $code = $LASTEXITCODE
    $text = Get-Content $result
    if ($n -gt 1) { $text = $text | Select-Object -Skip 2 }
    $text | Add-Content $all
    if ($code -ne 0) { break }
}
Copy-Item $all $result -Force
Remove-Item -Recurse -Force "$out\data" -ErrorAction SilentlyContinue
Write-Host "Done (exit $code). Test notebooks and their data folder were deleted."
exit $code
