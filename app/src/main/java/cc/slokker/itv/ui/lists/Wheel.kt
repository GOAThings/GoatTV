package cc.slokker.itv.ui.lists

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.theme.Accent
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt

/** O que uma linha tem no lugar do logótipo. */
internal sealed interface WheelTile {
    /** Um símbolo numa placa; [brand]: nas cores da app. */
    class Sign(val icon: ImageVector, val brand: Boolean = false) : WheelTile
    class Switch(val on: Boolean) : WheelTile
    class Colour(val brush: Brush) : WheelTile
    class Logo(val channel: Channel) : WheelTile

    /** A imagem de um programa; sem ela, o logótipo do canal. */
    class Picture(val url: String, val channel: Channel) : WheelTile
}

/** Uma linha do guia de um canal ou de uma página das definições. */
internal class WheelRow(
    val key: String,
    val name: String,
    /** Antes do nome, mais apagada: a hora de um programa. */
    val number: String? = null,
    /** Por baixo do nome, quando é a escolhida; e a barra, com quanto falta. */
    val more: String? = null,
    val left: String? = null,
    val done: Float = 0f,
    val tile: WheelTile? = null,
    /** A seguir ao nome. */
    val signs: List<ImageVector> = emptyList(),
    /** Já passou, ou não se pode escolher. */
    val faint: Boolean = false,
)

/** Em que linha se está. */
@Stable
internal class WheelState(start: Int) {
    val motion = BesideWheel()
    val clock = FrameClock()
    var at by mutableIntStateOf(start)
        private set

    init {
        motion.jump(start)
    }

    /** Uma linha para cima ou para baixo, de [count]; false: já é a última. */
    fun step(dy: Int, count: Int, run: Boolean): Boolean {
        if (at + dy !in 0 until count) return false
        at += dy
        motion.to(at, clock.start(), run)
        return true
    }

    /** As linhas são outras. */
    fun jump(to: Int) {
        if (to == at) return
        at = to
        motion.jump(to)
        clock.start()
    }
}

/** As linhas, ao lado da imagem: a escolhida fica sempre a meio do ecrã. Só se desenham; as teclas são de quem as põe. */
@Composable
internal fun Wheel(state: WheelState, rows: List<WheelRow>, type: ListType, logos: Boolean, modifier: Modifier = Modifier) {
    val unit = type.unit
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val accent = LocalAccent.current
    val icons = WordIcons(rememberSign(ItvIcons.Star, 30 * unit), rememberSign(ItvIcons.Lock, 26 * unit)).let { remember(it.star, it.lock) { it } }
    val paint = remember(type, icons, accent) { WordPaint(type, icons, accent) }
    val text = remember(type, rows) { RowCache(rows) { it.words(type) } }
    val tiles = rememberLogoTiles(unit, BesideLines.TILE_WIDTH, BesideLines.TILE_HEIGHT, BesideLines.TILE_RADIUS, BesideLines.LARGE, logos)
    val pictures = remember(unit) {
        val k = unit * BesideLines.LARGE
        PictureTiles(context.applicationContext, scope, TileSize((BesideLines.TILE_WIDTH * k).roundToInt(), (BesideLines.TILE_HEIGHT * k).roundToInt(), BesideLines.TILE_RADIUS * k))
    }
    // Os símbolos desta página, pintados uma vez no maior tamanho que têm.
    val used = remember(rows) { rows.flatMap { row -> row.signs + listOfNotNull((row.tile as? WheelTile.Sign)?.icon) }.distinct() }
    val signs = used.associateWith { key(it.name) { rememberSign(it, SIGN * BesideLines.LARGE * unit) } }
    val still = OpeningChoice.reduceMotion(context)
    SideEffect {
        state.motion.still = still
        state.clock.start()
    }
    LaunchedEffect(state) { state.clock.run { !state.motion.rests(it) } }
    LaunchedEffect(text, paint) { snapshotFlow { state.at }.collectLatest { at -> Letters.work { text.near(at, paint) } } }
    LaunchedEffect(rows, tiles, pictures) {
        snapshotFlow { state.at }.collect { at ->
            val near = NEAR.mapNotNull { rows.getOrNull(at + it)?.tile }
            pictures.want(near.mapNotNull { (it as? WheelTile.Picture)?.url })
            tiles.want(near.mapNotNull { (it as? WheelTile.Logo)?.channel ?: (it as? WheelTile.Picture)?.channel }.distinctBy { it.uid })
        }
    }
    DisposableEffect(pictures) { onDispose { pictures.want(emptyList()) } }
    Spacer(
        modifier.fillMaxHeight().width(DESIGN * (BesideLines.LEFT - 4)).drawBehind {
            val t = state.clock.now
            tiles.painted
            pictures.painted
            val lines = state.motion
            // (O ecrã todo é desta linha: a altura dela é a do desenho.)
            lines.screen = size.height / unit
            val at = lines.position(t)
            for (i in ceil(at - BesideLines.REACH).toInt()..floor(at + BesideLines.REACH).toInt()) {
                val row = rows.getOrNull(i) ?: continue
                val d = i - at
                val alpha = lines.edge(d) * (if (row.faint) 0.6f else 1f)
                if (alpha < 0.01f) continue
                val after = row.signs.mapNotNull { sign -> signs[sign]?.let { it to 22f } }
                val words = text[i]
                if (words is BesideWords) {
                    val x = BesideLines.TILE_LEFT + BesideLines.TILE_WIDTH / 2
                    val start = if (row.tile == null) BesideLines.TILE_LEFT else BesideLines.NAME_LEFT
                    row.tile?.let { plate(it, (if (rtl) size.width - x * unit else x * unit), lines.rowY(d) * unit, lines.tileScale(d) * unit, alpha * lines.tileAlpha(d), tiles, pictures, signs, accent) }
                    rowName(words.name, start, d, lines, unit, rtl, alpha, icons)
                    rowSigns(after, words.name, start, d, lines, unit, rtl, alpha)
                    val more = lines.moreAlpha(d) * alpha
                    val from = (start + 1) * unit
                    if (more >= 0.01f) words.run { more(round(if (rtl) size.width - from - blockWidth * unit else from), lines.moreY(d) * unit, more, accent) }
                } else if (words is BesideRow) {
                    rowName(words.name, BesideLines.TILE_LEFT, d, lines, unit, rtl, alpha, icons)
                    rowSigns(after, words.name, BesideLines.TILE_LEFT, d, lines, unit, rtl, alpha)
                    rowMore(words.more, BesideLines.TILE_LEFT + 1, d, lines, unit, rtl, alpha)
                }
            }
        },
    )
}

