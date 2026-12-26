package cc.slokker.itv.ui.lists

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.common.LocalChannelLogos
import cc.slokker.itv.ui.island.ISLAND_TILE
import cc.slokker.itv.ui.island.IslandTiles
import cc.slokker.itv.ui.theme.ItvFont
import cc.slokker.itv.ui.theme.LogoInk
import cc.slokker.itv.ui.theme.LogoTile
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.size.Scale
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** O tamanho de um mosaico no ecrã (px, no maior que chega a ter) e os cantos dele. */
internal data class TileSize(val width: Int, val height: Int, val corner: Float)

/**
 * Os mosaicos dos canais ([LogoTile]) já pintados: o logótipo carrega-se e mede-se uma vez, fora da thread do ecrã, e fica uma imagem do
 * tamanho certo, com os cantos dela, que só se copia para o ecrã. Enquanto não há, desenha-se o vazio ([LogoTile.GRAPHITE]).
 */
@Stable
internal class LogoTiles(
    private val context: Context,
    private val scope: CoroutineScope,
    private val size: TileSize,
    /** Um logótipo do guia, do país ou escolhido, em vez do da lista. */
    private val overrides: Map<String, String>,
    /** false: logótipos desligados nas Definições; o nome fica no lugar deles. */
    private val logos: Boolean,
    private val texts: TileTexts,
) {
    /** Conta os mosaicos que chegaram: quem desenha volta a desenhar. */
    var painted by mutableIntStateOf(0)
        private set
    private val ready = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>) = size > KEPT
    }
    private val loading = HashMap<String, Job>()

    /** Nas listas grandes há canais com o mesmo logótipo (e com o mesmo nome): pintam-se uma vez. */
    private fun url(channel: Channel): String? = if (logos) overrides[channel.key] ?: channel.logo?.takeIf { it.isNotBlank() } else null

    private fun key(channel: Channel): String = url(channel) ?: "\u0000${channel.name}"

    operator fun get(channel: Channel): ImageBitmap? = ready[key(channel)]

    /** A cor do mosaico de um canal (0xRRGGBB), se já se sabe; sem logótipo, a da placa. */
    fun color(channel: Channel): Int? = if (key(channel) !in ready) null else url(channel)?.let { Rules[it]?.tile?.color } ?: LogoTile.GRAPHITE

    /** Os que se vão ver, do mais perto para o mais longe; o que já não interessa deixa de se carregar. */
    fun want(channels: List<Channel>) {
        val keys = channels.mapTo(HashSet(), ::key)
        loading.entries.removeAll { (key, job) -> (key !in keys).also { if (it) job.cancel() } }
        for (channel in channels) {
            val key = key(channel)
            if (key in ready || key in loading) continue
            loading[key] = scope.launch {
                val tile = withContext(Work) { runCatching { paint(channel) }.getOrNull() }
                loading.remove(key)
                if (tile != null) {
                    ready[key] = tile
                    painted++
                }
            }
        }
    }

    private suspend fun paint(channel: Channel): ImageBitmap {
        val url = url(channel)
        val logo = url?.let { address ->
            val request = ImageRequest.Builder(context).data(address).size(size.width, size.height).allowHardware(false).build()
            (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
        }
        val tile = if (logo == null) null else Rules.getOrPut(url) { Known(measure(logo)) }.tile
        val out = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val all = RectF(0f, 0f, size.width.toFloat(), size.height.toFloat())
        canvas.drawColor((tile?.color ?: LogoTile.GRAPHITE) or OPAQUE)
        if (tile != null && logo != null) canvas.drawLogo(logo, tile)
        else Letters.paint { texts.draw(out, if (logos) LogoTile.initials(channel.name) else channel.name, whole = !logos) }
        return finish(out, size.corner)
    }

    /** Uma cópia pequena basta para a regra partilhada decidir. */
    private fun measure(logo: Bitmap): LogoTile? {
        var small = logo
        val longest = { max(small.width, small.height) }
        while (longest() > 2 * LogoTile.SAMPLE) small = Bitmap.createScaledBitmap(small, max(1, small.width / 2), max(1, small.height / 2), true)
        val k = LogoTile.SAMPLE.toFloat() / longest()
        if (k < 1f) small = Bitmap.createScaledBitmap(small, max(1, (small.width * k).roundToInt()), max(1, (small.height * k).roundToInt()), true)
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        return LogoTile.of(pixels, small.width, small.height)
    }

    private fun Canvas.drawLogo(logo: Bitmap, tile: LogoTile) {
        val from = Rect(
            (tile.left * logo.width).toInt(), (tile.top * logo.height).toInt(),
            (tile.right * logo.width).roundToInt().coerceAtMost(logo.width), (tile.bottom * logo.height).roundToInt().coerceAtMost(logo.height),
        )
        if (from.isEmpty) return
        val across = width.toFloat() / from.width()
        val down = height.toFloat() / from.height()
        val scale = when (tile.ink) {
            LogoInk.COVER -> max(across, down)
            LogoInk.BOX -> min(across * LogoTile.BOX_WIDTH, down * LogoTile.BOX_HEIGHT)
            else -> min(across * LogoTile.WIDTH, down * LogoTile.HEIGHT)
        }
        val w = from.width() * scale
        val h = from.height() * scale
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        if (tile.ink == LogoInk.WHITE) paint.colorFilter = PorterDuffColorFilter(android.graphics.Color.WHITE, PorterDuff.Mode.SRC_IN)
        if (tile.ink == LogoInk.BLACK) paint.colorFilter = PorterDuffColorFilter(DARK, PorterDuff.Mode.SRC_IN)
        drawBitmap(logo, from, RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), paint)
    }

    /** A regra de um logótipo; null: carregou, mas não se vê nada nele. */
    private class Known(val tile: LogoTile?)

    private companion object {
        /** Quantos mosaicos ficam guardados: os de uma lista à volta de onde se está. */
        const val KEPT = 64
        const val OPAQUE = 0xFF000000.toInt()
        const val DARK = 0xFF0B0C10.toInt()

        /** Já medidos: url → a regra dele. Vale para toda a app. */
        val Rules = ConcurrentHashMap<String, Known>()

        @OptIn(ExperimentalCoroutinesApi::class)
        val Work = Dispatchers.Default.limitedParallelism(3)
    }
}

