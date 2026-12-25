package cc.slokker.itv.ui.glass

import android.graphics.RenderEffect as SystemEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.platform.LocalContext

/** O que dobra a página por trás de um vidro; null antes do Android 13, e nos aparelhos com pouca memória. */
@Composable
internal fun rememberGlassBend(): GlassBend? {
    val context = LocalContext.current
    return remember { if (RealGlass.available(context)) ShaderBend() else null }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class ShaderBend : GlassBend {
    private val shader = RuntimeShader(PAGE_GLASS_SHADER)

    override fun effect(width: Float, height: Float, round: Float, look: GlassLook): RenderEffect {
        // (O efeito fica com os números de agora: o mesmo shader serve para todos os vidros.)
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("radius", round)
        shader.setFloatUniform("edge", look.edge)
        shader.setFloatUniform("bend", look.bend)
        shader.setFloatUniform("split", look.split)
        shader.setFloatUniform("zoom", look.zoom)
        shader.setFloatUniform("line", look.line)
        shader.setFloatUniform("shine", look.shine)
        shader.setFloatUniform("vivid", look.vivid)
        shader.setFloatUniform("dim", look.dim)
        veil("top", look.top)
        veil("bottom", look.bottom)
        val bent = SystemEffect.createRuntimeShaderEffect(shader, "page")
        if (look.blur < 0.5f) return bent.asComposeRenderEffect()
        return SystemEffect.createChainEffect(bent, SystemEffect.createBlurEffect(look.blur, look.blur, Shader.TileMode.CLAMP)).asComposeRenderEffect()
    }

    private fun veil(name: String, color: Color) = shader.setFloatUniform(name, color.red, color.green, color.blue, color.alpha)
}
