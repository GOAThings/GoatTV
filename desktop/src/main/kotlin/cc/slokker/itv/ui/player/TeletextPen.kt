package cc.slokker.itv.ui.player

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import cc.slokker.itv.media.TeletextScreen
import org.jetbrains.skia.ClipMode
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.TextLine
import kotlin.math.min

/** Desenha uma página de teletexto, numa grelha de 40×25 células em 4:3 ao centro (ver TeletextCanvas): o mesmo do Android, com o Skia. */
internal class TeletextPen {
    private val font = Font(FontMgr.default.matchFamiliesStyle(arrayOf("Consolas", "Cascadia Mono", "Courier New"), FontStyle.NORMAL), 16f)
    private val text = Paint()
    private val block = Paint().apply { isAntiAlias = false }

    fun DrawScope.draw(screen: TeletextScreen, clear: Boolean, reveal: Boolean, flashOn: Boolean) {
        val gridW = min(size.width, size.height * 4f / 3f)
        val gridH = gridW * 3f / 4f
        val ox = (size.width - gridW) / 2f
        val oy = (size.height - gridH) / 2f
        val cw = gridW / TeletextScreen.COLUMNS
        val ch = gridH / TeletextScreen.ROWS
        font.size = ch * 0.92f
        font.scaleX = 1f
        font.scaleX = (cw / font.measureTextWidth("M")).coerceAtMost(1.6f)
        val shadow = if (clear) Paint().apply { color = TELETEXT_COLOURS[0]; maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, ch * 0.07f) } else null
        drawIntoCanvas { canvas ->
            val n = canvas.nativeCanvas
            fun box(l: Float, t: Float, r: Float, b: Float, colour: Int) = n.drawRect(Rect(l, t, r, b), block.also { it.color = colour })
            if (!clear) box(ox, oy, ox + gridW, oy + gridH, TELETEXT_COLOURS[0])
            for (r in 0 until TeletextScreen.ROWS) for (col in 0 until TeletextScreen.COLUMNS) {
                val attrs = screen.attributes(r, col)
                if ((attrs and TeletextScreen.HIDDEN) != 0) continue
                val x = ox + col * cw
                val y = oy + r * ch
                val back = screen.background(r, col)
                if (!(back == 0 && clear)) box(x, y, x + cw + 0.5f, y + ch + 0.5f, TELETEXT_COLOURS[back])
                if ((attrs and TeletextScreen.FLASH) != 0 && !flashOn) continue
                if ((attrs and TeletextScreen.CONCEAL) != 0 && !reveal) continue
                val mosaic = screen.mosaic(r, col)
                val glyph = screen.text(r, col)
                if (mosaic <= 0 && glyph.isBlank()) continue
                n.save()
                n.clipRect(Rect(x, y, x + cw, y + ch), ClipMode.INTERSECT, false)
                // Altura dupla: desenha-se esticado a partir da linha de cima, e cada linha mostra a sua metade.
                val top = if ((attrs and TeletextScreen.DOUBLE_BOTTOM) != 0) y - ch else y
                if ((attrs and (TeletextScreen.DOUBLE_TOP or TeletextScreen.DOUBLE_BOTTOM)) != 0) {
                    n.translate(x, top)
                    n.scale(1f, 2f)
                    n.translate(-x, -top)
                }
                val fore = TELETEXT_COLOURS[screen.foreground(r, col)]
                if (mosaic > 0) {
                    val separated = (attrs and TeletextScreen.SEPARATED) != 0
                    val bw = cw / 2f
                    val bh = ch / 3f
                    val gap = if (separated) min(bw, bh) * 0.2f else 0f
                    val join = if (separated) 0f else 0.5f
                    for (bit in 0 until 6) {
                        if ((mosaic shr bit) and 1 == 0) continue
                        val bx = x + (bit % 2) * bw
                        val by = top + (bit / 2) * bh
                        box(bx + gap, by, bx + bw + join, by + bh - gap + join, fore)
                    }
                } else {
                    TextLine.make(glyph, font).use { line ->
                        if (shadow != null) n.drawTextLine(line, x, top + ch * 0.8f, shadow)
                        n.drawTextLine(line, x, top + ch * 0.8f, text.also { it.color = fore })
                    }
                }
                n.restore()
            }
        }
    }
}
