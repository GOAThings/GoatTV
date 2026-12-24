package cc.slokker.itv.ui.player

import cc.slokker.itv.ui.theme.radius
import cc.slokker.itv.ui.theme.ItvShapes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.common.ChannelLogo
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.player.engine.BackupOrigin
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.tabular
import kotlinx.coroutines.delay
import kotlin.math.abs

/*
 * O que se vê enquanto o canal não dá: a sintonizar e a voltar a ligar, uma linha no topo ("Edge line"); a tentar os failovers,
 * a cadeia das fontes ao centro ("Centre stage"); o aviso de que um failover está a dar fica num canto em baixo.
 * No ecrã dividido continua a cápsula no canto (TuningPill): o centro é de todos os canais.
 */

private val StageGradient = Brush.linearGradient(listOf(Color(0xFF46B3F8), Color(0xFF7A93F8)))
private val StageBlue = Color(0xFF7A93F8)
private val StageCyan = Color(0xFF46B3F8)

/** A sombra por trás das linhas do topo: desce em curva até nada, sem uma orla onde acaba. É ela que dá leitura ao texto (sem sombra própria nas letras, que na TV se via como um bloco). */
private val TopShade = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.7f),
    0.4f to Color.Black.copy(alpha = 0.42f),
    0.75f to Color.Black.copy(alpha = 0.1f),
    1f to Color.Transparent,
)

/**
 * Uma linha de luz de [from] a [to] à altura [y], com [h] de espessura: as pontas esbatem-se (a do início só se
 * [fadeStart]; a do fim sempre) e o brilho à volta é uma oval que se apaga em todas as direções — nada de cantos.
 */
internal fun DrawScope.lightLine(from: Float, to: Float, y: Float, h: Float, fadeStart: Boolean) {
    val len = to - from
    if (len <= 0.5f) return
    val soft = (48.dp.toPx() / len).coerceAtMost(0.5f)
    val start = if (fadeStart) StageCyan.copy(alpha = 0f) else StageCyan
    val line = Brush.horizontalGradient(
        0f to start,
        soft to StageCyan,
        (1f - soft) to StageBlue,
        1f to StageBlue.copy(alpha = 0f),
        startX = from,
        endX = to,
    )
    // Sem ponta esbatida no início a oval estica-se para trás, para a luz não fugir do lado de onde a linha parte.
    val cx = if (fadeStart) from + len / 2f else from
    val rx = if (fadeStart) len / 2f else len
    val ry = 18.dp.toPx()
    val cy = y + h / 2f
    scale(scaleX = rx / ry, scaleY = 1f, pivot = Offset(cx, cy)) {
        drawCircle(
            Brush.radialGradient(
                0f to StageBlue.copy(alpha = 0.28f),
                0.4f to StageBlue.copy(alpha = 0.11f),
                1f to Color.Transparent,
                center = Offset(cx, cy),
                radius = ry,
            ),
            radius = ry,
            center = Offset(cx, cy),
        )
    }
    drawRect(line, Offset(from, y), Size(len, h))
}
private val StageDark = Color(0xFF04060C)
private val NodeFill = Color(0xFF141925)
private val Failed = Color(0xFFFF7B7B)

/** Até aparecer: numa troca rápida o canal costuma dar antes disto e o ecrã não escurece. */
private const val STAGE_DELAY_MS = 350L

/** Aparece em [STAGE_DELAY_MS] e depois num fade curto (a primeira composição conta como o início). */
@Composable
private fun rememberStageAlpha(delayMs: Long = STAGE_DELAY_MS): Float {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs)
        alpha.animateTo(1f, tween(220))
    }
    return alpha.value
}

/**
 * A sintonizar ou a voltar a ligar ("Edge line"): uma linha fina azul no topo do ecrã e uma linha de texto por baixo,
 * sem painel. A ligar, um pedaço de luz corre pela linha; à espera da próxima tentativa, a linha enche-se até ela.
 */
