package cc.slokker.itv.ui.morph

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.island.LocalIsland
import kotlin.math.floor
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Um popup de um botão. À espera do clique já está escrito e medido, e ensaiou o movimento uma vez, onde ninguém vê ([Backstage]): ao abrir só
 * falta mexê-lo, e o primeiro frame não tem mais trabalho do que os outros. À espera não gasta nada: só se volta a escrever o que mudar nele.
 */
@Stable
internal abstract class Popup {
    val clock = FrameClock()

    /** Quem recebe as teclas enquanto está aberto. */
    val keys = FocusRequester()

    /** Aberto, fica com os toques e as teclas; a recolher-se, já não. */
    var open by mutableStateOf(false)
        protected set

    /** À vista: aberto, ou ainda a recolher-se. */
    var alive by mutableStateOf(false)
        private set

    /** A ensaiar: desenha-se, mas só em [scenes]. */
    var ghost by mutableStateOf(false)
        private set
    val scenes = ArrayList<GraphicsLayer>(1)

    /** Os momentos do primeiro ensaio, em segundos. */
    open val whole: List<Double> get() = WHOLE

    /** Já não há mais nada a preparar. */
    var ready by mutableStateOf(false)
        private set

    /** Quantas linhas já estão escritas: à espera, umas poucas em cada frame. */
    private var written by mutableIntStateOf(0)

    /** Se a linha [at] já se pode escrever: à vista estão todas. */
    fun writes(at: Int): Boolean = alive || at < written

    /** Mexe-se a partir de agora, com o que já se mediu (ou assim que se medir). [again]: ia a recolher-se, e volta para trás. */
    protected abstract fun begin(again: Boolean)

    /** Para o ensaio: põe-se a abrir em [now], e no fim volta a estar fechado. */
    protected abstract fun rehearses(now: Double)
    protected abstract fun rests()

    fun show() {
        if (open) return
        val again = alive
        ghost = false
        open = true
        alive = true
        begin(again)
    }

    /** Já se recolheu todo. (O que se escreveu fica, para a próxima vez.) */
    open fun gone() {
        written = Int.MAX_VALUE
        alive = false
    }

    /** Escreve-se aos poucos e ensaia-se: [lines] linhas, e os momentos [at] do movimento (em segundos), com [pace] ms entre eles. */
    suspend fun prepare(lines: () -> Int, at: List<Double>, pace: Long) {
        while (!alive && written < lines()) withFrameNanos { written += LINES }
        withFrameNanos { }
        if (alive) return
        rehearses(clock.time)
        ghost = true
        withFrameNanos { }
        val drawn = scenes.toList()
        Backstage.scenes += drawn
        try {
            for (t in at) {
                if (alive) return
                clock.peek(t)
                withFrameNanos { }
                Backstage.redraw()
                withFrameNanos { }
                if (pace > 0) delay(pace)
            }
        } finally {
            Backstage.scenes -= drawn.toSet()
            ready = true
            if (!alive) {
                ghost = false
                rests()
                clock.peek(0.0)
            }
        }
    }

    private companion object {
        const val LINES = 3
    }
}

/** Os popups de um sítio (a app, a barra do leitor, o palco): um à vista de cada vez, e os que esperam pelo clique (ver [Waits]). */
@Stable
internal open class Popups<P : Popup> {
    private val written = mutableStateListOf<P>()
    private val kept = HashSet<P>()

    /** Todos os que estão escritos, à vista ou à espera. */
    val all: List<P> get() = written

    /** O que está à vista. */
    var current by mutableStateOf<P?>(null)
        private set

    /** Há um aberto: a barra de onde saiu não se esconde. */
    val busy: Boolean get() = current?.open == true

    fun open(popup: P) {
        if (popup !in written) written += popup
        current = popup
        popup.show()
    }

    /** Para um ensaio: o que está à volta faz como se [popup] se tivesse aberto. */
    fun pretend(popup: P) {
        current = popup
    }

    fun keep(popup: P) {
        kept += popup
        if (popup !in written) written += popup
    }

    /** O botão dele foi-se. (À vista, fica até se recolher.) */
    fun drop(popup: P) {
        kept -= popup
        if (!popup.alive) written -= popup
    }

    fun gone(popup: P) {
        if (current === popup) current = null
        if (popup !in kept) written -= popup
        popup.gone()
    }
}

/** As teclas chegam aos popups da raiz do ecrã (a TV, ver HudPopups): o foco fica no botão de onde saem, e no fim não há nada a devolver. */
internal val LocalRootKeys = staticCompositionLocalOf { false }

