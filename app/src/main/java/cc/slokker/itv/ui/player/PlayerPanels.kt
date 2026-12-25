package cc.slokker.itv.ui.player

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.layout.onPlaced
import cc.slokker.itv.ui.glass.GlassRowInk
import cc.slokker.itv.ui.morph.ChannelSpot
import cc.slokker.itv.ui.morph.holdRing
import cc.slokker.itv.BuildConfig
import androidx.compose.animation.EnterExitState
import cc.slokker.itv.ui.lists.ListSwitches
import cc.slokker.itv.ui.theme.LocalPanelStyle
import cc.slokker.itv.ui.theme.ItvShapes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.layout.layout
import cc.slokker.itv.ui.theme.GoatPalette
import cc.slokker.itv.ui.glass.rememberPanelListState
import cc.slokker.itv.ui.glass.slidingFocus
import cc.slokker.itv.ui.glass.RowMark
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.Constraints
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.player.goatcore.HlsQualityControl
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.border
import androidx.compose.ui.text.font.FontWeight
import cc.slokker.itv.data.ChannelMatch
import cc.slokker.itv.data.FavoriteLists
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.SportsHub
import cc.slokker.itv.data.Category
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.kind
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.ChannelLogo
import cc.slokker.itv.ui.common.ChannelNumber
import cc.slokker.itv.ui.common.LocalChannelLogos
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.GlassIconButton
import cc.slokker.itv.ui.glass.GlassRow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.settings.SettingsContent
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.data.at
import cc.slokker.itv.data.Prefs
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow

/** Painel de vidro encostado à esquerda; canais e grupos trocam no mesmo sítio. */
@Composable
internal fun SidePanel(
    mode: Panel,
    group: String,
    playing: Channel,
    vm: AppViewModel,
    onPlay: (Channel) -> Unit,
    onOpenGroups: () -> Unit,
    onSelectGroup: (String) -> Unit,
    onSettings: () -> Unit,
    onRecordings: () -> Unit,
    onSports: () -> Unit,
    onAddPlaylist: () -> Unit,
    onClose: () -> Unit,
    /** Um botão lateral da coluna dos grupos (ver SideActions). */
    onSideButton: (String) -> Unit,
    playlistMenu: Boolean,
    onPlaylistMenu: (Boolean) -> Unit,
    epgChannel: Channel?,
    onOpenEpg: (Channel) -> Unit,
    onEpgPlay: (Channel) -> Unit,
    onEpgCatchup: (Channel, EpgEntry) -> Unit,
    onCloseEpg: () -> Unit,
) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    PanelScale(prefs.textScale) {
    // Estilo Sombra: as listas ficam sem painel por cima da sombra do ecrã (ver PlayerScreen), com o texto sombreado.
    val shadow = Prefs.PanelStyles.isShadow(LocalPanelStyle.current)
    val shape = ItvShapes.Side.Panel
    val panel = if (shadow) Modifier else Modifier.glass(shape)
    // Os grupos abrem num painel próprio, ao lado dos canais, que ficam atrás esbatidos. Os dois ficam montados:
    // abrir é só animar largura e opacidade (lidas no desenho), sem reconstruir as listas.
    val toGroups = animateFloatAsState(
        targetValue = if (mode == Panel.Groups) 1f else 0f,
        animationSpec = tween(PANEL_ANIM_MS, easing = FastOutSlowInEasing),
        label = "panel",
    )
    val content = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 12.dp)
    // Mais a coluna de botões (⇄, gravações, definições) à esquerda dos grupos.
    val groupsWidth = (prefs.panelWidth * 0.85f + 56).dp
    // A lista que abre escondida só se compõe depois de a outra ter entrado (ou quando se pede): as duas no mesmo frame viam-se.
    val opened = remember { mode }
    var both by remember { mutableStateOf(false) }
    if (mode != opened && !both) both = true
    LaunchedEffect(Unit) {
        delay(AHEAD_MS)
        both = true
    }
    // Com os grupos abertos, a lista de canais (escondida) acompanha o grupo com foco (→ abre-o já pronto).
    var preview by remember(group) { mutableStateOf(group) }
    val shownGroup = if (mode == Panel.Groups) preview else group
    Row(Modifier.padding(start = LISTS_START, top = 27.dp, bottom = 27.dp)) {
    ShadowText(shadow) {
    Box(
        Modifier
            .fillMaxHeight()
            .layout { measurable, constraints ->
                // Largura a crescer com a animação; o conteúdo é sempre medido à largura toda (não recompõe).
                val full = groupsWidth.roundToPx()
                val placeable = measurable.measure(constraints.copy(minWidth = full, maxWidth = full))
                val w = (full * toGroups.value).toInt()
                layout(w, placeable.height) { if (w > 0) placeable.placeRelative(w - full, 0) }
            }
            .padding(end = 12.dp)
            .then(panel)
            .clip(shape)
            .focusProperties { canFocus = mode == Panel.Groups },
    ) {
        if (both || mode == Panel.Groups) Box(content.graphicsLayer { alpha = toGroups.value }) {
            GroupList(group, vm, onSelectGroup, { preview = it }, onSettings, onRecordings, onSports, onAddPlaylist, playlistMenu, onPlaylistMenu, active = mode == Panel.Groups, onSideButton = onSideButton)
        }
    }
    Box(
        Modifier
            .width(prefs.panelWidth.dp)
            .fillMaxHeight()
            // Com os grupos abertos, os canais saem (só os grupos no ecrã).
            .graphicsLayer { alpha = 1f - toGroups.value }
            .then(panel)
            // Recortado pela borda do vidro: o conteúdo a deslizar nunca passa para fora do painel,
            // e as margens ficam por dentro para o brilho do foco ter espaço.
            .clip(shape)
            .focusProperties { canFocus = mode == Panel.Channels },
    ) {
        if (both || mode == Panel.Channels) Box(content) {
            ChannelList(shownGroup, playing, vm, onPlay, onOpenGroups, onClose, onOpenEpg, active = mode == Panel.Channels && epgChannel == null)
        }
    }
    }
    // → na lista de canais: o guia do canal com foco, ao lado. Sem a sombra nas letras: por trás dele a do ecrã é mais escura.
    AnimatedVisibility(
        visible = mode == Panel.Channels && epgChannel != null,
        enter = fadeIn(tween(PANEL_ANIM_MS)) + slideInHorizontally(tween(PANEL_ANIM_MS)) { -it / 6 },
        exit = fadeOut(tween(PANEL_ANIM_MS / 2)),
    ) {
        // Guarda o último canal para a animação de saída não ficar vazia.
        var shown by remember { mutableStateOf(epgChannel) }
        if (epgChannel != null) shown = epgChannel
        shown?.let { ch -> ChannelEpgPanel(ch, vm, onEpgPlay, onEpgCatchup, onCloseEpg) }
        if (BuildConfig.LIST_PARTS && transition.currentState == EnterExitState.Visible) LaunchedEffect(Unit) { ListSwitches.note { "guide stands" } }
    }
    }
    }
}

