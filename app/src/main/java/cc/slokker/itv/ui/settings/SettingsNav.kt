package cc.slokker.itv.ui.settings

import cc.slokker.itv.ui.morph.PinPopup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.theme.ItvShapes
import cc.slokker.itv.data.ChannelMatch
import cc.slokker.itv.ui.player.OnManualTrack
import cc.slokker.itv.ui.player.NetVerdictCard
import cc.slokker.itv.ui.player.BackupChannelBody
import cc.slokker.itv.ui.player.BackupAddBody
import cc.slokker.itv.ui.player.rememberBackupPanel
import cc.slokker.itv.ui.player.BackupChannelsPage
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.BuildConfig
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.api.EpgGuideChannel
import cc.slokker.itv.data.PlaylistForm
import cc.slokker.itv.data.kind
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.leftGoesBack
import cc.slokker.itv.ui.common.onBackKey
import cc.slokker.itv.ui.glass.AuroraBackground
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.i18n.I18n
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.lists.DESIGN
import cc.slokker.itv.ui.theme.ItvColors

/** Definições em ecrã próprio (quando não há player, ex.: a lista não carregou). */
@Composable
fun SettingsScreen(vm: AppViewModel) {
    AuroraBackground {
        Box(
            Modifier
                .align(Alignment.Center)
                .width(460.dp)
                .fillMaxHeight()
                .glass(ItvShapes.Side.Panel)
                .padding(horizontal = 8.dp, vertical = 12.dp),
        ) {
            SettingsContent(vm, player = null, playing = null, onClose = vm::closeSettings, startAtNewPlaylist = vm.settingsStartAtNewPlaylist)
        }
    }
}

/** Páginas das definições. */
internal sealed interface Route {
    fun title(s: Strings): String

    data object Root : Route { override fun title(s: Strings) = s.settings }
    data object Current : Route { override fun title(s: Strings) = s.currentChannel }
    data object Audio : Route { override fun title(s: Strings) = s.audio }
    data object Subtitles : Route { override fun title(s: Strings) = s.subtitles }
    data object StreamInfo : Route { override fun title(s: Strings) = s.streamInfo }
    data object Connection : Route { override fun title(s: Strings) = s.connection }
    data object ChannelTest : Route { override fun title(s: Strings) = s.probeTestChannel }
    class ListTest(val id: String) : Route { override fun title(s: Strings) = s.probeTestList }
    data object General : Route { override fun title(s: Strings) = s.general }
    data object Playback : Route { override fun title(s: Strings) = s.playback }
    /** A imagem: proporção, barras, desentrelaçar, frame rate, HDR e os ajustes. */
    data object Picture : Route { override fun title(s: Strings) = s.pictureSection }
    /** As definições da ligação (buffer, religar, failovers e as avançadas); [Connection] é o estado do canal a dar. */
    data object ConnectionSettings : Route { override fun title(s: Strings) = s.settingsConnection }
    /** A lista de canais: ao abrir, ordem, favoritos, números e logótipos. */
    data object ChannelSettings : Route { override fun title(s: Strings) = s.manageChannels }
    data object Licenses : Route { override fun title(s: Strings) = s.licenses }
    /** O diário do player neste aparelho (Journal), para ler. */
    data object PlaybackHistory : Route { override fun title(s: Strings) = s.playbackHistory }
    data object GroupsManage : Route { override fun title(s: Strings) = s.manageGroups }
    data object GroupsOrder : Route { override fun title(s: Strings) = s.reorderGroups }
    /** O filtro de países da lista em uso. */
    data object GroupCountries : Route { override fun title(s: Strings) = s.countries }
    /** Canais da lista em uso: primeiro escolhe-se o grupo. */
    data object ChannelGroups : Route { override fun title(s: Strings) = s.manageChannels }
    class ChannelsManage(val groupId: String, private val name: String) : Route { override fun title(s: Strings) = name }
    class ChannelsOrder(val groupId: String, private val name: String) : Route { override fun title(s: Strings) = name }
    data object Zapping : Route { override fun title(s: Strings) = s.zapping }
    data object Appearance : Route { override fun title(s: Strings) = s.appearance }
    data object Theme : Route { override fun title(s: Strings) = s.panelStyle }
    /** As várias listas de favoritos: ligar, as listas e juntar uma. */
    data object FavoriteLists : Route { override fun title(s: Strings) = s.favoriteLists }
    /** Uma lista de favoritos: mudar o nome ou apagar. */
    class FavoriteListOptions(val id: String, private val name: String) : Route { override fun title(s: Strings) = name }
    /** Os botões laterais da coluna dos grupos: a lista, juntar, mudar, mover e tirar (ver SideButtonsPage). */
    class SideButtons : Route {
        override fun title(s: Strings) = s.sideButtons

