package cc.slokker.itv.ui.morph

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.common.logoPlate
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.tablet.CoversWindow
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.tablet.ON_PLATE
import cc.slokker.itv.ui.tablet.PadLogo
import kotlin.math.ceil
import kotlin.math.roundToInt

/** As medidas de um menu que cresce, em cada aparelho: as letras e as linhas são do tamanho das da barra de onde sai. */
@Immutable
internal data class GrowSizes(
    /** A pílula branca (e cada linha), o que fica entre duas, dos lados, antes e depois das linhas, e por baixo do pé. */
    val pill: Dp = 44.dp, val gap: Dp = 2.dp, val side: Dp = 8.dp, val pad: Dp = 10.dp, val foot: Dp = 3.dp,
    /** Os cantos da forma, e os da pílula (null: redonda de todo). */
    val round: Dp = 30.dp, val pillRound: Dp? = null,
    /** O que está numa linha: da ponta da pílula ao ícone, o ícone, dele ao nome, e as letras. */
    val inside: Dp = 17.dp, val icon: Dp = 20.dp, val beside: Dp = 13.dp, val text: TextUnit = 16.sp, val value: TextUnit = 15.sp, val logo: Dp = 41.dp,
    /** A menor e a maior largura, e a distância às pontas do ecrã. */
    val narrow: Dp = 272.dp, val wide: Dp = 420.dp, val edge: Dp = 10.dp,
    /** Cabendo dos dois lados, cresce para baixo. */
    val down: Boolean = false,
    /** O botão já tem a pílula branca quando se carrega nele (o comando da TV). */
    val lit: Boolean = false,
) {
    companion object {
        /** Num telemóvel: cada linha com lugar para o dedo, e para baixo, que é para o lado de lá da imagem. */
        val Phone = GrowSizes(pill = 48.dp, narrow = 286.dp, wide = 350.dp, down = true)
    }
}

/** O sítio de onde um menu sai: o botão (ou a linha), e os cantos dele ([round]; sem isso é redondo de todo). */
@Stable
internal class MorphAnchor(val round: Dp? = null) {
    var at: LayoutCoordinates? = null

    /** Com isto, o sítio vai de [at] até aqui (os primeiros pedaços de uma linha). */
    var until: LayoutCoordinates? = null

    /** Entre que pontas o menu tem de ficar: as da barra do botão; sem ela, as do ecrã. */
    var span: LayoutCoordinates? = null

    /** Com o teclado, ao fechar o foco volta para aqui. */
    val focus = FocusRequester()
}

/** O que está aberto por cima da app a sair de um botão ou de uma linha, e os menus que esperam pelo clique neles. */
@Stable
internal class MorphHost : Popups<GrowMenu>() {
    /** O que está por cima da página, e por baixo deles (ver [Floats]). */
    val floats = mutableStateListOf<Floater>()

    /** Os números do canal a dar, no canto da imagem dele. */
    val numbers = ChannelNumbers()

    /** O que estiver aberto recolhe-se. */
    fun close() {
        current?.close()
    }

    /** Quanto a pílula branca já está no menu, e não na barra (de 0 a 1; lê-se só ao desenhar). */
    fun taken(): Float {
        val menu = current ?: return 0f
        // (Primeiro a hora: a forma ainda pode não existir, e é por ela que se volta a perguntar.)
        val now = menu.clock.now
        return menu.shape?.taken(now) ?: 0f
    }
}

/** Onde se abrem os menus que saem dos botões (ver [MorphLayer]). */
internal val LocalMorph = staticCompositionLocalOf<MorphHost?> { null }

/** O menu do botão [anchor], que espera pelo clique enquanto o botão estiver no ecrã. */
@Composable
internal fun rememberGrowMenu(
    anchor: MorphAnchor, sizes: GrowSizes = GrowSizes(), kind: GrowKind = GrowKind.BUTTON, face: @Composable () -> Unit, page: @Composable (String?) -> MorphPage,
): GrowMenu {
    val word by rememberUpdatedState(face)
    val rows by rememberUpdatedState(page)
    val menu = remember(anchor, sizes, kind) { GrowMenu(anchor, sizes, { word() }, kind) { rows(it) } }
    Waits(LocalMorph.current, menu)
    return menu
}

/** De que é que um menu sai. */
internal enum class GrowKind {
    /** Um botão, com o nome dele: fica no pé (ou no cimo) da forma. */
    BUTTON,

    /** Um botão que diz o que está escolhido (o nome de um grupo): as outras escolhas ficam alinhadas com ele. */
    NAME,

    /** Um botão que é só um ícone: o título da página vê-se ao lado dele. */
    ICON,

    /** Uma linha (um canal): a forma é logo preta, e cresce para baixo se couber. */
    ROW,
}

/**
 * Um menu que cresce de um botão (ver [GrowShape] para tudo o que se mexe). [face]: o que está escrito no botão, tal e qual, que fica no pé da
 * forma; [page]: as linhas de cada página (a primeira é a null). Para o comando: [move], [pick], [back].
 */
