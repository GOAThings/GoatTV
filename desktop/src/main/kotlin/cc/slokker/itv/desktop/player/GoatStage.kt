package cc.slokker.itv.desktop.player

import java.awt.image.BufferedImage

/** Como a imagem encaixa no sítio dela. */
enum class PictureFit { FIT, FILL, STRETCH }

/** O sítio de um canal na janela, em píxeis. */
data class StageTile(val channel: GoatChannel, val x: Float, val y: Float, val width: Float, val height: Float, val alpha: Float = 1f, val fit: PictureFit = PictureFit.FIT)

/** O que o ecrã diz da fluidez (ver Stage::Numbers). [gaps]: refrescamentos entre cada imagem mostrada e a anterior (1, 2, 3, 4 ou mais). */
class StageNumbers(v: LongArray) {
    val presents = v[0]
    val gaps = v.copyOfRange(1, 5)
    val refreshHz = v[5] / 1000.0
    val width = v[6]
    val height = v[7]
    val drawMs = v[8] / 1000.0
    val worstDrawMs = v[9] / 1000.0
}

/** Os vídeos todos da janela, num só palco por baixo dos menus. */
class GoatStage private constructor(internal val handle: Long) {
    @Volatile private var closed = false

    fun layout(tiles: List<StageTile>) {
        if (closed) return
        // Um canal que ainda não abriu tem o sítio dele a preto.
        val players = LongArray(tiles.size) { tiles[it].channel.handle }
        val rects = FloatArray(tiles.size * 6)
        tiles.forEachIndexed { i, t ->
            rects[i * 6] = t.x
            rects[i * 6 + 1] = t.y
            rects[i * 6 + 2] = t.width
            rects[i * 6 + 3] = t.height
            rects[i * 6 + 4] = t.alpha
            rects[i * 6 + 5] = t.fit.ordinal.toFloat()
        }
        GoatNative.stageLayout(handle, players, rects)
    }

    fun background(rgb: Int) = GoatNative.stageBackground(handle, rgb)

    val numbers: StageNumbers get() = StageNumbers(GoatNative.stageNumbers(handle))

    /** O que está no palco agora (só os vídeos, sem os menus). */
    fun picture(): BufferedImage? {
        val size = IntArray(2)
        val pixels = GoatNative.stagePicture(handle, size) ?: return null
        val image = BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_RGB)
        val row = IntArray(size[0])
        for (y in 0 until size[1]) {
            for (x in 0 until size[0]) {
                val i = (y * size[0] + x) * 4
                row[x] = ((pixels[i + 2].toInt() and 255) shl 16) or ((pixels[i + 1].toInt() and 255) shl 8) or (pixels[i].toInt() and 255)
            }
            image.setRGB(0, y, size[0], 1, row, 0, size[0])
        }
        return image
    }

    fun close() {
        if (closed) return
        closed = true
        GoatNative.stageDestroy(handle)
    }

    companion object {
        /** [window]: o HWND da janela da app. null se este PC não tem como mostrar vídeo. */
        fun open(window: Long, silent: Boolean = false): GoatStage? = GoatNative.stageCreate(window, silent).takeIf { it != 0L }?.let(::GoatStage)
    }
}
