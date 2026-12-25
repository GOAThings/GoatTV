package cc.slokker.itv.ui.lists

import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.ramp
import cc.slokker.itv.ui.lists.Moving.Companion.smooth
import cc.slokker.itv.ui.lists.Moving.Companion.spring
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

/**
 * A ilha ao lado (a lista de canais "island"): uma cápsula preta com os logótipos e, do canal escolhido, uma gota com o que ele é e o que
 * lá está a dar. Uma só forma, que corre de uma coisa para a outra: sai de um ponto, abre-se, e no OK dobra-se para dentro da gota, que voa
 * para o cimo do ecrã e passa a ser a ilha dos avisos ([IslandFlight]).
 *
 * Aqui está tudo o que se mexe, igual em todas as apps: a cada uma, só o desenho. As medidas são as do desenho, num ecrã com 1280 de
 * largura e [screen] de altura, contadas da esquerda (em árabe a app espelha-as); as horas são em segundos.
 */
class SideIsland : ListMotion {
    /** A altura do ecrã nas medidas do desenho (menos de 720 com a interface em grande). */
    override var screen = 720f

    /** A altura da gota: cresce com o texto em grande. */
    var dropHeight = DROP

    /** A altura de um grupo na lista deles: também. */
    var rowHeight = ROW

    /** Quantos canais tem a lista: com poucos, a cápsula só tem a altura deles. */
    override var count = Int.MAX_VALUE

    /** Animações desligadas no aparelho: nada se mexe, só aparece e desaparece ([alpha]). */
    override var still = false
        set(value) {
            field = value
            ask.still = value
        }

    /** A gota cresce até caberem nela as listas de favoritos do canal ([askLength]: o que ela sai da cápsula, para o nome caber). */
    override val ask = ListAsk()
    var askLength = ASK

    /** A largura do painel do guia de um canal. */
    var guideWidth = 560f

    /** Quantas filas de botões há ao pé dos grupos; 0: em vez deles há um título por cima das linhas ([titleY]) e uma ajuda ao fundo ([hintY]). */
    override var footRows = 1

    /** Onde vai a roda: a posição (ver [ListWheel]) que está no meio. */
    private val wheel = Moving()
    private val open = Moving()
    private val grown = Moving()

    /** A altura da cápsula dos canais. */
    private val high = Moving(HEIGHT)
    private val folded = Moving()
    private val drop = Moving()
    private val wide = Moving()
    private val shade = Moving()

    /** A gota cresce até ser o painel do guia do canal. */
    private val aside = Moving()

    /** Quanto a lista dos grupos já andou. */
    private val scroll = Moving()
    private val group = Moving()
    private val all = Moving(1f)

    /** Quanto se vê do que a cápsula tem (os logótipos ou os grupos) e das palavras da gota. */
    private val inside = Moving()
    private val spoken = Moving()

    /** Se a cápsula tem (ou vai ter) linhas de palavras em vez dos canais, e quando mudou de uma coisa para a outra. */
    private var named = false
    private var turnedAt = FAR

    private var bornAt = FAR
    private var stepAt = FAR
    private var chosenAt = FAR
    private var fast = false
    private var way = 1f
    private var closing = false

    /** A fechar, ou já fechada. */
    val closed: Boolean get() = open.to == 0f

    /** Quando a gota levanta voo, depois do OK. */
    val fliesAt: Double get() = chosenAt + FOLD

    /** Abre no canal da posição [at]; [words]: a largura das palavras dele. */
    override fun open(at: Int, words: Float, now: Double) {
        wheel.snap(at.toFloat())
        folded.snap(0f)
        wide.snap(0f)
        aside.snap(0f)
        bornAt = now
        stepAt = FAR
        chosenAt = FAR
        turnedAt = FAR
        named = false
        closing = false
        high.snap(needed)
        if (still) {
            all.snap(0f)
            all.ease(1f, STILL, now)
            listOf(open, grown, shade, inside, spoken).forEach { it.snap(1f) }
            drop.snap(length(words))
            bornAt = FAR
            return
        }
        // (Podem ter-se ligado as animações entretanto.)
        all.snap(1f)
        open.go(1f, 0.42f, 0.78f, now)
        grown.go(1f, 0.52f, 0.80f, now, after = 0.10)
        shade.go(1f, 0.42f, 1f, now)
        drop.go(length(words), 0.50f, 0.70f, now, after = 0.22)
        inside.snap(1f)
        spoken.snap(0f)
        spoken.ease(1f, 0.24f, now, after = 0.34)
    }

