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
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * A abertura escolhida (Definições → Aspeto → Abertura), guardada à parte: decide-se no primeiro frame da app, antes de
 * as definições virem do disco.
 */
object OpeningChoice {
    private const val KEY = "style"
    private const val MIRROR_FAILED = "mirror_failed"
    private const val MIRROR_PROVEN = "mirror_proven"
    private fun store(context: Context) = context.getSharedPreferences("opening", Context.MODE_PRIVATE)

    fun read(context: Context): String = store(context).getString(KEY, null)?.takeIf { it in Prefs.Openings.IDS } ?: Prefs.Openings.DOORS

    fun remember(context: Context, style: String) {
        if (read(context) != style) store(context).edit().putString(KEY, style).apply()
    }

    /** O descodificador desta box já não conseguiu passar da abertura para o ecrã (ver [OpeningMirror]). */
    fun mirrorFailed(context: Context): Boolean = store(context).getBoolean(MIRROR_FAILED, false)
    fun rememberMirrorFailed(context: Context) = store(context).edit().putBoolean(MIRROR_FAILED, true).apply()

    /** Nesta box já se viu o canal chegar ao ecrã: não é preciso voltar a confirmar. */
    fun mirrorProven(context: Context): Boolean = store(context).getBoolean(MIRROR_PROVEN, false)
    fun rememberMirrorProven(context: Context) = store(context).edit().putBoolean(MIRROR_PROVEN, true).apply()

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

    /** Ainda se está a mexer: a TV só muda de modo (o Auto frame rate) quando parar, porque fica preta uns segundos. */
    val moving = MutableStateFlow(false)

    /** Fotografa o canal. null sem player. */
    var channel: (suspend () -> Bitmap?)? = null

    /** Onde o canal está na janela. */
    var place: (() -> Rect?)? = null

    /** A abertura mostra o canal a mexer-se: é aqui que o leitor desenha enquanto ela tapa o ecrã. */
    @Volatile var mirror: OpeningMirror? = null

    /** O descodificador desta box não passou da abertura para o ecrã: das próximas vezes, abre-se para a fotografia. */
    var mirrorFailed: () -> Unit = {}

    /** O ecrã já tem uma imagem do canal? null se não se sabe (sem player, a app fora da frente). */
    var onScreen: (suspend () -> Boolean?)? = null

    /** O descodificador disse que passou para o ecrã, mas não se vê nada: o leitor abre outro. */
    @Volatile var lost = false

    /** Uma tecla com a abertura à vista (thread principal): true se foi para a saltar. */
    var onKey: (() -> Boolean)? = null

    // A TV antiga com som: segura o do canal até a imagem aparecer (senão ouvia-se por baixo da chuva).

    /** O volume do som do canal (0–1); 1 sem essa abertura. */
    @Volatile var gain = 1f
        private set

    /** A chuva ainda tapa o canal: uma saída de som direta (Dolby, DTS), que não se pode calar, espera. */
    val holding: Boolean get() = gain == 0f

    private val followers = ArrayList<() -> Unit>()

    @Volatile private var sound: OpeningSound? = null

    fun hold() {
        gain = 0f
    }

    internal fun playing(s: OpeningSound?) {
        sound = s
    }

    /** Na thread principal. A 1 a abertura acabou: ninguém fica preso aqui. */
    fun set(value: Float) {
        if (value == gain) return
        gain = value
        followers.toList().forEach { it() }
        if (value >= 1f) followers.clear()
    }

    /** Chama [changed] (na thread principal) sempre que [gain] muda, até ao fim da abertura. */
    fun follow(changed: () -> Unit) {
        if (gain < 1f) followers += changed
    }

    /** O som da abertura sai já (50 ms) e larga a saída: uma saída direta vai abrir. Não chamar na thread principal. */
    fun releaseSound() {
        val s = sound ?: return
        s.stop()
        s.finished.await(300, TimeUnit.MILLISECONDS)
    }
}

/**
 * O ecrã de baixo parado: a imagem do canal (null se a abertura o mostra a mexer-se, ver [OpeningMirror]), onde ela está, e
 * o resto da janela por cima (a informação do canal).
 */
internal class OpeningPhoto(val video: Bitmap?, val place: Rect, val window: Bitmap?)

