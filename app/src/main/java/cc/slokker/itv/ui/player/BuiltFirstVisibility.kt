package cc.slokker.itv.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Como o AnimatedVisibility (aparecer com fade e a deslizar [slide] da largura; 0 = só o fade), mas o conteúdo
 * constrói-se primeiro, invisível, e a entrada só começa dois frames depois. Com o AnimatedVisibility a animação começava no
 * frame em que ele se constrói, e o relógio dela saltava para o fim (o painel aparecia de repente em vez de deslizar). As listas
 * enchem-se aos poucos, nesses frames e nos primeiros da entrada ([fillsUp]).
 */
@Composable
internal fun BuiltFirstVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    slide: Float,
    content: @Composable () -> Unit,
) {
    var mounted by remember { mutableStateOf(visible) }
    // 0 = fora (invisível e deslocado), 1 = no sítio.
    val progress = remember { Animatable(if (visible) 1f else 0f) }
    LaunchedEffect(visible) {
        if (visible) {
            if (!mounted) {
                progress.snapTo(0f)
                mounted = true
                // O frame em que o painel se compõe e mede (o pesado) passa com ele invisível.
                withFrameNanos { }
                withFrameNanos { }
            }
            progress.animateTo(1f, tween(ENTER_MS, easing = FastOutSlowInEasing))
        } else {
            progress.animateTo(0f, tween(EXIT_MS, easing = FastOutLinearInEasing))
            mounted = false
        }
    }
    if (mounted) {
        Box(
            modifier.graphicsLayer {
                alpha = progress.value
                if (slide != 0f) translationX = (1f - progress.value) * size.width * slide
            },
        ) { content() }
    }
}

/**
 * Uma lista que se compõe aos poucos: em cada frame mais um bocado dela ([step]), até encher o sítio que tem ([across]: para o lado). Todas as
 * linhas no frame em que o painel abre eram 6 ou 7 ecrãs perdidos na SHIELD; assim cada frame leva duas, e quando o painel começa a ver-se já
 * lá estão todas.
 */
@Composable
internal fun Modifier.fillsUp(step: Dp, across: Boolean = false): Modifier {
    val px = with(LocalDensity.current) { step.roundToPx() }
    var shown by remember { mutableIntStateOf(px) }
    val all = remember { intArrayOf(Int.MAX_VALUE) }
    LaunchedEffect(Unit) {
        while (shown < all[0]) {
            withFrameNanos { }
            shown += px
        }
    }
    return layout { measurable, constraints ->
        all[0] = if (across) constraints.maxWidth else constraints.maxHeight
        val part = if (across) {
            constraints.copy(minWidth = 0, maxWidth = minOf(constraints.maxWidth, shown))
        } else {
            constraints.copy(minHeight = 0, maxHeight = minOf(constraints.maxHeight, shown))
        }
        val placeable = measurable.measure(part)
        layout(maxOf(placeable.width, constraints.minWidth), maxOf(placeable.height, constraints.minHeight)) { placeable.placeRelative(0, 0) }
    }
}

/** Duas linhas de uma lista dos painéis, e o que se espera até preparar o que ainda não se vê (já nada se mexe). */
internal val TWO_ROWS = 96.dp
internal const val AHEAD_MS = 700L

/** A entrada (fade e deslize juntos) e a saída dos painéis. */
private const val ENTER_MS = 240
private const val EXIT_MS = 180
