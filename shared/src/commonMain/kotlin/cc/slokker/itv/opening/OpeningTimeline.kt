package cc.slokker.itv.opening

import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow

/**
 * A abertura "TV antiga", igual no Android e na Apple TV: as fitas dobram-se no logótipo, as letras passam a chuva, a
 * câmara entra no T e a chuva abre para o canal ao vivo. Aqui está só o tempo: o que cada um desenha ([frame], os
 * números do shader) e toca, em segundos desde a primeira imagem.
 *
 * Até [DECIDE] é sempre igual. Aí, com o canal já a dar ([ready]) sintoniza-se logo; senão fica a chuva até ele dar, no
 * máximo [MAX_WAIT] a mais (depois abre para o que lá estiver). Sem canal por baixo ([nothing]: as boas-vindas, o PIN,
 * um erro), a TV antiga desliga-se.
 *
 * Quem desenha e quem toca chamam os dois [step] (o som vai um pouco à frente): a decisão é uma só, de quem lá chegar
 * primeiro.
 */
class OpeningTimeline {
    /** O canal já tem imagem (ou toca, numa rádio), ou o player já tem o que mostrar (um erro). */
    @Volatile var ready = false

    /** Não há canal por baixo. */
    @Volatile var nothing = false

    /** Há um player por baixo (o canal pode estar lento): no fim da espera abre-se para ele, em vez de desligar. */
    @Volatile var player = false

    /** Quando a imagem do canal começa a passar pela chuva; -1 por decidir. O som de sintonizar vai [TUNE_LEAD] antes. */
    @Volatile var tuneAt = -1.0
        private set

    /** Quando a TV antiga se desliga; -1 se não. */
    @Volatile var offAt = -1.0
        private set

    /** Quando uma tecla a saltou; -1 se não. */
    @Volatile var skipAt = -1.0
        private set

    fun skip(t: Double) {
        if (skipAt < 0) skipAt = t
    }

    val decided: Boolean get() = tuneAt >= 0 || offAt >= 0

    fun step(t: Double) {
        if (decided || t < DECIDE) return
        when {
            nothing -> offAt = maxOf(t, STATIC_END)
            ready -> tuneAt = t + TUNE_LEAD
            t >= STATIC_END + MAX_WAIT -> if (player) tuneAt = t + TUNE_LEAD else offAt = t
        }
    }

    fun finished(t: Double): Boolean =
        skipAt >= 0 && t >= skipAt + SKIP_FADE || tuneAt >= 0 && t >= tuneAt + TUNE_LENGTH || offAt >= 0 && t >= offAt + OFF_LENGTH + OFF_FADE

    /** O volume do canal: entra com a imagem, e não por baixo da chuva. */
    fun channelGain(t: Double): Double = when {
        skipAt >= 0 -> maxOf(seg(t, skipAt, skipAt + SKIP_FADE), 0.01)
        offAt >= 0 -> if (t >= offAt + OFF_LENGTH) 1.0 else 0.0
        tuneAt >= 0 -> seg(t, tuneAt + 0.20, tuneAt + TUNE_LENGTH)
        else -> 0.0
    }

