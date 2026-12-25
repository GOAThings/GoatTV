package cc.slokker.itv.ui.tablet

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.morph.RoomFit
import kotlin.math.roundToInt

/**
 * As caixas do vídeo (o palco inteiro e cada canal, cada uma com o seu número) a mudar de sítio e de tamanho, todas ao
 * mesmo passo. Medem-se logo no sítio novo e é a camada de cada uma que anda do antigo até lá (a mesma ideia do guia da TV,
 * ver stageFit). Em píxeis da janela.
 */
@Stable
internal class StageMotion {
    private class Leg(val from: Rect, val to: Rect)

    private var legs by mutableStateOf(emptyMap<Int, Leg>())
    private var cornerFrom by mutableFloatStateOf(0f)
    private var cornerTo by mutableFloatStateOf(0f)

    /** Os frames a esperar antes de andar: a página nova, a montar-se, prendia o princípio. */
    private var settle = SETTLE_FRAMES

    /** O dedo é que as leva (ver [follow]); e, ao largá-las, a que velocidade iam, em caminhos por segundo. */
    private var following by mutableStateOf(false)
    private var thrown: Float? = null

    /** Quanto já andaram (1 = chegaram). */
    var progress by mutableFloatStateOf(1f)
        private set

    /** Onde a caixa [id] se vê agora. */
    fun now(id: Int): Rect = legs[id]?.let { if (progress >= 1f) it.to else lerp(it.from, it.to, progress) } ?: Rect.Zero

    /** Quanto a caixa [id] já cresceu ou encolheu (1: tem o tamanho certo, mesmo que ainda esteja a andar para o sítio). */
    fun grown(id: Int): Float = if (legs[id]?.let { it.from.size == it.to.size } != false) 1f else if (following) 1f - progress else progress

    /** O arredondado dos cantos do palco agora. */
    val corner: Float get() = lerp(cornerFrom, cornerTo, progress)

    /**
     * Os sítios novos. Sem [animated] (a janela mudou de tamanho) ficam logo lá, e uma caixa nova também. Chama-se ao
     * aplicar a composição, antes de se medir: assim nem um frame se vê fora do sítio.
     */
    fun aim(targets: Map<Int, Rect>, corner: Float, animated: Boolean) {
        if (following) return
        if (corner == cornerTo && targets.size == legs.size && targets.all { (id, to) -> legs[id]?.to == to }) return
        val moves = animated && legs.isNotEmpty()
        val next = targets.mapValues { (id, to) -> Leg(if (moves && id in legs) now(id) else to, to) }
        cornerFrom = if (moves) this.corner else corner
        cornerTo = corner
        legs = next
        progress = if (moves) 0f else 1f
    }

    /** O dedo levou-as [by] (o mini-leitor largado longe do canto): voltam dali para o sítio delas, e já. */
    fun back(by: Offset) {
        cornerFrom = corner
        legs = legs.mapValues { (id, leg) -> Leg(now(id).translate(by), leg.to) }
        progress = 0f
        settle = 0
    }

    /** Puxadas com o dedo (ver CornerPull): estão a [k] do caminho dos sítios de agora ([big]) para os pequenos ([small]). */
    fun follow(big: Map<Int, Rect>, small: Map<Int, Rect>, corner: Float, k: Float) {
        if (!following) {
            legs = big.mapValues { (id, from) -> Leg(from, small[id] ?: from) }
            cornerFrom = 0f
            cornerTo = corner
            following = true
        }
        progress = k
    }

    /** Largadas, longe [by] do caminho e a [speed] caminhos por segundo: dali vão para [big], ou para onde a página seguinte disser (ver [aim]). */
    fun release(big: Map<Int, Rect>, by: Offset, speed: Float) {
        val round = corner
        legs = legs.mapValues { (id, leg) -> Leg(now(id).translate(by), big[id] ?: leg.from) }
        cornerFrom = round
        cornerTo = 0f
        following = false
        progress = 0f
        settle = 0
        thrown = speed.coerceIn(0f, FASTEST)
    }

