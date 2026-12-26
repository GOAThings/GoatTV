package cc.slokker.itv.ui.lists

import androidx.compose.animation.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.LayoutDirection
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.theme.Accent
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/** Com que se desenha a lista; [unit]: um ponto do desenho em píxeis. */
internal class ListLook(
    val unit: Float, val type: ListType, val pieces: ListPieces, val tiles: LogoTiles, val rows: RowCache<WordRow>, val icons: WordIcons, val check: ImageBitmap, val open: ImageBitmap,
    val accent: Accent,
    /** Por cima das listas de canais ou das opções de uma, e ao fundo delas. */
    val title: TextLayoutResult?, val hint: TextLayoutResult?,
    /** O título dos atalhos escolhidos nas definições. */
    val own: TextLayoutResult,
)

/** O que a lista mostra. */
internal enum class Level { CHANNELS, GROUPS, PLAYLISTS, OPTIONS }

/**
 * O tema "ao lado da imagem": o canal encolhe para o lado ([picture], no vídeo) e a lista fica em preto ao pé dele, com os logótipos e os nomes. Tudo o que
 * se mexe está no [Beside]; aqui desenha-se. A imagem fica ao lado também com as definições abertas (ver [Beside.keep]).
 */
@Stable
internal class ListFace {
    val motion = Beside()
    val clock = FrameClock()
    val state by lazy(LazyThreadSafetyMode.NONE) { ListState(this) }

    /** Traz-se da composição, antes de cada desenho. */
    var look: ListLook? = null
    private val ring = HoldRing()
    private val rtl get() = state.rtl

    /** A cor à volta da lista ([BesideGlow]); sem ela, só preto. */
    private var glowing by mutableStateOf(false)
    private val glow = Animatable(Color.Black)

    /** Passa para a cor de um canal (0xRRGGBB), ou apaga-se com null. */
    suspend fun glow(color: Int?) {
        if (color == null && !glowing) return
        glowing = true
        glow.animateTo(color?.let { Color(0xFF000000 or BesideGlow.of(it).toLong()) } ?: Color.Black, tween(420))
        if (color == null) glowing = false
    }

    /** Onde está a imagem. Só muda quando ela se mexe: com a lista a andar, nem o vídeo nem o preto à volta se desenham outra vez. */
    private data class Frame(val x: Float, val y: Float, val w: Float, val h: Float, val round: Float)

    private val frame by derivedStateOf {
        val t = clock.now
        if (ListSwitches.picture) Frame(motion.pictureX(t), motion.pictureY(t), motion.pictureWidth(t), motion.pictureHeight(t), motion.pictureRound(t))
        else Frame(0f, 0f, motion.wide, motion.screen, 0f)
    }

    fun words(type: ListType, info: ChannelInfo): ListText = BesideWords(type, info)
    fun row(type: ListType, row: WordRow): ListText =
        BesideRow(type, row.name, row.more(), (if (row.lock != WordRow.Lock.NONE) 40 else 0) + (if (row.check) 44 else 0))

    /** Para o vídeo: põe-no no sítio dele só por transformação (não se mede outra vez nem se refaz a superfície), e continua a dar sem falhas. */
    val picture: Modifier = Modifier.graphicsLayer {
        val p = frame
        transformOrigin = TransformOrigin(0f, 0f)
        scaleX = p.w / motion.wide
        scaleY = scaleX
        translationX = size.width * (if (rtl) motion.wide - p.x - p.w else p.x) / motion.wide
        translationY = size.height * p.y / motion.screen
    }

