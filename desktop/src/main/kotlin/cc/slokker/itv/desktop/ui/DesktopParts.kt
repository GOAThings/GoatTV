@file:OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)

package cc.slokker.itv.desktop.ui

import androidx.activity.compose.BackHandlers
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import cc.slokker.itv.MainActivity
import cc.slokker.itv.R
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.desktop.MenuSize
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.MenuRow
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.Picking
import cc.slokker.itv.ui.mobile.PlayerSeek
import cc.slokker.itv.ui.settings.Setting
import cc.slokker.itv.ui.settings.SettingsCatalog
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.tablet.Desktop
import cc.slokker.itv.ui.tablet.GuideActions
import cc.slokker.itv.ui.tablet.GuideHover
import cc.slokker.itv.ui.tablet.GuideSpot
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.tablet.StageActions
import cc.slokker.itv.ui.tablet.StageState
import cc.slokker.itv.ui.tablet.TabletColors
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvFont
import java.awt.Point
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.KeyEvent
import java.awt.image.BufferedImage

/** O que a janela do Windows junta aos ecrãs dos tablets (ver [Desktop]). [bar]: a altura da faixa de cima, em dp dos menus. */
internal class DesktopParts(override val bar: Float, private val window: Window) : Desktop {
    override var menuAt: IntOffset? = null

    /** Onde se carregou por último, com qualquer botão (píxeis da janela). */
    var clickedAt = IntOffset.Zero

    override fun card(): Modifier {
        val at = clickedAt
        return Modifier.layout { measurable, constraints ->
            val card = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            val edge = 12.dp.roundToPx()
            val gap = 30.dp.roundToPx()
            layout(constraints.maxWidth, constraints.maxHeight) {
                val above = at.y - gap - card.height
                val y = if (above >= edge) above else at.y + gap
                card.place(
                    (at.x - card.width / 2).coerceIn(edge, (constraints.maxWidth - card.width - edge).coerceAtLeast(edge)),
                    y.coerceIn(edge, (constraints.maxHeight - card.height - edge).coerceAtLeast(edge)),
                )
            }
        }.width(380.dp).heightIn(max = 620.dp).shadow(18.dp, CARD).clip(CARD).background(PhoneColors.Sheet).border(1.dp, TabletColors.Line, CARD)
    }
    private val search = FocusRequester()

    /** O teclado passa para a procura (Ctrl+K); do ecrã inteiro ou da janela pequena, volta-se primeiro à normal. */
    fun askSearch(activity: MainActivity, mode: WindowMode) {
        if (mode == WindowMode.Small) activity.leavePip()
        if (mode == WindowMode.Full) BackHandlers.back()
        // (Nos ecrãs sem procura não há campo a quem o dar.)
        runCatching { search.requestFocus() }
    }

    /** As teclas do canal em grande que não são as dos tablets; true se fizeram alguma coisa. */
    var keys: ((code: Int) -> Boolean)? = null

