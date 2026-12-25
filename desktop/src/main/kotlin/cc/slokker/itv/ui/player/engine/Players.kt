@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.engine

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.ExtractorsFactory
import cc.slokker.itv.BuildConfig
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.SafeInput
import cc.slokker.itv.data.StreamCandidate
import cc.slokker.itv.data.StreamDrm
import cc.slokker.itv.desktop.player.GoatNative
import cc.slokker.itv.media.PictureLook
import cc.slokker.itv.playback.AdaptiveBuffer
import cc.slokker.itv.ui.player.GoatCoreMediaPlayer
import cc.slokker.itv.ui.player.HdrType
import cc.slokker.itv.ui.player.Timeshift
import cc.slokker.itv.ui.player.VideoView
import cc.slokker.itv.ui.player.goatcore.GeneralSource
import cc.slokker.itv.ui.player.goatcore.HttpStream
import cc.slokker.itv.ui.player.goatcore.LiveSocketDataSource
import cc.slokker.itv.ui.player.goatcore.UdpTsDataSource
import java.io.File

// O motor dos players no Windows: criar o GoatCore e abrir uma stream.

/** O player com as definições [prefs]. */
internal fun buildPlayer(context: Context, prefs: Prefs, picture: PictureLook = PictureLook()): Player {
    val app = context.applicationContext
    val capture = if (BuildConfig.DEBUG && System.getProperty("goat.capture") != null) File(app.cacheDir, "goatcore.ts") else null
    return GoatCoreMediaPlayer(
        app, softwareVideo = prefs.decoder == Prefs.Decoder.SOFTWARE, capture = capture, needsSdr = { f -> HdrType.needsSdr(app, f, prefs.hdr) },
        udp = UdpTsDataSource.Factory(app), audioLevel = prefs.audioLevel, deinterlace = prefs.deinterlace, audioDelayMs = prefs.audioDelayMs,
        audioDelayAuto = prefs.audioDelayAuto, audioVoices = prefs.audioVoices == Prefs.AudioVoices.ON, stereoOutput = { GoatNative.outputChannels() <= 2 },
        upscale = prefs.upscale, autoCrop = prefs.autoCrop,
    ).apply {
        this.picture = picture
        playWhenReady = true
    }
}

/** Registos do player (as etapas da mudança de canal): só nas versões de testes. */
internal val PLAYER_LOGS = BuildConfig.DEBUG

/** Os ajustes da imagem mudam com o canal a dar: aqui o vídeo passa sempre pela placa gráfica. */
internal const val PICTURE_REOPENS = false

/** Carrega a stream no player (ver o do Android, com as mesmas regras). */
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
    val player = this as? GoatCoreMediaPlayer ?: return
    player.connection = gate?.probe
    // O buffer automático no direto: o nível aprendido é do fornecedor deste endereço (não do anel).
    player.adaptiveUrl = candidate.url.takeIf { adaptive }
    player.adaptiveDips = !candidate.isHls
    player.bufferLevel = bufferLevel
    fun general(source: DataSource.Factory) = { GeneralSource(candidate.url, source) }
    if (candidate.isLocal) return FileDataSource.Factory().let { player.setStream(candidate.url, it, hls = false, startMs = startMs, general = general(it)) }
    val scheme = candidate.url.substringBefore("://", "").lowercase()
    // As listas das operadoras (multicast): o TS vem em pacotes UDP ou RTP.
    val udp = player.udp
    if (udp != null && UdpTsDataSource.handles(scheme)) return player.setStream(candidate.url, udp, hls = false, general = general(udp))
    val agent = channel?.userAgent ?: userAgent
    // RTSP e RTMP, sem o anel da pausa.
    if (LiveSocketDataSource.handles(candidate.url)) return player.setStream(candidate.url, LiveSocketDataSource.Factory(agent), hls = false)
    if (scheme != "http" && scheme != "https") {
        player.setStream(candidate.url, FileDataSource.Factory(), hls = false)
        return player.unsupported("$scheme:// stream")
    }
    // O Widevine e o PlayReady precisam do sistema do Android.
    if (systemDrm(channel?.drm)) {
        player.setStream(candidate.url, FileDataSource.Factory(), hls = false)
        return player.unsupported("DRM (${channel?.drm?.system}) is not available on Windows")
    }
    val direct = providerHttp(agent, channel?.referrer, transfer, channel?.headers)
    fun http() = gate?.factory(direct, exclusive = !candidate.isHls) ?: direct
    // A pausa do direto: a ligação é do gravador e o motor lê o anel (ver Timeshift).
    if (timeshift?.openRing(player, candidate, direct, gate ?: StreamGate(), ExtractorsFactory.EMPTY, reconnectMs) { GeneralSource(candidate.url, http()) } == true) return
    // O resto por uma ligação de cada vez.
    player.setStream(candidate.url, gate?.factory(direct, exclusive = true) ?: direct, candidate.isHls, startMs) { GeneralSource(candidate.url, http()) }
}

/** Como a imagem enche o sítio dela, conforme a definição Proporção ([Prefs.aspect]). */
internal fun resizeModeFor(aspect: String): Int = when (aspect) {
    Prefs.Aspect.ZOOM -> VideoView.ZOOM
    Prefs.Aspect.FILL -> VideoView.FILL
    else -> VideoView.FIT
}

/** A ligação HTTP a um servidor IPTV com [userAgent], [referrer] e os [headers] a mais (também a das gravações sem player). */
internal fun providerHttp(userAgent: String, referrer: String?, transfer: TransferListener? = null, headers: Map<String, String>? = null): HttpDataSource.Factory {
    val all = LinkedHashMap<String, String>()
    headers?.forEach { (k, v) -> SafeInput.stripControl(v).takeIf { it.isNotEmpty() && k.isNotBlank() }?.let { all[SafeInput.stripControl(k)] = it } }
    referrer?.let(SafeInput::stripControl)?.takeIf { it.isNotEmpty() }?.let { all["Referer"] = it }
    return HttpStream.Factory(SafeInput.stripControl(userAgent), transfer).setDefaultRequestProperties(all)
}

/** O Widevine e o PlayReady: só os decifra o sistema do Android; o ClearKey decifra-o o núcleo partilhado. */
internal fun systemDrm(drm: StreamDrm?): Boolean = drm?.system == StreamDrm.WIDEVINE || drm?.system == StreamDrm.PLAYREADY

/** O anel da pausa do direto, para o caminho geral. */
@Suppress("UNUSED_PARAMETER")
internal fun ringMedia(url: String, source: DataSource.Factory, extractors: ExtractorsFactory, errors: LoadErrorHandlingPolicy): MediaSource = GeneralSource(url, source)