@Stable
internal class GrowMenu(
    val anchor: MorphAnchor, val sizes: GrowSizes = GrowSizes(), val face: @Composable () -> Unit, val kind: GrowKind = GrowKind.BUTTON, val page: @Composable (String?) -> MorphPage,
) : Popup() {
    /** Os sítios e os movimentos. */
    var shape: GrowShape? = null

    /** As páginas por onde se entrou, e a linha de cada uma na de antes. */
    private val steps = mutableStateListOf<Pair<String, Int>>()
    val at: String? get() = steps.lastOrNull()?.first
    val depth: Int get() = steps.size

    /** À página que está à vista chegou-se por uma linha da de antes, e não a voltar. */
    var forward by mutableStateOf(true)
        private set

    /** O que está à vista, o que ainda está a sair, e onde estavam as linhas dele. */
    var shown: MorphPage? = null
    var leaving by mutableStateOf<MorphPage?>(null)
    var leftTops = FloatArray(0)
        private set
    var leftWidth = 0
        private set

    /** As linhas mudaram de página e a forma ainda não sabe: true a entrar, false a voltar. */
    private var turning: Boolean? = null
    private var backRow = 0

    /** Quando se recolhe sozinho, e o que faz depois de recolhido. */
    private var closesAt = NEVER
    private var then: (() -> Unit)? = null

    private val items: List<MorphItem> get() = shown?.items.orEmpty()

    /** Quantas linhas ocupa o que se diz para lá das escolhas ([MorphPage.note]). */
    var noteRows = 0
    val waits: Boolean get() = closesAt != NEVER

    /** A linha em que se está. */
    val chosen: Int get() = shape?.chosen ?: 0

    /** O rato ou o dedo está na linha [row]. */
    fun point(row: Int) {
        if (!open || waits || row !in items.indices) return
        shape?.choose(row, clock.start())
    }

    /** Uma linha mais longe do botão, ou mais perto; antes da primeira é ele, e o menu recolhe-se (ou volta à página de antes). */
    fun move(by: Int) {
        if (!open || waits) return
        val to = chosen + by
        if (to < 0) back() else if (to < items.size) point(to)
    }

    fun pick(row: Int = chosen) {
        val item = items.getOrNull(row)?.takeIf { it.enabled } ?: return
        val shape = shape ?: return
        if (!open || waits) return
        val now = clock.start()
        shape.choose(row, now)
        if (item.into != null) {
            // (O nome desta linha passa a ser o título: não se apaga com as outras.)
            turn(but = row, into = true)
            steps += item.into to row
            return
        }
        shape.press(now)
        when (item.after) {
            After.CLOSE -> closesAt = now + SOON
            After.THEN -> {
                closesAt = now + SOON
                then = item.act
                return
            }
            After.SHOW -> {
                shape.check(now)
                closesAt = now + SHOWN
            }
            After.STAY -> if (!item.on) shape.check(now)
        }
        item.act()
    }

    /** Volta à página de antes; na primeira, recolhe-se. */
    fun back() {
        if (!open) return
        if (steps.isEmpty()) return close()
        turn(but = -1, into = false)
        backRow = steps.removeAt(steps.lastIndex).second
    }

    private fun turn(but: Int, into: Boolean) {
        val shape = shape ?: return
        val now = clock.start()
        leftTops = FloatArray(items.size) { if (it == but || it !in shape.first(now)..shape.last(now)) Float.NaN else shape.rowTop(it, now) }
        leftWidth = measured?.ink?.width ?: 0
        leaving = shown
        turning = into
        forward = into
    }

    fun close() {
        if (!open) return
        open = false
        closesAt = NEVER
        home = place(measured?.here) ?: button
        shape?.close(clock.start(), home.left, home.width)
    }

    /** Onde está o botão, a contar de [here]. */
    private fun place(here: LayoutCoordinates?): Rect? {
        if (here?.isAttached != true) return null
        val first = anchor.at?.takeIf { it.isAttached }?.let { here.localBoundingBoxOf(it, clipBounds = false) } ?: return null
        val last = anchor.until?.takeIf { it.isAttached }?.let { here.localBoundingBoxOf(it, clipBounds = false) } ?: return first
        return Rect(minOf(first.left, last.left), minOf(first.top, last.top), maxOf(first.right, last.right), maxOf(first.bottom, last.bottom))
    }

    /** Em cada frame. */
    fun tick(now: Double) {
        val shape = shape ?: return
        shape.tick(now)
        if (now >= closesAt) close()
        if (leaving != null && shape.oldSeen(now) <= 0f && (forward || shape.titleSeen(now) <= 0f)) leaving = null
    }

    /** Já está dentro do botão. */
    override fun gone() {
        super.gone()
        steps.clear()
        leaving = null
        val next = then
        then = null
        next?.invoke()
    }

    /** O que se mediu: onde isto se desenha, o tamanho do que está escrito (sem o [bleed]), onde pode ficar, e o do botão. */
    private class Measured(val here: LayoutCoordinates, val ink: IntSize, val area: Rect, val look: GrowShape.Look, val density: Density, val button: IntSize, val rtl: Boolean)

    private var measured: Measured? = null

    /** O botão mudou de tamanho enquanto isto esperava: é preciso voltar a medir. */
    var stale by mutableIntStateOf(0)
        private set

    /** A forma que já se abriu (com o texto de outro tamanho, a que há é outra). */
    private var opened: GrowShape? = null

    override fun begin(again: Boolean) {
        val shape = shape
        if (again && steps.isEmpty() && shape != null && opened === shape) {
            then = null
            pressed = false
            return shape.again(clock.start())
        }
        steps.clear()
        forward = true
        leaving = null
        turning = null
        then = null
        closesAt = NEVER
        pressed = false
        opened = null
        val known = measured
        if (known != null && known.here.isAttached && known.button == buttonSize()) lay(known) else stale++
    }

    override fun rehearses(now: Double) {
        val known = measured ?: return
        opened = null
        lay(known)
    }

    override fun rests() {
        shape?.shut()
        opened = null
    }

    /** Onde está o botão, a contar do ecrã onde isto se desenha, e o canto do que está escrito na forma. */
    var button = Rect.Zero
        private set

    /** O sítio dele ao fechar: os outros botões podem tê-lo empurrado. */
    private var home = Rect.Zero

    /** Onde está o que está escrito nele. */
    fun wordLeft(now: Double): Float = if (home == button) button.left else mix(home.left, button.left, shape?.openness(now)?.coerceIn(0f, 1f) ?: 0f)
    var inkLeft = 0
        private set
    var inkTop = 0
        private set

    /** O tamanho do botão, para se medir o que lá está escrito. */
    fun buttonSize(): IntSize {
        val first = anchor.at?.takeIf { it.isAttached } ?: return IntSize(button.width.roundToInt(), button.height.roundToInt())
        val last = anchor.until?.takeIf { it.isAttached } ?: return first.size
        val rest = first.localBoundingBoxOf(last, clipBounds = false)
        return IntSize((maxOf(rest.right, first.size.width.toFloat()) - minOf(rest.left, 0f)).roundToInt(), (maxOf(rest.bottom, first.size.height.toFloat()) - minOf(rest.top, 0f)).roundToInt())
    }

    /** O que há para as linhas: a largura e a altura do ecrã. */
    var room = IntSize.Zero

    /**
     * Quanto o que está escrito se estende para lá de uma página com [width], de cada lado: vindo de uma mais larga, a forma ainda é a de antes, e o
     * que está nela não pode ficar cortado.
     */
    fun spread(width: Int): Int {
        val known = measured
        val shape = shape
        bleed = if (known == null || shape == null || !alive || opened !== shape) 0 else {
            val left = left(width.toFloat(), known)
            ceil(maxOf(0f, left - shape.left(clock.time), shape.right(clock.time) - left - width)).toInt()
        }
        return bleed
    }

    /** O de agora. */
    var bleed = 0
        private set

    /** Medidas as linhas ([ink]: o tamanho de tudo o que está escrito). [area]: onde a forma pode ficar. */
    fun settle(here: LayoutCoordinates, ink: IntSize, area: Rect, look: GrowShape.Look, density: Density, rtl: Boolean) {
        val now = Measured(here, ink, area, look, density, buttonSize(), rtl)
        measured = now
        if (alive) lay(now)
    }

    /** O lado esquerdo de uma forma com [width]. */
    private fun left(width: Float, known: Measured): Float {
        val area = known.area
        val span = anchor.span?.takeIf { it.isAttached }?.let { known.here.localBoundingBoxOf(it, clipBounds = false) } ?: area
        val from = maxOf(span.left, area.left).coerceAtMost(button.left)
        val to = minOf(span.right, area.right).coerceAtLeast(button.right)
        // (Ao meio do botão; com o título ao lado dele, ou as linhas alinhadas com o que diz, do lado por onde se começa a ler. O ícone fica por cima dos das linhas.)
        val out = with(known.density) {
            when (kind) {
                GrowKind.ICON -> ((sizes.side + sizes.inside + sizes.icon / 2).toPx() - button.width / 2).coerceAtLeast(known.look.side)
                GrowKind.NAME -> (sizes.side + sizes.inside).toPx()
                else -> Float.NaN
            }
        }
        val middle = if (out.isNaN() || button.width + 2 * out > width) button.center.x - width / 2 else if (known.rtl) button.right + out - width else button.left - out
        return middle.coerceIn(from, (to - width).coerceAtLeast(from)).coerceAtMost((area.right - width).coerceAtLeast(area.left))
    }

    /** A forma abre-se, muda de página ou acerta-se. */
    private fun lay(known: Measured) {
        val shape = shape ?: return
        val here = known.here
        val ink = known.ink
        val area = known.area
        val look = known.look
        val density = known.density
        val fresh = opened !== shape
        opened = shape
        if (fresh) {
            button = place(here) ?: Rect(area.center, Size(1f, 1f))
            home = button
        }
        val width = ink.width.toFloat()
        val left = left(width, known)
        val rows = items.size + noteRows
        // (Com o teclado do ecrã por cima do botão, a forma sobe toda com ele, ver [lift].)
        val above = button.bottom + look.foot - area.top - lift(area.bottom)
        val below = area.bottom - button.top + look.foot
        if (fresh) {
            val whole = look.pad * 2 + rows * look.pitch + button.height + look.foot
            val row = kind == GrowKind.ROW
            val up = if (row || sizes.down) whole > below && above > below else whole <= above || above >= below
            val round = minOf(anchor.round?.let { with(density) { it.toPx() } } ?: Float.MAX_VALUE, button.height / 2)
            val now = if (alive) clock.start() else clock.time
            shape.open(Spot(button.left, button.top, button.width, button.height), round, left, width, up, if (up) above else below, rows, shown?.start ?: 0, now, plain = row, bare = items.isEmpty())
        } else {
            val now = clock.start()
            turning?.let { into -> shape.turn(rows, if (into) shown?.start ?: 0 else backRow, into, now, depth, items.isEmpty()) }
            shape.fit(left, width, rows, now, if (shape.up) above else below, items.isEmpty())
        }
        turning = null
        inkLeft = left.roundToInt() - bleed
        inkTop = (if (shape.up) button.bottom + look.foot - ink.height else button.top - look.foot).roundToInt()
    }

    /** Quanto a forma tem de subir para o pé dela não ficar abaixo de [bottom]: só com o teclado do ecrã. */
    fun lift(bottom: Float): Float = (button.bottom + (measured?.look?.foot ?: 0f) - bottom).coerceAtLeast(0f)

    private var pressed = false

    /** As teclas, com ele aberto. true: era dele. */
    fun onKey(e: KeyEvent, rtl: Boolean): Boolean {
        val down = e.type == KeyEventType.KeyDown
        val farther = if (shape?.up != false) Key.DirectionUp else Key.DirectionDown
        // (O que se escreve é do campo da procura.)
        if (shown?.field != null && e.key != Key.DirectionUp && e.key != Key.DirectionDown && e.key != Key.Tab && e.key != Key.Enter && e.key != Key.NumPadEnter && e.key != Key.Escape && e.key != Key.Back) return false
        when (e.key) {
            Key.DirectionUp, Key.DirectionDown -> if (down) move(if (e.key == farther) 1 else -1)
            Key.Tab -> if (down && items.isNotEmpty()) point((chosen + 1) % items.size)
            Key.DirectionLeft, Key.DirectionRight -> if (down) {
                if ((e.key == Key.DirectionRight) != rtl) { if (items.getOrNull(chosen)?.into != null) pick() } else if (steps.isNotEmpty()) back()
            }
            // (Só conta o que se carregou já com ele aberto.)
            Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar -> if (down) pressed = true else if (pressed) {
                pressed = false
                pick()
            }
            Key.Escape, Key.Back -> if (down) back()
            else -> return false
        }
        return true
    }

    private companion object {
        const val NEVER = 1e12

        /** Quanto espera antes de se recolher: o bastante para se ver a pílula afundar, ou o visto a mudar de linha. */
        const val SOON = 0.10
        const val SHOWN = 0.60
    }
}

