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

/** O ícone da app, com o tamanho e os cantos de quem o mostra. */
@Composable
internal fun AppIconImage(size: Dp, shape: Shape) {
    // The adaptive icon's two layers, background then foreground, cropped to the part a launcher shows.
    Box(Modifier.size(size).clip(shape)) {
        for (layer in intArrayOf(R.mipmap.ic_launcher_background, R.mipmap.ic_launcher_foreground)) {
            Image(
                painterResource(layer),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.45f; scaleY = 1.45f },
            )
        }
    }
}

/**
 * As novidades das notas da versão (as do GitHub, em Markdown): os primeiros pontos de lista, sem negrito. Notas sem
 * lista dão as primeiras linhas que não são títulos ("Android TV:").
 */
internal fun releaseHighlights(notes: String, max: Int = 3): List<String> = Versions.highlights(notes, max)
