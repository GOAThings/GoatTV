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
 * [placed]). [docked]: a largura do menu que fica ao lado do canal em grande. Só contas, sem Compose.
 */
internal data class TabletFrame(val width: Float, val height: Float, val insets: FrameInsets = FrameInsets(), val docked: Float = 0f) {
    /** O que sobra para o canal e a lista. */
    private val room: Float get() = width - docked

    /**
     * A lista dos canais fica ao lado do vídeo: a janela está deitada e tem largura para os dois, ou é tão baixa que por baixo do
     * vídeo a lista já não cabia (um telemóvel dobrável aberto, uma janela pequena num computador). Senão, por baixo.
     */
    val beside: Boolean get() = width > height && (width >= 900f || (width >= 760f && height - insets.top - onTop < PROGRAMME + LIST))

    /** A altura que o vídeo teria com a lista por baixo. */
    private val onTop: Float get() = minOf((room - insets.start - insets.end) * 9 / 16, tallest)

    /** Com a lista por baixo, o que o canal e o programa podem ter de altura: não cabendo, deslizam, e a lista fica com umas linhas. */
    val programme: Float get() = (height - video.bottom - LIST).coerceAtLeast(PROGRAMME)

    /** Há espaço para o menu inteiro; senão ficam só os ícones. */
    val roomForMenu: Boolean get() = beside && width >= 1000f

    /** A altura que o vídeo grande pode ter: por baixo fica o programa. */
    private val tallest: Float get() = height * 0.7f

    /**
     * A largura da lista ao lado do vídeo (sem a margem do sistema à direita dela): estreita, para a imagem. Numa janela muito
     * larga é ela que fica com o que o vídeo não enche, em vez de duas barras pretas.
     */
    val list: Float get() = (room - tallest * 16 / 9).coerceIn(if (width < 1_100f) 300f else 342f, 520f)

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

        /** Com a lista por baixo do vídeo: a altura do canal e do programa, e a da lista, pelo menos. */
        private const val PROGRAMME = 110f
        private const val LIST = 230f

        /** A janela tem espaço para este desenho; senão (metade do ecrã, com outra app ao lado) fica o do telemóvel. */
        fun fits(width: Int, height: Int): Boolean = width >= 600 && height >= 460
    }
}
