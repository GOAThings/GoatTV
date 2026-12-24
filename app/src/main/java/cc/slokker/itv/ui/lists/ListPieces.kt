package cc.slokker.itv.ui.lists

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import cc.slokker.itv.BuildConfig
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Testes na TV: as partes das listas novas que se podem tirar para ver quanto custa cada uma (`--es list_parts noshadow,nofade`). Nunca na
 * versão pública (BuildConfig.LIST_PARTS, ver MainActivity).
 */
internal object ListSwitches {
    /** A lista a usar em vez da escolhida nas Definições, que ficam como estão (`list:island`). */
    var style by mutableStateOf<String?>(null)
        private set
    var shadow = true
        private set

    /** As pontas macias da cápsula. */
    var fade = true
        private set

    /** O escurecer do lado (ou do cimo) do ecrã. */
    var shade = true
        private set

    /** O fio claro à volta das formas. */
    var hair = true
        private set

    /** Os cantos de dentro, entre a cápsula e a gota. */
    var soft = true
        private set
    var words = true
        private set
    var tiles = true
        private set

    /** Na lista ao lado da imagem, a imagem a encolher (sem isto fica onde está, e a lista por cima dela). */
    var picture = true
        private set

    /** A lista composta só quando se abre, em vez de já pronta. */
    var ready = true
        private set

    /** O que se passa no ecrã, no registo, para o teste saber o que mediu. */
    inline fun note(what: () -> String) {
        if (BuildConfig.LIST_PARTS) Log.i("GoatList", what())
    }

    fun forTests(parts: String) {
        val off = parts.split(',').map { it.trim() }.toSet()
        style = off.firstOrNull { it.startsWith("list:") }?.removePrefix("list:")
        shadow = "noshadow" !in off
        fade = "nofade" !in off
        shade = "noshade" !in off
        hair = "nohair" !in off
        soft = "nosoft" !in off
        words = "nowords" !in off
        tiles = "notiles" !in off
        picture = "nopicture" !in off
        ready = "noready" !in off
    }
}

/**
 * As peças das listas novas, pintadas uma vez para o tamanho deste ecrã ([unit]: um ponto do desenho em píxeis). Em cada frame só se colam: na
 * SHIELD o que custa é encher píxeis, e um degradê, um desfoque ou um recorte redondo por cima de uma área grande enche-os muitas vezes.
 */
internal class ListPieces(val unit: Float) {
    private val shadows = ConcurrentHashMap<Int, SoftShadow>()
    private val caps = ConcurrentHashMap<Int, ImageBitmap>()
    private val shades = ConcurrentHashMap<List<Pair<Float, Float>>, ImageBitmap>()

    /** Já pintadas todas (lê-se a desenhar: quem ainda não as tinha desenha-se outra vez). */
    var ready by mutableStateOf(false)

    // ---- Pintar: fora da thread do ecrã, assim que a lista se compõe. A desenhar, o que ainda não há não se vê. ----

    /** A sombra de formas com cantos até [round] (medidas do desenho). */
    fun makeShadow(round: Int) {
        shadows.getOrPut(round) { SoftShadow(round * unit, unit) }
    }

