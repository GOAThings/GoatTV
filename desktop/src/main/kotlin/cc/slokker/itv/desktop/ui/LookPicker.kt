package cc.slokker.itv.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import cc.slokker.itv.R
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.Prefs.DesktopColors
import cc.slokker.itv.desktop.Look
import cc.slokker.itv.desktop.Looks
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.mobile.Section
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.tablet.TabletColors
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import kotlin.math.roundToInt

/** As cores da app: a primeira segue o modo do Windows. Cada uma mostra uma janela pequena, e muda logo tudo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LookPicker(vm: AppViewModel) {
    // (Para a amostra das cores do canal, também quando não são as escolhidas.)
    FollowChannel(vm)
    Section(desktopText(R.string.colours)) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DesktopColors.IDS.forEach { id ->
                val on = Looks.chosen == id
                Column(Modifier.width(118.dp).clip(CARD).clickable { vm.setPref(Prefs.Key.DESKTOP_COLORS, id) }.padding(6.dp)) {
                    Box(
                        Modifier.fillMaxWidth().height(70.dp).clip(WINDOW)
                            .then(if (on) Modifier.border(2.5.dp, LocalAccent.current.brush, WINDOW) else Modifier.border(1.dp, TabletColors.Line, WINDOW)),
                    ) {
                        Canvas(Modifier.matchParentSize().padding(if (on) 5.dp else 0.dp).clip(if (on) INSIDE else WINDOW)) {
                            if (id == DesktopColors.SYSTEM) {
                                window(Looks.black, null)
                                clipPath(Path().apply { moveTo(size.width * 0.62f, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height); lineTo(size.width * 0.38f, size.height); close() }) { window(Looks.of(DesktopColors.LIGHT), null) }
                            } else {
                                window(Looks.of(id), if (id == DesktopColors.CHANNEL) Looks.picture else null)
                            }
                        }
                    }
                    PadText(
                        desktopText(NAMES.getValue(id)), 13.5f, Modifier.padding(start = 2.dp, top = 8.dp), weight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (on) ItvColors.Text else ItvColors.TextDim, lines = 2,
                    )
                }
            }
        }
    }
}

/** Uma janela pequena com as cores de [look]: o menu, uma imagem e umas linhas. */
private fun DrawScope.window(look: Look, picture: ImageBitmap?) {
    val wash = look.wash
    if (wash == null) drawRect(look.background) else drawRect(Brush.linearGradient(0f to wash[0], 0.45f to wash[1], 1f to wash[2], start = Offset.Zero, end = Offset(size.width, size.height)))
    if (picture != null) drawImage(picture, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.High)
    val u = size.width / 120f
    fun bar(x: Float, y: Float, w: Float, h: Float, color: Color, r: Float = h / 2) = drawRoundRect(color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u))
    if (look.side.alpha > 0f) drawRect(look.side, size = Size(30 * u, size.height))
    for (i in 0..3) bar(7f, 12f + i * 11f, if (i % 2 == 0) 17f else 13f, 4f, look.text.copy(alpha = if (i == 0) 0.85f else 0.34f))
    drawRoundRect(Brush.linearGradient(listOf(look.accent.start, look.accent.end), Offset(38 * u, 0f), Offset(112 * u, 0f)), Offset(38 * u, 10 * u), Size(74 * u, 28 * u), CornerRadius(5 * u))
    bar(43f, 27f, 18f, 6f, look.onAccent)
    for (i in 0..2) bar(38f + i * 25.5f, 45f, 23f, 15f, look.plate, 4f)
}

private val NAMES = mapOf(
    DesktopColors.SYSTEM to R.string.look_system, DesktopColors.BLACK to R.string.guide_color_black, DesktopColors.NAVY to R.string.look_navy, DesktopColors.GRAPHITE to R.string.look_graphite,
    DesktopColors.CHANNEL to R.string.look_channel, DesktopColors.LIGHT to R.string.look_light, DesktopColors.WARM to R.string.look_warm,
)
private val CARD = RoundedCornerShape(14.dp)
private val WINDOW = RoundedCornerShape(11.dp)
private val INSIDE = RoundedCornerShape(7.dp)
