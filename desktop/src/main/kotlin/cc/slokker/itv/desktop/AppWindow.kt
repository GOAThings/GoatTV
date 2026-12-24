package cc.slokker.itv.desktop

import android.content.res.Configuration
import android.view.View
import androidx.activity.compose.BackHandlers
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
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
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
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
import cc.slokker.itv.data.AppRelease
import cc.slokker.itv.data.PlaylistForm
import cc.slokker.itv.data.PlaylistType
import cc.slokker.itv.data.Prefs.AppColors
import cc.slokker.itv.desktop.player.MediaPanel
import cc.slokker.itv.desktop.player.VideoSpot
import cc.slokker.itv.desktop.ui.AppVolume
import cc.slokker.itv.desktop.ui.CAPTION_HEIGHT
import cc.slokker.itv.desktop.ui.DesktopParts
import cc.slokker.itv.desktop.ui.HoverIndication
import cc.slokker.itv.desktop.ui.KeyboardUse
import cc.slokker.itv.desktop.ui.LocalWindowChrome
import cc.slokker.itv.desktop.ui.Opened
import cc.slokker.itv.desktop.ui.TOP_BAR
import cc.slokker.itv.desktop.ui.WindowButtons
import cc.slokker.itv.desktop.ui.WindowChrome
import cc.slokker.itv.desktop.ui.WindowMode
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.Screen
import cc.slokker.itv.ui.common.KeyRepeats
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.tablet.WindowTop
import cc.slokker.itv.ui.theme.ItvTheme
import cc.slokker.itv.ui.theme.Looks
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent as Keys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skiko.SystemTheme
import org.jetbrains.skiko.currentSystemTheme

/** A janela da app: sem a barra de título do Windows, com o palco dos vídeos por baixo dos menus. */
@Composable
fun AppWindow(app: ItvApp, options: TestOptions, minimized: Boolean, onExit: () -> Unit) {
    val memory = remember {
        Looks.asked = options.colors
        WindowMemory(app)
    }
    val asked = options.size?.let { (w, h) -> DpSize(w.dp, h.dp) }
    val state = rememberWindowState(
        isMinimized = minimized,
        placement = if (asked == null && memory.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
        position = options.at?.let { (x, y) -> WindowPosition(x.dp, y.dp) } ?: if (asked == null) memory.position else WindowPosition(Alignment.Center), size = asked ?: memory.size,
    )
    var mode by remember { mutableStateOf(WindowMode.Normal) }
    var vm by remember { mutableStateOf<AppViewModel?>(null) }
    var activity by remember { mutableStateOf<MainActivity?>(null) }
    val life = remember { AppLife() }
    var parts by remember { mutableStateOf<DesktopParts?>(null) }
    val leave = {
        if (asked == null && mode == WindowMode.Normal) memory.keep(state)
        life.end()
        onExit()
    }
    // Uma gravação a decorrer parava com a app: pergunta-se primeiro.
    val close = {
        val asks = parts?.takeIf { vm?.screen?.value == Screen.Player && vm?.activeRecordings?.value?.isNotEmpty() == true }
        if (asks == null) {
            leave()
        } else {
            state.isMinimized = false
            asks.closing = leave
        }
    }
    // A janela abre-se da próxima vez onde ficou (o ecrã inteiro e a janela pequena não contam).
    LaunchedEffect(state) {
        if (asked != null) return@LaunchedEffect
        snapshotFlow { Triple(state.placement, state.position, state.size) }.drop(1).collectLatest {
            delay(600)
            if (mode == WindowMode.Normal && !state.isMinimized) memory.keep(state)
        }
    }
    Window(
        onCloseRequest = close, state = state, title = "GoatTV", focusable = !options.quiet,
        onPreviewKeyEvent = { event -> vm?.let { onKey(event, it, activity, parts, mode) } ?: false },
        onKeyEvent = { event -> parts?.focus?.let { walk(event, it) } ?: false },
    ) {
        BackHandlers.Listen()
        val chrome = remember { WindowChrome(window.windowHandle) }
        // O palco dos vídeos abre-se antes de qualquer canal e fecha-se depois de todos.
        val stage = remember { VideoSpot.open(window.windowHandle, options.silent) }
        DisposableEffect(Unit) {
            window.iconImages = appIcons()
            AppVolume.load(app)
            MediaPanel.open(window.windowHandle)
            life.start()
            val remote = options.remote?.let { port -> TestRemote(window, port) { asked(it, app, vm) } }
            onDispose {
                remote?.close()
                MediaPanel.close()
                VideoSpot.close()
                chrome.close()
            }
        }
        val main = remember {
            MainActivity(app, Configuration(), object : MainActivity.Host {
                // Na janela pequena os ecrãs também pedem o ecrã inteiro (no Android é assim): conta o que era antes dela.
                private var full = false
                override var fullscreen: Boolean
                    get() = mode != WindowMode.Normal
                    set(value) {
                        if (mode == WindowMode.Small) return
                        full = value
                        change(if (value) WindowMode.Full else WindowMode.Normal)
                    }

                override fun pip(on: Boolean) = change(if (on) WindowMode.Small else if (full) WindowMode.Full else WindowMode.Normal)

                private fun change(next: WindowMode) {
                    if (next == mode) return
                    val small = memory.small
                    val leaving = mode == WindowMode.Small
                    mode = next
                    chrome.mode(next, small)
                    if (leaving) memory.small = small
                }

                override fun close() = close()

                // Um campo de texto com o teclado tem por onde se escreva (é por aí que entram os acentos e o chinês).
                override val typing: Boolean get() = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner?.inputMethodRequests != null
            }).also { activity = it }
        }
        val screen = LocalDensity.current
        val density = remember(screen, MenuSize.scale) { Density(screen.density * MenuSize.scale, screen.fontScale) }
        FollowSystemLook()
        // (Por trás dos vídeos fica sempre preto: são as faixas de uma imagem com outra forma.)
        val look = Looks.now
        LaunchedEffect(look) { chrome.look(look) }
        val desktop = remember {
            DesktopParts(TOP_BAR.value, window, startsQuiet = minimized).also {
                it.onMinimize = { state.isMinimized = true }
                parts = it
            }
        }
        // Com alguma coisa por cima de tudo, a faixa de cima é dela: carregar lá fecha-a, em vez de arrastar a janela.
        chrome.caption = if (desktop.covers > 0) 0 else with(density) { CAPTION_HEIGHT.roundToPx() }
        CompositionLocalProvider(LocalDensity provides density) {
        BoxWithConstraints(Modifier.fillMaxSize().noteTouches(desktop) { vm?.noteInput() == true }) {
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
                val focus = LocalFocusManager.current
                SideEffect { desktop.focus = focus }
                ItvTheme { CompositionLocalProvider(LocalDesktop provides desktop, LocalIndication provides HoverIndication) { AppScreens(model, stage, small = mode == WindowMode.Small) } }
                TestStart(model, options, close)
                if (mode == WindowMode.Normal) {
                    // Em árabe ficam à esquerda, como nas janelas do Windows nessa língua: à direita está o menu.
                    val rtl = model.strings.collectAsState().value.rtl
                    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        WindowButtons(
                            maximized = state.placement == WindowPlacement.Maximized, onMinimize = { state.isMinimized = true }, onClose = close,
                            modifier = Modifier.align(if (rtl) Alignment.TopStart else Alignment.TopEnd), onPicture = WindowTop.picture,
                        )
                    }
                }
            }
        }
        }
    }
}

