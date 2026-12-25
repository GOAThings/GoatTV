package cc.slokker.itv.ui.player

import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.collectLatest
import cc.slokker.itv.ui.morph.BarHome
import cc.slokker.itv.ui.morph.BarMenus
import cc.slokker.itv.ui.morph.RoomMenu
import cc.slokker.itv.ui.morph.SHOVE
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.ui.layout.onPlaced
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.semantics.disabled
import kotlinx.coroutines.delay
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvShapes
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.theme.tabular
import kotlin.math.roundToInt
import cc.slokker.itv.ui.island.IslandButton
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Catchup
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.StreamFormat
import cc.slokker.itv.data.after
import cc.slokker.itv.data.at
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.playback.HudButton
import cc.slokker.itv.playback.HudRules
import cc.slokker.itv.playback.HudState
import cc.slokker.itv.ui.AppViewModel

/**
 * Onde se está no HUD da TV: o botão com o foco e se a fila dos últimos canais está aberta. Vive no ecrã do player, que é quem o
 * abre e fecha.
 */
@Stable
internal class HudNav {
    /** Os últimos canais vistos, por baixo da barra (↓ nos botões). */
    var row by mutableStateOf(false)

    /** O canal escolhido na fila: ao mudar para ele o HUD fica como está, em vez de dar lugar ao cartão do zapping. */
    var picked: String? = null

    /** O botão com o foco, ou o último que o teve: ao fechar o que ele abriu, volta-se a ele. */
    var button: HudButton? = null

    /** Já se mexeu desde que abriu. Até lá, se a pausa chegar entretanto (é um instante depois do canal), o foco é dela. */
    var moved = false

    /** O foco está na barra de progresso. */
    var onLine = false
    val line = FocusRequester()
    private val buttons = HashMap<HudButton, FocusRequester>()

    /** As teclas à espera de quem vai receber o foco, e quantas vezes se esperou (quem o recebe pede-o outra vez). */
    private val early = ArrayDeque<Int>()
    var waits by mutableIntStateOf(0)
        private set

    fun of(button: HudButton): FocusRequester = buttons.getOrPut(button) { FocusRequester() }

    /**
     * Uma tecla chegou com o foco ainda a caminho (OK e logo ↓: a barra nem se desenhou). Guarda-se, e quem recebe o foco cumpre-a
     * ([play]); sem isto era do player, e mudava de canal.
     */
    fun later(code: Int) {
        early += code
        waits++
    }

    /** Cumpre as teclas guardadas, pela ordem, enquanto o foco for [mine] (↓ passa-o à fila, e as seguintes já são dela). */
    fun play(mine: () -> Boolean, press: (Int) -> Unit) {
        while (early.isNotEmpty() && mine()) press(early.removeFirst())
    }

    /** O HUD vai abrir: de novo no primeiro botão e sem a fila. */
    fun reset() {
        row = false
        picked = null
        button = null
        moved = false
        onLine = false
        early.clear()
    }
}

internal fun isArrow(code: Int): Boolean = code == AndroidKeyEvent.KEYCODE_DPAD_UP || code == AndroidKeyEvent.KEYCODE_DPAD_DOWN ||
    code == AndroidKeyEvent.KEYCODE_DPAD_LEFT || code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT

/** As teclas que são do HUD enquanto ele está à vista: as setas e o OK. */
internal fun isHudKey(code: Int): Boolean = isArrow(code) || code == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
    code == AndroidKeyEvent.KEYCODE_ENTER || code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER

/**
 * O HUD da TV (OK no vídeo): o vídeo escurece em baixo e, por cima, ficam o canal (logótipo, número e nome), o programa, os dados
 * da stream e o que vem a seguir, a barra de progresso e uma só barra de botões que cabe sempre ([HudRules]). ↓ abre por baixo a
 * fila dos últimos canais vistos (Definições → Mudança de canal), e o resto sobe para lhe dar lugar.
 */
