package cc.slokker.itv.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.R
import cc.slokker.itv.data.Catchup
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.after
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.LiveButton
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
import cc.slokker.itv.ui.player.HudLogo
import cc.slokker.itv.ui.player.NetGraph
import cc.slokker.itv.ui.player.PictureSaver
import cc.slokker.itv.ui.player.PlaybackSpeed
import cc.slokker.itv.ui.player.behindLabel
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.tablet.PadMenuRow
import cc.slokker.itv.ui.tablet.PadPopup
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.tablet.StageActions
import cc.slokker.itv.ui.tablet.StageState
import cc.slokker.itv.ui.tablet.TabletColors
import cc.slokker.itv.ui.tablet.TabletIcons
import cc.slokker.itv.ui.theme.ItvColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * O que está por cima do vídeo num computador: uma linha de botões em baixo, com a barra do programa por cima dela e, em ecrã
 * inteiro, o canal e o programa. Aparece ao mexer o rato. Com vários canais ficam só os do conjunto.
 */
@Composable
internal fun StageBar(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, extras: List<PlaybackState.SecondView>, heard: Int?, big: Boolean,
    full: Boolean, state: StageState, actions: StageActions,
) {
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
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.82f))))
                    .padding(start = if (full) 28.dp else 14.dp, end = if (full) 28.dp else 14.dp, top = if (full) 70.dp else 40.dp, bottom = if (full) 16.dp else 6.dp)
                    .hoverable(source),
            ) {
                if (extras.isEmpty()) OneChannel(vm, channel, playback, seek, full, state, actions) else ManyChannels(extras, heard, big, full, state, actions)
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
private fun OneChannel(vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, full: Boolean, state: StageState, actions: StageActions) {
    val s = LocalStrings.current
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }
    val entry = if (catchup == null) seek.liveEntry(now) else null
    val ts = playback.timeshift
    if (full) Programme(vm, channel, playback, seek, catchup, entry, now)
    if (seek.delta != 0L) {
        PadText(
            seek.label(s), 13f, Modifier.padding(bottom = 4.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 5.dp),
            weight = FontWeight.SemiBold,
        )
    }
    SeekRow(vm, seek, playback, channel, catchup, entry, now, state::touch)
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        BarButton(if (playback.playing) ItvIcons.Pause else ItvIcons.Play, if (playback.playing) s.pause else s.resume) {
            playback.pauseOrResume(catchup)
            state.touch()
        }
        // Em direto recua-se na pausa do direto, ou para o catch-up do programa; à frente do direto não há nada.
        if (catchup != null || ts.available || (entry != null && vm.canCatchup(channel, entry))) {
            BarText("−30") { seek.step(forward = false); state.touch() }
            BarText("+30", enabled = catchup != null || ts.shifted) { seek.step(forward = true); state.touch() }
        }
        Box(Modifier.padding(horizontal = 6.dp)) {
            LiveButton(catchup == null && !ts.shifted, behind = behindLabel(ts.behindMs).takeIf { catchup == null }) { if (catchup != null) vm.exitCatchup() else ts.goLive(playback.player) }
        }
        if (catchup != null || ts.shifted) BarText(PlaybackSpeed.label(playback.speed, s)) { playback.speed = PlaybackSpeed.next(playback.speed); state.touch() }
        // Do princípio do programa, se o fornecedor o guarda.
        if (full && catchup == null && entry != null && vm.canCatchup(channel, entry)) BarButton(ItvIcons.Replay, s.startOver) { vm.playCatchup(channel, entry); state.touch() }
        VolumeBar(desktopText(R.string.volume), state::touch)
        FromBackup(playback, state)
        Spacer(Modifier.weight(1f))
        if (full) {
            val parts = LocalDesktop.current
            BarButton(ItvIcons.History, s.keyActionLast) { if (!vm.playPrevious()) vm.showToast(s.noPreviousChannel); state.touch() }
            BarButton(ItvIcons.Channels, desktopText(R.string.keys_list)) { parts?.let { it.channelsOpen = !it.channelsOpen }; state.touch() }
            val favorite = rememberRowState(vm).isFavorite(channel)
            BarButton(if (favorite) ItvIcons.Star else ItvIcons.StarOutline, s.favorite, tint = if (favorite) PhoneColors.FavoriteGold else Color.White) { vm.toggleFavorite(channel); state.touch() }
            val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
            if (recordings.isNotEmpty() && vm.recordingOf(channel) != null) {
                BarButton(ItvIcons.Stop, s.stopRecording, tint = PhoneColors.LiveRed) { vm.stopRecording(channel); state.touch() }
            } else if (catchup == null && ts.available) {
                BarButton(ItvIcons.RecordSeries, s.record) { vm.recordNow(channel, ts.feed); state.touch() }
            }
            BarButton(ItvIcons.Calendar, s.tabGuide) { actions.onGuide(); state.touch() }
            BarButton(TabletIcons.Tiles, s.addChannel) { actions.onPick(null); state.touch() }
        }
        BarButton(ItvIcons.Audio, s.audio) { actions.onOption(PlayerOption.AUDIO); state.touch() }
        BarButton(ItvIcons.Subtitles, s.subtitles) { actions.onOption(PlayerOption.SUBTITLES); state.touch() }
        More(vm, channel, playback, state, actions)
        actions.onPip?.let { BarButton(ItvIcons.Pip, s.pictureInPicture, onClick = it) }
        BarButton(if (full) ItvIcons.FullscreenExit else ItvIcons.Fullscreen, desktopText(if (full) R.string.leave_full_screen else R.string.full_screen), onClick = actions.onExpand)
    }
}

