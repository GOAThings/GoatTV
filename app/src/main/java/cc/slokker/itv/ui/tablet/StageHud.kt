package cc.slokker.itv.ui.tablet

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Catchup
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.after
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.playback.HudButton
import cc.slokker.itv.playback.HudRules
import cc.slokker.itv.playback.HudState
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.LocalCorners
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PlayerOption
import cc.slokker.itv.ui.mobile.PlayerSeek
import cc.slokker.itv.ui.mobile.SeekRow
import cc.slokker.itv.ui.mobile.Spinner
import cc.slokker.itv.ui.mobile.label
import cc.slokker.itv.ui.mobile.pauseOrResume
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.morph.BarMenu
import cc.slokker.itv.ui.morph.GrowMenu
import cc.slokker.itv.ui.morph.LocalMorph
import cc.slokker.itv.ui.morph.MorphPage
import cc.slokker.itv.ui.morph.RoomMenu
import cc.slokker.itv.ui.morph.audioPage
import cc.slokker.itv.ui.morph.picturePage
import cc.slokker.itv.ui.morph.qualityPage
import cc.slokker.itv.ui.morph.sourcesPage
import cc.slokker.itv.ui.morph.subtitlesPage
import cc.slokker.itv.ui.player.HdrType
import cc.slokker.itv.ui.player.HudLogo
import cc.slokker.itv.ui.player.NetGraph
import cc.slokker.itv.ui.player.behindLabel
import cc.slokker.itv.ui.player.channelsLabel
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.player.rememberStreamState
import cc.slokker.itv.ui.player.selectedFormat
import cc.slokker.itv.ui.state.PlaybackState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * O HUD dos computadores e dos tablets, o mesmo das TVs e dos telemóveis (ver HudRules): em ecrã inteiro o canal em grande com o
 * programa por baixo, a barra do programa, a de vidro com os botões e, ao pedi-los, os canais por baixo dela. Fora do ecrã inteiro
 * o canal já está escrito por baixo da imagem: ficam só as duas barras. Aparece ao mexer o rato ou com um toque. Por cima da
 * imagem tudo é branco, em todas as cores da app.
 */
@Composable
internal fun StageHud(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, extras: List<PlaybackState.SecondView>, heard: Int?, sound: ChannelPlayback, room: RoomMenu, big: Boolean,
    full: Boolean, state: StageState, actions: StageActions,
) = CompositionLocalProvider(LocalIndication provides (LocalDesktop.current?.onPicture ?: LocalIndication.current)) {
    val data = vm.content.collectAsStateWithLifecycle().value
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    val morph = LocalMorph.current
    val menu = remember { BarMenu() }
    // (Com um menu aberto o rato pode já não estar por cima dos botões, mas eles ficam: o menu é deles.)
    val open = menu.open || room.alive || morph?.busy == true
    val held = (over || open) && state.controls
    SideEffect { state.held = held }
    // Ao fechá-lo, o tempo dos botões recomeça.
    LaunchedEffect(open) { if (!open) state.touch() }
    DisposableEffect(state) {
        onDispose {
            state.held = false
            morph?.close()
        }
    }
    val audio: () -> Unit = { menu.open(HudButton.AUDIO) { at -> audioPage(vm, sound, at) } }
    val heardBy by rememberUpdatedState(sound)
    val subtitles: () -> Unit = { room.open { subtitlesPage(vm, heardBy) } }
    val drop = with(LocalDensity.current) { 17.dp.toPx() }
    // Voltar fecha primeiro a fila dos canais.
    BackHandler(full && state.stripOpen && state.controls) { state.stripOpen = false }
    Box(Modifier.fillMaxSize()) {
        // Com a barra a fazer de menu, tocar fora dela é voltar.
        if (menu.open) Spacer(Modifier.matchParentSize().pointerInput(menu) { detectTapGestures(onPress = { menu.close() }) })
        if (extras.isEmpty()) Waiting(playback, Modifier.align(Alignment.Center))
        // O gráfico da ligação (Ligação → Gráfico no vídeo).
        val prefs by vm.prefs.collectAsStateWithLifecycle()
        if (prefs.netGraph && extras.isEmpty()) NetGraph(vm.net, channel.name, Modifier.align(Alignment.TopStart))
        // (Também com o canal por abrir: é quando mais fazem falta a lista, o anterior e os canais de reserva.)
        AnimatedVisibility(state.controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(140)), exit = fadeOut(tween(220))) {
            Column(
                // Com a imagem a afastar-se os botões saem primeiro, e voltam no fim.
                Modifier.graphicsLayer {
                    val now = room.clock.now
                    val seen = if (room.alive) room.room.hud(now) else 1f
                    alpha = seen
                    translationY = (1 - seen) * drop
                }.fillMaxWidth().background(FADE).then(if (full) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)
                    .padding(start = if (full) 44.dp else 16.dp, end = if (full) 44.dp else 16.dp, top = if (full) 130.dp else 54.dp, bottom = if (full) 26.dp else 14.dp)
                    .hoverable(source),
            ) {
                if (extras.isEmpty()) OneChannel(vm, data, channel, playback, seek, menu, room, audio, subtitles, full, state, actions) else ManyChannels(extras, heard, big, menu, audio, subtitles, full, state, actions)
            }
        }
        LocalDesktop.current?.VolumeNotice(shown = !state.controls)
    }
}

