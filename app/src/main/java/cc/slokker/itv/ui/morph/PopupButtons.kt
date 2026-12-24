package cc.slokker.itv.ui.morph

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.playback.Island
import cc.slokker.itv.ui.island.islandType
import cc.slokker.itv.ui.loading.OpeningChoice
import kotlin.math.roundToInt

/** Um botão de um popup. [icon]: antes do nome (o visto, num que se liga e desliga). */
@Immutable
internal class PopupButton(val label: String, val icon: ImageVector?, val onClick: () -> Unit) {
    constructor(label: String, onClick: () -> Unit) : this(label, null, onClick)
}

/** Os botões de um popup: em qual se está, e a pílula branca que lá está (ver [PopupButtons]). Para o comando: [move] e [pick]. */
@Stable
internal class PopupChoice {
    val clock = FrameClock()
    val pill = SlidingPill()
    var chosen by mutableIntStateOf(0)
        private set
    var buttons: List<PopupButton> = emptyList()

    /** Onde ficou cada um. */
    var spots = emptyList<Spot>()
        private set

    /** Uma seta; false: para esse lado não há nenhum. */
    fun move(dx: Int, dy: Int): Boolean {
        val to = Island.button(spots.map { (it.left + it.width / 2).roundToInt() }, spots.map { it.top.roundToInt() }, chosen, dx, dy)
        if (to < 0) return false
        point(to)
        return true
    }

    /** O rato está por cima do botão [i], ou a seta chegou a ele. */
    fun point(i: Int) {
        if (i == chosen || i !in spots.indices) return
        chosen = i
        pill.go(spots[i], clock.start())
    }

    fun pick(i: Int = chosen) {
        val button = buttons.getOrNull(i) ?: return
        point(i)
        pill.press(clock.start())
        button.onClick()
    }

    /** Só se vê a pílula enquanto se está neles. */
    fun show(on: Boolean) = pill.show(on, clock.start())

    /** Medidos: onde ficou cada um. */
    fun settle(now: List<Spot>) {
        if (now.size == spots.size && now.indices.all { now[it].left == spots[it].left && now[it].top == spots[it].top && now[it].width == spots[it].width }) return
        spots = now
        if (now.isEmpty()) return
        chosen = chosen.coerceIn(now.indices)
        pill.go(now[chosen], clock.start(), jump = true)
    }
}

/**
 * Lado a lado (ou em mais filas, se não couberem), com a pílula branca no escolhido. [height]: a deles; carrega-se também na folga à volta.
 * [onPoint]: o rato chegou a um deles.
 */
@Composable
internal fun PopupButtons(buttons: List<PopupButton>, choice: PopupChoice, modifier: Modifier = Modifier, height: Dp = 38.dp, text: Float = 13.5f, onPoint: () -> Unit = {}) {
    val pointed by rememberUpdatedState(onPoint)
    choice.pill.still = OpeningChoice.reduceMotion(LocalContext.current)
    SideEffect { choice.buttons = buttons }
    LaunchedEffect(choice) { choice.clock.run { !choice.pill.rests(it) } }
    val label = islandType(text, FontWeight.SemiBold)
    Layout(
        {
            buttons.forEachIndexed { i, button ->
                Box(
                    Modifier.clickable(null, null) { choice.pick(i) }.focusProperties { canFocus = false }.semantics {
                        role = Role.Button
                        contentDescription = button.label
                    }.pointerInput(i) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.type != PointerEventType.Enter && (event.type != PointerEventType.Move || event.changes.first().pressed)) continue
                                choice.point(i)
                                pointed()
                            }
                        }
                    }.padding(horizontal = GAP / 2 + 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        button.icon?.let { Icon(it, null, Modifier.size(15.dp), tint = Color.White) }
                        Text(button.label, Modifier.clearAndSetSemantics { }, color = Color.White, style = label, lineHeight = 1.25.em, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        modifier.drawBehind {
            val round = CornerRadius(height.toPx() / 2)
            choice.clock.now
            // Cada um tem o seu fundo; por baixo da pílula, o preto que se vê nas letras.
            choice.spots.forEach { drawRoundRect(Color.White, Offset(it.left, it.top), Size(it.width, it.height), round, alpha = 0.13f) }
            pill(choice, MORPH_INK, BlendMode.SrcOver, 1.dp.toPx())
        }.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            pill(choice, Color.White, BlendMode.Xor, 0f)
        },
    ) { measurables, constraints ->
        val gap = GAP.roundToPx()
        val high = height.roundToPx()
        val most = constraints.maxWidth + gap
        val placed = measurables.map { it.measure(Constraints(maxWidth = most, minHeight = high + gap, maxHeight = high + gap)) }
        val xs = IntArray(placed.size)
        val ys = IntArray(placed.size)
        var x = 0
        var y = 0
        var widest = 0
        placed.forEachIndexed { i, it ->
            if (x > 0 && x + it.width > most) {
                x = 0
                y += high + gap
            }
            xs[i] = x
            ys[i] = y
            x += it.width
            widest = maxOf(widest, x)
        }
        val width = (widest - gap).coerceIn(constraints.minWidth, constraints.maxWidth)
        layout(width, y + high) {
            // (Em árabe começam à direita.)
            val left = { i: Int -> if (layoutDirection == LayoutDirection.Rtl) width - xs[i] - placed[i].width + gap / 2 else xs[i] - gap / 2 }
            choice.settle(placed.indices.map { Spot((left(it) + gap / 2).toFloat(), ys[it].toFloat(), (placed[it].width - gap).toFloat(), high.toFloat()) })
            placed.forEachIndexed { i, it -> it.place(left(i), ys[i] - gap / 2) }
        }
    }
}

private fun DrawScope.pill(choice: PopupChoice, color: Color, mode: BlendMode, inside: Float) {
    val now = choice.clock.now
    val at = choice.pill.spot(now)
    val seen = choice.pill.seen(now)
    if (seen <= 0f || at.width < 2f) return
    drawRoundRect(
        color, Offset(at.left + inside, at.top + inside), Size(at.width - 2 * inside, at.height - 2 * inside), CornerRadius(at.height / 2 - inside), alpha = seen, blendMode = mode,
    )
}

private val GAP = 8.dp