    /** Fecha para onde saiu. */
    override fun close(now: Double) {
        if (closed) return
        closing = true
        if (still) {
            all.ease(0f, STILL, now)
            open.ease(0f, 0.001f, now, after = STILL.toDouble())
            return
        }
        ask.close(now)
        spoken.ease(0f, 0.10f, now)
        aside.go(0f, 0.36f, 1f, now)
        drop.go(0f, 0.30f, 1f, now)
        inside.ease(0f, 0.20f, now, after = 0.02)
        grown.go(0f, 0.36f, 1f, now, after = 0.03)
        wide.go(0f, 0.36f, 1f, now)
        open.go(0f, 0.34f, 1f, now, after = 0.12)
        shade.go(0f, 0.40f, 1f, now)
    }

    /** Outro canal no meio. [run]: com a tecla carregada (as palavras mudam logo, sem se cruzarem). */
    override fun step(to: Int, words: Float, now: Double, run: Boolean) {
        way = if (to >= wheel.to) 1f else -1f
        fast = run
        stepAt = now
        if (still) {
            wheel.snap(to.toFloat())
            if (drop.to > 0f) drop.snap(length(words))
            return
        }
        if (run) wheel.go(to.toFloat(), 0.20f, 1f, now) else wheel.go(to.toFloat(), 0.36f, 0.84f, now)
        if (drop.to > 0f) drop.go(length(words), if (run) 0.30f else 0.44f, if (run) 1f else 0.72f, now)
    }

    /** As palavras do canal que está no meio mudaram de tamanho (chegou o guia dele). */
    override fun fit(words: Float, now: Double) {
        if (drop.to > 0f && drop.to != length(words)) if (still) drop.snap(length(words)) else drop.go(length(words), 0.44f, 0.80f, now)
    }

    /**
     * A mesma cápsula fica mais larga, com os grupos em palavras, e a gota recolhe-se; ou volta aos logótipos, com o canal da posição [at] no
     * meio e as palavras dele ([words]).
     */
    override fun groups(on: Boolean, at: Int, words: Float, now: Double) {
        if (!on) wheel.snap(at.toFloat())
        // O que lá está sai antes de o outro chegar (se já se vê alguma coisa).
        turnedAt = if (on != named && !still && open.value(now) > 0.5f) now else FAR
        named = on
        stepAt = FAR
        high.snap(needed)
        if (still) {
            wide.snap(if (on) 1f else 0f)
            drop.snap(if (on) 0f else length(words))
            spoken.snap(if (on) 0f else 1f)
            return
        }
        bornAt = now
        if (on) {
            wide.go(1f, 0.52f, 0.80f, now)
            spoken.ease(0f, 0.10f, now)
            drop.go(0f, 0.34f, 1f, now)
        } else {
            wide.go(0f, 0.46f, 0.84f, now)
            drop.go(length(words), 0.50f, 0.74f, now, after = 0.12)
            spoken.ease(1f, 0.22f, now, after = 0.22)
        }
    }

    /** O grupo escolhido é o [index] de [count]; [jump]: acabou de abrir, já nesse sítio. */
    override fun group(index: Int, count: Int, now: Double, jump: Boolean) {
        val room = rowsBottom - rowsTop
        val most = (count * rowHeight - room).coerceAtLeast(0f)
        val to = ((index + 0.5f) * rowHeight - room / 2).coerceIn(0f, most)
        if (jump || still) {
            scroll.snap(to)
            group.snap(index.toFloat())
        } else {
            scroll.go(to, 0.36f, 0.90f, now)
            group.go(index.toFloat(), 0.22f, 1f, now)
        }
    }

