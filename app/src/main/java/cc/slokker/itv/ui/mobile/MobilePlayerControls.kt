package cc.slokker.itv.ui.mobile

import android.os.SystemClock
import cc.slokker.itv.ui.common.menuClick
import cc.slokker.itv.ui.settings.SettingValues
import cc.slokker.itv.ui.settings.SettingsCatalog
import cc.slokker.itv.ui.settings.saveSetting
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleStartEffect
import cc.slokker.itv.ui.player.SecondPickerState
import cc.slokker.itv.ui.player.rememberSecondPlayback
import cc.slokker.itv.ui.player.setAudible
import cc.slokker.itv.ui.player.extraStatus
import cc.slokker.itv.ui.player.engine.aspectOrNull
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.media3.common.C
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.ui.player.BackupPanelState
import cc.slokker.itv.ui.player.rememberBackupPanel
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.player.engine.rememberChannelAspect
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.player.TuningPill
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.player.rememberTeletextAvailable
import cc.slokker.itv.ui.player.VideoView
import cc.slokker.itv.ui.player.RadioView
import cc.slokker.itv.ui.player.rememberStreamState
import cc.slokker.itv.ui.player.trackOptions
import cc.slokker.itv.ui.player.goatcore.HlsQualityControl
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.tablet.tabletColumn
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.player.engine.titleCard
import cc.slokker.itv.ui.player.engine.status
import cc.slokker.itv.data.at
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.player.engine.ZapTrace
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import cc.slokker.itv.ui.tablet.CoversWindow
import cc.slokker.itv.ui.tablet.StageState

