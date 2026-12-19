package cc.slokker.itv.ui.player.engine

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock.elapsedRealtime as now
import android.util.Log
import android.view.SurfaceView
import android.widget.LinearLayout
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.datasource.*
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.StreamCandidate
import cc.slokker.itv.data.StreamFormat
import cc.slokker.itv.data.recording.RecordingInfo
import cc.slokker.itv.recording.RecordingManager
import cc.slokker.itv.recording.RecordingService
import cc.slokker.itv.ui.player.GoatCoreMediaPlayer
import cc.slokker.itv.ui.player.setAudible
import kotlinx.coroutines.*

private object Host : PlaybackHost {
    var exerciseBackup = false
    override suspend fun backupsFor(request: PlaybackRequest): List<BackupStream> {
        if (!exerciseBackup) return emptyList()
        Log.i("GoatProbe", "BACKUP_LOOKUP")
        val backup = PlaybackRequest(Channel(2,"reserve",2,"reserve",null,"local"), null, 0L,
            listOf(StreamCandidate("fixture:///reserve.ts", StreamFormat.TS)))
        return listOf(BackupStream(backup, "local", "reserve"))
    }
    override fun onMainPlaying(request: PlaybackRequest) { Log.i("GoatProbe", "MAIN_OK ${now()}") }
    override fun onBackupPlaying(origin: BackupOrigin) { Log.i("GoatProbe", "BACKUP_OK ${origin.backupName}") }
    override val prefs = Prefs()
    override val streamsDisabled = false
    override val appLanguage = null
    override fun onFormatWorked(format: String) {}
    override fun exitCatchup() {}
    override fun seekCatchup(positionMs: Long) {}
    override suspend fun explain(error: PlaybackException, request: PlaybackRequest, format: String?) = null
    override fun programmeStartAt(channel: Channel, wallMs: Long) = null
}

// CBR 752000 bits/s = 500 TS packets/s. Keep the PMT and replace
// unwanted packets with null packets so the declared tracks never change.
internal class Feed(val data: ByteArray, val mode: String, private val owner: String = "fixture") : BaseDataSource(false) {
    var pos = 0
    var start = 0L
    @Volatile var stopped = false
    override fun getUri(): Uri = Uri.parse("fixture:///live.ts")
    override fun open(spec: DataSpec): Long {
        start = now()
        if (owner != "fixture") ProbeSource.openFeeds[this] = owner
        return -1L
    }
    override fun close() {
        stopped = true
        ProbeSource.openFeeds.remove(this)
    }
    override fun read(dst: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val ms = pos / 94
        val junk = mode.startsWith("junk")
        val gap = if (mode == "clean" || mode == "relapse") 0 else if (junk) 10000 else 12000
        val due = start + ms + if (ms >= 14000) gap else 0
        while (!stopped && now() < due) Thread.sleep((due - now()).coerceIn(1, 25))
        if (stopped || pos >= data.size) return -1
        if (pos == 14000 * 94 && gap > 0) {
            if (mode == "videoClock") ProbeSource.wallClock = true
            Log.i("GoatProbe", "RETURN $mode ${now()}")
        }
        val n = minOf(length, 188 - pos % 188)
        val packet = pos - pos % 188
        val pid = ((data[packet+1].toInt() and 31) shl 8) or (data[packet+2].toInt() and 255)
        if (mode == "relapse" && ms >= 1500 && pid == 256 ||
            junk && ms >= 11500 && (ms < 14000 || mode == "junkBad" || ms < 14500) ||
            ms >= 14000 && (pid == 256 && (mode == "audio" || mode == "late" && ms < 17000) ||
                            pid == 257 && (mode == "video" || mode == "videoClock" || mode == "audioReturn" && ms < 17000))) {
            data[packet+1] = 31
            data[packet+2] = -1
        }
        data.copyInto(dst, offset, pos, pos+n)
        pos += n
        return n
    }
}

