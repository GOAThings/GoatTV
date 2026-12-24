package cc.slokker.itv.ui.glass

import androidx.compose.ui.unit.IntOffset
import cc.slokker.itv.ui.i18n.capitals
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import android.os.SystemClock
import androidx.compose.runtime.produceState
import cc.slokker.itv.ui.theme.LocalOutlineBrush
import cc.slokker.itv.ui.theme.LocalShapes
import cc.slokker.itv.ui.theme.radius
import cc.slokker.itv.ui.theme.LocalPanelStyle
import cc.slokker.itv.data.Prefs
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.os.Build
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.lerp
import cc.slokker.itv.ui.theme.LocalRail
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceBorder
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.theme.TvSafePadding
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * O que está por trás do vidro: uma cópia do vídeo, para o vidro a sério o dobrar na borda, e onde o vídeo está no ecrã.
 */
@Stable
class GlassBackdrop {
    var image by mutableStateOf<ImageBitmap?>(null)

    /** A cor média do vídeo, para o contorno do vidro apanhar a cena. */
    var average by mutableStateOf(Color.White)
    var videoBounds by mutableStateOf(Rect.Zero)

    /** Parado de propósito (o Centre stage tapa o vídeo, que nem anda): poupa as cópias, que no Android 11 prendem ~30 ms. */
    @Volatile var hold = false

    /** Opacidade do véu escuro sobre o vídeo (definição "Opacidade do vidro"). */
    var opacity by mutableFloatStateOf(DEFAULT_GLASS_OPACITY)

    /** O vidro a sério, com a lente na borda (definição "glass_blur"); sem ele, só o véu translúcido sobre o vídeo, sem cópias. */
    var blur by mutableStateOf(false)
}

const val DEFAULT_GLASS_OPACITY = 0.6f

/** O véu mínimo dos avisos: abaixo disto o texto pequeno lia-se mal; acima, acompanham a opacidade dos painéis. */
const val NOTICE_MIN_OPACITY = 0.75f

/**
 * A sombra por fora dos painéis grandes: uma só sombra desfocada, feita uma vez numa imagem (anéis por camadas viam-se aos degraus na TV).
 */
private val SHADOW_BLUR = 14.dp
private const val SHADOW_ALPHA = 0.45f
private val SHADOW_MIN = 120.dp

/**
 * A sombra de um painel, já desfocada: [image] tem só os quatro cantos (até [edge] de cada lado) e um bocado do meio, que se estica para um painel
 * de qualquer tamanho. Com o tamanho todo, cada painel que abria pintava-a outra vez, e na SHIELD eram uns quantos ecrãs perdidos. O sítio do
 * próprio painel fica vazio: o vidro é translúcido, e uma sombra por baixo dele escurecia o painel todo.
 */
private class PanelShadow(val image: ImageBitmap, private val pad: Int, private val edge: Int) {
    fun DrawScope.paint() {
        val w = size.width.roundToInt() + 2 * pad
        val h = size.height.roundToInt() + 2 * pad
        val xs = intArrayOf(0, edge, w - edge, w)
        val ys = intArrayOf(0, edge, h - edge, h)
        val from = intArrayOf(0, edge, edge + MIDDLE, 2 * edge + MIDDLE)
        for (i in 0..2) for (j in 0..2) {
            if (i == 1 && j == 1) continue
            drawImage(
                image, IntOffset(from[i], from[j]), IntSize(from[i + 1] - from[i], from[j + 1] - from[j]),
                IntOffset(xs[i] - pad, ys[j] - pad), IntSize(xs[i + 1] - xs[i], ys[j + 1] - ys[j]),
            )
        }
    }