    /** Os números da imagem em [t], pela ordem das constantes F_* (a mesma dos dois shaders). */
    fun frame(t: Double): FloatArray {
        val out = FloatArray(FRAME_SIZE)
        // O tempo da referência: parado na chuva até se decidir.
        val at = if (tuneAt >= 0 && t > tuneAt) STATIC_END + (t - tuneAt) else minOf(t, STATIC_END)
        val s = at + 0.30
        val live = t + 0.30
        val u = seg(s, DIVE, FULL)
        val k = sine(seg(s, DIVE, DIVE + 0.5))
        out[F_CAM_X] = lerp(AX, 960.0, k)
        out[F_CAM_Y] = lerp(AY, 540.0, k)
        out[F_ZOOM] = exp(ln(13.0) * u.pow(1.55))
        out[F_SWELL] = 78 * seg(u, 0.42, 1.0).pow(2.1)
        out[F_NOISE] = (floor(live * 30 + 0.25).toInt() % 97).toDouble()
        out[F_GRAIN] = lerp(0.42, 1.0, u.pow(1.4))
        out[F_ROLL] = (live * 0.62) % 1.0
        out[F_TUBE] = lerp(1.0, 1.34, quint(seg(s, 2.66, 3.25)))
        out[F_TUNE] = tune(s)
        out[F_CRT] = sine(seg(s, 1.8, 2.2)) * (1 - sine(seg(s, 2.72, 3.3)))
        out[F_LOGO] = if (u < 1) 1.0 else 0.0
        out[F_FOLD] = 1 - sine(seg(u, 0.25, 0.8))
        for (i in 0 until 6) out[F_FLICKER + i] = flicker(i, s)
        val r = at * 1.3
        out[F_RIBBONS] = quint(seg(r, 0.06, 0.50))
        out[F_RIBBONS + 1] = quint(seg(r, 0.28, 0.66))
        out[F_RIBBONS + 2] = quint(seg(r, 0.44, 0.82))
        out[F_RIBBONS + 3] = quint(seg(r, 0.66, 1.04))
        for (i in 0 until 4) {
            val start = 0.84 + i * 0.05
            out[F_RISE + i] = 16 * (1 - seg(r, start, start + 0.45)).pow(3)
            out[F_LETTER + i] = seg(r, start, start + 0.3)
        }
        out[F_BOX_X] = 3000.0
        out[F_BOX_Y] = 3000.0
        out[F_ALPHA] = 1.0
        if (offAt >= 0 && t > offAt) {
            val o = t - offAt
            val a = seg(o, 0.0, 0.14)
            val b = seg(o, 0.14, OFF_LENGTH)
            out[F_BOX_X] = if (b >= 1) -1.0 else 960 * (1 - b).pow(3)
            out[F_BOX_Y] = maxOf(2.2, 540 * (1 - sine(a)))
            out[F_WHITE] = a.pow(2.2)
            out[F_ALPHA] = 1 - sine(seg(o, OFF_LENGTH, OFF_LENGTH + OFF_FADE))
        }
        if (skipAt >= 0) out[F_ALPHA] = (out[F_ALPHA] * (1 - seg(t, skipAt, skipAt + SKIP_FADE))).toFloat().toDouble()
        return out
    }

    /** O canal passa pela chuva aos bocados e depois ela desfaz-se. */
    private fun tune(s: Double): Double = when {
        s <= 2.5 -> 0.0
        s < 2.7 -> FLASHES[floor((s - 2.5) * 30 + 0.25).toInt().coerceIn(0, 5)]
        else -> lerp(0.34, 1.0, sine(seg(s, 2.7, 3.25)))
    }

    private fun flicker(letter: Int, s: Double): Double {
        val step = floor((s - 1.26 - FLICKER_AT[letter]) * 30 + 0.25).toInt()
        return if (step < 0) 0.0 else if (step >= 6) 1.0 else FLICKER[letter][step]
    }

    private operator fun FloatArray.set(i: Int, v: Double) = set(i, v.toFloat())

    companion object {
        /** Quando se decide o que vem a seguir à chuva (e o som de sintonizar começa, se o canal já lá está). */
        const val DECIDE = 1.96
        const val STATIC_END = 2.20
        const val TUNE_LEAD = 0.24
        const val TUNE_LENGTH = 0.80
        const val OFF_LENGTH = 0.30
        const val OFF_FADE = 0.45
        const val SKIP_FADE = 0.25
        /** Quanto se espera a mais por um canal lento. */
        const val MAX_WAIT = 3.0

        const val F_CAM_X = 0
        const val F_CAM_Y = 1
        const val F_ZOOM = 2
        const val F_SWELL = 3
        const val F_NOISE = 4
        const val F_GRAIN = 5
        const val F_ROLL = 6
        const val F_TUBE = 7
        const val F_TUNE = 8
        const val F_CRT = 9
        const val F_LOGO = 10
        const val F_FOLD = 11
        const val F_FLICKER = 12
        const val F_RIBBONS = 18
        const val F_RISE = 22
        const val F_LETTER = 26
        const val F_BOX_X = 30
        const val F_BOX_Y = 31
        const val F_WHITE = 32
        const val F_ALPHA = 33
        const val FRAME_SIZE = 34

        private const val DIVE = 1.57
        private const val FULL = 2.20
        private const val AX = 775.5
        private const val AY = 560.0
        private val FLASHES = doubleArrayOf(0.0, 0.44, 0.10, 0.62, 0.18, 0.34)
        // T, V, G, O, A, T.
        private val FLICKER_AT = doubleArrayOf(0.0, 0.045, 0.02, 0.075, 0.05, 0.10)
        private val FLICKER = arrayOf(
            doubleArrayOf(0.0, 0.7, 0.0, 1.0, 0.2, 1.0),
            doubleArrayOf(0.8, 0.0, 0.5, 0.0, 1.0, 0.4),
            doubleArrayOf(0.0, 1.0, 0.3, 0.0, 0.8, 1.0),
            doubleArrayOf(0.5, 0.0, 0.0, 1.0, 0.3, 1.0),
            doubleArrayOf(0.0, 0.6, 1.0, 0.0, 0.2, 1.0),
            doubleArrayOf(1.0, 0.2, 0.0, 0.7, 0.0, 1.0),
        )

        private fun seg(t: Double, a: Double, b: Double) = ((t - a) / (b - a)).coerceIn(0.0, 1.0)
        private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
        private fun sine(t: Double) = 0.5 - 0.5 * cos(PI * t)
        private fun quint(t: Double) = if (t < 0.5) 16 * t.pow(5) else 1 - (2 - 2 * t).pow(5) / 2
    }
}

