package cc.slokker.itv.ui.player.goatcore

import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TreeSet

/**
 * O nosso FFmpeg (libgoatffmpeg.so; o código nativo e como se compila estão em ffmpeg-android/): lê os contentores que
 * o Media3 não lê ([FfmpegExtractor]) e descodifica os formatos que o aparelho não toca (WMV,
 * VC-1, Sorenson, RealVideo, WMA…). Não abre ligações: os bytes vêm sempre pela app.
 */
internal object GoatFfmpeg {
    /** De onde o FFmpeg lê, chamado do código nativo. Nunca lança: devolve 0 no fim e -1 se falhou (e guarda a razão). */
    interface Source {
        fun read(buffer: ByteArray, size: Int): Int
    }

    val available: Boolean by lazy {
        runCatching { System.loadLibrary("goatffmpeg") }.onFailure { Log.w("GoatCore", "goatffmpeg: ${it.message}") }.isSuccess
    }

    /** Os formatos que os leitores do Media3 e o nosso também entregam, pelo nome do FFmpeg (o do formato, que nem sempre é o do descodificador). */
    private val names = mapOf(
        MimeTypes.VIDEO_H264 to "h264",
        MimeTypes.VIDEO_H265 to "hevc",
        MimeTypes.VIDEO_VP8 to "vp8",
        MimeTypes.VIDEO_VP9 to "vp9",
        MimeTypes.VIDEO_AV1 to "av1",
        MimeTypes.VIDEO_MPEG2 to "mpeg2video",
        MimeTypes.VIDEO_MPEG to "mpeg1video",
        MimeTypes.AUDIO_AAC to "aac",
        MimeTypes.AUDIO_MPEG to "mp3",
        MimeTypes.AUDIO_MPEG_L1 to "mp1",
        MimeTypes.AUDIO_MPEG_L2 to "mp2",
        MimeTypes.AUDIO_AC3 to "ac3",
        MimeTypes.AUDIO_E_AC3 to "eac3",
        MimeTypes.AUDIO_E_AC3_JOC to "eac3",
        MimeTypes.AUDIO_TRUEHD to "truehd",
        MimeTypes.AUDIO_DTS to "dts",
        MimeTypes.AUDIO_DTS_HD to "dts",
        MimeTypes.AUDIO_VORBIS to "vorbis",
        MimeTypes.AUDIO_OPUS to "opus",
        MimeTypes.AUDIO_FLAC to "flac",
        MimeTypes.AUDIO_ALAC to "alac",
        MimeTypes.AUDIO_AMR_NB to "amr_nb",
        MimeTypes.AUDIO_AMR_WB to "amr_wb",
        MimeTypes.AUDIO_MLAW to "pcm_mulaw",
        MimeTypes.AUDIO_ALAW to "pcm_alaw",
        MimeTypes.VIDEO_VC1 to "vc1",
        MimeTypes.VIDEO_H263 to "h263",
        MimeTypes.VIDEO_MP4V to "mpeg4",
        MimeTypes.VIDEO_DIVX to "mpeg4",
        MimeTypes.VIDEO_MP42 to "msmpeg4v2",
        MimeTypes.VIDEO_MP43 to "msmpeg4v3",
        MimeTypes.VIDEO_MJPEG to "mjpeg",
    )

    /** O tipo das faixas que só o nosso FFmpeg descodifica, com o nome do codec ("video/x-ffmpeg-wmv2"). */
    const val VIDEO = "video/x-ffmpeg-"
    const val AUDIO = "audio/x-ffmpeg-"

    fun nameOf(mime: String): String? = when {
        mime.startsWith(VIDEO) -> mime.removePrefix(VIDEO)
        mime.startsWith(AUDIO) -> mime.removePrefix(AUDIO)
        else -> names[mime]
    }

    fun supports(mime: String): Boolean {
        val name = nameOf(mime) ?: return false
        return available && codecId(name).let { it != 0 && hasDecoder(it) }
    }

    @JvmStatic external fun probe(head: ByteArray): String?

    @JvmStatic external fun inputOpen(source: Source): Long
    @JvmStatic external fun inputClose(input: Long)
    @JvmStatic external fun inputStreams(input: Long): Int
    @JvmStatic external fun inputContainer(input: Long): String
    @JvmStatic external fun inputParams(input: Long, stream: Int): ByteArray?
    @JvmStatic external fun inputLanguage(input: Long, stream: Int): ByteArray?
    @JvmStatic external fun inputPacket(input: Long, meta: LongArray): ByteArray?

