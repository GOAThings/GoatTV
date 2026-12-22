package cc.slokker.itv.ui.loading

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import android.util.Log
import cc.slokker.itv.R
import cc.slokker.itv.opening.OpeningMixer
import cc.slokker.itv.opening.OpeningTimeline
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** O som da abertura "TV antiga": os blocos do [OpeningMixer] para um AudioTrack curto. [onStart]: começou a sair. */
internal class OpeningSound(context: Context, private val timeline: OpeningTimeline, private val onStart: () -> Unit) {
    private val app = context.applicationContext
    val finished = CountDownLatch(1)

    @Volatile private var mixer: OpeningMixer? = null
    @Volatile private var stopped = false
    private var started = false

    fun start() {
        if (started || stopped) return
        started = true
        OpeningGate.playing(this)
        thread(name = "opening-sound") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            var track: AudioTrack? = null
            try {
                fun load(id: Int) = OpeningMixer.samples(app.resources.openRawResource(id).use { it.readBytes() })
                val m = OpeningMixer(timeline, load(R.raw.opening_start), load(R.raw.opening_loop), load(R.raw.opening_tune), load(R.raw.opening_off))
                mixer = m
                if (stopped) m.stopping = true
                val min = AudioTrack.getMinBufferSize(OpeningMixer.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(OpeningMixer.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(min)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track = t
                val block = ShortArray(960)
                var begun = false
                val since = SystemClock.elapsedRealtime()
                t.play()
                while (m.fill(block)) {
                    t.write(block, 0, block.size)
                    // A imagem começa com o som: a saída demora um pouco a arrancar.
                    if (!begun && (t.playbackHeadPosition > 0 || SystemClock.elapsedRealtime() - since > 250)) {
                        begun = true
                        onStart()
                    }
                }
                if (!begun) onStart()
                t.stop()
                // stop() ainda toca o que já lá está; com uma tecla (tudo a zero) larga-se logo.
                if (!m.stopping) Thread.sleep(min * 1000L / 4 / OpeningMixer.RATE + 50)
            } catch (e: Exception) {
                // Sem som, a abertura segue na mesma.
                Log.w("GoatTV", "opening sound: ${e.javaClass.simpleName} ${e.message}")
                onStart()
            } finally {
                runCatching { track?.release() }
                OpeningGate.playing(null)
                finished.countDown()
            }
        }
    }

    fun stop() {
        stopped = true
        mixer?.stopping = true
    }
}
