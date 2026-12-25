package cc.slokker.itv.ui.lists

import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.ramp
import cc.slokker.itv.ui.lists.Moving.Companion.smooth
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A lista na ilha (a lista de canais "top"): a ilha dos avisos abre-se numa linha com o canal, que roda para o seguinte lá dentro. Só a correr pelos
 * canais é que cresce para cinco linhas, e volta a uma daí a um instante. No OK a mesma linha passa a ser o que a ilha diz do canal, sem fechar
 * nem abrir ([IslandFlight]). O resto da imagem fica como está.
 *
 * Como em [SideIsland]: só o que se mexe, igual em todas as apps, contado da esquerda (em árabe a app espelha-o).
 */
class TopList : ListMotion {
    override var screen = 720f

    /** A largura do ecrã: 1280, ou menos com a interface em grande. */
    var wide = 1280f
    override var count = 0
    override var footRows = 0
    override var still = false
        set(value) {
            field = value
            ask.still = value
        }

    /** A ilha cresce para baixo, e as listas de favoritos do canal ficam por baixo da linha dele. */
    override val ask = ListAsk()

    /** A altura de uma linha: cresce com o texto em grande. */
    var line = LINE

    /** Quanto o guia de um canal ocupa. */
    var guideWidth = 560f

    private val open = Moving()
    private val grown = Moving()

    /** Quanto está nas cinco linhas. */
    private val tall = Moving()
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

    /** Quando volta a uma linha só; as teclas seguidas que já se carregaram, e a última. */
    private var shrinksAt = NEVER
    private var quick = 0
    private var steppedAt = FAR

    /** Quando a linha passa a ser da ilha, depois do OK. */
    val fliesAt: Double get() = chosenAt + PRESS

    override fun open(at: Int, words: Float, now: Double) {
        wheel.snap(at.toFloat())
        tall.snap(0f)
        aside.snap(0f)
        named = false
        closing = false
        turnedAt = FAR
        leftAt = FAR
        chosenAt = FAR
        shrinksAt = NEVER
        quick = 0
        bornAt = now
        if (still) {
            open.snap(1f)
            grown.snap(1f)
            all.snap(0f)
            all.ease(1f, STILL, now)
        } else {
            // (Podem ter-se ligado as animações entretanto.)
            all.snap(1f)
            open.go(1f, 0.46f, 0.70f, now)
            grown.go(1f, 0.52f, 0.74f, now, after = 0.06)
        }
    }

    override fun close(now: Double) {
        if (closing) return
        closing = true
        leftAt = now
        shrinksAt = NEVER
        if (still) {
            all.ease(0f, STILL, now)
            open.ease(0f, 0.001f, now, after = STILL.toDouble())
            return
        }
        ask.close(now)
        aside.go(0f, 0.36f, 1f, now)
        tall.go(0f, 0.36f, 1f, now)
        open.ease(0f, 0.30f, now, after = 0.02)
    }

    /** A linha carrega-se, e daí a um instante é a da ilha. */
    override fun choose(now: Double) {
        chosenAt = now
        leftAt = now
        shrinksAt = NEVER
    }

    override fun gone() {
        listOf(open, grown, tall, aside).forEach { it.snap(0f) }
        ask.gone()
        chosenAt = FAR
        leftAt = FAR
        closing = false
    }

    override fun step(to: Int, words: Float, now: Double, run: Boolean) {
        moved(now, run)
        turn(wheel, to, now, run)
    }

    override fun group(index: Int, count: Int, now: Double, jump: Boolean) {
        if (jump) return group.snap(index.toFloat())
        // (Aqui não se sabe se a tecla está carregada: andar depressa conta o mesmo.)
        moved(now, run = false)
        turn(group, index, now, run = quick > 4)
    }

    private fun turn(what: Moving, to: Int, now: Double, run: Boolean) = when {
        still -> what.snap(to.toFloat())
        run -> what.go(to.toFloat(), 0.24f, 1f, now)
        else -> what.go(to.toFloat(), 0.40f, 0.84f, now)
    }

