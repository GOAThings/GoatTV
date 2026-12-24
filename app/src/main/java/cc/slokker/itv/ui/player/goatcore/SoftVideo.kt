package cc.slokker.itv.ui.player.goatcore

import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.GoatCoreFfmpegAudio
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.GoatCoreFfmpegVideo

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

/** Os descodificadores da app: o nosso FFmpeg ([GoatFfmpeg]) em tudo o que ele sabe, e o do nextlib no resto. */
@OptIn(UnstableApi::class)
object SoftDecoders {
    /** Testes: `adb shell setprop debug.goattv.nextlib 1` volta ao do nextlib primeiro, para comparar. */
    private val nextlibFirst: Boolean = cc.slokker.itv.ui.player.engine.PLAYER_LOGS && runCatching {
        Runtime.getRuntime().exec(arrayOf("getprop", "debug.goattv.nextlib")).inputStream.bufferedReader().readText().trim() == "1"
    }.getOrDefault(false)

    private fun oursVideo(mime: String) = GoatFfmpeg.supports(mime) && !(nextlibFirst && GoatCoreFfmpegVideo.supports(mime))
    private fun oursAudio(mime: String) = GoatFfmpeg.supports(mime) && !(nextlibFirst && GoatCoreFfmpegAudio.supports(mime))

    fun playsVideo(mime: String): Boolean = GoatFfmpeg.supports(mime) || GoatCoreFfmpegVideo.supports(mime)

    fun playsAudio(mime: String): Boolean = GoatFfmpeg.supports(mime) || GoatCoreFfmpegAudio.supports(mime)

    /** [width] e [height]: o que o contentor diz (os formatos antigos não o trazem nas imagens). */
    fun video(mime: String, init: List<ByteArray>, width: Int, height: Int): SoftVideo =
        if (!oursVideo(mime)) GoatCoreFfmpegVideo(mime, init) else FfmpegVideo(FfmpegParams.of(mime, init, width, height, 0, 0))

    fun audio(mime: String, sampleRate: Int, channels: Int, init: List<ByteArray>): SoundDecoder =
        if (!oursAudio(mime)) GoatCoreFfmpegAudio(mime, sampleRate, channels, init) else FfmpegAudio(FfmpegParams.of(mime, init, 0, 0, sampleRate, channels))
}