/** O fundo da linha com foco no estilo Sombra. */
private val ShadowFocus = cc.slokker.itv.ui.glass.ShadowFocusFill

/** No estilo Sombra o texto fica por cima do vídeo: uma sombra leve por baixo das letras mantém-no legível. */
@Composable
private fun ShadowText(on: Boolean, content: @Composable () -> Unit) {
    if (!on) {
        content()
        return
    }
    val t = MaterialTheme.typography
    val typography = remember(t) {
        val s = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 1.5f), 4f)
        t.copy(
            titleLarge = t.titleLarge.copy(shadow = s),
            titleSmall = t.titleSmall.copy(shadow = s),
            bodySmall = t.bodySmall.copy(shadow = s),
            labelMedium = t.labelMedium.copy(shadow = s),
        )
    }
    MaterialTheme(colorScheme = MaterialTheme.colorScheme, shapes = MaterialTheme.shapes, typography = typography, content = content)
}

/**
 * Uma das listas do painel. [visible] 0..1 é a opacidade; [shift] desloca-a em frações de um quarto da largura.
 * A transparência aplica-se traço a traço (sem buffer à parte) e a camada invisível não recebe foco.
 */
@Composable
private fun PanelLayer(visible: () -> Float, shift: () -> Float, active: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .graphicsLayer {
                alpha = visible()
                translationX = shift() * size.width / 4f
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .focusProperties { canFocus = active },
    ) {
        content()
    }
}

/** A margem das listas à esquerda. */
internal val LISTS_START = 32.dp
private const val PANEL_ANIM_MS = 260
private val LIST_LOGO_SIZE = 34.dp

/** Quanto tempo se está num canal até o menu dele se preparar: passar por ele não conta. */
private const val NEAR_MS = 300L

private fun List<EpgEntry>.currentTitle(): String? = current()?.title

private fun List<EpgEntry>.current(): EpgEntry? {
    return at(System.currentTimeMillis())
}

/** Aplica o "Tamanho do texto" das definições só dentro dos painéis. */
@Composable
private fun PanelScale(scale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * scale), content = content)
}

