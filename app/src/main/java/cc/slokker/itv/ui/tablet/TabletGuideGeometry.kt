package cc.slokker.itv.ui.tablet

import cc.slokker.itv.data.EpgEntry
import kotlin.math.abs
import kotlin.math.floor

/** As horas escrevem-se de meia em meia hora, e é a meias horas que a grelha se encosta. */
internal const val GUIDE_HALF_HOUR = 30 * 60_000L

/** Um buraco no guia de um canal a partir deste tamanho diz "Sem guia"; os mais pequenos ficam só com o fundo. */
internal const val GUIDE_HOLE = 2 * 3_600_000L

/** O [GuideSpan.index] de um buraco. */
internal const val GUIDE_NO_PROGRAMME = -1

private const val DAY = 24 * 3_600_000L

/** Para onde anda um gesto: só para os lados, só para cima e para baixo, ou para todo o lado (na diagonal). */
internal enum class GuideAxis { FREE, HORIZONTAL, VERTICAL }

/** Um bocado da linha de um canal: o programa [index] da lista dele, ou ([GUIDE_NO_PROGRAMME]) um buraco sem guia. */
internal class GuideSpan(val index: Int, val from: Long, val to: Long)

/**
 * Onde fica cada hora na grelha do guia (GuideScale no iPad): só contas, sem ecrã. As horas vão de [start] a [end], em
 * píxeis a partir de [start]; o que se vê começa num deslocamento (scroll) e tem uma largura (view). [dp]: quantos
 * píxeis tem um dp.
 */
internal class GuideGeometry(val start: Long, val end: Long, private val dp: Float) {
    private val msToPx = MINUTE * dp / 60_000.0

    fun x(time: Long): Float = ((time - start) * msToPx).toFloat()

    fun time(x: Float): Long = start + (x / msToPx).toLong()

    /** Até onde desliza: o fim do guia, com uma folga. */
    fun maxScroll(view: Float): Float = (x(end) + TAIL * dp - view).coerceAtLeast(0f)

    fun clamp(scroll: Float, view: Float): Float = scroll.coerceIn(0f, maxScroll(view))

    /** O deslocamento para ver a hora [time]: a meia hora em que está encosta-se à coluna dos canais. */
    fun scrollTo(time: Long, view: Float): Float {
        val half = start + (time - start).floorDiv(GUIDE_HALF_HOUR) * GUIDE_HALF_HOUR
        return clamp(x(half) - EDGE * dp, view)
    }

    fun nowVisible(scroll: Float, view: Float, now: Long): Boolean = x(now) in scroll..(scroll + view)

    /** As meias horas que se escrevem em cima: a escrita fica à direita da hora, por isso conta a que acabou de sair. */
    fun hours(scroll: Float, view: Float): LongProgression {
        val half = (GUIDE_HALF_HOUR * msToPx).toFloat()
        val first = floor(scroll / half).toLong().coerceAtLeast(0)
        val last = floor((scroll + view) / half).toLong()
        return start + first * GUIDE_HALF_HOUR..minOf(start + last * GUIDE_HALF_HOUR, end) step GUIDE_HALF_HOUR
    }

    /** A hora que diz o dia que se está a ver: uma hora depois da que está encostada à coluna. */
    fun shownTime(scroll: Float): Long = time(scroll) + 2 * GUIDE_HALF_HOUR

    /** Os dias que o guia tem, cada um a esta hora ([now]). */
    fun days(now: Long): List<Long> = (-7..7).map { now + it * DAY }.filter { it in start until end }

    /** A largura de um programa: a do tempo dele, menos o intervalo até ao seguinte (os de poucos minutos ficam uma tira). */
    fun width(from: Long, to: Long): Float = ((to - from) * msToPx - GAP * dp).toFloat().coerceAtLeast(MIN_WIDTH * dp)

    /** Cabe escrita num programa desta largura? */
    fun hasText(width: Float): Boolean = width > MIN_TEXT * dp

    /** A margem da escrita, para os dois lados. */
    fun padding(width: Float): Float = (if (width > SMALL * dp) PADDING else SMALL_PADDING) * dp

    /** Até onde vai a escrita. Um programa mal datado pode ter anos: mais do que isto, o Compose nem mede. */
    fun textWidth(width: Float): Int = (width - 2 * padding(width)).toInt().coerceIn(1, MAX_TEXT)

