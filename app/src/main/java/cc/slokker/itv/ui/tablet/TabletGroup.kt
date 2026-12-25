package cc.slokker.itv.ui.tablet

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.data.after
import cc.slokker.itv.data.at
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.logoPlate
import cc.slokker.itv.ui.common.menuClick
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.LocalOnPlayed
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.morph.holdRing
import cc.slokker.itv.ui.morph.rememberChannelSpot
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent

/**
 * Os canais de um grupo: com a imagem do que cada um está a dar, ou numa lista com o que dá agora, a seguir e mais tarde. Os
 * favoritos são um grupo como os outros, que se pode pôr por ordem.
 */
@Composable
internal fun TabletGroup(vm: AppViewModel, data: PlaylistContent, id: String, current: Channel, playing: Boolean, bottomSpace: Dp, menu: ChannelMenu) {
    val s = LocalStrings.current
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    // Um grupo que voltou a ficar bloqueado não mostra nada.
    val channels = remember(data, id, favorites, recents, prefs, unlocked) { if (vm.isGroupLocked(id)) emptyList() else vm.channelsOf(id) }
    val favourites = id == SpecialCategory.FAVORITES
    val name = remember(data, id, prefs, s) { if (favourites) s.favorites else vm.groupsWithLocked().firstOrNull { it.id == id }?.name?.ifBlank { null } ?: data.categoryName(id) }
    var ordering by remember(data, id) { mutableStateOf(false) }
    if (channels.size < 2) ordering = false
    val rows = rememberRowState(vm)
    val played = LocalOnPlayed.current
    val view = rememberChannelsView()
    fun play(channel: Channel) {
        vm.play(channel, id)
        played()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = PAGE_SIDE, end = PAGE_SIDE, top = 8.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                PadText(name, 30f, Modifier.weight(1f, fill = false), weight = FontWeight.Bold)
                PadText(s.groupChannels(channels.size), 16.5f, Modifier.padding(top = 7.dp), color = ItvColors.TextFaint)
            }
            if (favourites && channels.size > 1) {
                PadText(
                    if (ordering) s.done else s.favoritesReorder, 16.5f, Modifier.clip(SWITCH_HALF).clickable { ordering = !ordering }.padding(horizontal = 12.dp, vertical = 8.dp),
                    weight = FontWeight.SemiBold, color = LocalAccent.current.start,
                )
            }
            if (!ordering) ViewSwitch(view)
        }
        when {
            channels.isEmpty() -> Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) { PadText(if (favourites) s.favoritesHint else s.noChannelsInGroup, 16.5f, color = ItvColors.TextFaint, lines = 3) }
            ordering -> OrderList(vm, channels, rows, bottomSpace)
            view.list -> ChannelTable(vm, channels, id, current.key.takeIf { playing }, rows, menu, bottomSpace, ::play)
            else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                val sizes = remember(maxWidth) { CardSizes.of(maxWidth) }
                val desktop = LocalDesktop.current
                val hover = remember(desktop) { desktop?.hover() }
                val list = rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp + bottomSpace)) {
                    cards(channels, sizes) { ch -> ChannelCard(vm, data.playlist.id, ch, sizes, rows, menu, hover, playing && ch.key == current.key, { id }) { play(ch) } }
                }
                desktop?.ScrollBar(this, list)
                hover?.Card(vm, data.playlist.id, rows, menu) { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
            }
        }
    }
}

/** Pôr os favoritos por ordem, um passo de cada vez. */
@Composable
private fun OrderList(vm: AppViewModel, channels: List<Channel>, rows: RowState, bottomSpace: Dp) {
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = PAGE_SIDE, end = PAGE_SIDE, bottom = 20.dp + bottomSpace)) {
            itemsIndexed(channels, key = { _, it -> it.uid }) { i, ch ->
                Row(Modifier.fillMaxWidth().height(ROW), horizontalArrangement = Arrangement.spacedBy(COLUMN), verticalAlignment = Alignment.CenterVertically) {
                    PadText("${i + 1}", 15f, Modifier.width(26.dp), color = ItvColors.TextFaint, digits = true)
                    Box(Modifier.size(LOGO, 48.dp).clip(LOGO_SHAPE).logoPlate(ch, TabletColors.Plate, rows.showLogos), contentAlignment = Alignment.Center) { PadLogo(ch, 50.dp, 30.dp, initials = !rows.showLogos, ink = ON_PLATE) }
                    PadText(ch.name, 17f, Modifier.weight(1f), weight = FontWeight.SemiBold)
                    MoveButton(up = true, enabled = i > 0) { vm.moveFavorite(ch, -1) }
                    MoveButton(up = false, enabled = i < channels.lastIndex) { vm.moveFavorite(ch, 1) }
                }
                Spacer(Modifier.fillMaxWidth().height(1.dp).background(TabletColors.Line))
            }
        }
        LocalDesktop.current?.ScrollBar(this, list)
    }
}

