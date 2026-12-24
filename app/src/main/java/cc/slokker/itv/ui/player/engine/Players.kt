@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.engine

import cc.slokker.itv.ui.player.goatcore.AudioOutputs
import cc.slokker.itv.ui.player.goatcore.LiveSocketDataSource
import cc.slokker.itv.ui.player.goatcore.AnyFormatExtractors
import cc.slokker.itv.ui.player.goatcore.PsAudioStartExtractors
import cc.slokker.itv.ui.player.goatcore.UdpTsDataSource
import android.content.Context
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource

import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.AspectRatioFrameLayout
import cc.slokker.itv.BuildConfig
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.SafeInput
import cc.slokker.itv.data.StreamCandidate
import cc.slokker.itv.data.StreamDrm
import cc.slokker.itv.data.StreamFormat
import cc.slokker.itv.media.PictureLook
import cc.slokker.itv.media.AudioRole
import cc.slokker.itv.playback.TrackMemory
import cc.slokker.itv.ui.player.GoatCoreMediaPlayer
import cc.slokker.itv.ui.player.HdrType
import cc.slokker.itv.ui.player.Timeshift
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegAudioRenderer
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegVideoRenderer

// O motor dos players (TV, telemóvel e segundo canal): criar o GoatCore ou o ExoPlayer e abrir uma stream.

private const val NEAR_LIVE_OFFSET_MS = 4_000L

/** O buffer para arrancar com a opção Normal (ver [buildPlayer]). */
private const val NORMAL_START_MS = 650

/** O player do motor escolhido ([Prefs.engine]): o GoatCore, ou o ExoPlayer (o de reserva). */
internal fun buildPlayer(context: Context, prefs: Prefs, picture: PictureLook = PictureLook()): Player {
    val softwareVideo = isEmulator || prefs.decoder == Prefs.Decoder.SOFTWARE
    if (prefs.engine == Prefs.Engine.GOATCORE) {
        val capture = if (DebugEngine.capture) java.io.File(context.cacheDir, "goatcore.ts") else null
        val appContext = context.applicationContext
        return GoatCoreMediaPlayer(appContext, softwareVideo, capture, passthrough = prefs.audioPassthrough, needsSdr = { f -> HdrType.needsSdr(appContext, f, prefs.hdr) },
            udp = UdpTsDataSource.Factory(appContext), audioLevel = prefs.audioLevel, deinterlace = prefs.deinterlace,
            audioDelayMs = prefs.audioDelayMs, audioDelayAuto = prefs.audioDelayAuto,
            audioVoices = prefs.audioVoices == Prefs.AudioVoices.ON, stereoOutput = { AudioOutputs.stereoOnly(appContext) }, upscale = prefs.upscale,
            autoCrop = prefs.autoCrop)
            .apply {
                this.picture = picture
                playWhenReady = true
            }
    }
    val softwareAudio = prefs.audioDecoder == Prefs.Decoder.SOFTWARE
    val renderers = ItvRenderersFactory(context, passthrough = prefs.audioPassthrough, hdr = prefs.hdr, ffmpegFirst = softwareAudio, audioDelayMs = prefs.audioDelayMs)
        .setEnableDecoderFallback(true)
    if (softwareVideo || softwareAudio) renderers.setMediaCodecSelector(decoderSelector(softwareVideo, softwareAudio))
    // Pequeno: arranca depressa; grande: aguenta melhor quebras de rede.
    // Mínimo = máximo e alto em todos: a ligação lê-se sempre. Com um teto baixo (o antigo "Ao vivo", 10 s) a app
    // parava de ler; muitos servidores Xtream abrandam então e o buffer esvaziava até parar (visto na SHIELD).
    // A diferença entre as opções está em quanto se espera para arrancar e depois de uma paragem.
    val (minMs, maxMs, startMs, rebufferMs) = when (prefs.buffer) {
        Prefs.Buffer.LIVE -> listOf(30_000, 30_000, 500, 2_500)
        Prefs.Buffer.SMALL -> listOf(30_000, 30_000, 1_000, 3_000)
        Prefs.Buffer.LARGE -> listOf(120_000, 120_000, 4_000, 8_000)
        // Normal: arranca com 650 ms (o Media3 usa 1 s): a imagem começa a mexer 0,35 s mais cedo num servidor sem
        // rajada; depois de uma paragem espera o mesmo de sempre.
        else -> listOf(
            DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
            DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
            NORMAL_START_MS,
            DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
        )
    }
    val loadControl = DefaultLoadControl.Builder().setBufferDurationsMs(minMs, maxMs, startMs, rebufferMs).build()
    return ExoPlayer.Builder(context, renderers).setLoadControl(loadControl).build().apply {
        playWhenReady = true
        if (PLAYER_LOGS) {
            addAnalyticsListener(EventLogger())
            addAnalyticsListener(ZapTrace.listener)
        }
    }
}

