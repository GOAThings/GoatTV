package cc.slokker.itv.ui.mobile

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.compose.ui.layout.layout
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.MainActivity
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.Reminder
import cc.slokker.itv.ui.player.behindLabel
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.player.reminderCountdown
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.playback.IdleWatch
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.player.IdleOverlays
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.tablet.LocalTablet
import cc.slokker.itv.ui.tablet.TabletMain
import cc.slokker.itv.ui.tablet.TabletWindowEffects
import cc.slokker.itv.ui.tablet.rememberTabletLayout
import cc.slokker.itv.ui.tablet.tabletColumn
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.common.formatTime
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
    // As listas (a pílula do início) e o formulário de uma nova.
    var choosingPlaylist by remember { mutableStateOf(false) }
    var addingPlaylist by remember { mutableStateOf(false) }
    // A dar: em grande no separador TV, ou no mini-leitor por cima dos separadores (no início, no guia...).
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
    var epgPick by remember(data.playlist.id) { mutableStateOf<Pair<Channel, Boolean>?>(null) }
    // Áudio, legendas ou temporizador, cada um no seu botão; e de que canal, se não for o principal (tablets).
    var options by remember { mutableStateOf<PlayerOption?>(null) }
    var optionsOf by remember { mutableStateOf<ChannelPlayback?>(null) }
    val showingOptions = options != null
    // No telemóvel: a folha do "Mais" do leitor, a escolha do segundo canal, e quantas vezes se pediu para ir ao canal a dar na lista.
    var moreOpen by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var jump by remember { mutableIntStateOf(0) }

    val view = LocalView.current
    var hapticKey by remember { mutableStateOf(current.key) }
    LaunchedEffect(current.key) {
        if (hapticKey != current.key) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        hapticKey = current.key
    }
    // Temporizador: aviso no último minuto; ao acabar, para e fecha a app.
    val sleepAt by vm.sleepAt.collectAsStateWithLifecycle()
    val onDesktop = LocalDesktop.current != null
    val strings = LocalStrings.current
    LaunchedEffect(sleepAt) {
        val at = sleepAt ?: return@LaunchedEffect
        var warned = false
        while (true) {
            val left = at - System.currentTimeMillis()
            if (left <= 0) {
                playback.player.stop()
                vm.setSleepTimer(null, announce = false)
                activity?.finish()
                break
            }
            if (left <= 60_000 && !warned) {
                warned = true
                // (Num computador é um cartão, com "continuar a ver": ver DesktopLayer.)
                if (!onDesktop) vm.showToast(strings.sleepSoon(((left + 999) / 1000).toInt()))
            }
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
        epgFor = current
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
    // Quem abre um canal (listas, guia, procura, catch-up) sai do ecrã inicial.
    val played: () -> Unit = { nav = nav.played() }
    val openedFromOutside by vm.openedFromOutside.collectAsStateWithLifecycle()
    LaunchedEffect(openedFromOutside) {
        if (openedFromOutside) { played(); vm.openedFromOutsideHandled() }
    }

    CompositionLocalProvider(LocalOnPlayed provides played, LocalBarSpace provides if (mini) BAR_SPACE + MINI_SPACE else BAR_SPACE) {
        if (nav.wide) {
            TabletMain(
                vm, data, current, playback, nav, go = { nav = it(nav) }, pip = pip, onPip = pipAction,
                epgFor = epgFor, onEpg = { epgFor = it }, epgPick = epgPick, onEpgPick = { epgPick = it },
                onOption = { option, heard -> options = option; optionsOf = heard },
                onLockedGroup = { id, then -> homePinFor = id; homePinThen = then }, onAddPlaylist = { addingPlaylist = true },
            )
            return@CompositionLocalProvider
        }
        // (Num computador, com a janela pequena de mais para o desenho dos tablets: a faixa de cima é dos botões dela.)
        val strip = if (landscape) 0.dp else LocalDesktop.current?.caption ?: 0.dp
        Column(Modifier.fillMaxSize().background(ItvColors.Background).padding(top = strip)) {
            if (!big && !landscape) {
                Spacer(Modifier.statusBarsPadding())
            } else {
                Box(
                    // Com o segundo canal, ao alto, os dois 16:9 um por cima do outro (como no iPhone). Numa janela larga e baixa (num
                    // computador, com os menus muito grandes) a imagem deixa sempre lugar à lista.
                    if (landscape) {
                        Modifier.fillMaxSize()
                    } else {
                        val window = LocalConfiguration.current
                        val shape = if (extras.isEmpty()) 16f / 9f else 8f / 9f
                        val tallest = window.screenHeightDp * TALLEST_PICTURE
                        Modifier.fillMaxWidth().statusBarsPadding().then(if (window.screenWidthDp / shape > tallest) Modifier.height(tallest.dp) else Modifier.aspectRatio(shape))
                    },
                ) {
                    PlayerCorners {
                        VideoArea(
                            vm, current, playback, landscape, pip, onPip = pipAction, onBack = { nav = nav.after(PhoneBack.HOME) }, onGuide = guideOfCurrent, onChannels = { jump++ },
                            onOption = { options = it; optionsOf = null },
                            onFullscreen = { fill(!landscape) },
                            more = moreOpen, onMore = { moreOpen = true }, picking = picking, onPicking = { picking = it },
                            keepExtras = { nav.wide },
                        )
                    }
                }
            }
            if (!landscape) {
                Box(Modifier.weight(1f).fillMaxWidth().imePadding()) {
                    when (tab) {
                        PhoneTab.Tv -> when {
                            !nav.home -> Column(Modifier.fillMaxSize()) {
                                PlayerCorners { PhoneNow(vm, current) { epgFor = current } }
                                ChannelsTab(vm, current, jump = jump) { epgFor = it }
                            }
                            nav.sports -> SportsPage(vm, onBack = { nav = nav.closeSports() }, onPlayed = { played() })
                            nav.recordings -> RecordingsPage(vm, onBack = { nav = nav.closeRecordings() }) { info ->
                                vm.playRecording(info)
                                played()
                            }
                            nav.homeGroup != null -> nav.homeGroup?.let { id ->
                                Column(Modifier.fillMaxSize()) {
                                    PageHeader(vm.guideGroups().firstOrNull { it.id == id }?.name?.ifBlank { null } ?: data.categoryName(id), "TV") { nav = nav.closeGroup() }
                                    ChannelList(vm, vm.channelsOf(id), id, current) { epgFor = it }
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
                                    onPlaylists = { choosingPlaylist = true },
                                )
                            }
                        }
                        PhoneTab.Guide -> ChannelsTab(vm, current, guide = true) { epgFor = it }
                        PhoneTab.Favorites -> PhoneFavorites(vm, current) { epgFor = it }
                        PhoneTab.Search -> PhoneSearch(vm, current, onEpg = { epgFor = it }) { id -> nav = nav.groupFromSearch(id) }
                        PhoneTab.Menu -> MobileMenu(vm)
                    }
                    // A barra fica colada ao fundo do ecrã, por cima da lista (com o mini-leitor por cima dela, se há um
                    // canal a dar fora do ecrã do canal). Tocar em "TV" já na TV volta ao início.
                    Column(Modifier.align(Alignment.BottomCenter)) {
                        if (mini) {
                            MiniPlayer(
                                vm, current, playback,
                                onOpen = { nav = nav.openPlayer() },
                                onClose = { nav = nav.closePlayer() },
                                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                            )
                        }
                        BottomBar(tab) { nav = nav.tabTapped(it) }
                    }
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
            }
        }
    }
    if (tablet) TabletWindowEffects(vm, nav)
    // A dar na TV: o telemóvel para o canal (larga a ligação ao fornecedor) e volta ao ecrã inicial.
    val sentToTv = {
        if (landscape) fill(false)
        nav = nav.sentToTv()
    }
    if (moreOpen && !pip && !nav.wide) {
        PlayerCorners {
            PhoneMoreSheet(
                vm, current, playback, second = extras.isNotEmpty(), onGuide = guideOfCurrent, onSecond = { picking = true }, onPip = pipAction,
                onOption = { options = it; optionsOf = null }, onClose = { moreOpen = false },
            )
        }
    }
    options?.let {
        if (pip) return@let
        // O teletexto em ecrã inteiro, por cima de tudo (o resto das opções numa folha).
        if (it == PlayerOption.TELETEXT) cc.slokker.itv.ui.player.PhoneTeletext(playback.player) { options = null }
        else PlayerCorners { PlayerOptionsSheet(vm, playback, it, onSent = sentToTv, heard = optionsOf ?: playback.core) { options = null } }
    }
    if (choosingPlaylist) PlaylistSheet(vm, data, onAdd = { choosingPlaylist = false; addingPlaylist = true }) { choosingPlaylist = false }
    if (addingPlaylist) PlaylistFormPage(vm) { addingPlaylist = false }
    homePinFor?.let { id ->
        PinDialog(LocalStrings.current.enterPin, onClose = { homePinFor = null }, rejected = vm::pinRejected) { pin ->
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
        PinDialog(if (request.removeLock) LocalStrings.current.enterPin else LocalStrings.current.groupLocked(request.channel.name), onClose = vm::cancelChannelPin, rejected = vm::pinRejected) { pin -> vm.unlockChannel(pin) }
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
    // Gravações: mudar de canal com uma a decorrer (pergunta-se), e uma marcada noutro canal quase a começar.
    val switchPrompt by vm.switchPrompt.collectAsStateWithLifecycle()
    val recordingPrompt by vm.recordingPrompt.collectAsStateWithLifecycle()
    val recordingSchedule by vm.recordingSchedule.collectAsStateWithLifecycle()
    val activeRecordings by vm.activeRecordings.collectAsStateWithLifecycle()
    // Android 13+: a notificação da gravação (com "Parar") e a dos lembretes só aparecem com autorização; pede-se uma vez.
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val wantsNotifications = activeRecordings.isNotEmpty() || recordingSchedule.recordings.isNotEmpty() || reminders.isNotEmpty()
    LaunchedEffect(wantsNotifications) {
        if (wantsNotifications && activity != null) askNotificationsOnce(activity)
    }
    if (!pip) switchPrompt?.takeIf { it.live }?.let {
        PhonePromptCard(
            overline = behindLabel(playback.timeshift.behindMs), title = strings.behindSwitchTitle, text = strings.behindSwitchText,
            primary = strings.behindSwitchGo, secondary = strings.behindSwitchStay,
            onPrimary = { vm.answerSwitch(stop = true); played() }, onSecondary = { vm.answerSwitch(stop = false) },
        )
    }
    if (!pip) switchPrompt?.takeIf { !it.live }?.let { p ->
        PhonePromptCard(
            overline = strings.recBadge, title = strings.recordingSwitchTitle(p.title), text = strings.recordingSwitchText,
            primary = strings.recordingStopAndSwitch, secondary = strings.recordingKeep,
            onPrimary = { vm.answerSwitch(stop = true); played() }, onSecondary = { vm.answerSwitch(stop = false) },
        )
    }
    if (!pip && switchPrompt == null) recordingPrompt?.let { r ->
        PhonePromptCard(
            overline = strings.recordingSoon(r.channelName), title = r.title, text = formatTime(r.startMs),
            primary = strings.recordingSwitchTo(r.channelName), secondary = strings.recordingSkip,
            onPrimary = { vm.answerRecordingPrompt(r.id, switch = true); played() }, onSecondary = { vm.answerRecordingPrompt(r.id, switch = false) },
        )
    }
    if (!pip) IdleOverlays(vm) { playback.core.onStart() }
    // Já tratado de fora (aberto pela notificação): o cartão sai.
    if (reminder != null && reminder !in reminders) reminder = null
    if (!pip) reminder?.let { r ->
        Box(Modifier.fillMaxSize().statusBarsPadding().padding(12.dp)) {
            Row(Modifier.tabletColumn(520.dp).fillMaxWidth().clip(PhoneShapes.Card).background(PhoneColors.Reminder).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.title, color = ItvColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(reminderSwitchIn?.let { "${r.channelName} · ${strings.recordingSwitchingIn(it)}" } ?: r.channelName, color = ItvColors.TextDim, fontSize = 13.sp)
                }
                ControlButton(ItvIcons.Play) { vm.consumeReminder(r, watch = true); reminder = null; played() }
                ControlButton(ItvIcons.Close) { vm.consumeReminder(r, watch = false); reminder = null }
            }
        }
    }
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

@Composable
private fun BottomBar(tab: PhoneTab, modifier: Modifier = Modifier, onTab: (PhoneTab) -> Unit) {
    val s = LocalStrings.current
    Column(modifier.fillMaxWidth().background(PhoneColors.TabBar).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(ItvColors.Ink.copy(alpha = 0.1f)))
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp)) {
            BarItem("TV", ItvIcons.Guide, tab == PhoneTab.Tv) { onTab(PhoneTab.Tv) }
            BarItem(s.tabGuide, ItvIcons.Calendar, tab == PhoneTab.Guide) { onTab(PhoneTab.Guide) }
            BarItem(s.favorites, ItvIcons.Star, tab == PhoneTab.Favorites) { onTab(PhoneTab.Favorites) }
            BarItem(s.search, ItvIcons.Search, tab == PhoneTab.Search) { onTab(PhoneTab.Search) }
            BarItem(s.settings, ItvIcons.Settings, tab == PhoneTab.Menu) { onTab(PhoneTab.Menu) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BarItem(label: String, icon: ImageVector, on: Boolean, onClick: () -> Unit) {
    val tint = if (on) LocalAccent.current.start else ItvColors.TextFaint
    Column(
        Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, color = tint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Quanto da altura da janela a imagem pode ter, com a lista por baixo. */
private const val TALLEST_PICTURE = 0.62f

private val BAR_SPACE = 92.dp
private val MINI_SPACE = 70.dp

/** Guarda o [PhoneNav] ao rodar e quando a app vai para trás. */
private val PhoneNavSaver = listSaver<PhoneNav, Any?>({ it.toList() }, { PhoneNav.fromList(it) })

/** O espaço por baixo das listas: a barra dos separadores e, quando há, o mini-leitor. */
internal val LocalBarSpace = compositionLocalOf { BAR_SPACE }
