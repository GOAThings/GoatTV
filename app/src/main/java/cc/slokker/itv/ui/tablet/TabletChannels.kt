package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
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
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.morph.ChannelSpot
import cc.slokker.itv.ui.morph.GrowKind
import cc.slokker.itv.ui.morph.GrowMenu
import cc.slokker.itv.ui.morph.GrowSizes
import cc.slokker.itv.ui.morph.LISTS
import cc.slokker.itv.ui.morph.MorphAnchor
import cc.slokker.itv.ui.morph.MorphHost
import cc.slokker.itv.ui.morph.MorphItem
import cc.slokker.itv.ui.morph.MorphPage
import cc.slokker.itv.ui.morph.Picker
import cc.slokker.itv.ui.morph.PickerItem
import cc.slokker.itv.ui.morph.StarMenu
import cc.slokker.itv.ui.morph.favoriteItem
import cc.slokker.itv.ui.morph.favoritePage
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * O menu de um canal, a manter o dedo nele (ou com o botão direito do rato): juntá-lo aos que estão a dar (até quatro), os favoritos e o guia
 * dele. Há um só para todas as linhas e cartões, que se prepara para aquele em que se está e sai de lá (ver [ChannelSpot]).
 */
@Stable
internal class ChannelMenu(
    private val vm: AppViewModel, private val host: MorphHost, private val canAdd: (Channel) -> Boolean, private val onAdd: (Channel, group: String) -> Unit,
    private val onEpg: (Channel) -> Unit,
    /** Num computador há mais linhas (ver Desktop.channelItems). */
    private val more: (@Composable (Channel) -> List<MorphItem>)? = null,
    /** Num telemóvel só se junta um, o segundo canal. */
    private val phone: Boolean = false,
) {
    private var spot by mutableStateOf<ChannelSpot?>(null)
    private val anchor = MorphAnchor(round = 16.dp)
    private val menu = GrowMenu(anchor, if (phone) GrowSizes.Phone else GrowSizes(round = 26.dp), { spot?.face?.invoke() }, GrowKind.ROW) { page(it) }

    /** Está-se em [to]: o menu fica pronto a sair de lá. */
    fun near(to: ChannelSpot) {
        if (menu.alive || to.at == null) return
        anchor.at = to.at
        anchor.until = to.until
        spot = to
        host.keep(menu)
    }

    /** [from] já não está no ecrã. */
    fun leave(from: ChannelSpot) {
        if (spot === from) host.drop(menu)
    }

    fun open(from: ChannelSpot) {
        // (O de outro canal ainda a recolher-se sai da frente.)
        if (menu.alive && spot !== from) host.gone(menu)
        near(from)
        host.open(menu)
    }

    @Composable
    private fun page(at: String?): MorphPage {
        val s = LocalStrings.current
        val spot = spot ?: return MorphPage("", null, emptyList())
        val channel = spot.channel
        if (at == LISTS) return favoritePage(vm, channel)
        return MorphPage(
            channel.name, null,
            listOfNotNull(
                if (canAdd(channel)) MorphItem("add", if (phone) s.secondChannel else s.addChannel, if (phone) ItvIcons.Split else TabletIcons.Tiles) { onAdd(channel, spot.group()) } else null,
                favoriteItem(vm, channel),
                MorphItem("guide", s.tvGuide, ItvIcons.Calendar) { onEpg(channel) },
            ) + more?.invoke(channel).orEmpty(),
        )
    }

    /** O mais usado do menu, à vista na linha com o rato em cima. */
    @Composable
    fun Quick(channel: Channel, group: () -> String, rows: RowState) {
        val s = LocalStrings.current
        val favorite = rows.isFavorite(channel)
        val star = if (favorite) ItvIcons.Star else ItvIcons.StarOutline
        Row {
            StarMenu(vm, channel, face = { QuickFace(star, if (favorite) PhoneColors.FavoriteGold else Color.White) }) { modifier, click ->
                QuickButton(star, s.favorite, if (favorite) PhoneColors.FavoriteGold else ItvColors.TextDim, modifier, click)
            }
            if (canAdd(channel)) QuickButton(TabletIcons.Tiles, s.addChannel) { onAdd(channel, group()) }
        }
    }

    /** O mesmo e mais, em botões soltos (só num computador, com o rato em cima do canal). [live]: o que está a dar nele. */
    @Composable
    fun Buttons(channel: Channel, live: EpgEntry?, group: () -> String, rows: RowState, size: Dp, onClose: () -> Unit) {
        val s = LocalStrings.current
        val favorite = rows.isFavorite(channel)
        val star = if (favorite) ItvIcons.Star else ItvIcons.StarOutline
        StarMenu(vm, channel, face = { SquareFace(star, size, if (favorite) PhoneColors.FavoriteGold else Color.White) }) { modifier, click ->
            SquareButton(star, if (favorite) s.removeFavorite else s.addFavorite, if (favorite) PhoneColors.FavoriteGold else ItvColors.Text, size, modifier, click)
        }
        if (live != null) RecordButton(vm, GuidePick(channel, live)) { icon, title, tint, click -> SquareButton(icon, title, tint, size, onClick = click) }
        if (canAdd(channel)) SquareButton(TabletIcons.Tiles, s.addChannel, size = size) {
            onClose()
            onAdd(channel, group())
        }
        SquareButton(ItvIcons.Calendar, s.tvGuide, size = size) {
            onClose()
            onEpg(channel)
        }
    }
}

/** O menu dos canais, para as linhas deles num telemóvel. */
internal val LocalChannelMenu = staticCompositionLocalOf<ChannelMenu?> { null }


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
                    SideChannel(vm, ch, on = ch.key == playing, rows, menu, { group(ch) }, pick)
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
                Picker({ groups.map { g -> PickerItem(g.id, g.name, on = g.id == id, locked = g.id in locked) { onGroup(g) } } }, Modifier.clip(TabletShapes.Pill), ItvColors.Text, search = s.search.takeIf { groups.size > SEARCH_FROM }) { ink ->
                    Row(Modifier.height(40.dp).padding(end = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        PadText(groups.firstOrNull { it.id == id }?.name.orEmpty(), 19f, Modifier.weight(1f, fill = false), weight = FontWeight.Bold, color = ink)
                        Icon(ItvIcons.Chevron, null, tint = ink.copy(alpha = 0.5f), modifier = Modifier.size(22.dp).rotate(90f))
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

/** Um dos botões pequenos de uma linha, com o rato em cima dela. */
@Composable
internal fun QuickButton(icon: ImageVector, title: String, tint: Color = ItvColors.TextDim, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = title }) { QuickFace(icon, tint) }

/** O ícone dele. */
@Composable
internal fun QuickFace(icon: ImageVector, tint: Color) = Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp)) }

/** A partir de quantos grupos se pode procurar neles. */
internal const val SEARCH_FROM = 12
private const val MAX_FOUND = 200

/** O tempo sem escrever até se procurar. */
private const val TYPING_MS = 150L