    @JvmStatic external fun codecId(name: String): Int
    @JvmStatic external fun codecName(id: Int): String
    @JvmStatic external fun hasDecoder(id: Int): Boolean
    @JvmStatic external fun decoderOpen(params: ByteArray, threads: Int): Long
    @JvmStatic external fun decoderClose(decoder: Long)
    @JvmStatic external fun decoderSend(decoder: Long, data: ByteArray, ptsUs: Long, key: Boolean): Int
    @JvmStatic external fun videoFrame(decoder: Long, meta: LongArray): Long
    @JvmStatic external fun frameFree(frame: Long)
    @JvmStatic external fun frameRender(decoder: Long, frame: Long, surface: Surface): Boolean
    @JvmStatic external fun audioFrame(decoder: Long, meta: LongArray): ByteArray?
}

/** Os parâmetros de uma faixa como o código nativo os troca: [FIELDS] números e, a seguir, o extradata. */
internal class FfmpegParams(val bytes: ByteArray) {
    private val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    val video: Boolean get() = b.getInt(0) == 0
    val audio: Boolean get() = b.getInt(0) == 1
    val codec: Int get() = b.getInt(4)
    val width: Int get() = b.getInt(12)
    val height: Int get() = b.getInt(16)
    val pixelRatio: Float get() = if (b.getInt(20) > 0 && b.getInt(24) > 0) b.getInt(20).toFloat() / b.getInt(24) else 1f
    val sampleRate: Int get() = b.getInt(28)
    val channels: Int get() = b.getInt(32)
    val default: Boolean get() = b.getInt(52) == 1
    val extra: ByteArray get() = bytes.copyOfRange(FIELDS * 4, bytes.size)

    companion object {
        const val FIELDS = 16

        /** Os de uma faixa [mime]: os que o [FfmpegExtractor] pôs em [init], ou feitos do que outro leitor disse dela. */
        fun of(mime: String, init: List<ByteArray>, width: Int, height: Int, sampleRate: Int, channels: Int): FfmpegParams {
            if (mime.startsWith(GoatFfmpeg.VIDEO) || mime.startsWith(GoatFfmpeg.AUDIO)) return FfmpegParams(init.first())
            val extra = extra(mime, init)
            val out = ByteBuffer.allocate(FIELDS * 4 + extra.size).order(ByteOrder.LITTLE_ENDIAN)
            out.putInt(0, if (mime.startsWith("video/")) 0 else 1)
            out.putInt(4, GoatFfmpeg.nameOf(mime)?.let(GoatFfmpeg::codecId) ?: 0)
            out.putInt(12, width.coerceAtLeast(0))
            out.putInt(16, height.coerceAtLeast(0))
            out.putInt(28, sampleRate.coerceAtLeast(0))
            out.putInt(32, channels.coerceAtLeast(0))
            out.position(FIELDS * 4)
            out.put(extra)
            return FfmpegParams(out.array())
        }

        /** O que o FFmpeg precisa de saber antes da primeira amostra, na forma dele: cada leitor dá-o à sua maneira. */
        internal fun extra(mime: String, init: List<ByteArray>): ByteArray = when (mime) {
            // As duas cabeças numa só, cada uma com o tamanho antes (entre elas, a dos comentários, vazia).
            MimeTypes.AUDIO_VORBIS -> if (init.size < 2) ByteArray(0) else size16(init[0]) + init[0] + byteArrayOf(0, 0) + size16(init[1]) + init[1]
            // Dentro de uma caixa "alac", como num MP4.
            MimeTypes.AUDIO_ALAC -> init.firstOrNull()?.let { ByteBuffer.allocate(12 + it.size).putInt(12 + it.size).putInt(0x616c6163).putInt(0).put(it).array() } ?: ByteArray(0)
            // Só a primeira (as outras são contas do Android), ou nenhuma.
            MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_OPUS -> init.firstOrNull() ?: ByteArray(0)
            MimeTypes.AUDIO_FLAC, MimeTypes.VIDEO_VP8, MimeTypes.VIDEO_VP9 -> ByteArray(0)
            else -> init.fold(ByteArray(0)) { a, b -> a + b }
        }

        private fun size16(data: ByteArray) = byteArrayOf((data.size shr 8).toByte(), data.size.toByte())
    }
}

/**
 * A hora de cada imagem que sai. Há contentores (o ASF) que só dizem a ordem de descodificar: com imagens B, a hora que
 * entrou com uma imagem não é a dela. Vê-se isso na primeira que sai a andar para trás, e daí em diante cada imagem leva
 * a hora mais antiga das que entraram.
 */
