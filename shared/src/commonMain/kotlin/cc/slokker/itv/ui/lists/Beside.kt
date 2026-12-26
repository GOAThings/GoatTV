package cc.slokker.itv.ui.lists

import cc.slokker.itv.ui.lists.Moving.Companion.bump
import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.ramp
import cc.slokker.itv.ui.lists.Moving.Companion.smooth
import cc.slokker.itv.ui.lists.Moving.Companion.spring
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * O tema "ao lado da imagem": as linhas em preto, ao pé da imagem do canal. A do meio é a escolhida e cresce; as outras apagam-se para as pontas.
 * Igual para os canais, os grupos, o guia de um canal e as definições, e igual em todas as apps.
 *
 * As medidas são as do desenho, num ecrã com 1280 de largura, contadas da esquerda (em árabe a app espelha-as); as horas são em segundos. [d]: a
 * quantas posições do meio está uma linha.
 */
abstract class BesideLines {
    /** A altura do ecrã (menos de 720 com a interface em grande), e a largura: 1280, ou menos (as linhas ficam maiores e a imagem com o que sobra). */
    var screen = 720f
    var wide = 1280f

    /** Animações desligadas no aparelho: nada se mexe, só aparece e desaparece. */
    var still = false

    val centre: Float get() = screen / 2

    /** Onde fica a imagem: a mesma forma do ecrã, em cima, com lugar por baixo para o que se diz do escolhido. */
    val pictureWide: Float get() = wide - LEFT - EDGE
    val pictureHigh: Float get() = pictureWide * screen / wide

    /** Por baixo dela: onde começam as imagens dos programas, e as palavras. */
    val cardsTop: Float get() = TOP + pictureHigh + 26
    val wordsTop: Float get() = TOP + pictureHigh + 40

    /** Quanto uma linha é a escolhida. */
    fun near(d: Float): Float = smooth(1 - abs(d))
    fun rowY(d: Float): Float = centre + d * PITCH + sign(d) * min(abs(d), 1f) * GAP
    fun tileAlpha(d: Float): Float = mix(0.86f, 1f, near(d))
    fun tileScale(d: Float): Float = mix(0.94f, LARGE, near(d))

    /** O nome: [most] é o tamanho com que cabe quando é o escolhido (1, ou menos num nome comprido). */
    fun nameScale(d: Float, most: Float): Float = mix(SMALL, most.coerceAtLeast(SMALL), near(d))
    fun nameAlpha(d: Float): Float = mix(0.72f, 1f, near(d))
    fun nameY(d: Float): Float = rowY(d) - NAME_UP * near(d)

    /** O que está por baixo do nome do escolhido. */
    fun moreAlpha(d: Float): Float = ((near(d) - 0.45f) / 0.55f).coerceIn(0f, 1f)
    fun moreY(d: Float): Float = rowY(d) - 2 + (1 - moreAlpha(d)) * 10 * (if (d < 0) -1 else 1)

    /** Quanto se vê de uma linha pelo sítio dela: tudo no meio, nada nas pontas do ecrã. */
    fun edge(d: Float): Float {
        val y = rowY(d)
        return ((y - 14) / 136).coerceIn(0f, 1f) * ((screen - 14 - y) / 136).coerceIn(0f, 1f) * (REACH - abs(d)).coerceIn(0f, 1f)
    }

    companion object {
        /** A imagem: onde começa, as margens do outro lado e de cima, e os cantos. */
        const val LEFT = 476f
        const val EDGE = 36f
        const val TOP = 36f
        const val ROUND = 24f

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
        const val NAME_WIDTH = 274f

        /** Quanto o nome do escolhido sobe, para caber o que está por baixo. */
        const val NAME_UP = 27f

        /** As imagens dos programas por baixo da do canal: quatro, com [CARD_GAP] entre elas. */
        const val CARDS = 4
        const val CARD_GAP = 16f

        internal const val FAR = -1e6
        internal const val ARRIVE = 0.55f
    }
}

/** As linhas do guia de um canal, ou de uma página das definições. */
class BesideWheel : BesideLines() {
    private val at = Moving()

