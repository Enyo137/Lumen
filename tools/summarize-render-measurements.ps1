param([Parameter(Mandatory=$true)][string[]]$Logs)
$ErrorActionPreference='Stop'
$culture=[Globalization.CultureInfo]::InvariantCulture
function Number([string]$value) { [double]::Parse($value,$culture) }
foreach($log in $Logs) {
    foreach($line in Get-Content -LiteralPath $log) {
        if($line -match 'VEGETATION_TIMING (.+): n=(\d+), mean interval=([\d.E+-]+) ms, CPU render=([\d.E+-]+) ms, p95 interval=([\d.E+-]+) ms, p95 CPU=([\d.E+-]+) ms, renderBytes/frame=([\d.E+-]+), threadMiB/s=([\d.E+-]+), shadowPrepares=(\d+), mipChains=(\d+), preservationBytes=(\d+)') {
            # Timing/allocation excludes the first frame (no preceding interval).
            # Work counters include it, hence their n+1 denominator.
            $frames=[int]$Matches[2]+1
            [pscustomobject]@{
                Run=[IO.Path]::GetFileNameWithoutExtension($log);Phase=$Matches[1];Samples=[int]$Matches[2]
                IntervalMs=Number $Matches[3];CpuRenderMs=Number $Matches[4];IntervalP95Ms=Number $Matches[5];CpuRenderP95Ms=Number $Matches[6]
                RenderBytesPerFrame=Number $Matches[7];ThreadMiBPerSecond=Number $Matches[8]
                ShadowPreparationsPerFrame=(Number $Matches[9])/$frames;ColorMipChainsPerFrame=(Number $Matches[10])/$frames
                PreservationBytesPerFrame=(Number $Matches[11])/$frames
            }
        }
    }
}
