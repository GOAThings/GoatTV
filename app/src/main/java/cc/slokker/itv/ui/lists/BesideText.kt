package cc.slokker.itv.ui.lists

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.LayoutDirection
import cc.slokker.itv.ui.theme.Accent
import cc.slokker.itv.ui.theme.tabular
import kotlin.math.min
import kotlin.math.round

/**
 * Um nome que cresce quando é o escolhido: pintado nos dois tamanhos em que fica parado, para as letras estarem certas em cada um. Pelo caminho estica-se
 * o grande (letras pintadas de novo a cada tamanho são o que há de mais caro).
 */
internal class ScaledName(type: ListType, info: ChannelInfo, room: Float) {
    private val u = type.unit
    val title = TitleLine(type, info, 31f, 660, 40f, -0.9f, most = room / BesideLines.SMALL)

    /** O tamanho com que cabe quando é o escolhido. */
    val fits = min(1f, room / title.width).coerceAtLeast(BesideLines.SMALL)
    @Volatile private var big: ImageBitmap? = null
    @Volatile private var small: ImageBitmap? = null

    /** Pinta-o já, com a ajuda de quem sabe fazer imagens ([picture]: a escala, e o que desenhar). */
    fun bake(with: WordPaint, picture: (Float, DrawScope.() -> Unit) -> ImageBitmap) {
        if (big != null) return
        val letters: DrawScope.() -> Unit = { title.run { paint(0f, 0f, width * u, 1f, with.icons) } }
        small = picture(BesideLines.SMALL, letters)
        big = picture(fits, letters)
    }

    /** [x]: onde começa (à direita, em árabe); [y]: o meio dele; [s]: o tamanho. */
    fun DrawScope.paint(x: Float, y: Float, s: Float, rtl: Boolean, alpha: Float, icons: WordIcons) {
        if (alpha < 0.01f) return
        val w = title.width * u * s
        val left = if (rtl) x - w else x
        val top = y - title.height * u * s / 2
        val still = s <= BesideLines.SMALL + 0.002f
        val image = if (still) small else big
        if (image == null) withTransform({
            translate(left, top)
            scale(s, s, Offset.Zero)
        }) { title.run { paint(0f, 0f, width * u, alpha, icons) } }
        // (Parado, num píxel certo.)
        else if (still) paste(image, round(left), round(top), u, alpha)
        else if (s >= fits - 0.002f) paste(image, round(left), round(top), u, alpha)
        else paste(image, left, top, u, alpha, s / fits)
    }
}

/**
 * As palavras de um canal (ou de um programa, ou de uma definição) ao lado do mosaico dele: o nome e, por baixo quando é o escolhido, o que está a dar e a
 * barra com o que falta. [taken]: o que os sinais a seguir ao nome ocupam.
 */
internal class BesideWords(type: ListType, private val info: ChannelInfo, taken: Int = 0, /** A largura que têm. */ val blockWidth: Float = BesideLines.NAME_WIDTH) : ListText() {
    private val u = type.unit
    private val k = type.scale
    val name = ScaledName(type, info, blockWidth - taken)
    private val programme = info.programme?.let { type.line(it, type.style(18f, 470, 23f, -0.15f), blockWidth) }
    private val left = info.left?.let { type.line(it, type.style(15.5f, 500, 19f).tabular) }
    private val blockHeight = (programme?.let { it.size.height / u + 9 * k } ?: 0f) + (left?.let { it.size.height / u } ?: 0f)
    override val width = name.title.width
    override val height = name.title.height

    @Volatile private var more: ImageBitmap? = null
    override fun bake(with: WordPaint) {
        name.bake(with) { scale, paint -> picture(with, name.title.width, name.title.height, scale, paint) }
        if (more == null && blockHeight > 0) more = picture(with, blockWidth, blockHeight) { letters(0f, 0f, 1f, with.accent) }
    }

    fun DrawScope.more(x: Float, y: Float, alpha: Float, accent: Accent) {
        more?.let { paste(it, x, y, u, alpha) } ?: letters(x, y, alpha, accent)
    }

    private fun DrawScope.letters(x: Float, y: Float, alpha: Float, accent: Accent) {
        val rtl = layoutDirection == LayoutDirection.Rtl
        val all = blockWidth * u
        fun put(at: Float, w: Float) = if (rtl) x + all - at - w else x + at
        var top = y
        programme?.let {
            drawText(it, Color.White.copy(alpha = 0.82f), Offset(put(0f, it.size.width.toFloat()), top), alpha)
            top += it.size.height + 9 * k * u
        }
        left?.let {
            val w = 150 * u
            val h = 4 * u
            programmeBar(Offset(put(0f, w), top + it.size.height / 2f - h / 2), w, h, info.done, accent, alpha)
            drawText(it, Color.White.copy(alpha = 0.62f), Offset(put(w + 13 * u, it.size.width.toFloat()), top), alpha)
        }
    }
}

/** Uma linha sem mosaico, como um grupo: o nome e, por baixo, quantos canais tem. [taken]: o que os sinais a seguir ao nome ocupam. */
internal class BesideRow(type: ListType, title: String, below: String?, taken: Int) : ListText() {
    private val room = ROOM - taken
    val name = ScaledName(type, plain(title), room)
    val more = below?.let { type.line(it, type.style(18f, 470, 23f, -0.15f).tabular, room) }
    override val width = name.title.width
    override val height = name.title.height
    override fun bake(with: WordPaint) = name.bake(with) { scale, paint -> picture(with, name.title.width, name.title.height, scale, paint) }

    companion object {
        /** A largura das palavras de uma linha sem mosaico: começam no sítio dele. */
        const val ROOM = BesideLines.NAME_WIDTH + BesideLines.NAME_LEFT - BesideLines.TILE_LEFT
    }
}

/** Só um nome, sem nada do que um canal tem. */
internal fun plain(name: String) = ChannelInfo(name, null, null, null, 0f, favorite = false, locked = false, live = false, quality = null)
