@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.engine

import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import cc.slokker.itv.ui.player.goatcore.AudioOutputs
import cc.slokker.itv.ui.player.goatcore.LiveSocketDataSource
import cc.slokker.itv.ui.player.goatcore.AnyFormatExtractors
import cc.slokker.itv.ui.player.goatcore.PsAudioStartExtractors
import cc.slokker.itv.ui.player.goatcore.UdpTsDataSource
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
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
import cc.slokker.itv.playback.AdaptiveBuffer
import cc.slokker.itv.ui.player.GoatCoreMediaPlayer
import cc.slokker.itv.ui.player.HdrType
import cc.slokker.itv.ui.player.Timeshift


// O motor dos players (TV, telemóvel e segundo canal): criar o GoatCore e abrir uma stream.

private const val NEAR_LIVE_OFFSET_MS = 4_000L

/** O player com as definições [prefs]: sempre o GoatCore. */
internal fun buildPlayer(context: Context, prefs: Prefs, picture: PictureLook = PictureLook()): Player {
    val app = context.applicationContext
    val capture = if (DebugEngine.capture) java.io.File(context.cacheDir, "goatcore.ts") else null
    return GoatCoreMediaPlayer(
        app, softwareVideo = isEmulator || prefs.decoder == Prefs.Decoder.SOFTWARE, softwareAudio = prefs.audioDecoder == Prefs.Decoder.SOFTWARE, capture = capture,
        passthrough = prefs.audioPassthrough, needsSdr = { f -> HdrType.needsSdr(app, f, prefs.hdr) }, udp = UdpTsDataSource.Factory(app), audioLevel = prefs.audioLevel,
        deinterlace = prefs.deinterlace, audioDelayMs = prefs.audioDelayMs, audioDelayAuto = prefs.audioDelayAuto, audioVoices = prefs.audioVoices == Prefs.AudioVoices.ON,
        stereoOutput = { AudioOutputs.stereoOnly(app) }, upscale = prefs.upscale, autoCrop = prefs.autoCrop,
    ).apply {
        this.picture = picture
        playWhenReady = true
    }
}

/** No emulador o vídeo é sempre por software: lá o H.264 "goldfish" bloqueia em 1080p. */
private val isEmulator = Build.HARDWARE in setOf("ranchu", "goldfish")

/** Registos do player (o buffer de 2 em 2 s, as etapas da mudança de canal): no debug e no staging, para medir na TV. */
internal val PLAYER_LOGS = BuildConfig.DEBUG || BuildConfig.BUILD_TYPE == "staging" || BuildConfig.LIST_PARTS

/** Os primeiros ajustes da imagem abrem o canal outra vez: aqui o vídeo só passa pela GPU se for preciso. (No Windows passa sempre.) */
internal const val PICTURE_REOPENS = true

/**
 * Carrega a stream no player. [transfer]: quem conta os bytes que chegam (a página Ligação).
 * [timeshift]: abrir pelo anel do "pausar o direto"; [reconnectMs] é de quanto em quanto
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
    bufferLevel: Int = AdaptiveBuffer.NORMAL,
) {
    if (this !is GoatCoreMediaPlayer) return
    connection = gate?.probe
    // O buffer automático no direto: o nível aprendido é do fornecedor deste endereço (não do anel).
    adaptiveUrl = candidate.url.takeIf { adaptive }
    adaptiveDips = !candidate.isHls
    this.bufferLevel = bufferLevel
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

/** Como a imagem enche o ecrã ([AspectRatioFrameLayout]), conforme a definição Proporção ([Prefs.aspect]). */
internal fun resizeModeFor(aspect: String): Int = when (aspect) {
    Prefs.Aspect.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    Prefs.Aspect.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
}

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

/** O anel da pausa do direto como uma fonte do Media3. */
internal fun ringMedia(url: String, source: DataSource.Factory, extractors: ExtractorsFactory, errors: LoadErrorHandlingPolicy): MediaSource =
    ProgressiveMediaSource.Factory(source, extractors).setLoadErrorHandlingPolicy(errors).createMediaSource(MediaItem.fromUri(url))
