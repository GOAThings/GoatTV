package cc.slokker.itv.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.R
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
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PlayerOption
import cc.slokker.itv.ui.mobile.PlayerSeek
import cc.slokker.itv.ui.mobile.SeekRow
import cc.slokker.itv.ui.mobile.Spinner
import cc.slokker.itv.ui.mobile.label
import cc.slokker.itv.ui.mobile.pauseOrResume
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.mobile.shownOptions
import cc.slokker.itv.ui.player.HdrType
import cc.slokker.itv.ui.player.HudLogo
import cc.slokker.itv.ui.player.NetGraph
import cc.slokker.itv.ui.player.PictureSaver
import cc.slokker.itv.ui.player.PlaybackSpeed
import cc.slokker.itv.ui.player.behindLabel
import cc.slokker.itv.ui.player.channelsLabel
import cc.slokker.itv.ui.player.rememberStreamState
import cc.slokker.itv.ui.player.selectedFormat
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.tablet.PadMenuRow
import cc.slokker.itv.ui.tablet.PadPopup
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.tablet.StageActions
import cc.slokker.itv.ui.tablet.StageState
import cc.slokker.itv.ui.tablet.TabletIcons
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * O HUD num computador, o mesmo das TVs e dos telemóveis (ver HudRules): em ecrã inteiro o canal em grande com o programa por
 * baixo, a barra do programa, a de vidro com os botões e, ao pedi-los, os canais por baixo dela. Fora do ecrã inteiro o canal já
 * está escrito por baixo da imagem: ficam só as duas barras. Aparece ao mexer o rato. Por cima da imagem tudo é branco, em todas
 * as cores da app.
 */
