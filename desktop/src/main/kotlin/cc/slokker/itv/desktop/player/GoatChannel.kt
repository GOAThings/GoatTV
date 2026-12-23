package cc.slokker.itv.desktop.player

import cc.slokker.itv.media.AudioFormat
import cc.slokker.itv.media.AudioFrameReader
import cc.slokker.itv.media.Codec
import cc.slokker.itv.media.Deinterlacing
import cc.slokker.itv.media.ErrorConcealment
import cc.slokker.itv.media.Mpeg2Reader
import cc.slokker.itv.media.NalReader
import cc.slokker.itv.media.StreamDemuxer
import cc.slokker.itv.media.TrackKind
import cc.slokker.itv.media.TsClock
import cc.slokker.itv.media.TsListener
import cc.slokker.itv.media.TsSample
import cc.slokker.itv.media.TsTrack
import cc.slokker.itv.media.VideoStart
import java.io.IOException
import java.io.InputStream

/** Um stream que não se toca aqui, e porquê. */
class UnsupportedStream(why: String) : IOException(why)

/** O que se sabe de um canal a dar (ver Player::Numbers). */
class ChannelNumbers(v: LongArray) {
    val width = v[0].toInt()
    val height = v[1].toInt()
    val hardware = v[4] != 0L
    /** Imagens mostradas, saltadas por virem tarde, e vezes que faltou a seguinte. */
    val shown = v[5]
    val late = v[6]
    val missing = v[7]
    val decoded = v[8]
    val errors = v[9]
    val shownUs = v[10]
    val audioRate = v[11].toInt()
    val audioChannels = v[12].toInt()
    val interlaced = v[13] != 0L
    val bufferedMs = v[14] / 1000
    val queuedBytes = v[15]
    val positionUs = v[16]

    /** O que se vê são campos desentrelaçados. */
    val deinterlaced = v[17] != 0L
}

/**
 * O GoatCore no Windows: um canal. O stream separa-se no núcleo partilhado (StreamDemuxer, NalReader, AudioFrameReader:
 * os mesmos do Android e da Apple) e cada imagem e cada bloco de som vão ainda comprimidos para a parte nativa, que os
 * descodifica e mostra à hora certa. Uma instância por canal: para mudar, [stop] e outra nova.
 */
class GoatChannel(private val stage: GoatStage, val name: String, private val open: () -> InputStream) {
    interface Listener {
        /** O canal já tem o sítio dele no palco para ocupar ([handle] mudou). */
        fun onReady() {}
        fun onTracks(tracks: List<TsTrack>) {}
        fun onError(why: String) {}
        fun onEnded() {}
    }

    @Volatile var listener: Listener? = null

    /** O canal na parte nativa; 0 até se saberem as faixas dele, e depois de fechado. */
    @Volatile internal var handle = 0L
        private set
    private val closing = Any()

    @Volatile private var running = true
    private val thread = Thread(::run, "goatcore-net").apply { isDaemon = true }

    // Só na thread da rede.
    private var nal: NalReader? = null
    private var mpeg2: Mpeg2Reader? = null
    private var hevc = false
    private var videoPid = -1
    private var audioPid = -1
    private var audioReader: AudioFrameReader? = null
    private var audioFormat: AudioFormat? = null
    private val videoClock = TsClock()
    private val audioClock = TsClock()
    private val videoStart = VideoStart()
    private val conceal = ErrorConcealment()
    private var sets: ByteArray = ByteArray(0)
    private var units = 0

    @Volatile private var level = 1f
    @Volatile private var fields = Deinterlacing.FIELDS

    fun start() = thread.start()

    fun stop() {
        running = false
        thread.interrupt()
        synchronized(closing) {
            val h = handle
            handle = 0L
            if (h != 0L) GoatNative.playerDestroy(h)
        }
    }

    /** O som deste canal, de 0 (calado) a 1. */
    fun volume(level: Float) {
        this.level = level
        native { GoatNative.playerVolume(it, level) }
    }

    /** O que fazer se o canal for entrelaçado (media/Deinterlacing). */
    fun deinterlace(mode: Int) {
        fields = mode
        native { GoatNative.playerDeinterlace(it, mode) }
    }

    fun pause(on: Boolean) = native { GoatNative.playerPause(it, on) }

    val numbers: ChannelNumbers? get() = synchronized(closing) { if (handle == 0L) null else ChannelNumbers(GoatNative.playerNumbers(handle)) }

    private inline fun native(what: (Long) -> Unit) = synchronized(closing) { if (handle != 0L) what(handle) }