/**
 * Fotografa o que está por baixo da abertura, com o canal já a dar. A SHIELD aumenta o vídeo e a app para 4K e junta-os na
 * GPU de cada vez que um dos dois muda: qualquer coisa que se mexa por cima do vídeo fica a 40 fps, mesmo sem se desenhar
 * nada (medido em 2026-12-22). A abertura abre para a fotografia, na camada dela, a 60; o canal ao vivo aparece no fim.
 */
internal suspend fun photograph(activity: Activity?): OpeningPhoto? {
    if (!introHasSurface || activity == null) return null
    val place = OpeningGate.place?.invoke() ?: return null
    val video = if (OpeningGate.mirror?.held == true) null else OpeningGate.channel?.invoke() ?: return null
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
    video?.prepareToDraw()
    window?.prepareToDraw()
    return OpeningPhoto(video, Rect((place.left * k).toInt(), (place.top * k).toInt(), (place.right * k).toInt(), (place.bottom * k).toInt()), window)
}

/**
 * A abertura na TV, por cima do ecrã que se monta por baixo (ver [OpeningTimeline]), em duas partes com o mesmo desenho:
 *  - enquanto tapa tudo, numa camada opaca com thread própria: o player a montar-se não a faz parar, e o sistema não junta
 *    o que ela tapa. Abre aí mesmo, para o canal a mexer-se dentro dela ([mirror], na [OpeningLayer]), que no fim passa para
 *    o ecrã; onde isso não dá, para a fotografia dele ([photograph], na [IntroSurface]), e o canal ao vivo aparece no fim;
 *  - sem uma coisa nem outra (um canal protegido, um Android antigo), e para o que fica por cima do canal (o logo no canto,
 *    o desvanecer), dentro da janela da app: começa um pouco antes, com a mesma imagem, e aí a outra sai.
 *
 * A TV antiga ([OldTvDrawing]) nunca deixa ver através dela: o que fica na janela é só o preto do fim.
 *
 * [sound]: a TV antiga com o som dela. [skipped]: uma tecla saltou-a. [onOpening]: o canal vai começar a ver-se. [onLanded]: as teclas já são para o ecrã de
 * baixo. [onDone]: já não há nada para mostrar.
 */
