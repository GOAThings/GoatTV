@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)

package cc.slokker.itv.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.isOn
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.dayLabel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.tablet.GuideActions
import cc.slokker.itv.ui.tablet.GuideBarButtons
import cc.slokker.itv.ui.tablet.GuideHover
import cc.slokker.itv.ui.tablet.GuideSpot
import cc.slokker.itv.ui.tablet.PadRaised
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.tablet.TabletColors
import cc.slokker.itv.ui.theme.ItvColors
import coil3.compose.AsyncImage
import kotlin.math.roundToInt

/** O programa por baixo do rato no guia: o que é, e ver, lembrar ou gravar (ver GuideHover). */
@Composable
internal fun GuideBalloon(vm: AppViewModel, hover: GuideHover, spot: GuideSpot, now: LongState, actions: GuideActions) {
    val s = LocalStrings.current
    val (channel, entry) = spot.pick
    val time = now.longValue
    val density = LocalDensity.current
    val place = remember(spot, density) { with(density) { BesidePointer(spot.pointer, gap = 20.dp.roundToPx(), shade = SHADE.roundToPx()) } }
    Popup(place, onDismissRequest = hover::close, properties = PopupProperties(focusable = hover.pinned)) {
        DisposableEffect(Unit) { onDispose { hover.inside = false } }
        Column(
            // (A margem para a sombra já conta como o balão: o rato passa por ela a caminho dele.)
            Modifier.onPointerEvent(PointerEventType.Enter) { hover.inside = true }.onPointerEvent(PointerEventType.Exit) { hover.inside = false }
                .padding(SHADE).width(360.dp).shadow(12.dp, SHAPE).clip(SHAPE).background(PadRaised).border(1.dp, TabletColors.Line, SHAPE)
                // Quem carrega em alguma coisa aqui quer continuar a ver o balão.
                .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { hover.pin() }
                .padding(18.dp),
        ) {
            // A imagem do programa, se o guia a traz.
            entry.info?.image?.let { url ->
                var there by remember(url) { mutableStateOf(true) }
                if (there) {
                    AsyncImage(
                        url, contentDescription = null, contentScale = ContentScale.Crop, onError = { there = false },
                        modifier = Modifier.padding(bottom = 12.dp).fillMaxWidth().height(176.dp).clip(RoundedCornerShape(10.dp)).background(TabletColors.Card),
                    )
                }
            }
            PadText(entry.title, 19f, weight = FontWeight.ExtraBold, lines = 2)
            val day = dayLabel(s, entry.startMs)
            val times = "${formatTime(entry.startMs)} – ${formatTime(entry.endMs)}"
            PadText(
                listOfNotNull(
                    channel.name, if (day == s.today) times else "$day $times", if (entry.isOn(time)) s.minutesLeft(entry.minutesLeft(time)) else null, EpgInfoRules.line(entry.info),
                ).joinToString(" · "),
                13.5f, Modifier.padding(top = 4.dp), color = ItvColors.TextDim, lines = 2,
            )
            entry.info?.summary?.let { PadText(it, 14.5f, Modifier.padding(top = 10.dp), color = ItvColors.TextDim, lines = 6) }
            FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GuideBarButtons(
                    vm, spot.pick, now, 38.dp,
                    onWatch = {
                        hover.close()
                        actions.onWatch(channel)
                    },
                    onAgain = {
                        hover.close()
                        actions.onAgain(spot.pick)
                    },
                )
            }
        }
    }
}

/** Ao lado do ponteiro (à direita, ou à esquerda se não couber), a começar um pouco acima dele, sempre dentro da janela. */
private class BesidePointer(private val pointer: Offset, private val gap: Int, private val shade: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val right = pointer.x.roundToInt() + gap - shade
        val x = if (right + popupContentSize.width - shade <= windowSize.width) right else pointer.x.roundToInt() - gap + shade - popupContentSize.width
        val y = pointer.y.roundToInt() - gap * 2 - shade
        return IntOffset(x.coerceAtLeast(-shade), y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}

private val SHADE = 14.dp
private val SHAPE = RoundedCornerShape(15.dp)
