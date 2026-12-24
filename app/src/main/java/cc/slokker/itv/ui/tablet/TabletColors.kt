package cc.slokker.itv.ui.tablet

import androidx.compose.ui.graphics.Color
import cc.slokker.itv.ui.theme.Looks

/** As cores dos ecrãs grandes (computadores e tablets), as que se escolheram (ver [Looks]). */
internal object TabletColors {
    private val ink: Color get() = Looks.now.text
    private val light: Boolean get() = Looks.now.light

    /** As páginas: vê-se por trás o fundo da janela (ver Backdrop). */
    val Page = Color.Transparent

    /** O menu ao lado das páginas; [Panel] quando se abre por cima da imagem ou de uma página. */
    val Side: Color get() = Looks.now.side
    val Panel: Color get() = Looks.now.sheet

    /** O que está escrito na página do menu em que se está. */
    val Selected: Color get() = Looks.now.selected
    val Card: Color get() = Looks.now.card

    /** A linha escolhida: a página do menu, o canal a dar na lista. */
    val Raised: Color get() = ink.copy(alpha = if (light) 0.075f else 0.1f)
    val Pill: Color get() = ink.copy(alpha = if (light) 0.075f else 0.1f)
    val Line: Color get() = ink.copy(alpha = if (light) 0.10f else 0.08f)
    val Live = Color(0xFFF2777E)

    /** Os menus em balão. */
    val Balloon: Color get() = Looks.now.balloon

    // O guia: o agora, um programa, quanto já passou do que está a dar, um que já deu, um buraco e o escolhido.
    val Now = Color(0xFFFF5A5F)
    val Cell: Color get() = if (light) Color.White else Looks.now.over(0.07f)
    val PassedPart: Color get() = ink.copy(alpha = if (light) 0.07f else 0.10f)
    val PastCell: Color get() = Looks.now.over(if (light) 0.035f else 0.025f)
    val Hole: Color get() = Looks.now.over(0.02f)
    val PickedCell: Color get() = Looks.now.solid

    /** Por trás dos logótipos: escura também no claro, porque muitos são brancos. */
    val Plate: Color get() = Looks.now.plate

    /** O mesmo onde só faz falta numa página clara. */
    val LogoPlate: Color get() = if (light) Looks.now.plate else Color.Transparent
}