    @Composable
    override fun Search(text: String, onText: (String) -> Unit, onLeave: () -> Unit, modifier: Modifier) {
        val s = LocalStrings.current
        val source = remember { MutableInteractionSource() }
        val focused by source.collectIsFocusedAsState()
        val focus = LocalFocusManager.current
        Box(modifier, contentAlignment = Alignment.CenterStart) {
            Row(
                Modifier.padding(start = 18.dp, end = BESIDE_BUTTONS).widthIn(max = 460.dp).fillMaxWidth().height(36.dp).windowControl().clip(FIELD)
                    .background(Color.White.copy(alpha = if (focused) 0.10f else 0.065f))
                    .then(if (focused) Modifier.border(1.dp, Color.White.copy(alpha = 0.22f), FIELD) else Modifier)
                    .clickable(remember { MutableInteractionSource() }, null) { search.requestFocus() }
                    .onPreviewKeyEvent { e ->
                        if (e.key.nativeKeyCode != KeyEvent.VK_ESCAPE) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyDown) {
                            focus.clearFocus()
                            onLeave()
                        }
                        true
                    }
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(ItvIcons.Search, null, tint = ItvColors.TextFaint, modifier = Modifier.size(18.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) PadText(s.searchHint, 14.5f, color = ItvColors.TextFaint)
                    BasicTextField(
                        text, onText, Modifier.fillMaxWidth().focusRequester(search), singleLine = true, interactionSource = source,
                        textStyle = TextStyle(color = ItvColors.Text, fontSize = 14.5.sp, fontFamily = ItvFont), cursorBrush = SolidColor(Color.White),
                    )
                }
                if (text.isNotEmpty()) {
                    Icon(ItvIcons.Close, s.close, tint = ItvColors.TextFaint, modifier = Modifier.size(17.dp).clickable(remember { MutableInteractionSource() }, null) { onText("") })
                } else if (!focused) {
                    PadText(
                        "Ctrl K", 12f, Modifier.clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 7.dp, vertical = 2.dp),
                        weight = FontWeight.SemiBold, color = ItvColors.TextFaint,
                    )
                }
            }
        }
    }

    @Composable
    override fun Controls(
        vm: AppViewModel, data: PlaylistContent?, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, extras: List<PlaybackState.SecondView>, heard: Int?, big: Boolean,
        full: Boolean, state: StageState, actions: StageActions,
    ) = StageBar(vm, channel, playback, seek, extras, heard, big, full, state, actions)

    @Composable
    override fun Pip(vm: AppViewModel, channel: Channel, playback: MobilePlayback, state: StageState) = SmallWindow(vm, channel, playback, state, window)

    @Composable
    override fun stage(state: StageState, full: Boolean, live: Boolean): Modifier {
        val last = remember { arrayOf(Offset.Unspecified) }
        val hidden = full && live && !state.controls
        return Modifier
            .onPointerEvent(PointerEventType.Move) { event ->
                // (O Compose também diz que o rato mexeu quando é o que está por baixo que muda.)
                val at = event.changes.first().position
                if (last[0] != at && last[0] != Offset.Unspecified) state.show()
                last[0] = at
            }
            .onPointerEvent(PointerEventType.Exit) { if (!state.held) state.controls = false }
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val by = event.changes.first().scrollDelta.y
                if (by != 0f) AppVolume.step(up = by < 0)
                state.show()
            }
            .pointerHoverIcon(if (hidden) NO_POINTER else PointerIcon.Default)
    }

    @Composable
    override fun Keys(playback: MobilePlayback, seek: PlayerSeek, state: StageState) {
        val now by rememberUpdatedState(playback)
        DisposableEffect(this, seek, state) {
            val mine: (Int) -> Boolean = { code ->
                val used = when (code) {
                    KeyEvent.VK_UP -> true.also { AppVolume.step(up = true) }
                    KeyEvent.VK_DOWN -> true.also { AppVolume.step(up = false) }
                    KeyEvent.VK_LEFT -> true.also { seek.step(forward = false) }
                    KeyEvent.VK_RIGHT -> true.also { if (seek.past) seek.step(forward = true) }
                    else -> false
                }
                if (used) state.show()
                used
            }
            keys = mine
            onDispose { if (keys === mine) keys = null }
        }
    }

    @Composable
    override fun GuideBalloon(vm: AppViewModel, hover: GuideHover, spot: GuideSpot, now: LongState, actions: GuideActions) =
        cc.slokker.itv.desktop.ui.GuideBalloon(vm, hover, spot, now, actions)

    override fun across(state: ScrollableState): Modifier = Modifier.pointerInput(state) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Scroll) continue
                val change = event.changes.first()
                // (De lado, ou com o Shift, a fila já anda sozinha.)
                if (change.scrollDelta.y == 0f) continue
                state.dispatchRawDelta(change.scrollDelta.y * WHEEL_STEP.toPx())
                change.consume()
            }
        }
    }

    override fun shows(setting: Setting): Boolean = setting !in ELSEWHERE

    @Composable
    override fun AppearanceRows(pick: (Picking) -> Unit) {
        val title = desktopText(R.string.menu_size)
        MenuRow(title, "${MenuSize.percent} %", chevron = true, subtitle = desktopText(R.string.menu_size_sub)) {
            pick(Picking(title, MenuSize.STEPS.map { it to "$it %" }, MenuSize.percent) { MenuSize.set(it as Int) })
        }
    }

    @Composable
    override fun ScrollBar(scope: BoxScope, state: ScrollableState) {
        val place = with(scope) { Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 3.dp) }
        when (state) {
            is LazyListState -> VerticalScrollbar(rememberScrollbarAdapter(state), place, style = SCROLL)
            is LazyGridState -> VerticalScrollbar(rememberScrollbarAdapter(state), place, style = SCROLL)
            is ScrollState -> VerticalScrollbar(rememberScrollbarAdapter(state), place, style = SCROLL)
        }
    }

    private companion object {
        /**
         * As definições que aqui não querem dizer nada: sair da app não pára o canal (nem o leva para a janela pequena), não há
         * dados móveis, e o som descodifica-se sempre na app e acerta-se sozinho com a saída (Bluetooth…).
         */
        val ELSEWHERE = setOf(SettingsCatalog.PIP, SettingsCatalog.BACKGROUND_AUDIO, SettingsCatalog.MOBILE_DATA_QUALITY, SettingsCatalog.AUDIO_DECODER, SettingsCatalog.AUDIO_DELAY_AUTO)

        /** Quanto anda uma fila com um passo da roda do rato. */
        val WHEEL_STEP = 60.dp

        /** O que a procura deixa livre à direita: os botões da janela, e por onde a arrastar. */
        val BESIDE_BUTTONS = 230.dp
        val FIELD = RoundedCornerShape(9.dp)
        val CARD = RoundedCornerShape(16.dp)
        val SCROLL = ScrollbarStyle(
            minimalHeight = 32.dp, thickness = 7.dp, shape = RoundedCornerShape(4.dp), hoverDurationMillis = 200,
            unhoverColor = Color.White.copy(alpha = 0.10f), hoverColor = Color.White.copy(alpha = 0.32f),
        )

        /** Um ponteiro vazio: em ecrã inteiro, o do rato some-se com os botões. */
        val NO_POINTER = PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "none"))
    }
}

