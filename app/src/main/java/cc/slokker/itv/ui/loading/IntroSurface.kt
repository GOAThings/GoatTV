package cc.slokker.itv.ui.loading

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView

/** A abertura em superfície própria ([SurfaceIntro]) precisa do Canvas acelerado numa superfície (Android 8). */
val introHasSurface: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

/**
 * A abertura de sempre (o mesmo desenho de [GoatIntro]) numa camada opaca com thread própria, para a TV:
 *  - o player a montar-se por baixo ocupa a thread principal e já não a faz parar, por isso não espera por ele no preto;
 *  - por ser opaca, o sistema não junta o que ela tapa: na SHIELD, em 4K, juntar a janela e o vídeo a cada frame fazia-a
 *    engasgar assim que o canal arrancava.
 *
 * Por baixo dela, na janela, está o logo parado do fim: quando se deixa de mexer, a camada sai sem se notar e
 * [onDone] deixa-o desvanecer (quem a mostra). [leaving]: já se está a sair (uma tecla).
 */
@RequiresApi(Build.VERSION_CODES.O)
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
        Canvas(Modifier.fillMaxSize()) { drawLogo(images, INTRO_END, intro = true) }
        if (!uncovered && !leaving) AndroidView({ IntroSurface(it, images, clock) }, Modifier.fillMaxSize())
    }
}

/** O tempo da abertura: começa com a superfície já no ecrã. */
private class IntroClock {
    @Volatile private var from = 0L

    fun start() {
        if (from == 0L) from = SystemClock.elapsedRealtimeNanos()
    }

    fun seconds(): Float = if (from == 0L) 0f else (SystemClock.elapsedRealtimeNanos() - from) / 1e9f
}

@RequiresApi(Build.VERSION_CODES.O)
private class IntroSurface(context: Context, private val images: LogoImages, private val clock: IntroClock) : SurfaceView(context), SurfaceHolder.Callback {
    private var painter: Painter? = null

    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.RGBX_8888)
        holder.addCallback(this)
        isFocusable = false
        // Com a interface em 4K, desenha-se a 1080p e o ecrã aumenta-a: o logo é uma imagem desse tamanho.
        val m = resources.displayMetrics
        if (m.widthPixels > 1920) holder.setFixedSize(1920, 1920 * m.heightPixels / m.widthPixels)
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        painter?.stop()
        painter = Painter(holder.surface, width, height).also { it.start() }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        painter?.stop()
        painter = null
    }

    private inner class Painter(private val surface: Surface, width: Int, height: Int) : Choreographer.FrameCallback {
        private val thread = HandlerThread("intro", Process.THREAD_PRIORITY_DISPLAY)
        private val size = Size(width.toFloat(), height.toFloat())
        private val scope = CanvasDrawScope()
        private val density = Density(1f)
        private var stillDrawn = false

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
            val t = clock.seconds()
            // Parado, o último frame fica: não há nada a redesenhar.
            if (!stillDrawn) {
                stillDrawn = t >= INTRO_END
                val canvas = runCatching { surface.lockHardwareCanvas() }.getOrNull()
                if (canvas != null) {
                    try {
                        scope.draw(density, LayoutDirection.Ltr, Canvas(canvas), size) { drawLogo(images, t, intro = true) }
                    } finally {
                        runCatching { surface.unlockCanvasAndPost(canvas) }
                    }
                }
                clock.start()
            }
            if (!stillDrawn) Choreographer.getInstance().postFrameCallback(this)
        }
    }
}
