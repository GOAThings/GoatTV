package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

// O desenho dos tablets é o do iPad (tvos/iPhone/Pad*.swift): as mesmas cores, formas e medidas.

internal object TabletShapes {
    /** O cartão "Continuar". */
    val Hero = RoundedCornerShape(22.dp)
    val Card = RoundedCornerShape(14.dp)
    val Row = RoundedCornerShape(13.dp)
    val Pill = RoundedCornerShape(12.dp)
    val Mini = RoundedCornerShape(14.dp)
}