/** O Windows está no modo claro (Definições → Personalização → Cores). */
internal fun isSystemLight(): Boolean = runCatching { currentSystemTheme == SystemTheme.LIGHT }.getOrDefault(false)

/** Com as cores a seguir o Windows, vê-se de vez em quando em que modo ele está (não avisa quando muda). */
@Composable
private fun FollowSystemLook() {
    val following = Looks.chosen == AppColors.SYSTEM
    LaunchedEffect(following) {
        while (following) {
            Looks.system(light = withContext(Dispatchers.IO) { isSystemLight() })
            delay(2_000)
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

/**
 * Cada tecla conta como alguém a ver. As da janela e as do canal em grande tratam-se antes de o ecrã as ver: Ctrl+K procura,
 * Ctrl + e Ctrl − mudam o tamanho dos menus, F11 (ou F) enche o ecrã, M cala, as setas mudam o volume e saltam no tempo, as
 * páginas (ou Ctrl com as setas) mudam de canal, e o resto está no F1 (ver DesktopLayer). A escrever, só as que levam Ctrl.
 */
private fun onKey(event: KeyEvent, vm: AppViewModel, activity: MainActivity?, parts: DesktopParts?, mode: WindowMode): Boolean {
    val down = event.type == KeyEventType.KeyDown
    val code = event.key.nativeKeyCode
    KeyRepeats.count = if (down && code == lastKey) KeyRepeats.count + 1 else 0
    lastKey = if (down) code else 0
    if (down && vm.noteInput()) return true
    if (activity == null || parts == null) return false
    val ctrl = event.isCtrlPressed
    if (down && ctrl && !event.isAltPressed) {
        when (code) {
            Keys.VK_K -> return true.also { parts.askSearch(activity, mode) }
            Keys.VK_PLUS, Keys.VK_EQUALS, Keys.VK_ADD -> return true.also { MenuSize.step(1) }
            Keys.VK_MINUS, Keys.VK_SUBTRACT -> return true.also { MenuSize.step(-1) }
            Keys.VK_0, Keys.VK_NUMPAD0 -> return true.also { MenuSize.set(100) }
        }
    }
    // Um popup da ilha fica com as dele, e deixa passar as outras (tentar outra vez, o PIN…).
    if (parts.popup?.invoke(event) == true) return true.also { if (down && code in MOVES) KeyboardUse.on = true }
    if (activity.currentFocus.onCheckIsTextEditor()) return false
    // Um menu aberto fica com as teclas: as setas andam nele, e o Esc fecha só o menu.
    if (parts.menus > 0) {
        if (down && code in MOVES) KeyboardUse.on = true
        return false
    }
    val plain = !ctrl && !event.isShiftPressed && !event.isAltPressed
    if (down && code == Keys.VK_TAB) KeyboardUse.on = true
    if (down && plain && mode == WindowMode.Small && code in LEAVE_SMALL) return true.also { activity.leavePip() }
    if (down && plain && code == Keys.VK_ESCAPE && parts.back()) return true
    if (down && plain && code == Keys.VK_F1) return true.also { if (parts.opened == Opened.Keys) parts.close() else parts.open(Opened.Keys) }
    if (down && plain && code == Keys.VK_M) return true.also { if (KeyRepeats.count == 0) AppVolume.mute() }
    fun shared(key: Int, withCtrl: Boolean) =
        activity.onKeyboard?.invoke(android.view.KeyEvent(if (down) android.view.KeyEvent.ACTION_DOWN else android.view.KeyEvent.ACTION_UP, key, KeyRepeats.count, withCtrl, event.isShiftPressed, event.isAltPressed)) == true
    val used = when (code) {
        Keys.VK_F11 -> shared(Keys.VK_F, false)
        Keys.VK_PAGE_UP -> plain && shared(Keys.VK_UP, true)
        Keys.VK_PAGE_DOWN -> plain && shared(Keys.VK_DOWN, true)
        else -> shared(code, ctrl)
    }
    if (used) return true
    // As letras e os números do canal: manter uma carregada não a faz outra vez.
    if (down && plain && (KeyRepeats.count == 0 || code == Keys.VK_BACK_SPACE) && parts.letters?.invoke(code) == true) return true
    // A andar pelos botões com o teclado, as setas são para isso.
    return down && plain && !(KeyboardUse.on && mode == WindowMode.Normal) && parts.keys?.invoke(code) == true
}

/** A andar pelos botões com o teclado (ver KeyboardUse), a seta que ninguém usou passa para o que está desse lado. */
private fun walk(event: KeyEvent, focus: FocusManager): Boolean {
    if (!KeyboardUse.on || event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isShiftPressed || event.isAltPressed) return false
    val to = when (event.key.nativeKeyCode) {
        Keys.VK_UP -> FocusDirection.Up
        Keys.VK_DOWN -> FocusDirection.Down
        Keys.VK_LEFT -> FocusDirection.Left
        Keys.VK_RIGHT -> FocusDirection.Right
        else -> return false
    }
    return focus.moveFocus(to)
}

private val MOVES = setOf(Keys.VK_TAB, Keys.VK_UP, Keys.VK_DOWN, Keys.VK_LEFT, Keys.VK_RIGHT)
private val LEAVE_SMALL = setOf(Keys.VK_ESCAPE, Keys.VK_F, Keys.VK_F11, Keys.VK_ENTER)

private var lastKey = 0

/** Os cliques também contam ([seen] diz se o clique foi só para fechar o aviso), e o botão de trás do rato volta um passo. */
private fun Modifier.noteTouches(parts: DesktopParts, seen: () -> Boolean): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type != PointerEventType.Press) continue
            KeyboardUse.on = false
            parts.clickedAt = event.changes.first().position.round()
            parts.menuAt = event.changes.first().position.round().takeIf { event.buttons.isSecondaryPressed }
            if (seen()) event.changes.forEach { it.consume() }
            if (event.buttons.isBackPressed) BackHandlers.back()
        }
    }
}