/** Por cima da app: o menu que estiver aberto, e os que esperam. */
@Composable
internal fun MorphLayer(host: MorphHost) {
    // (Num telemóvel os números do canal também são onde a ilha fica: com o cartão deles aberto ela espera, e a linha pequena sai assim que ela tiver o que dizer.)
    val narrow = LocalConfiguration.current.screenWidthDp < 600
    IslandWaits(host.busy || narrow && host.numbers.open) {
        host.close()
        if (narrow) host.numbers.close()
    }
    if (narrow && host.numbers.lingers && LocalIsland.current?.big != null) SideEffect { host.numbers.leave() }
    host.floats.forEach { key(it) { FloatLayer(it) } }
    host.all.forEach { menu -> key(menu) { Grown(menu) { host.gone(menu) } } }
}

@Composable
private fun Grown(menu: GrowMenu, onGone: () -> Unit) {
    val sizes = menu.sizes
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val still = OpeningChoice.reduceMotion(LocalContext.current)
    // Com o texto em grande as linhas crescem com ele.
    val pill = with(density) { maxOf(sizes.pill, (sizes.text * 1.22f).toDp() + 14.dp) }
    val look = remember(density, sizes, pill) {
        with(density) { GrowShape.Look((pill + sizes.gap).toPx(), pill.toPx(), sizes.side.toPx(), sizes.pad.toPx(), sizes.foot.toPx(), sizes.round.toPx()) }
    }
    val grow = remember(menu, look) {
        GrowShape(look).also {
            it.still = still
            it.lit = sizes.lit
            menu.shape = it
        }
    }
    val page = menu.page(menu.at).kept()
    SideEffect { menu.shown = page }
    LaunchedEffect(menu, grow) {
        menu.clock.run { now ->
            menu.tick(now)
            val gone = grow.closed(now) && !menu.open
            if (gone && menu.alive) onGone()
            !gone && (!grow.rests(now) || menu.waits)
        }
    }
    Prepares(menu, "grow") { minOf(menu.shown?.items?.size ?: 0, MANY) }
    if (menu.open) Held(menu)
    val shade = rememberMorphShade(sizes.round)
    val pillRound = with(density) { sizes.pillRound?.toPx() ?: look.pill }
    val edge = with(density) { sizes.edge.toPx() }
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.ime)
    val direction = LocalLayoutDirection.current
    val window = remember { arrayOf(IntSize.Zero) }
    val here = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // Outra página, ou outras linhas, medem-se de novo mesmo que o que está escrito fique do mesmo tamanho: deitado, duas páginas que não cabem enchem as duas a
    // altura toda, e a forma não chegava a saber que tinha mudado (o título não aparecia, e a pílula ficava na linha errada).
    val at = menu.at
    val count = page.items.size
    Layout(
        { Ink(menu, grow, page, pill, pillRound, rtl) },

        Modifier.fillMaxSize().onPlaced { here[0] = it }.graphicsLayer { translationY = if (menu.alive) -menu.lift(size.height - bars.getBottom(this) - edge) else 0f }
            .then(if (menu.open) Modifier.holds(menu, rtl) else Modifier).waits(menu).drawBehind {
            val now = menu.clock.now
            morphShape(grow.left(now), grow.top(now), grow.width(now), grow.height(now), grow.round(now), grow.edge(now), grow.seen(now), shade)
        },
    ) { measurables, constraints ->
        menu.stale
        at
        count
        val size = IntSize(constraints.maxWidth, constraints.maxHeight)
        val area = Rect(
            bars.getLeft(this, direction) + edge, bars.getTop(this) + edge, size.width - bars.getRight(this, direction) - edge, size.height - bars.getBottom(this) - edge,
        )
        menu.room = IntSize(area.width.roundToInt().coerceAtLeast(0), area.height.roundToInt().coerceAtLeast(0))
        val ink = measurables.first().measure(Constraints())
        layout(size.width, size.height) {
            // A janela mudou de tamanho: o botão já não está onde estava.
            if (window[0] != IntSize.Zero && window[0] != size) menu.close()
            window[0] = size
            here[0]?.let { menu.settle(it, IntSize(ink.width - 2 * menu.bleed, ink.height), area, look, density, rtl) }
            ink.placeWithLayer(0, 0) {
                val now = menu.clock.now
                val x = menu.inkLeft
                val y = menu.inkTop
                translationX = x.toFloat()
                translationY = y.toFloat()
                compositingStrategy = CompositingStrategy.Offscreen
                alpha = grow.seen(now)
                clip = true
                shape = RoundWindow(grow.left(now) - x, grow.top(now) - y, grow.right(now) - x, grow.bottom(now) - y, grow.round(now))
            }
        }
    }
}

