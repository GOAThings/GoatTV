package cc.slokker.itv.ui.lists

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import cc.slokker.itv.ui.theme.Accent
import cc.slokker.itv.ui.theme.ItvFont
import cc.slokker.itv.ui.theme.tabular
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** O que se diz do canal escolhido numa lista nova: tudo o que a linha dele diz na lista clássica. */
internal data class ChannelInfo(
    val name: String,
    /** O número, se está ligado nas Definições. */
    val number: String?,
    /** O que está a dar, "Sem informação", ou nada (com o guia desligado nas listas). */
    val programme: String?,
    /** Quanto falta, e quanto do programa já passou; null sem guia. */
    val left: String?,
    val done: Float,
    val favorite: Boolean,
    val locked: Boolean,
    /** É o que se está a ver. */
    val live: Boolean,
    /** Modo TV Pro: a melhor qualidade que ele tem ("FHD"). */
    val quality: String?,
)

/**
 * Onde se medem e pintam as letras antes de serem precisas: fora da thread do ecrã. No Windows não, porque lá só a thread do ecrã lhes pode mexer (a app ia
 * abaixo): ficam nela, e quem tem várias para fazer deixa passar os frames entre duas (yield).
 */
internal object Letters {
    private val anywhere = System.getProperty("java.vm.name") == "Dalvik"

    suspend fun <T> work(block: suspend CoroutineScope.() -> T): T = withContext(if (anywhere) Dispatchers.Default else Dispatchers.Main, block)

    /** Para quem já está fora da thread do ecrã. */
    suspend fun paint(block: () -> Unit) = if (anywhere) block() else withContext(Dispatchers.Main) { block() }
}

/** As medidas do desenho (1280 na largura do ecrã) em pontos do ecrã: letras com o "Tamanho do texto" das Definições ([scale]). */
internal class ListType(fonts: FontFamily.Resolver, val density: Density, val direction: LayoutDirection, val unit: Float, val scale: Float) {
    private val measurer = TextMeasurer(fonts, density, direction, cacheSize = 0)

    fun size(px: Float): TextUnit = (px * unit * scale / (density.density * density.fontScale)).sp

    fun style(px: Float, weight: Int, line: Float, tracking: Float = 0f) = TextStyle(
        fontFamily = ItvFont, fontWeight = FontWeight(weight), fontSize = size(px), lineHeight = size(line),
        // Em árabe, o espaço entre as letras partia as ligações da escrita.
        letterSpacing = size(if (direction == LayoutDirection.Rtl) 0f else tracking),
    )

    /** Um texto que pode ter mais linhas. */
    fun block(text: String, style: TextStyle, most: Float, lines: Int): TextLayoutResult = synchronized(measurer) {
        measurer.measure(text, style, TextOverflow.Ellipsis, maxLines = lines, constraints = Constraints(maxWidth = (most * unit).roundToInt().coerceAtLeast(1)))
    }

    /** Uma linha só, no máximo com [most] (medidas do desenho). Mede-se em qualquer thread, uma de cada vez. */
    fun line(text: String, style: TextStyle, most: Float = Float.MAX_VALUE): TextLayoutResult = synchronized(measurer) {
        measurer.measure(
            text, style, TextOverflow.Ellipsis, softWrap = false, maxLines = 1,
            constraints = if (most == Float.MAX_VALUE) Constraints() else Constraints(maxWidth = (most * unit).roundToInt().coerceAtLeast(1)),
        )
    }
}

/** [ListType] para o ecrã e a língua de agora; [unit]: um ponto do desenho em píxeis. */
@Composable
internal fun rememberListType(unit: Float, scale: Float): ListType {
    val fonts = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    return remember(fonts, density, direction, unit, scale) { ListType(fonts, density, direction, unit, scale) }
}

/** Os símbolos das palavras, já pintados de branco (também se usam fora da thread do ecrã). */
internal class WordIcons(val star: ImageBitmap, val lock: ImageBitmap)

