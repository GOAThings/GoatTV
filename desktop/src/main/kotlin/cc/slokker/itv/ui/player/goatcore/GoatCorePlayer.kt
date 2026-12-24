package cc.slokker.itv.ui.player.goatcore

import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import cc.slokker.itv.data.Journal
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.desktop.player.GoatNative
import cc.slokker.itv.desktop.player.PlayerNumbers
import cc.slokker.itv.desktop.player.SoundShaper
import cc.slokker.itv.desktop.player.VideoSpot
import cc.slokker.itv.media.Afd
import cc.slokker.itv.media.AudioFormat
import cc.slokker.itv.media.AudioFrameReader
import cc.slokker.itv.media.AudioRole
import cc.slokker.itv.media.AutoCrop
import cc.slokker.itv.media.BlackBars
import cc.slokker.itv.media.Codec
import cc.slokker.itv.media.CropRect
import cc.slokker.itv.media.Deinterlacing
import cc.slokker.itv.media.ErrorConcealment
import cc.slokker.itv.media.Mpeg2Reader
import cc.slokker.itv.media.NalReader
import cc.slokker.itv.media.PictureLook
import cc.slokker.itv.media.StreamDemuxer
import cc.slokker.itv.media.TeletextStore
import cc.slokker.itv.media.TrackKind
import cc.slokker.itv.media.TsClock
import cc.slokker.itv.media.TsListener
import cc.slokker.itv.media.TsSample
import cc.slokker.itv.media.TsTrack
import cc.slokker.itv.media.Upscaling
import cc.slokker.itv.media.VideoInfo
import cc.slokker.itv.media.VideoStart
import cc.slokker.itv.media.ZapStages
import cc.slokker.itv.ui.player.engine.PLAYER_LOGS
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * O GoatCore no Windows, com as mesmas portas do do Android (por isso tudo o que está por cima dele é o mesmo: as
 * tentativas, os failovers, o buffer automático, a pausa do direto…). O stream separa-se no núcleo partilhado (StreamDemuxer,
 * NalReader, AudioFrameReader) e as imagens e o som vão ainda comprimidos para a parte nativa (desktop/native), que os
 * descodifica (o vídeo na placa gráfica), acerta pelo som e mostra no [VideoSpot] desta superfície.
 *
 * Uma instância por canal: para mudar de canal, [stop] e outra nova.
 */
