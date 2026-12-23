package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.data.at
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.menuClick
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
import java.util.Calendar
import kotlin.math.roundToInt

/** A margem das páginas de cartões, à volta. */
private val PAGE = 28.dp

/** Quantos canais aparecem em "A dar agora". */
private const val ON_NOW = 12

/**
 * O início nos tablets: o último canal num cartão grande, com a última imagem que se viu dele, e o que está a dar agora. Não
 * abre nenhum canal sozinho. [playing]: o último canal já está a dar no mini-leitor ("Ver" só o abre em grande).
 */
@Composable
internal fun TabletHome(vm: AppViewModel, data: PlaylistContent, current: Channel, playing: Boolean, bottomSpace: Dp, onOpen: (TabletPage) -> Unit, menu: ChannelMenu) {
    val s = LocalStrings.current
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val played = LocalOnPlayed.current
    // Sem os canais e os grupos com PIN: o início está sempre à vista.
    val open = { c: Channel -> !vm.isGroupLocked(c.categoryId) && !vm.isChannelLocked(c) }
    val last = remember(data, recents, current, prefs, unlocked) { (listOf(current) + vm.channelsOf(SpecialCategory.RECENT)).firstOrNull(open) }
    val cards = remember(data, favorites, recents, last, prefs, unlocked) {
        onNow(vm.channelsOf(SpecialCategory.FAVORITES), vm.channelsOf(SpecialCategory.RECENT), vm.channelsOf(SpecialCategory.ALL), last, open)
    }
    val anyFavorite = remember(data, favorites, prefs, unlocked) { vm.channelsOf(SpecialCategory.FAVORITES).isNotEmpty() }
    val rows = rememberRowState(vm)
    fun play(channel: Channel) {
        vm.play(channel, if (channel.key == current.key) vm.selectedCategory.value else vm.groupFor(channel))
        played()
    }
    CardGrid(bottomSpace) {
        wide("greeting") {
            val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
            PadText(s.greeting(hour), 30f, Modifier.padding(bottom = 4.dp), weight = FontWeight.ExtraBold)
        }
        if (last != null) {
            wide("continue") {
                ContinueCard(vm, data, last, rows, Modifier.padding(bottom = 12.dp), onGuide = { onOpen(TabletPage.Guide) }) {
                    if (playing && current.key == last.key) onOpen(TabletPage.Watch) else play(last)
                }
            }
        }
        if (cards.isNotEmpty()) {
            wide("on now") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PadText(s.homeOnNow, 20f, Modifier.weight(1f), weight = FontWeight.Bold)
                    PadText(
                        if (anyFavorite) s.favorites else s.all, 15f,
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpen(if (anyFavorite) TabletPage.Favorites else TabletPage.Group(SpecialCategory.ALL)) }.padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
                        weight = FontWeight.SemiBold, color = ItvColors.TextFaint,
                    )
                }
            }
            items(cards, key = { it.uid }) { ch -> ChannelTile(vm, ch, ch.key == current.key && playing, rows, menu, { vm.groupFor(ch) }) { play(ch) } }
        }
    }
}

/**
 * O que está a dar agora, no início: os favoritos, depois os vistos há pouco e os primeiros da lista, sem repetir nem o do
 * cartão grande ([last]). Só percorre os que cabem: a lista pode ter dezenas de milhares.
 */
internal fun onNow(favorites: List<Channel>, recents: List<Channel>, all: List<Channel>, last: Channel?, open: (Channel) -> Boolean): List<Channel> {
    val seen = hashSetOf(last?.key)
    return (favorites.asSequence().filter(open) + recents.asSequence().filter(open) + all.asSequence().filter(open)).filter { seen.add(it.key) }.take(ON_NOW).toList()
}

