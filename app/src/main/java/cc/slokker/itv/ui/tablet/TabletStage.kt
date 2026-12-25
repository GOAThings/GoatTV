package cc.slokker.itv.ui.tablet

import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.tv.material3.Icon
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.playback.IdleWatch
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.Corners
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PlayerOption
import cc.slokker.itv.ui.mobile.PlayerSeek
import cc.slokker.itv.ui.mobile.rememberPlayerSeek
import cc.slokker.itv.ui.morph.BehindFailure
import cc.slokker.itv.ui.morph.CornerPull
import cc.slokker.itv.ui.morph.MakeRoom
import cc.slokker.itv.ui.morph.PlayerPull
import cc.slokker.itv.ui.morph.RoomFit
import cc.slokker.itv.ui.morph.RoomHome
import cc.slokker.itv.ui.morph.Spot
import cc.slokker.itv.ui.player.RadioView
import cc.slokker.itv.ui.player.VideoView
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.player.engine.aspectOrNull
import cc.slokker.itv.ui.player.extraStatus
import cc.slokker.itv.ui.player.rememberSecondPlayback
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.delay
import kotlin.math.abs

/** Onde está o vídeo: com a lista ao lado, no ecrã todo, no canto das outras páginas, ou na janela pequena do sistema. */
internal enum class StagePlace { Page, Full, Mini, Pip }

/** O leitor de um canal extra e a imagem dele. São três, sempre os mesmos ([engine]: PlaybackState.SecondView.engine). */
@Stable
internal class ExtraPlayer(val engine: Int) {
    var view by mutableStateOf<VideoView?>(null)
    var core by mutableStateOf<ChannelPlayback?>(null)
}

/** Os leitores dos canais extra: cada canal fica com o seu enquanto está aberto, e fechar um não faz os outros recomeçar. */
@Composable
internal fun rememberExtraPlayers(vm: AppViewModel, extras: List<PlaybackState.SecondView>, prefs: Prefs, streamFormat: String?): List<ExtraPlayer> {
    val players = (0 until PlaybackState.MAX_EXTRAS).map { engine ->
        val extra = remember { ExtraPlayer(engine) }
        val slot = extras.indexOfFirst { it.engine == engine }
        val core = rememberSecondPlayback(vm, slot, extras.getOrNull(slot), prefs, streamFormat) { extra.view?.setAspectRatio(it) }
        SideEffect { extra.core = core }
        val player = core?.player
        val view = extra.view
        LaunchedEffect(player, view) {
            if (player == null || view == null) return@LaunchedEffect
            view.attach(player)
            player.videoSize.aspectOrNull()?.let(view::setAspectRatio)
        }
        LaunchedEffect(view, prefs.subtitleSize, prefs.subtitleStyle, prefs.subtitlePosition) {
            view?.setSubtitleLook(prefs.subtitleSize, prefs.subtitleStyle, prefs.subtitlePosition)
        }
        // As legendas escolhidas neste canal desenham-se por cima da imagem dele, como no principal.
        DisposableEffect(player) {
            val listener = object : Player.Listener {
                override fun onCues(cueGroup: CueGroup) {
                    extra.view?.showCues(cueGroup.cues)
                }
            }
            player?.addListener(listener)
            onDispose { player?.removeListener(listener) }
        }
        extra
    }
    // Ninguém a ver (definição idle_stop): estes também largam a ligação, e voltam com o principal.
    val idle = vm.idlePhase.collectAsStateWithLifecycle().value == IdleWatch.STOPPED
    LaunchedEffect(idle) { players.forEach { if (idle) it.core?.stop() else it.core?.onStart() } }
    return players
}

/** O que os botões do vídeo mudam fora dele (ver TabletMain). Um canal diz-se pelo leitor dele; null = o principal. */
@Stable
internal class StageActions(
    /** Entra no ecrã inteiro ou sai dele. */
    val onExpand: () -> Unit,
    /** Todos os canais iguais, ou o que se ouve em grande. */
    val onBig: () -> Unit,
    val onPip: (() -> Unit)?,
    val onGuide: () -> Unit,
    val onOption: (PlayerOption) -> Unit,
    /** A dar na TV: o canal sai daqui. */
    val onSent: () -> Unit,
    /** Passa o som para um canal. */
    val onHear: (engine: Int?) -> Unit,
    val onCloseTile: (engine: Int?) -> Unit,
    val onZap: (delta: Int) -> Unit,
    /** Do mini-leitor: o canal em grande, fechar tudo, e onde o centro dele foi parar ao largá-lo (em píxeis da janela). */
    val onOpen: () -> Unit,
    val onStop: () -> Unit,
    val onDropped: (Offset) -> Unit,
    /** A imagem grande puxada para baixo e largada: onde estava o meio dela, em píxeis da janela, e a que velocidade ia (por segundo). */
    val onPulled: (at: Offset, speed: Offset) -> Unit,
)