        /** O botão "na mão" (↑ ↓ movem-no, OK larga-o); fica na entrada para "Mover" (nas opções) o pegar. */
        val moving = mutableStateOf<Int?>(null)
    }
    /** Manter OK num botão lateral: mover, mudar ou tirar o botão [index] de [list]. */
    class SideButtonOptions(val index: Int, val list: SideButtons) : Route { override fun title(s: Strings) = s.sideButtonN(index + 1) }
    /** A ação do botão [index] (de 0), ou de um botão novo (null). */
    data class SideButtonPick(val index: Int?) : Route {
        override fun title(s: Strings) = index?.let { s.sideButtonN(it + 1) } ?: s.sideButtonAdd
    }
    /** "Abrir uma lista": qual (para o botão [index], ou um novo). */
    data class SideButtonPlaylist(val index: Int?) : Route { override fun title(s: Strings) = s.sideOpenPlaylist }
    /** "Abrir um grupo": qual (da lista aberta). */
    data class SideButtonGroup(val index: Int?) : Route { override fun title(s: Strings) = s.sideOpenGroup }
    data object Guide : Route { override fun title(s: Strings) = s.guide }
    data object ParentalGate : Route { override fun title(s: Strings) = s.parental }
    data object LogoutGate : Route { override fun title(s: Strings) = s.logoutThisTv }
    data object SettingsGate : Route { override fun title(s: Strings) = s.settings }
    data object Parental : Route { override fun title(s: Strings) = s.parental }
    data object NewPin : Route { override fun title(s: Strings) = s.newPin }
    data object LockedGroups : Route { override fun title(s: Strings) = s.lockedGroups }
    data object LockedChannels : Route { override fun title(s: Strings) = s.lockedChannels }
    data object Lists : Route { override fun title(s: Strings) = s.playlists }
    class PlaylistDetail(val id: String, private val name: String) : Route { override fun title(s: Strings) = name }
    /** Os canais da lista [playlistId] na reserva: cada um, o da reserva e o estado (ver BackupChannelsPage). */
    class BackupChannels(val playlistId: String) : Route {
        override fun title(s: Strings) = s.backupChannels

        /** O filtro e a pesquisa ficam na entrada (sobrevivem a abrir um canal ou o teclado e voltar). */
        val filter = mutableStateOf(ChannelMatch.Filter.ALL)
        val query = mutableStateOf("")
    }
    /** Escolher o canal da reserva de [channel] (da lista [playlistId]), como no painel do player. */
    class BackupChannelPick(val playlistId: String, val channel: Channel) : Route { override fun title(s: Strings) = channel.name }
    /** "Juntar um canal" aos failovers de [channel] (ver BackupAddBody). */
    class BackupChannelAdd(val playlistId: String, val channel: Channel) : Route { override fun title(s: Strings) = s.backupAddChannel }
    /**
     * Escolher o guia de um canal (só com conta): pesquisa pelo nome → país → canal de guia.
     * Com [logo], escolhe-se da mesma maneira o logótipo do canal (o do canal de guia), sem mexer no guia.
     */
    class EpgPick(val channel: Channel, val logo: Boolean = false) : Route {
        /** O nome a procurar (começa pelo do canal; "Procurar outro nome" muda-o). */
        val query = mutableStateOf(channel.name)
        override fun title(s: Strings) = if (logo) s.channelLogo else s.epgGuideChannel
    }

