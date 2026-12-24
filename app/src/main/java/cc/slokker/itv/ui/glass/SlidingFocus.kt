package cc.slokker.itv.ui.glass

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.Density
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.slokker.itv.ui.theme.LocalOutlineBrush
import cc.slokker.itv.ui.theme.LocalShapes
import cc.slokker.itv.ui.theme.LocalRail
import cc.slokker.itv.ui.theme.LocalPanelStyle
import cc.slokker.itv.data.Prefs
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Se há alguma coisa a mexer nos painéis (o destaque a deslizar, uma lista a rolar). O fundo do vidro só copia o vídeo
 * com tudo parado: cada cópia prende a thread de desenho da app (10–80 ms na SHIELD) e, a meio de um deslizar, via-se.
 */
object PanelMotion {
    private val active = AtomicInteger()
    @Volatile private var settledAt = 0L

    /** Corre [block] a contar como movimento. */
    suspend fun <T> track(block: suspend () -> T): T {
        active.incrementAndGet()
        try {
            return block()
        } finally {
            if (active.decrementAndGet() == 0) settledAt = SystemClock.uptimeMillis()
        }
    }

    /** Nada mexe há pelo menos [ms]. */
    fun quietFor(ms: Long) = active.get() == 0 && SystemClock.uptimeMillis() - settledAt >= ms
}

/**
 * Estado das listas dos painéis (um para cada [key]), a começar na linha [first], com as linhas de baixo e de cima preparadas antes de
 * aparecerem: sem isto, cada linha nova era composta no próprio frame em que entrava, e o scroll com o comando dava soluços na Android TV.
 * Só depois de o painel abrir: enquanto abre só se desenha, o Compose acha que há tempo de sobra, e prepará-las aí parava-o a meio.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberPanelListState(key: Any? = Unit, first: () -> Int): LazyListState {
    val cache = remember(key) { PanelListCache() }
    val state = remember(key) { LazyListState(cache, first()) }
    LaunchedEffect(cache) {
        delay(PANEL_OPENS_MS)
        // (Ainda mais um pouco, para tudo estar mesmo parado; se entretanto se anda na lista, já fazem falta.)
        withTimeoutOrNull(PANEL_OPENS_MS) { snapshotFlow { state.isScrollInProgress }.first { it } }
        cache.open = true
        // Parada, a lista só dava por isso quando andasse.
        if (!state.isScrollInProgress) state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
    }
    return state
}

/**
 * Um só destaque por baixo da lista, que desliza até à linha com foco (como na Apple TV) em vez de cada linha acender
 * e apagar o seu. [focusedKey] é a chave (do `items`) da linha com foco; só se mostra com o foco dentro da lista.
 * Com [fill], o destaque é só um fundo dessa cor por baixo da linha, sem contorno (o estilo Sombra dos painéis).
 */
