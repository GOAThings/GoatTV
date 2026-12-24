package cc.slokker.itv.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import cc.slokker.itv.R

/** Inter 4 (OFL): the free font closest to SF Pro, the font of every Goat app. (O Windows abre-a de outra maneira.) */
internal fun interFont(w: Int): Font = Font(
    R.font.inter,
    weight = FontWeight(w),
    variationSettings = FontVariation.Settings(FontVariation.weight(w)),
)
