# How light and quiet the Windows app is (docs/features/light-quiet-fast.md): start time, memory and processor use at rest.
# Opens the app's window for about 25 s per run, in a FRESH data folder; it never moves the mouse and no real notebook is touched.
#   .\scripts\measure-windows.ps1                               # as the app is packaged
#   .\scripts\measure-windows.ps1 -Name plain -Jvm ''           # with other Java options, to compare
#   .\scripts\measure-windows.ps1 -Exe <path to Anotelly.exe>   # an installed app
param([string]$Name = 'app', [string]$Jvm = $null, [string]$Exe = '', [int]$Rest = 15, [string]$Props = '')
$root = Resolve-Path "$PSScriptRoot\.."
$out = "$root\build\measure"; New-Item -ItemType Directory -Force $out | Out-Null
$data = "$out\data-$Name"; if (Test-Path $data) { Remove-Item -Recurse -Force $data }
$env:ANOTELLY_HOME = $data
if (-not $Exe) {
    $cpFile = "$root\app-windows\build\classpath.txt"
    if (-not (Test-Path $cpFile)) { Write-Host 'Run :app-windows:writeClasspath first'; exit 1 }
    if ($null -eq $Jvm -or -not $PSBoundParameters.ContainsKey('Jvm')) { $Jvm = (Get-Content "$root\app-windows\jvm.options" | Where-Object { $_ -and $_ -notmatch '^#' }) -join ' ' }
    $argFile = "$out\args-$Name.txt"
    $cp = (Get-Content $cpFile -Raw).Replace('\', '/')
    [IO.File]::WriteAllText($argFile, "--enable-native-access=ALL-UNNAMED $Jvm`n-cp `"$cp`"`napp.anotelly.windows.app.AnotellyMainKt`n")
}
# More Java options, for the installed app too: -Props '-Dskiko.gpu.resourceCacheLimit=...'
if ($Props) { $env:JAVA_TOOL_OPTIONS = $Props } else { $env:JAVA_TOOL_OPTIONS = $null }
$t = [Diagnostics.Stopwatch]::StartNew()
$p = if ($Exe) { Start-Process $Exe -PassThru } else { Start-Process java -ArgumentList "@`"$argFile`"" -PassThru -WindowStyle Hidden }
# The installed app's launcher starts a second process of the same file: all of them count.
function Get-Mine { if ($Exe) { Get-Process | Where-Object { $_.Path -eq $Exe } } else { Get-Process -Id $p.Id -ErrorAction SilentlyContinue } }
$shown = $null; $win = $null
while ($t.Elapsed.TotalSeconds -lt 40) { $win = Get-Mine | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1; if ($win) { $shown = $t.ElapsedMilliseconds; break }; if (-not (Get-Mine)) { break }; Start-Sleep -Milliseconds 20 }
if (-not $win) { Write-Host "$Name | no window came"; Get-Mine | Stop-Process -Force; exit 1 }
function Measure-Cpu { (Get-Mine | ForEach-Object { $_.TotalProcessorTime.TotalMilliseconds } | Measure-Object -Sum).Sum }
Start-Sleep 7; $cpu0 = Measure-Cpu; $w0 = [Diagnostics.Stopwatch]::StartNew()
Start-Sleep $Rest; $cpu = (Measure-Cpu) - $cpu0; $all = @(Get-Mine)
$used = ($all | Measure-Object WorkingSet64 -Sum).Sum; $own = ($all | Measure-Object PrivateMemorySize64 -Sum).Sum; $threads = ($all | ForEach-Object { $_.Threads.Count } | Measure-Object -Sum).Sum
'{0} | window after {1} ms | start work {2:n1} s of processor | memory {3:n0} MB in use, {4:n0} MB reserved | at rest {5:n2} % of one processor | {6} threads' -f $Name, $shown, ($cpu0 / 1000), ($used / 1MB), ($own / 1MB), (100 * $cpu / $w0.ElapsedMilliseconds), $threads | Tee-Object -Append "$out\measure.txt"
# Minimised, the app gives back what it can make again after three seconds.
Add-Type -Namespace W -Name U -MemberDefinition '[System.Runtime.InteropServices.DllImport("user32.dll")] public static extern bool ShowWindow(System.IntPtr h, int n);' -ErrorAction SilentlyContinue
$null = [W.U]::ShowWindow($win.MainWindowHandle, 6); Start-Sleep 6; $all = @(Get-Mine)
'{0} | minimised: memory {1:n0} MB in use, {2:n0} MB reserved' -f $Name, (($all | Measure-Object WorkingSet64 -Sum).Sum / 1MB), (($all | Measure-Object PrivateMemorySize64 -Sum).Sum / 1MB) | Tee-Object -Append "$out\measure.txt"
$null = $win.CloseMainWindow(); if (-not $win.WaitForExit(8000)) { $all | Stop-Process -Force }
Remove-Item -Recurse -Force $data -ErrorAction SilentlyContinue
