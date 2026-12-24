package cc.slokker.itv.desktop.player

import androidx.media3.common.Player
import java.awt.EventQueue

/** A entrada da app no painel de som do Windows, com os botões de média do teclado (ver native/media.h). Uma só, a da janela. */
internal object MediaPanel {
    const val PLAY = 0
    const val PAUSE = 1
    const val STOP = 2
    const val NEXT = 3
    const val PREVIOUS = 4

    const val CLOSED = 0
    const val STOPPED = 1
    const val PLAYING = 2
    const val PAUSED = 3

    private var panel = 0L

    /** O que fazer com cada botão (na thread da janela). */
    var onButton: ((Int) -> Unit)? = null

    fun open(window: Long) {
        panel = GoatNative.mediaOpen(window)
        GoatNative.onMediaButton = { button -> EventQueue.invokeLater { onButton?.invoke(button) } }
    }

    fun close() {
        GoatNative.onMediaButton = null
        if (panel != 0L) GoatNative.mediaClose(panel)
        panel = 0L
    }

    fun show(state: Int, title: String = "", subtitle: String = "") {
        if (panel != 0L) GoatNative.mediaShow(panel, state, title, subtitle)
    }

    fun stateOf(player: Player?): Int = when {
        player == null -> CLOSED
        player.playbackState == Player.STATE_IDLE -> STOPPED
        player.playWhenReady -> PLAYING
        else -> PAUSED
    }
}
