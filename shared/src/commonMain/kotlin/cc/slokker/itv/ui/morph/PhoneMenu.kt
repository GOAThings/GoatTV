package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import cc.slokker.itv.ui.lists.Moving.Companion.mix
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * O menu do telemóvel: uma barra de vidro a flutuar por cima da página, e os cantos onde fica o canal em pequeno ([MiniWindow]). A ler a página para baixo
 * encolhe para um botão redondo, e quem está por cima dele desce; para cima volta. O separador em que se está tem uma cápsula mais clara, que escorrega para outro; com o dedo
 * parado nela cresce, vira uma lente e vai com ele.
 *
 * Aqui estão só os sítios, os movimentos e o que o dedo quer dizer, iguais nos dois telemóveis: nas medidas de quem desenha (pt, dp), a contar do canto da
 * página, com as horas em segundos. Os separadores contam-se do lado por onde se começa a ler ([rtl]: da direita).
 */
class PhoneMenu(private val count: Int = 5) {
    /** Com as animações reduzidas no sistema as coisas mudam logo de sítio, e a cápsula não cresce. */
    var still = false

    private var width = 0f
    private var bottom = 0f
    private var rtl = false

    /** Onde: numa página com [width] de largura, com o fim da barra em [bottom]. */
    fun place(width: Float, bottom: Float, rtl: Boolean) {
        this.width = width
        this.bottom = bottom
        this.rtl = rtl
    }

    // ---- A ler a página ----

    private val shrunk = Moving()

    /** Está só o botão redondo, ou vai para lá. */
    var small = false
        private set

    /** Até onde se foi para um lado antes de voltar para trás; null: a página acabou de aparecer. */
    private var mark: Float? = null

    /**
     * A página está [top] abaixo do princípio dela, de [room] que se pode andar. true: a barra mexe-se. (Puxada para lá das pontas não conta: ao voltar
     * sozinha não é a pessoa que anda para trás.)
     */
    fun scrolled(top: Float, room: Float, now: Double): Boolean {
        val at = top.coerceIn(0f, room.coerceAtLeast(0f))
        // (Uma lista que afinal é mais curta puxa a página para cima: também não é a pessoa.)
        val from = (mark ?: at).coerceAtMost(room.coerceAtLeast(0f))
        mark = if (small) maxOf(from, at) else minOf(from, at)
        val turn = when {
            room < ROOM || at <= TOP -> false
            small -> mark!! - at <= STEP
            else -> at - mark!! > STEP
        }
        return shrink(turn, now)
    }

    /** A barra volta toda (tocou-se no botão, abriu-se outra página). */
    fun open(now: Double) = shrink(false, now)

    private fun shrink(on: Boolean, now: Double): Boolean {
        if (on == small) return false
        small = on
        mark = null
        if (on) drop(now)
        move(shrunk, if (on) 1f else 0f, now)
        return true
    }

    // ---- O separador, e o dedo ----

    private val at = Moving()
    private val big = Moving()

    /** O separador em que se está. */
    var page = 0
        private set

    /** Passa para o separador [page]; a barra volta toda. [jump]: já lá está (a app abriu nele). */
    fun go(page: Int, now: Double, jump: Boolean = false) {
        this.page = page.coerceIn(0, count - 1)
        mark = null
        open(now)
        if (jump) at.snap(this.page.toFloat()) else if (!holding) move(at, this.page.toFloat(), now)
    }

    private var pressed = false
    private var gone = false
    private var downAt = 0.0
    private var downX = 0f
    private var downY = 0f
    private var x = 0f

    /** O dedo tem a lente. */
    var holding = false
        private set

    /** O separador por baixo da lente, ou do dedo. */
    var over = 0
        private set

    /** O dedo pousou na barra. */
    fun press(x: Float, y: Float, now: Double) {
        pressed = true
        gone = false
        holding = false
        downAt = now
        downX = x
        downY = y
        this.x = x
        over = item(x)
    }

