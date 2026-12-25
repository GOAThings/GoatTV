package cc.slokker.itv.ui.morph

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import cc.slokker.itv.ui.tablet.LocalDesktop
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/** O que um comando ou um teclado mandam a um popup da ilha: é o mesmo para os dois, e quem o recebe é que sabe o que está escolhido. */
internal interface PopupKeys {
    /** Uma seta ([dx] para o lado em que se lê). false: para esse lado não há nada, e a tecla é de quem está por baixo. */
    fun move(dx: Int, dy: Int): Boolean
    fun ok()

    /** OK carregado um bocado; false: é o mesmo que carregar. */
    fun hold(): Boolean = false
    fun digit(n: Int): Boolean = false
    fun erase(): Boolean = false

    /** Também fica com as teclas que não lhe dizem nada: é preciso responder-lhe. */
    val all: Boolean get() = false

    /** Está-se a escrever num campo dele: só são dele ↑ ↓, o Enter e o Voltar. */
    val writes: Boolean get() = false
}

/** Escolhe-se com um comando (ou um teclado ligado a um tablet): não há dedo nem rato, e o que é só para eles não se mostra. */
@Composable
internal fun withRemote(): Boolean = LocalDesktop.current == null && LocalInputModeManager.current.inputMode == InputMode.Keyboard

/** As teclas de um teclado, para quem tiver o popup que está à vista. */
internal class PopupTyping {
    private var from: PopupKeys? = null
    private var downAt = 0L
    private var held = false

    /** true: a tecla era de [keys]. */
    fun onKey(keys: PopupKeys, onBack: (() -> Unit)?, e: KeyEvent, rtl: Boolean): Boolean {
        val down = e.type == KeyEventType.KeyDown
        if (keys.writes && e.key !in WRITING) return false
        when (e.key) {
            Key.DirectionLeft, Key.DirectionRight -> return (down && keys.move(if ((e.key == Key.DirectionRight) != rtl) 1 else -1, 0)) || keys.all
            Key.DirectionUp, Key.DirectionDown -> return (down && keys.move(0, if (e.key == Key.DirectionDown) 1 else -1)) || keys.all
            Key.Tab -> return (down && (keys.move(1, 0) || keys.move(0, 1))) || keys.all
            Key.Escape, Key.Back -> {
                if (onBack == null) return keys.all
                if (down) onBack()
            }
            // (Só conta o que se carregou já com ele à vista.)
            Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar -> {
                val now = System.nanoTime()
                when {
                    down && (from !== keys || downAt == 0L) -> {
                        from = keys
                        downAt = now
                        held = false
                    }
                    down -> if (!held && now - downAt > HOLD_NS) held = keys.hold()
                    from === keys && downAt != 0L -> {
                        downAt = 0L
                        if (!held) keys.ok()
                    }
                }
            }
            Key.Backspace, Key.Delete -> return (down && keys.erase()) || keys.all
            else -> {
                val digit = DIGITS.indexOf(e.key).takeIf { it >= 0 } ?: PAD.indexOf(e.key)
                return (digit >= 0 && down && keys.digit(digit)) || keys.all
            }
        }
        return true
    }

    private companion object {
        const val HOLD_NS = 500_000_000L
        val WRITING = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Escape, Key.Back)
        val DIGITS = listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)
        val PAD = listOf(Key.NumPad0, Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9)
    }
}
