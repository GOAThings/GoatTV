package cc.slokker.itv.ui.lists

import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.ramp
import cc.slokker.itv.ui.lists.Moving.Companion.smooth
import cc.slokker.itv.ui.lists.Moving.Companion.spring
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/**
 * A imagem dá lugar (a lista de canais "beside"): a imagem do canal encolhe para o lado, sem parar, e a lista fica em preto ao pé dela, sem nada
 * por cima. No OK volta a encher o ecrã, já com o canal novo. → faz mais um bocado de lugar, para o guia do canal ficar no sítio da lista.
 *
 * Como em [SideIsland]: só o que se mexe, igual em todas as apps, contado da esquerda (em árabe a app espelha-o).
 */
class Beside : ListMotion {
    override var screen = 720f

    /** A largura do ecrã: 1280, ou menos com a interface em grande (a lista fica maior e a imagem com o que sobra). */
    var wide = 1280f
    override var count = 0
    override var footRows = 1
    override var still = false

    /** Quanto o guia de um canal ocupa. */
    var guideWidth = 560f

    /** Quanto a imagem já deu lugar à lista, e quanto a mais ao guia. */
    private val open = Moving()
    private val aside = Moving()
    private val wheel = Moving()
    private val group = Moving()
    private val all = Moving(1f)

    private var named = false
    private var turnedAt = FAR
    private var bornAt = FAR
    private var leftAt = FAR
    private var chosenAt = FAR
    private var closing = false

    override fun open(at: Int, words: Float, now: Double) {
        wheel.snap(at.toFloat())
        aside.snap(0f)
        named = false
        turnedAt = FAR
        leftAt = FAR
        chosenAt = FAR
        closing = false
        bornAt = now
        if (still) {
            open.snap(1f)
            all.snap(0f)
            all.ease(1f, STILL, now)
        } else {
            // (Podem ter-se ligado as animações entretanto.)
            all.snap(1f)
            open.go(1f, 0.58f, 0.88f, now)
        }
    }

    override fun close(now: Double) {
        if (closing) return
        closing = true
        leftAt = now
        if (still) {
            all.ease(0f, STILL, now)
            open.ease(0f, 0.001f, now, after = STILL.toDouble())
        } else {
            aside.go(0f, 0.56f, 0.94f, now)
            open.go(0f, 0.56f, 0.94f, now, after = 0.08)
        }
    }

    override fun choose(now: Double) {
        chosenAt = now
        close(now)
    }

    override fun gone() {
        open.snap(0f)
        aside.snap(0f)
        closing = false
        leftAt = FAR
    }

    override fun step(to: Int, words: Float, now: Double, run: Boolean) = when {
        still -> wheel.snap(to.toFloat())
        run -> wheel.go(to.toFloat(), 0.20f, 1f, now)
        else -> wheel.go(to.toFloat(), 0.38f, 0.86f, now)
    }

    override fun jump(at: Int, now: Double) = wheel.snap(at.toFloat())

    override fun fit(words: Float, now: Double) = Unit

    override fun groups(on: Boolean, at: Int, words: Float, now: Double) {
        if (!on) wheel.snap(at.toFloat())
        turnedAt = if (on != named && !still && open.value(now) > 0.5f) now else FAR
        named = on
        bornAt = now
    }

    override fun renew(now: Double) {
        turnedAt = now - TURN
        bornAt = now - TURN
    }

    override fun group(index: Int, count: Int, now: Double, jump: Boolean) =
        if (jump || still) group.snap(index.toFloat()) else group.go(index.toFloat(), 0.38f, 0.86f, now)

    override fun guide(on: Boolean, now: Double) = if (still) aside.snap(if (on) 1f else 0f) else aside.go(if (on) 1f else 0f, 0.56f, if (on) 0.88f else 1f, now)

    override fun rests(now: Double): Boolean =
        listOf(open, aside, all).all { it.rests(now, 0.0005f) } && listOf(wheel, group).all { it.rests(now, 0.002f) } &&
            now - bornAt > 1.1 && now - leftAt > 0.4 && now - chosenAt > 0.9

    // ---- A imagem ----

    /** Há alguma coisa à volta da imagem. */
    fun seen(now: Double): Boolean = open.value(now) > 0.0005f || open.to > 0f

    /** O sítio dela com a lista, e com o guia: a mesma forma do ecrã. */
    private fun place(left: Float): FloatArray {
        val w = wide - left - EDGE
        val h = w * screen / wide
        return floatArrayOf(left, (screen - h) / 2, w, h)
    }

    private fun picture(i: Int, now: Double): Float {
        val full = floatArrayOf(0f, 0f, wide, screen)[i]
        return mix(full, mix(place(LEFT)[i], place(guideLeft + guideWidth + GUIDE_GAP)[i], aside.value(now)), open.value(now))
    }

    fun pictureX(now: Double): Float = picture(0, now)
    fun pictureY(now: Double): Float = picture(1, now)
    fun pictureWidth(now: Double): Float = picture(2, now)
    fun pictureHeight(now: Double): Float = picture(3, now)
    fun pictureRound(now: Double): Float = ROUND * (open.value(now) * 3).coerceIn(0f, 1f)

    // ---- As linhas: [d], a quantas posições do meio está cada uma ----

    /** Com as animações desligadas, o que se vê de tudo. */
    fun alpha(now: Double): Float = all.value(now).coerceIn(0f, 1f)

