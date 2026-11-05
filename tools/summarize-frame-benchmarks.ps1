param([Parameter(Mandatory=$true)][string[]]$Logs)
$ErrorActionPreference='Stop'
$culture=[Globalization.CultureInfo]::InvariantCulture
foreach($log in $Logs) {
    foreach($line in Get-Content -LiteralPath $log) {
        if($line -match 'LUMEN_BENCHMARK (.+): samples=(\d+), averageFps=([\d.E+-]+), low0.5Fps=([\d.E+-]+), p99.5Ms=([\d.E+-]+), tailSamples=(\d+), elapsedSeconds=([\d.E+-]+)') {
            [pscustomobject]@{
                Run=[IO.Path]::GetFileNameWithoutExtension($log)
                Phase=$Matches[1]
                Samples=[int]$Matches[2]
                AverageFps=[double]::Parse($Matches[3],$culture)
                LowHalfPercentFps=[double]::Parse($Matches[4],$culture)
                P995Milliseconds=[double]::Parse($Matches[5],$culture)
                TailSamples=[int]$Matches[6]
                Seconds=[double]::Parse($Matches[7],$culture)
            }
        }
    }
}
