package cc.slokker.itv.desktop.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cc.slokker.itv.desktop.player.GoatNative
import cc.slokker.itv.desktop.player.VideoSpot
import cc.slokker.itv.ui.mobile.LocalCorners
import cc.slokker.itv.ui.tablet.BarButton
import cc.slokker.itv.ui.tablet.PadText
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** O volume da app: vale para todos os canais e fica guardado neste computador. */
internal object AppVolume {
    private const val LEVEL = "volume"
    private var store: SharedPreferences? = null

    var level by mutableFloatStateOf(1f)
        private set
    var muted by mutableStateOf(false)
        private set

    /** Conta as mudanças, para o ecrã mostrar o volume um instante (também com os botões escondidos). */
    var changes by mutableIntStateOf(0)
        private set

    fun load(context: Context) {
        store = context.getSharedPreferences("window", Context.MODE_PRIVATE).also { level = it.getFloat(LEVEL, 1f).coerceIn(0f, 1f) }
        apply()
    }

    fun set(next: Float) {
        level = next.coerceIn(0f, 1f)
        muted = false
        changes++
        store?.edit()?.putFloat(LEVEL, level)?.apply()
        apply()
    }

    /** Um passo de 5 %. */
    fun step(up: Boolean) = set(((level * 20).roundToInt() + if (up) 1 else -1) / 20f)

    fun mute() {
        muted = !muted
        changes++
        apply()
    }

    /** O ouvido não ouve metade em 0,5: o volume sobe devagar no princípio. */
    fun apply() {
        if (VideoSpot.stage != 0L) GoatNative.stageVolume(VideoSpot.stage, if (muted) 0f else level * level)
    }
}

/** O altifalante e a barra do volume. */
@Composable
internal fun VolumeBar(title: String, onTouch: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BarButton(if (AppVolume.muted || AppVolume.level == 0f) VolumeIcons.Muted else if (AppVolume.level < 0.5f) VolumeIcons.Low else VolumeIcons.High, title) {
            AppVolume.mute()
            onTouch()
        }
        Canvas(
            Modifier.width(VOLUME_WIDTH).height(38.dp).pointerInput(Unit) {
                fun at(x: Float) = AppVolume.set((x - KNOB.toPx()) / (size.width - KNOB.toPx() * 2))
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    at(down.position.x)
                    onTouch()
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        change.consume()
                        at(change.position.x)
                        onTouch()
                    }
                }
            },
        ) {
            val knob = KNOB.toPx()
            val h = 4.dp.toPx()
            val y = (size.height - h) / 2
            val shown = if (AppVolume.muted) 0f else AppVolume.level
            val x = knob + (size.width - knob * 2) * shown
            drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(knob, y), Size(size.width - knob * 2, h), CornerRadius(h / 2))
            drawRoundRect(Color.White, Offset(knob, y), Size(x - knob, h), CornerRadius(h / 2))
            drawCircle(Color.White, knob, Offset(x, size.height / 2))
        }
    }
}

/** O volume a mudar com a roda do rato ou o teclado, quando os botões do vídeo estão escondidos ([shown]). */
@Composable
internal fun VolumeChange(modifier: Modifier, shown: Boolean) {
    var visible by remember { mutableStateOf(false) }
    val changes = AppVolume.changes
    val first = remember { changes }
    LaunchedEffect(changes) {
        if (changes == first) return@LaunchedEffect
        visible = true
        delay(1_100)
        visible = false
    }
    AnimatedVisibility(visible && shown, modifier, enter = fadeIn(tween(80)), exit = fadeOut(tween(200))) {
        PadText(
            "${if (AppVolume.muted) 0 else (AppVolume.level * 100).roundToInt()} %", 17f,
            Modifier.clip(LocalCorners.current.pill).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 8.dp), weight = FontWeight.Bold, color = Color.White, digits = true,
        )
    }
}

/** A largura da barra do volume (sem o altifalante). */
internal val VOLUME_WIDTH = 96.dp
private val KNOB = 6.dp

internal object VolumeIcons {
    val High: ImageVector by lazy { icon("VolumeHigh", "M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z") }
    val Low: ImageVector by lazy { icon("VolumeLow", "M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02z") }
    val Muted: ImageVector by lazy {
        icon(
            "VolumeMuted",
            "M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51C20.63 14.91 21 13.5 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71z" +
                "M4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06c1.38-.31 2.63-.95 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z",
        )
    }

    private fun icon(name: String, path: String): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString(path).toNodes(), PathFillType.NonZero, fill = SolidColor(Color.White)).build()
}
