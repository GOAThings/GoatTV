$ErrorActionPreference='Stop'
$Out=Join-Path $env:TEMP ("goat-recovery-"+(Get-Date -Format yyyyMMdd-HHmmss))
"Results: $Out"
$sdk="$env:LOCALAPPDATA\Android\Sdk"
$adb="$sdk/platform-tools/adb.exe"
$serial='emulator-5554'
$avd='Television_1080p_API_36'
if(!((Get-NetTCPConnection -State Listen -LocalPort 5554 -ErrorAction SilentlyContinue))){
    Start-Process -WindowStyle Hidden "$sdk/emulator/emulator.exe" -ArgumentList "-avd $avd -port 5554 -no-snapshot -no-window -no-boot-anim -read-only" -RedirectStandardOutput "$Out-emulator.log" -RedirectStandardError "$Out-emulator.err"
}
$deadline=(Get-Date).AddMinutes(4)
do {
    Start-Sleep 3
    if((Get-Date) -gt $deadline){throw 'TV emulator boot timeout'}
    $name=& $adb -s $serial emu avd name 2>$null
} until ($name -contains $avd -and (& $adb -s $serial shell getprop sys.boot_completed) -eq '1')
& "$PSScriptRoot/Build.ps1" -Out $Out
foreach($build in 'baseline','candidate'){
    & "$PSScriptRoot/Run.ps1" -Out $Out -Build $build
}
& "$PSScriptRoot/Isolate.ps1" -Out $Out
$failed=@()
foreach($path in $Out,"$Out/isolated"){
    try { & "$PSScriptRoot/Report.ps1" -Out $path }
    catch { $failed+=$_.Exception.Message }
}
if($failed){throw ($failed -join ", ")}