    /** Veem-se as linhas de palavras (os grupos), e não os canais. */
    fun words(now: Double): Boolean = named != (now < turnedAt + TURN)

    /** A posição que está no meio. */
    fun position(now: Double): Float = if (words(now)) group.value(now) else wheel.value(now)

    val centre: Float get() = screen / 2

    /** Quanto uma linha é a escolhida. */
    fun near(d: Float): Float = smooth(1 - abs(d))
    fun rowY(d: Float): Float = centre + d * PITCH + sign(d) * min(abs(d), 1f) * GAP

    /** Quanto está para o lado do sítio dela: entra da esquerda, a do meio primeiro, e sai para lá. (O nome anda mais do que o mosaico, e o resto mais ainda.) */
    fun rowX(d: Float, now: Double): Float = (1 - born(d, now)) * -64 - left(now) * 30 - aside.value(now) * 40
    fun rowAlpha(d: Float, now: Double): Float =
        (born(d, now) * 1.15f).coerceIn(0f, 1f) * (1 - left(now)) * (REACH - abs(d)).coerceIn(0f, 1f) * (1 - smooth(aside.value(now) / 0.35f)) * turn(now)

    fun tileScale(d: Float, now: Double): Float = mix(0.94f, LARGE, near(d)) * (1 - 0.08f * (if (abs(d) < 0.5f) SideIsland.bump(now - chosenAt) else 0f))
    fun tileAlpha(d: Float): Float = mix(0.86f, 1f, near(d))

    /** O nome: [most] é o tamanho com que cabe quando é o escolhido (1, ou menos num nome comprido). */
    fun nameScale(d: Float, most: Float): Float = mix(SMALL, most.coerceAtLeast(SMALL), near(d))
    fun nameAlpha(d: Float): Float = mix(0.72f, 1f, near(d))
    fun nameY(d: Float): Float = rowY(d) - NAME_UP * near(d)

    /** O programa, por baixo do nome do escolhido. */
    fun moreAlpha(d: Float): Float = ((near(d) - 0.45f) / 0.55f).coerceIn(0f, 1f)
    fun moreY(d: Float): Float = rowY(d) - 2 + (1 - moreAlpha(d)) * 10 * (if (d < 0) -1 else 1)

    private fun left(now: Double) = if (closing) ramp(leftAt + 0.02, leftAt + 0.26, now) else 0f
    private fun turn(now: Double) = if (now < turnedAt + TURN) 1 - ramp(turnedAt, turnedAt + TURN, now) else 1f
    private fun born(d: Float, now: Double) =
        if (still || closing || now < turnedAt + TURN) 1f else spring(now - bornAt - 0.10 - min(abs(d), 4f) * 0.045, 0.55f, 0.84f)

    // ---- As pontas, onde as linhas se apagam no preto, e os botões ao pé dos grupos ----

    /** Quanto se vê de uma linha em [y]: tudo no meio, nada nas pontas. */
    fun edge(y: Float, now: Double): Float {
        val end = fadeBottom(now)
        val soft = if (end < screen - 20) 94f else 136f
        return ((y - 14) / 136).coerceIn(0f, 1f) * ((end - y) / soft).coerceIn(0f, 1f)
    }

    fun fadeBottom(now: Double): Float = if (words(now) && footRows > 0) captionY - 16 else screen - 14

    fun buttonX(i: Int): Float = TILE_LEFT + BUTTON / 2 + i * (BUTTON + BUTTON_GAP)
    fun buttonY(row: Int): Float = screen - 44 - BUTTON / 2 - (footRows - 1 - row) * (BUTTON + BUTTON_GAP)
    val captionY: Float get() = buttonY(0) - BUTTON / 2 - 20
    fun footAlpha(now: Double): Float = if (words(now)) (1 - left(now)) * (if (now < turnedAt + TURN) turn(now) else ramp(turnedAt + TURN, turnedAt + TURN + 0.24, now)) else 0f

    // ---- O guia de um canal ----

    private val guideLeft: Float get() = GUIDE_LEFT
    fun guideX(now: Double): Float = GUIDE_LEFT + (1 - aside.value(now)) * 44
    fun guideAlpha(now: Double): Float = smooth((aside.value(now) - 0.35f) / 0.5f) * (1 - left(now))

    companion object {
        /** A imagem: onde começa, a margem do outro lado, e os cantos. */
        const val LEFT = 508f
        const val EDGE = 36f
        const val ROUND = 30f

        /** As linhas: uma a cada [PITCH], com mais [GAP] à volta da escolhida; veem-se até [REACH] do meio. */
        const val PITCH = 68f
        const val GAP = 36f
        const val REACH = 5.2f
        const val TILE_LEFT = 64f
        const val TILE_WIDTH = 78f
        const val TILE_HEIGHT = 54f
        const val TILE_RADIUS = 15f
        const val LARGE = 1.26f
        const val NAME_LEFT = 180f

        /** O nome dos outros, em relação ao do escolhido, e a largura que há para ele. */
        const val SMALL = 0.68f
        const val NAME_WIDTH = 304f

        /** Quanto o nome do escolhido sobe, para o programa caber por baixo. */
        const val NAME_UP = 27f

        const val BUTTON = 50f
        const val BUTTON_GAP = 14f
        const val GUIDE_LEFT = 52f
        const val GUIDE_GAP = 28f

        private const val TURN = 0.10
        private const val FAR = -1e6
        private const val STILL = 0.15f
    }
}
