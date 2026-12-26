package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.smooth
import kotlin.math.abs

/**
 * O leitor do telemóvel a ir com o dedo: puxado para baixo fica pequeno, por cima dos separadores; puxado de lá para cima (ou com um toque) volta a ser
 * grande. A imagem vai de um sítio ao outro, o que está por baixo dela apaga-se, e por trás aparece a página de onde se veio. Deitado, em ecrã inteiro,
 * puxar só sai dele: é o mesmo, com o sítio "pequeno" onde quem desenha quiser que a imagem vá.
 *
 * Aqui estão só os sítios e os movimentos, iguais nos dois telemóveis, nas medidas de quem desenha e com as horas em segundos. O caminho ([way]) é o que
 * o meio da imagem anda de grande a pequena: assim ela vai mesmo com o dedo.
 */
class PlayerPull(small: Boolean = false) {
    /** Com as animações reduzidas no sistema a imagem vai na mesma com o dedo, mas ao largar já está no fim. */
    var still = false

    /** Quanto já está pequena: 0 grande, 1 pequena. */
    private val at = Moving(if (small) 1f else 0f)

    /** Onde estava quando o dedo lhe pegou, e se ainda a tem. */
    private var from = 0f
    var held = false
        private set

    /** Está pequena, ou vai para lá. Com o dedo nela, é a de quando ele lhe pegou. */
    var small = small
        private set

    /** O dedo pegou nela, também a meio do caminho: fica onde está. */
    fun grab(now: Double) {
        from = at.value(now).coerceIn(0f, 1f)
        at.snap(from)
        held = true
    }

    /** O dedo já andou [by] desde que lhe pegou (para baixo é mais). */
    fun drag(by: Float, way: Float) {
        if (held && way > 0f) at.snap((from + by / way).coerceIn(0f, 1f))
    }

    /**
     * Largou-a, a andar a [speed] por segundo (para baixo é mais). Um quarto do caminho, ou um piparote, chega para ela seguir; senão volta para onde
     * estava. true: fica pequena.
     */
    fun drop(speed: Float, way: Float, now: Double): Boolean {
        if (!held) return small
        val fast = if (way > 0f) speed / way else 0f
        val done = at.value(now)
        go(if (abs(fast) > FLICK) fast > 0f else if (small) done > 1 - ENOUGH else done > ENOUGH, now, fast)
        return small
    }

    /** Com um botão ou um toque; [fast]: a velocidade com que já vai, em caminhos por segundo. */
    fun go(small: Boolean, now: Double, fast: Float = 0f) {
        held = false
        this.small = small
        val to = if (small) 1f else 0f
        if (still) at.snap(to) else at.fling(to, SLIDE, SLIDE_DAMPING, now, fast.coerceIn(-FASTEST, FASTEST))
    }

    /** Já lá está, sem se mexer (abriu-se um canal, rodou-se o telemóvel). */
    fun snap(small: Boolean) {
        held = false
        this.small = small
        at.snap(if (small) 1f else 0f)
    }

    // ---- Onde está cada coisa ----

    /** Quanto já está pequena. Largada com força passa um pouco do sítio, e volta: muito pouco, que por baixo há botões. */
    fun value(now: Double): Float {
        val v = at.value(now)
        return if (v > 1f) 1f + (v - 1f) * PAST else if (v < 0f) v * PAST else v
    }

    /** A imagem, entre onde está grande e onde está pequena. */
    fun picture(big: Spot, small: Spot, now: Double): Spot {
        val k = value(now)
        val width = mix(big.width, small.width, k)
        val height = mix(big.height, small.height, k)
        return Spot(mix(big.left + big.width / 2, small.left + small.width / 2, k) - width / 2, mix(big.top + big.height / 2, small.top + small.height / 2, k) - height / 2, width, height)
    }

    /** Quanto se vê da página do canal (o que está por baixo da imagem, e o fundo): por trás dela está a de onde se veio. */
    fun page(now: Double): Float = 1 - smooth(value(now) / PAGE)

    /** O tamanho da página de trás: vem de um pouco mais longe. */
    fun behind(now: Double): Float = mix(FAR_AWAY, 1f, value(now).coerceIn(0f, 1f))

    /** Quanto se vê do que acompanha a imagem em pequena (a sombra, a pausa, o X). */
    fun bar(now: Double): Float = smooth((value(now) - BAR) / (1 - BAR))

    /** Os cantos da imagem pequena, a meio do caminho. */
    fun round(round: Float, now: Double): Float = round * value(now).coerceIn(0f, 1f)

    /** Nada se mexe. */
    fun rests(now: Double): Boolean = !held && at.rests(now, 0.0004f)

    companion object {
        /** Quanto do caminho chega, e a partir de quantos caminhos por segundo é um piparote. */
        const val ENOUGH = 0.25f
        const val FLICK = 0.9f
        private const val FASTEST = 9f
        private const val SLIDE = 0.40f
        private const val SLIDE_DAMPING = 0.90f
        private const val PAST = 0.12f
        private const val PAGE = 0.62f
        private const val FAR_AWAY = 0.95f
        private const val BAR = 0.55f

        /** Quanto o dedo anda até se perceber o que quer (dp). */
        const val SLOP = 10f

        /** O caminho entre os dois sítios da imagem. */
        fun way(big: Spot, small: Spot): Float = small.top + small.height / 2 - big.top - big.height / 2

        /** O dedo vai para cima ou para baixo (puxar), e não para um dos lados (mudar de canal). */
        fun upright(dx: Float, dy: Float): Boolean = abs(dy) > abs(dx)

        /**
         * Deslizou-se [dx] para um lado, numa imagem com [width], a largar a [speed] por segundo: o canal a seguir (1), o de antes (−1), ou nenhum (0). Para a
         * esquerda é o a seguir, como quem muda de página; em árabe ([rtl]) é ao contrário.
         */
        fun channel(dx: Float, speed: Float, width: Float, rtl: Boolean): Int {
            if (width <= 0f) return 0
            val fast = speed / width
            val side = if (abs(fast) > FLICK && fast * dx > 0f) fast else if (abs(dx) > width * ENOUGH) dx else return 0
            return if ((side < 0f) != rtl) 1 else -1
        }
    }
}