class Probe : Activity() {
    private val scope = MainScope()
    private var current: ChannelPlayback? = null
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        cc.slokker.itv.ui.i18n.I18n.s = cc.slokker.itv.ui.i18n.Strings.of(this)
        window.addFlags(128)
        val surface = SurfaceView(this)
        setContentView(surface)
        scope.launch {
            while (!surface.holder.surface.isValid) delay(50)
            val data = withContext(Dispatchers.IO) { assets.open("probe.ts").use { it.readBytes() } }
            for (mode in intent.getStringExtra("cases")!!.split(",")) {
                if (mode == "alarmFree" || mode == "alarmFull") {
                    ProbeSource.alarmCase(this@Probe, data, mode)
                    continue
                }
                if (mode == "recordingQuota") {
                    ProbeSource.recordingCase(this@Probe, data)
                    continue
                }
                if (mode == "multiview") {
                    val fixture = withContext(Dispatchers.IO) { assets.open("probe-view.ts").use { it.readBytes() } }
                    multiview(fixture)
                    continue
                }
                if (mode == "zap" || mode == "soak") {
                    val fixture = if (mode == "soak") withContext(Dispatchers.IO) {
                        assets.open("probe-dual.ts").use { it.readBytes() }
                    } else data
                    stress(surface, fixture, mode)
                    continue
                }
                val core = GoatCoreMediaPlayer(false)
                core.setVideoSurfaceView(surface)
                val playback = ChannelPlayback(PlaybackPolicy.TV, this, Host, wait = { ms ->
                    delay(if (mode.endsWith("Isolated") && ms == 12000L) 40000L else ms)
                })
                current = playback
                val engine = PlayerEngine(core, playback, null, null)
                var opens = 0
                Host.exerciseBackup = mode == "failover"
                val begin = now()
                Log.i("GoatProbe", "BEGIN $mode $begin")
                ProbeSource.factory = DataSource.Factory {
                    opens++
                    val which = when {
                        mode == "failover" && opens == 1 -> "audio"
                        mode == "failover" && opens == 2 -> "relapse"
                        opens == 1 -> mode.removeSuffix("Isolated")
                        else -> "clean"
                    }
                    ProbeSource.wallClock = false
                    ProbeSource.delayAudio = which == "coldAudio"
                    Log.i("GoatProbe", "OPEN $opens ${now()}")
                    Feed(data.copyOf(), which)
                }
                playback.attach(engine)
                playback.tune(PlaybackRequest(Channel(1,"local",1,"local",null,"local"), null, 0L,
                    listOf(StreamCandidate("fixture:///live.ts", StreamFormat.TS))))
                var lastV = 0L
                var lastA = 0
                var vAt = 0L
                var aAt = 0L
                var stable = 0L
                var previous = 0
                // Under load the queued media may outlast the outage. Leave room
                // for a late reopen and ten seconds of actual output after it.
                while (now() - begin < 75_000) {
                    delay(200)
                    val t = now()
                    val s = core.freezeSample() ?: continue
                    val head = core.probeHead()
                    val v = s.videoFrames
                    Log.i("GoatProbe", "S $t $opens $v $head ${s.bytes} ${s.samples} ${core.playbackState}")
                    if (opens != previous) {
                        lastA = 0
                        lastV = 0
                        vAt = 0
                        aAt = 0
                        stable = 0
                        previous = opens
                    }
                    if (head > lastA) aAt = t
                    if (v > lastV) vAt = t
                    lastA = head
                    lastV = v
                    if (t - minOf(aAt,vAt) > 750) stable = 0
                    else if (stable == 0L) stable = t
                    if (t - begin > 26000 && stable > 0 && t - stable >= 10500 &&
                        (opens > 1 || t - begin >= 38000)) break
                }
                playback.release()
                current = null
                Log.i("GoatProbe", "END $mode")
                delay(500)
            }
            Log.i("GoatProbe", "DONE")
            finish()
        }
    }

    private suspend fun multiview(data: ByteArray) = coroutineScope {
        val primarySurface = SurfaceView(this@Probe)
        val extraSurface = SurfaceView(this@Probe)
        setContentView(LinearLayout(this@Probe).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(primarySurface, LinearLayout.LayoutParams(0, -1, 1f))
            addView(extraSurface, LinearLayout.LayoutParams(0, -1, 1f))
        })
        withTimeout(10_000) {
            while (!primarySurface.holder.surface.isValid || !extraSurface.holder.surface.isValid) delay(50)
        }
        val primary = GoatCoreMediaPlayer(false)
        primary.setVideoSurfaceView(primarySurface)
        val playback = ChannelPlayback(PlaybackPolicy.TV, this, Host)
        playback.attach(PlayerEngine(primary, playback, null, null))
        val secondary = ChannelPlayback(PlaybackPolicy.SECOND, this, Host)
        ProbeSource.sourceFor = { url -> DataSource.Factory { Feed(data, "clean", url.substringAfterLast('/')) } }
        fun request(key: String) = PlaybackRequest(Channel(1,key,1,key,null,"local"), null, 0L,
            listOf(StreamCandidate("fixture:///$key", StreamFormat.TS)))
        suspend fun renders(core: GoatCoreMediaPlayer, audio: Boolean = true, timeoutMs: Long = 12_000): Boolean {
            val frames = core.freezeSample()?.videoFrames ?: 0
            val head = core.probeHead()
            return withTimeoutOrNull(timeoutMs) {
                while ((core.freezeSample()?.videoFrames ?: 0) <= frames || (audio && core.probeHead() <= head)) delay(100)
                true
            } ?: false
        }
        Log.i("GoatProbe", "BEGIN multiview ${now()}")
        try {
            playback.tune(request("main"))
            val warmed = renders(primary, timeoutMs = 25_000)
            Log.i("GoatProbe", "MULTIVIEW_WARM main=$warmed")
            val primaryFeed = ProbeSource.openFeeds.keys.singleOrNull()
            repeat(5) { cycle ->
                val extra = GoatCoreMediaPlayer(false)
                extra.setVideoSurfaceView(extraSurface)
                val engine = PlayerEngine(extra, secondary, null, null)
                val opened: Boolean
                val focused: Boolean
                try {
                    secondary.attach(engine)
                    setAudible(extra, false)
                    secondary.tune(request("extra-$cycle"))
                    val extraVideo = renders(extra, audio = false)
                    val mainOutput = renders(primary)
                    val pairResources = ProbeSource.resources()
                    val mainVolume = primary.probeVolume()
                    val extraVolume = extra.probeVolume()
                    // A janela sem foco pode tocar sem som, com ou sem um AudioTrack.
                    opened = extraVideo && mainOutput && pairResources.take(2) == listOf(2, 2) &&
                        pairResources[2] in 1..2 && mainVolume == 1f && extraVolume == 0f
                    Log.i("GoatProbe", "MULTIVIEW_PAIR cycle=$cycle extraVideo=$extraVideo mainOutput=$mainOutput " +
                        "resources=$pairResources mainVolume=$mainVolume extraVolume=$extraVolume")
                    setAudible(primary, false)
                    setAudible(extra, true)
                    focused = renders(extra) && primary.probeVolume() == 0f && extra.probeVolume() == 1f
                } finally {
                    setAudible(primary, true)
                    secondary.detach(engine)
                }
                val cleaned = withTimeoutOrNull(8_000) {
                    while (ProbeSource.resources() != listOf(1, 1, 1)) delay(100)
                    true
                } ?: false
                val continuous = renders(primary) && primaryFeed != null &&
                    ProbeSource.openFeeds.keys.singleOrNull() === primaryFeed && primary.probeVolume() == 1f
                Log.i("GoatProbe", "MULTIVIEW cycle=$cycle opened=$opened focused=$focused cleaned=$cleaned " +
                    "main=$continuous pssKb=${android.os.Debug.getPss()} pass=${warmed && opened && focused && cleaned && continuous}")
            }
        } finally {
            secondary.release()
            playback.release()
            ProbeSource.sourceFor = null
        }
        withTimeoutOrNull(8_000) { while (ProbeSource.resources().any { it != 0 }) delay(100) }
        Log.i("GoatProbe", "MULTIVIEW_RELEASE resources=${ProbeSource.resources()}")
        Log.i("GoatProbe", "END multiview")
    }

    private suspend fun stress(surface: SurfaceView, data: ByteArray, mode: String) = coroutineScope {
        val core = GoatCoreMediaPlayer(false)
        core.setVideoSurfaceView(surface)
        val playback = ChannelPlayback(PlaybackPolicy.TV, this, Host)
        current = playback
        playback.attach(PlayerEngine(core, playback, null, null))
        Host.exerciseBackup = false
        ProbeSource.wallClock = false
        ProbeSource.delayAudio = false
        val cycles = if (mode == "zap") 1 else intent.getIntExtra("cycles", 12).coerceAtLeast(1)
        val opened = java.util.concurrent.ConcurrentLinkedQueue<String>()
        ProbeSource.sourceFor = { url ->
            DataSource.Factory {
                val key = url.substringAfterLast('/')
                val first = key.endsWith("-50") && !opened.contains(key)
                opened.add(key)
                val feedMode = if (mode == "soak" && first) "audio" else "clean"
                Feed(if (feedMode == "audio") data.copyOf() else data, feedMode, key)
            }
        }
        fun request(key: String) = PlaybackRequest(Channel(1,key,1,key,null,"local"), null, 0L,
            listOf(StreamCandidate("fixture:///$key", StreamFormat.TS)))
        fun resources() = ProbeSource.resources()
        suspend fun outputs(ms: Long): Boolean {
            val until = now() + ms
            var frames = 0L
            var head = 0
            var stable = 0L
            while (now() < until) {
                delay(200)
                val v = core.freezeSample()?.videoFrames ?: 0L
                val a = core.probeHead()
                val t = now()
                if (v > frames && a > head && resources() == listOf(1, 1, 1)) {
                    if (stable == 0L) stable = t
                    if (t - stable >= 2_000) return true
                } else stable = 0L
                frames = v
                head = a
            }
            return false
        }
        suspend fun switchAudio(): Boolean {
            val currentPid = core.probeAudioPid()
            val previousOutput = core.probeAudioOutput() ?: return false
            val group = core.currentTracks.groups.firstOrNull {
                it.type == C.TRACK_TYPE_AUDIO && it.length == 1 && it.getTrackFormat(0).id != "goatcore:$currentPid"
            } ?: return false
            val pid = group.getTrackFormat(0).id?.substringAfter(':')?.toIntOrNull() ?: return false
            core.trackSelectionParameters = core.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0)).build()
            val selected = withTimeoutOrNull(5_000) {
                while (true) {
                    val output = core.probeAudioOutput()
                    if (core.probeAudioPid() == pid && output != null && output !== previousOutput) break
                    delay(100)
                }
                true
            } ?: false
            val played = selected && outputs(10_000)
            Log.i("GoatProbe", "AUDIO_SWITCH from=$currentPid to=$pid pass=$played")
            return played
        }
        Log.i("GoatProbe", "BEGIN $mode ${now()}")
        try {
            repeat(cycles) { cycle ->
                val prefix = "c$cycle"
                val final = "$prefix-50"
                playback.tune(request("$prefix-0"))
                val warm = outputs(15_000)
                var tune: Job? = null
                repeat(50) { i ->
                    tune?.cancelAndJoin()
                    val channel = "$prefix-${i + 1}"
                    tune = launch(start = CoroutineStart.UNDISPATCHED) { playback.tune(request(channel)) }
                    delay(30)
                }
                tune?.join()
                val playing = outputs(18_000)
                val openedKeys = opened.filter { it.startsWith("$prefix-") }
                // Auto opens the first zap immediately if the previous zap was
                // outside the pacing window.
                val expected = listOf("$prefix-0", final)
                val firstZap = listOf("$prefix-0", "$prefix-1", final)
                val correct = ProbeSource.openFeeds.values.toList() == listOf(final) &&
                    (openedKeys == expected || openedKeys == firstZap)
                var switched = true
                var resumed = true
                if (mode == "soak") {
                    switched = switchAudio()
                    core.pause()
                    delay(1500)
                    core.play()
                    resumed = outputs(12_000)
                    // Let the injected outage and one retry finish before checking output.
                    delay(35_000)
                    resumed = resumed && outputs(20_000) &&
                        opened.count { it == final } == 2 && ProbeSource.openFeeds.values.toList() == listOf(final)
                }
                Log.i("GoatProbe", "STRESS cycle=$cycle switches=50 pssKb=${android.os.Debug.getPss()} " +
                    "opened=${openedKeys.joinToString(",")} resources=${resources()} " +
                    "warm=$warm playing=$playing owner=$correct switched=$switched resumed=$resumed " +
                    "pass=${warm && playing && correct && switched && resumed}")
                opened.clear()
            }
        } finally {
            playback.release()
            current = null
            ProbeSource.sourceFor = null
        }
        withTimeoutOrNull(10_000) { while (resources().any { it != 0 }) delay(100) }
        Log.i("GoatProbe", "STRESS_RELEASE resources=${resources()}")
        Log.i("GoatProbe", "END $mode")
    }
    override fun onStop() {
        super.onStop()
        ProbeSource.activityStopped = true
    }

    override fun onDestroy() {
        current?.release()
        scope.cancel()
        super.onDestroy()
    }
}

