package cc.slokker.itv.ui.loading

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.SurfaceView
import cc.slokker.itv.opening.OpeningTimeline
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** O que uma abertura desenha na [OpeningLayer], na thread e no contexto de GL dela. */
internal interface OpeningDrawing {
    fun setUp(gl: OpeningGl)

    /** Desenha o segundo [t], do frame que começou às [nanos], e mostra-o ([OpeningGl.show]), já ou mal esteja pronto. */
    fun draw(gl: OpeningGl, t: Double, nanos: Long)

    fun release() = Unit
}

/**
 * Uma abertura desenhada pela GPU numa camada opaca com thread própria, como a [IntroSurface]: na SHIELD, qualquer coisa que
 * se mexa por cima do vídeo fica a 40 fps, e aqui fica a 60. Por isso não se vê o canal através dela: ele desenha-se nesta
 * mesma camada, a mexer-se ([mirror]), e só no fim passa para o ecrã. Sem isso (HDR, protegido, um Android antigo) abre para
 * a fotografia dele ([photo]), ou para preto; e só depois a camada sai ([until]).
 *
 * [onReady]: já tem a cor da app no ecrã e está pronta a desenhar (na thread dela). [onFailed]: a GPU não a faz.
 */
@SuppressLint("ViewConstructor")
internal class OpeningLayer(
    context: Context,
    private val timeline: OpeningTimeline,
    private val clock: IntroClock,
    private val photo: () -> OpeningPhoto?,
    private val mirror: OpeningMirror?,
    private val drawing: OpeningDrawing,
    private val until: (Double) -> Boolean,
    private val onReady: () -> Unit,
    private val onFailed: () -> Unit,
) : SurfaceView(context), SurfaceHolder.Callback {
    private var gl: OpeningGl? = null

    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.RGBX_8888)
        holder.addCallback(this)
        isFocusable = false
        val m = resources.displayMetrics
        if (m.widthPixels > 1920) holder.setFixedSize(1920, 1920 * m.heightPixels / m.widthPixels)
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        gl?.stop()
        gl = OpeningGl(this, holder.surface, width, height, timeline, clock, photo, mirror, drawing, until, onReady, onFailed).also { it.start() }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        gl?.stop()
        gl = null
    }
}

