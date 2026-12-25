package cc.slokker.itv.ui.morph

import androidx.media3.common.Player
import androidx.compose.ui.unit.Dp
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.player.NetVerdict
import cc.slokker.itv.playback.ProbeVerdict
import cc.slokker.itv.playback.StreamProbe
import cc.slokker.itv.playback.StreamStats
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.IslandColors
import cc.slokker.itv.ui.island.islandType
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.player.NetState
import cc.slokker.itv.ui.player.mbps
import cc.slokker.itv.ui.player.netLink
import cc.slokker.itv.ui.player.netShort
import cc.slokker.itv.ui.player.netText
import cc.slokker.itv.ui.player.probeRows
import cc.slokker.itv.ui.player.probeVerdictText
import cc.slokker.itv.ui.player.rememberStreamStats
import cc.slokker.itv.ui.player.statsTitle
import cc.slokker.itv.ui.player.tone
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.tablet.LocalTablet
import cc.slokker.itv.ui.tablet.onWindowTop
import cc.slokker.itv.ui.theme.tabular
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Os números do canal a dar, no canto da imagem (filme 88): uma linha pequena que se abre num cartão, com o gráfico do último minuto, o que se
 * está a ver e a ouvir, e o teste do canal. Há um só, peçam-se de onde se pedirem. Para o comando: as teclas de [PopupKeys].
 */
@Stable
internal class ChannelNumbers : PopupKeys {
    val clock = FrameClock()
    var shape: CornerCard? = null

    /** Onde está a imagem do canal; null: não se vê. */
    var stage by mutableStateOf<LayoutCoordinates?>(null)

    /** O cartão está aberto. */
    var open by mutableStateOf(false)
        private set

    /** Fechado o cartão, a linha pequena ainda fica um bocado. */
    var lingers by mutableStateOf(false)
        private set

    /** Todos os números, e não só os principais. */
    var whole by mutableStateOf(false)

    /** O teste do canal, em vez dos números. */
    var testing by mutableStateOf(false)
    val choice = PopupChoice()
    var slide: (Int) -> Unit = {}

    fun show(whole: Boolean = false, test: Boolean = false) {
        this.whole = whole
        testing = test
        lingers = false
        open = true
    }

    /** Volta a ser a linha pequena. */
    fun close() {
        if (!open) return
        open = false
        lingers = true
    }

    fun leave() {
        lingers = false
    }

    override fun move(dx: Int, dy: Int): Boolean {
        // (Entre os botões; não havendo nenhum para esse lado, ↑ ↓ deslizam o cartão.)
        if (!choice.move(dx, dy) && dy != 0) slide(dy)
        return true
    }

    override fun ok() = choice.pick()
}

/**
 * Por cima da imagem, e por baixo dos menus que saem dos botões. [stays]: a linha pequena está sempre à vista (Ligação → Gráfico no vídeo);
 * [leads]: há um menu aberto de onde se chega cá, e o cartão prepara-se. [side] e [top]: até às bordas da imagem; [more]: outros botões, com todos os números.
 */
