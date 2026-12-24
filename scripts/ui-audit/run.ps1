# Captures the UI audit screenshots and accessibility dumps (window only) into docs/images/ui-audit.
#   .\scripts\ui-audit\run.ps1                 # both sizes
#   .\scripts\ui-audit\run.ps1 -Which normal   # or small
# It moves the real mouse and types: do not touch the PC while it runs (about 3 minutes per size).
param([ValidateSet("normal", "small", "both")] [string]$Which = "both")
$root = Resolve-Path "$PSScriptRoot\..\.."
$env:ANOTELLY_UIAUDIT_OUT = "$root\docs\images\ui-audit"
foreach ($w in @("normal", "small")) {
    if ($Which -ne "both" -and $Which -ne $w) { continue }
    $env:ANOTELLY_UIAUDIT_SCRIPT = "$PSScriptRoot\$w.txt"
    & "$root\scripts\run-windows.ps1" -SelfTest -Only uiaudit
}