/** Com que se pintam as palavras. */
internal class WordPaint(val type: ListType, val icons: WordIcons, val accent: Accent)

/**
 * Palavras já medidas ([width] e [height] nas medidas do desenho) e, a seguir, já pintadas ([bake], fora da thread do ecrã): em cada frame só se
 * cola a imagem delas. Enquanto não há imagem pintam-se letra a letra.
 */
internal abstract class ListText {
    abstract val width: Float
    abstract val height: Float
    abstract fun bake(with: WordPaint)

    /** Uma imagem com [w] por [h] (medidas do desenho), e a margem [PAD] à volta para as letras que saem um pouco da linha. */
    protected fun picture(with: WordPaint, w: Float, h: Float, scale: Float = 1f, paint: DrawScope.() -> Unit): ImageBitmap {
        val u = with.type.unit
        val wide = (w * scale + 2 * PAD) * u
        val high = (h * scale + 2 * PAD) * u
        return ListPieces.picture(ceil(wide).toInt(), ceil(high).toInt()) { canvas ->
            CanvasDrawScope().draw(with.type.density, with.type.direction, Canvas(canvas), Size(wide, high)) {
                translate(PAD * u, PAD * u) { scale(scale, scale, Offset.Zero, paint) }
            }
        }
    }

    companion object {
        const val PAD = 3f
    }
}

/** Cola uma imagem de palavras ([ListText.bake]) com elas a começar em [x], [y] (píxeis). */
internal fun DrawScope.paste(picture: ImageBitmap, x: Float, y: Float, unit: Float, alpha: Float, scale: Float = 1f) {
    val left = x - ListText.PAD * unit * scale
    val top = y - ListText.PAD * unit * scale
    if (scale == 1f) drawImage(picture, Offset(left, top), alpha = alpha)
    else translate(left, top) { scale(scale, scale, Offset.Zero) { drawImage(picture, alpha = alpha) } }
}

/**
 * A linha do nome de um canal, em letra de [px]: o número (mais apagado), o nome, e os sinais dele: a estrela, o cadeado, a qualidade e o ponto de
 * "a ver". No máximo com [most]; o que não cabe é o fim do nome.
 */
internal class TitleLine(type: ListType, private val info: ChannelInfo, px: Float, weight: Int, line: Float, tracking: Float, most: Float) {
    private val u = type.unit

    /** Os sinais são os desenhados para uma letra de 26. */
    private val k = type.scale * px / 26
    private val number = info.number?.let { type.line(it, type.style(px, 500, line, tracking * 0.6f).tabular) }
    private val quality = info.quality?.let { type.line(it, type.style(12.5f * px / 26, 800, 15f * px / 26, 0.6f)) }

    /** O que os sinais ocupam depois do nome. */
    private val signs = (if (info.favorite) 30 * k else 0f) + (if (info.locked) 28 * k else 0f) + (quality?.let { it.size.width / u + 26 * k } ?: 0f) + (if (info.live) 20 * k else 0f)
    private val before = number?.let { it.size.width / u + 11 * k } ?: 0f
    private val name = type.line(info.name, type.style(px, weight, line, tracking), (most - before - signs).coerceAtLeast(4.6f * px))
    val width = before + name.size.width / u + signs
    val height = name.size.height / u