@Composable
internal fun NumbersLayer(
    vm: AppViewModel, numbers: ChannelNumbers, player: Player, stays: Boolean, side: Dp = MARGIN, top: Dp = MARGIN, more: @Composable () -> List<PopupButton> = { emptyList() }, leads: () -> Boolean,
) {
    val near = leads()
    val wanted = numbers.stage != null && (numbers.open || numbers.lingers || stays)
    if (numbers.lingers) LaunchedEffect(Unit) {
        delay(LINGER_MS)
        numbers.leave()
    }
    if (numbers.stage == null && numbers.open) LaunchedEffect(Unit) {
        numbers.close()
        numbers.leave()
    }
    val still = OpeningChoice.reduceMotion(LocalContext.current)
    val density = LocalDensity.current
    val shape = remember(density) {
        with(density) { CornerCard(Spot(0f, 0f, LINE.width.toPx(), LINE.height.toPx()), LINE.height.toPx() / 2, 30.dp.toPx()) }.also { numbers.shape = it }
    }
    shape.still = still
    // Escreve-se enquanto se vê, e um pouco antes, quando se pode estar para o pedir.
    var alive by remember { mutableStateOf(false) }
    var early by remember { mutableStateOf(false) }
    // (Na TV chega-se cá depressa, e o cartão ensaia-se quase sem cor nenhuma: por trás da app está o vídeo, e não há um fundo que o tape.)
    val tv = LocalRootKeys.current
    LaunchedEffect(near) {
        if (near) delay(if (tv) NEAR_TV_MS else NEAR_MS)
        early = near
    }
    LaunchedEffect(wanted) {
        if (wanted) alive = true
        val now = numbers.clock.start()
        if (wanted) shape.show(now) else shape.hide(now)
    }
    LaunchedEffect(shape) {
        numbers.clock.run { now ->
            if (alive && shape.closed(now)) alive = false
            !shape.rests(now)
        }
    }
    if (!alive && !early) return
    val s = LocalStrings.current
    val net by vm.net.state.collectAsStateWithLifecycle()
    val stats = rememberStreamStats(vm, player, s).associate { it.key to it.value }
    val here = remember { arrayOfNulls<LayoutCoordinates>(1) }
    if (numbers.open && !LocalRootKeys.current) Held(numbers)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val margin = with(density) { Offset(side.toPx(), top.toPx()) }
    Layout(
        {
            Small(net, stats[StreamStats.KEY_FRAME_RATE].orEmpty(), Modifier.onWindowTop().clickable(null, null, role = Role.Button) { numbers.show() }.semantics { contentDescription = s.streamInfo })
            Card(vm, numbers, player, net, stats, more)
        },
        Modifier.fillMaxSize().onPlaced { here[0] = it }.drawBehind {
            if (!alive) return@drawBehind
            val now = numbers.clock.now
            val at = numbers.corner(here[0], margin, rtl) ?: return@drawBehind
            val wide = shape.width(now)
            morphShape(if (rtl) at.x else at.x - wide, at.y, wide, shape.height(now), shape.round(now), seen = shape.seen(now))
        },
    ) { measurables, constraints ->
        val stage = numbers.picture(here[0]) ?: Rect(0f, 0f, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val line = measurables[0].measure(Constraints.fixed(LINE.width.roundToPx(), LINE.height.roundToPx()))
        val most = Constraints(maxWidth = minOf(CARD.roundToPx(), (constraints.maxWidth - 2 * margin.x).toInt()).coerceAtLeast(0), maxHeight = (constraints.maxHeight - stage.top - 2 * margin.y).toInt().coerceAtLeast(0))
        val card = measurables[1].measure(most)
        layout(constraints.maxWidth, constraints.maxHeight) {
            val now = numbers.clock.start()
            if (numbers.open) shape.open(card.width.toFloat(), card.height.toFloat(), now) else shape.shrink(now)
            shape.fit(card.width.toFloat(), card.height.toFloat(), now)
            listOf(line to { t: Double -> shape.lineSeen(t) }, card to { t: Double -> shape.cardSeen(t) }).forEach { (what, seen) ->
                // (O que não está à vista também não recebe toques.)
                val mine = if (what === card) numbers.open else !numbers.open && alive
                what.placeWithLayer(0, 0) {
                    val t = numbers.clock.now
                    val at = numbers.corner(here[0], margin, rtl) ?: Offset.Zero
                    val shown = if (alive) seen(t) else if (tv) 1 / 255f else 0f
                    alpha = shown
                    translationX = if (!mine && shown <= 0f) -AWAY else if (rtl) at.x else at.x - what.width
                    translationY = at.y
                    clip = true
                    val wide = if (alive) shape.width(t) else what.width.toFloat()
                    val left = if (rtl) 0f else what.width - wide
                    this.shape = RoundWindow(left, 0f, left + wide, if (alive) shape.height(t) else what.height.toFloat(), shape.round(t))
                }
            }
        }
    }
}

/** A imagem do canal, a contar de [here]. */
private fun ChannelNumbers.picture(here: LayoutCoordinates?): Rect? =
    stage?.takeIf { it.isAttached }?.let { if (here?.isAttached == true) here.localBoundingBoxOf(it, clipBounds = false) else null }

/** O canto dela onde isto fica. */
private fun ChannelNumbers.corner(here: LayoutCoordinates?, margin: Offset, rtl: Boolean): Offset? = picture(here)?.let { Offset(if (rtl) it.left + margin.x else it.right - margin.x, it.top + margin.y) }

/** Aberto: Voltar e as teclas são dele, e tocar fora volta a pô-lo pequeno. */
@Composable
private fun Held(numbers: ChannelNumbers) {
    BackHandler { numbers.close() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val typing = remember { PopupTyping() }
    val onKey = { e: KeyEvent -> typing.onKey(numbers, numbers::close, e, rtl) }
    val desktop = LocalDesktop.current
    val focus = remember { FocusRequester() }
    Spacer(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onPress = { numbers.close() }) }.then(if (desktop == null) Modifier.onPreviewKeyEvent(onKey).focusRequester(focus).focusable() else Modifier),
    )
    if (desktop == null) return LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    DisposableEffect(desktop, rtl) {
        desktop.popup = onKey
        onDispose { if (desktop.popup === onKey) desktop.popup = null }
    }
}