/** O que está escrito na forma: as linhas, as que estão a sair, o nome do botão no pé (ou o título de umas escolhas), e a pílula por cima. */
@Composable
private fun Ink(menu: GrowMenu, grow: GrowShape, page: MorphPage, pill: Dp, pillRound: Float, rtl: Boolean) {
    val sizes = menu.sizes
    val clock = menu.clock
    val slide = rememberScrollableState { by ->
        val used = if (grow.up) grow.slide(by) else -grow.slide(-by)
        if (used != 0f) clock.start()
        used
    }
    val leaving = menu.leaving
    // O título que vai com a linha dele para o pé (ou volta para ela), e o que está lá parado, com páginas dentro de páginas. (Um campo faz de título.)
    val carried = if (menu.forward) page.takeIf { menu.at != null } else leaving.takeIf { menu.open }
    val parked = (if (menu.forward) leaving.takeIf { menu.depth > 1 } else page.takeIf { menu.at != null })?.takeIf { it.field == null }
    // Sendo muitas (os grupos de uma lista), só se escrevem as que se podem ver.
    val many = page.items.size > MANY
    val seen by remember(grow, many) { derivedStateOf { if (many) clock.now.let { grow.first(it)..grow.last(it) } else 0..MANY } }
    val from = seen.first.coerceAtMost(page.items.size)
    val last = minOf(seen.last, page.items.lastIndex)
    val gone = remember(leaving) { leaving?.items.orEmpty().indices.filterNot { menu.leftTops.getOrElse(it) { Float.NaN }.isNaN() } }
    // O que está no cimo com o botão, na primeira página: o campo da procura no lugar dele, ou o título ao lado do ícone.
    val beside = menu.kind == GrowKind.ICON && page.field == null && menu.at == null
    page.field?.let { LaunchedEffect(it.text) { if (it.text.isNotBlank()) menu.point(0) } }
    Layout(
        contents = listOf(
            {
                for (i in from..last) if (menu.writes(i - from)) key(menu.at, page.items[i].key) {
                    GrowRow(
                        page.items[i], sizes, check = { grow.checkScale(i, clock.now) },
                        Modifier.focusProperties { canFocus = false }.clickable(null, null, page.items[i].enabled, role = Role.Button) { menu.pick(i) },
                    )
                }
            },
            { leaving?.let { old -> gone.forEach { GrowRow(old.items[it], sizes, check = { 1f }) } } },
            { page.note?.let { GrowNote(it, sizes) } },
            { Box(Modifier.focusProperties { canFocus = false }.clickable(null, null) { menu.back() }) { menu.face() } },
            { if (carried != null) GrowTitle(carried, sizes, rtl) { menu.back() } },
            { if (parked != null) GrowTitle(parked, sizes, rtl) { menu.back() } },
            { if (page.field != null) GrowField(page.field, menu, pill, rtl) else if (beside) GrowName(page.title, sizes) },
            { leaving?.field?.let { GrowFieldLeft(it, nested = menu.depth > (if (menu.forward) 1 else -1), pill, sizes) } },
            { GrowPill(menu, grow, pillRound) },
            { for (i in from..last) if (menu.writes(i - from)) page.items[i].channel?.let { key(menu.at, page.items[i].key) { RowLogo(it, sizes) } } },
            { leaving?.let { old -> gone.forEach { i -> old.items[i].channel?.let { RowLogo(it, sizes) } } } },
        ),
        modifier = Modifier.scrollable(slide, Orientation.Vertical, enabled = menu.open),
    ) { written, _ ->
        val (rows, old, note, face, title) = written
        val room = menu.room
        val top = written[6]
        val line = pill.roundToPx()
        val pitch = (pill + sizes.gap).toPx()
        val button = menu.buttonSize()
        val iconic = if (beside) (button.width + sizes.icon.roundToPx()) / 2 + sizes.beside.roundToPx() else 0
        // (Com muitas, a largura não pode depender das que se veem; e ao procurar não muda a cada letra.)
        val widest = if (many || page.field != null) room.width else maxOf((rows + title + written[5]).maxOfOrNull { it.maxIntrinsicWidth(line) } ?: 0, (top.maxOfOrNull { it.maxIntrinsicWidth(line) } ?: 0) + iconic)
        val width = widest.coerceIn(sizes.narrow.roundToPx(), sizes.wide.roundToPx()).coerceAtLeast(button.width).coerceAtMost(room.width)
        val bleed = menu.spread(width)
        val fixed = Constraints.fixed(width, line)
        val placed = rows.map { it.measure(fixed) }
        // (As que saem ficam como estavam, com a largura de antes.)
        val before = if (menu.leftWidth > 0) menu.leftWidth else width
        val left = old.map { it.measure(Constraints.fixed(before, line)) }
        val said = note.map { it.measure(Constraints.fixedWidth(width)) }
        menu.noteRows = said.sumOf { ceil(it.height / pitch).toInt() }
        val foot = face.map { it.measure(Constraints.fixed(button.width.coerceAtMost(width), button.height)) }
        val moving = title.map { it.measure(fixed) }
        val standing = written[5].map { it.measure(fixed) }
        val head = top.map { it.measure(if (beside) Constraints(maxWidth = width - iconic, minHeight = line, maxHeight = line) else Constraints.fixed(width, line)) }
        val field = written[7].map { it.measure(Constraints.fixed(before, line)) }
        val logos = written[9].map { it.measure(Constraints()) }
        val oldLogos = written[10].map { it.measure(Constraints()) }
        val most = maxOf(page.items.size + menu.noteRows, leaving?.items?.size ?: 0) * pitch + sizes.pad.toPx() * 2 + button.height + sizes.foot.toPx()
        val height = most.roundToInt().coerceAtMost(room.height)
        val white = written[8].map { it.measure(Constraints.fixed(width + 2 * bleed, height)) }
        layout(width + 2 * bleed, height) {
            val blur = 5.dp.toPx()
            // O que está escrito, com [wide] de largura, vai com o lado da forma por onde se começa a ler.
            fun aside(now: Double, wide: Int = width) = if (rtl) grow.right(now) - menu.inkLeft - wide else grow.left(now) - menu.inkLeft
            // Onde está o ícone (ou o logótipo) de uma linha, a contar do lado dela.
            val inset = (sizes.side + sizes.inside).toPx()
            fun logoLeft(logo: Placeable, wide: Int = width) = if (rtl) wide - inset - logo.width else inset
            val titleTop = menu.button.center.y - menu.inkTop - line / 2f
            placed.forEachIndexed { k, it ->
                val i = from + k
                it.placeWithLayer(0, 0) {
                    val now = clock.now
                    appear(grow.rowSeen(i, now) * grow.inside(i, now), blur)
                    translationX = aside(now)
                    translationY = grow.rowTop(i, now) - menu.inkTop
                }
            }
            left.forEachIndexed { k, it ->
                val at = gone.getOrNull(k)?.let { menu.leftTops[it] } ?: return@forEachIndexed
                it.placeWithLayer(0, 0) {
                    val now = clock.now
                    appear(grow.oldSeen(now), blur)
                    translationX = aside(now, before)
                    translationY = at - menu.inkTop
                }
            }
            said.forEach {
                it.placeWithLayer(0, 0) {
                    val now = clock.now
                    // Para lá da última escolha, encostado a ela.
                    val edge = page.items.size + if (grow.up) menu.noteRows - 1 else 0
                    appear(grow.rowSeen(page.items.size, now), blur)
                    translationX = aside(now)
                    translationY = grow.rowTop(edge, now) - menu.inkTop + (menu.noteRows * pitch - it.height) / 2
                }
            }
            foot.forEach {
                it.placeWithLayer(0, 0) {
                    val now = clock.now
                    alpha = grow.wordSeen(now) * if (page.field == null || menu.at != null) 1f else 1 - grow.rowSeen(0, now)
                    translationX = (menu.wordLeft(now) - menu.inkLeft).roundToInt().toFloat()
                    translationY = (menu.button.top - menu.inkTop).roundToInt().toFloat()
                }
            }
            head.forEach {
                it.placeWithLayer(0, 0) {
                    val now = clock.now
                    // (O título fica do lado do ícone onde há lugar: depois dele ou, com ele no fim da forma, antes.)
                    val left = menu.wordLeft(now) - menu.inkLeft
                    alpha = if (menu.at == null) grow.wordSeen(now) * grow.rowSeen(0, now) else grow.rowSeen(0, now)
                    translationX = if (!beside) aside(now) else if (left + menu.button.width / 2 < width / 2f + bleed) left + iconic else left + menu.button.width - iconic - it.width
                    translationY = titleTop.roundToInt().toFloat()
                }
            }
            field.forEach {
                it.placeWithLayer(0, 0) {
                    val now = clock.now
                    alpha = grow.oldSeen(now)
                    translationX = aside(now, before)
                    translationY = titleTop.roundToInt().toFloat()
                }
            }
            moving.forEach {
                it.placeWithLayer(0, 0) {
                    val now = clock.now
                    alpha = grow.titleSeen(now) * if (menu.forward && page.field != null) 1 - grow.fieldSeen(now) else 1f
                    translationX = aside(now)
                    translationY = titleTop.roundToInt() + grow.titleShift(now)
                }
            }
            standing.forEach {
                it.placeWithLayer(0, 0) {
                    val now = clock.now
                    alpha = grow.footSeen(now)
                    translationX = aside(now)
                    translationY = titleTop.roundToInt().toFloat()
                }
            }
            white.forEach { it.place(0, 0) }
            // (Por cima da pílula: os logótipos ficam com as cores deles.)
            logos.forEachIndexed { k, it ->
                val i = from + k
                it.placeWithLayer(0, 0) {
                    val now = clock.now
                    alpha = grow.rowSeen(i, now) * grow.inside(i, now)
                    translationX = aside(now) + logoLeft(it)
                    translationY = grow.rowTop(i, now) - menu.inkTop + (line - it.height) / 2f
                }
            }
            oldLogos.forEachIndexed { k, it ->
                val at = gone.getOrNull(k)?.let { menu.leftTops[it] } ?: return@forEachIndexed
                it.placeWithLayer(0, 0) {
                    val now = clock.now
                    alpha = grow.oldSeen(now)
                    translationX = aside(now, before) + logoLeft(it, before)
                    translationY = at - menu.inkTop + (line - it.height) / 2f
                }
            }
        }
    }
}

