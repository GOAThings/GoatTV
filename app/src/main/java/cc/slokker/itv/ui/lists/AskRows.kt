package cc.slokker.itv.ui.lists

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import cc.slokker.itv.data.Channel

/** Uma lista de favoritos (ou "Nova lista", [adds]) nas linhas que saem de um canal: ver [ListAsk]. O texto já está medido. */
@Immutable
internal class AskRow(val text: TextLayoutResult, val adds: Boolean, val on: (Channel) -> Boolean, val act: (Channel) -> Unit)

/** O que se escreve lá: a pergunta e as linhas. */
@Immutable
internal class AskWords(val question: TextLayoutResult, val rows: List<AskRow>)

/**
 * As linhas, com a escolhida numa placa branca: de [left] a [right] (medidas do desenho, a contar do lado de onde se lê), por baixo de [top], que é o
 * cimo da forma. [side]: onde fica o que começa a tantos píxeis desse lado e tem tantos de largura.
 */
internal fun DrawScope.askRows(state: ListState, look: ListLook, ask: ListAsk, t: Double, top: Float, left: Float, right: Float, side: (Float, Float) -> Float) {
    val rows = state.asks?.rows ?: return
    val u = look.unit
    val first = top + ask.head
    val last = top + ask.height - ListAsk.FOOT
    val wide = (right - left) * u
    val at = side(left * u, wide)
    clipRect(at, (first - EDGE) * u, at + wide, (last + EDGE) * u) {
        val mark = ask.markAlpha(t)
        if (mark > 0.01f) {
            val press = ask.press(t)
            val w = wide * (1 - press)
            val h = (ListAsk.MARK + ask.row - ListAsk.ROW) * u * (1 - press)
            drawRoundRect(Color.White, Offset(at + (wide - w) / 2, (top + ask.markY(t)) * u - h / 2), Size(w, h), CornerRadius(h / 2), alpha = mark)
        }
        rows.forEachIndexed { i, row ->
            val alpha = ask.rowAlpha(i, t)
            if (alpha < 0.01f) return@forEachIndexed
            val y = (top + ask.rowY(i, t) + ask.rowDrop(i, t)) * u
            val on = ask.marked(i, t)
            val ink = if (on) Dark else if (row.adds) Quiet else Color.White
            var x = left + INSET
            if (row.adds) {
                tinted(look.add, side(x * u, ADD * u), y - ADD * u / 2, ADD * u, ink, alpha)
                x += ADD + 12
            }
            drawText(row.text, ink, Offset(side(x * u, row.text.size.width.toFloat()), y - row.text.size.height / 2f), alpha)
            if (state.ticked(i)) {
                val grown = ask.tick(i, t).coerceAtLeast(0.01f)
                val s = TICK * grown * u
                tinted(look.check, side((right - INSET - TICK / 2) * u, 0f) - s / 2, y - s / 2, s, ink, alpha * (grown * 2).coerceAtMost(1f))
            }
        }
    }
}

private fun DrawScope.tinted(image: ImageBitmap, x: Float, y: Float, side: Float, ink: Color, alpha: Float) =
    translate(x, y) { scale(side / image.width, side / image.height, Offset.Zero) { drawImage(image, alpha = alpha, colorFilter = ColorFilter.tint(ink)) } }

private val Dark = Color(0xFF0B0C10)
private val Quiet = Color.White.copy(alpha = 0.75f)

/** Medidas do desenho: a margem do texto dentro da placa, os dois símbolos, e o que se vê para lá das linhas quando deslizam. */
private const val INSET = 20f
private const val ADD = 20f
private const val TICK = 24f
private const val EDGE = 6f
