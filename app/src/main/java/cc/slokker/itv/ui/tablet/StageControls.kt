package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PlayerSeek
import cc.slokker.itv.ui.morph.RoomLayer
import cc.slokker.itv.ui.morph.RoomHome
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.state.PlaybackState

/**
 * O que está por cima do vídeo grande ([full]: no ecrã todo): os botões, todos em baixo (ver [StageHud]), e as escolhas que se veem na
 * imagem ([room]). (O resto diz-se na ilha, ver MobileNotices.) Com vários, cada imagem tem o nome, o X e o estado dela. [sound]: o canal que
 * se ouve.
 */
@Composable
internal fun StageOverlay(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, extras: List<PlaybackState.SecondView>,
    heard: Int?, sound: ChannelPlayback, room: RoomHome, big: Boolean, full: Boolean, state: StageState, actions: StageActions,
) {
    val island = LocalIsland.current
    LaunchedEffect(state.controls) { if (state.controls) island?.stir() }
    Box(Modifier.fillMaxSize()) {
        StageHud(vm, channel, playback, seek, extras, heard, sound, room, big, full, state, actions)
        RoomLayer(room)
    }
}