@Composable
internal fun PlayerHud(
    vm: AppViewModel,
    nav: HudNav,
    /** O foco é do HUD (não há nada por cima dele). */
    active: Boolean,
    channel: Channel,
    catchup: Catchup?,
    epg: List<EpgEntry>,
    now: Long,
    /** Onde vai o catch-up. Muda de meio em meio segundo: lê-se só onde se desenha. */
    position: () -> Long,
    /** Quanto se está atrás do direto. */
    behind: () -> Long,
    /** A linha da stream ("1080p · 50 fps · 5.1"). */
    stream: String,
    state: HudState,
    look: HudLook,
    /** O que sai da barra, e as escolhas das legendas (que também se abrem sem ela). */
    popups: HudPopups,
    subtitles: RoomMenu,
    playback: ChannelPlayback,
    radio: Boolean,
    onAction: (HudButton) -> Unit,
    onPick: (Channel) -> Unit,
) {
    val s = LocalStrings.current
    val bar = remember(state) { HudRules.bar(state) }
    val menus = rememberHudMenus(vm, channel, playback, popups, subtitles, remember(state) { HudRules.more(state) }, look, radio, onAction)
    // Uma tecla do comando pediu o áudio (ou o temporizador) com a barra por abrir: fica nesse botão, e abre-o.
    LaunchedEffect(menus) {
        snapshotFlow { popups.asked }.filterNotNull().collect { button ->
            popups.asked = null
            val from = if (button in bar) button else HudButton.MORE
            // (O que sai do "Mais" sai do sítio dele: com a barra ainda a subir, ficava meio fora do ecrã.)
            if (from == HudButton.MORE) standsStill { popups.bar.anchor(from).at }
            nav.moved = true
            focusWithRetry(nav.of(from))
            menus.open(button)
        }
    }
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    // Muda com o canal: o que se deixou passa para o princípio. Sem mais nenhum (ex.: o de antes tem PIN), a fila fecha-se.
    val lately = remember(nav.row, channel.key) { if (nav.row) vm.watchedLately() else emptyList() }
    val open = lately.isNotEmpty()
    if (nav.row && !open) SideEffect { nav.row = false }
    // A fila: compõe-se fora do ecrã enquanto a barra está à espera, e só depois sobe (compor as imagens a meio da animação fazia-a saltar).
    val last = remember { arrayOf(emptyList<Channel>()) }
    if (open) last[0] = lately
    var row by remember { mutableStateOf(open) }
    val lift = remember { Animatable(if (open) 1f else 0f) }
    LaunchedEffect(open) {
        if (open) {
            if (!row) {
                row = true
                repeat(2) { withFrameNanos { } }
            }
            lift.animateTo(1f, tween(ROW_ENTER_MS, easing = FastOutSlowInEasing))
        } else if (lift.value > 0f) {
            lift.animateTo(0f, tween(ROW_EXIT_MS, easing = FastOutLinearInEasing))
        } else if (prefs.hudRecents) {
            delay(AHEAD_MS)
            last[0] = vm.watchedLately()
            row = last[0].isNotEmpty()
        }
    }

    // O que se está a ver: no catch-up é o programa dele; atrás do direto, a hora do que está no ecrã. Anda com o relógio do
    // ecrã (de 15 em 15 s) e não com o vídeo: parado, o HUD não se redesenha.
    val seen = remember(now, epg, catchup) { now - behind() }
    val current = if (catchup != null) null else epg.at(seen) ?: epg.at(now)
    val at = maxOf(seen, current?.startMs ?: 0L)
    val left by remember(catchup, current, at) {
        derivedStateOf { if (catchup != null) minutesLeft(catchup.durationMs, position()) else current?.minutesLeft(at) }
    }
    val times = when {
        catchup != null -> times(catchup.startMs, catchup.endMs, left, s)
        current != null -> times(current.startMs, current.endMs, left, s)
        else -> null
    }

    Box(
        Modifier.fillMaxWidth().drawBehind {
            val top = if (row) HUD_ROW.toPx() * (1f - lift.value) else 0f
            drawRect(Brush.verticalGradient(*HudScrim, startY = top, endY = size.height), Offset(0f, top), Size(size.width, size.height - top))
        },
    ) {
        Column(
            Modifier
                .graphicsLayer { translationY = if (row) HUD_ROW.toPx() * (1f - lift.value) else 0f }
                .padding(top = 150.dp, bottom = 27.dp),
        ) {
            Column(Modifier.padding(horizontal = 48.dp)) {
                HudHead(
                    vm, nav, catchup?.channel ?: channel,
                    title = catchup?.title ?: current?.title,
                    // Com guia mas sem nada a esta hora, não é um canal sem guia.
                    times = times ?: if (epg.isEmpty()) s.noGuide else s.noGuideInfo,
                    stream = stream,
                    next = if (catchup == null) epg.after(current, seen) else null,
                )
                Spacer(Modifier.height(14.dp))
                HudLine(
                    nav,
                    progress = {
                        when {
                            catchup != null -> (position().toFloat() / catchup.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f)
                            else -> current?.progress(at)
                        }
                    },
                    onClick = if (state.canPause) ({ onAction(HudButton.PAUSE) }) else null,
                    onDown = { runCatching { nav.of(nav.button ?: HudRules.first(bar)).requestFocus() } },
                )
                Spacer(Modifier.height(12.dp))
                HudBar(
                    nav, bar, look, popups,
                    ready = { HudRules.ready(it, state) },
                    active = active && !open,
                    modifier = Modifier.graphicsLayer {
                        // Com a fila aberta, a barra apaga-se um pouco. Cada desenho com a sua transparência: sem um ecrã à parte.
                        alpha = 1f - ROW_BAR_DIM * lift.value
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
                    onAction = { if (!menus.open(it)) onAction(it) },
                    // Sem outro canal visto, ou com a fila desligada nas definições, ↓ não faz nada.
                    onDown = { if (prefs.hudRecents && vm.watchedLately().isNotEmpty()) nav.row = true },
                )
            }
            if (row) {
                HudChannels(
                    vm, nav, last[0], channel,
                    active = active && open,
                    onPick = onPick,
                    onUp = { nav.row = false },
                    modifier = Modifier.height(HUD_ROW).graphicsLayer { alpha = lift.value },
                )
            }
        }
    }
}

/** "01:30 – 03:30 · 69 min restantes". */
private fun times(startMs: Long, endMs: Long, left: Int?, s: Strings): String =
    "${formatTime(startMs)} – ${formatTime(endMs)}" + left?.let { " · " + s.minutesLeft(it) }.orEmpty()

/** O canal em grande, com o programa por baixo; à direita, três linhas curtas: a stream, a hora do seguinte e o nome dele. */
@Composable
private fun HudHead(vm: AppViewModel, nav: HudNav, channel: Channel, title: String?, times: String, stream: String, next: EpgEntry?) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val favorite = channel.key in favorites[content?.playlist?.id].orEmpty()
    Row(verticalAlignment = Alignment.Bottom) {
        if (prefs.showLogos) {
            // A margem do logótipo (é onde fica a sombra) sai para fora: ele começa onde começam a barra e os botões.
            Box(Modifier.size(width = 112.dp, height = 62.dp), contentAlignment = Alignment.Center) {
                HudLogo(channel, Modifier.requiredSize(width = 132.dp, height = 78.dp))
            }
            Spacer(Modifier.width(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Row {
                val style = MaterialTheme.typography.headlineMedium.copy(shadow = TextShadow)
                // Uma gravação de um canal que já não existe não tem número.
                if (prefs.showNumbers && channel.num > 0) {
                    Text(
                        channel.num.toString(), Modifier.alignByBaseline(), color = Color.White.copy(alpha = 0.55f),
                        style = style.copy(fontWeight = FontWeight.Medium).tabular, maxLines = 1,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    if (favorite) "${channel.name}  ★" else channel.name, Modifier.alignByBaseline(),
                    style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(Modifier.padding(top = 4.dp)) {
                if (title != null) {
                    Text(
                        title, Modifier.weight(1f, fill = false).alignByBaseline(),
                        style = MaterialTheme.typography.titleMedium.copy(shadow = TextShadow), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(14.dp))
                }
                Text(
                    times, Modifier.alignByBaseline(), color = ItvColors.TextDim,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, shadow = TextShadow).tabular, maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(24.dp))
        Column(Modifier.widthIn(max = 260.dp), horizontalAlignment = Alignment.End) {
            val quiet = MaterialTheme.typography.bodySmall.copy(shadow = TextShadow).tabular
            if (stream.isNotEmpty()) Text(stream, color = ItvColors.TextFaint, style = quiet, maxLines = 1)
            if (next != null) {
                Text(s.nextAt(formatTime(next.startMs)), Modifier.padding(top = 6.dp), color = ItvColors.TextDim, style = quiet, maxLines = 1)
                Text(next.title, style = MaterialTheme.typography.titleSmall.copy(shadow = TextShadow), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * A barra de progresso larga, com um ponto no sítio onde se vai ([progress]; sem guia fica só o traço). Com [onClick] recebe o
 * foco vindo dos botões (o ponto cresce e ganha um aro) e OK pausa; ← → não fazem nada aqui (não mudam de canal).
 */
@Composable
private fun HudLine(nav: HudNav, progress: () -> Float?, onClick: (() -> Unit)?, onDown: () -> Unit) {
    val brush = LocalAccent.current.brush
    var focused by remember { mutableStateOf(false) }
    var width by remember { mutableIntStateOf(0) }
    val latest by rememberUpdatedState(progress)
    // Em píxeis inteiros: no catch-up a posição muda a toda a hora, e só se volta a desenhar quando o ponto anda.
    val dot by remember { derivedStateOf { latest()?.let { (it * width).roundToInt() } ?: -1 } }
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(18.dp)
            .onSizeChanged { width = it.width }
            .then(
                if (onClick == null) Modifier else Modifier
                    .focusRequester(nav.line)
                    .onFocusChanged {
                        focused = it.isFocused
                        nav.onLine = it.isFocused
                    }
                    .onKeyEvent { e ->
                        when (e.key.nativeKeyCode) {
                            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT, AndroidKeyEvent.KEYCODE_DPAD_UP -> true
                            // ↓ vai aos botões aqui mesmo: sem isto, a tecla subia ao player e mudava de canal.
                            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (e.type == KeyEventType.KeyDown) onDown()
                                true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                                if (e.type == KeyEventType.KeyUp) onClick()
                                true
                            }
                            else -> false
                        }
                    }
                    .focusable(),
            )
            .drawBehind {
                val h = (if (focused) 6.dp else 4.dp).toPx()
                val y = (size.height - h) / 2
                val r = CornerRadius(h / 2)
                drawRoundRect(Color.White.copy(alpha = if (focused) 0.32f else 0.22f), Offset(0f, y), Size(size.width, h), r)
                if (dot < 0 && !focused) return@drawBehind
                val x = dot.coerceAtLeast(0).toFloat()
                if (dot >= 0) drawRoundRect(brush, Offset(0f, y), Size(x, h), r)
                val c = Offset(x, size.height / 2)
                if (focused) {
                    drawCircle(Color.White.copy(alpha = 0.3f), radius = 12.dp.toPx(), center = c)
                    drawCircle(Color.White, radius = 8.dp.toPx(), center = c)
                } else {
                    drawCircle(Color.White.copy(alpha = 0.25f), radius = 7.dp.toPx(), center = c)
                    drawCircle(Color.White, radius = 5.dp.toPx(), center = c)
                }
            },
    )
}

/**
 * A barra dos botões, da largura toda: cabem sempre (os nomes que não couberem ficam só com o ícone, ver [HudRules.fit]). ← → andam
 * nela, ↑ vai à barra de progresso (com que pausar) e ↓ aos últimos canais ([onDown]); nenhuma tecla daqui muda de canal.
 */
@Composable
private fun HudBar(
    nav: HudNav, bar: List<HudButton>, look: HudLook, popups: HudPopups,
    /** Um botão que só guarda o lugar está apagado, e carregar nele não faz nada. */
    ready: (HudButton) -> Boolean,
    active: Boolean, modifier: Modifier, onAction: (HudButton) -> Unit, onDown: () -> Unit,
) {
    val s = LocalStrings.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val act = { button: HudButton ->
        nav.moved = true
        if (ready(button)) onAction(button)
    }
    val hasLine = HudButton.PAUSE in bar && ready(HudButton.PAUSE)
    val press = { code: Int ->
        nav.moved = true
        when (code) {
            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                val at = nav.button?.let(bar::indexOf) ?: -1
                val step = if ((code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT) != rtl) 1 else -1
                bar.getOrNull(at + step)?.let { runCatching { nav.of(it).requestFocus() } }
            }
            AndroidKeyEvent.KEYCODE_DPAD_UP -> if (hasLine) runCatching { nav.line.requestFocus() }
            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> onDown()
            else -> act(nav.button ?: HudRules.first(bar))
        }
        Unit
    }
    // Ao abrir, a pausa; de volta do que um botão abriu, esse botão: também do que se abriu a partir do "Mais", e das escolhas ao lado da imagem, que
    // não devolvem o foco a ninguém. E se o botão com o foco sair da barra, outra vez o primeiro.
    LaunchedEffect(active, bar, nav.waits) {
        if (!active) return@LaunchedEffect
        snapshotFlow { popups.busy }.collectLatest { busy ->
            if (busy) return@collectLatest
            if (!(nav.onLine && hasLine)) focusWithRetry(nav.of(HudRules.focused(bar, nav.button, nav.moved)))
            nav.play({ !nav.row && !popups.busy }, press)
        }
    }
    val labels = bar.map { look.label(it, s) }
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val home = popups.bar
    val shove = with(density) { SHOVE.toPx() }
    BoxWithConstraints(modifier) {
        val fit = remember(bar, labels, constraints.maxWidth, density, style) {
            with(density) {
                val names = labels.map { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width + CHIP_GAP.toPx() }
                HudRules.fit(
                    bar, names, CHIP_ICON.toPx(), constraints.maxWidth - 2 * BAR_EDGE.toPx(),
                    roomy = (Roomy.width + 1.dp).toPx(), tight = Tight.width.toPx(),
                )
            }
        }
        // (Um botão que só mostra o nome com o foco tem-no: é nele que se carrega.)
        SideEffect { bar.forEachIndexed { i, button -> BarHome.Face(i, named = true, Roomy.start.takeUnless { fit.tight } ?: Tight.start).let { if (home.faces[button] != it) home.faces[button] = it } } }
        Box(Modifier.background(Color.White.copy(alpha = 0.14f), ItvShapes.Player.Bar).onPlaced { home.bar = it }) {
            Row(
                Modifier
                    .fillMaxWidth()
                    // A fila a abrir: o foco já vai a caminho, e as teclas são de lá.
                    .onPreviewKeyEvent { e ->
                        val code = e.key.nativeKeyCode
                        if (!nav.row || !isHudKey(code)) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyDown) nav.later(code)
                        true
                    }
                    // (O OK é do botão com o foco.)
                    .onKeyEvent { e ->
                        val code = e.key.nativeKeyCode
                        if (e.type != KeyEventType.KeyDown || !isArrow(code)) return@onKeyEvent false
                        press(code)
                        true
                    }
                    .padding(BAR_EDGE),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                bar.forEachIndexed { i, button ->
                    key(button) {
                        HudChip(
                            look.icon(button), labels[i], fit.named[i], if (fit.tight) Tight else Roomy,
                            ready = ready(button),
                            onClick = { act(button) },
                            modifier = Modifier
                                .onPlaced { home.anchor(button).at = it }
                                // Com a barra a fazer de menu, os outros botões fogem para os lados.
                                .graphicsLayer { home.run { away(i, rtl, shove) } }
                                .focusRequester(nav.of(button))
                                .focusRequester(home.anchor(button).focus)
                                .onFocusChanged { if (it.isFocused) nav.button = button },
                        )
                    }
                }
            }
            // A própria barra passa a ser as escolhas de um botão.
            BarMenus(home, tvBarSizes(), Modifier.matchParentSize())
        }
    }
}

/**
 * Um botão da barra: o ícone e o nome; com o foco, uma placa branca por trás deles e o texto escuro (o aspeto do GlassChipButton).
 * Andar na barra só volta a desenhar os dois botões, sem os compor nem medir outra vez: com o Surface da tv-material, cada passo
 * perdia um frame na SHIELD. Sem lugar para o nome ([named]) fica só o ícone, e o nome aparece com o foco.
 */
@Composable
private fun HudChip(
    icon: ImageVector,
    text: String,
    named: Boolean,
    margins: ChipMargins,
    /** Já se pode carregar nele; senão, está apagado. */
    ready: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focused = remember { mutableStateOf(false) }
    val lit = remember { { focused.value } }
    val interaction = remember { MutableInteractionSource() }
    val pressed = interaction.collectIsPressedAsState()
    val painter = rememberVectorPainter(icon)
    // Lido só ao desenhar: ficar pronto acende o botão devagar, sem mexer em mais nada.
    val strength = animateFloatAsState(if (ready) 1f else NOT_READY, tween(READY_MS), label = "ready")
    Layout(
        content = {
            BasicText(
                text, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false,
                color = { (if (lit()) Color.Black else ChipInk).let { it.copy(alpha = it.alpha * strength.value) } },
            )
        },
        modifier = modifier
            .onFocusChanged { focused.value = it.isFocused }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics {
                if (!named) contentDescription = text
                if (!ready) disabled()
            }
            .drawWithCache {
                val plate = ItvShapes.Player.Control.createOutline(size, layoutDirection, this)
                val side = CHIP_ICON.toPx()
                onDrawBehind {
                    val on = lit()
                    if (on) drawOutline(plate, Color.White.copy(alpha = if (pressed.value) 0.8f else 1f))
                    val start = (if (named || on) margins.start else margins.width / 2).toPx()
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - start - side else start
                    translate(x, (size.height - side) / 2) {
                        with(painter) { draw(Size(side, side), alpha = strength.value, colorFilter = ColorFilter.tint(if (on) Color.Black else ChipInk)) }
                    }
                }
            },
    ) { (name), _ ->
        val label = name.measure(Constraints())
        // Só um botão sem lugar para o nome olha aqui para o foco: os outros nunca mudam de tamanho.
        val shown = named || lit()
        val side = CHIP_ICON.roundToPx()
        val gap = CHIP_GAP.roundToPx()
        val start = margins.start.roundToPx()
        val width = if (shown) start + side + gap + label.width + margins.end.roundToPx() else margins.width.roundToPx() + side
        val height = label.height + 2 * CHIP_EDGE.roundToPx()
        layout(width, height) { if (shown) label.placeRelative(start + side + gap, (height - label.height) / 2) }
    }
}

/** A folga dos dois lados de um botão da barra: com lugar para todos os nomes ([Roomy]), e a mais apertada ([Tight]). */
internal class ChipMargins(val start: Dp, val end: Dp) {
    val width: Dp get() = start + end
}

internal val Roomy = ChipMargins(12.dp, 14.dp)
private val Tight = ChipMargins(8.dp, 9.dp)
internal val CHIP_ICON = 18.dp
internal val CHIP_GAP = 8.dp

/** Por cima e por baixo do nome, e a margem da barra à volta dos botões. */
internal val CHIP_EDGE = 8.dp
private val BAR_EDGE = 5.dp

/** O texto e o ícone de um botão sem o foco. */
private val ChipInk = Color.White.copy(alpha = 0.85f)

/** Um botão que ainda só guarda o lugar, e em quanto tempo acende. */
private const val NOT_READY = 0.38f
private const val READY_MS = 200

private const val ROW_ENTER_MS = 240
private const val ROW_EXIT_MS = 170
private const val ROW_BAR_DIM = 0.38f

/** O escurecido do HUD: transparente em cima, quase preto junto aos botões. */
private val HudScrim = arrayOf(
    // Começa devagar, para não se ver onde acaba.
    0f to Color.Transparent,
    0.15f to Color.Black.copy(alpha = 0.08f),
    0.35f to Color.Black.copy(alpha = 0.38f),
    0.55f to Color.Black.copy(alpha = 0.66f),
    0.75f to Color.Black.copy(alpha = 0.82f),
    1f to Color.Black.copy(alpha = 0.9f),
)

/**
 * O que o aviso de paragens oferece: um buffer maior, o outro formato (quando é mesmo outro endereço), os
 * detalhes da ligação e não voltar a avisar. Cada ação fecha o aviso ([onDismiss]).
 */
internal fun netHintActions(
    s: Strings,
    vm: AppViewModel,
    prefs: Prefs,
    playback: ChannelPlayback,
    catchup: Boolean,
    onDismiss: () -> Unit,
    onDetails: () -> Unit,
): List<IslandButton> = buildList {
    // Buffer maior (o player recomeça com ele).
    val bigger = when (prefs.buffer) {
        Prefs.Buffer.LIVE -> Prefs.Buffer.SMALL
        Prefs.Buffer.SMALL -> Prefs.Buffer.NORMAL
        Prefs.Buffer.NORMAL -> Prefs.Buffer.LARGE
        else -> null
    }
    if (bigger != null) add(IslandButton(s.netBiggerBuffer) { onDismiss(); vm.setPref(Prefs.Key.BUFFER, bigger) })
    // O outro formato (TS ⇄ HLS), quando é mesmo outro endereço (Xtream, ou .ts ⇄ .m3u8); num link sem
    // extensão o "outro" é o mesmo URL, que já falhou nesse formato.
    val candidates = playback.candidates
    val playingNow = playback.currentCandidate
    val other = candidates.indices.firstOrNull { i ->
        val c = candidates[i]
        i != playback.attempt && c.format != playingNow?.format && c.url != playingNow?.url
    }
    if (other != null && !catchup) {
        val format = candidates[other].format
        add(IslandButton(s.netTryFormat(if (format == StreamFormat.HLS) "HLS" else "TS")) {
            onDismiss()
            vm.setStreamFormat(format)
            playback.switchTo(other)
        })
    }
    add(IslandButton(s.netDetails) { onDismiss(); onDetails() })
    add(IslandButton(s.netDontShow) { onDismiss(); vm.setPref(Prefs.Key.NET_WARNINGS, false) })
}

/** Espera que [at] pare de se mexer (três frames no mesmo sítio), no máximo um bocado. */
private suspend fun standsStill(at: () -> LayoutCoordinates?) = withTimeoutOrNull(STILL_MS) {
    var was: Offset? = null
    var same = 0
    while (same < 3) {
        withFrameNanos { }
        val now = at()?.takeIf { it.isAttached }?.positionInRoot()
        same = if (now != null && now == was) same + 1 else 0
        was = now
    }
}

private const val STILL_MS = 900L
