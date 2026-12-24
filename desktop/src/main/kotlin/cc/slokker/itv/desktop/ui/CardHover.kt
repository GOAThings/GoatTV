@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)

package cc.slokker.itv.desktop.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.tv.material3.Icon
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.after
import cc.slokker.itv.data.at
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.tablet.ChannelMenu
import cc.slokker.itv.ui.tablet.PadRaised
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.tablet.TabletColors
import cc.slokker.itv.ui.theme.ItvColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Um cartão e onde está (píxeis da janela). */
internal class CardSpot(val channel: Channel, val place: IntRect, val group: () -> String, val onOpen: () -> Unit)

/** O rato parado em cima de um cartão abre um maior no lugar dele, com o que se pode fazer. */
@Stable
internal class CardHover {
    /** O cartão por baixo do rato. */
    var over by mutableStateOf<CardSpot?>(null)

    /** O que está aberto. */
    var open by mutableStateOf<CardSpot?>(null)

    /** O rato está em cima do aberto. */
    var inside by mutableStateOf(false)

    fun close() {
        over = null
        open = null
        inside = false
    }
}

/** O rato por cima do cartão de [channel]. */
internal fun Modifier.cardHover(hover: CardHover, channel: Channel, group: () -> String, onOpen: () -> Unit): Modifier {
    val place = arrayOfNulls<LayoutCoordinates>(1)
    return onGloballyPositioned { place[0] = it }.pointerInput(channel.uid, hover) {
        awaitPointerEventScope {
            while (true) {
                when (awaitPointerEvent().type) {
                    PointerEventType.Exit -> if (hover.over?.channel?.uid == channel.uid) hover.over = null
                    // (Depois de se carregar, só volta a abrir quando o rato se mexer.)
                    PointerEventType.Enter, PointerEventType.Move -> {
                        if (hover.over?.channel?.uid == channel.uid) continue
                        val bounds = place[0]?.takeIf { it.isAttached }?.boundsInWindow() ?: continue
                        hover.over = CardSpot(channel, bounds.roundToIntRect(), group, onOpen)
                    }
                }
            }
        }
    }
}

/** O cartão maior de uma página. [moved]: muda quando a página desliza por baixo do rato, e ele fecha-se. */
@Composable
internal fun HoverCard(vm: AppViewModel, playlist: String, hover: CardHover, rows: RowState, menu: ChannelMenu, moved: () -> Any) {
    LaunchedEffect(hover) {
        snapshotFlow { hover.over to hover.inside }.collectLatest { (over, inside) ->
            when {
                inside -> Unit
                over == null -> {
                    delay(CLOSE_MS)
                    hover.open = null
                }
                over.channel.uid != hover.open?.channel?.uid -> {
                    delay(OPEN_MS)
                    hover.open = over
                }
            }
        }
    }
    LaunchedEffect(hover) {
        var before = moved()
        snapshotFlow(moved).collect {
            if (it != before) hover.close()
            before = it
        }
    }
    val spot = hover.open ?: return
    val density = LocalDensity.current
    val place = remember(spot, density) { with(density) { OverCard(spot.place, SHADE.roundToPx(), top = CAPTION_HEIGHT.roundToPx()) } }
    Popup(place, onDismissRequest = hover::close, properties = PopupProperties(focusable = false)) {
        DisposableEffect(spot) { onDispose { hover.inside = false } }
        val shown = remember(spot) { Animatable(0f) }
        LaunchedEffect(spot) { shown.animateTo(1f, tween(150)) }
        Column(
            Modifier.graphicsLayer {
                alpha = shown.value
                scaleX = 0.94f + 0.06f * shown.value
                scaleY = scaleX
            }.onPointerEvent(PointerEventType.Enter) { hover.inside = true }.onPointerEvent(PointerEventType.Exit) { hover.inside = false }
                // A roda do rato é da página: o cartão sai da frente.
                .onPointerEvent(PointerEventType.Scroll) { hover.close() }
                .padding(SHADE).width(WIDTH).shadow(16.dp, SHAPE).clip(SHAPE).background(PadRaised).border(1.dp, TabletColors.Line, SHAPE),
        ) { BigCard(vm, playlist, spot, hover, rows, menu) }
    }
}