class GoatCorePlayer(
    surface: Surface,
    private val listener: Listener,
    /** Vídeo pelo processador (Definições → Descodificador). */
    private val softwareVideo: Boolean = false,
    /** (O som descodifica-se sempre com o FFmpeg.) */
    @Suppress("unused") private val softwareAudio: Boolean = false,
    /** Só no debug: guarda aqui os primeiros 12 MB do stream. */
    private val capture: java.io.File? = null,
    /** O motor do canal anterior a fechar. */
    previous: Thread? = null,
    @Suppress("unused") private val passthrough: Boolean = false,
    /** O ecrã não mostra o HDR deste vídeo: a placa converte-o (ver media/ToneMapping). */
    private val needsSdr: (VideoInfo) -> Boolean = { false },
    audioLevel: String = Prefs.AudioLevel.OFF,
    levelKey: String = "",
    private val deinterlace: String = Prefs.Deinterlace.OFF,
    /** O atraso do som à mão: + o som mais tarde, − mais cedo. O da saída já vai no relógio da placa de som. */
    private val audioDelayMs: Int = 0,
    @Suppress("unused") private val audioDelayAuto: Boolean = true,
    audioVoices: Boolean = false,
    stereoOutput: () -> Boolean = { true },
    private val picture: () -> PictureLook = { PictureLook() },
    private val upscale: String = Prefs.Upscale.OFF,
    @Suppress("unused") private val surfaceSize: () -> IntArray? = { null },
    autoCrop: Boolean = false,
) : GoatNative.Events {
    interface Listener {
        fun onFirstFrame(ms: Long)
        fun onTracks(tracks: List<TsTrack>)

        /** Falhou; [unsupported]: um formato que este motor não toca. */
        fun onError(why: String, unsupported: Boolean, cause: Throwable?)
        fun onEnded()
        fun onVideoSize(width: Int, height: Int, pixelRatio: Float) {}
        fun onVideoInfo(info: VideoInfo) {}
        fun onCaptionsFound() {}

        /** Legendas a mostrar às [atUs] (ver [nowUs]; Long.MIN_VALUE = já), durante [durationUs] (ou até às seguintes). */
        fun onCues(atUs: Long, cues: List<Cue>, durationUs: Long) {}
        fun onActiveArea(area: CropRect) {}
    }

    /** Os contadores de "Testar este canal" e do FreezeWatch; os da imagem e do som leem-se da parte nativa. */
    class Stats {
        @Volatile var videoUnits = 0
        @Volatile var framesRendered = 0
        @Volatile var framesLate = 0
        @Volatile var audioFrames = 0
        @Volatile var decoderErrors = 0
        @Volatile var jumps = 0
        @Volatile var codecInputs = 0
        @Volatile var codecOutputs = 0
        @Volatile var codecFormatChanges = 0
        @Volatile var configured = false
        @Volatile var concealed = 0
        @Volatile var bytesRead = 0L
        @Volatile var samples = 0L
    }

    private val counted = Stats()
    val stats: Stats
        get() = counted.also { s ->
            val n = numbers ?: return@also
            s.framesRendered = n.shown.toInt()
            s.framesLate = n.late.toInt()
            s.decoderErrors = n.errors.toInt()
            s.codecInputs = s.videoUnits
            s.codecOutputs = n.decoded.toInt()
            s.configured = n.decoded > 0
        }

    // ---- A parte nativa ----

    /** O canal na parte nativa: 0 até se saberem as faixas, e depois de fechado. Mexe-se com [gate]. */
    @Volatile private var handle = 0L
    private val gate = Any()

    private inline fun native(what: (Long) -> Unit) = synchronized(gate) { if (handle != 0L) what(handle) }

    private val numbers: PlayerNumbers? get() = synchronized(gate) { if (handle == 0L) null else PlayerNumbers(GoatNative.playerNumbers(handle)) }

    /** Onde o canal se vê; null: só o som (ver [setVideoOutput]). */
    @Volatile private var spot: VideoSpot? = surface.place as? VideoSpot

    @Volatile var videoOff = false
        private set
    @Volatile private var paused = false
    @Volatile private var volume = 1f
    @Volatile private var speed = 1f
    private val openedAt = SystemClock.elapsedRealtime()
    @Volatile private var previous: Thread? = previous
    @Volatile private var firstFrameReported = false

    /** O vídeo e o som que se pediram à parte nativa: se o canal passar a ter outros, ela refaz-se. */
    private var made = false to false

    /** O volume nivelado e as vozes mais claras (as contas são do núcleo partilhado). */
    private val shaper = SoundShaper(audioLevel, levelKey, audioVoices, stereoOutput)

    private fun make(video: Boolean, audio: Boolean) {
        if (handle != 0L && made.first == video && made.second == audio) return
        // O anterior larga a placa e a saída de som primeiro.
        previous?.join(2_000)
        previous = null
        synchronized(gate) {
            if (!running) return
            close()
            made = video to audio
            val h = GoatNative.playerCreate(VideoSpot.stage, video, audio, softwareVideo, shaper.wanted)
            handle = h
            GoatNative.listen(h, this)
            GoatNative.playerVolume(h, volume)
            GoatNative.playerSpeed(h, speed)
            GoatNative.playerPause(h, paused)
            GoatNative.playerDelay(h, audioDelayMs * 1_000L)
            GoatNative.playerDeinterlace(h, Deinterlacing.mode(deinterlace, interlaced = true))
            GoatNative.playerVideoOff(h, videoOff)
            look = null
            applyLook()
            if (!videoOff) spot?.show(h)
        }
    }

    /** Fecha o canal na parte nativa (com [gate]). */
    private fun close() {
        val h = handle
        handle = 0L
        if (h == 0L) return
        spot?.leave(h)
        GoatNative.forget(h)
        GoatNative.playerDestroy(h)
    }

    @Volatile var crop: CropRect = CropRect.FULL
        set(value) {
            if (field == value) return
            field = value
            applyLook()
        }

    /** O que se mandou da última vez, para só voltar a mandar quando muda. */
    private var look: FloatArray? = null

    /** Os ajustes da imagem, o corte das barras, o HDR e o aumento: a placa usa-os na imagem seguinte. */
    private fun applyLook() {
        val l = picture()
        val info = videoInfo
        val hdr = info?.isHdr == true
        val adjusted = !l.neutral && l.applies(info?.bitDepth ?: 8, hdr)
        val c = crop
        val tone = if (info != null && hdr && needsSdr(info)) (if (info.isHlg) 2f else 1f) else 0f
        val next = floatArrayOf(
            if (adjusted) l.gain else 1f, if (adjusted) l.bias else 0f, if (adjusted) l.saturation else 1f, if (adjusted) l.sharpen else 0f,
            c.left, c.top, c.width, c.height, tone, Upscaling.requested(upscale).toFloat(),
        )
        synchronized(gate) {
            if (look?.contentEquals(next) == true) return
            look = next
            if (handle != 0L) GoatNative.playerLook(handle, next)
        }
    }

    override fun onNativeEvent(what: Int, a: Int, b: Int, c: Int, d: Int) {
        when (what) {
            GoatNative.EVENT_PICTURE_SIZE -> {
                val ratio = if (d > 0) c.toFloat() / d else 1f
                cropper?.let { crop -> synchronized(crop) { crop.frame(a, b, ratio) } }
                listener.onVideoSize(a, b, ratio)
            }
            GoatNative.EVENT_STARTED -> {
                if (firstFrameReported) return
                firstFrameReported = true
                val ms = SystemClock.elapsedRealtime() - openedAt
                zap("first frame")
                Log.i(TAG, "first frame after $ms ms")
                listener.onFirstFrame(ms)
            }
            GoatNative.EVENT_NO_DECODER -> fail("no decoder for this video", unsupported = true)
        }
    }

    /** O som, já descodificado: na thread do som da parte nativa. */
    override fun onSound(samples: FloatArray, frames: Int, rate: Int, channels: Int): Int = shaper.process(samples, frames, rate, channels)

    // ---- O que os ecrãs pedem ----

    /** [surface] null: larga a imagem e fica só com o som (a ligação continua). Com uma: a imagem volta. */
    fun setVideoOutput(surface: Surface?) {
        if (surface == null) {
            if (videoOff) return
            videoOff = true
            native {
                spot?.leave(it)
                GoatNative.playerVideoOff(it, true)
            }
            spot = null
            return
        }
        val next = surface.place as? VideoSpot
        val old = spot
        spot = next
        videoOff = false
        native {
            if (old !== next) old?.leave(it)
            GoatNative.playerVideoOff(it, false)
            next?.show(it)
        }
    }

    fun setSpeed(speed: Float) {
        if (speed == this.speed || speed <= 0f) return
        this.speed = speed
        native { GoatNative.playerSpeed(it, speed) }
    }

    fun setPaused(paused: Boolean) {
        if (paused == this.paused) return
        this.paused = paused
        native { GoatNative.playerPause(it, paused) }
    }

    fun setVolume(volume: Float) {
        this.volume = volume
        native { GoatNative.playerVolume(it, volume) }
    }

    fun selectAudio(pid: Int) {
        requestedAudio = pid
    }

    fun selectText(pid: Int) {
        requestedText = pid
    }

    /** Os ajustes da imagem mudaram (ver [picture]): valem já, também em pausa. */
    fun refreshLook() = applyLook()

    // ---- O que os ecrãs perguntam ----

    val bufferedMs: Long get() = numbers?.let { (it.bufferedUs / 1000).coerceIn(0, 60_000) } ?: 0

    /** Há quanto tempo não sai imagem (ou som, num canal sem ela); 0 antes de começar. */
    val starvedMs: Long get() = numbers?.starvedMs?.coerceAtLeast(0) ?: 0
    val started: Boolean get() = (numbers?.starvedMs ?: -1) >= 0
    val hasVideo: Boolean get() = videoPid >= 0

    /** O som sai sempre descodificado. */
    val bitstreaming: Boolean get() = false

    /** O tempo do canal que se vê e ouve agora (µs), ou Long.MIN_VALUE antes de começar. */
    val nowUs: Long get() = numbers?.positionUs ?: Long.MIN_VALUE
    val selectedAudio: Int get() = audioPid
    val concealedFrames: Int get() = counted.concealed
    val concealing: Boolean get() = conceal.concealing
    val shownPtsMs: Long get() = numbers?.shownUs?.takeIf { it != Long.MIN_VALUE }?.let { it / 1000 } ?: -1
    internal val playedAudioFrames: Long get() = numbers?.playedFrames ?: 0

    val positionMs: Long
        get() {
            val n = numbers ?: return -1
            if (videoPid >= 0 && !videoOff && n.shownUs != Long.MIN_VALUE) return n.shownUs / 1000
            return if (n.positionUs == Long.MIN_VALUE) -1 else n.positionUs / 1000
        }

    /** O canal a dar vem pelo leitor geral (o do FFmpeg; ver [GeneralInput]). */
    @Volatile var general = false
        private set

    fun playable(track: TsTrack): Boolean = general || playable(track.codec, false)

    /** O formato de cada faixa do caminho geral. */
    @Volatile private var formats: Map<Int, Format> = emptyMap()

    internal fun mediaFormat(pid: Int): Format? = formats[pid]

    private val decodedChannels = ConcurrentHashMap<Int, Int>()

    fun channelsOf(pid: Int): Int = decodedChannels[pid] ?: 0

    val teletextPages = TeletextStore()

    fun snapshot(): GoatCoreSnapshot {
        val n = numbers
        return GoatCoreSnapshot(
            videoCodec = videoCodec?.name.orEmpty(),
            video = videoInfo,
            interlaced = n?.interlaced == true,
            audio = audioFormat,
            audioOutputRate = n?.audioRate?.takeIf { it > 0 } ?: -1,
            bytesRead = counted.bytesRead,
            mediaMs = if (lastPtsUs == Long.MIN_VALUE) -1 else lastPtsUs / 1000,
            bufferedMs = bufferedMs,
            framesRendered = n?.shown?.toInt() ?: 0,
            framesLate = n?.late?.toInt() ?: 0,
            decoderErrors = n?.errors?.toInt() ?: 0,
            concealedFrames = concealedFrames,
            deinterlacing = n?.deinterlaced == true,
            upscaling = n?.upscaled == true,
            toneMapping = n?.toneMapped == true,
        )
    }

    // ---- Abrir e fechar ----

    @Volatile private var running = true
    private var net: Thread? = null
    private var generalInput: GeneralInput? = null

    /** [input]: o stream que o núcleo partilhado lê; o que ele não souber ler abre-se outra vez por [general]. */
    fun open(input: (() -> InputStream)?, general: GeneralInput? = null) {
        generalInput = general
        net = Thread({ readLoop(input) }, "goatcore-net").apply {
            isDaemon = true
            start()
        }
        if (cropper != null) BarWatch.add(this)
    }

    fun stop() {
        if (running) {
            val n = numbers
            Log.i(
                TAG,
                "stop after ${SystemClock.elapsedRealtime() - openedAt} ms: units=${counted.videoUnits} shown=${n?.shown} late=${n?.late} missing=${n?.missing} " +
                    "errors=${n?.errors} concealed=${counted.concealed} jumps=${counted.jumps}",
            )
        }
        running = false
        BarWatch.remove(this)
        // Quem espera pelo motor anterior não fica com ele na memória.
        previous = null
        net?.interrupt()
        file?.cancel()
        synchronized(gate) { close() }
        shaper.remember()
        net?.let { runCatching { it.join(1_500) } }
        net = null
    }

    private fun fail(why: String, unsupported: Boolean = false, cause: Throwable? = null) {
        if (!running) return
        Log.w(TAG, "failed: $why")
        listener.onError(why, unsupported, cause)
    }

    private fun readLoop(input: (() -> InputStream)?) {
        try {
            var why: UnsupportedStream? = null
            if (input != null) {
                try {
                    readStream(input)
                } catch (e: UnsupportedStream) {
                    // Pedido como HLS sem o ser (tenta-se o outro formato), cifrado sem chave, ou já a dar: não é caso para o geral.
                    if (generalInput == null || e is NotHlsPlaylist || e.message.orEmpty().startsWith("DRM:") || counted.samples > 0) throw e
                    why = e
                }
                if (why == null) return ended()
                Log.i(TAG, "general input: ${why.message}")
                Journal.add("General input: ${why.message}")
                startOver()
            }
            val failure = try {
                readGeneral(generalInput ?: return)
                null
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                e
            }
            if (failure == null) return ended()
            if (!running) return
            Log.i(TAG, "general input failed: $failure")
            if (why is ForeignTracks && input != null && (numbers?.shown ?: 0) == 0L) {
                Log.i(TAG, "playing the known tracks only")
                startOver()
                ignoreForeign = true
                LiveSocketDataSource.knownOnly.set(true)
                readStream(input)
                return ended()
            }
            throw if (failure is UnsupportedStream && why != null) UnsupportedFormat(why.message.orEmpty()) else failure
        } catch (e: InterruptedException) {
            // stop()
        } catch (e: UnsupportedStream) {
            fail(e.message ?: "unsupported stream", unsupported = true, cause = e)
        } catch (e: Exception) {
            fail("network: ${e.message}", cause = e)
        }
    }

    /** O fim do ficheiro não é o fim do que se vê: ainda há uns segundos por mostrar. */
    private fun ended() {
        var last = Long.MIN_VALUE
        var since = SystemClock.elapsedRealtime()
        while (running) {
            applyRequests()
            val n = numbers ?: break
            // Parado à espera de mais (ver a falta de dados em GoatCoreMediaPlayer), o que resta já não chega para continuar.
            if (n.queuedBytes == 0L && n.bufferedUs < (if (paused) 500_000 else 60_000)) break
            val now = SystemClock.elapsedRealtime()
            if (paused || n.positionUs != last) {
                last = n.positionUs
                since = now
            } else if (now - since > DRAIN_STALL_MS) {
                break
            }
            Thread.sleep(50)
        }
        if (running) Thread.sleep(200)
        if (running) listener.onEnded()
    }

    /** Larga o que o primeiro leitor viu do canal, para outro o ler do início. */
    private fun startOver() {
        general = false
        nal = null
        mpeg2 = null
        videoCodec = null
        videoPid = -1
        audioPid = -1
        audioTracks.clear()
        formats = emptyMap()
        sets = ByteArray(0)
        videoInfo = null
        lastPtsUs = Long.MIN_VALUE
        native { GoatNative.playerFlush(it, false) }
    }

    // ---- O caminho geral: um contentor lido pelo FFmpeg (só na thread da rede) ----

    /** O contentor aberto (0 sem nenhum), as faixas dele pelo número que aqui têm, e o som com que a parte nativa está. */
    private var container = 0L
    private var streams: Map<Int, Int> = emptyMap()
    private var soundReady = -1
    @Volatile private var file: StreamFile? = null

    private fun readGeneral(input: GeneralInput) {
        general = true
        zap("open") { "general" }
        val source = input.source() as? GeneralSource ?: throw UnsupportedFormat("nothing to open")
        val file = StreamFile(source, { running }) { counted.bytesRead += it }
        this.file = file
        try {
            file.open(0)
            zap("connected")
            container = GoatNative.demuxOpen(file, seekable = file.length > 0)
            file.failure?.let { throw it }
            if (container == 0L) throw UnsupportedFormat("ffmpeg does not read this container")
            val found = generalTracks()
            if (input.startMs > 0) GoatNative.demuxSeek(container, input.startMs * 1_000)
            readPackets(found, file, input)
        } finally {
            val c = container
            container = 0L
            if (c != 0L) GoatNative.demuxClose(c)
            this.file = null
            file.close()
        }
    }

    /** As faixas do contentor: a imagem, os sons e as legendas em texto. Devolve o que cada uma é, pelo lugar dela lá. */
    private fun generalTracks(): Map<Int, Pair<TsTrack, GoatNative.StreamInfo>> {
        val all = (0 until GoatNative.demuxStreams(container)).map { it to GoatNative.stream(container, it) }
        val found = LinkedHashMap<Int, Pair<TsTrack, GoatNative.StreamInfo>>()
        fun add(index: Int, s: GoatNative.StreamInfo, pid: Int, kind: TrackKind, codec: Codec) {
            val role = if (s.describes) AudioRole.DESCRIPTION else if (s.hearing) AudioRole.HEARING_IMPAIRED else AudioRole.MAIN
            found[index] = TsTrack(pid, 0, codec, kind, s.language?.takeIf { it != "und" }, role = role, channels = s.channels, name = s.title) to s
        }
        all.firstOrNull { it.second.video && it.second.decodable }?.let { (i, s) -> add(i, s, GENERAL_VIDEO, TrackKind.VIDEO, codecNamed(s.name)) }
            ?: all.firstOrNull { it.second.video }?.let { throw UnsupportedFormat("unsupported video ${it.second.name}") }
        all.filter { it.second.audio && it.second.decodable && it.second.sampleRate > 0 }.take(MAX_TRACKS).forEachIndexed { n, (i, s) -> add(i, s, GENERAL_AUDIO + n, TrackKind.AUDIO, codecNamed(s.name)) }
        if (found.isEmpty()) throw UnsupportedFormat("no picture or sound in this ${GoatNative.container(container)}")
        all.filter { it.second.subtitle && PlainText.reads(it.second.name) }.take(MAX_TRACKS).forEachIndexed { n, (i, s) -> add(i, s, GENERAL_TEXT + n, TrackKind.SUBTITLE, Codec.WEBVTT) }
        Log.i(TAG, "ffmpeg ${GoatNative.container(container)}: ${found.values.joinToString(" ") { it.second.name }}")

        val tracks = found.values.map { it.first }
        streams = found.entries.associate { it.value.first.pid to it.key }
        formats = found.values.associate { (track, s) -> track.pid to generalFormat(track, s) }
        allTracks = tracks
        text.tracks(tracks)
        videoPid = if (tracks.any { it.kind == TrackKind.VIDEO }) GENERAL_VIDEO else -1
        val audios = found.values.filter { it.first.kind == TrackKind.AUDIO }
        audioTracks.clear()
        for ((track, s) in audios) {
            audioTracks[track.pid] = SoundTrack(track)
            decodedChannels[track.pid] = s.channels
        }
        audioPid = (audios.firstOrNull { it.second.default } ?: audios.firstOrNull())?.first?.pid ?: -1
        soundReady = -1
        make(videoPid >= 0, audios.isNotEmpty())
        found.entries.firstOrNull { it.value.second.video }?.let { (index, track) ->
            videoCodec = track.first.codec
            generalInfo(track.second)
            native { GoatNative.playerStreamFormat(it, container, index) }
        }
        zap("tracks") { found.values.joinToString(" ") { it.second.name } }
        listener.onTracks(tracks)
        return found
    }

    /** O que o contentor diz do vídeo (no H.264 e no HEVC, depois, o que o SPS disser). */
    private fun generalInfo(s: GoatNative.StreamInfo) {
        val info = VideoInfo(
            width = s.width, height = s.height, fps = s.fps, bitDepth = s.bitDepth, primaries = s.primaries, transfer = s.transfer, matrix = s.matrix, fullRange = s.fullRange,
            sarWidth = s.sarWidth.coerceAtLeast(1), sarHeight = s.sarHeight.coerceAtLeast(1),
        )
        Journal.add("Video ${s.name} ${s.width}x${s.height} ${s.fps} fps")
        videoInfo = info
        listener.onVideoInfo(info)
        applyLook()
    }

    private fun generalFormat(track: TsTrack, s: GoatNative.StreamInfo): Format {
        val f = Format.Builder().setId(track.pid.toString()).setSampleMimeType(mimeOf(s.name, s.video, s.audio)).setLanguage(track.language).setLabel(s.title)
            .setSelectionFlags(if (s.default) androidx.media3.common.C.SELECTION_FLAG_DEFAULT else 0)
        if (s.video) f.setWidth(s.width).setHeight(s.height).setPixelWidthHeightRatio(s.pixelRatio).setFrameRate(s.fps)
        if (s.audio) f.setSampleRate(s.sampleRate).setChannelCount(s.channels)
        return f.build()
    }

    private fun readPackets(found: Map<Int, Pair<TsTrack, GoatNative.StreamInfo>>, file: StreamFile, input: GeneralInput) {
        val meta = LongArray(4)
        var reported = input.startMs <= 0
        var last = 0L
        while (running) {
            applyRequests()
            val data = GoatNative.demuxRead(container, meta)
            if (data == null) {
                file.failure?.let { throw it }
                // Um fim a meio de um bloco também acaba aqui: um direto volta a ligar, um ficheiro acabou.
                if (meta[0] == -1L) return
                throw java.io.IOException("ffmpeg stopped reading")
            }
            val track = found[meta[0].toInt()]?.first ?: continue
            val pts = if (meta[1] == Long.MIN_VALUE) last else meta[1]
            counted.samples++
            when (track.kind) {
                TrackKind.VIDEO -> {
                    last = pts
                    val key = meta[3] == 1L
                    val hevc = track.codec == Codec.HEVC
                    if (track.codec == Codec.H264 || hevc) {
                        if (key) NalReader(hevc).next(data, 0, 0)?.parameterSets?.takeIf { it.isNotEmpty() }?.let { spsInfo(it, hevc) }
                        text.video(data, pts * 9 / 100, hevc, mpeg2 = false)
                    }
                    counted.videoUnits++
                    lastPtsUs = pts
                    if (key) zap("keyframe") { "${data.size} B" }
                    native { GoatNative.playerVideo(it, data, pts, key) }
                }
                TrackKind.AUDIO -> {
                    if (videoPid < 0) last = pts
                    val state = audioTracks[track.pid] ?: continue
                    val sound = Sound(data, pts, null)
                    state.recent.addLast(sound)
                    while (state.recent.size > 1 && pts - state.recent.first().ptsUs > RECENT_AUDIO_US) state.recent.removeFirst()
                    if (track.pid == audioPid) push(sound)
                }
                else -> text.plain(track.pid, PlainText.of(found.getValue(meta[0].toInt()).second.name, data), pts, meta[2])
            }
            if (!reported && track.kind != TrackKind.SUBTITLE) {
                reported = true
                input.onStart(pts / 1_000)
            }
            room()
        }
        throw InterruptedException()
    }

    // ---- O núcleo partilhado (só na thread da rede) ----

    private var demuxer: StreamDemuxer? = null
    private var allTracks: List<TsTrack> = emptyList()
    private var ignoreForeign = false
    @Volatile private var videoPid = -1
    @Volatile private var audioPid = -1
    @Volatile private var videoCodec: Codec? = null
    private var nal: NalReader? = null
    private var mpeg2: Mpeg2Reader? = null
    private val videoClock = TsClock()
    private val videoStart = VideoStart()
    private val conceal = ErrorConcealment()
    private var sets: ByteArray = ByteArray(0)
    @Volatile private var videoInfo: VideoInfo? = null
    @Volatile private var audioFormat: AudioFormat? = null
    @Volatile private var lastPtsUs = Long.MIN_VALUE
    @Volatile private var requestedAudio = -1
    @Volatile private var requestedText = NO_CHANGE

    private class Sound(val data: ByteArray, val ptsUs: Long, val format: AudioFormat?)

    /** Uma faixa de áudio e os últimos segundos dela (para mudar de faixa sem esperar pelo som que vem à frente). */
    private class SoundTrack(val track: TsTrack) {
        val reader = AudioFrameReader(track.codec)
        val clock = TsClock()
        val recent = ArrayDeque<Sound>()
    }

    private val audioTracks = HashMap<Int, SoundTrack>()
    private val text = ChannelText(listener) { if (videoPid >= 0) videoClock else audioTracks[audioPid]?.clock }

    private val zapStages = if (PLAYER_LOGS) ZapStages(openedAt) else null

    private fun zap(stage: String, detail: () -> String = { "" }) {
        val z = zapStages ?: return
        val line = synchronized(z) { if (z.reached(stage)) null else z.mark(stage, SystemClock.elapsedRealtime(), detail()) } ?: return
        Log.d("GoatZap", line)
    }

    private fun readStream(input: () -> InputStream) {
        val demuxer = StreamDemuxer(object : TsListener {
            override fun onTracks(tracks: List<TsTrack>) = tracksChanged(tracks)
            override fun onSample(track: TsTrack, sample: TsSample) = sample(track, sample)
        })
        this.demuxer = demuxer
        val copy = capture?.let { runCatching { it.outputStream() }.getOrNull() }
        zap("open")
        input().also { zap("connected") }.use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (running) {
                val n = stream.read(buffer)
                if (n < 0) break
                if (n > 0) zap("first byte")
                counted.bytesRead += n
                if (copy != null && counted.bytesRead < CAPTURE_BYTES) copy.write(buffer, 0, n)
                demuxer.feed(buffer, 0, n)
                demuxer.unsupported?.let { throw UnsupportedFormat(it) }
            }
        }
        copy?.close()
        demuxer.flush()
        demuxer.unsupported?.let { throw UnsupportedFormat(it) }
    }

    private fun tracksChanged(tracks: List<TsTrack>) {
        allTracks = tracks
        text.tracks(tracks)
        synchronized(teletextPages) { teletextPages.tracks(tracks) }
        zap("tracks") { tracks.joinToString(" ") { it.codec.name } }
        Log.i(TAG, "tracks " + tracks.joinToString { "${it.codec}${it.language?.let { l -> "/$l" } ?: ""}" })
        val video = tracks.firstOrNull { it.kind == TrackKind.VIDEO }
        // Uma imagem, ou o único som, que o núcleo não separa (DTS, VC-1, MPEG-4, AV1…): o caminho geral lê-os.
        if (generalInput != null && !ignoreForeign && counted.samples == 0L) {
            val sound = tracks.any { it.kind == TrackKind.AUDIO && playable(it.codec, false) }
            if (video == null && tracks.any { it.foreign == TrackKind.VIDEO }) throw ForeignTracks("a video format the shared core does not read")
            if (!sound && tracks.any { it.foreign == TrackKind.AUDIO }) throw ForeignTracks("an audio format the shared core does not read")
        }
        val audios = tracks.filter { it.kind == TrackKind.AUDIO && audioName(it.codec, 0) != null }
        audioTracks.keys.retainAll(audios.map { it.pid }.toSet())
        for (t in audios) if (t.pid !in audioTracks) audioTracks[t.pid] = SoundTrack(t)
        if (audioPid !in audioTracks) audioPid = audios.firstOrNull()?.pid ?: -1
        if (video == null && audios.isEmpty()) return listener.onTracks(tracks)
        val again = handle != 0L
        make(video != null, audios.isNotEmpty())
        if (video != null && (video.pid != videoPid || !again)) {
            val name = videoName(video.codec) ?: throw UnsupportedFormat("unsupported video ${video.codec}")
            videoPid = video.pid
            videoCodec = video.codec
            nal = if (video.codec == Codec.MPEG2_VIDEO) null else NalReader(video.codec == Codec.HEVC)
            mpeg2 = if (video.codec == Codec.MPEG2_VIDEO) Mpeg2Reader() else null
            sets = ByteArray(0)
            videoStart.restart()
            native { GoatNative.playerVideoFormat(it, GoatNative.codecId(name), null) }
        }
        listener.onTracks(tracks)
    }

    /** As faixas que se pediram entretanto no menu. */
    private fun applyRequests() {
        val audio = requestedAudio
        if (audio >= 0 && audio != audioPid) {
            requestedAudio = -1
            switchAudio(audio)
        }
        val wanted = requestedText
        if (wanted != NO_CHANGE) {
            requestedText = NO_CHANGE
            text.select(wanted)
        }
        // Também aqui: os ajustes da imagem mudam com o canal a dar.
        applyLook()
    }

    /** A faixa pedida passa a ser a que toca, a começar no som de agora (o que está guardado dela). */
    private fun switchAudio(pid: Int) {
        val state = audioTracks[pid] ?: return
        Log.i(TAG, "audio track -> ${state.track.codec}${state.track.language?.let { "/$it" } ?: ""}")
        audioPid = pid
        audioFormat = null
        soundReady = -1
        val now = nowUs
        native { GoatNative.playerFlush(it, true) }
        for (s in state.recent) if (now == Long.MIN_VALUE || s.ptsUs >= now - 100_000) push(s)
    }

    private fun sample(track: TsTrack, sample: TsSample) {
        if (!running) throw InterruptedException()
        applyRequests()
        if (track.codec == Codec.TELETEXT && track.pid == teletextPages.pid) synchronized(teletextPages) { teletextPages.feed(track.pid, sample.data) }
        if (track.pid == videoPid || track.pid == audioPid) counted.samples++
        when {
            track.pid == videoPid -> video(sample)
            track.kind == TrackKind.SUBTITLE -> text.sample(track, sample)
            track.pid in audioTracks -> audio(track.pid, sample)
        }
        room()
    }

    /** A rede lê à frente até um limite (um ficheiro, ou um servidor que manda tudo de uma vez): depois espera que se veja. */
    private fun room() {
        while (running) {
            val n = numbers ?: return
            if (n.queuedBytes < MAX_VIDEO_BYTES && n.bufferedUs < MAX_AHEAD_US) return
            applyRequests()
            Thread.sleep(10)
        }
        throw InterruptedException()
    }

    private fun video(sample: TsSample) {
        zap("video pes")
        val pts = videoClock.unwrap(sample.pts)
        if (videoClock.jumped) {
            counted.jumps++
            text.jumped()
            videoStart.restart()
        }
        // Faltaram dados: fica a última imagem boa até à próxima imagem-chave (ver ErrorConcealment).
        if (sample.corrupt) conceal.lost(sample.lostNonReference)
        if (sample.discontinuity && !sample.corrupt && demuxer?.isMp4 == true) videoStart.restart()
        val hevc = videoCodec == Codec.HEVC
        val old = mpeg2
        if (old != null) {
            text.video(sample.data, pts, hevc = false, mpeg2 = true)
            val unit = old.next(sample.data, pts, pts)
            if (old.sequenceHeader == null || !videoStart.pass(unit.keyframe, unit.pts) || !concealed(unit.keyframe, unit.pts)) return
            push(unit.data, unit.pts, unit.keyframe)
            return
        }
        text.video(sample.data, pts, hevc, mpeg2 = false)
        val recovery = conceal.concealing && ErrorConcealment.recoveryPoint(hevc, sample.data)
        val unit = nal?.next(sample.data, pts, pts) ?: return
        if (unit.parameterSets.isNotEmpty()) {
            val next = unit.parameterSets.fold(ByteArray(0)) { all, s -> all + START + s }
            if (!next.contentEquals(sets)) {
                sets = next
                spsInfo(unit.parameterSets, hevc)
            }
        }
        if (sets.isEmpty() || !videoStart.pass(unit.keyframe, unit.pts) || !concealed(unit.keyframe || recovery, unit.pts)) return
        // Os parâmetros vão dentro de cada imagem-chave: o descodificador apanha sempre os do momento.
        val data = annexB(unit.data)
        push(if (unit.keyframe) sets + data else data, unit.pts, unit.keyframe)
    }

    private fun concealed(keyframe: Boolean, pts: Long): Boolean = conceal.pass(keyframe, pts).also { counted.concealed = conceal.dropped }

    private fun push(data: ByteArray, pts: Long, key: Boolean) {
        if (key) zap("keyframe") { "${data.size} B" }
        counted.videoUnits++
        val us = pts * 100 / 9
        lastPtsUs = us
        if (cropper != null) crop { afd(Afd.code(data), SystemClock.elapsedRealtime()) }
        native { GoatNative.playerVideo(it, data, us, key) }
    }

    /** O que o SPS diz do vídeo: o tamanho, a cadência, a cor e o HDR. */
    private fun spsInfo(sets: List<ByteArray>, hevc: Boolean) {
        val info = if (hevc) {
            sets.firstOrNull { it.isNotEmpty() && ((it[0].toInt() shr 1) and 0x3F) == 33 }?.let { VideoInfo.hevc(it) }
        } else {
            sets.firstOrNull { it.isNotEmpty() && (it[0].toInt() and 0x1F) == 7 }?.let { VideoInfo.h264(it) }
        } ?: return
        if (videoInfo?.let { it.width != info.width || it.height != info.height || it.pixelRatio != info.pixelRatio } != false) {
            val line = "${if (hevc) "HEVC" else "H.264"} ${info.width}x${info.height} sar ${info.sarWidth}:${info.sarHeight} ${info.fps} fps"
            Log.i(TAG, "video $line")
            Journal.add("Video $line")
        }
        videoInfo = info
        listener.onVideoInfo(info)
        applyLook()
    }

    private fun audio(pid: Int, sample: TsSample) {
        val state = audioTracks[pid] ?: return
        val frames = state.reader.frames(sample.data, sample.pts, sample.discontinuity)
        val channels = state.reader.format?.channels ?: 0
        // A primeira vez que se sabem os canais da faixa, ou que mudam: o nome dela passa a tê-los.
        if (channels > 0 && decodedChannels.put(pid, channels) != channels) listener.onTracks(allTracks)
        for (frame in frames) {
            val sound = Sound(frame.data, state.clock.unwrap(frame.pts) * 100 / 9, state.reader.format)
            state.recent.addLast(sound)
            while (state.recent.size > 1 && sound.ptsUs - state.recent.first().ptsUs > RECENT_AUDIO_US) state.recent.removeFirst()
            if (pid == audioPid) push(sound)
        }
    }

    private fun push(sound: Sound) {
        val format = sound.format
        if (general && soundReady != audioPid) {
            // O formato vem do contentor, com tudo o que ele diz da faixa.
            soundReady = audioPid
            streams[audioPid]?.let { index ->
                val f = formats[audioPid]
                if (f != null) audioFormat = AudioFormat(allTracks.firstOrNull { it.pid == audioPid }?.codec ?: Codec.UNKNOWN, f.sampleRate, f.channelCount, ByteArray(0))
                native { GoatNative.playerStreamFormat(it, container, index) }
            }
        }
        if (format != null && format != audioFormat) {
            audioFormat = format
            Log.i(TAG, "audio ${format.codec} ${format.sampleRate} Hz ${format.channels} ch")
            val name = audioName(format.codec, format.mpegLayer) ?: return
            native { GoatNative.playerAudioFormat(it, GoatNative.codecId(name), format.sampleRate, format.channels, format.config) }
        }
        counted.audioFrames++
        if (videoPid < 0) lastPtsUs = sound.ptsUs
        if (sound.ptsUs >= 0) native { GoatNative.playerAudio(it, sound.data, sound.ptsUs) }
    }

    // ---- As barras pretas ----

    private val cropper: AutoCrop? = if (autoCrop) AutoCrop() else null

    private fun crop(change: AutoCrop.() -> Boolean) {
        val c = cropper ?: return
        val area = synchronized(c) { if (c.change()) c.active else null } ?: return
        Log.i(TAG, "auto crop: picture area ${area.left} ${area.top} ${area.right} ${area.bottom}")
        listener.onActiveArea(area)
    }

    /** Uma miniatura do brilho da imagem, para medir as barras. */
    private fun measureBars() {
        if (videoOff || paused) return
        val luma = synchronized(gate) { if (handle == 0L) null else GoatNative.playerLuma(handle, BAR_COLS, BAR_ROWS) } ?: return
        crop { bars(BlackBars.measure(luma, BAR_COLS, BAR_ROWS, if (videoInfo?.fullRange == true) 0 else 16), SystemClock.elapsedRealtime()) }
    }

    /** Mede as barras duas vezes por segundo, numa thread só para todos os canais que as cortam. */
    private object BarWatch {
        private val players = ConcurrentHashMap.newKeySet<GoatCorePlayer>()
        private var thread: Thread? = null

        @Synchronized
        fun add(player: GoatCorePlayer) {
            players += player
            if (thread?.isAlive == true) return
            thread = Thread({
                while (players.isNotEmpty()) {
                    players.forEach { runCatching { it.measureBars() } }
                    Thread.sleep(BAR_EVERY_MS)
                }
            }, "goatcore-bars").apply {
                isDaemon = true
                start()
            }
        }

        fun remove(player: GoatCorePlayer) {
            players -= player
        }
    }

    companion object {
        private const val TAG = "GoatCore"
        private const val NO_CHANGE = Int.MIN_VALUE
        private const val MAX_VIDEO_BYTES = 24L * 1024 * 1024
        private const val MAX_AHEAD_US = 20_000_000L
        private const val RECENT_AUDIO_US = 15_000_000L
        private const val DRAIN_STALL_MS = 3_000L
        private const val CAPTURE_BYTES = 12L * 1024 * 1024
        private const val BAR_COLS = 96
        private const val BAR_ROWS = 54
        private const val BAR_EVERY_MS = 500L
        private val START = byteArrayOf(0, 0, 0, 1)

        /** As faixas do caminho geral (os mesmos números do Android). */
        private const val GENERAL_VIDEO = 1
        private const val GENERAL_AUDIO = 0x100
        private const val GENERAL_TEXT = 0x200
        private const val MAX_TRACKS = 16

        /** A faixa das legendas fechadas (CC1) no menu: um número que não é nenhum PID nem página de teletexto. */
        const val CAPTIONS = 0x7FFF_FFF0

        /** A faixa de uma página de teletexto: o PID e a página (0x888…) num só número, acima de qualquer PID. */
        fun teletextKey(pid: Int, page: Int): Int = pid * 0x1000 + page

        /** O FFmpeg da app descodifica todos os sons que o núcleo separa. */
        @Suppress("UNUSED_PARAMETER")
        fun playable(codec: Codec, passthrough: Boolean): Boolean = audioName(codec, 0) != null

        /** O som do tipo [mime] descodifica-se aqui? */
        fun playsSound(mime: String): Boolean = mime.startsWith("audio/") && mime != MimeTypes.AUDIO_UNKNOWN

        /** O nome de cada formato no FFmpeg; null se o núcleo não o separa. */
        private fun videoName(codec: Codec): String? = when (codec) {
            Codec.H264 -> "h264"
            Codec.HEVC -> "hevc"
            Codec.MPEG2_VIDEO -> "mpeg2video"
            else -> null
        }

        private fun audioName(codec: Codec, layer: Int): String? = when (codec) {
            Codec.AAC_ADTS, Codec.AAC_LATM -> "aac"
            Codec.AC3 -> "ac3"
            Codec.EAC3 -> "eac3"
            Codec.MPEG_AUDIO -> if (layer == 3) "mp3" else "mp2"
            else -> null
        }

        /** O formato do núcleo partilhado a que o FFmpeg chama [name]; UNKNOWN nos que só ele lê. */
        private fun codecNamed(name: String): Codec = when (name) {
            "h264" -> Codec.H264
            "hevc" -> Codec.HEVC
            "mpeg2video" -> Codec.MPEG2_VIDEO
            "aac" -> Codec.AAC_ADTS
            "ac3" -> Codec.AC3
            "eac3" -> Codec.EAC3
            "mp2", "mp3" -> Codec.MPEG_AUDIO
            else -> Codec.UNKNOWN
        }

        /** O tipo de uma faixa do FFmpeg, para o menu e a "Informação do stream" (os que o Media3 não tem, como no Android). */
        private fun mimeOf(name: String, video: Boolean, audio: Boolean): String = when (name) {
            "h264" -> MimeTypes.VIDEO_H264
            "hevc" -> MimeTypes.VIDEO_H265
            "mpeg2video" -> MimeTypes.VIDEO_MPEG2
            "mpeg4" -> MimeTypes.VIDEO_MP4V
            "vp8" -> MimeTypes.VIDEO_VP8
            "vp9" -> MimeTypes.VIDEO_VP9
            "av1" -> MimeTypes.VIDEO_AV1
            "vc1" -> MimeTypes.VIDEO_VC1
            "aac" -> MimeTypes.AUDIO_AAC
            "ac3" -> MimeTypes.AUDIO_AC3
            "eac3" -> MimeTypes.AUDIO_E_AC3
            "mp2" -> MimeTypes.AUDIO_MPEG_L2
            "mp3" -> MimeTypes.AUDIO_MPEG
            "opus" -> MimeTypes.AUDIO_OPUS
            "vorbis" -> MimeTypes.AUDIO_VORBIS
            "flac" -> MimeTypes.AUDIO_FLAC
            "alac" -> MimeTypes.AUDIO_ALAC
            "dts" -> MimeTypes.AUDIO_DTS
            "truehd" -> MimeTypes.AUDIO_TRUEHD
            else -> if (video) "video/x-ffmpeg-$name" else if (audio) "audio/x-ffmpeg-$name" else MimeTypes.TEXT_VTT
        }

        /** Os NAL com o tamanho à frente (o que o NalReader dá) com o código de início, que é o que o FFmpeg lê sem mais nada. */
        private fun annexB(avcc: ByteArray): ByteArray {
            val out = avcc.copyOf()
            var at = 0
            while (at + 4 <= out.size) {
                val length = ((avcc[at].toInt() and 255) shl 24) or ((avcc[at + 1].toInt() and 255) shl 16) or
                    ((avcc[at + 2].toInt() and 255) shl 8) or (avcc[at + 3].toInt() and 255)
                START.copyInto(out, at)
                at += 4 + length
            }
            return out
        }
    }
}

/** Os números do motor num instante, para "Informação do stream" (os mesmos do Android). */
data class GoatCoreSnapshot(
    val videoCodec: String,
    val video: VideoInfo?,
    val interlaced: Boolean,
    val audio: AudioFormat?,
    val audioOutputRate: Int,
    val bytesRead: Long,
    val mediaMs: Long,
    val bufferedMs: Long,
    val framesRendered: Int,
    val framesLate: Int,
    val decoderErrors: Int,
    val concealedFrames: Int,
    val deinterlacing: Boolean,
    val upscaling: Boolean,
    val toneMapping: Boolean,
)
