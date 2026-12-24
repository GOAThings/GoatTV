package cc.slokker.itv.ui.lists

import android.view.KeyEvent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.morph.FrameClock
import cc.slokker.itv.ui.player.Panel
import cc.slokker.itv.ui.theme.Accent
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Com que se desenha a ilha ao lado; [unit]: um ponto do desenho em píxeis. */
internal class SideLook(
    val unit: Float, val type: ListType, val tiles: LogoTiles, val rows: RowCache, val icons: WordIcons, val check: Painter, val open: Painter,
    val accent: Accent,
    /** Por cima das listas de canais ou das opções de uma, e ao fundo delas. */
    val title: TextLayoutResult?, val hint: TextLayoutResult?,
)

/** A ilha ao lado: onde se está, as teclas, e o desenho do que o [SideIsland] mexe. Tudo na thread do ecrã. */
@Stable
internal class SideList {
    val motion = SideIsland()
    val clock = FrameClock()

    /** A posição da roda ([ListWheel]). */
    var at by mutableIntStateOf(0)
        private set

    /** O canal de quem se vê o guia, também enquanto ele fecha. */
    var guide by mutableStateOf<Channel?>(null)
        private set

    // O que a composição traz.
    var look: SideLook? = null
    var island: IslandHost? = null
    var actions: ListActions? = null
    var favorite: (Channel) -> Unit = {}
    var stepBack: () -> Unit = {}

    /** O canal pode voar para a ilha dos avisos. */
    var leave: (Channel) -> Boolean = { false }
    var rtl = false

    private var mode = Panel.None
    private var level = Level.CHANNELS
    private var channels: List<Channel> = emptyList()
    private var playing = -1
    private var words: WordCache? = null
    private var rows: List<WordRow> = emptyList()
    private var foot: List<List<FootButton>> = emptyList()

    /** O que a gota diz, e o que dizia antes do último passo. */
    private var said: ChannelWords? = null
    private var before: ChannelWords? = null

    private var row = 0
    private var footRow = NO_FOOT
    private var footAt = 0

    /** Escolheu-se este canal, e a gota vai voar com ele. */
    private var leaving: Channel? = null
    private var guideOpen = false
    private val ok = HeldKey()
    private val menu = HeldKey()
    private val join = SoftJoin()
    private val outline = Path()
    private val capsule = Path()

    /** A largura do ecrã, em píxeis. */
    var screenWidth = 0f

    /** Fechada, e sem nada para mandar. */
    val finished: Boolean get() = mode == Panel.None && leaving == null

    private val chosen: Channel? get() = channels.getOrNull(ListWheel.item(at, channels.size))

    /** O que chegou nesta composição. */
    fun sync(
        mode: Panel, level: Level, group: String, channels: List<Channel>, playing: Channel, words: WordCache, rows: List<WordRow>, foot: List<List<FootButton>>,
        guide: Channel?,
    ) {
        val opens = this.mode == Panel.None && mode != Panel.None
        val closes = this.mode != Panel.None && mode == Panel.None
        val turned = this.level != level
        val wasInWords = this.level != Level.CHANNELS
        val otherChannels = this.channels !== channels
        val otherWords = this.words !== words
        val otherRows = this.rows !== rows
        if (opens || otherChannels) {
            // O canal onde se estava (se for desta lista), senão o que está a dar, senão o primeiro.
            val keep = if (opens) null else chosen?.uid
            val index = channels.indexOfFirst { it.uid == keep }.takeIf { keep != null && it >= 0 } ?: channels.indexOfFirst { it.uid == playing.uid }
            this.channels = channels
            at = index.coerceAtLeast(0)
        }
        this.mode = mode
        this.level = level
        this.playing = playing.uid
        this.words = words
        this.rows = rows
        this.foot = foot
        // (A gota que vai voar diz até ao fim o que dizia: o canal dela já é o que está a dar.)
        if (opens || leaving == null && (otherChannels || otherWords)) said = chosen?.let(words::get)
        motion.count = channels.size
        val wide = said?.width ?: 0f
        said?.let { motion.dropHeight = maxOf(SideIsland.DROP, it.height + 2 * DROP_EDGE) }
        if (closes) {
            if (leaving == null) motion.close(clock.start())
            return
        }
        if (mode == Panel.None) return
        val inWords = level != Level.CHANNELS
        if (inWords) motion.footRows = if (level == Level.GROUPS) foot.size.coerceAtLeast(1) else 0
        if (opens) {
            if (leaving != null) island?.release()
            leaving = null
            before = null
            motion.open(at, wide, clock.start())
        }
        if (turned || opens && inWords) {
            footRow = NO_FOOT
            if (inWords && wasInWords && !opens) motion.renew(clock.start()) else motion.groups(inWords, at, wide, clock.start())
            if (inWords) row = rows.indexOfFirst { if (level == Level.GROUPS) it.id == group else it.check }.coerceAtLeast(0)
        } else if (otherChannels && !opens) {
            before = null
            motion.jump(at, clock.start())
            motion.fit(wide, clock.start())
        } else if (otherWords) {
            motion.fit(wide, clock.start())
        }
        if (inWords && (turned || opens || otherRows)) {
            row = row.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
            motion.group(row, rows.size, clock.start(), jump = true)
        }
        if ((guide != null) != guideOpen) {
            guideOpen = guide != null
            if (!guideOpen) motion.guide(false, clock.start()) else if (this.guide != null) growGuide()
        }
        if (guide != null) this.guide = guide
        // Um mosaico ou um sinal que mudou sem nada se mexer.
        if (otherWords) clock.start()
    }

