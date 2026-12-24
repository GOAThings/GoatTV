package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.ramp
import kotlin.math.min

/**
 * Os números do canal, num canto da imagem (filme 88): de um ponto sai uma linha pequena, que cresce para um cartão e volta a ser pequena.
 * Aqui estão só os tamanhos e os movimentos, iguais em todas as apps, nas medidas de quem desenha e com as horas em segundos.
 */
class CornerCard(private val small: Spot, private val round: Float, private val bigRound: Float) {
    /** Com as animações desligadas no sistema não há molas: aparece e desaparece. */
    var still = false

    private val seen = Moving()
    private val wide = Moving()
    private val big = Moving()

    /** O tamanho do cartão, que muda com o que ele diz. */
    private val width = Moving()
    private val height = Moving()

    private var bornAt = FAR
    private var bigAt = FAR
    private var smallAt = FAR
    private var goneAt = FAR

    val shown: Boolean get() = seen.to == 1f
    val open: Boolean get() = big.to == 1f

    /** Aparece num ponto, e abre-se para o lado. */
    fun show(now: Double) {
        if (shown) return
        bornAt = now
        goneAt = FAR
        go(seen, 1f, DOT, DOT_DAMPING, now)
        go(wide, 1f, WIDE, WIDE_DAMPING, now, after = 0.06)
    }

    fun hide(now: Double) {
        if (!shown) return
        goneAt = now
        if (open) shrink(now)
        go(seen, 0f, SMALL, SMALL_DAMPING, now, after = 0.06)
        go(wide, 0f, SMALL, SMALL_DAMPING, now)
    }

    /** Cresce para o cartão, com [width] por [height]. */
    fun open(width: Float, height: Float, now: Double) {
        show(now)
        if (open) return
        this.width.snap(width)
        this.height.snap(height)
        bigAt = now
        smallAt = FAR
        go(big, 1f, BIG, BIG_DAMPING, now)
    }

    /** O que ele diz ocupa agora mais, ou menos. */
    fun fit(width: Float, height: Float, now: Double) {
        if (!open) return
        if (width != this.width.to) go(this.width, width, BIG, BIG_DAMPING, now)
        if (height != this.height.to) go(this.height, height, BIG, BIG_DAMPING, now)
    }

    /** Volta a ser pequeno. */
    fun shrink(now: Double) {
        if (!open) return
        smallAt = now
        go(big, 0f, SMALL, SMALL_DAMPING, now)
    }

    /** Sem nada à vista, e sem se mexer. */
    fun shut() {
        listOf(seen, wide, big).forEach { it.snap(0f) }
        bornAt = FAR
        bigAt = FAR
        smallAt = FAR
        goneAt = FAR
    }

    private fun go(what: Moving, to: Float, response: Float, damping: Float, now: Double, after: Double = 0.0) {
        if (still) what.ease(to, STILL, now) else what.go(to, response, damping, now, after = after)
    }

    // ---- Onde está cada coisa: a largura e a altura contam-se do canto ----

    fun width(now: Double): Float {
        if (still) return if (open) width.to else small.width
        val dot = small.height * seen.value(now).coerceIn(0f, 1f)
        return mix(mix(dot, small.width, wide.value(now)), width.value(now), big.value(now)).coerceAtLeast(0f)
    }

    fun height(now: Double): Float {
        if (still) return if (open) height.to else small.height
        return mix(small.height * seen.value(now).coerceIn(0f, 1f), height.value(now), big.value(now)).coerceAtLeast(0f)
    }

    fun round(now: Double): Float = min(mix(round, bigRound, big.value(now).coerceIn(0f, 1f)), min(width(now), height(now)) / 2)

    /** Quanto se vê da forma. */
    fun seen(now: Double): Float = (seen.value(now) * if (still) 1f else 2f).coerceIn(0f, 1f)

    /** Quanto se vê do que diz a linha pequena, e do que diz o cartão. */
    fun lineSeen(now: Double): Float {
        val born = ramp(bornAt + 0.16, bornAt + 0.40, now) * (1 - ramp(goneAt, goneAt + 0.12, now).takeIf { goneAt != FAR }.orZero())
        return born * if (bigAt == FAR) 1f else if (smallAt == FAR) 1 - ramp(bigAt, bigAt + 0.12, now) else ramp(smallAt + 0.16, smallAt + 0.40, now)
    }

    fun cardSeen(now: Double): Float =
        if (bigAt == FAR) 0f else ramp(bigAt + 0.14, bigAt + 0.40, now) * if (smallAt == FAR) 1f else 1 - ramp(smallAt - 0.02, smallAt + 0.12, now)

    private fun Float?.orZero() = this ?: 0f

    /** Já não se vê nada. */
    fun closed(now: Double): Boolean = !shown && seen.value(now) < 0.004f && now - goneAt > 0.12

    /** Nada se mexe. */
    fun rests(now: Double): Boolean =
        seen.rests(now, 0.0005f) && wide.rests(now, 0.0005f) && big.rests(now, 0.0005f) && width.rests(now, 0.3f) && height.rests(now, 0.3f) &&
            now - bornAt > 0.5 && now - bigAt > 0.5 && now - smallAt > 0.5 && now - goneAt > 0.5

    private companion object {
        const val DOT = 0.32f
        const val DOT_DAMPING = 0.80f
        const val WIDE = 0.48f
        const val WIDE_DAMPING = 0.74f
        const val BIG = 0.50f
        const val BIG_DAMPING = 0.80f
        const val SMALL = 0.44f
        const val SMALL_DAMPING = 0.88f
        const val STILL = 0.12f
        const val FAR = -1e6
    }
}