@Composable
private fun ChannelList(
    group: String,
    playing: Channel,
    vm: AppViewModel,
    onPlay: (Channel) -> Unit,
    onOpenGroups: () -> Unit,
    onClose: () -> Unit,
    onOpenEpg: (Channel) -> Unit,
    active: Boolean,
) {
    val content by vm.content.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val data = content ?: return
    val channels = remember(data, group, favorites, prefs.sort, prefs.hiddenChannels, prefs.channelOrder, prefs.pinHash, prefs.lockedGroups, unlocked) { vm.channelsOf(group) }
    val favoriteKeys = remember(favorites, data) { favorites[data.playlist.id].orEmpty().toSet() }

    val shadow = Prefs.PanelStyles.isShadow(LocalPanelStyle.current)
    // Seletor branco: cada linha pinta a sua placa branca com o texto escuro (não há destaque a deslizar).
    // O Sombra com seletor branco e o Modo TV Pro: a linha com foco é uma placa branca.
    val white = LocalPanelStyle.current.let { it == Prefs.PanelStyles.SHADOW_WHITE || it == Prefs.PanelStyles.SOLID }
    val startIndex = remember(channels) { channels.indexOfFirst { it.uid == playing.uid }.coerceAtLeast(0) }
    val state = rememberPanelListState(channels) { (startIndex - 3).coerceAtLeast(0) }
    val initialFocus = remember { FocusRequester() }
    // O canal com foco é um estado lido só dentro das linhas: mudar o foco recompõe as duas linhas
    // envolvidas, não a lista toda (o scroll fica fluido).
    var focusedUid by remember { mutableIntStateOf(-1) }
    // O programa de cada linha vem do guia já em memória; volta a ler-se quando chega guia novo e de minuto a minuto.
    val epgVersion by vm.epgVersion.collectAsStateWithLifecycle()
    val minute = rememberNow() / 60_000
    val byUid = remember(channels) { channels.associateBy { it.uid } }
    val indexByUid = remember(channels) { channels.withIndex().associate { (i, ch) -> ch.uid to i } }
    val scope = rememberCoroutineScope()

    // Logos das linhas à volta da vista pedidos antes de aparecerem (mesmo tamanho → cache de memória).
    val context = LocalContext.current
    val logoPx = with(LocalDensity.current) { LIST_LOGO_SIZE.roundToPx() }
    // O logótipo que a linha vai mesmo mostrar: o do guia/país/escolhido, se houver, senão o da lista.
    val logoOverrides = LocalChannelLogos.current
    LaunchedEffect(channels, prefs.showLogos, logoOverrides) {
        if (!prefs.showLogos) return@LaunchedEffect
        val loader = SingletonImageLoader.get(context)
        val requested = HashSet<String>()
        snapshotFlow { state.firstVisibleItemIndex }.distinctUntilChanged().collect { first ->
            val from = (first - 10).coerceAtLeast(0)
            val to = (first + 25).coerceAtMost(channels.lastIndex)
            for (i in from..to) {
                val url = logoOverrides[channels[i].key] ?: channels[i].logo ?: continue
                if (requested.add(url)) loader.enqueue(ImageRequest.Builder(context).data(url).size(logoPx).build())
            }
        }
    }
    LaunchedEffect(channels, prefs.epgInList) {
        if (!prefs.epgInList) return@LaunchedEffect
        // Canais sem guia em memória (ex.: Xtream sem XMLTV): pede-se o EPG curto do que fica com foco; quando
        // chega, o epgVersion muda e a linha mostra-o.
        snapshotFlow { focusedUid }.collectLatest { uid ->
            val ch = byUid[uid] ?: return@collectLatest
            if (vm.cachedEpg(ch).currentTitle() != null) return@collectLatest
            delay(250) // não pedir EPG de cada canal por onde o foco passa a correr
            vm.epgFor(ch)
        }
    }

    // Ao ficar visível, o foco vai para o canal onde estava (se for desta lista), senão o que está a tocar,
    // senão o primeiro; e a lista mostra-o, se ele estiver fora da vista.
    val targetFocus = remember { FocusRequester() }
    var targetUid by remember { mutableIntStateOf(-1) }

    // Com várias listas de favoritos, manter OK (ou Menu) mostra em quais está o canal, a sair da linha dele; o daquele em que se parou já fica pronto.
    val grow = LocalFavoriteGrow.current
    val spots = remember(channels) { HashMap<Int, ChannelSpot>() }
    if (grow != null) LaunchedEffect(grow, spots) {
        snapshotFlow { focusedUid }.collectLatest { uid ->
            delay(NEAR_MS)
            spots[uid]?.let(grow::near)
        }
    }
    fun favorite(ch: Channel) {
        val spot = spots[ch.uid]
        if (grow == null || spot == null) vm.toggleFavorite(ch) else grow.open(spot)
    }

    LaunchedEffect(active, channels) {
        if (!active) return@LaunchedEffect
        if (channels.isEmpty()) {
            focusWithRetry(initialFocus)
            return@LaunchedEffect
        }
        val uid = when {
            focusedUid in byUid -> focusedUid
            playing.uid in byUid -> playing.uid
            else -> channels.first().uid
        }
        targetUid = uid
        val index = channels.indexOfFirst { it.uid == uid }
        if (state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem((index - 3).coerceAtLeast(0))
        focusWithRetry(targetFocus)
    }

    Column(
        Modifier.onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (val code = e.key.nativeKeyCode) {
                AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { onOpenGroups(); true }
                // → abre o EPG do canal com foco (sem canal, fecha o painel como antes).
                AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                    byUid[focusedUid]?.let(onOpenEpg) ?: onClose()
                    true
                }
                // Dá a volta como um relógio: ↑ no primeiro vai para o último, ↓ no último para o primeiro.
                AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                    val index = indexByUid[focusedUid] ?: return@onPreviewKeyEvent false
                    val wrapTo = when {
                        channels.size < 2 -> null
                        code == AndroidKeyEvent.KEYCODE_DPAD_UP && index == 0 -> channels.lastIndex
                        code == AndroidKeyEvent.KEYCODE_DPAD_DOWN && index == channels.lastIndex -> 0
                        else -> null
                    } ?: return@onPreviewKeyEvent false
                    targetUid = channels[wrapTo].uid
                    scope.launch {
                        state.scrollToItem((wrapTo - 3).coerceAtLeast(0))
                        focusWithRetry(targetFocus)
                    }
                    true
                }
                else -> false
            }
        },
    ) {
        PanelHeader(
            title = data.categoryName(group),
            // No estilo Sombra o cabeçalho é só o nome do grupo.
            subtitle = if (shadow) null else LocalStrings.current.channelsCount(channels.size, data.playlist.name),
            hint = LocalStrings.current.groupsHint,
        )
        if (channels.isEmpty()) {
            Text(
                if (group == SpecialCategory.FAVORITES) LocalStrings.current.noFavoritesYet else LocalStrings.current.noChannelsInGroup,
                color = ItvColors.TextDim,
                modifier = Modifier.padding(14.dp),
            )
            GlassRow(onClick = onOpenGroups, title = LocalStrings.current.seeGroups, modifier = Modifier.focusRequester(initialFocus))
            return@Column
        }
        LazyColumn(
            state = state,
            // No Modo TV Pro as linhas são cartões: um pouco de ar entre eles.
            verticalArrangement = Arrangement.spacedBy(if (LocalPanelStyle.current == Prefs.PanelStyles.SOLID) 8.dp else 2.dp),
            contentPadding = PaddingValues(vertical = 4.dp),
            modifier = Modifier.fillsUp(TWO_ROWS).then(if (white) Modifier else Modifier.slidingFocus(state, fill = ShadowFocus.takeIf { shadow }) { focusedUid }),
        ) {
            items(channels, key = { it.uid }) { ch ->
                val isPlaying = ch.uid == playing.uid
                val locked = prefs.isChannelLocked(data.playlist.id, ch.key)
                val programme = if (prefs.epgInList) remember(ch.key, epgVersion, minute) { vm.cachedEpg(ch).current() } else null
                // Todas as linhas com a mesma altura: o programa numa linha (anda para o lado na que tem foco),
                // ou "Sem informação" sem guia. Assim mudar o foco não mexe no layout da lista.
                val subtitle = when {
                    programme != null -> programme.title
                    isPlaying -> LocalStrings.current.watchingNow
                    prefs.epgInList -> LocalStrings.current.noGuideInfo
                    else -> null
                }
                // Barra do programa (o espaço fica reservado sem guia, para as linhas terem todas a mesma altura).
                val progress = programme?.let { e -> ((minute * 60_000 - e.startMs).toFloat() / (e.endMs - e.startMs)).coerceIn(0f, 1f) }
                val source = remember { MutableInteractionSource() }
                // ([held]: na linha mesmo, uma linha corre à volta do logótipo enquanto se mantém OK.)
                fun leading(held: Boolean): (@Composable RowScope.() -> Unit)? = if (!prefs.showNumbers && !prefs.showLogos) null else {
                    {
                        if (prefs.showNumbers) ChannelNumber(ch.num, 32.dp, LocalContentColor.current.copy(alpha = 0.75f))
                        if (prefs.showLogos) ChannelLogo(ch, LIST_LOGO_SIZE, if (held) Modifier.holdRing(source, 8.dp) else Modifier)
                        Spacer(Modifier.width(10.dp))
                    }
                }
                // Modo TV Pro: a qualidade da melhor fonte, como na box ("FHD").
                val trailing: (@Composable RowScope.() -> Unit)? = if (ch.key !in favoriteKeys && !locked && !isPlaying && data.pro == null) null else {
                    {
                        if (ch.key in favoriteKeys) Text("★", color = GoatPalette.Warning)
                        // Canal com PIN: o cadeado diz que vai pedir o PIN antes de abrir.
                        if (locked) Icon(ItvIcons.Lock, null, modifier = Modifier.size(14.dp), tint = LocalContentColor.current.copy(alpha = 0.75f))
                        if (isPlaying) LiveDot()
                        data.pro?.quality(ch.key)?.let { QualityBadge(it) }
                    }
                }
                val spot = if (grow == null) null else remember(ch, spots) { ChannelSpot(ch) }
                if (spot != null) {
                    SideEffect {
                        spot.face = {
                            CompositionLocalProvider(LocalContentColor provides Color.White) { GlassRowInk(ch.name, subtitle, 1, progress, prefs.epgInList, leading(held = false), trailing) }
                        }
                    }
                    DisposableEffect(spot) {
                        spots[ch.uid] = spot
                        onDispose {
                            if (spots[ch.uid] === spot) spots -= ch.uid
                            grow?.leave(spot)
                        }
                    }
                }
                GlassRow(
                    onClick = { onPlay(ch) },
                    onLongClick = { favorite(ch) },
                    interaction = source,
                    selected = isPlaying && !white,
                    mark = RowMark.Tick,
                    // Só contorno no foco: os logótipos (muitos brancos sobre transparente) não precisam de placa.
                    outlineFocus = !white,
                    slidingFocus = !white,
                    growOnFocus = false,
                    title = ch.name,
                    subtitle = subtitle,
                    subtitleLines = 1,
                    progress = progress,
                    reserveProgress = prefs.epgInList,
                    leading = leading(held = true),
                    trailing = trailing,
                    modifier = Modifier
                        .then(if (spot != null) Modifier.onPlaced { spot.at = it } else Modifier)
                        .then(if (ch.uid == targetUid) Modifier.focusRequester(targetFocus) else Modifier)
                        .onFocusChanged { if (it.isFocused) focusedUid = ch.uid }
                        .onPreviewKeyEvent { e ->
                            // Botão Menu = favorito (alternativa a manter OK).
                            val isMenu = e.key.nativeKeyCode == AndroidKeyEvent.KEYCODE_MENU
                            if (isMenu && e.type == KeyEventType.KeyUp) favorite(ch)
                            isMenu
                        },
                )
            }
        }
    }
}

