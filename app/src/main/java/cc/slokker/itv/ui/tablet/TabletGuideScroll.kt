package cc.slokker.itv.ui.tablet

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.Scrollable2DState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollable2D
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.round

/**
 * Onde o guia de uma lista ficou, para voltar ao mesmo sítio ao sair da página e entrar outra vez. Fica fora da página, que
 * deixa de existir quando se sai dela.
 */
internal class TabletGuideMemory : ViewModel() {
    /** O grupo escolhido em cima; null = ainda nenhum (vê-se o do canal a dar). */
    var group by mutableStateOf<String?>(null)

    /** O grupo que se está mesmo a ver (num computador, o menu ao lado mostra-o e muda-o). */
    var shown by mutableStateOf<String?>(null)

    /** A linha de cima e quanto dela já saiu do ecrã, em píxeis. */
    var row = 0
        private set
    var rowOffset = 0
        private set
    private var hour: Long? = null
    private var leftAt = 0L

    /** A hora encostada à coluna dos canais quando se saiu, ou null para abrir no agora (também passado algum tempo). */
    fun hour(now: Long): Long? = hour?.takeIf { now - leftAt in 0 until FORGET_MS }

    /** Sai-se do guia; [hour] null quando se estava a ver o agora (à volta, o agora já é outro). */
    fun leave(row: Int, rowOffset: Int, hour: Long?, now: Long) {
        this.row = row
        this.rowOffset = rowOffset
        this.hour = hour
        leftAt = now
    }

    private companion object {
        /** Quem volta horas depois quer o que está a dar, não a hora em que andava a ver. */
        const val FORGET_MS = 3_600_000L
    }
}

/**
 * O sítio da grelha: [x] píxeis desde o princípio do guia, e a linha de cima em [rows]. Só se lê no desenho e ao arrumar as
 * linhas, por isso deslizar não recompõe nada.
 */
@Stable
internal class GuideScroll(
    val geometry: GuideGeometry,
    val rows: LazyListState,
    start: Float,
    /** Da direita para a esquerda (árabe): as horas andam para o outro lado. */
    val rtl: Boolean,
) {
    private val offset = mutableFloatStateOf(start)
    val x: Float get() = offset.floatValue

    /** O mesmo em píxeis certos, para o desenho: parado a meio de um píxel, tudo ficava desfocado. */
    val pixel: Float get() = round(x)

    private val width = mutableFloatStateOf(0f)

    /** A largura das horas à vista (0 enquanto não se sabe). */
    val view: Float get() = width.floatValue

    /** Um dedo que desliza para baixo não foge para o lado, nem ao contrário: decide-se no princípio de cada gesto. */
    var axis = GuideAxis.FREE

    val state = Scrollable2DState(::drag)

    fun resize(width: Int) {
        this.width.floatValue = width.toFloat()
        offset.floatValue = geometry.clamp(x, view)
    }

    /** O dedo (ou o impulso dele) andou [delta]; devolve o que se gastou. */
    private fun drag(delta: Offset): Offset {
        val moved = move(if (axis == GuideAxis.VERTICAL) 0f else delta.x, if (axis == GuideAxis.HORIZONTAL) 0f else delta.y)
        // Enquanto um dos lados anda conta tudo como gasto: o impulso não pára só por o outro já ter chegado ao fim.
        if (moved) return delta
        return Offset(if (axis == GuideAxis.VERTICAL) delta.x else 0f, if (axis == GuideAxis.HORIZONTAL) delta.y else 0f)
    }

    /** Leva a grelha com o dedo; devolve se ela andou. */
    fun move(dx: Float, dy: Float): Boolean {
        val from = x
        if (dx != 0f) offset.floatValue = geometry.clamp(from + if (rtl) dx else -dx, view)
        val rowsMoved = dy != 0f && rows.dispatchRawDelta(-dy) != 0f
        return x != from || rowsMoved
    }

    /** Põe a hora que está em [to] encostada aos canais, já (a linha das 24 horas do computador a arrastar-se). */
    fun place(to: Float) {
        offset.floatValue = geometry.clamp(to, view)
    }

    /** Vai para a hora [time], sem mudar de canais. */
    suspend fun goTo(time: Long) = state.scroll {
        val to = geometry.scrollTo(time, view)
        // De longe, salta primeiro para perto: desenhar os programas de dias inteiros pelo caminho engasgava.
        val near = view * 1.5f
        if (abs(to - x) > near) offset.floatValue = if (to > x) to - near else to + near
        animate(x, to, animationSpec = tween(GO_MS)) { value, _ -> offset.floatValue = value }
    }

    companion object {
        private const val GO_MS = 400

        /** As linhas da lista, com algumas já feitas fora do ecrã: as que vão entrar não se fazem na imagem em que aparecem. */
        @OptIn(ExperimentalFoundationApi::class)
        fun rows(first: Int, offset: Int) = LazyListState(LazyLayoutCacheWindow(ahead = GUIDE_ROW * 4, behind = GUIDE_ROW * 2), first, offset)
    }
}

