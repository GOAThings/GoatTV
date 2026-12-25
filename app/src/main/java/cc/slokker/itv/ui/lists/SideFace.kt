package cc.slokker.itv.ui.lists

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.island.Window
import cc.slokker.itv.ui.lists.ListState.Companion.NO_FOOT
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt

/** A ilha ao lado: uma cápsula com os logótipos e uma gota com o que o escolhido é. Tudo o que se mexe está no [SideIsland]; aqui desenha-se. */
@Stable
internal class SideFace : ListFace() {
    override val motion = SideIsland()
    override val tile = TileShape(SideIsland.TILE_WIDTH, SideIsland.TILE_HEIGHT, SideIsland.TILE_RADIUS, SideIsland.LARGE)
    override val ahead = 5
    override val flies = true

    private val join = SoftJoin()
    private val corners = SoftCorners()
    private val ring = HoldRing()
    private val rtl get() = state.rtl

    override fun words(type: ListType, info: ChannelInfo) = ChannelWords(type, info, MOST)
    override fun row(type: ListType, row: WordRow) = RowWords(type, row, SideIsland.GROUPS - 2 * ROW_EDGE)

    override fun fit(wide: Float, high: Float, type: ListType, guide: Float) {
        motion.screen = high
        motion.guideWidth = guide
        motion.rowHeight = SideIsland.ROW * type.scale.coerceAtLeast(1f)
        motion.ask.row = ListAsk.ROW * type.scale.coerceAtLeast(1f)
        motion.ask.most = motion.askRoom
    }

    override fun prepare(pieces: ListPieces) {
        pieces.makeShade(Shade)
        pieces.makeCap(SideIsland.WIDTH, 74f)
        pieces.makeCorner()
        pieces.makeShadow(60)
        pieces.makeShadow(40)
    }

    override fun says(words: ListText?) {
        if (words !is ChannelWords) return
        motion.dropHeight = maxOf(SideIsland.DROP, words.height + 2 * DROP_EDGE)
        val asks = state.asks ?: return
        motion.ask.head = ASK_TOP + words.line1 + 1 + asks.question.size.height / (look ?: return).unit + ASK_GAP
        motion.askLength = (SideIsland.WORDS + words.nameWidth + ASK_END).coerceIn(SideIsland.ASK, SideIsland.WORDS + MOST + ASK_END)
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
        // O lado do ecrã escurece só um pouco, até onde a lista chega: uma imagem parada, e só muda a transparência dela.
        if (ListSwitches.shade) Spacer(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(SHADE)
                .graphicsLayer {
                    alpha = motion.shade(clock.now) * motion.alpha(clock.now)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawBehind {
                    val shade = look?.pieces?.shade(Shade) ?: return@drawBehind
                    mirrored(layoutDirection == LayoutDirection.Rtl) { drawImage(shade, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())) }
                },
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
    }

    override fun guideAlpha(now: Double): Float = motion.guideWords(now) * motion.alpha(now)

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
                alpha = guideAlpha(now)
                compositingStrategy = CompositingStrategy.ModulateAlpha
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
        if (!motion.seen(t)) return warm(look)
        val u = look.unit
        look.tiles.painted

        val middle = motion.centre * u
        val left = motion.left(t) * u
        val w = motion.width(t) * u
        mirrored(rtl) { shape(t, look, middle) }
        if (!motion.words(t)) {
            // Enquanto a cápsula cresce ou se dobra, só o do meio está de certeza dentro dela.
            val clear = if (motion.whole(t)) CLEAR else 0.5f
            edges(t, look, left, w, middle, clear)
            for (i in near(t, clear)) tile(i, t, look, left + w / 2, middle)
            val big = motion.tileScale(0f, t) * u
            val x = left + w / 2
            ring.run { paint(state, t, if (rtl) size.width - x else x, middle, SideIsland.TILE_WIDTH * big, SideIsland.TILE_HEIGHT * big, SideIsland.TILE_RADIUS * big, u) }
            if (motion.ask.seen(t)) lists(t, look, middle) else say(t, look, middle)
        } else {
            rows(t, look, left, w)
            if (motion.footRows > 0) foot(t, look, left) else titles(t, look, left)
        }
    }

