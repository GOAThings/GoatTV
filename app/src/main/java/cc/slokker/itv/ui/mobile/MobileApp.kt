package cc.slokker.itv.ui.mobile

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.MainActivity
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.Reminder
import cc.slokker.itv.ui.player.reminderCountdown
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.playback.IdleWatch
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.morph.BarMenus
import cc.slokker.itv.ui.morph.BarSizes
import cc.slokker.itv.ui.morph.ChannelTrouble
import cc.slokker.itv.ui.morph.LocalMorph
import cc.slokker.itv.ui.morph.MorphHost
import cc.slokker.itv.ui.morph.MorphLayer
import cc.slokker.itv.ui.morph.NumbersLayer
import cc.slokker.itv.ui.morph.PinPopup
import cc.slokker.itv.ui.morph.Rehearsal
import cc.slokker.itv.ui.morph.Reserves
import cc.slokker.itv.ui.morph.RoomHome
import cc.slokker.itv.ui.morph.RoomLayer
import cc.slokker.itv.ui.morph.SourcesPopup
import cc.slokker.itv.ui.morph.backstage
import cc.slokker.itv.ui.morph.cover
import cc.slokker.itv.ui.morph.playFrom
import cc.slokker.itv.ui.tablet.ChannelMenu
import cc.slokker.itv.ui.tablet.LocalChannelMenu
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.tablet.LocalTablet
import cc.slokker.itv.ui.tablet.SampleHud
import cc.slokker.itv.ui.tablet.StageState
import cc.slokker.itv.ui.tablet.TabletMain
import cc.slokker.itv.ui.tablet.TabletWindowEffects
import cc.slokker.itv.ui.tablet.rememberTabletLayout
import cc.slokker.itv.ui.theme.ItvColors
import kotlinx.coroutines.delay

/** Chamado depois de abrir um canal a partir de uma lista: no ecrã inicial, passa a mostrar o vídeo. */
internal val LocalOnPlayed = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * O ecrã principal do telemóvel: abre logo a dar o último canal, com a lista por baixo. Num tablet com espaço na janela o
 * desenho é outro (TabletMain), mas o leitor, a página onde se está e tudo o que abre por cima são os mesmos: rodar ou
 * mudar o tamanho da janela não pára o canal.
 */
