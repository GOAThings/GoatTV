package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.data.Category
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.data.at
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.menuClick
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvFont
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** O menu de um canal, a manter o dedo nele: juntá-lo aos que estão a dar (até quatro), os favoritos e o guia dele. */
@Stable
internal class ChannelMenu(
    private val canAdd: (Channel) -> Boolean, private val onAdd: (Channel, group: String) -> Unit, private val onEpg: (Channel) -> Unit,
    /** Num computador há mais linhas (ver Desktop.ChannelRows). */
    private val more: (@Composable (Channel, onClose: () -> Unit) -> Unit)? = null,
) {
    /** O mais usado do menu, à vista na linha com o rato em cima. */
    @Composable
    fun Quick(vm: AppViewModel, channel: Channel, group: () -> String, rows: RowState) {
        val s = LocalStrings.current
        val favorite = rows.isFavorite(channel)
        Row {
            QuickButton(if (favorite) ItvIcons.Star else ItvIcons.StarOutline, s.favorite, if (favorite) PhoneColors.FavoriteGold else ItvColors.TextDim) { vm.toggleFavorite(channel) }
            if (canAdd(channel)) QuickButton(TabletIcons.Tiles, s.addChannel) { onAdd(channel, group()) }
        }
    }

    /** O mesmo e mais, em botões soltos (só num computador, com o rato em cima do canal). [live]: o que está a dar nele. */
    @Composable
    fun Buttons(
        vm: AppViewModel, channel: Channel, live: EpgEntry?, group: () -> String, rows: RowState, onClose: () -> Unit,
        button: @Composable (icon: ImageVector, title: String, tint: Color, onClick: () -> Unit) -> Unit,
    ) {
        val s = LocalStrings.current
        val favorite = rows.isFavorite(channel)
        button(if (favorite) ItvIcons.Star else ItvIcons.StarOutline, if (favorite) s.removeFavorite else s.addFavorite, if (favorite) PhoneColors.FavoriteGold else ItvColors.Text) { vm.toggleFavorite(channel) }
        if (live != null) RecordButton(vm, GuidePick(channel, live), button)
        if (canAdd(channel)) {
            button(TabletIcons.Tiles, s.addChannel, ItvColors.Text) {
                onClose()
                onAdd(channel, group())
            }
        }
        button(ItvIcons.Calendar, s.tvGuide, ItvColors.Text) {
            onClose()
            onEpg(channel)
        }
    }

    @Composable
    fun Show(vm: AppViewModel, channel: Channel, group: () -> String, rows: RowState, onClose: () -> Unit) {
        val s = LocalStrings.current
        PadPopup(onClose, width = if (more == null) 240.dp else 270.dp) {
            if (canAdd(channel)) {
                PadMenuRow(s.addChannel, TabletIcons.Tiles) {
                    onClose()
                    onAdd(channel, group())
                }
            }
            val favorite = rows.isFavorite(channel)
            PadMenuRow(s.favorite, if (favorite) ItvIcons.Star else ItvIcons.StarOutline, tint = if (favorite) PhoneColors.FavoriteGold else ItvColors.TextDim) {
                onClose()
                vm.toggleFavorite(channel)
            }
            PadMenuRow(s.tvGuide, ItvIcons.Calendar) {
                onClose()
                onEpg(channel)
            }
            more?.invoke(channel, onClose)
        }
    }
}

/**
 * Os canais de um grupo ao lado do vídeo (ou, ao alto, por baixo). Tocar muda o canal que se ouve: [onPick]; [playing] é o
 * dele. O grupo escolhe-se no nome dele (um bloqueado pede o PIN: [onLockedGroup]), e a lupa procura na lista toda.
 */
