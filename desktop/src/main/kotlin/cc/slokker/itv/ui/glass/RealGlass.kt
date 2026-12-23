package cc.slokker.itv.ui.glass

import android.content.Context
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.asSkiaPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode

// O vidro no Windows: o mesmo desenho do Android, com o Skia (o do Compose) no lugar do Canvas de lá.

/** O vidro a sério, com o vídeo dobrado nas bordas: qualquer computador o faz. */
object RealGlass {
    @Suppress("UNUSED_PARAMETER")
    fun available(context: Context): Boolean = true
}

class GlassLens(private val bezel: Float, private val frost: Float) {
    private val builder = RuntimeShaderBuilder(RuntimeEffect.makeForShader(LENS_SHADER))
    private val paint = Paint()

    /** O painel é o de [scope], com cantos de [radius] e o véu [veil]; a cópia do vídeo ocupa [left], [top], [videoW]×[videoH] à volta dele. */
    fun draw(scope: DrawScope, video: ImageBitmap, radius: Float, left: Float, top: Float, videoW: Float, videoH: Float, veil: Int) {
        val image = video.asSkiaBitmap()
        val (w, h) = scope.size
        val place = Matrix33(videoW / image.width, 0f, left, 0f, videoH / image.height, top, 0f, 0f, 1f)
        builder.child("video", image.makeShader(FilterTileMode.DECAL, FilterTileMode.DECAL, SamplingMode.LINEAR, place))
        builder.uniform("size", w, h)
        builder.uniform("radius", radius.coerceAtMost(minOf(w, h) / 2))
        builder.uniform("bezel", bezel.coerceAtMost(minOf(w, h) / 2))
        builder.uniform("frost", frost)
        builder.uniform("veil", (veil shr 16 and 255) / 255f, (veil shr 8 and 255) / 255f, (veil and 255) / 255f, (veil ushr 24) / 255f)
        paint.shader = builder.makeShader()
        scope.drawContext.canvas.nativeCanvas.drawRect(Rect.makeWH(w, h), paint)
    }
}

/**
 * A sombra do painel, já desfocada, numa imagem com [pad] de margem à volta. O sítio do próprio painel fica vazio: o vidro é
 * translúcido, e uma sombra por baixo dele escurecia-o todo.
 */
internal fun panelShadow(panel: Path, size: Size, pad: Float, blur: Float, drop: Float): ImageBitmap {
    val bitmap = Bitmap().apply {
        allocPixels(ImageInfo.makeN32Premul((size.width + 2 * pad).toInt(), (size.height + 2 * pad).toInt()))
        erase(0)
    }
    val canvas = Canvas(bitmap)
    val outline = panel.asSkiaPath()
    canvas.save()
    canvas.translate(pad, pad + drop)
    // O desfoque do Android mede-se em raio, o do Skia em sigma.
    canvas.drawPath(outline, Paint().apply {
        color = (ALPHA * 255).toInt() shl 24
        maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, blur * 0.57735f + 0.5f)
    })
    canvas.restore()
    canvas.translate(pad, pad)
    canvas.drawPath(outline, Paint().apply { blendMode = BlendMode.CLEAR })
    canvas.close()
    return bitmap.asComposeImageBitmap()
}

private const val ALPHA = 0.45f