@Composable
internal fun VideoArea(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, fullscreen: Boolean, pip: Boolean, onPip: (() -> Unit)?,
    /** Ao alto: o canal passa ao mini-leitor. */
    onBack: () -> Unit,
    onGuide: () -> Unit, onChannels: () -> Unit, onOption: (PlayerOption) -> Unit, onFullscreen: () -> Unit,
    /** A folha do "Mais" está aberta (é do ecrã todo, ver MobileMain); os botões esperam por ela. */
    more: Boolean, onMore: () -> Unit,
    /** Está-se a escolher o segundo canal. */
    picking: Boolean, onPicking: (Boolean) -> Unit,
    /** Os canais extra ficam abertos ao sair daqui: num tablet, a janela passou a ter espaço para o outro desenho. */
    keepExtras: () -> Boolean = { false },
) {
    val s = LocalStrings.current
    val state = remember { StageState() }
    val activeRecordings by vm.activeRecordings.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val seek = rememberPlayerSeek(vm, channel, playback)
    LaunchedEffect(state.controls, state.touched, channel.key, seek.scrub, more) {
        if (state.controls && seek.scrub == null && !more) {
            delay(CONTROLS_MS)
            state.controls = false
        }
    }
    // Ao alto a lista está por baixo do vídeo: a fila dos canais é só do ecrã inteiro.
    if (!fullscreen) SideEffect { state.stripOpen = false }
    // Um toque mostra ou esconde os botões; dois seguidos num dos lados saltam 30 s ([x]: onde, de 0 a 1).
    val lastTap = remember { longArrayOf(0L) }
    val tapped by rememberUpdatedState<(Float) -> Unit> { x ->
        val time = SystemClock.uptimeMillis()
        val again = time - lastTap[0] < DOUBLE_TAP_MS
        lastTap[0] = time
        val forward = x > 0.5f
        if (again && (x < SIDE || x > 1 - SIDE) && seek.canStep(forward)) {
            seek.step(forward)
            state.show()
        } else {
            state.toggle()
        }
    }
    // O segundo canal (como no iPhone): só em ecrã dividido, um por cima do outro ao alto e lado a lado deitado.
    val extras by vm.extras.collectAsStateWithLifecycle()
    val second = extras.firstOrNull()?.takeIf { !pip }
    val streamFormat by vm.streamFormat.collectAsStateWithLifecycle()
    /** O som (e o deslizar para mudar de canal) estão no segundo canal. */
    var focusSecond by remember { mutableStateOf(false) }
    val latestFocusSecond by rememberUpdatedState(focusSecond && second != null)
    val picker = remember { SecondPickerState() }
    var secondView by remember { mutableStateOf<VideoView?>(null) }
    val secondPlayback = rememberSecondPlayback(vm, 0, second, prefs, streamFormat) { ratio -> secondView?.setAspectRatio(ratio) }
    val secondPlayer = secondPlayback?.player
    LaunchedEffect(secondPlayer, secondView) {
        val v = secondView ?: return@LaunchedEffect
        secondPlayer?.let { v.attach(it) }
        secondPlayer?.videoSize?.aspectOrNull()?.let { v.setAspectRatio(it) }
    }
    LaunchedEffect(playback.player, secondPlayer, focusSecond, second == null) {
        if (second == null) focusSecond = false
        setAudible(playback.player, second == null || !focusSecond)
        secondPlayer?.let { setAudible(it, focusSecond) }
    }
    // Numa janela pequena (PiP do sistema) só cabe um: o segundo fecha (e liberta a ligação dele), como ao sair da app.
    LaunchedEffect(pip) { if (pip) vm.closeExtras() }
    LifecycleStartEffect(Unit) { onStopOrDispose { if (!keepExtras()) vm.closeExtras() } }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { at -> tapped(at.x / size.width) } }
            // Deslizar na vertical muda de canal.
            .pointerInput(Unit) {
                var drag = 0f
                detectVerticalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = {
                        if (kotlin.math.abs(drag) > ZAP_DRAG_PX) {
                            ZapTrace.key(what = "swipe")
                            val delta = if (drag < 0) 1 else -1
                            if (latestFocusSecond) vm.zapExtra(0, delta) else vm.zap(delta)
                        }
                    },
                ) { _, amount -> drag += amount }
            },
    ) {
        val accent = LocalAccent.current
        /** Um dos dois canais: tocar no que está em silêncio passa-lhe o som; no que se ouve, mostra os botões. */
        @Composable
        fun Tile(modifier: Modifier, audible: Boolean, onFocus: () -> Unit, content: @Composable BoxScope.() -> Unit) {
            Box(
                modifier
                    .then(if (second != null && audible) Modifier.border(2.dp, accent.brush, androidx.compose.ui.graphics.RectangleShape) else Modifier)
                    .pointerInput(second != null, audible) {
                        detectTapGestures { at ->
                            if (second != null && !audible) {
                                onFocus()
                                state.show()
                            } else {
                                tapped(at.x / size.width)
                            }
                        }
                    },
                content = content,
            )
        }
        val main: @Composable BoxScope.() -> Unit = {
            AndroidView(
                factory = { VideoView(it).also { v -> playback.view = v } },
                update = {
                    playback.view = it
                    // Como na TV: o ecrã não se apaga enquanto o canal dá (ou carrega). Uma rádio deixa-o apagar (o som
                    // continua com o ecrã bloqueado).
                    it.keepScreenOn = (playback.playing || playback.buffering) && !playback.radio
                },
                modifier = Modifier.fillMaxSize(),
            )
            playback.freeze?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            // Uma rádio: o logótipo, o nome e o programa no lugar da imagem preta.
            if (playback.radio && playback.failure == null) {
                RadioView(channel, playback.programme, playing = playback.playing, compact = !fullscreen || second != null)
            }
        }
        if (second == null) {
            Box(Modifier.fillMaxSize(), content = main)
        } else {
            val split: @Composable (Modifier) -> Unit = { m ->
                Tile(m, audible = !focusSecond, onFocus = { focusSecond = false }, content = main)
                Tile(m, audible = focusSecond, onFocus = { focusSecond = true }) {
                    AndroidView(
                        factory = { VideoView(it).also { v -> secondView = v } },
                        onRelease = { secondView = null },
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Enquanto não dá: o nome e o estado (a sintonizar, sem sinal).
                    extraStatus(secondPlayback, s)?.let { status ->
                        Text("${second.channel.name} · $status", color = ItvColors.TextDim, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center))
                    }
                }
            }
            if (fullscreen) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) { split(Modifier.weight(1f).fillMaxHeight()) }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) { split(Modifier.weight(1f).fillMaxWidth()) }
            }
        }
        when {
            // Não arrancou: porquê (como na TV) e a próxima tentativa; o Play tenta outra vez.
            playback.failure != null -> Column(Modifier.align(Alignment.Center).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val failure = playback.failure!!
                Text(failure.titleCard(s).title, color = ItvColors.Text, fontSize = 14.sp, textAlign = TextAlign.Center)
                failure.status(s)?.let { Text(it, color = ItvColors.TextDim, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp)) }
            }
            playback.freeze != null -> Spinner(Modifier.align(Alignment.Center))
            // A abrir: que está a carregar, e o quê (a voltar a ligar diz-o a pílula, mais abaixo).
            !playback.ready && playback.reconnects == 0 -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Spinner()
                Text(s.loadingPlaylist(channel.name), color = ItvColors.TextDim, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }
        // A gravar: um ponto vermelho com "REC" no canto (também por cima dos botões).
        if (activeRecordings.isNotEmpty() && !pip) RecBadge(Modifier.align(Alignment.TopStart).padding(start = if (state.controls) 52.dp else 10.dp, top = 10.dp))
        // A abrir um failover (o canal não abriu): o mesmo, a dizer qual.
        val failover = playback.core.onBackup?.takeIf { !playback.ready && !playback.core.wasPlaying && playback.reconnects == 0 }
        if (failover != null && !pip) {
            if (fullscreen) {
                TuningPill(
                    channel.name, reconnecting = false, attempt = 0, nextTryAt = 0L, waitMs = 0L, modifier = Modifier.align(Alignment.TopCenter),
                    failover = s.backupConnectingTo(failover.label, failover.position, failover.total),
                )
            } else {
                // Com um só failover, "1 de 1" não diz nada.
                ReconnectIsland(
                    failover.label, 0L, 0L, Modifier.align(Alignment.TopCenter).padding(top = 8.dp), label = s.backupConnecting,
                    badge = if (failover.total > 1) s.backupPosition(failover.position, failover.total) else null,
                )
            }
        }
        // Caiu e está a voltar a ligar: ao alto a pílula no topo; em ecrã inteiro a cápsula da TV.
        if (playback.reconnects > 0 && !pip) {
            if (fullscreen) {
                TuningPill(
                    channel = channel.name,
                    reconnecting = true,
                    attempt = playback.reconnects,
                    nextTryAt = playback.nextTryAt,
                    waitMs = playback.retryDelayMs,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            } else {
                ReconnectIsland(channel.name, playback.nextTryAt, playback.retryDelayMs, Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
            }
        }
        // A escolha do segundo canal (lista → grupo → canal), numa janela; Voltar recua um passo.
        if (picking) {
            CoversWindow()
            Dialog(onDismissRequest = { if (!picker.back()) { onPicking(false); picker.reset() } }) {
                PhoneSecondPicker(
                    vm = vm,
                    state = picker,
                    replacing = if (second != null) 0 else null,
                    onPick = { content, ch, group ->
                        vm.openExtra(content, ch, group, if (second != null) 0 else null)
                        onPicking(false)
                        picker.reset()
                    },
                    modifier = Modifier.heightIn(max = 560.dp),
                )
            }
        }
        if (state.controls && !pip) {
            // O vídeo escurece um pouco, para os botões se verem mesmo num vídeo claro.
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.18f)))
            PhoneHud(
                vm, channel, playback, seek, state, fullscreen, second != null,
                PhoneHudActions(
                    onBack = if (fullscreen) onFullscreen else onBack, onFullscreen = onFullscreen, onPip = onPip, onGuide = onGuide, onChannels = onChannels, onOption = onOption,
                    onMore = onMore, onSecond = { onPicking(true) }, onCloseSecond = { vm.closeExtras() },
                ),
            )
        }
    }
}

