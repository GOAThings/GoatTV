package cc.slokker.itv.ui.common

import android.graphics.Bitmap
import cc.slokker.itv.ui.theme.radius
import cc.slokker.itv.ui.theme.LocalShapes
import cc.slokker.itv.ui.theme.ItvShapes
import androidx.compose.foundation.layout.width
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.i18n.LocalStrings
import androidx.compose.foundation.Image
import cc.slokker.itv.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.luminance
import androidx.tv.material3.LocalContentColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.ui.theme.ItvColors
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import cc.slokker.itv.ui.theme.tabular
import cc.slokker.itv.data.at
import cc.slokker.itv.data.after
import kotlin.math.roundToInt

/**
 * Logo da app: o logótipo da marca (o do banner e dos ícones, "GOAT" sobre "TV" no gradiente, com o topo de vidro),
 * feito a partir de mockups/goattv-banner/brand-b.html. [size] é a escala (≈ tamanho do texto de antes).
 */
@Composable
fun Logo(modifier: Modifier = Modifier, size: Int = 32) {
    val height = (size * 1.65f).dp
    val px = with(LocalDensity.current) { height.roundToPx() }
    val picture = ImageBitmap.imageResource(if (ItvColors.OnLight) R.drawable.goattv_wordmark_light else R.drawable.goattv_wordmark)
    val sharp = remember(picture, px) { picture.shrunk(px) }
    Image(sharp, contentDescription = "GOAT TV", modifier = modifier.height(height), contentScale = androidx.compose.ui.layout.ContentScale.FillHeight)
}

/** Com [height] píxeis de altura, a metade de cada vez: encolhida de uma só vez ao desenhar, as letras pequenas ficavam aos dentes. */
private fun ImageBitmap.shrunk(height: Int): ImageBitmap {
    var from = asAndroidBitmap()
    while (from.height > height) {
        val next = maxOf(height, from.height / 2)
        from = Bitmap.createScaledBitmap(from, (width * next / this.height.toFloat()).roundToInt().coerceAtLeast(1), next, true)
    }
    return from.asImageBitmap()
}

/**
 * Logo do canal (o escolhido nas Definições, ou o da lista), ou as iniciais quando não há logo / falha a carregar.
 * [initials]: só as iniciais (os logos desligados, nos cartões onde um buraco ficava mal).
 */
@Composable
fun ChannelLogo(channel: Channel, size: Dp, modifier: Modifier = Modifier, initials: Boolean = false) {
    LogoImage(if (initials) null else LocalChannelLogos.current[channel.key] ?: channel.logo, channel.name, size, modifier)
}

/**
 * O número do canal numa coluna com [width]. Nas listas de dezenas de milhares de canais tem cinco algarismos, que não cabem:
 * a letra encolhe, em vez de o número partir em duas linhas.
 */
@Composable
fun ChannelNumber(num: Int, width: Dp, color: Color) {
    val text = num.toString()
    val style = MaterialTheme.typography.labelMedium.tabular
    Text(
        text,
        Modifier.width(width),
        color = color,
        style = if (text.length > 4) style.copy(fontSize = style.fontSize * (3.9f / text.length)) else style,
        maxLines = 1,
        softWrap = false,
    )
}

/** O logótipo num telemóvel, numa caixa de cor [color] com [width]×[height]: a dos escuros é clara, que na outra não se viam (ver [LogoTones]). */
@Composable
internal fun BoxedLogo(channel: Channel, width: Dp, height: Dp, size: Dp, modifier: Modifier = Modifier, initials: Boolean = false, color: Color = Color.Transparent) {
    val url = if (initials) null else LocalChannelLogos.current[channel.key] ?: channel.logo
    val dark = url != null && darkLogo(channel)?.value == true
    val back = if (dark || color != Color.Transparent) Modifier.clip(BOX_SHAPE).logoPlate(channel, color, logo = !initials) else Modifier
    Box(modifier.size(width, height).then(back), contentAlignment = Alignment.Center) {
        LogoImage(url, channel.name, if (dark) minOf(size, height * 0.76f) else size, plated = dark, onSeen = url?.let { { image -> LogoTones.seen(it, image) } })
    }
}

private val BOX_SHAPE = RoundedCornerShape(9.dp)

/**
 * Um logótipo [logo], ou as iniciais de [name] quando é null ou falha a carregar. [plated]: já tem uma placa clara por trás; [onSeen]: a imagem dele,
 * assim que se vê.
 */
