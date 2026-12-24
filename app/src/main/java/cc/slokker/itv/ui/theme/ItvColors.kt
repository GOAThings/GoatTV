package cc.slokker.itv.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter

/** As cores da app. (No Windows escolhem-se: tem outra versão deste ficheiro, ver Looks.) */
object ItvColors {
    val Sky = Color(0xFF38BDF8)
    val Indigo = Color(0xFF818CF8)
    val Background = Color(0xFF05070D)

    // Cores de texto ao estilo Apple (label / secondaryLabel / tertiaryLabel).
    val Text = Color(0xFFF5F5F7)
    val TextDim = Color(0xD9EBEBF5)
    val TextFaint = Color(0x99EBEBF5)

    // Os mesmos por cima do vídeo ou de uma imagem.
    val OnPicture = Text
    val OnPictureDim = TextDim
    val OnPictureFaint = TextFaint

    /** Os traços, os trilhos e os realces por cima do fundo, quase sempre translúcidos. */
    val Ink = Color.White

    /** O botão principal e a opção escolhida, e o que está escrito neles. */
    val Solid = Color.White
    val OnSolid = Color.Black

    /** O que está escrito por cima da cor de destaque. */
    val OnAccent = Color.White

    /** Os avisos e os cartões de vidro são mesmo de vidro; uma cor aqui fá-los lisos. */
    val Panel: Color? = null

    /** A página é clara: por trás de todos os logótipos vai uma placa escura (aqui, só dos claros numa linha branca). */
    val LogosOnPlate = false

    /** O logótipo da app como é. */
    val LogoFilter: ColorFilter? = null

    /** Elemento com foco: vidro claro, texto branco e contorno no gradiente da marca. */
    val Focus = Color(0x33FFFFFF)
    val OnFocus = Text

    val Error = Color(0xFFFF6961)

    val Accent = Brush.linearGradient(listOf(Sky, Indigo))
}
