package cc.slokker.itv.desktop

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import cc.slokker.itv.data.Prefs.DesktopColors
import cc.slokker.itv.ui.theme.Accent
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * As cores do canal ([DesktopColors.CHANNEL]), tiradas da última imagem dele: ela mesma, muito desfocada e escura, por trás de tudo; o
 * fundo das folhas no mesmo tom; e a cor mais viva nos destaques. Só contas numa imagem minúscula: aumentada até à janela, já
 * vem desfocada, e desenhá-la não custa nada.
 */
internal object ChannelLook {
    private const val WIDTH = 48
    private const val HEIGHT = 27

    /** Quanto da imagem se vê por trás dos ecrãs (o resto é o fundo). */
    private const val SHOWN = 0.46f

    /** Fora da thread principal. */
    fun of(picture: ImageBitmap): Pair<Look, ImageBitmap> {
        val small = shrink(picture)
        val pixels = small.toPixelMap()
        val r = FloatArray(WIDTH * HEIGHT)
        val g = FloatArray(WIDTH * HEIGHT)
        val b = FloatArray(WIDTH * HEIGHT)
        for (i in r.indices) {
            val c = pixels[i % WIDTH, i / WIDTH]
            r[i] = c.red
            g[i] = c.green
            b[i] = c.blue
        }
        val tone = Color(r.average().toFloat(), g.average().toFloat(), b.average().toFloat()).hsl()
        val calm = tone.saturation.coerceAtMost(0.42f)
        val background = Color.hsl(tone.hue, calm, 0.062f)
        val look = Look(
            background = background, sheet = Color.hsl(tone.hue, calm * 0.8f, 0.115f), balloon = Color.hsl(tone.hue, calm * 0.75f, 0.15f), text = Color(0xFFF7F6F7),
            accent = vivid(r, g, b), onAccent = Color(0xFF111114), plate = Color.hsl(tone.hue, calm * 0.6f, 0.19f),
        )
        for (channel in listOf(r, g, b)) repeat(3) { blur(channel) }
        return look to baked(r, g, b, background)
    }

    /** A cor mais viva da imagem, clara para se ver no escuro; branco numa imagem sem cor. */
    private fun vivid(r: FloatArray, g: FloatArray, b: FloatArray): Accent {
        val weight = FloatArray(HUES)
        for (i in r.indices) {
            val c = Color(r[i], g[i], b[i]).hsl()
            weight[(c.hue / 360f * HUES).toInt().coerceIn(0, HUES - 1)] += c.saturation * c.saturation * (1 - abs(c.lightness - 0.5f) * 1.6f).coerceAtLeast(0f)
        }
        val best = weight.indices.maxBy { weight[it] }
        if (weight[best] < r.size * 0.004f) return Accent(DesktopColors.CHANNEL, Color.White, Color(0xFFD5D8DF))
        val hue = (best + 0.5f) * 360f / HUES
        return Accent(DesktopColors.CHANNEL, Color.hsl(hue, 0.78f, 0.72f), Color.hsl((hue + 26f) % 360f, 0.80f, 0.74f))
    }

    /** Desfoca uma cor da imagem, de lado e depois ao alto (nas bordas repete-se a última). */
    private fun blur(v: FloatArray) {
        val line = v.copyOf()
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH) v[y * WIDTH + x] = mean { d -> line[y * WIDTH + (x + d).coerceIn(0, WIDTH - 1)] }
        val rows = v.copyOf()
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH) v[y * WIDTH + x] = mean { d -> rows[(y + d).coerceIn(0, HEIGHT - 1) * WIDTH + x] }
    }

    private inline fun mean(at: (Int) -> Float): Float {
        var sum = 0f
        for (d in -RADIUS..RADIUS) sum += at(d)
        return sum / (2 * RADIUS + 1)
    }

    /** A imagem já por cima do fundo, para se desenhar de uma só vez. */
    private fun baked(r: FloatArray, g: FloatArray, b: FloatArray, background: Color): ImageBitmap {
        val bytes = ByteArray(r.size * 4)
        fun mix(v: Float, under: Float) = ((v * SHOWN + under * (1 - SHOWN)) * 255).roundToInt().coerceIn(0, 255).toByte()
        for (i in r.indices) {
            bytes[i * 4] = mix(r[i], background.red)
            bytes[i * 4 + 1] = mix(g[i], background.green)
            bytes[i * 4 + 2] = mix(b[i], background.blue)
            bytes[i * 4 + 3] = -1
        }
        return Bitmap().apply {
            allocPixels(ImageInfo(WIDTH, HEIGHT, ColorType.RGBA_8888, ColorAlphaType.OPAQUE))
            installPixels(bytes)
            setImmutable()
        }.asComposeImageBitmap()
    }

    /** A metade de cada vez: de uma só vez perdiam-se linhas, e as cores tremiam de imagem para imagem. */
    private fun shrink(from: ImageBitmap): ImageBitmap {
        var image = from
        while (image.width / 2 > WIDTH) image = draw(image, image.width / 2, image.height / 2)
        return draw(image, WIDTH, HEIGHT)
    }

    private fun draw(from: ImageBitmap, width: Int, height: Int): ImageBitmap {
        val to = ImageBitmap(width, height.coerceAtLeast(1))
        Canvas(to).drawImageRect(from, IntOffset.Zero, IntSize(from.width, from.height), IntOffset.Zero, IntSize(to.width, to.height), Paint().apply { filterQuality = FilterQuality.Low })
        return to
    }

    private class Hsl(val hue: Float, val saturation: Float, val lightness: Float)

    private fun Color.hsl(): Hsl {
        val max = maxOf(red, green, blue)
        val min = minOf(red, green, blue)
        val light = (max + min) / 2
        val d = max - min
        if (d < 0.0001f) return Hsl(0f, 0f, light)
        val hue = when (max) {
            red -> ((green - blue) / d + 6) % 6
            green -> (blue - red) / d + 2
            else -> (red - green) / d + 4
        } * 60
        return Hsl(hue.coerceIn(0f, 360f), (d / (1 - abs(2 * light - 1)).coerceAtLeast(0.0001f)).coerceIn(0f, 1f), light)
    }

    private const val HUES = 24
    private const val RADIUS = 3
}