@Composable
internal fun BoxScope.ConnectingLine(channel: String, reconnecting: Boolean, attempt: Int, nextTryAt: Long, waitMs: Long) {
    val s = LocalStrings.current
    // A sintonizar, só aparece se demorar (numa troca rápida não pisca); a voltar a ligar, logo.
    val alpha = rememberStageAlpha(if (reconnecting) 0L else STAGE_DELAY_MS)
    val leftMs = rememberMsLeft(nextTryAt)
    val waiting = leftMs > 0 && waitMs > 0
    val run = if (waiting) {
        0f
    } else {
        val t by rememberInfiniteTransition(label = "edge").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_300, easing = FastOutSlowInEasing)),
            label = "run",
        )
        t
    }
    Box(Modifier.matchParentSize().graphicsLayer { this.alpha = alpha }) {
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            drawRect(TopShade)
            val h = 3.dp.toPx()
            drawRect(Color.White.copy(alpha = 0.12f), size = Size(size.width, h))
            val (from, to) = if (waiting) {
                0f to size.width * (1f - leftMs.toFloat() / waitMs).coerceIn(0f, 1f)
            } else {
                // Um pedaço de 22% da largura que entra pela esquerda e sai pela direita.
                val len = size.width * 0.22f
                val x = -len + (size.width + len) * run
                x.coerceAtLeast(0f) to (x + len).coerceAtMost(size.width)
            }
            lightLine(from, to, 0f, h, fadeStart = !waiting)
        }
        Row(
            Modifier.padding(start = 48.dp, top = 22.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val shadow = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold,
            )
            Text(if (reconnecting) s.reconnecting.trimEnd('…', '.') else s.tuning.trimEnd('…', '.'), style = shadow)
            if (waiting) {
                Text(s.secondsShort(((leftMs + 999) / 1_000).toInt()), style = shadow.copy(color = Color(0xFF9FB4FF), fontWeight = FontWeight.Bold).tabular)
            }
            Text(
                if (attempt > 0) s.reconnectAttempt(channel, attempt) else channel,
                style = shadow.copy(fontSize = 14.sp, fontWeight = FontWeight.Normal).tabular,
                color = ItvColors.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 420.dp),
            )
        }
    }
}

/**
 * A tentar os failovers: a cadeia das fontes num carrossel. A que se está a tentar fica ao centro; quando falha, o anel
 * dela vira um ✕, a ligação à seguinte enche-se de azul e o carrossel desliza para ela.
 */
@Composable
internal fun BoxScope.FailoverStage(channel: String, origin: BackupOrigin) {
    val s = LocalStrings.current
    val alpha = rememberStageAlpha(delayMs = 0L)
    val labels = listOf(origin.mainName) + origin.failed + origin.label + origin.rest.map { it.label }
    val active = 1 + origin.failed.size
    Box(Modifier.matchParentSize().graphicsLayer { this.alpha = alpha }.background(StageDark.copy(alpha = 0.88f))) {
        Column(Modifier.align(Alignment.Center).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(channel, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(
                "${s.backupConnecting}  ·  ${s.backupPosition(origin.position, origin.total)}",
                style = MaterialTheme.typography.bodyLarge.tabular,
                color = ItvColors.TextDim,
            )
            Spacer(Modifier.height(6.dp))
            FailoverCarousel(labels, active)
        }
    }
}

private enum class NodeState { Failed, Trying, Next }

/** As fontes em fila, a [active] ao centro; o deslize até à seguinte é uma mola, e as pontas esbatem-se. */
@Composable
private fun FailoverCarousel(labels: List<String>, active: Int) {
    val centers = remember { mutableStateMapOf<Int, Float>() }
    var width by remember { mutableIntStateOf(0) }
    val shift = remember { Animatable(0f) }
    var placed by remember { mutableStateOf(false) }
    val target = centers[active]?.let { width / 2f - it }
    LaunchedEffect(target) {
        if (target == null || width == 0) return@LaunchedEffect
        if (!placed) {
            shift.snapTo(target)
            placed = true
        } else {
            shift.animateTo(target, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow))
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width }
            .padding(vertical = 24.dp),
    ) {
        Row(
            Modifier
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .graphicsLayer {
                    translationX = shift.value
                    alpha = if (placed) 1f else 0f
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { i, label ->
                val state = when {
                    i < active -> NodeState.Failed
                    i == active -> NodeState.Trying
                    else -> NodeState.Next
                }
                // As pontas esbatem-se: cada peça pela distância ao centro (sem uma camada à parte para a máscara).
                fun edge(key: Int) = Modifier
                    .onPlaced { centers[key] = it.positionInParent().x + it.size.width / 2f }
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        val half = width / 2f
                        val from = abs((centers[key] ?: half) + shift.value - half) / half.coerceAtLeast(1f)
                        alpha = ((1f - from) / EDGE_FADE).coerceIn(0f, 1f)
                    }
                if (i > 0) ChainLink(state, edge(-i))
                ChainNode(label, state, edge(i))
            }
        }
    }
}