    /** Anda até aos sítios novos. */
    suspend fun run() {
        val wait = settle
        settle = SETTLE_FRAMES
        if (progress >= 1f) return
        repeat(wait) { withFrameNanos { } }
        val speed = thrown
        thrown = null
        val how = if (speed == null) tween<Float>(MOVE_MS, easing = FastOutSlowInEasing) else spring(DAMPING, STIFFNESS, visibilityThreshold = 0.0005f)
        animate(progress, 1f, initialVelocity = speed ?: 0f, animationSpec = how) { value, _ -> progress = value }
    }

    private companion object {
        const val MOVE_MS = 360
        const val SETTLE_FRAMES = 2

        /** Largadas pelo dedo: a mola do leitor do telemóvel (ver PlayerPull). */
        const val DAMPING = 0.9f
        const val STIFFNESS = 246f
        const val FASTEST = 8f
    }
}

/**
 * Quanto a imagem cresce ou encolhe entre duas caixas: conta a imagem que se vê lá dentro, com a forma dela ([shape],
 * largura/altura) e o modo da proporção ([mode], Prefs.Aspect), e não a caixa. O ecrã inteiro raramente tem a forma da
 * imagem: pela caixa, ela dava um salto ao começar.
 */
internal data class PictureFit(private val shape: Float, private val mode: String) {
    fun scale(from: Size, to: Size): Offset {
        if (to.width <= 0f || to.height <= 0f) return Offset(1f, 1f)
        if (mode == Prefs.Aspect.FILL) return Offset(from.width / to.width, from.height / to.height)
        val s = width(from) / width(to)
        return Offset(s, s)
    }

    private fun width(box: Size) = if (mode == Prefs.Aspect.ZOOM) maxOf(box.width, box.height * shape) else minOf(box.width, box.height * shape)

    /** O tamanho da vista do vídeo numa caixa de [box]: com a imagem cortada, a imagem toda (noutra caixa corta-se outra parte). */
    fun view(box: Size): Size = if (mode == Prefs.Aspect.ZOOM) width(box).let { Size(it, it / shape) } else box
}

/**
 * Põe a caixa [id] em [target], a ver-se onde o [motion] diz. O que passa dela não se vê. [room]: a imagem pode estar afastada para o lado, a
 * dar lugar às escolhas ([alone]: é a única, e fica com os cantos redondos).
 */
internal fun Modifier.moving(id: Int, target: Rect, motion: StageMotion, picture: PictureFit, room: RoomFit? = null, alone: Boolean = false): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(fixed(target.size))
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.placeWithLayer(target.left.roundToInt(), target.top.roundToInt()) {
            clip = true
            val there = motion.now(id)
            val now = room?.place(there) ?: there
            if (alone) room?.window(there)?.let { shape = it }
            if (now == target || now.isEmpty) return@placeWithLayer
            val scale = picture.scale(now.size, target.size)
            scaleX = scale.x
            scaleY = scale.y
            translationX = now.center.x - target.center.x
            translationY = now.center.y - target.center.y
        }
    }
}

/**
 * O vídeo dentro da caixa dele. A vista tem sempre o tamanho [view] (o do ecrã inteiro) e é a camada que a encolhe: assim a
 * superfície não muda de tamanho de sítio para sítio. Os canais que passam pela GPU (os entrelaçados) davam um salto ao mudá-lo.
 */
internal fun Modifier.videoFit(view: Size, picture: PictureFit): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(fixed(view))
    val box = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    val scale = picture.scale(box, view)
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.placeWithLayer((constraints.maxWidth - placeable.width) / 2, (constraints.maxHeight - placeable.height) / 2) {
            scaleX = scale.x
            scaleY = scale.y
        }
    }
}

private fun fixed(size: Size) = Constraints.fixed(size.width.roundToInt().coerceAtLeast(0), size.height.roundToInt().coerceAtLeast(0))

/** A forma do palco: a caixa onde se vê agora, com os cantos dela. O vídeo está por trás da janela e vê-se por este buraco. */
internal class StageShape(private val rect: Rect, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        if (corner <= 0f) Outline.Rectangle(rect) else Outline.Rounded(RoundRect(rect, CornerRadius(corner)))
}

/** De dp para píxeis certos: uma superfície a meio de um píxel tremia ao mudar de sítio. */
internal fun Rect.toPx(screen: Density): Rect {
    fun px(dp: Float) = (dp * screen.density).roundToInt().toFloat()
    return Rect(px(left), px(top), px(right), px(bottom))
}
