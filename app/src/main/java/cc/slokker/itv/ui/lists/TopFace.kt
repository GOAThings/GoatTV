package cc.slokker.itv.ui.lists

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.island.IslandColors
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.island.TurningRing
import cc.slokker.itv.ui.island.Window
import cc.slokker.itv.ui.theme.Accent
import cc.slokker.itv.ui.theme.tabular
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * A lista na ilha: a ilha dos avisos abre-se numa linha com o canal, e é nela que se anda pelos canais. Tudo o que se mexe está no [TopList]; aqui
 * desenha-se. Enquanto está aberta, os avisos esperam ([IslandHost.hold]); o canal a voltar vê-se numa gota pequena ao lado.
 */
@Stable
internal class TopFace : ListFace() {
    override val motion = TopList()
    override val tile = TileShape(TopList.TILE_WIDTH, TopList.TILE_HEIGHT, TopList.TILE_RADIUS, 1f)
    override val ahead = 8
    override val buttonsInRows get() = true
    override val flies get() = true
    override val overIsland get() = true
    private val ring = HoldRing()
    private val rtl get() = state.rtl

    override fun words(type: ListType, info: ChannelInfo) = TopWords(type, info)
    override fun row(type: ListType, row: WordRow) = TopRow(type, row)
    override fun said(type: ListType) = type.style(16.5f, 450, 21f)

    override fun fit(wide: Float, high: Float, type: ListType, guide: Float) {
        motion.screen = high
        motion.wide = wide
        motion.guideWidth = guide
        motion.line = TopList.LINE * type.scale.coerceIn(1f, 1.3f)
        motion.ask.row = ListAsk.ROW * type.scale.coerceAtLeast(1f)
        motion.ask.head = motion.high + 2
        motion.ask.most = high - TopList.TOP - TopList.GUIDE_EDGE
    }

    override fun says(words: ListText?) {
        motion.groupsCount = state.rows.size
    }

    override fun prepare(pieces: ListPieces) {
        pieces.makeShadow(46)
        pieces.makeShade(Shade, tall = true)
    }

    override fun flight(now: Double, look: ListLook, tile: ImageBitmap?, channel: Channel, wide: Float, rtl: Boolean): IslandHost.Arrival? {
        if (now < motion.fliesAt) return null
        val u = look.unit
        val w = motion.width(now) * u
        val h = motion.height(now) * u
        return IslandHost.Arrival(
            IslandFlight((wide - w) / 2, motion.top(now) * u, w, h, now), radius = motion.radius(now) * u, tile, channel,
            tileX = (TopList.ROW_LEFT + TopList.TILE_WIDTH / 2) * u - (TopList.WIDTH * u - w) / 2, tileWidth = TopList.TILE_WIDTH * u,
        )
    }

    @Composable
    override fun BoxScope.Layers() {
        // O cimo do ecrã escurece só um pouco.
        Spacer(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .fillMaxHeight(SHADE)
                .graphicsLayer {
                    alpha = motion.shade(clock.now) * motion.alpha(clock.now)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawBehind { look?.pieces?.shade(Shade)?.let { if (ListSwitches.shade) drawImage(it, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())) } },
        )
        // O guia, por baixo da ilha: só enquanto há um.
        if (state.guide != null) Spacer(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = motion.alpha(clock.now)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawBehind { guideShape() },
        )
        Spacer(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = motion.alpha(clock.now)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawBehind { draw() },
        )
        Reconnecting()
    }

