package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.at
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.LocalChannelLogos
import cc.slokker.itv.ui.common.ProgrammePicture
import cc.slokker.itv.ui.common.logoPlate
import cc.slokker.itv.ui.common.menuClick
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.morph.holdRing
import cc.slokker.itv.ui.morph.rememberChannelSpot
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent

/** A margem das páginas de canais, dos lados, e o espaço entre os cartões. */
internal val PAGE_SIDE = 28.dp
internal val CARD_GAP = 22.dp

/** Quantos cartões cabem lado a lado, e o tamanho de cada imagem: numa janela maior há mais cartões, e não maiores. */
internal class CardSizes(val columns: Int, val width: Dp) {
    val height: Dp get() = width * 9 / 16

    companion object {
        private val SMALLEST = 200.dp

        fun of(room: Dp): CardSizes {
            val inside = room - PAGE_SIDE * 2
            val columns = ((inside + CARD_GAP) / (SMALLEST + CARD_GAP)).toInt().coerceAtLeast(2)
            return CardSizes(columns, (inside - CARD_GAP * (columns - 1)) / columns)
        }
    }
}

/**
 * Um canal: a imagem do que está a dar, com o logótipo num canto, e por baixo o número, o nome e o programa. Manter o dedo nele
 * (ou o botão direito do rato) abre o menu, e num computador o rato parado abre um cartão maior ([hover]). [group]: o grupo por
 * onde se anda nele, só visto quando faz falta (procurá-lo percorre a lista).
 */
@Composable
internal fun ChannelCard(
    vm: AppViewModel, playlist: String, channel: Channel, sizes: CardSizes, rows: RowState, menu: ChannelMenu, hover: CardHover?, playing: Boolean, group: () -> String, onClick: () -> Unit,
) {
    val now = rememberNow()
    val entry = rememberEpg(channel, vm::cachedEpg, vm::epgFor).at(now)
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    // (O menu sai do que está escrito por baixo da imagem.)
    val spot = rememberChannelSpot(channel, menu, source, group) { CardText(channel, entry, rows, playing = false, menu = true, Modifier.padding(horizontal = 14.dp)) }
    Column(
        (hover?.on(channel, spot, onClick) ?: Modifier).width(sizes.width).menuClick(
            onMenu = {
                hover?.close()
                menu.open(spot)
            },
            interactionSource = source, indication = null,
            onClick = {
                hover?.close()
                onClick()
            },
        ),
    ) {
        val lit = over || focused && LocalDesktop.current.showsFocus
        ChannelPicture(
            vm, playlist, channel, entry, now, rows,
            Modifier.holdRing(source, 14.dp).fillMaxWidth().height(sizes.height).clip(CARD_SHAPE)
                .border(if (lit) 2.dp else 1.dp, ItvColors.Ink.copy(alpha = if (lit) 0.55f else 0.08f), CARD_SHAPE),
        )
        CardText(channel, entry, rows, playing, menu = false, Modifier.onPlaced { spot.at = it }.padding(horizontal = 3.dp))
    }
}

/** O número, o nome e o programa; [menu]: no cimo do menu dele. */
@Composable
private fun CardText(channel: Channel, entry: EpgEntry?, rows: RowState, playing: Boolean, menu: Boolean, modifier: Modifier) {
    val ink = RowInk.of(menu)
    Column(modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (rows.showNumbers) PadText("${channel.num}", 16.5f, weight = FontWeight.Medium, color = ink.faint, digits = true)
            PadText(channel.name, 16.5f, Modifier.weight(1f, fill = false), weight = FontWeight.SemiBold, color = if (playing) LocalAccent.current.start else ink.text)
            if (rows.isLocked(channel)) Icon(ItvIcons.Lock, null, tint = ink.faint, modifier = Modifier.size(13.dp))
            if (rows.isFavorite(channel)) Icon(ItvIcons.Star, null, tint = PhoneColors.FavoriteGold, modifier = Modifier.size(14.dp))
        }
        // (Sem guia a linha fica na mesma: os cartões têm todos a mesma altura.)
        PadText(entry?.title ?: LocalStrings.current.noGuideInfo, 14.5f, Modifier.padding(top = 2.dp), color = if (entry == null) ink.faint else ink.dim)
    }
}

