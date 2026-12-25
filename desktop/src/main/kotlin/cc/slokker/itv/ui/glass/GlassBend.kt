package cc.slokker.itv.ui.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

/** O que dobra a página por trás de um vidro (numa janela estreita, com o desenho dos telemóveis): qualquer computador o faz. */
@Composable
internal fun rememberGlassBend(): GlassBend? = remember { SkiaBend() }

private class SkiaBend : GlassBend {
    private val shader = RuntimeShaderBuilder(RuntimeEffect.makeForShader(PAGE_GLASS_SHADER))

    override fun effect(width: Float, height: Float, round: Float, look: GlassLook): RenderEffect {
        shader.uniform("size", width, height)
        shader.uniform("radius", round)
        shader.uniform("edge", look.edge)
        shader.uniform("bend", look.bend)
        shader.uniform("split", look.split)
        shader.uniform("zoom", look.zoom)
        shader.uniform("line", look.line)
        shader.uniform("shine", look.shine)
        shader.uniform("vivid", look.vivid)
        shader.uniform("dim", look.dim)
        veil("top", look.top)
        veil("bottom", look.bottom)
        // (O Skia conta o desfoque pelo desvio padrão, e o Android pelo raio.)
        val soft = if (look.blur < 0.5f) null else ImageFilter.makeBlur(look.blur * SIGMA, look.blur * SIGMA, FilterTileMode.CLAMP)
        return ImageFilter.makeRuntimeShader(shader, "page", soft).asComposeRenderEffect()
    }

    private fun veil(name: String, color: Color) = shader.uniform(name, color.red, color.green, color.blue, color.alpha)

    private companion object {
        const val SIGMA = 0.57735f
    }
}
