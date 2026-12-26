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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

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
 * Manter a tecla carregada não recua várias páginas. [mirrored]: nas línguas da direita para a esquerda, → também (o tema "ao lado da imagem" está virado).
 */
@Composable
fun Modifier.leftGoesBack(enabled: Boolean, mirrored: Boolean = false, onBack: () -> Unit): Modifier {
    if (!enabled) return this
    val focusManager = LocalFocusManager.current
    val right = mirrored && LocalLayoutDirection.current == LayoutDirection.Rtl
    fun mine(direction: FocusDirection) = direction == FocusDirection.Left || right && direction == FocusDirection.Right
    return this
        .focusProperties { onExit = { if (mine(requestedFocusDirection)) cancelFocusChange() } }
        .focusGroup()
        .onKeyEvent { e ->
            val to = when (e.key.nativeKeyCode) {
                AndroidKeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
                AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
                else -> return@onKeyEvent false
            }
            if (!mine(to) || e.type != KeyEventType.KeyDown) return@onKeyEvent false
            if (!focusManager.moveFocus(to) && e.repeats == 0) onBack()
            true
        }
}