    /** O guia do canal já está composto: a gota pode crescer até ser ele. */
    fun growGuide() {
        if (guideOpen) motion.guide(true, clock.start())
    }

    /** O guia do canal acabou de fechar: já não é preciso compô-lo. */
    fun guideGone() {
        if (!guideOpen && guide != null) guide = null
    }

    fun dispose() {
        if (leaving != null) island?.release()
        leaving = null
    }

    // ---- As teclas ----

    fun onKey(e: KeyEvent): Boolean {
        if (mode == Panel.None || guideOpen) return false
        val code = e.keyCode
        val dx = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1
            else -> 0
        } * if (rtl) -1 else 1
        val dy = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> 0
        }
        if (dx != 0 || dy != 0) {
            if (e.action == KeyEvent.ACTION_DOWN) if (level == Level.CHANNELS) inChannels(dx, dy, e.repeatCount) else inRows(dx, dy, e.repeatCount)
            return true
        }
        return when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> when {
                level == Level.CHANNELS -> ok.on(e, onHold = { chosen?.let(favorite) }) { choose() }
                footRow != NO_FOOT -> ok.on(e, onHold = null) { foot.getOrNull(footRow)?.getOrNull(footAt)?.run?.invoke() }
                else -> rows.getOrNull(row).let { item -> ok.on(e, onHold = item?.onHold) { item?.onPick?.invoke() } }
            }
            // Botão Menu = favorito (alternativa a manter OK).
            KeyEvent.KEYCODE_MENU -> menu.on(e, onHold = null) { if (level == Level.CHANNELS) chosen?.let(favorite) }
            else -> false
        }
    }

    private fun inChannels(dx: Int, dy: Int, repeat: Int) {
        when {
            dx < 0 -> if (repeat == 0) actions?.openGroups?.invoke()
            // → abre o guia do canal (sem canal nenhum, fecha a lista).
            dx > 0 -> if (repeat == 0) chosen?.let { actions?.openGuide?.invoke(it) } ?: actions?.close?.invoke()
            channels.size > 1 -> {
                before = said
                at = ListWheel.step(at, dy, channels.size)
                said = chosen?.let { words?.get(it) }
                motion.step(at, said?.width ?: 0f, clock.start(), run = repeat > 0)
            }
        }
    }

    private fun inRows(dx: Int, dy: Int, repeat: Int) {
        if (footRow != NO_FOOT) return inFoot(dx, dy)
        when {
            // Como na clássica: nas listas de canais ← volta atrás, e nos grupos vai para os botões.
            dx < 0 -> if (repeat == 0) when (level) {
                Level.OPTIONS -> stepBack()
                Level.PLAYLISTS -> actions?.playlistMenu?.invoke(false)
                else -> toFoot()
            }
            dx > 0 -> if (level == Level.GROUPS && repeat == 0) rows.getOrNull(row)?.onPick?.invoke()
            row + dy in rows.indices -> {
                row += dy
                motion.group(row, rows.size, clock.start(), jump = false)
            }
            // Por baixo do último grupo estão os botões (com a tecla carregada, pára-se nele).
            dy > 0 && level == Level.GROUPS && repeat == 0 -> toFoot()
        }
    }

    private fun toFoot() {
        if (foot.isEmpty()) return
        footRow = 0
        footAt = 0
        clock.start()
    }

    private fun inFoot(dx: Int, dy: Int) {
        val line = foot.getOrNull(footRow) ?: return
        when {
            dx != 0 -> footAt = (footAt + dx).coerceIn(line.indices)
            dy < 0 && footRow == 0 -> footRow = NO_FOOT
            footRow + dy in foot.indices -> {
                footRow += dy
                footAt = footAt.coerceAtMost(foot[footRow].lastIndex)
            }
        }
        clock.start()
    }

    private fun choose() {
        val ch = chosen ?: return
        if (leave(ch)) {
            leaving = ch
            motion.choose(clock.start())
        }
        actions?.play?.invoke(ch)
    }

    /** À hora certa, a gota deixa de ser desta lista: passa a ser a ilha dos avisos, a voar para o sítio dela. */
    fun takeOff(now: Double) {
        val ch = leaving ?: return
        val look = look ?: return
        if (now < motion.fliesAt || screenWidth == 0f) return
        leaving = null
        val u = look.unit
        val w = (SideIsland.WIDTH + motion.dropLength(now)) * u
        val h = motion.dropHeight * u
        val left = SideIsland.LEFT * u
        val from = IslandHost.Arrival(
            IslandFlight(if (rtl) screenWidth - left - w else left, motion.centre * u - h / 2, w, h, now), radius = h / 2, look.tiles[ch], ch,
            tileX = SideIsland.WIDTH / 2 * u, tileWidth = SideIsland.TILE_WIDTH * motion.tileScale(0f, now) * u, at = now,
        )
        if (island?.receive(from) == true) motion.gone() else motion.close(now)
    }

    // ---- O desenho ----

    fun DrawScope.draw() {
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
    private fun DrawScope.edges(t: Double, look: SideLook, left: Float, w: Float, middle: Float, clear: Float) {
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
    private fun DrawScope.tile(i: Int, t: Double, look: SideLook, x: Float, middle: Float) {
        val u = look.unit
        val ch = channels.getOrNull(ListWheel.item(i, channels.size)) ?: return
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
        if (ch.uid == playing && abs(d) > 0.5f) drawCircle(Live, 3.2f * u, Offset(if (rtl) cx + w / 2 + 8 * u else cx - w / 2 - 8 * u, cy), alpha)
    }

    /** As palavras da gota: as de antes saem, as novas chegam. */
    private fun DrawScope.say(t: Double, look: SideLook, middle: Float) {
        val u = look.unit
        val from = (SideIsland.LEFT + SideIsland.WIDTH + SideIsland.WORDS) * u
        val to = (SideIsland.LEFT + SideIsland.WIDTH + motion.dropLength(t) - 18) * u
        val old = motion.oldAlpha(t)
        val new = motion.wordsAlpha(t)
        if (to - from < 20 * u || old < 0.01f && new < 0.01f) return
        val high = motion.dropHeight * u
        clipRect(if (rtl) size.width - to else from, middle - high / 2, if (rtl) size.width - from else to, middle + high / 2) {
            fun put(words: ChannelWords, y: Float, alpha: Float) = words.run {
                paint(if (rtl) this@clipRect.size.width - from - width * u else from, middle - height * u / 2 + y * u, alpha, look.accent, look.icons)
            }
            if (old >= 0.01f) before?.let { put(it, motion.oldY(t), old) }
            val now = if (motion.running) channels.getOrNull(ListWheel.item(motion.position(t).roundToInt(), channels.size))?.let { words?.get(it) } else said
            if (new >= 0.01f) now?.let { put(it, motion.wordsY(t), new) }
        }
    }

    /** Os grupos (ou as listas de canais) em palavras: o escolhido branco, os outros mais apagados, e no fim quantos canais têm. */
    private fun DrawScope.rows(t: Double, look: SideLook, left: Float, w: Float) {
        val u = look.unit
        val from = left + ROW_EDGE * u
        val to = left + w - ROW_EDGE * u
        if (to - from < 40 * u) return
        fun x(at: Float, wide: Float) = if (rtl) size.width - at - wide else at
        val quiet = if (footRow != NO_FOOT) 0.6f else 1f
        clipRect(x(from, to - from), 0f, x(from, to - from) + (to - from), size.height) {
            for (i in rows.indices) {
                val alpha = motion.rowAlpha(i, rows.size, t) * quiet
                if (alpha < 0.01f) continue
                val y = motion.rowY(i, rows.size, t) * u
                val said = look.rows[i]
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
    private fun DrawScope.titles(t: Double, look: SideLook, left: Float) {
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
    private fun DrawScope.foot(t: Double, look: SideLook, left: Float) {
        val u = look.unit
        val alpha = motion.footAlpha(t)
        if (alpha < 0.01f) return
        fun x(at: Float) = (left + at * u).let { if (rtl) size.width - it else it }
        foot.forEachIndexed { line, buttons ->
            buttons.forEachIndexed { i, button ->
                val on = footRow == line && footAt == i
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

    companion object {
        /** Até onde a gota pode chegar (com as palavras mais compridas), e o que a sombra precisa para lá disso: medidas do desenho. */
        const val REACH = SideIsland.LEFT + SideIsland.WIDTH + SideIsland.WORDS + WordCache.MOST + SideIsland.END
        const val ROOM = 48f

        /** Até onde o ecrã escurece, em parte da largura dele. */
        const val SHADE = 0.66f

        fun shade(width: Float, rtl: Boolean): Brush = Brush.horizontalGradient(
            0f to Night.copy(alpha = 0.62f), 0.30f / SHADE to Night.copy(alpha = 0.34f), 0.52f / SHADE to Night.copy(alpha = 0.10f), 1f to Color.Transparent,
            startX = if (rtl) width else 0f, endX = if (rtl) 0f else width,
        )

        private const val NO_FOOT = -1

        /** Até onde os logótipos estão longe das pontas redondas da cápsula. */
        private const val CLEAR = 2.2f

        /** O que sobra da gota por cima e por baixo das palavras (medidas do desenho). */
        private const val DROP_EDGE = 20f
        private val Hair = Color.White.copy(alpha = 0.17f)
        private val Empty = Color(0xFF20242E)
        private val Live = Color(0xFFF2777E)
        private val Night = Color(0xFF040508)
        private val Dark = Color(0xFF0B0C10)
    }
}