    /** Canais de guia de um país: os da pesquisa ([matches]), ou todos (null). [logo] como em [EpgPick]. */
    class EpgCountry(
        val channel: Channel,
        val country: String,
        private val name: String,
        val matches: List<EpgGuideChannel>?,
        val logo: Boolean = false,
    ) : Route {
        override fun title(s: Strings) = name
    }

    /** De onde vêm os logótipos de todos os canais: a lista, o guia de cada canal, ou um país. */
    data object LogoSource : Route { override fun title(s: Strings) = s.logoSource }

    /** A lista inteira com o guia de um país (só com conta, lista em uso). */
    data object EpgCountries : Route { override fun title(s: Strings) = s.epgCountryGuide }

    /** Lista nova, primeiro passo: Xtream Codes ou lista M3U (só sem conta). */
    data object NewPlaylistType : Route { override fun title(s: Strings) = s.newPlaylist }
    /** Criar ([id] null) ou editar uma lista desta TV (só sem conta). */
    class PlaylistEdit(val id: String?, val form: MutableState<PlaylistForm>) : Route {
        /** A gravar na conta (para não gravar duas vezes com dois OK seguidos). */
        val saving = mutableStateOf(false)

        override fun title(s: Strings) = if (id == null) s.newPlaylist else s.editPlaylist
    }

    /** Escrever um texto com o teclado da TV. */
    class TextEdit(
        private val label: String,
        val initial: String,
        val kind: TextKind,
        /** O texto do botão (por omissão, Gravar). */
        val action: String? = null,
        val onDone: (String) -> Unit,
    ) : Route {
        override fun title(s: Strings) = label
    }
    data object Account : Route { override fun title(s: Strings) = s.account }

    /** Escolha de um valor de uma lista (com ✓ no atual); [swatches] mostra uma amostra de cor por opção. */
    class Pick(
        private val label: String,
        val options: List<Pair<Any?, String>>,
        val selected: Any?,
        val swatches: Map<Any?, Brush> = emptyMap(),
        val onPick: (Any?) -> Unit,
    ) : Route {
        override fun title(s: Strings) = label
    }
}

internal enum class TextKind { PLAIN, URL, PASSWORD }

/** Uma página da pilha. [parent]: a página de onde se veio ("‹ Definições" por cima do título). */
private class Entry(val route: Route, val parent: Route? = null, var returnKey: String? = null)

/**
 * Definições com navegação em páginas. Voltar recua uma página; na primeira chama [onClose].
 * [player] e [playing] só existem dentro do player (página "Canal atual").
 * [startAtNewPlaylist]: abre já no formulário da primeira lista (sem conta).
 * [startAtEpgFor]: abre já na escolha do guia desse canal (botão do HUD); ao escolher, fecha.
 * [startAtConnection]: abre já na página Ligação (botão "Detalhes" do aviso de paragens).
 */