/** Dá um canal de reserva no lugar do da lista: de qual, e o botão para voltar ao da lista. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FromBackup(playback: MobilePlayback, state: StageState) {
    val origin = playback.core.onBackup ?: return
    val main = playback.core.request?.backup?.main ?: return
    val back = desktopText(R.string.back_to, origin.mainName)
    val scope = rememberCoroutineScope()
    TooltipArea(
        tooltip = { PadText(back, 13f, Modifier.clip(RoundedCornerShape(7.dp)).background(TabletColors.Raised).padding(horizontal = 10.dp, vertical = 6.dp), weight = FontWeight.Medium) },
        delayMillis = 300, tooltipPlacement = TooltipPlacement.ComponentRect(Alignment.TopCenter, Alignment.TopCenter),
    ) {
        Row(
            Modifier.padding(start = 10.dp).height(30.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.14f)).clickable {
                scope.launch { playback.core.tune(main) }
                state.touch()
            }.padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ItvIcons.SwapPlaylist, back, tint = Color.White, modifier = Modifier.size(17.dp))
            PadText(origin.label, 13f, weight = FontWeight.SemiBold, color = Color.White)
            Icon(ItvIcons.Close, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(15.dp))
        }
    }
}

/** Em ecrã inteiro: o logótipo, o canal, o programa com as horas, e o que vem a seguir. */
@Composable
private fun Programme(vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, catchup: Catchup?, entry: EpgEntry?, now: Long) {
    val s = LocalStrings.current
    val rows = rememberRowState(vm)
    val programme = catchup?.let { EpgEntry(it.title, it.startMs, it.endMs) } ?: entry
    val next = if (catchup == null) vm.programmes(channel, seek.epg).after(entry, now) else null
    Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
        if (rows.showLogos) HudLogo(channel, Modifier.size(112.dp, 66.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            if (programme != null) PadText((if (rows.showNumbers) "${channel.num}  " else "") + channel.name, 15f, weight = FontWeight.SemiBold, color = ItvColors.TextDim)
            PadText(programme?.title ?: channel.name, 28f, weight = FontWeight.ExtraBold, color = Color.White)
            if (programme != null) {
                val left = if (catchup == null) " · " + s.minutesLeft(programme.minutesLeft(now)) else ""
                PadText("${formatTime(programme.startMs)} – ${formatTime(programme.endMs)}$left", 14.5f, color = ItvColors.TextDim)
            }
            LocalDesktop.current?.Tags(playback, Modifier.padding(top = 8.dp, bottom = 4.dp))
        }
        Column(Modifier.widthIn(max = 340.dp), horizontalAlignment = Alignment.End) {
            PadText(formatTime(now), 15f, weight = FontWeight.SemiBold, color = Color.White, digits = true)
            if (next != null) {
                PadText(s.next(formatTime(next.startMs)), 12f, Modifier.padding(top = 6.dp), color = ItvColors.TextDim)
                PadText(next.title, 15f, weight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}

/** Com vários canais: o volume e os botões do conjunto (cada imagem já tem o nome e o X dela). */
@Composable
private fun ManyChannels(extras: List<PlaybackState.SecondView>, heard: Int?, big: Boolean, full: Boolean, state: StageState, actions: StageActions) {
    val s = LocalStrings.current
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        VolumeBar(desktopText(R.string.volume), state::touch)
        Spacer(Modifier.weight(1f))
        BarButton(if (big) TabletIcons.Tiles else TabletIcons.BigTile, s.splitScreen) { actions.onBig(); state.touch() }
        if (heard != null) BarButton(ItvIcons.SwapPlaylist, s.changeThisChannel) { actions.onPick(heard); state.touch() }
        if (extras.size < PlaybackState.MAX_EXTRAS) BarButton(ItvIcons.Add, s.addChannel) { actions.onPick(null); state.touch() }
        BarButton(ItvIcons.Audio, s.audio) { actions.onOption(PlayerOption.AUDIO); state.touch() }
        BarButton(ItvIcons.Subtitles, s.subtitles) { actions.onOption(PlayerOption.SUBTITLES); state.touch() }
        BarButton(if (full) ItvIcons.FullscreenExit else ItvIcons.Fullscreen, desktopText(if (full) R.string.leave_full_screen else R.string.full_screen), onClick = actions.onExpand)
    }
}

/** O menu do "Mais" está aberto. */
private val moreOpen = mutableStateOf(false)

/** O resto das opções do canal, num menu. */
@Composable
private fun More(vm: AppViewModel, channel: Channel, playback: MobilePlayback, state: StageState, actions: StageActions) {
    val s = LocalStrings.current
    var open by moreOpen
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { open = false } }
    val context = LocalContext.current
    Box {
        BarButton(ItvIcons.More, s.netOptions) { open = true }
        if (!open) return@Box
        // Com o menu aberto os botões não se escondem por baixo dele.
        LaunchedEffect(Unit) {
            while (true) {
                state.touch()
                delay(1_000)
            }
        }
        val options = shownOptions(vm, playback).filter { it != PlayerOption.AUDIO && it != PlayerOption.SUBTITLES }
        PadPopup({ open = false }, width = 280.dp, height = 620.dp) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                options.forEach { option ->
                    PadMenuRow(option.label(), option.icon) {
                        open = false
                        actions.onOption(option)
                    }
                }
                if (!playback.radio) {
                    PadMenuRow(s.savePicture, ItvIcons.Camera) {
                        open = false
                        scope.launch { vm.showToast(if (PictureSaver.save(context, playback.view, playback.player, channel.name)) s.pictureSaved else s.pictureSaveFailed) }
                    }
                }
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
            Modifier.clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 8.dp), weight = FontWeight.Bold, digits = true,
        )
    }
}