/** Um grupo na lista dos grupos. [open]: tem PIN, mas já se pôs. */
internal class GroupEntry(val id: String, val name: String, val locked: Boolean, val open: Boolean, count: () -> Int) {
    /** Quantos canais tem (só se contam os dos grupos que se veem). */
    val count: Int by lazy(LazyThreadSafetyMode.NONE, count)
}

/** Os grupos pela ordem escolhida e sem os escondidos (Definições → Aspeto → Grupos), com os Favoritos, as listas deles, os recentes e todos. */
@Composable
internal fun rememberGroups(vm: AppViewModel, data: PlaylistContent): List<GroupEntry> {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val s = LocalStrings.current
    val recentCount = remember(data, recents, prefs.hiddenGroups, prefs.hiddenChannels, prefs.lockedGroups, unlocked) { vm.channelsOf(SpecialCategory.RECENT).size }
    val groups = remember(data, s, prefs.groupOrder, prefs.hiddenGroups, prefs.showFavoritesGroup, prefs.showAllGroup, prefs.showRecentGroup, recentCount > 0, prefs.favoriteListsOn, prefs.favoriteLists) {
        listOfNotNull(
            Category(SpecialCategory.FAVORITES, s.favoritesStar).takeIf { prefs.showFavoritesGroup },
        ) + vm.favoriteLists().map { Category(FavoriteLists.groupId(it.id), it.name) } + listOfNotNull(
            Category(SpecialCategory.RECENT, s.recents).takeIf { prefs.showRecentGroup && recentCount > 0 },
            Category(SpecialCategory.ALL, s.all).takeIf { prefs.showAllGroup },
        ) + vm.orderedGroups(includeHidden = false).map { if (it.id == PlaylistContent.OTHERS) it.copy(name = s.others) else it }
    }
    // Os Favoritos, as listas deles e "Todos" contam-se sem os escondidos nem os bloqueados.
    val special = remember(data, prefs.favoriteListsOn, prefs.favoriteLists) {
        setOf(SpecialCategory.FAVORITES, SpecialCategory.RECENT, SpecialCategory.ALL) + vm.favoriteLists().map { FavoriteLists.groupId(it.id) }
    }
    return remember(groups, special, favorites, recents, prefs.hiddenGroups, prefs.hiddenChannels, prefs.lockedGroups, unlocked) {
        groups.map { g ->
            GroupEntry(g.id, g.name, prefs.isLocked(data.playlist.id, g.id), "${data.playlist.id}:${g.id}" in unlocked) {
                if (g.id in special) vm.channelsOf(g.id).size else data.byCategory[g.id]?.count { !prefs.isChannelHidden(data.playlist.id, it.key) } ?: 0
            }
        }
    }
}