@Composable
fun SettingsContent(
    vm: AppViewModel,
    player: Player?,
    playing: Channel?,
    onClose: () -> Unit,
    startAtNewPlaylist: Boolean = false,
    startAtEpgFor: Channel? = null,
    startAtConnection: Boolean = false,
    /** Uma faixa escolhida à mão (Canal atual → Áudio/Legendas): ganha à língua preferida até mudar de canal. */
    onManualTrack: OnManualTrack = { _, _, _ -> },
    /** O tema "ao lado da imagem": as páginas são como a lista de canais dele, no ecrã todo (a imagem do canal está ao lado). */
    beside: Boolean = false,
) {
    // Com "Proteger Definições", pede o PIN antes de mostrar qualquer página.
    var stack by remember {
        val first = when {
            // O PIN das Definições vem primeiro, também para adicionar uma lista a partir do player.
            vm.settingsNeedPin() -> Route.SettingsGate
            startAtNewPlaylist -> Route.NewPlaylistType
            startAtEpgFor != null -> Route.EpgPick(startAtEpgFor)
            startAtConnection -> Route.Connection
            else -> Route.Root
        }
        mutableStateOf(listOf(Entry(first)))
    }

    // As páginas da pilha ficam todas compostas, as de baixo escondidas: voltar atrás mostra logo a de baixo, sem a
    // compor outra vez (eram 45 ms na SHIELD antes de a página começar a deslizar). As que saem da pilha ficam até
    // acabarem de deslizar para fora; [outgoing] diz para que lado vão (1 = direita, ao voltar; −1 = esquerda).
    val firstEntry = remember { stack.first() }
    val alive = remember { mutableStateListOf(firstEntry) }
    val outgoing = remember { mutableStateMapOf<Entry, Float>() }

    fun push(route: Route, fromKey: String) {
        stack.last().returnKey = fromKey
        val entry = Entry(route, stack.last().route)
        stack = stack + entry
        alive += entry
    }

    /** Deixa só as primeiras [n] páginas: a de cima desliza para a direita, as do meio (escondidas) saem logo. */
    fun dropTo(n: Int) {
        val removed = stack.drop(n)
        if (removed.isEmpty()) return
        stack = stack.take(n)
        removed.dropLast(1).forEach { alive.remove(it) }
        outgoing[removed.last()] = 1f
    }

    fun pop() {
        if (stack.size > 1) dropTo(stack.size - 1) else onClose()
    }

    fun replace(route: Route) {
        val old = stack.last()
        val entry = Entry(route, old.parent)
        outgoing[old] = -1f
        stack = stack.dropLast(1) + entry
        alive += entry
    }

    // As que ficaram abertas muito tempo sem ninguém voltam a pedir o PIN (ver AppViewModel.relock).
    val resets by vm.pinResets.collectAsStateWithLifecycle()
    LaunchedEffect(resets) {
        if (vm.settingsNeedPin() && stack.first().route != Route.SettingsGate) {
            dropTo(1)
            replace(Route.SettingsGate)
        }
    }

    /** Volta à página "Canal atual" (depois de escolher o guia do canal); aberto pelo HUD, fecha. */
    fun popToCurrent() {
        val i = stack.indexOfLast { it.route == Route.Current }
        if (i >= 0) dropTo(i + 1) else onClose()
    }

    /** Recua uma página, mas nunca fecha as Definições (quem fecha é o ViewModel, ex.: ao abrir a lista nova). */
    fun popNested() {
        if (stack.size > 1) dropTo(stack.size - 1)
    }

    val prefsNow by vm.prefs.collectAsStateWithLifecycle()
    val look = if (beside) rememberBesideLook(prefsNow) else null

    /** Voltar dentro da página de cima, se ela tiver para onde. */
    val inner = remember { InnerBack() }
    fun back() {
        if (!inner.step()) pop()
    }
    BackHandler { back() }

    /** O conteúdo de uma página (título, a página em si e a versão em baixo). [refresh]: ver [PageSlot]. */
    @Composable
    fun PanelPage(entry: Entry) {
        // Nas subpáginas ← também volta (menos onde se escreve: aí ← anda no texto).
        val typing = entry.route is Route.TextEdit || entry.route is Route.BackupChannelAdd
        Column(
            Modifier
                .fillMaxSize()
                .leftGoesBack(enabled = entry.parent != null && !typing, mirrored = look != null) { pop() },
        ) {
            // A página de uma lista mostra o nome atual (pode ter mudado aqui, no site ou noutra TV).
            val playlistsNow by vm.playlists.collectAsStateWithLifecycle()
            val title = (entry.route as? Route.PlaylistDetail)?.let { r -> playlistsNow.firstOrNull { it.id == r.id }?.name }
                ?: entry.route.title(LocalStrings.current)
            // Nas subpáginas, de onde se veio ("‹ Definições") por cima do título.
            val parent = entry.parent
            if (parent != null) {
                Row(Modifier.padding(start = 6.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(ItvIcons.Back, contentDescription = null, modifier = Modifier.size(18.dp), tint = ItvColors.TextDim)
                    Text(parent.title(LocalStrings.current), style = MaterialTheme.typography.labelMedium, color = ItvColors.TextDim)
                }
            }
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 12.dp, top = if (parent != null) 0.dp else 2.dp, bottom = 6.dp),
            )
            Box(Modifier.weight(1f)) {
            when (entry.route) {
                Route.ParentalGate -> PinPage(vm, title, onClose = { pop() }) { pin -> vm.checkPin(pin).also { if (it) replace(Route.Parental) } }
                Route.SettingsGate -> PinPage(vm, title, onClose = { pop() }) { pin -> vm.unlockSettings(pin).also { if (it) replace(Route.Root) } }
                Route.LogoutGate -> PinPage(vm, title, onClose = { pop() }) { pin -> vm.checkPin(pin).also { if (it) vm.logoutThisTv() } }
                Route.NewPin -> PinPage(vm, title, onClose = { pop() }, asks = LocalStrings.current.choosePin, done = LocalStrings.current.pinSet) { pin ->
                    vm.setPin(pin)
                    pop()
                    true
                }
                Route.GroupsOrder -> GroupsOrderPage(vm, enabled = true)
                is Route.SideButtons -> SideButtonsPage(
                    vm, entry.route, focusKey = entry.returnKey, enabled = true,
                    onChange = { i -> push(Route.SideButtonPick(i), "sb:$i") },
                    onOptions = { i -> push(Route.SideButtonOptions(i, entry.route), "sb:$i") },
                    onAdd = { push(Route.SideButtonPick(null), "sb:add") },
                )
                is Route.BackupChannels -> BackupChannelsPage(
                    vm, entry.route.playlistId, enabled = true, filterState = entry.route.filter, query = entry.route.query.value,
                    onSearch = {
                        val query = entry.route.query
                        push(Route.TextEdit(I18n.s.search, query.value, TextKind.PLAIN) { v -> query.value = v.trim() }, "bcsearch")
                    },
                ) { channel ->
                    push(Route.BackupChannelPick(entry.route.playlistId, channel), "bc:" + channel.key)
                }
                is Route.BackupChannelPick -> BackupChannelBody(vm, rememberBackupPanel(vm, entry.route.channel, entry.route.playlistId)) {
                    push(Route.BackupChannelAdd(entry.route.playlistId, entry.route.channel), "bcadd")
                }
                is Route.BackupChannelAdd -> BackupAddBody(vm, rememberBackupPanel(vm, entry.route.channel, entry.route.playlistId)) { pop() }
                is Route.ChannelsOrder -> ChannelsOrderPage(vm, entry.route.groupId, enabled = true)
                is Route.TextEdit -> TextEditPage(entry.route, enabled = true) { text ->
                    entry.route.onDone(text)
                    pop()
                }
                else -> {
                    val items = settingItems(entry.route, vm, player, playing, onManualTrack, ::push, ::pop, ::popNested, ::replace, ::popToCurrent)
                    Column {
                        // Ligação: o veredicto fica fixo por cima da lista (dentro dela, a lista deslizava até à
                        // primeira linha com foco e cortava-o).
                        if (entry.route == Route.Connection) {
                            val net by vm.net.state.collectAsStateWithLifecycle()
                            NetVerdictCard(net, Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp))
                        }
                        // Páginas que carregam da rede: quando chegam os itens, a lista recomeça com o foco no primeiro.
                        key(items.any { it.key == LOADING_KEY }) {
                            ItemList(items = items, focusKey = entry.returnKey, enabled = true)
                        }
                    }
                }
            }
            }
            Text(
                "GoatTV ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = ItvColors.TextFaint,
                modifier = Modifier.padding(start = 12.dp, top = 8.dp),
            )
        }
    }

    /** Uma página; [refresh]: ver [PageSlot]. */
    @Composable
    fun SettingsPage(entry: Entry, @Suppress("UNUSED_PARAMETER") refresh: Int) {
        if (look == null) return PanelPage(entry)
        val s = LocalStrings.current
        val at = { key: String -> if (outgoing[entry] == null && entry === stack.last()) entry.returnKey = key }
        when (val route = entry.route) {
            is Route.SideButtons -> return Box(Modifier.fillMaxSize().leftGoesBack(enabled = true, mirrored = true) { pop() }) {
                BesideShortcuts(
                    vm, route, entry.returnKey, look, at, onChange = { i -> push(Route.SideButtonPick(i), "sb:$i") }, onOptions = { i -> push(Route.SideButtonOptions(i, route), "sb:$i") },
                    onAdd = { push(Route.SideButtonPick(null), "sb:add") },
                )
            }
            Route.GroupsOrder -> return Box(Modifier.fillMaxSize().leftGoesBack(enabled = true, mirrored = true) { pop() }) { BesideOrder(groupsInOrder(vm), look) { id, delta -> vm.moveGroup(id, delta) } }
            is Route.ChannelsOrder -> return Box(Modifier.fillMaxSize().leftGoesBack(enabled = true, mirrored = true) { pop() }) {
                BesideOrder(channelsInOrder(vm, route.groupId), look) { key, delta -> vm.moveChannel(route.groupId, key, delta) }
            }
            else -> if (!route.isRows) return BesideOther { PanelPage(entry) }
        }
        val items = settingItems(entry.route, vm, player, playing, onManualTrack, ::push, ::pop, ::popNested, ::replace, ::popToCurrent)
        Box(Modifier.fillMaxSize().leftGoesBack(enabled = entry.parent != null, mirrored = true) { pop() }) {
            // Páginas que carregam da rede: quando chegam as linhas, começa-se pela primeira.
            key(items.any { it.key == LOADING_KEY }) {
                BesideItems(
                    items, entry.returnKey, look, root = entry.parent == null, about = { key -> if (entry.route == Route.Root) aboutPage(key, s) else null }, onAt = at,
                    // Ligação: o veredicto está sempre à vista.
                    below = if (entry.route != Route.Connection) null else {
                        {
                            val net by vm.net.state.collectAsStateWithLifecycle()
                            NetVerdictCard(net, Modifier)
                        }
                    },
                )
            }
        }
    }

    CompositionLocalProvider(LocalInnerBack provides inner) { Box(
        Modifier.fillMaxSize().onBackKey {
            back()
            true
        },
    ) {
        val top = stack.last()
        alive.forEach { entry ->
            key(entry) {
                val out = outgoing[entry]
                PageSlot(
                    target = out ?: if (entry === top) 0f else -1f,
                    initial = if (entry === firstEntry && look == null) 0f else 1f,
                    slides = if (look == null) null else DESIGN * 44,
                    active = entry === top,
                    returnKey = { entry.returnKey },
                    onGone = if (out != null) {
                        {
                            alive.remove(entry)
                            outgoing.remove(entry)
                        }
                    } else {
                        null
                    },
                ) { refresh -> SettingsPage(entry, refresh) }
            }
        }
    } }
}