    /** Com a tecla carregada, ou à terceira seguida, cresce para se ver o que aí vem. */
    private fun moved(now: Double, run: Boolean) {
        quick = if (now - steppedAt < QUICK) quick + 1 else 1
        steppedAt = now
        if (!run && quick < 3) {
            if (shrinksAt != NEVER) shrinksAt = now + STAY
            return
        }
        if (shrinksAt == NEVER) if (still) tall.snap(1f) else tall.go(1f, 0.50f, 0.80f, now)
        shrinksAt = now + STAY
    }

    override fun tick(now: Double) {
        // (Com as listas de favoritos à vista, os outros canais saem logo.)
        if (now < shrinksAt && !(ask.on && shrinksAt != NEVER)) return
        if (still) tall.snap(0f) else tall.go(0f, 0.52f, 0.86f, min(now, shrinksAt))
        shrinksAt = NEVER
    }

    override fun jump(at: Int, now: Double) = wheel.snap(at.toFloat())

    override fun fit(words: Float, now: Double) = Unit

    override fun groups(on: Boolean, at: Int, words: Float, now: Double) {
        if (!on) wheel.snap(at.toFloat())
        turnedAt = if (on != named && !still && open.value(now) > 0.5f) now else FAR
        named = on
        quick = 0
    }

    override fun renew(now: Double) {
        turnedAt = now - TURN
    }

    override fun guide(on: Boolean, now: Double) {
        if (still) return aside.snap(if (on) 1f else 0f)
        if (on && shrinksAt != NEVER) shrinksAt = now
        aside.go(if (on) 1f else 0f, if (on) 0.52f else 0.42f, if (on) 0.86f else 1f, now)
    }

    override fun rests(now: Double): Boolean =
        shrinksAt == NEVER && listOf(open, grown, tall, aside, all).all { it.rests(now, 0.001f) } && listOf(wheel, group).all { it.rests(now, 0.002f) } && ask.rests(now) &&
            now - bornAt > 0.9 && now - leftAt > 0.7 && now - turnedAt > 0.5

    // ---- A ilha ----

    fun seen(now: Double): Boolean = open.value(now) > 0.01f

    /** Quanto se vê dela: 1, menos a fechar (e com as animações desligadas). */
    fun alpha(now: Double): Float = all.value(now).coerceIn(0f, 1f) * (if (closing && !still) 1 - ramp(leftAt + 0.02, leftAt + 0.30, now) else 1f)

    /** O cimo do ecrã escurece só um pouco. */
    fun shade(now: Double): Float = (if (closing) 1f else open.value(now).coerceIn(0f, 1f)) * (1 - (if (leftAt == FAR) 0f else ramp(leftAt + 0.1, leftAt + 0.6, now)))

    private fun big(now: Double): Float = tall.value(now)
    private fun press(now: Double): Float = SideIsland.bump(now - chosenAt)

    /** Quantas linhas mostra quando cresce: a do meio e as que há de cada lado, até duas. */
    private val lines: Int get() = min(5, 2 * max(1, if (named) groupsCount else count) - 1)

    /** Quantos grupos (e botões) há. */
    var groupsCount = 0

    /** A altura de uma linha só, com a margem. */
    val high: Float get() = HEIGHT + line - LINE

    fun width(now: Double): Float {
        val o = open.value(now)
        val w = mix(DOT, WIDTH, grown.value(now))
        val out = if (closing && !still) mix(w, DOT, smooth(((now - leftAt) / 0.30).toFloat())) else w * o.coerceIn(0f, 1.1f)
        return out * (1 + 0.035f * big(now).coerceIn(0f, 1f)) - 14 * press(now)
    }

    fun height(now: Double): Float = mix(listed(now), ask.tall(now), ask.value(now)).coerceAtLeast(1f)

    /** A altura das linhas dos canais (ou dos grupos). */
    private fun listed(now: Double): Float {
        val o = open.value(now)
        val h = mix(DOT, high, grown.value(now))
        val out = if (closing && !still) mix(h, DOT, smooth(((now - leftAt) / 0.30).toFloat())) else h * o.coerceIn(0f, 1.1f)
        // (Com um canal só não há por onde crescer.)
        val more = if (lines > 1) lines * line + 18 - high else 0f
        return max(1f, out + more * max(-0.03f, big(now)) - 4 * press(now))
    }