private fun WheelRow.words(type: ListType): ListText =
    if (tile == null && left == null && number == null) BesideRow(type, name, more, 32 * signs.size)
    else BesideWords(
        type, ChannelInfo(name, number, more, left, done, favorite = false, locked = false, live = false, quality = null), 32 * signs.size,
        if (tile == null) BesideRow.ROOM else BesideLines.NAME_WIDTH,
    )

/** O mosaico de uma linha, com o meio em [cx], [cy]; [k]: um ponto do desenho em píxeis, no tamanho a que ele está. */
private fun DrawScope.plate(
    what: WheelTile, cx: Float, cy: Float, k: Float, alpha: Float, tiles: LogoTiles, pictures: PictureTiles, signs: Map<ImageVector, ImageBitmap>, accent: Accent,
) {
    when (what) {
        is WheelTile.Logo -> return tile(tiles[what.channel], cx, cy, k, alpha)
        is WheelTile.Picture -> return tile(pictures[what.url] ?: if (pictures.failed(what.url)) tiles[what.channel] else null, cx, cy, k, alpha)
        is WheelTile.Sign -> {
            if (what.brand) filled(accent.brush, cx, cy, BesideLines.TILE_WIDTH * k, BesideLines.TILE_HEIGHT * k, BesideLines.TILE_RADIUS * k, alpha) else tile(null, cx, cy, k, alpha)
            val side = SIGN * k
            signs[what.icon]?.let { sign(it, cx - side / 2, cy - side / 2, side, alpha * 0.92f) }
        }
        is WheelTile.Colour -> {
            tile(null, cx, cy, k, alpha)
            filled(what.brush, cx, cy, 26 * k, 26 * k, 13 * k, alpha)
        }
        is WheelTile.Switch -> {
            tile(null, cx, cy, k, alpha)
            val w = 42 * k
            val h = 24 * k
            if (what.on) filled(accent.brush, cx, cy, w, h, h / 2, alpha)
            translate(cx - w / 2, cy - h / 2) {
                if (!what.on) drawRoundRect(Color.White, size = Size(w, h), cornerRadius = CornerRadius(h / 2), alpha = alpha * 0.22f)
                val rtl = layoutDirection == LayoutDirection.Rtl
                drawCircle(Color.White, h / 2 - 3 * k, Offset(if (what.on != rtl) w - h / 2 else h / 2, h / 2), alpha)
            }
        }
    }
}

/** Um retângulo redondo com o meio em [cx], [cy], cheio com [brush] (um degradê vai de uma ponta dele à outra). */
private fun DrawScope.filled(brush: Brush, cx: Float, cy: Float, w: Float, h: Float, round: Float, alpha: Float) =
    inset(cx - w / 2, cy - h / 2, size.width - cx - w / 2, size.height - cy - h / 2) { drawRoundRect(brush, cornerRadius = CornerRadius(round), alpha = alpha) }

/** O lado de um símbolo na placa dele (medidas do desenho). */
private const val SIGN = 27f

/** As linhas de que se pedem as imagens antes de se verem, das mais perto para as mais longe. */
private val NEAR = listOf(0) + (1..8).flatMap { listOf(it, -it) }
