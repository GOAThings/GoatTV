package cc.slokker.itv.ui.lists

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.island.Window
import cc.slokker.itv.ui.lists.ListState.Companion.NO_FOOT
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** A ilha ao lado: uma cápsula com os logótipos e uma gota com o que o escolhido é. Tudo o que se mexe está no [SideIsland]; aqui desenha-se. */
@Stable
internal class SideFace : ListFace() {
    override val motion = SideIsland()
    override val tile = TileShape(SideIsland.TILE_WIDTH, SideIsland.TILE_HEIGHT, SideIsland.TILE_RADIUS, SideIsland.LARGE)
    override val ahead = 5
    override val flies = true

    private val join = SoftJoin()
    private val outline = Path()
    private val capsule = Path()
    private val rtl get() = state.rtl

    override fun words(type: ListType, info: ChannelInfo) = ChannelWords(type, info, MOST)
    override fun row(type: ListType, row: WordRow) = RowWords(type, row, SideIsland.GROUPS - 2 * ROW_EDGE)

    override fun fit(wide: Float, high: Float, type: ListType, guide: Float) {
        motion.screen = high
        motion.guideWidth = guide
        motion.rowHeight = SideIsland.ROW * type.scale.coerceAtLeast(1f)
    }

    override fun says(words: ListText?) {
        words?.let { motion.dropHeight = maxOf(SideIsland.DROP, it.height + 2 * DROP_EDGE) }
    }

    override fun flight(now: Double, look: ListLook, tile: ImageBitmap?, channel: Channel, wide: Float, rtl: Boolean): IslandHost.Arrival? {
        if (now < motion.fliesAt) return null
        val u = look.unit
        val w = (SideIsland.WIDTH + motion.dropLength(now)) * u
        val h = motion.dropHeight * u
        val left = SideIsland.LEFT * u
        return IslandHost.Arrival(
            IslandFlight(if (rtl) wide - left - w else left, motion.centre * u - h / 2, w, h, now), radius = h / 2, tile, channel,
            tileX = SideIsland.WIDTH / 2 * u, tileWidth = SideIsland.TILE_WIDTH * motion.tileScale(0f, now) * u,
        )
    }