    companion object {
        private const val MIDDLE = 2
        private val made = object : LinkedHashMap<List<Float>, PanelShadow>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<Float>, PanelShadow>) = size > 8
        }

        /** Para um painel com [outline] e [size]; null se é pequeno de mais para ter sombra, ou de uma forma sem cantos conhecidos. */
        fun of(outline: Outline, size: Size, blur: Float, drop: Float, least: Float): PanelShadow? {
            if (minOf(size.width, size.height) < least) return null
            val rect = (outline as? Outline.Rounded)?.roundRect
            val radii = if (rect == null) if (outline is Outline.Rectangle) FloatArray(4) else return null else floatArrayOf(
                rect.topLeftCornerRadius.x, rect.topRightCornerRadius.x, rect.bottomRightCornerRadius.x, rect.bottomLeftCornerRadius.x,
            )
            val pad = kotlin.math.ceil(blur * 2).toInt()
            val inner = kotlin.math.ceil(radii.max()).toInt() + pad
            // Os cantos de um lado não podem chegar aos do outro.
            if (minOf(size.width, size.height) < 2 * inner + MIDDLE) return null
            return made.getOrPut(radii.toList() + blur + drop) { make(radii, 2 * inner + MIDDLE, pad, blur, drop, edge = pad + inner) }
        }

        private fun make(radii: FloatArray, side: Int, pad: Int, blur: Float, drop: Float, edge: Int): PanelShadow {
            val bitmap = Bitmap.createBitmap(side + 2 * pad, side + 2 * pad, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            val outline = android.graphics.Path().apply {
                addRoundRect(0f, 0f, side.toFloat(), side.toFloat(), FloatArray(8) { radii[it / 2] }, android.graphics.Path.Direction.CW)
            }
            canvas.save()
            canvas.translate(pad.toFloat(), pad + drop)
            canvas.drawPath(outline, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb((SHADOW_ALPHA * 255).toInt(), 0, 0, 0)
                maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
            })
            canvas.restore()
            canvas.translate(pad.toFloat(), pad.toFloat())
            canvas.drawPath(outline, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            })
            return PanelShadow(bitmap.asImageBitmap(), pad, edge)
        }
    }
}

val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

private val GlassTint = Color(0xFF0A0D16)

/** O fundo da linha com foco no estilo Sombra (sem placa branca nem contorno). */
val ShadowFocusFill = Color.White.copy(alpha = 0.22f)

/** As caixas no estilo Sombra: um cartão escuro, sem vidro. */
private val ShadowCard = Color(0xEB121317)

/**
 * O Modo TV Pro: um preto translúcido sobre o vídeo (mais escuro em baixo), e cada linha num cartão cinzento por cima
 * dele ([SolidRow]).
 */
private val SolidFrameTop = Color(0xE61C2026)
private val SolidFrameBottom = Color(0xF0121519)
private val SolidRow = Color(0x14FFFFFF)

/**
 * Vidro líquido: transparente, com a borda a dobrar o vídeo, véu escuro, reflexo de luz no topo e contorno fino.
 * Sem fundo disponível (antes do primeiro frame, ou fora do player) fica um vidro fumado.
 * No estilo Sombra (sem [tint]) é um cartão escuro sólido com um contorno muito leve.
 */
