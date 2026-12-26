package cc.slokker.itv.ui.morph

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.playback.SubtitleLook
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.tablet.CoversWindow
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.tablet.space
import kotlin.math.roundToInt

/** Uma linha das escolhas ao lado da imagem. [apart]: antes dela há um traço. */
@Immutable
internal sealed interface RoomRow {
    val key: String
    val title: String
    val apart: Boolean

    /** Uma de várias (uma faixa): estar nela é escolhê-la. */
    class Pick(override val key: String, override val title: String, val on: Boolean, override val apart: Boolean = false, val act: () -> Unit) : RoomRow

    /** Um nome com umas bolas a seguir (o tamanho das letras): ← → passam de uma para outra. */
    class Marks(override val key: String, override val title: String, val marks: List<RoomMark>, val chosen: Int, override val apart: Boolean = false, val act: (Int) -> Unit) : RoomRow

    /** Um nome com uma régua (o brilho), do [from] ao [to]; [label]: como se diz o valor. */
    class Scale(
        override val key: String, override val title: String, val from: Int, val to: Int, val value: Int, val label: (Int) -> String, override val apart: Boolean = false, val act: (Int) -> Unit,
    ) : RoomRow

    /** Uma coisa que se faz. */
    class Do(override val key: String, override val title: String, val enabled: Boolean, override val apart: Boolean = false, val act: () -> Unit) : RoomRow
}

/** O que está numa bola: um "A" deste tamanho ou com este aspeto, ou onde as legendas ficam. */
@Immutable
internal class RoomMark(val label: String, val size: String? = null, val style: String? = null, val position: String? = null)

/** [sample]: uma legenda a fingir, para se ver o aspeto que se escolhe quando ninguém está a falar. */
@Immutable
internal class RoomPage(val title: String, val icon: ImageVector, val rows: List<RoomRow>, val note: String? = null, val sample: String? = null)

/** As escolhas que se podem ter ao lado da imagem, num palco: as que lá estão, e as que esperam pelo clique. */
@Stable
internal class RoomHome : Popups<RoomMenu>() {
    fun close() {
        current?.close()
    }

    /** Quanto se veem os botões do leitor, que saem para lhes dar o lugar. */
    fun hud(): Float {
        val menu = current ?: return 1f
        val now = menu.clock.now
        return menu.room.hud(now)
    }
}

/** Umas escolhas para o lado da imagem, que esperam pelo clique enquanto isto estiver no ecrã. */
@Composable
internal fun rememberRoomMenu(home: RoomHome, after: Long = SETTLED_MS, page: @Composable () -> RoomPage): RoomMenu {
    val rows by rememberUpdatedState(page)
    val menu = remember(home) { RoomMenu { rows() } }
    Waits(home, menu, after)
    return menu
}

/**
 * As escolhas que se veem na imagem (as legendas, o brilho e as cores): ela afasta-se para o lado e elas ficam no preto que deixou (ver
 * [MakeRoom]). O que se escolhe vê-se logo nela; OK ou Voltar trazem-na de volta. Para o comando: [move], [turn], [close].
 */
@Stable
internal class RoomMenu(val page: @Composable () -> RoomPage) : Popup() {
    val room = MakeRoom()
    private var rows: List<RoomRow> = emptyList()

    /** A linha em que se está, para a coluna não a deixar de fora. */
    var at by mutableIntStateOf(0)
        private set

    /** A legenda a fingir, numa das linhas do aspeto delas. */
    var sample by mutableStateOf<String?>(null)
        private set
    private var words: String? = null

    /** Aberto, mas ainda sem se saber o que há para escolher. */
    private var early = false

    /** Já se sabe o que há para escolher. */
    fun settle(page: RoomPage, still: Boolean) {
        rows = page.rows
        words = page.sample
        room.still = still
        if (early) begin(again = false)
    }

    override fun begin(again: Boolean) {
        early = rows.isEmpty()
        pressed = false
        if (early) return
        rehearses(clock.start())
    }