/** O estado do vídeo que não interessa a mais ninguém: os botões à vista e o mini-leitor a ser arrastado. */
@Stable
internal class StageState {
    /** Os botões por cima do vídeo; escondem-se ao fim de uns segundos sem mexer. */
    var controls by mutableStateOf(true)
    var touched by mutableIntStateOf(0)
        private set

    fun touch() {
        touched++
    }

    fun show() {
        controls = true
        touched++
    }

    fun toggle() {
        controls = !controls
        touched++
    }

    /** Há um rato em cima dos botões: não se escondem. */
    var held by mutableStateOf(false)

    /** Os canais por baixo dos botões, em ecrã inteiro (ver ChannelStrip), e o grupo escolhido neles; null: o do canal a dar. */
    var stripOpen by mutableStateOf(false)
    var stripGroup by mutableStateOf<String?>(null)

    /** O que um teclado faz neles, com eles à vista. */
    var strip: StripKeys? = null

    val motion = StageMotion()

    /** Quanto o dedo já levou o mini-leitor. */
    var drag by mutableStateOf(Offset.Zero)
    var drops by mutableIntStateOf(0)
        private set

    /** O dedo está a puxar a imagem grande (ver CornerPull). */
    var pulling by mutableStateOf(false)
        private set

    /** Puxada da página do canal, há duas: a de onde se veio, por trás, e a dele ([turned]: ver CornerPull.turned). [left]: já se largou, e é para ficar na outra. */
    var two by mutableStateOf(false)
        private set
    var left by mutableStateOf(false)
        private set
    var turned by mutableFloatStateOf(0f)
        private set
    private var home = emptyMap<Int, Rect>()

    /** Puxada [by] desde que o dedo lhe pegou, num caminho de [way]: das caixas [big] para as [small], com os cantos [corner]. */
    fun pull(by: Offset, way: Float, big: Map<Int, Rect>, small: Map<Int, Rect>, corner: Float, page: Boolean) {
        val from = big.getValue(STAGE)
        val to = small.getValue(STAGE)
        val k = CornerPull.done(by.y, way)
        home = big
        motion.follow(big, small, corner, k)
        val at = CornerPull.picture(from.spot(), to.spot(), by.x, by.y, way)
        drag = Offset(at.left + at.width / 2, at.top + at.height / 2) - motion.now(STAGE).center
        if (page) {
            two = true
            left = false
            turned = CornerPull.turned(k)
        }
        pulling = true
    }

    /** Larga-se: volta ao sítio, ou ([stays]) vai para onde a página que se segue o puser. [speed]: em caminhos por segundo. */
    fun letGo(speed: Float, stays: Boolean = false) {
        if (!pulling) return
        motion.release(home, drag, speed)
        drag = Offset.Zero
        left = two && stays
        pulling = false
        drops++
    }

    /** Já largada, a página do canal acaba de se apagar, ou volta. */
    suspend fun settlePages() {
        if (pulling || !two) return
        animate(turned, if (left) 1f else 0f, animationSpec = tween(PAGES_MS)) { value, _ -> turned = value }
        two = false
        left = false
        turned = 0f
    }

    /** Larga-se o mini-leitor: vai dali para o canto (o mesmo, ou outro que o [StageActions.onDropped] diga). */
    fun drop() {
        motion.back(drag)
        drag = Offset.Zero
        drops++
    }
}

/**
 * O vídeo dos tablets, por cima das páginas: grande com a lista ao lado, no ecrã todo ou no canto, com um a quatro canais. É
 * sempre a mesma vista que muda de sítio e de tamanho, por isso o canal não pára nem pisca ao mudar de página. A
 * superfície do vídeo fica por trás da janela e vê-se por um buraco: tudo o que o corta (os cantos) corta o buraco.
 * [rect]: onde fica na janela, em dp ([frame]). [heard]: o canal extra que se ouve; null = o principal ([channel]). [failing]: ele não abre, e a
 * ilha está a dizê-lo.
 */