/** A linha pequena: a velocidade dos últimos segundos, a de agora, e quantas imagens por segundo. */
@Composable
private fun Small(net: NetState, fps: String, modifier: Modifier) {
    val s = LocalStrings.current
    Row(modifier.padding(start = 15.dp, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Bars(net.history)
        val type = islandType(13.1f, FontWeight.SemiBold).tabular
        // (Nalgumas línguas a unidade é comprida: as letras encolhem até caber.)
        BasicText(s.netMbit(speed(net)), Modifier.weight(1f), type.copy(color = Color.White), maxLines = 1, autoSize = TextAutoSize.StepBased(type.fontSize * 0.7f, type.fontSize, 0.5.sp))
        if (fps.isNotEmpty()) Text(fps, color = Color.White.copy(alpha = 0.6f), style = islandType(12f, FontWeight.Normal).tabular.measures(fps), maxLines = 1)
    }
}

/** As medidas e os nomes dos formatos ([text]) leem-se da esquerda mesmo onde se escreve da direita: 1920×1080 ao contrário era outra coisa. */
@Composable
private fun TextStyle.measures(text: String): TextStyle =
    if (LocalLayoutDirection.current == LayoutDirection.Ltr || text.any { it in ARABIC }) this else copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Right)

private val ARABIC = '\u0590'..'\u08FF'

private fun speed(net: NetState): String = net.history.lastOrNull()?.let { "%.1f".format(it) } ?: "—"

/** Uma barra por segundo. De um para o outro mexem-se depressa e param: isto pode ficar à vista o tempo todo, e não deve gastar nada. */
@Composable
private fun Bars(history: List<Float>) {
    val now = remember(history) { FloatArray(BARS) { history.getOrElse(history.size - BARS + it) { 0f } }.let { all -> val top = (all.max() * 1.1f).coerceAtLeast(1f); FloatArray(BARS) { all[it] / top } } }
    val from = remember { FloatArray(BARS) }
    val run = remember { Animatable(1f) }
    val shown = remember { arrayOf(now) }
    LaunchedEffect(now) {
        for (i in 0 until BARS) from[i] = from[i] + (shown[0][i] - from[i]) * run.value
        shown[0] = now
        run.snapTo(0f)
        run.animateTo(1f, tween(280))
    }
    Canvas(Modifier.size(52.dp, 21.dp)) {
        val step = size.width / BARS
        val wide = step * 0.6f
        for (i in 0 until BARS) {
            val high = size.height * (0.10f + 0.90f * (from[i] + (shown[0][i] - from[i]) * run.value)).coerceIn(0f, 1f)
            val x = if (layoutDirection == LayoutDirection.Rtl) size.width - (i + 1) * step else i * step
            drawRoundRect(LINK, Offset(x, size.height - high), Size(wide, high), CornerRadius(wide / 2))
        }
    }
}

