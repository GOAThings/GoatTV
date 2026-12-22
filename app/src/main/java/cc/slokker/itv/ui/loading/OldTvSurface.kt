package cc.slokker.itv.ui.loading

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import cc.slokker.itv.R
import cc.slokker.itv.opening.OldTv
import cc.slokker.itv.opening.OpeningTimeline
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * A abertura "TV antiga" ([OldTv]), desenhada pela GPU numa camada opaca com thread própria, como a das outras
 * ([IntroSurface]): na SHIELD, qualquer coisa que se mexa por cima do vídeo fica a 40 fps, e aqui fica a 60. Por isso a
 * chuva não se desfaz por cima do canal ao vivo: o canal desenha-se nesta mesma camada ([mirror]) e só no fim passa para o
 * ecrã. Sem isso (HDR, protegido), desfaz-se para a fotografia dele ([photo]), ou para preto sem ela; e só depois a camada
 * sai ([until]).
 *
 * [onReady]: já tem a cor da app no ecrã e está pronta a desenhar (na thread dela). [onFailed]: a GPU não a faz.
 */
@SuppressLint("ViewConstructor")
internal class OldTvSurface(
    context: Context,
    private val timeline: OpeningTimeline,
    private val clock: IntroClock,
    private val photo: () -> OpeningPhoto?,
    private val mirror: OpeningMirror?,
    private val until: (Double) -> Boolean,
    private val onReady: () -> Unit,
    private val onFailed: () -> Unit,
) : SurfaceView(context), SurfaceHolder.Callback {
    private var renderer: Renderer? = null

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
        renderer?.stop()
        renderer = Renderer(resources, holder.surface, width, height).also { it.start() }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        renderer?.stop()
        renderer = null
    }

    private inner class Renderer(private val resources: Resources, private val target: Surface, private val width: Int, private val height: Int) : Choreographer.FrameCallback {
        private val thread = HandlerThread("intro", Process.THREAD_PRIORITY_DISPLAY)
        private lateinit var handler: Handler
        private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var context: EGLContext = EGL14.EGL_NO_CONTEXT
        private var surface: EGLSurface = EGL14.EGL_NO_SURFACE

        /** O GL lê-o a cada desenho: tem de viver tanto como a thread. */
        private var corners: FloatBuffer? = null
        /** O logo e as letras: as contas pesadas, a 720p e aumentadas. */
        private lateinit var logo: Program
        /** Só chuva, com o canal por trás: leve, à resolução da camada (a do canal que vem a seguir). */
        private lateinit var rain: Program
        private lateinit var copy: Program
        private var small = 0
        private val smallHeight = SMALL_WIDTH * height / width

        /** A fotografia vai para a GPU uma imagem por frame: 0 por mandar, 1 já o canal, 2 já tudo. */
        private var sent = 0
        /** Há mesmo uma fotografia do canal (não se mexe). */
        private var still = false

        // As imagens do canal, copiadas mal chegam (o descodificador só guarda a última), cada uma com a hora de se ver.
        private lateinit var take: Program
        private val frames = IntArray(FRAMES)
        private val targets = IntArray(FRAMES)
        private val times = LongArray(FRAMES)
        private var next = 0
        private var shown = -1
        private val turn = FloatArray(16)
        /** O logo já não se vê: antes disso não vale a pena copiar as imagens do canal. */
        private var raining = false
        /** O que lá está de antes disso. */
        private var waiting: SurfaceTexture? = null

        private var attached = false

        @Volatile private var running = true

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
                return
            }
            // Fica a última imagem, até quem a mostra a tirar.
            if (until(t)) return
            timeline.step(t)
            val f = timeline.frame(t)
            if (f[OldTv.F_LOGO] > 0f) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, small)
                draw(logo, f, SMALL_WIDTH, smallHeight)
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                draw(copy, null, width, height)
            } else {
                if (!raining) {
                    raining = true
                    waiting?.let(::keep)
                }
                send()
                pick(nanos)
                GLES20.glUseProgram(rain.id)
                GLES20.glUniform1f(rain.at("photo"), if (sent == 2 && (shown >= 0 || still)) 1f else 0f)
                GLES20.glUniform1f(rain.at("zoom"), timeline.photoZoom(t).toFloat())
                GLES20.glUniform1f(rain.at("rest"), timeline.photoRest(t).toFloat())
                draw(rain, f, width, height)
            }
            EGL14.eglSwapBuffers(display, surface)
            Choreographer.getInstance().postFrameCallback(this)
        }

        /**
         * Quanto depois do início de um frame se vê o que se pede nele: o ecrã muda no primeiro ciclo a seguir ao prazo do
         * sistema. A camada sai no mesmo ciclo em que aparece a primeira imagem do canal: antes via-se o vazio, e depois o
         * sistema tinha de juntar as duas (na SHIELD, em 4K, não chega a tempo).
         */
        private val hideAhead: Long by lazy {
            val screen = this@OldTvSurface.display ?: return@lazy 0L
            val cycle = (1e9 / screen.refreshRate).toLong()
            val offset = screen.appVsyncOffsetNanos
            val ready = offset + HIDE_TAKES + screen.presentationDeadlineNanos
            val seen = (ready + cycle - 1) / cycle * cycle - offset
            Log.i("GoatTV", "opening: a change shows ${seen / 1000} us later (cycle ${cycle / 1000}, offset ${offset / 1000}, deadline ${screen.presentationDeadlineNanos / 1000})")
            (seen - HIDE_TAKES).coerceIn(0L, 50_000_000L)
        }

        /**
         * Tira a camada do ecrã já, daqui: à espera da thread principal (que nessa altura volta a montar o ecrã de baixo,
         * 56 ms na SHIELD), a última imagem ficava parada e a GPU desenhava as duas coisas ao mesmo tempo. false antes do
         * Android 10: sai quando a janela a tirar.
         */
        private fun hide(): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
            return runCatching {
                SurfaceControl.Transaction().use { it.setVisibility(surfaceControl, false).apply() }
            }.isSuccess
        }

        private fun draw(program: Program, frame: FloatArray?, w: Int, h: Int) {
            GLES20.glUseProgram(program.id)
            GLES20.glViewport(0, 0, w, h)
            GLES20.glUniform2f(program.at("size"), w.toFloat(), h.toFloat())
            if (frame != null) GLES20.glUniform1fv(program.at("F"), OldTv.FRAME_SIZE, frame, 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        }

        /** O canal acabou de mandar uma imagem: guarda-se, com a hora dela. */
        private fun receive(texture: SurfaceTexture) {
            if (!running) return
            try {
                texture.updateTexImage()
                if (raining) keep(texture) else waiting = texture
            } catch (e: Exception) {
                Log.w("GoatTV", "opening channel: ${e.message}")
            }
        }

        private fun keep(texture: SurfaceTexture) {
            texture.getTransformMatrix(turn)
            val now = System.nanoTime()
            // A primeira vem com a hora do vídeo, não a do relógio.
            times[next] = texture.timestamp.takeIf { it in now - 1_000_000_000L..now + 1_000_000_000L } ?: now
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targets[next])
            GLES20.glUseProgram(take.id)
            GLES20.glUniformMatrix4fv(take.at("turn"), 1, false, turn, 0)
            draw(take, null, FRAME_WIDTH, FRAME_HEIGHT)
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
                GLES20.glUseProgram(rain.id)
                GLES20.glUniform4f(rain.at("place"), p.left.toFloat(), p.top.toFloat(), p.width().toFloat(), p.height().toFloat())
            } else {
                texture(WINDOW, shot.window ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
            }
        }

        private fun texture(unit: Int, bitmap: Bitmap) {
            newTexture(unit, GLES20.GL_LINEAR, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        }

        private fun newTexture(unit: Int, filter: Int, wrap: Int): Int {
            val id = IntArray(1)
            GLES20.glGenTextures(1, id, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
            for (k in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, filter)
            for (k in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, wrap)
            return id[0]
        }

        private fun attach(mirror: OpeningMirror) {
            take = Program(TAKE)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            for (i in 0 until FRAMES) {
                frames[i] = newTexture(VIDEO, GLES20.GL_LINEAR, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, FRAME_WIDTH, FRAME_HEIGHT, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
                targets[i] = target(frames[i])
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            }
            val id = IntArray(1)
            GLES20.glGenTextures(1, id, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + CHANNEL)
            mirror.texture.attachToGLContext(id[0])
            attached = true
            for (k in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, GLES20.GL_LINEAR)
            for (k in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, GLES20.GL_CLAMP_TO_EDGE)
            mirror.texture.setOnFrameAvailableListener(::receive, handler)
            // O que já lá estiver (o canal pode chegar antes disto), até à mais nova.
            repeat(FIRST_FRAMES) { mirror.texture.updateTexImage() }
            if (mirror.texture.timestamp != 0L) waiting = mirror.texture
        }

        /** Um sítio fora do ecrã onde desenhar, que é a imagem [picture]. */
        private fun target(picture: Int): Int {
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
            EGL14.eglSwapBuffers(display, surface)

            logo = Program(COMMON + LOGO)
            rain = Program(COMMON + RAIN)
            copy = Program(COPY)
            // Um triângulo que cobre o ecrã.
            corners = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f)).apply { position(0) }
            GLES20.glEnableVertexAttribArray(0)
            GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, corners)
            GLES20.glDisable(GLES20.GL_BLEND)

            val letters = BitmapFactory.decodeResource(resources, R.drawable.opening_letters, BitmapFactory.Options().apply { inScaled = false })
            texture(LETTERS, letters)
            letters.recycle()
            newTexture(NOISE, GLES20.GL_NEAREST, GLES20.GL_REPEAT)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, NOISE_SIZE, NOISE_SIZE, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE,
                ByteBuffer.wrap(kotlin.random.Random(7).nextBytes(NOISE_SIZE * NOISE_SIZE * 4)),
            )
            val picture = newTexture(SMALL, GLES20.GL_LINEAR, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, SMALL_WIDTH, smallHeight, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            small = target(picture)
            if (mirror != null && !mirror.landing) attach(mirror)
            // A primeira vez de cada programa a GPU prepara-o: faz-se já aqui, sem se ver.
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, small)
            val f = timeline.frame(0.0)
            for (p in arrayOf(logo, rain)) draw(p, f, 8, 8)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }
    }

    private class Program(fragment: String) {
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
            for ((name, unit) in listOf("letters" to LETTERS, "noise" to NOISE, "picture" to SMALL, "video" to VIDEO, "window" to WINDOW, "channel" to CHANNEL)) GLES20.glUniform1i(at(name), unit)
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

    private companion object {
        const val SMALL_WIDTH = 1280
        const val NOISE_SIZE = 512

        // As unidades de textura.
        const val LETTERS = 0
        const val NOISE = 1
        const val SMALL = 2
        const val VIDEO = 3
        const val WINDOW = 4
        const val CHANNEL = 5

        /** O canal dentro da abertura: quantas imagens se guardam (chegam até 50 ms antes da hora), e o tamanho delas. */
        const val FRAMES = 4
        const val FIRST_FRAMES = 8
        const val FRAME_WIDTH = 1920
        const val FRAME_HEIGHT = 1080

        /** Um frame vê-se cerca de dois depois de se começar a desenhar. */
        const val SEEN_AFTER = 33_000_000L

        /** Pedir para a camada sair demora menos do que isto; serve também de folga. */
        const val HIDE_TAKES = 1_500_000L

        const val VERTEX = """attribute vec2 at;
void main() { gl_Position = vec4(at, 0.0, 1.0); }"""

        const val COPY = """precision mediump float;
uniform highp vec2 size;
uniform sampler2D picture;
void main() { gl_FragColor = vec4(texture2D(picture, gl_FragCoord.xy / size).rgb, 1.0); }"""

        /** Uma imagem do descodificador, com a de cima da imagem em cima da textura (como uma fotografia). */
        const val TAKE = """#extension GL_OES_EGL_image_external : require
precision highp float;
uniform vec2 size;
uniform mat4 turn;
uniform samplerExternalOES channel;
void main() {
  vec2 at = gl_FragCoord.xy / size;
  gl_FragColor = vec4(texture2D(channel, (turn * vec4(at.x, 1.0 - at.y, 0.0, 1.0)).xy).rgb, 1.0);
}"""

        /**
         * F são os números de [OldTv.frame], pela mesma ordem, e o desenho é em coordenadas de 1920×1080. O da Apple TV
         * (OldTv.metal) é uma cópia deste: mudar os dois. Aqui, a chuva: st é a cor dela; o resto é o que a TV antiga faz
         * à imagem (a barra escura que desce, as linhas, os cantos do tubo).
         */
        const val COMMON = """precision highp float;
precision highp int;
uniform float F[35];
uniform vec2 size;
uniform sampler2D letters;
uniform sampler2D noise;
vec2 p, cell;
vec3 st;
vec4 grain;
float shade, scan, tube;
float sm(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// O acaso já feito (uma imagem de 512×512): calculá-lo em cada ponto era o mais caro. Cada imagem da chuva começa noutro sítio.
vec4 dice(vec2 at) { return texture2D(noise, (at + 0.5 + floor(vec2(F[4] * 173.0, F[4] * 97.0))) / 512.0); }
void rainAt() {
  float crt = F[9];
  vec2 c0 = (p - vec2(960.0, 540.0)) / vec2(960.0, 540.0);
  vec2 b = c0 * (1.0 + crt * 0.05 * dot(c0.yx, c0.yx)), q = b * vec2(960.0, 540.0) / F[5];
  if (crt > 0.0) { vec4 r = dice(vec2(floor(q.y / 26.0), 9.0)); q.x += step(0.93, r.x) * (r.y - 0.5) * 60.0 * crt; }
  cell = floor(q / vec2(4.5, 3.0));
  grain = dice(cell);
  float n = grain.x, row = dice(vec2(cell.y, 131.0)).z, big = dice(floor(q / vec2(90.0, 24.0)) + 60.0).w;
  float s = n * n * (0.80 + 0.36 * row) * (0.86 + 0.22 * big);
  float bar = fract((q.y + 540.0) / 1080.0 * 0.9 + F[6]);
  shade = 1.0 - crt * 0.55 * sm(0.0, 0.06, bar) * (1.0 - sm(0.16, 0.24, bar));
  s = s * shade + crt * 0.10 * sm(0.24, 0.27, bar) * (1.0 - sm(0.27, 0.42, bar));
  scan = 1.0 - crt * 0.22 * step(0.5, fract(p.y / 3.0));
  vec2 e = abs(b) / F[7] - vec2(0.955, 0.935);
  tube = mix(1.0, 1.0 - sm(-0.03, 0.035, length(max(e + 0.10, 0.0)) - 0.10), crt);
  s *= scan * 1.38 * (1.0 - 0.36 * dot(c0, c0));
  st = min(mix(max(s, 0.0) * vec3(0.90, 0.97, 1.08), vec3(0.93, 0.97, 1.0), F[32]) * tube, vec3(1.0));
}
"""

        /** A chuva a encher o ecrã, e o canal a aparecer grão a grão por trás dela; sem canal, a TV a desligar-se. */
        const val RAIN = """uniform sampler2D video;
uniform sampler2D window;
uniform vec4 place;
uniform float photo, zoom, rest;
void main() {
  p = vec2(gl_FragCoord.x, size.y - gl_FragCoord.y) * (1920.0 / size.x);
  float middle = size.y * 960.0 / size.x;
  vec2 full = p;
  // Num ecrã que não seja 16:9, a chuva estica.
  p.y *= 540.0 / middle;
  if (abs(p.x - 960.0) > F[30] || abs(p.y - 540.0) > F[31]) { gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0); return; }
  rainAt();
  float tune = F[8];
  vec3 c = st;
  if (tune > 0.0) {
    float n3 = mix(grain.y, dice(vec2(cell.y, 57.0)).w, 0.38);
    float keep = 1.0 - sm(n3 - 0.04, n3 + 0.04, tune * 1.1 - 0.05);
    vec3 behind = vec3(0.0);
    if (photo > 0.5) {
      vec2 at = ((full - vec2(960.0, middle)) / zoom + vec2(960.0, middle) - place.xy) / place.zw;
      if (at.x >= 0.0 && at.x <= 1.0 && at.y >= 0.0 && at.y <= 1.0) behind = texture2D(video, at).rgb;
      vec4 over = texture2D(window, full / vec2(1920.0, 2.0 * middle)) * rest;
      behind = over.rgb + behind * (1.0 - over.a);
    }
    c = st * keep + behind * (1.0 - keep) * shade * scan * tube;
  }
  gl_FragColor = vec4(c, 1.0);
}"""

        /** O logo de fitas a dobrar-se, as letras a passarem a chuva e a câmara a entrar no T. */
        const val LOGO = """vec3 brand(vec2 p) {
  float x = clamp((p.x - 631.5) / 663.0, 0.0, 1.0), y = clamp((p.y - 408.0) / 406.0, 0.0, 1.0);
  vec3 c = x < 0.5 ? mix(vec3(0.2745, 0.702, 0.9725), vec3(0.3529, 0.651, 0.9725), x * 2.0) : mix(vec3(0.3529, 0.651, 0.9725), vec3(0.4784, 0.5765, 0.9725), x * 2.0 - 1.0);
  c = mix(c, vec3(1.0), 0.28 * (1.0 - min(1.0, y / 0.6)));
  return mix(c, vec3(1.0), y < 0.46 ? mix(0.42, 0.16, y / 0.46) : 0.16 * (1.0 - clamp((y - 0.46) / 0.01, 0.0, 1.0)));
}
float edge(vec2 p, vec2 a, vec2 b, inout float d) {
  vec2 e = b - a, w = p - a, q = w - e * clamp(dot(w, e) / dot(e, e), 0.0, 1.0);
  d = min(d, dot(q, q));
  bvec3 c = bvec3(p.y >= a.y, p.y < b.y, e.x * w.y > e.y * w.x);
  return all(c) || all(not(c)) ? -1.0 : 1.0;
}
float sdT(vec2 p) {
  float d = 1e12, s = 1.0;
  s *= edge(p, vec2(631.5, 448.5), vec2(631.5, 511.5), d); s *= edge(p, vec2(921.0, 448.5), vec2(631.5, 448.5), d);
  s *= edge(p, vec2(921.0, 511.5), vec2(921.0, 448.5), d); s *= edge(p, vec2(814.5, 511.5), vec2(921.0, 511.5), d);
  s *= edge(p, vec2(814.5, 780.0), vec2(814.5, 511.5), d); s *= edge(p, vec2(736.5, 780.0), vec2(814.5, 780.0), d);
  s *= edge(p, vec2(736.5, 511.5), vec2(736.5, 780.0), d); s *= edge(p, vec2(631.5, 511.5), vec2(736.5, 511.5), d);
  return s * sqrt(d);
}
float sdV(vec2 p) {
  float d = 1e12, s = 1.0;
  s *= edge(p, vec2(933.0, 448.5), vec2(1075.5, 780.0), d); s *= edge(p, vec2(1017.0, 448.5), vec2(933.0, 448.5), d);
  s *= edge(p, vec2(1116.5, 681.0), vec2(1017.0, 448.5), d); s *= edge(p, vec2(1216.5, 448.5), vec2(1116.5, 681.0), d);
  s *= edge(p, vec2(1294.5, 448.5), vec2(1216.5, 448.5), d); s *= edge(p, vec2(1152.0, 780.0), vec2(1294.5, 448.5), d);
  s *= edge(p, vec2(1075.5, 780.0), vec2(1152.0, 780.0), d);
  return s * sqrt(d);
}
// Um de quatro números (o GLSL do ES 2 não deixa escolher num uniform com um índice calculado).
float pick(vec4 v, float i) { return i < 0.5 ? v.x : i < 1.5 ? v.y : i < 2.5 ? v.z : v.w; }
float txt(vec2 p) {
  vec2 o = vec2(590.0, 236.0), s = vec2(746.0, 190.0), q = clamp(p, o + 0.5, o + s - 0.5);
  vec2 v = texture2D(letters, (q - o) / s).rg;
  float near = (v.r - 0.5) * 16.0, far = v.g * 255.0 - 32.0;
  return mix(near, far, sm(5.0, 7.0, abs(near))) + length(p - q);
}
vec3 shadeOf(vec3 c, vec2 p, vec2 a, vec2 b, float k) { vec2 d = b - a; return mix(c, vec3(0.0078, 0.0235, 0.1098), k * (1.0 - clamp(dot(p - a, d) / dot(d, d), 0.0, 1.0))); }
void over(inout vec4 c, vec3 rgb, float a) { c = vec4(rgb, 1.0) * a + c * (1.0 - a); }
float cov(float d, float px) { return clamp(d / px + 0.5, 0.0, 1.0); }
vec4 ribbons(vec2 p, float px) {
  vec4 c = vec4(0.0);
  vec3 b = brand(p);
  float k = (p.y - 448.5) / 331.5, top = p.y - 448.5, bottom = 780.0 - p.y;
  over(c, shadeOf(b, p, vec2(0.0, 511.0), vec2(0.0, 600.0), 0.62), cov(min(min(min(p.x - 736.5, 814.5 - p.x), top), min(bottom, 440.0 + 350.0 * F[18] - p.y)), px));
  over(c, b, cov(min(min(min(p.x - 631.5, 921.0 - p.x), top), min(511.5 - p.y, 625.0 + 300.0 * F[19] - p.x)), px));
  over(c, shadeOf(b, p, vec2(1150.0, 800.0), vec2(1040.0, 590.0), 0.72),
    cov(min(min((p.x - 933.0 - 142.5 * k) * 0.92, (1017.0 + 140.0 * k - p.x) * 0.92), min(min(top, bottom), 440.0 + 350.0 * F[20] - p.y)), px));
  over(c, shadeOf(b, p, vec2(1085.0, 800.0), vec2(1150.0, 640.0), 0.30),
    cov(min(min((p.x - 1216.5 + 142.5 * k) * 0.92, (1294.5 - 142.5 * k - p.x) * 0.92), min(min(top, bottom), p.y - 786.0 + 350.0 * F[21])), px));
  if (p.y < 440.0) {
    float i = clamp(floor((p.x - 631.5) / 165.75), 0.0, 3.0), a = pick(vec4(F[26], F[27], F[28], F[29]), i);
    if (a > 0.0) over(c, vec3(0.957, 0.969, 1.0), cov(-txt(p - vec2(0.0, pick(vec4(F[22], F[23], F[24], F[25]), i))), px) * a);
  }
  return c;
}
void main() {
  p = vec2(gl_FragCoord.x, size.y - gl_FragCoord.y) * vec2(1920.0, 1080.0) / size;
  float Z = F[2], px = 1.0 / Z * 1920.0 / size.x;
  vec2 w = (p - vec2(F[0], F[1])) / Z + vec2(775.5, 560.0);
  vec3 night = vec3(0.0431, 0.0627, 0.1255) * (1.0 - F[34]);
  // Longe das letras não há contas a fazer.
  vec2 far = max(vec2(590.0, 236.0) - w, w - vec2(1336.0, 800.0));
  if (max(far.x, far.y) > F[3] + 2.0) { gl_FragColor = vec4(night, 1.0); return; }
  rainAt();
  float dt = sdT(w), dv = sdV(w), dg = txt(w), d = min(min(dt, dv), dg);
  float on = dg < min(dt, dv) ? pick(vec4(F[14], F[15], F[16], F[17]), clamp(floor((w.x - 631.5) / 165.75), 0.0, 3.0)) : (dt < dv ? F[12] : F[13]);
  vec4 rib = ribbons(w, px);
  float lum = dot(rib.rgb, vec3(0.3, 0.5, 0.2)) / max(rib.a, 0.01);
  float fold = mix(1.0, 0.50 + 0.72 * lum, rib.a * F[11]);
  vec3 lit = min(st * 1.36 * fold, vec3(1.0)) * sm(0.7, -0.7, (d - F[3]) * Z);
  gl_FragColor = vec4(mix(rib.rgb + night * (1.0 - rib.a), lit, on), 1.0);
}"""
    }
}
