package cc.slokker.itv.ui.loading

import android.content.Context
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.opening.OpeningTimeline
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A abertura escolhida (Definições → Aspeto → Abertura), guardada à parte: decide-se no primeiro frame da app, antes de
 * as definições virem do disco.
 */
object OpeningChoice {
    private const val KEY = "style"
    private fun store(context: Context) = context.getSharedPreferences("opening", Context.MODE_PRIVATE)

    fun read(context: Context): String = store(context).getString(KEY, null)?.takeIf { it in Prefs.Openings.IDS } ?: Prefs.Openings.DOORS

    fun remember(context: Context, style: String) {
        if (read(context) != style) store(context).edit().putString(KEY, style).apply()
    }

    /** As animações do sistema desligadas (acessibilidade): só o logo, parado. */
    fun reduceMotion(context: Context): Boolean =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}

/** O que o player e as teclas dizem à abertura que está por cima. */
object OpeningGate {
    /** O canal já dá (ou o player já mostra um erro). */
    val picture = MutableStateFlow(false)

    /** Quando ([picture] a true, em nanoTime); só para o registo. */
    @Volatile var pictureAt = 0L

    /** Por cima do player pede-se o PIN: não há canal para onde abrir. */
    val pin = MutableStateFlow(false)

    /** Uma tecla com a abertura à vista (thread principal): true se foi para a saltar. */
    var onKey: (() -> Boolean)? = null
}

/**
 * A abertura na TV, por cima do ecrã que se monta por baixo (ver [OpeningTimeline]), em duas partes com o mesmo desenho:
 *  - enquanto tapa tudo, numa camada opaca com thread própria ([IntroSurface]): o player a montar-se não a faz parar, e o
 *    sistema não junta o que ela tapa;
 *  - quando o canal se vê através dela, dentro da janela da app: são só duas camadas, a janela e o vídeo. Com uma terceira
 *    a SHIELD juntava-as na GPU, em 4K, a cada frame. Começa um pouco antes, com a mesma imagem, e aí a outra sai.
 *
 * [skipped]: uma tecla saltou-a. [onOpening]: o canal vai começar a ver-se. [onLanded]: as teclas já são para o ecrã de
 * baixo. [onDone]: já não há nada para mostrar.
 */
@Composable
fun TvOpening(timeline: OpeningTimeline, skipped: Boolean, onOpening: () -> Unit, onLanded: () -> Unit, onDone: () -> Unit) {
    val resources = LocalContext.current.resources
    // Feitas na thread da superfície, que é a primeira a precisar delas.
    val art = remember { lazy { OpeningArt.of(resources) } }
    val clock = remember { IntroClock() }
    val now = remember { mutableDoubleStateOf(0.0) }
    val opening by rememberUpdatedState(onOpening)
    val landed by rememberUpdatedState(onLanded)
    val done by rememberUpdatedState(onDone)
    /** A camada opaca ainda lá está. */
    var solid by remember { mutableStateOf(introHasSurface) }
    var inWindow by remember { mutableStateOf(!introHasSurface) }

    LaunchedEffect(skipped) { if (skipped) timeline.skip(clock.seconds().toDouble()) }
    // A app saiu da frente: acaba já.
    LifecycleStartEffect(Unit) { onStopOrDispose { timeline.skip(clock.seconds().toDouble()) } }
    LaunchedEffect(Unit) {
        if (solid) delay(CLOCK_MAX_MS) else awaitSmooth(SETTLE_MAX_NANOS)
        clock.start()
    }
    LaunchedEffect(Unit) {
        var told = false
        while (true) {
            val t = clock.seconds(withFrameNanos { it }).toDouble()
            if (t <= 0) continue
            timeline.step(t)
            if (timeline.decided && !inWindow) inWindow = true
            if (timeline.decided && !told) {
                told = true
                Log.i("GoatTV", "opening ${timeline.style}: picture at ${OpeningGate.pictureAt.let { if (it == 0L) "-" else clock.seconds(it) }} s, out at $t s")
                opening()
            }
            val moment = timeline.moment(t)
            if (inWindow && now.doubleValue != moment) now.doubleValue = moment
            if (!timeline.covers(t)) solid = false
            if (timeline.landed(t)) landed()
            if (timeline.finished(t)) break
        }
        done()
    }
    // Enquanto a camada não chega, a cor com que a app arranca.
    Box(if (solid) Modifier.fillMaxSize().background(Color(OpeningPainter.START)) else Modifier.fillMaxSize()) {
        if (inWindow) {
            val painter = remember { OpeningPainter(art.value) }
            Canvas(Modifier.fillMaxSize()) {
                val t = now.doubleValue
                drawIntoCanvas { painter.draw(it.nativeCanvas, size.width, size.height, timeline.frame(t), solid = timeline.covers(t)) }
            }
        }
        if (solid) AndroidView({ context ->
            var painter: OpeningPainter? = null
            // Quando já se vê o canal através dela, fica a última imagem e é a janela que continua.
            IntroSurface(context, clock, until = { !timeline.covers(it.toDouble()) }) { canvas, w, h, t ->
                val p = painter ?: OpeningPainter(art.value).also { painter = it }
                p.draw(canvas, w, h, timeline.frame(t.toDouble()), solid = true)
            }
        }, Modifier.fillMaxSize())
    }
}

/** Com as animações desligadas: o logo parado um momento (quem a mostra desvanece-a). */
@Composable
fun StillOpening(onDone: () -> Unit) {
    val resources = LocalContext.current.resources
    val painter = remember { OpeningPainter(OpeningArt.of(resources)) }
    val frame = remember { OpeningTimeline.still(-1.0) }
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(Unit) {
        delay(1_500)
        done()
    }
    Canvas(Modifier.fillMaxSize()) { drawIntoCanvas { painter.draw(it.nativeCanvas, size.width, size.height, frame) } }
}

/** Se a superfície não chegar (o ecrã desligado…), o tempo começa a contar na mesma. */
private const val CLOCK_MAX_MS = 1_000L
