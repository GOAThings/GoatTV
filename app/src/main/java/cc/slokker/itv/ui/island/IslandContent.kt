package cc.slokker.itv.ui.island

import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.player.HudLogo
import cc.slokker.itv.ui.tablet.onWindowTop
import cc.slokker.itv.ui.theme.ItvShapes
import cc.slokker.itv.ui.theme.tabular
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** A altura da ilha com uma linha, a das pequenas, e a largura do cartão. */
internal val ISLAND_LINE = 56.dp
internal val ISLAND_SMALL = 30.dp
internal val ISLAND_CARD = 420.dp


private val Dim = Color.White.copy(alpha = 0.62f)
private val Track = Color.White.copy(alpha = 0.16f)
private val Shaded = Color.White.copy(alpha = 0.5f)
private val Plate = Color(0xFF1D1F26)
private val ButtonFill = Color.White.copy(alpha = 0.13f)
private val Dark = Color(0xFF0B0C10)

/**
 * O que a ilha diz em grande: uma linha ou, com botões ou mais texto, um cartão. [step]: o que já está composto (0 só os textos, que dão o
 * tamanho; 1 também o canal ou o símbolo; 2 tudo), para não ir tudo no mesmo frame. [pop]: quanto do sinal já saltou (lê-se só ao desenhar).
 * [pull]: quanto o anel ou o sinal anda para ficar encostado à ponta da forma, enquanto ela muda de largura. [onPlaced]: onde ficou cada botão (qual,
 * o meio e o cimo dele).
 */
@Composable
internal fun IslandBig(
    part: IslandPart, logos: Boolean, fit: IslandFit, step: Int, choice: () -> Int, onPlaced: (Int, Int, Int) -> Unit, onLogo: (LayoutCoordinates) -> Unit, pop: () -> Float,
    pull: () -> Float,
) {
    when {
        part.panel != null -> part.panel.content(IslandInk(logos, fit, step, onLogo))
        part.card == null -> Line(part, logos, fit, step, onLogo, pop, pull = pull)
        else -> Card(part, part.card, logos, fit, step, choice, onPlaced, onLogo, pop)
    }
}

/** Como a ilha escreve, para um painel ([IslandPanel]) escrever da mesma maneira. */
internal class IslandInk(private val logos: Boolean, private val fit: IslandFit, private val step: Int, private val onLogo: (LayoutCoordinates) -> Unit) {
    /** Uma linha dela, a toda a largura do painel; [color]: a da segunda, que pode ter até [lines]. */
    @Composable
    fun Line(part: IslandPart, color: Color? = null, lines: Int = 1) = Line(part, logos, fit, step, onLogo, { 1f }, color ?: Dim, lines, whole = true)
}

/** As medidas de um mosaico na ilha. */
internal object IslandTile {
    const val WIDTH = 82f
    const val HEIGHT = 56f
    const val RADIUS = 16f
}

/** No tema "ao lado da imagem", os canais na ilha têm o mesmo mosaico de cor que na lista ([tiles]). */
@Stable
internal interface IslandTiles {
    /** Conta os que chegaram: quem desenha volta a desenhar. */
    val painted: Int

    /** Este vai ver-se. */
    fun want(channel: Channel)
    operator fun get(channel: Channel): ImageBitmap?
}

internal val LocalIslandTiles = staticCompositionLocalOf<IslandTiles?> { null }

/** Os textos de [part] e as letras deles, para os medir antes (ver [IslandHost.warm]). [base]: a letra de onde saem as da ilha. */
internal fun islandTexts(part: IslandPart, base: TextStyle): List<Pair<String, TextStyle>> {
    val card = part.card
    return listOfNotNull(
        part.digits?.let { it to base.at(25, FontWeight.Bold).tabular },
        part.lead?.let { it to base.at(14, FontWeight.SemiBold).tabular },
        part.title to if (card != null) base.at(if (part.sub != null) 16 else 15, FontWeight.Bold).tabular else base.at(14, FontWeight.SemiBold).let { if (part.sub != null || part.lead != null) it.tabular else it },
        part.sub?.let { it to base.at(12, FontWeight.Normal).tabular },
        part.wait?.let { it to base.at(12, FontWeight.Normal).tabular },
        card?.text?.let { it to base.at(12, FontWeight.Normal).tabular },
    ) + card?.points.orEmpty().map { it to base.at(12, FontWeight.Normal) } + card?.buttons.orEmpty().map { it.label to base.at(13, FontWeight.SemiBold) }
}

