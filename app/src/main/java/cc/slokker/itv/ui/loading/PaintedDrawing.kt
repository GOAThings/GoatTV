package cc.slokker.itv.ui.loading

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.SurfaceTexture
import android.opengl.GLES20
import android.util.Log
import android.view.Surface
import cc.slokker.itv.opening.OpeningTimeline

/**
 * As aberturas do [OpeningPainter] (as portas, através do T, para o canto) na [OpeningLayer]: o mesmo desenho, num Canvas
 * acelerado que fica numa textura com transparência, e por trás dele o canal a mexer-se.
 */
@SuppressLint("NewApi") // O Canvas acelerado numa superfície só com introHasSurface.
internal class PaintedDrawing(private val timeline: OpeningTimeline, private val art: Lazy<OpeningArt>) : OpeningDrawing {
    private lateinit var painter: OpeningPainter
    private lateinit var mix: OpeningGl.Program
    private lateinit var texture: SurfaceTexture
    private lateinit var surface: Surface
    private val turn = FloatArray(16)
    private var first = true

    // O que está no Canvas: o canal por trás tem de ser o desse momento.
    private var t = 0.0
    private var nanos = 0L
    private var open = false

    override fun setUp(gl: OpeningGl) {
        mix = OpeningGl.Program(MIX, mapOf("paint" to PAINT))
        texture = SurfaceTexture(gl.external(PAINT)).apply {
            setDefaultBufferSize(gl.width, gl.height)
            setOnFrameAvailableListener({ compose(gl) }, gl.handler)
        }
        surface = Surface(texture)
        painter = OpeningPainter(art.value)
    }

    override fun draw(gl: OpeningGl, t: Double, nanos: Long) {
        // Com a fotografia tirada, já se vai abrir: o canal começa a preparar-se.
        val there = timeline.photo && gl.channel(mix, t, nanos)
        val canvas = runCatching { surface.lockHardwareCanvas() }.getOrNull() ?: return
        try {
            this.t = t
            this.nanos = nanos
            open = there && timeline.openAt >= 0 && t >= timeline.openAt
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            painter.draw(canvas, gl.width.toFloat(), gl.height.toFloat(), timeline.frame(t), solid = !open)
            if (first) painter.warm(canvas)
            first = false
        } finally {
            runCatching { surface.unlockCanvasAndPost(canvas) }
        }
    }

    /** O Canvas está pronto: vai para o ecrã, com o canal por trás. */
    private fun compose(gl: OpeningGl) {
        if (!gl.running) return
        try {
            gl.update(texture, PAINT)
            texture.getTransformMatrix(turn)
            if (open) gl.channel(mix, t, nanos)
            GLES20.glUseProgram(mix.id)
            if (!open) GLES20.glUniform1f(mix.at("photo"), 0f)
            GLES20.glUniformMatrix4fv(mix.at("turn"), 1, false, turn, 0)
            gl.draw(mix, gl.width, gl.height)
            gl.show()
        } catch (e: Exception) {
            Log.w("GoatTV", "opening canvas: ${e.message}")
        }
    }

    override fun release() {
        if (!::surface.isInitialized) return
        surface.release()
        texture.release()
    }

    private companion object {
        const val PAINT = 0

        const val MIX = """#extension GL_OES_EGL_image_external : require
precision highp float;
uniform vec2 size;
uniform mat4 turn;
uniform samplerExternalOES paint;
""" + OpeningGl.CHANNEL_GLSL + """void main() {
  vec4 over = texture2D(paint, (turn * vec4(gl_FragCoord.xy / size, 0.0, 1.0)).xy);
  vec3 c = over.rgb;
  if (over.a < 1.0) c += channelAt(vec2(gl_FragCoord.x, size.y - gl_FragCoord.y) * (1920.0 / size.x), size.y * 960.0 / size.x) * (1.0 - over.a);
  gl_FragColor = vec4(c, 1.0);
}"""
    }
}
