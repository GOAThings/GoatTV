package cc.slokker.itv.ui.glass

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi

/**
 * O vidro a sério (a definição "Real"): transparente, com o vídeo dobrado nas bordas do painel como numa lente. Só
 * há a partir do Android 13, que traz os shaders, e fora dos aparelhos com pouca memória; nos outros o vidro é sempre
 * o limpo. A escolha guardada nunca muda: é a mesma nas outras TVs da conta, que podem tê-lo.
 */
object RealGlass {
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
    fun available(context: Context): Boolean = available(
        Build.VERSION.SDK_INT,
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true,
    )

    fun available(sdk: Int, lowRam: Boolean): Boolean = sdk >= Build.VERSION_CODES.TIRAMISU && !lowRam
}

/**
 * Desenha a borda do vidro (os [bezel] px de fora), com a cópia do vídeo: a amostra vem cada vez mais de dentro, como na
 * curva de uma lente, com um brilho fino onde a luz (de cima, à esquerda) bate. O meio fica vazio: vê-se o próprio
 * vídeo por trás, nítido e sem atraso, e a borda desvanece para ele onde ainda quase não dobra.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class GlassLens(private val bezel: Float) {
    private val shader = RuntimeShader(LENS)
    private val paint = Paint().apply { shader = this@GlassLens.shader }
    private val matrix = Matrix()

    /** O painel tem [w]×[h] e cantos de [radius]; a cópia do vídeo ocupa [left], [top], [videoW]×[videoH] à volta dele. */
    fun draw(
        canvas: android.graphics.Canvas, image: Bitmap, w: Float, h: Float, radius: Float,
        left: Float, top: Float, videoW: Float, videoH: Float,
    ) {
        // Um por desenho: os píxeis da cópia mudam de uma para a outra, e o shader fica com os do dia em que nasceu.
        val input = BitmapShader(image, Shader.TileMode.DECAL, Shader.TileMode.DECAL).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        matrix.setScale(videoW / image.width, videoH / image.height)
        matrix.postTranslate(left, top)
        input.setLocalMatrix(matrix)
        shader.setInputShader("video", input)
        shader.setFloatUniform("size", w, h)
        shader.setFloatUniform("radius", radius.coerceAtMost(minOf(w, h) / 2))
        shader.setFloatUniform("bezel", bezel.coerceAtMost(minOf(w, h) / 2))
        canvas.drawRect(0f, 0f, w, h, paint)
    }

    private companion object {
        const val LENS = """
            uniform shader video;
            uniform float2 size;
            uniform float radius;
            uniform float bezel;

            half4 main(float2 p) {
                float2 half_ = size * 0.5;
                float2 c = p - half_;
                float2 q = abs(c) - half_ + radius;
                float2 corner = max(q, 0.0);
                float far = length(corner);
                float inside = -(far + min(max(q.x, q.y), 0.0) - radius);
                float2 n = far > 0.001 ? corner / far : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
                n *= float2(c.x < 0.0 ? -1.0 : 1.0, c.y < 0.0 ? -1.0 : 1.0);
                float t = clamp(1.0 - inside / bezel, 0.0, 1.0);
                float bend = 1.0 - sqrt(max(1.0 - t * t, 0.0));
                half4 s = video.eval(p - n * bend * bezel * 2.4);
                // A luz na borda: mais forte em cima, à esquerda, e um eco do lado oposto.
                float facing = dot(n, normalize(float2(-0.6, -1.0)));
                float light = t * t * t * (0.10 + 0.34 * max(facing, 0.0) + 0.16 * max(-facing, 0.0));
                half a = half(smoothstep(0.0, 0.3, t));
                return half4(mix(s.rgb, half3(1.0), half(light)) * a, a);
            }
        """
    }
}