    fun radius(now: Double): Float = min(min(width(now), height(now)) / 2, mix(44f, 40f, big(now).coerceIn(0f, 1f)))
    fun left(now: Double): Float = (wide - width(now)) / 2
    fun top(now: Double): Float = mix(TOP - 18, TOP, if (closing) 1f else open.value(now).coerceIn(0f, 1f))

    // ---- As linhas ----

    fun words(now: Double): Boolean = named != (now < turnedAt + TURN)
    fun position(now: Double): Float = if (words(now)) group.value(now) else wheel.value(now)
    fun rowY(d: Float, now: Double): Float = top(now) + listed(now) / 2 + d * line
    fun rowScale(d: Float, now: Double): Float = mix(1 - 0.035f * min(abs(d), 2.5f), 1f, (1 - abs(d)).coerceIn(0f, 1f)) * (1 - 0.03f * (if (abs(d) < 0.5f) press(now) else 0f))

    fun rowAlpha(d: Float, now: Double): Float {
        if (abs(d) > 3.2f) return 0f
        val inside = if (still) 1f else ramp(bornAt + 0.15, bornAt + 0.45, now) * (if (leftAt == FAR) 1f else 1 - ramp(leftAt, leftAt + 0.13, now))
        val turn = if (now < turnedAt + TURN) 1 - ramp(turnedAt, turnedAt + TURN, now) else ramp(turnedAt + TURN, turnedAt + TURN + 0.20, now)
        // (Por baixo da escolhida ficam as listas de favoritos dela.)
        val alone = 1 - ask.question(now) * smooth(abs(d))
        return inside * turn * alone * mix(mix(0.10f, 0.50f, big(now).coerceIn(0f, 1f)), 1f, smooth(1 - abs(d)))
    }

    /** A placa clara por baixo da escolhida, só com as cinco linhas. */
    fun markAlpha(now: Double): Float = big(now).coerceIn(0f, 1f) * rowAlpha(0f, now)

    // ---- O guia: sai de baixo da ilha ----

    fun guideSeen(now: Double): Boolean = aside.value(now) > 0.002f
    fun guideLeft(now: Double): Float = (wide - guideWidth) / 2
    fun guideTop(now: Double): Float = mix(TOP + 20, TOP + high + GUIDE_GAP, smooth(aside.value(now) / 0.8f))
    fun guideBottom(now: Double): Float = mix(TOP + high - 10, screen - GUIDE_EDGE, aside.value(now))
    fun guideRadius(now: Double): Float = min(37f, ((guideBottom(now) - guideTop(now)) / 2).coerceAtLeast(0f))
    fun guideWords(now: Double): Float = smooth((aside.value(now) - 0.50f) / 0.4f)

    companion object {
        const val TOP = 28f
        const val WIDTH = 608f
        const val HEIGHT = 88f

        /** Uma linha: o mosaico, as palavras, e as margens. */
        const val LINE = 76f
        const val TILE_WIDTH = 80f
        const val TILE_HEIGHT = 55f
        const val TILE_RADIUS = 18f
        const val ROW_LEFT = 17f
        const val ROW_RIGHT = 24f
        const val ROW_GAP = 18f

        /** A placa clara: a margem dos lados, quanto é mais baixa do que a linha, e os cantos. */
        const val MARK_EDGE = 9f
        const val MARK_LESS = 4f
        const val MARK_RADIUS = 26f

        const val GUIDE_GAP = 14f
        const val GUIDE_EDGE = 36f

        private const val DOT = 50f
        private const val TURN = 0.10
        private const val PRESS = 0.12

        /** Três teclas mais seguidas do que isto contam como correr; daí a [STAY] volta a uma linha. */
        private const val QUICK = 0.45
        private const val STAY = 0.7
        private const val STILL = 0.15f
        private const val FAR = -1e6
        private const val NEVER = 1e12
    }
}
