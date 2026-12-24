package cc.slokker.itv.ui.glass

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * A sombra de um painel, já desfocada: [image] tem só os quatro cantos (até [edge] de cada lado) e um bocado do meio, que se estica para um painel
 * de qualquer tamanho. Com o tamanho todo, cada painel que abria pintava-a outra vez, e na SHIELD eram uns quantos ecrãs perdidos. O sítio do
 * próprio painel fica vazio: o vidro é translúcido, e uma sombra por baixo dele escurecia o painel todo.
 */
internal class PanelShadow(private val image: ImageBitmap, private val pad: Int, private val edge: Int) {
    fun DrawScope.paint() {
        val w = size.width.roundToInt() + 2 * pad
        val h = size.height.roundToInt() + 2 * pad
        val xs = intArrayOf(0, edge, w - edge, w)
        val ys = intArrayOf(0, edge, h - edge, h)
        val from = intArrayOf(0, edge, edge + MIDDLE, 2 * edge + MIDDLE)
        for (i in 0..2) for (j in 0..2) {
            if (i == 1 && j == 1) continue
            drawImage(
                image, IntOffset(from[i], from[j]), IntSize(from[i + 1] - from[i], from[j + 1] - from[j]),
                IntOffset(xs[i] - pad, ys[j] - pad), IntSize(xs[i + 1] - xs[i], ys[j + 1] - ys[j]),
            )
        }
    }

    companion object {
        private const val MIDDLE = 2
        private val made = object : LinkedHashMap<List<Float>, PanelShadow>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<Float>, PanelShadow>) = size > 8
        }

        /** Para um painel com [outline] e [size]; null se é pequeno de mais para ter sombra, ou de uma forma sem cantos conhecidos. */
        fun of(outline: Outline, size: Size, blur: Float, drop: Float, least: Float): PanelShadow? {
            if (minOf(size.width, size.height) < least) return null
            val rect = (outline as? Outline.Rounded)?.roundRect
            val radii = if (rect == null) if (outline is Outline.Rectangle) FloatArray(4) else return null else floatArrayOf(
                rect.topLeftCornerRadius.x, rect.topRightCornerRadius.x, rect.bottomRightCornerRadius.x, rect.bottomLeftCornerRadius.x,
            )
            val pad = ceil(blur * 2).toInt()
            val inner = ceil(radii.max()).toInt() + pad
            // Os cantos de um lado não podem chegar aos do outro.
            if (minOf(size.width, size.height) < 2 * inner + MIDDLE) return null
            return made.getOrPut(radii.toList() + blur + drop) { PanelShadow(shadowPicture(radii, 2 * inner + MIDDLE, pad, blur, drop), pad, edge = pad + inner) }
        }
    }
}