    fun jump(index: Int) = at.snap(index.toFloat())

    /** [run]: com a tecla carregada. */
    fun to(index: Int, now: Double, run: Boolean) = when {
        still -> at.snap(index.toFloat())
        run -> at.go(index.toFloat(), 0.20f, 1f, now)
        else -> at.go(index.toFloat(), 0.38f, 0.86f, now)
    }

    fun position(now: Double): Float = at.value(now)
    fun rests(now: Double): Boolean = at.rests(now, 0.002f)
}

/**
 * A lista de canais: a imagem do canal encolhe para o lado, sem parar, e as linhas ficam em preto ao pé dela. No OK volta a encher o ecrã, já com o
 * canal novo. Para a esquerda estão os grupos, e a seguir os atalhos.
 */
class Beside : BesideLines() {
    /** O que está no lugar das linhas. */
    private enum class Side { CHANNELS, WORDS, SHORTCUTS }

    /** Quanto a imagem já deu lugar à lista, e quanto a lista já deu ao guia de um canal. */
    private val open = Moving()
    private val aside = Moving()
    private val wheel = Moving()
    private val group = Moving()
    private val pick = Moving()
    private val all = Moving(1f)

    private var side = Side.CHANNELS
    private var before = Side.CHANNELS
    private var turnedAt = FAR
    private var bornAt = FAR
    private var leftAt = FAR
    private var chosenAt = FAR

    /** A lista está fechada, ou a fechar-se; e a imagem fica ao lado mesmo assim, por causa das definições. */
    private var closing = true
    private var kept = false

    /** Abre no canal da posição [at] (ver [ListWheel]). */
    fun open(at: Int, now: Double) {
        wheel.snap(at.toFloat())
        aside.snap(0f)
        side = Side.CHANNELS
        turnedAt = FAR
        leftAt = FAR
        chosenAt = FAR
        closing = false
        bornAt = now
        room(true, now)
    }

    /** Fecha para onde saiu. */
    fun close(now: Double) {
        if (closing) return
        closing = true
        leftAt = now
        if (!still) aside.go(0f, 0.56f, 0.94f, now)
        if (!kept) room(false, now)
    }

    /** As definições também deixam a imagem ao lado: enquanto estão abertas ([on]) ela não volta a encher o ecrã. */
    fun keep(on: Boolean, now: Double) {
        if (kept == on) return
        kept = on
        if (closing) room(on, now)
    }

    private fun room(on: Boolean, now: Double) = when {
        still && on -> {
            val shown = open.to > 0f
            open.snap(1f)
            if (!shown) {
                all.snap(0f)
                all.ease(1f, STILL, now)
            }
            Unit
        }
        still -> {
            all.ease(0f, STILL, now)
            open.ease(0f, 0.001f, now, after = STILL.toDouble())
        }
        // (Podem ter-se ligado as animações entretanto.)
        on -> {
            all.snap(1f)
            open.go(1f, 0.58f, 0.88f, now)
        }
        else -> open.go(0f, 0.56f, 0.94f, now, after = 0.08)
    }

    /** OK num canal. */
    fun choose(now: Double) {
        chosenAt = now
        close(now)
    }

    /** Um canal para cima ou para baixo; [run]: com a tecla carregada. */
    fun step(to: Int, now: Double, run: Boolean) = when {
        still -> wheel.snap(to.toFloat())
        run -> wheel.go(to.toFloat(), 0.20f, 1f, now)
        else -> wheel.go(to.toFloat(), 0.38f, 0.86f, now)
    }

    /** Os canais da lista são outros. */
    fun jump(at: Int) = wheel.snap(at.toFloat())

    /** Dos canais para as linhas de palavras ([on]: os grupos, as listas), ou de volta ao canal da posição [at]. */
    fun words(on: Boolean, at: Int, now: Double) {
        if (!on) wheel.snap(at.toFloat())
        turn(if (on) Side.WORDS else Side.CHANNELS, now)
    }

    /** Dos grupos para os atalhos, ou de volta. */
    fun shortcuts(on: Boolean, now: Double) = turn(if (on) Side.SHORTCUTS else Side.WORDS, now)

