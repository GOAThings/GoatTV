package cc.slokker.itv.ui.loading

import android.content.Context
import android.content.res.Resources
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import cc.slokker.itv.R
import cc.slokker.itv.opening.OpeningTimeline
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * A imagem da abertura "TV antiga", em duas superfícies com o mesmo desenho:
 *
 * - [OpeningSurface], opaca e por cima de tudo, até o canal aparecer. Tem camada e thread suas, por isso o player a
 *   montar-se por baixo não a faz parar; e, por ser opaca, o sistema nem junta o que ela tapa. Com transparência eram três
 *   camadas (ela, a app e o vídeo) e a SHIELD juntava-as na GPU em 4K a cada frame: a abertura caía para 30 fps.
 * - [OpeningTexture], dentro da janela da app, para o fim: a chuva desfaz-se em transparência por cima do vídeo e
 *   continuam a ser só duas camadas. Começa um pouco antes, com a mesma imagem, e aí a outra sai.
 */
internal class OpeningPicture(
    val timeline: OpeningTimeline,
    /** Os segundos da abertura agora; -1 antes de começar (preto). */
    val time: () -> Double,
    val onFailed: () -> Unit,
) {
    val main = Handler(Looper.getMainLooper())

    /** A parte com transparência está a chegar: a [OpeningTexture] já se desenha (ainda tapada pela outra). */
    fun ending(t: Double): Boolean =
        timeline.skipAt >= 0 || timeline.offAt >= 0 && t >= timeline.offAt - LEAD || timeline.tuneAt >= 0 && t >= timeline.tuneAt - LEAD

    private companion object {
        const val LEAD = 0.18
    }
}

/** A 720p e aumentada pelo ecrã: o grão está acertado para isso, e a GPU faz menos de metade do trabalho. */
private const val OPENING_WIDTH = 1280

/** Mais do que um frame de 60 Hz e menos do que dois (também a 50 Hz). */
private const val HALF_RATE_NANOS = 25_000_000L

internal class OpeningSurface(context: Context, private val picture: OpeningPicture, private val onReady: () -> Unit) :
    SurfaceView(context), SurfaceHolder.Callback {
    private var renderer: OpeningRenderer? = null

    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.RGBX_8888)
        holder.addCallback(this)
        isFocusable = false
        val m = resources.displayMetrics
        holder.setFixedSize(OPENING_WIDTH, OPENING_WIDTH * m.heightPixels / m.widthPixels)
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        renderer?.stop()
        renderer = OpeningRenderer(resources, picture, holder.surface, width, height, clear = false, onReady).also { it.start() }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        renderer?.stop()
        renderer = null
    }
}

internal class OpeningTexture(context: Context, private val picture: OpeningPicture, private val onReady: () -> Unit, private val onShown: () -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private var renderer: OpeningRenderer? = null
    private var updates = 0

    init {
        isOpaque = false
        isFocusable = false
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val h = OPENING_WIDTH * height / width
        texture.setDefaultBufferSize(OPENING_WIDTH, h)
        renderer = OpeningRenderer(resources, picture, Surface(texture), OPENING_WIDTH, h, clear = true, onReady).also { it.start() }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        renderer?.stop()
        renderer = null
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        // Já com uns frames no ecrã (por baixo da outra), para a troca não se ver.
        if (++updates == 3) onShown()
    }
}