    /** A gota cresce até ser o guia do canal ([guideWidth]), ou volta a ser a gota. */
    override fun guide(on: Boolean, now: Double) {
        if (still) {
            aside.snap(if (on) 1f else 0f)
            spoken.snap(if (on) 0f else 1f)
            return
        }
        aside.go(if (on) 1f else 0f, if (on) 0.52f else 0.42f, if (on) 0.86f else 1f, now)
        if (on) spoken.ease(0f, 0.12f, now) else spoken.ease(1f, 0.20f, now, after = 0.16)
    }

    /** A posição muda sem se ver: os canais da lista são outros. */
    override fun jump(at: Int, now: Double) {
        wheel.snap(at.toFloat())
        if (still) high.snap(needed) else high.go(needed, 0.46f, 0.84f, now)
    }

    /** As linhas de palavras são outras (das listas de canais para as opções de uma, por exemplo). */
    override fun renew(now: Double) {
        if (still) return
        turnedAt = now - TURN
        bornAt = now - TURN
    }

    /** OK: tudo se dobra para dentro da gota, que levanta voo em [fliesAt]. */
    override fun choose(now: Double) {
        chosenAt = now
        // Acaba de se dobrar no instante em que ela levanta voo.
        folded.go(1 / Moving.spring(FOLD - 0.03, 0.30f, 1f), 0.30f, 1f, now, after = 0.03)
        shade.ease(0f, 0.45f, now)
    }

    /** A gota já voou: daqui não se desenha mais nada. */
    override fun gone() {
        listOf(open, grown, folded, drop, wide, shade, inside, spoken, aside).forEach { it.snap(0f) }
        ask.gone()
        chosenAt = FAR
        stepAt = FAR
        turnedAt = FAR
        named = false
        closing = false
    }

    /** Nada se mexe: não é preciso voltar a desenhar. */
    override fun rests(now: Double): Boolean =
        listOf(open, grown, folded, wide, shade, inside, spoken, wheel, aside, group, all).all { it.rests(now, 0.002f) } &&
            listOf(drop, scroll, high).all { it.rests(now, 0.3f) } && ask.rests(now) && now - stepAt > 0.9 && now - bornAt > 0.9 && now - chosenAt > 0.9

    // ---- Onde está cada coisa ----

    /** Quanto se vê de tudo: 1, menos quando as animações estão desligadas. */
    fun alpha(now: Double): Float = all.value(now).coerceIn(0f, 1f)

    /** Quanto escurece o lado do ecrã onde a lista está. */
    fun shade(now: Double): Float = shade.value(now).coerceIn(0f, 1f)

    /** O meio, de cima a baixo. */
    val centre: Float get() = screen / 2

    /** A altura da cápsula com os grupos, e a do guia ao lado dela. */
    val tall: Float get() = min(HEIGHT, screen - 2 * EDGE)

    /** A que os canais pedem: de um só, a da gota; dos que não chegam para encher a roda, até ao último de cada lado. */
    private val needed: Float
        get() = when {
            count <= 1 -> dropHeight
            ListWheel.endless(count) -> tall
            else -> min(tall, 2 * (tileY((count - 1).toFloat()) + TILE_HEIGHT / 2 + TILE_ROOM))
        }

    /** A cápsula está dobrada até à altura da gota (a abrir, e no OK): as duas são uma forma só, com uma sombra só. */
    fun folded(now: Double): Boolean = !words(now) && !guideSeen(now) && height(now) - dropHeight < FOLDED

    /** A cápsula: já se vê alguma coisa dela. */
    fun seen(now: Double): Boolean = open.value(now) > 0.01f

    fun width(now: Double): Float = mix(WIDTH, GROUPS, wide.value(now)) * open.value(now).coerceIn(0f, 1.06f)

    fun left(now: Double): Float {
        val o = open.value(now)
        val full = mix(WIDTH, GROUPS, wide.value(now))
        return LEFT + (full - width(now)) * WIDTH / full / 2 - (1 - o.coerceIn(0f, 1f)) * 70
    }