/**
 * O que o canal está a dar: a imagem do guia, a última que se viu dele (não se abre nenhum canal para a ter: gastava a ligação
 * da lista) ou, sem nenhuma, o logótipo numa placa. O de um canal com PIN não se mostra. [large]: no cartão maior.
 */
@Composable
internal fun ChannelPicture(vm: AppViewModel, playlist: String, channel: Channel, entry: EpgEntry?, now: Long, rows: RowState, modifier: Modifier, large: Boolean = false) {
    val locked = rows.isLocked(channel)
    val url = entry?.info?.image?.takeUnless { locked }
    var failed by remember(url) { mutableStateOf(false) }
    val last = if (locked || url != null && !failed) null else rememberLastPicture(playlist, channel)
    val picture = !locked && (url != null && !failed || last != null)
    Box(modifier.background(TabletColors.Plate)) {
        if (last != null) {
            Image(last, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium)
        } else if (url != null && !failed) {
            ProgrammePicture(url, EpgInfoRules.isFilm(entry), Modifier.fillMaxSize(), onError = { failed = true })
        }
        if (picture) Box(Modifier.fillMaxSize().drawBehind { drawRect(SHADE) })
        val chip = if (large) CHIP_LARGE else CHIP
        if (!picture) {
            PlateLogo(channel, rows, if (large) 0.5f else 0.52f, Modifier.fillMaxSize())
        } else if (rows.showLogos && channel.hasLogo()) {
            Box(Modifier.padding(if (large) 11.dp else 9.dp).height(chip.height).clip(RoundedCornerShape(10.dp)).logoPlate(channel, CHIP_COLOR).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                PadLogo(channel, chip.logo, chip.height - 12.dp, ink = ON_PLATE)
            }
        }
        if (entry != null) PictureProgress(entry.progress(now), Modifier.align(Alignment.BottomCenter).padding(horizontal = 11.dp, vertical = 10.dp))
    }
}

/** O logótipo ao meio de uma placa escura (também nas cores claras: muitos são brancos). Os escuros têm nela outra, clara. */
@Composable
internal fun PlateLogo(channel: Channel, rows: RowState, share: Float, modifier: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val place = Modifier.clip(RoundedCornerShape(12.dp)).logoPlate(channel, Color.Transparent, rows.showLogos).padding(horizontal = 12.dp, vertical = 8.dp)
        PadLogo(channel, maxWidth * share, maxHeight * 0.46f, place, initials = !rows.showLogos, ink = ON_PLATE)
    }
}

/** A lista (ou quem usa a app) deu um logótipo ao canal. */
@Composable
internal fun Channel.hasLogo(): Boolean = LocalChannelLogos.current[key] != null || logo != null

/** As iniciais por cima de uma placa, que é escura em todas as cores. */
internal val ON_PLATE = Color.White.copy(alpha = 0.55f)

/** Quanto já passou, por cima da imagem: branco em todas as cores. */
@Composable
internal fun PictureProgress(value: Float, modifier: Modifier = Modifier, height: Dp = 3.5.dp) {
    val brush = SOLID_WHITE
    Box(
        modifier.fillMaxWidth().height(height).drawWithContent {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(TRACK, cornerRadius = round)
            val done = size.width * value.coerceIn(0f, 1f)
            if (done > 0f) drawRoundRect(brush, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - done else 0f, 0f), Size(done, size.height), round)
        },
    )
}

/** A última imagem que se viu de [channel], ou null (ver LastPictures). */
@Composable
internal fun rememberLastPicture(playlist: String, channel: Channel): ImageBitmap? {
    val context = LocalContext.current
    val version by LastPictures.version.collectAsStateWithLifecycle()
    // Pela lista e pelo canal: noutro, a do anterior sai logo.
    var picture by remember(playlist, channel.key) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(playlist, channel.key, version) { picture = LastPictures.load(context, playlist, channel) }
    return picture
}

private class Chip(val height: Dp, val logo: Dp)

private val CHIP = Chip(34.dp, 44.dp)
private val CHIP_LARGE = Chip(42.dp, 58.dp)
private val CHIP_COLOR = Color(0xCC0B0C10)
private val TRACK = Color.White.copy(alpha = 0.28f)
private val SOLID_WHITE = Color.White.copy(alpha = 0.92f)
private val SHADE = Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color(0x80060709))
internal val CARD_SHAPE = RoundedCornerShape(14.dp)
