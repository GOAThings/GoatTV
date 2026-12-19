param(
    [Parameter(Mandatory)][string]$Out,
    [ValidateSet('emulator-5554','emulator-5556')][string]$Serial='emulator-5556',
    [ValidateRange(1,240)][int]$Cycles=165
)
$ErrorActionPreference='Stop'
$statusPath=Join-Path $Out 'status.json'
$logPath=Join-Path $Out 'candidate.log'
$started=Get-Date
$status=[ordered]@{ state='running'; cyclesRequested=$Cycles; started=$started.ToString('o'); serial=$Serial }
$status | ConvertTo-Json | Set-Content $statusPath
try {
    & "$PSScriptRoot/Run.ps1" -Out $Out -Build candidate -Serial $Serial -Cases soak -Cycles $Cycles
    $status.state='passed'
} catch {
    $status.state='failed'
    $status.error=$_.Exception.Message
} finally {
    $status.finished=(Get-Date).ToString('o')
    if(Test-Path $logPath) {
        $rows=@(Get-Content $logPath | ForEach-Object {
            if($_ -match '^\s*([\d.]+).*GoatProbe: STRESS cycle=(\d+) switches=(\d+) pssKb=(\d+) opened=\S+ resources=\[(\d+), (\d+), (\d+)\].* switched=(\w+) resumed=(\w+) pass=(\w+)$') {
                [pscustomobject]@{
                    EpochSeconds=$Matches[1]; Cycle=$Matches[2]; Switches=$Matches[3]; PssKiB=$Matches[4]
                    Sources=$Matches[5]; VideoDecoders=$Matches[6]; AudioTracks=$Matches[7]
                    AudioSwitched=$Matches[8]; Resumed=$Matches[9]; Pass=$Matches[10]
                }
            }
        })
        $rows | Export-Csv (Join-Path $Out 'results.csv') -NoTypeInformation
        $status.cyclesObserved=$rows.Count
        $status.cyclesPassed=@($rows | Where-Object Pass -eq 'true').Count
    }
    $status | ConvertTo-Json | Set-Content $statusPath
}
if($status.state -ne 'passed'){exit 1}