    /**
     * Quanto anda a escrita de um programa que começa em [left] (a contar da coluna dos canais): quando o princípio já saiu
     * do ecrã, encosta-se à coluna, até ficar só o fim do programa.
     */
    fun textShift(left: Float, width: Float): Float =
        (STICK * dp - left).coerceAtLeast(0f).coerceAtMost((width - KEEP * dp).coerceAtLeast(0f))

    /**
     * O que se desenha na linha de um canal ([entries], por ordem e sem se pisarem) entre as horas [from] e [to]: os
     * programas e os buracos, como no [GuideSpan] (aqui soltos: isto corre a cada imagem).
     */
    inline fun spans(entries: List<EpgEntry>, from: Long, to: Long, draw: (index: Int, from: Long, to: Long) -> Unit) {
        var i = firstEnding(entries, from)
        while (true) {
            // O buraco antes deste programa (ou depois do último).
            val holeFrom = if (i == 0) start else entries[i - 1].endMs
            val holeTo = if (i == entries.size) end else entries[i].startMs
            if (holeTo - holeFrom >= GUIDE_HOLE && holeTo > from && holeFrom < to) draw(GUIDE_NO_PROGRAMME, holeFrom, holeTo)
            val e = entries.getOrNull(i) ?: return
            if (e.startMs >= to) return
            draw(i, e.startMs, e.endMs)
            i++
        }
    }

    /**
     * O que está debaixo do dedo em [x] (a contar do princípio do guia). Entre dois programas conta o mais perto, para um de
     * poucos minutos também se acertar; null onde não há nada para tocar.
     */
    fun touched(entries: List<EpgEntry>, x: Float): GuideSpan? {
        val time = time(x)
        val reach = (REACH * dp / msToPx).toLong()
        var best: GuideSpan? = null
        var distance = REACH * dp
        spans(entries, time - reach, time + reach) { index, from, to ->
            val left = x(from)
            val away = maxOf(left - x, x - (left + width(from, to)), 0f)
            if (away < distance) {
                best = GuideSpan(index, from, to)
                distance = away
            }
        }
        return best
    }

    companion object {
        /** A largura de um minuto, em dp (meia hora dá para um nome curto). */
        const val MINUTE = 5.2f

        /** Entre um programa e o seguinte. */
        const val GAP = 5f
        const val MIN_WIDTH = 4f

        private const val TAIL = 12f

        /** Entre a coluna dos canais e a meia hora encostada a ela. */
        private const val EDGE = 2f
        private const val MIN_TEXT = 34f
        private const val MAX_TEXT = 16_000
        private const val SMALL = 60f
        private const val PADDING = 13f
        private const val SMALL_PADDING = 7f
        private const val STICK = 4f

        /** O que fica à vista de um programa comprido quando a escrita deixa de o acompanhar. */
        private const val KEEP = 120f

        /** Até onde o dedo pode falhar um programa. */
        private const val REACH = 12f

        /** Um gesto é só para um lado quando anda nele mais do dobro do que no outro; senão a grelha vai na diagonal. */
        fun axis(dx: Float, dy: Float): GuideAxis = when {
            abs(dx) > 2 * abs(dy) -> GuideAxis.HORIZONTAL
            abs(dy) > 2 * abs(dx) -> GuideAxis.VERTICAL
            else -> GuideAxis.FREE
        }

        /**
         * O guia aberto às [opened]: de [pastHours] antes (numa meia hora certa do relógio, que nem sempre o é em UTC: [zone]
         * é o que a hora local tem a mais) a [futureHours] depois. Não anda com o relógio enquanto se está nele.
         */
        fun of(opened: Long, pastHours: Int, futureHours: Int, zone: Long, dp: Float): GuideGeometry {
            val from = opened - pastHours * 3_600_000L
            return GuideGeometry(from - (from + zone).mod(GUIDE_HALF_HOUR), opened + futureHours * 3_600_000L, dp)
        }

        /** O primeiro programa que acaba depois das [time]: por bissecção, que há canais com centenas de programas. */
        fun firstEnding(entries: List<EpgEntry>, time: Long): Int {
            var low = 0
            var high = entries.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (entries[mid].endMs > time) high = mid else low = mid + 1
            }
            return low
        }
    }
}
