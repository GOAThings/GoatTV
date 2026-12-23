package cc.slokker.itv.ui.tablet

import androidx.compose.ui.graphics.vector.ImageVector
import cc.slokker.itv.ui.glass.ItvIcons

/** Os ícones que só os tablets usam (os outros são os do [ItvIcons]). */
internal object TabletIcons {
    val Home: ImageVector by lazy { ItvIcons.icon("Home", "M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z") }

    val HomeOutline: ImageVector by lazy {
        ItvIcons.icon("HomeOutline", "M12,5.69l5,4.5V18h-2v-6H9v6H7v-7.81l5,-4.5M12,3L2,12h3v8h6v-6h2v6h6v-8h3L12,3z")
    }

    /** O menu ao lado (a coluna estreita à esquerda de uma janela). */
    val Side: ImageVector by lazy {
        ItvIcons.icon(
            "Side",
            "M20,4H4C2.9,4 2,4.9 2,6v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6C22,4.9 21.1,4 20,4zM4,18V6h4v12H4zM20,18H10V6h10V18z",
        )
    }

    /** Há outras à escolha (as duas setas, para cima e para baixo). */
    val Choices: ImageVector by lazy {
        ItvIcons.icon("Choices", "M12,5.83L15.17,9l1.41,-1.41L12,3 7.41,7.59 8.83,9 12,5.83zM12,18.17L8.83,15l-1.41,1.41L12,21l4.59,-4.59L15.17,15 12,18.17z")
    }

    /** O canal que se ouve. */
    val Sound: ImageVector by lazy {
        ItvIcons.icon(
            "Sound",
            "M3,9v6h4l5,5V4L7,9H3zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71" +
                "s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z",
        )
    }

    /** Voltar ao direto. */
    val ToLive: ImageVector by lazy { ItvIcons.icon("ToLive", "M6,18l8.5,-6L6,6v12zM16,6v12h2V6h-2z") }

    /** Vários canais, todos do mesmo tamanho. */
    val Tiles: ImageVector by lazy {
        ItvIcons.icon(
            "Tiles",
            "M21,4H3C1.9,4 1,4.9 1,6v12c0,1.1 0.9,2 2,2h18c1.1,0 2,-0.9 2,-2V6C23,4.9 22.1,4 21,4zM3,11V6h8v5H3zM13,6h8v5h-8V6zM3,13h8v5H3V13zM13,18v-5h8v5H13z",
        )
    }

    /** Um canal em grande e os outros por baixo. */
    val BigTile: ImageVector by lazy {
        ItvIcons.icon("BigTile", "M21,4H3C1.9,4 1,4.9 1,6v12c0,1.1 0.9,2 2,2h18c1.1,0 2,-0.9 2,-2V6C23,4.9 22.1,4 21,4zM21,14H3V6h18V14z")
    }
}