/** Os canais de um grupo em cartões, com o que está a dar. */
@Composable
internal fun TabletGroup(vm: AppViewModel, data: PlaylistContent, id: String, current: Channel, playing: Boolean, bottomSpace: Dp, menu: ChannelMenu) {
    val s = LocalStrings.current
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    // Um grupo que voltou a ficar bloqueado não mostra nada.
    val channels = remember(data, id, favorites, recents, prefs, unlocked) { if (vm.isGroupLocked(id)) emptyList() else vm.channelsOf(id) }
    val name = remember(data, id, prefs, s) { vm.groupsWithLocked().firstOrNull { it.id == id }?.name?.ifBlank { null } ?: data.categoryName(id) }
    val rows = rememberRowState(vm)
    val played = LocalOnPlayed.current
    CardGrid(bottomSpace) {
        wide("title") {
            Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                PadText(name, 30f, weight = FontWeight.ExtraBold)
                PadText(s.groupChannels(channels.size), 14f, color = ItvColors.TextFaint)
            }
        }
        if (channels.isEmpty()) {
            wide("empty") { Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) { PadText(s.noChannelsInGroup, 15f, color = ItvColors.TextFaint) } }
        }
        items(channels, key = { it.uid }) { ch ->
            ChannelTile(vm, ch, ch.key == current.key && playing, rows, menu, { id }) {
                vm.play(ch, id)
                played()
            }
        }
    }
}

/** Uma página de cartões, duas a quatro colunas conforme a largura. */
@Composable
private fun CardGrid(bottomSpace: Dp, content: LazyGridScope.() -> Unit) {
    val state = rememberLazyGridState()
    Box(Modifier.fillMaxSize()) {
    LazyVerticalGrid(
        GridCells.Adaptive(250.dp), Modifier.fillMaxSize(), state,
        contentPadding = PaddingValues(start = PAGE, end = PAGE, top = 18.dp, bottom = PAGE + bottomSpace),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
    LocalDesktop.current?.ScrollBar(this, state)
    }
}

/** Uma linha a toda a largura no meio dos cartões. */
private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) = item(key, span = { GridItemSpan(maxLineSpan) }, contentType = key) { content() }

/** O último canal: o que está a dar nele, "Ver" e o guia, com a última imagem vista à direita. */
@Composable
private fun ContinueCard(vm: AppViewModel, data: PlaylistContent, channel: Channel, rows: RowState, modifier: Modifier, onGuide: () -> Unit, onWatch: () -> Unit) {
    val s = LocalStrings.current
    val accent = LocalAccent.current
    val now = rememberNow()
    val current = rememberEpg(channel, vm::cachedEpg, vm::epgFor).at(now)
    // Com um título de duas linhas o cartão cresce um pouco (com a altura certa, eram os botões que encolhiam).
    Box(modifier.fillMaxWidth().heightIn(min = 304.dp).clip(TabletShapes.Hero).background(TabletColors.Card).lastPicture(rememberLastPicture(data.playlist.id, channel), accent.start).clickable(onClick = onWatch)) {
        Column(Modifier.widthIn(max = 460.dp).heightIn(min = 304.dp).padding(26.dp)) {
            PadLogo(channel, 92.dp, 60.dp, initials = !rows.showLogos)
            Spacer(Modifier.weight(1f).heightIn(min = 10.dp))
            PadText(if (current == null) s.homeContinue else "${s.homeContinue} · ${channel.name}", 14f, weight = FontWeight.SemiBold, color = ItvColors.TextDim)
            PadText(current?.title ?: channel.name, 34f, Modifier.padding(top = 4.dp), weight = FontWeight.ExtraBold, lines = 2)
            if (current != null) {
                PadText("${formatTime(current.startMs)} – ${formatTime(current.endMs)} · ${s.minutesLeft(current.minutesLeft(now))}", 15f, Modifier.padding(top = 6.dp), color = ItvColors.TextDim)
                PadProgress(current.progress(now), accent, Modifier.widthIn(max = 300.dp).padding(top = 12.dp), height = 4.dp)
            }
            Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PadButton(ItvIcons.Play, s.watch, filled = true, onClick = onWatch)
                PadButton(ItvIcons.Calendar, s.tvGuide, onClick = onGuide)
            }
        }
    }
}