@Composable
private fun MoveButton(up: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(42.dp).clip(SWITCH_HALF).background(TabletColors.Pill).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(ItvIcons.Chevron, null, tint = if (enabled) ItvColors.Text else ItvColors.TextFaint.copy(alpha = 0.3f), modifier = Modifier.size(22.dp).rotate(if (up) -90f else 90f))
    }
}

/** Como se veem os canais neste aparelho: em imagens ou numa lista. */
internal class ChannelsView(private val store: SharedPreferences) {
    var list by mutableStateOf(store.getBoolean(KEY, false))
        private set

    fun show(list: Boolean) {
        this.list = list
        store.edit().putBoolean(KEY, list).apply()
    }

    private companion object {
        const val KEY = "channels_as_list"
    }
}

@Composable
private fun rememberChannelsView(): ChannelsView {
    val context = LocalContext.current
    return remember { ChannelsView(context.applicationContext.getSharedPreferences("window", Context.MODE_PRIVATE)) }
}

@Composable
private fun ViewSwitch(view: ChannelsView) {
    val s = LocalStrings.current
    Row(Modifier.clip(SWITCH).background(TabletColors.Pill.copy(alpha = 0.07f)).padding(3.dp)) {
        SwitchHalf(PicturesIcon, s.showPictures, on = !view.list) { view.show(list = false) }
        SwitchHalf(ItvIcons.Channels, s.favoriteListBase, on = view.list) { view.show(list = true) }
    }
}

@Composable
private fun SwitchHalf(icon: ImageVector, title: String, on: Boolean, onClick: () -> Unit) {
    Tip(title) {
        Box(
            Modifier.size(50.dp, 36.dp).clip(SWITCH_HALF).background(if (on) TabletColors.Raised.copy(alpha = 0.15f) else Color.Transparent).clickable(onClick = onClick)
                .semantics { contentDescription = title; selected = on },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = if (on) ItvColors.Text else ItvColors.TextFaint, modifier = Modifier.size(20.dp)) }
    }
}

/** Os canais em linhas: o que dão agora, a seguir e mais tarde, para comparar depressa. Numa janela estreita sai o que vem depois. */
@Composable
private fun ChannelTable(vm: AppViewModel, channels: List<Channel>, id: String, playing: String?, rows: RowState, menu: ChannelMenu, bottomSpace: Dp, onPlay: (Channel) -> Unit) {
    val s = LocalStrings.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = when {
            maxWidth < 760.dp -> 1
            maxWidth < 1_050.dp -> 2
            else -> 3
        }
        val list = rememberLazyListState()
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = PAGE_SIDE - 12.dp, end = PAGE_SIDE - 12.dp).padding(horizontal = 12.dp).height(30.dp), horizontalArrangement = Arrangement.spacedBy(COLUMN), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(NUMBER + LOGO))
                Spacer(Modifier.weight(NAME))
                Caption(s.guideNow, Modifier.weight(NOW))
                if (columns > 1) Caption(s.columnNext, Modifier.weight(NEXT))
                if (columns > 2) Caption(s.searchLater, Modifier.weight(NEXT))
            }
            Spacer(Modifier.padding(horizontal = PAGE_SIDE).fillMaxWidth().height(1.dp).background(TabletColors.Line))
            Box(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = PAGE_SIDE - 12.dp, end = PAGE_SIDE - 12.dp, bottom = 20.dp + bottomSpace)) {
                    items(channels, key = { it.uid }) { ch -> TableRow(vm, ch, ch.key == playing, columns, rows, menu, id) { onPlay(ch) } }
                }
                LocalDesktop.current?.ScrollBar(this, list)
            }
        }
    }
}

@Composable
private fun Caption(text: String, modifier: Modifier) = PadText(text, 14.5f, modifier, weight = FontWeight.Medium, color = ItvColors.TextFaint)

