package cc.slokker.itv.ui.morph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.playback.HudButton
import cc.slokker.itv.playback.IslandKind
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.island.IslandColors
import cc.slokker.itv.ui.island.IslandEnd
import cc.slokker.itv.ui.island.IslandFit
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.island.IslandLayer
import cc.slokker.itv.ui.island.IslandPanel
import cc.slokker.itv.ui.island.IslandPart
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Uma vez, pouco depois de a app abrir: um popup de cada espécie, a fingir, ensaia o movimento todo por baixo do fundo (ver [Backstage]). A placa
 * gráfica fica a saber desenhá-los, e o primeiro que se abre é como os outros. [bar]: os botões do leitor, a fingir, que mudam com eles.
 */
@Composable
internal fun Rehearsal(bar: @Composable (BarHome, seen: () -> Float) -> Unit) {
    var step by remember { mutableIntStateOf(if (done) LAST else -1) }
    if (step == LAST) return
    if (step < 0) return LaunchedEffect(Unit) {
        delay(START_MS)
        step = 0
    }
    val rows = remember { listOf("Aa", "Bb 0", "Cc 1").mapIndexed { i, it -> MorphItem(it, it, ItvIcons.Star, value = it.takeIf { i > 0 }, on = i == 0) } }
    val home = remember(step) { BarHome() }
    val popup: Popup = when (step) {
        0 -> {
            val host = remember { MorphHost() }
            val menu = remember { GrowMenu(MorphAnchor(), face = {}) { MorphPage("Aa", ItvIcons.More, rows) }.also(host::keep).also(host::pretend) }
            CompositionLocalProvider(LocalMorph provides host) { Box(Modifier.waits(menu).width(BAR)) { bar(home) { 1f } } }
            MorphLayer(host)
            menu
        }
        1 -> {
            val menu = remember { BarMenu(home, HudButton.AUDIO) { MorphPage("Aa", ItvIcons.Audio, rows) }.also(home::keep).also(home::pretend) }
            Box(Modifier.waits(menu).width(BAR)) { bar(home) { 1f } }
            menu
        }
        2 -> {
            val room = remember { RoomHome() }
            val marks = listOf(RoomMark("Aa", size = ""), RoomMark("Bb", position = ""))
            val menu = remember {
                RoomMenu {
                    RoomPage("Aa", ItvIcons.Subtitles, rows.map { RoomRow.Pick(it.key, it.title, it.on) {} } + RoomRow.Marks("marks", "Aa", marks, 0, apart = true) {} + RoomRow.Scale("scale", "Aa", -5, 5, 2, { "$it" }) {})
                }.also(room::keep).also(room::pretend)
            }
            Box(Modifier.size(BAR, 540.dp)) { RoomLayer(room) }
            Column(Modifier.waits(menu).width(BAR)) {
                Picture(menu)
                bar(home, room::hud)
            }
            menu
        }
        3 -> {
            val turn = remember { Turn() }
            Bits(turn)
            turn
        }
        else -> {
            // (Esta anda à hora verdadeira, e demora mais do que um menu a abrir.)
            val turn = remember { Turn(List(96) { it / 60.0 }) }
            Notices(turn)
            turn
        }
    }
    if (popup.ready) LaunchedEffect(popup) {
        step++
        done = step == LAST
    }
}