@SuppressLint("NewApi") // A camada só existe com introHasSurface.
@Composable
internal fun TvOpening(timeline: OpeningTimeline, photo: () -> OpeningPhoto?, mirror: OpeningMirror?, sound: Boolean, skipped: Boolean, onOpening: () -> Unit, onLanded: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val resources = context.resources
    // Feitas na thread da superfície, que é a primeira a precisar delas.
    val art = remember { lazy { OpeningArt.of(resources) } }
    val clock = remember { IntroClock() }
    // Com som, a imagem começa quando ele começar a sair.
    val player = remember { if (sound && introHasSurface) OpeningSound(context, timeline, clock::start) else null }
    val now = remember { mutableDoubleStateOf(0.0) }
    val opening by rememberUpdatedState(onOpening)
    val landed by rememberUpdatedState(onLanded)
    val done by rememberUpdatedState(onDone)
    /** A camada opaca ainda lá está. */
    var solid by remember { mutableStateOf(introHasSurface) }
    var inWindow by remember { mutableStateOf(!introHasSurface) }
    /** A GPU não faz a TV antiga: acaba como se uma tecla a saltasse. */
    var failed by remember { mutableStateOf(false) }
    /** Com o canal a mexer-se dentro dela (ou a TV antiga); se a GPU não o fizer, a de sempre. */
    var layered by remember { mutableStateOf(timeline.oldTv || mirror != null) }
    /** A camada já está no ecrã. */
    var started by remember { mutableStateOf(false) }

    LaunchedEffect(skipped) {
        if (!skipped) return@LaunchedEffect
        timeline.skip(clock.seconds().toDouble())
        mirror?.land()
        player?.stop()
    }
    // A app saiu da frente: acaba já (e cala-se).
    LifecycleStartEffect(Unit) {
        onStopOrDispose {
            timeline.skip(clock.seconds().toDouble())
            mirror?.land()
            player?.stop()
            OpeningGate.set(1f)
        }
    }
    LaunchedEffect(Unit) {
        if (solid) delay(CLOCK_MAX_MS) else awaitSmooth(SETTLE_MAX_NANOS)
        clock.start()
    }
    LaunchedEffect(Unit) {
        var told = false
        var told2 = false
        var uncovered = 0
        while (true) {
            val nanos = withFrameNanos { it }
            val t = clock.seconds(nanos).toDouble()
            if (t <= 0) continue
            timeline.step(t)
            started = true
            if (sound) OpeningGate.set(timeline.channelGain(t).toFloat())
            if (mirror != null && !mirror.landing && timeline.lands(t)) mirror.land()
            // O canal ainda só se vê dentro dela: fica até a primeira imagem dele estar mesmo a aparecer no ecrã. A camada
            // sai sozinha (ver OpeningGl.hide), e só depois se arruma o resto: a janela a refazer-se fazia o canal engasgar.
            val waits = mirror != null && layered && timeline.photo && timeline.skipAt < 0 && when {
                mirror.shownAt != 0L -> nanos < mirror.shownAt + TIDY_NANOS
                !timeline.waits(t) -> false
                else -> mirror.landedAt != 0L || mirror.held || photo()?.video == null
            }
            val covers = timeline.covers(t) || waits
            if (timeline.decided && !inWindow && (!covers || !timeline.photo || timeline.openAt < 0 || timeline.joins(t))) inWindow = true
            if (failed && timeline.skipAt < 0) timeline.skip(t)
            if (timeline.decided && !told) {
                told = true
                Log.i("GoatTV", "opening ${timeline.style}: picture at ${OpeningGate.pictureAt.let { if (it == 0L) "-" else clock.seconds(it) }} s, out at $t s, photo ${timeline.photo}")
            }
            if (!told2 && timeline.decided && (!covers || !timeline.photo)) {
                told2 = true
                opening()
            }
            // Do preto só interessa a opacidade: enquanto não muda, a janela não se desenha.
            val moment = if (timeline.oldTv) timeline.veil(t) else timeline.moment(t)
            if (inWindow && now.doubleValue != moment) now.doubleValue = moment
            // Com a janela já a desenhar o mesmo há dois frames, a troca não se vê.
            if (!covers && ++uncovered > (if (timeline.photo) 2 else 0)) solid = false
            if (timeline.landed(t) && !waits) landed()
            if (timeline.finished(t) && !waits) break
        }
        if (mirror != null) Log.i("GoatTV", "opening: gone at ${clock.seconds(if (mirror.shownAt != 0L) mirror.shownAt else System.nanoTime())} s, the channel on the screen at ${mirror.landedAt.let { if (it == 0L) "-" else clock.seconds(it) }} s")
        OpeningGate.set(1f)
        done()
    }
    // Enquanto a camada não chega, a cor com que a app arranca.
    Box(if (solid && !started) Modifier.fillMaxSize().background(Color(OpeningPainter.START)) else Modifier.fillMaxSize()) {
        if (inWindow && timeline.oldTv) {
            Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black, alpha = now.doubleValue.toFloat()) }
        } else if (inWindow) {
            val painter = remember { OpeningPainter(art.value) }
            Canvas(Modifier.fillMaxSize()) {
                val t = now.doubleValue
                // Com o canal dentro da camada, a janela só tem o logo: com fundo, via-se escuro mal a camada saísse.
                drawIntoCanvas { painter.draw(it.nativeCanvas, size.width, size.height, timeline.frame(t), solid = timeline.covers(t) && !timeline.photo) }
            }
        }
        if (solid && layered) AndroidView({
            OpeningLayer(
                it, timeline, clock, photo, mirror, if (timeline.oldTv) OldTvDrawing(resources, timeline) else PaintedDrawing(timeline, art),
                // Com o canal a mexer-se nela, continua até sair.
                until = { t -> !timeline.covers(t) && !(mirror != null && timeline.photo) },
                onReady = { if (player != null) player.start() else clock.start() },
                onFailed = {
                    mirror?.land()
                    if (timeline.oldTv) {
                        failed = true
                        clock.start()
                    } else {
                        layered = false
                    }
                },
            )
        }, Modifier.fillMaxSize())
        else if (solid) AndroidView({ context ->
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

/**
 * Quanto depois de o canal estar no ecrã se tira o que resta da abertura (uma tecla tira-o logo). A SHIELD demora uns 2 s a
 * acelerar a GPU quando um canal começa, e até lá qualquer trabalho a mais custa imagens.
 */
private const val TIDY_NANOS = 2_500_000_000L
