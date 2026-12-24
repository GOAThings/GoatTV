package cc.slokker.itv.ui.player

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import cc.slokker.itv.media.TeletextScreen
import kotlin.math.min

/** Desenha uma página de teletexto, numa grelha de 40×25 células em 4:3 ao centro (ver TeletextCanvas). (O Windows tem o seu.) */
internal class TeletextPen {
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val block = Paint().apply { style = Paint.Style.FILL }

    fun DrawScope.draw(screen: TeletextScreen, clear: Boolean, reveal: Boolean, flashOn: Boolean) {
        val gridW = min(size.width, size.height * 4f / 3f)
        val gridH = gridW * 3f / 4f
        val ox = (size.width - gridW) / 2f
        val oy = (size.height - gridH) / 2f
        val cw = gridW / TeletextScreen.COLUMNS
        val ch = gridH / TeletextScreen.ROWS
        if (!clear) drawRect(Color.Black, topLeft = Offset(ox, oy), size = Size(gridW, gridH))
        text.textSize = ch * 0.92f
        text.textScaleX = 1f
        text.textScaleX = (cw / text.measureText("M")).coerceAtMost(1.6f)
        if (clear) text.setShadowLayer(ch * 0.12f, 0f, 0f, TELETEXT_COLOURS[0]) else text.clearShadowLayer()
        drawIntoCanvas { canvas ->
            val n = canvas.nativeCanvas
            for (r in 0 until TeletextScreen.ROWS) for (col in 0 until TeletextScreen.COLUMNS) {
                val attrs = screen.attributes(r, col)
                if ((attrs and TeletextScreen.HIDDEN) != 0) continue
                val x = ox + col * cw
                val y = oy + r * ch
                val back = screen.background(r, col)
                if (!(back == 0 && clear)) {
                    block.color = TELETEXT_COLOURS[back]
                    n.drawRect(x, y, x + cw + 0.5f, y + ch + 0.5f, block)
                }
                if ((attrs and TeletextScreen.FLASH) != 0 && !flashOn) continue
                if ((attrs and TeletextScreen.CONCEAL) != 0 && !reveal) continue
                val mosaic = screen.mosaic(r, col)
                val glyph = screen.text(r, col)
                if (mosaic <= 0 && glyph.isBlank()) continue
                n.save()
                n.clipRect(x, y, x + cw, y + ch)
                // Altura dupla: desenha-se esticado a partir da linha de cima, e cada linha mostra a sua metade.
                val top = when {
                    (attrs and TeletextScreen.DOUBLE_TOP) != 0 -> y.also { n.scale(1f, 2f, x, y) }
                    (attrs and TeletextScreen.DOUBLE_BOTTOM) != 0 -> (y - ch).also { n.scale(1f, 2f, x, y - ch) }
                    else -> y
                }
                val fore = TELETEXT_COLOURS[screen.foreground(r, col)]
                if (mosaic > 0) {
                    block.color = fore
                    val separated = (attrs and TeletextScreen.SEPARATED) != 0
                    val bw = cw / 2f
                    val bh = ch / 3f
                    val gap = if (separated) min(bw, bh) * 0.2f else 0f
                    for (bit in 0 until 6) {
                        if ((mosaic shr bit) and 1 == 0) continue
                        val bx = x + (bit % 2) * bw
                        val by = top + (bit / 2) * bh
                        n.drawRect(bx + gap, by, bx + bw + (if (separated) 0f else 0.5f), by + bh - gap + (if (separated) 0f else 0.5f), block)
                    }
                } else {
                    text.color = fore
                    n.drawText(glyph, x, top + ch * 0.8f, text)
                }
                n.restore()
            }
        }
    }
}