@Composable
private fun GroupList(
    selected: String,
    vm: AppViewModel,
    onSelectGroup: (String) -> Unit,
    onFocusGroup: (String) -> Unit,
    onSettings: () -> Unit,
    onRecordings: () -> Unit,
    onSports: () -> Unit,
    onAddPlaylist: () -> Unit,
    playlistMenu: Boolean,
    onPlaylistMenu: (Boolean) -> Unit,
    active: Boolean,
    onSideButton: (String) -> Unit,
) {
    val content by vm.content.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val data = content ?: return
    val s = LocalStrings.current
    val groups = rememberGroups(vm, data)
    val initialFocus = remember { FocusRequester() }
    var focusedGroup by remember { mutableStateOf<String?>(null) }
    // Só depois de o foco parar um instante: a correr pelos grupos não se reconstrói a lista de canais a cada tecla.
    LaunchedEffect(Unit) {
        snapshotFlow { focusedGroup }.collectLatest { id ->
            if (id == null) return@collectLatest
            delay(GROUP_PREVIEW_MS)
            onFocusGroup(id)
        }
    }
    // Estilo Sombra: o foco é o mesmo fundo claro dos canais e o grupo atual não leva fundo (pareceria um segundo foco).
    val soft = LocalPanelStyle.current == Prefs.PanelStyles.SHADOW
    // No estilo Sombra as listas abrem no lugar dos grupos, na mesma coluna (sem caixa por cima).
    val inline = Prefs.PanelStyles.isShadow(LocalPanelStyle.current)
    val selectedIndex = groups.indexOfFirst { it.id == selected }.coerceAtLeast(0)
    val state = rememberPanelListState { (selectedIndex - 3).coerceAtLeast(0) }
    val pillFocus = remember { FocusRequester() }
    // ↑ ↓ andam de grupo em grupo por aqui (como na lista de canais), não pela procura de foco do Compose, que
    // à volta dos botões do cabeçalho às vezes deixava o foco perdido fora da lista.
    val rowFocus = remember(groups.size) { List(groups.size) { FocusRequester() } }
    val scope = rememberCoroutineScope()
    fun focusRow(index: Int) {
        if (runCatching { rowFocus[index].requestFocus() }.getOrDefault(false)) return
        scope.launch {
            state.scrollToItem((index - 3).coerceAtLeast(0))
            focusWithRetry(rowFocus[index])
        }
    }

    // Ao ficar visível: foco no grupo da lista de canais de onde se veio (trazido para a vista se preciso).
    LaunchedEffect(active, selectedIndex) {
        if (!active) return@LaunchedEffect
        if (state.layoutInfo.visibleItemsInfo.none { it.index == selectedIndex }) {
            state.scrollToItem((selectedIndex - 3).coerceAtLeast(0))
        }
        focusWithRetry(initialFocus)
    }
    // Ao fechar o menu de playlists, o foco volta ao botão.
    var menuWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(playlistMenu) {
        if (menuWasOpen && !playlistMenu) focusWithRetry(pillFocus)
        menuWasOpen = playlistMenu
    }

    // ← nos grupos vai para a coluna de botões à esquerda (listas, gravações, definições); → volta ao grupo.
    // Assim o cabeçalho fica só com o título, sem o cortar.
    val recordingsFocus = remember { FocusRequester() }
    // No Modo TV Pro não se escolhe lista: é uma só, feita com todas.
    val pickList = playlists.size > 1 && data.pro == null
    val railFocus = if (pickList) pillFocus else recordingsFocus
    // As opções de uma lista (manter OK no menu): o menu fecha e a ação corre (o aviso diz quando acabou).
    fun reloadList(p: Playlist) {
        onPlaylistMenu(false)
        if (p.id == data.playlist.id) vm.reloadPlaylist() else vm.switchPlaylist(p)
    }
    val refreshGuide = {
        onPlaylistMenu(false)
        vm.refreshEpg()
    }
    var inRail by remember { mutableStateOf(false) }
    Box {
    Row(
        Modifier.onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || playlistMenu) return@onPreviewKeyEvent false
            val code = e.key.nativeKeyCode
            if (inRail) {
                return@onPreviewKeyEvent when (code) {
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (groups.isNotEmpty()) focusRow(groups.indexOfFirst { it.id == focusedGroup }.takeIf { it >= 0 } ?: selectedIndex)
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> true
                    else -> false
                }
            }
            val group = focusedGroup ?: return@onPreviewKeyEvent false
            when (code) {
                // ↑ no primeiro grupo e ↓ no último ficam.
                AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                    val index = groups.indexOfFirst { it.id == group }
                    if (index < 0) return@onPreviewKeyEvent false
                    val to = if (code == AndroidKeyEvent.KEYCODE_DPAD_UP) index - 1 else index + 1
                    if (to in groups.indices) focusRow(to)
                    true
                }
                AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                    onSelectGroup(group)
                    true
                }
                AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                    runCatching { railFocus.requestFocus() }
                    true
                }
                else -> false
            }
        },
    ) {
        // Por cima dos grupos: o nome de um botão lateral com foco aparece ao lado dele, sobre a lista.
        Column(Modifier.zIndex(1f).padding(start = 4.dp, top = 4.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (pickList) {
                GlassIconButton(
                    ItvIcons.SwapPlaylist,
                    contentDescription = s.playlists,
                    onClick = { onPlaylistMenu(true) },
                    enabled = !playlistMenu,
                    modifier = Modifier
                        .focusRequester(pillFocus)
                        .onFocusChanged { if (it.isFocused) inRail = true },
                )
            }
            GlassIconButton(
                ItvIcons.Recordings,
                contentDescription = s.recordings,
                onClick = onRecordings,
                enabled = !playlistMenu,
                modifier = Modifier
                    .focusRequester(recordingsFocus)
                    .onFocusChanged { if (it.isFocused) inRail = true },
            )
            if (SportsHub.ENABLED) GlassIconButton(
                ItvIcons.Sports,
                contentDescription = s.sportsHub,
                onClick = onSports,
                enabled = !playlistMenu,
                modifier = Modifier.onFocusChanged { if (it.isFocused) inRail = true },
            )
            GlassIconButton(
                ItvIcons.Settings,
                contentDescription = s.settings,
                onClick = onSettings,
                enabled = !playlistMenu,
                modifier = Modifier.onFocusChanged { if (it.isFocused) inRail = true },
            )
            // Os botões laterais escolhidos (Definições → Aspeto → Botões laterais), depois de um traço.
            if (prefs.sideButtons.isNotEmpty()) {
                // A qualidade do stream a dar (Automático ou a fixada), para o nome do botão "Qualidade".
                val hls by HlsQualityControl.now.collectAsStateWithLifecycle()
                val quality = hls?.takeIf { it.options.size > 1 }?.let { it.pinnedLabel ?: s.auto }
                Box(Modifier.padding(vertical = 2.dp).width(40.dp).height(1.dp).background(Color.White.copy(alpha = 0.14f)))
                prefs.sideButtons.forEach { action ->
                    SideButton(
                        action = action,
                        label = sideButtonLabel(action, s, playlists, prefs, vm::sideGroupName, quality),
                        enabled = !playlistMenu,
                        onClick = { onSideButton(action) },
                        onFocus = { inRail = true },
                    )
                }
            }
        }
    if (inline && playlistMenu) {
        PlaylistColumn(
            playlists = playlists,
            current = data.playlist.id,
            white = !soft,
            onPick = { p ->
                onPlaylistMenu(false)
                if (p.id != data.playlist.id) vm.switchPlaylist(p)
            },
            onAdd = {
                onPlaylistMenu(false)
                onAddPlaylist()
            },
            onClose = { onPlaylistMenu(false) },
            onReload = { p -> reloadList(p) },
            onRefreshGuide = refreshGuide,
            modifier = Modifier.weight(1f),
        )
    } else {
    // Com o menu das listas aberto por cima, os grupos escondem-se (o texto deles via-se através do vidro).
    Column(Modifier.weight(1f).alpha(if (playlistMenu) 0f else 1f)) {
        PanelHeader(title = s.groups, subtitle = data.playlist.name)
        LazyColumn(
            state = state,
            modifier = Modifier.fillsUp(TWO_ROWS).slidingFocus(state, plate = !soft, fill = ShadowFocus.takeIf { soft }) { focusedGroup?.let { "g:$it" } },
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            itemsIndexed(groups, key = { _, g -> "g:" + g.id }) { index, g ->
                GlassRow(
                    onClick = { onSelectGroup(g.id) },
                    selected = g.id == selected && !soft,
                    mark = RowMark.Tick,
                    enabled = !playlistMenu,
                    slidingFocus = true,
                    title = g.name,
                    trailing = {
                        if (g.locked) Text(if (g.open) "🔓 " else "🔒 ", style = MaterialTheme.typography.labelMedium)
                        Text(g.count.toString(), style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.75f))
                    },
                    modifier = Modifier
                        .then(if (index == selectedIndex) Modifier.focusRequester(initialFocus) else Modifier)
                        .focusRequester(rowFocus[index])
                        .onFocusChanged {
                            if (it.isFocused) {
                                focusedGroup = g.id
                                inRail = false
                            }
                        },
                )
            }
        }
    }
    }
    }
        if (playlistMenu && !inline) {
            PlaylistMenu(
                playlists = playlists,
                current = data.playlist.id,
                onPick = { p ->
                    onPlaylistMenu(false)
                    vm.switchPlaylist(p)
                },
                onClose = { onPlaylistMenu(false) },
                onReload = { p -> reloadList(p) },
                onRefreshGuide = refreshGuide,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 60.dp, top = 4.dp),
            )
        }
    }
}