@Composable
internal fun StageBar(
    vm: AppViewModel, data: PlaylistContent?, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, extras: List<PlaybackState.SecondView>, heard: Int?, big: Boolean,
    full: Boolean, state: StageState, actions: StageActions,
) = CompositionLocalProvider(LocalIndication provides OverPicture) {
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    // (Com o menu do "Mais" aberto o rato já não está por cima dos botões, mas eles ficam: o menu é deles.)
    val held = (over || moreOpen.value) && state.controls
    SideEffect { state.held = held }
    DisposableEffect(state) { onDispose { state.held = false } }
    Box(Modifier.fillMaxSize()) {
        if (extras.isEmpty()) Waiting(playback, Modifier.align(Alignment.Center))
        // O gráfico da ligação (Ligação → Gráfico no vídeo).
        val prefs by vm.prefs.collectAsStateWithLifecycle()
        if (prefs.netGraph && extras.isEmpty()) NetGraph(vm.net, channel.name, Modifier.align(Alignment.TopStart))
        // (Também com o canal por abrir: é quando mais fazem falta a lista, o anterior e os canais de reserva.)
        AnimatedVisibility(state.controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(140)), exit = fadeOut(tween(220))) {
            Column(
                Modifier.fillMaxWidth().background(FADE)
                    .padding(start = if (full) 44.dp else 16.dp, end = if (full) 44.dp else 16.dp, top = if (full) 130.dp else 54.dp, bottom = if (full) 26.dp else 14.dp)
                    .hoverable(source),
            ) {
                if (extras.isEmpty()) OneChannel(vm, data, channel, playback, seek, full, state, actions) else ManyChannels(extras, heard, big, full, state, actions)
            }
        }
        VolumeNotice(Modifier.align(Alignment.TopCenter).padding(top = if (full) 34.dp else 16.dp), shown = !state.controls)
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
private fun OneChannel(vm: AppViewModel, data: PlaylistContent?, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, full: Boolean, state: StageState, actions: StageActions) {
    val s = LocalStrings.current
    val parts = LocalDesktop.current as? DesktopParts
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
    val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
    val recording = recordings.isNotEmpty() && vm.recordingOf(channel) != null
    val offLive = catchup != null || ts.shifted
    val buttons = HudRules.bar(
        HudState(
            canPause = true, offLive = offLive, canStartOver = entry != null && vm.canCatchup(channel, entry), canRecord = recording || catchup == null && ts.available,
        ),
    ).filter { full || it != HudButton.CHANNELS }
    val items = buttons.map { button ->
        when (button) {
            HudButton.PAUSE -> HudItem(button, if (playback.playing) ItvIcons.Pause else ItvIcons.Play, (if (playback.playing) s.pause else s.resume).replaceFirstChar { it.titlecase(s.locale) }) { playback.pauseOrResume(catchup); state.touch() }
            HudButton.GO_LIVE -> HudItem(button, TabletIcons.ToLive, s.playerGoLive + if (catchup == null) "  ${behindLabel(ts.behindMs)}" else "") {
                if (catchup != null) vm.exitCatchup() else ts.goLive(playback.player)
                state.touch()
            }
            HudButton.START_OVER -> HudItem(button, ItvIcons.Replay, s.startOver) { entry?.let { vm.playCatchup(channel, it) }; state.touch() }
            HudButton.CHANNELS -> HudItem(button, ItvIcons.Channels, s.searchChannels) { parts?.let { it.channelsOpen = !it.channelsOpen }; state.touch() }
            HudButton.GUIDE -> HudItem(button, ItvIcons.Calendar, s.tvGuide) { actions.onGuide(); state.touch() }
            HudButton.RECORD -> if (recording) {
                HudItem(button, ItvIcons.Stop, s.stopRecording, PhoneColors.LiveRed) { vm.stopRecording(channel); state.touch() }
            } else {
                HudItem(button, ItvIcons.RecordSeries, s.record) { vm.recordNow(channel, ts.feed); state.touch() }
            }
            HudButton.AUDIO -> HudItem(button, ItvIcons.Audio, s.audio) { actions.onOption(PlayerOption.AUDIO); state.touch() }
            HudButton.SUBTITLES -> HudItem(button, ItvIcons.Subtitles, s.subtitles) { actions.onOption(PlayerOption.SUBTITLES); state.touch() }
            else -> HudItem(button, ItvIcons.More, desktopText(R.string.more)) { moreOpen.value = true }
        }
    }
    HudBar(
        items, endWidth = if (actions.onPip != null) 230.dp else 188.dp, Modifier.padding(top = if (full) 8.dp else 4.dp),
        extra = { if (it.button == HudButton.MORE) MoreMenu(vm, channel, playback, offLive, state, actions) },
    ) {
        VolumeBar(desktopText(R.string.volume), state::touch)
        actions.onPip?.let { BarButton(ItvIcons.Pip, s.pictureInPicture, onClick = it) }
        BarButton(if (full) ItvIcons.FullscreenExit else ItvIcons.Fullscreen, desktopText(if (full) R.string.leave_full_screen else R.string.full_screen), onClick = actions.onExpand)
    }
    AnimatedVisibility(full && parts?.channelsOpen == true && data != null, enter = fadeIn(tween(200)) + expandVertically(tween(240)), exit = fadeOut(tween(160)) + shrinkVertically(tween(220))) {
        if (parts != null && data != null) ChannelStrip(vm, data, channel, parts, state)
    }
}

/** Dá um canal de reserva no lugar do da lista: de qual, e o botão para voltar ao da lista. */
@Composable
private fun FromBackup(playback: MobilePlayback, state: StageState) {
    val origin = playback.core.onBackup ?: return
    val main = playback.core.request?.backup?.main ?: return
    val scope = rememberCoroutineScope()
    WithTip(desktopText(R.string.back_to, origin.mainName)) {
        Row(
            Modifier.padding(bottom = 6.dp).height(32.dp).clip(RoundedCornerShape(10.dp)).background(GLASS).clickable {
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
                PadText("${desktopText(R.string.column_next)} ${formatTime(next.startMs)}", 15f, Modifier.padding(top = 4.dp), color = DIM, digits = true)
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
private fun ManyChannels(extras: List<PlaybackState.SecondView>, heard: Int?, big: Boolean, full: Boolean, state: StageState, actions: StageActions) {
    val s = LocalStrings.current
    val items = buildList {
        add(HudItem(HudButton.LAYOUT, if (big) TabletIcons.Tiles else TabletIcons.BigTile, s.splitScreen) { actions.onBig(); state.touch() })
        if (extras.size < PlaybackState.MAX_EXTRAS) add(HudItem(HudButton.ADD_CHANNEL, ItvIcons.Add, s.addChannel) { actions.onPick(null); state.touch() })
        if (heard != null) add(HudItem(HudButton.CHANGE_CHANNEL, ItvIcons.SwapPlaylist, s.changeThisChannel) { actions.onPick(heard); state.touch() })
        add(HudItem(HudButton.AUDIO, ItvIcons.Audio, s.audio) { actions.onOption(PlayerOption.AUDIO); state.touch() })
        add(HudItem(HudButton.SUBTITLES, ItvIcons.Subtitles, s.subtitles) { actions.onOption(PlayerOption.SUBTITLES); state.touch() })
    }
    HudBar(items, endWidth = 188.dp) {
        VolumeBar(desktopText(R.string.volume), state::touch)
        BarButton(if (full) ItvIcons.FullscreenExit else ItvIcons.Fullscreen, desktopText(if (full) R.string.leave_full_screen else R.string.full_screen), onClick = actions.onExpand)
    }
}

/** O menu do "Mais" está aberto. */
private val moreOpen = mutableStateOf(false)

/** O resto das opções do canal, num menu. [offLive]: fora do direto muda-se também a velocidade. */
@Composable
private fun MoreMenu(vm: AppViewModel, channel: Channel, playback: MobilePlayback, offLive: Boolean, state: StageState, actions: StageActions) {
    val s = LocalStrings.current
    var open by moreOpen
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { open = false } }
    val context = LocalContext.current
    if (!open) return
    // Com o menu aberto os botões não se escondem por baixo dele.
    LaunchedEffect(Unit) {
        while (true) {
            state.touch()
            delay(1_000)
        }
    }
    fun then(action: () -> Unit): () -> Unit = {
        open = false
        action()
    }
    val rows = rememberRowState(vm)
    val options = shownOptions(vm, playback).filter { it != PlayerOption.AUDIO && it != PlayerOption.SUBTITLES }
    CompositionLocalProvider(LocalIndication provides HoverIndication) {
        PadPopup({ open = false }, width = 290.dp, height = 620.dp) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                val favorite = rows.isFavorite(channel)
                PadMenuRow(if (favorite) s.removeFavorite else s.addFavorite, if (favorite) ItvIcons.Star else ItvIcons.StarOutline, onClick = then { vm.toggleFavorite(channel) })
                PadMenuRow(s.addChannel, TabletIcons.Tiles, onClick = then { actions.onPick(null) })
                if (offLive) PadMenuRow("${s.playbackSpeed} ${PlaybackSpeed.label(playback.speed, s)}", ItvIcons.Replay) { playback.speed = PlaybackSpeed.next(playback.speed) }
                options.forEach { option -> PadMenuRow(option.label(), option.icon, onClick = then { actions.onOption(option) }) }
                if (!playback.radio) {
                    PadMenuRow(s.savePicture, ItvIcons.Camera, onClick = then {
                        scope.launch { vm.showToast(if (PictureSaver.save(context, playback.view, playback.player, channel.name)) s.pictureSaved else s.pictureSaveFailed) }
                    })
                }
                val parts = LocalDesktop.current as? DesktopParts
                PadMenuRow(if (vm.proMode) s.proSources else s.backupChannels, ItvIcons.SwapPlaylist, onClick = then { parts?.open(Opened.Backup(channel)) })
                LocalDesktop.current?.MoreRows(vm, channel, playback) { open = false }
            }
        }
    }
}

/** O volume a mudar com a roda do rato ou o teclado, quando os botões estão escondidos. */
@Composable
private fun VolumeNotice(modifier: Modifier, shown: Boolean) {
    var visible by remember { mutableStateOf(false) }
    val changes = AppVolume.changes
    val first = remember { changes }
    LaunchedEffect(changes) {
        if (changes == first) return@LaunchedEffect
        visible = true
        delay(1_100)
        visible = false
    }
    AnimatedVisibility(visible && shown, modifier, enter = fadeIn(tween(80)), exit = fadeOut(tween(200))) {
        PadText(
            "${if (AppVolume.muted) 0 else (AppVolume.level * 100).roundToInt()} %", 17f,
            Modifier.clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 8.dp), weight = FontWeight.Bold, color = Color.White, digits = true,
        )
    }
}

private val DIM = Color.White.copy(alpha = 0.7f)
private val FADE = Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.5f), 1f to Color.Black.copy(alpha = 0.88f))