private val isEmulator = Build.HARDWARE in setOf("ranchu", "goldfish")

/** Registos do player (buffer de 2 em 2 s e EventLogger): no debug e no staging, para medir na TV. */
internal val PLAYER_LOGS = BuildConfig.DEBUG || BuildConfig.BUILD_TYPE == "staging" || BuildConfig.LIST_PARTS

/**
 * Põe os descodificadores de software primeiro para vídeo e/ou áudio, conforme as definições
 * (o vídeo sempre no emulador: lá o H.264 "goldfish" bloqueia em 1080p).
 */
private fun decoderSelector(softwareVideo: Boolean, softwareAudio: Boolean) = MediaCodecSelector { mimeType, secure, tunneling ->
    val infos = MediaCodecUtil.getDecoderInfos(mimeType, secure, tunneling)
    val software = if (MimeTypes.isAudio(mimeType)) softwareAudio else softwareVideo
    if (software) infos.sortedBy { if (it.softwareOnly) 0 else 1 } else infos
}

/**
 * Sem passthrough, o áudio Dolby/DTS é sempre descodificado na box (só PCM sai para a TV).
 * O vídeo usa o [HdrVideoRenderer] (HDR → SDR quando a TV não aceita o HDR do canal).
 * O áudio tem também o FFmpeg: depois dos descodificadores da box (só entra quando ela não sabe descodificar
 * o áudio do canal: MP2, AC-3, E-AC-3, DTS…), ou primeiro com o áudio por software ([ffmpegFirst]).
 */
private class ItvRenderersFactory(
    context: Context,
    private val passthrough: Boolean,
    private val hdr: String,
    private val ffmpegFirst: Boolean,
    private val audioDelayMs: Int,
) : DefaultRenderersFactory(context) {
    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out)
        val ffmpeg = FfmpegAudioRenderer(eventHandler, eventListener, audioSink)
        if (ffmpegFirst) out.add(0, ffmpeg) else out.add(ffmpeg)
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        // Igual ao do DefaultRenderersFactory (a app não tem extensões de vídeo).
        val builder = MediaCodecVideoRenderer.Builder(context)
            .setCodecAdapterFactory(codecAdapterFactory)
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEnableDecoderFallback(enableDecoderFallback)
            .setEventHandler(eventHandler)
            .setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
        out.add(HdrVideoRenderer(builder, context.applicationContext, hdr))
        // FFmpeg depois do descodificador da box: abre por software o vídeo que ela não descodifica (MPEG-2, HEVC 10-bit, AV1…).
        out.add(FfmpegVideoRenderer(allowedVideoJoiningTimeMs, eventHandler, eventListener, MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY))
        if (audioDelayMs != 0) out.replaceAll { AvSyncVideoRenderer(it, audioDelayMs * 1_000L) }
    }

    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? =
        if (passthrough) {
            super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
        } else {
            // Capacidades "só PCM": obsoleto no Media3 1.11, mas a alternativa (AudioOutputProvider) não tem esta opção simples.
            @Suppress("DEPRECATION")
            DefaultAudioSink.Builder(context)
                .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
                .build()
        }
}

/**
 * Sincronia labial no ExoPlayer: o som manda no relógio, por isso mexe-se no vídeo. Para o som sair [offsetUs] mais
 * tarde, a imagem mostra-se esse tanto mais cedo (o vídeo vê o relógio adiantado); com − a imagem fica para trás.
 * O som não é tocado (nem reamostrado), e o relógio do player continua o mesmo.
 */
private class AvSyncVideoRenderer(renderer: Renderer, private val offsetUs: Long) : ForwardingRenderer(renderer) {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) = super.render(positionUs + offsetUs, elapsedRealtimeUs)
}

/**
 * Pede ao descodificador que converta o vídeo HDR para SDR quando é preciso (ver [HdrType.needsSdr]).
 * Só existe no Android 13+; os descodificadores que não o fazem ignoram o pedido e o vídeo segue em HDR.
 */