@Composable
internal fun TabletChannels(
    vm: AppViewModel, data: PlaylistContent, current: Channel, playing: String?, bottomSpace: Dp, menu: ChannelMenu,
    onLockedGroup: (id: String, then: () -> Unit) -> Unit, modifier: Modifier = Modifier, onPick: (Channel, group: String) -> Unit,
) {
    val s = LocalStrings.current
    val selected by vm.selectedCategory.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val groups = remember(data, favorites, recents, prefs, unlocked, s) { vm.groupsWithLocked() }
    // (Com o PIN certo os grupos são os mesmos: o que muda é o que está desbloqueado.)
    val locked = remember(groups, prefs, unlocked) { groups.filter { vm.isGroupLocked(it.id) }.mapTo(HashSet()) { it.id } }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    // O grupo pode não estar à vista (ex.: "Todos" escondido, ou outra vez bloqueado): fica o do canal a dar, ou o primeiro.
    val open = groups.filter { it.id !in locked }
    val id = (open.firstOrNull { it.id == (chosen ?: selected) } ?: open.firstOrNull { it.id == current.categoryId } ?: open.firstOrNull())?.id
    val channels = remember(data, id, favorites, recents, prefs, unlocked) { if (id == null) emptyList() else vm.channelsOf(id) }
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<List<Channel>?>(null) }
    LaunchedEffect(query, data, prefs, unlocked) {
        val text = query?.trim().orEmpty()
        if (text.length < 2) {
            found = null
            return@LaunchedEffect
        }
        delay(TYPING_MS)
        // Fora da thread principal: numa lista grande são dezenas de milhares de nomes.
        found = withContext(Dispatchers.Default) { vm.channelsOf(SpecialCategory.ALL).asSequence().filter { it.name.contains(text, ignoreCase = true) }.take(MAX_FOUND).toList() }
    }
    val shown = found ?: channels
    val rows = rememberRowState(vm)
    val list = rememberLazyListState()
    ShowPlaying(list, if (found == null) id else null, channels, playing)
    val focus = LocalFocusManager.current
    Column(modifier) {
        Header(
            groups, id, query, locked, onQuery = { query = it },
            onGroup = { g -> if (g.id in locked) onLockedGroup(g.id) { chosen = g.id } else chosen = g.id },
        )
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PadText(if (found == null) s.noChannelsInGroup else s.searchNoResults, 15f, color = ItvColors.TextFaint) }
        } else {
            Box(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize().imePadding(), list,
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 16.dp + bottomSpace), verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // Encontrado pela procura, anda-se no grupo dele.
                val group = { ch: Channel -> if (found == null && id != null) id else vm.groupFor(ch) }
                items(shown, key = { it.uid }) { ch ->
                    val pick = {
                        // Escolhido, o teclado sai da frente.
                        focus.clearFocus()
                        onPick(ch, group(ch))
                    }
                    val desktop = LocalDesktop.current
                    if (desktop == null) ChannelLine(vm, ch, on = ch.key == playing, rows, menu, { group(ch) }, pick) else desktop.ChannelLine(vm, ch, on = ch.key == playing, rows, menu, { group(ch) }, pick)
                }
            }
            LocalDesktop.current?.ScrollBar(this, list)
            }
        }
    }
}

/** Ao abrir e ao mudar de grupo, o canal a dar fica à vista, a meio da lista. A procurar ([group] null), começa-se do princípio. */
@Composable
private fun ShowPlaying(list: LazyListState, group: String?, channels: List<Channel>, playing: String?) {
    val all by rememberUpdatedState(channels)
    val key by rememberUpdatedState(playing)
    LaunchedEffect(list, group) {
        val at = if (group == null) -1 else all.indexOfFirst { it.key == key }
        if (at < 0) return@LaunchedEffect list.scrollToItem(0)
        // Só depois de medida se sabe quanto é meia lista.
        val height = snapshotFlow { list.layoutInfo.viewportSize.height }.first { it > 0 }
        list.scrollToItem(at, -height * 2 / 5)
    }
}

/** O nome do grupo (tocar mostra os outros) e a lupa; a procurar, o campo no lugar deles. */
@Composable
private fun Header(groups: List<Category>, id: String?, query: String?, locked: Set<String>, onQuery: (String?) -> Unit, onGroup: (Category) -> Unit) {
    val s = LocalStrings.current
    var choosing by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 10.dp, bottom = 6.dp).height(40.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (query != null) {
            Icon(ItvIcons.Search, null, tint = ItvColors.TextFaint, modifier = Modifier.size(20.dp))
            PadField(query, s.searchChannels, Modifier.weight(1f), onChange = onQuery)
            HeaderButton(ItvIcons.Close, s.close) { onQuery(null) }
        } else {
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier.height(40.dp).clip(TabletShapes.Pill).clickable { choosing = true }.padding(end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    PadText(groups.firstOrNull { it.id == id }?.name.orEmpty(), 19f, Modifier.weight(1f, fill = false), weight = FontWeight.Bold)
                    Icon(ItvIcons.Chevron, null, tint = ItvColors.TextFaint, modifier = Modifier.size(22.dp).rotate(90f))
                }
                if (choosing) {
                    GroupPicker(groups, id, locked, onClose = { choosing = false }) {
                        choosing = false
                        onGroup(it)
                    }
                }
            }
            HeaderButton(ItvIcons.Search, s.search) { onQuery("") }
        }
    }
}

@Composable
private fun HeaderButton(icon: ImageVector, title: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = title }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = ItvColors.TextDim, modifier = Modifier.size(23.dp))
    }
}