    /** O canal caiu enquanto a lista está aberta: uma gota pequena ao lado dela, com o anel a rodar. */
    @Composable
    private fun BoxScope.Reconnecting() {
        val on = state.shown && state.island?.reconnecting == true
        val seen = remember { Animatable(0f) }
        LaunchedEffect(on) { seen.animateTo(if (on) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 260f)) }
        if (!on && seen.value == 0f) return
        Box(
            Modifier
                .align(Alignment.TopCenter)
                // (Sai de dentro da ilha para o lado.)
                .offset(x = DESIGN * (TopList.WIDTH / 2 + SMALL / 2 + 12), y = DESIGN * (TopList.TOP + TopList.HEIGHT / 2 - SMALL / 2))
                .size(DESIGN * SMALL)
                .graphicsLayer {
                    val s = seen.value.coerceAtLeast(0f)
                    alpha = motion.alpha(clock.now) * s.coerceAtMost(1f)
                    translationX = -(1 - s) * DESIGN.toPx() * SMALL * (if (rtl) -1 else 1)
                    scaleX = 0.6f + 0.4f * s
                    scaleY = scaleX
                }
                .drawBehind { drawCircle(Color.Black) },
            contentAlignment = Alignment.Center,
        ) { TurningRing(IslandColors.Amber) }
    }

    override fun guideAlpha(now: Double): Float = motion.guideWords(now) * motion.alpha(now)

    override fun BoxScope.guidePlace(width: Dp, unit: Float, rtl: Boolean): Modifier {
        val top = TopList.TOP + TopList.HEIGHT + motion.line - TopList.LINE + TopList.GUIDE_GAP
        return Modifier
            .align(Alignment.TopCenter)
            .offset(y = DESIGN * top)
            .width(width)
            .height(DESIGN * (motion.screen - TopList.GUIDE_EDGE - top))

            .graphicsLayer {
                val now = clock.now
                alpha = guideAlpha(now)
                compositingStrategy = CompositingStrategy.ModulateAlpha
                clip = true
                shape = Window(0f, (motion.guideTop(now) - top) * unit, size.width, (motion.guideBottom(now) - top) * unit, motion.guideRadius(now) * unit)
            }
    }

    // ---- O desenho ----

    private fun DrawScope.guideShape() {
        val t = clock.now
        if (!motion.guideSeen(t)) return
        val u = look?.unit ?: return
        val top = motion.guideTop(t) * u
        val h = motion.guideBottom(t) * u - top
        if (h < 1) return
        val r = motion.guideRadius(t) * u
        val w = motion.guideWidth * u
        val left = (size.width - w) / 2
        if (ListSwitches.shadow) look?.pieces?.shadow(r)?.run { paint(left, top, w, h) }
        blackShape(left, top, w, h, r, Hair, u)
    }


    private fun DrawScope.draw() {
        val t = clock.now
        val look = look ?: return
        if (!motion.seen(t)) return warm(look)
        look.tiles.painted
        val u = look.unit
        val w = motion.width(t) * u
        val h = motion.height(t) * u
        val left = (size.width - w) / 2
        val top = motion.top(t) * u
        val r = motion.radius(t) * u
        if (ListSwitches.shadow) look.pieces.shadow(r)?.run { paint(left, top, w, h) }
        blackShape(left, top, w, h, r, Hair, u)
        val words = motion.words(t)
        val at = motion.position(t)
        // Cortadas a direito, um pouco por dentro: o que está para lá disso é preto, e um recorte redondo custava em cada uma delas.
        clipRect(left + CUT * u, top + CUT * u, left + w - CUT * u, top + h - CUT * u) {
            val mark = motion.markAlpha(t)
            if (mark > 0.01f) {
                val high = (motion.line - TopList.MARK_LESS) * u
                val edge = TopList.MARK_EDGE * u
                drawRoundRect(Color.White, Offset(left + edge, top + (h - high) / 2), Size(w - 2 * edge, high), CornerRadius(TopList.MARK_RADIUS * u), alpha = 0.115f * mark)
            }
            for (i in ceil(at - 3.2f).toInt()..floor(at + 3.2f).toInt()) {
                val d = i - at
                val alpha = motion.rowAlpha(d, t)
                val y = motion.rowY(d, t) * u
                if (alpha < 0.01f || y + motion.line * u / 2 < top || y - motion.line * u / 2 > top + h) continue
                scale(motion.rowScale(d, t), motion.rowScale(d, t), Offset(size.width / 2, y)) { if (words) group(i, y, look, alpha) else channel(i, y, look, alpha) }
            }
            // Por baixo do canal, as listas de favoritos em que ele está.
            if (!words && motion.ask.seen(t)) askRows(state, look, motion.ask, t, motion.top(t), TopWords.START - 20, TopList.WIDTH - 20) { at, wide -> side(at, wide) }
        }
    }

    /** Uma linha tem sempre a largura da ilha aberta, ao meio: [x] conta-se do princípio dela. */
    private fun DrawScope.side(x: Float, wide: Float): Float {
        val u = look!!.unit
        val left = (size.width - TopList.WIDTH * u) / 2
        return if (rtl) left + TopList.WIDTH * u - x - wide else left + x
    }

    private fun DrawScope.channel(i: Int, y: Float, look: ListLook, alpha: Float) {
        val ch = state.channel(i) ?: return
        val u = look.unit
        val w = TopList.TILE_WIDTH * u
        val h = TopList.TILE_HEIGHT * u
        val x = side(TopList.ROW_LEFT * u, w)
        val image = look.tiles[ch]
        if (!ListSwitches.tiles) Unit
        else if (image == null) drawRoundRect(Empty, Offset(x, y - h / 2), Size(w, h), CornerRadius(TopList.TILE_RADIUS * u), alpha = alpha)
        else translate(x, y - h / 2) { scale(w / image.width, h / image.height, Offset.Zero) { drawImage(image, alpha = alpha) } }
        if (i == state.at) ring.run { paint(state, clock.now, x + w / 2, y, w, h, TopList.TILE_RADIUS * u, u) }
        if (!ListSwitches.words) return
        val asks = state.asks?.question?.takeIf { i == state.at }
        val question = if (asks == null) 0f else motion.ask.question(clock.now)
        (state.words?.get(ch) as? TopWords)?.run { paint(y, alpha, look.accent, look.icons, 1 - question, asks) { at, wide -> side(at, wide) } }
    }

    private fun DrawScope.group(i: Int, y: Float, look: ListLook, alpha: Float) {
        if (i !in state.rows.indices) return
        val u = look.unit
        val words = look.rows[i] as TopRow
        val w = TopList.TILE_WIDTH * u
        val h = TopList.TILE_HEIGHT * u
        val x = side(TopList.ROW_LEFT * u, w)
        drawRoundRect(Empty, Offset(x, y - h / 2), Size(w, h), CornerRadius(TopList.TILE_RADIUS * u), alpha = alpha)
        words.row.icon?.let { translate(x + w / 2 - 13 * u, y - 13 * u) { with(it) { draw(Size(26 * u, 26 * u), alpha * 0.92f, ColorFilter.tint(Color.White)) } } }
        if (ListSwitches.words) words.run { paint(y, alpha, look.icons) { at, wide -> side(at, wide) } }
        var end = TopList.WIDTH - TopList.ROW_RIGHT - 4
        fun icon(image: ImageBitmap, big: Float) {
            end -= big
            sign(image, side(end * u, big * u), y - big * u / 2, big * u, alpha * 0.8f)
            end -= 14
        }
        if (words.row.check) icon(look.check, 24f)
        when (words.row.lock) {
            WordRow.Lock.NONE -> Unit
            WordRow.Lock.CLOSED -> icon(look.icons.lock, 20f)
            WordRow.Lock.OPEN -> icon(look.open, 20f)
        }
    }

    private companion object {
        /** Até onde o cimo do ecrã escurece. */
        const val SHADE = 0.62f

        /** A gota de um canal que caiu. */
        const val SMALL = 44f

        /** Onde as linhas se cortam: já por dentro dos cantos redondos, onde os mosaicos nunca chegam. */
        const val CUT = 9f
        val Hair = Color.White.copy(alpha = 0.10f)
        val Empty = Color(0xFF20242E)
        val Shade = listOf(0f to 0.42f, 0.71f to 0.12f, 1f to 0f)
    }
}

