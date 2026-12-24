# Runs the built-in Windows recognisers over a stroke test set (recognition spike, not part of the app).
# Windows PowerShell 5.1 only (it has the WinRT projection).
# usage: .\recognize.ps1 -In set.json -Out results.json [-Scale 1.333] [-Engine both|recognizer|analyzer]
param([string]$In, [string]$Out, [double]$Scale = 1.3333, [string]$Engine = 'both')
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.UI.Input.Inking.InkRecognizerContainer, Windows.UI.Input.Inking, ContentType = WindowsRuntime]
$null = [Windows.UI.Input.Inking.InkStrokeBuilder, Windows.UI.Input.Inking, ContentType = WindowsRuntime]
$null = [Windows.UI.Input.Inking.Analysis.InkAnalyzer, Windows.UI.Input.Inking.Analysis, ContentType = WindowsRuntime]

$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' } | Select-Object -First 1
function Wait-Op($op, [type]$type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($op))
    $task.Wait() | Out-Null
    $task.Result
}

$builder = New-Object Windows.UI.Input.Inking.InkStrokeBuilder
$recognizers = New-Object Windows.UI.Input.Inking.InkRecognizerContainer
$english = $recognizers.GetRecognizers() | Where-Object { $_.Name -like '*English (US)*' }
$recognizers.SetDefaultRecognizer($english)
$pointType = [Windows.UI.Input.Inking.InkPoint, Windows.UI.Input.Inking, ContentType = WindowsRuntime]
$listType = [System.Collections.Generic.List`1].MakeGenericType($pointType)

function New-Strokes($sample) {
    foreach ($s in $sample.strokes) {
        $list = [Activator]::CreateInstance($listType)
        foreach ($p in $s) {
            $at = New-Object Windows.Foundation.Point(($p[0] * $Scale), ($p[1] * $Scale))
            # position, pressure, tilt x, tilt y, timestamp in microseconds
            $list.Add((New-Object Windows.UI.Input.Inking.InkPoint($at, [single]$p[2], [single]0, [single]0, [uint64]($p[3] * 1000))))
        }
        $identity = [System.Numerics.Matrix3x2]::Identity
        $builder.CreateStrokeFromInkPoints($list, $identity)
    }
}

$results = foreach ($sample in (Get-Content $In -Raw | ConvertFrom-Json)) {
    $strokes = @(New-Strokes $sample)
    $r = [ordered]@{ category = $sample.category; style = $sample.style; text = $sample.text }

    if ($Engine -ne 'analyzer') {
        $container = New-Object Windows.UI.Input.Inking.InkStrokeContainer
        foreach ($s in $strokes) { $container.AddStroke($s.Clone()) }
        $watch = [Diagnostics.Stopwatch]::StartNew()
        $found = Wait-Op ($recognizers.RecognizeAsync($container, 'All')) ([System.Collections.Generic.IReadOnlyList[Windows.UI.Input.Inking.InkRecognitionResult]])
        $r.recMs = [math]::Round($watch.Elapsed.TotalMilliseconds, 1)
        $r.rec = (@($found | ForEach-Object { @($_.GetTextCandidates() | Select-Object -First 1)[0] }) -join ' ')
        $r.recAlternates = @($found | ForEach-Object { , @($_.GetTextCandidates() | Select-Object -First 5) })
    }

    if ($Engine -ne 'recognizer') {
        $analyzer = New-Object Windows.UI.Input.Inking.Analysis.InkAnalyzer
        $ids = @{}
        for ($i = 0; $i -lt $strokes.Count; $i++) {
            $copy = $strokes[$i].Clone()
            $analyzer.AddDataForStroke($copy)
            $analyzer.SetStrokeDataKind($copy.Id, 'Writing')
            $ids[[uint32]$copy.Id] = $i
        }
        # Strokes made in code all have id 0 until a container holds them; give the analyzer unique ids.
        if ($ids.Count -ne $strokes.Count) {
            $analyzer = New-Object Windows.UI.Input.Inking.Analysis.InkAnalyzer
            $container = New-Object Windows.UI.Input.Inking.InkStrokeContainer
            foreach ($s in $strokes) { $container.AddStroke($s.Clone()) }
            $ids = @{}
            $i = 0
            foreach ($s in $container.GetStrokes()) {
                $analyzer.AddDataForStroke($s)
                $analyzer.SetStrokeDataKind($s.Id, 'Writing')
                $ids[[uint32]$s.Id] = $i++
            }
        }
        $watch = [Diagnostics.Stopwatch]::StartNew()
        $null = Wait-Op ($analyzer.AnalyzeAsync()) ([Windows.UI.Input.Inking.Analysis.InkAnalysisResult])
        $r.anaMs = [math]::Round($watch.Elapsed.TotalMilliseconds, 1)
        $words = @($analyzer.AnalysisRoot.FindNodes('InkWord') | Sort-Object { $_.BoundingRect.X })
        $r.ana = (@($words | ForEach-Object { $_.RecognizedText }) -join ' ')
        $r.anaGroups = @($words | ForEach-Object { , @($_.GetStrokeIds() | ForEach-Object { $ids[[uint32]$_] } | Sort-Object) })
    }
    [pscustomobject]$r
}
ConvertTo-Json -InputObject @($results) -Depth 6 | Set-Content -Encoding utf8 $Out
"$(@($results).Count) samples -> $Out"