fun Modifier.glass(
    shape: Shape,
    tint: Color? = null,
    fallbackTint: Color = Color(0xCC111522),
    notice: Boolean = false,
): Modifier = composed {
    val backdrop = LocalGlassBackdrop.current
    if (tint == null && LocalPanelStyle.current == Prefs.PanelStyles.SOLID) {
        return@composed drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val frame = Brush.verticalGradient(listOf(SolidFrameTop, SolidFrameBottom))
            val stroke = Stroke(width = 1.dp.toPx())
            onDrawBehind {
                drawOutline(outline, frame)
                drawOutline(outline, Color.White.copy(alpha = 0.12f), style = stroke)
            }
        }
    }
    if (tint == null && LocalPanelStyle.current != Prefs.PanelStyles.GLASS) {
        return@composed drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val stroke = Stroke(width = 1.dp.toPx())
            onDrawBehind {
                drawOutline(outline, ShadowCard)
                drawOutline(outline, Color.White.copy(alpha = 0.07f), style = stroke)
            }
        }
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    this
        .onGloballyPositioned { origin = it.positionInWindow() }
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val path = Path().apply { addOutline(outline) }
            val highlight = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.2f),
                0.25f to Color.White.copy(alpha = 0.05f),
                1f to Color.Transparent,
            )
            // Um fio fino e discreto: com mais traço e mais branco o contorno parecia uma moldura na TV.
            val stroke = Stroke(width = 1.dp.toPx())
            // Sombra só nos painéis grandes (nos botões redondos ficava pesada).
            val shadow = PanelShadow.of(outline, size, SHADOW_BLUR.toPx(), drop = 3.dp.toPx(), least = SHADOW_MIN.toPx())
            // O contorno apanha a cor da cena; só se refaz quando ela muda a sério.
            var rimColor = Color.Unspecified
            var rim: Brush = Brush.verticalGradient(listOf(Color.White, Color.White))
            // O vidro numa camada própria, fora do ecrã: só se volta a desenhar quando o que está por trás muda (uma
            // cópia nova do vídeo, a opacidade, a posição). Enquanto só a lista se mexe, a GPU cola uma textura em vez
            // de refazer o recorte, a imagem esticada com o filtro de cor, o véu e os reflexos a cada frame: com a
            // SHIELD quente (a GPU abranda) era isso que a deixava abaixo dos 60 fps.
            val layer = obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen }
            var recorded: List<Any?>? = null
            // A lente só existe onde há vidro a sério (Android 13+) e numa forma com cantos conhecidos.
            val lens = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && outline !is Outline.Generic) GlassLens(LENS_BEZEL.toPx(), LENS_FROST.toPx()) else null
            onDrawBehind {
                shadow?.run { paint() }
                val image = backdrop?.image?.takeIf { backdrop.blur }
                val video = backdrop?.videoBounds ?: Rect.Zero
                val scene = if (image != null && !video.isEmpty) backdrop.average else Color.White
                if (scene != rimColor) {
                    rimColor = scene
                    val tinted = lerp(Color.White, scene, 0.45f)
                    rim = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.24f), tinted.copy(alpha = 0.04f), tinted.copy(alpha = 0.12f)),
                    )
                }
                // Tudo o que o desenho do vidro usa; as duas imagens do fundo alternam a cada cópia, por isso uma
                // cópia nova muda sempre a chave.
                val key = listOf(image, video, origin, scene, backdrop?.opacity, backdrop?.blur, notice, size)
                if (key != recorded) {
                    recorded = key
                    val brush = rim
                    layer.record(IntSize(size.width.roundToInt(), size.height.roundToInt())) {
                        drawGlass(path, outline, image, video, origin, highlight, brush, stroke, tint, fallbackTint, backdrop, notice, lens)
                    }
                }
                drawLayer(layer)
            }
        }
        // O conteúdo vai para uma camada própria: quando a cópia do vídeo muda (várias vezes por segundo)
        // só o vidro é redesenhado, não as linhas, o texto e os logos que estão por cima.
        .graphicsLayer()
}

/** A cor do fundo de um painel de [glass] (com `notice`) em baixo, para o bico de um balão continuar o dele. Lê-se ao desenhar. */
@Composable
fun glassPoint(): () -> Color {
    val style = LocalPanelStyle.current
    val backdrop = LocalGlassBackdrop.current
    return {
        when {
            style == Prefs.PanelStyles.SOLID -> SolidFrameBottom
            style != Prefs.PanelStyles.GLASS -> ShadowCard
            else -> GlassTint.copy(alpha = maxOf(backdrop?.opacity ?: DEFAULT_GLASS_OPACITY, NOTICE_MIN_OPACITY))
        }
    }
}

/** A largura da borda do painel onde o vidro dobra a imagem. */
private val LENS_BEZEL = 20.dp

