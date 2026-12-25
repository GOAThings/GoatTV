package cc.slokker.itv.ui.glass

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/*
 * Um vidro por cima da página: o que está por trás vê-se desfocado, e dobrado na beira como numa lente. A página guarda o desenho dela ([Backdrop]), e cada
 * vidro ([GlassPane]) volta a desenhar o bocado que tem por trás. Onde não há shaders ([GlassBend] null) é a mesma forma, quase opaca.
 */

/** O que está desenhado por trás dos vidros. */
@Stable
internal class Backdrop(val layer: GraphicsLayer) {
    private var drawn by mutableIntStateOf(0)
    private var times = 0

    /** Voltou a desenhar-se. (Só se escreve: lido aqui, quem o desenha voltava a desenhar-se para sempre.) */
    fun drew() {
        drawn = ++times
    }

    /** Quem o desenha volta a fazê-lo quando a página mudar. */
    fun seen(): GraphicsLayer = layer.also { drawn }
}

/** Desenha-se como sempre, e guarda-se em [into] para os vidros por cima. */
internal fun Modifier.behindGlass(into: Backdrop?): Modifier = if (into == null) this else drawWithContent {
    into.layer.record { this@drawWithContent.drawContent() }
    drawLayer(into.layer)
    into.drew()
}

/**
 * Como é um vidro, em píxeis: a beira que dobra, quanto, e quanto as cores se separam nela ([split]); o desfoque, quanto aumenta, a linha de luz ([line]) e a
 * força dela, o véu por cima (de cima para baixo), quanto as cores ficam mais vivas, e quanto o que é claro escurece ([dim]).
 */
internal data class GlassLook(
    val edge: Float, val bend: Float, val split: Float, val blur: Float, val line: Float, val top: Color, val bottom: Color, val zoom: Float = 1f, val vivid: Float = 1f, val dim: Float = 0f, val shine: Float = 1f,
)

/** O que dobra e desfoca o que está numa camada de [width] por [height], com cantos de [round]. */
internal interface GlassBend {
    fun effect(width: Float, height: Float, round: Float, look: GlassLook): RenderEffect
}

/** Um vidro: a camada dele, com o que está por trás. */
internal class GlassPane(private val layer: GraphicsLayer, private val bend: GlassBend) {
    private var last: Any? = null

    /**
     * O vidro em [at] com cantos de [round], por cima de [under] (de trás para a frente), numa página que é [paper] onde nada está desenhado. [on]: o sítio
     * dele na página, se quem o desenha não começa no canto dela.
     */
    fun DrawScope.draw(at: Rect, round: Float, look: GlassLook, paper: Color, vararg under: Backdrop, on: Offset = at.topLeft) {
        val corner = IntOffset(at.left.roundToInt(), at.top.roundToInt())
        val size = IntSize(at.width.roundToInt(), at.height.roundToInt())
        if (size.width < 2 || size.height < 2) return
        layer.record(size = size) {
            drawRect(paper)
            translate(-on.x, -on.y) { under.forEach { drawLayer(it.seen()) } }
        }
        val radius = round.coerceAtMost(minOf(size.width, size.height) / 2f)
        val now = Triple(size, radius, look)
        if (now != last) {
            last = now
            layer.renderEffect = bend.effect(size.width.toFloat(), size.height.toFloat(), radius, look)
            layer.setRoundRectOutline(Offset.Zero, Size(size.width.toFloat(), size.height.toFloat()), radius)
            layer.clip = true
        }
        layer.topLeft = corner
        drawLayer(layer)
    }
}

/** A luz na beira, onde não há shaders: forte num canto e no contrário, fraca no resto. */
internal fun DrawScope.glassRim(at: Rect, round: Float, strength: Float = 1f) {
    val line = 1.2.dp.toPx()
    if (at.width <= 2 * line || at.height <= 2 * line || strength <= 0f) return
    drawRoundRect(
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.6f), 0.28f to Color.White.copy(alpha = 0.12f), 0.62f to Color.White.copy(alpha = 0.07f), 1f to Color.White.copy(alpha = 0.4f),
            start = at.topLeft, end = at.bottomRight,
        ),
        Offset(at.left + line / 2, at.top + line / 2), Size(at.width - line, at.height - line), CornerRadius((round - line / 2).coerceAtLeast(0f)), alpha = strength, style = Stroke(line),
    )
}

/**
 * O AGSL do vidro por cima de uma página já desfocada; o Skia do Windows também o lê. Como o da Apple: claro no meio, dobrado e com as cores a separarem-se na
 * beira, e uma linha de luz que corre a curva, forte num canto e no contrário. O que é claro por trás escurece, para as letras brancas se lerem sempre.
 */
internal const val PAGE_GLASS_SHADER = """
        uniform shader page;
        uniform float2 size;
        uniform float radius;
        uniform float edge;
        uniform float bend;
        uniform float split;
        uniform float zoom;
        uniform float vivid;
        uniform float dim;
        uniform float line;
        uniform float shine;
        uniform float4 top;
        uniform float4 bottom;

        float3 seen(float2 at) {
            return float3(page.eval(clamp(at, float2(0.5), size - 0.5)).rgb);
        }

        half4 main(float2 p) {
            float2 middle = size * 0.5;
            float2 c = p - middle;
            float2 q = abs(c) - middle + radius;
            float2 corner = max(q, 0.0);
            float far = length(corner);
            float2 n = far > 0.001 ? corner / far : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
            n *= float2(c.x < 0.0 ? -1.0 : 1.0, c.y < 0.0 ? -1.0 : 1.0);
            float inside = radius - far - min(max(q.x, q.y), 0.0);
            // Como a beira de uma lente grossa: não dobra nada no meio, e muito mesmo no fim.
            float e = clamp(1.0 - inside / max(edge, 0.001), 0.0, 1.0);
            float k = 1.0 - sqrt(max(1.0 - e * e, 0.0));
            float2 at = middle + c / zoom - n * k * bend;
            float2 apart = n * k * split;
            float3 s = float3(seen(at + apart).r, seen(at).g, seen(at - apart).b);
            float light = dot(s, float3(0.2126, 0.7152, 0.0722));
            s = clamp(mix(float3(light), s, vivid), 0.0, 1.0) / (1.0 + dim * light);
            float4 veil = mix(top, bottom, clamp(p.y / size.y, 0.0, 1.0));
            s = mix(s, veil.rgb, veil.a);
            // A luz vem de cima, à esquerda: a linha na beira, e um brilho largo e fraco por dentro dela.
            float facing = dot(n, float2(-0.55, -0.835));
            float along = p.x / size.x;
            float up = max(facing, 0.0) * mix(1.0, 0.45, along);
            float down = max(-facing, 0.0) * mix(0.35, 0.8, along);
            float rim = 1.0 - smoothstep(0.35 * line, 1.35 * line, abs(inside - 0.6 * line));
            float glow = e * e * e;
            s += (rim * (0.10 + 0.62 * up * up + 0.42 * down * down) + glow * (0.02 + 0.13 * up + 0.08 * down)) * shine;
            return half4(half3(clamp(s, 0.0, 1.0)), 1.0);
        }
"""