/** A parte de cada lado (da metade do ecrã) onde as fontes se apagam. */
private const val EDGE_FADE = 0.3f

@Composable
private fun ChainNode(label: String, state: NodeState, modifier: Modifier) {
    val shape = ItvShapes.Card
    val trying = state == NodeState.Trying
    val spec = tween<Float>(420)
    val fade by animateFloatAsState(
        when (state) {
            NodeState.Trying -> 1f
            NodeState.Failed -> 0.62f
            NodeState.Next -> 0.45f
        },
        spec,
        label = "fade",
    )
    val glowIn by animateFloatAsState(if (trying) 1f else 0f, spec, label = "glow")
    val border by animateColorAsState(
        when (state) {
            NodeState.Trying -> StageBlue
            NodeState.Failed -> Failed.copy(alpha = 0.45f)
            NodeState.Next -> Color.White.copy(alpha = 0.12f)
        },
        tween(420),
        label = "border",
    )
    // A respirar enquanto se tenta.
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "breath",
    )
    Row(
        modifier
            // Alfa por desenho, sem camada: numa camada o brilho (fora do nó) ficava cortado num quadrado enquanto acendia.
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = fade
            }
            .drawBehind { if (glowIn > 0f) glow(this, shape.radius(size, this), glowIn * breath) }
            .background(NodeFill, shape)
            .border(1.5.dp, border, shape)
            .padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        AnimatedContent(
            targetState = state,
            transitionSpec = {
                (fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium), initialScale = 0.3f))
                    .togetherWith(fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.5f))
            },
            label = "icon",
        ) { s ->
            when (s) {
                NodeState.Failed -> CrossMark(Modifier.size(17.dp).padding(1.dp))
                NodeState.Trying -> StageRing(0, 0, Modifier.size(17.dp), stroke = 2.dp)
                NodeState.Next -> StageRing(1, 1, Modifier.size(17.dp), stroke = 2.dp)
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 230.dp),
        )
    }
}

/** O brilho azul à volta do failover que se está a tentar ([strength] 0–1). */
private fun glow(scope: DrawScope, radius: Float, strength: Float) = with(scope) {
    for (i in 1..5) {
        val grow = i * 3.dp.toPx()
        drawRoundRect(
            StageBlue.copy(alpha = 0.13f / i * strength),
            topLeft = Offset(-grow, -grow),
            size = Size(size.width + 2 * grow, size.height + 2 * grow),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius + grow),
        )
    }
}

/**
 * A ligação até um nó no estado [to]: a caminho de uma que falhou fica vermelha e apagada; a caminho da que se está a
 * tentar enche-se de azul (da esquerda para a direita) e uma faísca corre por ela; até às seguintes, cinzenta.
 */
