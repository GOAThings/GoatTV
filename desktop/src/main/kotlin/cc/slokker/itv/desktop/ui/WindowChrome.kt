package cc.slokker.itv.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.slokker.itv.desktop.player.GoatNative
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.Look

/**
 * A janela da app sem a barra de título do Windows: os menus e o vídeo vão até ao cimo, com os três botões pequenos no
 * canto. Quem move, redimensiona e encaixa a janela continua a ser o Windows (ver native/chrome.h), que precisa de saber
 * por onde se arrasta ([caption]) e o que nessa faixa é para carregar ([windowControl]).
 */
class WindowChrome(window: Long) {
    private val handle = GoatNative.chromeInstall(window)
    private val controls = HashMap<Any, IntRect>()
    private var maximize = IntRect.Zero

    /** A altura da faixa de cima por onde se arrasta a janela, em píxeis. */
    var caption = 0
        set(value) {
            field = value
            send()
        }

    var maximizeHovered by mutableStateOf(false)
        private set

    init {
        GoatNative.onMaximizeHover = { maximizeHovered = it }
    }

    internal fun control(key: Any, place: IntRect?) {
        if (place == null) controls.remove(key) else controls[key] = place
        send()
    }

    internal fun maximize(place: IntRect) {
        maximize = place
        send()
    }

    private fun send() = GoatNative.chromeLayout(
        handle, caption, controls.values.flatMap { listOf(it.left, it.top, it.right, it.bottom) }.toIntArray(),
        intArrayOf(maximize.left, maximize.top, maximize.right, maximize.bottom),
    )

    /** Muda a janela para [mode]; [small]: onde fica a pequena (ver GoatNative.chromeMode). */
    fun mode(mode: WindowMode, small: IntArray) = GoatNative.chromeMode(handle, mode.ordinal, small)

    /** A moldura nas cores de [look]. */
    internal fun look(look: Look) = GoatNative.chromeLook(handle, dark = !look.light, look.over(if (look.light) 0.18f else 0.12f).toArgb() and 0xFFFFFF)

    fun close() {
        GoatNative.onMaximizeHover = null
        GoatNative.chromeRemove(handle)
    }
}

/** A janela normal, o ecrã todo, ou uma pequena por cima de todas as outras. (A ordem é a de native/chrome.h.) */
enum class WindowMode { Normal, Full, Small }

val LocalWindowChrome = staticCompositionLocalOf<WindowChrome?> { null }

/** Isto está na faixa de cima mas é para carregar, e não para arrastar a janela. */
fun Modifier.windowControl(): Modifier = composed {
    val chrome = LocalWindowChrome.current
    val key = remember { Any() }
    DisposableEffect(chrome) { onDispose { chrome?.control(key, null) } }
    onGloballyPositioned { chrome?.control(key, it.place()) }
}

private fun androidx.compose.ui.layout.LayoutCoordinates.place(): IntRect {
    val at = positionInWindow()
    return IntRect(at.x.toInt(), at.y.toInt(), at.x.toInt() + size.width, at.y.toInt() + size.height)
}

/** Minimizar, maximizar e fechar, no canto de cima. [onPicture]: por cima de uma imagem, brancos em todas as cores. */
@Composable
fun WindowButtons(maximized: Boolean, onMinimize: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier, onPicture: Boolean = false) {
    val chrome = LocalWindowChrome.current
    val over = if (onPicture) Color.White else ItvColors.Ink
    val lines = over.copy(alpha = if (onPicture) 0.95f else 0.86f)
    val hover = over.copy(alpha = if (onPicture) 0.18f else 0.10f)
    // Por cima de uma imagem clara o branco não se via: escurece-se o canto.
    val shade = if (!onPicture) Modifier else Modifier.drawBehind {
        val corner = Offset(if (layoutDirection == LayoutDirection.Rtl) 0f else size.width, 0f)
        drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent), corner, size.width * 1.35f), size.width * 1.35f, corner)
    }
    Row(modifier.then(shade)) {
        WindowButton(Modifier.windowControl(), onMinimize, lines, hover) { ink ->
            val y = size.height / 2
            drawLine(ink, Offset(size.width / 2 - 5.dp.toPx(), y), Offset(size.width / 2 + 5.dp.toPx(), y), 1.dp.toPx())
        }
        // Este é do Windows (o menu de encaixe aparece com o rato em cima dele): só se desenha.
        Box(
            Modifier.size(BUTTON_WIDTH, BUTTON_HEIGHT).onGloballyPositioned { chrome?.maximize(it.place()) }
                .background(if (chrome?.maximizeHovered == true) hover else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(BUTTON_WIDTH, BUTTON_HEIGHT)) {
                val side = 9.dp.toPx()
                val at = Offset((size.width - side) / 2, (size.height - side) / 2)
                val line = Stroke(1.dp.toPx())
                val round = CornerRadius(1.5f.dp.toPx())
                if (!maximized) {
                    drawRoundRect(lines, at, Size(side, side), round, line)
                } else {
                    val back = 2.dp.toPx()
                    drawRoundRect(lines, at + Offset(-back / 2, back / 2), Size(side, side), round, line)
                    drawLine(lines, at + Offset(back, -back), at + Offset(side + back - 1, -back), 1.dp.toPx())
                    drawLine(lines, at + Offset(side + back, -back + 1), at + Offset(side + back, side - back), 1.dp.toPx())
                }
            }
        }
        WindowButton(Modifier.windowControl(), onClose, lines, CLOSE) { ink ->
            val h = 4.5f.dp.toPx()
            drawLine(ink, center + Offset(-h, -h), center + Offset(h, h), 1.2f.dp.toPx())
            drawLine(ink, center + Offset(h, -h), center + Offset(-h, h), 1.2f.dp.toPx())
        }
    }
}

@Composable
private fun WindowButton(modifier: Modifier, onClick: () -> Unit, ink: Color, hover: Color, icon: DrawScope.(Color) -> Unit) {
    val touches = remember { MutableInteractionSource() }
    val over by touches.collectIsHoveredAsState()
    Canvas(modifier.size(BUTTON_WIDTH, BUTTON_HEIGHT).hoverable(touches).background(if (over) hover else Color.Transparent).clickable(touches, null, onClick = onClick)) {
        icon(if (over && hover == CLOSE) Color.White else ink)
    }
}

private val BUTTON_WIDTH = 52.dp
private val BUTTON_HEIGHT = 48.dp

private val CLOSE = Color(0xFFC42B1C)

/** A altura dos botões da janela, e da faixa por onde se arrasta. */
val CAPTION_HEIGHT = BUTTON_HEIGHT

/** O que as páginas deixam livre no cimo, para a procura. */
val TOP_BAR = 72.dp