/** Os pedidos dos testes: a lista de demonstração, e fechar ao fim de um tempo. */
@Composable
private fun TestStart(vm: AppViewModel, options: TestOptions, onClose: () -> Unit) {
    LaunchedEffect(Unit) {
        // (Várias, separadas por vírgulas: abre-se a primeira.)
        options.demo?.split(',')?.withIndex()?.reversed()?.forEach { (i, url) -> vm.savePlaylist(null, PlaylistForm(type = PlaylistType.M3U, name = if (i == 0) "Demo" else "Demo ${i + 1}", url = url)) }
        options.sleep?.let(vm::setSleepTimer)
        options.update?.let { launch { showUpdate(vm, it.first(), it.getOrNull(1)) } }
        options.seconds?.let {
            delay(it * 1_000)
            onClose()
        }
    }
}

private suspend fun showUpdate(vm: AppViewModel, version: String, url: String?) {
    delay(8_000)
    vm.showDemoUpdate(AppRelease(version, "- Channel lists that move\n- The guide with pictures\n- Menus inside the player bar", url.orEmpty(), 48_000_000))
}

/** O que os testes perguntam (ver TestRemote). */
private fun asked(what: String, app: ItvApp, vm: AppViewModel?): String? {
    if (what != "connections") return null
    val playlist = vm?.content?.value?.playlist ?: return "no playlist"
    val used = runBlocking { app.container.xtream.connections(playlist) } ?: return "unknown"
    return "${used.first} of ${used.second}"
}
