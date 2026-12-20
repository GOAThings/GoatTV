@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.goatcore

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCrypto
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.decoder.CryptoInfo
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.drm.DrmSession
import androidx.media3.exoplayer.drm.FrameworkCryptoConfig
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.BehindLiveWindowException
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import cc.slokker.itv.media.AudioRole
import cc.slokker.itv.media.Codec
import cc.slokker.itv.media.TrackKind
import cc.slokker.itv.media.TsTrack

/**
 * O caminho geral do motor: os contentores e os protocolos que o núcleo partilhado não lê (Matroska, AVI, MP4 inteiro,
 * Ogg, MPEG-PS, o DRM do sistema…). [source] diz o que abrir (uma fonte do Media3, só os leitores dele: não há
 * ExoPlayer nenhum, quem descodifica, acerta o relógio e mostra é sempre o [GoatCorePlayer]). [startMs]: onde começar;
 * [onStart] recebe onde se começou de facto.
 */
class GeneralInput(val context: Context, val startMs: Long = 0L, val onStart: (Long) -> Unit = {}, val source: () -> MediaSource)

/** O formato de uma faixa do caminho geral, e a sessão do DRM com que ela vem cifrada. */
internal class MediaSetup(val format: Format, val session: DrmSession?) {
    val encrypted: Boolean get() = session != null

    /** O tipo para o descodificador: um Dolby Vision sem descodificador próprio toca pela camada base (HEVC, H.264 ou AV1). */
    val mime: String = format.sampleMimeType.orEmpty().let { m ->
        if (m == MimeTypes.VIDEO_DOLBY_VISION && !GoatCorePlayer.hasDecoder(m)) MediaCodecUtil.getAlternativeCodecMimeType(format) ?: m else m
    }

    // A sessão só se pergunta na thread que a abriu: fica guardado na primeira amostra que ela deixa ler (ver [keysReady]).
    @Volatile private var cryptoConfig: FrameworkCryptoConfig? = null

    @Volatile var secure = false
        private set

    /**
     * A sessão já abriu: na primeira vez num aparelho, o Widevine ainda o regista na Google, e o início em claro de um
     * canal lê-se antes disso. Lança o que a sessão não conseguiu.
     */
    fun sessionOpen(): Boolean {
        val s = session ?: return true
        if (cryptoConfig != null) return true
        s.error?.let { throw it }
        return s.state == DrmSession.STATE_OPENED || s.state == DrmSession.STATE_OPENED_WITH_KEYS
    }

    /** Na thread da sessão, com ela já aberta ([sessionOpen]) e antes de entregar a primeira amostra ao descodificador. */
    fun keysReady() {
        if (session == null || cryptoConfig != null) return
        cryptoConfig = session.cryptoConfig as? FrameworkCryptoConfig
        secure = session.requiresSecureDecoder(mime)
    }

    /** O que o MediaCodec precisa para decifrar com a sessão; quem abre, larga. */
    fun crypto(): MediaCrypto? = cryptoConfig?.let { MediaCrypto(it.uuid, it.sessionId) }

    fun mediaFormat(): MediaFormat = MediaFormatUtil.createMediaFormatFromFormat(format).also { it.setString(MediaFormat.KEY_MIME, mime) }

    /** O descodificador do aparelho para este formato (primeiro os que dizem que o aguentam), ou uma falha. */
    fun createDecoder(context: Context, software: Boolean): MediaCodec {
        var infos = MediaCodecUtil.getDecoderInfosSoftMatch(MediaCodecSelector.DEFAULT, format, secure, false)
            .filter { it.codecMimeType.equals(mime, ignoreCase = true) || it.mimeType.equals(mime, ignoreCase = true) }
        infos = MediaCodecUtil.getDecoderInfosSortedByFormatSupport(context, infos, format)
        if (software) infos = infos.sortedBy { if (it.softwareOnly) 0 else 1 }
        val name = infos.firstOrNull()?.name ?: throw IllegalArgumentException("no decoder for $mime")
        return MediaCodec.createByCodecName(name)
    }

