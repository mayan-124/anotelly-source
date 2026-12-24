# Big-notebooks measurements on the tablet (docs/features/big-notebooks.md, Phase 0).
# Builds the DEBUG app (or, with -Release, a non-debuggable release-optimised build with the same measuring code) as a separate app (app.anotelly.android.perf, its own empty data, so the real
# notebooks are not touched), installs it on the connected device, runs the measuring commands through
# the debug-only broadcast, polls until done and pulls the report to build\perf\perf-android.txt.
#   .\scripts\perf-android.ps1 -Commands "measure:small,store:small"
#   .\scripts\perf-android.ps1 -Commands baseline
#   .\scripts\perf-android.ps1 -Uninstall            # remove the measuring app and all its data from the device
# Keep the tablet awake, on the charger, screen on, and do not touch it while it runs.
param([string]$Commands = 'baseline', [switch]$Uninstall, [switch]$NoBuild, [switch]$Release, [int]$TimeoutMinutes = 240)
$root = Resolve-Path "$PSScriptRoot\.."
$sdk = ((Get-Content "$root\local.properties" | Where-Object { $_ -match '^sdk.dir=' }) -replace '^sdk.dir=', '') -replace '\\:', ':' -replace '\\\\', '\'
$adb = "$sdk\platform-tools\adb.exe"
$pkg = 'app.anotelly.android.perf'
$rd = "/sdcard/Android/data/$pkg/files/perf"
$out = "$root\build\perf"
New-Item -ItemType Directory -Force $out | Out-Null
if ($Uninstall) { & $adb uninstall $pkg; exit $LASTEXITCODE }
$dev = & $adb devices | Select-String -Pattern '\tdevice$'
if (-not $dev) { Write-Host 'No device attached.'; exit 1 }
if (-not $NoBuild) {
    $task = if ($Release) { ':app-android:assemblePerfRelease' } else { ':app-android:assembleDebug' }
    & "$PSScriptRoot\gw.ps1" $task -PperfApp --console=plain -q
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
$apkDir = if ($Release) { 'perfRelease' } else { 'debug' }
$apk = Get-ChildItem "$root\app-android\build\outputs\apk\$apkDir\*.apk" | Sort-Object LastWriteTime -Descending | Select-Object -First 1
& $adb install -r $apk.FullName
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& $adb shell settings put global stay_on_while_plugged_in 3 | Out-Null
$commit = (git -C $root rev-parse --short HEAD) + $(if (git -C $root status --porcelain -- core-perf app-android core-ui core-storage) { '+uncommitted perf changes' } else { '' })
# Groups separated by ';' each run in a fresh app process, so memory figures do not carry over from the one before.
$report = "$out\perf-android.txt"
Remove-Item $report -ErrorAction SilentlyContinue
$groupNo = 0
if ($Commands -eq 'baseline') { $Commands = 'store:small,store:dense,store:large,store:huge,store:textured,store:pictures,store:pdf,store:old,library;gen:small;measure:small;clean;gen:dense;measure:dense;clean;gen:large;measure:large;clean;gen:huge;measure:huge;search:huge;export:huge;clean;gen:textured;measure:textured;clean;gen:pictures;measure:pictures;clean;gen:pdf;measure:pdf;search:pdf;clean;gen:old;measure:old;clean' }
foreach ($group in ($Commands -split ';')) {
    $groupNo++
    & $adb shell input keyevent KEYCODE_WAKEUP | Out-Null
    & $adb shell am force-stop $pkg
    & $adb logcat -b all -c
    & $adb shell am start -n "$pkg/app.anotelly.android.MainActivity" | Out-Null
    Start-Sleep -Seconds 6
    & $adb shell rm -f $rd/status.txt $rd/perf-android.txt
    & $adb shell am broadcast -p $pkg -a app.anotelly.android.PERF --es cmd $group --es commit $commit | Out-Null
    $deadline = (Get-Date).AddMinutes($TimeoutMinutes)
    $last = ''
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 10
        $status = (& $adb shell cat $rd/status.txt 2>$null) -join ''
        if ($status -ne $last) { Write-Host "$(Get-Date -Format HH:mm:ss) [$groupNo] $status"; $last = $status }
        if ($status -eq 'done') { break }
        if (-not (& $adb shell pidof $pkg)) { Start-Sleep -Seconds 5; if (-not (& $adb shell pidof $pkg)) { $last = "$last (app process died)"; break } }
    }
    $text = & $adb shell cat $rd/perf-android.txt
    if ($groupNo -gt 1) { $text = $text | Select-Object -Skip 2 }
    $text | Out-File -Encoding utf8 -Append $report
    if ($last -ne 'done') {
        # Why the process died: kept in build\perf\crash-<group>.txt (out-of-memory errors, the low-memory killer, the system's kill record).
        & $adb logcat -b all -d | Select-String -Pattern 'OutOfMemory|lowmemorykiller|lmkd|am_kill|am_proc_died|am_low_memory|FATAL EXCEPTION|has died|Killing|Clamp target GC|Out of memory|Fatal signal|anotelly' | Select-Object -Last 120 | ForEach-Object { $_.Line } | Out-File -Encoding utf8 "$out\crash-$groupNo.txt"
        $crash = (& $adb logcat -d -t 400 | Select-String -Pattern 'FATAL EXCEPTION|OutOfMemoryError|Process app.anotelly.android.perf .* has died' | Select-Object -First 3) -join ' // '
        Write-Host "Group $groupNo did not finish: [$group] last status '$last' $crash"
        "Script | $group | DID NOT FINISH: last status '$last'; $crash" | Out-File -Encoding utf8 -Append $report
    }
}
Write-Host "Report: $report"