    /** O dedo andou. true: a lente chegou a outro separador (sente-se um toque leve). */
    fun drag(x: Float, y: Float, now: Double): Boolean {
        if (!pressed || gone) return false
        this.x = x
        if (y < bar(now).top - AWAY) {
            gone = true
            drop(now)
            return false
        }
        if (!holding && !small && abs(x - downX) > SLOP) hold(now)
        if (!holding) return false
        follow(now)
        return over != item(x).also { over = it }
    }

    /** Com o dedo lá, em cada frame: ao fim de um instante parado também é pegar na lente. true: foi agora. */
    fun linger(now: Double): Boolean {
        if (!pressed || gone || holding || small || now - downAt < HOLD) return false
        hold(now)
        return true
    }

    /**
     * Largou-a: o separador escolhido (o mesmo em que se está também conta), ou -1 se nenhum. Encolhida, tocar só a abre.
     * (A página muda quem chama, com [go].)
     */
    fun release(now: Double): Int {
        val was = pressed && !gone
        pressed = false
        if (!was) return -1
        if (small) {
            open(now)
            return -1
        }
        over = item(x)
        drop(now, over)
        return over
    }

    /** O sistema ficou com o dedo. */
    fun cancel(now: Double) {
        pressed = false
        drop(now)
    }

    private fun hold(now: Double) {
        holding = true
        over = item(x)
        if (!still) big.go(1f, GROW, GROW_DAMPING, now)
        follow(now)
    }

    /** A cápsula volta ao tamanho dela, no separador [to]. */
    private fun drop(now: Double, to: Int = page) {
        val had = holding
        holding = false
        if (big.to != 0f) big.go(0f, GROW, GROW_DAMPING, now)
        if (had) move(at, to.toFloat(), now)
    }

    private fun follow(now: Double) {
        val to = ((reading(x) - SIDE - INSET) / cell - 0.5f).coerceIn(0f, count - 1f)
        if (still) at.snap(item(x).toFloat()) else at.go(to, FOLLOW, 1f, now)
    }

    /** O separador por baixo de [x]. */
    private fun item(x: Float): Int = ((reading(x) - SIDE - INSET) / cell).toInt().coerceIn(0, count - 1)

    /** Contado do lado por onde se começa a ler. */
    private fun reading(x: Float): Float = if (rtl) width - x else x

    private fun move(what: Moving, to: Float, now: Double) {
        if (still) what.snap(to) else what.go(to, SPRING, SPRING_DAMPING, now)
    }

    // ---- Onde está cada coisa ----

    private val full get() = width - 2 * SIDE
    private val cell get() = ((full - 2 * INSET) / count).coerceAtLeast(1f)

    /** Quanto já encolheu: 0 toda, 1 só o botão. (A mola passa um pouco do sítio.) */
    fun shrunk(now: Double): Float = shrunk.value(now)

    /** Quanto a cápsula já é uma lente. */
    fun held(now: Double): Float = big.value(now)

    /** O separador com a cor de destaque: o que está debaixo da cápsula. */
    fun lit(now: Double): Int = if (small) page else at.value(now).roundToInt().coerceIn(0, count - 1)

    /** A barra, um pouco mais comprida enquanto o dedo tem a lente. Os cantos dela são sempre metade da altura. */
    fun bar(now: Double): Spot {
        val k = shrunk(now)
        val height = mix(HEIGHT, BUTTON, k)
        val more = SWELL * held(now)
        return turned(SIDE - more, bottom - height, mix(full, BUTTON, k) + 2 * more, height)
    }

    /**
     * Onde fica uma janela com [width] por [height] num dos cantos da página: em cima, a [head] do cimo dela; em baixo, por cima da barra ou, encolhida, por
     * cima do botão ou ao lado dele.
     */
    fun corner(left: Boolean, top: Boolean, width: Float, height: Float, head: Float, now: Double): Spot {
        val k = shrunk(now)
        val over = if (left != rtl) mix(HEIGHT, BUTTON, k) + GAP else mix(HEIGHT + GAP, 0f, k)
        return Spot(if (left) SIDE else this.width - SIDE - width, if (top) head else bottom - over - height, width, height)
    }