/** A imagem parou à espera de dados: ao fim de um segundo diz-se (as paragens curtas não se anunciam). */
@Composable
private fun Waiting(playback: MobilePlayback, modifier: Modifier) {
    val waiting = playback.ready && playback.buffering && playback.reconnects == 0 && playback.freeze == null
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        shown = false
        if (!waiting) return@LaunchedEffect
        delay(1_000)
        shown = true
    }
    if (shown) Spinner(modifier)
}

@Composable
private fun OneChannel(
    vm: AppViewModel, data: PlaylistContent?, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, menu: BarMenu, room: RoomMenu, onAudio: () -> Unit,
    onSubtitles: () -> Unit, full: Boolean, state: StageState, actions: StageActions,
) {
    val s = LocalStrings.current
    val morph = LocalMorph.current
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }
    val entry = if (catchup == null) seek.liveEntry(now) else null
    val ts = playback.timeshift
    if (full) ChannelNow(vm, channel, playback, seek, catchup, entry, now)
    FromBackup(playback, state)
    if (seek.delta != 0L) {
        PadText(
            seek.label(s), 14f, Modifier.padding(bottom = 4.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 5.dp),
            weight = FontWeight.SemiBold, color = Color.White,
        )
    }
    SeekRow(vm, seek, playback, channel, catchup, entry, now, state::touch)
    val offLive by rememberUpdatedState(catchup != null || ts.shifted)
    val shown by rememberUpdatedState(channel)
    val more = {
        val quality = { menu.open(HudButton.MORE) { qualityPage() ?: MorphPage(s.hlsQuality, ItvIcons.Tune, emptyList(), s.noTracks) } }
        val rows = MoreActions(
            actions.onOption, onAddChannel = { actions.onPick(null) }, onQuality = quality, onSources = { menu.open(HudButton.MORE) { sourcesPage(vm, shown, playback.core) } },
            onPicture = { room.open { picturePage(vm) } },
        )
        val face = HudItem(HudButton.MORE, ItvIcons.More, s.more) {}
        val look = menu.faces[HudButton.MORE]
        morph?.open(GrowMenu(menu.anchor(HudButton.MORE), face = { HudItemFace(face, look?.named != false, look?.side ?: 0.dp) }) { at -> morePage(vm, shown, playback, offLive, rows, at) })
        Unit
    }
    val option = { chosen: PlayerOption ->
        when (chosen) {
            PlayerOption.AUDIO -> onAudio()
            PlayerOption.SUBTITLES -> onSubtitles()
            else -> actions.onOption(chosen)
        }
    }
    val items = channelButtons(vm, channel, playback, catchup, entry, state, actions.onGuide, option, more).filter { full || it.button != HudButton.CHANNELS }
    HudBar(items, menu, endWidth = barEnd(buttons = if (actions.onPip != null) 2 else 1), Modifier.padding(top = if (full) 8.dp else 4.dp)) { BarEnd(full, state, actions, pip = true) }
    AnimatedVisibility(full && state.stripOpen && data != null, enter = fadeIn(tween(200)) + expandVertically(tween(240)), exit = fadeOut(tween(160)) + shrinkVertically(tween(220))) {
        if (data != null) ChannelStrip(vm, data, channel, state)
    }
}