/** Uma imagem com os cantos redondos e um fio claro à volta, já na memória da GPU: a primeira vez que se vê não custa mais do que as outras. */
private fun finish(out: Bitmap, corner: Float): ImageBitmap {
    val canvas = Canvas(out)
    val all = RectF(0f, 0f, out.width.toFloat(), out.height.toFloat())
    // Os cantos: o que sobra apaga-se, com a borda lisa.
    canvas.saveLayer(all, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
    canvas.drawRoundRect(all, corner, corner, Paint(Paint.ANTI_ALIAS_FLAG))
    canvas.restore()
    val line = max(1f, out.width / 82f)
    canvas.drawRoundRect(
        RectF(line / 2, line / 2, all.right - line / 2, all.bottom - line / 2), corner - line / 2, corner - line / 2,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = line
            color = 0x1AFFFFFF
        },
    )
    val fast = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) out.copy(Bitmap.Config.HARDWARE, false) else null
    return (fast ?: out).asImageBitmap()
}

/** As imagens dos programas nas linhas do guia de um canal, com a forma dos mosaicos: carregam-se fora da thread do ecrã. */
@Stable
internal class PictureTiles(private val context: Context, private val scope: CoroutineScope, private val size: TileSize) {
    /** Conta as que chegaram: quem desenha volta a desenhar. */
    var painted by mutableIntStateOf(0)
        private set
    private val ready = object : LinkedHashMap<String, ImageBitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>) = size > 40
    }
    private val missing = HashSet<String>()
    private val loading = HashMap<String, Job>()

    operator fun get(url: String): ImageBitmap? = ready[url]

    /** Não se conseguiu carregar. */
    fun failed(url: String): Boolean = url in missing

    fun want(urls: List<String>) {
        loading.entries.removeAll { (url, job) -> (url !in urls).also { if (it) job.cancel() } }
        for (url in urls.distinct()) {
            if (url in ready || url in loading || url in missing) continue
            loading[url] = scope.launch {
                val tile = withContext(Dispatchers.Default) { runCatching { paint(url) }.getOrNull() }
                loading.remove(url)
                if (tile == null) missing += url else ready[url] = tile
                painted++
            }
        }
    }

    private suspend fun paint(url: String): ImageBitmap? {
        val request = ImageRequest.Builder(context).data(url).size(size.width, size.height).scale(Scale.FILL).allowHardware(false).build()
        val picture = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap() ?: return null
        val out = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        val k = max(size.width.toFloat() / picture.width, size.height.toFloat() / picture.height)
        val w = picture.width * k
        val h = picture.height * k
        // (Um cartaz ao alto mostra a parte de cima, onde estão as caras.)
        val top = if (h > 1.4f * size.height) (size.height - h) * 0.2f else (size.height - h) / 2
        Canvas(out).drawBitmap(picture, null, RectF((size.width - w) / 2, top, (size.width + w) / 2, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
        return finish(out, size.corner)
    }
}

/** O que se escreve num mosaico sem logótipo: as iniciais, ou o nome todo em duas linhas pequenas. */
internal class TileTexts(private val measurer: TextMeasurer, private val density: Density, private val direction: LayoutDirection, private val unit: Float) {
    fun draw(out: Bitmap, text: String, whole: Boolean) {
        if (text.isBlank()) return
        val style = TextStyle(
            color = Color.White.copy(alpha = if (whole) 0.94f else 0.90f), fontFamily = ItvFont, textAlign = TextAlign.Center,
            fontWeight = FontWeight(if (whole) 600 else 700), fontSize = size(if (whole) 15.5f else 25f), lineHeight = size(if (whole) 18f else 28f),
            letterSpacing = size(if (whole) -0.2f else -0.4f),
        )
        val width = (out.width * 0.84f).toInt()
        val layout = synchronized(measurer) {
            measurer.measure(
                text, style, TextOverflow.Ellipsis, softWrap = whole, maxLines = if (whole) 2 else 1,
                constraints = if (whole) Constraints(maxWidth = width) else Constraints(), layoutDirection = direction, density = density,
            )
        }
        // As iniciais que não cabem encolhem.
        val fit = (width / layout.size.width.coerceAtLeast(1).toFloat()).coerceAtMost(1f)
        val canvas = androidx.compose.ui.graphics.Canvas(out.asImageBitmap())
        canvas.translate((out.width - layout.size.width * fit) / 2f, (out.height - layout.size.height * fit) / 2f)
        canvas.scale(fit, fit)
        TextPainter.paint(canvas, layout)
    }

    /** Uma medida do desenho, no tamanho maior de um mosaico. */
    private fun size(px: Float): TextUnit = (px * unit * GROWN / (density.density * density.fontScale)).sp

    private companion object {
        /** Quanto as letras são maiores do que as medidas do desenho: os mosaicos são feitos para o tamanho do escolhido. */
        const val GROWN = 1.17f
    }
}

/** Os mosaicos para uma lista: [width] × [height] e os cantos, nas medidas do desenho, e o maior tamanho que chegam a ter ([largest]). */
@Composable
internal fun rememberLogoTiles(unit: Float, width: Float, height: Float, corner: Float, largest: Float, logos: Boolean): LogoTiles {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val overrides = LocalChannelLogos.current
    val fonts = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val tiles = remember(unit, overrides, logos, density, direction) {
        val k = unit * largest
        LogoTiles(
            context.applicationContext, scope, TileSize((width * k).roundToInt(), (height * k).roundToInt(), corner * k), overrides, logos,
            TileTexts(TextMeasurer(fonts, density, direction, cacheSize = 0), density, direction, unit),
        )
    }
    DisposableEffect(tiles) { onDispose { tiles.want(emptyList()) } }
    return tiles
}

/** As medidas de um mosaico na ilha dos avisos. */
internal object IslandTile {
    const val WIDTH = 82f
    const val HEIGHT = 56f
    const val RADIUS = 16f
}

/** Os mosaicos para a ilha dos avisos, iguais aos das listas: o logótipo que vem a voar de lá é o que ela mostra. */
@Composable
internal fun rememberIslandTiles(): IslandTiles {
    val unit = with(LocalDensity.current) { DESIGN.toPx() }
    val tiles = rememberLogoTiles(unit, IslandTile.WIDTH, IslandTile.HEIGHT, IslandTile.RADIUS, ISLAND_TILE.width / DESIGN / IslandTile.WIDTH, logos = true)
    return remember(tiles) {
        object : IslandTiles {
            override val painted get() = tiles.painted
            override fun want(channel: Channel) = tiles.want(listOf(channel))
            override fun get(channel: Channel) = tiles[channel]
        }
    }
}
