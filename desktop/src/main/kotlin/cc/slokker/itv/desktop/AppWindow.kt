package cc.slokker.itv.desktop

import android.content.res.Configuration
import android.view.View
import androidx.activity.compose.BackHandlers
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.slokker.itv.ItvApp
import cc.slokker.itv.MainActivity
import cc.slokker.itv.data.PlaylistForm
import cc.slokker.itv.data.PlaylistType
import cc.slokker.itv.desktop.player.VideoSpot
import cc.slokker.itv.desktop.ui.CAPTION_HEIGHT
import cc.slokker.itv.desktop.ui.LocalWindowChrome
import cc.slokker.itv.desktop.ui.WindowButtons
import cc.slokker.itv.desktop.ui.WindowChrome
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.KeyRepeats
import cc.slokker.itv.ui.theme.ItvTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.awt.Dimension
import java.awt.KeyboardFocusManager

/** A janela da app: sem a barra de título do Windows, com o palco dos vídeos por baixo dos menus. */
@Composable
fun AppWindow(app: ItvApp, options: TestOptions, onExit: () -> Unit) {
    val size = options.size?.let { (w, h) -> DpSize(w.dp, h.dp) } ?: DpSize(1360.dp, 820.dp)
    val state = rememberWindowState(position = WindowPosition(Alignment.Center), size = size)
    var vm by remember { mutableStateOf<AppViewModel?>(null) }
    var activity by remember { mutableStateOf<MainActivity?>(null) }
    val life = remember { AppLife() }
    val close = {
        life.end()
        onExit()
    }
    Window(
        onCloseRequest = close, state = state, title = "GoatTV", focusable = !options.quiet,
        onPreviewKeyEvent = { event -> vm?.let { onKey(event, it, activity) } ?: false },
        onKeyEvent = { event -> event.type == KeyEventType.KeyDown && event.key.nativeKeyCode == java.awt.event.KeyEvent.VK_ESCAPE && BackHandlers.back() },
    ) {
        val chrome = remember { WindowChrome(window.windowHandle) }
        // O palco dos vídeos abre-se antes de qualquer canal e fecha-se depois de todos.
        val stage = remember { VideoSpot.open(window.windowHandle, options.silent) }
        DisposableEffect(Unit) {
            window.minimumSize = Dimension(760, 480)
            life.start()
            val remote = options.remote?.let { port -> TestRemote(window, port) { asked(it, app, vm) } }
            onDispose {
                remote?.close()
                VideoSpot.close()
                chrome.close()
            }
        }
        chrome.caption = with(LocalDensity.current) { CAPTION_HEIGHT.roundToPx() }
        val main = remember {
            MainActivity(app, Configuration(), object : MainActivity.Host {
                override var fullscreen = false
                    set(value) {
                        if (field == value) return
                        field = value
                        chrome.fullscreen(value)
                    }

                override fun pip(on: Boolean) {}

                override fun close() = close()

                // Um campo de texto com o teclado tem por onde se escreva (é por aí que entram os acentos e o chinês).
                override val typing: Boolean get() = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner?.inputMethodRequests != null
            }).also { activity = it }
        }
        BoxWithConstraints(Modifier.fillMaxSize().noteTouches { vm?.noteInput() == true }) {
            val configuration = remember(maxWidth, maxHeight) {
                Configuration(app.resources.configuration).apply {
                    screenWidthDp = maxWidth.value.toInt()
                    screenHeightDp = maxHeight.value.toInt()
                    // Para os ecrãs partilhados, um computador é um tablet, sempre deitado.
                    smallestScreenWidthDp = 800
                }
            }
            CompositionLocalProvider(
                LocalContext provides main, LocalView provides remember { View(main) }, LocalConfiguration provides configuration, LocalLifecycleOwner provides life,
                LocalWindowChrome provides chrome,
            ) {
                val model = viewModel { AppViewModel(app) }
                vm = model
                ItvTheme { AppScreens(model, stage) }
                TestStart(model, options, close)
            }
            WindowButtons(
                maximized = state.placement == WindowPlacement.Maximized, onMinimize = { state.isMinimized = true }, onClose = close, modifier = Modifier.align(Alignment.TopEnd),
            )
        }
    }
}

/** A app conta como aberta do princípio ao fim, também minimizada: num computador o canal continua a ouvir-se. */
private class AppLife : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry

    fun start() {
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun end() {
        if (registry.currentState.isAtLeast(Lifecycle.State.CREATED)) registry.currentState = Lifecycle.State.DESTROYED
    }
}

/** Cada tecla conta como alguém a ver; as do canal em grande (espaço, F, Ctrl+↑…) tratam-se antes de o ecrã as ver. */
private fun onKey(event: KeyEvent, vm: AppViewModel, activity: MainActivity?): Boolean {
    val down = event.type == KeyEventType.KeyDown
    val code = event.key.nativeKeyCode
    KeyRepeats.count = if (down && code == lastKey) KeyRepeats.count + 1 else 0
    lastKey = if (down) code else 0
    if (down && vm.noteInput()) return true
    val action = if (down) android.view.KeyEvent.ACTION_DOWN else android.view.KeyEvent.ACTION_UP
    return activity?.onKeyboard?.invoke(android.view.KeyEvent(action, code, KeyRepeats.count, event.isCtrlPressed, event.isShiftPressed, event.isAltPressed)) == true
}

private var lastKey = 0

/** Os cliques também contam ([seen] diz se o clique foi só para fechar o aviso), e o botão de trás do rato volta um passo. */
private fun Modifier.noteTouches(seen: () -> Boolean): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type != PointerEventType.Press) continue
            if (seen()) event.changes.forEach { it.consume() }
            if (event.buttons.isBackPressed) BackHandlers.back()
        }
    }
}

/** Os pedidos dos testes: a lista de demonstração, e fechar ao fim de um tempo. */
@Composable
private fun TestStart(vm: AppViewModel, options: TestOptions, onClose: () -> Unit) {
    LaunchedEffect(Unit) {
        options.demo?.let { vm.savePlaylist(null, PlaylistForm(type = PlaylistType.M3U, name = "Demo", url = it)) }
        options.seconds?.let {
            delay(it * 1_000)
            onClose()
        }
    }
}

/** O que os testes perguntam (ver TestRemote). */
private fun asked(what: String, app: ItvApp, vm: AppViewModel?): String? {
    if (what != "connections") return null
    val playlist = vm?.content?.value?.playlist ?: return "no playlist"
    val used = runBlocking { app.container.xtream.connections(playlist) } ?: return "unknown"
    return "${used.first} of ${used.second}"
}
