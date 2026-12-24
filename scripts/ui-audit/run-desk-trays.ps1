# Captures the Desk style (window only) into docs/images/desk-d2b/windows. It moves the real mouse and types:
# do not touch the PC while it runs (about 1 minute).
$root = Resolve-Path "$PSScriptRoot\..\.."
$env:ANOTELLY_UIAUDIT_OUT = "$root\docs\images\desk-d2b\windows"
$env:ANOTELLY_UIAUDIT_SCRIPT = "$PSScriptRoot\desk-trays.txt"
& "$root\scripts\run-windows.ps1" -SelfTest -Only uiaudit
# Do not leave the capture settings in this shell: a later -SelfTest would pick them up and run the capture steps again.
Remove-Item Env:ANOTELLY_UIAUDIT_OUT, Env:ANOTELLY_UIAUDIT_SCRIPT -ErrorAction SilentlyContinue