    fun height(now: Double): Float {
        val o = open.value(now)
        // Com os grupos ou com o guia ao lado (ou a gota já grande), fica inteira também para poucos canais.
        val full = mix(high.value(now), tall, maxOf(wide.value(now), aside.value(now), ask.value(now).coerceIn(0f, 1f)))
        val h = mix(mix(WIDTH, full, grown.value(now)), dropHeight, folded.value(now).coerceAtMost(1f))
        val w = WIDTH * o.coerceIn(0f, 1.06f)
        return maxOf(w * (if (h < WIDTH) h / WIDTH else 1f), h * o.coerceIn(0f, 1f))
    }

    /** Os cantos dela: redonda de todo enquanto é estreita. */
    fun radius(now: Double): Float = min(width(now), min(height(now), WIDTH)) / 2

    /** Quanto a gota sai da cápsula; menos do que 2 não se desenha. */
    fun dropLength(now: Double): Float =
        (mix(drop.value(now), askLength, ask.value(now)) - (if (fast) 0f else 22 * bump(now - stepAt)) - 10 * bump(now - chosenAt)).coerceAtLeast(0f)

    /** A altura dela, quanto o meio dela desce (com as listas de favoritos, para o nome não subir tanto) e os cantos. */
    fun dropTall(now: Double): Float = mix(dropHeight, ask.height, ask.value(now)).coerceAtLeast(1f)
    fun dropDown(now: Double): Float = askDown * ask.value(now)
    fun dropRadius(now: Double): Float = min(mix(dropHeight / 2, ASK_RADIUS, ask.value(now).coerceIn(0f, 1f)), dropTall(now) / 2)
    private val askDown: Float get() = min(ASK_DOWN, ((askRoom - ask.height) / 2).coerceAtLeast(0f))

    /** A mais alta que ela pode ser, sem sair do lado a direito da cápsula. */
    val askRoom: Float get() = tall - WIDTH - 2 * ASK_FILLET

    /** O raio dos cantos de dentro, onde a gota sai da cápsula (ver [SoftJoin]). */
    fun fillet(now: Double): Float = mix(44f, 26f, (dropLength(now) / 200).coerceIn(0f, 1f))

    /** Em quanto se apagam as pontas da cápsula (não quando os canais cabem todos). */
    fun fade(now: Double): Float = if (needed < tall) 8f else mix(8f, 74f, ((height(now) - dropHeight) / 200).coerceIn(0f, 1f))

    /** A cápsula está aberta de todo: os logótipos à volta do meio não chegam às pontas dela. */
    fun whole(now: Double): Boolean = height(now) > high.to - 4 && folded.value(now) < 0.01f

    /** Veem-se as linhas de palavras (os grupos), e não os canais. */
    fun words(now: Double): Boolean = named != (now < turnedAt + TURN)

    /** Quanto se vê do que a cápsula tem. */
    private fun content(now: Double): Float =
        inside.value(now).coerceIn(0f, 1f) * (if (now < turnedAt + TURN) 1 - ramp(turnedAt, turnedAt + TURN, now) else ramp(turnedAt + TURN, turnedAt + TURN + 0.24, now))

    /** Com a tecla carregada: a roda corre, e a gota diz o canal que vai passando no meio, sem animar as palavras. */
    val running: Boolean get() = fast

    /** A posição da roda que está no meio (com vírgulas enquanto roda). */
    fun position(now: Double): Float = wheel.value(now)

    /** Um logótipo a [d] posições do meio: quanto abaixo dele está, o tamanho e quanto se vê. */
    fun tileY(d: Float): Float = d * PITCH + sign(d) * min(abs(d), 1f) * ROOM

    fun tileScale(d: Float, now: Double): Float {
        val near = smooth(1 - abs(d))
        return (mix(0.3f, 1f, born(d, now)) * mix(SMALL, LARGE, near) * (1 - 0.10f * (if (abs(d) < 0.5f) bump(now - chosenAt) else 0f))).coerceAtLeast(0.01f)
    }

