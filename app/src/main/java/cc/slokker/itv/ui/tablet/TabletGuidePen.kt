package cc.slokker.itv.ui.tablet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvFont
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.theme.tabular
import kotlin.math.round

/** A altura da linha de um canal, e a das horas em cima. */
internal val GUIDE_ROW = 62.dp
internal val GUIDE_HEAD = 34.dp

/** O que se vê ao lado da hora de um programa: vai gravar-se, tem lembrete, ou já deu e pode ver-se outra vez. */
internal enum class GuideMark { RECORD, REMIND, AGAIN }

/** As marcas dos programas de um canal. Cada uma pergunta-se ([look]) só quando o programa aparece, e uma vez só. */
internal class GuideMarks(size: Int, private val look: (index: Int, mark: GuideMark) -> Boolean) {
    private val asked = ByteArray(size)
    private val on = ByteArray(size)

    fun has(index: Int, mark: GuideMark): Boolean {
        val bit = 1 shl mark.ordinal
        if (asked[index].toInt() and bit == 0) {
            asked[index] = (asked[index].toInt() or bit).toByte()
            if (look(index, mark)) on[index] = (on[index].toInt() or bit).toByte()
        }
        return on[index].toInt() and bit != 0
    }
}

/** Os programas de um canal, por ordem, com os textos já medidos dos que se veem. */
internal class GuideCells(val entries: List<EpgEntry>) {
    private val texts = arrayOfNulls<GuideCellText>(entries.size)
    private var first = 0
    private var last = -1

    fun text(index: Int): GuideCellText? = texts[index]

    fun keep(index: Int, text: GuideCellText) {
        texts[index] = text
    }

    /** À vista estão os programas de [from] a [to]: os textos dos que já vão longe largam-se. */
    fun seen(from: Int, to: Int) {
        val low = (from - SPARE).coerceAtLeast(0)
        val high = (to + SPARE).coerceAtMost(texts.lastIndex)
        for (i in first..last) if (i < low || i > high) texts[i] = null
        first = low
        last = high
    }

    private companion object {
        const val SPARE = 3
    }
}

internal class GuideCellText(val title: TextLayoutResult, val time: TextLayoutResult)

/**
 * Quem desenha as horas e os programas. Um programa não é uma vista: com dezenas a entrar e a sair enquanto a grelha
 * desliza, montá-los e medi-los um a um engasgava (foi o que se viu no guia da TV). As medidas são as do PadGuide.
 */
