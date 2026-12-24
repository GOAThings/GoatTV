package cc.slokker.itv.desktop.player

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

/**
 * O lugar de um canal na janela: onde a imagem fica, em píxeis, e que canal lá está. Todos os lugares à vista vão para o
 * mesmo palco (ver native/stage.h), por baixo dos menus: o Compose abre lá um buraco (ver AndroidView) e a imagem vê-se por ele.
 */
internal class VideoSpot {
    private var rect = Rect.Zero

    /** Estica a imagem para encher o lugar; senão fica com a forma dela. */
    var stretch = false
        set(value) {
            if (field == value) return
            field = value
            update()
        }

    @Volatile private var player = 0L

    /** O canal [player] passa a ver-se aqui. */
    fun show(player: Long) {
        this.player = player
        update()
    }

    /** O canal [player] sai daqui, se ainda cá estiver. */
    fun leave(player: Long) {
        if (this.player != player) return
        this.player = 0L
        update()
    }

    fun place(rect: Rect) {
        if (rect == this.rect) return
        this.rect = rect
        update()
    }

    fun add() {
        synchronized(spots) { if (this !in spots) spots += this }
        update()
    }

    fun remove() {
        synchronized(spots) { spots -= this }
        update()
    }

    /** O que se vê aqui agora, em [width]×[height]; null se não há imagem. */
    fun picture(width: Int, height: Int): Bitmap? {
        val shown = player
        if (shown == 0L || width < 2 || height < 2) return null
        val pixels = GoatNative.playerCapture(shown, width, height) ?: return null
        return Bitmap(org.jetbrains.skia.Bitmap().apply { installPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), pixels, width * 4) })
    }

    companion object {
        /** O palco da janela (0 sem ela, ou num computador que não o consegue abrir). */
        @Volatile var stage = 0L
            private set
        private val spots = ArrayList<VideoSpot>()

        /** Abre o palco por baixo da janela [window]. [silent]: nenhum som sai (os testes). false se não deu. */
        fun open(window: Long, silent: Boolean): Boolean {
            stage = GoatNative.stageCreate(window, silent)
            update()
            return stage != 0L
        }

        /** A cor por trás dos vídeos (vê-se por instantes ao mudar o tamanho da janela). */
        fun background(rgb: Int) {
            if (stage != 0L) GoatNative.stageBackground(stage, rgb)
        }

        fun close() {
            val s = stage
            stage = 0L
            if (s != 0L) GoatNative.stageDestroy(s)
        }

        private fun update() {
            val s = stage
            if (s == 0L) return
            synchronized(spots) {
                val shown = spots.filter { it.player != 0L && it.rect.width >= 1f && it.rect.height >= 1f }
                val rects = FloatArray(shown.size * 6)
                shown.forEachIndexed { i, spot ->
                    rects[i * 6] = spot.rect.left
                    rects[i * 6 + 1] = spot.rect.top
                    rects[i * 6 + 2] = spot.rect.width
                    rects[i * 6 + 3] = spot.rect.height
                    rects[i * 6 + 4] = 1f
                    rects[i * 6 + 5] = if (spot.stretch) 2f else 0f
                }
                GoatNative.stageLayout(s, LongArray(shown.size) { shown[it].player }, rects)
            }
        }
    }
}