@Composable
internal fun TabletStage(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, extras: List<PlaybackState.SecondView>, players: List<ExtraPlayer>,
    heard: Int?, big: Boolean, place: StagePlace, rect: Rect, frame: TabletFrame, rtl: Boolean, aspect: String, state: StageState, actions: StageActions, failing: Boolean,
    /** Para onde vai puxada para baixo, em dp: o canto (do canal em grande) ou o sítio dela na página (do ecrã inteiro). */
    away: Rect,
) {
    val density = LocalDensity.current
    val target = remember(rect, density) { rect.toPx(density) }
    val mini = place == StagePlace.Mini
    val corner = if (mini) with(density) { Corners.player.mini.toPx() } else 0f
    val multi = extras.isNotEmpty()
    // Com vários canais, as imagens não encostam às pontas (nem aos cantos redondos do ecrã).
    val framed = multi && (place == StagePlace.Page || place == StagePlace.Full)
    val engines = remember(extras) { listOf<Int?>(null) + extras.map { it.engine } }
    // O sítio de cada canal em [area]; [apart]: afastados uns dos outros e das pontas.
    fun arranged(area: Rect, apart: Boolean, full: Boolean): Map<Int, Rect> = with(density) {
        val inner = area.deflate((if (!apart) 0.dp else if (full) 12.dp else 8.dp).toPx())
        val tiles = tileFrames(engines.size, inner.size, engines.indexOf(heard).takeIf { big && multi && it >= 0 }, (if (apart) 6.dp else 2.dp).toPx())
        engines.zip(tiles) { engine, r -> (engine ?: MAIN) to Rect(Offset(inner.left + if (rtl) inner.width - r.right else r.left, inner.top + r.top), r.size) }.toMap()
    }
    val boxes = remember(target, engines, big, heard, framed, place, rtl, density) { arranged(target, framed, place == StagePlace.Full) + (STAGE to target) }
    // O tamanho da vista de cada vídeo: o que tem no ecrã inteiro, e só cresce enquanto a janela não muda (ver videoFit).
    val views = remember(frame, density) { HashMap<Int, Size>().apply { put(MAIN, frame.full.toPx(density).size) } }
    remember(views, engines, big, heard, rtl) {
        arranged(frame.full.toPx(density), apart = multi, full = true).forEach { (id, box) -> if (box.width > (views[id]?.width ?: 0f)) views[id] = box.size }
    }
    // Só anda devagar quando é o vídeo que muda de sítio: se foi a janela que mudou (rodar, outra app ao lado), fica logo lá.
    val window = remember { arrayOf<TabletFrame?>(null) }
    SideEffect {
        state.motion.aim(boxes, corner, animated = LAYERS_MOVE && window[0] == frame)
        window[0] = frame
    }
    LaunchedEffect(boxes, corner, state.drops) { state.motion.run() }

    val seek = rememberPlayerSeek(vm, channel, playback)
    HideControls(vm, state, seek, channel.key)
    // Ao mudar de sítio, os botões mostram-se um bocadinho.
    LaunchedEffect(place) { state.show() }
    val buttons by rememberUpdatedState(place == StagePlace.Page || place == StagePlace.Full)
    val zap by rememberUpdatedState(actions.onZap)
    val act by rememberUpdatedState(actions)
    val pull by rememberUpdatedState(remember(boxes, away, density) {
        val to = away.toPx(density)
        val full = place == StagePlace.Full
        val way = with(density) { if (full) CornerPull.wayOut(target.height) else CornerPull.way(target.spot(), to.spot()) }
        Pull(
            state, boxes, arranged(to, multi && full, full = false) + (STAGE to to), if (full) 0f else with(density) { Corners.player.mini.toPx() }, way, page = !full, rtl,
        ) { at, speed -> act.onPulled(at, speed) }
    })
    val desktop = LocalDesktop.current
    // Com um rato, os botões aparecem ao mexê-lo: o clique não os esconde.
    val tapped = { if (desktop == null) state.toggle() else state.show() }
    if (!mini) desktop?.Keys(vm, channel, playback, seek, state, actions, place == StagePlace.Full)
    // Fora do ecrã inteiro a lista já está ao lado.
    if (place != StagePlace.Full) SideEffect { state.stripOpen = false }
    // As legendas e as cores: a imagem afasta-se e as escolhas ficam ao lado dela.
    val room = remember { RoomHome() }
    if (!buttons) SideEffect { room.close() }
    LaunchedEffect(target, multi) { room.close() }
    val soundView = if (heard == null) playback.view else players[heard].view
    Sample(room, soundView)
    val mainShape = rememberPictureShape(playback.core.player)
    val roomFit = remember(room, target, mainShape, aspect, multi, rtl, density) {
        // Com vários vai tudo junto; sozinha, conta a imagem e não as barras pretas à volta dela.
        val whole = multi || aspect != Prefs.Aspect.FIT
        val width = if (whole) target.width else minOf(target.width, target.height * mainShape)
        val height = if (whole) target.height else width / mainShape
        RoomFit(room, target, Rect(Offset(target.center.x - width / 2, target.center.y - height / 2), Size(width, height)), rtl, with(density) { (MakeRoom.ROUND * target.width / this.density / 1280).coerceIn(16f, 30f).dp.toPx() })
    }
    Box(Modifier.fillMaxSize().graphicsLayer { translationX = state.drag.x; translationY = state.drag.y }) {
        if (mini) MiniShadow(state.motion)
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    clip = true
                    shape = StageShape(state.motion.now(STAGE), state.motion.corner)
                }
                .background(Color.Black)
                // Puxar para baixo encolhe-a, deslizar para um lado muda de canal (o que se ouve); tocar fora das imagens mostra os botões.
                .pointerInput(Unit) { detectTapGestures { if (buttons) tapped() } }
                .then(if (desktop != null && !mini) desktop.stage(state, place == StagePlace.Full, live = playback.playing) else Modifier)
                .pointerInput(desktop) {
                    // (Arrastar com o rato não é o gesto de mudar de canal.)
                    if (desktop != null) return@pointerInput
                    var by = Offset.Zero
                    var way: Drag? = null
                    val speed = VelocityTracker()
                    fun ended() {
                        val v = speed.calculateVelocity()
                        when (way) {
                            Drag.Pull -> pull.ended(by, Offset(v.x, v.y))
                            Drag.Side -> PlayerPull.channel(by.x, v.x, size.width.toFloat(), pull.rtl).let { if (it != 0) zap(it) }
                            else -> Unit
                        }
                    }
                    detectDragGestures(
                        onDragStart = {
                            by = Offset.Zero
                            way = null
                            speed.resetTracking()
                        },
                        onDragCancel = { state.letGo(0f) },
                        onDragEnd = { ended() },
                    ) { change, amount ->
                        change.consume()
                        by += amount
                        speed.addPosition(change.uptimeMillis, by)
                        val now = way ?: when {
                            !buttons || room.current != null -> Drag.None
                            !PlayerPull.upright(by.x, by.y) -> Drag.Side
                            by.y > 0f -> Drag.Pull
                            else -> Drag.None
                        }.also { way = it }
                        if (now == Drag.Pull) pull.moved(by)
                    }
                },
        ) {
            engines.forEach { engine ->
                key(engine ?: MAIN) {
                    val extra = engine?.let { e -> extras.firstOrNull { it.engine == e } }
                    val core = if (engine == null) playback.core else players[engine].core
                    val shape = if (engine == null) mainShape else rememberPictureShape(core?.player)
                    val fit = PictureFit(shape, if (engine == null) aspect else Prefs.Aspect.FIT)
                    val box = boxes.getValue(engine ?: MAIN)
                    // (Num computador a vista tem a forma do sítio: é por ela que se cortam as barras pretas, e não há superfície a mudar de tamanho.)
                    val video = Modifier.videoFit(fit.view(if (LAYERS_MOVE && desktop == null) views[engine ?: MAIN] ?: box.size else box.size), fit)
                    StageTile(
                        engine ?: MAIN, box, state, fit, roomFit,
                        name = extra?.channel?.name ?: playback.shown.channel.name, status = if (multi) extraStatus(core, LocalStrings.current) else null,
                        audible = heard == engine, framed = framed, tappable = buttons,
                        closable = engine != null || heirOf(vm, extras) != null,
                        onTap = { again ->
                            when {
                                multi && heard != engine -> {
                                    actions.onHear(engine)
                                    state.show()
                                }
                                // Dois toques seguidos: o ecrã inteiro (o primeiro já mostrou ou escondeu os botões).
                                again -> actions.onExpand()
                                else -> tapped()
                            }
                        },
                        onClose = {
                            actions.onCloseTile(engine)
                            state.touch()
                        },
                    ) {
                        if (engine == null) {
                            MainPicture(channel, playback, video, compact = multi || place != StagePlace.Full)
                            BehindFailure(vm, channel, failing)
                        } else {
                            ExtraPicture(players[engine], video)
                        }
                    }
                }
            }
            // Os botões só aparecem com o vídeo quase no sítio.
            Box(Modifier.moving(STAGE, target, state.motion, PictureFit(16f / 9, Prefs.Aspect.FIT)).graphicsLayer { alpha = ((state.motion.grown(STAGE) - 0.5f) * 2).coerceIn(0f, 1f) }) {
                when (place) {
                    StagePlace.Page, StagePlace.Full -> StageOverlay(vm, channel, playback, seek, extras, heard, heard?.let { players[it].core } ?: playback.core, room, big, place == StagePlace.Full, state, actions)
                    StagePlace.Mini -> MiniOverlay(vm, playback, extras.firstOrNull { it.engine == heard }?.channel, heard?.let { players[it].core }, target, state, actions)
                    StagePlace.Pip -> desktop?.Pip(vm, playback, state)
                }
            }
        }
        if (mini) MiniEdge(state.motion)
    }
}

