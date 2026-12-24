package cc.slokker.itv.ui.tablet

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.data.Catchup
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.after
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.HudPill
import cc.slokker.itv.ui.mobile.LiveButton
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PhoneShapes
import cc.slokker.itv.ui.mobile.PlayerSeek
import cc.slokker.itv.ui.mobile.PlayerTransport
import cc.slokker.itv.ui.mobile.RecBadge
import cc.slokker.itv.ui.mobile.ReconnectIsland
import cc.slokker.itv.ui.mobile.SeekRow
import cc.slokker.itv.ui.mobile.Spinner
import cc.slokker.itv.ui.mobile.label
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.mobile.shownOptions
import cc.slokker.itv.ui.player.HudLogo
import cc.slokker.itv.ui.player.PictureSaver
import cc.slokker.itv.ui.player.PlaybackSpeed
import cc.slokker.itv.ui.player.TuningPill
import cc.slokker.itv.ui.player.behindLabel
import cc.slokker.itv.ui.player.engine.status
import cc.slokker.itv.ui.player.engine.titleCard
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * O que está por cima do vídeo grande num tablet ([full]: no ecrã todo). Com um canal, os mesmos botões do telemóvel com o
 * espaço do iPad; com vários, só os do conjunto, que cada imagem tem o nome, o X e o estado dela.
 */
@Composable
internal fun StageOverlay(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, extras: List<PlaybackState.SecondView>,
    heard: Int?, big: Boolean, full: Boolean, state: StageState, actions: StageActions,
) {
    val multi = extras.isNotEmpty()
    val desktop = LocalDesktop.current
    val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize()) {
        // (Num computador os botões ficam todos em baixo: o meio está sempre livre para o que se passa.)
        if (!multi && (!state.controls || desktop != null)) StageNotice(channel, playback)
        if (desktop != null) {
            desktop.Controls(vm, vm.content.collectAsStateWithLifecycle().value, channel, playback, seek, extras, heard, big, full, state, actions)
        } else if (state.controls) {
            if (multi) MultiButtons(extras, heard, big, full, state, actions) else SingleButtons(vm, channel, playback, seek, full, state, actions)
        }
        // A gravar: por baixo dos botões do canto (num computador não os há).
        if (recordings.isNotEmpty()) {
            val top = if (desktop != null) 14.dp else if (full) 70.dp else 62.dp
            // (Num computador diz-se o que é e até quando, como na TV.)
            val detail = if (desktop == null) null else recordings.first().info.let { "${it.title} · ${LocalStrings.current.minutesLeft(minutesLeft(it.endMs, rememberNow()))}" }
            RecBadge(Modifier.align(Alignment.TopStart).then(if (full) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier).padding(start = if (full) 24.dp else 14.dp, top = top), detail)
        }
        if (!multi) StageWarnings(channel, playback, full)
    }
}

/** O relógio do que está por cima do vídeo (a hora, a barra), de segundo a segundo: só anda com os botões à vista. */
@Composable
private fun rememberSecond(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
private fun BoxScope.SingleButtons(vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, full: Boolean, state: StageState, actions: StageActions) {
    val s = LocalStrings.current
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val now = rememberSecond()
    val entry = if (catchup == null) seek.liveEntry(now) else null
    // O vídeo escurece um pouco, para os botões se verem mesmo num vídeo claro.
    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.28f)))
    // Mesmo ao meio da imagem. Sem abrir, o cartão do erro tem o "Tentar de novo".
    if (playback.failure == null) PlayerTransport(vm, seek, playback, channel, catchup, entry, state::touch, Modifier.align(Alignment.Center))
    TopButtons(full, PaddingSmall, state, actions) {
        if (full) PadText(formatTime(now), 15f, Modifier.padding(end = 4.dp), weight = FontWeight.SemiBold, color = Color.White, digits = true)
        StageButton(TabletIcons.Tiles, s.addChannel, dark = !full) { actions.onPick(null) }
    }
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, NIGHT.copy(alpha = 0.6f), NIGHT.copy(alpha = 0.92f))))
            .then(if (full) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)
            .padding(start = if (full) 24.dp else 12.dp, end = if (full) 24.dp else 12.dp, top = if (full) 50.dp else 26.dp, bottom = if (full) 22.dp else 8.dp),
    ) {
        if (full) {
            StageHud(vm, channel, playback, seek, catchup, entry, now, state, actions)
        } else {
            // O programa já está escrito por baixo do vídeo: aqui fica só o direto, a barra e o ecrã inteiro.
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Live(vm, playback, catchup)
                Box(Modifier.weight(1f)) { SeekRow(vm, seek, playback, channel, catchup, entry, now, state::touch) }
                StageButton(ItvIcons.Fullscreen, null, dark = true, onClick = actions.onExpand)
            }
        }
    }
}

