@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player

import cc.slokker.itv.ui.morph.NumbersLayer
import cc.slokker.itv.ui.morph.numbersHere
import cc.slokker.itv.ui.morph.LocalRootKeys
import cc.slokker.itv.ui.morph.Reserves
import cc.slokker.itv.ui.morph.SourcesPopup
import cc.slokker.itv.ui.morph.playFrom
import cc.slokker.itv.ui.morph.PinPopup
import cc.slokker.itv.ui.morph.ChannelTrouble
import cc.slokker.itv.ui.morph.LocalMorph
import cc.slokker.itv.ui.morph.MakeRoom
import cc.slokker.itv.ui.morph.MorphLayer
import cc.slokker.itv.ui.morph.RoomFit
import cc.slokker.itv.ui.morph.RoomLayer
import cc.slokker.itv.ui.morph.RoomMenu
import cc.slokker.itv.ui.morph.subtitlesPage
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import cc.slokker.itv.ui.lists.ListSwitches
import cc.slokker.itv.BuildConfig
import cc.slokker.itv.ui.lists.BesideFace
import cc.slokker.itv.ui.lists.NewList
import cc.slokker.itv.ui.lists.listFace
import cc.slokker.itv.ui.lists.ListActions
import cc.slokker.itv.ui.lists.ListStyles
import cc.slokker.itv.ui.AppNotice
import cc.slokker.itv.ui.NoticeMark
import cc.slokker.itv.ui.island.LocalIsland
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import cc.slokker.itv.ui.theme.radius
import cc.slokker.itv.ui.theme.ItvShapes
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.key
import cc.slokker.itv.playback.HudButton
import cc.slokker.itv.playback.HudState
import cc.slokker.itv.playback.IdleWatch
import cc.slokker.itv.ui.state.PlaybackState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.media3.common.Tracks
import androidx.media3.common.C
import cc.slokker.itv.ui.i18n.I18n
import cc.slokker.itv.ui.player.goatcore.HlsQualityControl
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.ui.i18n.LocalStrings
import android.app.Activity
import android.os.SystemClock
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import android.util.Log
import cc.slokker.itv.data.SportsHub
import cc.slokker.itv.data.Reminder
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.theme.LocalPanelStyle
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.CrashNotice
import cc.slokker.itv.ui.glass.GlassBackdrop
import cc.slokker.itv.ui.glass.RealGlass
import cc.slokker.itv.ui.glass.LocalGlassBackdrop
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import androidx.compose.runtime.withFrameMillis
import androidx.compose.animation.core.tween
import cc.slokker.itv.ui.UpdateState
import androidx.compose.runtime.mutableFloatStateOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import cc.slokker.itv.ui.player.engine.FREEZE_HEIGHT
import cc.slokker.itv.ui.player.engine.FREEZE_WIDTH
import cc.slokker.itv.ui.player.engine.aspectOrNull
import cc.slokker.itv.ui.player.engine.resizeModeFor
import cc.slokker.itv.ui.player.engine.PLAYER_LOGS
import cc.slokker.itv.ui.player.engine.ZapTrace
import cc.slokker.itv.ui.player.engine.videoFormat
import cc.slokker.itv.ui.player.engine.status
import cc.slokker.itv.ui.player.engine.rememberChannelAspect
import cc.slokker.itv.ui.player.engine.rememberChannelPlayback
import cc.slokker.itv.ui.player.engine.PlaybackRequest
import cc.slokker.itv.ui.player.engine.PlaybackPolicy
import cc.slokker.itv.ui.player.engine.AppPlaybackHost
import cc.slokker.itv.ui.common.LocalChannelLogos
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.data.at

/** Painel lateral: fechado, canais do grupo, ou grupos (no mesmo sítio). */
internal enum class Panel { None, Channels, Groups }

/**
 * Ecrã principal: o vídeo em ecrã inteiro com painéis de vidro por cima.
 *  - ←: canais do grupo, encostados à esquerda; ← outra vez: grupos no mesmo painel.
 *  - ↑/↓, CH+/CH−: mudar de canal; OK: informação do programa; Menu: favorito.
 *  - Guia, Pesquisa, Legendas, Áudio e Definições abrem o seu painel; Stop sai do catch-up; números: canal.
 *  - Voltar: fecha um nível; com tudo fechado, duas vezes para sair.
 */
