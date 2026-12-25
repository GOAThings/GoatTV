package cc.slokker.itv.ui.morph

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.playback.HudButton
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.tablet.LocalDesktop

/** As medidas da barra quando ela é que é o menu: as dos botões dela. */
@Immutable
internal data class BarSizes(
    /** A pílula (a altura dos botões), e os cantos dela (null: redonda de todo). */
    val pill: Dp = 44.dp, val pillRound: Dp? = null,
    /** O ícone, dele ao nome, e as letras. */
    val icon: Dp = 21.dp, val beside: Dp = 9.dp, val text: TextUnit = 16.sp,
    /** Da ponta da barra ao título, a seta de voltar, o que há de cada lado de uma escolha, e o visto. */
    val inset: Dp = 13.dp, val chevron: Dp = 18.dp, val option: Dp = 18.dp, val check: Dp = 19.dp,
)

/** A barra do leitor: os menus em que ela se transforma (ver [BarMenu]), e onde está cada botão, para os que saem deles. */
@Stable
internal class BarHome : Popups<BarMenu>() {
    /** Como um botão está na barra: o lugar dele, com o nome ou sem ele, e quanto tem de cada lado. */
    data class Face(val place: Int, val named: Boolean, val side: Dp)

    private val anchors = HashMap<HudButton, MorphAnchor>()
    val faces = mutableStateMapOf<HudButton, Face>()
    var bar: LayoutCoordinates? = null
        set(value) {
            field = value
            anchors.values.forEach { it.span = value }
        }

    fun anchor(button: HudButton): MorphAnchor = anchors.getOrPut(button) { MorphAnchor().also { it.span = bar } }

    /** O que está no lugar [place] da barra a fugir para o lado dele, enquanto ela é um menu; o botão de onde ele saiu passa a título. */
    fun GraphicsLayerScope.away(place: Int, rtl: Boolean, shove: Float) {
        val menu = current ?: return
        // (Primeiro a hora: é por ela que se volta a perguntar, e a barra ainda pode não se ter medido.)
        val now = menu.clock.now
        if (!menu.laid) return
        val motion = menu.motion
        val d = place - (faces[menu.from]?.place ?: 0)
        if (d == 0) {
            alpha = if (motion.still) motion.otherSeen(now) else 0f
            return
        }
        appear(motion.otherSeen(now), shove / 15)
        translationX = motion.otherShift(d, now) * if (rtl) -1 else 1
    }
}

/** As escolhas do botão [from], para a barra passar a ser elas. Esperam pelo clique enquanto isto estiver no ecrã. */
@Composable
internal fun rememberBarMenu(home: BarHome, from: HudButton, after: Long = SETTLED_MS, page: @Composable (String?) -> MorphPage): BarMenu {
    val rows by rememberUpdatedState(page)
    val menu = remember(home, from) { BarMenu(home, from) { rows(it) } }
    Waits(home, menu, after)
    return menu
}

/**
 * A barra do leitor quando ela própria passa a ser as escolhas de um botão, [from] (ver [BarChoices] para tudo o que se mexe). Para o comando:
 * [move], [pick], [back].
 */
@Stable
internal class BarMenu(private val home: BarHome, val from: HudButton, private val rows: @Composable (String?) -> MorphPage) : Popup() {
    /** Os sítios e os movimentos, com as medidas do ecrã. */
    var motion = BarChoices(BarChoices.Look(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f))

    private val steps = mutableStateListOf<Pair<String, Int>>()
    val at: String? get() = steps.lastOrNull()?.first

    /** O que está à vista, e o que ainda está a sair (e onde estava cada coisa dele). */
    var shown: MorphPage? = null
    var leaving by mutableStateOf<MorphPage?>(null)
    var leftAt = FloatArray(0)
        private set
    var leftTitle = 0f
        private set

    /** Já se sabe onde fica cada coisa. */
    var laid = false
        private set
    private var turning: Int? = null
    private val items: List<MorphItem> get() = shown?.items.orEmpty()

    @Composable
    fun page(): MorphPage = rows(at)

    fun close() {
        if (!open) return
        open = false
        motion.close(clock.start())
    }

    /** Já é outra vez a barra de sempre. */
    override fun gone() {
        super.gone()
        steps.clear()
        leaving = null
        laid = false
    }

    /** O que se mediu: a largura da barra, a do título e a de cada escolha. */
    private class Measured(val width: Float, val title: Float, val widths: FloatArray, val rtl: Boolean, val inside: Float)

    private var measured: Measured? = null

    override fun begin(again: Boolean) {
        if (again && steps.isEmpty() && laid) {
            pressed = false
            return motion.again(clock.start())
        }
        steps.clear()
        leaving = null
        turning = null
        pressed = false
        laid = false
        // (Aberta antes de estar toda escrita: começa assim que estiver.)
        measured?.takeIf { it.widths.size >= items.size }?.let(::lay)
    }

