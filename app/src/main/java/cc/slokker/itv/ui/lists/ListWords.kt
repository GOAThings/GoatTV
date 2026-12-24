package cc.slokker.itv.ui.lists

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
    /** Quanto falta, só o tempo ("67 min"). */
    val minutes: String? = null,
)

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

/** Os símbolos das palavras. */
internal class WordIcons(val star: Painter, val lock: Painter)

/** Palavras já medidas; [width] e [height] nas medidas do desenho. */
internal interface ListText {
    val width: Float
    val height: Float
}

/**
 * A linha do nome de um canal, em letra de [px]: o número (mais apagado), o nome, e os sinais dele: a estrela, o cadeado, a qualidade e o ponto de
 * "a ver". No máximo com [most]; o que não cabe é o fim do nome.
 */
internal class TitleLine(type: ListType, private val info: ChannelInfo, px: Float, weight: Int, line: Float, tracking: Float, most: Float) : ListText {
    private val u = type.unit

    /** Os sinais são os desenhados para uma letra de 26. */
    private val k = type.scale * px / 26
    private val number = info.number?.let { type.line(it, type.style(px, 500, line, tracking * 0.6f).tabular) }
    private val quality = info.quality?.let { type.line(it, type.style(12.5f * px / 26, 800, 15f * px / 26, 0.6f)) }

    /** O que os sinais ocupam depois do nome. */
    private val signs = (if (info.favorite) 30 * k else 0f) + (if (info.locked) 28 * k else 0f) + (quality?.let { it.size.width / u + 26 * k } ?: 0f) + (if (info.live) 20 * k else 0f)
    private val before = number?.let { it.size.width / u + 11 * k } ?: 0f
    private val name = type.line(info.name, type.style(px, weight, line, tracking), (most - before - signs).coerceAtLeast(4.6f * px))
    override val width = before + name.size.width / u + signs
    override val height = name.size.height / u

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
        fun icon(painter: Painter, side: Float, gap: Float, color: Color) {
            val s = side * k * u
            translate(put(at + gap * k * u, s), middle - s / 2) { with(painter) { draw(Size(s, s), alpha, ColorFilter.tint(color)) } }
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

/**
 * As palavras de um canal na gota da ilha ao lado: em cima o nome dele; por baixo o que está a dar; e a barra com o que falta. Medem-se fora da
 * thread do ecrã, para os canais à volta do escolhido, e depois só se pintam.
 */
internal class ChannelWords(type: ListType, private val info: ChannelInfo, most: Float) : ListText {
    private val u = type.unit
    private val k = type.scale
    private val title = TitleLine(type, info, 26f, 700, 31f, -0.7f, most)
    private val programme = info.programme?.let { type.line(it, type.style(18f, 500, 23f, -0.15f), most) }
    private val left = info.left?.let { type.line(it, type.style(15.5f, 500, 19f).tabular) }
    override val width = maxOf(title.width, (programme?.size?.width ?: 0) / u, left?.let { BAR + 13 * k + it.size.width / u } ?: 0f)
    private val line1 = title.height
    private val line2 = programme?.let { it.size.height / u + 1 } ?: 0f
    private val line3 = left?.let { it.size.height / u + 9 * k } ?: 0f
    override val height = line1 + line2 + line3

    /** Pinta-as com o canto em [x], [y] (píxeis), a começar do lado de onde se lê. */
    fun DrawScope.paint(x: Float, y: Float, alpha: Float, accent: Accent, icons: WordIcons) {
        if (alpha < 0.01f) return
        val rtl = layoutDirection == LayoutDirection.Rtl
        val all = width * u
        fun put(at: Float, w: Float) = if (rtl) x + all - at - w else x + at
        title.run { paint(x, y, all, alpha, icons) }
        programme?.let { drawText(it, Said, Offset(put(0f, it.size.width.toFloat()), y + (line1 + 1) * u), alpha) }
        left?.let {
            val top = y + (line1 + line2 + 9 * k) * u
            val w = all - it.size.width - 13 * k * u
            val h = 4 * u
            programmeBar(Offset(put(0f, w), top + it.size.height / 2f - h / 2), w, h, info.done, accent, alpha)
            drawText(it, Quiet, Offset(put(all - it.size.width, it.size.width.toFloat()), top), alpha)
        }
    }

    private companion object {
        /** A barra tem pelo menos isto. */
        const val BAR = 150f
        val Said = Color.White.copy(alpha = 0.80f)
        val Quiet = Color.White.copy(alpha = 0.62f)
    }
}

/** Uma linha de palavras em vez de um canal: um grupo, uma lista de canais, uma opção dela ou um botão. */
internal class WordRow(
    val id: String,
    val name: String,
    /** À direita: quantos canais tem, ou de que tipo é. */
    val end: () -> String?,
    /** O mesmo por extenso, para as listas em que fica por baixo do nome ("21 canais"). */
    val more: () -> String? = end,
    val icon: Painter? = null,
    /** É um dos botões ao pé dos grupos (ver [ListFace.buttonsInRows]). */
    val button: Boolean = false,
    val lock: Lock = Lock.NONE,
    /** É a que está a uso. */
    val check: Boolean = false,
    val onHold: (() -> Unit)? = null,
    val onPick: () -> Unit,
) {
    enum class Lock { NONE, CLOSED, OPEN }
}

/** Uma [WordRow] já medida, para caber em [room] (medidas do desenho). */
internal class RowWords(type: ListType, val row: WordRow, room: Float) : ListText {
    val end = row.end()?.let { type.line(it, type.style(15.5f, 500, 20f).tabular) }
    private val taken = (end?.let { it.size.width / type.unit + 14 } ?: 0f) + (if (row.lock != WordRow.Lock.NONE) 26 else 0) + (if (row.check) 28 else 0)
    val name = type.line(row.name, type.style(22f, 600, 28f, -0.45f), min(room, room - taken))
    override val width = room
    override val height = name.size.height / type.unit
}
