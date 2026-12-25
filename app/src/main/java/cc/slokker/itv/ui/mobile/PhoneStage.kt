package cc.slokker.itv.ui.mobile

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.slokker.itv.ui.glass.behindGlass
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.morph.PhoneMenu
import cc.slokker.itv.ui.theme.ItvColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/** O que está no ecrã do telemóvel, de trás para a frente. */
private enum class Plane { UNDER, CARD, PICTURE, BAR, TABS, OVER }

/** As páginas, por trás de tudo: a de trás, o fundo da do canal, e o que está escrito nela. */
private enum class Page { BEHIND, VEIL, WORDS }

/** A imagem dentro do mini-leitor: a mesma folga de cima, de baixo e do lado, e os cantos dela. */
internal object MiniSizes {
    val Edge = 7.dp
    val Round = 17.dp
}

/**
 * O ecrã do telemóvel: a página onde se está ([behind]) e, com um canal a dar ([video]), a imagem dele ([picture]), que é sempre a mesma vista: em grande ([big])
 * tem por baixo a página do canal ([page]); pequena, está no mini-leitor ([bar] é o que se lê nele), junto do [menu] ([tabs]), que é de vidro ([glass]) e
 * encolhe a ler a página. De uma para a outra vai com o dedo (ver [PhonePull]): as duas páginas já estão escritas, e a que se vai ver só se desenha por trás. [over] é o que se abre por cima da página. Em
 * ecrã inteiro ([full]) só está a imagem, e o resto fica como estava. [two]: dois canais, um por cima do outro; [tallest]: a altura que a imagem pode ter.
 */
