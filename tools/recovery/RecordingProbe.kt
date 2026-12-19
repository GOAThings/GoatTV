package cc.slokker.itv.ui.player.engine

import android.app.Activity
import android.os.SystemClock
import android.util.Log
import androidx.media3.datasource.DataSource
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistType
import cc.slokker.itv.data.ProviderConnection
import cc.slokker.itv.data.StreamCandidate
import cc.slokker.itv.data.StreamFormat
import cc.slokker.itv.data.hasProviderRoom
import cc.slokker.itv.data.recording.RecordingPlan
import cc.slokker.itv.data.recording.ScheduledRecording
import cc.slokker.itv.recording.RecordingManager
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun recordingQuotaProbe(activity: Activity, data: ByteArray) = coroutineScope {
    val manager = RecordingManager(activity)
    val target = Playlist("recording", PlaylistType.XTREAM, "Fixture", "http://example.invalid", "test")
    val extra = ProviderConnection(target.copy(id = "extra"), 1)
    val switches = mutableListOf<String>()
    val skips = mutableListOf<Pair<String, String>>()
    val switchCollector = launch(start = CoroutineStart.UNDISPATCHED) { manager.switchTo.collect { switches += it.id } }
    val eventCollector = launch(start = CoroutineStart.UNDISPATCHED) {
        manager.events.collect { if (it is RecordingManager.Event.Skipped) skips += it.recording.id to it.reason }
    }
    var occupied = true
    manager.canOpenScheduledSource = { _, _ -> target.hasProviderRoom(1, if (occupied) listOf(extra) else emptyList()) }
    ProbeSource.sourceFor = { url -> DataSource.Factory { Feed(data, "clean", url) } }
    val prefix = "recording-probe-${SystemClock.elapsedRealtime()}"
    fun plan(suffix: String, channel: String, from: Long, to: Long) =
        ScheduledRecording("$prefix-$suffix", target.id, channel, channel, null, suffix, from, to,
            listOf(StreamCandidate("fixture:///$channel.ts", StreamFormat.TS)), "")
    suspend fun await(condition: () -> Boolean): Boolean = withTimeoutOrNull(12_000) {
        while (!condition()) delay(100)
        true
    } ?: false
    fun check(name: String, passed: Boolean) {
        Log.i("GoatProbe", "RECORDING_QUOTA check=$name pass=$passed")
    }

    Log.i("GoatProbe", "BEGIN recordingQuota ${SystemClock.elapsedRealtime()}")
    try {
        manager.setPadding(0, 0)
        val now = System.currentTimeMillis()
        val main = RecordingPlan.Watching("main", "live")
        manager.watching = main
        val expires = plan("expires", "missed", now - 1_000, now + 3_000)
        manager.schedule(expires)
        delay(200)
        check("full-keeps-main", manager.watching == main && switches.isEmpty() && ProbeSource.openFeeds.isEmpty())
        manager.tick(now + 3_001)
        check("expiry-reports-limit", await { (expires.id to RecordingPlan.SKIP_CONNECTION_LIMIT) in skips })

        val first = plan("first", "programme", now - 2_000, now + 55_000)
        manager.schedule(first)
        delay(200)
        check("blocked-before-switch", switches.isEmpty() && manager.active.value.isEmpty())
        occupied = false
        manager.tick()
        check("retry-switches-once", await { switches == listOf(first.id) })

        // Mirror the UI applying the switch, then hold the new source at quota.
        manager.watching = RecordingPlan.Watching(target.id, first.channelKey)
        occupied = true
        manager.tick(System.currentTimeMillis() + 6_000)
        check("full-blocks-open", manager.active.value.isEmpty() && ProbeSource.openFeeds.isEmpty())
        occupied = false
        manager.tick(System.currentTimeMillis() + 6_000)
        check("retry-writes-recording", await {
            ProbeSource.openFeeds.size == 1 && manager.active.value.singleOrNull()?.let {
                manager.files.videoFile(it.info.id).length() > 0
            } == true
        })

        occupied = true
        val second = plan("second", first.channelKey, now - 1_000, now + 55_000)
        manager.schedule(second)
        check("shared-ring-at-limit", await {
            ProbeSource.openFeeds.size == 1 && manager.active.value.size == 2 &&
                manager.active.value.all { manager.files.videoFile(it.info.id).length() > 0 }
        })
    } finally {
        manager.canOpenScheduledSource = null
        manager.schedule.value.recordings.filter { it.id.startsWith(prefix) }.forEach { manager.cancel(it.id) }
        manager.stopAll()
        switchCollector.cancel()
        eventCollector.cancel()
    }
    check("released", await { manager.active.value.isEmpty() && ProbeSource.openFeeds.isEmpty() })
    ProbeSource.sourceFor = null
    Log.i("GoatProbe", "END recordingQuota")
}