/** Uma linha: o canal, o símbolo ou os algarismos, o texto (duas linhas), e o anel ou o sinal. */
@Composable
private fun Line(
    part: IslandPart, logos: Boolean, fit: IslandFit, step: Int, onLogo: (LayoutCoordinates) -> Unit, pop: () -> Float, subColor: Color = Dim, subLines: Int = 1, whole: Boolean = false,
    pull: () -> Float = { 0f },
) {
    val logo = part.channel?.takeIf { logos }
    Row(
        Modifier
            .widthIn(max = fit.line)
            .heightIn(min = ISLAND_LINE)
            .padding(start = if (logo != null && part.digits == null) 9.dp else 12.dp, end = if (part.end != null) 14.dp else 26.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        part.digits?.let {
            Text(it, Modifier.padding(start = 10.dp, end = 3.dp), color = Color.White, maxLines = 1, style = type(25, FontWeight.Bold).tabular)
        }
        if (logo != null) Logo(logo, 56.dp, step >= 1, onLogo) else part.icon?.let { if (part.progress != null) Filling(it, part.iconColor, part.progress) else Mark(it, part.iconColor, step >= 1) }
        Column(
            // Sem nada à esquerda o texto não encosta à curva.
            Modifier.weight(1f, fill = whole).padding(start = if (logo == null && part.icon == null && part.digits == null) 12.dp else 0.dp, end = if (part.end != null && !whole) 8.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val title = type(14, FontWeight.SemiBold)
            when {
                part.lead != null -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(part.lead, color = Dim, maxLines = 1, style = title.tabular)
                    Text(part.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = title.tabular)
                }
                part.sub == null && part.wait == null -> Sentence(part.title, title, most = fit.line - SENTENCE_SIDES)
                else -> Text(part.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = title.tabular)
            }
            val words = type(12, FontWeight.Normal).tabular
            if (part.wait != null) Waiting(part.wait, part.waiting, words) { part.sub?.let { Text(it, color = subColor, maxLines = 1, overflow = TextOverflow.Ellipsis, style = words) } }
            else part.sub?.let { Text(it, color = subColor, maxLines = subLines, overflow = TextOverflow.Ellipsis, style = words) }
        }
        part.end?.let { Box(Modifier.pulled(LocalLayoutDirection.current == LayoutDirection.Rtl, pull)) { End(it, step >= 2, pop) } }
    }
}

/** Anda com a ponta da forma ([pull], para trás ou para a frente do sítio dele). Por cima das palavras, se elas ainda lá não cabem. */
private fun Modifier.pulled(rtl: Boolean, pull: () -> Float): Modifier = graphicsLayer { translationX = pull() * if (rtl) -1 else 1 }.drawBehind {
    if (pull() >= 0) return@drawBehind
    val soft = 12.dp.toPx()
    val far = 14.dp.toPx()
    val left = if (rtl) -far else -soft
    val wide = size.width + soft + far
    val part = soft / wide
    val hide = if (rtl) arrayOf(0f to Color.Black, 1 - part to Color.Black, 1f to Color.Transparent) else arrayOf(0f to Color.Transparent, part to Color.Black, 1f to Color.Black)
    drawRect(Brush.horizontalGradient(*hide, startX = left, endX = left + wide), Offset(left, -soft), Size(wide, size.height + 2 * soft))
}

/** Uma linha que, enquanto se espera ([on]), diz [text] com uma luz a passar, e depois o que lá estava ([then]). Estão lá sempre as duas: o tamanho é um só. */
@Composable
private fun Waiting(text: String, on: Boolean, style: TextStyle, then: @Composable () -> Unit) {
    val seen = animateFloatAsState(if (on) 1f else 0f, tween(260), label = "wait")
    val slide = with(LocalDensity.current) { 6.dp.toPx() }
    Box {
        Box(Modifier.graphicsLayer {
            alpha = 1 - seen.value
            translationY = -slide * seen.value
        }) { then() }
        // (Só anda enquanto se vê.)
        val light = if (on || seen.value > 0f) rememberInfiniteTransition(label = "light").animateFloat(-0.3f, 1.3f, infiniteRepeatable(tween(1_500, easing = LinearEasing)), label = "light") else null
        Text(
            text, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style,
            modifier = Modifier
                .graphicsLayer {
                    alpha = seen.value
                    translationY = slide * (1 - seen.value)
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    val at = (light?.value ?: 0f).let { if (layoutDirection == LayoutDirection.Rtl) 1 - it else it } * size.width
                    val wide = size.width * 0.34f
                    drawRect(Brush.horizontalGradient(listOf(Shaded, Color.White, Shaded), at - wide, at + wide), blendMode = BlendMode.DstIn)
                },
        )
    }
}

/** Uma frase: numa linha ou, se for comprida, em duas do mesmo tamanho (a ilha fica só com a largura delas). */
@Composable
private fun Sentence(text: String, style: TextStyle, most: Dp) {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val width = remember(text, style, density) {
        val one = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
        val widest = with(density) { most.roundToPx() }
        if (one <= widest) return@remember null
        var low = one / 2
        var high = widest
        repeat(6) {
            val middle = (low + high) / 2
            if (measurer.measure(text, style, constraints = Constraints(maxWidth = middle)).lineCount <= 2) high = middle else low = middle
        }
        with(density) { high.toDp() }
    }
    Text(text, if (width == null) Modifier else Modifier.width(width).padding(vertical = 8.dp), color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis, style = style)
}

/** O cartão: em cima o canal ou o símbolo com o título, por baixo o texto e os botões. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Card(
    part: IslandPart, card: IslandCard, logos: Boolean, fit: IslandFit, step: Int, choice: () -> Int, onPlaced: (Int, Int, Int) -> Unit, onLogo: (LayoutCoordinates) -> Unit,
    pop: () -> Float,
) {
    Column(Modifier.width(ISLAND_CARD).padding(start = 18.dp, end = 18.dp, top = 17.dp, bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            val logo = part.channel?.takeIf { logos }
            if (logo != null) Logo(logo, 64.dp, step >= 1, onLogo) else part.icon?.let { Mark(it, part.iconColor, step >= 1) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                part.sub?.let { Text(it, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis, style = type(12, FontWeight.Normal).tabular) }
                Text(part.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, style = type(if (part.sub != null) 16 else 15, FontWeight.Bold).tabular)
                card.text?.let { Text(it, Modifier.padding(top = 1.dp), color = Dim, style = type(12, FontWeight.Normal).tabular) }
            }
            part.end?.let { End(it, step >= 2, pop) }
        }
        if (card.points.isNotEmpty()) Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            card.points.forEach { point ->
                Row {
                    Spacer(Modifier.padding(top = 6.dp, end = 10.dp).size(4.dp).background(Dim, ItvShapes.Capsule))
                    Text(point, color = Color.White.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = type(12, FontWeight.Normal))
                }
            }
        }
        if (card.buttons.isNotEmpty()) FlowRow(
            Modifier.padding(top = 14.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            card.buttons.forEachIndexed { i, button ->
                val place = Modifier.onPlaced { onPlaced(i, it.positionInParent().x.roundToInt() + it.size.width / 2, it.positionInParent().y.roundToInt()) }
                CardButton(button.label, { choice() == i }, place, button.onClick.takeIf { fit.touch })
            }
        }
    }
}

/** Um botão: em cápsula, branco o escolhido (sem comando, o primeiro). [onTouch]: carrega-se com o dedo ou o rato. */
@Composable
private fun CardButton(label: String, chosen: () -> Boolean, modifier: Modifier, onTouch: (() -> Unit)?) {
    val on by remember(chosen) { derivedStateOf(chosen) }
    val lit = animateFloatAsState(if (on) 1f else 0f, tween(120), label = "button")
    Box(
        modifier
            .then(if (onTouch == null) Modifier.heightIn(min = 33.dp) else Modifier.onWindowTop().heightIn(min = 40.dp))
            .clip(ItvShapes.Player.IslandButton)
            .then(if (onTouch == null) Modifier else Modifier.clickable(onClick = onTouch))
            .drawBehind { drawRect(lerp(ButtonFill, Color.White, lit.value)) }
            .padding(horizontal = 16.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = type(13, FontWeight.SemiBold), color = { lerp(Color.White, Dark, lit.value) })
    }
}

/** Uma pequena: um ponto (a gravar, a pulsar) ou um símbolo, e o texto dela, que se volta a ler de segundo a segundo. */
@Composable
internal fun IslandSmallContent(small: IslandSmall) {
    val second = produceState(0) {
        while (true) {
            delay(1_000 - System.currentTimeMillis() % 1_000)
            value++
        }
    }
    // A cada segundo, e logo que mude o que ela lê (quanto se está atrás do direto).
    val text by remember(small) {
        derivedStateOf {
            second.value
            small.text()
        }
    }
    Row(
        Modifier.height(ISLAND_SMALL).padding(start = 10.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (small.icon == null) {
            val pulse = rememberInfiniteTransition(label = "dot").animateFloat(0.45f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
            Spacer(Modifier.size(9.dp).graphicsLayer { alpha = pulse.value }.background(small.color, ItvShapes.Capsule))
        } else {
            Icon(small.icon, contentDescription = null, modifier = Modifier.size(15.dp), tint = small.color)
        }
        Text(text, color = Color.White, maxLines = 1, style = type(12, FontWeight.SemiBold).tabular)
    }
}

/** O logótipo do canal, na placa escura; sem ele, as iniciais. Até ser a vez dele ([ready]) só guarda o lugar. */
@Composable
private fun Logo(channel: Channel, width: Dp, ready: Boolean, onLogo: (LayoutCoordinates) -> Unit) {
    LocalIslandTiles.current?.let { return Tile(channel, it, onLogo) }
    Box(Modifier.size(width, 38.dp).background(Plate, ItvShapes.Player.IslandLogo), contentAlignment = Alignment.Center) {
        if (ready) HudLogo(channel, Modifier.size(width - 6.dp, 32.dp), margin = DpSize(8.dp, 5.dp))
    }
}

/** O mosaico do canal, como nas listas novas. Enquanto um vem a voar de lá ([IslandHost.arrival]), é esse que se vê. */
@Composable
private fun Tile(channel: Channel, tiles: IslandTiles, onLogo: (LayoutCoordinates) -> Unit) {
    val host = LocalIsland.current ?: return
    LaunchedEffect(channel.key, tiles) { tiles.want(channel) }
    Spacer(
        Modifier.size(ISLAND_TILE).onPlaced(onLogo).drawBehind {
            tiles.painted
            if (host.arrival != null) return@drawBehind
            val image = host.landed?.takeIf { it.channel.key == channel.key }?.tile ?: tiles[channel]
            if (image == null) drawRoundRect(Plate, cornerRadius = CornerRadius(size.height * IslandTile.RADIUS / IslandTile.HEIGHT))
            else drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
        },
    )
}

/** Um mosaico na ilha: a forma dos das listas ([IslandTile.WIDTH] por [IslandTile.HEIGHT]). */
internal val ISLAND_TILE = DpSize(56.dp, 38.dp)

/** Um símbolo na sua cor, por cima de um fundo leve dela. */
@Composable
private fun Mark(icon: ImageVector, color: Color, ready: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.size(32.dp).background(color.copy(alpha = 0.14f), ItvShapes.Player.IslandMark), contentAlignment = Alignment.Center) {
        if (ready) Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = color)
    }
}

/** Um símbolo dentro de um anel que se enche. */
@Composable
private fun Filling(icon: ImageVector, color: Color, progress: Float) {
    val seen = animateFloatAsState(progress, tween(300, easing = LinearEasing), label = "progress")
    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) { ring(color, 360f * seen.value.coerceIn(0f, 1f)) }
        Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp), tint = color)
    }
}