/** Quanto o vidro a sério desfoca o vídeo no meio do painel: pouco, percebe-se o que está por trás e ainda parece vidro. */
private val LENS_FROST = 4.dp

/** O vidro em si (dentro da camada de [glass]): a lente na borda, o véu, o reflexo do topo e o contorno. */
private fun DrawScope.drawGlass(
    path: Path,
    outline: Outline,
    image: ImageBitmap?,
    video: Rect,
    origin: Offset,
    highlight: Brush,
    rim: Brush,
    stroke: Stroke,
    tint: Color?,
    fallbackTint: Color,
    backdrop: GlassBackdrop?,
    notice: Boolean,
    lens: GlassLens?,
) {
    // Os avisos (atualização, rede, erros, lembretes) nunca descem dos 75%, para o texto pequeno se ler mesmo
    // com folhagem ou céu claro por trás; com os painéis acima disso, acompanham-nos.
    val opacity = (backdrop?.opacity ?: DEFAULT_GLASS_OPACITY).let { if (notice) maxOf(it, NOTICE_MIN_OPACITY) else it }

                clipPath(path) {
                    // O vidro limpo é só o véu da opacidade escolhida, com o vídeo nítido por trás (estilo TiviMate); o vidro
                    // a sério desfoca-o um pouco e dobra-o na borda.
                    val clear = !video.isEmpty
                    val veil = if (clear) tint ?: GlassTint.copy(alpha = opacity) else fallbackTint
                    if (clear && lens != null && image != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) lens.draw(
                        drawContext.canvas.nativeCanvas, image.asAndroidBitmap(), size.width, size.height,
                        (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f,
                        video.left - origin.x, video.top - origin.y, video.width, video.height, veil.toArgb(),
                    ) else drawRect(veil)
                    drawRect(highlight)
                }
                drawOutline(outline, rim, style = stroke)
}

/** A cor média de [pixels]. */
fun averageColor(pixels: IntArray): Color {
    var r = 0L
    var g = 0L
    var b = 0L
    for (p in pixels) {
        r += (p shr 16) and 0xFF
        g += (p shr 8) and 0xFF
        b += p and 0xFF
    }
    val n = pixels.size * 255f
    return Color(r / n, g / n, b / n)
}

/** O vaivém das manchas da aurora (ida ou volta) e o passo entre posições. */
private const val AURORA_MS = 18_000L
private const val AURORA_STEP_MS = 100L

/** Fundo dos ecrãs sem vídeo: manchas de cor desfocadas a mexer devagar. O conteúdo fica dentro das margens de TV. */
@Composable
fun AuroraBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    // As manchas andam ~10 px por segundo: com um relógio de animação o ecrã inteiro redesenhava-se 60 vezes por
    // segundo para isso, enquanto se mexia nas Definições. Um passo a cada 100 ms (~1 px, em manchas desfocadas) vê-se
    // igual e deixa os frames livres para o que mexe de verdade (o destaque, as páginas).
    val t by produceState(0f) {
        val start = SystemClock.uptimeMillis()
        while (true) {
            val phase = ((SystemClock.uptimeMillis() - start) % (2 * AURORA_MS)) / AURORA_MS.toFloat()
            value = if (phase <= 1f) phase else 2f - phase
            delay(AURORA_STEP_MS)
        }
    }
    Box(modifier.fillMaxSize().background(ItvColors.Background)) {
        // Numa camada sua: cada passo só redesenha as manchas, não o que está por cima.
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            fun blob(color: Color, x: Float, y: Float, r: Float) = drawCircle(
                brush = Brush.radialGradient(listOf(color, Color.Transparent), center = Offset(x * size.width, y * size.height), radius = r * size.width),
                radius = r * size.width,
                center = Offset(x * size.width, y * size.height),
            )
            blob(ItvColors.Sky.copy(alpha = 0.30f), 0.15f + 0.1f * t, 0.2f, 0.55f)
            blob(ItvColors.Indigo.copy(alpha = 0.32f), 0.85f - 0.1f * t, 0.85f, 0.6f)
            blob(Color(0xFFC084FC).copy(alpha = 0.16f), 0.6f, 0.1f + 0.2f * t, 0.4f)
        }
        Box(Modifier.fillMaxSize().padding(TvSafePadding), content = content)
    }
}

