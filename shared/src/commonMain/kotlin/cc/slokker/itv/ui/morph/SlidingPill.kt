package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import cc.slokker.itv.ui.lists.SideIsland

/** A pílula branca a passar de um botão para outro, onde quer que eles estejam. Só os sítios e os movimentos, com as horas em segundos. */
class SlidingPill {
    /** Com as animações desligadas no sistema muda logo de sítio. */
    var still = false

    private val left = Moving()
    private val top = Moving()
    private val width = Moving()
    private val height = Moving()
    private val seen = Moving(1f)
    private var pressedAt = FAR
    private var placed = false

    /** Vai para [spot]; a primeira vez aparece já lá. [jump]: os botões é que mudaram de sítio. */
    fun go(spot: Spot, now: Double, jump: Boolean = false) {
        if (!placed || jump || still || seen.value(now) <= 0f) {
            placed = true
            left.snap(spot.left)
            top.snap(spot.top)
            width.snap(spot.width)
            height.snap(spot.height)
            return
        }
        left.go(spot.left, STEP, STEP_DAMPING, now)
        top.go(spot.top, STEP, STEP_DAMPING, now)
        width.go(spot.width, STEP, STEP_DAMPING, now)
        height.go(spot.height, STEP, STEP_DAMPING, now)
    }

    /** Com o dedo só se vê enquanto se carrega. */
    fun show(on: Boolean, now: Double, after: Double = 0.0) {
        val to = if (on) 1f else 0f
        if (seen.to == to) return
        if (on || still) seen.snap(to) else seen.ease(to, FADE, now, after)
    }

    /** Afunda e volta. */
    fun press(now: Double) {
        if (!still) pressedAt = now
    }

    fun seen(now: Double): Float = if (placed) seen.value(now) else 0f

    /** O sítio dela, já com o que afundou ([deep]: quanto afunda, parte do tamanho). */
    fun spot(now: Double, deep: Float = DEEP): Spot {
        val sunk = SideIsland.bump(now - pressedAt) * deep
        val w = width.value(now)
        val h = height.value(now)
        return Spot(left.value(now) + w * sunk / 2, top.value(now) + h * sunk / 2, w * (1 - sunk), h * (1 - sunk))
    }

    fun rests(now: Double): Boolean =
        left.rests(now, 0.3f) && top.rests(now, 0.3f) && width.rests(now, 0.3f) && height.rests(now, 0.3f) && seen.rests(now, 0.004f) && now - pressedAt > 0.8

    companion object {
        const val STEP = 0.28f
        const val STEP_DAMPING = 0.86f
        private const val DEEP = 0.05f
        private const val FADE = 0.15f
        private const val FAR = -1e6
    }
}