    fun tileAlpha(d: Float, now: Double): Float {
        val a = abs(d)
        val left = if (a > 0.5f) 1 - folded.value(now).coerceIn(0f, 1f) else 1f
        return born(d, now).coerceIn(0f, 1f) * (REACH - a).coerceIn(0f, 1f) * left * mix(0.90f, 1f, smooth(1 - a)) * content(now)
    }

    // ---- Os grupos ----

    /** Onde a lista deles começa e acaba, contado do cimo do ecrã: por baixo ficam os botões redondos. */
    val rowsTop: Float get() = centre - tall / 2 + 30 + (if (footRows == 0) TITLE else 0f)
    val rowsBottom: Float get() = if (footRows == 0) centre + tall / 2 - 30 - TITLE else footTop - 6

    /** Onde se escrevem o título das linhas e a ajuda, quando não há botões. */
    val titleY: Float get() = centre - tall / 2 + 30 + TITLE / 2
    val hintY: Float get() = centre + tall / 2 - 30 - TITLE / 2
    private val footTop: Float get() = centre + tall / 2 - FOOT_MARGIN - footRows * BUTTON - (footRows - 1) * BUTTON_GAP - CAPTION

    /** O meio do grupo [index] de [count], de cima a baixo; os poucos que cabem ficam todos ao centro. */
    fun rowY(index: Int, count: Int, now: Double): Float {
        val spare = if (footRows == 0) 0f else ((rowsBottom - rowsTop - count * rowHeight) / 2).coerceAtLeast(0f)
        return rowsTop + spare + (index + 0.5f) * rowHeight - scroll.value(now)
    }

    /** Quanto o grupo [index] é o escolhido: 1 em cheio, 0 qualquer outro. */
    fun chosen(index: Int, now: Double): Float = smooth(1 - abs(index - group.value(now)))

    /** Quanto se vê dele: nas pontas da lista apaga-se, se houver mais para esse lado. */
    fun rowAlpha(index: Int, count: Int, now: Double): Float {
        val y = rowY(index, count, now)
        val up = ((y - rowsTop + rowHeight / 4) / (rowHeight * 0.75f)).coerceIn(0f, 1f)
        val down = ((rowsBottom + rowHeight / 4 - y) / (rowHeight * 0.75f)).coerceIn(0f, 1f)
        return born((index - group.to) / 2, now).coerceIn(0f, 1f) * mix(0.60f, 1f, chosen(index, now)) * up * down * content(now)
    }

    /** O meio de um botão redondo: o [i] dos [count] da fila [row], a contar da esquerda da cápsula e do cimo do ecrã. */
    fun buttonX(i: Int, count: Int): Float = GROUPS / 2 + (i - (count - 1) / 2f) * (BUTTON + BUTTON_GAP)
    fun buttonY(row: Int): Float = footTop + CAPTION + BUTTON / 2 + row * (BUTTON + BUTTON_GAP)

    /** Onde se escreve o nome do botão escolhido. */
    val captionY: Float get() = footTop + CAPTION / 2 - 4

    /** Quanto se vê dos botões (ou do título e da ajuda). */
    fun footAlpha(now: Double): Float = wide.value(now).coerceIn(0f, 1f) * content(now)

    // ---- O guia do canal: a gota que cresceu ----

    /** Já não é uma gota. */
    fun guideSeen(now: Double): Boolean = aside.value(now) > 0.002f

    fun guideLeft(now: Double): Float = left(now) + width(now) + mix(-1f, GUIDE_GAP, smooth((aside.value(now) - 0.10f) / 0.6f))
    fun guideRight(now: Double): Float = mix(LEFT + WIDTH + dropLength(now), LEFT + WIDTH + GUIDE_GAP + guideWidth, aside.value(now))
    fun guideHeight(now: Double): Float = mix(dropHeight, tall, aside.value(now))
    fun guideRadius(now: Double): Float = min(mix(dropHeight / 2, GUIDE_RADIUS, aside.value(now)), guideHeight(now) / 2)

    /** Os cantos de dentro desaparecem quando ela se solta da cápsula. */
    fun guideFillet(now: Double): Float = fillet(now) * (1 - smooth(aside.value(now) / 0.16f))

