package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.ListDividers
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.data.at
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.theme.Looks
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.ProgrammePicture
import cc.slokker.itv.ui.common.darkLogo
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.logoPlate
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.LocalOnPlayed
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.mobile.TabletPage
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent

/** Quantos dos favoritos (ou dos primeiros da lista) aparecem no início. */
private const val MINE = 40

/**
 * O início: o último canal com a imagem dele até às bordas da janela, os vistos há pouco e os canais de quem vê. Só canais: o
 * programa é sempre a segunda linha. Não abre nenhum sozinho. [playing]: o último já está a dar na janela pequena. [top] e
 * [bottomSpace]: o que tapa o cimo da página (as barras do sistema, a procura) e o fim dela.
 */
@Composable
internal fun TabletHome(vm: AppViewModel, data: PlaylistContent, current: Channel, playing: Boolean, top: Dp, bottomSpace: Dp, onOpen: (TabletPage) -> Unit, menu: ChannelMenu) {
    val s = LocalStrings.current
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val played = LocalOnPlayed.current
    // Sem os canais e os grupos com PIN: o início está sempre à vista. (Os separadores das listas não são canais.)
    val open = { c: Channel -> !vm.isGroupLocked(c.categoryId) && !vm.isChannelLocked(c) && !ListDividers.isDivider(c.name) }
    // O canal aberto por omissão pode nunca se ter visto (é o primeiro da lista): os vistos há pouco contam antes dele.
    val last = remember(data, recents, current, prefs, unlocked, playing) {
        val seen = vm.channelsOf(SpecialCategory.RECENT)
        ((if (playing || seen.any { it.key == current.key }) listOf(current) else emptyList()) + seen + current).firstOrNull(open)
    }
    val lately = remember(data, recents, last, prefs, unlocked) { vm.channelsOf(SpecialCategory.RECENT).filter { it.key != last?.key && open(it) }.distinctBy { it.key } }
    val mine = remember(data, favorites, prefs, unlocked) {
        val own = vm.channelsOf(SpecialCategory.FAVORITES).filter(open)
        // (Sem favoritos, os primeiros da lista; só se percorrem os que cabem: podem ser dezenas de milhares.)
        own.ifEmpty { vm.channelsOf(SpecialCategory.ALL).asSequence().filter(open).distinctBy { it.key }.take(MINE).toList() }
    }
    val rows = rememberRowState(vm)
    val desktop = LocalDesktop.current
    val hover = remember(desktop) { desktop?.hover() }
    fun play(channel: Channel) {
        vm.play(channel, if (channel.key == current.key) vm.selectedCategory.value else vm.groupFor(channel))
        played()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sizes = remember(maxWidth) { CardSizes.of(maxWidth) }
        // A imagem do último canal: metade da página, mas ao alto não tanto (era quase quadrada).
        val tall = minOf(maxHeight * 0.537f, maxWidth * 0.72f).coerceIn(360.dp, 660.dp)
        val list = rememberLazyListState()
        val atTop by remember { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 40 } }
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 28.dp + bottomSpace)) {
            item("last", contentType = "last") {
                if (last == null) {
                    Box(Modifier.height(top))
                } else {
                    LastChannel(vm, data, last, rows, tall, atTop, onGuide = { onOpen(TabletPage.Guide) }) {
                        if (playing && current.key == last.key) onOpen(TabletPage.Watch) else play(last)
                    }
                }
            }
            if (lately.isNotEmpty()) {
                item("lately title", contentType = "title") { RowTitle(s.watchedLately, s.tvGuide) { onOpen(TabletPage.Guide) } }
                item("lately", contentType = "cards") {
                    CardRow(lately.take(sizes.columns)) { ch -> ChannelCard(vm, data.playlist.id, ch, sizes, rows, menu, hover, playing && ch.key == current.key, { vm.groupFor(ch) }) { play(ch) } }
                }
            }
            if (mine.isNotEmpty()) {
                item("mine title", contentType = "title") {
                    RowTitle(s.yourChannels, s.allChannels) { onOpen(TabletPage.Group(vm.widestGroup())) }
                }
                cards(mine, sizes) { ch -> ChannelCard(vm, data.playlist.id, ch, sizes, rows, menu, hover, playing && ch.key == current.key, { vm.groupFor(ch) }) { play(ch) } }
            }
        }
        desktop?.ScrollBar(this, list)
        hover?.Card(vm, data.playlist.id, rows, menu) { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
        // (Num tablet a página desliza por baixo do relógio: atrás dele o fundo não deixa ver os cartões.)
        if (desktop == null && !atTop && top > 0.dp) Box(Modifier.fillMaxWidth().height(top).background(Looks.now.background.copy(alpha = 0.86f)))
    }
}

