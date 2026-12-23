package cc.slokker.itv.ui.player.goatcore

import android.graphics.Bitmap
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.text.Cue
import cc.slokker.itv.media.CaptionDecoder
import cc.slokker.itv.media.ClosedCaptions
import cc.slokker.itv.media.Codec
import cc.slokker.itv.media.DvbSubtitleDecoder
import cc.slokker.itv.media.DvbSubtitlePage
import cc.slokker.itv.media.TeletextDecoder
import cc.slokker.itv.media.TeletextPage
import cc.slokker.itv.media.TsClock
import cc.slokker.itv.media.TsSample
import cc.slokker.itv.media.TsTrack
import cc.slokker.itv.media.WebVtt

/**
 * As legendas de um canal no Windows, com as regras do Android (ver GoatCorePlayer de lá): as DVB, uma página de teletexto, as
 * WebVTT de um HLS e as fechadas que vêm dentro do vídeo. Só na thread da rede. [clock]: o tempo da imagem (ou do som, numa
 * rádio), por onde as legendas se acertam.
 */
internal class ChannelText(private val listener: GoatCorePlayer.Listener, private val clock: () -> TsClock?) {
    private var tracks: List<TsTrack> = emptyList()

    /** A faixa cujas amostras interessam agora, ou -1. */
    var pid = -1
        private set
    private var dvb: DvbSubtitleDecoder? = null
    private var teletext: TeletextDecoder? = null
    private var webVtt = false

    /** Os últimos blocos de cada faixa: ao escolher uma, o que já passou lê-se logo (a rede vai uns segundos à frente da imagem). */
    private val recent = HashMap<Int, ArrayDeque<TsSample>>()

    // As legendas fechadas leem-se sempre (ao escolhê-las, já se sabe o que está no ecrã), pela ordem em que as imagens se mostram.
    private val captions = CaptionDecoder()
    private val captionQueue = ArrayList<Pair<Long, ByteArray>>()
    private var captionsFound = false
    private var captionsOn = false
    private var captionLines: List<String> = emptyList()
    private var captionLinesAt = 0L

    fun tracks(tracks: List<TsTrack>) {
        this.tracks = tracks
    }

    /** O tempo do canal saltou: as guardadas já não se acertam com a imagem. */
    fun jumped() = recent.clear()

    /** Uma amostra de uma faixa de legendas qualquer. */
    fun sample(track: TsTrack, sample: TsSample) {
        val kept = recent.getOrPut(track.pid) { ArrayDeque() }
        kept.addLast(sample)
        if (kept.size > RECENT) kept.removeFirst()
        if (track.pid == pid) read(sample)
    }

    /** Uma fala de um contentor lido pelo FFmpeg, já em texto; [atUs] e [durationUs] no tempo dele. */
    fun plain(track: Int, text: String, atUs: Long, durationUs: Long) {
        val kept = lines.getOrPut(track) { ArrayDeque() }
        val line = Line(text, atUs, if (durationUs > 0) durationUs else C.TIME_UNSET)
        kept.addLast(line)
        if (kept.size > RECENT_LINES) kept.removeFirst()
        if (track == pid) show(line)
    }

    private class Line(val text: String, val atUs: Long, val durationUs: Long)

    private val lines = HashMap<Int, ArrayDeque<Line>>()

    private fun show(line: Line) = listener.onCues(line.atUs, if (line.text.isEmpty()) emptyList() else listOf(text(line.text)), line.durationUs)

    /** Passa a mostrar a faixa [wanted] ([GoatCorePlayer.CAPTIONS], uma página de teletexto, ou nenhuma com -1). */
    fun select(wanted: Int) {
        captionsOn = wanted == GoatCorePlayer.CAPTIONS
        webVtt = false
        dvb = null
        teletext = null
        pid = -1
        listener.onCues(Long.MIN_VALUE, emptyList(), 0)
        if (captionsOn) return showCaptions(captionLinesAt, captionLines)
        if (wanted > MAX_PID) {
            val track = tracks.firstOrNull { it.pid == wanted / 0x1000 && it.codec == Codec.TELETEXT } ?: return
            val page = wanted % 0x1000
            pid = track.pid
            // A língua da página escolhe o alfabeto quando o canal não o diz (cirílico, grego…).
            teletext = TeletextDecoder(page, TeletextPage.of(track.config).firstOrNull { it.page == page }?.language ?: track.language)
        } else {
            val track = tracks.firstOrNull { it.pid == wanted && (it.codec == Codec.WEBVTT || it.codec == Codec.DVB_SUBTITLE) } ?: return
            pid = track.pid
            lines[pid]?.let { said -> return said.toList().forEach(::show) }
            webVtt = track.codec == Codec.WEBVTT
            // As páginas vêm do PMT (a da legenda e a comum); sem elas, a 1.
            if (!webVtt) dvb = (track.config ?: byteArrayOf(0, 1, 0, 1)).let { c -> DvbSubtitleDecoder(page(c, 0), page(c, 2)) }
        }
        recent[pid]?.toList()?.forEach(::read)
    }

