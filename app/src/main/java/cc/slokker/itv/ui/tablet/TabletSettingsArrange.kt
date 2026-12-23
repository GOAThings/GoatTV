package cc.slokker.itv.ui.tablet

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.GroupCountries
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.LocalBarSpace
import cc.slokker.itv.ui.mobile.MenuRow
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.Section
import cc.slokker.itv.ui.mobile.ToggleRow
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent

/*
 * Arrumar os grupos e os canais da lista em uso, como na TV: o olho esconde e mostra, e a pega à direita arrasta a linha para
 * outro sítio (PadSettings no iPad).
 */

/** Uma linha para arrumar. [key]: única na página (dois canais podem ter a mesma chave na conta); [id]: o do grupo ou do canal. */
internal data class ArrangeRow(val key: Any, val id: String, val name: String, val visible: Boolean)

/** Os grupos da lista em uso: os especiais, os países (numa lista com muitos), e a ordem e os escondidos dos outros. */
@Composable
internal fun GroupsView(vm: AppViewModel, onCountries: () -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val playlist = content?.playlist?.id ?: return
    val rows = remember(content, prefs.groupOrder, prefs.groupCountries, prefs.hiddenGroups, s) {
        vm.orderedGroups(includeHidden = true).map { ArrangeRow("g:" + it.id, it.id, groupName(s, it.id, it.name), !prefs.isHidden(playlist, it.id)) }
    }
    ArrangeList(rows, s.visibleGroups, onShow = { row, on -> vm.setGroupHidden(row.id, !on) }, onMove = { row, by -> vm.moveGroup(row.id, by) }, onReset = vm::resetGroupOrder) {
        Section(null) {
            // Os especiais valem para todas as listas.
            ToggleRow(s.favoritesStar, prefs.showFavoritesGroup) { vm.setPref(Prefs.Key.SHOW_FAVORITES_GROUP, it) }
            ToggleRow(s.all, prefs.showAllGroup) { vm.setPref(Prefs.Key.SHOW_ALL_GROUP, it) }
            ToggleRow(s.recents, prefs.showRecentGroup) { vm.setPref(Prefs.Key.SHOW_RECENT_GROUP, it) }
            val counts = vm.groupCountryCounts()
            if (counts.count { it.first != GroupCountries.NONE } > 1) {
                val chosen = prefs.groupCountries[playlist].orEmpty()
                MenuRow(s.countries, if (chosen.isEmpty()) s.countriesAll else s.countriesSome(chosen.size, counts.size), chevron = true, onClick = onCountries)
            }
        }
    }
}

/** Os grupos da lista em uso com quantos canais mostram: tocar num arruma os canais dele. */
@Composable
internal fun ChannelGroupsView(vm: AppViewModel, onGroup: (String) -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val data = content ?: return
    val groups = remember(data, prefs.groupOrder, prefs.groupCountries) { vm.orderedGroups(includeHidden = true) }
    val hidden = remember(data, prefs.hiddenChannels) { hiddenKeys(prefs, data.playlist.id) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = LocalBarSpace.current)) {
        itemsIndexed(groups, key = { _, g -> g.id }) { index, g ->
            val count = remember(data, hidden, g.id) {
                val all = data.byCategory[g.id].orEmpty()
                val visible = if (hidden.isEmpty()) all.size else all.count { it.key !in hidden }
                if (visible == all.size) "$visible" else "$visible / ${all.size}"
            }
            Box(Modifier.settingsCard(index == 0, index == groups.lastIndex)) { MenuRow(groupName(s, g.id, g.name), count, chevron = true) { onGroup(g.id) } }
        }
    }
}