/** O cartão. */
@Composable
private fun Card(vm: AppViewModel, numbers: ChannelNumbers, player: Player, net: NetState, stats: Map<String, String>, others: @Composable () -> List<PopupButton>) {
    val s = LocalStrings.current
    val scroll = rememberScrollState()
    Slides(numbers, scroll)
    Column(
        // (Em cima fica por cima da faixa da janela: carregar nele não a arrasta.)
        (if (numbers.open) Modifier.onWindowTop() else Modifier).pointerInput(Unit) { detectTapGestures { } }.width(CARD).verticalScroll(scroll).padding(horizontal = 22.5.dp, vertical = 19.dp).focusProperties { canFocus = false },
    ) {
        if (numbers.testing) {
            Test(vm, numbers, player)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(speed(net), Modifier.alignByBaseline(), color = Color.White, style = islandType(25.5f, FontWeight.Bold).tabular, maxLines = 1)
            Text(s.netMbit("").trim(), Modifier.alignByBaseline().weight(1f), color = Color.White.copy(alpha = 0.62f), style = islandType(12.8f, FontWeight.Normal), maxLines = 1)
            Spacer(Modifier.size(7.5.dp).background(net.verdict.tone(), CircleShape))
            Text(s.netShort(net.verdict), color = net.verdict.tone(), style = islandType(12.4f, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Graph(net, numbers)
        if (net.verdict != NetVerdict.GOOD && net.verdict != NetVerdict.MEASURING) {
            Text(s.netText(net), Modifier.padding(bottom = 8.dp), color = Color.White.copy(alpha = 0.72f), style = islandType(12.4f, FontWeight.Normal), lineHeight = 1.4.em)
        }
        fun of(vararg keys: String) = keys.mapNotNull { stats[it]?.takeIf { v -> v != NOTHING } }.joinToString(" · ").ifEmpty { NOTHING }
        Line(s.pictureSection, of(StreamStats.KEY_RESOLUTION, StreamStats.KEY_FRAME_RATE))
        // (O nome do formato; o resto que se sabe dele está com os outros números.)
        Line(s.probeFormat, listOfNotNull(stats[StreamStats.KEY_VIDEO]?.substringBefore(' ')?.takeIf { it != NOTHING }, stats[StreamStats.KEY_FORMAT]?.takeIf { it != NOTHING }).joinToString(" · ").ifEmpty { NOTHING })
        Line(s.audio, of(StreamStats.KEY_AUDIO))
        Line(s.buffer, of(StreamStats.KEY_BUFFER))
        if (numbers.whole) {
            stats.forEach { (key, value) -> if (key !in SHOWN) Line(s.statsTitle(key), value) }
            Line(s.netNeeds, net.needsKbps?.let { s.netMbit(mbps(it)) } ?: NOTHING)
            Line(s.netReply, net.replyMs?.let { "$it ms" } ?: NOTHING)
            Line(s.netStops, "${net.stops}")
            if (net.link.cable || net.link.wifi) Line(s.netNetwork, s.netLink(net.link))
        }
        val prefs by vm.prefs.collectAsStateWithLifecycle()
        val more = others()
        PopupButtons(
            listOf(PopupButton(s.probeTestChannel) { numbers.testing = true }) + if (!numbers.whole) listOf(PopupButton(s.more) { numbers.whole = true }) else {
                // (Num telemóvel a linha pequena não fica à vista: é o sítio da ilha.)
                if (!LocalTablet.current && !LocalRootKeys.current) more else more + PopupButton(s.netGraph, ItvIcons.Check.takeIf { prefs.netGraph }) { vm.setPref(Prefs.Key.NET_GRAPH, !prefs.netGraph) }
            },
            numbers.choice, Modifier.padding(top = 12.dp), height = 34.dp, text = 12.4f,
        )
    }
}

/** "Testar este canal": começa sozinho, e diz o que achou. */
@Composable
private fun Test(vm: AppViewModel, numbers: ChannelNumbers, player: Player) {
    val s = LocalStrings.current
    val probe = vm.channelProbe
    val st by probe.state.collectAsStateWithLifecycle()
    fun start() {
        probe.clear()
        probe.start(player)
    }
    LaunchedEffect(Unit) { start() }
    val result = st.result
    val verdict = result?.let(StreamProbe::verdict)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        when {
            st.running || result == null && !st.unsupported -> Spinning(IslandColors.Blue, 30.dp)
            verdict?.verdict == ProbeVerdict.OK -> CardMark(ItvIcons.Check, IslandColors.Green, 30.dp)
            else -> CardMark(ItvIcons.Warning, IslandColors.Amber, 30.dp)
        }
        Text(
            if (st.unsupported) s.probeUnsupported else if (verdict != null) s.probeVerdictText(verdict) else s.probeTesting(st.second), Modifier.weight(1f), color = Color.White,
            style = islandType(14f, FontWeight.SemiBold).tabular, lineHeight = 1.32.em,
        )
    }
    if (result != null) Column(Modifier.padding(top = 10.dp)) { s.probeRows(result).forEach { (label, value) -> Line(label, value) } }
    if (!st.running) PopupButtons(listOf(PopupButton(s.probeAgain, ::start), PopupButton(s.streamInfo, { numbers.testing = false })), numbers.choice, Modifier.padding(top = 12.dp), height = 34.dp, text = 12.4f)
}

@Composable
private fun Line(label: String, value: String) = Row(Modifier.fillMaxWidth().heightIn(min = 28.5.dp).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(0.46f), color = Color.White.copy(alpha = 0.55f), style = islandType(13f, FontWeight.Normal), maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 1.2.em)
    Text(value, Modifier.weight(0.54f), color = Color.White, style = islandType(13f, FontWeight.Medium).tabular.measures(value), maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 1.2.em)
}

/** A velocidade de segundo a segundo no último minuto, e a que o canal precisa. Aberto, anda sempre. */
@Composable
private fun Graph(net: NetState, numbers: ChannelNumbers) {
    val history by rememberUpdatedState(net.history)
    val needs = net.needsKbps?.div(1_000f)
    val late = remember { Animatable(0f) }
    LaunchedEffect(net.history) {
        if (!numbers.open) return@LaunchedEffect
        late.snapTo(1f)
        late.animateTo(0f, tween(1_000, easing = LinearEasing))
    }
    val line = remember { Path() }
    val area = remember { Path() }
    Canvas(Modifier.padding(top = 10.dp, bottom = 10.dp).fillMaxWidth().size(278.dp, 72.dp).graphicsLayer { clip = true }) {
        val all = history
        val top = maxOf(all.maxOrNull() ?: 0f, needs ?: 0f, 1f) * 1.2f
        fun y(v: Float) = size.height * (1 - v / top)
        if (needs != null) drawLine(Color.White, Offset(0f, y(needs)), Offset(size.width, y(needs)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.4.dp.toPx(), 4.dp.toPx())), alpha = 0.26f)
        if (all.size < 2) return@Canvas
        val step = size.width / (SECONDS - 1)
        val right = size.width + step * late.value
        line.rewind()
        all.forEachIndexed { i, v -> (right - step * (all.lastIndex - i)).let { if (i == 0) line.moveTo(it, y(v)) else line.lineTo(it, y(v)) } }
        area.rewind()
        area.addPath(line)
        area.lineTo(right, size.height)
        area.lineTo(right - step * all.lastIndex, size.height)
        area.close()
        drawPath(area, Brush.verticalGradient(listOf(LINK.copy(alpha = 0.42f), LINK.copy(alpha = 0f))))
        drawPath(line, LINK, style = Stroke(1.95.dp.toPx(), join = StrokeJoin.Round))
    }
}