/** Os botões do canal, pela ordem de todas as apps (ver HudRules.bar). [entry]: o programa a dar; null no catch-up e sem guia. */
@Composable
internal fun channelButtons(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, catchup: Catchup?, entry: EpgEntry?, state: StageState,
    onGuide: () -> Unit, onOption: (PlayerOption) -> Unit, onMore: () -> Unit,
): List<HudItem> {
    val s = LocalStrings.current
    val ts = playback.timeshift
    val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
    val recording = recordings.isNotEmpty() && vm.recordingOf(channel) != null
    val offLive = catchup != null || ts.shifted
    // (A abrir ou à espera de dados não está em pausa.)
    val running = playback.playing || playback.failure == null && (playback.buffering || !playback.ready)
    val buttons = HudRules.bar(
        HudState(
            canPause = true, offLive = offLive, canStartOver = entry != null && vm.canCatchup(channel, entry), canRecord = recording || catchup == null && ts.available,
        ),
    )
    return buttons.map { button ->
        when (button) {
            HudButton.PAUSE -> HudItem(button, if (running) ItvIcons.Pause else ItvIcons.Play, (if (running) s.pause else s.resume).replaceFirstChar { it.titlecase(s.locale) }) { playback.pauseOrResume(catchup); state.touch() }
            HudButton.GO_LIVE -> HudItem(button, TabletIcons.ToLive, s.playerGoLive + if (catchup == null) "  ${behindLabel(ts.behindMs)}" else "") {
                if (catchup != null) vm.exitCatchup() else ts.goLive(playback.player)
                state.touch()
            }
            HudButton.START_OVER -> HudItem(button, ItvIcons.Replay, s.startOver) { entry?.let { vm.playCatchup(channel, it) }; state.touch() }
            HudButton.CHANNELS -> HudItem(button, ItvIcons.Channels, s.searchChannels) { state.stripOpen = !state.stripOpen; state.touch() }
            HudButton.GUIDE -> HudItem(button, ItvIcons.Calendar, s.tvGuide) { onGuide(); state.touch() }
            HudButton.RECORD -> if (recording) {
                HudItem(button, ItvIcons.Stop, s.stopRecording, PhoneColors.LiveRed) { vm.stopRecording(channel); state.touch() }
            } else {
                HudItem(button, ItvIcons.RecordSeries, s.record) { vm.recordNow(channel, ts.feed); state.touch() }
            }
            HudButton.AUDIO -> HudItem(button, ItvIcons.Audio, s.audio) { onOption(PlayerOption.AUDIO); state.touch() }
            HudButton.SUBTITLES -> HudItem(button, ItvIcons.Subtitles, s.subtitles) { onOption(PlayerOption.SUBTITLES); state.touch() }
            else -> HudItem(button, ItvIcons.More, s.more, onClick = onMore)
        }
    }
}

/** A largura do fim da barra: o volume (num computador) e [buttons] botões. */
@Composable
private fun barEnd(buttons: Int): Dp = (LocalDesktop.current?.volumeWidth ?: 0.dp) + BAR_BUTTON * buttons

/** O fim da barra: o volume (num computador), a janela pequena ([pip]) e o ecrã inteiro. */
@Composable
private fun BarEnd(full: Boolean, state: StageState, actions: StageActions, pip: Boolean) {
    val s = LocalStrings.current
    LocalDesktop.current?.Volume(state::touch)
    if (pip) actions.onPip?.let { BarButton(ItvIcons.Pip, s.pictureInPicture, onClick = it) }
    BarButton(if (full) ItvIcons.FullscreenExit else ItvIcons.Fullscreen, if (full) s.leaveFullScreen else s.fullScreen, onClick = actions.onExpand)
}

