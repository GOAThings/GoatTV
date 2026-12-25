package cc.slokker.itv.ui.tablet

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.mobile.EpgPickPage
import cc.slokker.itv.ui.mobile.EpgSheet
import cc.slokker.itv.ui.mobile.LocalBarSpace
import cc.slokker.itv.ui.mobile.LocalOnPlayed
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneBack
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PhoneNav
import cc.slokker.itv.ui.mobile.PhoneSearch
import cc.slokker.itv.ui.mobile.PhoneShapes
import cc.slokker.itv.ui.mobile.PlayerCorners
import cc.slokker.itv.ui.mobile.PlayerOption
import cc.slokker.itv.ui.mobile.RecordingsPage
import cc.slokker.itv.ui.mobile.SportsPage
import cc.slokker.itv.ui.mobile.TabletPage
import cc.slokker.itv.ui.mobile.pauseOrResume
import cc.slokker.itv.ui.morph.ChannelTrouble
import cc.slokker.itv.ui.morph.CornerPull
import cc.slokker.itv.ui.morph.LocalMorph
import cc.slokker.itv.ui.morph.MorphHost
import cc.slokker.itv.ui.player.engine.rememberChannelAspect
import cc.slokker.itv.ui.player.setAudible
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.theme.ItvColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** O menu à vista em cada página: só os ícones, ou inteiro. */
private enum class SideMenu { Icons, Full }

