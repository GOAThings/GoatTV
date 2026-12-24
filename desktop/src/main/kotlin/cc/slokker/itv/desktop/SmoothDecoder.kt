package cc.slokker.itv.desktop

import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Dimension
import coil3.size.Scale
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import kotlin.math.roundToInt

/**
 * Os logótipos no tamanho em que se veem. O leitor de imagens do Coil encolhe-as fora do Android saltando píxeis, e as
 * letras ficavam aos degraus: aqui cada píxel é a média dos que ficaram dentro dele.
 */
internal class SmoothDecoder(private val source: ImageSource, private val options: Options) : Decoder {
    override suspend fun decode(): DecodeResult {
        val image = Image.makeFromEncoded(source.source().use { it.readByteArray() })
        try {
            val across = (options.size.width as? Dimension.Pixels)?.px?.let { it / image.width.toFloat() }
            val down = (options.size.height as? Dimension.Pixels)?.px?.let { it / image.height.toFloat() }
            val both = listOfNotNull(across, down)
            val scale = (if (options.scale == Scale.FILL) both.maxOrNull() else both.minOrNull())?.coerceAtMost(1f) ?: 1f
            val width = (image.width * scale).roundToInt().coerceAtLeast(1)
            val height = (image.height * scale).roundToInt().coerceAtLeast(1)
            val bitmap = Bitmap().apply { allocN32Pixels(width, height) }
            bitmap.erase(0)
            Canvas(bitmap).drawImageRect(
                image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(width.toFloat(), height.toFloat()),
                FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true,
            )
            bitmap.setImmutable()
            return DecodeResult(bitmap.asImage(), isSampled = scale < 1f)
        } finally {
            image.close()
        }
    }

    class Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder = SmoothDecoder(result.source, options)
    }
}
