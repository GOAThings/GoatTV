package cc.slokker.itv.ui.player

import cc.slokker.itv.ui.theme.ItvShapes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.playback.IdleWatch
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import androidx.tv.material3.Icon

/**
 * Ninguém respondeu ao "Ainda estás a ver?" da ilha (definição idle_stop, ver playback/IdleWatch) e o canal parou: o botão volta a ele
 * ([onWatchAgain]; o AppViewModel já saiu do estado de parado).
 */
@Composable
internal fun IdleStopped(vm: AppViewModel, onWatchAgain: () -> Unit) {
    val phase by vm.idlePhase.collectAsStateWithLifecycle()
    if (phase != IdleWatch.STOPPED) return
    val s = LocalStrings.current
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val accent = LocalAccent.current
    // Tira o foco do que está por baixo: na TV, o OK carrega logo no botão.
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // Come os toques por cima do que está por baixo.
    Box(Modifier.fillMaxSize().background(Color(0xF2000000)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(ItvIcons.Sleep, contentDescription = null, tint = ItvColors.OnPictureDim, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(18.dp))
            Text(s.idleStoppedTitle, style = MaterialTheme.typography.headlineSmall, color = ItvColors.OnPicture, textAlign = TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            Box(
                Modifier
                    .clip(ItvShapes.Capsule)
                    .background(if (focused) accent.start.copy(alpha = 0.35f) else Color(0x33FFFFFF))
                    .border(2.dp, if (focused) accent.start else Color.Transparent, ItvShapes.Capsule)
                    .onFocusChanged { focused = it.isFocused }
                    .focusRequester(focus)
                    .clickable {
                        vm.idleWatchAgain()
                        onWatchAgain()
                    }
                    .padding(horizontal = 36.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(s.idleWatchAgain, style = MaterialTheme.typography.titleMedium, color = ItvColors.OnPicture)
            }
        }
    }
}