/**
 * A GoatTV nos tablets e nos computadores: o menu com os grupos à esquerda, o canal com a lista ao lado, o guia em grelha e até
 * quatro canais ao mesmo tempo. O vídeo ([TabletStage]) é sempre a mesma vista, por cima das páginas: grande com a lista ao
 * lado, no ecrã todo ou no mini-leitor. O estado é o do telemóvel (ver MobileMain): [nav] diz a página, e [go] muda-a. Numa
 * janela estreita fica o desenho do telemóvel.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TabletMain(
    vm: AppViewModel, data: PlaylistContent, current: Channel, playback: MobilePlayback, nav: PhoneNav, go: ((PhoneNav) -> PhoneNav) -> Unit,
    pip: Boolean, onPip: (() -> Unit)?, epgFor: Channel?, onEpg: (Channel?) -> Unit, epgPick: Pair<Channel, Boolean>?, onEpgPick: (Pair<Channel, Boolean>?) -> Unit,
    /** Uma opção do leitor, e o canal de que é (null: o principal). */
    onOption: (PlayerOption) -> Unit, onSent: () -> Unit,
    onLockedGroup: (id: String, then: () -> Unit) -> Unit, onAddPlaylist: () -> Unit, trouble: ChannelTrouble,
) {
    val context = LocalContext.current
    val played = LocalOnPlayed.current
    val scope = rememberCoroutineScope()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val streamFormat by vm.streamFormat.collectAsStateWithLifecycle()
    val extras by vm.extras.collectAsStateWithLifecycle()
    val players = rememberExtraPlayers(vm, extras, prefs, streamFormat)
    val store = remember { context.getSharedPreferences(STORE, Context.MODE_PRIVATE) }
    var corner by remember { mutableStateOf(MiniCorner(store.getBoolean(MINI_START, false), store.getBoolean(MINI_TOP, false))) }
    var big by remember { mutableStateOf(store.getBoolean(MULTI_BIG, false)) }
    // O canal extra que se ouve (o leitor dele); null = o principal. A lista ao lado muda o canal que se ouve.
    var focus by remember { mutableStateOf<Int?>(null) }
    val heard = extras.firstOrNull { it.engine == focus }
    if (focus != null && heard == null) focus = null
    var menuOpen by remember { mutableStateOf(false) }
    // O programa aberto em baixo no guia: o mini-leitor sobe, para não o tapar.
    var guideBar by remember { mutableStateOf(false) }
    // Num computador, a procura está na faixa de cima da janela (ver Desktop).
    val desktop = LocalDesktop.current
    var searching by remember(data.playlist.id) { mutableStateOf("") }
    val state = remember(nav.video) { StageState() }
    LaunchedEffect(state, state.pulling) { state.settlePages() }
    val kept = rememberSaveableStateHolder()
    val page = nav.page
    val watching = page == TabletPage.Watch

    AudibleChannel(playback, players, focus, extras.size)
    // Nada a dar (fechou-se, ou foi para uma TV), ou na janela pequena do sistema (só cabe um): os outros canais fecham-se. E
    // ao sair da app, largam as ligações.
    LaunchedEffect(nav.video, pip) { if (!nav.video || pip) vm.closeExtras() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.closeExtras() }
    KeepPictures(vm, playback, data, current, nav.video, watching)

    desktop?.onSearch = { if (watching) go { it.open(TabletPage.Search) } }
    val open: (TabletPage) -> Unit = { next ->
        menuOpen = false
        if (next != TabletPage.Search) searching = ""
        if (next == TabletPage.Watch && !nav.video) {
            // Sem nenhum a dar, abre-se o último (se tiver PIN, primeiro pede-o).
            vm.play(current, vm.selectedCategory.value)
            played()
        } else {
            go { it.open(next) }
        }
    }
    val add: (Channel, String) -> Unit = { channel, group ->
        vm.openExtra(data, channel, group)
        go { it.played() }
    }
    val closeTile: (Int?) -> Unit = { engine ->
        if (engine != null) {
            vm.closeExtra(extras.indexOfFirst { it.engine == engine })
        } else {
            // Fechar o principal: o primeiro extra da mesma lista fica no lugar dele.
            heirOf(vm, extras)?.let { heir ->
                vm.closeExtra(extras.indexOf(heir))
                vm.play(heir.channel, vm.groupFor(heir.channel))
            }
        }
    }
    // "Inverter ↑/↓" (Definições → Canais) vale para o dedo e para o teclado, como no iPad.
    val zap: (Int) -> Unit = { delta ->
        val step = if (prefs.reverseZap) -delta else delta
        if (heard != null) vm.zapExtra(extras.indexOf(heard), step) else vm.zap(step)
    }
    val setBig: () -> Unit = {
        big = !big
        store.edit().putBoolean(MULTI_BIG, big).apply()
    }
    val canAdd: (Channel) -> Boolean = { nav.video && extras.size < PlaybackState.MAX_EXTRAS && it.key != current.key }
    val guideOf by rememberUpdatedState(onEpgPick)
    val mayAdd by rememberUpdatedState(canAdd)
    val adds by rememberUpdatedState(add)
    val guide by rememberUpdatedState(onEpg)
    val morph = LocalMorph.current
    // (Sempre o mesmo: está à espera do clique, e com outro perdia-se o que já está escrito.)
    val menu = remember(desktop, morph) {
        ChannelMenu(vm, morph ?: MorphHost(), { mayAdd(it) }, { channel, group -> adds(channel, group) }, { guide(it) }, desktop?.let { d -> { ch -> d.channelItems(vm, ch) { logo -> guideOf(ch to logo) } } })
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(TabletColors.Page)) {
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val density = LocalDensity.current
        val bars = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        val space = space()
        val whole = with(density) {
            val left = bars.getLeft(this, LayoutDirection.Ltr).toDp().value
            val right = bars.getRight(this, LayoutDirection.Ltr).toDp().value
            TabletFrame(space.width.value, space.height.value, FrameInsets(if (rtl) right else left, bars.getTop(this).toDp().value + (desktop?.bar ?: 0f), if (rtl) left else right, bars.getBottom(this).toDp().value))
        }
        // O menu à vista: inteiro quando há espaço, só os ícones ao alto, com o canal em grande e, sem largura de sobra, no guia
        // (a grelha precisa dela). O ícone de cima abre-o por cima da página.
        fun framed(page: TabletPage): PageFrame {
            val side = when {
                page == TabletPage.Watch -> SideMenu.Icons
                whole.roomForMenu && (page != TabletPage.Guide || whole.width >= MENU_AND_GUIDE) -> SideMenu.Full
                else -> SideMenu.Icons
            }
            val width = whole.insets.start + if (side == SideMenu.Icons) TabletFrame.RAIL else TabletFrame.MENU
            if (page != TabletPage.Watch) return PageFrame(side, width, whole)
            // (Num computador a imagem começa mesmo no cimo da janela.)
            return PageFrame(side, width, whole.copy(docked = width - whole.insets.start, insets = if (desktop == null) whole.insets else whole.insets.copy(top = 0f)))
        }
        val here = framed(page)
        val frame = here.frame
        val sideWidth = here.sideWidth
        // A página de onde se abriu o canal: vê-se por trás dele enquanto o dedo o puxa para baixo, e é nela que fica.
        val under = if (watching) nav.minimize().page else page
        val below = if (watching) framed(under) else here
        // Ao voltar do canal está-se onde se estava; de uma página para outra começa-se do cimo.
        val last = remember { arrayOf(under) }
        LaunchedEffect(under) {
            if (last[0] != under) kept.removeState(last[0].toString())
            last[0] = under
        }
        val lift = if (guideBar && page == TabletPage.Guide) GUIDE_BAR_HEIGHT.value else 0f
        val mini = frame.mini(corner, sideWidth, lift)
        // O espaço que as páginas deixam no fim, para o mini-leitor não tapar as últimas linhas.
        val room = if (nav.video && (watching || !corner.top)) mini.height + 24f else 0f
        // Na janela pequena do sistema só se vê o vídeo.
        if (!pip) {
            // Uma só, ou as duas enquanto se puxa o canal para baixo (ver StageState.two): cada uma no seu lugar, para a de trás não recomeçar ao largá-lo.
            for (watch in listOf(false, true)) {
                if (!(if (watch) watching || state.left else !watching || state.two)) continue
                val shown = if (watch) TabletPage.Watch else under
                val its = if (watch) (if (watching) here else framed(shown)) else below
                key(watch) {
                    Row(Modifier.fillMaxSize().graphicsLayer { alpha = if (!state.two) 1f else if (watch) CornerPull.page(state.turned) else CornerPull.behind(state.turned) }) {
                        key(data.playlist.id) {
                            kept.SaveableStateProvider(watch) {
                                TabletSide(
                                    vm, data, shown, compact = its.side == SideMenu.Icons, its.frame, onOpen = open, onLockedGroup = { id -> onLockedGroup(id) { open(TabletPage.Group(id)) } },
                                    onAddPlaylist = onAddPlaylist, onExpand = { menuOpen = true }, Modifier.width(its.sideWidth.dp),
                                )
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            // Outra lista começa do princípio: o que as páginas guardam é pelo uid do canal, que se repete em todas.
                            key(data.playlist.id) {
                                if (watch) {
                                    val actions = WatchActions(
                                        heard, extras.size, big, onBig = setBig, onClose = closeTile,
                                        onOption = onOption, onSent = onSent, onEpg = onEpg, onPip = onPip,
                                    )
                                    TabletWatch(vm, data, current, playback, its.frame, actions) { modifier ->
                                        TabletChannels(vm, data, current, playing = heard?.channel?.key ?: playback.shown.channel.key, its.frame.insets.bottom.dp, menu, onLockedGroup, modifier) { channel, group ->
                                            if (heard != null) vm.openExtra(data, channel, group, extras.indexOf(heard)) else vm.play(channel, group)
                                        }
                                    }
                                } else {
                                    kept.SaveableStateProvider(shown.toString()) {
                                        PageArea(vm, data, current, playback.shown.channel, if (watching) nav.minimize() else nav, its.frame, room, open, onEpg, menu, searching) { guideBar = it }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // (Com o canal em grande a imagem chega ao cimo: aí a procura é um ícone do menu.)
            if (!watching) desktop?.Search(
                searching,
                onText = {
                    if (page != TabletPage.Search) open(TabletPage.Search)
                    searching = it
                },
                onLeave = { if (page == TabletPage.Search) go { it.after(PhoneBack.TV_TAB) }; searching = "" },
                Modifier.padding(start = sideWidth.dp).fillMaxWidth().height(desktop.bar.dp),
            )
        }
        if (nav.video) {
            val place = when {
                pip -> StagePlace.Pip
                !watching -> StagePlace.Mini
                nav.expanded -> StagePlace.Full
                else -> StagePlace.Page
            }
            val rect = when (place) {
                StagePlace.Page -> frame.video
                StagePlace.Mini -> mini
                else -> frame.full
            }
            val actions = StageActions(
                onExpand = { go { it.expand(!it.expanded) } }, onBig = setBig,
                onPip = onPip, onGuide = { onEpg(playback.guided(current)) }, onOption = onOption, onSent = onSent, onHear = { focus = it },
                onCloseTile = closeTile, onZap = zap, onOpen = { go { it.openPlayer() } },
                onStop = {
                    scope.launch {
                        // Primeiro a imagem: sem o vídeo já não há de onde a tirar.
                        LastPictures.keep(context, vm, playback)
                        go { it.closePlayer() }
                    }
                },
                onDropped = { at ->
                    val x = at.x / density.density
                    corner = frame.corner(if (rtl) frame.width - x else x, at.y / density.density, sideWidth)
                    store.edit().putBoolean(MINI_START, corner.start).putBoolean(MINI_TOP, corner.top).apply()
                },
                onPulled = { at, speed ->
                    if (nav.expanded) {
                        go { it.expand(false) }
                    } else {
                        // Fica em baixo, do lado para onde o dedo a levou.
                        val menu = below.sideWidth * density.density
                        val end = space.width.value * density.density
                        val left = if (rtl) CornerPull.left(at.x, speed.x, 0f, end - menu) else CornerPull.left(at.x, speed.x, menu, end)
                        corner = MiniCorner(start = left != rtl)
                        store.edit().putBoolean(MINI_START, corner.start).putBoolean(MINI_TOP, false).apply()
                        go { it.minimize() }
                    }
                },
            )
            val aspect = rememberChannelAspect(vm, data.playlist.id, current.key, prefs.aspect)
            // Com o canal em grande, a ilha dos avisos fica por cima da imagem dele, e não do meio da janela.
            val island = LocalIsland.current
            val picture = if (watching && !nav.expanded) frame.placed(frame.video, rtl).center * density.density else null
            SideEffect {
                island?.middle = picture?.x
                island?.deep = picture?.y
                // O canal não abre: em ecrã inteiro os outros estão na fila por baixo dos botões; senão, já se veem ao lado.
                trouble.onOthers = if (!nav.expanded) null else ({
                    state.stripOpen = true
                    state.show()
                })
                trouble.busy = nav.expanded && state.stripOpen && state.controls
            }
            DisposableEffect(island) {
                onDispose {
                    island?.middle = null
                    island?.deep = null
                }
            }
            PlayerCorners { TabletStage(vm, current, playback, extras, players, focus, big, place, frame.placed(rect, rtl), frame, rtl, aspect, state, actions, trouble.failing, away = frame.placed(if (nav.expanded) frame.video else below.frame.mini(MiniCorner(corner.start), below.sideWidth, 0f), rtl)) }
            if (watching && !pip) {
                TabletKeys(full = nav.expanded) { key ->
                    when (key) {
                        TabletKey.PAUSE -> playback.pauseOrResume(vm.catchup.value)
                        TabletKey.FULL -> go { it.expand(!it.expanded) }
                        TabletKey.LEAVE_FULL -> go { it.expand(false) }
                        TabletKey.PREVIOUS -> zap(-1)
                        TabletKey.NEXT -> zap(1)
                    }
                    // ("Informação ao mudar" desligada: no computador, muda-se de canal sem os botões aparecerem.)
                    if (desktop == null || prefs.infoSeconds > 0 || key != TabletKey.PREVIOUS && key != TabletKey.NEXT) state.show()
                }
            }
        }
        if (pip) return@BoxWithConstraints
        key(data.playlist.id) {
            SlidingMenu(menuOpen, onClose = { menuOpen = false }) {
                TabletSide(
                    vm, data, page, compact = false, frame, onOpen = open, onLockedGroup = { id -> menuOpen = false; onLockedGroup(id) { open(TabletPage.Group(id)) } },
                    onAddPlaylist = { menuOpen = false; onAddPlaylist() }, onExpand = {}, Modifier.width((TabletFrame.MENU + 24f + frame.insets.start).dp).background(TabletColors.Panel),
                )
            }
        }
        epgFor?.let { channel ->
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { EpgSheet(vm, channel, onPick = { logo -> onEpgPick(channel to logo) }) { onEpg(null) } }
                // A folha acaba acima da barra do sistema (ou do teclado, a mudar o nome do canal).
                Spacer(Modifier.fillMaxWidth().background(PhoneColors.Scrim).windowInsetsBottomHeight(bars.union(WindowInsets.ime)))
            }
        }
        epgPick?.let { (channel, logo) ->
            CenterCard(onClose = { onEpgPick(null) }) {
                EpgPickPage(vm, channel, logo) {
                    onEpgPick(null)
                    onEpg(null)
                }
            }
        }

        desktop?.Layer(vm, playback, watching && nav.video, onAddPlaylist)
    }
}

/** O menu que se vê ao lado de uma página, e a janela com ele. */
private class PageFrame(val side: SideMenu, val sideWidth: Float, val frame: TabletFrame)

/** As páginas ao lado do menu, menos o canal em grande. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PageArea(
    vm: AppViewModel, data: PlaylistContent, current: Channel, said: Channel, nav: PhoneNav, frame: TabletFrame, room: Float,
    open: (TabletPage) -> Unit, onEpg: (Channel) -> Unit, menu: ChannelMenu, searching: String, onGuideBar: (Boolean) -> Unit,
) {
    val desktop = LocalDesktop.current
    val played = LocalOnPlayed.current
    val top = Modifier.fillMaxSize().padding(top = frame.insets.top.dp, end = frame.insets.end.dp)
    val bottom = (room + frame.insets.bottom).dp
    val bars = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    // Dentro destas as margens do sistema já estão contadas (as do lado do menu são dele), e o teclado não tapa nada.
    val framed = Modifier.fillMaxSize().padding(top = (desktop?.bar ?: 0f).dp).windowInsetsPadding(bars.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)).consumeWindowInsets(bars).imePadding()
    // As páginas do telemóvel: a lista delas acaba acima do mini-leitor.
    CompositionLocalProvider(LocalBarSpace provides bottom + 16.dp, LocalChannelMenu provides menu) {
        when (val page = nav.page) {
            TabletPage.Watch -> {}
            // (A imagem do último canal vai até ao cimo da janela.)
            TabletPage.Home -> Box(Modifier.fillMaxSize().padding(end = frame.insets.end.dp)) { TabletHome(vm, data, current, nav.video, frame.insets.top.dp, bottom, open, menu) }
            is TabletPage.Group -> key(page.id) { Box(top) { TabletGroup(vm, data, page.id, said, nav.video, bottom, menu) } }
            TabletPage.Guide -> {
                // Ao sair do guia, a barra dele já não tapa nada.
                DisposableEffect(Unit) { onDispose { onGuideBar(false) } }
                Box(framed) { TabletGuide(vm, said, narrow = frame.width < 900f, bottomSpace = room.dp, onBar = onGuideBar, onEpg = onEpg) }
            }
            TabletPage.Favorites -> Box(top) { TabletGroup(vm, data, SpecialCategory.FAVORITES, said, nav.video, bottom, menu) }
            TabletPage.Recordings -> Box(top.padding(start = 10.dp, end = 10.dp, top = 14.dp)) {
                RecordingsPage(vm, onBack = { open(TabletPage.Home) }, page = true) { info ->
                    vm.playRecording(info)
                    played()
                }
            }
            TabletPage.Search -> Box(top.padding(start = 10.dp, end = 10.dp, top = 14.dp).imePadding()) { PhoneSearch(vm, said, onEpg = onEpg, typed = searching.takeIf { desktop != null }) { open(TabletPage.Group(it)) } }
            TabletPage.Sports -> Box(top.padding(start = 10.dp, end = 10.dp, top = 14.dp)) { SportsPage(vm, onBack = { open(TabletPage.Home) }, onPlayed = played) }
            TabletPage.Settings -> Box(framed) { TabletSettings(vm, bottomSpace = room.dp) }
        }
    }
}

/** O menu por cima da página, a entrar do lado dele; tocar fora fecha-o. */
@Composable
private fun SlidingMenu(open: Boolean, onClose: () -> Unit, content: @Composable () -> Unit) {
    val side = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1 else -1
    BackHandler(open, onClose)
    if (open) CoversWindow()
    AnimatedVisibility(open, enter = fadeIn(tween(220)), exit = fadeOut(tween(220))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose))
    }
    AnimatedVisibility(open, enter = slideInHorizontally(tween(280)) { it * side }, exit = slideOutHorizontally(tween(240)) { it * side }) { content() }
}

/** Uma página do telemóvel num cartão ao centro, por cima de tudo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CenterCard(onClose: () -> Unit, content: @Composable () -> Unit) {
    CoversWindow()
    Box(
        Modifier.fillMaxSize().background(PhoneColors.Scrim).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility).imePadding().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.widthIn(max = 620.dp).fillMaxWidth().heightIn(max = 760.dp).fillMaxHeight().clip(PhoneShapes.Card).background(ItvColors.Background).pointerInput(Unit) { detectTapGestures { } },
        ) { content() }
    }
}

/** Só um canal tem som: o que se ouve ([focus], o leitor de um extra; null = o principal). */
@Composable
private fun AudibleChannel(playback: MobilePlayback, players: List<ExtraPlayer>, focus: Int?, extras: Int) {
    val main = playback.player
    LaunchedEffect(main, players.map { it.core?.player }, focus, extras) {
        setAudible(main, focus == null)
        players.forEach { p -> p.core?.player?.let { setAudible(it, p.engine == focus) } }
    }
    // A janela passou a estreita com o som noutro canal: o principal volta a tê-lo.
    DisposableEffect(playback) { onDispose { playback.core.player?.let { setAudible(it, true) } } }
}

/** A imagem do cartão "Continuar": uns segundos depois de o canal abrir, de vez em quando, ao sair dele e ao sair da app. */
@Composable
private fun KeepPictures(vm: AppViewModel, playback: MobilePlayback, data: PlaylistContent, current: Channel, playing: Boolean, watching: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val on by rememberUpdatedState(playing)
    LaunchedEffect(playing, playback, data.playlist.id, current.key) {
        if (!playing) return@LaunchedEffect
        delay(FIRST_PICTURE_MS)
        while (true) {
            LastPictures.keep(context, vm, playback)
            delay(NEXT_PICTURE_MS)
        }
    }
    LaunchedEffect(watching) { if (playing && !watching) LastPictures.keep(context, vm, playback) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { if (on) scope.launch { LastPictures.keep(context, vm, playback) } }
}

/**
 * Num tablet, em qualquer dos desenhos (ver MobileMain): o do telemóvel só tem lugar para dois canais, por isso ao estreitar a
 * janela os outros fecham-se. Ao sair do leitor fecham-se todos.
 */
@Composable
internal fun TabletWindowEffects(vm: AppViewModel, nav: PhoneNav) {
    LaunchedEffect(nav.wide) {
        if (nav.wide) return@LaunchedEffect
        val kept = if (nav.big) 1 else 0
        while (vm.extras.value.size > kept) vm.closeExtra(vm.extras.value.lastIndex)
    }
    DisposableEffect(vm) { onDispose { vm.closeExtras() } }
}

/** A largura da janela a partir da qual o menu inteiro cabe também ao lado do guia. */
private const val MENU_AND_GUIDE = 1_240f

private const val STORE = "tablet"
private const val MINI_START = "mini_start"
private const val MINI_TOP = "mini_top"
private const val MULTI_BIG = "multi_big"
private const val FIRST_PICTURE_MS = 8_000L
private const val NEXT_PICTURE_MS = 90_000L