    /**
     * A cápsula e a gota (ou o guia em que ela se tornou): duas formas redondas pretas, com os cantos macios onde se tocam. Lê-se como uma só, e a GPU
     * não tem de encher um contorno do tamanho da lista.
     */
    private fun DrawScope.shape(t: Double, look: ListLook, middle: Float) {
        val u = look.unit
        val left = motion.left(t)
        val side = left + motion.width(t)
        val half = motion.height(t) / 2
        val round = motion.radius(t)
        val aside = motion.guideSeen(t)
        val end = if (aside) motion.guideRight(t) else side + motion.dropLength(t)
        val dropHalf = (if (aside) motion.guideHeight(t) else motion.dropTall(t)) / 2
        val dropRound = if (aside) motion.guideRadius(t) else motion.dropRadius(t)
        val soft = if (aside) motion.guideFillet(t) else motion.fillet(t)
        // (Com as listas de favoritos o meio da gota já não é o da cápsula: conta a ponta mais perto.)
        val down = if (aside) 0f else motion.dropDown(t)
        val drops = middle + down * u
        // Agarrada à cápsula, a gota começa dentro dela; solta (o guia), onde ela está.
        val joined = end - side > 1 && soft > 0.5f && join.fit(side, half - down, round, end, dropHalf, dropRound, soft)
        val from = if (joined) (side - 2 * dropRound).coerceAtLeast(left) else motion.guideLeft(t)
        val drop = joined || aside
        if (ListSwitches.shadow) if (joined && motion.folded(t)) {
            look.pieces.shadow(dropRound * u)?.run { paint(left * u, middle - dropHalf * u, (end - left) * u, 2 * dropHalf * u) }
        } else {
            look.pieces.shadow(round * u)?.run { paint(left * u, middle - half * u, (side - left) * u, 2 * half * u) }
            // (A dela só para lá da cápsula: por baixo da outra ficava duas vezes mais escuro.)
            if (drop) clipRect(left = side * u) {
                look.pieces.shadow(dropRound * u)?.run { paint(from * u, drops - dropHalf * u, (end - from) * u, 2 * dropHalf * u, ((end - side) / 120).coerceAtMost(1f)) }
            }
        }
        // Primeiro os dois fios e só depois os dois pretos: o de cada uma tapa o fio da outra onde se tocam.
        for (color in if (ListSwitches.hair) Coats else Coats.drop(1)) {
            if (drop) coat(color, from * u, drops - dropHalf * u, (end - from) * u, 2 * dropHalf * u, dropRound * u, u)
            coat(color, left * u, middle - half * u, (side - left) * u, 2 * half * u, round * u, u)
        }
        if (joined && ListSwitches.soft) corners.run { paint(join, drops, u, Hair, look.pieces) }
    }

    /** Uma das duas formas: o fio à volta, ou ela em preto. */
    private fun DrawScope.coat(color: Color, left: Float, top: Float, width: Float, height: Float, round: Float, unit: Float) =
        drawRoundRect(color, Offset(left, top), Size(width, height), CornerRadius(round), if (color == Hair) Stroke(2 * unit) else Fill)

    /** As posições que se veem, até [reach] do meio. */
    private fun near(t: Double, reach: Float): IntRange {
        val at = motion.position(t)
        return ceil(at - reach).toInt()..floor(at + reach).toInt()
    }

    /** Os logótipos das pontas: apagam-se no preto da cápsula, sem sair dela. */
    private fun DrawScope.edges(t: Double, look: ListLook, left: Float, w: Float, middle: Float, clear: Float) {
        val u = look.unit
        val half = motion.height(t) * u / 2
        val at = motion.position(t)
        // Cortados a direito onde a ponta redonda já é mais estreita do que eles; a partir daí a cápsula é toda preta.
        val cut = half - 14 * u
        if (cut > 0) clipRect(top = middle - cut, bottom = middle + cut) {
            for (i in near(t, SideIsland.REACH)) if (abs(i - at) > clear) tile(i, t, look, left + w / 2, middle)
        }
        val soft = (motion.fade(t) - 8) / 66
        val cap = look.pieces.cap ?: return
        if (!ListSwitches.fade || soft < 0.02f) return
        val x = if (rtl) size.width - left - w else left
        val size = IntSize(w.roundToInt(), cap.height)
        drawImage(cap, dstOffset = IntOffset(x.roundToInt(), (middle - half).roundToInt()), dstSize = size, alpha = soft.coerceAtMost(1f))
        upsideDown(middle) { drawImage(cap, dstOffset = IntOffset(x.roundToInt(), (middle - half).roundToInt()), dstSize = size, alpha = soft.coerceAtMost(1f)) }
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
        if (!ListSwitches.tiles) return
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
        if (!ListSwitches.words) return
        val u = look.unit
        val from = (SideIsland.LEFT + SideIsland.WIDTH + SideIsland.WORDS) * u
        val to = (SideIsland.LEFT + SideIsland.WIDTH + motion.dropLength(t) - 18) * u
        val old = motion.oldAlpha(t)
        val new = motion.wordsAlpha(t)
        if (to - from < 20 * u || old < 0.01f && new < 0.01f) return
        val high = motion.dropHeight * u
        clipRect(if (rtl) size.width - to else from, middle - high / 2, if (rtl) size.width - from else to, middle + high / 2) {
            fun put(words: ListText, y: Float, alpha: Float) = (words as ChannelWords).run {
                // (Paradas, num píxel certo: uma imagem a meio de dois ficava baça.)
                val x = round(if (rtl) this@clipRect.size.width - from - width * u else from)
                paint(x, round(middle - height * u / 2) + y * u, alpha, look.accent, look.icons)
            }
            if (old >= 0.01f) state.before?.let { put(it, motion.oldY(t), old) }
            val now = if (motion.running) state.channel(motion.position(t).roundToInt())?.let { state.words?.get(it) } else state.said
            if (new >= 0.01f) now?.let { put(it, motion.wordsY(t), new) }
        }
    }

