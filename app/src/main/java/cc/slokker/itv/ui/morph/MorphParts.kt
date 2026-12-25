package cc.slokker.itv.ui.morph

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.slokker.itv.ui.glass.shadowPicture
import cc.slokker.itv.ui.tablet.LocalDesktop
import kotlin.math.ceil
import kotlin.math.roundToInt

/*
 * Como se desenham as formas pretas que saem de um botão (ver GrowShape e BarChoices). É sempre uma só peça preta, com uma pílula branca que
 * diz onde se está.
 */

/** A cor das letras por baixo da pílula branca. */
internal val MORPH_INK = Color(0xFF0B0C10)

/** Desfocar só é barato no Windows e a partir do Android 12; sem isso, as coisas só se apagam. */
private val BLURS = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * A nascer ou a sair: [seen] diz quanto já se vê, e quanto falta para ficar nítido ([blur], em píxeis, com nada à vista). O desfoque vai por
 * degraus ([BLUR_STEPS]): para a placa gráfica cada tamanho é um programa novo, e ela para a fazê-lo da primeira vez.
 */
internal fun GraphicsLayerScope.appear(seen: Float, blur: Float) {
    alpha = seen
    val soft = (1 - seen) * blur * BLUR_RADIUS
    soften(if (seen > 0.01f) BLUR_STEPS.lastOrNull { it <= soft * 1.25f } else null)
}

internal fun GraphicsLayerScope.soften(step: Float?) {
    renderEffect = if (step == null || !BLURS) null else BlurEffect(step, step, TileMode.Decal)
}

/** Os desfoques que há, em píxeis. */
internal val BLUR_STEPS = listOf(1.6f, 4f, 7f, 11f, 17f, 25f)

/** Os filmes contam o desfoque pelo desvio padrão; aqui conta-se pelo raio. */
internal const val BLUR_RADIUS = 1.7f

/**
 * A forma: uma sombra macia à volta, o preto por dentro (a nascer, ainda com o branco da pílula: [black] de 0 a 1) e uma orla muito fina.
 * [edge]: quanto a sombra e a orla já se veem. [ready]: a sombra já pintada (ver [MorphShade]).
 */
internal fun DrawScope.morphShape(left: Float, top: Float, width: Float, height: Float, round: Float, black: Float = 1f, edge: Float = 1f, seen: Float = 1f, ready: MorphShade? = null) {
    if (width < 1f || height < 1f || seen <= 0f) return
    val at = Offset(left, top)
    val size = Size(width, height)
    val shade = edge * seen
    if (ready != null) {
        ready.run { paint(left, top, width, height, shade) }
    } else if (shade > 0.01f) {
        val ring = REACH.toPx() / RINGS
        val down = DOWN.toPx()
        val line = Stroke(ring)
        for (i in 0 until RINGS) {
            val rest = 1f - (i + 0.5f) / RINGS
            val grow = ring * (i + 0.5f)
            drawRoundRect(
                Color.Black, Offset(left - grow, top - grow + down), Size(width + 2 * grow, height + 2 * grow), CornerRadius(round + grow),
                alpha = SHADOW * shade * rest * rest, style = line,
            )
        }
        drawRoundRect(Color.Black, Offset(left, top + down), size, CornerRadius(round), alpha = SHADOW * shade)
    }
    drawRoundRect(lerp(Color.White, Color.Black, black), at, size, CornerRadius(round), alpha = seen)
    val line = 1.dp.toPx()
    if (shade > 0.01f && width > 2 * line) {
        drawRoundRect(
            Color.White, Offset(left + line / 2, top + line / 2), Size(width - line, height - line), CornerRadius((round - line / 2).coerceAtLeast(0f)),
            alpha = 0.11f * shade, style = Stroke(line),
        )
    }
}

/**
 * A sombra de uma forma com cantos até [round] píxeis, já desfocada: os quatro cantos e, entre eles, um bocado que se estica. Em anéis, pintada outra vez a cada
 * frame, era numa TV o que mais custava num menu a abrir.
 */
internal class MorphShade(round: Float, density: Density) {
    private val drop = with(density) { DOWN.toPx() }
    private val blur = with(density) { SOFT.toPx() }
    private val pad = ceil(blur * 1.6f + drop).toInt()
    private val corner = pad + ceil(round).toInt()
    private val side = 2 * corner + MIDDLE
    private val image = shadowPicture(FloatArray(4) { round }, side - 2 * pad, pad, blur, drop)

    fun DrawScope.paint(left: Float, top: Float, width: Float, height: Float, strength: Float) {
        if (strength < 0.01f) return
        val x = left.roundToInt()
        val y = top.roundToInt()
        val right = (left + width).roundToInt()
        val bottom = (top + height).roundToInt()
        // Numa forma mais pequena do que os dois cantos, só a parte de fora de cada um.
        val w = minOf(corner, pad + (right - x) / 2)
        val h = minOf(corner, pad + (bottom - y) / 2)
        val alpha = strength.coerceAtMost(1f)
        fun put(fromX: Int, fromY: Int, fromW: Int, fromH: Int, toX: Int, toY: Int, toW: Int = fromW, toH: Int = fromH) {
            if (toW > 0 && toH > 0) drawImage(image, IntOffset(fromX, fromY), IntSize(fromW, fromH), IntOffset(toX, toY), IntSize(toW, toH), alpha)
        }
        put(0, 0, w, h, x - pad, y - pad)
        put(side - w, 0, w, h, right + pad - w, y - pad)
        put(0, side - h, w, h, x - pad, bottom + pad - h)
        put(side - w, side - h, w, h, right + pad - w, bottom + pad - h)
        val wide = right - x + 2 * (pad - w)
        val high = bottom - y + 2 * (pad - h)
        put(corner, 0, MIDDLE, pad, x - pad + w, y - pad, toW = wide)
        put(corner, side - pad, MIDDLE, pad, x - pad + w, bottom, toW = wide)
        put(0, corner, pad, MIDDLE, x - pad, y - pad + h, toH = high)
        put(side - pad, corner, pad, MIDDLE, right, y - pad + h, toH = high)
    }

    private companion object {
        const val MIDDLE = 2
    }
}

/** A sombra pronta para cantos de [round]; null num computador, onde os anéis não custam nada. */
@Composable
internal fun rememberMorphShade(round: Dp): MorphShade? {
    if (LocalDesktop.current != null) return null
    val density = LocalDensity.current
    return remember(density, round) { MorphShade(with(density) { round.toPx() }, density) }
}

/** Um retângulo redondo dentro de uma camada: o que dela se vê. */
internal class RoundWindow(private val left: Float, private val top: Float, private val right: Float, private val bottom: Float, private val round: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        if (round <= 0f) Outline.Rectangle(Rect(left, top, right, bottom)) else Outline.Rounded(RoundRect(left, top, right, bottom, CornerRadius(round)))
}

/** A sombra: quanto escurece junto à forma, até onde chega, quanto desce, e em quantos anéis se apaga. */
private const val SHADOW = 0.32f
private const val RINGS = 12
private val REACH = 34.dp
private val DOWN = 12.dp
private val SOFT = 22.dp
