package android.graphics

import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.SamplingMode
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Uma imagem em memória, por cima da do Skia (a que o Compose desenha; ver asImageBitmap). */
class Bitmap(val skia: org.jetbrains.skia.Bitmap) {
    enum class Config { ALPHA_8, RGB_565, ARGB_4444, ARGB_8888, RGBA_F16, HARDWARE }

    enum class CompressFormat { JPEG, PNG, WEBP }

    val width: Int get() = skia.width
    val height: Int get() = skia.height
    val config: Config get() = Config.ARGB_8888
    val isRecycled: Boolean get() = skia.isClosed

    /** A memória liberta-se quando ninguém a usar: a mesma imagem pode estar ainda no ecrã. */
    fun recycle() {}

    fun prepareToDraw() {}

    fun getPixel(x: Int, y: Int): Int = skia.getColor(x, y)

    fun eraseColor(color: Int) {
        skia.erase(color)
        skia.notifyPixelsChanged()
    }

    /** Fica com a imagem de [from]. */
    fun copyFrom(from: Bitmap) {
        val info = info(from.width, from.height)
        skia.installPixels(info, from.skia.readPixels(info, info.minRowBytes, 0, 0), info.minRowBytes)
        skia.notifyPixelsChanged()
    }

    /** As cores vão sem o alfa multiplicado, como no Android. */
    fun setPixels(colors: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        val bytes = ByteArray(width * height * 4)
        for (row in 0 until height) for (column in 0 until width) {
            val color = colors[offset + row * stride + column]
            val alpha = color ushr 24
            val at = (row * width + column) * 4
            bytes[at] = ((color and 255) * alpha / 255).toByte()
            bytes[at + 1] = ((color shr 8 and 255) * alpha / 255).toByte()
            bytes[at + 2] = ((color shr 16 and 255) * alpha / 255).toByte()
            bytes[at + 3] = alpha.toByte()
        }
        val info = info(width, height)
        if (x == 0 && y == 0 && width == this.width && height == this.height) {
            skia.installPixels(info, bytes, info.minRowBytes)
        } else {
            Canvas(skia).use { it.writePixels(org.jetbrains.skia.Bitmap().apply { installPixels(info, bytes, info.minRowBytes) }, x, y) }
        }
        skia.notifyPixelsChanged()
    }

    fun getPixels(colors: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        val bytes = skia.readPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), width * 4, x, y) ?: return
        for (row in 0 until height) for (column in 0 until width) {
            val at = (row * width + column) * 4
            colors[offset + row * stride + column] = (bytes[at].toInt() and 255) or (bytes[at + 1].toInt() and 255 shl 8) or
                (bytes[at + 2].toInt() and 255 shl 16) or (bytes[at + 3].toInt() and 255 shl 24)
        }
    }

    fun compress(format: CompressFormat, quality: Int, out: OutputStream): Boolean {
        val kind = when (format) {
            CompressFormat.JPEG -> EncodedImageFormat.JPEG
            CompressFormat.PNG -> EncodedImageFormat.PNG
            CompressFormat.WEBP -> EncodedImageFormat.WEBP
        }
        val data = Image.makeFromBitmap(skia).use { it.encodeToData(kind, quality) } ?: return false
        out.write(data.bytes)
        return true
    }

    companion object {
        private fun info(width: Int, height: Int) = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)

        @JvmStatic
        @Suppress("UNUSED_PARAMETER")
        fun createBitmap(width: Int, height: Int, config: Config): Bitmap = Bitmap(org.jetbrains.skia.Bitmap().apply {
            allocPixels(info(width, height))
            erase(0)
        })

        @JvmStatic
        fun createBitmap(colors: IntArray, width: Int, height: Int, config: Config): Bitmap =
            createBitmap(width, height, config).also { it.setPixels(colors, 0, width, 0, 0, width, height) }

        @JvmStatic
        fun createScaledBitmap(from: Bitmap, width: Int, height: Int, smooth: Boolean): Bitmap = createBitmap(width, height, Config.ARGB_8888).also { to ->
            Canvas(to.skia).use { canvas ->
                Image.makeFromBitmap(from.skia).use { image ->
                    canvas.drawImageRect(
                        image, org.jetbrains.skia.Rect.makeWH(from.width.toFloat(), from.height.toFloat()), org.jetbrains.skia.Rect.makeWH(width.toFloat(), height.toFloat()),
                        if (smooth) SamplingMode.LINEAR else SamplingMode.DEFAULT, null, true,
                    )
                }
            }
        }
    }
}

/** Lê imagens (JPEG, PNG, WebP…) para um [Bitmap]; null se não se percebem. */
object BitmapFactory {
    @JvmStatic
    fun decodeFile(path: String): Bitmap? = File(path).takeIf { it.isFile }?.let { decode(it.readBytes()) }

    @JvmStatic
    fun decodeStream(stream: InputStream): Bitmap? = decode(stream.readBytes())

    @JvmStatic
    fun decodeByteArray(data: ByteArray, offset: Int, length: Int): Bitmap? = decode(data.copyOfRange(offset, offset + length))

    private fun decode(data: ByteArray): Bitmap? = runCatching { Image.makeFromEncoded(data).use { Bitmap(org.jetbrains.skia.Bitmap.makeFromImage(it)) } }.getOrNull()
}