/** O grupo com todos os canais; escondido nas definições, o primeiro que se possa abrir. */
internal fun AppViewModel.widestGroup(): String {
    val groups = groupsWithLocked().filter { !isGroupLocked(it.id) }
    return (groups.firstOrNull { it.id == SpecialCategory.ALL } ?: groups.firstOrNull { it.id != SpecialCategory.RECENT && it.id != SpecialCategory.FAVORITES } ?: groups.firstOrNull())?.id ?: SpecialCategory.ALL
}

/** Os cartões de [channels], em filas de [sizes].columns; cada fila só se faz quando se vê. */
internal fun LazyListScope.cards(channels: List<Channel>, sizes: CardSizes, card: @Composable (Channel) -> Unit) {
    val columns = sizes.columns
    items((channels.size + columns - 1) / columns, key = { channels[it * columns].uid }, contentType = { "cards" }) { row ->
        CardRow(channels.subList(row * columns, minOf((row + 1) * columns, channels.size)), card)
    }
}

@Composable
private fun CardRow(channels: List<Channel>, card: @Composable (Channel) -> Unit) {
    Row(Modifier.padding(start = PAGE_SIDE, end = PAGE_SIDE, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(CARD_GAP)) {
        channels.forEach { ch -> key(ch.uid) { card(ch) } }
    }
}

/** O nome de uma fila, e aonde se vai para ver mais. */
@Composable
private fun RowTitle(title: String, link: String, onLink: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = PAGE_SIDE, end = PAGE_SIDE - 8.dp, top = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        PadText(title, 22f, Modifier.weight(1f), weight = FontWeight.SemiBold)
        PadText(link, 16.5f, Modifier.clip(LINK).clickable(onClick = onLink).padding(horizontal = 8.dp, vertical = 5.dp), weight = FontWeight.Medium, color = ItvColors.TextDim)
    }
}

/** O último canal: a imagem até às bordas da janela, a desvanecer-se para o lado do texto e para baixo, e o que está a dar nele. */
@Composable
private fun LastChannel(vm: AppViewModel, data: PlaylistContent, channel: Channel, rows: RowState, height: Dp, atTop: Boolean, onGuide: () -> Unit, onWatch: () -> Unit) {
    val s = LocalStrings.current
    val now = rememberNow()
    val entry = rememberEpg(channel, vm::cachedEpg, vm::epgFor).at(now)
    val last = rememberLastPicture(data.playlist.id, channel)
    val url = entry?.info?.image
    var failed by remember(url) { mutableStateOf(false) }
    val picture = last != null || url != null && !failed
    PictureOnTop(picture && atTop)
    // Sem imagem nenhuma o espaço dela não fica vazio: os canais sobem.
    val glow = LocalAccent.current.start
    Box(
        // (Com o teclado passa-se logo para o botão "Ver".)
        Modifier.fillMaxWidth().height(if (picture) height else minOf(height, 360.dp)).focusProperties { canFocus = false }.clickable(remember { MutableInteractionSource() }, null, onClick = onWatch)
            .then(if (picture) Modifier else Modifier.drawBehind { drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.16f), Color.Transparent), Offset(size.width * if (layoutDirection == LayoutDirection.Rtl) 0.2f else 0.8f, 0f), size.height * 1.02f)) }),
    ) {
        if (picture) {
            // No cimo, o que o sistema escreve por cima dela: os botões do Windows são brancos em todas as cores, e o relógio do
            // Android é da cor da página (fica em parte por cima do menu).
            val look = Looks.now
            val top = if (LocalDesktop.current == null && look.light) Brush.verticalGradient(0f to look.background.copy(alpha = 0.85f), 0.2f to Color.Transparent) else TOP
            Box(Modifier.fillMaxSize().fadedPicture(top)) {
                if (last != null) {
                    Image(last, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
                } else {
                    ProgrammePicture(url!!, EpgInfoRules.isFilm(entry), Modifier.fillMaxSize(), align = POSTER, onError = { failed = true })
                }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = PAGE_SIDE + 2.dp, end = PAGE_SIDE, bottom = 40.dp).widthIn(max = 720.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                // (Nas cores claras com a placa escura por trás: muitos logótipos são brancos. Os escuros têm sempre uma, clara.)
                if (rows.showLogos && channel.hasLogo()) {
                    if (Looks.now.light || darkLogo(channel)?.value == true) {
                        Box(Modifier.size(124.dp, 74.dp).clip(RoundedCornerShape(18.dp)).logoPlate(channel, TabletColors.Plate), contentAlignment = Alignment.Center) { PadLogo(channel, 92.dp, 48.dp, ink = ON_PLATE) }
                    } else {
                        PadLogo(channel, 118.dp, 58.dp)
                    }
                }
                BigName(channel.name)
            }
            if (entry != null) {
                PadText(entry.title, 21.5f, Modifier.padding(top = 14.dp), weight = FontWeight.SemiBold, lines = 2)
                Row(Modifier.padding(top = 11.dp), horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
                    PadText(formatTime(entry.startMs), 16.5f, color = ItvColors.TextDim, digits = true)
                    PadProgress(entry.progress(now), LocalAccent.current, Modifier.width(210.dp), height = 4.5.dp)
                    PadText(formatTime(entry.endMs), 16.5f, color = ItvColors.TextDim, digits = true)
                    PadText(s.minutesLeft(entry.minutesLeft(now)), 16.5f, color = ItvColors.TextDim, digits = true)
                }
            } else {
                PadText(s.noGuideInfo, 16.5f, Modifier.padding(top = 12.dp), color = ItvColors.TextDim)
            }
            Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LargeButton(ItvIcons.Play, s.watch, filled = true, onClick = onWatch)
                LargeButton(ItvIcons.Calendar, s.tvGuide, onClick = onGuide)
            }
        }
    }
}