@Composable
internal fun PhoneStage(
    pull: PhonePull, menu: PhoneMenuState, glass: MenuGlass, video: Boolean, big: Boolean, full: Boolean, two: Boolean, tallest: Dp, arrived: (small: Boolean) -> Unit, modifier: Modifier,
    behind: @Composable () -> Unit, page: @Composable () -> Unit, picture: @Composable () -> Unit, bar: @Composable () -> Unit, tabs: @Composable () -> Unit, over: @Composable () -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val status = WindowInsets.statusBars
    val still = OpeningChoice.reduceMotion(LocalContext.current)
    SideEffect {
        pull.reduce(still)
        menu.reduce(still)
        pull.follow(video, small = !big)
    }
    // (A janela ficou larga, com o desenho dos tablets: se voltar a este, a imagem está logo no sítio.)
    DisposableEffect(pull) { onDispose { pull.follow(video = false, small = true) } }
    val arrive by rememberUpdatedState(arrived)
    LaunchedEffect(pull) { pull.moves { arrive(it) } }
    LaunchedEffect(pull) { snapshotFlow { pull.near }.collectLatest { near -> if (near) do delay(CALM_MS) while (!pull.calm()) } }
    val hold = Modifier.pointerInput(Unit) { }
    val bars = WindowInsets.navigationBars
    val typing = WindowInsets.ime
    // De cima para baixo: onde a imagem em grande começa, e a altura dela.
    fun Density.top() = status.getTop(this)
    fun Density.tall(width: Int) = minOf(width * (if (two) 9f / 8 else 9f / 16), tallest.toPx()).roundToInt()
    Layout(
        listOf(
            {
                Pages(
                    pull, video, big, { top() }, { tall(it) }, Modifier.nestedScroll(menu.reads).behindGlass(glass.page), behind,
                    { Spacer(hold.fillMaxSize().drawBehind { drawRect(ItvColors.Background, alpha = pull.page) }) }, page,
                )
            },
            {
                Spacer(
                    Modifier.drawBehind {
                        menu.rolled
                        glass.run { player(menu.playerRound, on = menu.player.topLeft + Offset(0f, pull.above)) }
                    },
                )
            },
            picture, bar, tabs, over,
        ),
        modifier.then(if (full) Modifier else Modifier.imePadding()).pulls(pull, rtl) { arrive(it) },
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
        val top = top()
        val tall = tall(width)
        // (O teclado tapa o menu: a página é que acaba por cima dele.)
        val foot = maxOf(PhoneMenu.BOTTOM.dp.toPx(), bars.getBottom(this) + 8.dp.toPx())
        menu.place(width, height + typing.getBottom(this) - foot, rtl, this)
        val strip = menu.player
        val edge = MiniSizes.Edge.toPx()
        val mini = Size((strip.height - 2 * edge) * 16 / 9, strip.height - 2 * edge)
        val small = Rect(Offset(if (rtl) strip.right - edge - mini.width else strip.left + edge, strip.center.y - mini.height / 2), mini)
        pull.lay(PhonePull.Places(false, Rect(0f, top.toFloat(), wide, (top + tall).toFloat()), small, strip))
        val under = top + tall
        fun List<Measurable>.fill(height: Int, width: Int = constraints.maxWidth): List<Placeable> = map { it.measure(Constraints.fixed(width.coerceAtLeast(0), height.coerceAtLeast(0))) }
        val pages = of(Plane.UNDER).fill(height)
        val overTop = if (video && big) under else top
        val above = of(Plane.OVER).fill(height - overTop)
        val stripHeight = strip.height.roundToInt()
        val card = of(Plane.CARD).fill(stripHeight, strip.width.roundToInt())
        val words = of(Plane.BAR).fill(stripHeight, strip.width.roundToInt())
        val shown = of(Plane.PICTURE).fill(tall)
        val menuBar = of(Plane.TABS).fill(height)
        val round = MiniSizes.Round.toPx()
        val shape = RoundedCornerShape(menu.playerRound)
        layout(width, height) {
            val near = pull.near
            pages.forEach { it.place(0, 0) }
            if (video) {
                val barSeen = if (near) pull.barSeen else !big
                if (barSeen) {
                    card.forEach {
                        it.placeWithLayer(strip.left.roundToInt(), strip.top.roundToInt()) {
                            alpha = pull.bar
                            translationY = pull.above
                        }
                    }
                }
                shown.forEach { it.placeWithLayer(0, top) { pull.run { place(two, round) } } }
                if (barSeen) {
                    words.forEach {
                        it.placeWithLayer(strip.left.roundToInt(), strip.top.roundToInt()) {
                            alpha = pull.bar
                            translationY = pull.above
                            this.shape = shape
                            clip = true
                        }
                    }
                }
            }
            menuBar.forEach { it.place(0, 0) }
            above.forEach { it.place(0, overTop) }
        }
    }
}

/** As duas páginas, uma por trás da outra: juntas, para os vidros por cima mostrarem o que está desenhado nelas. */
@Composable
private fun Pages(
    pull: PhonePull, video: Boolean, big: Boolean, top: Density.() -> Int, tall: Density.(Int) -> Int, modifier: Modifier, behind: @Composable () -> Unit, veil: @Composable () -> Unit, words: @Composable () -> Unit,
) = Layout(listOf(behind, veil, words), modifier) { all, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val from = top()
    val under = from + tall(width)
    fun fill(page: Page, height: Int) = all[page.ordinal].map { it.measure(Constraints.fixed(width, height.coerceAtLeast(0))) }
    val back = fill(Page.BEHIND, height - from)
    val cover = fill(Page.VEIL, height)
    val beneath = fill(Page.WORDS, height - under)
    layout(width, height) {
        val near = pull.near
        if (!video || !big || near) {
            back.forEach {
                it.placeWithLayer(0, from) {
                    if (!video) return@placeWithLayer
                    scaleX = pull.behind
                    scaleY = scaleX
                }
            }
        }
        if (video && if (near) !pull.pageGone else big) {
            if (near) cover.forEach { it.place(0, 0) }
            beneath.forEach {
                it.placeWithLayer(0, under) {
                    alpha = pull.words
                    translationY = pull.under
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
            }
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