    override fun rehearses(now: Double) {
        laid = false
        measured?.let(::lay)
    }

    override fun rests() {
        motion.shut()
        laid = false
    }

    val chosen: Int get() = motion.chosen

    /** O rato está em cima da escolha [at]. Acabada de escolher uma, a barra está para voltar ao que era: passar por cima de outra não conta. */
    fun point(at: Int) {
        if (!open || at < 0 || at == chosen || motion.backAt != BarChoices.NEVER) return
        motion.choose(at, clock.start())
    }

    fun move(by: Int) {
        if (!open) return
        val to = chosen + by
        if (to in items.indices) motion.choose(to, clock.start())
    }

    fun pick(at: Int = chosen) {
        val item = items.getOrNull(at) ?: return
        if (!open) return
        val now = clock.start()
        motion.choose(at, now)
        if (item.into != null) {
            leave(now)
            steps += item.into to at
            return
        }
        motion.pick(now)
        item.act()
    }

    /** Volta às escolhas de antes; nas primeiras, a barra volta ao que era. */
    fun back() {
        if (!open) return
        if (steps.isEmpty()) return close()
        leave(clock.start())
        turning = steps.removeAt(steps.lastIndex).second
    }

    private fun leave(now: Double) {
        leftAt = FloatArray(items.size) { motion.optionX(it, now) }
        leftTitle = motion.titleX(now)
        leaving = shown
        turning = -1
    }

    /** Em cada frame. */
    fun tick(now: Double) {
        if (now >= motion.backAt) close()
        if (leaving != null && motion.oldSeen(now) <= 0f && motion.oldTitleSeen(now) <= 0f) leaving = null
    }

    /** Medido o que há para escolher. [inside]: o que cada botão tem antes do ícone. */
    fun settle(width: Float, title: Float, widths: FloatArray, rtl: Boolean, inside: Float) {
        val now = Measured(width, title, widths, rtl, inside)
        measured = now
        if (alive) lay(now)
    }

    /** A barra começa a mudar, ou acerta-se. */
    private fun lay(known: Measured) {
        val now = if (laid || !alive) clock.time else clock.start()
        val first = items.indexOfFirst { it.on }.coerceAtLeast(0)
        if (!laid) {
            laid = true
            val whole = home.bar?.takeIf { it.isAttached }
            val spot = home.anchor(from).at?.takeIf { it.isAttached }?.let { whole?.localBoundingBoxOf(it, clipBounds = false) }
            val x = if (spot == null) known.width / 2 else if (known.rtl) known.width - spot.right else spot.left
            motion.open(x, spot?.width ?: 0f, x + known.inside, first, now)
        }
        turning?.let { row -> motion.turn(if (row < 0) first else row, now) }
        turning = null
        if (motion.lay(known.width, known.title, known.widths, now) && alive) clock.start()
    }

    private var pressed = false

    /** As teclas, com ela aberta. true: era dela. */
    fun onKey(e: KeyEvent, rtl: Boolean): Boolean {
        val down = e.type == KeyEventType.KeyDown
        when (e.key) {
            Key.DirectionLeft, Key.DirectionRight -> if (down) move(if ((e.key == Key.DirectionRight) != rtl) 1 else -1)
            Key.Tab -> if (down && items.isNotEmpty()) motion.choose((chosen + 1) % items.size, clock.start())
            Key.DirectionUp, Key.DirectionDown -> {}
            Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar -> if (down) pressed = true else if (pressed) {
                pressed = false
                pick()
            }
            Key.Escape, Key.Back -> if (down) back()
            else -> return false
        }
        return true
    }

}

/** Por cima dos botões da barra, com o tamanho dela: o título e as escolhas do que está aberto, e os que esperam. */
@Composable
internal fun BarMenus(home: BarHome, sizes: BarSizes, modifier: Modifier = Modifier) = home.all.forEach { menu -> key(menu) { BarMenuRow(home, menu, sizes, modifier) } }

