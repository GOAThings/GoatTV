package cc.slokker.itv.ui.player.goatcore

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * A saída de som direta (passthrough) da app: uma de cada vez, e nunca enquanto o HDMI está a mudar.
 *
 * Na SHIELD, com o Auto frame rate, a TV passa a 50 Hz uns segundos depois de o canal abrir: o HDMI cai e volta, a
 * saída direta que estava aberta fica muda, o canal volta a ligar (o som desapareceu) e a saída direta nova, aberta
 * com o HDMI ainda a voltar e a antiga talvez por fechar, pendurou o serviço de som do sistema durante um minuto até o
 * Android o matar. Daí:
 * - só há uma saída direta aberta na app ([acquire]/[release]): a de um canal novo espera que a do anterior feche;
 * - cada mudança de modo da TV ou da saída HDMI fica contada ([changes]): quem tem uma saída direta aberta fecha-a e
 *   só abre outra quando tudo está calmo há [SETTLE_MS] ([settled]).
 */
internal object DirectOutput {
    private const val TAG = "GoatCore"

    /** Depois da última mudança do HDMI, o tempo de calma antes de abrir uma saída direta. */
    const val SETTLE_MS = 3_000L

    private val lock = Semaphore(1)
    @Volatile private var lastChangeAt = 0L
    @Volatile private var changeCount = 0

    /** Quantas mudanças do HDMI houve (para ver se mudou desde que se abriu uma saída). */
    val changes: Int get() = changeCount

    /** No arranque da app: fica a ouvir as saídas de som e o ecrã. */
    fun init(context: Context) {
        val main = Handler(Looper.getMainLooper())
        runCatching {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            var first = true
            audio.registerAudioDeviceCallback(object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                    // O registo chama logo com as saídas que já lá estão: isso não é uma mudança.
                    if (first) {
                        first = false
                        return
                    }
                    if (added.any { it.isSink && it.type in HDMI }) changed("hdmi output added")
                }

                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                    if (removed.any { it.isSink && it.type in HDMI }) changed("hdmi output removed")
                }
            }, main)
        }
        runCatching {
            val displays = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            var mode = displays.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.mode?.modeId
            displays.registerDisplayListener(object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) = Unit
                override fun onDisplayRemoved(displayId: Int) = Unit
                override fun onDisplayChanged(displayId: Int) {
                    if (displayId != android.view.Display.DEFAULT_DISPLAY) return
                    val now = displays.getDisplay(displayId)?.mode?.modeId
                    if (now == mode) return
                    mode = now
                    changed("display mode $now")
                }
            }, main)
        }
    }

    /** A app vai pedir outro modo à TV (o Auto frame rate): conta já, antes de o HDMI cair. */
    fun displayChanging() = changed("display mode requested")

    private fun changed(why: String) {
        lastChangeAt = SystemClock.elapsedRealtime()
        changeCount++
        Log.i(TAG, "direct output: $why")
    }

    /** Está tudo calmo há [SETTLE_MS] (ou nunca mudou), e a abertura da app já não tapa o canal? */
    fun settled(): Boolean =
        !cc.slokker.itv.ui.loading.OpeningGate.holding && (lastChangeAt == 0L || SystemClock.elapsedRealtime() - lastChangeAt >= SETTLE_MS)

    /** Espera até estar calmo, no máximo [maxMs] (ou até [keepWaiting] dizer que não). Devolve [settled]. */
    fun awaitSettled(maxMs: Long, keepWaiting: () -> Boolean = { true }): Boolean {
        val until = SystemClock.elapsedRealtime() + maxMs
        while (!settled() && keepWaiting() && SystemClock.elapsedRealtime() < until) Thread.sleep(50)
        return settled()
    }

    /** A vez de abrir uma saída direta; false se a de outro canal não fechou a tempo (o som é descodificado aqui). */
    fun acquire(timeoutMs: Long): Boolean = lock.tryAcquire(timeoutMs, TimeUnit.MILLISECONDS)

    /** A saída direta fechou (depois do release() do AudioTrack). */
    fun release() = lock.release()

    private val HDMI = setOf(AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, 29 /* TYPE_HDMI_EARC */)
}