internal class FrameTimes(private val delay: Int) {
    private val pending = TreeSet<Long>()
    private var last = Long.MIN_VALUE
    private var reordered = false

    fun queued(ptsUs: Long) {
        pending += ptsUs
        // Entradas que não deram imagem não ficam a atrasar as outras.
        while (pending.size > delay) pending.pollFirst()
    }

    fun shown(ptsUs: Long): Long {
        if (ptsUs < last) reordered = true
        val at = if (!reordered && pending.remove(ptsUs)) ptsUs else pending.pollFirst() ?: ptsUs
        last = at
        return at
    }
}

/** O vídeo pelo nosso FFmpeg. Usa-se de uma só thread. */
@OptIn(UnstableApi::class)
internal class FfmpegVideo(params: FfmpegParams) : SoftVideo {
    private var decoder = GoatFfmpeg.decoderOpen(params.bytes, THREADS).also { check(it != 0L) { "ffmpeg cannot open ${GoatFfmpeg.codecName(params.codec)}" } }
    // No H.264 e no HEVC as imagens B podem ficar muito para trás.
    private val times = FrameTimes(if (GoatFfmpeg.codecName(params.codec) in DEEP) MAX_DEEP else THREADS + MAX_REORDER)
    private val meta = LongArray(5)
    private var bad = 0

    override val name: String = "goat ${GoatFfmpeg.codecName(params.codec)}"

    private class Image(val handle: Long, override val width: Int, override val height: Int, override val ptsUs: Long) : SoftVideo.Frame {
        override fun release() = GoatFfmpeg.frameFree(handle)
    }

    override fun queue(data: ByteArray, ptsUs: Long, keyframe: Boolean): Boolean {
        when (GoatFfmpeg.decoderSend(decoder, data, ptsUs, keyframe)) {
            0 -> bad = 0
            1 -> return false
            // Uma imagem estragada salta-se; todas, é um formato que não dá.
            else -> check(++bad < MAX_BAD) { "ffmpeg cannot decode this video" }
        }
        times.queued(ptsUs)
        return true
    }

    override fun take(): SoftVideo.Frame? {
        while (true) {
            val f = GoatFfmpeg.videoFrame(decoder, meta)
            if (f == 0L) return null
            if (meta[0] > 0 && meta[1] > 0) return Image(f, meta[0].toInt(), meta[1].toInt(), times.shown(meta[2]))
            GoatFfmpeg.frameFree(f)
        }
    }

    override fun render(frame: SoftVideo.Frame, surface: Surface) {
        GoatFfmpeg.frameRender(decoder, (frame as Image).handle, surface)
    }

    override fun release() {
        val d = decoder
        decoder = 0
        if (d != 0L) GoatFfmpeg.decoderClose(d)
    }

    private companion object {
        val THREADS = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        const val MAX_REORDER = 4
        const val MAX_DEEP = 32
        val DEEP = setOf("h264", "hevc")
        const val MAX_BAD = 100
    }
}

/** O som pelo nosso FFmpeg, em PCM de 16 bits. Usa-se de uma só thread. */
internal class FfmpegAudio(params: FfmpegParams) : SoundDecoder {
    private var decoder = GoatFfmpeg.decoderOpen(params.bytes, 1).also { check(it != 0L) { "ffmpeg cannot open ${GoatFfmpeg.codecName(params.codec)}" } }
    private val meta = LongArray(2)
    private val ready = ArrayDeque<Pair<ByteArray, Long>>()

    override var sampleRate = params.sampleRate
        private set
    override var channels = params.channels
        private set

    override fun queue(data: ByteArray, ptsUs: Long): Boolean {
        if (ready.isNotEmpty()) return false
        if (GoatFfmpeg.decoderSend(decoder, data, ptsUs, true) == 1) return false
        // Um bloco de WMA dá várias tramas: cada uma a seguir à outra.
        var at = ptsUs
        while (true) {
            val pcm = GoatFfmpeg.audioFrame(decoder, meta) ?: break
            sampleRate = meta[0].toInt()
            channels = meta[1].toInt()
            if (pcm.isEmpty() || sampleRate <= 0 || channels <= 0) continue
            ready.addLast(pcm to at)
            at += pcm.size / (2L * channels) * 1_000_000 / sampleRate
        }
        return true
    }

    override fun take(): Pair<ByteArray, Long>? = ready.removeFirstOrNull()

    override fun release() {
        val d = decoder
        decoder = 0
        if (d != 0L) GoatFfmpeg.decoderClose(d)
    }
}
