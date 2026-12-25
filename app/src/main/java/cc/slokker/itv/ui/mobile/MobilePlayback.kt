package cc.slokker.itv.ui.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.player.GoatCoreMediaPlayer
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.player.Timeshift
import cc.slokker.itv.ui.player.VideoView
import cc.slokker.itv.ui.player.engine.AppPlaybackHost
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.player.engine.FREEZE_HEIGHT
import cc.slokker.itv.ui.player.engine.FREEZE_WIDTH
import cc.slokker.itv.ui.player.engine.PlaybackFailure
import cc.slokker.itv.ui.player.engine.PlaybackPolicy
import cc.slokker.itv.ui.player.engine.PlaybackRequest
import cc.slokker.itv.ui.player.engine.aspectOrNull
import cc.slokker.itv.ui.player.engine.rememberChannelAspect
import cc.slokker.itv.ui.player.engine.rememberChannelPlayback
import cc.slokker.itv.ui.player.engine.resizeModeFor
import cc.slokker.itv.ui.player.PlayerMediaSession
import cc.slokker.itv.playback.IdleWatch
import cc.slokker.itv.ui.player.SessionControls
import cc.slokker.itv.ui.player.SessionInfo
import cc.slokker.itv.ui.player.rememberIsRadio
import cc.slokker.itv.ui.common.LocalChannelLogos
import cc.slokker.itv.ui.tablet.LocalTablet
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.data.at
import cc.slokker.itv.playback.NowShown
import cc.slokker.itv.ui.tablet.LocalDesktop

/** O que a interface do telemóvel precisa de saber do leitor: o [ChannelPlayback] (o mesmo da TV) e a imagem. */
@Stable
internal class MobilePlayback(val core: ChannelPlayback, viewState: MutableState<VideoView?>, shown: NowShown<Channel>) {
    var view by viewState
    val player: Player get() = checkNotNull(core.player)
    val timeshift: Timeshift get() = checkNotNull(core.timeshift)
    val ready: Boolean get() = core.ready
    val failure: PlaybackFailure? get() = core.failure
    val playing: Boolean get() = core.playing
    val buffering: Boolean get() = core.buffering

    /** Última imagem do canal anterior, até o novo mostrar o primeiro frame (sem ecrã preto). */
    val freeze get() = core.freeze

    /** Catch-up: instante real do início do vídeo pedido ao servidor (0 em direto). */
    val archiveStart: Long get() = core.archiveStartMs

    /** A tentativa de voltar a ligar (0 = não caiu) e quando é a próxima (elapsedRealtime; 0 = a tentar agora). */
    val reconnects: Int get() = core.reconnects
    val nextTryAt: Long get() = core.nextTryAt
    val retryDelayMs: Long get() = core.retryDelayMs

    /** A velocidade no catch-up e atrás do direto (ver PlaybackSpeed); a 1× em direto. */
    var speed by mutableFloatStateOf(1f)

    /** O canal é só de som (uma rádio, ver RadioView): continua com a app em segundo plano e o ecrã bloqueado. */
    var radio by mutableStateOf(false)
        internal set

    /**
     * "Ouvir em segundo plano" (Prefs.backgroundAudio, ou o escolhido no leitor só nesta sessão): com a app em segundo
     * plano ou o ecrã bloqueado, um canal com imagem continua só com o som (só no GoatCore, que larga a imagem sem
     * largar a ligação).
     */
    var backgroundAudio by mutableStateOf(false)
        internal set

    /** O que se diz que está a dar, em todo o lado: de uma gravação é o canal e o título dela, e não o canal que ficou por baixo. */
    var shown by mutableStateOf(shown)
        internal set

    /** O programa a dar (o do guia, o que já deu ou o da gravação). */
    val programme: String? get() = shown.title

    /** O canal de que se abre o guia: esse, se estiver na lista; senão o que ficou por baixo ([live]). */
    fun guided(live: Channel): Channel = shown.channel.takeIf { it.listed } ?: live
}

/**
 * O leitor do telemóvel: o mesmo [ChannelPlayback] da TV (ts ⇄ m3u8, erro explicado e 3 tentativas, voltar a
 * ligar, catch-up que continua onde ia), sem o comando nem os painéis.
 */