/**
 * Com foco, cresce para [target] (1 = tamanho normal), mas só no desenho. Com a escala do Surface da tv-material (a da
 * camada), o deslize que traz o elemento à vista numa lista media-o já crescido, e a meio do crescer pedia um bocado
 * diferente em cada tecla: as listas saltavam uns píxeis (visto no GoatLauncher). Numa camada sua: crescer só
 * redesenha o elemento.
 */
@Composable
fun Modifier.drawnScale(target: Float, durationMs: Int = 150): Modifier {
    val s by animateFloatAsState(target, tween(durationMs), label = "drawnScale")
    return graphicsLayer().drawWithContent { scale(s, s) { this@drawWithContent.drawContent() } }
}

/** Botão em cápsula de vidro; com foco fica claro, como no tvOS. */
@Composable
fun GlassButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = LocalShapes.current.Control
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier.drawnScale(if (focused) 1.06f else 1f).onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            // Pelo foco medido aqui: o Surface perde-o quando o botão já nasce com ele (o único do ecrã), e ficava cinzento.
            containerColor = if (focused) Color.White else Color.White.copy(alpha = 0.14f),
            contentColor = if (focused) Color.Black else ItvColors.Text,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
            pressedContainerColor = Color.White.copy(alpha = 0.8f),
            pressedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Text(text, Modifier.padding(horizontal = 28.dp, vertical = 12.dp), style = MaterialTheme.typography.titleSmall)
    }
}

/** Com o foco, o texto de uma linha da lista de canais fica escuro: sem a barra de luz nem o destaque a deslizar, ela é uma placa branca. */
@Composable
fun darkFocus(slidingFocus: Boolean): Boolean = !slidingFocus && LocalRail.current == null

/**
 * O fundo e o seletor da [GlassRow], para as linhas com outro conteúdo (o guia de um canal): o cartão do Modo TV Pro e, sem o
 * destaque da lista a deslizar ([slidingFocus]), a barra de luz ou a placa branca. Só a desenhar: mudar de linha não compõe nenhuma.
 */
@Composable
fun Modifier.rowPlate(slidingFocus: Boolean, focused: () -> Boolean): Modifier {
    val solid = LocalPanelStyle.current == Prefs.PanelStyles.SOLID
    val rail = LocalRail.current
    val fade = remember { Animatable(0f) }
    LaunchedEffect(slidingFocus) {
        if (!slidingFocus) snapshotFlow(focused).collectLatest { fade.animateTo(if (it) 1f else 0f, tween(FOCUS_FADE_MS)) }
    }
    val shape = LocalShapes.current.Row
    return clip(shape).drawBehind {
        if (solid) drawRect(SolidRow)
        val a = fade.value.takeIf { it > 0f } ?: return@drawBehind
        if (rail == null) drawRect(Color.White, alpha = a)
        else drawRail(shape.createOutline(size, layoutDirection, this), rail, size.width, size.height, a)
    }
}

/** A [GlassRow] onde se está tem o foco (para o texto à direita também andar, ver [rowText]). */
val LocalRowFocused = compositionLocalOf { false }

/**
 * Texto numa só linha: cortado com "…", e a andar para o lado quando a linha tem o foco
 * (nomes compridos de canais, grupos e definições lêem-se inteiros sem ocupar mais espaço).
 */
@Composable
fun Modifier.rowText(): Modifier =
    // Numa camada própria: o texto a andar só redesenha a si mesmo, não o painel de vidro inteiro.
    if (LocalRowFocused.current) graphicsLayer().basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = MARQUEE_DELAY_MS) else this

