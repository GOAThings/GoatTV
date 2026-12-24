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
class SideIsland {
    /** A altura do ecrã nas medidas do desenho (menos de 720 com a interface em grande). */
    var screen = 720f

    /** A altura da gota: cresce com o texto em grande. */
    var dropHeight = DROP

    /** Onde vai a roda: a posição (ver [ListWheel]) que está no meio. */
    private val wheel = Moving()
    private val open = Moving()
    private val grown = Moving()
    private val folded = Moving()
    private val drop = Moving()
    private val wide = Moving()
    private val shade = Moving()

    /** Quanto se vê do que a cápsula tem (os logótipos ou os grupos) e das palavras da gota. */
    private val inside = Moving()
    private val spoken = Moving()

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
    fun open(at: Int, words: Float, now: Double) {
        wheel.snap(at.toFloat())
        folded.snap(0f)
        wide.snap(0f)
        bornAt = now
        stepAt = FAR
        chosenAt = FAR
        closing = false
        open.go(1f, 0.42f, 0.78f, now)
        grown.go(1f, 0.52f, 0.80f, now, after = 0.10)
        shade.go(1f, 0.42f, 1f, now)
        drop.go(length(words), 0.50f, 0.70f, now, after = 0.22)
        inside.snap(1f)
        spoken.snap(0f)
        spoken.ease(1f, 0.24f, now, after = 0.34)
    }

    /** Fecha para onde saiu. */
    fun close(now: Double) {
        if (closed) return
        closing = true
        spoken.ease(0f, 0.10f, now)
        drop.go(0f, 0.30f, 1f, now)
        inside.ease(0f, 0.20f, now, after = 0.02)
        grown.go(0f, 0.36f, 1f, now, after = 0.03)
        wide.go(0f, 0.36f, 1f, now)
        open.go(0f, 0.34f, 1f, now, after = 0.12)
        shade.go(0f, 0.40f, 1f, now)
    }

    /** Outro canal no meio. [run]: com a tecla carregada (as palavras mudam logo, sem se cruzarem). */
    fun step(to: Int, words: Float, now: Double, run: Boolean) {
        way = if (to >= wheel.to) 1f else -1f
        fast = run
        stepAt = now
        if (run) wheel.go(to.toFloat(), 0.30f, 1f, now) else wheel.go(to.toFloat(), 0.36f, 0.84f, now)
        if (drop.to > 0f) drop.go(length(words), if (run) 0.30f else 0.44f, if (run) 1f else 0.72f, now)
    }

    /** As palavras do canal que está no meio mudaram de tamanho (chegou o guia dele). */
    fun fit(words: Float, now: Double) {
        if (drop.to > 0f && drop.to != length(words)) drop.go(length(words), 0.44f, 0.80f, now)
    }

    /** A gota recolhe-se (o guia do canal ou os grupos abrem) e volta a sair. */
    fun hold(on: Boolean, words: Float, now: Double) {
        if (on) {
            spoken.ease(0f, 0.10f, now)
            drop.go(0f, 0.34f, 1f, now)
        } else {
            drop.go(length(words), 0.50f, 0.74f, now, after = 0.05)
            spoken.ease(1f, 0.22f, now, after = 0.14)
        }
    }

    /** A mesma cápsula fica mais larga, com os grupos em palavras; e volta aos logótipos. */
    fun widen(on: Boolean, now: Double) {
        if (on) wide.go(1f, 0.52f, 0.80f, now) else wide.go(0f, 0.46f, 0.84f, now)
        inside.snap(0f)
        inside.ease(1f, 0.26f, now, after = if (on) 0.12 else 0.10)
        bornAt = now
    }

    /** A posição muda sem se ver (outra lista de canais). */
    fun jump(at: Int) = wheel.snap(at.toFloat())

    /** OK: tudo se dobra para dentro da gota, que levanta voo em [fliesAt]. */
    fun choose(now: Double) {
        chosenAt = now
        folded.go(1f, 0.30f, 1f, now, after = 0.03)
        shade.ease(0f, 0.45f, now)
    }

