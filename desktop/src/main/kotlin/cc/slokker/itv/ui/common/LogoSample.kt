package cc.slokker.itv.ui.common

import android.graphics.Bitmap
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import kotlin.math.ceil

/** O logótipo [logo] em pequeno, para lhe medir as cores; null se não carregou. */
internal suspend fun logoSample(context: PlatformContext, logo: String, size: Int): Bitmap? {
    val request = ImageRequest.Builder(context).data(logo).size(size).build()
    return (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()?.let(::Bitmap)
}

/** Uma imagem que já se vê, com píxeis que se podem ler. */
internal fun coil3.Image.readable(): Bitmap = Bitmap(toBitmap())

/** A sombra de [source]: só a forma dele, desfocada [blur] píxeis; [offset] recebe onde ela começa em relação a ele. */
internal fun logoShadow(source: Bitmap, blur: Float, offset: IntArray): Bitmap {
    val margin = ceil(blur * 2).toInt()
    val shadow = Bitmap.createBitmap(source.width + margin * 2, source.height + margin * 2, Bitmap.Config.ARGB_8888)
    Canvas(shadow.skia).use { canvas ->
        Image.makeFromBitmap(source.skia).use { image ->
            canvas.drawImage(image, margin.toFloat(), margin.toFloat(), Paint().apply {
                colorFilter = ColorFilter.makeBlend(0xFF000000.toInt(), org.jetbrains.skia.BlendMode.SRC_IN)
                imageFilter = ImageFilter.makeBlur(blur * 0.57735f + 0.5f, blur * 0.57735f + 0.5f, FilterTileMode.DECAL)
            })
        }
    }
    offset[0] = -margin
    offset[1] = -margin
    return shadow
}