    private fun turn(to: Side, now: Double) {
        turnedAt = if (to != side && !still && open.value(now) > 0.5f) now else FAR
        before = side
        side = to
        bornAt = now
    }

    /** As linhas de palavras são outras (das listas de canais para as opções de uma, por exemplo). */
    fun renew(now: Double) {
        before = side
        turnedAt = now - TURN
        bornAt = now - TURN
    }

    /** O grupo escolhido, e o atalho. */
    fun group(index: Int, now: Double, jump: Boolean) = if (jump || still) group.snap(index.toFloat()) else group.go(index.toFloat(), 0.38f, 0.86f, now)
    fun pick(index: Int, now: Double, jump: Boolean) = if (jump || still) pick.snap(index.toFloat()) else pick.go(index.toFloat(), 0.32f, 0.9f, now)

    /** O guia do canal, no lugar da lista. */
    fun guide(on: Boolean, now: Double) = if (still) aside.snap(if (on) 1f else 0f) else aside.go(if (on) 1f else 0f, 0.46f, 1f, now)

    /** Nada se mexe: não é preciso voltar a desenhar. */
    fun rests(now: Double): Boolean =
        listOf(open, aside, all).all { it.rests(now, 0.0005f) } && listOf(wheel, group, pick).all { it.rests(now, 0.002f) } &&
            now - bornAt > 1.1 && now - leftAt > 0.4 && now - chosenAt > 0.9

    // ---- A imagem ----

    /** Há alguma coisa à volta da imagem. */
    fun seen(now: Double): Boolean = open.value(now) > 0.0005f || open.to > 0f

    /** As linhas desta lista veem-se (e não só a imagem ao lado, com as definições). */
    fun listed(now: Double): Boolean = seen(now) && left(now) < 1

    fun pictureX(now: Double): Float = LEFT * open.value(now)
    fun pictureY(now: Double): Float = TOP * open.value(now)
    fun pictureWidth(now: Double): Float = mix(wide, pictureWide, open.value(now))
    fun pictureHeight(now: Double): Float = mix(screen, pictureHigh, open.value(now))
    fun pictureRound(now: Double): Float = ROUND * (open.value(now) * 3).coerceIn(0f, 1f)

    /** Quanto a imagem já está no sítio dela: a cor à volta e o que se diz por baixo chegam com ela. */
    fun around(now: Double): Float = ((open.value(now) - 0.55f) / 0.45f).coerceIn(0f, 1f)

    /** O que se diz por baixo dela do escolhido na lista. */
    fun underAlpha(now: Double): Float = around(now) * (1 - left(now)) * (1 - smooth(aside.value(now) / 0.35f)) * alpha(now)

    // ---- As linhas ----

    /** Com as animações desligadas, o que se vê de tudo. */
    fun alpha(now: Double): Float = all.value(now).coerceIn(0f, 1f)

    private fun shown(now: Double): Side = if (now < turnedAt + TURN) before else side
    fun inChannels(now: Double): Boolean = shown(now) == Side.CHANNELS
    fun inWords(now: Double): Boolean = shown(now) == Side.WORDS
    fun inShortcuts(now: Double): Boolean = shown(now) == Side.SHORTCUTS

    /** A posição que está no meio. */
    fun position(now: Double): Float = if (inChannels(now)) wheel.value(now) else group.value(now)

    /** Quanto está para o lado do sítio dela: entra da esquerda, a do meio primeiro, e sai para lá. (O nome anda mais do que o mosaico, e o resto mais ainda.) */
    fun rowX(d: Float, now: Double): Float = (1 - born(d, now)) * -64 - left(now) * 30 - aside.value(now) * 40
    fun rowAlpha(d: Float, now: Double): Float =
        (born(d, now) * 1.15f).coerceIn(0f, 1f) * (1 - left(now)) * edge(d) * (1 - smooth(aside.value(now) / 0.35f)) * turn(now)

