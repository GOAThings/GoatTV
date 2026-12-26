package cc.slokker.itv.ui.mobile

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import cc.slokker.itv.ui.glass.Backdrop
import cc.slokker.itv.ui.glass.GlassBend
import cc.slokker.itv.ui.glass.GlassLook
import cc.slokker.itv.ui.glass.GlassPane
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.glass.behindGlass
import cc.slokker.itv.ui.glass.glassEdge
import cc.slokker.itv.ui.glass.glassRim
import cc.slokker.itv.ui.glass.rememberGlassBend
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.morph.BLUR_RADIUS
import cc.slokker.itv.ui.morph.FrameClock
import cc.slokker.itv.ui.morph.MiniWindow
import cc.slokker.itv.ui.morph.MorphShade
import cc.slokker.itv.ui.morph.PhoneMenu
import cc.slokker.itv.ui.morph.Spot
import cc.slokker.itv.ui.morph.morphShape
import cc.slokker.itv.ui.morph.rememberMorphShade
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvFont
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.theme.Looks
import kotlin.math.roundToInt

/*
 * O menu do telemóvel: uma barra de vidro a flutuar por cima da página, que encolhe para um botão redondo a ler para baixo. Os sítios, os movimentos e o que o dedo quer dizer são os partilhados com o iPhone ([PhoneMenu], em dp); aqui está a hora, e desenha-se.
 */

/** O menu, e a hora dele. Enquanto se mexe nada se compõe: os sítios perguntam-se a medir e a desenhar. */
@Stable
internal class PhoneMenuState {
    private val menu = PhoneMenu(PhoneTab.entries.size)
    private val clock = FrameClock()

    /** Só o botão, ou vai para lá; o separador com a cor de destaque; e se a cápsula é (ou ainda é) uma lente. */
    var small by mutableStateOf(false)
        private set
    var lit by mutableIntStateOf(0)
        private set
    var lensed by mutableStateOf(false)
        private set

    /** A página anda: os vidros desenham-se no mesmo frame em que ela, e não um depois. */
    var rolled by mutableIntStateOf(0)
        private set

    /** Mudou sem ser com a hora. */
    private var moved by mutableIntStateOf(0)
    private var density = 1f

    /** Onde: numa página com [width] píxeis de largura, com o fim da barra em [bottom]. */
    fun place(width: Int, bottom: Float, rtl: Boolean, density: Density) {
        val now = listOf(width, bottom, rtl, density.density)
        if (now == here) return
        here = now
        this.density = density.density
        menu.place(width / this.density, bottom / this.density, rtl)
        // (Quem já estava desenhado tem de o saber: ao rodar, os ícones ficavam no sítio de antes.)
        moved++
    }

    private var here: List<Any>? = null

    fun reduce(still: Boolean) {
        menu.still = still
    }

    /** Corre enquanto o menu estiver no ecrã. [tick]: pegou-se na lente. */
    suspend fun moves(tick: () -> Unit) = clock.run { now ->
        if (menu.linger(now)) tick()
        look(now)
        !menu.rests(now)
    }

    private fun look(now: Double) {
        lit = menu.lit(now)
        small = menu.small
        lensed = menu.holding || menu.held(now) > 0.01f
    }

    private fun change(by: (Double) -> Unit) {
        by(clock.start())
        moved++
        look(clock.time)
    }

    /** Outro separador, ou outra página dele: a barra volta toda. */
    fun go(tab: PhoneTab, jump: Boolean = false) {
        read = 0f
        change { menu.go(tab.ordinal, it, jump) }
    }

    /** Outra página dentro da mesma: a de antes podia estar a meio, e esta pode nem ter para onde andar. */
    fun turned() {
        read = 0f
        change { menu.open(it) }
    }

    // ---- A página a andar ----

    private var read = 0f