    override fun rehearses(now: Double) {
        at = rows.indexOfFirst { it is RoomRow.Pick && it.on }.coerceAtLeast(0)
        room.open(at, now)
    }

    override fun rests() = room.shut()

    fun close() {
        if (!open) return
        open = false
        sample = null
        room.close(clock.start())
    }

    /** Passa para a linha [row]; [act]: numa faixa, é escolhê-la. */
    fun choose(row: Int, act: Boolean = true) {
        val to = rows.getOrNull(row) ?: return
        if (!open) return
        room.choose(row, clock.start())
        at = row
        sample = words.takeIf { to is RoomRow.Marks }
        if (act && to is RoomRow.Pick && !to.on) {
            room.check(clock.start())
            to.act()
        }
    }

    fun move(by: Int) = choose(room.chosen + by)

    /** ← → na linha em que se está. */
    fun turn(by: Int) {
        if (!open) return
        when (val row = rows.getOrNull(room.chosen)) {
            is RoomRow.Marks -> (row.chosen + by).let { if (it in row.marks.indices) row.act(it) }
            is RoomRow.Scale -> (row.value + by).let { if (it in row.from..row.to) row.act(it) }
            else -> {}
        }
    }

    /** OK: faz o que a linha tem a fazer, ou a imagem volta. */
    fun pick() {
        val row = rows.getOrNull(room.chosen)
        if (row is RoomRow.Do) { if (row.enabled) row.act() } else close()
    }

    private var pressed = false

    fun onKey(e: KeyEvent, rtl: Boolean): Boolean {
        val down = e.type == KeyEventType.KeyDown
        when (e.key) {
            Key.DirectionUp -> if (down) move(-1)
            Key.DirectionDown -> if (down) move(1)
            Key.Tab -> if (down && rows.isNotEmpty()) choose((room.chosen + 1) % rows.size, act = false)
            Key.DirectionLeft, Key.DirectionRight -> if (down) turn(if ((e.key == Key.DirectionRight) != rtl) 1 else -1)
            Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar -> if (down) pressed = true else if (pressed) {
                pressed = false
                pick()
            }
            Key.Escape, Key.Back -> if (down) close()
            else -> return false
        }
        return true
    }
}

/**
 * Onde a imagem fica: [stage], o palco todo; [picture], a parte dele que ela enche mesmo (sem as barras pretas). Tudo o que está no palco vai com
 * ela, na mesma proporção. [round]: os cantos ao lado. [upright]: num telemóvel ao alto as escolhas ficam por baixo dela, e ela só encolhe um
 * pouco.
 */
internal class RoomFit(private val home: RoomHome, stage: Rect, private val picture: Rect, rtl: Boolean, private val round: Float, upright: Boolean = false) {
    private val aside: Rect = if (upright) {
        val width = stage.width * UPRIGHT
        val gap = (stage.width - width) / 2
        Rect(Offset(stage.left + gap, stage.top + gap * 0.6f), Size(width, width * picture.height / picture.width))
    } else run {
        val width = minOf(stage.width * MakeRoom.PICTURE, stage.height * TALLEST * picture.width / picture.height)
        val height = width * picture.height / picture.width
        val left = if (rtl) stage.left + stage.width * MakeRoom.EDGE else stage.right - stage.width * MakeRoom.EDGE - width
        Rect(Offset(left, stage.center.y - height / 2), Size(width, height))
    }

    /** Onde se vê agora o que está em [rect]. */
    fun place(rect: Rect): Rect {
        val menu = home.current ?: return rect
        val now = menu.clock.now
        val room = menu.room
        val scale = room.between(1f, aside.width / picture.width, now)
        val left = room.between(picture.left, aside.left, now) + (rect.left - picture.left) * scale
        val top = room.between(picture.top, aside.top, now) + (rect.top - picture.top) * scale
        return Rect(left, top, left + rect.width * scale, top + rect.height * scale)
    }