    /** O descodificador aberto com este formato continua a servir para o [next] (outra qualidade do mesmo vídeo). */
    fun keepsDecoder(next: MediaSetup): Boolean = next === this || (next.mime == mime && next.session === session)

    fun sameSound(next: MediaSetup): Boolean = next === this || (
        keepsDecoder(next) && next.format.sampleRate == format.sampleRate && next.format.channelCount == format.channelCount &&
            next.format.pcmEncoding == format.pcmEncoding && next.format.initializationDataEquals(format)
        )

    /** Os parâmetros do vídeo para ir dentro da primeira imagem de outra qualidade (H.264 e HEVC; nos outros já lá vêm). */
    fun inBand(): ByteArray? = if (mime == MimeTypes.VIDEO_H264 || mime == MimeTypes.VIDEO_H265) {
        format.initializationData.fold(ByteArray(0)) { a, b -> a + b }.takeIf { it.isNotEmpty() }
    } else {
        null
    }
}

/** A forma como uma amostra vem cifrada, numa cópia só dela (o Media3 reutiliza a dele). */
internal fun copyOf(info: CryptoInfo): MediaCodec.CryptoInfo = MediaCodec.CryptoInfo().also { c ->
    val n = info.numSubSamples
    c.set(
        n, info.numBytesOfClearData?.copyOf() ?: IntArray(n), info.numBytesOfEncryptedData?.copyOf() ?: IntArray(n),
        info.key?.copyOf() ?: ByteArray(16), info.iv?.copyOf() ?: ByteArray(16), info.mode,
    )
    // O cbcs cifra só alguns blocos (Android 7+): o padrão vai à parte.
    if (android.os.Build.VERSION.SDK_INT >= 24) c.setPattern(MediaCodec.CryptoInfo.Pattern(info.encryptedBlocks, info.clearBlocks))
}

/**
 * Lê um [GeneralInput] e entrega as amostras ao [sink], que as descodifica. [run] corre até ao fim (ou até o [sink] parar)
 * na thread de quem chama, com um Looper próprio: é o que os leitores do Media3 pedem.
 */
internal class MediaFeed(private val input: GeneralInput, private val sink: Sink) {
    interface Sink {
        val alive: Boolean

        /** Em cada passo, haja ou não que ler: o som ou as legendas podem ter mudado entretanto. */
        fun step()

        /** Onde vai o que se vê (µs, o tempo entregue com as amostras), ou Long.MIN_VALUE antes de começar. */
        val playedUs: Long

        /** As faixas pedidas agora (as chaves do [TsTrack]); -1 = nenhuma. */
        val audio: Int
        val text: Int
        val videoFull: Boolean
        val audioFull: Boolean

        /** [separate]: só vem o som e as legendas que se pedem (cada faixa é uma ligação à parte, como no DASH). */
        fun tracks(tracks: List<TsTrack>, formats: Map<Int, Format>, separate: Boolean)
        fun video(setup: MediaSetup, data: ByteArray, ptsUs: Long, keyframe: Boolean, crypto: MediaCodec.CryptoInfo?)
        fun audio(pid: Int, setup: MediaSetup, data: ByteArray, ptsUs: Long, crypto: MediaCodec.CryptoInfo?)
        fun text(pid: Int, data: ByteArray, ptsUs: Long)
        fun bytes(count: Int)
    }

    /** Uma faixa do canal; com [stream], está a ler-se. */
    private class Slot(val track: TsTrack, val group: TrackGroup, val indexes: IntArray) {
        var selection: ExoTrackSelection? = null
        var stream: SampleStream? = null
        var setup: MediaSetup? = null
        var lastUs = Long.MIN_VALUE
        var ended = false
    }

    private val handler: Handler
    private val meter = DefaultBandwidthMeter.getSingletonInstance(input.context)
    private val allocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
    private var source: MediaSource? = null
    private var timeline: Timeline? = null
    private var period: MediaPeriod? = null
    private var periodId: MediaSource.MediaPeriodId? = null
    private var prepared = false
    private var slots: List<Slot> = emptyList()
    private var selected = false
    private var separate = false

