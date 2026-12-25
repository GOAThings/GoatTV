package cc.slokker.itv.ui.lists

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import cc.slokker.itv.data.Channel
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import cc.slokker.itv.ui.lists.ListState.Companion.NO_FOOT
import cc.slokker.itv.ui.theme.Accent
import cc.slokker.itv.ui.theme.tabular
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.round

/**
 * A imagem dá lugar: o canal encolhe para o lado ([picture], no vídeo) e a lista fica em preto ao pé dele, com os logótipos e os nomes. Tudo o que se
 * mexe está no [Beside]; aqui desenha-se.
 */
@Stable
internal class BesideFace : ListFace() {
    override val motion = Beside()
    override val tile = TileShape(Beside.TILE_WIDTH, Beside.TILE_HEIGHT, Beside.TILE_RADIUS, Beside.LARGE)
    override val ahead = 8
    private val ring = HoldRing()
    private val rtl get() = state.rtl

    /** Onde está a imagem. Só muda quando ela se mexe: com a lista a andar, nem o vídeo nem o preto à volta se desenham outra vez. */
    private data class Frame(val x: Float, val y: Float, val w: Float, val h: Float, val round: Float)

    private val frame by derivedStateOf {
        val t = clock.now
        if (ListSwitches.picture) Frame(motion.pictureX(t), motion.pictureY(t), motion.pictureWidth(t), motion.pictureHeight(t), motion.pictureRound(t))
        else Frame(0f, 0f, motion.wide, motion.screen, 0f)
    }

    override fun words(type: ListType, info: ChannelInfo) = BesideWords(type, info)
    override fun row(type: ListType, row: WordRow) = BesideRow(type, row)

    override fun prepare(pieces: ListPieces) = pieces.makeCorner()

    override fun fit(wide: Float, high: Float, type: ListType, guide: Float) {
        motion.screen = high
        motion.wide = wide
        motion.guideWidth = min(guide, wide * 0.46f)
    }

    /** Para o vídeo: põe-no no sítio dele só por transformação (não se mede outra vez nem se refaz a superfície), e continua a dar sem falhas. */
    val picture: Modifier = Modifier.graphicsLayer {
        val p = frame
        transformOrigin = TransformOrigin(0f, 0f)
        scaleX = p.w / motion.wide
        scaleY = scaleX
        translationX = size.width * (if (rtl) motion.wide - p.x - p.w else p.x) / motion.wide
        translationY = size.height * p.y / motion.screen
    }

