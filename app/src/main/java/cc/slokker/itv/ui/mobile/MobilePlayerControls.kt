package cc.slokker.itv.ui.mobile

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
import android.view.HapticFeedbackConstants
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.media3.common.C
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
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
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.ui.player.HudLogo
import cc.slokker.itv.ui.player.BackupPanelState
import cc.slokker.itv.ui.player.rememberBackupPanel
import cc.slokker.itv.data.ChannelMatch
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.player.engine.rememberChannelAspect
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.player.TuningPill
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.player.rememberTeletextAvailable
import cc.slokker.itv.ui.player.VideoView
import cc.slokker.itv.ui.player.PictureSaver
import cc.slokker.itv.ui.player.RadioView
import androidx.media3.common.Player
import cc.slokker.itv.ui.player.PlaybackSpeed
import cc.slokker.itv.ui.player.Timeshift
import cc.slokker.itv.ui.player.behindLabel
import cc.slokker.itv.ui.player.rememberStreamState
import cc.slokker.itv.ui.player.trackOptions
import cc.slokker.itv.ui.player.goatcore.HlsQualityControl
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import cc.slokker.itv.data.Catchup
import cc.slokker.itv.ui.theme.tabular
import androidx.tv.material3.LocalTextStyle
import cc.slokker.itv.ui.player.engine.titleCard
import cc.slokker.itv.ui.player.engine.status
import cc.slokker.itv.ui.common.formatDuration
import cc.slokker.itv.data.at
import cc.slokker.itv.data.after
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.player.engine.ZapTrace
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.shape.RoundedCornerShape

