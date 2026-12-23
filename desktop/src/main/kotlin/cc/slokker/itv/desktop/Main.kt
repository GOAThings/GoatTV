package cc.slokker.itv.desktop

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import cc.slokker.itv.desktop.player.GoatChannel
import cc.slokker.itv.desktop.player.GoatStage
import cc.slokker.itv.desktop.player.StageTile
import cc.slokker.itv.desktop.ui.CAPTION_HEIGHT
import cc.slokker.itv.desktop.ui.LocalWindowChrome
import cc.slokker.itv.desktop.ui.WindowButtons
import cc.slokker.itv.desktop.ui.WindowChrome
import kotlinx.coroutines.delay
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import javax.imageio.ImageIO

/**
 * O teste do vídeo no Windows (ainda não é a app): um a quatro canais, com um bocado de menu por cima.
 *
 *   MainKt [--silent] [--quiet] [--seconds N] [--picture ficheiro.png] [--move] endereço…
 *
 * --silent: sem som nenhum; --quiet: a janela não fica com o teclado; --move: um dos quadrados anda pelo ecrã.
 */
fun main(args: Array<String>) {
    // Os menus desenham-se transparentes por cima do palco dos vídeos (ver GoatStage).
    System.setProperty("compose.interop.blending", "true")
    val urls = args.filter { !it.startsWith("--") && it.contains("://") }
    fun value(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    val seconds = value("--seconds")?.toLong()
    val picture = value("--picture")
    val silent = "--silent" in args
    val quiet = "--quiet" in args
    val move = "--move" in args
    application {
        val state = rememberWindowState(position = WindowPosition(Alignment.Center), size = DpSize(1280.dp, 760.dp))
        Window(onCloseRequest = ::exitApplication, state = state, title = "GoatTV", focusable = !quiet) {
            var stage by remember { mutableStateOf<GoatStage?>(null) }
            val channels = remember { mutableStateListOf<GoatChannel>() }
            var ready by remember { mutableStateOf(0) }
            val places = remember { HashMap<Int, Rect>() }
            fun place() = stage?.layout(channels.mapIndexedNotNull { i, c -> places[i]?.let { StageTile(c, it.left, it.top, it.width, it.height) } })
            DisposableEffect(Unit) {
                val s = GoatStage.open(window.windowHandle, silent)
                stage = s
                if (s != null) urls.forEachIndexed { i, url ->
                    val c = GoatChannel(s, "Channel ${i + 1}") { openHttp(url) }
                    c.volume(if (i == 0) 1f else 0f)
                    c.listener = object : GoatChannel.Listener {
                        override fun onReady() { ready++ }
                        override fun onError(why: String) = println("${c.name}: $why")
                        override fun onEnded() = println("${c.name}: ended")
                    }
                    channels += c
                    c.start()
                }
                onDispose {
                    channels.forEach { it.stop() }
                    s?.close()
                }
            }
            LaunchedEffect(ready, channels.size) { place() }
            LaunchedEffect(stage) {
                val s = stage ?: return@LaunchedEffect
                val began = System.currentTimeMillis()
                while (true) {
                    delay(5_000)
                    report(s, channels)
                    if (seconds != null && System.currentTimeMillis() - began >= seconds * 1000) break
                }
                if (picture != null) s.picture()?.let { ImageIO.write(it, "png", File(picture)) }
                exitApplication()
            }
            val chrome = remember { WindowChrome(window.windowHandle) }
            DisposableEffect(Unit) { onDispose { chrome.close() } }
            chrome.caption = with(LocalDensity.current) { CAPTION_HEIGHT.roundToPx() }
            CompositionLocalProvider(LocalWindowChrome provides chrome) {
                Box(Modifier.fillMaxSize()) {
                    TestScreen(channels, move) { i, at ->
                        places[i] = at
                        place()
                    }
                    WindowButtons(
                        maximized = state.placement == WindowPlacement.Maximized, onMinimize = { state.isMinimized = true }, onClose = ::exitApplication,
                        modifier = Modifier.align(Alignment.TopEnd),
                    )
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun TestScreen(channels: List<GoatChannel>, move: Boolean, onPlace: (Int, Rect) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF05070D))) {
        val many = channels.size > 1
        val w = if (many) (maxWidth - 24.dp) / 2 else maxWidth
        val top = if (many) CAPTION_HEIGHT else 0.dp
        val h = if (many) (maxHeight - top - 16.dp) / 2 else maxHeight
        val slide = if (move) {
            rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(2500, easing = LinearEasing), RepeatMode.Reverse)).value
        } else {
            0f
        }
        channels.forEachIndexed { i, c ->
            val last = move && i == channels.lastIndex
            Box(
                Modifier
                    .offset(if (many) (8.dp + w) * (i % 2) + 8.dp else 0.dp, if (many) (8.dp + h) * (i / 2) + top else 0.dp)
                    .offset(if (last) (maxWidth - w) * (slide - 0.5f) else 0.dp, 0.dp)
                    .size(w, h)
                    .onGloballyPositioned { onPlace(i, Rect(it.positionInWindow(), it.size.toSize())) }
                    // O buraco por onde se vê o palco, com os cantos redondos dos menus.
                    .drawBehind { drawRoundRect(Color.Transparent, cornerRadius = CornerRadius(if (many) 14.dp.toPx() else 0f), blendMode = BlendMode.Clear) },
            ) {
                BasicText(
                    c.name, Modifier.align(Alignment.BottomStart).padding(12.dp).clip(RoundedCornerShape(20.dp)).background(Color(0x99000000)).padding(12.dp, 6.dp),
                    style = TextStyle(Color.White, 13.sp, FontWeight.SemiBold),
                )
            }
        }
        // Um menu a sério por cima: sombra a desaparecer, texto e botões meio transparentes.
        if (!many) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(220.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))) {
            Column(Modifier.align(Alignment.BottomStart).padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BasicText("GoatTV on Windows", style = TextStyle(Color.White, 28.sp, FontWeight.Bold))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("Favourite", "Record", "Audio", "Subtitles", "Add channel").forEach {
                        BasicText(it, Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x40FFFFFF)).padding(16.dp, 9.dp), style = TextStyle(Color.White, 14.sp, FontWeight.Medium))
                    }
                }
            }
        }
    }
}

