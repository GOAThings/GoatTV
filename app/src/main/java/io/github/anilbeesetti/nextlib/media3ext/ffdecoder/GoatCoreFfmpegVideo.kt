@file:OptIn(UnstableApi::class)

package io.github.anilbeesetti.nextlib.media3ext.ffdecoder

import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.VideoDecoderOutputBuffer
import cc.slokker.itv.ui.player.goatcore.SoftVideo
import java.util.TreeSet

/**
 * O descodificador de vídeo do FFmpeg do nextlib (o mesmo FFmpeg do som) para o motor GoatCore: o vídeo que nem o
 * descodificador da box nem o do Android tocam (o MPEG-2 em muitas boxes, um perfil de H.264/HEVC a mais…). É o que
 * substitui o VLC. Desenha cada imagem numa [Surface] (a do estágio da GPU: uma superfície onde o CPU
 * desenhou já não aceita um descodificador do sistema, e a do ecrã fica para o canal seguinte). Fica neste pacote
 * porque o descodificador do nextlib não é público.
 *
 * Uma entrada dá no máximo uma imagem, que sai pela ordem de mostrar (com as imagens B, atrás da entrada): a hora de
 * cada imagem é a mais antiga das que entraram e ainda não saíram (ou a que o FFmpeg lhe deu, se for uma delas).
 */
class GoatCoreFfmpegVideo(mime: String, csd: List<ByteArray>) : SoftVideo {
    private val decoder = FfmpegVideoDecoder(
        INPUT_BUFFERS, OUTPUT_BUFFERS, INITIAL_INPUT_SIZE, THREADS,
        Format.Builder().setSampleMimeType(mime).setInitializationData(parameters(mime, csd)).build(),
    ).apply { setOutputMode(C.VIDEO_OUTPUT_MODE_SURFACE_YUV) }

    /** As horas das imagens que entraram e ainda não saíram. */
    private val pending = TreeSet<Long>()

    override val name: String get() = decoder.name

    /** Uma imagem descodificada, pronta a desenhar com [render] e a largar com [release]. */
    class Frame internal constructor(internal val buffer: VideoDecoderOutputBuffer, override val ptsUs: Long) : SoftVideo.Frame {
        override val width: Int get() = buffer.width
        override val height: Int get() = buffer.height
        override fun release() = buffer.release()
    }

    /** Põe [data] (Annex B, com [ptsUs]) a descodificar; false se ainda não há onde (tirar imagens e tentar outra vez). */
    override fun queue(data: ByteArray, ptsUs: Long, keyframe: Boolean): Boolean {
        val input = decoder.dequeueInputBuffer() ?: return false
        input.ensureSpaceForWrite(data.size)
        input.data!!.put(data)
        input.flip()
        input.timeUs = ptsUs
        if (keyframe) input.addFlag(C.BUFFER_FLAG_KEY_FRAME)
        decoder.queueInputBuffer(input)
        synchronized(pending) {
            pending += ptsUs
            // Entradas que não deram imagem (dados estragados): não crescem sem fim.
            while (pending.size > MAX_PENDING) pending.pollFirst()
        }
        return true
    }

    /** A próxima imagem já descodificada, ou null. Lança a falha do FFmpeg, se houve. */
    override fun take(): Frame? {
        while (true) {
            val out = decoder.dequeueOutputBuffer() ?: return null
            if (out.isEndOfStream || out.shouldBeSkipped || out.width <= 0 || out.height <= 0) {
                out.release()
                continue
            }
            val pts = synchronized(pending) {
                if (pending.remove(out.timeUs)) out.timeUs else pending.pollFirst() ?: out.timeUs
            }
            return Frame(out, pts)
        }
    }

    /** Desenha [frame] em [surface] (o FFmpeg converte e copia para a janela). */
    override fun render(frame: SoftVideo.Frame, surface: Surface) = decoder.renderToSurface((frame as Frame).buffer, surface)

    /** Esquece o que está a meio (para recomeçar numa imagem-chave). */
    fun flush() {
        decoder.flush()
        synchronized(pending) { pending.clear() }
    }

    /**
     * Fecha o descodificador. O SimpleDecoder espera pela thread dele com join(): numa thread interrompida (o GoatCore
     * pára as suas assim) o join volta logo e o FFmpeg era fechado a meio de uma imagem (SIGABRT ao mudar de canal).
     * Espera-se com a interrupção posta de lado, e repõe-se no fim.
     */
    override fun release() {
        val interrupted = Thread.interrupted()
        try {
            decoder.release()
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    companion object {
        private const val INPUT_BUFFERS = 8
        private const val OUTPUT_BUFFERS = 8
        private const val INITIAL_INPUT_SIZE = 512 * 1024
        private const val MAX_PENDING = 32
        private val THREADS = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)

        /**
         * Os parâmetros como o nextlib os lê: em H.264 sempre dois (os SPS e os PPS), em HEVC sempre um. Um ASF ou um
         * AVI traz os dois juntos, ou nenhum (vêm nas imagens), e o nextlib falhava ao procurar o segundo.
         */
        internal fun parameters(mime: String, csd: List<ByteArray>): List<ByteArray> = when {
            mime == MimeTypes.VIDEO_H264 && csd.size != 2 -> {
                val nals = csd.flatMap(::nals)
                listOf(7, 8).map { type -> nals.filter { (it[4].toInt() and 0x1F) == type }.fold(ByteArray(0)) { a, b -> a + b } }
            }
            mime == MimeTypes.VIDEO_H265 && csd.isEmpty() -> listOf(ByteArray(0))
            else -> csd
        }

        /** Os NAL de [data] (Annex B), cada um com um código de início de 4 bytes. */
        private fun nals(data: ByteArray): List<ByteArray> {
            val starts = (0..data.size - 4).filter { data[it].toInt() == 0 && data[it + 1].toInt() == 0 && data[it + 2].toInt() == 1 }
            return starts.mapIndexed { n, at ->
                // O zero antes do código seguinte é dele (código de 4 bytes), e não deste NAL.
                var end = starts.getOrNull(n + 1) ?: data.size
                while (n + 1 < starts.size && end > at + 4 && data[end - 1].toInt() == 0) end--
                byteArrayOf(0, 0, 0, 1) + data.copyOfRange(at + 3, end)
            }
        }

        /** O FFmpeg da app descodifica o vídeo [mime]? */
        fun supports(mime: String): Boolean = runCatching { FfmpegLibrary.isAvailable() && FfmpegLibrary.supportsFormat(mime) }.getOrDefault(false)
    }
}
