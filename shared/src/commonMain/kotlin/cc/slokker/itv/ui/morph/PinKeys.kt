package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.ramp
import cc.slokker.itv.ui.lists.SideIsland
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * O PIN como num telemóvel: quatro bolas, e doze lugares em três colunas, com o 0 ao meio da última fila e o apagar à direita dele. As teclas
 * nascem do meio para fora; errado, a ilha abana a cabeça; certo, fica verde.
 *
 * O que se escreveu, onde se está e os movimentos, com as horas em segundos.
 */
class PinKeys {
    /** Com as animações desligadas no sistema só se vê aparecer. */
    var still = false

    /** Os algarismos já escritos. */
    var digits = ""
        private set

    /** O lugar em que se está (0 a 11, da esquerda para a direita e de cima para baixo). */
    var chosen = FIVE
        private set

    private var openedAt = FAR
    private val hits = DoubleArray(LENGTH) { FAR }
    private var wrongAt = FAR
    private var rightAt = FAR
    private var pressedAt = FAR
    private val column = Moving(1f)
    private val row = Moving(1f)
    private val circle = Moving()

    /** [pointed]: há com que apontar (um comando, um teclado, um rato): a bola branca está logo no 5. */
    fun open(pointed: Boolean, now: Double) {
        openedAt = now
        circle.snap(if (pointed) 1f else 0f)
    }

    val right: Boolean get() = rightAt != FAR

    /** Uma seta. false: para esse lado não há tecla nenhuma. */
    fun move(dx: Int, dy: Int, now: Double): Boolean {
        val shown = circle.to > 0f
        circle.snap(1f)
        if (!shown) return true
        var to = chosen
        do {
            val x = to % 3 + dx
            val y = to / 3 + dy
            if (x !in 0..2 || y !in 0..3) return false
            to = y * 3 + x
        } while (to == GAP && dx != 0)
        if (to == GAP) return false
        point(to, now)
        return true
    }

    /** O rato (ou o dedo) está na tecla [key]. */
    fun point(key: Int, now: Double) {
        if (key == GAP || key !in 0 until KEYS) return
        val jump = still || circle.value(now) <= 0f
        circle.snap(1f)
        chosen = key
        if (jump) {
            column.snap((key % 3).toFloat())
            row.snap((key / 3).toFloat())
        } else {
            column.go((key % 3).toFloat(), STEP, STEP_DAMPING, now)
            row.go((key / 3).toFloat(), STEP, STEP_DAMPING, now)
        }
    }

    /** Carregou-se na tecla em que se está: o algarismo dela; null no apagar. */
    fun press(now: Double): Int? {
        if (!still) pressedAt = now
        return digit(chosen)
    }

    /** Com os algarismos de um teclado a bola branca não está em lado nenhum; com o dedo, sai daí a um instante ([after]). */
    fun hide(now: Double, after: Double = 0.0) {
        if (circle.to > 0f) circle.ease(0f, 0.15f, now, after)
    }

    /** Mais um algarismo. true: são quatro, e pode-se ver se está certo. */
    fun type(digit: Int, now: Double): Boolean {
        // (Entre o quarto e ver-se se está certo ainda cabe outro: um toque a mais, ou a tecla que ficou carregada.)
        if (right || red(now) || digits.length >= LENGTH) return false
        hits[digits.length] = now
        digits += digit
        return digits.length == LENGTH
    }

    fun erase(now: Double) {
        if (!right && !red(now)) digits = digits.dropLast(1)
    }

    fun wrong(now: Double) {
        wrongAt = now
        digits = ""
    }

    fun right(now: Double) {
        rightAt = now
    }

    /** Vermelho, por um instante, depois de um PIN errado: entretanto não se escreve. */
    fun red(now: Double): Boolean = now - wrongAt < RED

    /** Quanto se vê das bolas e das teclas. */
    fun seen(now: Double): Float = ramp(openedAt + 0.08, openedAt + 0.34, now)

    /** A tecla [key]: o tamanho, e quanto já se vê. */
    fun keyScale(key: Int, now: Double): Float {
        val sunk = if (key == chosen) sunk(now) * 0.6f else 0f
        return mix(0.5f, 1f, born(key, now)).coerceAtLeast(0.01f) * (1 - sunk)
    }

    fun keySeen(key: Int, now: Double): Float = (born(key, now) * 1.3f).coerceIn(0f, 1f)

    private fun born(key: Int, now: Double): Float =
        if (still) 1f else Moving.spring(now - openedAt - 0.10 - ((key / 3) * 0.035 + abs(key % 3 - 1) * 0.02), 0.42f, 0.70f)

    /** A bola branca: a coluna e a fila (de 0 a 2 e de 0 a 3), quanto se vê e quanto está afundada. */
    fun circleColumn(now: Double): Float = column.value(now)
    fun circleRow(now: Double): Float = row.value(now)
    fun circleSeen(now: Double): Float = circle.value(now) * (if (right) 1 - ramp(rightAt, rightAt + 0.15, now) else 1f)
    fun sunk(now: Double): Float = SideIsland.bump(now - pressedAt) * 0.15f

    /** A bola [k] do PIN: cheia ou por encher, e o tamanho (salta quando se enche). */
    fun full(k: Int, now: Double): Boolean = right || red(now) || k < digits.length
    fun dotScale(k: Int, now: Double): Float =
        if (still || right || red(now) || k >= digits.length) 1f else mix(0.4f, 1f, Moving.spring(now - hits[k], 0.30f, 0.5f).coerceIn(0f, 1.3f))

    fun rests(now: Double): Boolean =
        now - openedAt > 1.2 && now - wrongAt > 1.1 && (rightAt == FAR || now - rightAt > 0.3) && now - pressedAt > 0.8 && now - hits.max() > 0.8 &&
            column.rests(now, 0.004f) && row.rests(now, 0.004f) && circle.rests(now, 0.01f)

    companion object {
        const val LENGTH = 4
        const val KEYS = 12

        /** O lugar vazio, o do apagar, e aquele por onde se começa. */
        const val GAP = 9
        const val ERASE = 11
        private const val FIVE = 4

        /** O algarismo do lugar [key]; null se não tem. */
        fun digit(key: Int): Int? = when (key) {
            in 0..8 -> key + 1
            10 -> 0
            else -> null
        }

        /** Quanto dura o vermelho; e quanto se vê o verde antes de a ilha se fechar. */
        const val RED = 0.85
        const val GREEN = 0.36

        /** A abanar a cabeça, [t] segundos depois de um PIN errado: quanto está para o lado (de −1 a 1). */
        fun shake(t: Double): Float = if (t <= 0 || t >= SHAKE) 0f else (sin(t * 33) * exp(-t * 4.4)).toFloat()
        const val SHAKE = 0.75

        private const val STEP = 0.24f
        private const val STEP_DAMPING = 0.86f
        private const val FAR = -1e6
    }
}