/** O direto: em direto só avisa; em catch-up ou na pausa do direto, volta a ele. */
@Composable
private fun Live(vm: AppViewModel, playback: MobilePlayback, catchup: Catchup?) {
    val ts = playback.timeshift
    LiveButton(catchup == null && !ts.shifted, behind = behindLabel(ts.behindMs).takeIf { catchup == null }) { if (catchup != null) vm.exitCatchup() else ts.goLive(playback.player) }
}

/** Em ecrã inteiro, como o HUD da TV: o logótipo, o canal, o programa, as horas, o seguinte, a barra larga e os botões. */
@Composable
private fun StageHud(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, catchup: Catchup?, entry: EpgEntry?, now: Long,
    state: StageState, actions: StageActions,
) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
    val programme = catchup?.let { EpgEntry(it.title, it.startMs, it.endMs) } ?: entry
    val next = if (catchup == null) vm.programmes(channel, seek.epg).after(entry, now) else null
    val favorite = rememberRowState(vm).isFavorite(channel)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
        if (prefs.showLogos) HudLogo(channel, Modifier.size(116.dp, 68.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            PadText((if (prefs.showNumbers) "${channel.num}  " else "") + channel.name + if (favorite) "  ★" else "", 15f, weight = FontWeight.SemiBold, color = ItvColors.OnPictureDim)
            PadText(programme?.title ?: channel.name, 30f, weight = FontWeight.ExtraBold, color = Color.White)
            if (programme != null) {
                val left = if (catchup == null) " · " + s.minutesLeft(programme.minutesLeft(now)) else ""
                PadText("${formatTime(programme.startMs)} — ${formatTime(programme.endMs)}$left", 15f, color = ItvColors.OnPictureDim)
            }
        }
        if (next != null) {
            Column(Modifier.widthIn(max = 340.dp), horizontalAlignment = Alignment.End) {
                PadText(s.next(formatTime(next.startMs)), 12f, color = ItvColors.OnPictureDim)
                PadText(next.title, 15f, weight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
    SeekRow(vm, seek, playback, channel, catchup, entry, now, state::touch)
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        // Num ecrã estreito (ou com textos compridos) as pílulas deslizam; os botões da direita ficam.
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val ts = playback.timeshift
            val view = LocalView.current
            Live(vm, playback, catchup)
            // Catch-up ou atrás do direto: a velocidade (1× → 1,25× → 1,5× → 2×).
            if (catchup != null || ts.shifted) HudPill(ItvIcons.Replay, "${s.playbackSpeed} ${PlaybackSpeed.label(playback.speed, s)}") { playback.speed = PlaybackSpeed.next(playback.speed); state.touch() }
            HudPill(ItvIcons.Calendar, s.tabGuide) { actions.onGuide(); state.touch() }
            HudPill(if (favorite) ItvIcons.Star else ItvIcons.StarOutline, s.favorite) {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                vm.toggleFavorite(channel)
                state.touch()
            }
            // A lista está ao lado do vídeo: sai-se do ecrã inteiro para a ver.
            HudPill(ItvIcons.Channels, s.searchChannels, onClick = actions.onExpand)
            if (recordings.isNotEmpty() && vm.recordingOf(channel) != null) {
                HudPill(ItvIcons.Stop, s.stopRecording) { vm.stopRecording(channel); state.touch() }
            } else if (catchup == null && ts.available) {
                HudPill(ItvIcons.Record, s.record) { vm.recordNow(channel, ts.feed); state.touch() }
            }
        }
        actions.onPip?.let { StageButton(ItvIcons.Pip, s.pictureInPicture, onClick = it) }
        if (!playback.radio) {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            StageButton(ItvIcons.Camera, s.savePicture) {
                scope.launch { vm.showToast(if (PictureSaver.save(context, playback.view, playback.player, channel.name)) s.pictureSaved else s.pictureSaveFailed) }
                state.touch()
            }
        }
        shownOptions(vm, playback).forEach { option -> StageButton(option.icon, option.label()) { actions.onOption(option); state.touch() } }
    }
}

/** Com vários canais: os botões do conjunto. Com a lista ao lado, o resto está nos botões por baixo do vídeo. */
@Composable
private fun BoxScope.MultiButtons(extras: List<PlaybackState.SecondView>, heard: Int?, big: Boolean, full: Boolean, state: StageState, actions: StageActions) {
    val s = LocalStrings.current
    TopButtons(full, PaddingLarge, state, actions, dark = true) {
        if (full) {
            StageButton(if (big) TabletIcons.Tiles else TabletIcons.BigTile, s.splitScreen, dark = true) { actions.onBig(); state.touch() }
            if (heard != null) StageButton(ItvIcons.SwapPlaylist, s.changeThisChannel, dark = true) { actions.onPick(heard); state.touch() }
            if (extras.size < PlaybackState.MAX_EXTRAS) StageButton(ItvIcons.Add, s.addChannel, dark = true) { actions.onPick(null); state.touch() }
        } else {
            StageButton(ItvIcons.Fullscreen, null, dark = true, onClick = actions.onExpand)
        }
    }
}

/** A distância dos botões às pontas: mais com vários canais, para caírem dentro das imagens. */
private val PaddingSmall = 10.dp
private val PaddingLarge = 16.dp

/** Em cima: à esquerda sair do ecrã inteiro, ou o menu e o mini-leitor; à direita, [end]. */
@Composable
private fun BoxScope.TopButtons(
    full: Boolean, margin: Dp, state: StageState, actions: StageActions, dark: Boolean = !full, end: @Composable RowScope.() -> Unit,
) {
    val s = LocalStrings.current
    Row(
        Modifier.align(Alignment.TopStart).fillMaxWidth()
            .then(if (full) Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(margin + 8.dp) else Modifier.padding(margin)),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (full) {
            StageButton(ItvIcons.FullscreenExit, s.backKeyName, dark = dark, onClick = actions.onExpand)
        } else {
            StageButton(TabletIcons.Side, s.groups, dark = dark) { actions.onMenu(); state.touch() }
            StageButton(ItvIcons.Chevron, s.pictureInPicture, dark = dark, turn = 90f, onClick = actions.onMinimize)
        }
        Spacer(Modifier.weight(1f))
        end()
    }
}

/**
 * Um botão redondo por cima do vídeo. [dark]: com um fundo escuro, onde o vídeo não escurece tanto (com a lista ao lado, ou
 * vários canais). [title] é para os leitores de ecrã.
 */
@Composable
internal fun StageButton(icon: ImageVector, title: String?, dark: Boolean = false, turn: Float = 0f, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(if (dark) PadRaised.copy(alpha = 0.8f) else PhoneColors.HudButton).clickable(onClick = onClick)
            .then(if (title != null) Modifier.semantics { contentDescription = title } else Modifier),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(23.dp).rotate(turn)) }
}