@Composable
private fun BarMenuRow(home: BarHome, menu: BarMenu, sizes: BarSizes, modifier: Modifier) {
    val page = menu.page().kept()
    val face = home.faces[menu.from]
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val still = OpeningChoice.reduceMotion(LocalContext.current)
    val motion = remember(density, sizes) {
        val look = with(density) {
            BarChoices.Look(
                inset = sizes.inset.toPx(), chevron = (sizes.chevron + sizes.beside).toPx(), gap = 14.dp.toPx(), after = 26.dp.toPx(), end = 7.dp.toPx(),
                shove = SHOVE.toPx(), spread = 8.dp.toPx(), come = 66.dp.toPx(), leave = 28.dp.toPx(),
            )
        }
        BarChoices(look).also { menu.motion = it }
    }
    SideEffect {
        motion.still = still
        menu.shown = page
    }
    LaunchedEffect(menu, motion) {
        menu.clock.run { now ->
            menu.tick(now)
            val gone = motion.closed(now) && !menu.open
            if (gone && menu.alive) home.gone(menu)
            !gone && (!motion.rests(now) || motion.backAt != BarChoices.NEVER)
        }
    }
    Prepares(menu, "bar", { menu.shown?.items?.size ?: 0 })
    if (menu.open) Held(menu, home.anchor(menu.from))
    val slide = rememberScrollableState { by -> motion.slide(by).also { if (it != 0f) menu.clock.start() } }
    val pillRound = with(density) { (sizes.pillRound ?: (sizes.pill / 2)).toPx() }
    val named = face?.named != false
    Layout(
        contents = listOf(
            { BarTitle(page, sizes, rtl, chevron = { motion.chevronSeen(menu.clock.now) }, word = { if (named) 1f else motion.chevronSeen(menu.clock.now) }) { menu.back() } },
            { menu.leaving?.let { BarTitle(it, sizes, rtl, chevron = { 1f }, word = { 1f }) {} } },
            {
                page.items.forEachIndexed { i, item ->
                    if (menu.writes(i)) key(menu.at, item.key) {
                        BarOption(item, sizes, check = { motion.checkScale(menu.clock.now) }, Modifier.clickable(null, null, enabled = menu.open, role = Role.Button) { menu.pick(i) }.focusProperties { canFocus = false })
                    }
                }
                if (page.items.isEmpty() && page.note != null) BarOption(MorphItem("note", page.note, tint = Color.White.copy(alpha = 0.7f)), sizes, check = { 1f })
            },
            { menu.leaving?.items?.forEach { BarOption(it, sizes, check = { 1f }) } },
        ),
        modifier = modifier.waits(menu)
            .then(if (menu.open) Modifier.holds(menu, rtl) else Modifier)
            // (Para a frente é para onde se lê.)
            .scrollable(slide, Orientation.Horizontal, enabled = menu.open, reverseDirection = !rtl)
            .then(if (menu.open) LocalDesktop.current?.across(slide) ?: Modifier else Modifier)
            // Por trás do vidro da barra vê-se a imagem: as letras que a pílula cobre precisam de preto por baixo.
            .drawBehind { pill(motion, menu.clock.now, rtl, sizes.pill.toPx(), pillRound, MORPH_INK, BlendMode.SrcOver, inside = 1.dp.toPx()) }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val now = menu.clock.now
                pill(motion, now, rtl, sizes.pill.toPx(), pillRound, Color.White, BlendMode.Xor, inside = 0f)
                // Ainda há mais para o fim: as últimas apagam-se na ponta.
                val more = (motion.hidden(end = true, now) / 24.dp.toPx()).coerceIn(0f, 1f) * motion.openness(now)
                if (more > 0f) {
                    val reach = 44.dp.toPx()
                    val from1 = if (rtl) reach else size.width - reach
                    val to = if (rtl) 0f else size.width
                    drawRect(
                        Brush.horizontalGradient(0f to Color.Black, 0.8f to Color.Black.copy(alpha = 1 - more), startX = from1, endX = to),
                        Offset(if (rtl) 0f else size.width - reach, 0f), Size(reach, size.height), blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) { (title, oldTitle, options, oldOptions), constraints ->
        val loose = Constraints(maxHeight = constraints.maxHeight)
        val width = constraints.maxWidth
        val name = title.map { it.measure(loose) }
        val oldName = oldTitle.map { it.measure(loose) }
        val placed = options.map { it.measure(loose) }
        val gone = oldOptions.map { it.measure(loose) }
        layout(width, constraints.maxHeight) {
            menu.settle(width.toFloat(), name.firstOrNull()?.width?.toFloat() ?: 0f, FloatArray(placed.size) { placed[it].width.toFloat() }, rtl, (face?.side ?: 0.dp).toPx())
            val blur = 4.dp.toPx()
            fun real(x: Float, w: Int) = if (rtl) width - x - w else x
            fun middle(h: Int) = (constraints.maxHeight - h) / 2
            name.forEach {
                it.placeWithLayer(0, middle(it.height)) {
                    val now = menu.clock.now
                    alpha = motion.titleSeen(now) * if (still) motion.openness(now) else 1f
                    translationX = real(motion.titleX(now), it.width)
                }
            }
            oldName.forEach {
                it.placeWithLayer(0, middle(it.height)) {
                    alpha = motion.oldTitleSeen(menu.clock.now)
                    translationX = real(menu.leftTitle, it.width)
                }
            }
            placed.forEachIndexed { i, it ->
                it.placeWithLayer(0, middle(it.height)) {
                    val now = menu.clock.now
                    appear(motion.optionSeen(i, now) * motion.inside(i, now), blur)
                    translationX = real(motion.optionX(i, now), it.width)
                }
            }
            gone.forEachIndexed { i, it ->
                it.placeWithLayer(0, middle(it.height)) {
                    appear(motion.oldSeen(menu.clock.now), blur)
                    translationX = real(menu.leftAt.getOrElse(i) { 0f }, it.width)
                }
            }
        }
    }
}

/** A pílula branca (e, por baixo dela, o preto que se vê nas letras: um pouco mais pequeno, para não sair pelas bordas). */
private fun DrawScope.pill(motion: BarChoices, now: Double, rtl: Boolean, height: Float, round: Float, color: Color, mode: BlendMode, inside: Float) {
    val width = motion.pillWidth(now)
    val seen = motion.pillSeen(now)
    if (width < 2f || seen <= 0f) return
    val tall = height * (1 - motion.pillSunk(now))
    val x = motion.pillX(now).let { if (rtl) size.width - it - width else it }
    drawRoundRect(
        color, Offset(x + inside, (size.height - tall) / 2 + inside), Size((width - 2 * inside).coerceAtLeast(0f), tall - 2 * inside), CornerRadius((round - inside).coerceAtMost(tall / 2)),
        alpha = seen, blendMode = mode,
    )
}

/** O título, com o que o botão tinha: a seta de voltar antes do ícone, e o nome. */
@Composable
private fun BarTitle(page: MorphPage, sizes: BarSizes, rtl: Boolean, chevron: () -> Float, word: () -> Float, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxHeight().clickable(null, null, role = Role.Button) { onBack() }.focusProperties { canFocus = false },
        horizontalArrangement = Arrangement.spacedBy(sizes.beside), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ItvIcons.Back, null, Modifier.size(sizes.chevron).graphicsLayer { alpha = chevron() }.rotate(if (rtl) 180f else 0f), tint = Color.White.copy(alpha = 0.62f))
        page.icon?.let { Icon(it, null, Modifier.size(sizes.icon), tint = Color.White) }
        Text(page.title, Modifier.graphicsLayer { alpha = word() }, color = Color.White, fontSize = sizes.text, lineHeight = 1.22.em, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** Uma escolha: o nome, o que está escolhido nela se abre outras, e o lugar do visto. */
@Composable
private fun BarOption(item: MorphItem, sizes: BarSizes, check: () -> Float, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxHeight().semantics(mergeDescendants = true) { if (item.on) selected = true }.padding(horizontal = sizes.option),
        horizontalArrangement = Arrangement.spacedBy(sizes.beside), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(item.title, color = item.tint, fontSize = sizes.text, lineHeight = 1.22.em, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        item.value?.let { Text(it, color = Color.White.copy(alpha = 0.66f), fontSize = sizes.text, lineHeight = 1.22.em, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false) }
        // O lugar do visto está sempre guardado: ele a passar de uma para outra não as empurra.
        if (item.into == null && item.key != "note") Box(Modifier.size(sizes.check)) {
            if (item.on) Icon(ItvIcons.Check, null, Modifier.size(sizes.check).graphicsLayer { check().coerceAtLeast(0.01f).let { scaleX = it; scaleY = it } }, tint = Color.White)
        }
    }
}

/** Aberta, a pílula vai atrás do rato, e as teclas são dela. */
private fun Modifier.holds(menu: BarMenu, rtl: Boolean): Modifier =
    pointerInput(menu, rtl) {
        awaitPointerEventScope {
            var last = Offset.Unspecified
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val at = event.changes.first().position
                if (event.type == PointerEventType.Move && !event.changes.first().pressed && last != Offset.Unspecified && last != at) {
                    menu.point(menu.motion.optionAt(if (rtl) size.width - at.x else at.x, menu.clock.now))
                }
                last = at
            }
        }
    }.onPreviewKeyEvent { menu.onKey(it, rtl) }.focusRequester(menu.keys).focusable()

/** Enquanto é um menu: Voltar é dela, e com o teclado o foco volta ao botão no fim. */
@Composable
private fun Held(menu: BarMenu, anchor: MorphAnchor) {
    val desktop = LocalDesktop.current
    val focus = LocalFocusManager.current
    val input = LocalInputModeManager.current
    val rooted = LocalRootKeys.current
    BackHandler { menu.back() }
    DisposableEffect(menu) {
        if (desktop != null) desktop.menus++
        onDispose {
            if (desktop != null) desktop.menus--
            if (rooted) return@onDispose
            focus.clearFocus()
            if (desktop?.keyboard ?: (input.inputMode == InputMode.Keyboard)) runCatching { anchor.focus.requestFocus() }
        }
    }
    if (!rooted) LaunchedEffect(menu) { runCatching { menu.keys.requestFocus() } }
}

/** Quanto os botões se afastam ao fugir. */
internal val SHOVE = 44.dp