    /** Por fora das páginas: ouve quanto elas andam. (Quanto falta para o fim não se sabe: só interessa que haja para onde ir.) */
    val reads = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (consumed.y == 0f && available.y <= 0f) return Offset.Zero
            rolled++
            read = if (available.y > 0f) 0f else (read - consumed.y / density).coerceAtLeast(0f)
            if (menu.scrolled(read, FAR, clock.time)) change { }
            return Offset.Zero
        }
    }

    // ---- O dedo (em píxeis, na página) ----

    fun press(at: Offset) = change { menu.press(at.x / density, at.y / density, it) }

    /** true: a lente chegou a outro separador. */
    fun drag(at: Offset): Boolean {
        var ticks = false
        change { ticks = menu.drag(at.x / density, at.y / density, it) }
        return ticks
    }

    fun release(): PhoneTab? {
        var to = -1
        change { to = menu.release(it) }
        return PhoneTab.entries.getOrNull(to)
    }

    fun cancel() = change { menu.cancel(it) }

    // ---- Onde está cada coisa, em píxeis ----

    private inline fun <T> now(ask: PhoneMenu.(Double) -> T): T {
        moved
        return menu.ask(clock.now)
    }

    private fun Spot.px() = Rect(Offset(left * density, top * density), Size(width.coerceAtLeast(0f) * density, height.coerceAtLeast(0f) * density))

    val bar: Rect get() = now { bar(it) }.px()

    /** Um canto da página para o canal em pequeno, com [size] de tamanho; em cima, a [head] do cimo. */
    fun corner(left: Boolean, top: Boolean, size: Size, head: Float): Rect = now { corner(left, top, size.width / density, size.height / density, head / density, it) }.px()
    val lens: Rect get() = now { lens(it) }.px()
    val held: Float get() = now { held(it) }
    val lensSeen: Float get() = now { lensSeen(it) }
    val wordSeen: Float get() = now { wordSeen(it) }
    val iconDown: Float get() = now { iconDown(it) }
    fun tab(i: Int): Rect = now { tab(i, it) }.px()
    fun tabSeen(i: Int): Float = now { tabSeen(i, it) }

    private companion object {
        const val FAR = 1e6f
    }
}

/** O menu por baixo da página onde se está; null onde não há (os tablets, e o que se abre por cima de tudo). */
internal val LocalPhoneMenu = staticCompositionLocalOf<PhoneMenuState?> { null }

/** No cimo de uma página: ao abrir, o menu volta todo. */
@Composable
internal fun BringsMenu() {
    val menu = LocalPhoneMenu.current ?: return
    LaunchedEffect(menu) { menu.turned() }
}

/** O fim da barra, acima do fim do ecrã: o do desenho, ou por cima dos botões do Android. */
@Composable
internal fun menuFoot(): Dp = with(LocalDensity.current) { maxOf(PhoneMenu.BOTTOM.dp, WindowInsets.navigationBars.getBottom(this).toDp() + 8.dp) }

/** O que uma página deixa livre no fim, para nada ficar por ler atrás do menu, nem do canal em pequeno quando está em baixo ([window]). */
@Composable
internal fun menuRoom(window: Boolean): Dp =
    menuFoot() - PhoneMenu.BOTTOM.dp + PhoneMenu.room(if (window) MiniWindow.width(LocalConfiguration.current.screenWidthDp.toFloat(), tall = false) * 9 / 16 else 0f).dp

/** Os vidros do menu, e o que está desenhado por trás deles. */
@Stable
internal class MenuGlass(val page: Backdrop, private val bend: GlassBend?, private val shade: MorphShade?, private val icons: Backdrop, layers: List<GraphicsLayer>) {
    private val panes = bend?.let { layers.map { layer -> GlassPane(layer, bend) } }

    /** Os ícones guardam-se só enquanto a lente está por cima deles. */
    fun icons(lensed: Boolean): Backdrop? = icons.takeIf { lensed && panes != null }

    fun DrawScope.bar(at: Rect) {
        val round = at.height / 2
        morphShape(at.left, at.top, at.width, at.height, round, ready = shade)
        val (top, bottom) = veil(if (panes == null) SOLID else 1f)
        if (panes == null) {
            drawRoundRect(Brush.verticalGradient(listOf(top, bottom), at.top, at.bottom), at.topLeft, at.size, CornerRadius(round))
        } else {
            panes[0].run { draw(at, round, GlassLook(EDGE.toPx(), BEND.toPx(), SPLIT.toPx(), BLUR.toPx(), LINE.toPx(), top, bottom, vivid = 1.15f, dim = 0.85f), ItvColors.Background, page) }
            return glassEdge(at, round)
        }
        glassRim(at, round)
    }

