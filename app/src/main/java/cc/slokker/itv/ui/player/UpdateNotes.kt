package cc.slokker.itv.ui.player

import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import cc.slokker.itv.R
import cc.slokker.itv.data.Versions

/**
 * As novidades das notas da versão (as do GitHub, em Markdown): os primeiros pontos de lista, sem negrito. Notas sem
 * lista dão as primeiras linhas que não são títulos ("Android TV:").
 */
internal fun releaseHighlights(notes: String, max: Int = 3): List<String> = Versions.highlights(notes, max)
