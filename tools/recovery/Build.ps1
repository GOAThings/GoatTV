param([Parameter(Mandatory)][string]$Out)
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot/../..").Path
$base=Join-Path (Split-Path $root) 'goat-baseline'
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"
if ((git -C $root branch --show-current) -ne 'fix/partial-playback-recovery'){throw 'Unexpected branch'}
if (!(Test-Path $base)){git -C $root worktree add --detach $base 199a73ea}
if ((git -C $base rev-parse HEAD) -ne '199a73ea8eba752459228a2f56803ffdb95c4992' -or (git -C $base status --porcelain)){throw 'Need clean detached 199a73ea'}
$work=Join-Path $Out 'work'
New-Item -ItemType Directory $work | Out-Null
function Edit-Source($file,$from,$to){
    $s=[IO.File]::ReadAllText($file)
    if(!$s.Contains($from)){throw "Missing hook in $file"}
    [IO.File]::WriteAllText($file,$s.Replace($from,$to))
}
function Copy-Tree($src){
    foreach($part in 'gradle','app','shared','third_party'){
        robocopy "$src/$part" "$work/$part" /E /XD build .gradle /NFL /NDL /NJH /NJS | Out-Null
        if($LASTEXITCODE -ge 8){throw 'Copy failed'}
    }
    foreach($file in 'gradlew.bat','gradle.properties','build.gradle.kts','settings.gradle.kts'){
        Copy-Item "$src/$file" $work
    }
}
Copy-Tree $base
ffmpeg -v error -nostdin -f lavfi -i testsrc2=size=320x180:rate=25 -f lavfi -i sine=frequency=520:sample_rate=48000 -t 60 -c:v libx264 -preset ultrafast -g 25 -bf 0 -b:v 300k -maxrate 400k -bufsize 400k -c:a aac -b:a 96k -streamid 0:256 -streamid 1:257 -muxrate 752000 -f mpegts "$Out/probe.ts"
if($LASTEXITCODE){throw 'FFmpeg failed'}
ffmpeg -v error -nostdin -i "$Out/probe.ts" -f lavfi -i sine=frequency=740:sample_rate=48000 -t 60 -map 0:v:0 -map 0:a:0 -map 1:a:0 -c copy -c:a:1 aac -b:a:1 64k -metadata:s:a:0 language=por -metadata:s:a:1 language=eng -streamid 0:256 -streamid 1:257 -streamid 2:258 -muxrate 752000 -f mpegts "$Out/probe-dual.ts"
if($LASTEXITCODE){throw 'Dual-audio fixture build failed'}
ffmpeg -v error -nostdin -stream_loop 3 -i "$Out/probe.ts" -t 180 -map 0 -c copy -streamid 0:256 -streamid 1:257 -muxrate 752000 -f mpegts "$Out/probe-view.ts"
if($LASTEXITCODE){throw 'Multiview fixture build failed'}
foreach($label in 'baseline','candidate'){
    if($label -eq 'candidate'){
        # Use a fresh source tree to include untracked files and respect deletions.
        foreach($dir in 'app','shared'){
            Move-Item -LiteralPath "$work/$dir/src" -Destination "$Out/$dir-src" -ErrorAction Stop

        }
        Copy-Tree $root
    }
    $main="$work/app/src/main"
    $debug="$work/app/src/debug"
    $player="$main/java/cc/slokker/itv/ui/player"
    Copy-Item "$Out/probe.ts" "$debug/assets/probe.ts"
    Copy-Item "$Out/probe-dual.ts" "$debug/assets/probe-dual.ts"
    Copy-Item "$Out/probe-view.ts" "$debug/assets/probe-view.ts"
    Copy-Item "$PSScriptRoot/Probe.kt" "$debug/java/Probe.kt"
    if ($label -eq 'candidate') {
        Copy-Item "$PSScriptRoot/RecordingProbe.kt" "$debug/java/RecordingProbe.kt"
        Copy-Item "$PSScriptRoot/AlarmProbe.kt" "$debug/java/AlarmProbe.kt"
        Edit-Source "$debug/java/Probe.kt" 'super.onCreate(state)' 'super.onCreate(state)
        ProbeSource.recordingCase = ::recordingQuotaProbe
        ProbeSource.alarmCase = ::platformRecordingProbe'
        $manager="$main/java/cc/slokker/itv/recording/RecordingManager.kt"
        Edit-Source $manager 'val http = providerHttp(r.userAgent, r.referrer)' 'val http = cc.slokker.itv.ui.player.engine.ProbeSource.forUrl(url)'
        Edit-Source $manager 'RecordingService.update(' 'cc.slokker.itv.ui.player.engine.ProbeSource.recordingService('
        Edit-Source $manager '                tick()' '                if (!cc.slokker.itv.ui.player.engine.ProbeSource.waitForPlatformAlarm) tick()'
        $receiver="$main/java/cc/slokker/itv/recording/RecordingAlarm.kt"
        Edit-Source $receiver '(context.applicationContext as ItvApp).container.recordings.onAlarm()' 'cc.slokker.itv.ui.player.engine.ProbeSource.platformAlarm(context)'
        $service="$main/java/cc/slokker/itv/recording/RecordingService.kt"
        Edit-Source $service '(application as ItvApp).container.recordings' 'cc.slokker.itv.ui.player.engine.ProbeSource.recordingManager(this)'
        Edit-Source $service 'startForeground(NOTIFICATION_ID, notification)' 'startForeground(NOTIFICATION_ID, notification)
                cc.slokker.itv.ui.player.engine.ProbeSource.platformForeground()'
        Edit-Source $service 'startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)' 'startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                cc.slokker.itv.ui.player.engine.ProbeSource.platformForeground()'
    }
    '<manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools"><uses-permission android:name="android.permission.INTERNET" tools:node="remove"/><application><activity android:name="cc.slokker.itv.ui.player.engine.Probe" android:exported="true" android:screenOrientation="landscape" android:theme="@android:style/Theme.Black.NoTitleBar.Fullscreen"/></application></manifest>' | Set-Content "$main/AndroidManifest.xml" -Encoding UTF8
    if ($label -eq 'candidate') {
        Edit-Source "$main/AndroidManifest.xml" '<application>' '<uses-permission android:name="android.permission.FOREGROUND_SERVICE"/><uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE"/><uses-permission android:name="android.permission.WAKE_LOCK"/><uses-permission android:name="android.permission.ACCESS_WIFI_STATE"/><uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM"/><application><service android:name="cc.slokker.itv.recording.RecordingService" android:exported="false" android:foregroundServiceType="specialUse"><property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="Offline recording probe"/></service><receiver android:name="cc.slokker.itv.recording.RecordingAlarmReceiver" android:exported="false"/>'
    }
    '<manifest/>' | Set-Content "$debug/AndroidManifest.xml" -Encoding UTF8
    Edit-Source "$work/app/build.gradle.kts" 'applicationIdSuffix = ".debug"' 'applicationIdSuffix = ".debug.recovery"'
    Edit-Source "$player/goatcore/GoatCorePlayer.kt" '@Volatile private var audioTrack:' 'fun probeHead() = audioTrack?.playbackHeadPosition ?: 0
    fun probeAudioOutput() = audioTrack
    fun probeVolume() = volume
    @Volatile private var audioTrack:'
    # Simulate slow first decoder startup without changing stream timestamps.
    Edit-Source "$player/goatcore/GoatCorePlayer.kt" 'if (!session(unit, f, first)) return' 'if (first && cc.slokker.itv.ui.player.engine.ProbeSource.delayAudio) {
                    Log.i("GoatProbe", "DELAY_AUDIO 1500")
                    Thread.sleep(1500)
                }
                if (!session(unit, f, first)) return'
    Edit-Source "$player/goatcore/GoatCorePlayer.kt" 'private fun startAudioAt(ptsUs: Long): Boolean {' 'private var probeLate = 0
    private fun startAudioAt(ptsUs: Long): Boolean {
        val clock = nowPtsUs()
        if (clock != Long.MIN_VALUE && clock - ptsUs > 40000 && probeLate++ % 50 == 0)
            Log.i("GoatProbe", "LATE_AUDIO count=$probeLate lagUs=" + (clock - ptsUs) + " queue=" + audioQueue.size)'
    # Diagnostic only. Keep the normal video case on the real AudioTrack clock.
    Edit-Source "$player/goatcore/GoatCorePlayer.kt" 'private fun clockNow(ptsUs: Long): Long {' 'private var probeClock = false
    private fun clockNow(ptsUs: Long): Long {
        if (!probeClock && cc.slokker.itv.ui.player.engine.ProbeSource.wallClock) {
            startWallClock(ptsUs - videoOffsetUs())
            probeClock = true
            Log.i("GoatProbe", "WALL_CLOCK")
        }'
    Edit-Source "$player/goatcore/GoatCorePlayer.kt" 'if (track != null && base != Long.MIN_VALUE) return audioClock.now' 'if (!probeClock && track != null && base != Long.MIN_VALUE) return audioClock.now'
    $probe='cc.slokker.itv.ui.player.engine.ProbeSource'
    $coreFile="$player/goatcore/GoatCorePlayer.kt"
    Edit-Source $coreFile 'decoderFor(m, softwareVideo) }.getOrNull()' "decoderFor(m, softwareVideo).also { $probe.videoDecoders.add(it) } }.getOrNull()"
    Edit-Source $coreFile 'decoderFor(mime, softwareVideo).also { zap(' "decoderFor(mime, softwareVideo).also { $probe.videoDecoders.add(it); zap("
    Edit-Source $coreFile 'codec?.let { runCatching { it.release() } }' "codec?.let { runCatching { it.release(); $probe.videoDecoders.remove(it) } }"
    Edit-Source $coreFile 'codec?.release()' "codec?.let { it.release(); $probe.videoDecoders.remove(it) }"
    Edit-Source $coreFile 'routeLatency.watch(t)' "$probe.audioTracks.add(t); routeLatency.watch(t)"
    Edit-Source $coreFile 'track?.release()' "track?.let { it.release(); $probe.audioTracks.remove(it) }"
    Edit-Source $coreFile 'runCatching { t.release() }' "runCatching { t.release(); $probe.audioTracks.remove(t) }"
    Edit-Source "$player/GoatCoreMediaPlayer.kt" 'private var core: GoatCorePlayer?' 'fun probeHead() = core?.probeHead() ?: 0
    fun probeAudioPid() = core?.selectedAudio ?: -1
    fun probeAudioOutput() = core?.probeAudioOutput()
    fun probeVolume() = core?.probeVolume()
    private var core: GoatCorePlayer?'
    Edit-Source "$player/engine/ChannelPlayback.kt" 'private fun onStall(req: PlaybackRequest) {' 'private fun onStall(req: PlaybackRequest) {
        Log.i("GoatProbe", "STALL " + now())'
    $engine="$player/engine/PlayerEngine.kt"
    $source=[IO.File]::ReadAllText($engine)
    $i=$source.IndexOf('player.loadStream(')
    $j=$source.IndexOf('player.prepare()', $i)
    Edit-Source $engine $source.Substring($i,$j-$i) '(player as GoatCoreMediaPlayer).setStream(candidate.url, ProbeSource.forUrl(candidate.url), false)
        '
    Push-Location $work
    try {
        & .\gradlew.bat --offline :app:assembleDebug *> "$Out/$label-build.log"
        if($LASTEXITCODE){throw "See $Out/$label-build.log"}
        Copy-Item app/build/outputs/apk/debug/app-debug.apk "$Out/$label.apk"
        Get-FileHash "$Out/$label.apk","$work/shared/src/commonMain/kotlin/cc/slokker/itv/playback/FreezeWatch.kt" | Format-List | Out-File "$Out/$label.sha256"
    } finally {Pop-Location}
}
