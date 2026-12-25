package cc.slokker.itv.ui.player.goatcore

import android.view.Surface

/** Um descodificador de vídeo da app (no CPU): amostras para dentro, imagens para desenhar para fora. */
interface SoftVideo {
    val name: String

    /** Uma imagem descodificada: desenha-se com [render] e larga-se com [release]. */
    interface Frame {
        val width: Int
        val height: Int
        val ptsUs: Long
        fun release()
    }

    /** Põe [data] a descodificar; false se ainda não há onde (tirar imagens e tentar outra vez). */
    fun queue(data: ByteArray, ptsUs: Long, keyframe: Boolean): Boolean

    /** A próxima imagem, ou null se ainda não há. Lança se não se descodifica. */
    fun take(): Frame?
    fun render(frame: Frame, surface: Surface)
    fun release()
}

/** Os descodificadores da app, para o que o aparelho não toca: o FFmpeg dela (ver [GoatFfmpeg]). */
object SoftDecoders {
    fun playsVideo(mime: String): Boolean = GoatFfmpeg.supports(mime)

    fun playsAudio(mime: String): Boolean = GoatFfmpeg.supports(mime)

    /** [width] e [height]: o que o contentor diz (os formatos antigos não o trazem nas imagens). */
    fun video(mime: String, init: List<ByteArray>, width: Int, height: Int): SoftVideo = FfmpegVideo(FfmpegParams.of(mime, init, width, height, 0, 0))

    fun audio(mime: String, sampleRate: Int, channels: Int, init: List<ByteArray>): SoundDecoder =
        FfmpegAudio(FfmpegParams.of(mime, init, 0, 0, sampleRate, channels))
}