/**
 * Estilo Sombra: as listas da conta no lugar dos grupos, com o mesmo foco das outras listas ([white] = placa branca).
 * Em baixo, adicionar uma lista (abre as Definições) e a dica do site. ← volta aos botões.
 */
@Composable
private fun PlaylistColumn(
    playlists: List<Playlist>,
    current: String,
    white: Boolean,
    onPick: (Playlist) -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit,
    onReload: (Playlist) -> Unit,
    onRefreshGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val fill = if (white) null else ShadowFocus
    val nav = rememberPlaylistOptions(playlists, current)
    Column(
        modifier
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key.nativeKeyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { if (!nav.back()) onClose(); true }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> true
                    else -> false
                }
            },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val open = nav.optionsFor
        if (open != null) {
            PanelHeader(title = open.name, subtitle = s.playlists)
            PlaylistOptions(nav, open.id == current, focusFill = fill, onReload = { onReload(open) }, onRefreshGuide = onRefreshGuide)
            return@Column
        }
        PanelHeader(title = s.playlists, subtitle = null)
        playlists.forEachIndexed { index, p ->
            GlassRow(
                onClick = { onPick(p) },
                onLongClick = { nav.open(p) },
                title = p.name,
                subtitle = p.type.kind.label,
                subtitleLines = 1,
                growOnFocus = false,
                focusFill = fill,
                trailing = if (p.id == current) { { Text("✓", color = if (LocalContentColor.current == Color.Black) Color.Black else LocalAccent.current.start) } } else null,
                modifier = Modifier
                    .stayAtEnds(first = index == 0, last = false)
                    .focusRequester(nav.rowFocus(p)),
            )
        }
        Spacer(Modifier.height(10.dp))
        GlassRow(onClick = onAdd, title = s.addPlaylist, growOnFocus = false, focusFill = fill, modifier = Modifier.stayAtEnds(first = false, last = true))
        Text(
            s.playlistHoldHint + "\n" + s.playlistsSiteTip,
            style = MaterialTheme.typography.bodySmall,
            color = ItvColors.TextDim,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

/**
 * Manter OK numa lista abre as opções dela no mesmo menu (voltar a buscar os canais e, na lista aberta, o guia).
 * Voltar ou ← regressam às listas, com o foco na lista de onde se veio.
 */
private class PlaylistOptionsNav(private val playlists: List<Playlist>, private val current: String) {
    var optionsFor by mutableStateOf<Playlist?>(null)
        private set
    private var returnTo by mutableStateOf<String?>(null)
    private val rows = mutableMapOf<String, FocusRequester>()
    val first = FocusRequester()

    fun rowFocus(p: Playlist): FocusRequester = rows.getOrPut(p.id) { FocusRequester() }

    /** O foco ao mostrar as listas: a de onde se veio, ou a aberta. */
    fun listFocus(): FocusRequester? = (returnTo ?: current).let { id -> playlists.firstOrNull { it.id == id }?.let(::rowFocus) }

    fun open(p: Playlist) {
        optionsFor = p
    }

    /** true = estava nas opções e voltou às listas. */
    fun back(): Boolean {
        val p = optionsFor ?: return false
        returnTo = p.id
        optionsFor = null
        return true
    }
}

/** O Voltar do player passa primeiro por aqui com o menu de listas aberto (ver PlayerScreen.goBack). */
internal class PlaylistMenuBack {
    /** true = recuou um passo dentro do menu (das opções de uma lista para as listas). */
    var stepBack: (() -> Boolean)? = null
}

internal val LocalPlaylistMenuBack = staticCompositionLocalOf { PlaylistMenuBack() }

@Composable
private fun rememberPlaylistOptions(playlists: List<Playlist>, current: String): PlaylistOptionsNav {
    val nav = remember(playlists, current) { PlaylistOptionsNav(playlists, current) }
    val hook = LocalPlaylistMenuBack.current
    DisposableEffect(hook, nav) {
        hook.stepBack = nav::back
        onDispose { if (hook.stepBack == nav::back) hook.stepBack = null }
    }
    LaunchedEffect(nav, nav.optionsFor) {
        if (nav.optionsFor != null) focusWithRetry(nav.first) else nav.listFocus()?.let { focusWithRetry(it) }
    }
    return nav
}

@Composable
private fun PlaylistOptions(nav: PlaylistOptionsNav, isCurrent: Boolean, focusFill: Color?, onReload: () -> Unit, onRefreshGuide: () -> Unit) {
    val s = LocalStrings.current
    GlassRow(
        onClick = onReload,
        title = s.reloadChannels,
        subtitle = s.reloadChannelsSub,
        subtitleLines = 1,
        growOnFocus = false,
        focusFill = focusFill,
        modifier = Modifier.stayAtEnds(first = true, last = !isCurrent).focusRequester(nav.first),
    )
    // O guia é o da lista aberta: nas outras, escolhê-las já o traz.
    if (isCurrent) {
        GlassRow(
            onClick = onRefreshGuide,
            title = s.refreshEpg,
            subtitle = s.refreshEpgSub,
            subtitleLines = 1,
            growOnFocus = false,
            focusFill = focusFill,
            modifier = Modifier.stayAtEnds(first = false, last = true),
        )
    }
}

/**
 * Menu de playlists ao lado do botão ⇄ da coluna de botões dos grupos (estilo Vidro). O foco não sai dele: ↓ na
 * última e ↑ na primeira ficam (senão ia parar aos grupos por baixo do menu), ← fecha-o e → fica.
 */
@Composable
private fun PlaylistMenu(
    playlists: List<Playlist>,
    current: String,
    onPick: (Playlist) -> Unit,
    onClose: () -> Unit,
    onReload: (Playlist) -> Unit,
    onRefreshGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val nav = rememberPlaylistOptions(playlists, current)
    Column(
        modifier
            .width(240.dp)
            .glass(ItvShapes.Side.Card, notice = true)
            .padding(6.dp)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key.nativeKeyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { if (!nav.back()) onClose(); true }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> true
                    else -> false
                }
            },
    ) {
        val open = nav.optionsFor
        if (open != null) {
            Text(
                open.name,
                style = MaterialTheme.typography.labelMedium,
                color = ItvColors.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 6.dp),
            )
            PlaylistOptions(nav, open.id == current, focusFill = null, onReload = { onReload(open) }, onRefreshGuide = onRefreshGuide)
            return@Column
        }
        playlists.forEachIndexed { index, p ->
            GlassRow(
                onClick = { onPick(p) },
                onLongClick = { nav.open(p) },
                selected = p.id == current,
                title = p.name,
                subtitle = p.type.kind.label,
                trailing = if (p.id == current) { { Text("✓", color = LocalAccent.current.start) } } else null,
                modifier = Modifier
                    .stayAtEnds(first = index == 0, last = index == playlists.lastIndex)
                    .focusRequester(nav.rowFocus(p)),
            )
        }
        Text(
            s.playlistHoldHint,
            style = MaterialTheme.typography.labelSmall,
            color = ItvColors.TextFaint,
            modifier = Modifier.padding(start = 12.dp, top = 6.dp, end = 12.dp, bottom = 4.dp),
        )
    }
}