    private fun run() {
        try {
            val demuxer = StreamDemuxer(object : TsListener {
                override fun onTracks(tracks: List<TsTrack>) = tracks(tracks)
                override fun onSample(track: TsTrack, sample: TsSample) = sample(track, sample)
            })
            open().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (running) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    demuxer.feed(buffer, 0, n)
                    demuxer.unsupported?.let { throw UnsupportedStream(it) }
                }
            }
            demuxer.flush()
            if (running) listener?.onEnded()
        } catch (_: InterruptedException) {
            // stop()
        } catch (e: Exception) {
            if (running) listener?.onError(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun tracks(tracks: List<TsTrack>) {
        val video = tracks.firstOrNull { it.kind == TrackKind.VIDEO && videoCodec(it.codec) != null }
        val audio = tracks.firstOrNull { it.pid == audioPid } ?: tracks.firstOrNull { it.kind == TrackKind.AUDIO && audioCodec(it.codec) != null }
        if (video == null && audio == null) throw UnsupportedStream("no picture or sound this player reads")
        if (handle == 0L) synchronized(closing) {
            if (!running) return
            handle = GoatNative.playerCreate(stage.handle, video != null, audio != null)
            GoatNative.playerVolume(handle, level)
            GoatNative.playerDeinterlace(handle, fields)
        }
        if (video != null && video.pid != videoPid) {
            videoPid = video.pid
            nal = null
            mpeg2 = null
            hevc = video.codec == Codec.HEVC
            if (video.codec == Codec.MPEG2_VIDEO) mpeg2 = Mpeg2Reader() else nal = NalReader(hevc)
            sets = ByteArray(0)
            videoStart.restart()
            val codec = GoatNative.codecId(videoCodec(video.codec)!!)
            native { GoatNative.playerVideoFormat(it, codec, null) }
        }
        if (audio != null && audio.pid != audioPid) {
            audioPid = audio.pid
            audioReader = AudioFrameReader(audio.codec)
            audioFormat = null
        }
        listener?.onTracks(tracks)
        listener?.onReady()
    }

    private fun sample(track: TsTrack, sample: TsSample) {
        if (!running) return
        when (track.pid) {
            videoPid -> video(sample)
            audioPid -> audio(sample)
        }
        room()
    }

    /** A rede lê à frente até um limite (um ficheiro, ou um servidor que manda tudo de uma vez): depois espera que se veja. */
    private fun room() {
        while (running) {
            val n = numbers ?: return
            if (n.queuedBytes < MAX_VIDEO_BYTES && n.bufferedMs < MAX_AHEAD_MS) return
            Thread.sleep(10)
        }
    }

    private fun video(sample: TsSample) {
        val pts = videoClock.unwrap(sample.pts)
        if (videoClock.jumped) videoStart.restart()
        if (sample.corrupt) conceal.lost(sample.lostNonReference)
        val old = mpeg2
        if (old != null) {
            val unit = old.next(sample.data, pts, pts)
            if (old.sequenceHeader == null || !videoStart.pass(unit.keyframe, unit.pts) || !conceal.pass(unit.keyframe, unit.pts)) return
            push(unit.data, unit.pts, unit.keyframe)
            return
        }
        val recovery = conceal.concealing && ErrorConcealment.recoveryPoint(hevc, sample.data)
        val unit = nal?.next(sample.data, pts, pts) ?: return
        if (unit.parameterSets.isNotEmpty()) sets = unit.parameterSets.fold(ByteArray(0)) { all, s -> all + START + s }
        if (sets.isEmpty() || !videoStart.pass(unit.keyframe, unit.pts) || !conceal.pass(unit.keyframe || recovery, unit.pts)) return
        // Os parâmetros vão dentro de cada imagem-chave: o descodificador apanha sempre os do momento.
        val data = annexB(unit.data)
        push(if (unit.keyframe) sets + data else data, unit.pts, unit.keyframe)
    }

    private fun push(data: ByteArray, pts: Long, key: Boolean) {
        units++
        native { GoatNative.playerVideo(it, data, pts * 100 / 9, key) }
    }

    private fun audio(sample: TsSample) {
        val reader = audioReader ?: return
        for (frame in reader.frames(sample.data, sample.pts, sample.discontinuity)) {
            val pts = audioClock.unwrap(frame.pts)
            val format = reader.format
            if (format != null && format != audioFormat) {
                audioFormat = format
                val codec = GoatNative.codecId(if (format.codec == Codec.MPEG_AUDIO && format.mpegLayer == 3) "mp3" else audioCodec(format.codec) ?: return)
                native { GoatNative.playerAudioFormat(it, codec, format.sampleRate, format.channels, format.config) }
            }
            if (pts >= 0) native { GoatNative.playerAudio(it, frame.data, pts * 100 / 9) }
        }
    }

    private companion object {
        const val MAX_VIDEO_BYTES = 24L * 1024 * 1024
        const val MAX_AHEAD_MS = 20_000L
        val START = byteArrayOf(0, 0, 0, 1)

        /** O nome do formato no FFmpeg; null se o núcleo não o separa. */
        fun videoCodec(c: Codec): String? = when (c) {
            Codec.H264 -> "h264"
            Codec.HEVC -> "hevc"
            Codec.MPEG2_VIDEO -> "mpeg2video"
            else -> null
        }

        fun audioCodec(c: Codec): String? = when (c) {
            Codec.AAC_ADTS, Codec.AAC_LATM -> "aac"
            Codec.AC3 -> "ac3"
            Codec.EAC3 -> "eac3"
            Codec.MPEG_AUDIO -> "mp2"
            else -> null
        }

        /** Os NAL com o tamanho à frente (o que o NalReader dá) com o código de início, que é o que o FFmpeg lê sem mais nada. */
        fun annexB(avcc: ByteArray): ByteArray {
            val out = avcc.copyOf()
            var at = 0
            while (at + 4 <= out.size) {
                val length = ((avcc[at].toInt() and 255) shl 24) or ((avcc[at + 1].toInt() and 255) shl 16) or ((avcc[at + 2].toInt() and 255) shl 8) or (avcc[at + 3].toInt() and 255)
                START.copyInto(out, at)
                at += 4 + length
            }
            return out
        }
    }
}
