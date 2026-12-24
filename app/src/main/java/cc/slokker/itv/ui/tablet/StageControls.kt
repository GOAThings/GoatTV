package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.mobile.LocalCorners
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PlayerSeek
import cc.slokker.itv.ui.morph.RoomLayer
import cc.slokker.itv.ui.morph.RoomMenu
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.player.engine.status
import cc.slokker.itv.ui.player.engine.titleCard
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent

/**
 * O que está por cima do vídeo grande ([full]: no ecrã todo): os botões, todos em baixo (ver [StageHud]), e o erro do canal. (O resto
 * diz-se na ilha, ver MobileNotices.) Com vários, cada imagem tem o nome, o X e o estado dela. [sound]: o canal que se ouve.
 */
@Composable
internal fun StageOverlay(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, extras: List<PlaybackState.SecondView>,
    heard: Int?, sound: ChannelPlayback, room: RoomMenu, big: Boolean, full: Boolean, state: StageState, actions: StageActions,
) {
    val island = LocalIsland.current
    LaunchedEffect(state.controls) { if (state.controls) island?.stir() }
    Box(Modifier.fillMaxSize()) {
        StageHud(vm, channel, playback, seek, extras, heard, sound, room, big, full, state, actions)
        if (extras.isEmpty()) StageError(channel, playback)
        RoomLayer(room)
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
