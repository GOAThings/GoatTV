@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package cc.slokker.itv.lab

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.SurfaceView
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.StreamCandidate
import cc.slokker.itv.data.StreamDrm
import cc.slokker.itv.data.StreamFormat
import cc.slokker.itv.ui.player.GoatCoreMediaPlayer
import cc.slokker.itv.ui.player.engine.StreamGate
import cc.slokker.itv.ui.player.engine.buildPlayer
import cc.slokker.itv.ui.player.engine.loadStream

/**
 * Só no debug: abre endereços como o leitor os abre (o mesmo player e o mesmo loadStream) e regista o que se viu de cada um.
 * `adb shell am start -n cc.slokker.itv.debug/cc.slokker.itv.lab.StreamLabActivity --es urls "http://…,rtsp://…" --el dwell 8000`.
 * "dash:", "hls:" ou "ts:" antes do endereço diz o formato; `--es license` é o servidor das licenças do Widevine;
 * `--el switch 4000` muda para a segunda faixa de som ao fim desse tempo; `--ez text true` liga as primeiras legendas;
 * `--el start` é onde começar (ms).
 */
class StreamLabActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var surface: SurfaceView
    private lateinit var urls: List<String>
    private var index = 0
    private var player: Player? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        surface = SurfaceView(this).also(::setContentView)
        urls = intent.getStringExtra("urls").orEmpty().split(',').filter { it.isNotBlank() }
        main.postDelayed(::next, 500)
    }

    private fun next() {
        player?.release()
        val spec = urls.getOrNull(index++) ?: return Log.i(TAG, "DONE").let { }
        val format = when (spec.substringBefore(':')) {
            "dash" -> StreamFormat.DASH
            "hls" -> StreamFormat.HLS
            else -> StreamFormat.TS
        }
        val url = spec.removePrefix("dash:").removePrefix("hls:").removePrefix("ts:")
        val license = intent.getStringExtra("license")
        val channel = Channel(uid = 1, key = "lab", num = 1, name = "Lab", logo = null, categoryId = "", url = url, drm = license?.let { StreamDrm(StreamDrm.WIDEVINE, licenseUrl = it) })
        val p = buildPlayer(this, Prefs(engine = Prefs.Engine.GOATCORE))
        player = p
        p.volume = 0f
        p.setVideoSurfaceView(surface)
        val openedAt = System.currentTimeMillis()
        var error: PlaybackException? = null
        var cues = 0
        p.addListener(object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = e
                Log.w(TAG, "error", e)
            }
            override fun onRenderedFirstFrame() = Log.i(TAG, "first frame ${System.currentTimeMillis() - openedAt} ms").let { }
            override fun onPlaybackStateChanged(state: Int) = Log.i(TAG, "state $state").let { }
            override fun onCues(group: androidx.media3.common.text.CueGroup) {
                if (group.cues.isNotEmpty()) cues++
                group.cues.firstOrNull()?.text?.let { Log.i(TAG, "cue \"$it\"") }
            }
        })
        p.loadStream(StreamCandidate(url, format), channel, nearLive = false, userAgent = "GoatTV", gate = StreamGate().also { it.next() }, startMs = intent.getLongExtra("start", 0))
        p.prepare()
        p.play()
        fun select(type: Int, n: Int) {
            val group = p.currentTracks.groups.filter { it.type == type }.getOrNull(n) ?: return
            Log.i(TAG, "SELECT ${group.getTrackFormat(0)}")
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0)).build()
        }
        val dwell = intent.getLongExtra("dwell", 8_000)
        intent.getLongExtra("switch", 0).takeIf { it > 0 }?.let { main.postDelayed({ select(C.TRACK_TYPE_AUDIO, 1) }, it) }
        if (intent.getBooleanExtra("text", false)) main.postDelayed({ select(C.TRACK_TYPE_TEXT, 0) }, 2_000)
        main.postDelayed({
            val core = p as GoatCoreMediaPlayer
            val s = core.coreStats
            val tracks = p.currentTracks.groups.joinToString(" ") { "${it.getTrackFormat(0).sampleMimeType}${if (it.isSelected) "*" else ""}${if (it.isSupported) "" else "!"}" }
            Log.i(
                TAG,
                "RESULT $spec ${if (error == null && (s?.framesRendered ?: 0) > 0) "PLAYS" else if (error == null && (s?.audioFrames ?: 0) > 0) "SOUND" else "FAILS"} first=${core.firstFrameMs} shown=${s?.framesRendered} " +
                    "late=${s?.framesLate} audio=${s?.audioFrames} decErr=${s?.decoderErrors} pos=${p.currentPosition} size=${p.videoSize.width}x${p.videoSize.height} " +
                    "cues=$cues tracks=[$tracks] video=${core.coreSnapshot()?.videoCodec} error=${error?.errorCodeName} ${error?.message}",
            )
            next()
        }, dwell)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        player?.release()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "StreamLab"
    }
}
