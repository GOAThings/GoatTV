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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.MainActivity
import cc.slokker.itv.R
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.at
import cc.slokker.itv.desktop.AutoStart
import cc.slokker.itv.desktop.Looks
import cc.slokker.itv.desktop.MenuSize
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.MenuRow
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.Picking
import cc.slokker.itv.ui.mobile.PlayerSeek
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.mobile.ToggleRow
import cc.slokker.itv.ui.player.qualityBadges
import cc.slokker.itv.ui.player.rememberStreamState
import cc.slokker.itv.ui.settings.PhonePage
import cc.slokker.itv.ui.settings.PhoneSection
import cc.slokker.itv.ui.settings.Setting
import cc.slokker.itv.ui.settings.SettingsCatalog
import cc.slokker.itv.ui.settings.saveSetting
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.tablet.ChannelMenu
import cc.slokker.itv.ui.tablet.Desktop
import cc.slokker.itv.ui.tablet.GuideActions
import cc.slokker.itv.ui.tablet.GuideHover
import cc.slokker.itv.ui.tablet.GuideScroll
import cc.slokker.itv.ui.tablet.GuideSpot
import cc.slokker.itv.ui.tablet.GuideTab
import cc.slokker.itv.ui.tablet.PadMenuLine
import cc.slokker.itv.ui.tablet.PadMenuRow
import cc.slokker.itv.ui.tablet.PadPill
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
internal class DesktopParts(override val bar: Float, private val window: Window, override val startsQuiet: Boolean = false) : Desktop {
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

    override var onSearch: () -> Unit = {}

    /** A procura ainda está para aparecer (vem-se do canal em grande): recebe o teclado assim que lá estiver. */
    private var searchNext = false

    /** O teclado passa para a procura (Ctrl+K); do ecrã inteiro ou da janela pequena, volta-se primeiro à normal. */
    fun askSearch(activity: MainActivity, mode: WindowMode) {
        if (mode == WindowMode.Small) activity.leavePip()
        if (mode == WindowMode.Full) BackHandlers.back()
        // (Nos ecrãs sem procura não há campo a quem o dar.)
        if (runCatching { search.requestFocus() }.isSuccess) return
        searchNext = true
        onSearch()
    }

    /** As teclas do canal em grande que não são as dos tablets; true se fizeram alguma coisa. */
    var keys: ((code: Int) -> Boolean)? = null

    /** O mesmo para as letras e os números, que não servem para andar pelos botões. */
    var letters: ((code: Int) -> Boolean)? = null

    /** O que está aberto por cima da janela (ver DesktopLayer). */
    var opened by mutableStateOf<Opened?>(null)
        private set
    /** Os canais por baixo dos botões do canal em ecrã inteiro estão à vista. */
    var channelsOpen by mutableStateOf(false)

    /** O grupo escolhido nessa fila; null: o do canal a dar. */
    var stripGroup by mutableStateOf<String?>(null)

    /** As setas e o Enter na fila dos canais por baixo dos botões (ver ChannelStrip). */
    var stripKeys: ((code: Int) -> Boolean)? = null

    /** No cimo da janela está uma imagem (a do último canal, no início): os botões dela ficam brancos. */
    var pictureOnTop by mutableStateOf(false)

    /** O número de canal que se está a escrever. */
    var number by mutableStateOf("")

    /** Pediu-se para fechar com uma gravação a decorrer: o que fazer se for mesmo para fechar. */
    var closing by mutableStateOf<(() -> Unit)?>(null)
    var onMinimize: () -> Unit = {}

    fun open(what: Opened) {
        opened = what
    }

    fun close() {
        opened = null
    }

    fun minimize() = onMinimize()

    /** O Esc fecha primeiro o que está por cima do canal; true se havia alguma coisa. */
    fun back(): Boolean = when {
        closing != null -> true.also { closing = null }
        opened != null -> true.also { opened = null }
        number.isNotEmpty() -> true.also { number = "" }
        channelsOpen -> true.also { channelsOpen = false }
        else -> false
    }

