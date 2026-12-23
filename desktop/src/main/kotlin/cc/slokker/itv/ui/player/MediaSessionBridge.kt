package cc.slokker.itv.ui.player

import androidx.compose.runtime.Composable
import androidx.media3.common.Player

/** Os botões de média do teclado e o painel de som do Windows (ainda por ligar). */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun PlayerMediaSession(player: Player?, info: SessionInfo, controls: SessionControls, keepInBackground: Boolean, registerIdleStop: ((() -> Unit)?) -> Unit = {}) {}