    /** Quanto se vê do que o guia diz: só com a forma quase aberta. */
    fun guideWords(now: Double): Float = smooth((aside.value(now) - 0.55f) / 0.4f)

    /** Os do meio nascem primeiro. (Os que vão sair já cá estavam.) */
    private fun born(d: Float, now: Double): Float = if (closing || now < turnedAt + TURN) 1f else spring(now - bornAt - 0.12 - min(abs(d), 3f) * 0.055, 0.46f, 0.70f)

    /** As palavras do canal que chega, e as do que sai: quanto se veem, e quanto acima ou abaixo do sítio delas estão. */
    fun wordsAlpha(now: Double): Float = said(now) * (if (fast) 1f else if (stepAt == FAR) 1f else ramp(stepAt + 0.05, stepAt + 0.24, now))

    fun wordsY(now: Double): Float = if (fast || stepAt == FAR) 0f else (1 - spring(now - stepAt - 0.03, 0.34f, 0.90f)) * 18 * way

    fun oldAlpha(now: Double): Float = if (fast || stepAt == FAR) 0f else said(now) * (1 - ramp(stepAt, stepAt + 0.13, now))

    fun oldY(now: Double): Float = -ramp(stepAt, stepAt + 0.13, now) * 14 * way

    private fun said(now: Double): Float =
        spoken.value(now).coerceIn(0f, 1f) * (if (chosenAt == FAR) 1f else 1 - ramp(fliesAt - 0.10, fliesAt + 0.06, now))

    private fun length(words: Float): Float = WORDS + words + END

    companion object {
        /** A cápsula. */
        const val LEFT = 36f
        const val WIDTH = 118f
        const val HEIGHT = 616f

        /** Com os grupos. */
        const val GROUPS = 336f

        /** O que fica por cima e por baixo dela, num ecrã baixo. */
        const val EDGE = 52f

        /** Um logótipo, os cantos dele, e a distância entre dois. */
        const val TILE_WIDTH = 82f
        const val TILE_HEIGHT = 56f
        const val TILE_RADIUS = 16f
        const val PITCH = 87f
        const val LARGE = 1.17f
        const val SMALL = 0.93f
        private const val ROOM = 9f

        /** O que sobra dos logótipos à ponta da cápsula, quando são poucos. */
        private const val TILE_ROOM = 40f

        /** Quantos se veem para cada lado do meio. */
        const val REACH = 3.7f

        /** Um grupo; os botões redondos por baixo deles, e o nome do escolhido por cima dos botões. */
        const val ROW = 54f
        const val BUTTON = 50f
        const val BUTTON_GAP = 14f
        const val CAPTION = 38f
        private const val FOOT_MARGIN = 30f
        private const val TITLE = 40f

        /** Em quanto tempo sai o que a cápsula tinha, quando muda dos canais para os grupos ou ao contrário. */
        private const val TURN = 0.10

        /** O painel do guia de um canal. */
        const val GUIDE_GAP = 16f
        const val GUIDE_RADIUS = 37f

        /** A gota: a altura dela, onde começam as palavras depois da cápsula, e o que sobra delas à ponta. */
        const val DROP = 126f
        const val WORDS = 16f
        const val END = 50f

        /** A gota com as listas de favoritos: até onde vai, os cantos, quanto desce, e o que os cantos de dentro lhe tomam da cápsula. */
        const val ASK = 360f
        private const val ASK_RADIUS = 40f
        private const val ASK_DOWN = 32f
        private const val ASK_FILLET = 26f

        /** Do OK até a gota levantar voo. */
        const val FOLD = 0.28

        private const val FAR = -1e6
        private const val STILL = 0.15f

        /** Quanto a cápsula ainda pode ser mais alta do que a gota para já contar como dobrada. */
        private const val FOLDED = 8f


        /** Um toque: afunda e volta. */
        fun bump(t: Double): Float = if (t <= 0 || t > 1.5) 0f else (exp(-t * 8) * sin(min(t * 15, PI))).toFloat()
    }
}