/** A barra de progresso do leitor, para arrastar. */
@Composable
internal fun PlayerBar(progress: Float, seekable: Boolean, onChange: (Float) -> Unit, onEnd: () -> Unit, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current.brush
    // Em árabe a barra enche-se da direita, e o dedo também se conta de lá.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val change by rememberUpdatedState(onChange)
    val end by rememberUpdatedState(onEnd)
    Box(
        modifier.height(30.dp).then(
            if (!seekable) Modifier else Modifier.pointerInput(rtl) {
                fun at(x: Float) = ((if (rtl) size.width - x else x) / size.width).coerceIn(0f, 1f)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    change(at(down.position.x))
                    while (true) {
                        val pointer = awaitPointerEvent().changes.first()
                        pointer.consume()
                        if (!pointer.pressed) break
                        change(at(pointer.position.x))
                    }
                    end()
                }
            },
        ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)))
        Box(Modifier.fillMaxWidth(progress).height(4.dp).clip(CircleShape).background(accent))
        // O ponto onde vai, como na barra larga da TV.
        Box(Modifier.fillMaxWidth(progress), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.offset(x = 7.dp).size(14.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color.White))
            }
        }
    }
}

/** O que se escolhe no canal a dar, cada um no seu botão. */
internal enum class PlayerOption(val icon: ImageVector) { AUDIO(ItvIcons.Audio), SUBTITLES(ItvIcons.Subtitles), ASPECT(ItvIcons.Aspect), QUALITY(ItvIcons.Tune), BACKUP(ItvIcons.SwapPlaylist), SLEEP(ItvIcons.Sleep), BACKGROUND(ItvIcons.Headset), SEND_TV(ItvIcons.Tv), INFO(ItvIcons.Graph), TELETEXT(ItvIcons.Teletext), TEST(ItvIcons.Info) }

