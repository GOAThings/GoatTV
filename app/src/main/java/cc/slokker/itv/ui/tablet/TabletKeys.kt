package cc.slokker.itv.ui.tablet

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import cc.slokker.itv.MainActivity

/** O que uma tecla faz com o canal em grande. */
internal enum class TabletKey { PAUSE, FULL, LEAVE_FULL, PREVIOUS, NEXT }

/**
 * O que faz a tecla [code]: espaço pára e continua, F enche o ecrã ([full]: já está cheio) e Esc sai dele, Ctrl+↑ e Ctrl+↓
 * mudam de canal (as setas sozinhas são do sistema: andam de botão em botão).
 */
internal fun tabletKey(code: Int, ctrl: Boolean, full: Boolean): TabletKey? = when {
    ctrl && code == KeyEvent.KEYCODE_DPAD_UP -> TabletKey.PREVIOUS
    ctrl && code == KeyEvent.KEYCODE_DPAD_DOWN -> TabletKey.NEXT
    ctrl -> null
    code == KeyEvent.KEYCODE_SPACE -> TabletKey.PAUSE
    code == KeyEvent.KEYCODE_F -> TabletKey.FULL
    code == KeyEvent.KEYCODE_ESCAPE && full -> TabletKey.LEAVE_FULL
    else -> null
}

/**
 * Um teclado ligado ao tablet, enquanto o canal está em grande. A escrever num campo de texto as teclas são dele. O Ctrl
 * com as setas apanha-se antes de o ecrã o ver (andava de botão em botão); as outras só se ele não as quis, para o espaço
 * carregar no botão onde se está.
 */
@Composable
internal fun TabletKeys(full: Boolean, onKey: (TabletKey) -> Unit) {
    val activity = LocalContext.current as? MainActivity ?: return
    val filled by rememberUpdatedState(full)
    val act by rememberUpdatedState(onKey)
    DisposableEffect(activity) {
        activity.onKeyboard = keyboard@{ event, first ->
            if (event.action != KeyEvent.ACTION_DOWN || activity.currentFocus?.onCheckIsTextEditor() == true) return@keyboard false
            if (!event.isCtrlPressed && !event.hasNoModifiers()) return@keyboard false
            if (first != event.isCtrlPressed) return@keyboard false
            val key = tabletKey(event.keyCode, event.isCtrlPressed, filled) ?: return@keyboard false
            // Manter a tecla carregada não faz outra vez.
            if (event.repeatCount == 0) act(key)
            true
        }
        onDispose { activity.onKeyboard = null }
    }
}
