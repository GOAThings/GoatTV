package cc.slokker.itv.ui.loading

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.PixelCopy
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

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

    /** Fotografa o canal: a imagem e onde está na janela. null sem player. */
    var channel: (suspend () -> Pair<Bitmap, Rect>?)? = null

    /** Uma tecla com a abertura à vista (thread principal): true se foi para a saltar. */
    var onKey: (() -> Boolean)? = null
}

/** O ecrã de baixo parado: a imagem do canal, onde ela está, e o resto da janela por cima (a informação do canal). */
internal class OpeningPhoto(val video: Bitmap, val place: Rect, val window: Bitmap?)

/**
 * Fotografa o que está por baixo da abertura, com o canal já a dar. A SHIELD aumenta o vídeo e a app para 4K e junta-os na
 * GPU de cada vez que um dos dois muda: qualquer coisa que se mexa por cima do vídeo fica a 40 fps, mesmo sem se desenhar
 * nada (medido em 2026-12-22). A abertura abre para a fotografia, na camada dela, a 60; o canal ao vivo aparece no fim.
 */
internal suspend fun photograph(activity: Activity?): OpeningPhoto? {
    if (!introHasSurface || activity == null) return null
    val (video, place) = OpeningGate.channel?.invoke() ?: return null
    val root = activity.window.decorView
    if (root.width == 0 || root.height == 0) return null
    val shrink = minOf(1f, 1920f / root.width)
    val copy = Bitmap.createBitmap((root.width * shrink).toInt(), (root.height * shrink).toInt(), Bitmap.Config.ARGB_8888)
    val window = withTimeoutOrNull(250) {
        suspendCancellableCoroutine { cont ->
            runCatching {
                PixelCopy.request(activity.window, copy, { result -> if (cont.isActive) cont.resume(copy.takeIf { result == PixelCopy.SUCCESS }) }, Handler(Looper.getMainLooper()))
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }
    }
    // Do tamanho da janela para o da abertura (1920 de largura).
    val k = 1920f / root.width
    // Já na GPU quando se começar a abrir.
    video.prepareToDraw()
    window?.prepareToDraw()
    return OpeningPhoto(video, Rect((place.left * k).toInt(), (place.top * k).toInt(), (place.right * k).toInt(), (place.bottom * k).toInt()), window)
}

/**
 * A abertura na TV, por cima do ecrã que se monta por baixo (ver [OpeningTimeline]), em duas partes com o mesmo desenho:
 *  - enquanto tapa tudo, numa camada opaca com thread própria ([IntroSurface]): o player a montar-se não a faz parar, e o
 *    sistema não junta o que ela tapa;
 *    Abre aí mesmo, para a fotografia do canal ([photograph]), e o canal ao vivo aparece quando já está aberta;
 *  - sem fotografia (um canal protegido, um Android antigo), e para o que fica por cima do canal (o logo no canto, o
 *    desvanecer), dentro da janela da app: começa um pouco antes, com a mesma imagem, e aí a outra sai.
 *
 * [skipped]: uma tecla saltou-a. [onOpening]: o canal vai começar a ver-se. [onLanded]: as teclas já são para o ecrã de
 * baixo. [onDone]: já não há nada para mostrar.
 */
@SuppressLint("NewApi") // A camada só existe com introHasSurface.
@Composable
internal fun TvOpening(timeline: OpeningTimeline, photo: () -> OpeningPhoto?, skipped: Boolean, onOpening: () -> Unit, onLanded: () -> Unit, onDone: () -> Unit) {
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
    /** A camada já está no ecrã. */
    var started by remember { mutableStateOf(false) }

    LaunchedEffect(skipped) { if (skipped) timeline.skip(clock.seconds().toDouble()) }
    // A app saiu da frente: acaba já.
    LifecycleStartEffect(Unit) { onStopOrDispose { timeline.skip(clock.seconds().toDouble()) } }
    LaunchedEffect(Unit) {
        if (solid) delay(CLOCK_MAX_MS) else awaitSmooth(SETTLE_MAX_NANOS)
        clock.start()
    }
    LaunchedEffect(Unit) {
        var told = false
        var told2 = false
        var uncovered = 0
        while (true) {
            val t = clock.seconds(withFrameNanos { it }).toDouble()
            if (t <= 0) continue
            timeline.step(t)
            started = true
            val covers = timeline.covers(t)
            if (timeline.decided && !inWindow && (!covers || !timeline.photo || timeline.openAt < 0)) inWindow = true
            if (timeline.decided && !told) {
                told = true
                Log.i("GoatTV", "opening ${timeline.style}: picture at ${OpeningGate.pictureAt.let { if (it == 0L) "-" else clock.seconds(it) }} s, out at $t s, photo ${timeline.photo}")
            }
            if (!told2 && timeline.decided && (!covers || !timeline.photo)) {
                told2 = true
                opening()
            }
            val moment = timeline.moment(t)
            if (inWindow && now.doubleValue != moment) now.doubleValue = moment
            // Com a janela já a desenhar o mesmo há dois frames, a troca não se vê.
            if (!covers && ++uncovered > (if (timeline.photo) 2 else 0)) solid = false
            if (timeline.landed(t)) landed()
            if (timeline.finished(t)) break
        }
        done()
    }
    // Enquanto a camada não chega, a cor com que a app arranca.
    Box(if (solid && !started) Modifier.fillMaxSize().background(Color(OpeningPainter.START)) else Modifier.fillMaxSize()) {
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
                val first = painter == null
                val p = painter ?: OpeningPainter(art.value).also { painter = it }
                val now = t.toDouble()
                val behind = if (timeline.photo && timeline.openAt >= 0 && now >= timeline.openAt) photo() else null
                if (behind != null) p.photo(canvas, w, h, behind, timeline.photoZoom(now).toFloat(), timeline.photoRest(now).toFloat())
                p.draw(canvas, w, h, timeline.frame(now), solid = behind == null)
                if (first) p.warm(canvas)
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
