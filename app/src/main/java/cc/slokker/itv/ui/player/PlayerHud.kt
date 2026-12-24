package cc.slokker.itv.ui.player

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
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
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.glass.ChipMargins
import cc.slokker.itv.ui.glass.GlassChipButton
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.glass.capsuleBar
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.theme.tabular
import kotlin.math.roundToInt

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

    fun of(button: HudButton): FocusRequester = buttons.getOrPut(button) { FocusRequester() }

    /** O HUD vai abrir: de novo no primeiro botão e sem a fila. */
    fun reset() {
        row = false
        picked = null
        button = null
        moved = false
        onLine = false
    }
}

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
    onAction: (HudButton) -> Unit,
    onPick: (Channel) -> Unit,
) {
    val s = LocalStrings.current
    val bar = remember(state) { HudRules.bar(state) }
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    // Muda com o canal: o que se deixou passa para o princípio. Sem mais nenhum (ex.: o de antes tem PIN), a fila fecha-se.
    val lately = remember(nav.row, channel.key) { if (nav.row) vm.watchedLately() else emptyList() }
    val open = lately.isNotEmpty()
    if (nav.row && !open) SideEffect { nav.row = false }
    // A fila: compõe-se primeiro fora do ecrã, e só depois sobe (compor as imagens a meio da animação fazia-a saltar).
    val last = remember { arrayOf(emptyList<Channel>()) }
    if (open) last[0] = lately
    var row by remember { mutableStateOf(open) }
    val lift = remember { Animatable(if (open) 1f else 0f) }
    LaunchedEffect(open) {
        if (open) {
            row = true
            repeat(2) { withFrameNanos { } }
            lift.animateTo(1f, tween(ROW_ENTER_MS, easing = FastOutSlowInEasing))
        } else if (row) {
            lift.animateTo(0f, tween(ROW_EXIT_MS, easing = FastOutLinearInEasing))
            row = false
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
                    vm, catchup?.channel ?: channel,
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
                    nav, bar, look,
                    active = active && !open,
                    modifier = Modifier.graphicsLayer {
                        // Com a fila aberta, a barra apaga-se um pouco. Cada desenho com a sua transparência: sem um ecrã à parte.
                        alpha = 1f - ROW_BAR_DIM * lift.value
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
                    onAction = onAction,
                    // Sem outro canal visto, ou com a fila desligada nas definições, ↓ não faz nada.
                    onDown = { if (prefs.hudRecents && vm.watchedLately().isNotEmpty()) nav.row = true },
                )
            }
            if (row) {
                HudChannels(
                    vm, last[0], channel,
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
private fun HudHead(vm: AppViewModel, channel: Channel, title: String?, times: String, stream: String, next: EpgEntry?) {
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
    nav: HudNav, bar: List<HudButton>, look: HudLook, active: Boolean, modifier: Modifier, onAction: (HudButton) -> Unit, onDown: () -> Unit,
) {
    val s = LocalStrings.current
    // Ao abrir, a pausa; de volta do que um botão abriu, esse botão. E se o botão com o foco sair da barra, outra vez o primeiro.
    LaunchedEffect(active, bar) {
        if (!active || nav.onLine && HudButton.PAUSE in bar) return@LaunchedEffect
        focusWithRetry(nav.of(nav.button?.takeIf { nav.moved && it in bar } ?: HudRules.first(bar)))
    }
    val act = { button: HudButton ->
        nav.moved = true
        onAction(button)
    }
    val labels = bar.map { look.label(it, s) }
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    BoxWithConstraints(modifier) {
        val fit = remember(bar, labels, constraints.maxWidth, density, style) {
            with(density) {
                val names = labels.map { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width + ChipMargins.ICON_GAP.toPx() }
                HudRules.fit(
                    bar, names, ChipMargins.ICON.toPx(), constraints.maxWidth - 2 * ChipMargins.BAR.toPx(),
                    roomy = (ChipMargins.Hud.width + 1.dp).toPx(), tight = ChipMargins.HudTight.width.toPx(),
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    val at = nav.button?.let(bar::indexOf) ?: -1
                    when (val code = e.key.nativeKeyCode) {
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                            val step = if ((code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT) != rtl) 1 else -1
                            nav.moved = true
                            // A fila a abrir: o foco já vai a caminho dela.
                            if (!nav.row) bar.getOrNull(at + step)?.let { runCatching { nav.of(it).requestFocus() } }
                            true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                            nav.moved = true
                            if (HudButton.PAUSE in bar) runCatching { nav.line.requestFocus() }
                            true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                            nav.moved = true
                            onDown()
                            true
                        }
                        else -> false
                    }
                }
                .capsuleBar(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            bar.forEachIndexed { i, button ->
                key(button) {
                    GlassChipButton(
                        look.icon(button), labels[i], { act(button) },
                        Modifier.focusRequester(nav.of(button)).onFocusChanged { if (it.isFocused) nav.button = button },
                        named = fit.named[i],
                        margins = if (fit.tight) ChipMargins.HudTight else ChipMargins.Hud,
                    )
                }
            }
        }
    }
}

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
): List<NetHintAction> = buildList {
    // Buffer maior (o player recomeça com ele).
    val bigger = when (prefs.buffer) {
        Prefs.Buffer.LIVE -> Prefs.Buffer.SMALL
        Prefs.Buffer.SMALL -> Prefs.Buffer.NORMAL
        Prefs.Buffer.NORMAL -> Prefs.Buffer.LARGE
        else -> null
    }
    if (bigger != null) add(NetHintAction(ItvIcons.Buffer, s.netBiggerBuffer) { onDismiss(); vm.setPref(Prefs.Key.BUFFER, bigger) })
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
        add(NetHintAction(ItvIcons.SwapPlaylist, s.netTryFormat(if (format == StreamFormat.HLS) "HLS" else "TS")) {
            onDismiss()
            vm.setStreamFormat(format)
            playback.switchTo(other)
        })
    }
    add(NetHintAction(ItvIcons.Info, s.netDetails) { onDismiss(); onDetails() })
    add(NetHintAction(ItvIcons.Close, s.netDontShow) { onDismiss(); vm.setPref(Prefs.Key.NET_WARNINGS, false) })
}