    /** Tudo o que a lista desenha. */
    @Composable
    fun BoxScope.Layers() {
        // À volta da imagem já é preto (o fundo do leitor, onde o vídeo não está). A cor do canal acaba antes dela.
        if (glowing) Spacer(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(DESIGN * BesideGlow.WIDE)
                .graphicsLayer {
                    alpha = motion.around(clock.now) * motion.alpha(clock.now)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawBehind {
                    val color = glow.value
                    val r = size.width
                    val from = Offset(if (layoutDirection == LayoutDirection.Rtl) r else 0f, size.height / 2)
                    drawRect(
                        Brush.radialGradient(
                            0f to color.copy(alpha = BesideGlow.STRENGTH), 0.55f to color.copy(alpha = BesideGlow.STRENGTH * 0.36f), 1f to color.copy(alpha = 0f), center = from, radius = r,
                        ),
                    )
                },
        )
        // Só se desenham os quatro cantos, por cima da imagem.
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
                .width(DESIGN * (BesideLines.LEFT - 4))
                .graphicsLayer {
                    alpha = motion.alpha(clock.now)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawBehind { draw() },
        )
    }

    /** O sítio da linha do canal escolhido, e ela tal como lá está: daí sai o menu das listas de favoritos. */
    fun BoxScope.rowPlace(): Modifier = Modifier.align(Alignment.CenterStart).offset(x = DESIGN * ROW_LEFT).size(DESIGN * ROW_WIDTH, DESIGN * ROW_HEIGHT)

    @Composable
    fun RowFace(channel: Channel, words: ListText) = Canvas(Modifier.size(DESIGN * ROW_WIDTH, DESIGN * ROW_HEIGHT)) {
        val look = look ?: return@Canvas
        val u = look.unit
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun side(x: Float) = ((x - ROW_LEFT) * u).let { if (rtl) size.width - it else it }
        val middle = size.height / 2
        look.tiles[channel]?.let { tile(it, side(BesideLines.TILE_LEFT + BesideLines.TILE_WIDTH / 2), middle, BesideLines.LARGE * u, 1f) }
        (words as? BesideWords)?.run {
            name.run { paint(side(BesideLines.NAME_LEFT), middle - BesideLines.NAME_UP * u, fits, rtl, 1f, look.icons) }
            more(round(side(BesideLines.NAME_LEFT + 1) - if (rtl) blockWidth * u else 0f), middle - 2 * u, 1f, look.accent)
        }
    }

    // ---- O desenho ----

    /**
     * Uma vez, com a lista ainda por abrir: um pouco de tudo o que ela pinta, num canto e quase transparente. A primeira vez que a GPU desenha uma coisa
     * tem de preparar o programa para isso, e na primeira abertura custava frames.
     */
    private fun DrawScope.warm(look: ListLook) {
        if (warmed || !look.pieces.ready) return
        warmed = true
        look.pieces.run { sample(look.icons.star) }
    }

    private var warmed = false

    private fun DrawScope.draw() {
        val t = clock.now
        val look = look ?: return
        if (!motion.seen(t)) return warm(look)
        if (!motion.listed(t)) return
        look.tiles.painted
        if (motion.inShortcuts(t)) return shortcuts(t, look)
        val words = motion.inWords(t)
        val at = motion.position(t)
        for (i in ceil(at - BesideLines.REACH).toInt()..floor(at + BesideLines.REACH).toInt()) {
            val d = i - at
            val alpha = motion.rowAlpha(d, t)
            if (alpha < 0.01f) continue
            if (words) group(i, d, t, look, alpha) else channel(i, d, t, look, alpha)
        }
        if (words) titles(t, look)
    }

    /** Um sítio contado do lado onde a lista está. */
    private fun DrawScope.side(x: Float, wide: Float = 0f) = if (rtl) size.width - x - wide else x

    private fun DrawScope.channel(i: Int, d: Float, t: Double, look: ListLook, alpha: Float) {
        val ch = state.channel(i) ?: return
        val u = look.unit
        val dx = motion.rowX(d, t)
        val scale = motion.chosenScale(d, t) * u
        val cx = side((BesideLines.TILE_LEFT + BesideLines.TILE_WIDTH / 2 + dx) * u)
        val cy = motion.rowY(d) * u
        if (ListSwitches.tiles) tile(look.tiles[ch], cx, cy, scale, alpha * motion.tileAlpha(d))
        if (i == state.at) ring.run { paint(state, t, cx, cy, BesideLines.TILE_WIDTH * scale, BesideLines.TILE_HEIGHT * scale, BesideLines.TILE_RADIUS * scale, u) }
        if (!ListSwitches.words) return
        val words = state.words?.get(ch) as? BesideWords ?: return
        rowName(words.name, BesideLines.NAME_LEFT + dx * 1.25f, d, motion, u, rtl, alpha, look.icons)
        val more = motion.moreAlpha(d) * alpha
        if (more >= 0.01f) words.run { more(round(side((BesideLines.NAME_LEFT + 1 + dx * 1.4f) * u, blockWidth * u)), motion.moreY(d) * u, more, look.accent) }
    }

    private fun DrawScope.group(i: Int, d: Float, t: Double, look: ListLook, alpha: Float) {
        val row = state.rows.getOrNull(i) ?: return
        val u = look.unit
        val words = look.rows[i] as BesideRow
        val dx = motion.rowX(d, t)
        if (!ListSwitches.words) return
        rowName(words.name, BesideLines.TILE_LEFT + dx * 1.25f, d, motion, u, rtl, alpha, look.icons)
        // Os sinais a seguir ao nome: o cadeado, e a lista que está a uso.
        val signs = listOfNotNull(
            when (row.lock) {
                WordRow.Lock.NONE -> null
                WordRow.Lock.CLOSED -> look.icons.lock to 22f
                WordRow.Lock.OPEN -> look.open to 22f
            },
            if (row.check) look.check to 26f else null,
        )
        rowSigns(signs, words.name, BesideLines.TILE_LEFT + dx * 1.25f, d, motion, u, rtl, alpha)
        rowMore(words.more, BesideLines.TILE_LEFT + 1 + dx * 1.4f, d, motion, u, rtl, alpha)
    }

    /** Os atalhos: um círculo e o nome de cada um. O escolhido fica branco. */
    private fun DrawScope.shortcuts(t: Double, look: ListLook) {
        val u = look.unit
        val all = state.shortcuts
        val alpha = motion.shortcutAlpha(t)
        if (alpha < 0.01f) return
        val dx = motion.shortcutX(t)
        all.forEachIndexed { i, item ->
            val on = motion.picked(i, t)
            val y = motion.shortcutY(i, all.size, state.own) * u
            val at = Offset(side((BesideLines.TILE_LEFT + Beside.SHORTCUT_SIDE / 2 + dx) * u), y)
            val grown = Moving.mix(1f, 1.12f, on)
            drawCircle(Color.White, Beside.SHORTCUT_SIDE / 2 * u * grown, at, alpha * Moving.mix(0.13f, 1f, on))
            val s = 25 * u * grown
            translate(at.x - s / 2, at.y - s / 2) { with(item.icon) { draw(Size(s, s), alpha, ColorFilter.tint(lerp(Color.White, Ink, on))) } }
            val name = item.name(look.type)
            val scale = Moving.mix(1f, 1.2f, on)
            val x = side((Beside.SHORTCUT_NAME + dx * 1.2f) * u)
            scale(scale, scale, Offset(x, y)) {
                drawText(name, Color.White, Offset(if (rtl) x - name.size.width else x, y - name.size.height / 2f), alpha * Moving.mix(0.68f, 1f, on))
            }
        }
        if (state.own in 1 until all.size) {
            val y = motion.ownY(all.size, state.own) * u - look.own.size.height / 2f
            drawText(look.own, Color.White, Offset(side((BesideLines.TILE_LEFT + 2 + dx) * u, look.own.size.width.toFloat()), y), alpha * 0.6f)
        }
    }

    /** Nas listas de canais: o que são, e a ajuda ao fundo. */
    private fun DrawScope.titles(t: Double, look: ListLook) {
        val alpha = motion.titleAlpha(t)
        val u = look.unit
        if (alpha < 0.01f) return
        val x = BesideLines.TILE_LEFT * u
        look.title?.let { drawText(it, Color.White, Offset(side(x, it.size.width.toFloat()), 60 * u), alpha * 0.62f) }
        look.hint?.let { drawText(it, Color.White, Offset(side(x, it.size.width.toFloat()), (motion.screen - 60) * u - it.size.height), alpha * 0.46f) }
    }

    private companion object {
        /** A linha do escolhido: até onde vão o logótipo, o nome e o que está por baixo dele. */
        const val ROW_LEFT = 41f
        const val ROW_WIDTH = 418f
        const val ROW_HEIGHT = 104f
    }
}

/** A placa de um mosaico que ainda não chegou, e a de um símbolo. */
internal val TilePlate = Color(0xFF1B1E26)

/** O que se escreve por cima do branco. */
internal val Ink = Color(0xFF0A0B0E)
private val Said = Color.White.copy(alpha = 0.82f)

/** Um mosaico com o meio em [cx], [cy]; [scale]: um ponto do desenho em píxeis, já com o tamanho a que ele está. */
internal fun DrawScope.tile(image: ImageBitmap?, cx: Float, cy: Float, scale: Float, alpha: Float) {
    val w = BesideLines.TILE_WIDTH * scale
    val h = BesideLines.TILE_HEIGHT * scale
    if (image == null) drawRoundRect(TilePlate, Offset(cx - w / 2, cy - h / 2), Size(w, h), CornerRadius(BesideLines.TILE_RADIUS * scale), alpha = alpha)
    else translate(cx - w / 2, cy - h / 2) { scale(w / image.width, h / image.height, Offset.Zero) { drawImage(image, alpha = alpha) } }
}

/** O nome de uma linha a [d] posições do meio, a começar em [x] (medidas do desenho). */
internal fun DrawScope.rowName(name: ScaledName, x: Float, d: Float, lines: BesideLines, u: Float, rtl: Boolean, alpha: Float, icons: WordIcons) {
    name.run { paint(if (rtl) size.width - x * u else x * u, lines.nameY(d) * u, lines.nameScale(d, fits), rtl, alpha * lines.nameAlpha(d), icons) }
}

/** Os sinais a seguir ao nome que começa em [x]: cada um com o lado dele. */
internal fun DrawScope.rowSigns(signs: List<Pair<ImageBitmap, Float>>, name: ScaledName, x: Float, d: Float, lines: BesideLines, u: Float, rtl: Boolean, alpha: Float) {
    val s = lines.nameScale(d, name.fits)
    var at = x + (name.title.width + 14) * s
    for ((image, big) in signs) {
        val w = big * s * u
        sign(image, if (rtl) size.width - at * u - w else at * u, lines.nameY(d) * u - w / 2, w, alpha * 0.74f)
        at += (big + 10) * s
    }
}

/** O que está por baixo do nome do escolhido, numa linha sem mosaico. */
internal fun DrawScope.rowMore(text: TextLayoutResult?, x: Float, d: Float, lines: BesideLines, u: Float, rtl: Boolean, alpha: Float) {
    val seen = lines.moreAlpha(d) * alpha
    if (text == null || seen < 0.01f) return
    drawText(text, Said, Offset(if (rtl) size.width - x * u - text.size.width else x * u, lines.moreY(d) * u), seen)
}