    private fun page(config: ByteArray, at: Int): Int = if (config.size < at + 2) 1 else ((config[at].toInt() and 255) shl 8) or (config[at + 1].toInt() and 255)

    private fun read(sample: TsSample) {
        val at = clock()?.map(sample.pts)?.takeIf { it >= 0 }?.let { it * 100 / 9 } ?: return
        teletext?.let { page ->
            val lines = page.feed(sample.data) ?: return
            listener.onCues(at, if (lines.isEmpty()) emptyList() else listOf(text(lines.joinToString("\n"))), C.TIME_UNSET)
            return
        }
        if (webVtt) return listener.onCues(at, listOf(text(WebVtt.text(sample.data))), WebVtt.durationMs(sample.data) * 1000)
        val decoder = dvb ?: return
        val d = sample.data
        // Um PES de legendas DVB: o data_identifier (0x20), o subtitle_stream_id (0) e o resto para quem o lê.
        if (d.size < 3 || d[0].toInt() != 0x20 || d[1].toInt() != 0) return
        runCatching { decoder.decode(d.copyOfRange(2, d.size)) }
            .onSuccess { if (it != null) listener.onCues(at, it.images.map { image -> cue(it, image) }, if (it.timeoutSeconds > 0) it.timeoutSeconds * 1_000_000L else C.TIME_UNSET) }
            .onFailure { Log.w("GoatCore", "dvb subtitles: ${it.message}") }
    }

    private fun text(text: String): Cue = Cue.Builder().setText(text).build()

    /** Uma imagem de legenda no sítio dela, em frações do ecrã do emissor. */
    private fun cue(page: DvbSubtitlePage, image: cc.slokker.itv.media.DvbSubtitleImage): Cue {
        val w = page.displayWidth.toFloat()
        val h = page.displayHeight.toFloat()
        return Cue.Builder()
            .setBitmap(bitmap(image.rgba, image.width, image.height))
            .setPosition(image.x / w).setPositionAnchor(Cue.ANCHOR_TYPE_START)
            .setLine(image.y / h, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START)
            .setSize(image.width / w).setBitmapHeight(image.height / h)
            .build()
    }

    private fun bitmap(rgba: ByteArray, width: Int, height: Int): Bitmap {
        val skia = org.jetbrains.skia.Bitmap()
        skia.installPixels(org.jetbrains.skia.ImageInfo(width, height, org.jetbrains.skia.ColorType.RGBA_8888, org.jetbrains.skia.ColorAlphaType.PREMUL), rgba, width * 4)
        return Bitmap(skia)
    }

    /** As legendas fechadas (608 e 708) de uma imagem do canal, ainda comprimida; [pts] no relógio do canal (90 kHz). */
    fun video(data: ByteArray, pts: Long, hevc: Boolean, mpeg2: Boolean) {
        val cc = ClosedCaptions.ccData(data, hevc, mpeg2)
        if (cc.isEmpty() && captionQueue.isEmpty()) return
        captionQueue += pts to cc
        // Umas imagens de folga, para as que chegam fora de ordem.
        if (captionQueue.size <= REORDER) return
        val next = captionQueue.minBy { it.first }
        captionQueue.remove(next)
        captions.feed(next.second)?.let { lines ->
            captionLines = lines
            captionLinesAt = next.first
            if (captionsOn) showCaptions(next.first, lines)
        }
        if (captions.found && !captionsFound) {
            captionsFound = true
            listener.onCaptionsFound()
        }
    }

    private fun showCaptions(pts: Long, lines: List<String>) {
        if (pts <= 0 && lines.isEmpty()) return
        listener.onCues(pts * 100 / 9, if (lines.isEmpty()) emptyList() else listOf(text(lines.joinToString("\n"))), C.TIME_UNSET)
    }

    private companion object {
        const val MAX_PID = 0x1FFF
        const val REORDER = 6

        /** Os blocos guardados por faixa (o teletexto pode vir em todas as imagens: ~30 s). */
        const val RECENT = 800

        /** As falas guardadas de cada faixa em texto. */
        const val RECENT_LINES = 40
    }
}
