package cc.slokker.itv.ui.mobile

import android.os.SystemClock
import cc.slokker.itv.ui.common.menuClick
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxScope
import androidx.lifecycle.compose.LifecycleStartEffect
import cc.slokker.itv.ui.player.rememberSecondPlayback
import cc.slokker.itv.ui.player.setAudible
import cc.slokker.itv.ui.player.extraStatus
import cc.slokker.itv.ui.player.engine.aspectOrNull
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.player.rememberTeletextAvailable
import cc.slokker.itv.ui.player.VideoView
import cc.slokker.itv.ui.player.RadioView
import cc.slokker.itv.ui.player.goatcore.HlsQualityControl
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.delay
import cc.slokker.itv.ui.player.engine.status
import cc.slokker.itv.data.at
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import cc.slokker.itv.ui.morph.BehindFailure
import cc.slokker.itv.ui.morph.RoomFit
import cc.slokker.itv.ui.morph.RoomHome
import cc.slokker.itv.ui.morph.RoomLayer
import cc.slokker.itv.ui.morph.numbersHere
import cc.slokker.itv.ui.tablet.Sample
import cc.slokker.itv.ui.tablet.StageState
import cc.slokker.itv.ui.tablet.rememberPictureShape
import kotlinx.coroutines.flow.first

/**
 * A imagem do canal a dar no telemóvel, com os botões por cima: a mesma em grande, em ecrã inteiro e no mini-leitor ([mini], onde é só a imagem). Quem a põe no
 * sítio é o [PhoneStage]; o dedo que a puxa, ou que muda de canal, é do [PhonePull].
 */
@Composable
internal fun VideoArea(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, state: StageState, pull: PhonePull, mini: Boolean, fullscreen: Boolean, pip: Boolean, onPip: (() -> Unit)?,
    /** Ao alto: o canal passa ao mini-leitor, no ecrã inicial, ou, como puxando-o para baixo, na página de onde se veio (para um leitor de ecrã). */
    onBack: () -> Unit, onMinimize: () -> Unit,
    onGuide: () -> Unit, onChannels: () -> Unit, onOption: (PlayerOption) -> Unit, onFullscreen: () -> Unit,
    /** As escolhas que afastam a imagem, e até onde ela se pode afastar (ao alto elas ficam por baixo, ver MobileApp). */
    room: RoomHome,
    /** Os canais extra ficam abertos ao sair daqui: num tablet, a janela passou a ter espaço para o outro desenho. */
    keepExtras: () -> Boolean = { false },
    /** O canal não abre, e a ilha está a dizê-lo. */
    failing: Boolean,
    /** A dar na TV: sai daqui. */
    onSent: () -> Unit,
) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val seek = rememberPlayerSeek(vm, channel, playback)
    LaunchedEffect(state.controls, state.touched, channel.key, seek.scrub, state.held) {
        if (state.controls && seek.scrub == null && !state.held) {
            delay(CONTROLS_MS)
            state.controls = false
        }
    }
    // No mini-leitor não há botões; de volta em grande, aparecem quando a imagem lá chegar (escrevê-los pelo caminho parava-a).
    LaunchedEffect(mini) {
        if (mini) state.controls = false else {
            snapshotFlow { pull.near }.first { !it }
            state.show()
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
    // Numa janela pequena (PiP do sistema, ou o mini-leitor) só cabe um: o segundo fecha (e liberta a ligação dele), como ao sair da app.
    LaunchedEffect(pip, mini) { if (pip || mini) vm.closeExtras() }
    // Mudou de forma: o que estava ao lado (ou por baixo) da imagem já não é ali.
    LaunchedEffect(fullscreen, second != null, pip, mini) { room.close() }
    SideEffect {
        pull.channel = { step ->
            ZapTrace.key(what = "swipe")
            if (latestFocusSecond) vm.zapExtra(0, step) else vm.zap(step)
        }
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shape = rememberPictureShape(playback.core.player)
    val density = LocalDensity.current
    val fit = remember(room, size, fullscreen, second != null, shape, rtl, density) {
        val stage = Rect(Offset.Zero, size.toSize())
        // Deitado, sozinha, conta a imagem e não as barras pretas à volta dela.
        val width = if (fullscreen && second == null) minOf(stage.width, stage.height * shape) else stage.width
        val height = if (fullscreen && second == null) width / shape else stage.height
        RoomFit(room, stage, Rect(Offset(stage.center.x - width / 2, stage.center.y - height / 2), Size(width, height)), rtl, with(density) { 22.dp.toPx() }, upright = !fullscreen)
    }
    Sample(room, playback.view)
    LifecycleStartEffect(Unit) { onStopOrDispose { if (!keepExtras()) vm.closeExtras() } }
    Box(
        Modifier
            .fillMaxSize()
            .then(if (second == null && !pip && !mini) Modifier.numbersHere() else Modifier)
            .onSizeChanged { size = it }
            .background(Color.Black)
            .then(if (mini) Modifier.clearAndSetSemantics { } else Modifier.semantics {
                contentDescription = playback.shown.channel.name
                if (!fullscreen) customActions = listOf(CustomAccessibilityAction(s.minimizePlayer) { onMinimize(); true })
            })
            .pointerInput(Unit) { detectTapGestures { at -> tapped(at.x / this.size.width) } },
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
                    // continua com o ecrã bloqueado), e o mini-leitor também.
                    it.keepScreenOn = (playback.playing || playback.buffering) && !playback.radio && !mini
                },
                modifier = Modifier.fillMaxSize(),
            )
            playback.freeze?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            // Uma rádio: o logótipo, o nome e o programa no lugar da imagem preta.
            if (playback.radio && playback.failure == null) {
                RadioView(playback.shown.channel, playback.programme, playing = playback.playing, compact = !fullscreen || second != null)
            }
            BehindFailure(vm, channel, failing)
        }
        Tiles(across = fullscreen, Modifier.fillMaxSize().makesRoom(fit) { size.toSize() }) {
            Tile(Modifier, audible = !focusSecond, onFocus = { focusSecond = false }, content = main)
            if (second != null) {
                Tile(Modifier, audible = focusSecond, onFocus = { focusSecond = true }) {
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
        }
        // (A abrir, a voltar a ligar ou sem abrir di-lo a ilha; na janela pequena do sistema, que não a tem, roda um anel.)
        if (pip && !playback.ready) Spinner(Modifier.align(Alignment.Center))
        if (state.controls && !pip && !mini) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = pull.hud }) {
                // O vídeo escurece um pouco, para os botões se verem mesmo num vídeo claro.
                Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.18f)))
                PhoneHud(
                    vm, channel, playback, seek, state, fullscreen, second?.engine, room,
                    PhoneHudActions(
                        onBack = if (fullscreen) onFullscreen else onBack, onFullscreen = onFullscreen, onPip = onPip, onGuide = onGuide, onChannels = onChannels, onOption = onOption,
                        onSent = onSent, onCloseSecond = { vm.closeExtras() },
                    ),
                )
            }
        }
        if (fullscreen && !pip) RoomLayer(room)
    }
}

