package cc.slokker.itv.ui.glass

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** A sombra de um quadrado com [side] de lado e os cantos [radii], com [pad] de margem à volta e vazia no meio (ver [PanelShadow]). */
internal fun shadowPicture(radii: FloatArray, side: Int, pad: Int, blur: Float, drop: Float): ImageBitmap {
    val bitmap = Bitmap.createBitmap(side + 2 * pad, side + 2 * pad, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val outline = Path().apply { addRoundRect(0f, 0f, side.toFloat(), side.toFloat(), FloatArray(8) { radii[it / 2] }, Path.Direction.CW) }
    canvas.save()
    canvas.translate(pad.toFloat(), pad + drop)
    canvas.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb((ALPHA * 255).toInt(), 0, 0, 0)
        maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
    })
    canvas.restore()
    canvas.translate(pad.toFloat(), pad.toFloat())
    canvas.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    })
    return bitmap.asImageBitmap()
}

private const val ALPHA = 0.45f
