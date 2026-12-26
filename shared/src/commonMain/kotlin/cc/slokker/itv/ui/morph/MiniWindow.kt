package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import kotlin.math.abs

/**
 * O canal em pequeno no telemóvel: uma janela por cima da página, num dos quatro cantos dela. O dedo leva-a para onde quiser, e ao largar fica no canto para
 * onde ela ia. Os cantos são de [PhoneMenu.corner], e andam com o menu; aqui está em qual deles está, e quanto ainda lhe falta para lá chegar: assim acaba
 * sempre no sítio certo, mesmo que ele mude pelo caminho. De grande a pequena é [PlayerPull] que a leva.
 */
class MiniWindow {
    /** Com as animações reduzidas no sistema vai na mesma com o dedo, mas ao largar já está no canto. */
    var still = false

    /** O canto: do lado esquerdo do ecrã, e em cima. */
    var left = false
        private set
    var top = false
        private set

    /** O dedo tem-na. */
    var held = false
        private set

    private val x = Moving()
    private val y = Moving()
    private var fromX = 0f
    private var fromY = 0f

    /** Já está nesse canto, sem se mexer. */
    fun snap(left: Boolean, top: Boolean) {
        this.left = left
        this.top = top
        held = false
        x.snap(0f)
        y.snap(0f)
    }

    /** O dedo pegou nela, também a caminho de um canto: fica onde está, e vai com ele ([dx], [dy] desde aí). */
    fun grab(now: Double) {
        fromX = x.value(now)
        fromY = y.value(now)
        held = true
        drag(0f, 0f)
    }

    fun drag(dx: Float, dy: Float) {
        if (!held) return
        x.snap(fromX + dx)
        y.snap(fromY + dy)
    }

    /**
     * Largou-a em [at], a andar a [speedX] e [speedY] por segundo, numa página com [width] de largura e [height] de altura: passa a ser de um canto, contando
     * com o embalo que levava. Falta mandá-la para lá ([go]).
     */
    fun drop(at: Spot, speedX: Float, speedY: Float, width: Float, height: Float) {
        held = false
        left = at.left + at.width / 2 + speedX * THROW < width / 2
        top = at.top + at.height / 2 + speedY * THROW < height / 2
    }

    /** A puxar a grande para baixo, o dedo foi [dx] para um dos lados: é para esse que ela vai. true: mudou de lado. */
    fun lean(dx: Float, width: Float): Boolean {
        if (abs(dx) < width * LEAN || dx < 0f == left) return false
        left = !left
        return true
    }

    /** De onde se vê ([from]) para o canto dela ([to]), com o embalo que levava. */
    fun go(from: Spot, to: Spot, now: Double, speedX: Float, speedY: Float) {
        move(x, from.left + from.width / 2 - to.left - to.width / 2, now, speedX)
        move(y, from.top + from.height / 2 - to.top - to.height / 2, now, speedY)
    }

    private fun move(what: Moving, off: Float, now: Double, speed: Float) {
        what.snap(if (still) 0f else off)
        if (!still) what.fling(0f, SLIDE, SLIDE_DAMPING, now, speed.coerceIn(-FASTEST, FASTEST))
    }

    /** Onde se vê, com o canto dela em [corner]. */
    fun at(corner: Spot, now: Double): Spot = Spot(corner.left + x.value(now), corner.top + y.value(now), corner.width, corner.height)

    /** Nada se mexe. */
    fun rests(now: Double): Boolean = !held && x.rests(now, 0.2f) && y.rests(now, 0.2f)

    companion object {
        /** A largura dela numa página com [page] de largura. [tall]: dois canais, um por cima do outro. */
        fun width(page: Float, tall: Boolean): Float = if (tall) minOf(page * 0.36f, 180f) else minOf(page * 0.48f, 240f)

        private const val THROW = 0.18f
        private const val LEAN = 0.2f
        private const val SLIDE = 0.40f
        private const val SLIDE_DAMPING = 0.84f
        private const val FASTEST = 5_000f
    }
}