/** Uma página só de linhas ([settingItems]); as outras têm o seu desenho. */
private val Route.isRows: Boolean
    get() = when (this) {
        Route.ParentalGate, Route.SettingsGate, Route.LogoutGate, Route.NewPin, Route.GroupsOrder, is Route.SideButtons, is Route.BackupChannels, is Route.BackupChannelPick,
        is Route.BackupChannelAdd, is Route.ChannelsOrder, is Route.TextEdit -> false
        else -> true
    }

/**
 * Uma página das Definições no seu lugar da pilha: [target] 0 = à vista, −1 = tapada pela seguinte (à esquerda,
 * transparente), 1 = a sair para a direita. Só a de cima ([active]) aceita o foco; ao voltar a ser a de cima, o foco
 * regressa à linha onde estava. Desliza um frame depois de mudar: o primeiro frame de uma página nova é o que a
 * compõe, e assim esse custo não come o início do movimento.
 * [content] recebe um número que sobe quando a página volta a ficar à vista, para refazer o que mostra (o que mudou
 * nas páginas de cima, mesmo o que não vem de um estado observado).
 */
@Composable
private fun PageSlot(
    target: Float,
    initial: Float,
    active: Boolean,
    returnKey: () -> String?,
    onGone: (() -> Unit)?,
    /** Quanto anda ao entrar e ao sair; null: um quarto da largura. */
    slides: Dp?,
    content: @Composable (refresh: Int) -> Unit,
) {
    val position = remember { Animatable(initial) }
    var refresh by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(PageShown(0, returnKey)) }
    val isActive by rememberUpdatedState(active)
    val fallback = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    var wasActive by remember { mutableStateOf(active) }
    LaunchedEffect(target) {
        withFrameNanos { }
        position.animateTo(target, PageSpring)
        onGone?.invoke()
    }
    LaunchedEffect(active) {
        if (active && !wasActive) {
            // A lista da página põe o foco na linha de onde se saiu ([LocalPageShown]); as outras páginas, se
            // ninguém o pôs, recebem-no no primeiro elemento.
            shown = PageShown(shown.count + 1, returnKey)
            repeat(3) { withFrameNanos { } }
            if (!hasFocus) runCatching { fallback.requestFocus() }
            // Já à vista (e parada): só então se refaz, para não pesar no frame em que começa a deslizar.
            snapshotFlow { position.isRunning }.first { !it }
            refresh++
        }
        wasActive = active
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = position.value
                translationX = p * (slides?.toPx() ?: (size.width / 4f))
                alpha = 1f - abs(p).coerceAtMost(1f)
                // Sem uma camada fora do ecrã para o esbater: na SHIELD eram ~30 ms de GPU por frame a deslizar.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .onFocusChanged { hasFocus = it.hasFocus }
            .focusProperties { onEnter = { if (!isActive) cancelFocusChange() } }
            .focusRequester(fallback)
            .focusGroup(),
    ) {
        CompositionLocalProvider(LocalPageShown provides shown) { content(refresh) }
    }
}

/**
 * Quantas vezes a página voltou a ficar à vista ([count], 0 = ainda não saiu) e de que linha se saiu dela
 * ([returnKey], lido na altura: muda depois da última composição da página).
 */
internal class PageShown(val count: Int, val returnKey: () -> String?)

internal val LocalPageShown = compositionLocalOf { PageShown(0) { null } }

private val PageSpring = spring<Float>(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.002f)

/** Uma página que é só o PIN: pede-o a ilha (ver [PinPopup]). Aqui fica o foco, para as teclas chegarem à app e daí a ela. */
@Composable
private fun PinPage(vm: AppViewModel, title: String, onClose: () -> Unit, asks: String? = null, done: String? = null, check: (String) -> Boolean) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusWithRetry(focus) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp).focusRequester(focus).focusable(),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ItvIcons.Lock, contentDescription = null, modifier = Modifier.size(18.dp), tint = ItvColors.TextDim)
        Text(asks ?: LocalStrings.current.enterPin, style = MaterialTheme.typography.bodyMedium, color = ItvColors.TextDim)
    }
    PinPopup(title, null, onClose, rejected = { vm.pinRejected(I18n.s.wrongPinRetry) }, asks, done, check)
}