@Composable
fun MobileMain(vm: AppViewModel) {
    val channel by vm.playing.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val streamFormat by vm.streamFormat.collectAsStateWithLifecycle()
    val extras by vm.extras.collectAsStateWithLifecycle()
    val current = channel ?: return
    val data = content ?: return
    // Ao abrir, o ecrã inicial (recentes e grupos) sem nada a dar, ou já o último canal (ver PhoneNav).
    // (Aberta sozinha pelo Windows, minimizada, a app não abre canal nenhum.)
    val quiet = LocalDesktop.current?.startsQuiet == true
    var nav by rememberSaveable(stateSaver = PhoneNavSaver) { mutableStateOf(PhoneNav.start(if (quiet) Prefs.PhoneStartup.HOME else prefs.phoneStartup)) }
    // Tablets: com espaço na janela, o menu fica ao lado das páginas.
    val tablet = LocalTablet.current
    val activity = LocalContext.current as? Activity
    val main = activity as? MainActivity
    val pip = main?.inPip == true
    val wide = rememberTabletLayout(pip)
    if (nav.wide != wide) nav = nav.resized(wide)
    // Outra lista: os grupos, os canais e o PIN pedido eram da anterior (os ids repetem-se de lista para lista).
    var shownPlaylist by remember { mutableStateOf(data.playlist.id) }
    if (shownPlaylist != data.playlist.id) {
        shownPlaylist = data.playlist.id
        nav = nav.playlistChanged()
    }
    val tab = nav.tab
    var homePinFor by remember(data.playlist.id) { mutableStateOf<String?>(null) }
    // O que fazer com o PIN certo, se não for abrir o grupo no início (nos tablets, também se abre na lista ao lado do vídeo).
    var homePinThen by remember(data.playlist.id) { mutableStateOf<(() -> Unit)?>(null) }
    var addingPlaylist by remember { mutableStateOf(false) }
    // A dar: em grande no separador TV, ou em pequeno por cima das páginas (no início, no guia...).
    val video = nav.video
    val big = nav.big
    // Ninguém a ver (definição idle_stop): o canal fecha-se (e liberta a ligação) até se pedir "Ver outra vez".
    val idlePhase by vm.idlePhase.collectAsStateWithLifecycle()
    val playback = rememberMobilePlayback(vm, current, data, prefs, streamFormat, active = video && idlePhase != IdleWatch.STOPPED)
    // Mudar de canal em pausa ou atrás do direto pergunta primeiro (ver AppViewModel.guarded).
    DisposableEffect(playback) {
        vm.liveShifted = { playback.core.timeshift?.worthAsking == true }
        onDispose { vm.liveShifted = { false } }
    }
    // O telemóvel enche o ecrã ao rodar; num tablet é um botão, seja qual for o desenho.
    val landscape = nav.fullscreen(pip, rotated = if (tablet) nav.expanded else LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE)
    val mini = nav.mini(landscape)
    // (Num computador é só um botão: não há sair da app sem querer.)
    val pipAction = if ((prefs.pipEnabled || LocalDesktop.current != null) && main?.pipSupported == true) main::enterPip else null
    // Nas Definições (do telemóvel) o canal está fechado: não há nada para levar para a janela pequena.
    // Uma rádio não vai para a janela pequena: continua só com o som (e a notificação de media).
    val pipOnLeave = prefs.pipEnabled && video && !playback.radio
    DisposableEffect(main, pipOnLeave) {
        main?.setPipOnLeave(pipOnLeave)
        onDispose { main?.setPipOnLeave(false) }
    }
    // Trocar de lista nas Definições abre outro canal: volta à TV para o ver.
    var shownKey by remember { mutableStateOf(current.key) }
    if (shownKey != current.key) {
        shownKey = current.key
        nav = nav.channelChanged()
    }
    var epgFor by remember(data.playlist.id) { mutableStateOf<Channel?>(null) }
    // Parou-se o canal para gravar um programa que já deu: quanto falta vê-se no lugar dele, e não por trás do guia de onde se pediu.
    val airedHold by vm.airedHold.collectAsStateWithLifecycle()
    LaunchedEffect(airedHold) { if (airedHold != null) epgFor = null }
    var epgPick by remember(data.playlist.id) { mutableStateOf<Pair<Channel, Boolean>?>(null) }
    // O que se abre à parte: o teletexto, e os canais de reserva.
    var options by remember { mutableStateOf<PlayerOption?>(null) }
    val showingOptions = options != null
    // No telemóvel: quantas vezes se pediu para ir ao canal a dar na lista.
    var jump by remember { mutableIntStateOf(0) }

    val view = LocalView.current
    var hapticKey by remember { mutableStateOf(current.key) }
    LaunchedEffect(current.key) {
        if (hapticKey != current.key) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        hapticKey = current.key
    }
    // Temporizador: no último minuto conta-se ([sleepLeft], em segundos); ao acabar, para e fecha a app.
    val sleepAt by vm.sleepAt.collectAsStateWithLifecycle()
    val sleepLeft = remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(sleepAt) {
        sleepLeft.value = null
        val at = sleepAt ?: return@LaunchedEffect
        while (true) {
            val left = at - System.currentTimeMillis()
            if (left <= 0) {
                playback.player.stop()
                vm.setSleepTimer(null, announce = false)
                activity?.finish()
                break
            }
            if (left <= 60_000) sleepLeft.value = ((left + 999) / 1000).toInt()
            delay(if (left <= 61_000) 1_000 else minOf(left - 60_000, 30_000))
        }
    }

    // Um jogo aberto no Sports Hub não arrancou: passa ao canal seguinte do jogo (país e língua primeiro).
    LaunchedEffect(playback.failure != null) {
        if (playback.failure == null) return@LaunchedEffect
        vm.sportsFallback(current)?.let { vm.play(it, it.categoryId) }
    }

    FullscreenBars(landscape)
    DisposableEffect(Unit) { onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }
    // Entrar no ecrã inteiro e sair dele: o telemóvel roda; o tablet só muda o tamanho do vídeo (roda-o quem o segura).
    val fill: (Boolean) -> Unit = { on ->
        if (tablet) {
            nav = nav.expand(on)
        } else {
            activity?.requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
    }
    // O guia do canal está por baixo do vídeo: em ecrã inteiro, volta-se ao alto para o ver.
    val guideOfCurrent = {
        if (landscape) fill(false)
        epgFor = playback.guided(current)
    }
    val back = nav.back(optionsOpen = showingOptions, fullscreen = landscape, epgOpen = epgFor != null)
    BackHandler(back != null) {
        when (back) {
            PhoneBack.CLOSE_OPTIONS -> options = null
            PhoneBack.LEAVE_FULLSCREEN -> fill(false)
            PhoneBack.CLOSE_EPG -> epgFor = null
            null -> Unit
            else -> nav = nav.after(back)
        }
    }
    // Quem abre um canal (listas, guia, procura, catch-up) sai do ecrã inicial. Se ele pede o PIN, só depois de o dizer: até lá, por trás do teclado, não
    // volta a dar o último que se viu.
    var afterPin by remember { mutableStateOf(false) }
    // (Aberto de fora do ecrã dele, a lista por baixo da imagem começa do princípio, no grupo onde se escolheu.)
    var opened by remember { mutableIntStateOf(0) }
    val played: () -> Unit = {
        if (vm.channelPin.value == null) {
            if (!nav.big) opened++
            nav = nav.played()
        } else {
            afterPin = true
        }
    }
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    // Com um canal em grande, por trás dele está a página para onde se volta ao puxá-lo para baixo: como estava, escrita e sem se ver.
    val under = if (big) nav.minimize() else nav
    val openGroup = remember(under.homeGroup, content, prefs, unlocked) { under.homeGroup?.takeUnless(vm::isGroupLocked) }
    // (A app abriu já com um canal em grande: essa página espera que ele comece.)
    val rested by produceState(!big) {
        delay(RESTED_MS)
        value = true
    }
    val openedFromOutside by vm.openedFromOutside.collectAsStateWithLifecycle()
    LaunchedEffect(openedFromOutside) {
        if (openedFromOutside) { played(); vm.openedFromOutsideHandled() }
    }

    // O que se pode fazer quando o canal não abre (di-lo a ilha, por cima da imagem dele).
    val trouble = remember { ChannelTrouble() }
    val reserves = PlayerOption.BACKUP in shownOptions(vm, playback)
    SideEffect {
        trouble.onBackup = if (reserves) ({ options = PlayerOption.BACKUP }) else null
        // (Num tablet, ver TabletMain.) Ao alto os canais estão por baixo da imagem.
        if (!nav.wide) trouble.onOthers = if (landscape) ({ fill(false); jump++ }) else null
    }
    // Os menus que saem dos botões desenham-se por cima de tudo (ver MorphLayer, no fim).
    val morph = remember { MorphHost() }
    // Os números do canal e o teste dele são no canto da imagem.
    val choose: (PlayerOption) -> Unit = { option ->
        when (option) {
            PlayerOption.INFO -> morph.numbers.show()
            PlayerOption.TEST -> morph.numbers.show(test = true)
            else -> options = option
        }
    }
    // A dar na TV: o telemóvel para o canal (larga a ligação ao fornecedor) e volta ao ecrã inicial.
    val sentToTv = {
        if (landscape) fill(false)
        nav = nav.sentToTv()
    }
    // Num telemóvel: as legendas e a imagem, por baixo dela ao alto e ao lado deitado; e o menu de um canal.
    val room = remember { RoomHome() }
    // (O canto onde o canal em pequeno ficou da última vez; da primeira, em baixo, do lado contrário ao botão do menu.)
    val context = LocalContext.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val corners = remember { context.getSharedPreferences(MINI_STORE, Context.MODE_PRIVATE) }
    val pull = remember {
        PhonePull().apply {
            start(corners.getBoolean(MINI_LEFT, rtl), corners.getBoolean(MINI_TOP, false)) { left, top -> corners.edit().putBoolean(MINI_LEFT, left).putBoolean(MINI_TOP, top).apply() }
        }
    }
    val glassMenu = remember { PhoneMenuState().apply { go(tab, jump = true) } }
    val glass = rememberMenuGlass()
    val hud = remember { StageState() }
    val strip = if (landscape) 0.dp else LocalDesktop.current?.caption ?: 0.dp
    val lower = with(LocalDensity.current) { strip.toPx() }
    val stage by remember(pull, lower) { derivedStateOf { pull.places?.takeUnless { it.full }?.big?.translate(0f, lower) } }
    val island = LocalIsland.current
    SideEffect {
        pull.leave = { fill(false) }
        // Com um popup aberto, o PIN (ou o que for que espere uma resposta), o guia do canal ou outra página por cima, o dedo na imagem não a puxa.
        pull.zaps = {
            !pip && options == null && epgFor == null && epgPick == null && !addingPlaylist && !hud.held && morph.current == null && room.current == null && !morph.numbers.open &&
                island?.big?.let { it.card?.modal == true || it.panel?.shade != null } != true
        }
        pull.free = { pull.zaps() && island?.big?.let { it.card?.buttons?.isNotEmpty() == true || it.panel?.keys != null } != true }
    }
    // O que se estava a escrever na procura acaba quando o canal se abre: a página dela continua lá, por trás.
    val focus = LocalFocusManager.current
    LaunchedEffect(big) { if (big && !nav.wide && under.tab == PhoneTab.Search) focus.clearFocus() }
    // Outra página, também dentro do mesmo separador: o menu volta todo.
    LaunchedEffect(tab, under.home, under.homeGroup, under.recordings, under.sports, big) { glassMenu.go(tab) }
    val secondFree by rememberUpdatedState(big && extras.isEmpty())
    val desktop = LocalDesktop.current
    val menu = remember(morph, desktop) {
        ChannelMenu(
            vm, morph, canAdd = { secondFree && it.key != vm.playing.value?.key && vm.content.value?.playlist?.let { p -> vm.secondAllowed(p, null) } == true },
            onAdd = { channel, group -> vm.content.value?.let { vm.openExtra(it, channel, group, null) } }, onEpg = { epgFor = it },
            more = desktop?.let { d -> { ch -> d.channelItems(vm, ch) { logo -> epgPick = ch to logo } } }, phone = true,
        )
    }
    CompositionLocalProvider(LocalOnPlayed provides played, LocalMorph provides morph, LocalChannelMenu provides menu) {
        if (nav.wide) {
            TabletMain(
                vm, data, current, playback, nav, go = { nav = it(nav) }, pip = pip, onPip = pipAction,
                epgFor = epgFor, onEpg = { epgFor = it }, epgPick = epgPick, onEpgPick = { epgPick = it },
                onOption = choose, onSent = sentToTv,
                onLockedGroup = { id, then -> homePinFor = id; homePinThen = then }, onAddPlaylist = { addingPlaylist = true }, trouble = trouble,
            )
            return@CompositionLocalProvider
        }
        // (Num computador, com a janela pequena de mais para o desenho dos tablets: a faixa de cima é dos botões dela.)
        PhoneStage(
            pull, glassMenu, glass, video, big, landscape, two = extras.isNotEmpty(), tallest = (LocalConfiguration.current.screenHeightDp * TALLEST_PICTURE).dp,
            arrived = { small -> if (small) nav = nav.minimize() else if (nav.video) nav = nav.openPlayer() },
            Modifier.fillMaxSize().backstage().drawBehind { cover(if (landscape) Color.Black else ItvColors.Background) }.padding(top = strip),
            behind = {
                if (!big || rested) CompositionLocalProvider(LocalBarSpace provides endRoom(video && !pull.top), LocalPhoneMenu provides glassMenu) {
                    Box(Modifier.fillMaxSize()) { when (under.tab) {
                        PhoneTab.Tv -> when {
                            // (O canal em grande foi fechado noutro separador.)
                            !under.home -> Column(Modifier.fillMaxSize()) {
                                PlayerCorners { PhoneNow(vm, playback.shown.channel) { epgFor = playback.shown.channel } }
                                ChannelsTab(vm, playback.shown.channel, jump = jump) { epgFor = it }
                            }
                            under.sports -> SportsPage(vm, onBack = { nav = nav.closeSports() }, onPlayed = { played() })
                            under.recordings -> RecordingsPage(vm, onBack = { nav = nav.closeRecordings() }) { info ->
                                vm.playRecording(info)
                                played()
                            }
                            // (Um grupo que voltou a ficar bloqueado não fica aberto.)
                            openGroup != null -> openGroup.let { id ->
                                Column(Modifier.fillMaxSize()) {
                                    PageHeader(vm.guideGroups().firstOrNull { it.id == id }?.name?.ifBlank { null } ?: data.categoryName(id), "TV") { nav = nav.closeGroup() }
                                    ChannelList(vm, vm.channelsOf(id), id, playback.shown.channel) { epgFor = it }
                                }
                            }
                            // Outra lista começa do princípio: o que se guardou é pelo uid do canal, que se repete em todas.
                            else -> key(data.playlist.id) {
                                MobileHome(
                                    vm, data, current,
                                    onPlay = { ch ->
                                        vm.play(ch, if (ch.key == current.key) vm.selectedCategory.value else vm.groupFor(ch))
                                        played()
                                    },
                                    onGroup = { nav = nav.openGroup(it) },
                                    onLockedGroup = { homePinFor = it; homePinThen = null },
                                    onSearch = { nav = nav.tabTapped(PhoneTab.Search) },
                                    onRecordings = { nav = nav.openRecordings() },
                                    onSports = { nav = nav.openSports() },
                                    onFavorites = { nav = nav.tabTapped(PhoneTab.Favorites) },
                                    onAddPlaylist = { addingPlaylist = true },
                                )
                            }
                        }
                        PhoneTab.Guide -> ChannelsTab(vm, playback.shown.channel, guide = true) { epgFor = it }
                        PhoneTab.Favorites -> PhoneFavorites(vm, playback.shown.channel) { epgFor = it }
                        PhoneTab.Search -> PhoneSearch(vm, playback.shown.channel, onEpg = { epgFor = it }) { id -> nav = nav.groupFromSearch(id) }
                        PhoneTab.Menu -> MobileMenu(vm)
                    } }
                }
            },
            page = {
                if (video) Column(Modifier.fillMaxSize().pointerInput(Unit) { }) {
                    PlayerCorners { PhoneNow(vm, playback.shown.channel) { epgFor = playback.shown.channel } }
                    CompositionLocalProvider(LocalBarSpace provides endRoom(false)) { key(opened) { ChannelsTab(vm, playback.shown.channel, jump = jump) { epgFor = it } } }
                }
            },
            picture = {
                if (video) PlayerCorners {
                    VideoArea(
                        vm, current, playback, hud, pull, mini, landscape, pip, onPip = pipAction, onBack = { nav = nav.after(PhoneBack.HOME) }, onMinimize = { nav = nav.minimize() },
                        onGuide = guideOfCurrent, onChannels = { jump++ }, onOption = choose, onFullscreen = { fill(!landscape) }, room = room,
                        keepExtras = { nav.wide }, failing = trouble.failing, onSent = sentToTv,
                    )
                }
            },
            buttons = { if (video) MiniControls(vm, playback, onOpen = { nav = nav.openPlayer() }, onClose = { nav = nav.closePlayer() }) },
            // Tocar em "TV" já na TV volta ao início.
            tabs = { PhoneMenuBar(glassMenu, glass, tab) { nav = nav.tabTapped(it) } },
            over = {
                if (epgFor != null || epgPick != null) Box(Modifier.fillMaxSize()) {
                    epgFor?.let { channel ->
                        EpgSheet(vm, channel, onPick = { logo -> epgPick = channel to logo }) { epgFor = null }
                    }
                    epgPick?.let { (channel, logo) ->
                        EpgPickPage(vm, channel, logo) {
                            epgPick = null
                            epgFor = null
                        }
                    }
                }
            },
        )
    }
    if (tablet) TabletWindowEffects(vm, nav)
    if (!pip) {
        // (Ao alto, o preto da imagem desce por cima da página, até ao fundo.)
        if (!nav.wide && big && !landscape) RoomLayer(room, under = stage)
        Rehearsal { bar, seen -> if (tablet) SampleHud(bar, seen) else BarMenus(bar, BarSizes(), Modifier.fillMaxWidth().height(48.dp)) }
        val desktop = LocalDesktop.current
        NumbersLayer(vm, morph.numbers, playback.player, stays = tablet && prefs.netGraph, more = { desktop?.numberButtons(vm, playback).orEmpty() }) { morph.current != null }
        MorphLayer(morph)
    }
    if (!pip) Reserves(open = options == PlayerOption.BACKUP, morph, trouble) { waits ->
        SourcesPopup(vm, current, onTry = { vm.playFrom(playback.core, current, it) }, onAddPlaylist = { addingPlaylist = true }, waits) { options = null }
    }
    // (Em ecrã inteiro, por cima de tudo.)
    if (options == PlayerOption.TELETEXT && !pip) cc.slokker.itv.ui.player.PhoneTeletext(playback.player) { options = null }
    if (addingPlaylist) PlaylistFormPage(vm) { addingPlaylist = false }
    homePinFor?.let { id ->
        PinPopup(data.categoryName(id), null, onClose = { homePinFor = null }, rejected = vm::pinRejected) { pin ->
            vm.unlockGroup(id, pin).also {
                if (it) {
                    homePinThen?.invoke() ?: run { nav = nav.openGroup(id) }
                    homePinFor = null
                }
            }
        }
    }
    // Um canal com PIN pedido em qualquer sítio (lista, guia, lembrete): o PIN e depois abre.
    val channelPin by vm.channelPin.collectAsStateWithLifecycle()
    channelPin?.let { request ->
        val close = {
            afterPin = false
            vm.cancelChannelPin()
        }
        PinPopup(request.channel.name, request.channel, onClose = close, rejected = vm::pinRejected) { pin ->
            vm.unlockChannel(pin).also { right ->
                if (right && afterPin) {
                    afterPin = false
                    played()
                }
            }
        }
    }
    var reminder by remember { mutableStateOf<Reminder?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            if (reminder == null) reminder = vm.dueReminder(System.currentTimeMillis())
            delay(15_000)
        }
    }
    // Com a definição, o lembrete muda sozinho de canal ao fim de uns segundos (o X fica neste).
    val reminderSwitchIn = reminderCountdown(reminder, prefs.reminderSwitch) { r ->
        vm.consumeReminder(r, watch = true)
        reminder = null
        played()
    }
    val recordingSchedule by vm.recordingSchedule.collectAsStateWithLifecycle()
    val activeRecordings by vm.activeRecordings.collectAsStateWithLifecycle()
    // Android 13+: a notificação da gravação (com "Parar") e a dos lembretes só aparecem com autorização; pede-se uma vez.
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val wantsNotifications = activeRecordings.isNotEmpty() || recordingSchedule.recordings.isNotEmpty() || reminders.isNotEmpty()
    LaunchedEffect(wantsNotifications) {
        if (wantsNotifications && activity != null) askNotificationsOnce(activity)
    }

    // Já tratado de fora (aberto pela notificação): o cartão sai.
    if (reminder != null && reminder !in reminders) reminder = null
    MobileNotices(
        vm, current, playback, watching = if (nav.wide) nav.page == TabletPage.Watch else big || landscape, several = extras.isNotEmpty(), trouble, sleepLeft, reminder, reminderSwitchIn,
        onReminder = { r, watch ->
            vm.consumeReminder(r, watch)
            reminder = null
            if (watch) played()
        },
        onSwitched = played,
        // (Num telemóvel deitado o leitor é o ecrã todo: não há para onde minimizar.)
        onMinimize = { nav = nav.minimize() }.takeIf { nav.wide || !landscape },
    )
}