/** Uma linha da ilha: o nome do canal, o que está a dar, e no fim quanto falta, com um anel do que já passou. */
internal class TopWords(type: ListType, private val info: ChannelInfo) : ListText() {
    private val u = type.unit
    private val left = info.minutes?.let { type.line(it, type.style(16f, 500, 20f).tabular) }

    /** O que o fim da linha ocupa. */
    private val end = left?.let { it.size.width / u + 12 + RING + TopList.ROW_GAP } ?: 0f
    private val room = TopList.WIDTH - START - TopList.ROW_RIGHT - end
    private val title = TitleLine(type, info, 21f, 670, 26f, -0.5f, room)
    private val programme = info.programme?.let { type.line(it, type.style(16.5f, 450, 21f), room) }
    override val width = TopList.WIDTH
    override val height = title.height + (programme?.let { it.size.height / u } ?: 0f)

    @Volatile private var picture: ImageBitmap? = null

    /** (Do princípio das palavras até ao fim da linha.) */
    override fun bake(with: WordPaint) {
        val rtl = with.type.direction == LayoutDirection.Rtl
        if (picture == null) picture = picture(with, WORDS, height) {
            letters(height * u / 2, 1f, with.accent, with.icons) { at, wide -> if (rtl) TopList.WIDTH * u - at - wide else at - START * u }
        }
    }

