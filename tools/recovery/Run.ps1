param([Parameter(Mandatory)][string]$Out,
    [ValidateSet('baseline','candidate')][string]$Build,
    [ValidatePattern('^[A-Za-z0-9_.:\[\]-]+$')][string]$Serial="emulator-5554",
    [switch]$Shield,
    [switch]$Capture,
    [ValidateRange(1,240)][int]$Cycles=12,
    [string]$Cases='audio,video,both,late,junkGood,junkBad')
$ErrorActionPreference='Stop'
$adb="$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
if($Shield){
    if(!$PSBoundParameters.ContainsKey('Serial') -or $Serial -like 'emulator-*' -or $Capture){
        throw 'Shield requires an explicit physical serial and does not support emulator capture'
    }
} elseif($Serial -notin 'emulator-5554','emulator-5556'){
    throw 'Select a supported emulator or specify -Shield with its serial'
}

$pkg='cc.slokker.itv.debug.recovery'
function Invoke-TV {
    for($attempt=0;$attempt -lt 3;$attempt++){
        $response=& $adb -s $serial @args
        if(!$LASTEXITCODE -or $args[0] -ne "logcat"){break}
        Start-Sleep 2
    }
    if($LASTEXITCODE){throw "TV command failed: $args"}
    $response
}
function Confirm-TV {
    if ($Shield) {
        if ((Invoke-TV shell getprop ro.product.manufacturer) -ne 'NVIDIA' -or
            (Invoke-TV shell getprop ro.product.model) -ne 'SHIELD Android TV' -or
            (Invoke-TV shell getprop sys.boot_completed) -ne '1'){
            throw 'Wrong or unready NVIDIA Shield'
        }
        return
    }
    if ((Invoke-TV emu avd name) -notcontains 'Television_1080p_API_36' -or
        (Invoke-TV shell getprop sys.boot_completed) -ne '1' -or
        (Invoke-TV shell getprop ro.build.version.sdk) -ne '36'){throw 'Wrong or unready TV'}
}
Confirm-TV
$apk="$Out/$Build.apk"
$permissions=& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\aapt.exe" dump permissions $apk
if($LASTEXITCODE -or $permissions -match 'android.permission.INTERNET' -or !($permissions -match [regex]::Escape($pkg))){throw 'Unsafe APK'}
if(!((Invoke-TV install -r $apk) -match 'Success')){throw 'Install failed'}
$path=(Invoke-TV shell pm path $pkg) -replace '^package:',''
$hash=(Invoke-TV shell sha256sum $path).Split(' ')[0]
if($hash -ne (Get-FileHash $apk).Hash){throw 'Wrong installed build'}
if((Invoke-TV shell dumpsys package $pkg) -match "android.permission.INTERNET"){throw "Unexpected network access"}
"Verified $Build $hash"
Confirm-TV
$caseNames=$Cases.Split(',')
$alarmCases=@($caseNames | Where-Object {$_ -in 'alarmFree','alarmFull'})
$sleepForAlarm=$Shield -and $alarmCases.Count -and ((Invoke-TV shell dumpsys power) -match 'mWakefulness=Asleep')
if($sleepForAlarm){Invoke-TV shell input keyevent KEYCODE_WAKEUP}
Invoke-TV shell am start -S -W -n "$pkg/cc.slokker.itv.ui.player.engine.Probe" --es cases $Cases --ei cycles $Cycles --ez expectScreenOff ([string][bool]$sleepForAlarm).ToLowerInvariant()
$process=Invoke-TV shell pidof $pkg
if($process -notmatch '^\d+$'){throw 'Missing test process'}
if($sleepForAlarm){
    $armDeadline=(Get-Date).AddSeconds(8)
    do {
        $marks=Invoke-TV logcat -b main -d --pid=$process -v brief GoatProbe:I '*:S'
        if($marks -match 'ALARM_ARMED'){break}
        Start-Sleep -Milliseconds 250
    } while ((Get-Date) -lt $armDeadline)
    Invoke-TV shell input keyevent KEYCODE_SLEEP
    if(!($marks -match 'ALARM_ARMED')){throw 'Shield alarm was not armed before restoring sleep'}
}
if($Capture){
    if($Cases -ne "both"){throw "Capture requires the healthy scenario"}
    $record=Invoke-TV emu screenrecord start --size 640x360 --fps 12 --time-limit 34 "$Out/$Build.webm"
    if($record -notcontains "OK"){throw "Recording failed $record"}
}
$stressCases=@($caseNames | Where-Object {$_ -in 'zap','soak'})
$deadline=(Get-Date).AddSeconds(85*$caseNames.Length+20+$(if($caseNames -contains 'soak'){90*$Cycles})+$(if($caseNames -contains 'multiview'){100}))
$seen=[System.Collections.Generic.HashSet[string]]::new()
$lines=[System.Collections.Generic.List[string]]::new()
$logPath="$Out/$Build.log"
$logProcess=$null
if($Shield){
    # The Shield's 256 KiB logcat buffer can rotate before a matrix finishes.
    $logArgs=@('-s',$Serial,'logcat','-b','main',"--pid=$process",'-v','monotonic','GoatProbe:I','GoatFreeze:I','*:S')
    $logProcess=Start-Process -FilePath $adb -WindowStyle Hidden -PassThru -ArgumentList $logArgs -RedirectStandardOutput $logPath -RedirectStandardError "$Out/$Build-logcat-errors.log"
}
try { do {
    Start-Sleep 10
    if($Shield){
        $lines=Get-Content $logPath
        if($logProcess.HasExited -and !($lines -match 'GoatProbe\s*: DONE')){
            throw "Shield log capture stopped. See $Out/$Build-logcat-errors.log"
        }
    } elseif($stressCases.Count){
        # Epoch timestamps are stable when the same entry appears in a later dump.
        $snapshot=Invoke-TV logcat -b main -d --pid=$process -v epoch -v usec GoatProbe:I GoatFreeze:I '*:S'
        foreach($line in $snapshot){
            if($line -match '^\s*\d+\.\d+' -and $seen.Add($line)){$lines.Add($line)}
        }
    } else {
        $lines=Invoke-TV logcat -b main -d --pid=$process -v monotonic GoatProbe:I GoatFreeze:I '*:S'
    }
    if(!$Shield){$lines | Set-Content $logPath -Encoding ASCII}
    if ($lines -match 'GoatProbe\s*: DONE'){break}
    $live=& $adb -s $serial shell pidof $pkg
    if ($live -ne $process) {
        Invoke-TV shell dumpsys activity exit-info $pkg | Select-Object -First 9 | Set-Content "$Out/$Build-exit.log"
        throw "Probe exited before DONE (pid $process). See $Out/$Build-exit.log"
    }
    if ((Get-Date) -gt $deadline){throw 'Probe stopped or timed out'}
} while($true) } finally {
    if($logProcess -and !$logProcess.HasExited){Stop-Process -InputObject $logProcess}
}
if(@($lines -match 'GoatProbe\s*: END ').Count -ne $Cases.Split(',').Length){throw 'Incomplete trace'}
if($alarmCases.Count){
    $alarmResults=@($lines -match 'GoatProbe\s*: ALARM_RESULT ')
    if($alarmResults.Count -ne $alarmCases.Count -or @($alarmResults -match 'pass=True$').Count -ne $alarmCases.Count){
        throw "Platform alarm assertions failed. See $Out/$Build.log"
    }
}
if($caseNames -contains 'recordingQuota'){
    $recordingChecks=@($lines -match 'GoatProbe\s*: RECORDING_QUOTA check=')
    if($recordingChecks.Count -ne 8 -or @($recordingChecks -match 'pass=True$').Count -ne 8){
        throw "Recording quota assertions failed. See $Out/$Build.log"
    }
}
if($caseNames -contains 'multiview'){
    $tiles=@($lines -match 'GoatProbe\s*: MULTIVIEW cycle=')
    if($tiles.Count -ne 5 -or @($tiles -match 'pass=True$').Count -ne 5 -or
        @($lines -match 'GoatProbe\s*: MULTIVIEW_RELEASE resources=\[0, 0, 0\]').Count -ne 1){
        throw "Multiview assertions failed. See $Out/$Build.log"
    }
}
if($stressCases.Count){
    $stress=@($lines -match 'GoatProbe\s*: STRESS cycle=')
    $releases=@($lines -match 'GoatProbe\s*: STRESS_RELEASE resources=\[0, 0, 0\]')
    $expected=0
    foreach($scenario in $stressCases){$expected+=if($scenario -eq 'soak'){$Cycles}else{1}}
    if($stress.Count -ne $expected -or @($stress -match 'pass=True$').Count -ne $expected -or
        $releases.Count -ne $stressCases.Count){throw "Stress assertions failed. See $Out/$Build.log"}
}
Invoke-TV logcat -b main -d --pid=$process -v brief GoatCore:I '*:S' | Where-Object {$_ -match "GoatCore.*(first frame in|audio output type|video 320x180|stop after)"} | Set-Content "$Out/$Build-codecs.log"
Invoke-TV logcat -b main -d --pid=$process -v brief | Select-String 'lib(avcodec|avutil|media3ext)|UnsatisfiedLinkError' | ForEach-Object {
    if($_ -match 'UnsatisfiedLinkError'){'Native link error'} elseif($_ -match 'lib(avcodec|avutil|media3ext)\S*\.so'){$Matches[0]}
} | Set-Content "$Out/$Build-native.log"





