package cc.slokker.itv.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import cc.slokker.itv.data.EpgInfoRules
import coil3.compose.AsyncImage
import kotlin.math.roundToInt

/**
 * A imagem que o guia traz de um programa, num cartão deitado: uma cena enche-o; um cartaz fica inteiro ao meio, por cima de uma
 * cópia dele desfocada. [film]: ver EpgInfoRules.isFilm. [onError]: não se conseguiu ir buscar (quem chama põe outra coisa).
 * [align]: onde fica o cartaz, ou que parte da cena se vê.
 */
@Composable
fun ProgrammePicture(url: String, film: Boolean, modifier: Modifier = Modifier, align: Alignment = Alignment.Center, onError: () -> Unit = {}) {
    // A forma só se sabe quando chega: até lá não se mostra nada. (O tamanho é da imagem, seja filme ou não: a mesma imagem noutro programa não se vai
    // buscar outra vez, e à espera disso o cartão ficava vazio.)
    var size by remember(url) { mutableStateOf<IntSize?>(null) }
    val ratio = size?.let { EpgInfoRules.pictureRatio(it.width, it.height, film) }
    Box(modifier.clipToBounds()) {
        if ((ratio ?: 1f) < 1f) {
            AsyncImage(
                url, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(18.dp).drawWithContent {
                    drawContent()
                    drawRect(Color.Black.copy(alpha = 0.45f))
                },
            )
        }
        AsyncImage(
            url, contentDescription = null, contentScale = remember(film) { TrueShape(film) }, alignment = align,
            onSuccess = { size = IntSize(it.result.image.width, it.result.image.height) },
            onError = { onError() },
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (ratio == null) 0f else 1f },
        )
    }
}

/** Desenha a imagem na forma verdadeira dela: uma cena enche o cartão e corta-se o que sobra, um cartaz fica com a altura toda. */
private class TrueShape(private val film: Boolean) : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        val ratio = EpgInfoRules.pictureRatio(srcSize.width.roundToInt(), srcSize.height.roundToInt(), film)
        val height = if (ratio < 1f) dstSize.height else maxOf(dstSize.height, dstSize.width / ratio)
        return ScaleFactor(height * ratio / srcSize.width, height / srcSize.height)
    }
}