    @Composable
    override fun BoxScope.Layers() {
        // À volta da imagem já é preto (o fundo do leitor, onde o vídeo não está): só se desenham os quatro cantos, por cima dela.
        Spacer(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = motion.alpha(clock.now)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawBehind {
                    val p = frame
                    val pieces = look?.pieces ?: return@drawBehind
                    val k = size.width / motion.wide
                    val side = p.round * k
                    if (side < 1) return@drawBehind
                    val left = (if (rtl) motion.wide - p.x - p.w else p.x) * k
                    val top = p.y * size.height / motion.screen
                    val right = left + p.w * k
                    val bottom = top + p.h * size.height / motion.screen
                    pieces.run {
                        outsideCorner(left + side, top + side, side, -1f, -1f)
                        outsideCorner(right - side, top + side, side, 1f, -1f)
                        outsideCorner(left + side, bottom - side, side, -1f, 1f)
                        outsideCorner(right - side, bottom - side, side, 1f, 1f)
                    }
                },
        )
        Spacer(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(DESIGN * (Beside.LEFT - 4))
                .graphicsLayer {
                    alpha = motion.alpha(clock.now)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawBehind { draw() },
        )
    }

    override fun guideAlpha(now: Double): Float = motion.guideAlpha(now) * motion.alpha(now)

    /** No lugar da lista, que saiu para o lado. */
    override fun BoxScope.guidePlace(width: Dp, unit: Float, rtl: Boolean): Modifier = Modifier
        .align(Alignment.CenterStart)
        .offset(x = DESIGN * Beside.GUIDE_LEFT)
        .width(DESIGN * motion.guideWidth)
        .height(DESIGN * (motion.screen - 2 * GUIDE_EDGE))
        .graphicsLayer {
            val now = clock.now
            alpha = guideAlpha(now)
            compositingStrategy = CompositingStrategy.ModulateAlpha
            translationX = (motion.guideX(now) - Beside.GUIDE_LEFT) * unit * (if (rtl) -1 else 1)
        }

    override fun BoxScope.rowPlace(): Modifier = Modifier.align(Alignment.CenterStart).offset(x = DESIGN * ROW_LEFT).size(DESIGN * ROW_WIDTH, DESIGN * ROW_HEIGHT)

    @Composable
    override fun RowFace(channel: Channel, words: ListText) = Canvas(Modifier.size(DESIGN * ROW_WIDTH, DESIGN * ROW_HEIGHT)) {
        val look = look ?: return@Canvas
        val u = look.unit
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun side(x: Float) = ((x - ROW_LEFT) * u).let { if (rtl) size.width - it else it }
        val middle = size.height / 2
        val w = Beside.TILE_WIDTH * Beside.LARGE * u
        val h = Beside.TILE_HEIGHT * Beside.LARGE * u
        look.tiles[channel]?.let { translate(side(Beside.TILE_LEFT + Beside.TILE_WIDTH / 2) - w / 2, middle - h / 2) { scale(w / it.width, h / it.height, Offset.Zero) { drawImage(it) } } }
        (words as? BesideWords)?.run {
            name.run { paint(side(Beside.NAME_LEFT), middle - Beside.NAME_UP * u, fits, rtl, 1f, look.icons) }
            more(round(side(Beside.NAME_LEFT + 1) - if (rtl) blockWidth * u else 0f), middle - 2 * u, 1f, look.accent)
        }
    }

    // ---- O desenho ----

    private fun DrawScope.draw() {
        val t = clock.now
        val look = look ?: return
        if (!motion.seen(t)) return warm(look)
        look.tiles.painted
        val u = look.unit
        val words = motion.words(t)
        val at = motion.position(t)
        val quiet = if (words && state.footRow != NO_FOOT) 0.6f else 1f
        for (i in ceil(at - Beside.REACH).toInt()..floor(at + Beside.REACH).toInt()) {
            val d = i - at
            val alpha = motion.rowAlpha(d, t) * motion.edge(motion.rowY(d), t) * quiet
            if (alpha < 0.01f) continue
            if (words) group(i, d, t, look, alpha) else channel(i, d, t, look, alpha)
        }
        if (!words) return
        if (motion.footRows > 0) foot(t, look) else titles(t, look, u)
    }

    /** Um sítio contado do lado onde a lista está. */
    private fun DrawScope.side(x: Float, wide: Float = 0f) = if (rtl) size.width - x - wide else x

    private fun DrawScope.channel(i: Int, d: Float, t: Double, look: ListLook, alpha: Float) {
        val ch = state.channel(i) ?: return
        val u = look.unit
        val dx = motion.rowX(d, t)
        val scale = motion.tileScale(d, t)
        val w = Beside.TILE_WIDTH * u * scale
        val h = Beside.TILE_HEIGHT * u * scale
        val cx = side((Beside.TILE_LEFT + Beside.TILE_WIDTH / 2 + dx) * u)
        val cy = motion.rowY(d) * u
        val shown = alpha * motion.tileAlpha(d)
        val image = look.tiles[ch]
        if (!ListSwitches.tiles) Unit
        else if (image == null) {
            drawRoundRect(Empty, Offset(cx - w / 2, cy - h / 2), Size(w, h), CornerRadius(Beside.TILE_RADIUS * u * scale), alpha = shown)
        } else {
            translate(cx - w / 2, cy - h / 2) { scale(w / image.width, h / image.height, Offset.Zero) { drawImage(image, alpha = shown) } }
        }
        if (i == state.at) ring.run { paint(state, t, cx, cy, w, h, Beside.TILE_RADIUS * u * scale, u) }
        if (!ListSwitches.words) return
        val words = state.words?.get(ch) as? BesideWords ?: return
        name(words.name, Beside.NAME_LEFT + dx * 1.25f, d, look, alpha)
        val more = motion.moreAlpha(d) * alpha
        if (more >= 0.01f) words.run { more(round(side((Beside.NAME_LEFT + 1 + dx * 1.4f) * u, blockWidth * u)), motion.moreY(d) * u, more, look.accent) }
    }

    /** O nome, a começar em [x]. */
    private fun DrawScope.name(name: ScaledName, x: Float, d: Float, look: ListLook, alpha: Float) {
        val s = motion.nameScale(d, name.fits)
        name.run { paint(side(x * look.unit), motion.nameY(d) * look.unit, s, rtl, alpha * motion.nameAlpha(d), look.icons) }
    }

    private fun DrawScope.group(i: Int, d: Float, t: Double, look: ListLook, alpha: Float) {
        if (i !in state.rows.indices) return
        val u = look.unit
        val words = look.rows[i] as BesideRow
        val dx = motion.rowX(d, t)
        if (!ListSwitches.words) return
        name(words.name, Beside.TILE_LEFT + dx * 1.25f, d, look, alpha)
        // Os sinais a seguir ao nome: o cadeado, e a lista que está a uso.
        val s = motion.nameScale(d, words.name.fits)
        var at = Beside.TILE_LEFT + dx * 1.25f + (words.name.title.width + 14) * s
        fun icon(image: ImageBitmap, big: Float) {
            val w = big * s * u
            sign(image, side(at * u, w), motion.nameY(d) * u - w / 2, w, alpha * 0.74f)
            at += (big + 10) * s
        }
        when (words.row.lock) {
            WordRow.Lock.NONE -> Unit
            WordRow.Lock.CLOSED -> icon(look.icons.lock, 22f)
            WordRow.Lock.OPEN -> icon(look.open, 22f)
        }
        if (words.row.check) icon(look.check, 26f)
        val more = motion.moreAlpha(d) * alpha
        words.more?.let {
            if (more >= 0.01f) drawText(it, Said, Offset(side((Beside.TILE_LEFT + 1 + dx * 1.4f) * u, it.size.width.toFloat()), motion.moreY(d) * u), more)
        }
    }

    /** Os botões redondos, por baixo dos grupos: o escolhido fica branco, com o nome dele por cima. */
    private fun DrawScope.foot(t: Double, look: ListLook) {
        val u = look.unit
        val alpha = motion.footAlpha(t)
        if (alpha < 0.01f) return
        state.foot.forEachIndexed { line, buttons ->
            buttons.forEachIndexed { i, button ->
                val on = state.footRow == line && state.footAt == i
                val at = Offset(side(motion.buttonX(i) * u), motion.buttonY(line) * u)
                drawCircle(Color.White, Beside.BUTTON / 2 * u * (if (on) 1.06f else 1f), at, alpha * (if (on) 1f else 0.14f))
                val s = 24 * u
                translate(at.x - s / 2, at.y - s / 2) {
                    with(button.icon) { draw(Size(s, s), alpha * (if (on) 1f else 0.88f), ColorFilter.tint(if (on) Dark else Color.White)) }
                }
                if (on) button.name(look.type).let {
                    drawText(it, Color.White, Offset(side((Beside.TILE_LEFT + 2) * u, it.size.width.toFloat()), motion.captionY * u - it.size.height / 2f), alpha)
                }
            }
        }
    }

    /** Nas listas de canais: o que são, e a ajuda ao fundo. */
    private fun DrawScope.titles(t: Double, look: ListLook, u: Float) {
        val alpha = motion.footAlpha(t)
        if (alpha < 0.01f) return
        look.title?.let { drawText(it, Color.White, Offset(side(Beside.TILE_LEFT * u, it.size.width.toFloat()), 60 * u), alpha * 0.62f) }
        look.hint?.let { drawText(it, Color.White, Offset(side(Beside.TILE_LEFT * u, it.size.width.toFloat()), (motion.screen - 60) * u - it.size.height), alpha * 0.46f) }
    }

    private companion object {
        const val GUIDE_EDGE = 40f

        /** A linha do escolhido: até onde vão o logótipo, o nome e o que está por baixo dele. */
        const val ROW_LEFT = 54f
        const val ROW_WIDTH = 434f
        const val ROW_HEIGHT = 104f
        val Empty = Color(0xFF20242E)
        val Dark = Color(0xFF0B0C10)
        val Said = Color.White.copy(alpha = 0.82f)
    }
}

/**
 * Um nome que cresce quando é o escolhido: pintado nos dois tamanhos em que fica parado, para as letras estarem certas em cada um. Pelo caminho estica-se
 * o grande (letras pintadas de novo a cada tamanho são o que há de mais caro).
 */
internal class ScaledName(type: ListType, info: ChannelInfo, room: Float) {
    private val u = type.unit
    val title = TitleLine(type, info, 31f, 660, 40f, -0.9f, most = room / Beside.SMALL)