    /** A cápsula do separador; com o dedo nela ([held]) é uma lente, que aumenta e dobra o que tem por baixo. */
    fun DrawScope.lens(at: Rect, held: Float) {
        val more = held.coerceIn(0f, 1f)
        val round = at.height / 2
        if (panes != null) {
            panes[1].run {
                draw(at, round, GlassLook(LENS_EDGE.toPx(), LENS_BEND.toPx() * more, LENS_SPLIT.toPx() * more, 0f, LINE.toPx(), CLEAR, CLEAR, zoom = 1f + 0.04f * more, shine = 0.5f * more), ItvColors.Background, page, icons)
            }
            return glassEdge(at, round, more)
        }
        drawRoundRect(ItvColors.Ink, at.topLeft, at.size, CornerRadius(round), alpha = 0.08f)
        glassRim(at, round, more)
    }

    /** O separador em que se está: mais escuro do que o vidro, como no iPhone. */
    fun DrawScope.chosen(at: Rect, seen: Float) = drawRoundRect(Color.Black, at.topLeft, at.size, CornerRadius(at.height / 2), alpha = seen * if (ItvColors.OnLight) 0.10f else 0.48f)

    /** O véu por cima da página: claro no vidro, escuro onde não há vidro. (Num computador, da cor que se escolheu.) */
    private fun veil(more: Float): Pair<Color, Color> {
        if (Looks.on) return PhoneColors.MiniPlayer.copy(alpha = if (more < 1f) SOLID else 0.55f).let { it to it }
        return if (more < 1f) SOLID_TOP.copy(alpha = SOLID) to SOLID_BOTTOM.copy(alpha = SOLID) else TOP to BOTTOM
    }

    private companion object {
        /** Medido em barras de um iPhone: 30 % de um cinzento neutro, que aclara o escuro e escurece o claro. */
        val TOP = Color(124, 124, 126).copy(alpha = 0.31f)
        val BOTTOM = Color(116, 116, 118).copy(alpha = 0.30f)
        val SOLID_TOP = Color(36, 41, 54)
        val SOLID_BOTTOM = Color(22, 25, 35)
        const val SOLID = 0.94f
        val CLEAR = Color.Transparent
        val EDGE = 15.dp
        val BEND = 30.dp
        val SPLIT = 1.dp
        val BLUR = 1.7.dp * BLUR_RADIUS
        val LINE = 0.8.dp
        val LENS_EDGE = 12.dp
        val LENS_BEND = 14.dp
        val LENS_SPLIT = 5.dp
    }
}

@Composable
internal fun rememberMenuGlass(): MenuGlass {
    val page = rememberGraphicsLayer()
    val icons = rememberGraphicsLayer()
    val layers = listOf(rememberGraphicsLayer(), rememberGraphicsLayer())
    val bend = rememberGlassBend()
    val shade = rememberMorphShade((PhoneMenu.HEIGHT / 2).dp)
    return remember(page, icons, bend, shade) { MenuGlass(Backdrop(page), bend, shade, Backdrop(icons), layers) }
}

