package cc.slokker.itv.ui.tablet

import androidx.compose.ui.graphics.Color
import cc.slokker.itv.ui.theme.ItvColors

/** As cores dos tablets (PadTheme no iPad). (No Windows escolhem-se: tem outra versão deste ficheiro, ver Looks.) */
internal object TabletColors {
    /** O fundo de uma página. */
    val Page = ItvColors.Background
    /** O menu à esquerda e a lista dos canais; [Panel] quando se abrem por cima da imagem ou de uma página. */
    val Side = Color(0xFF0E0F13)
    val Panel = Side
    /** O que está escrito na página do menu em que se está. */
    val Selected = ItvColors.Text
    val Card = Color(0xFF15161A)
    /** A linha escolhida: a página do menu, o canal a dar na lista. */
    val Raised = Color.White.copy(alpha = 0.1f)
    val Pill = Color.White.copy(alpha = 0.09f)
    val Line = Color.White.copy(alpha = 0.07f)
    val Live = Color(0xFFF2777E)
    /** O agora no guia. */
    val Now = Live
    /** Por trás dos logótipos do guia, se a página for clara (aqui nunca é). */
    val LogoPlate = Color.Transparent
    /** Os menus em balão. */
    val Balloon = Color(0xFF1B1C21)

    // A grelha do guia: um programa, um que já passou, um buraco e o escolhido.
    val Cell = Color(0xFF1C1D21)
    val PastCell = Color(0xFF121316)
    val Hole = Color(0xFF101114)
    val PickedCell = Color(0xFFF2F2F3)
    /** Quanto já passou do que está a dar (só num computador). */
    val PassedPart = Color.White.copy(alpha = 0.10f)
}
