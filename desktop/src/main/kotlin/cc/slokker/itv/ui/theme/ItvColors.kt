package cc.slokker.itv.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import cc.slokker.itv.desktop.Looks

/** As cores da app, as que se escolheram (ver [Looks]). No Android são sempre as mesmas. */
object ItvColors {
    val Sky = Color(0xFF38BDF8)
    val Indigo = Color(0xFF818CF8)
    val Background: Color get() = Looks.now.background
    val Text: Color get() = Looks.now.text
    val TextDim: Color get() = Looks.now.dim
    val TextFaint: Color get() = Looks.now.faint

    // Por cima do vídeo ou de uma imagem é tudo branco, em todas as cores.
    val OnPicture = Color(0xFFF5F5F7)
    val OnPictureDim = Color(0xD9EBEBF5)
    val OnPictureFaint = Color(0x99EBEBF5)
    val Ink: Color get() = Looks.now.text
    val Solid: Color get() = Looks.now.solid
    val OnSolid: Color get() = Looks.now.onSolid
    val OnAccent: Color get() = Looks.now.onAccent
    val Panel: Color? get() = Looks.now.balloon
    val LogosOnPlate: Boolean get() = Looks.now.light
    val LogoFilter: ColorFilter? get() = if (Looks.now.light) DARK_LOGO else null
    val Focus: Color get() = Ink.copy(alpha = 0.2f)
    val OnFocus: Color get() = Text
    val Error: Color get() = if (Looks.now.light) Color(0xFFD8342B) else Color(0xFFFF6961)
    val Accent = Brush.linearGradient(listOf(Sky, Indigo))

    /** O logótipo para um fundo claro: o branco fica escuro, e o azul continua azul (inverte-se, e roda-se a cor meia volta). */
    private val DARK_LOGO by lazy {
        ColorFilter.colorMatrix(
            ColorMatrix(floatArrayOf(0.574f, -1.43f, -0.144f, 0f, 255f, -0.426f, -0.43f, -0.144f, 0f, 255f, -0.426f, -1.43f, 0.856f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)),
        )
    }
}