@Composable
fun Modifier.slidingFocus(state: LazyListState, plate: Boolean = false, fill: Color? = null, focusedKey: () -> Any?): Modifier {
    val top = remember { Animatable(0f) }
    val height = remember { Animatable(0f) }
    var focused by remember { mutableStateOf(false) }
    val brush = LocalOutlineBrush.current
    val shape = LocalShapes.current.Row
    // With the light rail, the groups list drops its white plate too: one selector everywhere.
    val rail = LocalRail.current
    // Estilo Sombra suave: as listas que não escolhem (ex.: Definições) também levam o fundo claro em vez do contorno.
    val fill = fill ?: ShadowFocusFill.takeIf { !plate && LocalPanelStyle.current == Prefs.PanelStyles.SHADOW }
    LaunchedEffect(state) {
        var shown = false
        snapshotFlow {
            val key = focusedKey()
            val info = state.layoutInfo
            // O offset conta a partir do fim da margem de cima (contentPadding); no desenho é preciso somá-la.
            info.visibleItemsInfo.firstOrNull { it.key == key }?.let { (it.offset - info.viewportStartOffset).toFloat() to it.size.toFloat() }
        }.collect { target ->
            val (t, h) = target ?: return@collect
            if (!shown) {
                // Primeira vez: aparece já no sítio, sem vir de cima.
                top.snapTo(t)
                height.snapTo(h)
                shown = true
            } else {
                launch { PanelMotion.track { top.animateTo(t, HighlightSpring) } }
                launch { PanelMotion.track { height.animateTo(h, HighlightSpring) } }
            }
        }
    }
    // A lista a rolar também conta como movimento (o fundo do vidro espera que pare, ver [PanelMotion]).
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collectLatest { if (it) PanelMotion.track { awaitCancellation() } }
    }
    if (plate && rail == null) {
        // [plate]: a placa branca de sempre, mas a deslizar. Pinta-se por cima em "diferença" numa camada à parte:
        // o texto branco fica escuro onde a placa está (mesmo a meio do caminho) e o resto fica branco.
        return onFocusChanged { focused = it.hasFocus }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (!focused || height.value <= 0f) return@drawWithContent
                val outline = shape.createOutline(Size(size.width, height.value), layoutDirection, this)
                translate(top = top.value) { drawOutline(outline, Color.White, blendMode = BlendMode.Difference) }
            }
    }
    if (fill != null) {
        return onFocusChanged { focused = it.hasFocus }
            .clipToBounds()
            .drawWithContent {
                if (focused && height.value > 0f) {
                    val outline = shape.createOutline(Size(size.width, height.value), layoutDirection, this)
                    translate(top = top.value) { drawOutline(outline, fill) }
                }
                drawContent()
            }
    }
    return onFocusChanged { focused = it.hasFocus }
        .clipToBounds()
        .drawWithContent { if (focused) drawSlidingFocus(top.value, height.value, shape, brush, rail) else drawContent() }
}

/** O destaque que desliza: rápido o bastante para acompanhar o comando carregado, sem ressaltar. */
private val HighlightSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

/**
 * A lista desvanece nas pontas quando há mais para ver (em cima só com [top]): uma linha a meio de sair não fica
 * cortada a direito por baixo do título. Com [cutOnly], em cima só o que ficou mesmo cortado: uma linha inteira encostada ao
 * cimo fica como está.
 */
fun Modifier.fadeEdges(state: LazyListState, top: Boolean = true, cutOnly: Boolean = false) =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val h = 40.dp.toPx()
        val up = if (cutOnly) minOf(h, state.firstVisibleItemScrollOffset.toFloat()) else h
        if (top && up > 0f && state.canScrollBackward) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = up),
                size = Size(size.width, up),
                blendMode = BlendMode.DstIn,
            )
        }
        if (state.canScrollForward) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - h, endY = size.height),
                topLeft = Offset(0f, size.height - h),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/** O mesmo para uma fila na horizontal: desvanece à direita (e à esquerda) quando há mais separadores para ver. */
fun Modifier.fadeEdgesHorizontal(state: LazyListState) =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val w = 48.dp.toPx()
        // Em árabe a fila começa à direita.
        val rtl = layoutDirection == LayoutDirection.Rtl
        if (if (rtl) state.canScrollForward else state.canScrollBackward) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = w),
                size = Size(w, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
        if (if (rtl) state.canScrollBackward else state.canScrollForward) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
                topLeft = Offset(size.width - w, 0f),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/** As linhas que se deixam preparadas; nenhuma até o painel estar aberto. */
@OptIn(ExperimentalFoundationApi::class)
private class PanelListCache : LazyLayoutCacheWindow {
    var open = false

    override fun Density.calculateAheadWindow(viewport: Int): Int = if (open) 360.dp.roundToPx() else 0
    override fun Density.calculateBehindWindow(viewport: Int): Int = if (open) 160.dp.roundToPx() else 0
}

/** Quanto demora um painel a abrir. */
private const val PANEL_OPENS_MS = 600L