/** A barra, por cima da página toda. [tab]: onde se está. */
@Composable
internal fun PhoneMenuBar(menu: PhoneMenuState, glass: MenuGlass, tab: PhoneTab, onTab: (PhoneTab) -> Unit) {
    val s = LocalStrings.current
    val view = LocalView.current
    val tick = { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); Unit }
    LaunchedEffect(menu) { menu.moves(tick) }
    val choose by rememberUpdatedState(onTab)
    val names = PhoneTab.entries.map { menuName(it, s.tabGuide, s.favorites, s.search, s.settings) }
    val size = menuNameSize(names)
    Box(Modifier.fillMaxSize()) {
        Layout(
            {
                Layout(
                    { for (t in PhoneTab.entries) MenuItem(menu, t, names[t.ordinal], size, tab == t) { choose(t) } },
                    // (O dedo é da barra toda, e não de cada botão; o teclado e quem ouve o ecrã carregam nos botões.)
                    Modifier.pointerInput(menu) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            down.consume()
                            // (A barra cresce nas pontas com a lente: o canto dela pergunta-se de cada vez.)
                            menu.press(down.position + menu.bar.topLeft)
                            var done = false
                            try {
                                while (!done) {
                                    val finger = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                                    finger.consume()
                                    if (menu.drag(finger.position + menu.bar.topLeft)) tick()
                                    if (!finger.pressed) {
                                        done = true
                                        menu.release()?.let { choose(it) }
                                    }
                                }
                            } finally {
                                if (!done) menu.cancel()
                            }
                        }
                    },
                ) { items, here ->
                    val corner = menu.bar.topLeft
                    val cell = menu.tab(0).width.roundToInt()
                    val high = PhoneMenu.HEIGHT.dp.roundToPx()
                    val shown = items.map { it.measure(Constraints.fixed(cell, high)) }
                    layout(here.maxWidth, here.maxHeight) {
                        shown.forEachIndexed { i, item ->
                            item.placeWithLayer(0, 0) {
                                val at = menu.tab(i)
                                translationX = at.left - corner.x
                                translationY = at.center.y - high / 2f - corner.y
                                alpha = menu.tabSeen(i)
                            }
                        }
                    }
                }
            },
            Modifier.fillMaxSize().behindGlass(glass.icons(menu.lensed)).drawBehind {
                glass.run {
                    menu.rolled
                    bar(menu.bar)
                    chosen(menu.lens, menu.lensSeen * (1 - 0.8f * menu.held.coerceIn(0f, 1f)))
                }
            },
        ) { bar, here ->
            val at = menu.bar
            val row = bar.first().measure(Constraints.fixed(at.width.roundToInt(), at.height.roundToInt()))
            layout(here.maxWidth, here.maxHeight) { row.place(at.left.roundToInt(), at.top.roundToInt()) }
        }
        // (Numa camada à parte, como a barra toda: ver PhoneStage.)
        if (menu.lensed) Spacer(Modifier.fillMaxSize().graphicsLayer { }.drawBehind { menu.rolled; glass.run { lens(menu.lens, menu.held) } })
    }
}

private fun menuName(tab: PhoneTab, guide: String, favorites: String, search: String, settings: String) = when (tab) {
    PhoneTab.Tv -> "TV"
    PhoneTab.Guide -> guide
    PhoneTab.Favorites -> favorites
    PhoneTab.Search -> search
    PhoneTab.Menu -> settings
}

/** As letras dos nomes, todas iguais: as do desenho, um pouco maiores com o texto em grande, e o que for preciso mais pequenas para o mais comprido caber. */
@Composable
private fun menuNameSize(names: List<String>): TextUnit {
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    val width = LocalConfiguration.current.screenWidthDp
    return remember(names, density, width) {
        val size = NAME * minOf(density.fontScale, LARGEST)
        val room = (width - 2 * (PhoneMenu.SIDE + PhoneMenu.INSET)) / names.size - 2 * BETWEEN
        with(density) {
            val longest = names.maxOf { measure.measure(it, NAME_STYLE.copy(fontSize = size.dp.toSp()), maxLines = 1, softWrap = false).size.width.toDp().value }
            (size * minOf(1f, room / longest)).dp.toSp()
        }
    }
}

private val NAME_STYLE = TextStyle(fontFamily = ItvFont, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)

/** O tamanho deles, quanto podem crescer, e a folga de cada lado (dp). */
private const val NAME = 11f
private const val LARGEST = 1.25f
private const val BETWEEN = 3f

private fun menuIcon(tab: PhoneTab): ImageVector = when (tab) {
    PhoneTab.Tv -> ItvIcons.Guide
    PhoneTab.Guide -> ItvIcons.Calendar
    PhoneTab.Favorites -> ItvIcons.Star
    PhoneTab.Search -> ItvIcons.Search
    PhoneTab.Menu -> ItvIcons.Settings
}

@Composable
private fun MenuItem(menu: PhoneMenuState, tab: PhoneTab, name: String, size: TextUnit, selected: Boolean, onClick: () -> Unit) {
    val tint = if (menu.lit == tab.ordinal) LocalAccent.current.start else ItvColors.Text
    Column(
        Modifier.selectable(selected, interactionSource = null, indication = null, role = Role.Tab, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(menuIcon(tab), null, tint = tint, modifier = Modifier.size(24.dp).graphicsLayer { translationY = menu.iconDown * ICON_DOWN.toPx() })
        BasicText(name, Modifier.graphicsLayer { alpha = menu.wordSeen }, style = NAME_STYLE.copy(tint, size), maxLines = 1, softWrap = false)
    }
}

/** Sem o nome por baixo, o ícone fica no meio do botão. */
private val ICON_DOWN = 8.5.dp