/** A thread e o contexto de GL da [OpeningLayer], e o canal dentro dela. */
internal class OpeningGl(
    private val view: SurfaceView,
    private val target: Surface,
    val width: Int,
    val height: Int,
    private val timeline: OpeningTimeline,
    private val clock: IntroClock,
    private val photo: () -> OpeningPhoto?,
    private val mirror: OpeningMirror?,
    private val drawing: OpeningDrawing,
    private val until: (Double) -> Boolean,
    private val onReady: () -> Unit,
    private val onFailed: () -> Unit,
) : Choreographer.FrameCallback {
    private val thread = HandlerThread("intro", Process.THREAD_PRIORITY_DISPLAY)
    lateinit var handler: Handler
        private set
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE

    /** O GL lê-o a cada desenho: tem de viver tanto como a thread. */
    private var corners: FloatBuffer? = null

    /** A fotografia vai para a GPU uma imagem por frame: 0 por mandar, 1 já o canal, 2 já tudo. */
    private var sent = 0
    /** Há mesmo uma fotografia do canal (não se mexe). */
    private var still = false
    private val place = FloatArray(4)

    // As imagens do canal, copiadas mal chegam (o descodificador só guarda a última), cada uma com a hora de se ver.
    private lateinit var take: Program
    private val frames = IntArray(FRAMES)
    private val targets = IntArray(FRAMES)
    private val times = LongArray(FRAMES)
    private var next = 0
    private var shown = -1
    private val turn = FloatArray(16)
    /** Já se vai ver o canal: antes disso não vale a pena copiar as imagens dele. */
    private var following = false
    /** O que lá está de antes disso. */
    private var waiting: SurfaceTexture? = null
    private var attached = false

    @Volatile var running = true
        private set

    fun start() {
        thread.start()
        handler = Handler(thread.looper)
        handler.post {
            try {
                setUp()
                onReady()
                Choreographer.getInstance().postFrameCallback(this)
            } catch (e: Exception) {
                Log.w("GoatTV", "opening picture: ${e.message}")
                running = false
                onFailed()
            }
        }
    }

    /** Espera que a thread largue a superfície (o sistema destrói-a a seguir). */
    fun stop() {
        running = false
        handler.post {
            if (attached) runCatching {
                mirror?.texture?.setOnFrameAvailableListener(null)
                mirror?.texture?.detachFromGLContext()
            }
            attached = false
            runCatching { drawing.release() }
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglReleaseThread()
            }
            thread.quit()
        }
        runCatching { thread.join(500) }
    }

    override fun doFrame(nanos: Long) {
        if (!running) return
        val t = clock.seconds(nanos).toDouble()
        if (mirror != null && timeline.photo && !timeline.covers(t) && mirror.landedAt != 0L && nanos >= mirror.landedAt - hideAhead && hide()) {
            mirror.shown(nanos)
            running = false
            return
        }
        // Fica a última imagem, até quem a mostra a tirar.
        if (until(t)) return
        timeline.step(t)
        drawing.draw(this, t, nanos)
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun show() {
        EGL14.eglSwapBuffers(display, surface)
    }

    /** Desenha [program] a encher [w]×[h] (o ecrã, ou o sítio que estiver ligado). */
    fun draw(program: Program, w: Int, h: Int) {
        GLES20.glUseProgram(program.id)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUniform2f(program.at("size"), w.toFloat(), h.toFloat())
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
    }

    /**
     * O canal vai ver-se daqui a pouco, ou já se vê: guarda as imagens dele, e manda para a GPU o que falta. true se há o
     * que mostrar em [t]; [program] (com [CHANNEL_GLSL]) fica com ele, no sítio e com o tamanho do momento.
     */
    fun channel(program: Program, t: Double, nanos: Long): Boolean {
        if (!following) {
            following = true
            waiting?.let(::keep)
        }
        send()
        pick(nanos)
        val there = sent == 2 && (shown >= 0 || still)
        GLES20.glUseProgram(program.id)
        GLES20.glUniform1f(program.at("photo"), if (there) 1f else 0f)
        GLES20.glUniform4fv(program.at("place"), 1, place, 0)
        GLES20.glUniform1f(program.at("zoom"), timeline.photoZoom(t).toFloat())
        GLES20.glUniform1f(program.at("rest"), timeline.photoRest(t).toFloat())
        return there
    }

    /**
     * Quanto depois do início de um frame se vê o que se pede nele: o ecrã muda no primeiro ciclo a seguir ao prazo do
     * sistema. A camada sai no mesmo ciclo em que aparece a primeira imagem do canal: antes via-se o vazio, e depois o
     * sistema tinha de juntar as duas (na SHIELD, em 4K, não chega a tempo).
     */
    private val hideAhead: Long by lazy {
        val screen = view.display ?: return@lazy 0L
        val cycle = (1e9 / screen.refreshRate).toLong()
        val offset = screen.appVsyncOffsetNanos
        val ready = offset + HIDE_TAKES + screen.presentationDeadlineNanos
        val seen = (ready + cycle - 1) / cycle * cycle - offset
        Log.i("GoatTV", "opening: a change shows ${seen / 1000} us later (cycle ${cycle / 1000}, offset ${offset / 1000}, deadline ${screen.presentationDeadlineNanos / 1000})")
        (seen - HIDE_TAKES).coerceIn(0L, 50_000_000L)
    }

    /**
     * Tira a camada do ecrã já, daqui: à espera da thread principal (que nessa altura volta a montar o ecrã de baixo,
     * 56 ms na SHIELD), a última imagem ficava parada e a GPU desenhava as duas coisas ao mesmo tempo.
     */
    @SuppressLint("NewApi") // O canal só se desenha aqui com OpeningMirror.supported (Android 10).
    private fun hide(): Boolean = runCatching {
        SurfaceControl.Transaction().use { it.setVisibility(view.surfaceControl, false).apply() }
    }.isSuccess

    /** O canal acabou de mandar uma imagem: guarda-se, com a hora dela. */
    private fun receive(texture: SurfaceTexture) {
        if (!running) return
        try {
            update(texture, CHANNEL)
            if (following) keep(texture) else waiting = texture
        } catch (e: Exception) {
            Log.w("GoatTV", "opening channel: ${e.message}")
        }
    }

    /** A imagem mais nova de [texture], na unidade [unit] (a que estiver ativa é que fica com ela). */
    fun update(texture: SurfaceTexture, unit: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        texture.updateTexImage()
    }

    private fun keep(texture: SurfaceTexture) {
        texture.getTransformMatrix(turn)
        val now = System.nanoTime()
        // A primeira vem com a hora do vídeo, não a do relógio.
        times[next] = texture.timestamp.takeIf { it in now - 1_000_000_000L..now + 1_000_000_000L } ?: now
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targets[next])
        GLES20.glUseProgram(take.id)
        GLES20.glUniformMatrix4fv(take.at("turn"), 1, false, turn, 0)
        draw(take, FRAME_WIDTH, FRAME_HEIGHT)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        next = (next + 1) % FRAMES
    }

    /** A imagem do canal que cabe a este frame: a mais nova cuja hora já chegou quando ele se vir. */
    private fun pick(nanos: Long) {
        val due = nanos + SEEN_AFTER
        var best = -1
        for (i in 0 until FRAMES) if (times[i] in 1..due && (best < 0 || times[i] > times[best])) best = i
        if (best >= 0) shown = best
        if (shown < 0) return
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + VIDEO)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, frames[shown])
    }

    private fun send() {
        if (sent == 2 || !timeline.photo) return
        val shot = photo() ?: return
        if (sent++ == 0) {
            if (shot.video != null) {
                texture(VIDEO, shot.video)
                still = true
            }
            // Onde está o canal na camada (que tem 1920 de largura nas contas).
            val p = shot.place
            place[0] = p.left.toFloat()
            place[1] = p.top.toFloat()
            place[2] = p.width().toFloat()
            place[3] = p.height().toFloat()
        } else {
            texture(WINDOW, shot.window ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
        }
    }

    fun texture(unit: Int, bitmap: Bitmap) {
        texture(unit, GLES20.GL_LINEAR, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
    }

    fun texture(unit: Int, filter: Int, wrap: Int): Int = texture(unit, GLES20.GL_TEXTURE_2D, filter, wrap)

    private fun texture(unit: Int, kind: Int, filter: Int, wrap: Int): Int {
        val id = name()
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(kind, id)
        look(kind, filter, wrap)
        return id
    }

    private fun name(): Int = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]

    private fun look(kind: Int, filter: Int, wrap: Int) {
        for (k in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(kind, k, filter)
        for (k in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(kind, k, wrap)
    }

    /** Uma textura que outro (um descodificador, um Canvas) enche. */
    fun external(unit: Int): Int = texture(unit, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_LINEAR, GLES20.GL_CLAMP_TO_EDGE)

    private fun attach(mirror: OpeningMirror) {
        take = Program(TAKE)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        for (i in 0 until FRAMES) {
            frames[i] = texture(VIDEO, GLES20.GL_LINEAR, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, FRAME_WIDTH, FRAME_HEIGHT, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            targets[i] = target(frames[i])
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + CHANNEL)
        mirror.texture.attachToGLContext(name())
        attached = true
        look(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_LINEAR, GLES20.GL_CLAMP_TO_EDGE)
        mirror.texture.setOnFrameAvailableListener(::receive, handler)
        // O que já lá estiver (o canal pode chegar antes disto), até à mais nova.
        repeat(FIRST_FRAMES) { mirror.texture.updateTexImage() }
        if (mirror.texture.timestamp != 0L) waiting = mirror.texture
    }

    /** Um sítio fora do ecrã onde desenhar, que é a imagem [picture]. */
    fun target(picture: Int): Int {
        val id = IntArray(1)
        GLES20.glGenFramebuffers(1, id, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, id[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, picture, 0)
        check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE) { "no framebuffer" }
        return id[0]
    }

    private fun setUp() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) { "no EGL" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val want = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, want, 0, configs, 0, 1, count, 0) && count[0] > 0) { "no ES 2 config" }
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "no ES 2 context" }
        surface = EGL14.eglCreateWindowSurface(display, configs[0], target, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "surface ${EGL14.eglGetError()}" }
        // Já a cor da app a arrancar: compilar demora uns ms, e o que está por baixo ainda se está a montar.
        val c = OpeningPainter.START
        GLES20.glClearColor((c shr 16 and 0xFF) / 255f, (c shr 8 and 0xFF) / 255f, (c and 0xFF) / 255f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        show()

        // Um triângulo que cobre o ecrã.
        corners = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f)).apply { position(0) }
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, corners)
        GLES20.glDisable(GLES20.GL_BLEND)
        if (mirror != null && !mirror.landing) attach(mirror)
        drawing.setUp(this)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    /** Um fragment shader, no ecrã inteiro. [units]: as texturas dele, além das do canal. */
    class Program(fragment: String, units: Map<String, Int> = emptyMap()) {
        val id: Int = GLES20.glCreateProgram()
        private val places = HashMap<String, Int>()

        init {
            GLES20.glAttachShader(id, shader(GLES20.GL_VERTEX_SHADER, VERTEX))
            GLES20.glAttachShader(id, shader(GLES20.GL_FRAGMENT_SHADER, fragment))
            GLES20.glBindAttribLocation(id, 0, "at")
            GLES20.glLinkProgram(id)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0)
            check(ok[0] == 1) { GLES20.glGetProgramInfoLog(id) }
            GLES20.glUseProgram(id)
            for ((name, unit) in units + mapOf("video" to VIDEO, "window" to WINDOW, "channel" to CHANNEL)) GLES20.glUniform1i(at(name), unit)
        }

        fun at(name: String): Int = places.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }

        private fun shader(type: Int, source: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, source)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] == 1) { GLES20.glGetShaderInfoLog(s) }
            return s
        }
    }

    companion object {
        // As unidades de textura do canal; as de cada desenho são outras.
        private const val VIDEO = 3
        private const val WINDOW = 4
        private const val CHANNEL = 5

        /** O canal dentro da abertura: quantas imagens se guardam (chegam até 50 ms antes da hora), e o tamanho delas. */
        private const val FRAMES = 4
        private const val FIRST_FRAMES = 8
        private const val FRAME_WIDTH = 1920
        private const val FRAME_HEIGHT = 1080

        /** Um frame vê-se cerca de dois depois de se começar a desenhar. */
        private const val SEEN_AFTER = 33_000_000L

        /** Pedir para a camada sair demora menos do que isto; serve também de folga. */
        private const val HIDE_TAKES = 1_500_000L

        private const val VERTEX = """attribute vec2 at;
void main() { gl_Position = vec4(at, 0.0, 1.0); }"""

        /** Uma imagem do descodificador, com a de cima da imagem em cima da textura (como uma fotografia). */
        private const val TAKE = """#extension GL_OES_EGL_image_external : require
precision highp float;
uniform vec2 size;
uniform mat4 turn;
uniform samplerExternalOES channel;
void main() {
  vec2 at = gl_FragCoord.xy / size;
  gl_FragColor = vec4(texture2D(channel, (turn * vec4(at.x, 1.0 - at.y, 0.0, 1.0)).xy).rgb, 1.0);
}"""

        /**
         * O canal e o resto da janela por cima dele, no ponto [full] do ecrã com 1920 de largura; [middle] é metade da altura
         * dele nessas contas. Os números são os de [channel].
         */
        const val CHANNEL_GLSL = """uniform sampler2D video;
uniform sampler2D window;
uniform vec4 place;
uniform float photo, zoom, rest;
vec3 channelAt(vec2 full, float middle) {
  if (photo < 0.5) return vec3(0.0);
  vec2 at = ((full - vec2(960.0, middle)) / zoom + vec2(960.0, middle) - place.xy) / place.zw;
  vec3 c = at.x >= 0.0 && at.x <= 1.0 && at.y >= 0.0 && at.y <= 1.0 ? texture2D(video, at).rgb : vec3(0.0);
  vec4 over = texture2D(window, full / vec2(1920.0, 2.0 * middle)) * rest;
  return over.rgb + c * (1.0 - over.a);
}
"""
    }
}
