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
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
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
            val bitmap = image.shrunk(width, height)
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

/**
 * A imagem neste tamanho, encolhida às metades: a meio, cada píxel é a média de quatro. (O Skia aceita que se lhe peça a média de uma
 * vez, com mipmaps, mas a desenhar para a memória não a faz.)
 */
internal fun Image.shrunk(width: Int, height: Int): Bitmap {
    var from = this
    while (true) {
        val w = if (from.width >= width * 2) (from.width + 1) / 2 else width
        val h = if (from.height >= height * 2) (from.height + 1) / 2 else height
        val to = Bitmap().apply { allocN32Pixels(w, h) }
        to.erase(0)
        Canvas(to).use { it.drawImageRect(from, Rect.makeWH(from.width.toFloat(), from.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()), SamplingMode.LINEAR, null, true) }
        if (from !== this) from.close()
        if (w == width && h == height) return to
        from = Image.makeFromBitmap(to)
        to.close()
    }
}