/** O nome do canal em grande; um nome comprido fica mais pequeno, para caber. */
@Composable
internal fun BigName(name: String, largest: Float = 58f, modifier: Modifier = Modifier) {
    val size = largest * when {
        name.length <= 12 -> 1f
        name.length <= 18 -> 0.8f
        name.length <= 26 -> 0.64f
        else -> 0.52f
    }
    Text(name, modifier, color = ItvColors.Text, fontSize = size.sp, lineHeight = 1.1.em, fontWeight = FontWeight.Bold, letterSpacing = (-0.03).em, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun LargeButton(icon: ImageVector, title: String, filled: Boolean = false, onClick: () -> Unit) {
    val ink = if (filled) ItvColors.OnSolid else ItvColors.Text
    Row(
        Modifier.height(48.dp).clip(LARGE).background(if (filled) ItvColors.Solid else TabletColors.Raised.copy(alpha = 0.17f)).clickable(onClick = onClick).padding(start = 18.dp, end = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(21.dp))
        PadText(title, 17f, weight = FontWeight.SemiBold, color = ink)
    }
}

/** Some-se para baixo e para o lado do texto, sem uma borda em lado nenhum (a imagem desenha-se à parte, e a máscara corta-a). */
private fun Modifier.fadedPicture(top: Brush): Modifier = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithCache {
    // Inteira só depois do texto: numa janela estreita ele chega mais longe.
    val whole = (maxOf(size.width * 0.58f, 640.dp.toPx()) / size.width).coerceAtMost(1f)
    val stops = listOf(0f to 0.04f, 0.345f * whole to 0.2f, 0.69f * whole to 0.62f, whole to 1f).map { (at, alpha) -> at to Color.Black.copy(alpha = alpha) }
    val side = Brush.horizontalGradient(*(if (layoutDirection == LayoutDirection.Rtl) stops.map { (at, color) -> 1f - at to color }.reversed() else stops).toTypedArray())
    onDrawWithContent {
        drawContent()
        drawRect(top)
        drawRect(DOWN, blendMode = BlendMode.DstIn)
        drawRect(side, blendMode = BlendMode.DstIn)
    }
}

private val TOP = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.42f), 0.22f to Color.Transparent)
private val DOWN = Brush.verticalGradient(0.38f to Color.Black, 0.66f to Color.Black.copy(alpha = 0.5f), 0.99f to Color.Transparent)

/** Um cartaz fica à direita, longe do texto. */
private val POSTER = BiasAlignment(0.5f, 0f)
private val LARGE = RoundedCornerShape(14.dp)
private val LINK = RoundedCornerShape(8.dp)