/** O botão da qualidade só num HLS com mais de uma (ver HlsQualityControl). */
@Composable
private fun hlsQualityShown(): Boolean = HlsQualityControl.now.collectAsStateWithLifecycle().value?.options?.isNotEmpty() == true

/**
 * As opções que servem ao canal a dar: o canal de reserva só no direto, numa lista com reserva; a qualidade só num HLS com
 * mais de uma; o "Ouvir em segundo plano" não numa rádio (essa já continua); o teletexto só num canal que o tem.
 */
@Composable
internal fun shownOptions(vm: AppViewModel, playback: MobilePlayback): List<PlayerOption> {
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    // Num computador a reserva está sempre lá (sem lista de reserva, escolhe-se ali uma), o som continua sempre, e não se manda nada para a TV.
    val desktop = LocalDesktop.current != null
    val backup = catchup == null && (desktop || vm.content.collectAsStateWithLifecycle().value?.playlist?.id?.let(vm::backupOf) != null)
    val quality = hlsQualityShown()
    val teletext = rememberTeletextAvailable(playback.player)
    return PlayerOption.entries.filter {
        (it != PlayerOption.BACKUP || backup) && (it != PlayerOption.QUALITY || quality) && (it != PlayerOption.BACKGROUND || !playback.radio && !desktop) &&
            (it != PlayerOption.TELETEXT || teletext) && (it != PlayerOption.SEND_TV || !desktop)
    }
}

/** A gravar: um ponto vermelho com "REC", e o que é ([detail]) onde há espaço. */
@Composable
internal fun RecBadge(modifier: Modifier = Modifier, detail: String? = null) {
    Row(
        modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(PhoneColors.LiveRed))
        Spacer(Modifier.width(6.dp))
        Text(LocalStrings.current.recBadge, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        if (detail != null) Text(detail, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).widthIn(max = 320.dp))
    }
}