    /** Pinta-a com o canto em [x], [y] (píxeis), a começar do lado de onde se lê; [all]: a largura do bloco em que está. */
    fun DrawScope.paint(x: Float, y: Float, all: Float, alpha: Float, icons: WordIcons) {
        val rtl = layoutDirection == LayoutDirection.Rtl
        // Do lado de onde se lê: [at] a contar do princípio, com [w] de largura.
        fun put(at: Float, w: Float) = if (rtl) x + all - at - w else x + at
        var at = 0f
        number?.let {
            drawText(it, Faint, Offset(put(0f, it.size.width.toFloat()), y), alpha)
            at = before * u
        }
        drawText(name, Color.White, Offset(put(at, name.size.width.toFloat()), y), alpha)
        at += name.size.width
        val middle = y + name.size.height / 2f
        fun icon(image: ImageBitmap, side: Float, gap: Float, color: Color) {
            val s = side * k * u
            translate(put(at + gap * k * u, s), middle - s / 2) {
                scale(s / image.width, s / image.height, Offset.Zero) { drawImage(image, alpha = alpha, colorFilter = ColorFilter.tint(color)) }
            }
        }
        if (info.favorite) {
            icon(icons.star, 21f, 9f, Gold)
            at += 30 * k * u
        }
        if (info.locked) {
            icon(icons.lock, 19f, 9f, Soft)
            at += 28 * k * u
        }
        quality?.let {
            val w = it.size.width + 14 * k * u
            val h = it.size.height + 5 * k * u
            val from = put(at + 12 * k * u, w)
            drawRoundRect(Soft, Offset(from, middle - h / 2), Size(w, h), CornerRadius(6 * k * u), Stroke(1.4f * u), alpha = alpha * 0.55f)
            drawText(it, Soft, Offset(from + 7 * k * u, middle - it.size.height / 2f), alpha)
            at += w + 12 * k * u
        }
        if (info.live) drawCircle(Live, 4.5f * k * u, Offset(put(at + 11 * k * u, 9 * k * u) + 4.5f * k * u, middle), alpha)
    }

    companion object {
        val Faint = Color.White.copy(alpha = 0.46f)
        val Soft = Color.White.copy(alpha = 0.74f)
        val Gold = Color(0xFFFFC83D)
        val Live = Color(0xFFF2777E)
    }
}

/** A barra do programa: quanto já passou dele. */
internal fun DrawScope.programmeBar(from: Offset, w: Float, h: Float, done: Float, accent: Accent, alpha: Float) {
    val rtl = layoutDirection == LayoutDirection.Rtl
    val round = CornerRadius(h / 2)
    drawRoundRect(Color.White, from, Size(w, h), round, alpha = 0.20f * alpha)
    if (done <= 0) return
    val long = max(h, w * done.coerceAtMost(1f))
    val colors = if (rtl) listOf(accent.end, accent.start) else listOf(accent.start, accent.end)
    drawRoundRect(Brush.horizontalGradient(colors, from.x, from.x + w), Offset(if (rtl) from.x + w - long else from.x, from.y), Size(long, h), round, alpha = alpha)
}

/** Uma linha de palavras em vez de um canal: um grupo, uma lista de canais ou uma opção dela. */
internal class WordRow(
    val id: String,
    val name: String,
    /** Por baixo do nome: quantos canais tem ("21 canais"), ou de que tipo é. */
    val more: () -> String? = { null },
    val lock: Lock = Lock.NONE,
    /** É a que está a uso. */
    val check: Boolean = false,
    val onHold: (() -> Unit)? = null,
    val onPick: () -> Unit,
) {
    enum class Lock { NONE, CLOSED, OPEN }
}

/** Um símbolo branco com [side] píxeis de lado, com o canto em [x], [y]. */
internal fun DrawScope.sign(image: ImageBitmap, x: Float, y: Float, side: Float, alpha: Float) =
    translate(x, y) { scale(side / image.width, side / image.height, Offset.Zero) { drawImage(image, alpha = alpha) } }

/** Um símbolo pintado de branco uma vez, com [side] píxeis de lado. */
@Composable
internal fun rememberSign(icon: ImageVector, side: Float): ImageBitmap {
    val painter = rememberVectorPainter(icon)
    val density = LocalDensity.current
    return remember(icon, side) {
        val s = ceil(side).toInt()
        ListPieces.picture(s, s, gpu = false) { canvas ->
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(canvas), Size(s.toFloat(), s.toFloat())) {
                with(painter) { draw(size, colorFilter = ColorFilter.tint(Color.White)) }
            }
        }
    }
}