/** Dá um canal de reserva no lugar do da lista: de qual, e o botão para voltar ao da lista. */
@Composable
internal fun FromBackup(playback: MobilePlayback, state: StageState) {
    val origin = playback.core.onBackup ?: return
    val main = playback.core.request?.backup?.main ?: return
    val scope = rememberCoroutineScope()
    Tip(LocalStrings.current.backTo(origin.mainName)) {
        Row(
            Modifier.padding(bottom = 6.dp).height(32.dp).clip(LocalCorners.current.chip).background(GLASS).clickable {
                scope.launch { playback.core.tune(main) }
                state.touch()
            }.padding(horizontal = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ItvIcons.SwapPlaylist, null, tint = Color.White, modifier = Modifier.size(18.dp))
            PadText(origin.label, 14f, weight = FontWeight.SemiBold, color = Color.White)
            Icon(ItvIcons.Close, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
        }
    }
}

/** Em ecrã inteiro: o logótipo, o canal em grande com o programa por baixo, e à direita os dados da imagem e o que vem a seguir. */
@Composable
private fun ChannelNow(vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, catchup: Catchup?, entry: EpgEntry?, now: Long) {
    val s = LocalStrings.current
    val rows = rememberRowState(vm)
    val programme = catchup?.let { EpgEntry(it.title, it.startMs, it.endMs) } ?: entry
    val next = if (catchup == null) vm.programmes(channel, seek.epg).after(entry, now) else null
    Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Bottom) {
        if (rows.showLogos && channel.hasLogo()) HudLogo(channel, Modifier.size(140.dp, 80.dp))
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
                if (rows.showNumbers) PadText("${channel.num}", 36f, weight = FontWeight.Medium, color = DIM, digits = true)
                Text(channel.name, Modifier.weight(1f, fill = false), color = Color.White, fontSize = 38.sp, lineHeight = 1.15.em, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (rows.isFavorite(channel)) Icon(ItvIcons.Star, null, tint = PhoneColors.FavoriteGold, modifier = Modifier.size(22.dp))
            }
            Row(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(15.dp), verticalAlignment = Alignment.CenterVertically) {
                if (programme == null) {
                    PadText(s.noGuideInfo, 18f, color = DIM)
                } else {
                    PadText(programme.title, 20f, Modifier.weight(1f, fill = false), weight = FontWeight.SemiBold, color = Color.White)
                    val left = if (catchup == null) " · " + s.minutesLeft(programme.minutesLeft(now)) else ""
                    PadText("${formatTime(programme.startMs)} – ${formatTime(programme.endMs)}$left", 17f, color = DIM, digits = true)
                }
            }
        }
        Column(Modifier.widthIn(max = 340.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val stream = streamLine(playback)
            if (stream.isNotEmpty()) PadText(stream, 15f, color = DIM, digits = true)
            if (next != null) {
                PadText("${s.columnNext} ${formatTime(next.startMs)}", 15f, Modifier.padding(top = 4.dp), color = DIM, digits = true)
                PadText(next.title, 17f, weight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}

/** A linha discreta do canal a dar: "1080p · 50 fps · 5.1" (o resto está na "Ligação"). */
@Composable
internal fun streamLine(playback: MobilePlayback): String {
    val stream = rememberStreamState(playback.core.player)
    if (!playback.ready) return ""
    val video = stream.tracks.selectedFormat(C.TRACK_TYPE_VIDEO)
    val height = stream.videoSize.height.takeIf { it > 0 } ?: video?.height ?: 0
    return HudRules.streamLine(height, video?.frameRate ?: 0f, stream.tracks.selectedFormat(C.TRACK_TYPE_AUDIO)?.let { channelsLabel(it.channelCount) }, HdrType.of(video)?.label)
}

/** Com vários canais: os botões do conjunto (cada imagem já tem o nome e o X dela). */
@Composable
private fun ManyChannels(
    extras: List<PlaybackState.SecondView>, heard: Int?, big: Boolean, menu: BarMenu, onAudio: () -> Unit, onSubtitles: () -> Unit, full: Boolean, state: StageState, actions: StageActions,
) {
    val s = LocalStrings.current
    val items = buildList {
        add(HudItem(HudButton.LAYOUT, if (big) TabletIcons.Tiles else TabletIcons.BigTile, s.splitScreen) { actions.onBig(); state.touch() })
        if (extras.size < PlaybackState.MAX_EXTRAS) add(HudItem(HudButton.ADD_CHANNEL, ItvIcons.Add, s.addChannel) { actions.onPick(null); state.touch() })
        if (heard != null) add(HudItem(HudButton.CHANGE_CHANNEL, ItvIcons.SwapPlaylist, s.changeThisChannel) { actions.onPick(heard); state.touch() })
        add(HudItem(HudButton.AUDIO, ItvIcons.Audio, s.audio) { onAudio(); state.touch() })
        add(HudItem(HudButton.SUBTITLES, ItvIcons.Subtitles, s.subtitles) { onSubtitles(); state.touch() })
    }
    HudBar(items, menu, endWidth = barEnd(buttons = 1)) { BarEnd(full, state, actions, pip = false) }
}


private val DIM = Color.White.copy(alpha = 0.7f)
private val FADE = Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.5f), 1f to Color.Black.copy(alpha = 0.88f))