/** Com as teclas, um terço do cartão de cada vez. */
@Composable
private fun Slides(numbers: ChannelNumbers, scroll: ScrollState) {
    val scope = rememberCoroutineScope()
    DisposableEffect(scroll) {
        numbers.slide = { way -> scope.launch { scroll.animateScrollTo((scroll.value + way * scroll.viewportSize / 3f).roundToInt()) } }
        onDispose { numbers.slide = {} }
    }
    // (Outra vez aberto, do princípio.)
    if (numbers.open) LaunchedEffect(numbers.testing) { scroll.scrollTo(0) }
}

private val LINK = Color(0xFF5FB4FA)
private val LINE = DpSize(222.dp, 42.dp)
private val CARD = 322.5.dp
private val MARGIN = 20.dp
private const val BARS = 12
private const val SECONDS = 60
private const val NOTHING = "—"

/** Os que já estão nas primeiras linhas. */
private val SHOWN = setOf(StreamStats.KEY_RESOLUTION, StreamStats.KEY_FRAME_RATE, StreamStats.KEY_FORMAT, StreamStats.KEY_AUDIO, StreamStats.KEY_BUFFER)

/** Fechado o cartão, quanto tempo fica a linha pequena; e quanto se espera para o preparar. */
private const val LINGER_MS = 6_000L
private const val NEAR_MS = 1_700L
private const val NEAR_TV_MS = 700L
private const val AWAY = 16_384f

/** Isto é a imagem do canal: os números dele são no canto dela. */
@Composable
internal fun Modifier.numbersHere(): Modifier {
    val numbers = LocalMorph.current?.numbers ?: return this
    DisposableEffect(numbers) { onDispose { numbers.stage = null } }
    return onPlaced { numbers.stage = it }
}
