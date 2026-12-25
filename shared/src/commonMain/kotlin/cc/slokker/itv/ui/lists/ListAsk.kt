package cc.slokker.itv.ui.lists

import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.ramp
import cc.slokker.itv.ui.lists.Moving.Companion.smooth
import cc.slokker.itv.ui.lists.Moving.Companion.spring
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Em que listas de favoritos está um canal, dito dentro da própria forma dele (filme 87): ela cresce, o nome fica em cima, e por baixo aparecem as
 * linhas. As listas que não têm uma forma do canal ([Beside]) não usam isto. Medidas do desenho, a contar do cimo da forma; horas em segundos.
 */
class ListAsk {
    var still = false

    /** O que o nome e a pergunta ocupam por cima da primeira linha, a altura de uma linha (cresce com o texto em grande), e a maior que a forma pode ter. */
    var head = 90f
    var row = ROW
    var most = 446f
    private var count = 0

    private val open = Moving()
    private val tall = Moving()
    private val mark = Moving()
    private val scroll = Moving()
    private var openedAt = FAR
    private var closedAt = NEVER
    private var pressedAt = FAR
    private var pressed = -1

    /** Está aberta, ou a abrir-se. */
    val on: Boolean get() = open.to == 1f

    fun open(rows: Int, now: Double) {
        count = rows
        tall.snap(height)
        mark.snap(0f)
        scroll.snap(0f)
        openedAt = now
        closedAt = NEVER
        pressed = -1
        if (still) open.snap(1f) else open.go(1f, 0.48f, 0.78f, now)
    }

    fun close(now: Double) {
        if (!on) return
        closedAt = now
        if (still) open.snap(0f) else open.go(0f, 0.42f, 0.86f, now)
    }

    /** Sem se ver a fechar: a forma foi para outro lado. */
    fun gone() {
        open.snap(0f)
        openedAt = FAR
        closedAt = NEVER
    }

    /** As linhas (ou as letras) mudaram: há mais uma, por exemplo. */
    fun grow(rows: Int, now: Double) {
        count = rows
        if (tall.to == height) return
        if (still) tall.snap(height) else tall.go(height, 0.40f, 0.86f, now)
    }

    fun to(index: Int, now: Double) {
        val at = ((index + 0.5f) * row - shown / 2).coerceIn(0f, (count * row - shown).coerceAtLeast(0f))
        if (still) {
            mark.snap(index.toFloat())
            scroll.snap(at)
        } else {
            mark.go(index.toFloat(), 0.28f, 0.86f, now)
            scroll.go(at, 0.36f, 0.90f, now)
        }
    }

    /** OK na linha [index]. */
    fun press(index: Int, now: Double) {
        pressed = index
        pressedAt = now
    }

    fun rests(now: Double): Boolean =
        open.rests(now, 0.002f) && mark.rests(now, 0.002f) && scroll.rests(now, 0.3f) && tall.rests(now, 0.3f) && now - openedAt > 1 && (closedAt == NEVER || now - closedAt > 0.6) && now - pressedAt > 0.9

    // ---- Onde está cada coisa ----

    /** O que se vê das linhas: todas ou, não cabendo, até meia (percebe-se que há mais). */
    private val shown: Float
        get() {
            val room = most - head - FOOT
            return if (count * row <= room) count * row else (floor(room / row - 0.5f) + 0.5f).coerceAtLeast(1.5f) * row
        }

    /** A altura da forma aberta, e a que ela tem a caminho disso. */
    val height: Float get() = head + shown + FOOT
    fun tall(now: Double): Float = tall.value(now)

    /** Quanto já se abriu (passa um pouco de 1, e volta). */
    fun value(now: Double): Float = open.value(now)

    /** Já é mais do que a forma de sempre. */
    fun seen(now: Double): Boolean = open.value(now) > 0.002f

    /** Quanto se vê da pergunta, no lugar do que o canal está a dar. */
    fun question(now: Double): Float = when {
        openedAt == FAR -> 0f
        still -> if (on) 1f else 0f
        else -> ramp(openedAt, openedAt + 0.14, now) * (1 - ramp(closedAt + 0.16, closedAt + 0.38, now))
    }

    /** O meio da linha [index], e o da placa branca. */
    fun rowY(index: Int, now: Double): Float = head + (index + 0.5f) * row - scroll.value(now)
    fun markY(now: Double): Float = head + (mark.value(now) + 0.5f) * row - scroll.value(now)

    /** É por cima desta que a placa está. */
    fun marked(index: Int, now: Double): Boolean = mark.value(now).roundToInt() == index

    /** Quanto se vê da linha [index]: chegam uma a seguir à outra, e nas pontas apagam-se se houver mais para esse lado. */
    fun rowAlpha(index: Int, now: Double): Float {
        val y = rowY(index, now) - head
        val up = if (scroll.value(now) < 1) 1f else ((y + row / 4) / (row * 0.75f)).coerceIn(0f, 1f)
        val down = if (count * row <= shown + 1) 1f else ((shown + row / 4 - y) / (row * 0.75f)).coerceIn(0f, 1f)
        return born(index, now) * up * down
    }

    /** Quanto ainda falta à linha para chegar ao sítio dela. */
    fun rowDrop(index: Int, now: Double): Float = if (still) 0f else (1 - born(index, now)) * 5

    fun markAlpha(now: Double): Float = born(0, now)

    /** A placa afunda um pouco no OK, e o visto de uma lista em que se acabou de pôr o canal salta. */
    fun press(now: Double): Float = if (still) 0f else SideIsland.bump(now - pressedAt) * 0.04f
    fun tick(index: Int, now: Double): Float = if (still || index != pressed) 1f else spring(now - pressedAt, 0.40f, 0.50f)

    private fun born(index: Int, now: Double): Float {
        if (openedAt == FAR) return 0f
        if (still) return if (on) ramp(openedAt, openedAt + 0.15, now) else 0f
        val wait = 0.14 + index.coerceAtMost(6) * 0.045
        return ramp(openedAt + wait, openedAt + wait + 0.24, now) * (1 - ramp(closedAt, closedAt + 0.12, now))
    }

    companion object {
        /** Uma linha: a altura da placa branca, e a distância à seguinte. */
        const val ROW = 52f
        const val MARK = 50f

        /** O que sobra por baixo da última. */
        const val FOOT = 24f
        private const val FAR = -1e6
        private const val NEVER = 1e12
    }
}