@Composable
fun LogoImage(logo: String?, name: String, size: Dp, modifier: Modifier = Modifier, plated: Boolean = false, onSeen: ((coil3.Image) -> Unit)? = null) {
    // As iniciais só aparecem sem logo ou se falhar: muitos logos têm fundo transparente.
    var showInitials by remember(logo) { mutableStateOf(logo == null) }
    // Numa linha com foco (fundo branco, texto escuro) os logos brancos desapareciam: esses (só esses, medidos uma vez)
    // ganham uma placa escura, desenhada por fora do tamanho para não mexer no alinhamento.
    val onWhite = !showInitials && !plated && LocalContentColor.current.luminance() < 0.5f
    val context = LocalPlatformContext.current
    var light by remember(logo) { mutableStateOf(logo?.let { LightLogos[it] }) }
    if (onWhite && logo != null && light == null) {
        LaunchedEffect(logo) {
            val image = logoSample(context, logo, LIGHT_SAMPLE) ?: return@LaunchedEffect
            val measured = withContext(Dispatchers.Default) { runCatching { isLightLogo(image) }.getOrNull() } ?: return@LaunchedEffect
            LightLogos[logo] = measured
            light = measured
        }
    }
    val onLight = onWhite && (light == true || ItvColors.LogosOnPlate)
    val shapes = LocalShapes.current
    // Só o logo; o fundo arredondado fica para as iniciais (quando não há logo).
    Box(
        modifier = modifier
            .size(size)
            .then(
                if (onLight) {
                    Modifier.drawBehind {
                        val pad = 4.dp.toPx()
                        drawRoundRect(
                            color = LOGO_PLATE,
                            topLeft = Offset(-pad, -pad),
                            size = Size(this.size.width + pad * 2, this.size.height + pad * 2),
                            cornerRadius = CornerRadius(shapes.Picture.radius(this.size, this)),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .then(if (showInitials) Modifier.clip(shapes.initials(size)).background(ItvColors.Ink.copy(alpha = 0.10f)) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (showInitials) {
            Text(
                text = name.take(2).uppercase(),
                color = ItvColors.TextDim,
                fontSize = (size.value / 3).sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (logo != null) {
            // Pedido com o tamanho fixo (o mesmo das listas que pré-carregam os logos): assim o Coil encontra-o na cache
            // de memória logo ao compor, e a linha nova aparece num só frame em vez de se compor duas vezes.
            val px = with(LocalDensity.current) { size.roundToPx() }
            val request = remember(logo, px) { ImageRequest.Builder(context).data(logo).size(px).build() }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = onSeen?.let { { state -> it(state.result.image) } },
                onError = { showInitials = true },
                modifier = Modifier.size(size),
            )
        }
    }
}

private val LOGO_PLATE = Color(0xFF1A1D24)

/** Já medidos: url do logótipo → é quase todo claro (sumia numa linha branca). */
private val LightLogos = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

/** O tamanho da amostra para medir um logótipo. */
private const val LIGHT_SAMPLE = 32

/** Quase todos os píxeis que se veem (opacos) são claros: o logótipo desaparecia num fundo branco. */
private fun isLightLogo(bitmap: android.graphics.Bitmap): Boolean {
    var visible = 0
    var bright = 0
    for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
        val c = bitmap.getPixel(x, y)
        if (android.graphics.Color.alpha(c) < 128) continue
        visible++
        val r = android.graphics.Color.red(c); val g = android.graphics.Color.green(c); val b = android.graphics.Color.blue(c)
        if (0.2126 * r + 0.7152 * g + 0.0722 * b > 200) bright++
    }
    return visible > 0 && bright > visible * 0.7
}

/** Logótipos que substituem os da lista aberta, por channelKey (ver AppViewModel.channelLogos). */
val LocalChannelLogos = staticCompositionLocalOf<Map<String, String>> { emptyMap() }

/** Relógio que atualiza a cada 15 s (barras de progresso do EPG). */
@Composable
fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(15_000)
            value = System.currentTimeMillis()
        }
    }
    return now
}

/** EPG curto do canal: devolve logo o que está em cache e depois pede ao servidor. */
@Composable
fun rememberEpg(channel: Channel?, cached: (Channel) -> List<EpgEntry>, load: suspend (Channel) -> List<EpgEntry>): List<EpgEntry> {
    val state = produceState(channel?.let(cached).orEmpty(), channel) {
        if (channel == null) return@produceState
        value = cached(channel)
        delay(250) // não pedir EPG de cada canal por onde o foco passa a correr
        value = load(channel)
    }
    return state.value
}

private val timeFormat = SimpleDateFormat("HH:mm", Locale.ROOT)

fun formatTime(ms: Long): String = timeFormat.format(Date(ms))

/** "Agora" com barra de progresso e "A seguir". */
@Composable
fun NowNext(epg: List<EpgEntry>, now: Long, modifier: Modifier = Modifier, compact: Boolean = false) {
    val current = epg.at(now)
    val next = epg.after(current, now)
    Column(modifier) {
        if (current == null && next == null) {
            Text(LocalStrings.current.noGuide, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        // Compacto (HUD): uma linha por programa.
        if (compact) {
            if (current != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(LocalStrings.current.now, color = LocalAccent.current.start, style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(10.dp))
                    Text(current.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    Text("${formatTime(current.startMs)} – ${formatTime(current.endMs)}", color = ItvColors.TextDim, style = MaterialTheme.typography.labelSmall.tabular)
                }
                Spacer(Modifier.height(6.dp))
                ProgressBar(current.progress(now), Modifier.fillMaxWidth())
            }
            if (next != null) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(LocalStrings.current.next(formatTime(next.startMs)), color = ItvColors.TextDim, style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(10.dp))
                    Text(next.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            return@Column
        }
        if (current != null) {
            Text(LocalStrings.current.now, color = LocalAccent.current.start, style = MaterialTheme.typography.labelSmall)
            Text(
                current.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime(current.startMs), color = ItvColors.TextDim, style = MaterialTheme.typography.labelSmall.tabular)
                ProgressBar(current.progress(now), Modifier.weight(1f).padding(horizontal = 8.dp))
                Text(formatTime(current.endMs), color = ItvColors.TextDim, style = MaterialTheme.typography.labelSmall.tabular)
            }
        }
        if (next != null) {
            Spacer(Modifier.height(12.dp))
            Text(LocalStrings.current.next(formatTime(next.startMs)), color = ItvColors.TextDim, style = MaterialTheme.typography.labelSmall)
            Text(next.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ProgressBar(progress: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(4.dp)
            .clip(ItvShapes.Capsule)
            .background(ItvColors.Ink.copy(alpha = 0.18f)),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress)
                .background(LocalAccent.current.brush),
        )
    }
}