@Composable
internal fun PlayerOption.label(): String {
    val s = LocalStrings.current
    return when (this) {
        PlayerOption.AUDIO -> s.audio
        PlayerOption.SUBTITLES -> s.subtitles
        PlayerOption.ASPECT -> s.aspect
        PlayerOption.QUALITY -> s.hlsQuality
        PlayerOption.BACKUP -> s.backupChannel
        PlayerOption.SLEEP -> s.sleepTimer
        PlayerOption.BACKGROUND -> s.backgroundAudio
        PlayerOption.SEND_TV -> s.sendToTv
        PlayerOption.INFO -> s.streamInfo
        PlayerOption.TELETEXT -> s.teletext
        PlayerOption.TEST -> s.probeTestChannel
    }
}

/** O áudio, as legendas ou o temporizador do canal a dar. */
@Composable
internal fun PlayerOptionsSheet(
    vm: AppViewModel, playback: MobilePlayback, option: PlayerOption, onSent: () -> Unit = {},
    /** O áudio e as legendas são deste: o canal que se ouve, que nos tablets pode ser um dos extra. */
    heard: ChannelPlayback = playback.core,
    onClose: () -> Unit,
) {
    val s = LocalStrings.current
    val tracks = rememberStreamState(heard.player).tracks
    val sleepAt by vm.sleepAt.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // Num computador é um balão ao pé do botão em que se carregou, e o vídeo não escurece.
    val desktop = LocalDesktop.current
    if (desktop != null && option == PlayerOption.BACKUP) {
        vm.playing.collectAsStateWithLifecycle().value?.let { desktop.Backup(vm, it, playback, onClose) }
        return
    }
    CoversWindow()
    val back = if (desktop == null) Modifier.background(PhoneColors.Scrim) else Modifier
    Box(Modifier.fillMaxSize().then(back).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
        val card = if (desktop == null) {
            Modifier.align(Alignment.BottomCenter).tabletColumn().fillMaxWidth().heightIn(max = 560.dp).clip(LocalCorners.current.sheet).background(PhoneColors.Sheet)
        } else {
            desktop.card(LocalCorners.current)
        }
        Column(
            card.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (option) {
                PlayerOption.AUDIO, PlayerOption.SUBTITLES -> {
                    val text = option == PlayerOption.SUBTITLES
                    Section(option.label()) {
                        val options = trackOptions(tracks, if (text) C.TRACK_TYPE_TEXT else C.TRACK_TYPE_AUDIO, heard.player, text, heard::onManualTrack)
                        if (options.isEmpty()) Note(s.noTracks)
                        options.forEach { o ->
                            MenuRow(o.label, null, checked = o.selected) {
                                o.select()
                                onClose()
                            }
                        }
                    }
                    // O atalho do aspeto das legendas: cada linha passa à opção seguinte, sem fechar.
                    if (text) {
                        val values = SettingValues(prefs, null)
                        Section(null) {
                            listOf(SettingsCatalog.SUBTITLE_SIZE, SettingsCatalog.SUBTITLE_STYLE, SettingsCatalog.SUBTITLE_POSITION).forEach { setting ->
                                val choices = setting.phoneOptions(s)
                                val current = choices.indexOfFirst { it.first == setting.read(values) }.coerceAtLeast(0)
                                MenuRow(setting.title(s), choices[current].second) {
                                    vm.saveSetting(setting, choices[(current + 1) % choices.size].first)
                                }
                            }
                        }
                    }
                }
                // A proporção da imagem só neste canal (fica na memória dele, ver ChannelMemory); a de todos é nas
                // Definições, e escolher essa outra vez limpa a do canal.
                PlayerOption.ASPECT -> Section(option.label()) {
                    val channel = vm.playing.collectAsStateWithLifecycle().value
                    val list = vm.content.collectAsStateWithLifecycle().value?.playlist?.id
                    if (channel != null && list != null) {
                        val aspect = rememberChannelAspect(vm, list, channel.key, prefs.aspect)
                        listOf(Prefs.Aspect.FIT to s.aspectFit, Prefs.Aspect.ZOOM to s.aspectZoom, Prefs.Aspect.FILL to s.aspectFill).forEach { (value, label) ->
                            MenuRow(label, null, checked = aspect == value) {
                                vm.channelMemory.setAspect(list, channel.key, value, prefs.aspect)
                                onClose()
                            }
                        }
                    }
                }
                // Automático (a definição) ou uma qualidade fixa, até mudar de canal; por baixo, a que está a dar.
                PlayerOption.QUALITY -> {
                    val q = HlsQualityControl.now.collectAsStateWithLifecycle().value
                    Section(option.label()) {
                        if (q == null || q.options.isEmpty()) Note(s.noTracks)
                        q?.label?.let { Note(it) }
                        if (q != null && q.options.isNotEmpty()) {
                            MenuRow(s.auto, null, checked = q.selected < 0) {
                                HlsQualityControl.pin(-1)
                                onClose()
                            }
                            q.options.forEach { o ->
                                MenuRow(o.label, null, checked = q.selected == o.index) {
                                    HlsQualityControl.pin(o.index)
                                    onClose()
                                }
                            }
                        }
                    }
                }
                PlayerOption.BACKUP -> vm.playing.collectAsStateWithLifecycle().value?.let { channel ->
                    BackupSection(vm, channel) { failovers ->
                        onClose()
                        val data = vm.content.value ?: return@BackupSection
                        scope.launch { playback.core.playBackup(vm.backupStreams(data, channel, failovers)) }
                    }
                }
                PlayerOption.SLEEP -> Section(sleepAt?.let { s.sleepRemaining(minutesLeft(it, System.currentTimeMillis())) } ?: s.sleepTimer) {
                    MenuRow(s.subtitlesOff, null, checked = sleepAt == null) {
                        vm.setSleepTimer(null)
                        onClose()
                    }
                    listOf(15, 30, 45, 60, 90, 120).forEach { minutes ->
                        MenuRow("$minutes min", null) {
                            vm.setSleepTimer(minutes)
                            onClose()
                        }
                    }
                }
                // Só nesta sessão (até a app fechar); para ficar sempre, nas Definições.
                PlayerOption.BACKGROUND -> Section(option.label()) {
                    val session by vm.backgroundAudioSession.collectAsStateWithLifecycle()
                    ToggleRow(s.backgroundAudio, session ?: prefs.backgroundAudio, subtitle = s.backgroundAudioSub) { vm.setBackgroundAudioSession(it) }
                }
                PlayerOption.SEND_TV -> SendToTvSection(vm, onSent, onClose)
                PlayerOption.INFO -> StreamInfoSection(vm, playback.player, option.label())
                // Abre-se à parte (ver MobileApp), em ecrã inteiro.
                PlayerOption.TELETEXT -> {}
                PlayerOption.TEST -> ChannelTestSection(vm, playback.player, option.label())
            }
        }
    }
}