@Composable
private fun ChainLink(to: NodeState, modifier: Modifier) {
    val fill by animateFloatAsState(if (to == NodeState.Next) 0f else 1f, tween(520, easing = FastOutSlowInEasing), label = "fill")
    val red by animateFloatAsState(if (to == NodeState.Failed) 1f else 0f, tween(420), label = "red")
    val spark = if (to == NodeState.Trying) {
        val t by rememberInfiniteTransition(label = "spark").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_100, easing = FastOutSlowInEasing)),
            label = "t",
        )
        t
    } else {
        -1f
    }
    Canvas(modifier.width(64.dp).height(12.dp)) {
        val y = size.height / 2
        val h = 2.dp.toPx()
        drawLine(Color.White.copy(alpha = 0.18f), Offset(0f, y), Offset(size.width, y), h, StrokeCap.Butt)
        if (fill > 0f) {
            val lit = androidx.compose.ui.graphics.lerp(StageBlue, Failed.copy(alpha = 0.5f), red)
            drawLine(lit, Offset(0f, y), Offset(size.width * fill, y), h, StrokeCap.Butt)
        }
        if (spark >= 0f && fill >= 1f) {
            val x = size.width * spark
            val fadeEnds = (minOf(spark, 1f - spark) * 6f).coerceIn(0f, 1f)
            drawCircle(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.95f * fadeEnds), StageBlue.copy(alpha = 0.5f * fadeEnds), Color.Transparent),
                    center = Offset(x, y),
                    radius = 6.dp.toPx(),
                ),
                radius = 6.dp.toPx(),
                center = Offset(x, y),
            )
        }
    }
}

@Composable
private fun CrossMark(modifier: Modifier) {
    Canvas(modifier) {
        val w = 2.2.dp.toPx()
        val p = w
        drawLine(Failed, Offset(p, p), Offset(size.width - p, size.height - p), w, StrokeCap.Round)
        drawLine(Failed, Offset(size.width - p, p), Offset(p, size.height - p), w, StrokeCap.Round)
    }
}

/**
 * O anel do centro, no azul Goat: à espera ([leftMs] de [waitMs]) enche-se; a tentar (0) roda. [leftMs] = [waitMs] = 1
 * desenha-o vazio (o failover seguinte).
 */
@Composable
private fun StageRing(leftMs: Long, waitMs: Long, modifier: Modifier, stroke: Dp) {
    val waiting = leftMs > 0 && waitMs > 0
    val turn = if (waiting) {
        0f
    } else {
        val t by rememberInfiniteTransition(label = "stage").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1_000, easing = LinearEasing)),
            label = "turn",
        )
        t
    }
    Canvas(modifier) {
        val w = stroke.toPx()
        val inset = w / 2
        val arc = Size(size.width - w, size.height - w)
        drawArc(Color.White.copy(alpha = 0.16f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(w))
        if (waiting) {
            val fraction = (1f - leftMs.toFloat() / waitMs).coerceIn(0f, 1f)
            if (fraction > 0f && !(leftMs == 1L && waitMs == 1L)) {
                drawArc(StageGradient, -90f, 360f * fraction, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
            }
        } else {
            drawArc(StageGradient, turn - 90f, 100f, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
        }
    }
}

/**
 * "A lista X não responde. A dar da Y.": a linha no topo, como a de sintonizar, cheia e azul, com o aviso por baixo.
 * Esvazia-se da direita para a esquerda enquanto o aviso dura ([durationMs]).
 */
@Composable
internal fun SourceNotice(message: String, modifier: Modifier = Modifier, durationMs: Int = 5_000) {
    val left = remember(message) { Animatable(1f) }
    LaunchedEffect(message) { left.animateTo(0f, tween(durationMs, easing = LinearEasing)) }
    Box(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            drawRect(TopShade)
            val h = 3.dp.toPx()
            drawRect(Color.White.copy(alpha = 0.12f), size = Size(size.width, h))
            lightLine(0f, size.width * left.value, 0f, h, fadeStart = false)
        }
        Row(Modifier.padding(start = 48.dp, top = 22.dp, end = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            SwapIcon(Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                message,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Duas setas opostas (trocar de fonte). */
@Composable
private fun SwapIcon(modifier: Modifier) {
    Canvas(modifier) {
        val w = 1.8.dp.toPx()
        val u = size.width / 24f
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(Color(0xFF9FB4FF), Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), w, StrokeCap.Round)
        line(3f, 8f, 16f, 8f); line(3f, 8f, 7f, 4f); line(3f, 8f, 7f, 12f)
        line(21f, 16f, 8f, 16f); line(21f, 16f, 17f, 12f); line(21f, 16f, 17f, 20f)
    }
}