    @Composable
    override fun BoxScope.Layers() {
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        // O lado do ecrã escurece só um pouco, até onde a lista chega.
        Spacer(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(SHADE)
                .graphicsLayer {
                    alpha = motion.shade(clock.now) * motion.alpha(clock.now)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawWithCache {
                    val shade = shade(size.width, rtl)
                    onDrawBehind { drawRect(shade) }
                },
        )
        // Um sítio só do tamanho que a forma pode precisar: o que muda em cada frame é isso, e não o ecrã inteiro.
        Spacer(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(DESIGN * (maxOf(motion.guideWidth + SideIsland.LEFT + SideIsland.WIDTH + SideIsland.GUIDE_GAP, REACH) + ROOM))
                .graphicsLayer {
                    alpha = motion.alpha(clock.now)
                    clip = true
                }
                .drawBehind { draw() },
        )
    }

    /** Só se vê do guia o que a forma já abriu. */
    override fun BoxScope.guidePlace(width: Dp, unit: Float, rtl: Boolean): Modifier {
        val from = SideIsland.LEFT + SideIsland.WIDTH + SideIsland.GUIDE_GAP
        return Modifier
            .align(Alignment.CenterStart)
            .offset(x = DESIGN * from)
            .width(width)
            .height(DESIGN * motion.tall)
            .graphicsLayer {
                val now = clock.now
                alpha = motion.guideWords(now) * motion.alpha(now)
                clip = true
                val left = (motion.guideLeft(now) - from) * unit
                val right = (motion.guideRight(now) - from) * unit
                val h = motion.guideHeight(now) * unit
                val top = (size.height - h) / 2
                shape = Window(if (rtl) size.width - right else left, top, if (rtl) size.width - left else right, top + h, motion.guideRadius(now) * unit)
            }
    }

    // ---- O desenho ----

    private fun DrawScope.draw() {
        val t = clock.now
        val look = look ?: return
        val u = look.unit
        look.tiles.painted
        if (!motion.seen(t)) return

        val middle = motion.centre * u
        val left = motion.left(t) * u
        val w = motion.width(t) * u
        mirrored(rtl) { shape(t, u, middle) }
        if (!motion.words(t)) {
            // Enquanto a cápsula cresce ou se dobra, só o do meio está de certeza dentro dela.
            val clear = if (motion.whole(t)) CLEAR else 0.5f
            edges(t, look, left, w, middle, clear)
            for (i in near(t, clear)) tile(i, t, look, left + w / 2, middle)
            say(t, look, middle)
        } else {
            rows(t, look, left, w)
            if (motion.footRows > 0) foot(t, look, left) else titles(t, look, left)
        }
    }

    /** A cápsula e a gota (ou o guia em que ela se tornou): uma só forma preta, com um fio claro à volta. */
    private fun DrawScope.shape(t: Double, u: Float, middle: Float) {
        val left = motion.left(t)
        val side = left + motion.width(t)
        val half = motion.height(t) / 2
        val round = motion.radius(t)
        val aside = motion.guideSeen(t)
        val end = if (aside) motion.guideRight(t) else side + motion.dropLength(t)
        val dropHalf = (if (aside) motion.guideHeight(t) else motion.dropHeight) / 2
        val dropRound = if (aside) motion.guideRadius(t) else dropHalf
        val soft = if (aside) motion.guideFillet(t) else motion.fillet(t)
        val line = Stroke(2 * u)
        softShadow(left * u, middle - half * u, (side - left) * u, 2 * half * u, round * u, u)
        if (end - side > 1 && soft > 0.5f && join.fit(side, half, round, end, dropHalf, dropRound, soft)) {
            val from = side - dropRound
            softShadow(from * u, middle - dropHalf * u, (end - from) * u, 2 * dropHalf * u, dropRound * u, u, ((end - side) / 120).coerceAtMost(1f))
            outline.capsuleWithDrop(left, side, half, round, end, dropHalf, dropRound, join, middle, u)
            drawPath(outline, Hair, style = line)
            drawPath(outline, Color.Black)
            return
        }
        fun box(x: Float, x2: Float, half: Float, round: Float) {
            val at = Offset(x * u, middle - half * u)
            val size = Size((x2 - x) * u, 2 * half * u)
            drawRoundRect(Hair, at, size, CornerRadius(round * u), line)
            drawRoundRect(Color.Black, at, size, CornerRadius(round * u))
        }
        if (aside) {
            // Já solto da cápsula.
            val from = motion.guideLeft(t)
            softShadow(from * u, middle - dropHalf * u, (end - from) * u, 2 * dropHalf * u, dropRound * u, u)
            box(from, end, dropHalf, dropRound)
        }
        box(left, side, half, round)
    }

    /** As posições que se veem, até [reach] do meio. */
    private fun near(t: Double, reach: Float): IntRange {
        val at = motion.position(t)
        return ceil(at - reach).toInt()..floor(at + reach).toInt()
    }

    /** Os logótipos das pontas: apagam-se no preto da cápsula, sem sair dela. */
    private fun DrawScope.edges(t: Double, look: ListLook, left: Float, w: Float, middle: Float, clear: Float) {
        val u = look.unit
        val h = motion.height(t) * u
        val top = middle - h / 2
        val x = if (rtl) size.width - left - w else left
        capsule.rewind()
        capsule.addRoundRect(RoundRect(x, top, x + w, top + h, CornerRadius(motion.radius(t) * u)))
        clipPath(capsule) {
            val at = motion.position(t)
            for (i in near(t, SideIsland.REACH)) if (abs(i - at) > clear) tile(i, t, look, left + w / 2, middle)
            val fade = (motion.fade(t) * u / h).coerceAtMost(0.5f)
            val end = (6 * u / h).coerceAtMost(fade)
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Black, end to Color.Black, fade to Color.Transparent, 1 - fade to Color.Transparent, 1 - end to Color.Black, 1f to Color.Black,
                    startY = top, endY = top + h,
                ),
                Offset(x, top), Size(w, h),
            )
        }
    }

    /** O logótipo da posição [i], no mosaico dele; [x]: o meio da cápsula, contado do lado onde ela está. */
    private fun DrawScope.tile(i: Int, t: Double, look: ListLook, x: Float, middle: Float) {
        val u = look.unit
        val ch = state.channel(i) ?: return
        val d = i - motion.position(t)
        val alpha = motion.tileAlpha(d, t)
        if (alpha < 0.01f) return
        val scale = motion.tileScale(d, t)
        val w = SideIsland.TILE_WIDTH * u * scale
        val h = SideIsland.TILE_HEIGHT * u * scale
        val cx = if (rtl) size.width - x else x
        val cy = middle + motion.tileY(d) * u
        val image = look.tiles[ch]
        if (image == null) {
            drawRoundRect(Empty, Offset(cx - w / 2, cy - h / 2), Size(w, h), CornerRadius(SideIsland.TILE_RADIUS * u * scale), alpha = alpha)
        } else {
            translate(cx - w / 2, cy - h / 2) { scale(w / image.width, h / image.height, Offset.Zero) { drawImage(image, alpha = alpha) } }
        }
        // O que está a dar, quando não é o escolhido: um ponto ao lado.
        if (ch.uid == state.playing && abs(d) > 0.5f) drawCircle(TitleLine.Live, 3.2f * u, Offset(if (rtl) cx + w / 2 + 8 * u else cx - w / 2 - 8 * u, cy), alpha)
    }

    /** As palavras da gota: as de antes saem, as novas chegam. */
    private fun DrawScope.say(t: Double, look: ListLook, middle: Float) {
        val u = look.unit
        val from = (SideIsland.LEFT + SideIsland.WIDTH + SideIsland.WORDS) * u
        val to = (SideIsland.LEFT + SideIsland.WIDTH + motion.dropLength(t) - 18) * u
        val old = motion.oldAlpha(t)
        val new = motion.wordsAlpha(t)
        if (to - from < 20 * u || old < 0.01f && new < 0.01f) return
        val high = motion.dropHeight * u
        clipRect(if (rtl) size.width - to else from, middle - high / 2, if (rtl) size.width - from else to, middle + high / 2) {
            fun put(words: ListText, y: Float, alpha: Float) = (words as ChannelWords).run {
                paint(if (rtl) this@clipRect.size.width - from - width * u else from, middle - height * u / 2 + y * u, alpha, look.accent, look.icons)
            }
            if (old >= 0.01f) state.before?.let { put(it, motion.oldY(t), old) }
            val now = if (motion.running) state.channel(motion.position(t).roundToInt())?.let { state.words?.get(it) } else state.said
            if (new >= 0.01f) now?.let { put(it, motion.wordsY(t), new) }
        }
    }

    /** Os grupos (ou as listas de canais) em palavras: o escolhido branco, os outros mais apagados, e no fim quantos canais têm. */
    private fun DrawScope.rows(t: Double, look: ListLook, left: Float, w: Float) {
        val u = look.unit
        val from = left + ROW_EDGE * u
        val to = left + w - ROW_EDGE * u
        if (to - from < 40 * u) return
        fun x(at: Float, wide: Float) = if (rtl) size.width - at - wide else at
        val quiet = if (state.footRow != NO_FOOT) 0.6f else 1f
        clipRect(x(from, to - from), 0f, x(from, to - from) + (to - from), size.height) {
            val count = state.rows.size
            for (i in 0 until count) {
                val alpha = motion.rowAlpha(i, count, t) * quiet
                if (alpha < 0.01f) continue
                val y = motion.rowY(i, count, t) * u
                val said = look.rows[i] as RowWords
                drawText(said.name, Color.White, Offset(x(from, said.name.size.width.toFloat()), y - said.name.size.height / 2f), alpha)
                var end = to
                said.end?.let {
                    end -= it.size.width
                    drawText(it, Color.White, Offset(x(end, it.size.width.toFloat()), y - it.size.height / 2f), alpha * 0.7f)
                    end -= 12 * u
                }
                fun icon(painter: Painter, side: Float) {
                    val s = side * u
                    end -= s
                    translate(x(end, s), y - s / 2) { with(painter) { draw(Size(s, s), alpha * 0.8f, ColorFilter.tint(Color.White)) } }
                    end -= 9 * u
                }
                when (said.row.lock) {
                    WordRow.Lock.NONE -> Unit
                    WordRow.Lock.CLOSED -> icon(look.icons.lock, 17f)
                    WordRow.Lock.OPEN -> icon(look.open, 17f)
                }
                if (said.row.check) icon(look.check, 20f)
            }
        }
    }

    /** Nas listas de canais: o que são, e a ajuda ao fundo. */
    private fun DrawScope.titles(t: Double, look: ListLook, left: Float) {
        val alpha = motion.footAlpha(t)
        if (alpha < 0.01f) return
        fun put(text: TextLayoutResult?, y: Float, alpha: Float) = text?.let {
            val x = left + ROW_EDGE * look.unit
            drawText(it, Color.White, Offset(if (rtl) size.width - x - it.size.width else x, y * look.unit - it.size.height / 2f), alpha)
        }
        put(look.title, motion.titleY, alpha * 0.62f)
        put(look.hint, motion.hintY, alpha * 0.46f)
    }

    /** Os botões redondos: o escolhido fica branco, com o nome dele por cima. */
    private fun DrawScope.foot(t: Double, look: ListLook, left: Float) {
        val u = look.unit
        val alpha = motion.footAlpha(t)
        if (alpha < 0.01f) return
        fun x(at: Float) = (left + at * u).let { if (rtl) size.width - it else it }
        state.foot.forEachIndexed { line, buttons ->
            buttons.forEachIndexed { i, button ->
                val on = state.footRow == line && state.footAt == i
                val at = Offset(x(motion.buttonX(i, buttons.size)), motion.buttonY(line) * u)
                drawCircle(Color.White, SideIsland.BUTTON / 2 * u * (if (on) 1.06f else 1f), at, alpha * (if (on) 1f else 0.12f))
                val side = 24 * u
                translate(at.x - side / 2, at.y - side / 2) {
                    with(button.icon) { draw(Size(side, side), alpha * (if (on) 1f else 0.88f), ColorFilter.tint(if (on) Dark else Color.White)) }
                }
                if (on) {
                    val name = button.name(look.type)
                    drawText(name, Color.White, Offset(x(SideIsland.GROUPS / 2) - name.size.width / 2f, motion.captionY * u - name.size.height / 2f), alpha)
                }
            }
        }
    }

    private companion object {
        /** Até onde a gota pode chegar (com as palavras mais compridas), e o que a sombra precisa para lá disso: medidas do desenho. */
        const val MOST = 560f
        const val REACH = SideIsland.LEFT + SideIsland.WIDTH + SideIsland.WORDS + MOST + SideIsland.END
        const val ROOM = 48f

        /** Até onde o ecrã escurece, em parte da largura dele. */
        const val SHADE = 0.66f

        fun shade(width: Float, rtl: Boolean): Brush = Brush.horizontalGradient(
            0f to Night.copy(alpha = 0.62f), 0.30f / SHADE to Night.copy(alpha = 0.34f), 0.52f / SHADE to Night.copy(alpha = 0.10f), 1f to Color.Transparent,
            startX = if (rtl) width else 0f, endX = if (rtl) 0f else width,
        )

        /** As margens de um grupo dentro da cápsula. */
        const val ROW_EDGE = 32f

        /** Até onde os logótipos estão longe das pontas redondas da cápsula. */
        const val CLEAR = 2.2f

        /** O que sobra da gota por cima e por baixo das palavras (medidas do desenho). */
        const val DROP_EDGE = 20f
        val Hair = Color.White.copy(alpha = 0.17f)
        val Empty = Color(0xFF20242E)
        val Night = Color(0xFF040508)
        val Dark = Color(0xFF0B0C10)
    }
}