    /** Os cantos da imagem, no tamanho em que ela está. */
    fun corners(): Float {
        val menu = home.current ?: return 0f
        return menu.room.round(round, menu.clock.now)
    }

    /** O que se vê do que está em [rect], com os cantos redondos, contado de dentro dele; null com a imagem no sítio. */
    fun window(rect: Rect): RoundWindow? {
        val menu = home.current ?: return null
        val now = menu.clock.now
        val round = menu.room.round(round, now) / menu.room.between(1f, aside.width / picture.width, now)
        if (round <= 0f) return null
        return RoundWindow(picture.left - rect.left, picture.top - rect.top, picture.right - rect.left, picture.bottom - rect.top, round)
    }

    companion object {
        private const val TALLEST = 0.8f

        /** Quanto da largura a imagem ocupa, num telemóvel ao alto. */
        const val UPRIGHT = 0.86f
    }
}

/**
 * As escolhas, no preto ao lado da imagem: por cima do palco todo, enquanto ela está afastada. (E as que esperam.) [under]: num telemóvel ao
 * alto, onde está a imagem, por cima das escolhas.
 */
@Composable
internal fun RoomLayer(home: RoomHome, modifier: Modifier = Modifier, under: Rect? = null) {
    IslandWaits(home.busy, home::close)
    home.all.forEach { menu -> key(menu) { RoomRows(home, menu, modifier, under) } }
}

@Composable
private fun RoomRows(home: RoomHome, menu: RoomMenu, modifier: Modifier, under: Rect?) {
    val still = OpeningChoice.reduceMotion(LocalContext.current)
    LaunchedEffect(menu) {
        menu.clock.run { now ->
            if (!menu.open && menu.alive && menu.room.closed(now)) home.gone(menu)
            !menu.room.rests(now)
        }
    }
    val page = menu.page()
    SideEffect { menu.settle(page, still) }
    Prepares(menu, "room", { page.rows.size })
    if (menu.open) Held(menu)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // (Os botões do leitor continuam por baixo, sem se verem: os toques não passam para eles.)
    val holds = Modifier.pointerInput(menu) { detectTapGestures { } }.onPreviewKeyEvent { menu.onKey(it, rtl) }.focusRequester(menu.keys).focusable()
    if (under != null) return Below(menu, page, under, rtl, modifier.fillMaxSize().waits(menu).then(if (menu.open) holds else Modifier))
    BoxWithConstraints(modifier.fillMaxSize().waits(menu).then(if (menu.open) holds else Modifier)) {
        val (maxWidth, maxHeight) = space()
        // Tocar na imagem trá-la de volta.
        if (menu.open) Spacer(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(maxWidth * (MakeRoom.PICTURE + MakeRoom.EDGE)).pointerInput(menu) { detectTapGestures { menu.close() } })
        val unit = maxWidth.value / 1280
        val words = (WORDS * unit).coerceIn(19f, 38f)
        val start = maxWidth * MakeRoom.WORDS
        val width = maxWidth * (1 - MakeRoom.PICTURE - MakeRoom.EDGE - MakeRoom.WORDS) - 28.dp
        val sizes = RoomSizes(words, row = maxOf(words * ROW, 46f).dp, mark = (54 * unit).coerceIn(38f, 68f).dp, width)
        Column(
            Modifier.align(Alignment.CenterStart).padding(start = start).width(width).verticalScroll(rememberScrollState()).padding(vertical = 14.dp).heightIn(min = maxHeight * MakeRoom.PICTURE),
        ) {
            Lines(menu, page, sizes, top = (20 * unit).coerceIn(6f, 26f).dp, apart = (14 * unit).coerceAtLeast(7f).dp, rtl)
        }
    }
}