@Composable
private fun BigCard(vm: AppViewModel, playlist: String, spot: CardSpot, hover: CardHover, rows: RowState, menu: ChannelMenu) {
    val s = LocalStrings.current
    val channel = spot.channel
    val now = rememberNow()
    val epg = rememberEpg(channel, vm::cachedEpg, vm::epgFor)
    val entry = epg.at(now)
    val next = epg.after(entry, now)
    fun then(action: () -> Unit): () -> Unit = {
        hover.close()
        action()
    }
    ChannelPicture(
        vm, playlist, channel, entry, now, rows, Modifier.fillMaxWidth().height(WIDTH * 9 / 16).clickable(remember { MutableInteractionSource() }, null, onClick = then(spot.onOpen)), large = true,
    )
    Column(Modifier.padding(start = 19.dp, end = 19.dp, top = 16.dp, bottom = 19.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (rows.showNumbers) PadText("${channel.num}", 21f, weight = FontWeight.Medium, color = ItvColors.TextFaint, digits = true)
            PadText(channel.name, 21f, Modifier.weight(1f, fill = false), weight = FontWeight.Bold)
            if (rows.isLocked(channel)) Icon(ItvIcons.Lock, null, tint = ItvColors.TextFaint, modifier = Modifier.size(16.dp))
        }
        if (entry == null) PadText(s.noGuideInfo, 15.5f, Modifier.padding(top = 8.dp), color = ItvColors.TextDim)
        if (entry != null) {
            Line(formatTime(entry.startMs), entry.title, s.minutesLeft(entry.minutesLeft(now)), Modifier.padding(top = 10.dp), first = true)
            if (next != null) Line(formatTime(next.startMs), next.title, null, Modifier.padding(top = 5.dp), first = false)
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.height(BUTTON).clip(BUTTON_SHAPE).background(ItvColors.Solid).clickable(onClick = then(spot.onOpen)).padding(start = 15.dp, end = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(ItvIcons.Play, null, tint = ItvColors.OnSolid, modifier = Modifier.size(19.dp))
                PadText(s.watch, 15.5f, weight = FontWeight.SemiBold, color = ItvColors.OnSolid)
            }
            menu.Buttons(vm, channel, entry, spot.group, rows, hover::close) { icon, title, tint, click -> SquareButton(icon, title, tint, onClick = click) }
        }
    }
}

/** Uma linha do cartão: a hora, o programa e quanto falta. */
@Composable
private fun Line(time: String, title: String, left: String?, modifier: Modifier, first: Boolean) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PadText(time, 15.5f, color = ItvColors.TextFaint, digits = true)
        PadText(title, 15.5f, Modifier.weight(1f, fill = false), weight = if (first) FontWeight.Medium else FontWeight.Normal, color = if (first) ItvColors.Text else ItvColors.TextDim)
        if (left != null) PadText(left, 15.5f, color = ItvColors.TextFaint, digits = true)
    }
}

/** Um botão só com o ícone; parado em cima dele, o rato mostra o que faz. */
@Composable
internal fun SquareButton(icon: ImageVector, title: String, tint: Color = ItvColors.Text, size: androidx.compose.ui.unit.Dp = BUTTON, onClick: () -> Unit) {
    WithTip(title) {
        Box(
            Modifier.size(size).clip(BUTTON_SHAPE).background(TabletColors.Pill).clickable(onClick = onClick).semantics { contentDescription = title }, contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.46f)) }
    }
}

/** Ao meio do cartão de onde saiu, por cima dele, sempre dentro da janela (e por baixo da faixa de cima). */
private class OverCard(private val card: IntRect, private val shade: Int, private val top: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = card.center.x - popupContentSize.width / 2
        // Um pouco acima do cartão: a imagem fica onde estava a dele.
        val y = card.top - (popupContentSize.height - card.height) / 3
        return IntOffset(
            x.coerceIn(-shade / 2, (windowSize.width - popupContentSize.width + shade / 2).coerceAtLeast(-shade / 2)),
            y.coerceIn(top - shade, (windowSize.height - popupContentSize.height + shade / 2).coerceAtLeast(top - shade)),
        )
    }
}

private val SHADE = 22.dp
private val WIDTH = 372.dp
private val BUTTON = 42.dp
private val SHAPE = RoundedCornerShape(20.dp)
private val BUTTON_SHAPE = RoundedCornerShape(12.dp)
private const val OPEN_MS = 520L
private const val CLOSE_MS = 120L
