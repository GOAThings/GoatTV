package cc.slokker.itv.ui.common

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap

/** O logótipo [logo] em pequeno, para lhe medir as cores; null se não carregou. (O Windows tem o seu.) */
internal suspend fun logoSample(context: PlatformContext, logo: String, size: Int): Bitmap? {
    val request = ImageRequest.Builder(context).data(logo).size(size).allowHardware(false).build()
    return (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
}

/** A sombra de [source]: só a forma dele, desfocada [blur] píxeis; [offset] recebe onde ela começa em relação a ele. */
internal fun logoShadow(source: Bitmap, blur: Float, offset: IntArray): Bitmap =
    source.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) }, offset)