private const val MARQUEE_DELAY_MS = 900

private val PROGRESS_HEIGHT = 2.dp

/** O contorno da linha com foco em [GlassRow] com outlineFocus (o traço é cortado a meio pela forma da linha). */
private val OUTLINE_WIDTH = 2.dp

/**
 * O destaque de uma lista com [GlassRow] `slidingFocus`, desenhado uma vez pela lista em [top], com a altura [height]
 * da linha com foco e a forma dela ([shape]). Como só ele se mexe, desliza de linha em linha em vez de acender e apagar em cada uma.
 * With a [rail] colour it is the light rail; without, the old outline and veil (the veil under the rows, the outline
 * over them, so the selected row's background doesn't cover it).
 */
fun ContentDrawScope.drawSlidingFocus(top: Float, height: Float, shape: Shape, brush: Brush, rail: Color?, alpha: Float = 1f) {
    if (height <= 0f || alpha <= 0f) { drawContent(); return }
    val outline = shape.createOutline(Size(size.width, height), layoutDirection, this)
    if (rail != null) {
        translate(top = top) { drawRail(outline, rail, size.width, height, alpha) }
        drawContent()
        return
    }
    translate(top = top) { drawOutline(outline, Color.White.copy(alpha = OUTLINE_VEIL * alpha)) }
    drawContent()
    translate(top = top) { drawOutline(outline, brush, alpha = alpha, style = Stroke(OUTLINE_WIDTH.toPx() * 2)) }
}

/**
 * Light rail: no box, a soft band of [color] fading away from a short glowing bar at the edge where the row begins (the left one,
 * in Arabic the right one), in a row of [width] x [height] whose shape is [outline]. Two flat shapes and a gradient behind the
 * text: the cheapest selector to move every frame (60 fps on the SHIELD).
 */
fun DrawScope.drawRail(outline: Outline, color: Color, width: Float, height: Float, alpha: Float = 1f) {
    if (layoutDirection == LayoutDirection.Rtl) scale(-1f, 1f, Offset(width / 2, 0f)) { rail(outline, color, width, height, alpha) }
    else rail(outline, color, width, height, alpha)
}

private fun DrawScope.rail(outline: Outline, color: Color, width: Float, height: Float, alpha: Float) {
    val band = Brush.horizontalGradient(
        0f to color.copy(alpha = 0.42f),
        0.45f to color.copy(alpha = 0.14f),
        0.85f to Color.Transparent,
        endX = width,
    )
    val barWidth = 3.dp.toPx()
    val barHeight = height * 0.56f
    val glow = 3.dp.toPx()
    drawOutline(outline, band, alpha = alpha)
    drawRoundRect(
        color.copy(alpha = 0.35f * alpha),
        topLeft = Offset(0f, (height - barHeight) / 2 - glow),
        size = Size(barWidth + glow * 2, barHeight + glow * 2),
        cornerRadius = CornerRadius(barWidth + glow),
    )
    drawRoundRect(
        lerp(color, Color.White, 0.25f).copy(alpha = alpha),
        topLeft = Offset(0f, (height - barHeight) / 2),
        size = Size(barWidth * 2, barHeight),
        cornerRadius = CornerRadius(barWidth),
    )
}
private const val OUTLINE_VEIL = 0.12f

/** Transição do destaque de foco nas linhas. */
private const val FOCUS_FADE_MS = 150

/** Como se marca a linha [GlassRow] `selected` (ex.: o grupo do canal a dar). */
enum class RowMark {
    /** Um fundo branco suave. */
    Plate,
    /** Um traço branco curto à esquerda, no sítio da barra do seletor; some quando o seletor chega. */
    Tick,
}

