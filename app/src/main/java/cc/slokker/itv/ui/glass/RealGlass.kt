package cc.slokker.itv.ui.glass

import android.app.ActivityManager
import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas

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
    private val shader = RuntimeShader(LENS_SHADER)
    private val paint = Paint().apply { shader = this@GlassLens.shader }
    private val matrix = Matrix()

    /** O painel é o de [scope], com cantos de [radius] e o véu [veil]; a cópia do vídeo ocupa [left], [top], [videoW]×[videoH] à volta dele. */
    fun draw(scope: DrawScope, video: ImageBitmap, radius: Float, left: Float, top: Float, videoW: Float, videoH: Float, veil: Int) {
        val image = video.asAndroidBitmap()
        val (w, h) = scope.size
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
        scope.drawContext.canvas.nativeCanvas.drawRect(0f, 0f, w, h, paint)
    }
}