/** Sem os botões à vista e sem imagem: que está a carregar, e o quê (a voltar a ligar diz-o a pílula do topo). */
@Composable
private fun BoxScope.StageNotice(channel: Channel, playback: MobilePlayback) {
    when {
        playback.failure != null -> {}
        playback.freeze != null -> Spinner(Modifier.align(Alignment.Center))
        !playback.ready && playback.reconnects == 0 -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Spinner()
            PadText(LocalStrings.current.loadingPlaylist(channel.name), 14f, color = ItvColors.OnPictureDim)
        }
    }
}

/** Por cima de tudo: não abriu (o porquê e o que fazer), a abrir um failover, ou a voltar a ligar. */
@Composable
private fun BoxScope.StageWarnings(channel: Channel, playback: MobilePlayback, full: Boolean) {
    val s = LocalStrings.current
    StageError(channel, playback)
    val failover = playback.core.onBackup?.takeIf { !playback.ready && !playback.core.wasPlaying && playback.reconnects == 0 }
    val top = Modifier.align(Alignment.TopCenter)
    if (failover != null) {
        if (full) {
            TuningPill(
                channel.name, reconnecting = false, attempt = 0, nextTryAt = 0L, waitMs = 0L, modifier = top,
                failover = s.backupConnectingTo(failover.label, failover.position, failover.total),
            )
        } else {
            ReconnectIsland(
                failover.label, 0L, 0L, top.padding(top = 10.dp), label = s.backupConnecting,
                badge = if (failover.total > 1) s.backupPosition(failover.position, failover.total) else null,
            )
        }
    }
    if (playback.reconnects > 0) {
        if (full) {
            TuningPill(channel.name, reconnecting = true, attempt = playback.reconnects, nextTryAt = playback.nextTryAt, waitMs = playback.retryDelayMs, modifier = top)
        } else {
            ReconnectIsland(channel.name, playback.nextTryAt, playback.retryDelayMs, top.padding(top = 10.dp))
        }
    }
}