/** Desenha [picture] em [target], a cada frame do ecrã. [clear]: com transparência, e só na parte final. */
private class OpeningRenderer(
    private val resources: Resources,
    private val picture: OpeningPicture,
    private val target: Surface,
    private val w: Int,
    private val h: Int,
    private val clear: Boolean,
    /** Pronto a desenhar (compilado; a opaca já com o preto no ecrã). */
    private val onReady: () -> Unit,
) : Choreographer.FrameCallback {
    private val timeline = picture.timeline
    private val thread = HandlerThread("opening", Process.THREAD_PRIORITY_DISPLAY)
    private lateinit var handler: Handler
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var frameAt = -1

    /** O GL lê-o a cada desenho: tem de viver tanto como a thread. */
    private var corners: FloatBuffer? = null

    private var lastAt = 0L

    @Volatile private var running = true

    fun start() {
        thread.start()
        handler = Handler(thread.looper)
        handler.post {
            try {
                setUp()
                picture.main.post(onReady)
                Choreographer.getInstance().postFrameCallback(this)
            } catch (e: Exception) {
                Log.w("GoatTV", "opening picture: ${e.message}")
                running = false
                picture.main.post(picture.onFailed)
            }
        }
    }

    /** Espera que a thread largue a superfície (o sistema destrói-a a seguir). */
    fun stop() {
        running = false
        handler.post {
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
        val t = picture.time()
        if (t >= 0) timeline.step(t)
        // A chuva muda 30 vezes por segundo. No fim, com o vídeo e a janela por juntar, a SHIELD não chega a 60: 30 certos
        // veem-se lisos, e uma mistura de 20 a 60 via-se a engasgar.
        val turn = !clear || picture.ending(t) && nanos - lastAt > HALF_RATE_NANOS
        if (turn) {
            lastAt = nanos
            GLES20.glUniform1fv(frameAt, OpeningTimeline.FRAME_SIZE, timeline.frame(maxOf(t, 0.0)), 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
            EGL14.eglSwapBuffers(display, surface)
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun setUp() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) { "no EGL" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val want = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, if (clear) 8 else 0,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, want, 0, configs, 0, 1, count, 0) && count[0] > 0) { "no ES 2 config" }
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "no ES 2 context" }
        surface = EGL14.eglCreateWindowSurface(display, configs[0], target, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "surface ${EGL14.eglGetError()}" }
        if (!clear) {
            // Preto já: compilar o shader demora uns ms, e o que está por baixo ainda se está a montar.
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            EGL14.eglSwapBuffers(display, surface)
        }

        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, OPENING_VERTEX))
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, OPENING_FRAGMENT))
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] == 1) { GLES20.glGetProgramInfoLog(p) }
        GLES20.glUseProgram(p)
        // Um triângulo que cobre o ecrã.
        val c = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f))
        c.position(0)
        corners = c
        val at = GLES20.glGetAttribLocation(p, "at")
        GLES20.glEnableVertexAttribArray(at)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, c)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glDisable(GLES20.GL_BLEND)
        val letters = BitmapFactory.decodeResource(resources, R.drawable.opening_letters, BitmapFactory.Options().apply { inScaled = false })
        GLES20.glGenTextures(1, ok, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ok[0])
        for (k in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, GLES20.GL_LINEAR)
        for (k in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, letters, 0)
        letters.recycle()
        GLES20.glGenTextures(1, ok, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ok[0])
        for (k in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, GLES20.GL_NEAREST)
        for (k in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, GLES20.GL_REPEAT)
        // A mesma semente nas duas superfícies: a troca de uma para a outra não muda o grão.
        val dice = ByteArray(512 * 512 * 4).also { kotlin.random.Random(7).nextBytes(it) }
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 512, 512, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, ByteBuffer.wrap(dice))
        GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "noise"), 1)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "letters"), 0)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(p, "size"), w.toFloat(), h.toFloat())
        frameAt = GLES20.glGetUniformLocation(p, "F")
    }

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

private const val OPENING_VERTEX = """attribute vec2 at;
void main() { gl_Position = vec4(at, 0.0, 1.0); }"""

/**
 * F são os números de [OpeningTimeline.frame], pela mesma ordem. O desenho é o de mockups/goattv-opening-ideas/source/s15.js
 * em coordenadas de 1920×1080; o da Apple TV (Opening.metal) é uma cópia deste: mudar os dois.
 */