private const val CONTROLS_MS = 4_000L

/** O tempo entre dois toques seguidos, e que parte de cada lado do vídeo salta com eles. */
private const val DOUBLE_TAP_MS = 300L
private const val SIDE = 0.35f
private const val ZAP_DRAG_PX = 120f

/**
 * Os failovers do canal a dar (como o painel da TV, ver BackupChannelPanel): a lista numerada (tocar e manter tira um,
 * arrastar pela pega muda a ordem), "Juntar um canal" (uma página com a pesquisa e os sugeridos; um toque junta e volta),
 * "Experimentar agora" e "Voltar ao automático".
 */
@Composable
internal fun BackupSection(vm: AppViewModel, channel: Channel, mainId: String? = null, onTry: ((List<String>) -> Unit)?) {
    val s = LocalStrings.current
    val state = rememberBackupPanel(vm, channel, mainId)
    val choices = state.choices
    var adding by remember(channel.key) { mutableStateOf(false) }
    BackHandler(enabled = adding) { adding = false }
    Section(if (adding) s.backupAddChannel else s.backupChannel) {
        when {
            state.loading -> Note(s.backupChecking)
            choices == null -> Note(s.backupUnavailable((mainId ?: vm.content.value?.playlist?.id)?.let(vm::backupOf)?.name.orEmpty()))
            adding -> {
                MenuRow(s.backupChannel, null, icon = ItvIcons.Back) { adding = false }
                Field(s.backupChannelSearchAll, state.query, Modifier.padding(horizontal = 12.dp).padding(vertical = 8.dp)) { state.query = it }
                val list = if (state.query.isBlank()) state.suggested else state.results
                Note(if (state.query.isBlank()) s.backupSuggested else s.backupChannelResults)
                list.forEach { (c, fromMain) ->
                    val f = choices.failoverOf(c, fromMain)
                    val already = f in state.failovers
                    MenuRow(c.name, state.source(f, s), subtitle = s.backupAlreadyAdded.takeIf { already }) {
                        if (!already) state.toggle(f)
                        adding = false
                    }
                }
            }
            else -> {
                val failovers = state.failovers
                Note(if (failovers.isEmpty()) s.backupNoneNote(channel.name) else s.backupFailoversIntro(channel.name))
                failovers.forEachIndexed { i, f -> FailoverRow(state, choices, f, i, failovers.size, s) }
                MenuRow(s.backupAddChannel, null, icon = ItvIcons.Add) { adding = true }
                if (onTry != null && failovers.isNotEmpty()) MenuRow(s.backupChannelTry, null, icon = ItvIcons.Play) { onTry(failovers) }
                if (!state.automatic) MenuRow(s.backupResetAuto, null, icon = ItvIcons.Replay, subtitle = state.autoLabel(s), onClick = state::reset)
                if (failovers.isNotEmpty()) Note(s.backupFailoversHintPhone)
            }
        }
    }
}