/** Os canais de um grupo: a ordem e os escondidos. */
@Composable
internal fun ChannelsView(vm: AppViewModel, group: String) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val playlist = content?.playlist?.id ?: return
    val channels = remember(content, prefs.channelOrder, group) { vm.orderedChannels(group, includeHidden = true).associateBy { it.uid } }
    val rows = remember(channels, prefs.hiddenChannels) {
        val hidden = hiddenKeys(prefs, playlist)
        channels.values.map { ArrangeRow(it.uid, it.key, it.name, it.key !in hidden) }
    }
    ArrangeList(
        rows, s.visibleChannels,
        onShow = { row, on -> channels[row.key as Int]?.let { vm.setChannelHidden(it, !on) } },
        onMove = { row, by -> vm.moveChannel(group, row.id, by) },
        onReset = { vm.resetChannelOrder(group) },
    )
}

/** As chaves dos canais escondidos da lista [playlist] (nas definições vêm como "lista:canal"). */
private fun hiddenKeys(prefs: Prefs, playlist: String): Set<String> {
    val prefix = "$playlist:"
    return prefs.hiddenChannels.filter { it.startsWith(prefix) }.mapTo(HashSet()) { it.removePrefix(prefix) }
}

/**
 * A lista das [rows] com o olho e a pega, o título [label] por cima e "Repor a ordem da lista" no fim. Enquanto se arrasta,
 * a ordem muda só aqui; grava-se ([onMove], quantas posições andou) quando se larga.
 */
@Composable
private fun ArrangeList(
    rows: List<ArrangeRow>, label: String, onShow: (ArrangeRow, Boolean) -> Unit, onMove: (ArrangeRow, Int) -> Unit, onReset: () -> Unit, top: (@Composable () -> Unit)? = null,
) {
    val list = rememberLazyListState()
    val drag = remember(list) { ArrangeDrag(list) }
    var order by remember(rows) { mutableStateOf(rows) }
    // As posições das linhas de arrumar na lista (antes delas há o título e, nos grupos, os especiais).
    val first = if (top != null) 2 else 1
    val settle by rememberUpdatedState { drag.settle(first until first + order.size) { from, to -> order = order.moved(from - first, to - first) } }
    val drop by rememberUpdatedState { row: ArrangeRow -> drag.drop().let { by -> if (by != 0) onMove(row, by) } }
    // As linhas mudaram a meio (a lista recarregou-se, escondeu-se outra): a que ia no dedo volta para o lugar dela.
    LaunchedEffect(rows) { drag.drop() }
    LaunchedEffect(drag.landing) { drag.land() }
    // Com a linha encostada a uma ponta, a lista desliza por baixo dela.
    val step = with(LocalDensity.current) { EDGE_STEP.toPx() }
    LaunchedEffect(drag.key != null) {
        while (drag.key != null) {
            withFrameNanos { }
            val over = drag.over()
            if (over != 0f && list.scrollBy(over.coerceIn(-step, step)) != 0f) settle()
        }
    }
    val haptics = LocalHapticFeedback.current
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 8.dp, bottom = LocalBarSpace.current)) {
        if (top != null) item(key = "top") { top() }
        item(key = "label") { CardLabel(label) }
        itemsIndexed(order, key = { _, row -> row.key }) { index, row ->
            val held = drag.key == row.key || drag.landing == row.key
            Row(
                (if (held) Modifier.zIndex(1f).graphicsLayer { translationY = drag.shift(row.key) } else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null))
                    .settingsCard(index == 0 && !held, index == order.lastIndex && !held).background(if (held) PhoneColors.Reminder else Color.Transparent),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(56.dp, ROW_HEIGHT).toggleable(row.visible, role = Role.Switch) { onShow(row, it) }, contentAlignment = Alignment.Center) {
                    Icon(
                        if (row.visible) ItvIcons.Visible else ItvIcons.Hidden, row.name,
                        tint = if (row.visible) LocalAccent.current.start else ItvColors.TextFaint, modifier = Modifier.size(22.dp),
                    )
                }
                Text(
                    row.name, color = if (row.visible) ItvColors.Text else ItvColors.TextFaint, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.size(56.dp, ROW_HEIGHT).pointerInput(row.key) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                drag.start(row.key)
                            },
                            onDragEnd = { drop(row) },
                            onDragCancel = { drop(row) },
                        ) { change, dy ->
                            change.consume()
                            drag.move(dy)
                            settle()
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(ItvIcons.DragHandle, null, tint = ItvColors.TextFaint, modifier = Modifier.size(22.dp)) }
            }
        }
        item(key = "reset") { Column(Modifier.fillMaxWidth().padding(top = 14.dp)) { Section(null) { MenuRow(LocalStrings.current.resetOrder, null, onClick = onReset) } } }
    }
}

