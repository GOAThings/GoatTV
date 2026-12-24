package cc.slokker.itv.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix

/** As cores da app: nas TVs e nos telemóveis são sempre estas; nos computadores e nos tablets são as que se escolheram (ver [Looks]). */
object ItvColors {
    val Sky = Color(0xFF38BDF8)
    val Indigo = Color(0xFF818CF8)
    val Accent = Brush.linearGradient(listOf(Sky, Indigo))

    // Cores de texto ao estilo Apple (label / secondaryLabel / tertiaryLabel). Por cima do vídeo ou de uma imagem são sempre estas.
    val OnPicture = Color(0xFFF5F5F7)
    val OnPictureDim = Color(0xD9EBEBF5)
    val OnPictureFaint = Color(0x99EBEBF5)

    private val BACKGROUND = Color(0xFF05070D)
    val Background: Color get() = if (Looks.on) Looks.now.background else BACKGROUND
    val Text: Color get() = if (Looks.on) Looks.now.text else OnPicture
    val TextDim: Color get() = if (Looks.on) Looks.now.dim else OnPictureDim
    val TextFaint: Color get() = if (Looks.on) Looks.now.faint else OnPictureFaint

    /** Os traços, os trilhos e os realces por cima do fundo, quase sempre translúcidos. */
    val Ink: Color get() = if (Looks.on) Looks.now.text else Color.White

    /** O botão principal e a opção escolhida, e o que está escrito neles. */
    val Solid: Color get() = if (Looks.on) Looks.now.solid else Color.White
    val OnSolid: Color get() = if (Looks.on) Looks.now.onSolid else Color.Black

    /** O que está escrito por cima da cor de destaque. */
    val OnAccent: Color get() = if (Looks.on) Looks.now.onAccent else Color.White

    /** Elemento com foco: vidro claro, texto branco e contorno no gradiente da marca. */
    private val FOCUS = Color(0x33FFFFFF)
    val Focus: Color get() = if (Looks.on) Ink.copy(alpha = 0.2f) else FOCUS
    val OnFocus: Color get() = Text

    private val ERROR = Color(0xFFFF6961)
    private val ERROR_ON_LIGHT = Color(0xFFD8342B)
    val Error: Color get() = if (light) ERROR_ON_LIGHT else ERROR

    /** Os avisos e os cartões de vidro: de vidro mesmo (null), ou lisos nesta cor. */
    val Panel: Color? get() = if (Looks.on) Looks.now.balloon else null

    /** A página é clara: por trás de todos os logótipos vai uma placa escura (muitos são brancos). */
    val LogosOnPlate: Boolean get() = light

    /** O logótipo da app: numa página clara, o branco fica escuro. */
    val LogoFilter: ColorFilter? get() = if (light) DARK_LOGO else null

    private val light: Boolean get() = Looks.on && Looks.now.light

    /** O branco fica escuro, e o azul continua azul (inverte-se, e roda-se a cor meia volta). */
    private val DARK_LOGO by lazy {
        ColorFilter.colorMatrix(
            ColorMatrix(floatArrayOf(0.574f, -1.43f, -0.144f, 0f, 255f, -0.426f, -0.43f, -0.144f, 0f, 255f, -0.426f, -1.43f, 0.856f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)),
        )
    }
}
