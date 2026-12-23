package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// O desenho dos tablets é o do iPad (tvos/iPhone/Pad*.swift): as mesmas cores, formas e medidas.

/** As cores dos tablets (PadTheme no iPad). */
internal object TabletColors {
    /** O menu à esquerda e a lista dos canais. */
    val Side = Color(0xFF0E0F13)
    val Card = Color(0xFF15161A)
    /** A linha escolhida: a página do menu, o canal a dar na lista. */
    val Raised = Color.White.copy(alpha = 0.1f)
    val Pill = Color.White.copy(alpha = 0.09f)
    val Line = Color.White.copy(alpha = 0.07f)
    val Live = Color(0xFFF2777E)
}

internal object TabletShapes {
    /** O cartão "Continuar". */
    val Hero = RoundedCornerShape(22.dp)
    val Card = RoundedCornerShape(14.dp)
    val Row = RoundedCornerShape(13.dp)
    val Pill = RoundedCornerShape(12.dp)
    val Mini = RoundedCornerShape(14.dp)
}
