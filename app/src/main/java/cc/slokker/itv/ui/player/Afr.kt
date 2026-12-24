package cc.slokker.itv.ui.player

import android.util.Log
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.playback.FrameRates
import cc.slokker.itv.playback.AfrSession as SharedAfrSession
import cc.slokker.itv.ui.player.engine.PLAYER_LOGS
import cc.slokker.itv.ui.player.engine.ZapTrace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * Quando o AFR muda o modo da TV ([Prefs.AfrMode]): uma vez por canal, quando a cadência dele fica conhecida;
 * "ao começar" só no primeiro canal do player (o modo fica nos seguintes, sem o ecrã apagar 1–3 s a cada zap) até
 * [reset] (ao sair do player, quando a TV volta ao modo normal).
 */
internal class AfrSession {
    // A regra é a do núcleo partilhado (igual na Apple); aqui só a cadência em Float, null = não mexer.
    private val shared = SharedAfrSession()

    /** Outro canal: ainda não se decidiu nada para ele. */
    fun newChannel() = shared.channelChanged()

    /** A TV voltou ao modo normal (saiu-se do player, ou o AFR foi desligado). */
    fun reset() = shared.reset()

    /** Já se sabe a cadência [fps] do canal: devolve a que se pede à TV, ou null para não mexer. */
    fun onFps(mode: String, fps: Float): Float? = shared.onFps(mode, fps.toDouble()).takeIf { it > 0 }?.toFloat()
}

/** A cadência do canal, como o formato dele a diz ([fromFormat]). [reset] a cada canal. Na thread principal. */
internal class FrameRateProbe {
    private val _fps = MutableStateFlow(0f)

    /** A cadência do canal atual (0 = ainda não se sabe). */
    val fps: StateFlow<Float> = _fps

    /** Começa outro canal. */
    fun reset() {
        _fps.value = 0f
    }

    /**
     * A cadência que o próprio formato diz (HLS com FRAME-RATE, o SPS). Se ele mudar de ideias (um valor cedo, e depois o certo do SPS),
     * vale o último: o AFR volta a ajustar a TV.
     */
    fun fromFormat(frameRate: Float) {
        if (frameRate <= 0f) return
        val fps = FrameRates.snap(frameRate.toDouble()).toFloat()
        if (abs(_fps.value - fps) <= 0.01f) return
        if (PLAYER_LOGS) Log.d(TAG, "Cadência do canal: $fps fps" + if (_fps.value > 0f) " (era ${_fps.value})" else "")
        if (_fps.value <= 0f) ZapTrace.mark("FPS", "$fps")
        _fps.value = fps
    }

    private companion object {
        const val TAG = "Afr"
    }
}