    /** As pontas da cápsula, com [wide] de largura e redondas: pretas na ponta, até nada em [high]. */
    fun makeCap(wide: Float, high: Float) {
        caps.getOrPut(1) {
            picture((wide * unit).roundToInt(), (high * unit).roundToInt()) { canvas ->
                val w = canvas.width.toFloat()
                val h = canvas.height.toFloat()
                // (Preta de todo já antes da ponta, onde o recorte dos logótipos acaba.)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(BLACK, BLACK, 0), floatArrayOf(0f, 16 / high, 1f), Shader.TileMode.CLAMP)
                }
                canvas.drawPath(Path().apply { addRoundRect(0f, 0f, w, h + w, w / 2, w / 2, Path.Direction.CW) }, paint)
            }
        }
    }

    /** O escurecer do ecrã: uma tira de um píxel, que se estica ([tall]: ao alto). [stops]: em cada sítio (0–1), quanto escurece (0–1). */
    fun makeShade(stops: List<Pair<Float, Float>>, tall: Boolean = false) {
        shades.getOrPut(stops) {
            val n = SHADE_STEPS
            picture(if (tall) 1 else n, if (tall) n else 1) { canvas ->
                val paint = Paint().apply {
                    shader = LinearGradient(
                        0f, 0f, if (tall) 0f else n.toFloat(), if (tall) n.toFloat() else 0f,
                        stops.map { (_, a) -> ((a * 255).roundToInt() shl 24) or NIGHT }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(), paint)
            }
        }
    }

    /** Um canto preto por fora de um círculo: o de cima à esquerda, com uma margem do lado de fora; os outros são ele virado (ver [corner]). */
    fun makeCorner() {
        if (corner != null) return
        val round = CORNER * unit
        val side = ceil(round * (1 + MARGIN)).toInt()
        corner = picture(side, side) { canvas ->
            canvas.drawColor(BLACK)
            canvas.drawCircle(side.toFloat(), side.toFloat(), round, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
        }
    }

    // ---- Usar ----

    /** A sombra para cantos de [round] píxeis: a que foi feita para os mais parecidos. */
    fun shadow(round: Float): SoftShadow? {
        if (!ready) return null
        var best: SoftShadow? = null
        var off = Float.MAX_VALUE
        for ((made, shadow) in shadows) abs(made * unit - round).let { if (it < off) { off = it; best = shadow } }
        return best
    }
    val cap: ImageBitmap? get() = if (ready) caps[1] else null
    fun shade(stops: List<Pair<Float, Float>>): ImageBitmap? = if (ready) shades[stops] else null

    @Volatile private var corner: ImageBitmap? = null

    /**
     * Enche de preto o canto entre um círculo com [r] píxeis de raio à volta de [x], [y] e o quadrado dele, do lado [sx], [sy] (-1 ou 1): entre a cápsula e a
     * gota, ou por fora de uma imagem redonda. Passa um pouco para lá do quadrado, para não ficar uma risca. false: ainda não está pintado.
     */
    fun DrawScope.outsideCorner(x: Float, y: Float, r: Float, sx: Float, sy: Float): Boolean {
        val image = corner?.takeIf { ready } ?: return false
        val s = r / (CORNER * unit)
        translate(x + sx * image.width * s, y + sy * image.height * s) { scale(-sx * s, -sy * s, Offset.Zero) { drawImage(image) } }
        return true
    }

    /** Um pouco de cada coisa que as listas pintam (ver [ListFace.warm]). */
    fun DrawScope.sample(image: ImageBitmap) {
        val a = 1.1f / 255
        val box = Size(60 * unit, 40 * unit)
        val black = Color.Black.copy(alpha = a)
        (shades.values + caps.values + listOfNotNull(corner, image)).forEach { drawImage(it, dstSize = IntSize(60, 40), alpha = a) }
        shadows.values.forEach { it.run { paint(50 * unit, 50 * unit, box.width, box.height, a) } }
        drawRoundRect(black, size = box, cornerRadius = CornerRadius(20 * unit))
        drawRoundRect(black, size = box, cornerRadius = CornerRadius(20 * unit), style = Stroke(2 * unit))
        drawCircle(black, 6 * unit, Offset(20 * unit, 20 * unit))
        drawArc(black, 180f, -70f, false, size = Size(40 * unit, 40 * unit), style = Stroke(2 * unit))
        drawArc(black, -90f, 200f, false, size = Size(40 * unit, 40 * unit), style = Stroke(2 * unit, cap = StrokeCap.Round))
        drawRect(black, size = box)
    }

    companion object {
        private const val BLACK = 0xFF000000.toInt()
        private const val NIGHT = 0x040508
        private const val SHADE_STEPS = 256
        private const val CORNER = 30f
        private const val MARGIN = 0.15f

        /** Uma imagem pintada uma vez e logo entregue à GPU ([gpu]; uma que ainda se pinta dentro de outra não pode estar só lá). */
        fun picture(w: Int, h: Int, gpu: Boolean = true, paint: (Canvas) -> Unit): ImageBitmap {
            val bitmap = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            paint(Canvas(bitmap))
            val fast = if (gpu && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) bitmap.copy(Bitmap.Config.HARDWARE, false) else null
            return (fast ?: bitmap.apply { prepareToDraw() }).asImageBitmap()
        }
    }
}

/**
 * A sombra de uma forma preta com cantos de [round] píxeis, já desfocada: os quatro cantos, e entre eles uma tira que se estica. Continua por baixo da
 * forma, que a tapa; por isso serve também para cantos parecidos. Só se colam os bocados que se veem.
 */
internal class SoftShadow(round: Float, unit: Float) {
    private val pad = ceil(44 * unit).toInt()
    private val under = ceil(2 * unit).toInt()
    private val corner = pad + ceil(round).toInt()
    private val side = 2 * corner + under
    private val image = ListPieces.picture(side, side) { canvas ->
        val end = (side - pad).toFloat()
        val drop = 14 * unit
        canvas.drawRoundRect(pad.toFloat(), pad + drop, end, end + drop, round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (0.46f * 255).roundToInt() shl 24
            maskFilter = BlurMaskFilter(27 * unit, BlurMaskFilter.Blur.NORMAL)
        })
    }

    /** Para uma forma com o canto em [left], [top]. */
    fun DrawScope.paint(left: Float, top: Float, width: Float, height: Float, strength: Float = 1f) {
        if (width < 1 || height < 1 || strength < 0.01f) return
        val x = left.roundToInt()
        val y = top.roundToInt()
        val right = (left + width).roundToInt()
        val bottom = (top + height).roundToInt()
        // Numa forma mais estreita do que os dois cantos, só a parte de fora de cada um.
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
        val edge = pad + under
        put(corner, 0, under, edge, x - pad + w, y - pad, toW = wide)
        put(corner, side - edge, under, edge, x - pad + w, bottom - under, toW = wide)
        put(0, corner, edge, under, x - pad, y - pad + h, toH = high)
        put(side - edge, corner, edge, under, right - under, y - pad + h, toH = high)
    }
}