/** Pede a autorização das notificações (Android 13+) uma só vez: sem ela a gravação continua, só não se vê a notificação. */
private fun askNotificationsOnce(activity: Activity) {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
    val permission = android.Manifest.permission.POST_NOTIFICATIONS
    if (androidx.core.content.ContextCompat.checkSelfPermission(activity, permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
    val store = activity.getSharedPreferences("recordings", android.content.Context.MODE_PRIVATE)
    if (store.getBoolean("asked_notifications", false)) return
    store.edit().putBoolean("asked_notifications", true).apply()
    androidx.core.app.ActivityCompat.requestPermissions(activity, arrayOf(permission), 1)
}

/** Em paisagem o vídeo ocupa o ecrã todo: escondem-se as barras do sistema. */
@Composable
private fun FullscreenBars(fullscreen: Boolean) {
    val view = LocalView.current
    DisposableEffect(fullscreen) {
        val window = (view.context as? Activity)?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val bars = WindowInsetsControllerCompat(window, view)
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (fullscreen) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }
}

/** O que as listas deixam livre no fim: o lugar do menu, e do canal em pequeno se está em baixo ([window]). O teclado tapa-os: aí chega uma folga. */
@Composable
private fun endRoom(window: Boolean): Dp {
    val keys = WindowInsets.ime
    val density = LocalDensity.current
    val typing by remember(keys, density) { derivedStateOf { keys.getBottom(density) > 0 } }
    return if (typing) 12.dp else menuRoom(window)
}

/** Onde se guarda o canto do canal em pequeno. */
private const val MINI_STORE = "phone"
private const val MINI_LEFT = "mini_left"
private const val MINI_TOP = "mini_top"

/** Quanto da altura da janela a imagem pode ter, com a lista por baixo. (Numa larga e baixa, num computador com os menus muito grandes, conta.) */
private const val TALLEST_PICTURE = 0.62f

private const val RESTED_MS = 2_500L


/** Guarda o [PhoneNav] ao rodar e quando a app vai para trás. */
private val PhoneNavSaver = listSaver<PhoneNav, Any?>({ it.toList() }, { PhoneNav.fromList(it) })

/** O espaço por baixo das listas: o menu e, quando está em baixo, o canal em pequeno (ver [endRoom]). O dos tablets é o do mini-leitor deles. */
internal val LocalBarSpace = compositionLocalOf { 92.dp }