/** Como a vista do vídeo a encolher: um buraco na janela, com os cantos redondos e as legendas por cima dele. */
@Composable
private fun Picture(menu: RoomMenu) {
    val picture = remember { ImageBitmap(8, 8) }
    Column(
        Modifier.size(320.dp, 180.dp).graphicsLayer {
            val part = menu.room.part(menu.clock.now)
            clip = true
            scaleX = 1 - 0.3f * part
            scaleY = scaleX
            shape = RoundWindow(0f, 0f, size.width, size.height, 30f * part)
        }.drawBehind {
            drawRect(Color.Transparent, blendMode = BlendMode.Clear)
            drawRoundRect(Color.Black, Offset(4f, 4f), Size(size.width / 2, 40f), CornerRadius(4f))
            drawImage(picture, dstOffset = IntOffset(4, 60), dstSize = IntSize(80, 40), filterQuality = FilterQuality.High)
        },
    ) {
        Text("Aa 0", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        Text("Aa 0", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium, style = TextStyle(shadow = Shadow(Color.Black, Offset(1.5f, 1.5f), 4f)))
    }
}

/** O que não é um popup, mas se ensaia como eles: só conta o tempo. */
private class Turn(override val whole: List<Double> = WHOLE) : Popup() {
    var from = 0.0
        private set

    override fun begin(again: Boolean) {}
    override fun rests() {}
    override fun rehearses(now: Double) {
        from = now
    }
}

/**
 * A ilha: abre-se numa linha, cresce para o que lá se pode pôr (aqui um de cada, todos ao mesmo tempo), e recolhe-se. Para em cada uma: parados,
 * os cantos dela desenham-se de outra maneira.
 */
@Composable
private fun Notices(turn: Turn) {
    val scope = rememberCoroutineScope()
    val channel = remember { Channel(0, "aa", 0, "Aa 0", null, "") }
    val islands = remember {
        val buttons = listOf(PopupButton("Aa") {}, PopupButton("Bb") {})
        val way = RouteShow()
        val pin = PinAsk(IslandHost(scope), "Aa 0", null, { false }, { "" })
        listOf(
            IslandPanel("card", middle = true, round = 31.5.dp) {
                MiddleCard("Aa 0", remember { PopupChoice() }, buttons, lead = { Spinning(IslandColors.Amber, it, 0.06f) }) {
                    CardText("Aa 0", first = true)
                    CardMark(ItvIcons.Warning, FAILED, 40.dp)
                    Canvas(Modifier.size(40.dp)) { arc(IslandColors.Amber, 250f, 0.06f) }
                }
            },
            routePanel(way, channel),
            IslandPanel("sources", round = 31.5.dp) { SampleSources() },
            IslandPanel("pin", round = 37.5.dp) { PinBody(pin, it) },
        ).map { it to IslandHost(scope) }.also { way.show(List(3) { k -> RouteStop("Aa $k", "") }, listOf(SourceMark.FAILED, SourceMark.TRYING, SourceMark.WAITING)) }
    }
    val picture = remember { ImageBitmap(8, 8) }
    Box(Modifier.waits(turn).size(BAR, 540.dp)) {
        SoftPicture { Image(picture, null, it, contentScale = ContentScale.Crop) }
        islands.forEach { (_, island) -> IslandLayer(island, logos = true, fit = IslandFit(touch = true)) }
    }
    LaunchedEffect(islands, turn.ghost) {
        if (!turn.ghost) return@LaunchedEffect
        val line = IslandPart("aa", "Aa 0", "Bb 1", icon = ItvIcons.Star, end = IslandEnd.Turning(IslandColors.Blue))
        islands.forEach { (_, island) -> island.put(line, IslandKind.QUESTION) }
        delay(1_100)
        islands.forEach { (_, island) -> island.update(line.copy(channel = channel, end = IslandEnd.Mark(ItvIcons.Check, IslandColors.Green))) }
        delay(300)
        islands.forEach { (panel, island) -> island.put(line.copy(panel = panel, end = null), IslandKind.QUESTION) }
        delay(1_700)
        islands.forEach { (_, island) -> island.finish("aa") }
    }
    Prepares(turn, "island") { 0 }
}

/** O que muda com o sítio de cada coisa, e que nos ensaios de cima só calhava às vezes: os cantos por cima dela, e os desfoques cortados. */
@Composable
private fun Bits(popup: Turn) {
    val most = with(LocalDensity.current) { 5.dp.toPx() } * BLUR_RADIUS * 1.25f
    val steps = remember(most) { BLUR_STEPS.filter { it <= most } }
    // Um desfoque de cada vez, em vários tamanhos: inteiros, e cortados de cada lado.
    val soft: @Composable (DpSize) -> Unit = { size ->
        Box(Modifier.size(size).graphicsLayer {
            val turn = ((popup.clock.now - popup.from) * 60).roundToInt()
            alpha = 0.6f
            soften(steps[turn % steps.size])
            translationX = turn * 0.31f
            translationY = turn * 0.17f
        }.background(Color.White.copy(alpha = 0.2f), CircleShape)) {
            Icon(ItvIcons.Star, null, Modifier.size(21.dp), tint = Color.White)
            Text("Aa 0", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
    val sides = listOf(Alignment.CenterStart, Alignment.CenterEnd, Alignment.TopCenter, Alignment.BottomCenter)
    // Em píxeis certos, e a meio deles: também se desenham de maneiras diferentes.
    val (side, off) = with(LocalDensity.current) { 32.toDp() to 6.toDp() }
    val round = RoundedCornerShape(10.dp)
    val cuts = listOf(Modifier.clip(round), Modifier.clip(round).offset(off, off / 2).clip(round), Modifier.clip(UNEVEN))
    Column(Modifier.waits(popup)) {
        for (size in listOf(DpSize(24.dp, 24.dp), DpSize(272.dp, 44.dp), DpSize(150.dp, 100.dp))) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            soft(size)
            for (part in sides) {
                val across = part == Alignment.CenterStart || part == Alignment.CenterEnd
                Box(Modifier.size(size.width * if (across) 0.6f else 1f, size.height * if (across) 1f else 0.6f).clipToBounds().wrapContentSize(part, unbounded = true)) { soft(size) }
            }
        }
        // Cortados por um canto, por dois, e por um que não é bem redondo: um fundo, um degradê, um símbolo, letras e uma camada meio apagada.
        for (at in listOf(0.dp, off, off * 1.07f)) for (cut in cuts) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val cell: @Composable (@Composable (Modifier) -> Unit) -> Unit = { what -> Box(Modifier.size(side).then(cut)) { what(Modifier.offset(at, at).size(side)) } }
            cell { Spacer(it.background(Color.White.copy(alpha = 0.2f))) }
            cell { Spacer(it.background(Brush.horizontalGradient(listOf(Color.White, Color.Gray)))) }

            cell { Icon(ItvIcons.Star, null, it, tint = Color.White) }
            cell { Text("MM", it, color = Color.White, fontSize = 26.sp, softWrap = false) }
            cell { Spacer(it.graphicsLayer { alpha = 0.5f }.background(Color.White)) }
            cell { Spacer(it.drawBehind { drawRect(Color.Transparent, blendMode = BlendMode.Clear) }) }
            cell { Spacer(it.drawBehind { drawRoundRect(Color.Transparent, cornerRadius = CornerRadius(8f), blendMode = BlendMode.Clear) }) }
        }
    }
    Prepares(popup, "bits") { 0 }
}

/** Uns cantos um nada mais altos do que largos: é como ficam os outros quando as contas não batem certo. */
private val UNEVEN = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, CornerRadius(9f, 9.4f)))
}


private var done = false
private val BAR = 960.dp

/** Quanto se espera pela app: o que ela tem para mostrar ao abrir passa à frente. */
private const val START_MS = 2_500L
private const val LAST = 5