    /** As listas de favoritos do canal, dentro da gota: o nome sobe com ela, a pergunta fica no lugar do programa, e por baixo estão as linhas. */
    private fun DrawScope.lists(t: Double, look: ListLook, middle: Float) {
        val words = state.said as? ChannelWords ?: return
        val asks = state.asks ?: return
        val u = look.unit
        val ask = motion.ask
        val tall = motion.dropTall(t)
        val top = middle / u + motion.dropDown(t) - tall / 2
        val left = SideIsland.LEFT + SideIsland.WIDTH
        fun side(x: Float, wide: Float) = if (rtl) size.width - x - wide else x
        val room = (motion.dropLength(t) - 18).coerceAtLeast(0f) * u
        val from = side(left * u, room)
        val y = top + Moving.mix((motion.dropHeight - words.height) / 2, ASK_TOP, ask.value(t))
        val line = y + words.line1
        val x = round(side((left + SideIsland.WORDS) * u, words.width * u))
        val question = ask.question(t)
        clipRect(from, top * u, from + room, (top + tall) * u) {
            fun put(alpha: Float) = words.run { paint(x, y * u, alpha, look.accent, look.icons) }
            clipRect(from, top * u, from + room, line * u) { put(1f) }
            if (question < 0.99f) clipRect(from, line * u, from + room, (top + tall) * u) { put(1 - question) }
            if (question > 0.01f) drawText(asks.question, ChannelWords.Said, Offset(side((left + SideIsland.WORDS) * u, asks.question.size.width.toFloat()), (line + 1) * u), question)
            askRows(state, look, ask, t, top, left + ASK_LEFT, left + motion.askLength - ASK_LEFT * 4, ::side)
        }
    }

    /** Os grupos (ou as listas de canais) em palavras: o escolhido branco, os outros mais apagados, e no fim quantos canais têm. */
    private fun DrawScope.rows(t: Double, look: ListLook, left: Float, w: Float) {
        if (!ListSwitches.words) return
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
                said.run { paint(round(x(from, width * u)), round(y - height * u / 2), alpha) }
                var end = from + (said.width - said.taken) * u
                fun icon(image: ImageBitmap, side: Float) {
                    val s = side * u
                    end -= s
                    sign(image, x(end, s), y - s / 2, s, alpha * 0.8f)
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
        /** A largura máxima das palavras da gota (medidas do desenho). */
        const val MOST = 560f

        /** Até onde o ecrã escurece, em parte da largura dele, e quanto em cada sítio. */
        const val SHADE = 0.66f
        val Shade = listOf(0f to 0.62f, 0.30f / SHADE to 0.34f, 0.52f / SHADE to 0.10f, 1f to 0f)

        /** As margens de um grupo dentro da cápsula. */
        const val ROW_EDGE = 32f

        /** Até onde os logótipos estão longe das pontas redondas da cápsula. */
        const val CLEAR = 2.2f

        /** O que sobra da gota por cima e por baixo das palavras (medidas do desenho). */
        const val DROP_EDGE = 20f

        /** Com as listas de favoritos: por cima do nome, da pergunta à primeira linha, do nome à ponta, e do lado das linhas (quatro vezes isso à ponta). */
        const val ASK_TOP = 24f
        const val ASK_GAP = 11f
        const val ASK_END = 34f
        const val ASK_LEFT = 6f
        val Hair = Color.White.copy(alpha = 0.17f)
        val Coats = listOf(Hair, Color.Black)
        val Empty = Color(0xFF20242E)
        val Dark = Color(0xFF0B0C10)
    }
}
