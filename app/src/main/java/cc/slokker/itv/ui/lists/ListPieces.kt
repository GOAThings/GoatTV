package cc.slokker.itv.ui.lists

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import cc.slokker.itv.BuildConfig
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Testes na TV: as partes das listas novas que se podem tirar para ver quanto custa cada uma (`--es list_parts nowords,notiles`). Nunca na
 * versão pública (BuildConfig.LIST_PARTS, ver MainActivity).
 */
internal object ListSwitches {
    var words = true
        private set
    var tiles = true
        private set

    /** Na lista ao lado da imagem, a imagem a encolher (sem isto fica onde está, e a lista por cima dela). */
    var picture = true
        private set

    /** A lista composta só quando se abre, em vez de já pronta. */
    var ready = true
        private set

    /** O que se passa no ecrã, no registo, para o teste saber o que mediu. */
    inline fun note(what: () -> String) {
        if (BuildConfig.LIST_PARTS) Log.i("GoatList", what())
    }

    fun forTests(parts: String) {
        val off = parts.split(',').map { it.trim() }.toSet()
        // (`list:beside`: a lista a usar em vez da escolhida.)
        ListStyles.forTests = off.firstOrNull { it.startsWith("list:") }?.removePrefix("list:")
        words = "nowords" !in off
        tiles = "notiles" !in off
        picture = "nopicture" !in off
        ready = "noready" !in off
    }
}

/**
 * As peças das listas novas, pintadas uma vez para o tamanho deste ecrã ([unit]: um ponto do desenho em píxeis). Em cada frame só se colam: na
 * SHIELD o que custa é encher píxeis, e um degradê, um desfoque ou um recorte redondo por cima de uma área grande enche-os muitas vezes.
 */
internal class ListPieces(val unit: Float) {
    /** Já pintadas todas (lê-se a desenhar: quem ainda não as tinha desenha-se outra vez). */
    var ready by mutableStateOf(false)

    // ---- Pintar: fora da thread do ecrã, assim que a lista se compõe. A desenhar, o que ainda não há não se vê. ----

    /** Um canto preto por fora de um círculo: o de cima à esquerda, com uma margem do lado de fora; os outros são ele virado (ver [corner]). */
    fun makeCorner() {
        if (corner != null) return
        val round = CORNER * unit
        val side = ceil(round * (1 + MARGIN)).toInt()
        corner = picture(side, side) { canvas ->
            canvas.drawColor(BLACK)
            canvas.drawCircle(side.toFloat(), side.toFloat(), round, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
        }
    }

    // ---- Usar ----

    @Volatile private var corner: ImageBitmap? = null

    /**
     * Enche de preto o canto entre um círculo com [r] píxeis de raio à volta de [x], [y] e o quadrado dele, do lado [sx], [sy] (-1 ou 1): por fora de uma
     * imagem redonda. Passa um pouco para lá do quadrado, para não ficar uma risca.
     */
    fun DrawScope.outsideCorner(x: Float, y: Float, r: Float, sx: Float, sy: Float) {
        val image = corner?.takeIf { ready } ?: return
        val s = r / (CORNER * unit)
        translate(x + sx * image.width * s, y + sy * image.height * s) { scale(-sx * s, -sy * s, Offset.Zero) { drawImage(image) } }
    }

    /** Um pouco de cada coisa que as listas pintam (ver [ListFace.warm]). */
    fun DrawScope.sample(image: ImageBitmap) {
        val a = 1.1f / 255
        val black = Color.Black.copy(alpha = a)
        listOfNotNull(corner, image).forEach { drawImage(it, dstSize = IntSize(60, 40), alpha = a) }
        drawRoundRect(black, size = Size(60 * unit, 40 * unit), cornerRadius = CornerRadius(20 * unit))
        drawCircle(black, 6 * unit, Offset(20 * unit, 20 * unit))
    }

    companion object {
        private const val BLACK = 0xFF000000.toInt()
        private const val CORNER = 30f
        private const val MARGIN = 0.15f

        /** Uma imagem pintada uma vez e logo entregue à GPU ([gpu]; uma que ainda se pinta dentro de outra não pode estar só lá). */
        fun picture(w: Int, h: Int, gpu: Boolean = true, paint: (Canvas) -> Unit): ImageBitmap {
            val bitmap = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            paint(Canvas(bitmap))
            val fast = if (gpu && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) bitmap.copy(Bitmap.Config.HARDWARE, false) else null
            return (fast ?: bitmap.apply { prepareToDraw() }).asImageBitmap()
        }
    }
}

