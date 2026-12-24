package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.data.Category
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.data.at
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.menuClick
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.LocalCorners
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.mobile.rememberRowState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Os canais por baixo dos botões, em ecrã inteiro (o botão "Canais", ou o L num computador): os vizinhos do que está a dar, com a
 * imagem de cada um. Carregar num muda de canal e a fila fica; num computador as setas e o Enter fazem o mesmo. O nome por cima
 * muda-a para outro grupo, ou para os vistos há pouco (na TV, são esses que aparecem ao carregar para baixo). [card]: a largura de
 * cada um.
 */
@Composable
internal fun ChannelStrip(vm: AppViewModel, data: PlaylistContent, current: Channel, state: StageState, card: Dp = 186.dp) {
    val s = LocalStrings.current
    val desktop = LocalDesktop.current
    val selected by vm.selectedCategory.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    // Os vistos há pouco, sem o que está a dar: o primeiro é o de antes.
    val lately = remember(data, recents, prefs, unlocked, current.key) { vm.channelsOf(SpecialCategory.RECENT).filter { it.key != current.key } }
    val latelyName = s.watchedLately
    val groups = remember(data, favorites, recents, prefs, unlocked, latelyName) {
        listOf(Category(SpecialCategory.RECENT, latelyName)) + vm.groupsWithLocked().filter { !vm.isGroupLocked(it.id) && it.id != SpecialCategory.RECENT }
    }
    var chosen by state::stripGroup
    val byGroup = groups.drop(1)
    // O grupo pode não estar à vista (escondido, ou outra vez bloqueado): fica o do canal a dar, ou o primeiro.
    val group = groups.first().takeIf { chosen == it.id && lately.isNotEmpty() }
        ?: byGroup.firstOrNull { it.id == (chosen ?: selected) } ?: byGroup.firstOrNull { it.id == current.categoryId } ?: byGroup.firstOrNull() ?: return
    val recent = group.id == SpecialCategory.RECENT
    val channels = if (recent) lately else remember(data, group.id, favorites, recents, prefs, unlocked) { vm.channelsOf(group.id) }
    if (channels.isEmpty()) return
    val rows = rememberRowState(vm)
    val list = rememberLazyListState()
    val playing = remember(channels, current.key) { channels.indexOfFirst { it.key == current.key } }
    // O escolhido com as setas: começa no que está a dar.
    var at by remember(group.id) { mutableIntStateOf(playing.coerceAtLeast(0)) }
    LaunchedEffect(playing) { if (playing >= 0) at = playing }
    LaunchedEffect(current.key) { if (recent) at = 0 }
    fun play(channel: Channel) {
        vm.play(channel, if (recent) vm.groupFor(channel) else group.id)
        state.show()
    }
    // Com a fila aberta os botões ficam mais tempo: anda-se nela com os olhos.
    LaunchedEffect(group.id, at, current.key) {
        repeat(OPEN_FOR) {
            state.show()
            delay(1_000)
        }
    }
    val move by rememberUpdatedState<(Int) -> Unit> { step -> at = (at + step).coerceIn(0, channels.lastIndex) }
    val pick by rememberUpdatedState { channels.getOrNull(at)?.let(::play); Unit }
    DisposableEffect(state) {
        val keys = StripKeys({ move(it) }, { pick() })
        state.strip = keys
        onDispose { if (state.strip === keys) state.strip = null }
    }
    // O escolhido fica a meio; ao abrir, sem deslizar.
    var opened by remember(group.id) { mutableStateOf(false) }
    LaunchedEffect(group.id, at) {
        val width = snapshotFlow { list.layoutInfo.viewportSize.width }.first { it > 0 }
        val card = list.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
        val offset = -(width - card) / 2
        if (opened) list.animateScrollToItem(at, offset) else list.scrollToItem(at, offset)
        opened = true
    }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        var picking by remember { mutableStateOf(false) }
        Box {
            Row(Modifier.clip(LocalCorners.current.chip).clickable { picking = true }.padding(horizontal = 6.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                PadText(group.name.ifBlank { data.categoryName(group.id) }, 16f, weight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.8f))
                Icon(ItvIcons.Chevron, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(18.dp).rotate(90f))
            }
            if (picking) {
                CompositionLocalProvider(LocalIndication provides (desktop?.onPage ?: LocalIndication.current)) {
                    PadPopup({ picking = false }, width = 280.dp, height = 460.dp) {
                        val first = groups.indexOfFirst { it.id == group.id }
                        LazyColumn(Modifier.weight(1f, fill = false), rememberLazyListState((first - 4).coerceAtLeast(0)), contentPadding = PaddingValues(vertical = 6.dp)) {
                            items(if (lately.isEmpty()) byGroup else groups, key = { it.id }) { g ->
                                PadMenuRow(g.name.ifBlank { data.categoryName(g.id) }, checked = g.id == group.id) {
                                    picking = false
                                    chosen = g.id
                                }
                            }
                        }
                    }
                }
                LaunchedEffect(Unit) {
                    while (true) {
                        state.touch()
                        delay(1_000)
                    }
                }
            }
        }
        LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp).then(desktop?.across(list) ?: Modifier), list, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(channels.size, key = { channels[it].uid }) { i ->
                val channel = channels[i]
                // (Sem teclado, o marcado é o que está a dar.)
                StripCard(vm, data.playlist.id, channel, rows, card, picked = if (desktop != null) i == at else channel.key == current.key) { play(channel) }
            }
        }
    }
}

@Composable
private fun StripCard(vm: AppViewModel, playlist: String, channel: Channel, rows: RowState, width: Dp, picked: Boolean, onClick: () -> Unit) {
    val now = rememberNow()
    val entry = rememberEpg(channel, vm::cachedEpg, vm::epgFor).at(now)
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    val shape = LocalCorners.current.picture
    Column(Modifier.width(width).menuClick(onMenu = null, interactionSource = source, indication = null, onClick = onClick)) {
        ChannelPicture(
            vm, playlist, channel, entry, now, rows,
            Modifier.fillMaxWidth().height(width * 9 / 16).clip(shape).border(if (picked) 3.dp else if (over) 2.dp else 1.dp, Color.White.copy(alpha = if (picked) 1f else if (over) 0.6f else 0.14f), shape),
        )
        Row(Modifier.padding(start = 2.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (rows.showNumbers) PadText("${channel.num}", 14.5f, weight = FontWeight.Medium, color = Color.White.copy(alpha = 0.6f), digits = true)
            PadText(channel.name, 14.5f, weight = FontWeight.SemiBold, color = Color.White)
        }
    }
}

/** O que um teclado faz na fila: andar nela, e dar o escolhido. */
internal class StripKeys(val move: (step: Int) -> Unit, val pick: () -> Unit)


/** Quantos segundos a fila fica à vista sem se lhe mexer. */
private const val OPEN_FOR = 8