/** A legenda a fingir, enquanto se escolhe o aspeto delas (à parte, para o vídeo todo não se escrever outra vez ao abri-lo). */
@Composable
internal fun Sample(room: RoomHome, view: VideoView?) {
    val sample = room.current?.sample
    DisposableEffect(view, sample) {
        view?.sample = sample
        onDispose { view?.sample = null }
    }
}

/** Esconde os botões ao fim de uns segundos sem mexer (à parte, para um toque não redesenhar o vídeo todo). */
@Composable
private fun HideControls(vm: AppViewModel, state: StageState, seek: PlayerSeek, channel: String) {
    val desktop = LocalDesktop.current != null
    // Num computador, ao mudar de canal ficam o tempo da definição "Informação ao mudar", como na TV.
    val changed = remember { arrayOf(channel to 0L) }
    if (changed[0].first != channel) changed[0] = channel to SystemClock.uptimeMillis()
    LaunchedEffect(state.controls, state.touched, channel, seek.scrub, state.held) {
        if (!state.controls || seek.scrub != null || state.held) return@LaunchedEffect
        val fresh = desktop && SystemClock.uptimeMillis() - changed[0].second < CONTROLS_MS
        delay(if (!desktop) CONTROLS_MS else if (fresh) maxOf(MOUSE_CONTROLS_MS, vm.prefs.value.infoSeconds * 1_000L) else MOUSE_CONTROLS_MS)
        state.controls = false
    }
}