/** Um canal ou dois, um por cima do outro ou lado a lado ([across]). O primeiro é sempre a mesma vista: abrir, fechar ou deitar o segundo não lhe mexe. */
@Composable
private fun Tiles(across: Boolean, modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { tiles, constraints ->
    val gap = 2.dp.roundToPx() * (tiles.size - 1)
    val width = if (across) (constraints.maxWidth - gap) / tiles.size else constraints.maxWidth
    val height = if (across) constraints.maxHeight else (constraints.maxHeight - gap) / tiles.size
    val placed = tiles.map { it.measure(Constraints.fixed(width, height)) }
    layout(constraints.maxWidth, constraints.maxHeight) {
        placed.forEachIndexed { i, tile -> if (across) tile.placeRelative(i * (width + gap), 0) else tile.place(0, i * (height + gap)) }
    }
}

/** A imagem de um telemóvel (ela toda, com o tamanho [whole]) a afastar-se, para dar lugar às escolhas. */
private fun Modifier.makesRoom(fit: RoomFit, whole: () -> Size): Modifier = graphicsLayer {
    val rect = Rect(Offset.Zero, whole())
    val now = fit.place(rect)
    if (now == rect || rect.isEmpty) return@graphicsLayer
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = now.width / rect.width
    scaleY = now.height / rect.height
    translationX = now.left
    translationY = now.top
    clip = true
    fit.window(rect)?.let { shape = it }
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
            (it != PlayerOption.TELETEXT || teletext) && (it != PlayerOption.SEND_TV || !desktop && playback.shown.channel.listed)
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

private const val CONTROLS_MS = 4_000L

/** O tempo entre dois toques seguidos, e que parte de cada lado do vídeo salta com eles. */
private const val DOUBLE_TAP_MS = 300L
private const val SIDE = 0.35f

/**
 * Os failovers de um canal, nas Definições (os do canal a dar são da ilha, ver SourcesPopup): a lista numerada (tocar e manter tira um,
 * arrastar pela pega muda a ordem), "Juntar um canal" (uma página com a pesquisa e os sugeridos; um toque junta e volta) e "Voltar ao
 * automático".
 */
@Composable
internal fun BackupSection(vm: AppViewModel, channel: Channel, mainId: String) {
    val s = LocalStrings.current
    val state = rememberBackupPanel(vm, channel, mainId)
    val choices = state.choices
    var adding by remember(channel.key) { mutableStateOf(false) }
    BackHandler(enabled = adding) { adding = false }
    Section(if (adding) s.backupAddChannel else s.backupChannel) {
        when {
            state.loading -> Note(s.backupChecking)
            choices == null -> Note(s.backupUnavailable(vm.backupOf(mainId)?.name.orEmpty()))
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

