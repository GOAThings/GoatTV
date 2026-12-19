param([Parameter(Mandatory)][string]$Out)
$ErrorActionPreference='Stop'
# Times in the trace use elapsedRealtime, logcat -v monotonic supplies freeze timestamps.
function Read-Trace($build){
    $case=$null
    foreach($line in Get-Content "$Out/$build.log"){
        if($line -match 'GoatProbe\s*: BEGIN (\w+) (\d+)'){
            $scenario=$Matches[1]
            $case=$scenario -replace "Isolated$",""
            $clockSeen=$false
            $delaySeen=$false
            $backupLookup=$backupPlaying=$false
            $confirmedMs=$null
            $lastFrame=$lastHead=$null
            if($case -eq 'videoClock'){$case='video'}
            $start=[long]$Matches[2]
            $cause='none'
            $opens=0
            $v=$a=$returnAt=$detected=$stable=$lastV=$lastA=$lastTime=$firstV=$firstA=$null
            $vPrev=$aPrev=0
            $warm=$duration=0
            $reopen=$rev=$rea=$null
        } elseif(!$case){continue}
        elseif($line -match 'GoatProbe\s*: WALL_CLOCK'){$clockSeen=$true}
        elseif($line -match 'GoatProbe\s*: DELAY_AUDIO 1500'){$delaySeen=$true}
        elseif($line -match 'GoatProbe\s*: MAIN_OK (\d+)' -and $opens -eq 2){$confirmedMs=[long]$Matches[1]-$reopen}
        elseif($line -match 'GoatProbe\s*: BACKUP_LOOKUP' -and $opens -eq 2){$backupLookup=$true}
        elseif($line -match 'GoatProbe\s*: BACKUP_OK reserve' -and $opens -eq 3){$backupPlaying=$true}
        elseif($line -match 'GoatProbe\s*: OPEN (\d+) (\d+)'){
            $opens=[int]$Matches[1]
            if($opens -gt 1){$reopen=[long]$Matches[2]; $rev=$rea=$null}
            $stable=$lastV=$lastA=$null
            $aPrev=$vPrev=$duration=0
        } elseif($line -match 'GoatProbe\s*: RETURN (?!clean)\w+ (\d+)'){
            $returnAt=[long]$Matches[1]
            $stable=$lastV=$lastA=$null
            $duration=0
        } elseif($line -match 'GoatProbe\s*: STALL (\d+)' -and !$detected){
            $detected=[long]$Matches[1]
            $cause='stall'
        } elseif($line -match '([0-9]+\.[0-9]+).*GoatFreeze\s*: ([^:]+):' -and !$detected){
            $detected=[long](1000*[double]$Matches[1])
            $cause=switch -Regex ($Matches[2]) {'video frozen' {'video'} 'audio missing' {'audio'} 'bytes arriving' {'junk'} 'samples arriving, no output' {'noOutput'} default {'unknown'}}
        } elseif($line -match 'GoatProbe\s*: S (\d+) (\d+) (\d+) (\d+) '){
            $t=[long]$Matches[1]
            $frames=[long]$Matches[3]
            $head=[long]$Matches[4]
            if($frames -gt $vPrev){
                if($opens -eq 1 -and $returnAt -and !$detected){$lastFrame=$t-$returnAt}
                $lastV=$t
                if($reopen -and $null -eq $rev){$rev=$t-$reopen}
                if($null -eq $firstV){$firstV=$t-$start}
                if($returnAt -and $null -eq $v){$v=$t-$returnAt}
            }
            if($head -gt $aPrev){
                if($opens -eq 1 -and $returnAt -and !$detected){$lastHead=$t-$returnAt}
                $lastA=$t
                if($reopen -and $null -eq $rea){$rea=$t-$reopen}
                if($null -eq $firstA){$firstA=$t-$start}
                if($returnAt -and $null -eq $a){$a=$t-$returnAt}
            }
            $aPrev=$head
            $vPrev=$frames
            if($t-$lastTime -gt 750 -or $t-$lastV -gt 750 -or $t-$lastA -gt 750){$stable=$null}
            elseif(!$stable){$stable=$t}
            $lastTime=$t
            $duration=if($stable){$t-$stable}else{0}
            if($opens -eq 1 -and !$returnAt){$warm=[math]::Max([long]$warm,$duration)}
        } elseif($line -match 'GoatProbe\s*: END '){
            $target=@{audio='video';video='audio';junkBad='junk'}[$case]
            $delay=if($detected -and $returnAt){$detected-$returnAt}
            $trackDelay=switch($case){
                audio {if($null -ne $delay -and $null -ne $a){$delay-$a}}
                video {if($null -ne $delay -and $null -ne $v){$delay-$v}}
                junkBad {$delay}
            }
            if($trackDelay -lt 0 -or $cause -in 'stall','noOutput'){$trackDelay=$null}
            $threshold=@{audio=6000;video=8000;junkBad=4000}[$case]
            $ok=$warm -ge 3000 -and $returnAt -and $duration -ge 10000
            if($scenario -like 'videoClock*'){$ok=$ok -and $clockSeen}
            if($scenario -like 'coldAudio*'){$ok=$ok -and $delaySeen}
            if($case -eq 'failover'){
                $ok=$ok -and $opens -eq 3 -and $backupLookup -and $backupPlaying -and $null -eq $confirmedMs
            }elseif($target){
                # Allow one detector poll plus 200ms sampling uncertainty.
                $ok=$ok -and $opens -eq 2 -and $cause -eq $target -and $trackDelay -ge ($threshold-200) -and $trackDelay -le ($threshold+1200)
            }else{$ok=$ok -and $opens -eq 1 -and $cause -eq 'none'}
            # Queued output may keep advancing after RETURN. Show its effect separately
            # without changing the strict deadline from first advancing counterpart.
            $tail=switch($case){audio {$lastFrame} video {$lastHead}}
            $sinceTail=if($null -ne $tail -and $null -ne $delay){$delay-$tail}
            [pscustomobject]@{Build=$build;Scenario=$scenario;Cause=$cause;Reconnects=$opens-1;StartupVideoMs=$firstV;StartupAudioMs=$firstA;VideoMs=$v;AudioMs=$a;DetectionMs=$delay;TrackDelayMs=$trackDelay;StableMs=$duration;WarmMs=$warm;ReopenVideoMs=$rev;ReopenAudioMs=$rea;TailMs=$tail;SinceTailMs=$sinceTail;MainConfirmedMs=$confirmedMs;BackupPlaying=$backupPlaying;Pass=[bool]$ok}
            $case=$null
        }
    }
}
$rows=foreach($build in 'baseline','candidate'){if(Test-Path "$Out/$build.log"){Read-Trace $build}}
$rows | Export-Csv "$Out/results.csv" -NoTypeInformation
$rows | Format-Table -AutoSize | Out-String -Width 200
if(!$rows -or !($rows | Where-Object Build -eq "candidate") -or @($rows | Where-Object {$_.Build -eq "candidate" -and !$_.Pass}).Count){throw "Candidate failed recovery checks"}



