@file:JvmName("CoreWindowKt")

package androidx.core.view

import android.app.Window
import android.view.View

object WindowCompat {
    @JvmStatic
    fun setDecorFitsSystemWindows(window: Window, fits: Boolean) {}
}

object WindowInsetsCompat {
    object Type {
        @JvmStatic
        fun systemBars(): Int = 1
    }
}

/** Esconder as barras do sistema é, no Windows, encher o ecrã com a janela. */
class WindowInsetsControllerCompat(private val window: Window, view: View) {
    var systemBarsBehavior = 0

    fun hide(types: Int) {
        window.fullscreen = true
    }

    fun show(types: Int) {
        window.fullscreen = false
    }

    companion object {
        const val BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE = 2
    }
}