    /** O lugar do separador [i]; encolhida, todos vão para o meio do botão. */
    fun tab(i: Int, now: Double): Spot {
        val k = shrunk(now)
        val height = mix(HEIGHT, BUTTON, k)
        return turned(SIDE + mix(INSET + i * cell, BUTTON / 2 - cell / 2, k), bottom - height, cell, height)
    }

    /** Quanto se vê do separador [i]: a encolher só fica o da página. */
    fun tabSeen(i: Int, now: Double): Float = if (i == lit(now)) 1f else (1 - shrunk(now) * 2.4f).coerceIn(0f, 1f)

    /** Quanto se vê dos nomes deles, e quanto o ícone desce para o meio, sem o nome por baixo (0 a 1). */
    fun wordSeen(now: Double): Float = (1 - shrunk(now) * 2.2f).coerceIn(0f, 1f)
    fun iconDown(now: Double): Float = shrunk(now)

    /** A cápsula do separador em que se está, ou a lente; e quanto se vê dela. */
    fun lens(now: Double): Spot {
        val more = held(now)
        val height = mix(HEIGHT, BUTTON, shrunk(now))
        val left = SIDE + INSET + at.value(now) * cell - LENS_SIDE * more
        return turned(left, bottom - height + INSET - LENS_UP * more, cell + 2 * LENS_SIDE * more, height - 2 * INSET + 2 * LENS_UP * more)
    }

    fun lensSeen(now: Double): Float = (1 - shrunk(now) * 3).coerceIn(0f, 1f)

    private fun turned(left: Float, top: Float, width: Float, height: Float) = Spot(if (rtl) this.width - left - width else left, top, width, height)

    /** Nada se mexe, e o dedo não está à espera de pegar na lente. */
    fun rests(now: Double): Boolean =
        !(pressed && !gone && !holding && !small) && shrunk.rests(now, 0.0008f) && at.rests(now, 0.0008f) && big.rests(now, 0.002f)

    companion object {
        /** A barra: dos lados, a altura, e a cápsula por dentro dela. */
        const val SIDE = 14f
        const val HEIGHT = 64f
        const val INSET = 4f

        /** O fim dela, acima do fim do ecrã. */
        const val BOTTOM = 20f

        /** Encolhida; e o que fica entre ela e o canal em pequeno. */
        const val BUTTON = 54f
        const val GAP = 10f

        /** Os cantos de cima: por baixo do que as páginas têm no cimo (o título, os botões, a procura, as horas do guia). */
        const val HEAD = 104f

        /**
         * O que a página tem de deixar livre no fim: a barra, e o canal em pequeno, com [window] de altura, quando está num canto de baixo (0: não está). (O
         * mesmo, encolhida ou não: senão a página saltava.)
         */
        fun room(window: Float): Float = BOTTOM + HEIGHT + GAP + if (window > 0f) window + GAP else 0f

        /** Quanto a lente cresce para cada lado, e para cima e para baixo (como a do iPhone); e a barra, em cada ponta, com ela. */
        const val LENS_SIDE = 10f
        const val LENS_UP = 12f
        const val SWELL = 7f

        /** Quanto se anda na página até a barra mudar, quanto ela tem de ter para isso, e onde é o princípio. */
        const val STEP = 24f
        const val ROOM = 72f
        private const val TOP = 1f

        /** Quanto o dedo anda, ou espera (s), até pegar na lente; e quanto sobe acima da barra até a largar sem escolher nada. */
        const val SLOP = 8f
        const val HOLD = 0.22
        const val AWAY = 60f

        /** A mola de tudo o que muda de sítio, a de a lente crescer, e o quanto ela se atrasa do dedo. */
        const val SPRING = 0.42f
        const val SPRING_DAMPING = 0.80f
        private const val GROW = 0.30f
        private const val GROW_DAMPING = 0.72f
        private const val FOLLOW = 0.09f
    }
}