private class HdrVideoRenderer(builder: Builder, private val context: Context, private val hdr: String) : MediaCodecVideoRenderer(builder) {
    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxValues: CodecMaxValues,
        codecOperatingRate: Float,
        deviceNeedsNoPostProcessWorkaround: Boolean,
        tunnelingAudioSessionId: Int,
    ): MediaFormat {
        val mediaFormat = super.getMediaFormat(format, codecMimeType, codecMaxValues, codecOperatingRate, deviceNeedsNoPostProcessWorkaround, tunnelingAudioSessionId)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && HdrType.needsSdr(context, format, hdr)) {
            mediaFormat.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        return mediaFormat
    }
}

/**
 * Escolhe as faixas de [tracks] conforme [wish] (a língua preferida e, na TV, o surround; ver [TrackPick]).
 * Devolve os tipos (C.TRACK_TYPE_AUDIO/TEXT) que já se puderam decidir: um tipo sem faixas ainda fica por decidir.
 */
internal fun Player.chooseTracks(tracks: Tracks, wish: TrackWish): Set<Int> {
    val decided = HashSet<Int>()
    val textOff = C.TRACK_TYPE_TEXT in trackSelectionParameters.disabledTrackTypes
    for (type in listOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT)) {
        if (if (type == C.TRACK_TYPE_AUDIO) !wish.audio else !wish.text) continue
        val groups = tracks.groups.filter { it.type == type }
        if (groups.isEmpty()) continue
        decided += type
        val all = groups.flatMap { g -> (0 until g.length).map { g to it } }
        val infos = all.map { (g, i) -> g.getTrackFormat(i).trackInfo(g.isTrackSupported(i), g.isTrackSelected(i) && !(type == C.TRACK_TYPE_TEXT && textOff)) }
        // O que se escolheu à mão neste canal noutra vez ganha às línguas; se a faixa hoje não existe, valem elas.
        val memo = if (type == C.TRACK_TYPE_AUDIO) wish.audioMemo else wish.textMemo
        if (type == C.TRACK_TYPE_TEXT && memo == TrackMemory.OFF) {
            if (!textOff) trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build()
            continue
        }
        val remembered = TrackMemory.find(infos, memo)
        val index = when {
            remembered != null -> remembered.takeIf { !infos[it].selected }
            type == C.TRACK_TYPE_AUDIO -> TrackPick.audio(infos, wish.audioLanguage, wish.surround)
            else -> TrackPick.text(infos, wish.textLanguage)?.takeIf { !infos[it].selected }
        } ?: continue
        val (group, i) = all[index]
        trackSelectionParameters = trackSelectionParameters.buildUpon()
            .apply { if (type == C.TRACK_TYPE_TEXT) setTrackTypeDisabled(type, false) }
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
            .build()
    }
    return decided
}

/**
 * A faixa como a escolha automática e a memória do canal a veem ([TrackPick], [TrackMemory]): além da língua e dos
 * canais, o formato e o que distingue duas faixas iguais (a página do teletexto, a audiodescrição, as legendas para
 * surdos).
 */
internal fun Format.trackInfo(supported: Boolean, selected: Boolean): TrackInfo {
    val codec = when (sampleMimeType) {
        MimeTypes.AUDIO_AAC, "audio/mp4a-latm" -> "aac"
        MimeTypes.AUDIO_AC3 -> "ac3"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "eac3"
        MimeTypes.AUDIO_MPEG_L2 -> "mp2"
        MimeTypes.AUDIO_MPEG -> "mp3"
        MimeTypes.APPLICATION_DVBSUBS -> "dvb"
        GoatCoreMediaPlayer.TELETEXT_MIME -> "teletext"
        MimeTypes.APPLICATION_CEA608, MimeTypes.APPLICATION_CEA708 -> "cc"
        MimeTypes.TEXT_VTT -> "webvtt"
        else -> null
    }
    // A página do teletexto vem na chave da faixa (ver GoatCorePlayer.teletextKey).
    val page = if (codec == "teletext") id?.removePrefix("goatcore:")?.toIntOrNull()?.let { (it and 0xFFF).toString(16) } else null
    // Os mesmos nomes que o AudioRole.detail dá (a audiodescrição, para quem ouve mal, só efeitos, o original).
    val role = when {
        roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0 -> AudioRole.detail(AudioRole.DESCRIPTION)
        roleFlags and (C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND or C.ROLE_FLAG_ENHANCED_DIALOG_INTELLIGIBILITY) != 0 -> AudioRole.detail(AudioRole.HEARING_IMPAIRED)
        roleFlags and C.ROLE_FLAG_SUPPLEMENTARY != 0 -> AudioRole.detail(AudioRole.CLEAN_EFFECTS)
        roleFlags and C.ROLE_FLAG_MAIN != 0 -> AudioRole.detail(AudioRole.ORIGINAL)
        else -> null
    }
    return TrackInfo(
        language, label, channelCount, supported, selected,
        forced = selectionFlags and C.SELECTION_FLAG_FORCED != 0,
        codec = codec,
        detail = listOfNotNull(page, role).joinToString(" ").ifEmpty { null },
    )
}

