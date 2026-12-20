@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.goatcore

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.AvcConfig
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.HevcConfig
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput

/**
 * Os leitores de um stream seguido: os do Media3 ([inner]) e, no fim, o nosso FFmpeg para o contentor que nenhum deles
 * conhece (o ASF do WMV…). Com [only] ligado na thread que cria a fonte, só o FFmpeg: é o que se faz quando o Media3 abre
 * o contentor mas não lê a imagem que lá vem (um FLV com Sorenson, um AVI com WMV; ver [MediaFeed]).
 */
class AnyFormatExtractors(private val inner: ExtractorsFactory) : ExtractorsFactory {
    private val onlyFfmpeg = only.get() == true

    override fun createExtractors(): Array<Extractor> = add(if (onlyFfmpeg) emptyArray() else inner.createExtractors())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        add(if (onlyFfmpeg) emptyArray() else inner.createExtractors(uri, responseHeaders))

    private fun add(all: Array<Extractor>): Array<Extractor> =
        if (GoatFfmpeg.available) arrayOf(*all, FfmpegExtractor()) else inner.createExtractors()

    companion object {
        val only = ThreadLocal<Boolean>()
    }
}

/** Um contentor lido pelo nosso FFmpeg. Sem saltos: lê-se do início (ou de onde o direto vai). */
class FfmpegExtractor : Extractor {
    private class Track(val output: TrackOutput, val format: Format, val nalLength: Int)

    private var output: ExtractorOutput? = null
    private var input = 0L
    private var tracks: Map<Int, Track> = emptyMap()
    private val outputs = HashMap<Int, TrackOutput>()
    private var announced = false
    private var firstUs = Long.MIN_VALUE
    private var lastUs = 0L
    private val meta = LongArray(3)
    private val source = Reader()

    /** O que o FFmpeg pede, do stream que o Media3 tem aberto nesta leitura. */
    private class Reader : GoatFfmpeg.Source {
        var from: ExtractorInput? = null
        var failure: Throwable? = null

        override fun read(buffer: ByteArray, size: Int): Int = try {
            val n = from!!.read(buffer, 0, size)
            if (n == C.RESULT_END_OF_INPUT) 0 else n
        } catch (e: Throwable) {
            failure = e
            -1
        }

        /** Corre [block] com [input]; a falha da ligação (ou a ordem de parar) sai daqui tal como veio. */
        inline fun <T> with(input: ExtractorInput, block: () -> T): T {
            from = input
            failure = null
            try {
                val result = block()
                failure?.let { throw it }
                return result
            } finally {
                from = null
            }
        }
    }

    override fun sniff(input: ExtractorInput): Boolean {
        val head = ByteArray(SNIFF_BYTES)
        var size = 0
        while (size < head.size) {
            val n = input.peek(head, size, head.size - size)
            if (n == C.RESULT_END_OF_INPUT) break
            size += n
        }
        return size > 0 && GoatFfmpeg.probe(head.copyOf(size)) != null
    }

    override fun init(output: ExtractorOutput) {
        this.output = output
    }

    /** O Media3 volta ao início quando a ligação de um direto cai: abre-se outra vez. */
    override fun seek(position: Long, timeUs: Long) = close()

    override fun release() = close()

    private fun close() {
        val i = input
        input = 0
        tracks = emptyMap()
        firstUs = Long.MIN_VALUE
        lastUs = 0
        if (i != 0L) GoatFfmpeg.inputClose(i)
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (this.input == 0L) {
            open(input)
            return Extractor.RESULT_CONTINUE
        }
        val data = source.with(input) { GoatFfmpeg.inputPacket(this.input, meta) }
        if (data == null) {
            // Um fim a meio de um bloco também acaba aqui: um direto volta a ligar, um ficheiro acabou.
            return if (meta[0] == -1L) Extractor.RESULT_END_OF_INPUT else throw ParserException.createForMalformedContainer("ffmpeg stopped reading", null)
        }
        val track = tracks[meta[0].toInt()] ?: return Extractor.RESULT_CONTINUE
        val sample = if (track.nalLength > 0) annexB(data, track.nalLength) ?: return Extractor.RESULT_CONTINUE else data
        if (meta[1] != Long.MIN_VALUE) {
            if (firstUs == Long.MIN_VALUE) firstUs = meta[1]
            lastUs = (meta[1] - firstUs).coerceAtLeast(0)
        }
        track.output.sampleData(ParsableByteArray(sample), sample.size)
        val key = meta[2] == 1L || MimeTypes.isAudio(track.format.sampleMimeType)
        track.output.sampleMetadata(lastUs, if (key) C.BUFFER_FLAG_KEY_FRAME else 0, sample.size, 0, null)
        return Extractor.RESULT_CONTINUE
    }