@Composable
private fun TableRow(vm: AppViewModel, channel: Channel, playing: Boolean, columns: Int, rows: RowState, menu: ChannelMenu, id: String, onClick: () -> Unit) {
    val s = LocalStrings.current
    val now = rememberNow()
    val epg = rememberEpg(channel, vm::cachedEpg, vm::epgFor)
    val entry = epg.at(now)
    val next = epg.after(entry, now)
    val later = next?.let { n -> epg.firstOrNull { it.startMs >= n.endMs } }
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    // (O menu sai do princípio da linha: o número, o logótipo e o nome.)
    val spot = rememberChannelSpot(channel, menu, source, { id }) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(COLUMN), verticalAlignment = Alignment.CenterVertically) {
            NumberAndLogo(channel, rows, source = null)
            NameCell(channel, rows, Color.White, menu = true, Modifier.weight(1f))
        }
    }
    Box {
        Row(
            Modifier.fillMaxWidth().height(ROW).clip(ROW_SHAPE).background(if (playing) TabletColors.Raised else Color.Transparent)
                .menuClick(onMenu = { menu.open(spot) }, interactionSource = source, onClick = onClick).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(COLUMN), verticalAlignment = Alignment.CenterVertically,
        ) {
            NumberAndLogo(channel, rows, source, Modifier.fillMaxHeight().onPlaced { spot.at = it })
            NameCell(channel, rows, if (playing) LocalAccent.current.start else ItvColors.Text, menu = false, Modifier.weight(NAME).fillMaxHeight().onPlaced { spot.until = it })
            NowCell(entry, now, playing, Modifier.weight(NOW))
            if (columns > 1) Programme(next, Modifier.weight(NEXT))
            if (columns > 2) Programme(later, Modifier.weight(NEXT))
        }
        Spacer(Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp).fillMaxWidth().height(1.dp).background(TabletColors.Line))
        // Na linha com o rato em cima, o que se pode fazer com o canal.
        if (over || focused && LocalDesktop.current?.keyboard == true) {
            Row(
                Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).clip(ROW_SHAPE).background(TabletColors.Balloon).padding(4.dp).keepsHover(source), horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                menu.Buttons(channel, entry, { id }, rows, size = 38.dp, onClose = {})
                SquareButton(ItvIcons.More, s.more, ItvColors.Text, size = 38.dp) { menu.open(spot) }
            }
        }
    }
}

@Composable
private fun NumberAndLogo(channel: Channel, rows: RowState, source: MutableInteractionSource?, modifier: Modifier = Modifier) = Row(modifier.width(NUMBER + LOGO), verticalAlignment = Alignment.CenterVertically) {
    PadText(if (rows.showNumbers) "${channel.num}" else "", if (channel.num > 9_999) 13f else 15f, Modifier.width(NUMBER), color = RowInk.of(source == null).faint, digits = true)
    Box((if (source == null) Modifier else Modifier.holdRing(source, 11.dp)).size(LOGO, 48.dp).clip(LOGO_SHAPE).logoPlate(channel, TabletColors.Plate, rows.showLogos), contentAlignment = Alignment.Center) {
        PadLogo(channel, 50.dp, 30.dp, initials = !rows.showLogos, ink = ON_PLATE)
    }
}

@Composable
private fun NameCell(channel: Channel, rows: RowState, ink: Color, menu: Boolean, modifier: Modifier) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
    PadText(channel.name, 17f, Modifier.weight(1f, fill = false), weight = FontWeight.SemiBold, color = ink)
    if (rows.isLocked(channel)) Icon(ItvIcons.Lock, null, tint = RowInk.of(menu).faint, modifier = Modifier.size(13.dp))
    if (rows.isFavorite(channel)) Icon(ItvIcons.Star, null, tint = PhoneColors.FavoriteGold, modifier = Modifier.size(14.dp))
}

/** O que está a dar, com a barra e quanto falta. */
@Composable
private fun NowCell(entry: EpgEntry?, now: Long, playing: Boolean, modifier: Modifier) {
    val s = LocalStrings.current
    if (entry == null) return PadText(s.noGuideInfo, 15.5f, modifier, color = ItvColors.TextFaint)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PadText(entry.title, 16f, weight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
            PadProgress(entry.progress(now), LocalAccent.current.takeIf { playing }, Modifier.width(130.dp))
            PadText(s.minutesLeft(entry.minutesLeft(now)), 14f, color = ItvColors.TextFaint, digits = true)
        }
    }
}

@Composable
private fun RowScope.Programme(entry: EpgEntry?, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (entry == null) return@Row
        PadText(formatTime(entry.startMs), 15.5f, color = ItvColors.TextFaint, digits = true)
        PadText(entry.title, 15.5f, Modifier.weight(1f, fill = false), color = ItvColors.TextDim)
    }
}

private val PicturesIcon by lazy { ItvIcons.icon("Pictures", "M3 5v6h8V5H3zm0 14h8v-6H3v6zm10 0h8v-6h-8v6zm0-14v6h8V5h-8z") }
private val SWITCH = RoundedCornerShape(13.dp)
private val SWITCH_HALF = RoundedCornerShape(10.dp)
private val ROW = 66.dp
private val ROW_SHAPE = RoundedCornerShape(12.dp)
private val NUMBER = 44.dp
private val LOGO = 72.dp
private val LOGO_SHAPE = RoundedCornerShape(11.dp)
private val COLUMN = 18.dp
private const val NAME = 1.05f
private const val NOW = 1.6f
private const val NEXT = 1.25f