@Composable
private fun End(end: IslandEnd, ready: Boolean, pop: () -> Float) = when (end) {
    is IslandEnd.Turning -> if (ready) TurningRing(end.color, end.closed) else Spacer(Modifier.size(RING))
    is IslandEnd.Countdown -> if (ready) CountdownRing(end) else Spacer(Modifier.size(RING))
    // O sinal salta para o lugar, a rodar um pouco.
    is IslandEnd.Mark -> Mark(
        end.icon, end.color, ready,
        Modifier.graphicsLayer {
            val p = pop()
            scaleX = p.coerceAtLeast(0f)
            scaleY = scaleX
            rotationZ = (1f - p) * -50f
        },
    )
}

/** Um pedaço de anel às voltas (só a camada roda: não se volta a desenhar); quando abre, fecha-se. */
@Composable
internal fun TurningRing(color: Color, closed: Boolean = false) {
    val turn = rememberInfiniteTransition(label = "ring").animateFloat(0f, 360f, infiniteRepeatable(tween(1_090, easing = LinearEasing)), label = "turn")
    val sweep = animateFloatAsState(if (closed) 360f else 104f, tween(280), label = "sweep")
    Canvas(Modifier.size(RING).graphicsLayer { rotationZ = turn.value }) { ring(color, sweep.value) }
}