/** Uma forma preta com um fio claro à volta. */
internal fun DrawScope.blackShape(left: Float, top: Float, width: Float, height: Float, round: Float, hair: Color, unit: Float) {
    val at = Offset(left, top)
    val size = Size(width, height)
    if (ListSwitches.hair) drawRoundRect(hair, at, size, CornerRadius(round), Stroke(2 * unit))
    drawRoundRect(Color.Black, at, size, CornerRadius(round))
}

/**
 * Os cantos de dentro entre a cápsula e a gota ([join], em medidas do desenho): dois bocados pequenos, em vez de um contorno das duas do tamanho da
 * lista. Só se refazem quando mudam: num passo de um canal para outro são sempre os mesmos.
 */
internal class SoftCorners {
    private val above = androidx.compose.ui.graphics.Path()
    private val below = androidx.compose.ui.graphics.Path()
    private var made = FloatArray(0)

    /** [middle]: o meio das duas formas, em píxeis; [u]: um ponto do desenho em píxeis. */
    fun DrawScope.paint(join: SoftJoin, middle: Float, u: Float, hair: Color, pieces: ListPieces) {
        if (join.sweep > -1f) return
        val r = join.r * u
        if (ListSwitches.hair) for (side in listOf(1f, -1f)) {
            // O fio por baixo: só o arco.
            val top = middle + side * join.y * u - r
            drawArc(hair, if (side > 0) join.from else -(join.from + join.sweep), join.sweep, false, Offset(join.x * u - r, top), Size(2 * r, 2 * r), style = Stroke(2 * u))
        }
        // Entre um lado e um cimo a direito (o mais das vezes) é um quarto de círculo: cola-se o que já está pintado.
        if (join.from == 180f && join.sweep == -90f && pieces.run { outsideCorner(join.x * u, middle + join.y * u, r, -1f, 1f) && outsideCorner(join.x * u, middle - join.y * u, r, -1f, -1f) }) return
        val now = floatArrayOf(join.x, join.y, join.r, join.from, join.sweep, middle, u)
        if (!now.contentEquals(made)) {
            made = now
            shape(above, join, middle, u, 1f)
            shape(below, join, middle, u, -1f)
        }
        drawPath(above, Color.Black)
        drawPath(below, Color.Black)
    }

    /** Do lado da cápsula, pelo arco, até ao cimo da gota; e volta por dentro das duas, que já são pretas. */
    private fun shape(path: androidx.compose.ui.graphics.Path, join: SoftJoin, middle: Float, u: Float, side: Float) {
        fun x(angle: Float) = (join.x + join.r * cos(Math.toRadians(angle.toDouble())).toFloat()) * u
        fun y(angle: Float) = middle + side * (join.y + join.r * sin(Math.toRadians(angle.toDouble())).toFloat()) * u
        val end = join.from + join.sweep
        path.rewind()
        path.moveTo(x(join.from), y(join.from))
        val cx = join.x * u
        val cy = middle + side * join.y * u
        val r = join.r * u
        path.arcTo(androidx.compose.ui.geometry.Rect(cx - r, cy - r, cx + r, cy + r), side * join.from, side * join.sweep, false)
        path.lineTo(x(end), y(end) + side * 4 * u)
        path.lineTo(x(join.from) - 2 * u, y(end) + side * 4 * u)
        path.lineTo(x(join.from) - 2 * u, y(join.from))
        path.close()
    }
}

/** Uma imagem virada ao contrário de cima para baixo. */
internal fun DrawScope.upsideDown(middle: Float, block: DrawScope.() -> Unit) = scale(1f, -1f, Offset(0f, middle)) { block() }