/**
 * Carrega a stream no player, seja o GoatCore ou o ExoPlayer (o equivalente ao `setMediaSource`).
 * [transfer]: quem conta os bytes que chegam (a página Ligação); só no ExoPlayer.
 * [timeshift]: abrir pelo anel do "pausar o direto" (só no ExoPlayer); [reconnectMs] é de quanto em quanto
 * tempo o gravador dele volta a ligar se a ligação cair. [gate]: as ligações desta tentativa (ver [StreamGate.next]).
 * [startMs]: onde começar dentro da stream (o catch-up do Stalker abre a gravação do programa e salta para o ponto).
 */
internal fun Player.loadStream(
    candidate: StreamCandidate,
    channel: Channel?,
    nearLive: Boolean,
    userAgent: String,
    transfer: TransferListener? = null,
    timeshift: Timeshift? = null,
    reconnectMs: Long = 0L,
    gate: StreamGate? = null,
    startMs: Long = 0L,
    adaptive: Boolean = false,
) {
    when (this) {
        is GoatCoreMediaPlayer -> {
            connection = gate?.probe
            // O buffer automático no direto: o nível aprendido é do fornecedor deste endereço (não do anel).
            adaptiveUrl = candidate.url.takeIf { adaptive }
            adaptiveDips = !candidate.isHls
            if (candidate.isLocal) return setStream(candidate.url, FileDataSource.Factory(), hls = false, startMs = startMs) { progressive(candidate, FileDataSource.Factory()) }
            val scheme = candidate.url.substringBefore("://", "").lowercase()
            // As listas das operadoras (multicast): o TS vem em pacotes UDP ou RTP.
            val udp = udp
            if (udp != null && UdpTsDataSource.handles(scheme)) return setStream(candidate.url, udp, hls = false) { progressive(candidate, udp) }
            // RTSP e RTMP, sem o anel da pausa. O RTSP com um formato que o núcleo não põe em TS vai pelo leitor do Media3.
            if (LiveSocketDataSource.handles(candidate.url)) {
                val agent = channel?.userAgent ?: userAgent
                val live = LiveSocketDataSource.Factory(agent)
                return setStream(candidate.url, live, hls = false) {
                    if (scheme.startsWith("rtsp")) RtspMediaSource.Factory().setForceUseRtpTcp(true).setUserAgent(agent).createMediaSource(MediaItem.fromUri(candidate.url)) else progressive(candidate, live)
                }
            }
            if (scheme != "http" && scheme != "https") {
                setStream(candidate.url, FileDataSource.Factory(), hls = false)
                return unsupported("$scheme:// stream")
            }
            val direct = httpFactory(channel, userAgent, transfer)
            // Para o caminho geral: uma playlist abre várias ligações ao mesmo tempo, um ficheiro só uma.
            fun http() = gate?.factory(direct, exclusive = !candidate.isHls) ?: direct
            // Widevine/PlayReady: o DRM do sistema, sem o anel da pausa (gravava-se cifrado).
            channel?.drm?.takeIf { systemDrm(it) }?.let { drm ->
                return setStream(candidate.url, direct, candidate.isHls, startMs, generalOnly = true) { drmMediaSource(candidate, nearLive, http(), direct, drm) }
            }
            // A pausa do direto: a ligação é do gravador e o motor lê o anel (ver Timeshift).
            if (timeshift?.openRing(this, candidate, direct, gate ?: StreamGate(), tsExtractors(), reconnectMs) { mediaSourceFor(candidate, nearLive, http()) } == true) return
            // O resto por uma ligação de cada vez.
            setStream(candidate.url, gate?.factory(direct, exclusive = true) ?: direct, candidate.isHls, startMs) { mediaSourceFor(candidate, nearLive, http()) }
        }
        // Só no debug, para comparar (ver DebugEngine).
        is ExoPlayer -> {
            if (candidate.url.startsWith("rtsp", ignoreCase = true)) {
                return setMediaSource(RtspMediaSource.Factory().setForceUseRtpTcp(true).setUserAgent(channel?.userAgent ?: userAgent).createMediaSource(MediaItem.fromUri(candidate.url)))
            }
            if (LiveSocketDataSource.handles(candidate.url)) return setMediaSource(progressive(candidate, LiveSocketDataSource.Factory(channel?.userAgent ?: userAgent)))
            // Uma gravação no disco (ver Recordings): lê-se o ficheiro, sem ligação ao fornecedor.
            if (candidate.isLocal) {
                val source = progressive(candidate, FileDataSource.Factory())
                if (startMs > 0) setMediaSource(source, startMs) else setMediaSource(source)
                return
            }
            val direct = httpFactory(channel, userAgent, transfer)
            // Uma ligação de cada vez: a desta tentativa só abre depois de fechar a anterior (ver StreamGate).
            val http = gate?.factory(direct, exclusive = !candidate.isHls) ?: direct
            // Widevine/PlayReady: o DRM do sistema, sem o anel da pausa (gravava-se cifrado).
            channel?.drm?.takeIf { systemDrm(it) }?.let { drm ->
                val source = drmMediaSource(candidate, nearLive, http, direct, drm)
                if (startMs > 0) setMediaSource(source, startMs) else setMediaSource(source)
                return
            }
            val source = timeshift?.open(candidate, direct, gate ?: StreamGate(), tsExtractors(), reconnectMs) ?: mediaSourceFor(candidate, nearLive, http)
            if (startMs > 0) setMediaSource(source, startMs) else setMediaSource(source)
        }
    }
}

