package cc.slokker.itv.ui.loading

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Canvas as asComposeCanvas

/** A abertura em superfície própria ([IntroSurface]) precisa do Canvas acelerado numa superfície (Android 8). */
val introHasSurface: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

/**
 * A abertura original (o mesmo desenho de [GoatIntro]) na camada própria da TV ([IntroSurface]): o ecrã de baixo monta-se
 * logo, e ela já não espera por ele no preto.
 *
 * Por baixo dela, na janela, está o logo parado do fim: quando se deixa de mexer, a camada sai sem se notar e
 * [onDone] deixa-o desvanecer (quem a mostra). [leaving]: já se está a sair (uma tecla).
 */
@Composable
fun SurfaceIntro(leaving: Boolean, onStill: () -> Unit, onDone: () -> Unit) {
    val images = rememberLogoImages()
    val clock = remember { IntroClock() }
    val done by rememberUpdatedState(onDone)
    val still by rememberUpdatedState(onStill)
    var uncovered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (clock.seconds() < INTRO_STILL) withFrameNanos { }
        still()
        // O fade não pode apanhar o fim da construção do ecrã de baixo.
        awaitSmooth(SETTLE_MAX_NANOS)
        while (clock.seconds() < INTRO_END) withFrameNanos { }
        uncovered = true
        // A camada sai com o logo da janela já no mesmo sítio.
        repeat(2) { withFrameNanos { } }
        done()
    }
    Box(Modifier.fillMaxSize()) {
        ComposeCanvas(Modifier.fillMaxSize()) { drawLogo(images, INTRO_END, intro = true) }
        if (!uncovered && !leaving) AndroidView({ context ->
            val scope = CanvasDrawScope()
            val density = Density(1f)
            // Parado, o último frame fica: não há nada a redesenhar.
            IntroSurface(context, clock, until = { it > INTRO_END + 0.05f }) { canvas, w, h, t ->
                scope.draw(density, LayoutDirection.Ltr, asComposeCanvas(canvas), Size(w, h)) { drawLogo(images, t, intro = true) }
            }
        }, Modifier.fillMaxSize())
    }
}

/** O tempo da abertura, em segundos: começa com a primeira imagem já no ecrã. */
internal class IntroClock {
    @Volatile private var from = 0L

    fun start() {
        if (from == 0L) from = System.nanoTime()
    }

    /** Os segundos em [at]: a hora do frame, que anda certa (a do momento em que se desenha treme). */
    fun seconds(at: Long = System.nanoTime()): Float = if (from == 0L) 0f else ((at - from) / 1e9f / slow).coerceAtLeast(0f)

    /** Testes: `adb shell setprop debug.goattv.openingslow 8` mostra-a 8 vezes mais devagar (para a gravar no emulador). */
    private val slow = if (!cc.slokker.itv.BuildConfig.DEBUG) 1f else runCatching {
        Runtime.getRuntime().exec(arrayOf("getprop", "debug.goattv.openingslow")).inputStream.bufferedReader().readText().trim().toFloat()
    }.getOrDefault(1f)
}

/**
 * Uma camada opaca por cima de tudo, com thread própria, para a parte da abertura que tapa o ecrã inteiro:
 *  - o player a montar-se por baixo ocupa a thread principal e já não a faz parar;
 *  - por ser opaca, o sistema não junta o que ela tapa: na SHIELD, em 4K, juntar a janela e o vídeo a cada frame fazia-a
 *    engasgar assim que o canal arrancava.
 *
 * [paint] desenha (nessa thread) o segundo t: (canvas, largura, altura, t). Quando [until] for verdade deixa de desenhar e
 * fica a última imagem, até quem a mostra a tirar.
 */
@SuppressLint("ViewConstructor", "NewApi") // Só com introHasSurface.
internal class IntroSurface(
    context: Context,
    private val clock: IntroClock,
    private val until: (Float) -> Boolean,
    private val paint: (Canvas, Float, Float, Float) -> Unit,
) : SurfaceView(context), SurfaceHolder.Callback {
    private var painter: Painter? = null

    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.RGBX_8888)
        holder.addCallback(this)
        isFocusable = false
        // Com a interface em 4K, desenha-se a 1080p e o ecrã aumenta-a.
        val m = resources.displayMetrics
        if (m.widthPixels > 1920) holder.setFixedSize(1920, 1920 * m.heightPixels / m.widthPixels)
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        painter?.stop()
        painter = Painter(holder.surface, width.toFloat(), height.toFloat()).also { it.start() }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        painter?.stop()
        painter = null
    }

    private inner class Painter(private val surface: Surface, private val width: Float, private val height: Float) : Choreographer.FrameCallback {
        private val thread = HandlerThread("intro", Process.THREAD_PRIORITY_DISPLAY)

        @Volatile private var running = true

        fun start() {
            thread.start()
            Handler(thread.looper).post { Choreographer.getInstance().postFrameCallback(this) }
        }

        /** Espera que a thread largue a superfície (o sistema destrói-a a seguir). */
        fun stop() {
            running = false
            thread.quitSafely()
            if (Looper.myLooper() !== thread.looper) runCatching { thread.join(500) }
        }

        override fun doFrame(nanos: Long) {
            if (!running) return
            val t = clock.seconds(nanos)
            if (until(t)) return
            val canvas = runCatching { surface.lockHardwareCanvas() }.getOrNull()
            if (canvas != null) {
                try {
                    paint(canvas, width, height, t)
                } finally {
                    runCatching { surface.unlockCanvasAndPost(canvas) }
                }
            }
            clock.start()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }
}
