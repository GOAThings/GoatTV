package cc.slokker.itv.ui.glass

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap

/**
 * A sombra do painel, já desfocada, numa imagem com [pad] de margem à volta. O sítio do próprio painel fica vazio: o
 * vidro é translúcido, e uma sombra por baixo dele escurecia o painel todo.
 */
internal fun panelShadow(panel: Path, size: Size, pad: Float, blur: Float, drop: Float): ImageBitmap {
    val bitmap = Bitmap.createBitmap((size.width + 2 * pad).toInt(), (size.height + 2 * pad).toInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val outline = panel.asAndroidPath()
    canvas.save()
    canvas.translate(pad, pad + drop)
    canvas.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb((ALPHA * 255).toInt(), 0, 0, 0)
        maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
    })
    canvas.restore()
    canvas.translate(pad, pad)
    canvas.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    })
    return bitmap.asImageBitmap()
}

private const val ALPHA = 0.45f