/** Um campo de texto sem fundo, com o teclado já aberto ([focused]). */
@Composable
private fun PadField(value: String, hint: String, modifier: Modifier = Modifier, focused: Boolean = true, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    if (focused) LaunchedEffect(Unit) { focus.requestFocus() }
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) PadText(hint, 16f, color = ItvColors.TextFaint)
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().focusRequester(focus),
            textStyle = TextStyle(color = ItvColors.Text, fontSize = 16.sp, fontFamily = ItvFont), cursorBrush = SolidColor(ItvColors.Ink), singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { manager.clearFocus() }),
        )
    }
}

/** Os grupos num balão, com o escolhido à vista e com procura quando são muitos. */
@Composable
private fun GroupPicker(groups: List<Category>, selected: String?, locked: Set<String>, onClose: () -> Unit, onPick: (Category) -> Unit) {
    val s = LocalStrings.current
    var query by remember { mutableStateOf("") }
    val text = query.trim()
    val shown = remember(groups, text) { if (text.isEmpty()) groups else groups.filter { it.name.contains(text, ignoreCase = true) } }
    PadPopup(onClose, width = 320.dp, height = 540.dp) {
        if (groups.size > SEARCH_FROM) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp).height(42.dp).clip(TabletShapes.Pill).background(PhoneColors.Card).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(ItvIcons.Search, null, tint = ItvColors.TextFaint, modifier = Modifier.size(19.dp))
                PadField(query, s.search, Modifier.weight(1f), focused = false) { query = it }
            }
        }
        val at = groups.indexOfFirst { it.id == selected }
        val list = rememberLazyListState(initialFirstVisibleItemIndex = (at - 4).coerceAtLeast(0))
        LazyColumn(Modifier.weight(1f, fill = false), list, contentPadding = PaddingValues(vertical = 6.dp)) {
            items(shown, key = { it.id }) { g ->
                val on = g.id == selected
                Row(
                    Modifier.fillMaxWidth().height(44.dp).clickable { onPick(g) }.padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    PadText(g.name, 16f, Modifier.weight(1f), weight = FontWeight.SemiBold, color = if (on) LocalAccent.current.start else ItvColors.Text)
                    if (g.id in locked) Icon(ItvIcons.Lock, null, tint = ItvColors.TextFaint, modifier = Modifier.size(15.dp))
                    if (on) Icon(ItvIcons.Check, null, tint = LocalAccent.current.start, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Um dos botões pequenos de uma linha, com o rato em cima dela. */
@Composable
internal fun QuickButton(icon: ImageVector, title: String, tint: Color = ItvColors.TextDim, onClick: () -> Unit) {
    Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = title }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/** Um canal na lista: o logótipo, o nome, o que está a dar, quanto já passou, o cadeado e o número. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelLine(vm: AppViewModel, channel: Channel, on: Boolean, rows: RowState, menu: ChannelMenu, group: () -> String, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val now = rememberNow()
    val entry = rememberEpg(channel, vm::cachedEpg, vm::epgFor).at(now)?.takeIf { rows.epgInList }
    val haptics = LocalHapticFeedback.current
    var open by remember { mutableStateOf(false) }
    // Só um rato (ou um dedo mantido) passa por cima sem tocar: mostra o que se pode fazer sem abrir o menu.
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    Box {
        Row(
            // Com o programa ainda por chegar, a linha já tem a altura dele: a lista não salta.
            Modifier.fillMaxWidth().heightIn(min = if (rows.epgInList) 66.dp else 58.dp).clip(TabletShapes.Row).background(if (on) TabletColors.Raised else Color.Transparent)
                .menuClick(onMenu = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    open = true
                }, interactionSource = source, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (rows.showLogos) PadLogo(channel, 58.dp, 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PadText(channel.name, 16f, Modifier.weight(1f), weight = FontWeight.SemiBold)

                    // Canal com PIN: o cadeado diz que vai pedir o PIN antes de abrir.
                    if (rows.isLocked(channel)) Icon(ItvIcons.Lock, null, tint = ItvColors.TextFaint, modifier = Modifier.size(13.dp))
                    if (rows.showNumbers) PadText("${channel.num}", 12.5f, color = ItvColors.TextFaint.copy(alpha = 0.42f), digits = true)
                }
                if (entry != null) {
                    PadText(entry.title, 13.5f, color = ItvColors.TextFaint)
                    PadProgress(entry.progress(now), accent.takeIf { on }, Modifier.padding(top = 5.dp))
                }
            }
            if (over) menu.Quick(vm, channel, group, rows)
        }
        if (open) menu.Show(vm, channel, group, rows) { open = false }
    }
}

/** A partir de quantos grupos o balão tem procura. */
private const val SEARCH_FROM = 12
private const val MAX_FOUND = 200

/** O tempo sem escrever até se procurar. */
private const val TYPING_MS = 150L