/** A linha que se arrasta: segue o dedo, e as outras abrem-lhe lugar. */
@Stable
private class ArrangeDrag(private val list: LazyListState) {
    var key by mutableStateOf<Any?>(null)
        private set

    /** A posição que a linha tem agora na lista, e a que tinha quando se lhe pegou. */
    private var index by mutableIntStateOf(0)
    private var from = 0

    /** Onde o dedo a tem, a contar do cimo da lista. */
    private var place by mutableFloatStateOf(0f)

    private fun slot() = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }

    /** A que se largou agora mesmo e ainda vai a caminho do lugar dela, e o que lhe falta. */
    var landing by mutableStateOf<Any?>(null)
        private set
    private var left by mutableFloatStateOf(0f)

    /** Quanto a linha [row] está fora do lugar dela na lista. */
    fun shift(row: Any): Float = when (row) {
        key -> slot()?.let { place - it.offset } ?: 0f
        landing -> left
        else -> 0f
    }

    fun start(key: Any) {
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        this.key = key
        index = item.index
        from = item.index
        place = item.offset.toFloat()
    }

    fun move(dy: Float) {
        place += dy
    }

    /** Troca com a linha que está debaixo do meio desta. [range]: as posições das linhas que se arrumam. */
    fun settle(range: IntRange, swap: (from: Int, to: Int) -> Unit) {
        if (key == null) return
        val me = slot() ?: return
        val rows = list.layoutInfo.visibleItemsInfo.filter { it.index in range }.map { ArrangeSlot(it.index, it.offset, it.size) }
        val to = dropIndex(rows, place + me.size / 2f)
        if (to == null || to == index) return
        // A lista segue a primeira linha à vista: sem isto, ao trocá-la, deslizava com ela.
        if (index == list.firstVisibleItemIndex || to == list.firstVisibleItemIndex) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        swap(index, to)
        index = to
    }

    /** Quanto a linha passa do cimo (negativo) ou do fundo do que se vê. */
    fun over(): Float {
        val me = slot() ?: return 0f
        val info = list.layoutInfo
        val above = place - info.viewportStartOffset
        val below = place + me.size - (info.viewportEndOffset - info.afterContentPadding)
        return if (above < 0) above else below.coerceAtLeast(0f)
    }

    /** Larga-a; devolve quantas posições andou. */
    fun drop(): Int {
        val held = key ?: return 0
        left = shift(held)
        landing = held
        key = null
        return index - from
    }

    /** Leva a que se largou para o lugar dela. */
    suspend fun land() {
        if (landing == null) return
        animate(left, 0f, animationSpec = tween(LAND_MS)) { value, _ -> left = value }
        landing = null
    }
}

/** Uma linha à vista: a posição dela na lista, e onde está em píxeis. */
internal class ArrangeSlot(val index: Int, val top: Int, val size: Int)

/** A posição da linha que está às alturas de [middle]; para lá das pontas conta a última desse lado. null sem linhas. */
internal fun dropIndex(rows: List<ArrangeSlot>, middle: Float): Int? =
    (rows.lastOrNull { middle >= it.top } ?: rows.firstOrNull())?.index

/** A lista com o elemento de [from] em [to]. */
internal fun <T> List<T>.moved(from: Int, to: Int): List<T> =
    if (from !in indices || to !in indices || from == to) this else toMutableList().apply { add(to, removeAt(from)) }

private val ROW_HEIGHT = 52.dp

/** O mais que a lista desliza por imagem com a linha encostada a uma ponta. */
private val EDGE_STEP = 9.dp
private const val LAND_MS = 160
