package cc.slokker.itv.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import cc.slokker.itv.desktop.player.MediaPanel

/**
 * Os botões de média do teclado (e dos auscultadores) e o canal no painel de som do Windows. [keepInBackground] e
 * [registerIdleStop] são da notificação do Android: aqui a app continua sempre a dar.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun PlayerMediaSession(player: Player?, info: SessionInfo, controls: SessionControls, keepInBackground: Boolean, registerIdleStop: ((() -> Unit)?) -> Unit = {}) {
    val now by rememberUpdatedState(controls)
    var state by remember(player) { mutableIntStateOf(MediaPanel.stateOf(player)) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                state = MediaPanel.stateOf(player)
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    DisposableEffect(Unit) {
        MediaPanel.onButton = { button ->
            now.onCommand()
            when (button) {
                MediaPanel.PLAY -> if (state == MediaPanel.STOPPED) now.resume() else now.play()
                MediaPanel.PAUSE -> if (now.canPause) now.pause() else now.stop()
                MediaPanel.STOP -> now.stop()
                MediaPanel.NEXT -> now.next()
                MediaPanel.PREVIOUS -> now.previous()
            }
        }
        onDispose {
            MediaPanel.onButton = null
            MediaPanel.show(MediaPanel.CLOSED)
        }
    }
    LaunchedEffect(state, info.title, info.programme) { MediaPanel.show(state, info.programme ?: info.title, if (info.programme == null) "" else info.title) }
}