/** A pílula branca. O que ela cobre passa a preto sozinho, letra a letra: tira de lá o que apanha escrito, e vê-se a forma por baixo. */
@Composable
private fun GrowPill(menu: GrowMenu, grow: GrowShape, round: Float) = Spacer(
    Modifier.drawBehind {
        val now = menu.clock.now
        val width = grow.pillWidth(now)
        if (width <= 1f) return@drawBehind
        val height = grow.pillHeight(now)
        drawRoundRect(
            Color.White, Offset(grow.pillLeft(now) - menu.inkLeft, grow.pillTop(now) - menu.inkTop), Size(width, height), CornerRadius(minOf(round, height / 2)),
            alpha = grow.pillSeen(now), blendMode = BlendMode.Xor,
        )
    },
)

/** Uma linha: o ícone, o nome, o que está escolhido, e o visto se é a de agora. */
@Composable
private fun GrowRow(item: MorphItem, sizes: GrowSizes, check: () -> Float, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().then(if (item.enabled) Modifier else Modifier.graphicsLayer { alpha = 0.4f }).semantics(mergeDescendants = true) { if (item.on) selected = true }
            .padding(horizontal = sizes.side + sizes.inside),
        horizontalArrangement = Arrangement.spacedBy(sizes.beside), verticalAlignment = Alignment.CenterVertically,
    ) {
        // (O logótipo é à parte, por cima da pílula: aqui só tem o lugar.)
        if (item.channel != null) Spacer(Modifier.width(sizes.logo)) else item.icon?.let { Icon(it, null, Modifier.size(sizes.icon), tint = item.tint) }
        Text(
            item.title, Modifier.weight(1f), color = Color.White, fontSize = sizes.text, lineHeight = 1.22.em, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        item.value?.let { Text(it, color = Color.White.copy(alpha = 0.66f), fontSize = sizes.value, lineHeight = 1.22.em, fontWeight = FontWeight.Medium, maxLines = 1) }
        item.mark?.let { Icon(it, null, Modifier.size(sizes.icon * 0.8f), tint = Color.White.copy(alpha = 0.66f)) }
        if (item.on) Icon(ItvIcons.Check, null, Modifier.size(sizes.icon).graphicsLayer { check().coerceAtLeast(0.01f).let { scaleX = it; scaleY = it } }, tint = Color.White)
    }
}