/** O título, o que houver a dizer, e as linhas. */
@Composable
private fun Lines(menu: RoomMenu, page: RoomPage, sizes: RoomSizes, top: Dp, apart: Dp, rtl: Boolean) {
    Heading(menu, page, sizes, rtl)
    Spacer(Modifier.height(top))
    page.note?.let { Text(it, Modifier.arrives(menu, 1).padding(vertical = 8.dp), color = FAINT, fontSize = (sizes.words * 0.62f).sp, lineHeight = 1.35.em) }
    page.rows.forEachIndexed { i, row ->
        if (menu.writes(i)) key(row.key) {
            if (row.apart) Spacer(Modifier.arrives(menu, i).padding(vertical = apart).fillMaxWidth(0.9f).height(1.dp).background(Color.White.copy(alpha = 0.15f)))
            RoomLine(menu, row, i, sizes, rtl)
        }
    }
}

/** Num telemóvel ao alto: o preto da imagem ([picture]) desce por cima da página até ao fundo do ecrã, e as escolhas ficam por baixo dela. */
@Composable
private fun Below(menu: RoomMenu, page: RoomPage, picture: Rect, rtl: Boolean, modifier: Modifier) {
    val density = LocalDensity.current
    val (start, top, bottom) = with(density) { listOf(picture.width * MakeRoom.WORDS, picture.top + picture.height * RoomFit.UPRIGHT + picture.width * 0.075f, picture.bottom).map { it.toDp() } }
    Box(
        modifier.drawBehind {
            val part = menu.room.part(menu.clock.now).coerceIn(0f, 1f)
            // (E por cima dela, onde estão as horas do telemóvel.)
            drawRect(Color.Black, size = Size(size.width, picture.top), alpha = part)
            drawRect(Color.Black, Offset(0f, picture.bottom), Size(size.width, (size.height - picture.bottom) * part))
        },
    ) {
        if (menu.open) Spacer(Modifier.fillMaxWidth().height(bottom).pointerInput(menu) { detectTapGestures { menu.close() } })
        Column(Modifier.padding(top = top).fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = start.coerceAtLeast(22.dp), end = 22.dp, bottom = 18.dp)) {
            Lines(menu, page, RoomSizes(20f, row = 50.dp, mark = 46.dp, width = with(density) { picture.width.toDp() } - 44.dp), top = 6.dp, apart = 10.dp, rtl)
        }
    }
}

/** As medidas das linhas, conforme o palco: as letras ([words], em sp), a altura, as bolas e a largura que há. */
private class RoomSizes(val words: Float, val row: Dp, val mark: Dp, val width: Dp)

