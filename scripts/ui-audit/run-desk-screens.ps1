# UI-D3b captures (window only) into docs/images/desk-d3b/windows, from a fresh test library. It moves the real
# mouse and types: do not touch the PC while it runs. Run: .\scripts\ui-audit\run-desk-screens.ps1
$root = Resolve-Path "$PSScriptRoot\..\.."
$env:ANOTELLY_UIAUDIT_OUT = "$root\docs\images\desk-d3b\windows"
$env:ANOTELLY_UIAUDIT_SCRIPT = "$PSScriptRoot\desk-screens.txt"
& "$root\scripts\run-windows.ps1" -SelfTest -Only uiaudit
# Do not leave the capture settings in this shell: a later -SelfTest would pick them up and run the capture steps again.
Remove-Item Env:ANOTELLY_UIAUDIT_OUT, Env:ANOTELLY_UIAUDIT_SCRIPT -ErrorAction SilentlyContinue