/** O canal não abriu: o que se passou e a causa, a tentativa seguinte, "Tentar de novo" e, tocando em "Como resolver", os passos. */
@Composable
private fun BoxScope.StageError(channel: Channel, playback: MobilePlayback) {
    val failure = playback.failure ?: return
    val s = LocalStrings.current
    val info = failure.titleCard(s)
    var explaining by remember(channel) { mutableStateOf(false) }
    Column(
        Modifier.align(Alignment.Center).padding(16.dp).widthIn(max = 440.dp).clip(PhoneShapes.Card).background(Color.Black.copy(alpha = 0.78f)).verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PadText(info.title, 15f, weight = FontWeight.SemiBold, color = ItvColors.OnPicture, lines = 2)
        info.cause?.let { PadText(it, 13f, color = ItvColors.OnPictureDim, lines = 4) }
        failure.status(s)?.let { PadText(it, 12.5f, color = ItvColors.OnPictureFaint, digits = true) }
        if (explaining) info.fixes.forEach { PadText("• $it", 13.5f, Modifier.fillMaxWidth(), color = ItvColors.OnPicture, lines = 4) }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CardButton(s.retry, LocalAccent.current.brush) { playback.core.retry() }
            if (info.fixes.isNotEmpty() && !explaining) CardButton(s.howToFix, SolidColor(PhoneColors.HudButton)) { explaining = true }
            LocalDesktop.current?.FailedButton(channel) { title, onClick -> CardButton(title, SolidColor(PhoneColors.HudButton), onClick) }
        }
    }
}

@Composable
private fun CardButton(title: String, fill: Brush, onClick: () -> Unit) {
    Box(Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(fill).clickable(onClick = onClick).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        PadText(title, 13.5f, weight = FontWeight.SemiBold, color = Color.White)
    }
}

/** Para onde o vídeo escurece em baixo, por trás dos botões. */
private val NIGHT = Color(0xFF05070D)