    /** A gota já voou: daqui não se desenha mais nada. */
    fun gone() {
        listOf(open, grown, folded, drop, wide, shade, inside, spoken).forEach { it.snap(0f) }
        chosenAt = FAR
        stepAt = FAR
        closing = false
    }

    /** Nada se mexe: não é preciso voltar a desenhar. */
    fun rests(now: Double): Boolean =
        listOf(open, grown, folded, wide, shade, inside, spoken, wheel).all { it.rests(now, 0.002f) } && drop.rests(now, 0.3f) &&
            now - stepAt > 0.9 && now - bornAt > 0.9 && now - chosenAt > 0.9

    // ---- Onde está cada coisa ----

    /** Quanto escurece o lado do ecrã onde a lista está. */
    fun shade(now: Double): Float = shade.value(now).coerceIn(0f, 1f)

    /** O meio, de cima a baixo. */
    val centre: Float get() = screen / 2

    private val tall: Float get() = min(HEIGHT, screen - 2 * EDGE)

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
        val h = mix(mix(WIDTH, tall, grown.value(now)), dropHeight, folded.value(now))
        val w = WIDTH * o.coerceIn(0f, 1.06f)
        return maxOf(w * (if (h < WIDTH) h / WIDTH else 1f), h * o.coerceIn(0f, 1f))
    }

    /** Os cantos dela: redonda de todo enquanto é estreita. */
    fun radius(now: Double): Float = min(width(now), min(height(now), WIDTH)) / 2

    /** Quanto a gota sai da cápsula; menos do que 2 não se desenha. */
    fun dropLength(now: Double): Float =
        (drop.value(now) - (if (fast) 0f else 22 * bump(now - stepAt)) - 10 * bump(now - chosenAt)).coerceAtLeast(0f)

    /** Os cantos de dentro, onde a gota sai da cápsula. */
    fun fillet(now: Double): Float =
        min(mix(44f, 26f, (dropLength(now) / 200).coerceIn(0f, 1f)), ((height(now) - dropHeight) / 2 - 6).coerceAtLeast(0f))

    /** Em quanto se apagam as pontas da cápsula. */
    fun fade(now: Double): Float = mix(8f, 74f, ((height(now) - dropHeight) / 200).coerceIn(0f, 1f))

    /** Quanto a cápsula já é a dos grupos. */
    fun groups(now: Double): Float = wide.value(now).coerceIn(0f, 1f)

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
        return born(d, now).coerceIn(0f, 1f) * (REACH - a).coerceIn(0f, 1f) * left * mix(0.90f, 1f, smooth(1 - a)) * inside.value(now)
    }

    /** Um grupo a [d] posições do meio. */
    fun rowY(d: Float): Float = d * ROW

    fun rowAlpha(d: Float, now: Double): Float =
        born(d / 2, now).coerceIn(0f, 1f) * mix(0.60f, 1f, smooth(1 - abs(d))) * inside.value(now)

    /** Os do meio nascem primeiro. */
    private fun born(d: Float, now: Double): Float = if (closing) 1f else spring(now - bornAt - 0.12 - min(abs(d), 3f) * 0.055, 0.46f, 0.70f)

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

        /** Quantos se veem para cada lado do meio. */
        const val REACH = 3.7f

        /** Um grupo. */
        const val ROW = 56f

        /** A gota: a altura dela, onde começam as palavras depois da cápsula, e o que sobra delas à ponta. */
        const val DROP = 126f
        const val WORDS = 16f
        const val END = 50f

        /** Do OK até a gota levantar voo. */
        const val FOLD = 0.28

        private const val FAR = -1e6


        /** Um toque: afunda e volta. */
        fun bump(t: Double): Float = if (t <= 0 || t > 1.5) 0f else (exp(-t * 8) * sin(min(t * 15, PI))).toFloat()
    }
}