/** O nome de um botão lateral; os que mudam de valor dizem também o atual ("Nivelar o volume: Noite"). */
internal fun sideButtonLabel(
    action: String,
    s: Strings,
    playlists: List<Playlist>,
    prefs: Prefs,
    groupName: (String, String) -> String?,
    quality: String?,
): String {
    val name = SideActions.label(action, s, playlists, groupName)
    val value = when (action) {
        Prefs.SideButtons.AUDIO_LEVEL -> SideActions.audioLevelName(prefs.audioLevel, s)
        Prefs.SideButtons.DEINTERLACE -> SideActions.deinterlaceName(prefs.deinterlace, s)
        Prefs.SideButtons.NEXT_THEME -> s.panelStyleName(prefs.panelStyle)
        Prefs.SideButtons.HLS_QUALITY -> quality ?: return name
        else -> return name
    }
    return "$name: $value"
}

/** Um botão lateral: o ícone da ação e, com foco, o nome num balão ao lado (sem ocupar lugar na coluna). */
@Composable
private fun SideButton(action: String, label: String, enabled: Boolean, onClick: () -> Unit, onFocus: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(contentAlignment = Alignment.CenterStart) {
        GlassIconButton(
            SideActions.icon(action),
            contentDescription = label,
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            },
        )
        if (focused) {
            Text(
                label,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = ItvColors.Text,
                maxLines = 1,
                modifier = Modifier
                    // Sem largura nem altura na coluna: o balão fica por cima dos grupos, ao lado do botão.
                    .layout { measurable, _ ->
                        val p = measurable.measure(Constraints())
                        layout(0, 0) { p.place(52.dp.roundToPx(), -p.height / 2) }
                    }
                    .background(Color(0xF20D0F13), ItvShapes.Side.Card)
                    .border(1.dp, Color.White.copy(alpha = 0.16f), ItvShapes.Side.Card)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/** ↑ na primeira linha e ↓ na última não levam o foco para fora do menu. */
private fun Modifier.stayAtEnds(first: Boolean, last: Boolean): Modifier =
    if (!first && !last) this else focusProperties {
        if (first) up = FocusRequester.Cancel
        if (last) down = FocusRequester.Cancel
    }

/** Cabeçalho do painel; à direita, uma dica ([hint]) ou uma ação ([action]). */
@Composable
private fun PanelHeader(title: String, subtitle: String?, hint: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 2.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ItvColors.TextDim, maxLines = 1)
        }
        if (hint != null) Text(hint, style = MaterialTheme.typography.labelMedium, color = ItvColors.TextFaint)
        action?.invoke()
    }
}