private const val OPENING_FRAGMENT = """precision highp float;
precision highp int;
uniform float F[34];
uniform vec2 size;
uniform sampler2D letters;
uniform sampler2D noise;
float sm(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// O acaso já feito (uma imagem de 512×512): calculá-lo em cada ponto era o mais caro, com a GPU da SHIELD em baixo consumo.
// Cada imagem da chuva ([N]) começa noutro sítio.
vec4 dice(vec2 cell, float N) { return texture2D(noise, (cell + 0.5 + floor(vec2(N * 173.0, N * 97.0))) / 512.0); }
vec3 brand(vec2 p) {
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
  vec2 p = vec2(gl_FragCoord.x, size.y - gl_FragCoord.y) * vec2(1920.0, 1080.0) / size;
  if (abs(p.x - 960.0) > F[30] || abs(p.y - 540.0) > F[31]) { gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0) * F[33]; return; }
  float N = F[4], crt = F[9];
  vec2 c0 = (p - vec2(960.0, 540.0)) / vec2(960.0, 540.0);
  vec2 b = c0 * (1.0 + crt * 0.05 * dot(c0.yx, c0.yx)), q = b * vec2(960.0, 540.0) / F[5];
  float line = floor(q.y / 26.0);
  if (crt > 0.0) { vec4 r = dice(vec2(line, 9.0), N); q.x += step(0.93, r.x) * (r.y - 0.5) * 60.0 * crt; }
  vec2 cell = floor(q / vec2(4.5, 3.0));
  vec4 grain = dice(cell, N);
  float n = grain.x, row = dice(vec2(cell.y, 131.0), N).z, big = dice(floor(q / vec2(90.0, 24.0)) + 60.0, N).w;
  float s = n * n * (0.80 + 0.36 * row) * (0.86 + 0.22 * big);
  float bar = fract((q.y + 540.0) / 1080.0 * 0.9 + F[6]);
  float shade = 1.0 - crt * 0.55 * sm(0.0, 0.06, bar) * (1.0 - sm(0.16, 0.24, bar));
  s = s * shade + crt * 0.10 * sm(0.24, 0.27, bar) * (1.0 - sm(0.27, 0.42, bar));
  float scan = 1.0 - crt * 0.22 * step(0.5, fract(p.y / 3.0));
  vec2 e = abs(b) / F[7] - vec2(0.955, 0.935);
  float tube = mix(1.0, 1.0 - sm(-0.03, 0.035, length(max(e + 0.10, 0.0)) - 0.10), crt);
  s *= scan * 1.38 * (1.0 - 0.36 * dot(c0, c0));
  vec3 st = min(mix(max(s, 0.0) * vec3(0.90, 0.97, 1.08), vec3(0.93, 0.97, 1.0), F[32]) * tube, vec3(1.0));
  if (F[10] > 0.0) {
    float Z = F[2], px = 1.0 / Z * 1920.0 / size.x;
    vec2 w = (p - vec2(F[0], F[1])) / Z + vec2(775.5, 560.0);
    float dt = sdT(w), dv = sdV(w), dg = txt(w), d = min(min(dt, dv), dg);
    float on = dg < min(dt, dv) ? pick(vec4(F[14], F[15], F[16], F[17]), clamp(floor((w.x - 631.5) / 165.75), 0.0, 3.0)) : (dt < dv ? F[12] : F[13]);
    vec4 rib = ribbons(w, px);
    float lum = dot(rib.rgb, vec3(0.3, 0.5, 0.2)) / max(rib.a, 0.01);
    float fold = mix(1.0, 0.50 + 0.72 * lum, rib.a * F[11]);
    vec3 lit = min(st * 1.36 * fold, vec3(1.0)) * sm(0.7, -0.7, (d - F[3]) * Z);
    gl_FragColor = vec4(mix(rib.rgb, lit, on), 1.0) * F[33];
    return;
  }
  float tune = F[8];
  if (tune > 0.0) {
    float n3 = mix(grain.y, dice(vec2(cell.y, 57.0), N).w, 0.38);
    float keep = 1.0 - sm(n3 - 0.04, n3 + 0.04, tune * 1.1 - 0.05);
    gl_FragColor = vec4(st * keep, 1.0 - (1.0 - keep) * shade * scan * tube) * F[33];
    return;
  }
  gl_FragColor = vec4(st, 1.0) * F[33];
}"""