    @Composable
    override fun Search(text: String, onText: (String) -> Unit, onLeave: () -> Unit, modifier: Modifier) {
        val s = LocalStrings.current
        val source = remember { MutableInteractionSource() }
        val focused by source.collectIsFocusedAsState()
        val focus = LocalFocusManager.current
        LaunchedEffect(Unit) {
            if (searchNext) runCatching { search.requestFocus() }
            searchNext = false
        }
        Box(modifier, contentAlignment = Alignment.CenterStart) {
            Row(
                // (Por cima da imagem do início, o fundo da app por baixo do cinzento: lê-se bem em qualquer imagem.)
                Modifier.padding(start = PAGE_SIDE, end = BESIDE_BUTTONS).widthIn(max = 400.dp).fillMaxWidth().height(42.dp).windowControl().clip(FIELD)
                    .background(Looks.now.background.copy(alpha = 0.55f)).background(ItvColors.Ink.copy(alpha = if (focused) 0.10f else 0.065f))
                    .then(if (focused) Modifier.border(1.dp, ItvColors.Ink.copy(alpha = 0.22f), FIELD) else Modifier)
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
                    if (text.isEmpty()) PadText(s.searchHint, 15.5f, color = ItvColors.TextFaint)
                    BasicTextField(
                        text, onText, Modifier.fillMaxWidth().focusRequester(search), singleLine = true, interactionSource = source,
                        textStyle = TextStyle(color = ItvColors.Text, fontSize = 15.5.sp, fontFamily = ItvFont), cursorBrush = SolidColor(ItvColors.Ink),
                    )
                }
                if (text.isNotEmpty()) {
                    Icon(ItvIcons.Close, s.close, tint = ItvColors.TextFaint, modifier = Modifier.size(17.dp).clickable(remember { MutableInteractionSource() }, null) { onText("") })
                } else if (!focused) {
                    PadText(
                        "Ctrl K", 12f, Modifier.clip(RoundedCornerShape(5.dp)).background(ItvColors.Ink.copy(alpha = 0.08f)).padding(horizontal = 7.dp, vertical = 2.dp),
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
    ) = StageBar(vm, data, channel, playback, seek, extras, heard, big, full, state, actions)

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
    override fun Keys(vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, state: StageState, actions: StageActions, full: Boolean) {
        val s = LocalStrings.current
        val letter by rememberUpdatedState<(Int) -> Boolean> { code ->
            when (code) {
                in KeyEvent.VK_0..KeyEvent.VK_9 -> if (number.length < 4) number += code - KeyEvent.VK_0
                in KeyEvent.VK_NUMPAD0..KeyEvent.VK_NUMPAD9 -> if (number.length < 4) number += code - KeyEvent.VK_NUMPAD0
                KeyEvent.VK_BACK_SPACE -> if (number.isNotEmpty()) number = number.dropLast(1) else if (!vm.playPrevious()) vm.showToast(s.noPreviousChannel)
                // (Escondida com os botões, a fila volta com eles.)
                KeyEvent.VK_L -> {
                    if (!full) return@rememberUpdatedState false
                    channelsOpen = !(channelsOpen && state.controls)
                    state.show()
                }
                KeyEvent.VK_G -> actions.onGuide()
                KeyEvent.VK_B -> open(Opened.Backup(channel))
                KeyEvent.VK_W -> actions.onPip?.invoke()
                KeyEvent.VK_R -> if (vm.recordingOf(channel) != null) vm.stopRecording(channel) else if (vm.catchup.value == null && playback.timeshift.available) vm.recordNow(channel, playback.timeshift.feed)
                else -> return@rememberUpdatedState false
            }
            true
        }
        DisposableEffect(this) {
            val mine: (Int) -> Boolean = { letter(it) }
            letters = mine
            onDispose {
                if (letters === mine) letters = null
                number = ""
            }
        }
        // Fora do ecrã inteiro a lista já está ao lado.
        if (!full) channelsOpen = false
        val now by rememberUpdatedState(playback)
        DisposableEffect(this, seek, state) {
            val mine: (Int) -> Boolean = { code ->
                val used = when {
                    channelsOpen && stripKeys?.invoke(code) == true -> true
                    code == KeyEvent.VK_UP -> true.also { AppVolume.step(up = true) }
                    code == KeyEvent.VK_DOWN -> true.also { AppVolume.step(up = false) }
                    code == KeyEvent.VK_LEFT -> true.also { seek.step(forward = false) }
                    code == KeyEvent.VK_RIGHT -> true.also { if (seek.past) seek.step(forward = true) }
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
    override fun GuideHead(tabs: List<GuideTab>, shown: String, scroll: GuideScroll, now: LongState, onRefresh: () -> Unit, onTab: (GuideTab) -> Unit, onGo: (Long) -> Unit) =
        cc.slokker.itv.desktop.ui.GuideHead(tabs, shown, scroll, now, onRefresh, onTab, onGo)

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

    @Composable
    override fun Backup(vm: AppViewModel, channel: Channel, playback: MobilePlayback, onClose: () -> Unit) {
        // Abre-se sempre no mesmo cartão, venha de onde vier.
        LaunchedEffect(channel.key) {
            onClose()
            open(Opened.Backup(channel))
        }
    }

    @Composable
    override fun ChannelRows(vm: AppViewModel, channel: Channel, onGuideOf: (logo: Boolean) -> Unit, onClose: () -> Unit) {
        val s = LocalStrings.current
        val prefs by vm.prefs.collectAsStateWithLifecycle()
        fun then(action: () -> Unit): () -> Unit = {
            onClose()
            action()
        }
        PadMenuRow(if (vm.proMode) s.proSources else s.backupChannels, ItvIcons.SwapPlaylist, onClick = then { open(Opened.Backup(channel)) })
        PadMenuLine()
        PadMenuRow(s.channelRename, ItvIcons.Edit, onClick = then { open(Opened.Rename(channel)) })
        // Sem conta não há guias nem logótipos para escolher: diz-se porquê.
        fun pick(logo: Boolean) = then { if (vm.epgPickerAvailable) onGuideOf(logo) else vm.showToast(s.epgNeedsAccount) }
        PadMenuRow(s.epgGuideChannel, ItvIcons.Guide, onClick = pick(false))
        PadMenuRow(s.channelLogo, ImageIcon, onClick = pick(true))
        if (prefs.pinHash != null) {
            val locked = vm.isChannelLockedSetting(channel)
            PadMenuRow(s.lockChannel, ItvIcons.Lock, checked = locked, onClick = then { if (locked) vm.askToRemoveLock(channel) else vm.toggleChannelLock(channel) })
        }
    }

    @Composable
    override fun MoreRows(vm: AppViewModel, channel: Channel, playback: MobilePlayback, onClose: () -> Unit) {
        val s = LocalStrings.current
        val unlocked by vm.unlocked.collectAsStateWithLifecycle()
        fun then(action: () -> Unit): () -> Unit = {
            onClose()
            action()
        }
        PadMenuRow(s.sideReconnect, ItvIcons.Replay, onClick = then { playback.core.retry() })
        PadMenuRow(s.keyActionLast, ItvIcons.History, onClick = then { if (!vm.playPrevious()) vm.showToast(s.noPreviousChannel) })
        PadMenuRow(s.connection, ItvIcons.Wifi, onClick = then { open(Opened.Connection) })
        if (unlocked.isNotEmpty()) PadMenuRow(s.sideLockAgain, ItvIcons.Lock, onClick = then { vm.lockAgain() })
        PadMenuRow(desktopText(R.string.keys), KeyboardIcon, onClick = then { open(Opened.Keys) })
    }

    @Composable
    override fun FailedButton(channel: Channel, button: @Composable (title: String, onClick: () -> Unit) -> Unit) = button(LocalStrings.current.backupChannels) { open(Opened.Backup(channel)) }

    @Composable
    override fun ChannelLine(vm: AppViewModel, channel: Channel, on: Boolean, rows: RowState, menu: ChannelMenu, group: () -> String, onClick: () -> Unit) = SideChannel(vm, channel, on, rows, menu, group, onClick)

    @Composable
    override fun Layer(vm: AppViewModel, playback: MobilePlayback, watching: Boolean, onAddPlaylist: () -> Unit) = DesktopLayer(this, vm, playback, watching, onAddPlaylist)

    override fun shows(setting: Setting): Boolean = setting !in ELSEWHERE

    override fun explains(setting: Setting): Boolean = setting.key !in PICTURE_KEYS

    @Composable
    override fun SectionRows(page: PhonePage, section: PhoneSection, vm: AppViewModel, pick: (Picking) -> Unit) {
        val s = LocalStrings.current
        val prefs by vm.prefs.collectAsStateWithLifecycle()
        when {
            page == PhonePage.PLAYBACK && section == PhoneSection.CONNECTION -> {
                ToggleRow(s.netWarnings, prefs.netWarnings, s.netWarningsSub) { vm.setPref(Prefs.Key.NET_WARNINGS, it) }
                ToggleRow(s.netGraph, prefs.netGraph, s.netGraphSub) { vm.setPref(Prefs.Key.NET_GRAPH, it) }
            }
            page == PhonePage.CHANNELS && section == PhoneSection.MAIN -> {
                val setting = SettingsCatalog.INFO_SECONDS
                val options = setting.options(s)
                MenuRow(setting.title(s), options.firstOrNull { it.first == prefs.infoSeconds }?.second, chevron = true) { pick(Picking(setting.title(s), options, prefs.infoSeconds) { vm.saveSetting(setting, it) }) }
            }
        }
    }

    @Composable
    override fun AppearanceTop(vm: AppViewModel) = LookPicker(vm)

    @Composable
    override fun AppearanceRows(pick: (Picking) -> Unit) {
        val title = desktopText(R.string.menu_size)
        MenuRow(title, "${MenuSize.percent} %", chevron = true, subtitle = desktopText(R.string.menu_size_sub)) {
            pick(Picking(title, MenuSize.STEPS.map { it to "$it %" }, MenuSize.percent) { MenuSize.set(it as Int) })
        }
        MenuRow(desktopText(R.string.keys), "F1", chevron = true) { open(Opened.Keys) }
        if (AutoStart.available) {
            var on by remember { mutableStateOf(AutoStart.on) }
            ToggleRow(desktopText(R.string.start_with_windows), on, desktopText(R.string.start_with_windows_sub)) {
                AutoStart.set(it)
                on = AutoStart.on
            }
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

        /** Os ajustes da imagem: aqui valem para todos os vídeos (no Android não chegam aos de 10 bits). */
        val PICTURE_KEYS = setOf(Prefs.Key.PICTURE_BRIGHTNESS, Prefs.Key.PICTURE_CONTRAST, Prefs.Key.PICTURE_SATURATION, Prefs.Key.PICTURE_SHARPNESS)

        /** Quanto anda uma fila com um passo da roda do rato. */
        val WHEEL_STEP = 60.dp

        /** O que a procura deixa livre à direita: os botões da janela, e por onde a arrastar. */
        val BESIDE_BUTTONS = 230.dp
        val FIELD = RoundedCornerShape(12.dp)
        val CARD = RoundedCornerShape(16.dp)
        val TAG = RoundedCornerShape(6.dp)
        val SCROLL get() = ScrollbarStyle(
            minimalHeight = 32.dp, thickness = 7.dp, shape = RoundedCornerShape(4.dp), hoverDurationMillis = 200,
            unhoverColor = ItvColors.Ink.copy(alpha = 0.12f), hoverColor = ItvColors.Ink.copy(alpha = 0.32f),
        )

        /** Um ponteiro vazio: em ecrã inteiro, o do rato some-se com os botões. */
        val NO_POINTER = PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "none"))
    }
}

/** Parado em cima de [content], o rato mostra o que faz ([title]). */
@Composable
internal fun WithTip(title: String, content: @Composable () -> Unit) = TooltipArea(
    tooltip = {
        PadText(
            title, 13.5f, Modifier.padding(4.dp).shadow(6.dp, TIP).clip(TIP).background(TabletColors.Balloon).border(1.dp, TabletColors.Line, TIP).padding(horizontal = 10.dp, vertical = 6.dp),
            weight = FontWeight.Medium,
        )
    },
    delayMillis = 500, tooltipPlacement = TooltipPlacement.ComponentRect(Alignment.TopCenter, Alignment.TopCenter), content = content,
)

private val TIP = RoundedCornerShape(8.dp)

/** Um botão da linha por cima do vídeo. */
@Composable
internal fun BarButton(icon: ImageVector, title: String, tint: Color = Color.White, enabled: Boolean = true, onClick: () -> Unit) {
    WithTip(title) {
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

/** Um texto que só o Windows tem (desktop/src/main/res), na língua escolhida na app, como os outros. */
@Composable
internal fun desktopText(id: Int, vararg with: Any): String {
    val s = LocalStrings.current
    return remember(id, s, *with) { s.text(id, *with) }
}

private val KeyboardIcon by lazy {
    ItvIcons.icon("Keyboard", "M20 5H4c-1.1 0-1.99.9-1.99 2L2 17c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm0 12H4V7h16v10zM5 8h2v2H5zm3 0h2v2H8zm3 0h2v2h-2zm3 0h2v2h-2zm3 0h2v2h-2zM5 11h2v2H5zm3 0h2v2H8zm3 0h2v2h-2zm3 0h2v2h-2zm3 0h2v2h-2zM8 14h8v2H8z")
}
private val ImageIcon by lazy {
    ItvIcons.icon("Image", "M19 5v14H5V5h14m0-2H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-4.86 8.86l-3 3.87L9 13.14 6 17h12l-3.86-5.14z")
}
