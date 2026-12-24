@file:OptIn(ExperimentalComposeUiApi::class)

package cc.slokker.itv.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.MainActivity
import cc.slokker.itv.R
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.Spinner
import cc.slokker.itv.ui.mobile.pauseOrResume
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.tablet.StageState
import cc.slokker.itv.ui.theme.GoatPalette
import cc.slokker.itv.ui.theme.ItvColors
import java.awt.Point
import java.awt.Window
import kotlin.math.abs

/**
 * O que está por cima do canal na janela pequena: com o rato em cima dela, voltar à grande, a pausa e fechar. Arrasta-se por
 * qualquer sítio, e dois cliques voltam à grande.
 */
@Composable
internal fun SmallWindow(vm: AppViewModel, channel: Channel, playback: MobilePlayback, state: StageState, window: Window) {
    val main = LocalContext.current as? MainActivity ?: return
    val s = LocalStrings.current
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().moves(window) { main.leavePip() }) {
        when {
            playback.failure != null -> Icon(ItvIcons.Warning, null, tint = GoatPalette.Warning, modifier = Modifier.align(Alignment.Center).size(34.dp))
            !playback.ready || playback.freeze != null -> Spinner(Modifier.align(Alignment.Center))
        }
        AnimatedVisibility(state.controls, enter = fadeIn(tween(120)), exit = fadeOut(tween(180))) {
            Box(Modifier.fillMaxSize().background(SHADE).padding(10.dp)) {
                SmallButton(ItvIcons.FullscreenExit, desktopText(R.string.large_window), Modifier.align(Alignment.TopStart)) { main.leavePip() }
                SmallButton(ItvIcons.Close, s.close, Modifier.align(Alignment.TopEnd)) { main.finish() }
                if (playback.failure != null || playback.ready) {
                    SmallButton(if (playback.playing) ItvIcons.Pause else ItvIcons.Play, if (playback.playing) s.pause else s.resume, Modifier.align(Alignment.Center), size = 58) {
                        playback.pauseOrResume(catchup)
                        state.touch()
                    }
                }
                Column(Modifier.align(Alignment.BottomStart).padding(start = 6.dp, end = 52.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    PadText(channel.name, 16f, weight = FontWeight.Bold, color = Color.White)
                    playback.programme?.let { PadText(it, 13.5f, color = ItvColors.OnPictureDim) }
                }
                SmallButton(if (AppVolume.muted || AppVolume.level == 0f) VolumeIcons.Muted else VolumeIcons.High, desktopText(R.string.volume), Modifier.align(Alignment.BottomEnd)) {
                    AppVolume.mute()
                    state.touch()
                }
            }
        }
    }
}

@Composable
private fun SmallButton(icon: ImageVector, title: String, modifier: Modifier, size: Int = 40, onClick: () -> Unit) {
    Box(
        modifier.size(size.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)).clickable(onClick = onClick).semantics { contentDescription = title },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size((size * 0.55f).dp)) }
}

/** Arrasta a janela [window] pelo que está aqui; [onDouble]: dois cliques seguidos sem a mexer. */
@Composable
private fun Modifier.moves(window: Window, onDouble: () -> Unit): Modifier {
    val double by rememberUpdatedState(onDouble)
    return pointerInput(window) {
        var clicked = 0L
        awaitEachGesture {
            val down = awaitFirstDown()
            // As posições no ecrã: as da janela mudam com ela.
            val mouse = currentEvent.awtEventOrNull?.locationOnScreen ?: return@awaitEachGesture
            val from: Point = window.location
            var moved = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull() ?: break
                if (!change.pressed) break
                val at = event.awtEventOrNull?.locationOnScreen ?: continue
                if (!moved && abs(at.x - mouse.x) + abs(at.y - mouse.y) < 4) continue
                moved = true
                change.consume()
                window.setLocation(from.x + at.x - mouse.x, from.y + at.y - mouse.y)
            }
            if (!moved && down.uptimeMillis - clicked < DOUBLE_CLICK_MS) double()
            clicked = if (moved) 0L else down.uptimeMillis
        }
    }
}

private val SHADE = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.55f), 0.32f to Color.Black.copy(alpha = 0.12f), 0.6f to Color.Black.copy(alpha = 0.12f), 1f to Color.Black.copy(alpha = 0.78f),
)
private const val DOUBLE_CLICK_MS = 400L