/** [popup] espera pelo clique enquanto isto estiver no ecrã; começa a escrever-se passados [after] ms, quando o que apareceu com ele já parou. */
@Composable
internal fun <P : Popup> Waits(home: Popups<P>?, popup: P, after: Long = SETTLED_MS) {
    if (home == null) return
    LaunchedEffect(home, popup) {
        delay(after)
        home.keep(popup)
    }
    DisposableEffect(home, popup) { onDispose { home.drop(popup) } }
}

/**
 * Enquanto houver um popup aberto ([on]) os avisos da ilha esperam: ficavam por cima do que se está a escolher. Uma pergunta não pode esperar, e é
 * ele que se recolhe ([close]). (Na TV espera, ver [IslandHost.touch].)
 */
@Composable
internal fun IslandWaits(on: Boolean, close: () -> Unit) {
    val island = LocalIsland.current ?: return
    if (on) DisposableEffect(island) {
        island.borrow(true)
        onDispose { island.borrow(false) }
    }
    val shut by rememberUpdatedState(close)
    LaunchedEffect(island.asks) { if (island.asks) shut() }
}

/**
 * Prepara [popup] (com [lines] linhas) enquanto ninguém o abre. O primeiro de cada espécie ([kind]) ensaia o movimento todo, frame a frame: o que
 * a placa gráfica tem de saber muda com o sítio das coisas. Os outros, e os que não têm espécie, só o meio e o fim, por causa do que têm escrito.
 */
@Composable
internal fun Prepares(popup: Popup, kind: String?, lines: () -> Int) {
    LaunchedEffect(popup) {
        // Um de cada vez.
        PREPARING.withLock {
            val first = kind != null && REHEARSED.add(kind)
            popup.prepare(lines, if (first) popup.whole else BRIEF, pace = if (first) PACE_MS else 0)
        }
    }
}

/**
 * O que espera está fora da janela, para os toques e para o leitor de ecrã; a ensaiar, desenha-se por baixo do fundo da app. A recolher-se
 * também: vê-se no sítio dele, mas os toques já são do que está por baixo.
 */
@Composable
internal fun Modifier.waits(popup: Popup): Modifier {
    val scene = rememberGraphicsLayer()
    DisposableEffect(popup, scene) {
        popup.scenes += scene
        onDispose { popup.scenes -= scene }
    }
    // (Uma camada por fora, para o que está por baixo não se desenhar outra vez ao abrir.)
    return (if (popup.alive) this else clearAndSetSemantics { }).graphicsLayer().drawWithContent {
        when {
            popup.open -> drawContent()
            popup.alive -> translate(AWAY) { this@drawWithContent.drawContent() }
            popup.ghost -> {
                // (A cada momento do ensaio outra vez.)
                popup.clock.now
                scene.record { translate(AWAY) { this@drawWithContent.drawContent() } }
            }
        }
    }.graphicsLayer { if (!popup.open) translationX = -AWAY }
}

/**
 * Por baixo do fundo da app, que tapa tudo: aqui os popups que esperam desenham-se tal e qual, para a placa gráfica se preparar para eles. (A
 * primeira vez que desenha uma coisa para uns instantes: sem isto, era com o popup já a abrir.)
 */
internal object Backstage {
    val scenes = mutableStateListOf<GraphicsLayer>()
    private var turn by mutableIntStateOf(0)

    /** O que lá está mudou. (Como não está no ecrã, ninguém o dizia.) */
    fun redraw() {
        turn++
    }

    fun DrawScope.draw() {
        turn
        scenes.forEach { drawLayer(it) }
    }
}

/** Antes do fundo da app, que tem de tapar tudo: com uma cor só, ver [cover]. */
internal fun Modifier.backstage(): Modifier = drawBehind { Backstage.run { draw() } }

/** O fundo, de uma cor só. (Com um ensaio por baixo, em duas metades: uma cor a encher a janela toda fazia-o esquecer sem chegar a ser preparado.) */
internal fun DrawScope.cover(color: Color) {
    if (Backstage.scenes.isEmpty()) return drawRect(color)
    val half = Size(size.width, floor(size.height / 2))
    drawRect(color, size = half)
    drawRect(color, Offset(0f, half.height), Size(size.width, size.height - half.height))
}

private val PREPARING = Mutex()

/** O que a placa gráfica já sabe desenhar. */
private val REHEARSED = HashSet<String>()

/** Os momentos de um ensaio, em segundos: o movimento todo, ou só o meio e o fim. */
internal val WHOLE = (1..36).map { it / 60.0 } + listOf(0.75, 1.0)
private val BRIEF = listOf(0.26, 1.0)

/** Entre os momentos do primeiro ensaio: o que mais se mexer não pode ficar à espera dele. */
private const val PACE_MS = 8L

/** Quanto se espera para o que apareceu com o botão já ter parado. */
internal const val SETTLED_MS = 260L
private const val AWAY = 16_384f