/** O anel que se enche até à próxima tentativa, com os segundos no meio; chegada a hora, roda. */
@Composable
private fun CountdownRing(end: IslandEnd.Countdown) {
    val left = remember(end.at) { mutableLongStateOf((end.at - SystemClock.elapsedRealtime()).coerceAtLeast(0)) }
    LaunchedEffect(end.at) {
        while (left.longValue > 0) withFrameMillis { left.longValue = (end.at - SystemClock.elapsedRealtime()).coerceAtLeast(0) }
    }
    val seconds by remember(end.at) { derivedStateOf { (left.longValue + 999) / 1_000 } }
    if (seconds == 0L) return TurningRing(end.color, closed = false)
    Box(Modifier.size(RING), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) { ring(end.color, 360f * (1f - left.longValue.toFloat() / end.total.coerceAtLeast(1)).coerceIn(0f, 1f)) }
        Text(seconds.toString(), color = Color.White, maxLines = 1, style = type(if (seconds < 100) 12 else 9, FontWeight.Bold).tabular)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.ring(color: Color, sweep: Float) {
    val w = 2.5.dp.toPx()
    val at = Offset(w / 2, w / 2)
    val arc = Size(size.width - w, size.height - w)
    drawArc(Track, 0f, 360f, false, at, arc, style = Stroke(w))
    if (sweep > 0f) drawArc(color, -90f, sweep, false, at, arc, style = Stroke(w, cap = StrokeCap.Round))
}

@Composable
internal fun islandType(size: Float, weight: FontWeight): TextStyle = MaterialTheme.typography.titleSmall.at(size, weight)

@Composable
private fun type(size: Int, weight: FontWeight): TextStyle = islandType(size.toFloat(), weight)

private fun TextStyle.at(size: Int, weight: FontWeight) = at(size.toFloat(), weight)

private fun TextStyle.at(size: Float, weight: FontWeight) = copy(fontSize = size.sp, lineHeight = (size * 1.25f).sp, fontWeight = weight, shadow = null)

private val RING = 30.dp

/** O que uma linha gasta à volta de uma frase: o símbolo e as folgas. */
private val SENTENCE_SIDES = 12.dp + 32.dp + 13.dp + 26.dp