@Composable
internal fun rememberMobilePlayback(vm: AppViewModel, channel: Channel, data: PlaylistContent, prefs: Prefs, streamFormat: String?, active: Boolean): MobilePlayback {
    val latestPrefs by rememberUpdatedState(prefs)
    val latestData by rememberUpdatedState(data)
    val latestActive by rememberUpdatedState(active)
    val host = remember { AppPlaybackHost(vm, { latestPrefs }, { latestData }) }
    val viewState = remember { mutableStateOf<VideoView?>(null) }
    // Uma gravação usa a ligação deste canal: o player lê o anel dela (ver o efeito mais abaixo).
    val recordingRing by vm.recordingRing.collectAsStateWithLifecycle()
    val ringRecording = recordingRing?.let { it.playlistId == data.playlist.id && it.channelKey == channel.key } == true
    // Um computador tem o surround por defeito, como a TV.
    val policy = if (LocalDesktop.current != null) PlaybackPolicy.TV else PlaybackPolicy.PHONE
    val core = rememberChannelPlayback(policy, host, prefs, net = vm.net) {
        if (latestPrefs.freezeFrame) viewState.value?.capture(FREEZE_WIDTH, FREEZE_HEIGHT)?.asImageBitmap() else null
    }
    val playback = remember(core) { MobilePlayback(core, viewState, NowShown.of(channel, null, null, null)) }
    // "Informação do stream" (nas opções do player) lê daqui as religações e a fonte que está a dar.
    DisposableEffect(core) {
        vm.mainPlayback = core
        onDispose { if (vm.mainPlayback === core) vm.mainPlayback = null }
    }
    val player = playback.player

    val catchup by vm.catchup.collectAsStateWithLifecycle()
    LaunchedEffect(channel.key, data.playlist, player, catchup, active) {
        // Nas Definições o canal fecha-se (e liberta a ligação); ao sair, volta a dar.
        vm.onPlayerVisible(active)
        if (!active) {
            core.stop()
            core.freeze = null
            return@LaunchedEffect
        }
        core.tune(PlaybackRequest.of(data, channel, catchup, streamFormat, vm.stalkerLinks, latestPrefs.catchupOffsetMin))
    }

    // A velocidade volta a 1× noutro canal, noutro catch-up e ao chegar ao direto (como na TV).
    LaunchedEffect(channel.key, catchup) { playback.speed = 1f }
    if (catchup == null && playback.timeshift.atLive && playback.speed != 1f) playback.speed = 1f
    LaunchedEffect(player, playback.speed) { player.setPlaybackSpeed(playback.speed) }

    // A proporção deste canal: a escolhida à mão nele ou, sem nenhuma, a das definições.
    val aspect = rememberChannelAspect(vm, data.playlist.id, channel.key, prefs.aspect)
    LaunchedEffect(playback.view, aspect) {
        playback.view?.setResizeMode(resizeModeFor(aspect))
    }
    // As barras pretas só se cortam no modo Ajustar (ver GoatCoreMediaPlayer.fitMode).
    LaunchedEffect(aspect, player) { (player as? GoatCoreMediaPlayer)?.fitMode = aspect == Prefs.Aspect.FIT }

    LaunchedEffect(playback.view, prefs.subtitleSize, prefs.subtitleStyle, prefs.subtitlePosition) {
        playback.view?.setSubtitleLook(prefs.subtitleSize, prefs.subtitleStyle, prefs.subtitlePosition)
    }

    LaunchedEffect(player, playback.view) {
        val view = playback.view ?: return@LaunchedEffect
        view.attach(player)
        player.videoSize.aspectOrNull()?.let { view.setAspectRatio(it) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            // Legendas do ExoPlayer: como na TV, desenha-as a SubtitleView por cima do vídeo.
            override fun onCues(cueGroup: CueGroup) {
                playback.view?.showCues(cueGroup.cues)
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                size.aspectOrNull()?.let { playback.view?.setAspectRatio(it) }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // Em segundo plano pára o stream e liberta a ligação Xtream. Ao recriar o player, o canal volta a abrir só pelo
    // efeito acima (uma vez).
    // Uma gravação passou a usar a ligação deste canal e o player abriu-o sem o anel: recomeça pelo anel dela.
    LaunchedEffect(ringRecording, player, catchup, active) {
        if (!ringRecording || catchup != null || !active) return@LaunchedEffect
        val url = vm.recordingRingUrl(channel) ?: return@LaunchedEffect
        if (core.timeshift?.feed?.url != url && core.request?.live == true) core.retry()
    }

    val now = rememberNow()
    val epg = rememberEpg(channel, vm::cachedEpg, vm::epgFor)
    playback.shown = NowShown.of(channel, epg.at(now)?.title, catchup?.channel, catchup?.title)
    val shown = playback.shown.channel
    // Um canal só de som (uma rádio): o ecrã da rádio, e o som continua em segundo plano (com a notificação de media).
    playback.radio = rememberIsRadio(player, shown, data.categoryName(shown.categoryId))
    // Ouvir em segundo plano: qualquer canal continua só com o som, como a rádio; a imagem pára (ver GoatCoreMediaPlayer).
    val sessionAudio by vm.backgroundAudioSession.collectAsStateWithLifecycle()
    playback.backgroundAudio = (sessionAudio ?: prefs.backgroundAudio) && player is GoatCoreMediaPlayer
    LaunchedEffect(player, playback.backgroundAudio) { (player as? GoatCoreMediaPlayer)?.backgroundAudio = playback.backgroundAudio }
    val tablet = LocalTablet.current
    LaunchedEffect(player, tablet) { (player as? GoatCoreMediaPlayer)?.keepOnViewChange = tablet }
    // A sessão de media: os botões do auricular e do relógio, o Assistente, e na rádio a notificação (ver RadioService).
    // A pausa é a do ecrã (a do direto ou a do catch-up); sem pausa do direto, pára o stream e "continuar" volta ao direto.
    // Com a app em segundo plano, a pausa não serve (ninguém a vê e a ligação ficava aberta): pára o stream e liberta-a.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    PlayerMediaSession(
        player,
        SessionInfo(shown.key, shown.name, playback.programme, LocalChannelLogos.current[shown.key] ?: shown.logo, playback.radio),
        object : SessionControls {
            override val canPause: Boolean
                get() = (catchup != null || playback.timeshift.available) && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)

            override fun play() = if (catchup == null) playback.timeshift.resume(player) else player.play()

            override fun pause() = player.pause()

            override fun stop() = core.stop()

            override fun resume() = core.onStart()

            override fun next() = vm.zap(1)

            override fun previous() = vm.zap(-1)

            override fun onCommand() = vm.idleWatchAgain()
        },
        keepInBackground = (playback.radio || playback.backgroundAudio) && active && playback.failure == null,
        // Ninguém a ver (definição idle_stop): larga a ligação já, mesmo com o ecrã bloqueado (e a rádio sai da notificação).
        registerIdleStop = { stopSession -> vm.onIdleStop = stopSession?.let { stop -> { core.stop(); stop() } } },
    )
    val latestRadio by rememberUpdatedState(playback.radio && active)
    val latestBackground by rememberUpdatedState(playback.backgroundAudio && active)
    val main = androidx.compose.ui.platform.LocalContext.current as? cc.slokker.itv.MainActivity

    LifecycleStartEffect(core) {
        if (latestActive && vm.idlePhase.value != IdleWatch.STOPPED) {
            core.onStart()
            vm.onPlayerVisible(true)
        }
        onStopOrDispose {
            // A rádio continua com a app em segundo plano ou o ecrã bloqueado (a notificação de media fica). Com "Ouvir em
            // segundo plano", qualquer canal, só com o som; mas fechar a janela pequena pára (a janela pequena ganha).
            val keep = latestRadio || (latestBackground && main?.pipClosing != true)
            if (keep && lifecycle.currentState != androidx.lifecycle.Lifecycle.State.DESTROYED) {
                vm.flushLastChannel()
                return@onStopOrDispose
            }
            vm.onPlayerVisible(false)
            core.stop()
            vm.flushLastChannel()
        }
    }
    return playback
}