    /** Onde se começa dentro do período, e o que somar ao tempo dele para o tempo seguido do canal. */
    private var startUs = 0L
    private var offsetUs = 0L
    private var lastUs = Long.MIN_VALUE
    private var startReported = input.startMs <= 0

    private val sessions = ArrayList<DrmSession>()
    private val holder = FormatHolder()
    private val buffer = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)
    private var failure: Throwable? = null
    private var done = false
    private var cleaned = false

    init {
        if (Looper.myLooper() == null) Looper.prepare()
        handler = Handler(Looper.myLooper()!!)
    }

    private val transfers = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = meter.onTransferInitializing(source, dataSpec, isNetwork)
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = meter.onTransferStart(source, dataSpec, isNetwork)
        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            meter.onBytesTransferred(source, dataSpec, isNetwork, bytesTransferred)
            sink.bytes(bytesTransferred)
        }
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = meter.onTransferEnd(source, dataSpec, isNetwork)
    }

    /** O medidor da ligação (para escolher a qualidade), que também conta os bytes para o [sink]. */
    private val counting = object : BandwidthMeter by meter {
        override fun getTransferListener(): TransferListener = transfers
    }

    private val caller = MediaSource.MediaSourceCaller { _, t -> timeline = t }

    private val callback = object : MediaPeriod.Callback {
        override fun onPrepared(mediaPeriod: MediaPeriod) {
            if (mediaPeriod === period) prepared = true
        }

        override fun onContinueLoadingRequested(source: MediaPeriod) = Unit
    }

    private val tick = object : Runnable {
        override fun run() {
            var busy = false
            if (sink.alive && !done) {
                try {
                    busy = step()
                } catch (e: Throwable) {
                    if (otherReader(e)) busy = true else failure = refused ?: e
                }
            }
            if (!sink.alive || done || failure != null) {
                clean()
                Looper.myLooper()?.quitSafely()
                return
            }
            if (busy) handler.post(this) else handler.postDelayed(this, IDLE_MS)
        }
    }

    /** Lê até ao fim; lança o que correu mal. */
    fun run() {
        handler.post(tick)
        try {
            Looper.loop()
        } finally {
            clean()
        }
        if (sink.alive) failure?.let { throw it }
    }

    private fun clean() {
        if (cleaned) return
        cleaned = true
        // A interrupção do stop() não pode cortar o fecho a meio (a ligação ficava aberta).
        val interrupted = Thread.interrupted()
        for (s in sessions) runCatching { s.release(null) }
        sessions.clear()
        val src = source
        period?.let { p -> runCatching { src?.releasePeriod(p) } }
        period = null
        runCatching { src?.releaseSource(caller) }
        source = null
        if (interrupted) Thread.currentThread().interrupt()
    }

    /** O nosso FFmpeg a ler o canal em vez do Media3 (ver [otherReader]), e o que o Media3 não conseguiu. */
    private var anyFormat = false
    private var refused: Throwable? = null

    /** O Media3 leu o contentor e só achou som: com o FFmpeg também a falhar, fica-se com ele. */
    private var soundOnly = false

    /** Falta a imagem, num contentor que costuma trazê-la: o FFmpeg pode conhecê-la. */
    private class NoPicture(container: String) : Exception("only sound in $container")

    /**
     * O Media3 abriu o contentor e não lê o que lá vem (um FLV com Sorenson, um AVI com WMV, um VC-1 em TS): abre-se
     * outra vez com o nosso FFmpeg, uma só vez. false = é mesmo uma falha.
     */
    private fun otherReader(e: Throwable): Boolean {
        if (!sink.alive || lastUs != Long.MIN_VALUE || source !is androidx.media3.exoplayer.source.ProgressiveMediaSource) return false
        if (anyFormat) {
            if (!soundOnly || e is InterruptedException) return false
            soundOnly = false
            refused = null
            anyFormat = false
            Log.i(TAG, "general: ffmpeg found no picture either (${e.message}), the sound only")
        } else {
            val unread = e is UnsupportedStream || e is NoPicture ||
                (e is androidx.media3.common.ParserException && e !is androidx.media3.exoplayer.source.UnrecognizedInputFormatException)
            if (!unread || refused != null || pictureless || !GoatFfmpeg.available) return false
            soundOnly = e is NoPicture
            pictureless = soundOnly
            refused = e
            anyFormat = true
            Log.i(TAG, "general: ffmpeg instead (${e.message})")
        }
        val src = source
        period?.let { p -> runCatching { src?.releasePeriod(p) } }
        period = null
        runCatching { src?.releaseSource(caller) }
        source = null
        timeline = null
        prepared = false
        selected = false
        slots = emptyList()
        return true
    }

    /** Já se procurou a imagem com o FFmpeg: a seguir aceita-se o canal só com som. */
    private var pictureless = false

    private fun openSource(): MediaSource {
        AnyFormatExtractors.only.set(anyFormat)
        try {
            return input.source()
        } finally {
            AnyFormatExtractors.only.remove()
        }
    }

    /** Um passo: abrir, escolher as faixas, carregar e ler. true se fez alguma coisa (há mais à espera). */
    private fun step(): Boolean {
        val src = source ?: openSource().also {
            source = it
            it.prepareSource(caller, PlayerId("GoatCore"), counting)
        }
        val t = timeline
        if (t == null || t.isEmpty) {
            src.maybeThrowSourceInfoRefreshError()
            return false
        }
        val p = period ?: firstPeriod(src, t)
        if (!prepared) {
            p.maybeThrowPrepareError()
            src.maybeThrowSourceInfoRefreshError()
            load(p, startUs, Long.MIN_VALUE)
            return false
        }
        if (slots.isEmpty()) {
            slots = choose(p)
            separate = !muxed(src)
            sink.tracks(slots.map { it.track }, slots.associate { it.track.pid to it.group.getFormat(it.indexes.first()) }, separate)
            selected = false
        }
        sink.step()
        select(p, t)
        p.readDiscontinuity().takeIf { it != C.TIME_UNSET }?.let { at ->
            // Os tempos recomeçam (um direto que voltou a ligar): seguem-se aos que já saíram.
            if (lastUs != Long.MIN_VALUE) offsetUs = lastUs + DISCONTINUITY_GAP_US - at
            for (s in slots) s.lastUs = Long.MIN_VALUE
        }
        val read = read()
        val playing = slots.filter { it.stream != null && it.track.kind != TrackKind.SUBTITLE }
        val at = playing.filter { !it.ended }.minOfOrNull { it.lastUs } ?: Long.MIN_VALUE
        if (at != Long.MIN_VALUE) p.discardBuffer(at, false)
        load(p, position(), at)
        if (playing.all { it.ended }) return nextPeriod(src, t)
        return read
    }

    /** Onde vai o que se vê, no tempo do período. */
    private fun position(): Long {
        val played = sink.playedUs
        return if (played == Long.MIN_VALUE) startUs else (played - offsetUs).coerceAtLeast(0)
    }

    private fun load(p: MediaPeriod, positionUs: Long, readUs: Long) {
        // Antes de preparado, o período não diz até onde leu (e precisa de ler mais para se preparar).
        if (prepared) {
            if (p.nextLoadPositionUs == C.TIME_END_OF_SOURCE) return
            val ahead = p.bufferedPositionUs - (if (readUs == Long.MIN_VALUE) startUs else readUs)
            if (ahead > MIN_AHEAD_US && (ahead > MAX_AHEAD_US || allocator.totalBytesAllocated > MAX_BYTES)) return
        }
        p.continueLoading(LoadingInfo.Builder().setPlaybackPositionUs(positionUs).setPlaybackSpeed(1f).build())
    }

    // ---- Períodos ----

    private fun firstPeriod(src: MediaSource, t: Timeline): MediaPeriod {
        val window = t.getWindow(0, Timeline.Window())
        val info = Timeline.Period()
        val from = t.getPeriodPositionUs(window, info, 0, if (input.startMs > 0) input.startMs * 1000 else C.TIME_UNSET)
        val uid = from.first
        val at = from.second
        t.getPeriodByUid(uid, info)
        // Numa gravação, o tempo é o do ficheiro; num direto, o do período serve.
        offsetUs = if (window.isLive) 0L else info.positionInWindowUs
        return createPeriod(src, uid, at)
    }

    private fun createPeriod(src: MediaSource, uid: Any, at: Long): MediaPeriod {
        val id = MediaSource.MediaPeriodId(uid, 0)
        startUs = at
        prepared = false
        selected = false
        slots = emptyList()
        periodId = id
        val p = src.createPeriod(id, allocator, at)
        period = p
        p.prepare(callback, at)
        return p
    }

    /** Este acabou: o seguinte (os anúncios e os programas de um DASH), ou o fim. */
    private fun nextPeriod(src: MediaSource, t: Timeline): Boolean {
        val id = periodId ?: return false
        val index = t.getIndexOfPeriod(id.periodUid)
        if (index == C.INDEX_UNSET) throw BehindLiveWindowException()
        val info = t.getPeriod(index, Timeline.Period())
        if (index + 1 >= t.periodCount) {
            if (t.getWindow(info.windowIndex, Timeline.Window()).isDynamic) {
                src.maybeThrowSourceInfoRefreshError()
                return false
            }
            done = true
            return true
        }
        offsetUs = if (info.durationUs != C.TIME_UNSET) offsetUs + info.durationUs else lastUs + DISCONTINUITY_GAP_US
        period?.let { src.releasePeriod(it) }
        period = null
        createPeriod(src, t.getUidOfPeriod(index + 1), 0)
        return true
    }

    // ---- Faixas ----

    /** Num ficheiro (ou no RTSP) as faixas vêm todas juntas: leem-se todas, e muda-se de uma para outra sem esperar. */
    private fun muxed(src: MediaSource): Boolean =
        src is androidx.media3.exoplayer.source.ProgressiveMediaSource || src is androidx.media3.exoplayer.rtsp.RtspMediaSource

    private fun choose(p: MediaPeriod): List<Slot> {
        val groups = p.trackGroups.let { g -> (0 until g.length).map { g.get(it) } }
        val out = ArrayList<Slot>()
        val videos = groups.filter { it.type == C.TRACK_TYPE_VIDEO && it.getFormat(0).roleFlags and C.ROLE_FLAG_TRICK_PLAY == 0 }
        val sure = videos.mapNotNull { g ->
            (0 until g.length).filter { playsVideo(g.getFormat(it)) }.takeIf { it.isNotEmpty() }?.let { g to it.toIntArray() }
        }
        // Sem nenhuma que o descodificador diga que aguenta: tenta-se na mesma a mais pequena (muitos dizem menos do que fazem).
        val video = sure.maxByOrNull { (g, ids) -> ids.maxOf { pixels(g.getFormat(it)) } } ?: videos.mapNotNull { g ->
            (0 until g.length).filter { hasDecoder(g.getFormat(it)) }.minByOrNull { pixels(g.getFormat(it)) }?.let { g to intArrayOf(it) }
        }.firstOrNull()
        if (video == null && videos.isNotEmpty()) throw UnsupportedFormat("unsupported video ${videos.first().getFormat(0).sampleMimeType}")
        if (videos.isEmpty() && (anyFormat && soundOnly || !anyFormat && !pictureless && GoatFfmpeg.available)) {
            if (anyFormat) throw NoPicture("ffmpeg")
            groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }?.getFormat(0)?.containerMimeType?.takeIf { it in PICTURE_CONTAINERS }?.let { throw NoPicture(it) }
        }
        video?.let { (g, ids) -> out += Slot(track(VIDEO_PID, g.getFormat(ids.first()), TrackKind.VIDEO), g, ids) }
        groups.filter { it.type == C.TRACK_TYPE_AUDIO }.take(MAX_TRACKS).forEachIndexed { i, g ->
            // As qualidades do mesmo som: a melhor que toca (o som pesa pouco ao lado da imagem).
            val best = (0 until g.length).sortedByDescending { g.getFormat(it).bitrate }.let { ids -> ids.firstOrNull { GoatCorePlayer.playsSound(g.getFormat(it).sampleMimeType.orEmpty()) } ?: ids.first() }
            out += Slot(track(AUDIO_PID + i, g.getFormat(best), TrackKind.AUDIO), g, intArrayOf(best))
        }
        groups.filter { it.type == C.TRACK_TYPE_TEXT && it.getFormat(0).sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES }.take(MAX_TRACKS).forEachIndexed { i, g ->
            out += Slot(track(TEXT_PID + i, g.getFormat(0), TrackKind.SUBTITLE), g, intArrayOf(0))
        }
        if (out.none { it.track.kind != TrackKind.SUBTITLE }) throw UnsupportedStream("no picture or sound in this stream")
        Log.i(TAG, "general tracks " + groups.joinToString { "${it.getFormat(0).sampleMimeType}x${it.length}" })
        return out
    }

    private fun track(pid: Int, f: Format, kind: TrackKind) = TsTrack(
        pid, 0, codecOf(f.sampleMimeType), kind, f.language,
        role = when {
            f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0 -> AudioRole.DESCRIPTION
            f.roleFlags and C.ROLE_FLAG_ENHANCED_DIALOG_INTELLIGIBILITY != 0 -> AudioRole.HEARING_IMPAIRED
            else -> AudioRole.MAIN
        },
        channels = f.channelCount.coerceAtLeast(0),
        name = f.label,
    )

    private fun pixels(f: Format): Long = maxOf(f.width, 0) * maxOf(f.height, 0).toLong()

    private fun hasDecoder(f: Format): Boolean = runCatching {
        MediaCodecUtil.getDecoderInfosSoftMatch(MediaCodecSelector.DEFAULT, f, f.drmInitData != null, false).isNotEmpty()
    }.getOrDefault(false)

    private fun playsVideo(f: Format): Boolean {
        val mime = MediaSetup(f, null).mime
        if (f.drmInitData == null && SoftDecoders.playsVideo(mime)) return true
        return runCatching {
            MediaCodecUtil.getDecoderInfosSoftMatch(MediaCodecSelector.DEFAULT, f, false, false).any { it.isFormatSupported(input.context, f) }
        }.getOrDefault(false)
    }

    /** Põe a ler as faixas que se pedem agora: todas ([muxed]), ou a imagem e o som e as legendas escolhidos. */
    private fun select(p: MediaPeriod, t: Timeline) {
        val wanted = slots.map { s ->
            !separate || s.track.kind == TrackKind.VIDEO || s.track.pid == sink.audio || s.track.pid == sink.text
        }
        if (selected && slots.indices.all { wanted[it] == (slots[it].stream != null) }) return
        val id = periodId ?: return
        val definitions = arrayOfNulls<ExoTrackSelection.Definition>(slots.size)
        for ((i, s) in slots.withIndex()) if (wanted[i] && s.selection == null) definitions[i] = ExoTrackSelection.Definition(s.group, *s.indexes)
        val created = AdaptiveTrackSelection.Factory().createTrackSelections(definitions, meter, id, t)
        for ((i, s) in slots.withIndex()) {
            if (!wanted[i]) {
                s.selection?.disable()
                s.selection = null
            } else if (s.selection == null) {
                s.selection = created[i]?.also {
                    it.enable()
                    it.onPlaybackSpeed(1f)
                }
            }
        }
        val selections = Array(slots.size) { slots[it].selection }
        val retain = BooleanArray(slots.size) { slots[it].stream != null && wanted[it] }
        val streams = Array(slots.size) { slots[it].stream }
        val reset = BooleanArray(slots.size)
        val at = p.selectTracks(selections, retain, streams, reset, if (selected) position() else startUs)
        if (!selected) startUs = at
        for ((i, s) in slots.withIndex()) {
            s.stream = streams[i]
            if (reset[i] || streams[i] == null) {
                s.setup = null
                s.lastUs = at
                s.ended = false
            }
        }
        selected = true
    }

    // ---- Amostras ----

    /** Lê umas amostras, sempre da faixa que vai mais atrás das que têm onde as pôr. */
    private fun read(): Boolean {
        val until = SystemClock.elapsedRealtime() + READ_SLICE_MS
        var any = false
        while (SystemClock.elapsedRealtime() < until) {
            val order = slots.filter { it.stream != null && !it.ended && !full(it) }.sortedBy { it.lastUs }
            if (order.none { readOne(it) }) {
                for (s in order) s.stream?.maybeThrowError()
                return any
            }
            any = true
        }
        return any
    }

    private fun full(s: Slot): Boolean = when (s.track.kind) {
        TrackKind.VIDEO -> sink.videoFull
        TrackKind.AUDIO -> sink.audioFull
        else -> false
    }

    private fun readOne(s: Slot): Boolean {
        val stream = s.stream ?: return false
        if (s.setup?.sessionOpen() == false) return false
        holder.clear()
        buffer.clear()
        when (stream.readData(holder, buffer, 0)) {
            C.RESULT_FORMAT_READ -> {
                val session = holder.drmSession
                // A sessão fica aberta até ao fim: o descodificador ainda pode ter amostras dela.
                if (session != null && sessions.none { it === session }) {
                    session.acquire(null)
                    sessions += session
                }
                s.setup = MediaSetup(holder.format ?: return true, session)
                return true
            }
            C.RESULT_BUFFER_READ -> Unit
            else -> return false
        }
        if (buffer.isEndOfStream) {
            s.ended = true
            return true
        }
        val setup = s.setup ?: return true
        setup.keysReady()
        buffer.flip()
        val source = buffer.data
        val data = ByteArray(source?.remaining() ?: 0)
        source?.get(data)
        s.lastUs = buffer.timeUs
        val pts = buffer.timeUs + offsetUs
        if (s.track.kind != TrackKind.SUBTITLE && pts > lastUs) lastUs = pts
        val crypto = if (buffer.isEncrypted) copyOf(buffer.cryptoInfo) else null
        when (s.track.kind) {
            TrackKind.VIDEO -> sink.video(setup, data, pts, buffer.isKeyFrame, crypto)
            TrackKind.AUDIO -> sink.audio(s.track.pid, setup, data, pts, crypto)
            else -> sink.text(s.track.pid, data, pts)
        }
        if (!startReported && s.track.kind != TrackKind.SUBTITLE) {
            startReported = true
            input.onStart(pts / 1000)
        }
        return true
    }

    companion object {
        private const val TAG = "GoatCore"
        private const val VIDEO_PID = 1
        private const val AUDIO_PID = 0x100
        private const val TEXT_PID = 0x200
        private const val MAX_TRACKS = 16
        private const val IDLE_MS = 10L
        private const val READ_SLICE_MS = 15L
        /** Os contentores onde um canal só com som é de estranhar: o Media3 deixa cair, sem avisar, a imagem que não conhece. */
        private val PICTURE_CONTAINERS = setOf(
            MimeTypes.VIDEO_MATROSKA, MimeTypes.VIDEO_MP4, MimeTypes.VIDEO_QUICK_TIME, MimeTypes.VIDEO_AVI, MimeTypes.VIDEO_FLV, MimeTypes.VIDEO_MP2T, MimeTypes.VIDEO_PS,
            // Com o som como única faixa que conhece, o Media3 chama-lhes contentores de som.
            MimeTypes.AUDIO_MP4, MimeTypes.AUDIO_MATROSKA,
        )
        private const val DISCONTINUITY_GAP_US = 40_000L

        /** O que os leitores guardam à frente do que já se tirou deles (além das filas do motor). */
        private const val MIN_AHEAD_US = 1_000_000L
        private const val MAX_AHEAD_US = 30_000_000L
        private const val MAX_BYTES = 24 * 1024 * 1024

        fun codecOf(mime: String?): Codec = when (mime) {
            MimeTypes.VIDEO_H264 -> Codec.H264
            MimeTypes.VIDEO_H265 -> Codec.HEVC
            MimeTypes.VIDEO_MPEG2 -> Codec.MPEG2_VIDEO
            MimeTypes.AUDIO_AAC -> Codec.AAC_ADTS
            MimeTypes.AUDIO_AC3 -> Codec.AC3
            MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> Codec.EAC3
            MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L2 -> Codec.MPEG_AUDIO
            MimeTypes.APPLICATION_MEDIA3_CUES -> Codec.WEBVTT
            else -> Codec.UNKNOWN
        }
    }
}
