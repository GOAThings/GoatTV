package cc.slokker.itv.ui.tablet

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.roundToInt

/** O que o sistema ocupa em cada lado da janela (as barras e os recortes do ecrã), em dp. */
internal data class FrameInsets(val start: Float = 0f, val top: Float = 0f, val end: Float = 0f, val bottom: Float = 0f)

/** O canto do mini-leitor. */
internal data class MiniCorner(val start: Boolean = false, val top: Boolean = false)

/**
 * As medidas da janela e onde fica o vídeo em cada sítio, em dp (PadFrame no iPad, com os mesmos números). A janela conta
 * inteira, com o que o sistema tapa ([insets]) lá dentro. Conta-se do lado onde começa a leitura: em árabe é o direito (ver
 * [placed]). [docked]: a largura do menu que fica ao lado do canal em grande (só num computador). Só contas, sem Compose.
 */
internal data class TabletFrame(val width: Float, val height: Float, val insets: FrameInsets = FrameInsets(), val docked: Float = 0f) {
    /** O que sobra para o canal e a lista. */
    private val room: Float get() = width - docked

    /** Deitado: a lista dos canais fica ao lado do vídeo. Ao alto, por baixo. */
    val beside: Boolean get() = room > height && room >= 900f

    /** Há espaço para o menu inteiro; senão ficam só os ícones. */
    val roomForMenu: Boolean get() = beside && width >= 1000f

    /** A altura que o vídeo grande pode ter: por baixo fica o programa. (Com o menu preso ao lado, o ecrã é o de um computador.) */
    private val tallest: Float get() = height * if (docked > 0f) 0.7f else 0.64f

    /**
     * A largura da lista ao lado do vídeo (sem a margem do sistema à direita dela). Numa janela de computador muito larga, é
     * ela que fica com o que o vídeo não enche, em vez de duas barras pretas.
     */
    val list: Float
        get() {
            val usual = (room * 0.32f).roundToInt().toFloat().coerceIn(330f, 400f)
            return if (docked > 0f) (room - tallest * 16 / 9).coerceIn(usual, 520f) else usual
        }

    /** O vídeo grande, com a lista ao lado ou por baixo. */
    val video: Rect
        get() {
            val w = room - insets.start - insets.end - if (beside) list else 0f
            return Rect(Offset(insets.start + docked, insets.top), Size(w, minOf(w * 9 / 16, tallest).roundToInt().toFloat()))
        }

    val full: Rect get() = Rect(0f, 0f, width, height)

    /** O mini-leitor, num dos cantos. [menu]: a largura do menu à vista. [lift]: o que está em baixo e não se deve tapar. */
    fun mini(corner: MiniCorner, menu: Float, lift: Float): Rect {
        val w = if (beside) 304f else 272f
        val h = w * 9 / 16
        val x = if (corner.start) menu + 18f else width - insets.end - w - 18f
        val y = if (corner.top) insets.top + 12f else height - maxOf(insets.bottom, 18f) - 4f - h - lift
        return Rect(Offset(x, y), Size(w, h))
    }

    /** O canto mais perto de ([x], [y]), onde o centro do mini-leitor foi parar ao largá-lo. */
    fun corner(x: Float, y: Float, menu: Float) = MiniCorner(start = x < (width + menu) / 2, top = y < height / 2)

    /** Onde [rect] fica mesmo na janela, a contar da esquerda. */
    fun placed(rect: Rect, rtl: Boolean): Rect = if (rtl) Rect(width - rect.right, rect.top, width - rect.left, rect.bottom) else rect

    companion object {
        const val MENU = 236f
        const val RAIL = 76f

        /** A janela tem espaço para este desenho; senão (metade do ecrã, com outra app ao lado) fica o do telemóvel. */
        fun fits(width: Int, height: Int): Boolean = width >= 600 && height >= 480
    }
}