/** O logótipo do canal de uma linha, numa placa escura: vê-se na forma e na pílula. */
@Composable
private fun RowLogo(channel: Channel, sizes: GrowSizes) = Box(Modifier.size(sizes.logo, sizes.logo * 0.65f).clip(PLATE_SHAPE).logoPlate(channel, PLATE), contentAlignment = Alignment.Center) {
    PadLogo(channel, sizes.logo * 0.78f, sizes.logo * 0.44f, ink = ON_PLATE, letters = 0.6f)
}

private val PLATE = Color(0xFF1D1F25)
private val PLATE_SHAPE = RoundedCornerShape(7.dp)

/** Uma frase no lugar das escolhas, ou depois delas. */
@Composable
private fun GrowNote(text: String, sizes: GrowSizes) = Text(
    text, Modifier.padding(horizontal = sizes.side + sizes.inside, vertical = 9.dp), color = Color.White.copy(alpha = 0.66f), fontSize = sizes.value, lineHeight = 1.32.em,
)

/** O título de umas escolhas, no pé: a linha de onde se entrou, com a seta de voltar antes dela. */
@Composable
private fun GrowTitle(page: MorphPage, sizes: GrowSizes, rtl: Boolean, onBack: () -> Unit) {
    Box(Modifier.fillMaxWidth().focusProperties { canFocus = false }.clickable(null, null) { onBack() }, contentAlignment = Alignment.CenterStart) {
        BackArrow(sizes, rtl)
        GrowRow(MorphItem("title", page.title, page.icon), sizes, check = { 1f })
    }
}

