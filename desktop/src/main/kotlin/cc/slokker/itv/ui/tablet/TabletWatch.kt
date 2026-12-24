package cc.slokker.itv.ui.tablet

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.desktop.ui.WatchPage
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PlayerOption
import cc.slokker.itv.ui.state.PlaybackState

/** O que os botões por baixo do vídeo mudam fora daqui (ver TabletMain). [heard]: o canal extra que se ouve; null = o principal. */
internal class WatchActions(
    val heard: PlaybackState.SecondView?,
    val extras: Int,
    val big: Boolean,
    val onBig: () -> Unit,
    /** Escolher um canal: para juntar (null) ou para o lugar de um extra. */
    val onPick: (engine: Int?) -> Unit,
    val onClose: (engine: Int?) -> Unit,
    val onOption: (PlayerOption) -> Unit,
    val onEpg: (Channel) -> Unit,
    val onPip: (() -> Unit)?,
)

/** O canal em grande: num computador é outra página (ver WatchPage). */
@Composable
internal fun TabletWatch(vm: AppViewModel, data: PlaylistContent, current: Channel, playback: MobilePlayback, frame: TabletFrame, actions: WatchActions, channels: @Composable (Modifier) -> Unit) =
    WatchPage(vm, data, current, playback, frame, actions, channels)