@Composable
private fun rememberLastPicture(playlistId: String, channel: Channel): ImageBitmap? {
    val context = LocalContext.current
    val version by LastPictures.version.collectAsStateWithLifecycle()
    // Pela lista e pelo canal: noutro, a do anterior sai logo.
    var picture by remember(playlistId, channel.key) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(playlistId, channel.key, version) { picture = LastPictures.load(context, playlistId, channel) }
    return picture
}

/**
 * A imagem a encher a direita do cartão, desvanecida para o lado do texto. Sem imagem ainda, um brilho da cor de destaque,
 * para o cartão não ser um bloco liso.
 */
private fun Modifier.lastPicture(picture: ImageBitmap?, glow: Color): Modifier = drawWithCache {
    val rtl = layoutDirection == LayoutDirection.Rtl
    if (picture == null) {
        val center = Offset(size.width * if (rtl) 0.15f else 0.85f, size.height * 0.2f)
        val light = Brush.radialGradient(listOf(glow.copy(alpha = 0.24f), Color.Transparent), center, size.width * 0.5f)
        return@drawWithCache onDrawBehind { drawRect(light) }
    }
    val width = minOf(size.width * 0.72f, size.height * 2.15f)
    val left = if (rtl) 0f else size.width - width
    // Enche o espaço dela sem se deformar (o que sobra corta-se).
    val scale = maxOf(width / picture.width, size.height / picture.height)
    val shown = IntSize((picture.width * scale).roundToInt(), (picture.height * scale).roundToInt())
    val at = IntOffset((left + (width - shown.width) / 2).roundToInt(), ((size.height - shown.height) / 2).roundToInt())
    val edge = if (rtl) left + width else left
    val fade = Brush.horizontalGradient(listOf(TabletColors.Card, TabletColors.Card.copy(alpha = 0f)), startX = edge, endX = edge + width * if (rtl) -0.6f else 0.6f)
    onDrawBehind {
        clipRect(left, 0f, left + width, size.height) {
            drawImage(picture, dstOffset = at, dstSize = shown, filterQuality = FilterQuality.Medium)
            drawRect(fade)
        }
    }
}

/**
 * Um canal num cartão: o logótipo, o que está a dar e quanto já passou. Manter o dedo abre o menu dele ([menu]). [group]: o
 * grupo por onde se anda nele, só visto quando faz falta (procurá-lo percorre a lista).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelTile(vm: AppViewModel, channel: Channel, playing: Boolean, rows: RowState, menu: ChannelMenu, group: () -> String, onClick: () -> Unit) {
    val s = LocalStrings.current
    val accent = LocalAccent.current
    val now = rememberNow()
    val entry = rememberEpg(channel, vm::cachedEpg, vm::epgFor).at(now)
    val haptics = LocalHapticFeedback.current
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().height(94.dp).clip(TileShape).background(TabletColors.Card)
                .menuClick(onMenu = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    open = true
                }, onClick = onClick)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Com os logótipos desligados, só as iniciais (um buraco ficava mal no cartão).
            PadLogo(channel, 62.dp, 42.dp, initials = !rows.showLogos)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                PadText(entry?.title ?: channel.name, 16f, weight = FontWeight.SemiBold, color = if (playing) accent.start else ItvColors.Text)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    PadText(if (entry == null) s.noGuideInfo else channel.name, 13f, Modifier.weight(1f, fill = false), color = ItvColors.TextFaint)
                    if (rows.isLocked(channel)) Icon(ItvIcons.Lock, null, tint = ItvColors.TextFaint, modifier = Modifier.size(12.dp))
                }
                // Sem guia não há barra (vazia parecia um programa no início), mas o cartão fica da mesma altura.
                if (entry != null) PadProgress(entry.progress(now), accent.takeIf { playing }, Modifier.padding(top = 6.dp)) else Spacer(Modifier.height(9.dp))
            }
        }
        if (open) menu.Show(vm, channel, group, rows) { open = false }
    }
}

private val TileShape = RoundedCornerShape(16.dp)