/** O que isto é, com a seta de voltar: a mesma coisa que tocar na imagem. */
@Composable
private fun Heading(menu: RoomMenu, page: RoomPage, sizes: RoomSizes, rtl: Boolean) {
    val size = (sizes.words * 0.6f).coerceAtLeast(14f)
    Row(
        Modifier.arrives(menu, 0).heightIn(min = 40.dp).clip(CircleShape).focusProperties { canFocus = false }.clickable(null, null, role = Role.Button) { menu.close() }.padding(end = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ItvIcons.Back, null, Modifier.size((size * 1.1f).dp).rotate(if (rtl) 180f else 0f), tint = FAINT)
        Icon(page.icon, null, Modifier.size((size * 1.15f).dp), tint = FAINT)
        Text(page.title, color = FAINT, fontSize = size.sp, lineHeight = 1.22.em, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomLine(menu: RoomMenu, row: RoomRow, index: Int, sizes: RoomSizes, rtl: Boolean) {
    val clock = menu.clock
    val room = menu.room
    val blur = with(LocalDensity.current) { 4.dp.toPx() }
    val away = with(LocalDensity.current) { 38.dp.toPx() }
    // A de agora está em grande.
    val large = Modifier.graphicsLayer {
        val scale = room.rowScale(index, clock.now)
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
    }
    val seen = remember { BringIntoViewRequester() }
    if (menu.at == index && menu.open) LaunchedEffect(Unit) { seen.bringIntoView() }
    val base = Modifier.fillMaxWidth().bringIntoViewRequester(seen).heightIn(min = sizes.row).graphicsLayer {
        val now = clock.now
        val seen = room.rowSeen(index, now)
        appear(seen, blur)
        alpha = room.rowAlpha(index, now)
        translationX = (1 - seen) * away * if (rtl) 1 else -1
    }.then(if (row is RoomRow.Scale) Modifier else large)
    val name: @Composable (Modifier) -> Unit = {
        Text(row.title, it, color = Color.White, fontSize = sizes.words.sp, lineHeight = 1.18.em, fontWeight = FontWeight.SemiBold, letterSpacing = if (rtl) TextUnit.Unspecified else (-0.02).em, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    when (row) {
        is RoomRow.Pick -> Row(
            base.focusProperties { canFocus = false }.clickable(null, null, role = Role.RadioButton) { menu.choose(index) }.semantics { selected = row.on },
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            name(Modifier.weight(1f, fill = false))
            if (row.on) Icon(ItvIcons.Check, null, Modifier.size((sizes.words * 0.86f).dp).graphicsLayer { room.checkScale(clock.now).coerceAtLeast(0.01f).let { scaleX = it; scaleY = it } }, tint = BLUE)
        }
        is RoomRow.Marks -> FlowRow(base, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            name(Modifier.padding(end = 4.dp))
            Row {
                row.marks.forEachIndexed { i, mark ->
                    Mark(mark, on = i == row.chosen, sizes) {
                        menu.choose(index, act = false)
                        row.act(i)
                    }
                }
            }
        }
        is RoomRow.Scale -> Column(base.padding(vertical = 4.dp), verticalArrangement = Arrangement.Center) {
            Row(Modifier.fillMaxWidth(0.94f), verticalAlignment = Alignment.CenterVertically) {
                name(Modifier.weight(1f).then(large))
                Text(row.label(row.value), color = FAINT, fontSize = (sizes.words * 0.66f).sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
            Ruler(row, rtl, Modifier.fillMaxWidth(0.94f).semantics {
                contentDescription = row.title
                stateDescription = row.label(row.value)
            }) {
                menu.choose(index, act = false)
                row.act(it)
            }
        }
        is RoomRow.Do -> Box(
            base.focusProperties { canFocus = false }.clickable(null, null, enabled = row.enabled, role = Role.Button) {
                menu.choose(index, act = false)
                row.act()
            },
            contentAlignment = Alignment.CenterStart,
        ) { name(Modifier.graphicsLayer { alpha = if (row.enabled) 1f else 0.4f }) }
    }
}

/** Uma bola: branca, a escolhida. */
@Composable
private fun Mark(mark: RoomMark, on: Boolean, sizes: RoomSizes, onClick: () -> Unit) {
    // (As letras de um estilo têm a cor dele, que em cima do branco não se via: aí a escolhida tem um anel.)
    val full = on && mark.style == null
    val ink = if (full) MORPH_INK else Color.White
    val source = remember { MutableInteractionSource() }
    // (O lugar para o dedo é a altura toda da linha, e chega ao da bola do lado.)
    Box(
        Modifier.size(sizes.mark + 8.dp, maxOf(sizes.mark, sizes.row)).focusProperties { canFocus = false }.clickable(source, null, role = Role.RadioButton, onClick = onClick).semantics {
            contentDescription = mark.label
            selected = on
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(sizes.mark).clip(CircleShape).background(if (full) Color.White else Color.White.copy(alpha = 0.13f))
                .then(if (on && !full) Modifier.border(2.5.dp, Color.White, CircleShape) else Modifier).indication(source, LocalIndication.current),
        )
        when {
            mark.size != null -> Letter((sizes.mark.value * 0.42f * SubtitleLook.scale(mark.size).coerceIn(0.75f, 1.5f)), ink)
            mark.style != null -> {
                // O aspeto verdadeiro: a cor das letras, e a caixa preta ou a sombra delas.
                val boxed = SubtitleLook.boxed(mark.style)
                val color = Color(SubtitleLook.textColor(mark.style).toInt())
                Box(if (boxed) Modifier.clip(RoundedCornerShape(3.dp)).background(Color.Black).padding(horizontal = 5.dp, vertical = 1.dp) else Modifier) {
                    Letter(sizes.mark.value * 0.36f, color, if (boxed) null else Shadow(Color.Black, Offset(1.5f, 1.5f), 4f))
                }
            }
            else -> Canvas(Modifier.size(sizes.mark * 0.5f, sizes.mark * 0.36f)) {
                // Um ecrã pequeno, com a legenda em baixo ou mais acima.
                val line = 2.dp.toPx()
                drawRoundRect(ink, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(3.dp.toPx()), style = Stroke(line))
                val y = size.height * if (mark.position == Prefs.SubtitlePosition.RAISED) 0.42f else 0.74f
                drawRoundRect(ink, Offset(size.width * 0.24f, y - line / 2), Size(size.width * 0.52f, line), CornerRadius(line))
            }
        }
    }
}

@Composable
private fun Letter(size: Float, color: Color, shadow: Shadow? = null) = Text(
    "A", color = color, fontSize = with(LocalDensity.current) { size.dp.toSp() }, lineHeight = 1.em, fontWeight = FontWeight.Bold, style = LocalTextStyle.current.merge(TextStyle(shadow = shadow)),
)

/** A régua: do meio para o lado do valor, com a bola branca nele. */
@Composable
private fun Ruler(row: RoomRow.Scale, rtl: Boolean, modifier: Modifier, onValue: (Int) -> Unit) {
    val act by rememberUpdatedState(onValue)
    val steps = row.to - row.from
    Canvas(
        modifier.height(34.dp).pointerInput(row.key, rtl) {
            fun at(x: Float): Int {
                val knob = KNOB.toPx()
                val part = ((x - knob / 2) / (size.width - knob)).coerceIn(0f, 1f)
                return row.from + ((if (rtl) 1 - part else part) * steps).roundToInt()
            }
            awaitPointerEventScope {
                var last: Int? = null
                while (true) {
                    val change = awaitPointerEvent().changes.first()
                    if (!change.pressed) {
                        last = null
                        continue
                    }
                    change.consume()
                    val value = at(change.position.x)
                    if (value != last) act(value)
                    last = value
                }
            }
        },
    ) {
        val knob = KNOB.toPx()
        val thick = 5.dp.toPx()
        fun x(value: Int): Float = (knob / 2 + (size.width - knob) * (value - row.from) / steps).let { if (rtl) size.width - it else it }
        val y = size.height / 2
        drawRoundRect(Color.White.copy(alpha = 0.24f), Offset(0f, y - thick / 2), Size(size.width, thick), CornerRadius(thick / 2))
        val zero = x(0.coerceIn(row.from, row.to))
        val here = x(row.value)
        drawRoundRect(Color.White, Offset(minOf(zero, here), y - thick / 2), Size(kotlin.math.abs(here - zero), thick), CornerRadius(thick / 2))
        drawCircle(Color.White, knob / 2, Offset(here, y))
    }
}

/** O que chega com a linha [row], sem mudar de tamanho com ela. */
@Composable
private fun Modifier.arrives(menu: RoomMenu, row: Int): Modifier = graphicsLayer { alpha = menu.room.rowSeen(row, menu.clock.now) }

@Composable
private fun Held(menu: RoomMenu) {
    val desktop = LocalDesktop.current
    BackHandler { menu.close() }
    CoversWindow()
    DisposableEffect(menu) {
        if (desktop != null) desktop.menus++
        onDispose { if (desktop != null) desktop.menus-- }
    }
    if (!LocalRootKeys.current) LaunchedEffect(menu) { runCatching { menu.keys.requestFocus() } }
}

private val FAINT = Color.White.copy(alpha = 0.6f)
private val BLUE = Color(0xFF5FB4FA)
private val KNOB = 17.dp

/** As letras de uma linha num ecrã com 1280 de largura, e a altura dela, em letras. */
private const val WORDS = 29f
private const val ROW = 1.87f