    /** O tamanho com que cabe quando é o escolhido. */
    val fits = min(1f, room / title.width).coerceAtLeast(Beside.SMALL)
    @Volatile private var big: ImageBitmap? = null
    @Volatile private var small: ImageBitmap? = null

    /** Pinta-o já, com a ajuda de quem sabe fazer imagens ([picture]: a escala, e o que desenhar). */
    fun bake(with: WordPaint, picture: (Float, DrawScope.() -> Unit) -> ImageBitmap) {
        if (big != null) return
        val letters: DrawScope.() -> Unit = { title.run { paint(0f, 0f, width * u, 1f, with.icons) } }
        small = picture(Beside.SMALL, letters)
        big = picture(fits, letters)
    }

    /** [x]: onde começa (à direita, em árabe); [y]: o meio dele; [s]: o tamanho. */
    fun DrawScope.paint(x: Float, y: Float, s: Float, rtl: Boolean, alpha: Float, icons: WordIcons) {
        if (alpha < 0.01f) return
        val w = title.width * u * s
        val left = if (rtl) x - w else x
        val top = y - title.height * u * s / 2
        val still = s <= Beside.SMALL + 0.002f
        val image = if (still) small else big
        if (image == null) withTransform({
            translate(left, top)
            scale(s, s, Offset.Zero)
        }) { title.run { paint(0f, 0f, width * u, alpha, icons) } }
        // (Parado, num píxel certo.)
        else if (still) paste(image, round(left), round(top), u, alpha)
        else if (s >= fits - 0.002f) paste(image, round(left), round(top), u, alpha)
        else paste(image, left, top, u, alpha, s / fits)
    }
}

/** As palavras de um canal nesta lista: o nome e, por baixo, o que está a dar e a barra com o que falta. */
internal class BesideWords(type: ListType, private val info: ChannelInfo) : ListText() {
    private val u = type.unit
    private val k = type.scale
    val name = ScaledName(type, info, Beside.NAME_WIDTH)
    private val programme = info.programme?.let { type.line(it, type.style(18f, 470, 23f, -0.15f), Beside.NAME_WIDTH) }
    private val left = info.left?.let { type.line(it, type.style(15.5f, 500, 19f).tabular) }
    val blockWidth = Beside.NAME_WIDTH
    private val blockHeight = (programme?.let { it.size.height / u + 9 * k } ?: 0f) + (left?.let { it.size.height / u } ?: 0f)
    override val width = name.title.width
    override val height = name.title.height

