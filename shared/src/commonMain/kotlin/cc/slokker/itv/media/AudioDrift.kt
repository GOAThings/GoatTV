package cc.slokker.itv.media

import kotlin.math.abs

/**
 * O relógio de um canal conta as amostras entregues à saída de som, e isso só dá o tempo do canal enquanto não falta
 * nenhum bloco. Quando faltam (a rede perdeu um segundo, um bloco vinha estragado), o som seguinte já é de mais tarde
 * e a imagem ficava para trás dele até se reabrir o canal. Aqui compara-se a conta com o tempo de cada bloco e diz-se
 * o que fazer antes dele: silêncio no buraco ([silenceUs]), andar o relógio ([stepUs]), ou saltar um bloco repetido.
 * Os PTS tremem uns milissegundos, e isso não conta.
 */
class AudioDrift {
    private var baseUs = 0L
    private var frames = 0L
    private var started = false

    /** Um desvio pequeno só conta depois de durar [STEADY_US]: até lá, o menor que se viu e o som que passou. */
    private var smallUs = 0L
    private var smallFrames = 0L

    /** O som repetido que já se saltou de seguida. */
    private var skippedUs = 0L

    /** O silêncio a entregar antes do bloco do último [next]. */
    var silenceUs = 0L
        private set

    /** Quanto o relógio tem de andar, a contar desse bloco (ou do silêncio antes dele). */
    var stepUs = 0L
        private set

    fun reset() {
        started = false
        smallUs = 0
        smallFrames = 0
        skippedUs = 0
    }

    /** O tempo do conteúdo já entregue (µs desde o primeiro bloco). */
    fun writtenUs(rate: Int): Long = if (rate > 0) frames * 1_000_000 / rate else 0

    /** O som que falta antes do bloco [ptsUs], se for um buraco que se note logo; senão 0. */
    fun gapUs(ptsUs: Long, rate: Int): Long = off(ptsUs, rate).takeIf { it >= JUMP_US } ?: 0

    private fun off(ptsUs: Long, rate: Int): Long = if (!started || ptsUs < 0 || rate <= 0) 0 else ptsUs - (baseUs + writtenUs(rate))

    /** Segue-se um bloco de [count] amostras do tempo [ptsUs]; num buraco, até [fillUs] dele leva silêncio. False = repetido, salta-se. */
    fun next(ptsUs: Long, count: Int, rate: Int, fillUs: Long = 0): Boolean {
        silenceUs = 0
        stepUs = 0
        if (rate <= 0) return true
        if (!started) {
            started = true
            baseUs = ptsUs
            frames = count.toLong()
            return true
        }
        val off = off(ptsUs, rate)
        val blockUs = count * 1_000_000L / rate
        if (off <= -JUMP_US && skippedUs < MAX_SKIP_US) {
            skippedUs += blockUs
            return false
        }
        skippedUs = 0
        if (abs(off) >= JUMP_US) {
            silenceUs = fillUs.coerceIn(0, maxOf(off, 0))
            stepUs = off - silenceUs
        } else if (abs(off) >= SLACK_US) {
            if (smallUs == 0L || smallUs > 0 != off > 0) smallFrames = 0
            if (smallFrames == 0L || abs(off) < abs(smallUs)) smallUs = off
            smallFrames += count
            if (smallFrames * 1_000_000 / rate >= STEADY_US) stepUs = smallUs
        }
        if (stepUs != 0L || silenceUs != 0L || abs(off) < SLACK_US) {
            smallUs = 0
            smallFrames = 0
        }
        baseUs += stepUs
        frames += count + silenceUs * rate / 1_000_000
        return true
    }

    companion object {
        /** Menos do que se nota entre a imagem e o som, mais do que o tremer dos PTS. */
        const val SLACK_US = 40_000L

        /** Daqui para cima é um buraco (ou um bloco repetido), e acerta-se logo, como o Media3. */
        const val JUMP_US = 200_000L

        const val STEADY_US = 1_000_000L

        /** Uns tempos que nunca mais lá chegam não calam o canal: ao fim disto acerta-se o relógio por eles. */
        const val MAX_SKIP_US = 1_500_000L
    }
}