/** O título da página, ao lado de um botão que é só um ícone. */
@Composable
private fun GrowName(title: String, sizes: GrowSizes) = Box(contentAlignment = Alignment.Center) {
    Text(title, color = Color.White, fontSize = sizes.text, lineHeight = 1.22.em, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Onde se escreve para procurar nas linhas, no lugar do nome do botão, ou do título, com a seta de voltar. (Com um teclado é logo dele o que se escreve.) */
@Composable
private fun GrowField(field: PopupField, menu: GrowMenu, pill: Dp, rtl: Boolean) {
    val focus = remember { FocusRequester() }
    val sizes = menu.sizes
    if (menu.open && LocalDesktop.current != null) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val back = LocalStrings.current.backKeyName
        if (menu.at == null) Spacer(Modifier.width(sizes.side)) else Box(
            Modifier.width(pill).fillMaxHeight().focusProperties { canFocus = false }.clickable(null, null, role = Role.Button) { menu.back() }.semantics { contentDescription = back },
            contentAlignment = Alignment.CenterStart,
        ) { BackArrow(sizes, rtl) }
        PopupInput(field, Modifier.weight(1f).focusRequester(focus).focusProperties { canFocus = menu.open }, ItvIcons.Search, ImeAction.Search) { menu.pick() }
        Spacer(Modifier.width(sizes.side))
    }
}

/** O campo da página que se deixou, a apagar-se. */
@Composable
private fun GrowFieldLeft(field: PopupField, nested: Boolean, pill: Dp, sizes: GrowSizes) =
    Box(Modifier.padding(start = if (nested) pill else sizes.side, end = sizes.side), contentAlignment = Alignment.Center) { PopupInputFace(field, icon = ItvIcons.Search) }

@Composable
private fun BackArrow(sizes: GrowSizes, rtl: Boolean) =
    Icon(ItvIcons.Back, null, Modifier.padding(start = sizes.side).size(sizes.inside).rotate(if (rtl) 180f else 0f), tint = Color.White.copy(alpha = 0.62f))

/** Com mais linhas do que isto não se escrevem todas. */
private const val MANY = 40

/** Aberto, tocar fora recolhe-o, a pílula vai atrás do rato, e as teclas são dele. (O dedo pode vir só deslizar: a pílula só vai para a linha em que se toca.) */
private fun Modifier.holds(menu: GrowMenu, rtl: Boolean): Modifier =
    pointerInput(menu) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
            val shape = menu.shape ?: return@awaitEachGesture
            val now = menu.clock.now
            if (down.x !in shape.left(now)..shape.right(now) || down.y !in shape.top(now)..shape.bottom(now)) {
                currentEvent.changes.forEach { it.consume() }
                menu.close()
            }
        }
    }.pointerInput(menu) {
        awaitPointerEventScope {
            // (Também dizem que o rato mexeu quando é o que está por baixo dele que muda.)
            var last = Offset.Unspecified
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val at = event.changes.first().position
                if (event.type == PointerEventType.Move && !event.changes.first().pressed && last != Offset.Unspecified && last != at) {
                    val shape = menu.shape ?: continue
                    val now = menu.clock.now
                    if (at.x in shape.left(now)..shape.right(now)) menu.point(shape.rowAt(at.y, now))
                }
                last = at
            }
        }
    }.onPreviewKeyEvent { menu.onKey(it, rtl) }.focusRequester(menu.keys).focusable()

/** Enquanto está aberto: Voltar é dele, a faixa de cima da janela também, e com o teclado o foco volta ao botão no fim. */
@Composable
private fun Held(menu: GrowMenu) {
    val desktop = LocalDesktop.current
    val focus = LocalFocusManager.current
    val input = LocalInputModeManager.current
    val rooted = LocalRootKeys.current
    BackHandler { menu.back() }
    CoversWindow()
    DisposableEffect(menu) {
        if (desktop != null) desktop.menus++
        onDispose {
            if (desktop != null) desktop.menus--
            if (rooted) return@onDispose
            focus.clearFocus()
            if (desktop?.keyboard ?: (input.inputMode == InputMode.Keyboard)) runCatching { menu.anchor.focus.requestFocus() }
        }
    }
    // (A cada página outra vez: na de antes podia ser do campo dela.)
    if (!rooted) LaunchedEffect(menu, menu.at) { runCatching { menu.keys.requestFocus() } }
}