    /** O mosaico do canal, que se encolhe um instante quando se escolhe. */
    fun chosenScale(d: Float, now: Double): Float = tileScale(d) * (1 - 0.08f * (if (abs(d) < 0.5f) bump(now - chosenAt) else 0f))

    private fun left(now: Double) = if (closing) ramp(leftAt + 0.02, leftAt + 0.26, now) else 0f
    private fun turn(now: Double) = if (now < turnedAt + TURN) 1 - ramp(turnedAt, turnedAt + TURN, now) else 1f
    private fun born(d: Float, now: Double) =
        if (still || closing || now < turnedAt + TURN) 1f else spring(now - bornAt - 0.10 - min(abs(d), 4f) * 0.045, ARRIVE, 0.84f)

    /** O nome das listas de canais e a ajuda delas, por cima e por baixo das linhas. */
    fun titleAlpha(now: Double): Float = (1 - left(now)) * (if (now < turnedAt + TURN) turn(now) else ramp(turnedAt + TURN, turnedAt + TURN + 0.24, now))

    // ---- Os atalhos: os da app e, a seguir, os escolhidos nas definições ----

    /** O meio do atalho [i] de [count], em que os escolhidos começam em [own] (igual a [count] se não há nenhum). */
    fun shortcutY(i: Int, count: Int, own: Int): Float {
        val apart = if (own in 1 until count) OWN_GAP else 0f
        val pitch = min(SHORTCUT, (screen - 150 - apart) / max(1, count - 1))
        val tall = pitch * (count - 1) + apart
        return centre - tall / 2 + i * pitch + (if (i >= own) apart else 0f)
    }

    /** O meio do título dos escolhidos. */
    fun ownY(count: Int, own: Int): Float = shortcutY(own, count, own) - SHORTCUT_SIDE / 2 - 19

    /** Quanto o atalho [i] é o escolhido. */
    fun picked(i: Int, now: Double): Float = smooth(1 - abs(i - pick.value(now)))
    fun shortcutX(now: Double): Float = (1 - bornAll(now)) * -44 - left(now) * 30
    fun shortcutAlpha(now: Double): Float = bornAll(now).coerceIn(0f, 1f) * (1 - left(now)) * turn(now)
    private fun bornAll(now: Double) = if (still || closing || now < turnedAt + TURN) 1f else spring(now - bornAt - 0.09, 0.52f, 0.88f)

    // ---- O guia de um canal, no lugar da lista ----

    fun guideX(now: Double): Float = (1 - aside.value(now)) * 44
    fun guideAlpha(now: Double): Float = smooth((aside.value(now) - 0.35f) / 0.5f) * (1 - left(now))

    companion object {
        /** Os atalhos: um a cada [SHORTCUT], com o círculo dele e o nome ao lado, e [OWN_GAP] a mais antes dos escolhidos. */
        const val SHORTCUT = 74f
        const val SHORTCUT_SIDE = 52f
        const val SHORTCUT_NAME = 140f
        const val SHORTCUT_WIDTH = 300f
        const val OWN_GAP = 34f

        private const val TURN = 0.10
        private const val STILL = 0.15f
    }
}

/** A cor de um canal à volta da lista (uma opção do tema): a do mosaico dele, com luz bastante para se ver no preto. */
object BesideGlow {
    /** Quanto se vê dela no sítio mais forte, a meio da margem esquerda; e até onde chega (medidas do desenho): acaba antes da imagem. */
    const val STRENGTH = 0.62f
    const val WIDE = 470f
    const val HIGH = 470f

    /** De 0xRRGGBB para 0xRRGGBB. */
    fun of(tile: Int): Int {
        val parts = intArrayOf(tile shr 16 and 0xFF, tile shr 8 and 0xFF, tile and 0xFF)
        val most = parts.max()
        val least = parts.min()
        // Um mosaico quase sem cor fica num azul-cinzento escuro, e não numa mancha cinzenta.
        if (most - least < 18) return 0x2A3446
        val k = max(1f, LIGHT / most)
        return parts.fold(0) { all, part -> (all shl 8) or min(255, (part * k + 0.5f).toInt()) }
    }

    private const val LIGHT = 118f
}