    private fun open(from: ExtractorInput) {
        input = source.with(from) { GoatFfmpeg.inputOpen(source) }
        if (input == 0L) throw ParserException.createForUnsupportedContainerFeature("ffmpeg does not read this container")
        val out = output ?: return
        val container = GoatFfmpeg.inputContainer(input)
        val found = HashMap<Int, Track>()
        for (i in 0 until GoatFfmpeg.inputStreams(input)) {
            val params = GoatFfmpeg.inputParams(input, i)?.let(::FfmpegParams) ?: continue
            if (!params.video && !params.audio) continue
            val (format, nal) = formatOf(params, i) ?: continue
            // Depois de voltar a ligar, as faixas são as mesmas: só as que o Media3 já conhece.
            val track = outputs[i] ?: if (announced) continue else out.track(i, if (params.video) C.TRACK_TYPE_VIDEO else C.TRACK_TYPE_AUDIO).also { outputs[i] = it }
            track.format(format)
            found[i] = Track(track, format, nal)
        }
        if (found.isEmpty()) throw ParserException.createForUnsupportedContainerFeature("no picture or sound in this $container")
        tracks = found
        Log.i("GoatCore", "ffmpeg $container: ${found.values.joinToString(" ") { it.format.sampleMimeType.orEmpty() }}")
        if (!announced) {
            announced = true
            out.endTracks()
            out.seekMap(SeekMap.Unseekable(C.TIME_UNSET))
        }
    }

    /** O formato de uma faixa, e o tamanho dos comprimentos dos NAL (0 = não os tem). */
    private fun formatOf(p: FfmpegParams, index: Int): Pair<Format, Int>? {
        val name = GoatFfmpeg.codecName(p.codec)
        val extra = p.extra
        var nal = 0
        var init = listOf(p.bytes)
        // Os formatos que os outros descodificadores fazem (o do aparelho primeiro) vão para eles.
        val mime = when (name) {
            "h264", "hevc" -> {
                val hevc = name == "hevc"
                init = emptyList()
                if (extra.size > 8 && extra[0].toInt() == 1) runCatching {
                    val data = ParsableByteArray(extra)
                    if (hevc) HevcConfig.parse(data).let { nal = it.nalUnitLengthFieldLength; init = it.initializationData }
                    else AvcConfig.parse(data).let { nal = it.nalUnitLengthFieldLength; init = it.initializationData }
                }.onFailure { return null } else if (extra.isNotEmpty()) init = listOf(extra)
                if (hevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264
            }
            "mpeg2video" -> MimeTypes.VIDEO_MPEG2.also { init = listOf(extra).filter { it.isNotEmpty() } }
            "vp8" -> MimeTypes.VIDEO_VP8.also { init = emptyList() }
            "vp9" -> MimeTypes.VIDEO_VP9.also { init = emptyList() }
            "av1" -> MimeTypes.VIDEO_AV1.also { init = listOf(extra).filter { it.isNotEmpty() } }
            // O som que pode ir em bruto para a TV, ou que o aparelho descodifica.
            "ac3" -> MimeTypes.AUDIO_AC3.also { init = emptyList() }
            "eac3" -> MimeTypes.AUDIO_E_AC3.also { init = emptyList() }
            "mp2" -> MimeTypes.AUDIO_MPEG_L2.also { init = emptyList() }
            "mp3" -> MimeTypes.AUDIO_MPEG.also { init = emptyList() }
            // Sem a configuração, as tramas trazem cabeçalho (ADTS): essas descodifica-as o nosso.
            "aac" -> if (extra.isNotEmpty()) MimeTypes.AUDIO_AAC.also { init = listOf(extra) } else GoatFfmpeg.AUDIO + name
            else -> (if (p.video) GoatFfmpeg.VIDEO else GoatFfmpeg.AUDIO) + name
        }
        val format = Format.Builder()
            .setId(index.toString())
            .setSampleMimeType(mime)
            .setInitializationData(init)
            .setLanguage(GoatFfmpeg.inputLanguage(input, index)?.decodeToString())
            .setSelectionFlags(if (p.default) C.SELECTION_FLAG_DEFAULT else 0)
        if (p.video) {
            if (p.width > 0 && p.height > 0) format.setWidth(p.width).setHeight(p.height)
            format.setPixelWidthHeightRatio(p.pixelRatio)
        } else {
            if (p.sampleRate <= 0 || p.channels <= 0) return null
            format.setSampleRate(p.sampleRate).setChannelCount(p.channels)
        }
        return format.build() to nal
    }

    companion object {
        private const val SNIFF_BYTES = 16 * 1024

        /** Uma imagem com os comprimentos à frente de cada NAL, com códigos de início; null se estiver estragada. */
        internal fun annexB(data: ByteArray, lengthSize: Int): ByteArray? {
            val out = java.io.ByteArrayOutputStream(data.size + 16)
            var i = 0
            while (i + lengthSize <= data.size) {
                var size = 0L
                for (k in 0 until lengthSize) size = (size shl 8) or (data[i + k].toLong() and 0xFF)
                i += lengthSize
                if (i + size > data.size) return null
                if (size > 0) {
                    out.write(byteArrayOf(0, 0, 0, 1))
                    out.write(data, i, size.toInt())
                }
                i += size.toInt()
            }
            return out.toByteArray().takeIf { it.isNotEmpty() }
        }
    }
}
