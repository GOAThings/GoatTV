package cc.slokker.itv

import android.app.Activity
import android.app.Window
import android.content.res.Configuration
import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** O que os ecrãs partilhados pedem à janela (no Android, a atividade): encher o ecrã, a janela pequena e o teclado. */
class MainActivity(app: ItvApp, configuration: Configuration, private val host: Host) : Activity(app, configuration) {
    interface Host {
        var fullscreen: Boolean

        /** A janela pequena, por cima das outras. */
        fun pip(on: Boolean)
        fun close()

        /** Está-se a escrever num campo de texto. */
        val typing: Boolean
    }

    private val window = object : Window {
        override fun getFullscreen(): Boolean = host.fullscreen

        override fun setFullscreen(fullscreen: Boolean) {
            host.fullscreen = fullscreen
        }
    }

    override fun getWindow(): Window = window

    override fun getCurrentFocus(): View = object : View(this) {
        override fun onCheckIsTextEditor(): Boolean = host.typing
    }

    override fun isInPictureInPictureMode(): Boolean = inPip

    override fun finish() = host.close()

    var inPip by mutableStateOf(false)
        private set
    val pipSupported: Boolean get() = true
    val pipClosing: Boolean get() = false

    @Suppress("UNUSED_PARAMETER")
    fun setPipOnLeave(enabled: Boolean) {}

    fun enterPip() {
        inPip = true
        host.pip(true)
    }

    fun leavePip() {
        inPip = false
        host.pip(false)
    }

    /** As teclas com o canal em grande (ver TabletKeys), antes de o ecrã as ver. */
    internal var onKeyboard: ((KeyEvent) -> Boolean)? = null
}
