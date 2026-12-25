package cc.slokker.itv.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.theme.ItvColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/** O que está no ecrã do telemóvel, de trás para a frente. */
private enum class Plane { BEHIND, VEIL, PAGE, CARD, PICTURE, BAR, TABS, OVER }

/** O mini-leitor: a barra, e a imagem dentro dela. */
internal object MiniSizes {
    val Height = 62.dp
    val Side = 8.dp
    val Inside = 8.dp
    val Picture = 84.dp
    val PictureHeight = 47.dp
}

/**
 * O ecrã do telemóvel: a página onde se está ([behind]) e, com um canal a dar ([video]), a imagem dele ([picture]), que é sempre a mesma vista: em grande ([big])
 * tem por baixo a página do canal ([page]); pequena, está no mini-leitor ([bar] é o que se lê nele), por cima dos separadores ([tabs]). De uma para a outra
 * vai com o dedo (ver [PhonePull]): as duas páginas já estão escritas, e a que se vai ver só se desenha por trás. [over] é o que se abre por cima da página. Em
 * ecrã inteiro ([full]) só está a imagem, e o resto fica como estava. [two]: dois canais, um por cima do outro; [tallest]: a altura que a imagem pode ter.
 */
@Composable
internal fun PhoneStage(
    pull: PhonePull, video: Boolean, big: Boolean, full: Boolean, two: Boolean, tallest: Dp, arrived: (small: Boolean) -> Unit, modifier: Modifier,
    behind: @Composable () -> Unit, page: @Composable () -> Unit, picture: @Composable () -> Unit, bar: @Composable () -> Unit, tabs: @Composable () -> Unit, over: @Composable () -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val status = WindowInsets.statusBars
    val corners = Corners.player
    val still = OpeningChoice.reduceMotion(LocalContext.current)
    SideEffect {
        pull.reduce(still)
        pull.follow(video, small = !big)
    }
    // (A janela ficou larga, com o desenho dos tablets: se voltar a este, a imagem está logo no sítio.)
    DisposableEffect(pull) { onDispose { pull.follow(video = false, small = true) } }
    val arrive by rememberUpdatedState(arrived)
    LaunchedEffect(pull) { pull.moves { arrive(it) } }
    LaunchedEffect(pull) { snapshotFlow { pull.near }.collectLatest { near -> if (near) do delay(CALM_MS) while (!pull.calm()) } }
    val hold = Modifier.pointerInput(Unit) { }
    Layout(
        listOf(
            behind, { Spacer(hold.fillMaxSize().drawBehind { drawRect(ItvColors.Background, alpha = pull.page) }) }, page, { Spacer(Modifier.background(PhoneColors.MiniPlayer)) }, picture, bar, tabs, over,
        ),
        modifier.then(if (full) Modifier else Modifier.imePadding()).pulls(pull, rtl) { pull.settle { arrive(it) } },
    ) { all, constraints ->
        fun of(plane: Plane): List<Measurable> = all[plane.ordinal]
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val wide = width.toFloat()
        if (full) {
            val whole = Rect(0f, 0f, wide, height.toFloat())
            pull.lay(PhonePull.Places(true, whole, whole.away(), Rect.Zero))
            val shown = of(Plane.PICTURE).map { it.measure(Constraints.fixed(width, height)) }
            return@Layout layout(width, height) { shown.forEach { it.placeWithLayer(0, 0) { pull.run { place(two = false, LYING_ROUND.toPx()) } } } }
        }
        val top = status.getTop(this)
        val tabRow = of(Plane.TABS).map { it.measure(Constraints(maxWidth = width)) }
        val floor = height - (tabRow.maxOfOrNull { it.height } ?: 0)
        val tall = minOf(wide * (if (two) 9f / 8 else 9f / 16), tallest.toPx()).roundToInt()
        val side = MiniSizes.Side.toPx()
        val strip = Rect(side, floor - side - MiniSizes.Height.toPx(), wide - side, floor - side)
        val mini = Size(MiniSizes.Picture.toPx(), MiniSizes.PictureHeight.toPx())
        val inside = MiniSizes.Inside.toPx()
        val small = Rect(Offset(if (rtl) strip.right - inside - mini.width else strip.left + inside, strip.center.y - mini.height / 2), mini)
        pull.lay(PhonePull.Places(false, Rect(0f, top.toFloat(), wide, (top + tall).toFloat()), small, strip))
        val under = top + tall
        fun List<Measurable>.fill(height: Int, width: Int = constraints.maxWidth): List<Placeable> = map { it.measure(Constraints.fixed(width.coerceAtLeast(0), height.coerceAtLeast(0))) }
        val back = of(Plane.BEHIND).fill(height - top)
        val overTop = if (video && big) under else top
        val above = of(Plane.OVER).fill(height - overTop)
        val veil = of(Plane.VEIL).fill(height)
        val beneath = of(Plane.PAGE).fill(height - under)
        val stripHeight = strip.height.roundToInt()
        val card = of(Plane.CARD).fill(stripHeight, strip.width.roundToInt())
        val words = of(Plane.BAR).fill(stripHeight, strip.width.roundToInt())
        val shown = of(Plane.PICTURE).fill(tall)
        val round = corners.miniPicture.topStart.toPx(mini, this)
        layout(width, height) {
            val near = pull.near
            if (!video || !big || near) {
                back.forEach {
                    it.placeWithLayer(0, top) {
                        if (!video) return@placeWithLayer
                        scaleX = pull.behind
                        scaleY = scaleX
                    }
                }
            }
            if (video) {
                if (if (near) !pull.pageGone else big) {
                    if (near) veil.forEach { it.place(0, 0) }
                    beneath.forEach {
                        it.placeWithLayer(0, under) {
                            alpha = pull.words
                            translationY = pull.under
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        }
                    }
                }
                val barSeen = if (near) pull.barSeen else !big
                if (barSeen) {
                    card.forEach {
                        it.placeWithLayer(strip.left.roundToInt(), strip.top.roundToInt()) {
                            alpha = pull.bar
                            translationY = pull.above
                            shadowElevation = 16.dp.toPx()
                            shape = corners.miniBar
                            clip = true
                        }
                    }
                }
                shown.forEach { it.placeWithLayer(0, top) { pull.run { place(two, round) } } }
                if (barSeen) {
                    words.forEach {
                        it.placeWithLayer(strip.left.roundToInt(), strip.top.roundToInt()) {
                            alpha = pull.bar
                            translationY = pull.above
                            shape = corners.miniBar
                            clip = true
                        }
                    }
                }
            }
            tabRow.forEach { it.place(0, floor) }
            above.forEach { it.place(0, overTop) }
        }
    }
}

/** Deitado, para onde a imagem vai com o dedo: para baixo, e um pouco mais pequena. (Sai do ecrã inteiro a um quarto do caminho.) */
private fun Rect.away(): Rect {
    val less = Size(width * 0.6f, height * 0.6f)
    return Rect(Offset(center.x - less.width / 2, center.y + height * 0.8f - less.height / 2), less)
}

/** Os cantos da imagem deitada, se o dedo a levasse até ao fim. */
private val LYING_ROUND = 64.dp

/** Quanto a página escondida fica no ecrã depois de um toque que não puxou nada. */
private const val CALM_MS = 400L
