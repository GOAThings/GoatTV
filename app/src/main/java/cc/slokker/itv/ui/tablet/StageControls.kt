package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.LocalCorners
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PhoneShapes
import cc.slokker.itv.ui.mobile.PlayerSeek
import cc.slokker.itv.ui.mobile.RecBadge
import cc.slokker.itv.ui.mobile.ReconnectIsland
import cc.slokker.itv.ui.mobile.Spinner
import cc.slokker.itv.ui.mobile.label
import cc.slokker.itv.ui.player.TuningPill
import cc.slokker.itv.ui.player.engine.status
import cc.slokker.itv.ui.player.engine.titleCard
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent

/**
 * O que está por cima do vídeo grande ([full]: no ecrã todo): os botões, todos em baixo (ver [StageHud]), o que se passa com o canal
 * e o que se está a gravar. Com vários, cada imagem tem o nome, o X e o estado dela.
 */
@Composable
internal fun StageOverlay(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, extras: List<PlaybackState.SecondView>,
    heard: Int?, big: Boolean, full: Boolean, state: StageState, actions: StageActions,
) {
    val multi = extras.isNotEmpty()
    val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize()) {
        if (!multi) StageNotice(channel, playback)
        StageHud(vm, channel, playback, seek, extras, heard, big, full, state, actions)
        if (recordings.isNotEmpty()) {
            // O que é e até quando, como na TV. (Com vários canais, por baixo do nome do primeiro.)
            val detail = recordings.first().info.let { "${it.title} · ${LocalStrings.current.minutesLeft(minutesLeft(it.endMs, rememberNow()))}" }
            RecBadge(Modifier.align(Alignment.TopStart).then(if (full) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier).padding(start = if (full) 24.dp else 14.dp, top = if (multi) 58.dp else 14.dp), detail)
        }
        if (!multi) StageWarnings(channel, playback, full)
    }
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
        Modifier.align(Alignment.Center).padding(16.dp).widthIn(max = 440.dp).clip(LocalCorners.current.notice).background(Color.Black.copy(alpha = 0.78f)).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 18.dp),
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
