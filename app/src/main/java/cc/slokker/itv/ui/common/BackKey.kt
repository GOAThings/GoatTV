package cc.slokker.itv.ui.common

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager

/**
 * Trata a tecla Voltar antes do Compose. Sem isto, a primeira pressão só tira o foco do
 * grupo atual (FocusDirection.Exit) e é preciso carregar duas vezes.
 * [onBack] devolve false para deixar a tecla seguir (ex.: para um nível de fora).
 */
fun Modifier.onBackKey(onBack: () -> Boolean): Modifier = onPreviewKeyEvent { e ->
    if (e.key.nativeKeyCode != AndroidKeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
    // Consome as duas metades da tecla; a ação corre ao largar.
    if (e.type == KeyEventType.KeyUp) onBack() else true
}

/**
 * Numa subpágina, ← faz de Voltar quando não há para onde ir à esquerda dentro dela. O que trata ← por si
 * (teclado do PIN, campos de texto, escolhas lado a lado) fica com a tecla; o foco nunca sai da página por ←.
 * Manter a tecla carregada não recua várias páginas.
 */
@Composable
fun Modifier.leftGoesBack(enabled: Boolean, onBack: () -> Unit): Modifier {
    if (!enabled) return this
    val focusManager = LocalFocusManager.current
    return this
        .focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Left) cancelFocusChange() } }
        .focusGroup()
        .onKeyEvent { e ->
            if (e.key.nativeKeyCode != AndroidKeyEvent.KEYCODE_DPAD_LEFT || e.type != KeyEventType.KeyDown) return@onKeyEvent false
            if (!focusManager.moveFocus(FocusDirection.Left) && e.nativeKeyEvent.repeatCount == 0) onBack()
            true
        }
}