/**
 * Os gestos da grelha: um dedo leva-a para todos os lados ao mesmo tempo, com impulso. A roda do rato e os dois dedos no
 * trackpad também (há tablets com teclado), que o scrollable2D não os conhece. [mouse]: é um computador, onde cada passo da
 * roda anda mais e a grelha vai atrás dele sem saltar.
 */
internal fun Modifier.guideGestures(scroll: GuideScroll, overscroll: OverscrollEffect?, mouse: Boolean = false): Modifier = this
    .pointerInput(scroll) {
        awaitEachGesture {
            // Antes de todos (Initial): quando a grelha começar a andar já se sabe para onde.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            while (true) {
                val finger = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!finger.pressed) break
                val moved = finger.position - down.position
                if (moved.getDistance() < viewConfiguration.touchSlop) continue
                scroll.axis = GuideGeometry.axis(moved.x, moved.y)
                break
            }
        }
    }
    .pointerInput(scroll, mouse) {
        coroutineScope {
            val glide = GuideGlide(scroll, this)
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: continue
                    // As duas dizem para onde se quer ir, ao contrário do dedo (que leva a grelha consigo).
                    val delta = when (event.type) {
                        PointerEventType.Scroll -> change.scrollDelta * -(if (mouse) MOUSE_STEP else WHEEL_STEP).toPx()
                        PointerEventType.PanMove -> change.historical.fold(-change.panOffset) { sum, earlier -> sum - earlier.panOffset }
                        else -> continue
                    }
                    if (mouse) {
                        glide.add(delta)
                        change.consume()
                    } else if (scroll.move(delta.x, delta.y)) {
                        change.consume()
                    }
                }
            }
        }
    }
    .scrollable2D(scroll.state, overscrollEffect = overscroll)

/** O que a roda do rato já pediu e a grelha ainda não andou: em cada imagem anda uma parte do que falta. */
private class GuideGlide(private val scroll: GuideScroll, private val scope: CoroutineScope) {
    private var left = Offset.Zero
    private var running: Job? = null

    fun add(delta: Offset) {
        left += delta
        if (running?.isActive == true) return
        running = scope.launch {
            var last = withFrameNanos { it }
            while (left.getDistance() > 0.5f) {
                val now = withFrameNanos { it }
                val step = left * (1 - exp((last - now) / 1e9f * GLIDE_PER_SECOND))
                last = now
                if (!scroll.move(step.x, step.y)) break
                left -= step
            }
            left = Offset.Zero
        }
    }

    private companion object {
        const val GLIDE_PER_SECOND = 17f
    }
}

/** Quanto anda a grelha com um passo da roda do rato: num tablet, e num computador. */
private val WHEEL_STEP = 64.dp
private val MOUSE_STEP = 116.dp

/** A hora certa, de minuto a minuto. Lê-se no desenho, para o guia não se refazer com o relógio. */
@Composable
internal fun rememberMinute(): LongState {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis().mod(60_000L))
            now.longValue = System.currentTimeMillis()
        }
    }
    // Com o tablet a dormir o relógio de cima não anda.
    LifecycleStartEffect(Unit) {
        now.longValue = System.currentTimeMillis()
        onStopOrDispose { }
    }
    return now
}