/** Um botão da linha por cima do vídeo; parado em cima dele, o rato mostra o que faz ([title]). */
@Composable
internal fun BarButton(icon: ImageVector, title: String, tint: Color = Color.White, enabled: Boolean = true, onClick: () -> Unit) {
    TooltipArea(
        tooltip = {
            PadText(title, 13f, Modifier.clip(RoundedCornerShape(7.dp)).background(TabletColors.Raised).padding(horizontal = 10.dp, vertical = 6.dp), weight = FontWeight.Medium)
        },
        delayMillis = 500, tooltipPlacement = TooltipPlacement.ComponentRect(Alignment.TopCenter, Alignment.TopCenter),
    ) {
        Box(
            Modifier.size(42.dp, 38.dp).clip(RoundedCornerShape(9.dp)).clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = title },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = if (enabled) tint else tint.copy(alpha = 0.35f), modifier = Modifier.size(23.dp)) }
    }
}

/** O mesmo, com um texto curto no lugar do ícone (os saltos de 30 s, a velocidade). */
@Composable
internal fun BarText(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.height(38.dp).clip(RoundedCornerShape(9.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        PadText(text, 14.5f, weight = FontWeight.Bold, color = if (enabled) Color.White else Color.White.copy(alpha = 0.35f), digits = true)
    }
}

/** Um texto que só o Windows tem (desktop/src/main/res); muda com a língua da app, como os outros (LocalStrings). */
@Composable
internal fun desktopText(id: Int): String {
    val context = LocalContext.current
    return remember(id, LocalStrings.current) { context.resources.getString(id) }
}