internal object ProbeSource {
    var recordingCase: suspend (Activity, ByteArray) -> Unit = { _, _ -> error("Recording probe requires the candidate APK") }
    var alarmCase: suspend (Activity, ByteArray, String) -> Unit = { _, _, _ -> error("Alarm probe requires the candidate APK") }
    var usePlatformService = false
    var waitForPlatformAlarm = false
    var activityStopped = false
    var alarmReceived = 0
    var receivedInBackground = false
    var receivedWithScreenOff = false
    var foregroundStarts = 0
    var backgroundManager: RecordingManager? = null
    fun recordingManager(context: Context) = backgroundManager ?: RecordingManager(context).also { backgroundManager = it }
    fun recordingService(context: Context, recordings: List<RecordingInfo>) {
        if (usePlatformService) RecordingService.update(context, recordings)
    }
    fun platformAlarm(context: Context) {
        alarmReceived++
        receivedInBackground = activityStopped
        receivedWithScreenOff = !context.getSystemService(android.os.PowerManager::class.java).isInteractive
        Log.i("GoatProbe", "ALARM_DELIVERED background=$receivedInBackground screenOff=$receivedWithScreenOff")
        recordingManager(context).onAlarm()
        waitForPlatformAlarm = false
    }
    fun platformForeground() {
        foregroundStarts++
        Log.i("GoatProbe", "RECORDING_FOREGROUND")
    }
    lateinit var factory: DataSource.Factory
    var sourceFor: ((String) -> DataSource.Factory)? = null
    fun forUrl(url: String) = sourceFor?.invoke(url) ?: factory
    val openFeeds = java.util.concurrent.ConcurrentHashMap<Any, String>()
    val videoDecoders = java.util.concurrent.ConcurrentHashMap.newKeySet<Any>()
    val audioTracks = java.util.concurrent.ConcurrentHashMap.newKeySet<Any>()
    fun resources() = listOf(openFeeds.size, videoDecoders.size, audioTracks.size)
    @Volatile var wallClock = false
    @Volatile var delayAudio = false
}