/**
 * Linha de lista (canais, grupos, definições). Com foco: plataforma clara.
 * [selected] marca o item atual (ex.: o canal a ver) com um fundo subtil.
 * O título fica sempre numa linha (anda para o lado com o foco); o [subtitle] tem até [subtitleLines]
 * linhas, e com 1 também anda.
 * [outlineFocus]: com foco, só um contorno branco (e um véu leve) em vez da placa branca; o texto fica claro,
 * e o [selected] deixa de ter fundo.
 * Na lista de canais, assim os logótipos brancos continuam a ver-se sem placa por trás.
 */
@Composable
fun GlassRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    leading: (@Composable RowScope.() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    subtitle: String? = null,
    subtitleLines: Int = 2,
    enabled: Boolean = true,
    outlineFocus: Boolean = false,
    /** A lista desenha um só destaque que desliza entre as linhas ([drawSlidingFocus]): a linha não desenha o seu. */
    slidingFocus: Boolean = false,
    /** Barra fina por baixo do texto (ex.: quanto já passou do programa), de 0 a 1. */
    progress: Float? = null,
    /** Guarda o lugar da barra mesmo sem [progress] (linhas com a mesma altura numa lista). */
    reserveProgress: Boolean = false,
    /** Com foco, a linha cresce um pouco (como sempre foi); sem isto fica do mesmo tamanho e só muda de cor. */
    growOnFocus: Boolean = true,
    /** Com foco, um fundo desta cor em vez da placa branca, e o texto fica claro (estilo Sombra). */
    focusFill: Color? = null,
    /** Como se marca a linha [selected]. */
    mark: RowMark = RowMark.Plate,
    title: String,
) {
    var focused by remember { mutableStateOf(false) }
    // Como o menu do GoatLauncher: a linha com foco fica branca com texto escuro; a selecionada
    // (ex.: o canal a ver) fica com um fundo claro translúcido.
    // O tv-material só anima o tamanho: a placa branca aparece aqui com uma transição curta, para o
    // destaque não saltar de linha em linha enquanto a lista desliza. Pinta-se só no desenho (sem
    // recompor a linha a cada frame) e o texto troca de cor uma vez, a meio.
    val fade = animateFloatAsState(if (focused && enabled) 1f else 0f, tween(FOCUS_FADE_MS), label = "row")
    // No estilo Sombra suave, a placa branca passa a ser o fundo claro (as linhas avulsas, como nas listas).
    val fill = focusFill ?: ShadowFocusFill.takeIf { LocalPanelStyle.current == Prefs.PanelStyles.SHADOW }
    // The light rail (Settings → Appearance → Selector) replaces both the outline and the white plate of every row.
    val rail = LocalRail.current.takeIf { focusFill == null }
    val dark by remember(outlineFocus, slidingFocus, fill, rail) { derivedStateOf { rail == null && !outlineFocus && !slidingFocus && fill == null && fade.value > 0.5f } }
    // Com o contorno no foco, o item atual não leva fundo (parecia um segundo foco, apagado); marca-o quem chama
    // (ex.: o ponto azul e o "A ver agora" na lista de canais).
    // Com o destaque a deslizar, a linha com foco larga o seu fundo (a placa da lista fica por cima dele).
    // No Modo TV Pro cada linha é um cartão cinzento.
    val card = if (LocalPanelStyle.current == Prefs.PanelStyles.SOLID) SolidRow else Color.Transparent
    val rest = if (selected && mark == RowMark.Plate && !outlineFocus && !(slidingFocus && focused)) Color.White.copy(alpha = 0.16f) else card
    val content = if (dark) Color.Black else ItvColors.Text
    val shape = LocalShapes.current.Row
    val outlineBrush = LocalOutlineBrush.current
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        enabled = enabled,
        modifier = modifier.drawnScale(if (focused && growOnFocus && !slidingFocus && rail == null) 1.02f else 1f).fillMaxWidth().onFocusChanged { focused = it.hasFocus },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = rest,
            contentColor = content,
            disabledContainerColor = if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent,
            disabledContentColor = ItvColors.Text.copy(alpha = 0.35f),
            focusedContainerColor = rest,
            focusedContentColor = content,
            pressedContainerColor = Color.White.copy(alpha = 0.8f),
            pressedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        CompositionLocalProvider(LocalRowFocused provides focused) {
        Row(
            Modifier
                .drawBehind {
                    if (selected && mark == RowMark.Tick) {
                        val t = 1f - fade.value
                        if (t > 0f) {
                            val h = 20.dp.toPx()
                            // Numa linha redonda, só onde a curva já não o corta.
                            val r = shape.radius(size, this)
                            val into = (h - size.height) / 2 + r
                            val x = if (into > 0) floor(r - sqrt(r * r - into * into)) else 0f
                            val w = 3.dp.toPx()
                            drawRoundRect(
                                Color.White.copy(alpha = 0.55f * t),
                                Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - x - w else x, (size.height - h) / 2),
                                Size(w, h),
                                CornerRadius(1.5f.dp.toPx()),
                            )
                        }
                    }
                    if (slidingFocus) return@drawBehind
                    val a = fade.value.takeIf { it > 0f } ?: return@drawBehind
                    if (rail != null) {
                        drawRail(shape.createOutline(size, layoutDirection, this), rail, size.width, size.height, a)
                    } else if (outlineFocus) {
                        val outline = shape.createOutline(size, layoutDirection, this)
                        drawOutline(outline, Color.White.copy(alpha = OUTLINE_VEIL * a))
                        drawOutline(outline, outlineBrush, alpha = a, style = Stroke(OUTLINE_WIDTH.toPx() * 2))
                    } else {
                        drawRect(fill ?: Color.White, alpha = a)
                    }
                }
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke(this)
            Column(Modifier.weight(1f)) {
                Text(title, Modifier.rowText(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        if (subtitleLines == 1) Modifier.rowText() else Modifier,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalContentColor.current.copy(alpha = 0.82f),
                        maxLines = subtitleLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (progress != null || reserveProgress) {
                    val ink = LocalContentColor.current
                    Spacer(
                        Modifier
                            .padding(top = 4.dp)
                            .fillMaxWidth()
                            .height(PROGRESS_HEIGHT)
                            .drawBehind {
                                val p = progress ?: return@drawBehind
                                val r = CornerRadius(size.height / 2)
                                drawRoundRect(ink.copy(alpha = 0.18f), cornerRadius = r)
                                drawRoundRect(ink.copy(alpha = 0.85f), size = size.copy(width = size.width * p), cornerRadius = r)
                            },
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(10.dp))
                trailing()
            }
        }
        }
    }
}

/** Botão redondo com um ícone (ex.: definições no cabeçalho dos grupos). */
@Composable
fun GlassIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    // Redondo, translúcido; com foco fica branco com o ícone escuro (como o menu em cápsula).
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.drawnScale(if (focused) 1.1f else 1f).size(40.dp).onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.14f),
            contentColor = ItvColors.Text,
            disabledContainerColor = Color.White.copy(alpha = 0.05f),
            disabledContentColor = ItvColors.Text.copy(alpha = 0.35f),
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
            pressedContainerColor = Color.White.copy(alpha = 0.8f),
            pressedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(20.dp))
        }
    }
}

/** Barra de botões: um fundo claro translúcido, sem contorno, com os botões lá dentro. */
fun Modifier.capsuleBar(shape: Shape): Modifier = background(Color.White.copy(alpha = 0.14f), shape).padding(5.dp)

/**
 * Botão com ícone e texto. Sem foco é só texto; com foco fica uma placa branca com texto escuro.
 */
@Composable
fun GlassChipButton(icon: ImageVector, text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier.drawnScale(if (focused) 1.05f else 1f).onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(LocalShapes.current.Control),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White.copy(alpha = 0.85f),
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
            pressedContainerColor = Color.White.copy(alpha = 0.8f),
            pressedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 18.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}


/** Título de secção pequeno, em maiúsculas. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.capitals(),
        modifier = modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        color = ItvColors.TextFaint,
    )
}
