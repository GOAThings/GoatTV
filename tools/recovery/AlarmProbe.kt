package cc.slokker.itv.ui.player.engine

import android.app.Activity
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.media3.datasource.DataSource
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistType
import cc.slokker.itv.data.ProviderConnection
import cc.slokker.itv.data.StreamCandidate
import cc.slokker.itv.data.StreamFormat
import cc.slokker.itv.data.hasProviderRoom
import cc.slokker.itv.data.recording.RecordingPlan
import cc.slokker.itv.data.recording.RecordingState
import cc.slokker.itv.data.recording.ScheduledRecording
import cc.slokker.itv.recording.RecordingManager
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.*

internal suspend fun platformRecordingProbe(activity: Activity, data: ByteArray, mode: String) = coroutineScope {
    val full = mode == "alarmFull"
    val manager = ProbeSource.recordingManager(activity)
    val target = Playlist("alarm-fixture", PlaylistType.XTREAM, "Fixture", "http://example.invalid", "test")
    val occupied = if (full) listOf(ProviderConnection(target, 1)) else emptyList()
    val opened = java.util.concurrent.atomic.AtomicInteger()
    ProbeSource.sourceFor = { url -> DataSource.Factory {
        opened.incrementAndGet()
        Feed(data, "clean", url)
    } }
    manager.canOpenScheduledSource = { _, _ -> target.hasProviderRoom(1, occupied) }
    manager.setPadding(0, 0)
    ProbeSource.usePlatformService = true
    ProbeSource.waitForPlatformAlarm = true
    ProbeSource.activityStopped = false
    ProbeSource.alarmReceived = 0
    ProbeSource.receivedInBackground = false
    ProbeSource.receivedWithScreenOff = false
    ProbeSource.foregroundStarts = 0
    val start = System.currentTimeMillis() + 12_000
    val recording = ScheduledRecording("alarm-$start", target.id, "sample", "Fixture", null, mode,
        start, start + 10_000, listOf(StreamCandidate("fixture:///alarm.ts", StreamFormat.TS)), "")
    var finished: RecordingManager.Event.Finished? = null
    var skipped: RecordingManager.Event.Skipped? = null
    val collector = launch(start = CoroutineStart.UNDISPATCHED) {
        manager.events.collect {
            when (it) {
                is RecordingManager.Event.Finished -> if (it.info.scheduledId == recording.id) finished = it
                is RecordingManager.Event.Skipped -> if (it.recording.id == recording.id) skipped = it
                else -> Unit
            }
        }
    }
    Log.i("GoatProbe", "BEGIN $mode ${SystemClock.elapsedRealtime()}")
    try {
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        manager.schedule(recording)
        val moved = activity.moveTaskToBack(true)
        Log.i("GoatProbe", "ALARM_ARMED mode=$mode at=$start moved=$moved")
        withTimeoutOrNull(65_000) {
            while (finished == null && skipped == null) delay(100)
        }
        val file = finished?.info?.let { manager.files.videoFile(it.id) }
        val playable = if (file == null) false else withContext(Dispatchers.IO) { hasAudioAndVideoSamples(file) }
        val done = finished?.info?.state == RecordingState.DONE
        val duration = finished?.info?.let { it.fileEndMs - it.fileStartMs } ?: 0L
        val foreground = ProbeSource.foregroundStarts > 0
        val limit = skipped?.reason == RecordingPlan.SKIP_CONNECTION_LIMIT
        val alarm = moved && ProbeSource.alarmReceived > 0 && ProbeSource.receivedInBackground &&
            (!activity.intent.getBooleanExtra("expectScreenOff", false) || ProbeSource.receivedWithScreenOff)
        val outcome = if (full) limit && !foreground && opened.get() == 0
            else done && foreground && playable && opened.get() == 1 && duration >= 9_000
        Log.i("GoatProbe", "ALARM_RESULT mode=$mode alarm=$alarm foreground=$foreground opened=${opened.get()} " +
            "done=$done playable=$playable durationMs=$duration bytes=${file?.length() ?: 0} limit=$limit pass=${alarm && outcome}")
    } finally {
        manager.cancel(recording.id)
        manager.stopAll()
        manager.canOpenScheduledSource = null
        ProbeSource.waitForPlatformAlarm = false
        ProbeSource.sourceFor = null
        collector.cancel()
    }
    Log.i("GoatProbe", "END $mode")
}

private fun hasAudioAndVideoSamples(file: File): Boolean {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(file.absolutePath)
        val tracks = (0 until extractor.trackCount).associateWith {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().substringBefore('/')
        }.filterValues { it == "audio" || it == "video" }
        tracks.keys.forEach(extractor::selectTrack)
        val found = mutableSetOf<String>()
        val sample = ByteBuffer.allocate(256 * 1024)
        repeat(256) {
            val index = extractor.sampleTrackIndex
            if (index < 0) return false
            sample.clear()
            val kind = tracks[index]
            if (kind != null && extractor.readSampleData(sample, 0) > 0) found += kind
            if (found.size == 2) return true
            if (!extractor.advance()) return false
        }
        false
    } catch (_: Exception) {
        false
    } finally {
        extractor.release()
    }
}
