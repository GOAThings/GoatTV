package cc.slokker.itv.ui.theme

import android.content.res.Resources
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.LoadedFont
import androidx.compose.ui.InternalComposeUiApi
import cc.slokker.itv.R

private val file: ByteArray by lazy { Resources.open(R.font.inter).use { it.readBytes() } }

/** Inter 4 (OFL), a mesma do Android: um só ficheiro com todos os pesos. */
@OptIn(InternalComposeUiApi::class)
internal fun interFont(w: Int): Font = LoadedFont("inter-$w", { file }, FontWeight(w), FontStyle.Normal, FontVariation.Settings(FontVariation.weight(w)))