/**
 * O som da abertura, misturado bloco a bloco (48 kHz estéreo, 16 bits): o começo, a chuva em ciclo enquanto se espera, o
 * sintonizar e o desligar. Igual nos dois; cada um só entrega os blocos à saída de som.
 */
class OpeningMixer(private val timeline: OpeningTimeline, private val start: ShortArray, private val loop: ShortArray, private val tune: ShortArray, private val off: ShortArray) {
    private var frame = 0L
    private var loopFrom = -1L
    private var tuneFrom = -1L
    private var offFrom = -1L
    private var stopFrom = -1L

    /** Uma tecla saltou a abertura (ou a app saiu): o som apaga-se em 50 ms. */
    @Volatile var stopping = false

    val time: Double get() = frame / RATE.toDouble()

    /** Enche [out] (amostras intercaladas) e devolve false quando já não há mais nada para tocar. */
    fun fill(out: ShortArray): Boolean {
        val frames = out.size / 2
        timeline.step(time)
        if (tuneFrom < 0 && timeline.tuneAt >= 0) tuneFrom = maxOf(frame, ((timeline.tuneAt - OpeningTimeline.TUNE_LEAD) * RATE).toLong())
        if (offFrom < 0 && timeline.offAt >= 0) offFrom = maxOf(frame, (timeline.offAt * RATE).toLong())
        if (loopFrom < 0 && time >= OpeningTimeline.DECIDE && tuneFrom != frame) loopFrom = frame
        if (stopping && stopFrom < 0) stopFrom = frame
        for (i in 0 until frames) {
            val f = frame + i
            var l = 0f
            var r = 0f
            fun add(data: ShortArray, at: Long, gain: Float) {
                val p = (at * 2).toInt()
                if (gain <= 0f || at < 0 || p + 1 >= data.size) return
                l += data[p] * gain
                r += data[p + 1] * gain
            }
            add(start, f, 1f)
            if (loopFrom >= 0) {
                val n = f - loopFrom
                var g = ramp(n, 0.15) * (1 - 0.5f * ramp(n, 1.0))
                if (tuneFrom >= 0) g *= 1 - ramp(f - tuneFrom, 0.15)
                if (offFrom >= 0) g *= 1 - ramp(f - offFrom, 0.03)
                add(loop, n % (loop.size / 2), g)
            }
            if (tuneFrom >= 0) add(tune, f - tuneFrom, 1f)
            if (offFrom >= 0) add(off, f - offFrom, 1f)
            val g = if (stopFrom >= 0) 1 - ramp(f - stopFrom, 0.05) else 1f
            out[i * 2] = (l * g).toInt().coerceIn(-32768, 32767).toShort()
            out[i * 2 + 1] = (r * g).toInt().coerceIn(-32768, 32767).toShort()
        }
        frame += frames
        return !(stopFrom >= 0 && frame - stopFrom > RATE / 20 || tuneFrom >= 0 && frame - tuneFrom > tune.size / 2 || offFrom >= 0 && frame - offFrom > off.size / 2)
    }

    private fun ramp(n: Long, seconds: Double): Float = (n / (seconds * RATE)).coerceIn(0.0, 1.0).toFloat()

    companion object {
        const val RATE = 48_000

        /** As amostras de um WAV PCM de 16 bits estéreo a 48 kHz (o bloco "data"). */
        fun samples(wav: ByteArray): ShortArray {
            fun u(i: Int) = wav[i].toInt() and 0xFF
            var i = 12
            while (i + 8 <= wav.size) {
                val size = u(i + 4) or (u(i + 5) shl 8) or (u(i + 6) shl 16) or (u(i + 7) shl 24)
                if (wav[i].toInt() == 'd'.code && wav[i + 1].toInt() == 'a'.code && wav[i + 2].toInt() == 't'.code) {
                    val n = minOf(size, wav.size - i - 8) / 2
                    return ShortArray(n) { k -> (u(i + 8 + k * 2) or (wav[i + 9 + k * 2].toInt() shl 8)).toShort() }
                }
                i += 8 + size + (size and 1)
            }
            return ShortArray(0)
        }
    }
}