@Composable
fun PlayerScreen(vm: AppViewModel) {
    val channel by vm.playing.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val streamFormat by vm.streamFormat.collectAsStateWithLifecycle()
    val selectedGroup by vm.selectedCategory.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val sleepAt by vm.sleepAt.collectAsStateWithLifecycle()
    val idlePhase by vm.idlePhase.collectAsStateWithLifecycle()
    val current = channel ?: return
    val data = content ?: return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestVm by rememberUpdatedState(vm)
    val latestPrefs by rememberUpdatedState(prefs)
    val latestData by rememberUpdatedState(data)
    var videoView by remember { mutableStateOf<VideoView?>(null) }
    // A reprodução (tentativas, voltar a ligar, pausa do direto, ligação): a mesma do telemóvel e do segundo canal. O player recria-se
    // quando mudam as definições dele.
    val host = remember { AppPlaybackHost(vm, { latestPrefs }, { latestData }) }
    // Gravações: a que decorre (o cartão "REC"), a pergunta antes de largar a ligação dela, o aviso de uma marcada e
    // o canal cuja ligação é de uma gravação (o player abre-o pelo anel dela).
    val activeRecordings by vm.activeRecordings.collectAsStateWithLifecycle()
    val switchPrompt by vm.switchPrompt.collectAsStateWithLifecycle()
    val recordingPrompt by vm.recordingPrompt.collectAsStateWithLifecycle()
    val recordingRing by vm.recordingRing.collectAsStateWithLifecycle()
    val recordingSchedule by vm.recordingSchedule.collectAsStateWithLifecycle()
    val ringRecording = recordingRing?.let { it.playlistId == data.playlist.id && it.channelKey == current.key } == true
    val playback = rememberChannelPlayback(PlaybackPolicy.TV, host, prefs, net = vm.net) {
        if (latestPrefs.freezeFrame) videoView?.capture(FREEZE_WIDTH, FREEZE_HEIGHT)?.asImageBitmap() else null
    }
    val player = checkNotNull(playback.player)
    val frameRateMatcher = remember { (context as? Activity)?.let { FrameRateMatcher(it) } }
    /** AFR: a cadência do canal (ver FrameRateProbe) e quando se muda o modo da TV. */
    val frameRate = remember { FrameRateProbe() }
    val afr = remember { AfrSession() }
    /** Pausar o direto (ver Timeshift): o anel em disco do canal a dar. */
    val timeshift = checkNotNull(playback.timeshift)
    // Mudar de canal em pausa ou atrás do direto pergunta primeiro (ver AppViewModel.guarded).
    DisposableEffect(timeshift) {
        vm.liveShifted = { timeshift.worthAsking }
        onDispose { vm.liveShifted = { false } }
    }
    // "Informação do stream" (Canal atual) lê daqui as religações e a fonte que está a dar.
    DisposableEffect(playback) {
        vm.mainPlayback = playback
        onDispose { if (vm.mainPlayback === playback) vm.mainPlayback = null }
    }
    val backdrop = remember { GlassBackdrop() }

    var panel by remember { mutableStateOf(if (vm.consumeOpenPanelOnStart()) Panel.Channels else Panel.None) }
    var panelGroup by remember { mutableStateOf(selectedGroup) }
    var lastPanel by remember { mutableStateOf(Panel.Channels) }
    /** Os canais foram abertos a partir dos grupos: Voltar regressa aos grupos. */
    var playlistMenu by remember { mutableStateOf(false) }
    val playlistMenuBack = remember { PlaylistMenuBack() }
    var showSettings by remember { mutableStateOf(false) }
    /** As Definições abrem já na escolha do guia do canal (botão "Canal do guia" do HUD). */
    var settingsAtEpg by remember { mutableStateOf(false) }
    var infoToken by remember { mutableIntStateOf(0) }
    /** Com uma das listas novas, o canal para onde se muda diz-se na ilha: de quem ela fala, e cada vez que se diz. */
    val zapInIsland = ListStyles.of(prefs) != Prefs.ListStyles.CLASSIC
    var zapSaid by remember { mutableStateOf<String?>(null) }
    var zapToken by remember { mutableIntStateOf(0) }
    var infoVisible by remember { mutableStateOf(!zapInIsland) }
    /** false: cartão compacto (ao mudar de canal); true: barra completa (OK / Info). */
    var infoFull by remember { mutableStateOf(false) }
    // Hora da última tecla. Não é estado do Compose: escrevê-la a cada tecla não deve recompor o ecrã.
    val lastInput = remember { longArrayOf(0L) }
    var lastBack by remember { mutableLongStateOf(0L) }

    /** O guia foi aberto pelo Voltar (definição "Voltar no vídeo: abre o guia"), não pelo botão ou tecla do guia. */
    var guideFromBack by remember { mutableStateOf(false) }
    var pinFor by remember { mutableStateOf<String?>(null) }

    /** Um canal com PIN à espera do PIN (ver AppViewModel.channelPin). */
    val channelPin by vm.channelPin.collectAsStateWithLifecycle()
    /** Desistir do PIN volta aonde ele se pediu: à lista, aos grupos, ao guia, à pesquisa (null: ao canal). */
    var pinBack by remember { mutableStateOf<(() -> Unit)?>(null) }

    /** [play] abre um canal, e quem o mostrava fecha-se; se ele pedir o PIN, [back] volta a abrir isso ao desistir. */
    fun orBack(back: () -> Unit, play: () -> Unit) {
        play()
        pinBack = back.takeIf { vm.channelPin.value != null }
    }

    fun cancelPin() {
        pinFor = null
        vm.cancelChannelPin()
        pinBack?.invoke()
        pinBack = null
    }

    val rootFocus = remember { FocusRequester() }
    /** Onde se está na barra completa (OK). */
    val hud = remember { HudNav() }
    /** OK carregado no player, à espera de ser largado (a ação faz-se ao largar). */
    val okPressed = remember { booleanArrayOf(false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    var showGuide by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showBackup by remember { mutableStateOf(false) }

    var showRecordings by remember { mutableStateOf(false) }
    var showSports by remember { mutableStateOf(false) }
    /** Aviso "este canal está sempre a parar" (uma vez por canal; ver NetHintCard). */
    var netHint by remember { mutableStateOf(false) }
    /** A ilha dos avisos, em cima ao meio (a app tem uma; ver ItvRoot). */
    val island = checkNotNull(LocalIsland.current)
    /** As Definições abrem já na página Ligação (botão "Detalhes" do aviso). */
    var settingsAtConnection by remember { mutableStateOf(false) }
    var settingsAtNewPlaylist by remember { mutableStateOf(false) }
    /** O que sai da barra completa: os menus dos botões, ela própria a fazer de menu, e as escolhas ao lado da imagem. */
    val popups = remember { HudPopups() }
    /** EPG aberto ao lado da lista de canais (→ num canal). */
    var epgPanelChannel by remember { mutableStateOf<Channel?>(null) }
    // Lido só onde se usa (.value): as faixas e o tamanho do primeiro frame não recompõem o ecrã inteiro.
    val stream = rememberStreamStateHolder(player)
    /** Número a ser escrito com as teclas numéricas. */
    var numberEntry by remember { mutableStateOf("") }
    var reminder by rememberDueReminder(vm)
    /** Segundos até o temporizador parar a app (null = sem aviso). */
    val sleepLeft = remember { mutableStateOf<Int?>(null) }
    var sleepWarning by sleepLeft
    /** Catch-up: onde vai o vídeo (ms desde o início do programa), para a barra. */
    var catchupPosition by remember { mutableLongStateOf(0L) }
    /** Pausar, recuar e avançar, o mesmo no catch-up e na pausa do direto (ver TvSeek). */
    val seek = remember { TvSeek() }
    // Os canais extra (imagem na imagem / dividido): até 3, 4 no ecrã com o principal.
    val extras by vm.extras.collectAsStateWithLifecycle()
    var dualLayout by remember { mutableStateOf(DualLayout.PIP) }
    /** O canal na imagem grande (no dividido, no primeiro lugar): 0 é o principal, 1… os extra. */
    var bigTile by remember { mutableIntStateOf(0) }
    /** O canal com foco: é o que se ouve e o que ↑/↓ mudam (0 = o principal). */
    var focusTile by remember { mutableIntStateOf(0) }
    var showSecondPicker by remember { mutableStateOf(false) }
    /** O lugar cujo canal a escolha vai mudar, ou null para acrescentar um. */
    var pickerSlot by remember { mutableStateOf<Int?>(null) }
    val secondPicker = remember { SecondPickerState() }
    /** As imagens dos lugares 1–3 (a do lugar 0, a grande, é [videoView]). */
    val smallViews = remember { mutableStateListOf<VideoView?>(null, null, null) }
    val tileCount = 1 + extras.size
    /** Os canais pela ordem dos lugares: o da imagem grande primeiro, os outros pela ordem deles. */
    val order = bigTile.coerceIn(0, tileCount - 1).let { big -> listOf(big) + (0 until tileCount).filter { it != big } }
    val latestOrder by rememberUpdatedState(order)
    /** Onde o canal [tile] desenha. */
    fun viewOf(tile: Int): VideoView? = latestOrder.indexOf(tile).let { p -> if (p <= 0) videoView else smallViews.getOrNull(p - 1) }
    val mainView = viewOf(0)
    val latestMainView by rememberUpdatedState(mainView)
    val extraPlaybacks = (0 until PlaybackState.MAX_EXTRAS).map { slot ->
        rememberSecondPlayback(vm, slot, extras.getOrNull(slot), prefs, streamFormat) { ratio -> viewOf(slot + 1)?.setAspectRatio(ratio) }
    }
    val extraPlayers = extraPlaybacks.map { it?.player }
    /** Fecha o canal extra com foco (com o foco no principal, o último que se abriu). */
    fun closeFocusedExtra() = vm.closeExtra(if (focusTile > 0) focusTile - 1 else extras.lastIndex)
    // O teletexto (Canal atual → Teletexto): por cima do vídeo, com as teclas todas para ele.
    val teletextOpen by vm.teletextOpen.collectAsStateWithLifecycle()
    val teletext = rememberTeletext(player, teletextOpen)
    val overlayOpen = teletextOpen || showGuide || showSports || showSearch || showBackup || showRecordings || showSecondPicker

    /** Com vários canais ao mesmo tempo, a lista é sempre a clássica (as outras são feitas para uma imagem só). */
    val listStyle = if (extras.isNotEmpty()) Prefs.ListStyles.CLASSIC else ListStyles.of(prefs)
    val classicList = listStyle == Prefs.ListStyles.CLASSIC
    val listFace = remember(listStyle) { listFace(listStyle) }
    // Só nas versões de teste: o guião que mede as listas na TV só carrega nas teclas com a lista aberta (senão mudava de canal).
    if (BuildConfig.LIST_PARTS) LaunchedEffect(panel, listStyle) { ListSwitches.note { "$panel $listStyle" } }

    /** As teclas do cartão da ilha. */
    val islandKeys = remember(island) { IslandKeys(island) }

    /** Um painel, as Definições ou uma janela tapam o vídeo (a informação e a barra completa ficam escondidas). */
    fun covered() = panel != Panel.None || showSettings || overlayOpen

    /** As teclas são de outro (painel, Definições, janela, PIN ou um menu da barra), não do player. */
    fun keysTaken() = covered() || pinFor != null || channelPin != null || popups.busy

    // Versão nova (ver UpdateCard): aparece com o vídeo livre, ou enquanto descarrega/instala.
    val updateNotice by vm.updateNotice.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val updateBusy = update is UpdateState.Downloading || update is UpdateState.Installing
    val showUpdate = updateNotice != null && (update is UpdateState.Available || updateBusy) && (
        updateBusy || !keysTaken() && reminder == null &&
            sleepWarning == null && catchup == null && !(timeshift.available && (seek.paused || !timeshift.atLive)) && !(infoVisible && infoFull)
        )
    var updateHold by remember { mutableFloatStateOf(0f) }
    val updateHides = remember { mutableIntStateOf(UPDATE_CARD_SECONDS) }
    var updateHidesIn by updateHides
    /** O OK que pode ser o "manter": quando se carregou (uptimeMillis; 0 = não está) e 1 se já passou a manter. */
    val holdFrom = remember { longArrayOf(0L, 0L) }
    val holdJob = remember { arrayOfNulls<Job>(1) }

    SideEffect { if (panel != Panel.None) lastPanel = panel }

    fun showInfo(full: Boolean = false) {
        if (full) hud.reset()
        infoFull = full
        infoVisible = true
        infoToken++
    }

    // As legendas também se abrem sem a barra (a tecla delas no comando, ou um botão de cor): as escolhas vivem aqui.
    val subtitlesMenu = remember(popups, playback) { RoomMenu { subtitlesPage(vm, playback) } }

    /** Uma tecla do comando abre o menu de um botão da barra; os que saem dela mostram-na primeiro. */
    fun openMenu(button: HudButton) {
        if (button == HudButton.SUBTITLES) return popups.room.open(subtitlesMenu)
        if (!(infoVisible && infoFull)) showInfo(full = true)
        popups.asked = button
    }

    /** A estrela do canal a dar: muda-se logo ou, com várias listas de favoritos, vê-se em quais está (a sair da barra). */
    fun favoriteCurrent() = if (prefs.favoriteListsOn) openMenu(HudButton.FAVORITE) else vm.toggleFavorite(current)

    /** Diz para que canal se mudou: no canto de baixo ou, com uma das listas novas, na ilha (ver [ZapNotice]). */
    fun sayChannel() {
        if (!zapInIsland) return showInfo()
        infoVisible = false
        zapSaid = current.key
        zapToken++
    }

    fun zap(delta: Int) = vm.zap(if (prefs.reverseZap) -delta else delta)

    /** Ir para o programa do lembrete (OK, ou sozinho com a definição). */
    fun watchReminder(r: Reminder) {
        vm.consumeReminder(r, watch = true)
        reminder = null
        showGuide = false
        showSearch = false
    }
    val reminderSwitchIn = reminderCountdown(reminder, prefs.reminderSwitch, ::watchReminder)

    /** O catch-up: ← → somam um minuto; cada salto é um pedido novo ao servidor a partir dessa posição. */
    val archive = catchup?.let { cu ->
        SeekTarget.archive(
            position = { catchupPosition }, durationMs = cu.durationMs, stepMs = SEEK_STEP_MS,
            onSeek = vm::seekCatchup, onPause = player::pause, onPlay = player::play, onExit = vm::exitCatchup,
        )
    }

    /** A pausa do direto: ← → somam 10 s atrás do direto; o salto é no disco (recomeça o player nesse ponto do anel). */
    val ring = SeekTarget.ring(
        behind = { timeshift.behindMs }, window = { timeshift.windowMs }, stepMs = TIMESHIFT_STEP_MS,
        onSeek = { timeshift.seekBehind(player, it) }, onPause = player::pause, onResume = { timeshift.resume(player) },
        onLive = { timeshift.goLive(player) },
    )
    val latestSeekTarget by rememberUpdatedState(archive ?: ring)

    /** A velocidade (ver PlaybackSpeed): volta a 1× noutro canal, noutro catch-up e ao chegar ao direto. */
    var speed by remember(current.key, catchup) { mutableFloatStateOf(1f) }
    if (catchup == null && timeshift.atLive && speed != 1f) speed = 1f
    LaunchedEffect(player, speed) { player.setPlaybackSpeed(speed) }

    /** A pausa do direto vale para este canal (o principal, em direto e sem o segundo canal). */
    fun tsActive() = catchup == null && extras.isEmpty() && timeshift.available

    /** Em pausa, atrás do direto, ou a escolher para onde ir: as teclas são as do catch-up. */
    fun tsShifted() = tsActive() && (seek.paused || !timeshift.atLive || seek.pending != null)


    fun tsToggle() {
        infoVisible = false
        seek.togglePause(ring)
    }

    /** A barra do catch-up ou da pausa do direto está à vista: o OK é dela (pausa e continua). Sem ela, abre a barra completa. */
    fun seekBarShown() = seek.paused || seek.pending != null || seek.barVisible && (archive != null || tsShifted())

    /** Recua ou avança um passo; o salto só se faz quando se pára de carregar. */
    fun tsSeek(forward: Boolean) {
        infoVisible = false
        seek.step(ring, forward)
    }

    /** O grupo em que a lista de canais abre: o que está em uso, ou "Todos" se ele voltou a pedir o PIN ("Bloquear outra vez", ou bloqueado agora nas Definições). */
    fun openGroup(): String = if (vm.isGroupLocked(selectedGroup)) SpecialCategory.ALL else selectedGroup

    fun openChannels() {
        panelGroup = openGroup()
        panel = Panel.Channels
    }

    // O que se pode fazer quando o canal não abre: di-lo a ilha, no meio da imagem dele (ver [ConnectionNotice]).
    val trouble = remember { ChannelTrouble() }
    val latestOthers by rememberUpdatedState(::openChannels)
    val showOthers = remember { { latestOthers() } }
    val showReserves = remember { { showBackup = true } }

    // Um canal só de som (uma rádio): o ecrã da rádio em vez da imagem preta (ver RadioView).
    val radio = rememberIsRadio(player, current, data.categoryName(current.categoryId))
    // A abertura da app espera pela imagem do canal (numa rádio, por tocar; num erro, pelo cartão dele) ou pelo PIN.
    LaunchedEffect(playback) {
        snapshotFlow { playback.ready || playback.playing || playback.failure != null }.first { it }
        cc.slokker.itv.ui.loading.OpeningGate.pictureAt = System.nanoTime()
        cc.slokker.itv.ui.loading.OpeningGate.picture.value = true
    }
    DisposableEffect(videoView) {
        cc.slokker.itv.ui.loading.OpeningGate.place = videoView?.let { it::place }
        cc.slokker.itv.ui.loading.OpeningGate.onScreen = videoView?.let { it::hasPicture }
        cc.slokker.itv.ui.loading.OpeningGate.channel = videoView?.let { view ->
            suspend {
                // Um canal HDR ficava com as cores erradas na fotografia: abre-se para ele ao vivo.
                val transfer = player.videoFormat()?.colorInfo?.colorTransfer
                if (transfer == androidx.media3.common.C.COLOR_TRANSFER_ST2084 || transfer == androidx.media3.common.C.COLOR_TRANSFER_HLG) null else view.photo()
            }
        }
        onDispose {
            cc.slokker.itv.ui.loading.OpeningGate.place = null
            cc.slokker.itv.ui.loading.OpeningGate.onScreen = null
            cc.slokker.itv.ui.loading.OpeningGate.channel = null
        }
    }
    val pinAsked = pinFor != null || channelPin != null
    LaunchedEffect(pinAsked) { cc.slokker.itv.ui.loading.OpeningGate.pin.value = pinAsked }
    val sessionNow = rememberNow()
    val sessionEpg = rememberEpg(current, vm::cachedEpg, vm::epgFor)
    val programme = catchup?.title ?: sessionEpg.at(sessionNow)?.title
    // A sessão de media: Play/Pausa e os botões ⏮ ⏭ de outros comandos, e o Assistente ("OK Google, pausa", "seguinte").
    // A pausa é a do direto (ou a do catch-up); sem ela, pára o stream e "continuar" volta ao direto.
    PlayerMediaSession(
        player,
        SessionInfo(current.key, current.name, programme, LocalChannelLogos.current[current.key] ?: current.logo, radio),
        object : SessionControls {
            override val canPause: Boolean get() = archive != null || tsActive()

            override fun play() {
                val target = archive ?: ring.takeIf { tsActive() }
                if (target != null) {
                    if (seek.paused) seek.togglePause(target)
                } else {
                    player.play()
                }
            }

            override fun pause() {
                val target = archive ?: ring.takeIf { tsActive() } ?: return
                infoVisible = false
                if (!seek.paused) seek.togglePause(target)
            }

            override fun stop() = playback.stop()

            override fun resume() = playback.onStart()

            override fun next() = vm.zap(1)

            override fun previous() = vm.zap(-1)

            override fun onCommand() = vm.idleWatchAgain()
        },
        keepInBackground = false,
        // Ninguém a ver (definição idle_stop): o canal (e os extra) largam a ligação ao fornecedor.
        registerIdleStop = { stopSession ->
            vm.onIdleStop = stopSession?.let { stop ->
                {
                    playback.stop()
                    extraPlaybacks.forEach { it?.stop() }
                    stop()
                }
            }
        },
    )

    /** Guarda a imagem do canal principal nas imagens da TV. */
    suspend fun savePicture() {
        val saved = PictureSaver.save(context, videoView, player, current.name)
        vm.showToast(if (saved) I18n.s.pictureSaved else I18n.s.pictureSaveFailed, if (saved) NoticeMark.DONE else NoticeMark.WARNING)
    }

    /** O que faz um botão de cor (Prefs.KeyAction); false = nada (a tecla segue para quem a quiser). */
    fun runKeyAction(action: String): Boolean {
        infoVisible = false
        when (action) {
            Prefs.KeyAction.RECORD -> if (vm.recordingOf(current) != null) vm.stopRecording(current) else vm.recordNow(current, timeshift.feed)
            Prefs.KeyAction.GUIDE -> {
                guideFromBack = false
                showGuide = true
            }
            Prefs.KeyAction.CHANNELS -> openChannels()
            Prefs.KeyAction.FAVORITE -> favoriteCurrent()
            Prefs.KeyAction.PREVIOUS -> if (!vm.playPrevious()) vm.showToast(I18n.s.noPreviousChannel)
            Prefs.KeyAction.RECORDINGS -> showRecordings = true
            Prefs.KeyAction.SPORTS -> if (SportsHub.ENABLED) showSports = true else return false
            Prefs.KeyAction.SEARCH -> showSearch = true
            Prefs.KeyAction.AUDIO -> openMenu(HudButton.AUDIO)
            Prefs.KeyAction.SUBTITLES -> openMenu(HudButton.SUBTITLES)
            Prefs.KeyAction.SLEEP -> openMenu(HudButton.SLEEP)
            else -> return false
        }
        return true
    }

    // O cartão de versão nova desaparece sozinho (não conta enquanto se mantém OK, nem a descarregar).
    LaunchedEffect(showUpdate, updateBusy, updateNotice) {
        if (!showUpdate || updateBusy) return@LaunchedEffect
        updateHidesIn = UPDATE_CARD_SECONDS
        while (updateHidesIn > 0) {
            delay(1_000)
            if (holdFrom[0] == 0L) updateHidesIn--
        }
        vm.dismissUpdateNotice()
    }
    // Falhou a descarregar: o erro aparece nas Definições → Atualizar; o cartão sai.
    LaunchedEffect(update) {
        if (update is UpdateState.Failed) vm.dismissUpdateNotice()
    }

    // Novo canal: congela a última imagem e recomeça pelas tentativas na ordem do formato preferido.
    // Chaves estáveis: a lista atualizada por trás (mesmo servidor e canal) não reinicia o stream.
    // Em catch-up o mesmo: cada recuo/avanço é um pedido novo ao servidor a partir dessa posição.
    // A informação do canal aparece antes de o abrir: a passar canais depressa (atraso ao mudar de canal) acompanha
    // cada tecla, e o canal só abre quando se pára.
    LaunchedEffect(current.key, data.playlist, player, catchup) {
        val cu = catchup
        catchupPosition = cu?.positionMs ?: 0L
        seek.reset()
        // Escolhido na fila por baixo da barra completa: ela fica, já com o canal novo.
        val fromHud = hud.picked == current.key && infoVisible && infoFull
        hud.picked = null
        if (cu != null || fromHud || prefs.infoSeconds <= 0) zapSaid = null
        when {
            cu != null -> {
                infoVisible = false
                seek.showBar()
            }
            fromHud -> Unit
            prefs.infoSeconds > 0 -> sayChannel()
            else -> infoVisible = false
        }
        playback.tune(PlaybackRequest.of(data, current, cu, streamFormat, vm.stalkerLinks, latestPrefs.catchupOffsetMin))
        // AFR: quando se souber a cadência deste canal, a TV muda para ela (conforme o modo).
        frameRate.reset()
        afr.newChannel()
        val mode = latestPrefs.afrMode
        val matcher = frameRateMatcher
        if (mode != Prefs.AfrMode.OFF && matcher != null) {
            snapshotFlow { playback.ready }.first { it }
            // Sem cadência de recurso, espera pela medida o que for preciso (até mudar de canal).
            val measured = withTimeoutOrNull(AFR_MEASURE_MS) { frameRate.fps.first { it > 0f } }
            val fps = measured ?: Prefs.AfrFallback.fps(latestPrefs.afrFallback) ?: frameRate.fps.first { it > 0f }
            val target = fps?.let { afr.onFps(mode, it) }
            if (PLAYER_LOGS) Log.d("Afr", "modo=$mode medida=$measured → ${target ?: "fica"}")
            if (target != null) cc.slokker.itv.ui.loading.OpeningGate.moving.first { !it }
            target?.let { matcher.match(it, HdrType.of(player.videoFormat())) }
            // A cadência pode ainda ser corrigida (o SPS a chegar depois de um valor cedo): se o AFR mudou a TV para
            // este canal, acompanha (até mudar de canal, que cancela este efeito).
            if (target != null) {
                frameRate.fps.collect { corrected ->
                    if (corrected > 0f && kotlin.math.abs(corrected - fps) > 0.01f) {
                        if (PLAYER_LOGS) Log.d("Afr", "corrigida: $fps → $corrected")
                        matcher.match(corrected, HdrType.of(player.videoFormat()))
                    }
                }
            }
        }
    }

    // Posição no catch-up (para a barra).
    LaunchedEffect(catchup, player) {
        while (catchup != null) {
            if (playback.ready) playback.programmePositionMs()?.let { catchupPosition = it }
            delay(500)
        }
    }

    // A barra (do catch-up ou da pausa) esconde-se uns segundos depois da última tecla (fica enquanto está em pausa).
    LaunchedEffect(seek.barToken, seek.paused) {
        if (seek.paused) return@LaunchedEffect
        delay(CATCHUP_BAR_MS)
        seek.barVisible = false
    }

    // ← → somam-se; o salto só se faz quando se pára de carregar.
    LaunchedEffect(seek.pending) {
        val target = seek.pending ?: return@LaunchedEffect
        delay(SEEK_COMMIT_MS)
        seek.commit(latestSeekTarget, target)
    }

    // Cada player na sua imagem. Ao trocar, primeiro largam-se as imagens antigas (dois players não podem partilhar uma).
    LaunchedEffect(player, extraPlayers, order, videoView, smallViews.toList()) {
        val players = listOf<Player?>(player) + extraPlayers
        players.forEach { it?.clearVideoSurface() }
        players.forEachIndexed { tile, p ->
            if (p == null || tile >= tileCount) return@forEachIndexed
            viewOf(tile)?.let { v ->
                v.attach(p)
                p.videoSize.aspectOrNull()?.let { v.setAspectRatio(it) }
            }
        }
    }

    // Só um dos canais tem som: o que tem o foco.
    LaunchedEffect(player, extraPlayers, focusTile, tileCount) {
        setAudible(player, focusTile == 0 || tileCount == 1)
        extraPlayers.forEachIndexed { i, p -> p?.let { setAudible(it, focusTile == i + 1) } }
    }

    // Um canal extra fechou: o foco e a imagem grande não podem ficar num lugar que já não existe.
    LaunchedEffect(tileCount) {
        if (focusTile >= tileCount) focusTile = tileCount - 1
        if (bigTile >= tileCount) bigTile = 0
    }

    // A proporção deste canal: a escolhida à mão nele (o botão do HUD) ou, sem nenhuma, a das definições.
    val aspect = rememberChannelAspect(vm, data.playlist.id, current.key, prefs.aspect)
    LaunchedEffect(aspect, videoView) {
        videoView?.setResizeMode(resizeModeFor(aspect))
    }

    /**
     * Botão "Abrir um grupo": a lista de canais nesse grupo (o PIN primeiro, se estiver bloqueado). De outra lista,
     * muda para ela e abre o grupo quando os canais chegarem ([AppViewModel.pendingSideGroup]); sem o grupo, fica em Todos.
     */
    fun openSideGroup(playlistId: String, groupId: String) {
        if (playlistId != data.playlist.id) {
            val playlist = vm.playlists.value.firstOrNull { it.id == playlistId } ?: return
            // O painel fica aberto até a lista nova chegar (fechá-lo já deixava o largar do OK abrir o HUD).
            vm.pendingSideGroup = playlistId to groupId
            vm.switchPlaylist(playlist, leavePro = true)
            return
        }
        val known = groupId in SpecialCategory.RESERVED || data.categories.any { it.id == groupId }
        val id = if (known) groupId else SpecialCategory.ALL
        if (vm.isGroupLocked(id)) {
            pinFor = id
            panel = Panel.None
        } else {
            panelGroup = id
            panel = Panel.Channels
        }
    }
    // Com a lista nova a dar o canal dela: o player recompõe-se ao trocar de canal (o painel volta ao início), por
    // isso espera-se um instante e só então se abre o grupo (e se esquece o pedido).
    LaunchedEffect(data.playlist.id, current.key) {
        val (playlistId, groupId) = vm.pendingSideGroup ?: return@LaunchedEffect
        if (playlistId != data.playlist.id) return@LaunchedEffect
        delay(SIDE_GROUP_OPEN_DELAY_MS)
        vm.pendingSideGroup = null
        openSideGroup(playlistId, groupId)
    }

    /**
     * Um botão lateral da coluna dos grupos (ver SideActions). As que vão mudando de valor dizem o novo num aviso; as
     * dos botões de cor fazem o mesmo que eles.
     */
    fun runSideButton(action: String) {
        val s = I18n.s
        when (action) {
            Prefs.SideButtons.REFRESH_GUIDE -> vm.refreshEpg()
            Prefs.SideButtons.RELOAD_CHANNELS -> vm.reloadPlaylist()
            Prefs.SideButtons.RECONNECT -> playback.retry()
            Prefs.SideButtons.CONNECTION -> {
                settingsAtConnection = true
                showSettings = true
            }
            Prefs.SideButtons.ASPECT -> {
                val next = SideActions.next(SideActions.ASPECTS, aspect)
                vm.channelMemory.setAspect(data.playlist.id, current.key, next, prefs.aspect)
                vm.notify(AppNotice.value(s.aspect, SideActions.aspectName(next, s), NoticeMark.ASPECT))
            }
            Prefs.SideButtons.AUDIO_LEVEL -> {
                val next = SideActions.next(SideActions.AUDIO_LEVELS, prefs.audioLevel)
                vm.setPref(Prefs.Key.AUDIO_LEVEL, next)
                vm.notify(AppNotice.value(s.audioLevel, SideActions.audioLevelName(next, s), NoticeMark.SOUND))
            }
            Prefs.SideButtons.DEINTERLACE -> {
                val next = SideActions.next(SideActions.DEINTERLACES, prefs.deinterlace)
                vm.setPref(Prefs.Key.DEINTERLACE, next)
                vm.notify(AppNotice.value(s.deinterlace, SideActions.deinterlaceName(next, s), NoticeMark.PICTURE))
            }
            Prefs.SideButtons.SAVE_PICTURE -> scope.launch {
                savePicture()
            }
            Prefs.SideButtons.NEXT_THEME -> {
                val next = SideActions.next(SideActions.THEMES, prefs.panelStyle)
                vm.setPref(Prefs.Key.PANEL_STYLE, next)
                vm.notify(AppNotice.value(s.panelStyle, s.panelStyleName(next), NoticeMark.THEME))
            }
            Prefs.SideButtons.LOCK_AGAIN -> vm.lockAgain()
            // Automático → cada qualidade do stream a dar → Automático; com uma só, diz que não há por onde escolher.
            Prefs.SideButtons.HLS_QUALITY -> {
                val q = HlsQualityControl.now.value
                if (q == null || q.options.size < 2) {
                    vm.showToast(s.sideOneQuality, NoticeMark.QUALITY)
                } else {
                    val order = listOf(-1) + q.options.map { it.index }
                    val next = order[(order.indexOf(q.selected) + 1).mod(order.size)]
                    HlsQualityControl.pin(next)
                    val name = if (next < 0) s.auto else q.options.first { it.index == next }.label
                    vm.notify(AppNotice.value(s.hlsQuality, name, NoticeMark.QUALITY))
                }
            }
            else -> {
                val playlistId = Prefs.SideButtons.playlistId(action)
                val group = Prefs.SideButtons.groupOf(action)
                when {
                    playlistId != null -> vm.playlists.value.firstOrNull { it.id == playlistId }?.let { vm.switchPlaylist(it, leavePro = true) }
                    group != null -> openSideGroup(group.first, group.second)
                    else -> runKeyAction(action)
                }
            }
        }
    }
    // As barras pretas só se cortam no modo Ajustar (ver GoatCoreMediaPlayer.fitMode).
    LaunchedEffect(aspect, player) { (player as? GoatCoreMediaPlayer)?.fitMode = aspect == Prefs.Aspect.FIT }

    // O aspeto das legendas, na imagem que as mostra (a do canal principal, também em várias imagens).
    LaunchedEffect(mainView, prefs.subtitleSize, prefs.subtitleStyle, prefs.subtitlePosition) {
        mainView?.setSubtitleLook(prefs.subtitleSize, prefs.subtitleStyle, prefs.subtitlePosition)
    }

    // O que é só da TV (o resto dos eventos trata-o o ChannelPlayback, também as faixas): proporção, AFR, legendas.
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoSize.aspectOrNull()?.let { latestMainView?.setAspectRatio(it) }
            }

            override fun onTracksChanged(tracks: Tracks) {
                // AFR: a cadência que o formato diz, ou a que o motor mediu pelas imagens.
                val video = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }?.getTrackFormat(0)
                frameRate.fromFormat(video?.frameRate ?: player.videoFormat()?.frameRate ?: 0f)
            }

            override fun onCues(cueGroup: CueGroup) {
                latestMainView?.showCues(cueGroup.cues)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }


    // Um jogo aberto no Sports Hub não arrancou: passa ao canal seguinte do jogo (país e língua primeiro).
    LaunchedEffect(playback.failure != null) {
        if (playback.failure == null) return@LaunchedEffect
        vm.sportsFallback(current)?.let { vm.play(it, it.categoryId) }
    }

    // AFR ao voltar à app no mesmo canal (Início e outra vez o GoatTV, ou o "Continuar a ver" do launcher): ao sair, a
    // TV voltou ao modo normal (ver abaixo) e o efeito do canal não corre outra vez, por isso a TV ficava a 60 Hz com um
    // canal a 50 (uma imagem em cada cinco o dobro do tempo). Pede-se de novo a cadência do canal, que já se sabe.
    suspend fun rematchAfr(why: String) {
        val mode = latestPrefs.afrMode
        val matcher = frameRateMatcher ?: return
        if (mode == Prefs.AfrMode.OFF) return
        afr.newChannel()
        snapshotFlow { playback.ready }.first { it }
        val fps = withTimeoutOrNull(AFR_MEASURE_MS) { frameRate.fps.first { it > 0f } }
            ?: Prefs.AfrFallback.fps(latestPrefs.afrFallback)
            ?: return
        val target = afr.onFps(mode, fps)
        if (PLAYER_LOGS) Log.d("Afr", "$why: modo=$mode cadência=$fps → ${target ?: "fica"}")
        target?.let { matcher.match(it, HdrType.of(player.videoFormat())) }
    }
    var starts by remember { mutableIntStateOf(0) }
    LaunchedEffect(starts) {
        if (starts > 1) rematchAfr("de volta")
    }
    // Ligado (ou mudado) nas Definições: vale já para o canal a dar, como na Apple; desligado, a TV volta ao normal.
    val afrModeSeen = remember { arrayOf(prefs.afrMode) }
    LaunchedEffect(prefs.afrMode) {
        val changed = afrModeSeen[0] != prefs.afrMode
        afrModeSeen[0] = prefs.afrMode
        if (prefs.afrMode == Prefs.AfrMode.OFF) {
            frameRateMatcher?.restore()
            afr.reset()
        } else if (changed) {
            rematchAfr("modo mudado")
        }
    }

    // Box em segundo plano / ecrã desligado: parar o stream (e libertar a ligação Xtream). Ao recriar o player
    // (definições) o canal só volta a abrir pelo efeito acima, uma vez.
    LifecycleStartEffect(playback) {
        playback.onStart()
        vm.onPlayerVisible(true)
        starts++
        onStopOrDispose {
            vm.onPlayerVisible(false)
            // Os canais extra fecham-se ao sair da app (libertam as ligações dos outros fornecedores).
            vm.closeExtras()
            playback.stop()
            seek.reset()
            frameRateMatcher?.restore()
            afr.reset()
            vm.flushLastChannel()
        }
    }

    // Uma gravação passou a usar a ligação deste canal (marcada a começar) e o player abriu-o sem o anel (pausa do
    // direto desligada, ou outro formato): recomeça pelo anel dela. Uma ligação de cada vez: o portão fecha a antiga.
    LaunchedEffect(ringRecording, player, catchup) {
        if (!ringRecording || catchup != null) return@LaunchedEffect
        val url = vm.recordingRingUrl(current) ?: return@LaunchedEffect
        if (timeshift.feed?.url != url && playback.request?.live == true) playback.retry()
    }

    // Aviso de paragens: uma vez por canal, quando parou várias vezes e se percebe porquê. drop(1): o estado
    // atual ainda pode ser o do canal anterior (a medição recomeça do zero ao mudar).
    // Com as Definições, o guia, a barra completa ou outro painel abertos, espera que fechem: só aí as teclas são dos botões dele.
    val hintBlocked by rememberUpdatedState(
        showGuide || showSettings || panel != Panel.None || teletextOpen || showSports || showSearch || showBackup ||
            showRecordings || showSecondPicker || infoVisible && infoFull,
    )
    LaunchedEffect(current.key, prefs.netWarnings) {
        netHint = false
        if (!prefs.netWarnings) return@LaunchedEffect
        vm.net.state.drop(1).first { it.needsHint() }
        snapshotFlow { hintBlocked }.first { !it }
        netHint = true
        delay(NET_HINT_MS)
        netHint = false
    }

    // Guia, Definições ou painéis por cima: o aviso sai (não fica escondido à espera).
    LaunchedEffect(showGuide, showSettings, panel) {
        if (showGuide || showSettings || panel != Panel.None) netHint = false
    }


    LaunchedEffect(prefs.glassOpacity) { backdrop.opacity = prefs.glassOpacity / 100f }
    // O vidro a sério só onde o aparelho o faz bem; nos outros, o limpo (sem mexer na escolha, que é da conta).
    val realGlass = prefs.glassBlur && remember { RealGlass.available(context) }
    LaunchedEffect(realGlass) { backdrop.blur = realGlass }

    if (PLAYER_LOGS) {
        LaunchedEffect(player) {
            while (true) {
                delay(2_000)
                // Parado (app em segundo plano, ou sem canal): nada a registar.
                if (player.playbackState == Player.STATE_IDLE) continue
                android.util.Log.d("ItvPlayer", "buffer=${player.totalBufferedDuration}ms state=${player.playbackState}")
            }
        }
    }

    // Fundo do vidro: cópia do vídeo para a lente da borda, renovada enquanto houver painéis à vista.
    // O guia não usa vidro (o vídeo fica pequeno, no canto).
    // Num derivedStateOf: o "a sintonizar" e a pausa do direto mudam quando o canal arranca, e lidos aqui recompunham o
    // ecrã inteiro (com a informação à vista, que é o que acontece ao arrancar, a resposta nem muda).
    val glassVisible by remember(playback, timeshift) {
        derivedStateOf {
            !showGuide && !showSports && (
                panel != Panel.None || showSettings || infoVisible || playback.failure != null || !playback.ready ||
                showSearch || showBackup || showRecordings || showSecondPicker || catchup != null || tsShifted()
                )
        }
    }
    // Sem desfocagem não há cópias do vídeo: o vidro é só o véu (estilo TiviMate).
    GlassBackdropEffect(glassVisible && realGlass, videoView, backdrop, prefs.glassOpacity, lastInput, player)

    // A informação esconde-se 4 s depois de o canal arrancar (fica enquanto sintoniza), ou de não abrir: aí é a ilha que o diz.
    // A barra completa (OK) tem botões: fica enquanto se mexe no comando.
    // O "a dar" lê-se num snapshotFlow e não como chave: lido aqui, o arranque do canal recompunha o ecrã inteiro.
    LaunchedEffect(infoToken, infoFull, playback) {
        snapshotFlow { playback.ready || playback.failure != null }.collectLatest { told ->
            if (!told) return@collectLatest
            if (infoFull) {
                lastInput[0] = SystemClock.uptimeMillis()
                while (popups.busy || SystemClock.uptimeMillis() - lastInput[0] < HUD_TIMEOUT_MS) delay(500)
            } else {
                delay((latestPrefs.infoSeconds.takeIf { it > 0 } ?: 4) * 1_000L)
            }
            infoVisible = false
        }
    }

    // A barra completa à vista, e com o foco (que é dos botões dela, ver HudBar): não enquanto se pede um PIN por cima.
    val hudShown = infoVisible && infoFull && !covered()
    val hudOpen = hudShown && pinFor == null && channelPin == null
    LaunchedEffect(hudShown) { if (!hudShown) popups.close() }
    val favoriteGrow = remember(vm, popups) { FavoriteGrow(vm, popups.grow) }
    // Os números do canal abrem-se a partir do "Mais", e a barra dá-lhes o lugar.
    LaunchedEffect(popups) { snapshotFlow { popups.numbers.open }.collect { if (it) infoVisible = false } }

    // Teclas numéricas: o número fica à espera de mais algarismos e muda de canal ao fim de um bocado (logo, se
    // nenhum canal tem um número mais comprido que comece assim).
    LaunchedEffect(numberEntry) {
        if (numberEntry.isEmpty()) return@LaunchedEffect
        if (numberEntry.length < 4 && vm.numberCanGrow(numberEntry)) delay(NUMBER_COMMIT_MS)
        val n = numberEntry.toIntOrNull()
        numberEntry = ""
        if (n != null && !vm.playNumber(n)) vm.showToast(I18n.s.noChannelNumber(n), NoticeMark.WARNING)
    }

    // Temporizador: aviso no último minuto e, no fim, pára e fecha a app.
    SleepTimerEffect(vm, sleepAt, player, context) { sleepWarning = it }


    LaunchedEffect(panel) {
        if (panel != Panel.Groups) playlistMenu = false
        if (panel != Panel.Channels) epgPanelChannel = null
    }

    // Sem mexer no comando, o painel fecha-se sozinho.
    LaunchedEffect(panel, prefs.panelTimeout) {
        if (panel == Panel.None || prefs.panelTimeout <= 0) return@LaunchedEffect
        lastInput[0] = SystemClock.uptimeMillis()
        while (true) {
            delay(500)
            if (SystemClock.uptimeMillis() - lastInput[0] >= prefs.panelTimeout * 1_000L) {
                panel = Panel.None
                break
            }
        }
    }

    // Com os painéis fechados, as teclas voltam ao player.
    LaunchedEffect(panel, showSettings, pinFor, channelPin, overlayOpen, hudOpen) {
        if (!keysTaken() && !hudOpen) {
            repeat(5) {
                withFrameNanos { }
                if (runCatching { rootFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }

    LaunchedEffect(teletextOpen) {
        if (!teletextOpen) return@LaunchedEffect
        showSettings = false
        // As teclas vão para o ecrã do player (as Definições, que tinham o foco, fecharam).
        repeat(5) {
            withFrameNanos { }
            if (runCatching { rootFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    // Outro canal ou o player a fechar: o teletexto fecha.
    DisposableEffect(Unit) { onDispose { vm.teletextOpen.value = false } }

    /** Voltar recua um nível (a ordem está em [tvBack]). */
    fun goBack() {
        val now = SystemClock.uptimeMillis()
        val state = TvBackState(
            numberEntry = numberEntry.isNotEmpty(),
            pin = pinFor != null || channelPin != null,
            playlistMenu = playlistMenu,
            popup = popups.busy,
            secondPicker = showSecondPicker,
            search = showSearch,
            backup = showBackup,
            recordings = showRecordings,
            sports = showSports,
            guide = showGuide,
            epgPanel = epgPanelChannel != null,
            panel = panel != Panel.None,
            info = infoVisible && (infoFull || playback.failure == null),
            catchup = catchup != null,
            shifted = tsShifted(),
            second = extras.isNotEmpty(),
            backOpensGuide = prefs.backAction == Prefs.BackAction.GUIDE,
            exitConfirm = prefs.exitConfirm,
        )
        when (tvBack(state, now - lastBack)) {
            TvBack.CLEAR_NUMBER -> numberEntry = ""
            TvBack.CLOSE_PIN -> cancelPin()
            // Com as opções de uma lista abertas, primeiro volta-se às listas.
            TvBack.CLOSE_PLAYLIST_MENU -> if (playlistMenuBack.stepBack?.invoke() != true) playlistMenu = false
            TvBack.POPUP_BACK -> popups.back()
            TvBack.SECOND_PICKER -> if (!secondPicker.back()) showSecondPicker = false
            TvBack.CLOSE_SEARCH -> showSearch = false
            TvBack.CLOSE_BACKUP -> showBackup = false
            TvBack.CLOSE_RECORDINGS -> showRecordings = false
            TvBack.CLOSE_SPORTS -> showSports = false
            TvBack.CLOSE_GUIDE -> {
                showGuide = false
                // Fechar o guia que o Voltar abriu conta como o 1.º Voltar para sair: o seguinte sai,
                // em vez de abrir o guia outra vez (senão Voltar ficava a abrir e fechar o guia para sempre).
                if (guideFromBack) {
                    guideFromBack = false
                    lastBack = now
                    if (prefs.exitConfirm) vm.showToast(I18n.s.pressBackToExit)
                }
            }
            TvBack.CLOSE_EPG_PANEL -> epgPanelChannel = null
            TvBack.CLOSE_PANEL -> panel = Panel.None
            TvBack.HIDE_INFO -> infoVisible = false
            TvBack.EXIT_CATCHUP -> vm.exitCatchup()
            TvBack.GO_LIVE -> seek.goLive(ring)
            TvBack.CLOSE_SECOND -> closeFocusedExtra()
            TvBack.OPEN_GUIDE -> {
                showGuide = true
                guideFromBack = true
            }
            TvBack.EXIT -> (context as? Activity)?.finish()
            TvBack.WARN_EXIT -> {
                lastBack = now
                vm.showToast(I18n.s.pressBackToExit)
            }
        }
    }

    // As Definições tratam o seu próprio Voltar (páginas).
    BackHandler(enabled = !showSettings) { goBack() }

    // A imagem quando se afasta para o lado de umas escolhas (ver HudPopups.room).
    val window = LocalWindowInfo.current.containerSize
    val stage = remember(window) { Rect(0f, 0f, window.width.toFloat(), window.height.toFloat()) }
    val aside = remember(popups, stage, rtl) { RoomFit(popups.room, stage, stage, rtl, round = stage.width * MakeRoom.ROUND / 1280) }

    CompositionLocalProvider(
        LocalGlassBackdrop provides backdrop, LocalMorph provides popups.grow, LocalRootKeys provides true, LocalFavoriteGrow provides favoriteGrow.takeIf { prefs.favoriteListsOn },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onPreviewKeyEvent { e ->
                    lastInput[0] = SystemClock.uptimeMillis()
                    if (teletextOpen) return@onPreviewKeyEvent teletext.onTvKey(e) { vm.teletextOpen.value = false }
                    val code = e.key.nativeKeyCode
                    val ok = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER || code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                    // O canal parou porque ninguém via (ecrã "Ver outra vez"): as teclas vão para o botão; Voltar sai como sempre.
                    if (idlePhase == IdleWatch.STOPPED && code != AndroidKeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
                    // Aviso do temporizador: qualquer tecla mostra que há alguém a ver, e desliga-o.
                    if (sleepWarning != null && code != AndroidKeyEvent.KEYCODE_BACK) {
                        if (e.type == KeyEventType.KeyUp) vm.setSleepTimer(null)
                        return@onPreviewKeyEvent true
                    }
                    // Um cartão da ilha com botões (uma pergunta, um lembrete…), sem mais nada aberto: ← → escolhem, OK faz, Voltar fecha.
                    if (island.hasKeys && islandKeys.onKey(e.type == KeyEventType.KeyDown, code, ok, e.nativeKeyEvent.repeatCount, rtl)) return@onPreviewKeyEvent true
                    // Um menu da barra aberto: as teclas são dele (o Voltar vai pelo de todos, mais abaixo).
                    if (code != AndroidKeyEvent.KEYCODE_BACK && popups.onKey(e, rtl)) return@onPreviewKeyEvent true
                    // Cartão de versão nova: manter OK carregado instala; um toque continua a ser o OK de sempre.
                    // Conta-se o tempo aqui, sem depender das repetições da tecla (cada comando manda as suas).
                    val offered = showUpdate && !updateBusy
                    if (ok && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount > 0 && (offered || holdFrom[0] != 0L)) return@onPreviewKeyEvent true
                    if (offered && ok && e.type == KeyEventType.KeyDown) {
                        holdFrom[0] = SystemClock.uptimeMillis()
                        holdJob[0]?.cancel()
                        holdJob[0] = scope.launch {
                            delay(UPDATE_TAP_MS)
                            holdFrom[1] = 1L
                            while (true) {
                                updateHold = ((SystemClock.uptimeMillis() - holdFrom[0]).toFloat() / UPDATE_HOLD_MS).coerceAtMost(1f)
                                if (updateHold >= 1f) {
                                    vm.installUpdate()
                                    break
                                }
                                withFrameMillis { }
                            }
                        }
                        return@onPreviewKeyEvent false
                    }
                    // Larga-se o OK, muitas vezes já com o cartão a descarregar: aí não é um OK (abria a barra).
                    if (ok && e.type == KeyEventType.KeyUp && holdFrom[0] != 0L) {
                        holdJob[0]?.cancel()
                        val held = holdFrom[1] == 1L
                        holdFrom[0] = 0L
                        holdFrom[1] = 0L
                        updateHold = 0f
                        if (held) {
                            okPressed[0] = false
                            return@onPreviewKeyEvent true
                        }
                    }
                    // Apanhar o Voltar aqui: senão a 1.ª pressão só tira o foco do painel.
                    if (e.key.nativeKeyCode == AndroidKeyEvent.KEYCODE_BACK && !showSettings) {
                        if (e.type == KeyEventType.KeyUp) goBack()
                        true
                    } else {
                        false
                    }
                }
                .focusRequester(rootFocus)
                .focusable()
                .onKeyEvent { e ->
                    if (e.type == KeyEventType.KeyUp && okPressed[0] && isOkKey(e.key.nativeKeyCode)) {
                        okPressed[0] = false
                        if (keysTaken()) return@onKeyEvent false
                        if (numberEntry.isNotEmpty()) {
                            val n = numberEntry.toIntOrNull()
                            numberEntry = ""
                            if (n != null && !vm.playNumber(n)) vm.showToast(I18n.s.noChannelNumber(n), NoticeMark.WARNING)
                        } else {
                            // (Sem o cartão da ilha, que tem as teclas: com vários canais, ou ainda por abrir.)
                            val failed = playback.failure != null
                            if (failed) playback.retry()
                            if (!failed || extras.isNotEmpty()) showInfo(full = true)
                        }
                        return@onKeyEvent true
                    }
                    if (e.type != KeyEventType.KeyDown || keysTaken()) return@onKeyEvent false
                    val code = e.key.nativeKeyCode
                    // Com a barra completa aberta, as setas e o OK são dela, mesmo que cheguem antes de ela ter o foco (OK e logo ↓: ainda
                    // nem se desenhou, por isso vê-se o estado de agora e não o do último desenho). Aqui mudavam de canal.
                    if (infoVisible && infoFull && isHudKey(code)) {
                        hud.later(code)
                        return@onKeyEvent true
                    }
                    // Medir o zapping (debug/staging): a hora da própria tecla.
                    if (code in ZAP_KEYS) ZapTrace.key(e.nativeKeyEvent.eventTime, AndroidKeyEvent.keyCodeToString(code))
                    // Teclas numéricas: escrever o número do canal.
                    digitOf(code)?.let { d ->
                        if (numberEntry.length < 4) numberEntry += d
                        return@onKeyEvent true
                    }
                    when (code) {
                        AndroidKeyEvent.KEYCODE_GUIDE -> {
                            guideFromBack = false
                            showGuide = true; return@onKeyEvent true
                        }
                        AndroidKeyEvent.KEYCODE_SEARCH -> {
                            showSearch = true; return@onKeyEvent true
                        }
                        // Os botões de cor: o que as definições disserem (Definições → Zapping).
                        AndroidKeyEvent.KEYCODE_PROG_RED, AndroidKeyEvent.KEYCODE_PROG_GREEN,
                        AndroidKeyEvent.KEYCODE_PROG_YELLOW, AndroidKeyEvent.KEYCODE_PROG_BLUE -> {
                            val action = when (code) {
                                AndroidKeyEvent.KEYCODE_PROG_RED -> prefs.keyRed
                                AndroidKeyEvent.KEYCODE_PROG_GREEN -> prefs.keyGreen
                                AndroidKeyEvent.KEYCODE_PROG_YELLOW -> prefs.keyYellow
                                else -> prefs.keyBlue
                            }
                            return@onKeyEvent runKeyAction(action)
                        }
                        // Comandos com a tecla de gravar (ou o GoatRemote): grava ou pára, como o botão do HUD.
                        AndroidKeyEvent.KEYCODE_MEDIA_RECORD -> {
                            if (vm.recordingOf(current) != null) vm.stopRecording(current) else vm.recordNow(current, timeshift.feed)
                            return@onKeyEvent true
                        }
                        // Teclas de comandos com mais botões (ou do GoatRemote, no telemóvel).
                        AndroidKeyEvent.KEYCODE_CAPTIONS -> {
                            openMenu(HudButton.SUBTITLES); return@onKeyEvent true
                        }
                        AndroidKeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> {
                            openMenu(HudButton.AUDIO); return@onKeyEvent true
                        }
                        AndroidKeyEvent.KEYCODE_SETTINGS -> {
                            infoVisible = false
                            showSettings = true
                            vm.refreshConfig()
                            return@onKeyEvent true
                        }
                        AndroidKeyEvent.KEYCODE_MEDIA_STOP -> {
                            if (catchup != null) {
                                vm.exitCatchup(); return@onKeyEvent true
                            }
                            if (tsShifted()) {
                                seek.goLive(ring); return@onKeyEvent true
                            }
                        }
                    }
                    // Catch-up: ← → recuam/avançam 1 minuto; OK pausa com a barra dele à vista (sem ela abre a completa, mais abaixo).
                    if (archive != null) {
                        when (code) {
                            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_MEDIA_REWIND,
                            AndroidKeyEvent.KEYCODE_DPAD_RIGHT, AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                val back = code == AndroidKeyEvent.KEYCODE_DPAD_LEFT || code == AndroidKeyEvent.KEYCODE_MEDIA_REWIND
                                infoVisible = false
                                seek.step(archive, forward = !back)
                                return@onKeyEvent true
                            }
                            // No catch-up as setas não mudam de canal (é um programa gravado): ↑ ↓ mudam a velocidade.
                            AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                speed = if (code == AndroidKeyEvent.KEYCODE_DPAD_UP) PlaybackSpeed.faster(speed) else PlaybackSpeed.slower(speed)
                                seek.showBar()
                                return@onKeyEvent true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
                            AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_MEDIA_PLAY, AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> if (!isOkKey(code) || seekBarShown() || playback.failure != null) {
                                infoVisible = false
                                if (playback.failure != null) {
                                    playback.retry()
                                    seek.showBar()
                                } else {
                                    seek.togglePause(archive)
                                }
                                return@onKeyEvent true
                            }
                        }
                    }
                    // Pausar o direto: Play/Pausa pausa, ⏪ ⏩ recuam/avançam. Em pausa ou atrás do direto, as teclas
                    // são as do catch-up (← → recuar/avançar, OK pausa, ↑ ↓ só mostram a barra, Voltar direto).
                    if (tsActive()) {
                        val shifted = tsShifted()
                        when (code) {
                            AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_MEDIA_PLAY, AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                val already = (code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY && !seek.paused) || (code == AndroidKeyEvent.KEYCODE_MEDIA_PAUSE && seek.paused)
                                if (already) seek.showBar() else tsToggle()
                                return@onKeyEvent true
                            }
                            AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                                tsSeek(forward = false); return@onKeyEvent true
                            }
                            AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                if (shifted) tsSeek(forward = true)
                                return@onKeyEvent true
                            }
                        }
                        if (shifted) {
                            when (code) {
                                AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    tsSeek(forward = code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT)
                                    return@onKeyEvent true
                                }
                                // ↑ ↓ mudam a velocidade (até chegar ao direto, onde volta a 1×).
                                AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                    speed = if (code == AndroidKeyEvent.KEYCODE_DPAD_UP) PlaybackSpeed.faster(speed) else PlaybackSpeed.slower(speed)
                                    seek.showBar(); return@onKeyEvent true
                                }
                                AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> if (seekBarShown()) {
                                    tsToggle(); return@onKeyEvent true
                                }
                            }
                        }
                    }
                    // Vários canais: ← → passam o foco (e o som) de um para o seguinte; ↑ ↓ mudam o canal com foco.
                    if (extras.isNotEmpty()) {
                        when (code) {
                            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                val step = if (code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                                // Pela ordem dos lugares no ecrã.
                                val at = order.indexOf(focusTile).coerceAtLeast(0)
                                focusTile = order[(at + step + tileCount) % tileCount]
                                return@onKeyEvent true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                val delta = if (code == AndroidKeyEvent.KEYCODE_DPAD_UP) -1 else 1
                                if (focusTile > 0) vm.zapExtra(focusTile - 1, if (prefs.reverseZap) -delta else delta) else zap(delta)
                                return@onKeyEvent true
                            }
                        }
                    }
                    when (code) {
                        // → volta ao último canal visto (e outra vez regressa).
                        AndroidKeyEvent.KEYCODE_DPAD_RIGHT, AndroidKeyEvent.KEYCODE_LAST_CHANNEL -> {
                            if (!vm.playPrevious()) vm.showToast(I18n.s.noPreviousChannel)
                            true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                            openChannels(); true
                        }
                        // ↑ = canal anterior na lista, ↓ = seguinte (ou abrem a lista, conforme as definições).
                        AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (prefs.upDown == Prefs.UpDown.LIST) {
                                openChannels()
                            } else {
                                zap(if (e.key.nativeKeyCode == AndroidKeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                            }
                            true
                        }
                        // CH+ = seguinte, CH− = anterior (sempre, não dependem das definições).
                        AndroidKeyEvent.KEYCODE_CHANNEL_UP -> {
                            vm.zap(1); true
                        }
                        AndroidKeyEvent.KEYCODE_CHANNEL_DOWN -> {
                            vm.zap(-1); true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
                        AndroidKeyEvent.KEYCODE_NUMPAD_ENTER, AndroidKeyEvent.KEYCODE_INFO -> {
                            // Só ao largar a tecla (mais acima): senão o botão do HUD que recebe o foco
                            // apanha o "largar" desta mesma pressão e abre-se sozinho.
                            okPressed[0] = true
                            true
                        }
                        AndroidKeyEvent.KEYCODE_MENU -> {
                            favoriteCurrent(); true
                        }
                        else -> false
                    }
                },
        ) {
            val guideStage = StageColors.of(prefs)
            // 0 = o vídeo em ecrã inteiro, 1 = na janela do guia. O vídeo encolhe por transformação (não se mede outra vez nem
            // se refaz a superfície), por isso continua a dar sem falhas durante a transição.
            val stageOpen = showGuide && guideStage != null
            val stageFit = remember { Animatable(0f) }
            LaunchedEffect(stageOpen) {
                // O primeiro frame do guia é pesado (monta a grelha): a imagem só começa a andar depois dele.
                if (stageOpen) repeat(2) { withFrameNanos { } }
                stageFit.animateTo(if (stageOpen) 1f else 0f, tween(STAGE_TRANSITION_MS, easing = FastOutSlowInEasing))
            }
            val stageVisible by remember { derivedStateOf { stageFit.value > 0f } }
            val multi = extras.isNotEmpty() && !showGuide
            val split = multi && dualLayout == DualLayout.SPLIT
            val rects = if (multi) tileRects(tileCount, dualLayout) else listOf(TileRect(0f, 0f, 1f, 1f))
            BoxWithConstraints(Modifier.fillMaxSize().stepsAside(aside, stage)) {
                val tileModifiers = rects.map { r -> Modifier.offset(maxWidth * r.x, maxHeight * r.y).size(maxWidth * r.w, maxHeight * r.h) }
                Box(tileModifiers[0].then(if (guideStage != null) Modifier.stageFit { stageFit.value } else Modifier).then((listFace as? BesideFace)?.picture ?: Modifier).numbersHere()) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).also { view ->
                                view.onBoundsChanged = { backdrop.videoBounds = it }
                                videoView = view
                            }
                        },
                        update = { it.keepScreenOn = playback.playing || playback.buffering },
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Última imagem do canal anterior, até o novo mostrar o primeiro frame (sem ecrã preto).
                    if (order.first() == 0) playback.freeze?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                    // Uma rádio: o logótipo, o nome e o programa no lugar da imagem preta.
                    if (order.first() == 0 && radio && playback.failure == null) {
                        RadioView(current, programme, playing = playback.playing && !seek.paused, compact = multi)
                    }
                    if (!multi) BehindTrouble(vm, current, trouble)
                }

                // Os canais extra: as imagens pequenas (por cima da grande) ou os outros lugares do dividido.
                if (multi) {
                    for (position in 1 until tileCount) {
                        // Mudar entre dividido e imagem na imagem troca a vista (SurfaceView ⇄ TextureView com cantos).
                        key(position, split) {
                            Box(tileModifiers[position].background(Color.Black, if (split) RectangleShape else ItvShapes.Player.Pip)) {
                                val pipCorner = if (split) 0f else ItvShapes.Player.Pip.radius(Size.Zero, LocalDensity.current)
                                AndroidView(
                                    factory = { ctx -> VideoView(ctx, overlay = true, rounded = !split).also { smallViews[position - 1] = it } },
                                    update = { it.cornerRadius = pipCorner },
                                    onRelease = { if (smallViews[position - 1] === it) smallViews[position - 1] = null },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                    if (split) SplitCornerMask(rects)
                    val s = LocalStrings.current
                    TileDecorations(
                        tiles = order.map { tile ->
                            if (tile == 0) {
                                TileInfo(current.name, audible = focusTile == 0, status = if (playback.failure == null) null else extraStatus(playback, s))
                            } else {
                                TileInfo(extras[tile - 1].channel.name, audible = focusTile == tile, status = extraStatus(extraPlaybacks[tile - 1], s))
                            }
                        },
                        modifiers = tileModifiers,
                        split = split,
                        names = !hudShown,
                    )
                }
            }
            AsideCorners(aside, stage)

            // Não com o vidro a sério: a borda dobra o vídeo sem este escurecido, e o meio ficava mais escuro do que ela.
            AnimatedVisibility(panel != Panel.None && classicList && !(realGlass && prefs.panelStyle == Prefs.PanelStyles.GLASS), enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize().sideShade(ListShade))
            }

            // O fundo do guia com a imagem em cima: abre e fecha à volta do vídeo.
            if (guideStage != null && (stageOpen || stageVisible)) Spacer(Modifier.fillMaxSize().stageBackdrop(guideStage) { stageFit.value })

            // Guia de TV: por cima do vídeo, que continua em ecrã inteiro (escurecido por trás da grelha).
            // O da imagem em cima desvanece-se com a transição, em vez de desaparecer logo.
            if (showGuide || (guideStage != null && stageVisible)) {
                TvGuide(
                    vm = vm,
                    playing = current,
                    startGroup = selectedGroup,
                    onPlay = { ch, group ->
                        orBack({ showGuide = true }) { vm.play(ch, group) }
                        showGuide = false
                    },
                    onCatchup = { ch, entry ->
                        orBack({ showGuide = true }) { vm.playCatchup(ch, entry) }
                        showGuide = false
                    },
                    onRecord = { ch, entry -> vm.cycleRecording(ch, entry, timeshift.feed) },
                    stage = guideStage,
                    stageProgress = { stageFit.value },
                    // Gravar um canal com PIN pede-o por cima do guia: ao fechar, o foco volta para ele.
                    active = showGuide && channelPin == null,
                )
            }

            // Sports Hub: painéis opacos por cima de tudo (o vídeo continua por trás).
            if (showSports) {
                SportsHubTv(vm, onPlayed = { showSports = false })
            }

            if (teletextOpen) TvTeletext(teletext)

            // Também enquanto espera pela próxima tentativa, com a última imagem ainda no ecrã.
            // Na pausa do direto, a gravar por trás, a cápsula de voltar a ligar não tapa a da pausa.
            // (Um salto na pausa do direto é no disco: não é sintonizar.)
            val still = !playback.ready && playback.failure == null
            val connecting = (playback.reconnects > 0 && playback.failure == null || still) && !tsShifted()
            val said = zapInIsland && zapSaid == current.key
            ConnectionNotice(island, current, playback, connecting, hidden = showGuide || showSports, trouble, told = said)
            ZapNotice(island, vm, current, playback, connecting, shown = said && !showGuide && !showSports, zapToken, stayMs = prefs.infoSeconds * 1_000L)
            // Enquanto o vídeo por trás não anda, o fundo do vidro não se copia (60 fps nas animações).
            SideEffect { backdrop.hold = (connecting || still) && !showGuide && !showSports }


            AnimatedVisibility(
                visible = infoVisible && !infoFull && !covered() && catchup == null,
                modifier = Modifier.align(Alignment.BottomStart),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                ZapCard(current, vm)
            }
            // A barra completa (OK) e, por cima, o "Mais" dela.
            val live = if (catchup == null) sessionEpg.at(sessionNow) else null
            val favorites by vm.favorites.collectAsStateWithLifecycle()
            val recordingThis = activeRecordings.any { it.playlistId == data.playlist.id && it.channelKey == current.key }
            // A pausa do direto vem um instante depois do canal. Só se desiste dela num canal que já dá há um bocado sem a ter.
            var noPause by remember(current.uid) { mutableStateOf(false) }
            LaunchedEffect(current.uid, playback.ready, timeshift.available) {
                if (timeshift.available) noPause = false
                else if (playback.ready) {
                    delay(NO_PAUSE_MS)
                    noPause = true
                }
            }
            val hudState = HudState(
                canPause = catchup != null || tsActive(),
                offLive = catchup != null || tsShifted(),
                canStartOver = live != null && vm.canCatchup(current, live),
                canRecord = recordingThis || tsActive(),
                extras = extras.size,
                canAddChannel = extras.size < PlaybackState.MAX_EXTRAS,
                backup = catchup == null && (data.pro != null || vm.backupOf(data.playlist.id) != null),
                canSavePicture = !radio,
                opening = prefs.timeshift && catchup == null && extras.isEmpty() && !noPause && playback.failure == null,
            ).let { remember(it) { it } }
            // O cartão do canal que não abre é só uma linha enquanto há outra coisa por cima (a lista, as Definições, a barra completa, o PIN), e com vários
            // canais: aí ← → são para passar de um para o outro. Volta a abrir-se quando isso fecha.
            SideEffect {
                trouble.busy = covered() || hudOpen || pinFor != null || channelPin != null || multi
                trouble.onBackup = showReserves.takeIf { hudState.backup }
                trouble.onOthers = showOthers
            }
            val hudLook = HudLook(
                paused = seek.paused, recording = recordingThis, favorite = current.key in favorites[data.playlist.id].orEmpty(),
                aspect = aspect, layout = dualLayout, pro = data.pro != null, sleepAt = sleepAt,
            )

            /** O que faz cada botão da barra completa e cada linha do "Mais". Os que abrem outra coisa fecham-na. */
            fun runHud(button: HudButton) {
                when (button) {
                    HudButton.PAUSE -> archive?.let {
                        infoVisible = false
                        seek.togglePause(it)
                    } ?: tsToggle()
                    HudButton.GO_LIVE -> {
                        infoVisible = false
                        seek.goLive(archive ?: ring)
                    }
                    HudButton.START_OVER -> live?.let { vm.playCatchup(current, it) }
                    HudButton.CHANNELS -> {
                        infoVisible = false
                        openChannels()
                    }
                    HudButton.GUIDE -> {
                        infoVisible = false
                        guideFromBack = false
                        showGuide = true
                    }
                    HudButton.RECORD -> if (vm.recordingOf(current) != null) vm.stopRecording(current) else vm.recordNow(current, timeshift.feed)
                    // Abrem um menu, que sai da barra (ver HudMenus).
                    HudButton.AUDIO, HudButton.SUBTITLES, HudButton.MORE, HudButton.FAVORITE, HudButton.PICTURE_FIT, HudButton.SLEEP -> Unit
                    // O canal com foco passa para a imagem grande (se já lá está, troca com o seguinte).
                    HudButton.SWAP -> bigTile = if (focusTile != order.first()) focusTile else order[1]
                    HudButton.LAYOUT -> dualLayout = if (dualLayout == DualLayout.PIP) DualLayout.SPLIT else DualLayout.PIP
                    HudButton.CLOSE_CHANNEL -> closeFocusedExtra()
                    // A imagem principal, sem os painéis nem as legendas da app.
                    HudButton.SAVE_PICTURE -> scope.launch { savePicture() }
                    HudButton.GUIDE_CHANNEL -> if (!vm.epgPickerAvailable) {
                        // Só com conta: explica como ligar.
                        vm.showToast(I18n.s.epgNeedsAccount)
                    } else {
                        infoVisible = false
                        settingsAtEpg = true
                        showSettings = true
                    }
                    HudButton.SEARCH, HudButton.RECORDINGS, HudButton.BACKUP, HudButton.SECOND_CHANNEL, HudButton.ADD_CHANNEL, HudButton.CHANGE_CHANNEL -> {
                        infoVisible = false
                        when (button) {
                            HudButton.SEARCH -> showSearch = true
                            HudButton.RECORDINGS -> showRecordings = true
                            HudButton.BACKUP -> showBackup = true
                            // O primeiro canal extra, mais um, ou mudar o canal com foco (com o foco no principal, o último aberto).
                            else -> {
                                pickerSlot = when {
                                    button != HudButton.CHANGE_CHANNEL || extras.isEmpty() -> null
                                    focusTile > 0 -> focusTile - 1
                                    else -> extras.lastIndex
                                }
                                secondPicker.reset()
                                showSecondPicker = true
                            }
                        }
                    }
                    // Na TV do Android as Definições abrem-se nos grupos (ou com a tecla delas).
                    HudButton.SETTINGS -> Unit
                }
            }
            AnimatedVisibility(
                visible = hudShown,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 },
            ) {
                Box(
                    // A dar lugar às escolhas ao lado da imagem: sai primeiro, e volta no fim.
                    Modifier.graphicsLayer {
                        val seen = popups.room.hud()
                        alpha = seen
                        translationY = (1 - seen) * 13.dp.toPx()
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
                ) { PlayerHud(
                    vm, hud,
                    active = hudOpen,
                    channel = current, catchup = catchup, epg = sessionEpg, now = sessionNow,
                    position = { catchupPosition },
                    behind = { if (tsActive()) timeshift.behindMs else 0L },
                    stream = streamLine(stream.value),
                    state = hudState, look = hudLook,
                    popups = popups, subtitles = subtitlesMenu, playback = playback, radio = radio,
                    onAction = ::runHud,
                    onPick = { channel ->
                        hud.picked = channel.key
                        vm.play(channel, vm.groupFor(channel))
                    },
                ) }
            }


            catchup?.let { cu ->
                if (!showGuide && !showSports) {
                    AnimatedVisibility(
                        visible = seekBarShown() && !hudShown,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        enter = fadeIn() + slideInVertically { it / 3 },
                        exit = fadeOut() + slideOutVertically { it / 3 },
                    ) {
                        CatchupBar(cu, catchupPosition, seek.pending, seek.paused, speed)
                    }
                }
            }

            if (tsActive() && !showGuide && !showSports) {
                val shifted = tsShifted()
                AnimatedVisibility(
                    visible = seekBarShown() && !hudShown,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = fadeIn() + slideInVertically { it / 3 },
                    exit = fadeOut() + slideOutVertically { it / 3 },
                ) {
                    TimeshiftBar(current.name, timeshift.behindMs, timeshift.windowMs, seek.pending, seek.paused, timeshift.atLive, speed)
                }
            }

            NumberNotice(island, numberEntry, vm)

            AnimatedVisibility(
                visible = showSearch,
                modifier = Modifier.align(Alignment.CenterStart),
                enter = fadeIn() + slideInHorizontally { -it / 4 },
                exit = fadeOut() + slideOutHorizontally { -it / 4 },
            ) {
                SearchPanel(
                    vm = vm,
                    width = (prefs.panelWidth + 60).dp,
                    onPick = { hit ->
                        val p = hit.programme
                        if (p != null && p.startMs > System.currentTimeMillis()) {
                            vm.toggleReminder(hit.channel, p)
                        } else {
                            orBack({ showSearch = true }) { vm.play(hit.channel, vm.groupFor(hit.channel)) }
                            showSearch = false
                        }
                    },
                )
            }

            // Os canais de reserva (no Modo TV Pro, as fontes do canal) abrem-se na ilha; já lá estão à espera com o "Mais" aberto ou com o canal por abrir.
            Reserves(open = showBackup, popups.grow, trouble) { waits ->
                SourcesPopup(
                    vm, current, onTry = { vm.playFrom(playback, current, it) },
                    onAddPlaylist = {
                        settingsAtNewPlaylist = true
                        showSettings = true
                    },
                    waits,
                ) { showBackup = false }
            }

            AnimatedVisibility(
                visible = showRecordings,
                modifier = Modifier.align(Alignment.CenterStart),
                enter = fadeIn() + slideInHorizontally { -it / 4 },
                exit = fadeOut() + slideOutHorizontally { -it / 4 },
            ) {
                RecordingsPanel(vm, width = (prefs.panelWidth + 120).dp, onPlay = { info ->
                    showRecordings = false
                    orBack({ showRecordings = true }) { vm.playRecording(info) }
                })
            }

            AnimatedVisibility(
                visible = showSecondPicker,
                modifier = Modifier.align(Alignment.CenterStart),
                enter = fadeIn() + slideInHorizontally { -it / 4 },
                exit = fadeOut() + slideOutHorizontally { -it / 4 },
            ) {
                SecondChannelPicker(
                    vm = vm,
                    state = secondPicker,
                    replacing = pickerSlot,
                    width = (prefs.panelWidth + 60).dp,
                    onPick = { content, ch, group ->
                        orBack({ showSecondPicker = true }) { vm.openExtra(content, ch, group, pickerSlot) }
                        showSecondPicker = false
                    },
                )
            }


            // O ecrã de parado (definição idle_stop); a pergunta antes dele é da ilha.
            IdleStopped(vm) {
                playback.onStart()
                extraPlaybacks.forEach { it?.onStart() }
            }


            // O que o leitor tem para dizer na ilha dos avisos: as perguntas, os cartões e as pequenas.
            SwitchNotice(island, vm, current, activeRecordings.firstOrNull()?.info) { timeshift.behindMs }
            PlannedRecordingNotice(island, vm, recordingPrompt, recordingSchedule.paddingBeforeMin, recordingSchedule.paddingAfterMin)
            SleepNotice(island, sleepLeft, sleepAt)
            StillWatchingNotice(island, vm)
            ReminderNotice(island, vm, reminder, rememberUpdatedState(reminderSwitchIn), onWatch = ::watchReminder, onDismiss = {
                reminder?.let { vm.consumeReminder(it, watch = false) }
                reminder = null
            })
            NetHintNotice(
                island, vm.net, netHint,
                actions = {
                    netHintActions(
                        LocalStrings.current, vm, prefs, playback, catchup != null,
                        onDismiss = { netHint = false },
                        onDetails = {
                            settingsAtConnection = true
                            showSettings = true
                        },
                    )
                },
                onClose = { netHint = false },
            )
            CrashNotice(vm, tv = true)
            UpdateNotice(island, updateNotice.takeIf { showUpdate }, update, hold = { updateHold }, hidesIn = updateHides)
            val away = playback.ready || playback.failure != null
            SmallNotices(
                island, activeRecordings.firstOrNull()?.info, sleepAt,
                archive = catchup?.takeIf { away }?.let { if (it.recording != null) LocalStrings.current.recordingsRecorded else LocalStrings.current.catchupLabel },
                paused = seek.paused,
                behind = if (tsShifted() && playback.ready && playback.failure == null) ({ seek.pending ?: timeshift.behindMs }) else null,
                hidden = showGuide || showSports,
            )
            // Outro canal, uma lista ou uma das barras: as pequenas voltam a ver-se um bocado.
            LaunchedEffect(current.key, hudShown, panel, showSettings, seek.paused, seek.barToken) { island.stir() }
            // (Num efeito seu: um menu da barra a abrir ou a fechar não recompõe o ecrã.)
            val alone by rememberUpdatedState { !keysTaken() && !(infoVisible && infoFull) }
            LaunchedEffect(island) { snapshotFlow { alone() }.collect { island.free = it } }
            // Só nas versões de teste: o que está à vista, numa linha do registo (um emulador lento espera por ela antes da tecla seguinte).
            if (BuildConfig.LIST_PARTS) {
                val state by rememberUpdatedState {
                    listOfNotNull(
                        "at ${current.key}", if (playback.failure != null) "failed" else if (playback.ready) "on" else "opening", panel.name, "guide".takeIf { showGuide }, "settings".takeIf { showSettings },
                        "bar".takeIf { hudShown }, "row".takeIf { hudShown && hud.row }, "menu".takeIf { popups.busy }, "search".takeIf { showSearch }, "recordings".takeIf { showRecordings },
                        island.big?.let { "island:${it.form}" }, "pin".takeIf { pinFor != null || channelPin != null },
                    ).joinToString(" ")
                }
                LaunchedEffect(island) { snapshotFlow { state() }.collect { ListSwitches.note { "= $it" } } }
            }

            // Estilo Sombra: sem painel, uma sombra à esquerda do ecrã por baixo das listas (só aparece e desaparece).
            BuiltFirstVisibility(
                visible = panel != Panel.None && classicList && Prefs.PanelStyles.isShadow(LocalPanelStyle.current),
                modifier = Modifier.fillMaxSize(),
                slide = 0f,
            ) {
                // Só a parte com sombra (2/3 do ecrã): o resto era transparente e custava à GPU a cada frame.
                Box(Modifier.fillMaxHeight().fillMaxWidth(PANEL_SHADOW_WIDTH).sideShade(PanelShadow))
            }
            // Com o guia de um canal ao lado da lista, a sombra continua até ao fim dele.
            BuiltFirstVisibility(
                visible = panel == Panel.Channels && classicList && epgPanelChannel != null && Prefs.PanelStyles.isShadow(LocalPanelStyle.current),
                modifier = Modifier.fillMaxSize(),
                slide = 0f,
            ) {
                Box(Modifier.fillMaxSize().sideShade(GuideShadow))
            }
            // Os que abrem outra coisa fecham o painel; os outros (atualizar, mudar um valor) deixam-no.
            val sideButton by rememberUpdatedState<(String) -> Unit> { action ->
                if (SideActions.closesPanel(action)) panel = Panel.None
                runSideButton(action)
            }
            val lists = remember(vm) {
                ListActions(
                    play = { ch ->
                        orBack({ panel = Panel.Channels }) { vm.play(ch, panelGroup) }
                        panel = Panel.None
                    },
                    openGroups = { panel = Panel.Groups },
                    pickGroup = { id ->
                        if (vm.isGroupLocked(id)) {
                            pinFor = id
                            pinBack = { panel = Panel.Groups }
                            panel = Panel.None
                        } else {
                            panelGroup = id
                            panel = Panel.Channels
                        }
                    },
                    settings = {
                        panel = Panel.None
                        showSettings = true
                        vm.refreshConfig()
                    },
                    recordings = {
                        panel = Panel.None
                        showRecordings = true
                    },
                    sports = {
                        panel = Panel.None
                        showSports = true
                    },
                    addPlaylist = {
                        panel = Panel.None
                        settingsAtNewPlaylist = true
                        showSettings = true
                    },
                    sideButton = { sideButton(it) },
                    playlistMenu = { playlistMenu = it },
                    close = { panel = Panel.None },
                    openGuide = { epgPanelChannel = it },
                    closeGuide = { epgPanelChannel = null },
                    guidePlay = { ch ->
                        orBack({ panel = Panel.Channels }) { vm.play(ch, panelGroup) }
                        epgPanelChannel = null
                        panel = Panel.None
                    },
                    guideCatchup = { ch, entry ->
                        orBack({ panel = Panel.Channels }) {
                            vm.play(ch, panelGroup)
                            vm.playCatchup(ch, entry)
                        }
                        epgPanelChannel = null
                        panel = Panel.None
                    },
                )
            }
            CompositionLocalProvider(LocalPlaylistMenuBack provides playlistMenuBack) {
                BuiltFirstVisibility(
                    visible = panel != Panel.None && classicList,
                    modifier = Modifier.align(Alignment.CenterStart),
                    slide = -0.25f,
                ) {
                    SidePanel(
                        mode = if (panel == Panel.None) lastPanel else panel,
                        group = panelGroup,
                        playing = current,
                        vm = vm,
                        onPlay = lists.play,
                        onOpenGroups = lists.openGroups,
                        onSelectGroup = lists.pickGroup,
                        onSettings = lists.settings,
                        onSideButton = lists.sideButton,
                        onRecordings = lists.recordings,
                        onSports = lists.sports,
                        onAddPlaylist = lists.addPlaylist,
                        onClose = lists.close,
                        playlistMenu = playlistMenu,
                        onPlaylistMenu = lists.playlistMenu,
                        epgChannel = epgPanelChannel,
                        onOpenEpg = lists.openGuide,
                        onEpgPlay = lists.guidePlay,
                        onEpgCatchup = lists.guideCatchup,
                        onCloseEpg = lists.closeGuide,
                    )
                }
                listFace?.let { NewList(it, panel, panelGroup, openGroup(), current, { playback.ready }, vm, island, playlistMenu, epgPanelChannel, lists) }
            }

            // As Definições abrem à esquerda, como as listas, em todos os temas; no Sombra por cima da mesma sombra.
            AnimatedVisibility(
                visible = showSettings && Prefs.PanelStyles.isShadow(LocalPanelStyle.current),
                modifier = Modifier.fillMaxSize(),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                // Só a parte com sombra (2/3 do ecrã): o resto era transparente e custava à GPU a cada frame.
                Box(Modifier.fillMaxHeight().fillMaxWidth(PANEL_SHADOW_WIDTH).sideShade(PanelShadow))
            }
            AnimatedVisibility(
                visible = showSettings,
                modifier = Modifier.align(Alignment.CenterStart),
                enter = fadeIn() + slideInHorizontally { -it / 4 },
                exit = fadeOut() + slideOutHorizontally { -it / 4 },
            ) {
                SettingsSheet(vm, player, current, startAtEpg = settingsAtEpg, startAtConnection = settingsAtConnection, startAtNewPlaylist = settingsAtNewPlaylist, onManualTrack = playback::onManualTrack, onClose = {
                    showSettings = false
                    settingsAtEpg = false
                    settingsAtConnection = false
                    settingsAtNewPlaylist = false
                })
            }

            // Os números do canal, no canto da imagem: a linha pequena (Ligação → Gráfico no vídeo), que se abre num cartão.
            NumbersLayer(
                vm, popups.numbers, player, stays = prefs.netGraph && !showGuide && !showSports && panel == Panel.None, side = 27.dp, top = 24.dp,
            ) { popups.grow.current != null }
            // Por cima de tudo, o que sai de um botão da barra ou da linha de um canal.
            RoomLayer(popups.room)
            MorphLayer(popups.grow)
            HudBackstage()

            // O PIN de um canal ou de um grupo pede-o a ilha, que cresce e tem as teclas de um telemóvel (ver IslandKeys).
            channelPin?.let { request ->
                PinPopup(request.channel.name, request.channel, onClose = ::cancelPin, rejected = { vm.pinRejected(I18n.s.wrongPinRetry) }) { pin ->
                    vm.unlockChannel(pin).also { if (it) pinBack = null }
                }
            }
            pinFor?.let { group ->
                PinPopup(data.categoryName(group), null, onClose = ::cancelPin, rejected = { vm.pinRejected(I18n.s.wrongPinRetry) }) { pin ->
                    vm.unlockGroup(group, pin).also {
                        if (!it) return@also
                        pinBack = null
                        pinFor = null
                        panelGroup = group
                        panel = Panel.Channels
                    }
                }
            }
        }
    }
}



/** O escurecido do lado das listas; em árabe elas estão à direita, e ele também. */
private fun Modifier.sideShade(brush: Brush) = drawBehind {
    if (layoutDirection == LayoutDirection.Rtl) scale(-1f, 1f) { drawRect(brush) } else drawRect(brush)
}

/** Por trás das listas de vidro. */
private val ListShade = Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.6f to Color.Transparent)

/** A sombra do estilo Sombra: quase preta à esquerda, onde estão as listas, e some antes do meio do ecrã. */
private val PanelShadow = Brush.horizontalGradient(
    0f to Color.Black.copy(alpha = 0.8f),
    (0.24f / PANEL_SHADOW_WIDTH) to Color.Black.copy(alpha = 0.66f),
    (0.4f / PANEL_SHADOW_WIDTH) to Color.Black.copy(alpha = 0.36f),
    (0.54f / PANEL_SHADOW_WIDTH) to Color.Black.copy(alpha = 0.12f),
    1f to Color.Transparent,
)
private const val PANEL_SHADOW_WIDTH = 0.66f

/** O que falta à [PanelShadow] para o guia de um canal se ler ao lado da lista: escuro até ao fim dele, e some na margem direita. */
private val GuideShadow = Brush.horizontalGradient(
    0f to Color.Black.copy(alpha = 0.3f),
    0.24f to Color.Black.copy(alpha = 0.53f),
    0.4f to Color.Black.copy(alpha = 0.72f),
    0.54f to Color.Black.copy(alpha = 0.78f),
    0.7f to Color.Black.copy(alpha = 0.78f),
    0.84f to Color.Black.copy(alpha = 0.6f),
    1f to Color.Transparent,
)
private const val HUD_TIMEOUT_MS = 8_000L

/** Um canal que já dá há isto e ainda não se pode pausar não vai poder: os botões da pausa e da gravação saem da barra. */
private const val NO_PAUSE_MS = 2_500L
/** O aviso de paragens sai sozinho ao fim deste tempo. */
private const val NET_HINT_MS = 30_000L

/** Botão lateral "Abrir um grupo" de outra lista: quanto se espera, com ela a dar, antes de abrir o grupo. */
private const val SIDE_GROUP_OPEN_DELAY_MS = 500L
/** Tamanho do segundo canal em imagem na imagem (16:9). */
private val PIP_WIDTH = 352.dp
private val PIP_HEIGHT = 198.dp
private const val CATCHUP_BAR_MS = 5_000L
private const val SEEK_STEP_MS = 60_000L
private const val SEEK_COMMIT_MS = 900L
/** Pausa do direto: cada ← → (ou ⏪ ⏩) recua/avança isto. */
private const val TIMESHIFT_STEP_MS = 10_000L
private const val NUMBER_COMMIT_MS = 1_500L
/** AFR: quanto se espera pela cadência do canal depois de ele arrancar, antes de usar a de recurso. */
private const val AFR_MEASURE_MS = 3_000L
/** O cartão de versão nova: quanto fica no ecrã e quanto tempo se mantém OK para instalar. */
private const val UPDATE_CARD_SECONDS = 12
private const val UPDATE_HOLD_MS = 1_500L
/** Até aqui é um toque no OK (abre a info, como sempre); a partir daqui conta como "manter". */
private const val UPDATE_TAP_MS = 250L

/** As teclas que mudam de canal (para as marcas do [ZapTrace]). */
private val ZAP_KEYS = setOf(
    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_CHANNEL_UP,
    AndroidKeyEvent.KEYCODE_CHANNEL_DOWN, AndroidKeyEvent.KEYCODE_DPAD_RIGHT, AndroidKeyEvent.KEYCODE_LAST_CHANNEL,
)

private fun isOkKey(code: Int) = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER ||
    code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER || code == AndroidKeyEvent.KEYCODE_INFO

/** Algarismo de uma tecla numérica do comando (também as do teclado numérico), ou null. */
private fun digitOf(code: Int): Char? = when (code) {
    in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 -> '0' + (code - AndroidKeyEvent.KEYCODE_0)
    in AndroidKeyEvent.KEYCODE_NUMPAD_0..AndroidKeyEvent.KEYCODE_NUMPAD_9 -> '0' + (code - AndroidKeyEvent.KEYCODE_NUMPAD_0)
    else -> null
}