private fun report(stage: GoatStage, channels: List<GoatChannel>) {
    val s = stage.numbers
    println("screen ${s.width}x${s.height} %.3f Hz, ${s.presents} drawn, gaps ${s.gaps.joinToString("/")}, draw %.2f ms (worst %.2f)".format(s.refreshHz, s.drawMs, s.worstDrawMs))
    for (c in channels) {
        val n = c.numbers ?: continue
        println(
            "  ${c.name}: ${n.width}x${n.height} ${if (n.hardware) "card" else "cpu"}${if (n.interlaced) " interlaced" else ""}${if (n.deinterlaced) " (fields)" else ""}, shown ${n.shown}, late ${n.late}, missing ${n.missing}, " +
                "errors ${n.errors}, buffer ${n.bufferedMs} ms, audio ${n.audioRate}/${n.audioChannels}, picture-sound ${(n.shownUs - n.positionUs) / 1000} ms",
        )
    }
    System.out.flush()
}

private val http: HttpClient by lazy { HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).build() }

private fun openHttp(url: String): java.io.InputStream {
    val answer = http.send(HttpRequest.newBuilder(URI(url)).header("User-Agent", "GoatTV").build(), HttpResponse.BodyHandlers.ofInputStream())
    if (answer.statusCode() !in 200..299) {
        answer.body().close()
        throw java.io.IOException("HTTP ${answer.statusCode()}")
    }
    return answer.body()
}
