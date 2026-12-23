package cc.slokker.itv.desktop.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import cc.slokker.itv.desktop.ui.CAPTION_HEIGHT
import cc.slokker.itv.desktop.ui.LocalWindowChrome
import cc.slokker.itv.desktop.ui.WindowButtons
import cc.slokker.itv.desktop.ui.WindowChrome
import kotlinx.coroutines.delay
import java.awt.Desktop
import java.net.URI

/** Só o ecrã de entrar na conta, para ligar este PC antes de a app estar feita. */
fun main() {
    System.setProperty("compose.interop.blending", "true")
    val session = AccountSession()
    application {
        val state = rememberWindowState(position = WindowPosition(Alignment.Center), size = DpSize(900.dp, 560.dp))
        Window(onCloseRequest = ::exitApplication, state = state, title = "GoatTV") {
            val chrome = remember { WindowChrome(window.windowHandle) }
            DisposableEffect(Unit) { onDispose { chrome.close() } }
            chrome.caption = with(LocalDensity.current) { CAPTION_HEIGHT.roundToPx() }
            val signIn = remember { SignIn() }
            var done by remember { mutableStateOf(session.load() != null) }
            LaunchedEffect(Unit) {
                if (!done) {
                    session.save(signIn.run())
                    done = true
                }
                println("SIGN-IN done")
                System.out.flush()
                delay(4_000)
                exitApplication()
            }
            CompositionLocalProvider(LocalWindowChrome provides chrome) {
                Box(Modifier.fillMaxSize().background(Color(0xFF05070D))) {
                    if (done) Text("✓  This PC is connected", 24, FontWeight.Bold, Modifier.align(Alignment.Center)) else SignInScreen(signIn, Modifier.align(Alignment.Center))
                    WindowButtons(state.placement == WindowPlacement.Maximized, { state.isMinimized = true }, ::exitApplication, Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}

@Composable
private fun Text(text: String, size: Int, weight: FontWeight, modifier: Modifier = Modifier, color: Color = Color.White) =
    BasicText(text, modifier, TextStyle(color, size.sp, weight))

@Composable
private fun SignInScreen(s: SignIn, modifier: Modifier) {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val logo = remember { SignIn::class.java.getResourceAsStream("/logo.webp")?.use(::loadImageBitmap) }
    val accent = Brush.linearGradient(listOf(Color(0xFF46B3F8), Color(0xFF7A93F8)))
    val dim = Color(0xFFA7ADBB)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        logo?.let { Image(it, "GoatTV", Modifier.height(64.dp)) }
        Spacer(Modifier.height(22.dp))
        Text("Connect your GOAT account", 26, FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Your playlists, favourites and settings, on every device.", 15, FontWeight.Normal, color = dim)
        Spacer(Modifier.height(30.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(196.dp).clip(RoundedCornerShape(16.dp)).background(Color.White), Alignment.Center) { s.qr?.let { Image(it, "QR", Modifier.size(176.dp)) } }
            Column {
                Text("Go to", 14, FontWeight.Normal, color = dim)
                Text(s.address.ifEmpty { "…" }, 20, FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                Text("and enter the code", 14, FontWeight.Normal, color = dim)
                BasicText(s.code ?: "· · ·", style = TextStyle(accent, fontSize = 46.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp))
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(accent)
                        .clickable(enabled = s.approveUrl.isNotEmpty()) { runCatching { Desktop.getDesktop().browse(URI(s.approveUrl)) } }.padding(18.dp, 11.dp),
                ) { Text("Open in the browser", 15, FontWeight.SemiBold) }
                Spacer(Modifier.height(12.dp).width(1.dp))
                val left = ((s.expiresAt - now) / 1000).coerceAtLeast(0)
                Text(s.error ?: if (s.code == null) "Requesting a code…" else "Expires in %d:%02d. A new one will appear on its own.".format(left / 60, left % 60), 13, FontWeight.Normal, color = dim)
            }
        }
    }
}
