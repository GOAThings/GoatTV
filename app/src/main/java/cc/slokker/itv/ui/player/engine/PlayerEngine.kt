@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.engine

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.StreamCandidate
import cc.slokker.itv.media.PictureLook
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.player.GoatCoreMediaPlayer
import cc.slokker.itv.ui.player.NetMonitor
import cc.slokker.itv.ui.player.Timeshift

/** O [StreamEngine] do GoatCore, visto como um player do Media3: passa os eventos dele ao [playback]. */
internal class PlayerEngine(
    override val player: Player,
    private val playback: ChannelPlayback,
    private val timeshift: Timeshift?,
    private val net: NetMonitor?,
) : StreamEngine {
    private val gate = playback.gate

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) = playback.onState(this@PlayerEngine, playbackState)
        override fun onIsPlayingChanged(isPlaying: Boolean) = playback.onPlayingChanged(this@PlayerEngine, isPlaying)
        override fun onRenderedFirstFrame() = playback.onFirstFrame(this@PlayerEngine)
        override fun onPlayerError(error: PlaybackException) = playback.onError(this@PlayerEngine, error)
        override fun onTracksChanged(tracks: Tracks) {
            playback.onTracksChanged(this@PlayerEngine)
        }
    }

    init {
        player.addListener(listener)
        // Só o canal principal tem a pausa do direto: é também o que tem o menu da qualidade dos HLS.
        (player as? GoatCoreMediaPlayer)?.primary = timeshift != null
        // O buffer automático só aprende e acelera a ver o direto (não em pausa nem atrás dele no anel).
        (player as? GoatCoreMediaPlayer)?.atLive = { timeshift?.atLive ?: true }
    }


    override val supportsRing: Boolean get() = player is GoatCoreMediaPlayer
    override val idle: Boolean get() = player.playbackState == Player.STATE_IDLE
    override val positionMs: Long get() = player.currentPosition

    override fun open(candidate: StreamCandidate, channel: Channel, options: OpenOptions) {
        // Uma geração nova: as ligações da tentativa anterior que ainda tentem abrir são recusadas.
        gate.next()
        player.loadStream(
            candidate, channel,
            nearLive = options.nearLive,
            userAgent = options.userAgent,
            transfer = net,
            timeshift = timeshift.takeIf { options.ring },
            reconnectMs = options.reconnectMs,
            gate = gate,
            startMs = options.startMs,
            adaptive = options.adaptiveBuffer,
            bufferLevel = options.bufferLevel,
        )
        player.prepare()
        player.play()
    }

    override fun restartAtLive() {
        player.seekToDefaultPosition()
        player.prepare()
    }

    override fun stop() = player.stop()

    override fun release() {
        player.removeListener(listener)
        player.release()
    }

    override fun chooseTracks(wish: TrackWish): Set<Int> = player.chooseTracks(player.currentTracks, wish)

    override fun ringContinues(): Boolean = timeshift?.handleEnded(player) == true

    override fun tick(programmeStart: (Long) -> Long?) {
        timeshift?.update(player, programmeStart)
    }

    override fun sampleNet() {
        net?.sample(player, timeshift?.recordedMs)
    }

    override val watchesFreeze: Boolean get() = player is GoatCoreMediaPlayer

    override fun freezeSample(): FreezeSample? = (player as? GoatCoreMediaPlayer)?.freezeSample()
}

/**
 * O [ChannelPlayback] de um ecrã, com o player criado conforme as definições (recriado quando muda uma das do
 * [PlayerBuild]). [enabled] false: sem player (segundo canal
 * fechado). O canal abre-se com [ChannelPlayback.tune], num efeito com o [ChannelPlayback.player] nas chaves.
 */
@Composable
internal fun rememberChannelPlayback(
    policy: PlaybackPolicy,
    host: PlaybackHost,
    prefs: Prefs,
    enabled: Boolean = true,
    net: NetMonitor? = null,
    captureFreeze: suspend () -> ImageBitmap? = { null },
): ChannelPlayback {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestCapture by rememberUpdatedState(captureFreeze)
    val playback = remember {
        ChannelPlayback(
            policy, scope, host,
            timeshift = if (policy.timeshift) Timeshift(context) else null,
            net = net.takeIf { policy.diagnostics },
            // A lista principal partilha o portão com as gravações; o segundo canal (outra conta) tem o seu.
            gate = if (policy.timeshift) StreamGate.MAIN else StreamGate(),
        ).also { it.freezeCapture = { latestCapture() } }
    }
    // Os ajustes da imagem: só na imagem principal, e só o "há ou não há" obriga a outro player (os valores mudam com
    // o canal a dar).
    val look = if (policy.picture) PictureLook.of(prefs) else PictureLook()
    val build = PlayerBuild.of(
        prefs, policy.passthrough, picture = PICTURE_REOPENS && !look.neutral, upscale = if (policy.picture) prefs.upscale else Prefs.Upscale.OFF,
        autoCrop = policy.picture && prefs.autoCrop,
    )
    // Criado (e ligado ao controlador) já aqui, para o ecrã ter o player na mesma composição.
    val engine = remember(build, enabled) {
        if (!enabled) return@remember null
        PlayerEngine(buildPlayer(context, build.applyTo(prefs), look), playback, playback.timeshift, net.takeIf { policy.diagnostics })
            .also(playback::attach)
    }
    SideEffect { (engine?.player as? GoatCoreMediaPlayer)?.picture = look }
    DisposableEffect(engine) { onDispose { engine?.let(playback::detach) } }
    DisposableEffect(playback) { onDispose { playback.release() } }
    return playback
}

/** Só no debug, para testes. */
internal object DebugEngine {
    /** `adb shell setprop debug.goattv.capture 1`: o GoatCore guarda o início de cada canal em cache/goatcore.ts. */
    val capture: Boolean by lazy {
        cc.slokker.itv.BuildConfig.DEBUG && runCatching {
            Runtime.getRuntime().exec(arrayOf("getprop", "debug.goattv.capture")).inputStream.bufferedReader().readText().trim() == "1"
        }.getOrDefault(false)
    }
}

/**
 * A proporção da imagem do canal [channelKey] da lista [playlistId]: a escolhida à mão nele (ver ChannelMemory) ou,
 * sem nenhuma, a das definições ([global]).
 */
@Composable
internal fun rememberChannelAspect(vm: AppViewModel, playlistId: String, channelKey: String, global: String): String {
    val store = vm.channelMemory
    val changes by store.changes.collectAsStateWithLifecycle()
    return remember(changes, playlistId, channelKey, global) { store.aspect(playlistId, channelKey, global) }
}