/** Erros de descodificação: o canal abre, mas este player não sabe descodificar o que lá vem. */
private val DECODER_ERRORS = setOf(
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
)

/** Erro de descodificação (o mesmo conjunto na TV, no telemóvel e no segundo canal). */
internal fun isDecoderError(code: Int): Boolean = code in DECODER_ERRORS

/** A proporção da imagem (com os píxeis não quadrados), ou null enquanto não se sabe o tamanho. */
internal fun VideoSize.aspectOrNull(): Float? = if (width > 0 && height > 0) width * pixelWidthHeightRatio / height else null

/** Como a imagem enche o ecrã ([AspectRatioFrameLayout]), conforme a definição Proporção ([Prefs.aspect]). */
internal fun resizeModeFor(aspect: String): Int = when (aspect) {
    Prefs.Aspect.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    Prefs.Aspect.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
}

/** Tamanho da última imagem guardada ao mudar de canal (fica no ecrã até o canal novo mostrar a sua). */
internal const val FREEZE_WIDTH = 1280
internal const val FREEZE_HEIGHT = 720

/** O formato do vídeo a tocar (o ExoPlayer e o GoatCore dão-no). */
internal fun Player.videoFormat(): Format? = (this as? ExoPlayer)?.videoFormat ?: (this as? GoatCoreMediaPlayer)?.videoFormat

/** A ligação HTTP ao servidor do canal (com os cabeçalhos que a lista pede para ele: o cookie, o Origin…). */
private fun httpFactory(channel: Channel?, userAgent: String, transfer: TransferListener?): DefaultHttpDataSource.Factory =
    providerHttp(channel?.userAgent ?: userAgent, channel?.referrer, transfer, channel?.headers)

/** A ligação HTTP a um servidor IPTV com [userAgent], [referrer] e os [headers] a mais (também a das gravações sem player). */
internal fun providerHttp(userAgent: String, referrer: String?, transfer: TransferListener? = null, headers: Map<String, String>? = null): DefaultHttpDataSource.Factory {
    // Muitos servidores redirecionam de http para https ou para outro host.
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(SafeInput.stripControl(userAgent))
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)
        .setTransferListener(transfer)
    val extra = LinkedHashMap<String, String>()
    headers?.forEach { (k, v) -> SafeInput.stripControl(v).takeIf { it.isNotEmpty() && k.isNotBlank() }?.let { extra[SafeInput.stripControl(k)] = it } }
    referrer?.let(SafeInput::stripControl)?.takeIf { it.isNotEmpty() }?.let { extra["Referer"] = it }
    if (extra.isNotEmpty()) http.setDefaultRequestProperties(extra)
    return http
}