internal class GuidePen(
    private val measurer: TextMeasurer,
    private val rtl: Boolean,
    private val accent: Color,
    private val noGuide: String,
    private val bell: Painter,
    private val again: Painter,
    /** Num computador: a hora do agora escreve-se em cima, e vê-se quanto já passou do que está a dar. */
    private val desktop: Boolean = false,
) {
    private val titleStyle = TextStyle(fontFamily = ItvFont, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    private val timeStyle = TextStyle(fontFamily = ItvFont, fontSize = 12.sp).tabular
    private val hourStyle = TextStyle(fontFamily = ItvFont, fontSize = 14.sp, fontWeight = FontWeight.SemiBold).tabular
    private val tagStyle = TextStyle(fontFamily = ItvFont, fontSize = 13.5.sp, fontWeight = FontWeight.Bold).tabular
    private val holeText by lazy { measurer.measure(noGuide, TextStyle(fontFamily = ItvFont, fontSize = 14.sp), maxLines = 1) }
    private val hourTexts = HashMap<Long, TextLayoutResult>()

    /** As horas em cima, e o ponto do agora por baixo delas. */
    fun DrawScope.hours(scroll: GuideScroll, now: Long) {
        val g = scroll.geometry
        val at = round(g.x(now)) - scroll.pixel
        for (time in g.hours(scroll.x, size.width)) {
            if (hourTexts.size > HOURS_KEPT) hourTexts.clear()
            val text = hourTexts.getOrPut(time) { measurer.measure(formatTime(time), hourStyle, maxLines = 1) }
            val x = round(g.x(time)) - scroll.pixel + HOUR_GAP.toPx()
            // (Por baixo da hora do agora não se escreve outra.)
            if (desktop && x < at + TAG_ROOM.toPx() && x + text.size.width > at - TAG_ROOM.toPx()) continue
            write(text, x, (size.height - text.size.height) / 2, ItvColors.TextDim)
        }
        if (desktop) return tag(at, now)
        drawCircle(TabletColors.Live, NOW_DOT.toPx() / 2, Offset(place(round(g.x(now)) - scroll.pixel, 0f), size.height - NOW_DOT_BOTTOM.toPx()))
    }

    /** A hora do agora, em [at], numa etiqueta vermelha. */
    private fun DrawScope.tag(at: Float, now: Long) {
        val text = measurer.measure(formatTime(now), tagStyle, maxLines = 1)
        val width = text.size.width + 16.dp.toPx()
        val height = 25.dp.toPx()
        val left = at - width / 2
        if (left > size.width || left + width < 0f) return
        val top = (size.height - height) / 2 - 1.dp.toPx()
        drawRoundRect(TabletColors.Now, Offset(place(left, width), top), Size(width, height), CornerRadius(8.dp.toPx()))
        write(text, left + 8.dp.toPx(), top + (height - text.size.height) / 2, Color.White)
        // Um traço até à linha que passa por trás dos programas.
        val line = NOW_LINE.toPx()
        drawRect(TabletColors.Now, Offset(place(at - line / 2, line), top + height), Size(line, size.height - top - height))
    }

    /** Mede já os textos que a linha vai mostrar: a lista faz as linhas seguintes nos tempos mortos, antes de aparecerem. */
    fun prepare(cells: GuideCells, scroll: GuideScroll) = Snapshot.withoutReadObservation {
        val g = scroll.geometry
        if (scroll.view <= 0f) return@withoutReadObservation
        g.spans(cells.entries, g.time(scroll.x), g.time(scroll.x + scroll.view)) { index, from, to ->
            if (index != GUIDE_NO_PROGRAMME && g.hasText(g.width(from, to))) textOf(cells, index, g, g.width(from, to))
        }
    }

    /** Os programas de um canal à vista. [picked]: quando começa o programa tocado, se for deste canal. */
    fun DrawScope.programmes(cells: GuideCells, marks: GuideMarks, scroll: GuideScroll, now: Long, picked: Long?) {
        val g = scroll.geometry
        val line = NOW_LINE.toPx()
        // A linha do agora fica por trás dos programas: vê-se nos intervalos entre as linhas dos canais.
        drawRect(TabletColors.Now, Offset(place(round(g.x(now)) - scroll.pixel - line / 2, line), 0f), Size(line, size.height))
        var first = -1
        var last = -1
        g.spans(cells.entries, g.time(scroll.x), g.time(scroll.x + size.width)) { index, from, to ->
            val left = round(g.x(from)) - scroll.pixel
            val width = g.width(from, to)
            if (index == GUIDE_NO_PROGRAMME) {
                block(TabletColors.Hole, left, width)
                write(holeText, left + g.textShift(left, width) + g.padding(width), (size.height - holeText.size.height) / 2, ItvColors.TextFaint)
            } else {
                if (first < 0) first = index
                last = index
                programme(cells, index, marks, g, left, width, now, picked == from)
            }
        }
        if (first >= 0) cells.seen(first, last)
    }

    /** O contorno do programa por baixo do rato. */
    fun DrawScope.outline(entry: EpgEntry, scroll: GuideScroll) {
        val g = scroll.geometry
        val line = OUTLINE.toPx()
        val left = round(g.x(entry.startMs)) - scroll.pixel + line / 2
        val width = g.width(entry.startMs, entry.endMs) - line
        val top = CELL_MARGIN.toPx() + line / 2
        if (width <= 0f) return
        drawRoundRect(ItvColors.Ink.copy(alpha = 0.62f), Offset(place(left, width), top), Size(width, size.height - 2 * top), CornerRadius(CORNER.toPx() - line / 2), style = Stroke(line))
    }

    private fun DrawScope.programme(cells: GuideCells, index: Int, marks: GuideMarks, g: GuideGeometry, left: Float, width: Float, now: Long, on: Boolean) {
        val entry = cells.entries[index]
        val past = entry.endMs <= now
        block(if (on) TabletColors.PickedCell else if (past) TabletColors.PastCell else TabletColors.Cell, left, width)
        if (desktop && !on && !past && entry.startMs < now) {
            val passed = (now - entry.startMs).toFloat() / (entry.endMs - entry.startMs) * width
            clipRect(left = place(left, passed), right = place(left, passed) + passed) { block(TabletColors.PassedPart, left, width) }
        }
        if (!g.hasText(width)) return
        val text = textOf(cells, index, g, width)
        val x = left + g.textShift(left, width) + g.padding(width)
        // Num programa de poucos minutos, ou com a escrita a acompanhar o que se vê dele, ela pode passar do fim: corta-se aí.
        val end = x + maxOf(text.title.size.width.toFloat(), text.time.size.width + MARKS_ROOM.toPx())
        if (end <= left + width) {
            words(entry, index, text, marks, x, now, past, on)
        } else {
            clipRect(left = place(left, width), right = place(left, width) + width) { words(entry, index, text, marks, x, now, past, on) }
        }
    }

    /** O título, a hora e as marcas de um programa. */
    private fun DrawScope.words(entry: EpgEntry, index: Int, text: GuideCellText, marks: GuideMarks, x: Float, now: Long, past: Boolean, on: Boolean) {
        val y = (size.height - text.title.size.height - LINE_GAP.toPx() - text.time.size.height) / 2
        write(text.title, x, y, if (on) ItvColors.OnSolid else if (past) ItvColors.TextFaint else ItvColors.Text)
        val timeY = y + text.title.size.height + LINE_GAP.toPx()
        write(text.time, x, timeY, if (on) ItvColors.OnSolid.copy(alpha = 0.6f) else ItvColors.TextFaint)
        val middle = timeY + text.time.size.height / 2f
        var next = x + text.time.size.width + MARK_GAP.toPx()
        if (past) {
            if (marks.has(index, GuideMark.AGAIN)) icon(again, next, middle, if (on) ItvColors.OnSolid else ItvColors.TextFaint)
            return
        }
        if (marks.has(index, GuideMark.RECORD)) {
            val dot = RECORD_DOT.toPx()
            drawCircle(PhoneColors.LiveRed, dot / 2, Offset(place(next + dot / 2, 0f), middle))
            next += dot + MARK_GAP.toPx()
        }
        if (entry.startMs > now && marks.has(index, GuideMark.REMIND)) icon(bell, next, middle, if (on) ItvColors.OnSolid else accent)
    }

    private fun textOf(cells: GuideCells, index: Int, g: GuideGeometry, width: Float): GuideCellText =
        cells.text(index) ?: measure(cells.entries[index], g, width).also { cells.keep(index, it) }

    private fun measure(entry: EpgEntry, g: GuideGeometry, width: Float) = GuideCellText(
        measurer.measure(entry.title, titleStyle, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = g.textWidth(width))),
        measurer.measure(formatTime(entry.startMs), timeStyle, maxLines = 1),
    )

    /** O fundo de um programa. O que sai do ecrã corta-se: um buraco de dias tinha dezenas de milhares de píxeis. */
    private fun DrawScope.block(color: Color, left: Float, width: Float) {
        val margin = CORNER.toPx() * 2
        val from = left.coerceAtLeast(-margin)
        val to = (left + width).coerceAtMost(size.width + margin)
        if (to <= from) return
        val top = CELL_MARGIN.toPx()
        drawRoundRect(color, Offset(place(from, to - from), top), Size(to - from, size.height - 2 * top), CornerRadius(CORNER.toPx()))
    }

    private fun DrawScope.write(text: TextLayoutResult, x: Float, y: Float, color: Color) =
        drawText(text, color, Offset(place(x, text.size.width.toFloat()), y))

    private fun DrawScope.icon(painter: Painter, x: Float, middle: Float, tint: Color) {
        val side = MARK_ICON.toPx()
        translate(place(x, side), middle - side / 2) {
            with(painter) { draw(Size(side, side), colorFilter = ColorFilter.tint(tint)) }
        }
    }

    /** Onde fica no ecrã o que tem [width] e começa em [x] a contar da coluna dos canais (em árabe conta-se da direita). */
    private fun DrawScope.place(x: Float, width: Float): Float = if (rtl) size.width - x - width else x

    private companion object {
        /** De cada lado do agora, o que a etiqueta dele tapa. */
        val TAG_ROOM = 34.dp
        val CORNER = 9.dp
        val OUTLINE = 1.75.dp
        val CELL_MARGIN = 3.dp
        val LINE_GAP = 1.dp
        val MARK_GAP = 5.dp
        val RECORD_DOT = 7.dp
        val MARK_ICON = 13.dp

        /** O que as marcas podem ocupar a seguir à hora. */
        val MARKS_ROOM = 30.dp
        val HOUR_GAP = 4.dp
        val NOW_LINE = 2.dp
        val NOW_DOT = 9.dp
        val NOW_DOT_BOTTOM = 3.5.dp
        const val HOURS_KEPT = 64
    }
}

@Composable
internal fun rememberGuidePen(): GuidePen {
    val measurer = rememberTextMeasurer(cacheSize = TEXTS_KEPT)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val accent = LocalAccent.current.start
    val noGuide = LocalStrings.current.noGuide
    val bell = rememberVectorPainter(ItvIcons.Bell)
    val again = rememberVectorPainter(ItvIcons.Replay)
    val desktop = LocalDesktop.current != null
    return remember(measurer, rtl, accent, noGuide, bell, again) { GuidePen(measurer, rtl, accent, noGuide, bell, again, desktop) }
}

/** Textos medidos que se guardam para todas as linhas: muitos programas começam à mesma hora. */
private const val TEXTS_KEPT = 128