/** O extra que pode passar a principal: o primeiro da lista aberta (o principal só se fecha se houver um). */
internal fun heirOf(vm: AppViewModel, extras: List<PlaybackState.SecondView>): PlaybackState.SecondView? {
    val open = vm.content.value?.playlist?.id
    return extras.firstOrNull { it.content.playlist.id == open }
}

/** A forma da imagem (largura/altura) do canal que o leitor dá; até ele a dizer, a do anterior (16:9 no primeiro). */
@Composable
internal fun rememberPictureShape(player: Player?): Float {
    var shape by remember { mutableFloatStateOf(16f / 9) }
    DisposableEffect(player) {
        player?.videoSize?.aspectOrNull()?.let { shape = it }
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoSize.aspectOrNull()?.let { shape = it }
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    return shape
}

/** A imagem do canal principal (a última do anterior, até a dele chegar), ou o ecrã da rádio. [video]: o tamanho da vista (ver videoFit). */
@Composable
private fun MainPicture(channel: Channel, playback: MobilePlayback, video: Modifier, compact: Boolean) {
    AndroidView(
        factory = { VideoView(it).also { v -> playback.view = v } },
        update = {
            playback.view = it
            // O ecrã não se apaga enquanto o canal dá (ou carrega). Uma rádio deixa-o apagar (o som continua).
            it.keepScreenOn = (playback.playing || playback.buffering) && !playback.radio
        },
        modifier = video,
    )
    playback.freeze?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    if (playback.radio && playback.failure == null) RadioView(playback.shown.channel, playback.programme, playing = playback.playing, compact = compact)
}

@Composable
private fun ExtraPicture(extra: ExtraPlayer, video: Modifier) {
    AndroidView(
        factory = { VideoView(it).also { v -> extra.view = v } },
        onRelease = { if (extra.view === it) extra.view = null },
        modifier = video,
    )
}

/**
 * Um dos canais: a imagem no sítio dela ([target]) e, com vários ([framed]), a moldura no que se ouve e, com os botões à
 * vista, o nome e o X. [status]: o que se passa se não está a dar. [onTap] diz se é o segundo toque seguido.
 */
@Composable
private fun StageTile(
    id: Int, target: Rect, state: StageState, picture: PictureFit, room: RoomFit, name: String, status: String?, audible: Boolean, framed: Boolean, tappable: Boolean, closable: Boolean,
    onTap: (again: Boolean) -> Unit, onClose: () -> Unit, content: @Composable BoxScope.() -> Unit,
) {
    val tap by rememberUpdatedState(onTap)
    val shape = RoundedCornerShape(Corners.player.tile)
    val accent = LocalAccent.current
    Box(
        Modifier.moving(id, target, state.motion, picture, room, alone = !framed)
            .then(if (framed && audible) Modifier.border(3.dp, accent.brush, shape) else Modifier)
            .then(if (framed) Modifier.blackCorners() else Modifier)
            .then(
                if (!tappable) Modifier else Modifier.pointerInput(Unit) {
                    var last = 0L
                    detectTapGestures {
                        val now = SystemClock.uptimeMillis()
                        tap(now - last < DOUBLE_TAP_MS)
                        last = now
                    }
                },
            ),
    ) {
        content()
        if (status != null) {
            PadText(
                status, 13f, Modifier.align(Alignment.Center).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 6.dp),
                color = ItvColors.OnPictureDim,
            )
        }
        if (framed && state.controls) {
            // Em cima: em baixo estão os botões do leitor.
            Row(
                Modifier.align(Alignment.TopStart).padding(10.dp).widthIn(max = 220.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (audible) Icon(TabletIcons.Sound, null, tint = Color.White, modifier = Modifier.size(14.dp))
                PadText(name, 13f, weight = FontWeight.SemiBold, color = Color.White)
            }
            if (closable) {
                val close = LocalStrings.current.closeThisChannel
                Box(
                    Modifier.align(Alignment.TopEnd).size(46.dp).onWindowTop().clip(CircleShape).clickable(onClick = onClose).semantics { contentDescription = close },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                        Icon(ItvIcons.Close, null, tint = Color.White, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
    }
}

/** Tapa de preto os cantos da imagem, por cima dela (ver SplitCornerMask, na TV): à volta dos canais é tudo preto. */
private fun Modifier.blackCorners(): Modifier = drawWithCache {
    val round = CornerRadius(Corners.player.tile.toPx())
    val outside = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(Offset.Zero, size))
        addRoundRect(RoundRect(Rect(Offset.Zero, size), round))
    }
    onDrawWithContent {
        drawContent()
        drawPath(outside, Color.Black)
    }
}

/** Quanto se desliza para mudar de canal, e o tempo entre dois toques seguidos. */
private const val PAGES_MS = 200

/** O que o dedo está a fazer à imagem grande; None: nada (para cima, ou com as escolhas das legendas abertas). */
private enum class Drag { Pull, Side, None }

/** A imagem grande puxada: as caixas de agora e as de para onde vai, e o que lhe acontece. */
private class Pull(
    private val state: StageState, private val big: Map<Int, Rect>, private val small: Map<Int, Rect>, private val corner: Float, private val way: Float, private val page: Boolean, val rtl: Boolean,
    private val pulled: (Offset, Offset) -> Unit,
) {
    fun moved(by: Offset) = state.pull(by, way, big, small, corner, page)

    fun ended(by: Offset, speed: Offset) {
        if (!state.pulling) return
        val stays = CornerPull.stays(by.y, speed.y, way)
        val at = state.motion.now(STAGE).center + state.drag
        state.letGo(abs(speed.y) / way, stays)
        if (stays) pulled(at, speed)
    }
}

private fun Rect.spot() = Spot(left, top, width, height)
private const val DOUBLE_TAP_MS = 300L

/** Até ao Android 6 a superfície do vídeo não acompanha as camadas: mede-se no sítio dela, sem animação. */
private val LAYERS_MOVE = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N

/** As caixas do [StageMotion]: o palco e o canal principal (os extra usam o número do leitor). */
internal const val STAGE = -2
private const val MAIN = -1

/** Quanto tempo os botões ficam por cima do vídeo sem mexer. */
private const val CONTROLS_MS = 4_000L

/** Com um rato somem-se mais depressa: basta mexê-lo para os ter outra vez. */
private const val MOUSE_CONTROLS_MS = 2_500L