/** Um failover: o número, o canal e a lista; manter carregado tira-o, a pega (≡) arrasta-o para cima ou para baixo. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FailoverRow(state: BackupPanelState, choices: AppViewModel.BackupChoices, f: String, index: Int, count: Int, s: Strings) {
    val c = choices.channelOf(f) ?: return
    val haptics = LocalHapticFeedback.current
    var drag by remember(f) { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(1) }
    // O índice muda a cada passo do arrasto: lido aqui dentro, o gesto continua com o valor certo.
    val current by rememberUpdatedState(index)
    Row(
        Modifier.fillMaxWidth()
            .onSizeChanged { rowHeight = it.height.coerceAtLeast(1) }
            .zIndex(if (drag != 0f) 1f else 0f)
            .graphicsLayer { translationY = drag }
            .background(if (drag != 0f) PhoneColors.Card else Color.Transparent)
            .menuClick(onMenu = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                state.remove(f)
            }) {}
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${index + 1}", color = ItvColors.TextFaint, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(26.dp))
        Column(Modifier.weight(1f)) {
            Text(c.name, color = ItvColors.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // O que se passou com esta fonte esta semana (ver SourceHistory).
            state.history(f, s)?.let { Text(it, color = ItvColors.TextFaint, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        Text(
            state.source(f, s), color = ItvColors.TextDim, fontSize = 12.sp, maxLines = 1,
            modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp)).background(ItvColors.Ink.copy(alpha = 0.08f)).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        Box(
            Modifier.size(48.dp).pointerInput(f) {
                detectVerticalDragGestures(
                    onDragEnd = { drag = 0f },
                    onDragCancel = { drag = 0f },
                ) { change, dy ->
                    change.consume()
                    drag += dy
                    // Meia linha para cima ou para baixo: troca com a vizinha (e a linha fica debaixo do dedo).
                    val step = when {
                        drag > rowHeight / 2f && current < count - 1 -> 1
                        drag < -rowHeight / 2f && current > 0 -> -1
                        else -> 0
                    }
                    if (step != 0) {
                        state.move(f, step)
                        drag -= step * rowHeight
                    }
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(ItvIcons.DragHandle, s.backupFailoversHintPhone, tint = ItvColors.TextFaint, modifier = Modifier.size(22.dp))
        }
    }
}