private const val GROUP_PREVIEW_MS = 400L


/** Ponto "em direto" do canal a ver. */
@Composable
private fun LiveDot() {
    Box(
        Modifier
            .padding(start = 8.dp)
            .width(8.dp)
            .height(8.dp)
            .glass(ItvShapes.Capsule, tint = GoatPalette.Live, fallbackTint = GoatPalette.Live),
    )
}

/** Painel de definições à direita, por cima do vídeo (à esquerda e sem painel no estilo Sombra). */
@Composable
internal fun SettingsSheet(
    vm: AppViewModel,
    player: Player,
    playing: Channel,
    onClose: () -> Unit,
    startAtEpg: Boolean = false,
    startAtConnection: Boolean = false,
    startAtNewPlaylist: Boolean = false,
    onManualTrack: OnManualTrack = { _, _, _ -> },
) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    // À esquerda em todos os temas, com a margem das listas (ver PlayerScreen); no Sombra sem painel, por cima da
    // sombra delas.
    val shadow = Prefs.PanelStyles.isShadow(LocalPanelStyle.current)
    PanelScale(prefs.textScale) {
    ShadowText(shadow) {
    Box(
        Modifier
            .padding(start = 32.dp, top = 27.dp, bottom = 27.dp)
            .width((prefs.panelWidth + 40).dp)
            .fillMaxHeight()
            .then(if (shadow) Modifier else Modifier.glass(ItvShapes.Side.Panel))
            .padding(horizontal = 8.dp, vertical = 12.dp),
    ) {
        SettingsContent(vm, player, playing, onClose, startAtEpgFor = playing.takeIf { startAtEpg }, startAtConnection = startAtConnection, startAtNewPlaylist = startAtNewPlaylist, onManualTrack = onManualTrack)
    }
    }
    }
}

/** A etiqueta da qualidade ("FHD") à direita de um canal do Modo TV Pro; nada se o nome não diz. */
@Composable
private fun QualityBadge(quality: Int) {
    val label = when (quality) {
        ChannelMatch.Quality.SD -> "SD"
        ChannelMatch.Quality.HD -> "HD"
        ChannelMatch.Quality.FHD -> "FHD"
        ChannelMatch.Quality.UHD -> "4K"
        ChannelMatch.Quality.Q8K -> "8K"
        else -> return
    }
    val color = LocalContentColor.current
    Text(
        label,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.6.sp),
        fontWeight = FontWeight.ExtraBold,
        color = color.copy(alpha = 0.8f),
        modifier = Modifier
            .padding(start = 8.dp)
            .border(1.dp, color.copy(alpha = 0.4f), ItvShapes.Side.Small)
            .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}