    /**
     * [y]: o meio da linha; [side]: onde fica o que começa a tantos píxeis do princípio dela, e tem tantos de largura. [rest]: quanto se vê do que não é o
     * nome; no lugar do programa aparece a [question] (as listas de favoritos).
     */
    fun DrawScope.paint(y: Float, alpha: Float, accent: Accent, icons: WordIcons, rest: Float, question: TextLayoutResult?, side: (Float, Float) -> Float) {
        fun all(alpha: Float) = picture?.let { paste(it, round(side(START * u, WORDS * u)), y - round(height * u / 2), u, alpha) } ?: letters(y, alpha, accent, icons, side)
        if (rest > 0.99f || question == null) return all(alpha)
        val line = y - height * u / 2 + title.height * u
        val from = side(START * u, room * u)
        clipRect(from, 0f, from + room * u, line) { all(alpha) }
        if (rest > 0.01f) {
            clipRect(from, line, from + room * u, size.height) { all(alpha * rest) }
            val wide = (TopList.WIDTH - START - room) * u
            side((START + room) * u, wide).let { clipRect(it, 0f, it + wide, size.height) { all(alpha * rest) } }
        }
        drawText(question, Said, Offset(side(START * u, question.size.width.toFloat()), line), alpha * (1 - rest))
    }

    private fun DrawScope.letters(y: Float, alpha: Float, accent: Accent, icons: WordIcons, side: (Float, Float) -> Float) {
        val top = y - height * u / 2
        title.run { paint(side(START * u, width * u), top, width * u, alpha, icons) }
        programme?.let { drawText(it, Said, Offset(side(START * u, it.size.width.toFloat()), top + title.height * u), alpha) }
        left?.let {
            val ring = RING * u
            val x = side((TopList.WIDTH - TopList.ROW_RIGHT - RING) * u, ring)
            ring(Offset(x, y - ring / 2), ring, info.done, accent, alpha)
            drawText(it, Said, Offset(side((TopList.WIDTH - TopList.ROW_RIGHT - RING - 12) * u - it.size.width, it.size.width.toFloat()), y - it.size.height / 2f), alpha)
        }
    }

    private fun DrawScope.ring(at: Offset, side: Float, done: Float, accent: Accent, alpha: Float) {
        val w = side * 0.12f
        val box = Size(side - w, side - w)
        val from = at + Offset(w / 2, w / 2)
        drawArc(Color.White, 0f, 360f, false, from, box, alpha = 0.20f * alpha, style = Stroke(w))
        if (done > 0) drawArc(accent.start, -90f, 360 * done * (if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) -1 else 1), false, from, box, alpha = alpha, style = Stroke(w, cap = StrokeCap.Round))
    }

    companion object {
        /** Onde começam as palavras, a contar do princípio da linha. */
        const val START = TopList.ROW_LEFT + TopList.TILE_WIDTH + TopList.ROW_GAP

        /** Daí até ao fim da linha. */
        const val WORDS = TopList.WIDTH - START
        private const val RING = 29f
        val Said = Color.White.copy(alpha = 0.66f)
    }
}

/** O mesmo para um grupo, uma lista de canais, uma opção ou um botão: o nome, e quantos canais tem. */
internal class TopRow(type: ListType, val row: WordRow) : ListText() {
    private val u = type.unit
    private val room = TopList.WIDTH - TopWords.START - TopList.ROW_RIGHT - (if (row.lock != WordRow.Lock.NONE) 40 else 0) - (if (row.check) 44 else 0)
    private val title = TitleLine(type, plain(row.name), 21f, 670, 26f, -0.5f, room)
    private val more = row.more()?.let { type.line(it, type.style(16.5f, 450, 21f).tabular, room) }
    override val width = TopList.WIDTH
    override val height = title.height + (more?.let { it.size.height / u } ?: 0f)

    @Volatile private var picture: ImageBitmap? = null
    override fun bake(with: WordPaint) {
        val rtl = with.type.direction == LayoutDirection.Rtl
        if (picture == null) picture = picture(with, TopWords.WORDS, height) {
            letters(height * u / 2, 1f, with.icons) { at, wide -> if (rtl) TopList.WIDTH * u - at - wide else at - TopWords.START * u }
        }
    }

    fun DrawScope.paint(y: Float, alpha: Float, icons: WordIcons, side: (Float, Float) -> Float) {
        picture?.let { paste(it, round(side(TopWords.START * u, TopWords.WORDS * u)), y - round(height * u / 2), u, alpha) } ?: letters(y, alpha, icons, side)
    }

    private fun DrawScope.letters(y: Float, alpha: Float, icons: WordIcons, side: (Float, Float) -> Float) {
        val top = y - height * u / 2
        title.run { paint(side(TopWords.START * u, width * u), top, width * u, alpha, icons) }
        more?.let { drawText(it, TopWords.Said, Offset(side(TopWords.START * u, it.size.width.toFloat()), top + title.height * u), alpha) }
    }
}
