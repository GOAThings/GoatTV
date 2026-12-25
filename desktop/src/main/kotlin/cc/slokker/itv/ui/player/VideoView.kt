package cc.slokker.itv.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.view.Surface
import android.view.SurfaceView
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.WindowView
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.desktop.player.ScreenAwake
import cc.slokker.itv.desktop.player.VideoSpot
import cc.slokker.itv.playback.SubtitleLook
import cc.slokker.itv.ui.theme.ItvFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * A imagem de um canal no meio dos menus, com as legendas por cima (a do Android é uma SurfaceView; aqui é um lugar no palco
 * dos vídeos, ver [VideoSpot]). Fica com a forma do vídeo dentro do sítio que lhe derem ([setResizeMode]).
 */
@Suppress("UNUSED_PARAMETER")
class VideoView(context: Context, overlay: Boolean = false, rounded: Boolean = false, shrinks: Boolean = false) : View(context), WindowView {
    private val spot = VideoSpot()

    /** A vista que dá a proporção: aqui não faz nada, mas quem corta as barras pretas conta com ela (GoatCoreMediaPlayer.cropBox). */
    private class Frame(parent: View) : View(parent.context) {
        init {
            setParent(parent)
        }
    }

    private class Screen(parent: View, private val spot: VideoSpot) : SurfaceView(parent.context) {
        init {
            setParent(parent)
        }

        fun show() = setSurface(Surface(spot))

        fun hide() = setSurface(null)
    }

    private val screen = Screen(Frame(this), spot)

    /** Liga [player] a esta imagem. */
    fun attach(player: Player) = player.setVideoSurfaceView(screen)

    override fun onEnter() {
        spot.add()
        screen.show()
    }

    override fun onLeave() {
        screen.hide()
        spot.remove()
        ScreenAwake.set(this, false)
    }

    override fun onPlaced(bounds: Rect) = spot.place(bounds)

    override fun layout(left: Int, top: Int, right: Int, bottom: Int) {
        if (right - left == width && bottom - top == height) return
        super.layout(left, top, right, bottom)
        screen.layout(left, top, right, bottom)
    }

    /** O ecrã não se apaga enquanto o canal dá. */
    override fun setKeepScreenOn(keep: Boolean) {
        super.setKeepScreenOn(keep)
        ScreenAwake.set(this, keep)
    }

    private var ratio by mutableStateOf(16f / 9)
    private var mode by mutableStateOf(FIT)

    fun setAspectRatio(ratio: Float) {
        if (ratio > 0f) this.ratio = ratio
    }

    fun setResizeMode(mode: Int) {
        this.mode = mode
        spot.stretch = mode == FILL
    }

    /** A imagem de agora, em [width]×[height], sem os menus nem as legendas; null se ainda não há. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun capture(width: Int, height: Int, into: Bitmap? = null, timeoutMs: Long = 250): Bitmap? = withContext(Dispatchers.IO) {
        val picture = spot.picture(width, height) ?: return@withContext null
        if (into == null || into.width != width || into.height != height) return@withContext picture
        into.also { it.copyFrom(picture) }
    }

    // ---- As legendas ----

    private var cues by mutableStateOf(emptyList<Cue>())
    private var look by mutableStateOf(Look(Prefs.SubtitleSize.NORMAL, Prefs.SubtitleStyle.WHITE_BOX, Prefs.SubtitlePosition.NORMAL))

    private data class Look(val size: String, val style: String, val position: String)

    fun setSubtitleLook(size: String, style: String, position: String) {
        look = Look(size, style, position)
    }

    fun showCues(cues: List<Cue>) {
        this.cues = cues
    }

    /** Uma legenda a fingir enquanto não há nenhuma verdadeira, para se ver o aspeto que se está a escolher; null: sem ela. */
    var sample by mutableStateOf<String?>(null)

    /** As legendas de agora, no sítio delas na imagem: as DVB são imagens, as outras texto. */
    @Composable
    override fun Content() {
        val shown = cues.ifEmpty { sample?.let { listOf(Cue.Builder().setText(it).build()) }.orEmpty() }
        if (shown.isEmpty()) return
        val measurer = rememberTextMeasurer()
        val pictures = remember(shown) { shown.map { it.bitmap?.asImageBitmap() } }
        Canvas(Modifier.fillMaxSize()) {
            val at = picture(size)
            var lift = 0f
            shown.forEachIndexed { i, cue ->
                val image = pictures[i]
                if (image != null) {
                    val r = if (cue.size == Cue.DIMEN_UNSET || cue.bitmapHeight == Cue.DIMEN_UNSET) return@forEachIndexed else
                        SubtitleLook.place(cue.position, cue.line, cue.size, cue.bitmapHeight, look.size, look.position)
                    drawImage(
                        image, dstOffset = IntOffset((at.left + r.x * at.width).roundToInt(), (at.top + r.y * at.height).roundToInt()),
                        dstSize = IntSize((r.width * at.width).roundToInt(), (r.height * at.height).roundToInt()), filterQuality = FilterQuality.High,
                    )
                } else {
                    lift += drawLines(measurer, cue.text?.toString().orEmpty(), at, lift)
                }
            }
        }
    }

    /** O sítio da imagem dentro da vista. */
    private fun picture(box: Size): Rect {
        if (mode == FILL) return Rect(Offset.Zero, box)
        val wide = box.width / box.height > ratio
        val size = if (wide == (mode == FIT)) Size(box.height * ratio, box.height) else Size(box.width, box.width / ratio)
        return Rect(Offset((box.width - size.width) / 2, (box.height - size.height) / 2), size)
    }

    /** Uma legenda em texto, ao centro e em baixo (como no Android: 5,33 % da altura, 8 % acima do fundo), [lift] acima das outras. */
    private fun DrawScope.drawLines(measurer: TextMeasurer, text: String, at: Rect, lift: Float): Float {
        if (text.isBlank()) return 0f
        val boxed = SubtitleLook.boxed(look.style)
        val height = at.height * TEXT_FRACTION * SubtitleLook.scale(look.size)
        val style = TextStyle(
            color = Color(SubtitleLook.textColor(look.style).toInt()), fontSize = height.toSp(), fontFamily = ItvFont, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
            shadow = if (boxed) null else Shadow(Color.Black, Offset(height * 0.05f, height * 0.05f), height * 0.12f),
        )
        val lines = measurer.measure(text, style, constraints = Constraints(maxWidth = (at.width * 0.9f).roundToInt().coerceAtLeast(1)))
        val top = at.bottom - at.height * SubtitleLook.gap(look.position) - lines.size.height - lift
        val left = at.left + (at.width - lines.size.width) / 2
        val pad = height * 0.25f
        if (boxed) {
            for (i in 0 until lines.lineCount) {
                val from = lines.getLineLeft(i)
                drawRoundRect(
                    Color.Black, Offset(left + from - pad, top + lines.getLineTop(i)),
                    Size(lines.getLineRight(i) - from + pad * 2, lines.getLineBottom(i) - lines.getLineTop(i)), CornerRadius(height * 0.12f),
                )
            }
        }
        drawText(lines, topLeft = Offset(left, top))
        return lines.size.height.toFloat()
    }

    companion object {
        // Os números são os do Media3 (AspectRatioFrameLayout), que os ecrãs partilhados guardam.
        const val FIT = 0
        const val FILL = 3
        const val ZOOM = 4

        /** A altura do texto, em fração da da imagem (SubtitleView.DEFAULT_TEXT_SIZE_FRACTION). */
        private const val TEXT_FRACTION = 0.0533f
    }
}