@Composable
internal fun VideoArea(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, fullscreen: Boolean, pip: Boolean, onPip: (() -> Unit)?,
    onGuide: () -> Unit, onChannels: () -> Unit, onOption: (PlayerOption) -> Unit, onFullscreen: () -> Unit,
) {
    val s = LocalStrings.current
    val view = LocalView.current
    var controls by remember { mutableStateOf(true) }
    var touched by remember { mutableStateOf(0) }
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val activeRecordings by vm.activeRecordings.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var seekDelta by remember { mutableStateOf(0L) }
    var seekBase by remember { mutableStateOf(0L) }
    var seekJob by remember { mutableStateOf<Job?>(null) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var tick by remember { mutableStateOf(0) }
    val epg = rememberEpg(channel, vm::cachedEpg, vm::epgFor)
    val liveEntry = { now: Long -> vm.programmes(channel, epg).at(now) }
    val ts = playback.timeshift
    // Em direto, as posições contam-se desde o início do programa a dar (ou desde agora, sem guia).
    fun liveBase(now: Long) = liveEntry(now)?.startMs ?: now
    /** Em direto: quanto [target] fica atrás do direto, se for a pausa do direto (no disco) a lá chegar; senão null (catch-up). */
    fun tsBehind(target: Long): Long? {
        if (vm.catchup.value != null || !ts.available) return null
        val now = System.currentTimeMillis()
        val behind = now - liveBase(now) - target
        val entry = liveEntry(now)
        // Mais atrás do que o disco guarda: o catch-up do programa, se houver.
        return if (behind <= ts.windowMs || entry == null || !vm.canCatchup(channel, entry)) behind.coerceIn(0L, ts.windowMs) else null
    }
    // Salta dentro do stream quando o player deixa; senão reabre-se nessa posição.
    fun seeksInStream(cu: Catchup, target: Long) =
        target >= cu.positionAt(playback.archiveStart, 0) && playback.player.isCurrentMediaItemSeekable
    // Onde um salto vai mesmo parar: os últimos minutos ainda não estão no arquivo do servidor, e o servidor só abre
    // em minutos certos (a avançar vai para o seguinte, senão ficava no mesmo sítio; a recuar, para o início desse minuto).
    fun landing(target: Long, position: Long): Long {
        val cu = vm.catchup.value
        if (cu == null) {
            val wanted = target.coerceAtMost(position - Catchup.MIN_AGE_MS - SEEK_MS).coerceAtLeast(0)
            val start = liveEntry(System.currentTimeMillis())?.startMs ?: return wanted
            return (wanted - (start + wanted) % 60_000).coerceAtLeast(0)
        }
        val wanted = target.coerceAtLeast(0)
        if (seeksInStream(cu, wanted)) return wanted
        val extra = (cu.startMs + wanted) % 60_000
        return (if (wanted > position) wanted + (60_000 - extra) % 60_000 else wanted - extra).coerceAtLeast(0)
    }
    fun goTo(target: Long, position: Long) {
        val cu = vm.catchup.value
        tsBehind(target)?.let {
            ts.seekBehind(playback.player, it)
            return
        }
        if (cu == null) {
            val entry = liveEntry(System.currentTimeMillis())
            if (entry != null && target < position - 5_000) vm.playCatchup(channel, entry, landing(target, position))
            return
        }
        if (seeksInStream(cu, target)) {
            playback.player.seekTo(target - cu.positionAt(playback.archiveStart, 0))
        } else {
            vm.seekCatchup(landing(target, position))
        }
    }
    // Vários toques seguidos somam-se, e só depois se pede a posição nova: cada pedido reabre o stream.
    fun seek(delta: Long, position: Long) {
        if (seekDelta == 0L) seekBase = position
        seekDelta += delta
        touched++
        seekJob?.cancel()
        seekJob = scope.launch {
            delay(SEEK_DEBOUNCE_MS)
            val target = seekBase + seekDelta
            seekDelta = 0
            goTo(target, seekBase)
        }
    }
    LaunchedEffect(controls, touched, channel.key, scrub) {
        if (controls && scrub == null) {
            delay(CONTROLS_MS)
            controls = false
        }
    }
    // O segundo canal (como no iPhone): só em ecrã dividido, um por cima do outro ao alto e lado a lado deitado.
    val extras by vm.extras.collectAsStateWithLifecycle()
    val second = extras.firstOrNull()?.takeIf { !pip }
    val streamFormat by vm.streamFormat.collectAsStateWithLifecycle()
    /** O som (e o deslizar para mudar de canal) estão no segundo canal. */
    var focusSecond by remember { mutableStateOf(false) }
    val latestFocusSecond by rememberUpdatedState(focusSecond && second != null)
    var picking by remember { mutableStateOf(false) }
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
    LifecycleStartEffect(Unit) { onStopOrDispose { vm.closeExtras() } }
    LaunchedEffect(controls) {
        while (controls) {
            delay(1_000)
            tick++
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { controls = !controls; touched++ } }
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
                        detectTapGestures {
                            if (second != null && !audible) {
                                onFocus()
                                controls = true
                            } else {
                                controls = !controls
                            }
                            touched++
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
            controls && !pip -> {}
            playback.freeze != null -> Spinner(Modifier.align(Alignment.Center))
            // A abrir: que está a carregar, e o quê (a voltar a ligar diz-o a pílula, mais abaixo).
            !playback.ready && playback.reconnects == 0 -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Spinner()
                Text(s.loadingPlaylist(channel.name), color = ItvColors.TextDim, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }
        // A gravar: um ponto vermelho com "REC" no canto (também por cima dos botões).
        if (activeRecordings.isNotEmpty() && !pip) {
            Row(
                Modifier.align(Alignment.TopStart).padding(10.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(PhoneColors.LiveRed))
                Spacer(Modifier.width(6.dp))
                Text(s.recBadge, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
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
            Dialog(onDismissRequest = { if (!picker.back()) { picking = false; picker.reset() } }) {
                PhoneSecondPicker(
                    vm = vm,
                    state = picker,
                    replacing = if (second != null) 0 else null,
                    onPick = { content, ch, group ->
                        vm.openExtra(content, ch, group, if (second != null) 0 else null)
                        picking = false
                        picker.reset()
                    },
                    modifier = Modifier.heightIn(max = 560.dp),
                )
            }
        }
        if (controls && !pip) {
            // O vídeo escurece um pouco, para os botões se verem mesmo num vídeo claro.
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.28f)))
            // Em ecrã inteiro, em cima: sair dele, a hora e a janela pequena.
            if (fullscreen) {
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)))
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ControlButton(ItvIcons.FullscreenExit, Modifier.size(40.dp).clip(CircleShape).background(PhoneColors.HudButton), onClick = onFullscreen)
                    Spacer(Modifier.weight(1f))
                    Text(formatTime(System.currentTimeMillis()), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp), style = LocalTextStyle.current.tabular)
                    SecondButtons(second != null, onAdd = { picking = true }, onClose = { vm.closeExtras() })
                    onPip?.let { ControlButton(ItvIcons.Pip, Modifier.size(40.dp).clip(CircleShape).background(PhoneColors.HudButton), onClick = it) }
                }
            } else {
                // Ao alto: os botões do segundo canal no canto de cima.
                Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondButtons(second != null, onAdd = { picking = true }, onClose = { vm.closeExtras() })
                }
            }
            Box(Modifier.align(if (fullscreen) Alignment.Center else BiasAlignment(0f, -0.3f))) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Em direto, recua-se para o catch-up do programa a dar; à frente do direto não há nada.
                    val cu = catchup
                    val live = if (cu == null) liveEntry(System.currentTimeMillis()) else null
                    val canSeek = cu != null || (cu == null && ts.available) || (live != null && vm.canCatchup(channel, live))
                    fun position(): Long {
                        if (cu != null) return cu.positionAt(playback.archiveStart, playback.player.currentPosition)
                        val now = System.currentTimeMillis()
                        return now - (if (ts.available) ts.behindMs else 0L) - liveBase(now)
                    }
                    if (canSeek) SeekButton(forward = false) { seek(-SEEK_MS, position()) }
                    // A abrir, a pausa não faz nada: fica o indicador no lugar dela, sem mexer nos outros botões.
                    if (playback.failure == null && (!playback.ready || playback.freeze != null)) {
                        Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
                            Spinner()
                        }
                    } else {
                        ControlButton(if (playback.playing) ItvIcons.Pause else ItvIcons.Play, Modifier.size(60.dp).clip(CircleShape).background(PhoneColors.HudButton)) {
                            when {
                                // Não arrancou: tenta outra vez desde o primeiro formato (o OK da TV).
                                playback.failure != null -> playback.core.retry()
                                playback.playing -> playback.player.pause()
                                // Parado pela sessão de media (sem pausa do direto): volta a abrir no direto.
                                playback.player.playbackState == Player.STATE_IDLE -> playback.core.onStart()
                                // Pausa do direto: continua de onde parou (o disco continuou a gravar).
                                cu == null -> ts.resume(playback.player)
                                else -> playback.player.play()
                            }
                            touched++
                        }
                    }
                    if (canSeek) SeekButton(forward = true, enabled = cu != null || ts.shifted) { seek(SEEK_MS, position()) }
                }
                // Por cima dos botões, sem os mexer.
                if (seekDelta != 0L) {
                    val target = seekBase + seekDelta
                    val goesLive = catchup?.let { target >= (System.currentTimeMillis() - it.startMs - Catchup.MIN_AGE_MS).coerceAtMost(it.durationMs) } == true
                    val behind = tsBehind(target)
                    Text(
                        when {
                            behind != null -> if (behind <= Timeshift.LIVE_SNAP_MS) s.playerGoLive else behindLabel(behind)
                            goesLive -> s.playerGoLive
                            else -> "→ ${formatDuration(landing(target, seekBase))}"
                        },
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.align(Alignment.TopCenter).offset(y = (-30).dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }
            // Em baixo, como o HUD da TV: logótipo, canal, programa, horas, o seguinte e a barra larga.
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, ItvColors.Background.copy(alpha = 0.6f), ItvColors.Background.copy(alpha = 0.92f))))
                    .then(if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)) else Modifier)
                    .padding(start = if (fullscreen) 24.dp else 12.dp, end = if (fullscreen) 24.dp else 8.dp, top = if (fullscreen) 60.dp else 34.dp, bottom = if (fullscreen) 14.dp else 2.dp),
            ) {
                tick
                val now = System.currentTimeMillis()
                val cu = catchup
                val entry = if (cu == null) liveEntry(now) else null
                val programme = cu?.let { EpgEntry(it.title, it.startMs, it.endMs) } ?: entry
                val next = if (cu == null) vm.programmes(channel, epg).after(entry, now) else null
                Row(verticalAlignment = Alignment.Bottom) {
                    if (prefs.showLogos) {
                        HudLogo(channel, Modifier.size(if (fullscreen) 92.dp else 56.dp, if (fullscreen) 52.dp else 32.dp))
                        Spacer(Modifier.width(if (fullscreen) 16.dp else 10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        if (fullscreen) {
                            Text(
                                (if (prefs.showNumbers) "${channel.num}  " else "") + channel.name + if (vm.isFavorite(channel)) "  ★" else "",
                                color = ItvColors.TextDim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            programme?.title ?: channel.name, color = Color.White, fontSize = if (fullscreen) 22.sp else 16.sp, fontWeight = FontWeight.ExtraBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (programme != null) {
                            val left = if (cu == null) " · " + s.minutesLeft(programme.minutesLeft(now)) else ""
                            Text("${formatTime(programme.startMs)} — ${formatTime(programme.endMs)}$left", color = ItvColors.TextDim, fontSize = if (fullscreen) 13.sp else 12.sp, maxLines = 1)
                        }
                    }
                    if (fullscreen && next != null) {
                        Spacer(Modifier.width(20.dp))
                        Column(Modifier.widthIn(max = 220.dp), horizontalAlignment = Alignment.End) {
                            Text(s.next(formatTime(next.startMs)), color = ItvColors.TextDim, fontSize = 11.sp)
                            Text(next.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (!fullscreen) ControlButton(ItvIcons.Fullscreen, Modifier.size(38.dp).clip(CircleShape).background(PhoneColors.HudButton), onClick = onFullscreen)
                }
                // Onde vai e quanto dura: o catch-up, ou o programa a dar. Em direto, só se pode arrastar se houver catch-up.
                val duration = cu?.durationMs ?: entry?.let { it.endMs - it.startMs }
                if (duration != null && duration > 0) {
                    val position = when {
                        cu != null && playback.ready -> cu.positionAt(playback.archiveStart, playback.player.currentPosition)
                        cu != null -> cu.positionMs
                        // Na pausa do direto, o ponto fica onde está o que se vê.
                        else -> now - entry!!.startMs - (if (ts.available) ts.behindMs else 0L)
                    }
                    val fraction = scrub ?: (position.toFloat() / duration).coerceIn(0f, 1f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // No catch-up conta onde vai; em direto, as horas já estão por cima.
                        if (cu != null) Text(formatDuration((fraction * duration).toLong()), color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp), style = LocalTextStyle.current.tabular)
                        if (cu == null && ts.shifted && scrub == null) {
                            Text(behindLabel(ts.behindMs), color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp), style = LocalTextStyle.current.tabular)
                        }
                        PlayerBar(
                            fraction, seekable = cu != null || ts.available || vm.canCatchup(channel, entry!!),
                            onChange = { scrub = it; touched++ },
                            onEnd = {
                                val target = ((scrub ?: fraction) * duration).toLong()
                                scrub = null
                                touched++
                                seekJob?.cancel()
                                seekDelta = 0
                                goTo(target, position)
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (cu != null) Text(formatDuration(duration), color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp), style = LocalTextStyle.current.tabular)
                    }
                }
                if (fullscreen) {
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Num ecrã estreito (ou com textos compridos) as pílulas deslizam; os botões da direita ficam.
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LiveButton(catchup == null && !ts.shifted, behind = behindLabel(ts.behindMs).takeIf { catchup == null }) { if (catchup != null) vm.exitCatchup() else ts.goLive(playback.player) }
                            // Catch-up ou atrás do direto: a velocidade (1× → 1,25× → 1,5× → 2×).
                            if (catchup != null || ts.shifted) HudPill(ItvIcons.Replay, "${s.playbackSpeed} ${PlaybackSpeed.label(playback.speed, s)}") { playback.speed = PlaybackSpeed.next(playback.speed); touched++ }
                            HudPill(ItvIcons.Calendar, s.tabGuide, onClick = onGuide)
                            HudPill(if (vm.isFavorite(channel)) ItvIcons.Star else ItvIcons.StarOutline, s.favorite) {
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                vm.toggleFavorite(channel)
                                touched++
                            }
                            HudPill(ItvIcons.Channels, s.searchChannels, onClick = onChannels)
                            val recording = activeRecordings.any { vm.recordingOf(channel)?.info?.id == it.info.id }
                            if (recording) {
                                HudPill(ItvIcons.Stop, s.stopRecording) { vm.stopRecording(channel); touched++ }
                            } else if (catchup == null && ts.available) {
                                HudPill(ItvIcons.Record, s.record) { vm.recordNow(channel, ts.feed); touched++ }
                            }
                        }
                        // O que estava no "mais": cada um no seu botão.
                        // O canal de reserva só no direto, numa lista com reserva.
        val backup = catchup == null && vm.content.collectAsStateWithLifecycle().value?.playlist?.id?.let(vm::backupOf) != null
        val quality = hlsQualityShown()
        // Uma rádio já continua em segundo plano: o "Ouvir em segundo plano" é para os canais com imagem.
        val teletext = rememberTeletextAvailable(playback.player)
        PlayerOption.entries.filter { (it != PlayerOption.BACKUP || backup) && (it != PlayerOption.QUALITY || quality) && (it != PlayerOption.BACKGROUND || !playback.radio) && (it != PlayerOption.TELETEXT || teletext) }.forEach { option ->
                            ControlButton(option.icon, Modifier.size(40.dp).clip(CircleShape).background(PhoneColors.HudButton)) { onOption(option); touched++ }
                        }
                    }
                }
            }
        }
    }
}

/** Um botão com texto por cima do vídeo (ecrã inteiro). */
@Composable
private fun HudPill(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(PhoneColors.HudButton).clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}


/** O botão do direto: em direto só avisa; em catch-up ou na pausa do direto, volta ([behind]: quanto vai atrás). */
@Composable
private fun LiveButton(live: Boolean, behind: String? = null, onClick: () -> Unit) {
    val s = LocalStrings.current
    Row(
        Modifier.clip(CircleShape).background(if (live) Color.Transparent else Color.White.copy(alpha = 0.16f)).clickable(enabled = !live, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (live) PhoneColors.LiveRed else Color.White.copy(alpha = 0.6f)))
        Spacer(Modifier.width(6.dp))
        Text(if (live) s.playerLive else s.playerGoLive, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (!live && behind != null) {
            Text("  $behind", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, style = LocalTextStyle.current.tabular)
        }
    }
}

/** A barra de progresso do leitor, para arrastar. */
@Composable
private fun PlayerBar(progress: Float, seekable: Boolean, onChange: (Float) -> Unit, onEnd: () -> Unit, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current.brush
    val change by rememberUpdatedState(onChange)
    val end by rememberUpdatedState(onEnd)
    Box(
        modifier.height(30.dp).then(
            if (!seekable) Modifier else Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    change((down.position.x / size.width).coerceIn(0f, 1f))
                    while (true) {
                        val pointer = awaitPointerEvent().changes.first()
                        pointer.consume()
                        if (!pointer.pressed) break
                        change((pointer.position.x / size.width).coerceIn(0f, 1f))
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


/** Recuar ou avançar 30 segundos, ao lado do botão de pausa. */
@Composable
private fun SeekButton(forward: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f)
    Box(Modifier.size(52.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(ItvIcons.Replay, null, tint = tint, modifier = Modifier.size(34.dp).graphicsLayer { if (forward) scaleX = -1f })
        Text("30", color = tint, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}

/** O que se escolhe no canal a dar, cada um no seu botão. */
internal enum class PlayerOption(val icon: ImageVector) { AUDIO(ItvIcons.Audio), SUBTITLES(ItvIcons.Subtitles), ASPECT(ItvIcons.Aspect), QUALITY(ItvIcons.Tune), BACKUP(ItvIcons.SwapPlaylist), SLEEP(ItvIcons.Sleep), BACKGROUND(ItvIcons.Headset), SEND_TV(ItvIcons.Tv), INFO(ItvIcons.Graph), TELETEXT(ItvIcons.Teletext), TEST(ItvIcons.Info) }

/** O botão da qualidade só num HLS com mais de uma (ver HlsQualityControl). */
@Composable
private fun hlsQualityShown(): Boolean = HlsQualityControl.now.collectAsStateWithLifecycle().value?.options?.isNotEmpty() == true

@Composable
private fun PlayerOption.label(): String {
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
internal fun PlayerOptionsSheet(vm: AppViewModel, playback: MobilePlayback, option: PlayerOption, onSent: () -> Unit = {}, onClose: () -> Unit) {
    val s = LocalStrings.current
    val tracks = rememberStreamState(playback.player).tracks
    val sleepAt by vm.sleepAt.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().background(PhoneColors.Scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = 560.dp)
                .clip(PhoneShapes.Sheet).background(PhoneColors.Sheet)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (option) {
                PlayerOption.AUDIO, PlayerOption.SUBTITLES -> {
                    val text = option == PlayerOption.SUBTITLES
                    Section(option.label()) {
                        val options = trackOptions(tracks, if (text) C.TRACK_TYPE_TEXT else C.TRACK_TYPE_AUDIO, playback.player, text, playback.core::onManualTrack)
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

/** Os botões do segundo canal: abrir um ([open] false), ou mudá-lo e fechá-lo. */
@Composable
private fun SecondButtons(open: Boolean, onAdd: () -> Unit, onClose: () -> Unit) {
    val m = Modifier.size(40.dp).clip(CircleShape).background(PhoneColors.HudButton)
    if (!open) {
        ControlButton(ItvIcons.Split, m, onClick = onAdd)
    } else {
        ControlButton(ItvIcons.SwapPlaylist, m, onClick = onAdd)
        ControlButton(ItvIcons.Close, m, onClick = onClose)
    }
}

/** Por baixo do vídeo, numa fila que desliza: direto (ou voltar a ele), guia, favorito, áudio, legendas, temporizador e a janela pequena. */
@Composable
internal fun PlayerActions(vm: AppViewModel, channel: Channel, playback: MobilePlayback, onGuide: () -> Unit, onPip: (() -> Unit)?, onOption: (PlayerOption) -> Unit) {
    val s = LocalStrings.current
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val rows = rememberRowState(vm)
    val sleepAt by vm.sleepAt.collectAsStateWithLifecycle()
    val activeRecordings by vm.activeRecordings.collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Atrás do direto (catch-up ou a pausa do direto): o botão volta a ele.
        val ts = playback.timeshift
        LiveButton(catchup == null && !ts.shifted, behind = behindLabel(ts.behindMs).takeIf { catchup == null }) { if (catchup != null) vm.exitCatchup() else ts.goLive(playback.player) }
        if (catchup != null || ts.shifted) ActionPill(ItvIcons.Replay, "${s.playbackSpeed} ${PlaybackSpeed.label(playback.speed, s)}") { playback.speed = PlaybackSpeed.next(playback.speed) }
        ActionPill(ItvIcons.Calendar, s.tabGuide, onClick = onGuide)
        val favorite = rows.isFavorite(channel)
        ActionPill(if (favorite) ItvIcons.Star else ItvIcons.StarOutline, s.favorite, tint = if (favorite) PhoneColors.FavoriteGold else ItvColors.Text) { vm.toggleFavorite(channel) }
        // Com um PIN definido: este canal passa a pedi-lo ao abrir. Tirar o bloqueio pede o PIN.
        val prefs by vm.prefs.collectAsStateWithLifecycle()
        if (prefs.pinHash != null) {
            val locked = vm.isChannelLockedSetting(channel)
            ActionPill(ItvIcons.Lock, s.lockChannel, tint = if (locked) LocalAccent.current.start else ItvColors.Text) {
                if (!locked) vm.toggleChannelLock(channel) else vm.askToRemoveLock(channel)
            }
        }
        // Gravar o programa a dar (pelo anel da pausa do direto), ou parar a gravação deste canal.
        val recording = activeRecordings.isNotEmpty() && vm.recordingOf(channel) != null
        if (recording) {
            ActionPill(ItvIcons.Stop, s.stopRecording, tint = PhoneColors.LiveRed) { vm.stopRecording(channel) }
        } else if (catchup == null && ts.available) {
            ActionPill(ItvIcons.Record, s.record, tint = PhoneColors.LiveRed) { vm.recordNow(channel, ts.feed) }
        }
        val quality = hlsQualityShown()
        val background = playback.backgroundAudio
        val teletext = rememberTeletextAvailable(playback.player)
        PlayerOption.entries.filter { (it != PlayerOption.QUALITY || quality) && (it != PlayerOption.BACKGROUND || !playback.radio) && (it != PlayerOption.TELETEXT || teletext) }.forEach { option ->
            // Com o temporizador ligado, o botão diz quanto falta.
            val label = if (option == PlayerOption.SLEEP && sleepAt != null) "${minutesLeft(sleepAt!!, System.currentTimeMillis())} min" else option.label()
            val lit = (option == PlayerOption.SLEEP && sleepAt != null) || (option == PlayerOption.BACKGROUND && background)
            ActionPill(option.icon, label, tint = if (lit) LocalAccent.current.start else ItvColors.Text) { onOption(option) }
        }
        // A imagem do canal (sem os botões nem as legendas da app) para as Imagens do telemóvel.
        if (!playback.radio) {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            ActionPill(ItvIcons.Camera, s.savePicture) {
                scope.launch { vm.showToast(if (PictureSaver.save(context, playback.view, playback.player, channel.name)) s.pictureSaved else s.pictureSaveFailed) }
            }
        }
        onPip?.let { ActionPill(ItvIcons.Pip, "PiP", onClick = it) }
    }
}

@Composable
private fun ActionPill(icon: ImageVector, label: String, tint: Color = ItvColors.Text, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(PhoneColors.Card).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = ItvColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** O programa seguinte do canal a dar, com o lembrete (o que está a dar já se vê no vídeo e na lista). */
@Composable
internal fun NextUp(vm: AppViewModel, channel: Channel) {
    val s = LocalStrings.current
    val accent = LocalAccent.current
    val now = rememberNow()
    val epg = rememberEpg(channel, vm::cachedEpg, vm::epgFor)
    val entries = remember(epg, channel.key) { vm.programmes(channel, epg) }
    val rows = rememberRowState(vm)
    val current = entries.at(now)
    val next = entries.after(current, now) ?: return
    val reminded = rows.reminded(channel, next)
    Row(
        Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 4.dp).fillMaxWidth().clip(PhoneShapes.List).background(PhoneColors.Card)
            .clickable { vm.toggleReminder(channel, next) }.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(s.next(formatTime(next.startMs)), color = ItvColors.TextFaint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(10.dp))
        Text(next.title, color = ItvColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(ItvIcons.Bell, s.setReminder, tint = if (reminded) accent.start else ItvColors.TextFaint, modifier = Modifier.padding(start = 8.dp).size(18.dp))
    }
}


private const val CONTROLS_MS = 4_000L
private const val SEEK_MS = 30_000L
private const val SEEK_DEBOUNCE_MS = 700L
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
            .combinedClickable(onClick = {}, onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                state.remove(f)
            })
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
            modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 8.dp, vertical = 2.dp),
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