/** Extratores para streams progressivas (.ts e o resto). */
private fun tsExtractors(): ExtractorsFactory = AnyFormatExtractors(PsAudioStartExtractors(DefaultExtractorsFactory().setTsExtractorFlags(
    DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
        DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS or
        // O DTS dentro de um TS (0x82): o GoatCore só cá vem com ele quando o nosso leitor o viu.
        DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS,
)))

/**
 * Um canal com Widevine ou PlayReady ([drm], da lista): o DASH (ou o HLS) do ExoPlayer com o DRM do sistema
 * (MediaDrm), a licença pedida ao servidor da lista com os cabeçalhos dela, pela ligação [license].
 */
private fun drmMediaSource(candidate: StreamCandidate, nearLive: Boolean, http: DataSource.Factory, license: DataSource.Factory, drm: StreamDrm): MediaSource {
    val uuid = if (drm.system == StreamDrm.PLAYREADY) C.PLAYREADY_UUID else C.WIDEVINE_UUID
    val config = MediaItem.DrmConfiguration.Builder(uuid)
        .apply { drm.licenseUrl?.let { setLicenseUri(it) } }
        .setLicenseRequestHeaders(drm.licenseHeaders.orEmpty())
        .setMultiSession(true)
        .build()
    val dash = candidate.format == StreamFormat.DASH || candidate.url.substringBefore('?').endsWith(".mpd", ignoreCase = true)
    val item = MediaItem.Builder()
        .setUri(candidate.url)
        .setMimeType(if (dash) MimeTypes.APPLICATION_MPD else MimeTypes.APPLICATION_M3U8)
        .setDrmConfiguration(config)
        .apply {
            if (nearLive) setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(NEAR_LIVE_OFFSET_MS).build())
        }
        .build()
    val sessions = DefaultDrmSessionManagerProvider().apply { setDrmHttpDataSourceFactory(license) }
    return if (dash) {
        DashMediaSource.Factory(http).setDrmSessionManagerProvider(sessions).createMediaSource(item)
    } else {
        HlsMediaSource.Factory(http).setDrmSessionManagerProvider(sessions).createMediaSource(item)
    }
}

/** O Widevine e o PlayReady: quem os decifra é o sistema (o MediaDrm); o ClearKey decifra-o o núcleo partilhado. */
internal fun systemDrm(drm: StreamDrm?): Boolean = drm?.system == StreamDrm.WIDEVINE || drm?.system == StreamDrm.PLAYREADY

/** Um stream seguido (um ficheiro, ou uma ligação que não é HTTP) lido pelos extratores do Media3. */
private fun progressive(candidate: StreamCandidate, source: DataSource.Factory): MediaSource =
    ProgressiveMediaSource.Factory(source, tsExtractors()).createMediaSource(MediaItem.fromUri(candidate.url))

/** [nearLive]: nas streams HLS, tocar o mais perto possível do direto. */
private fun mediaSourceFor(candidate: StreamCandidate, nearLive: Boolean, http: DataSource.Factory): MediaSource {
    val item = MediaItem.Builder()
        .setUri(candidate.url)
        .apply {
            if (nearLive) {
                setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(NEAR_LIVE_OFFSET_MS).build())
            }
        }
        .build()
    return if (candidate.format == StreamFormat.DASH || candidate.url.substringBefore('?').endsWith(".mpd", ignoreCase = true)) {
        DashMediaSource.Factory(http).createMediaSource(item)
    } else if (candidate.isHls) {
        // O DTS em TS, e as legendas fechadas que a lista não anuncia.
        HlsMediaSource.Factory(http).setExtractorFactory(DefaultHlsExtractorFactory(DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS, true))
            .createMediaSource(item)
    } else {
        // Recusas "ocupado" do fornecedor: tentativas rápidas (ver OpenRetry); o resto como no Media3.
        ProgressiveMediaSource.Factory(http, tsExtractors()).setLoadErrorHandlingPolicy(OpenRetry.Policy()).createMediaSource(item)
    }
}