    @Volatile private var more: ImageBitmap? = null
    override fun bake(with: WordPaint) {
        name.bake(with) { scale, paint -> picture(with, name.title.width, name.title.height, scale, paint) }
        if (more == null && blockHeight > 0) more = picture(with, blockWidth, blockHeight) { letters(0f, 0f, 1f, with.accent) }
    }

    fun DrawScope.more(x: Float, y: Float, alpha: Float, accent: Accent) {
        more?.let { paste(it, x, y, u, alpha) } ?: letters(x, y, alpha, accent)
    }

    private fun DrawScope.letters(x: Float, y: Float, alpha: Float, accent: Accent) {
        val rtl = layoutDirection == LayoutDirection.Rtl
        val all = blockWidth * u
        fun put(at: Float, w: Float) = if (rtl) x + all - at - w else x + at
        var top = y
        programme?.let {
            drawText(it, Color.White.copy(alpha = 0.82f), Offset(put(0f, it.size.width.toFloat()), top), alpha)
            top += it.size.height + 9 * k * u
        }
        left?.let {
            val w = 150 * u
            val h = 4 * u
            programmeBar(Offset(put(0f, w), top + it.size.height / 2f - h / 2), w, h, info.done, accent, alpha)
            drawText(it, Color.White.copy(alpha = 0.62f), Offset(put(w + 13 * u, it.size.width.toFloat()), top), alpha)
        }
    }
}

/** Um grupo, uma lista de canais ou uma opção: o nome, e por baixo quantos canais tem. */
internal class BesideRow(type: ListType, val row: WordRow) : ListText() {
    private val room = Beside.NAME_WIDTH + Beside.NAME_LEFT - Beside.TILE_LEFT - (if (row.lock != WordRow.Lock.NONE) 40 else 0) - (if (row.check) 44 else 0)
    val name = ScaledName(type, plain(row.name), room)
    val more = row.more()?.let { type.line(it, type.style(18f, 470, 23f, -0.15f).tabular, room) }
    override val width = name.title.width
    override val height = name.title.height
    override fun bake(with: WordPaint) = name.bake(with) { scale, paint -> picture(with, name.title.width, name.title.height, scale, paint) }
}

/** Só um nome, sem nada do que um canal tem. */
internal fun plain(name: String) = ChannelInfo(name, null, null, null, 0f, favorite = false, locked = false, live = false, quality = null)
