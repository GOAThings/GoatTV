package cc.slokker.itv.ui.glass

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color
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
 * Desenha o vidro com a cópia do vídeo: no meio, o vídeo um pouco desfocado (nítido, não parecia vidro, parecia só um
 * véu); nos [bezel] px de fora, a amostra vem cada vez mais de dentro, como na curva de uma lente, mais nítida e com
 * menos véu, com um brilho onde a luz (de cima, à esquerda) bate. O véu entra aqui, para o brilho ficar por cima dele.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class GlassLens(private val bezel: Float, private val frost: Float) {
    private val shader = RuntimeShader(LENS)
    private val paint = Paint().apply { shader = this@GlassLens.shader }
    private val matrix = Matrix()

    /** O painel tem [w]×[h], cantos de [radius] e o véu [veil]; a cópia do vídeo ocupa [left], [top], [videoW]×[videoH] à volta dele. */
    fun draw(
        canvas: android.graphics.Canvas, image: Bitmap, w: Float, h: Float, radius: Float,
        left: Float, top: Float, videoW: Float, videoH: Float, veil: Int,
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
        shader.setFloatUniform("frost", frost)
        shader.setFloatUniform("veil", Color.red(veil) / 255f, Color.green(veil) / 255f, Color.blue(veil) / 255f, Color.alpha(veil) / 255f)
        canvas.drawRect(0f, 0f, w, h, paint)
    }

    private companion object {
        const val LENS = """
            uniform shader video;
            uniform float2 size;
            uniform float radius;
            uniform float bezel;
            uniform float frost;
            uniform float4 veil;

            // A distância de [c] à borda de um painel de cantos [r] (para dentro), e para que lado a borda fica.
            float edge(float2 c, float r, out float2 n) {
                float2 q = abs(c) - size * 0.5 + r;
                float2 corner = max(q, 0.0);
                float far = length(corner);
                n = far > 0.001 ? corner / far : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
                n *= float2(c.x < 0.0 ? -1.0 : 1.0, c.y < 0.0 ? -1.0 : 1.0);
                return r - far - min(max(q.x, q.y), 0.0);
            }

            half4 main(float2 p) {
                float2 c = p - size * 0.5;
                // A curva da lente tem cantos mais redondos do que o painel: com os dele, mais apertados do que a
                // borda é larga, as dobras dos dois lados juntavam-se num canto vivo, e parecia uma moldura.
                float2 n;
                float curve = min(radius + bezel * 0.8, min(size.x, size.y) * 0.5);
                float t = clamp(1.0 - edge(c, curve, n) / bezel, 0.0, 1.0);
                float bend = t * t * (0.4 + 0.6 * t);
                float2 at = p - n * bend * bezel * 2.4;
                // O desfoque: 20 amostras em espiral, com o peso a cair para fora. Na borda é quase nítido.
                float reach = frost * (1.0 - 0.7 * t);
                float3 s = float3(0.0);
                float total = 0.0;
                for (int i = 0; i < 20; i++) {
                    float k = (float(i) + 0.5) / 20.0;
                    float a = float(i) * 2.39996;
                    float w = 1.0 - 0.75 * k;
                    s += float3(video.eval(at + float2(cos(a), sin(a)) * sqrt(k) * reach).rgb) * w;
                    total += w;
                }
                s /= total;
                // Cores um pouco mais vivas, como o vidro da Apple, e o véu, mais leve na borda.
                s = clamp(mix(float3(dot(s, float3(0.2126, 0.7152, 0.0722))), s, 1.25), 0.0, 1.0);
                s = mix(s, veil.rgb, veil.a * (1.0 - 0.45 * t * t));
                // A luz na borda: mais forte em cima, à esquerda, e um eco do lado oposto.
                float2 m;
                float l = clamp(1.0 - edge(c, radius, m) / bezel, 0.0, 1.0);
                float facing = dot(m, normalize(float2(-0.6, -1.0)));
                float light = l * l * l * (0.08 + 0.42 * max(facing, 0.0) + 0.20 * max(-facing, 0.0));
                return half4(half3(mix(s, float3(1.0), light)), 1.0);
            }
        """
    }
}
