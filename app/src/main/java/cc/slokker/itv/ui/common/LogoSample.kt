package cc.slokker.itv.ui.common

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.os.Build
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

/** Uma imagem que já se vê, com píxeis que se podem ler. (No Android costumam estar só na placa gráfica.) */
internal fun coil3.Image.readable(): Bitmap =
    toBitmap().let { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }

/** A sombra de [source]: só a forma dele, desfocada [blur] píxeis; [offset] recebe onde ela começa em relação a ele. */
internal fun logoShadow(source: Bitmap, blur: Float, offset: IntArray): Bitmap =
    source.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) }, offset)
