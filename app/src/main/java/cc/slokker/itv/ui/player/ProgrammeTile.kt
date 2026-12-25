package cc.slokker.itv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.common.ProgrammePicture
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalShapes

/**
 * A imagem de um programa numa placa do tamanho de [modifier]: a que o guia traz ([url]; [film]: ver EpgInfoRules.isFilm) ou, sem
 * ela, o logótipo do canal na placa escura (com os logótipos desligados, as iniciais). A placa está lá desde o princípio, por isso
 * nada salta quando a imagem chega. [over]: o que fica por cima, sabendo se há imagem.
 */
@Composable
internal fun ProgrammeTile(
    channel: Channel,
    url: String?,
    film: Boolean,
    logos: Boolean,
    modifier: Modifier,
    /** Onde fica o logótipo quando não há imagem. */
    logo: Modifier = Modifier.fillMaxWidth(0.78f).fillMaxHeight(0.76f),
    /** Ainda não se sabe que imagem é (uns milissegundos): só a placa, para o logótipo não piscar. */
    waiting: Boolean = false,
    over: @Composable BoxScope.(picture: Boolean) -> Unit = {},
) {
    var missing by remember(url) { mutableStateOf(false) }
    Box(modifier.clip(LocalShapes.current.Picture).background(TilePlate), contentAlignment = Alignment.Center) {
        val picture = url != null && !missing
        when {
            waiting -> Unit
            picture -> ProgrammePicture(url.orEmpty(), film, Modifier.fillMaxSize(), onError = { missing = true })
            logos -> HudLogo(channel, logo)
            else -> Text(channel.name.take(2).uppercase(), style = MaterialTheme.typography.titleLarge, color = ItvColors.TextFaint)
        }
        if (!waiting) over(picture)
    }
}

/** O fundo das placas sem imagem (ou à espera dela). */
private val TilePlate = Color(0xFF1B1D23)
