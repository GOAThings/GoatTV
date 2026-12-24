package cc.slokker.itv.ui.tablet

import androidx.compose.ui.graphics.Color
import cc.slokker.itv.desktop.Looks

/** As cores dos ecrãs grandes, as que se escolheram (ver [Looks]). Nos tablets são sempre as mesmas. */
internal object TabletColors {
    private val ink: Color get() = Looks.now.text
    private val light: Boolean get() = Looks.now.light

    /** Por trás das páginas vê-se o fundo da janela (ver Backdrop). */
    val Page = Color.Transparent
    val Side: Color get() = Looks.now.side
    val Panel: Color get() = Looks.now.sheet
    val Selected: Color get() = Looks.now.selected
    val Card: Color get() = Looks.now.card
    val Raised: Color get() = ink.copy(alpha = if (light) 0.075f else 0.1f)
    val Pill: Color get() = ink.copy(alpha = if (light) 0.075f else 0.1f)
    val Line: Color get() = ink.copy(alpha = if (light) 0.10f else 0.08f)
    val Live = Color(0xFFF2777E)

    /** O agora no guia. */
    val Now = Color(0xFFFF5A5F)

    /** Por trás dos logótipos numa página clara: muitos são brancos. */
    val LogoPlate: Color get() = if (light) Looks.now.plate else Color.Transparent
    val Balloon: Color get() = Looks.now.balloon
    val Cell: Color get() = if (light) Color.White else Looks.now.over(0.07f)
    val PastCell: Color get() = Looks.now.over(if (light) 0.035f else 0.025f)
    val PassedPart: Color get() = ink.copy(alpha = if (light) 0.07f else 0.10f)
    val Hole: Color get() = Looks.now.over(0.02f)
    val PickedCell: Color get() = Looks.now.solid
}
