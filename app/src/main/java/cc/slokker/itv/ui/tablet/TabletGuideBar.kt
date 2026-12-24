package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.isOn
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.dayLabel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent

/**
 * O programa tocado, em baixo no guia: o que é, e ver, ver outra vez, lembrar ou gravar. Tem [GUIDE_BAR_HEIGHT] de altura, e
 * mais o que a barra de navegação do sistema ocupar. Num tablet pequeno ao alto, os botões ficam por baixo do texto.
 */
@Composable
internal fun GuideBar(vm: AppViewModel, pick: GuidePick, now: LongState, onWatch: () -> Unit, onAgain: () -> Unit, onClose: () -> Unit) {
    // Um toque na barra não chega à grelha por baixo dela.
    Column(Modifier.fillMaxWidth().background(TabletColors.Panel).pointerInput(Unit) { detectTapGestures { } }) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(TabletColors.Line))
        BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding().height(GUIDE_BAR_HEIGHT - 1.dp)) {
            if (maxWidth >= 700.dp) {
                Row(
                    Modifier.fillMaxSize().padding(start = 24.dp, end = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    GuideBarText(vm, pick, now, 84.dp, 58.dp, 22.sp, 14.sp, summaryLines = 2, Modifier.weight(1f))
                    GuideBarButtons(vm, pick, now, 44.dp, onWatch, onAgain)
                    GuideClose(onClose)
                }
            } else {
                Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GuideBarText(vm, pick, now, 64.dp, 44.dp, 18.sp, 13.sp, summaryLines = 1, Modifier.weight(1f))
                        GuideClose(onClose)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { GuideBarButtons(vm, pick, now, 40.dp, onWatch, onAgain) }
                }
            }
        }
    }
}

/** O logótipo, o título, as horas (com quanto falta, se está a dar) e o começo da descrição. */
@Composable
private fun GuideBarText(
    vm: AppViewModel, pick: GuidePick, now: LongState, logoWidth: Dp, logoHeight: Dp, titleSize: TextUnit, textSize: TextUnit, summaryLines: Int, modifier: Modifier,
) {
    val s = LocalStrings.current
    val entry = pick.entry
    val time = now.longValue
    val times = "${formatTime(entry.startMs)} – ${formatTime(entry.endMs)}" + if (entry.isOn(time)) " · ${s.minutesLeft(entry.minutesLeft(time))}" else ""
    val day = dayLabel(s, entry.startMs)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rememberRowState(vm).showLogos) Box(Modifier.clip(TabletShapes.Pill).background(TabletColors.LogoPlate).padding(4.dp)) { GuideLogo(pick.channel, logoWidth, logoHeight) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (summaryLines > 1) 5.dp else 2.dp)) {
            Text(entry.title, color = ItvColors.Text, fontSize = titleSize, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                // O dia só se diz quando não é hoje; o episódio e o género, se o guia os disser.
                listOfNotNull(if (day == s.today) times else "$day $times", EpgInfoRules.line(entry.info)).joinToString(" · "),
                color = ItvColors.TextDim, fontSize = textSize, lineHeight = textSize * 1.3f, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            entry.info?.summary?.let {
                Text(it, color = ItvColors.TextFaint, fontSize = textSize, lineHeight = textSize * 1.3f, maxLines = summaryLines, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** O que se pode fazer ao programa: ver o que está a dar, lembrar o que vem, ver outra vez o que já deu, e gravar. */
@Composable
internal fun GuideBarButtons(vm: AppViewModel, pick: GuidePick, now: LongState, height: Dp, onWatch: () -> Unit, onAgain: () -> Unit) {
    val s = LocalStrings.current
    val (channel, entry) = pick
    val time = now.longValue
    when {
        entry.isOn(time) -> {
            GuideButton(ItvIcons.Play, s.watch, height, filled = true, onClick = onWatch)
            // Num computador, no balão, também do princípio.
            if (LocalDesktop.current != null && vm.canCatchup(channel, entry)) GuideButton(ItvIcons.Replay, s.startOver, height, onClick = onAgain)
        }
        entry.startMs > time -> {
            val reminded = rememberRowState(vm).reminded(channel, entry)
            GuideButton(if (reminded) ItvIcons.Bell else BellOutline, if (reminded) s.removeReminder else s.setReminder, height, filled = true) { vm.toggleReminder(channel, entry) }
        }
        vm.canCatchup(channel, entry) -> GuideButton(ItvIcons.Replay, s.watchAgain, height, filled = true, onClick = onAgain)
    }
    if (entry.endMs <= time) return
    val schedule by vm.recordingSchedule.collectAsStateWithLifecycle()
    val recording by vm.activeRecordings.collectAsStateWithLifecycle()
    val mark = remember(pick, schedule, recording) { vm.recordMark(channel, entry) }
    if (mark == AppViewModel.RecordMark.NONE) {
        GuideButton(ItvIcons.Record, s.record, height) { vm.cycleRecording(channel, entry) }
        return
    }
    // Já marcado, o botão abre as escolhas: a série toda, ou desmarcar.
    val series = mark == AppViewModel.RecordMark.SERIES
    GuideMenu(
        options = {
            if (series) {
                listOf(GuideOption(s.cancelSeries, danger = true) { vm.cycleRecording(channel, entry) })
            } else {
                val running = recording.any { it.info.channelKey == channel.key && it.info.programmeStartMs == entry.startMs }
                listOf(
                    GuideOption(s.recordSeries) { vm.cycleRecording(channel, entry) },
                    GuideOption(if (running) s.stopRecording else s.cancelRecording, danger = true) { cancelRecording(vm, pick) },
                )
            }
        },
    ) { open ->
        GuideButton(if (series) ItvIcons.RecordSeries else ItvIcons.Record, if (series) s.recordSeries else s.record, height, tint = PhoneColors.LiveRed, onClick = open)
    }
}

/** Gravar o programa, ou desmarcá-lo, num só botão. */
@Composable
internal fun RecordButton(vm: AppViewModel, pick: GuidePick, button: @Composable (icon: ImageVector, title: String, tint: Color, onClick: () -> Unit) -> Unit) {
    val s = LocalStrings.current
    val schedule by vm.recordingSchedule.collectAsStateWithLifecycle()
    val recording by vm.activeRecordings.collectAsStateWithLifecycle()
    val marked = remember(pick.channel.key, pick.entry, schedule, recording) { vm.recordMark(pick.channel, pick.entry) != AppViewModel.RecordMark.NONE }
    button(ItvIcons.Record, if (marked) s.cancelRecording else s.record, if (marked) PhoneColors.LiveRed else ItvColors.Text) { if (marked) cancelRecording(vm, pick) else vm.cycleRecording(pick.channel, pick.entry) }
}

/** Desmarca este programa só (a série tem o seu próprio desmarcar), e pára a gravação dele se já começou. */
private fun cancelRecording(vm: AppViewModel, pick: GuidePick) {
    val playlist = vm.content.value?.playlist?.id ?: return
    val start = pick.entry.startMs
    vm.recordingSchedule.value.recordings.firstOrNull { it.sameChannel(playlist, pick.channel.key) && it.startMs == start }?.let { vm.cancelScheduled(it.id) }
    vm.recordingOf(pick.channel)?.takeIf { it.info.programmeStartMs == start }?.let { vm.stopRecording(it.info.id) }
}

/** Um botão do iPad: branco (o principal) ou cinzento. */
@Composable
private fun GuideButton(icon: ImageVector, title: String, height: Dp, filled: Boolean = false, tint: Color? = null, onClick: () -> Unit) {
    val ink = if (filled) ItvColors.OnSolid else ItvColors.Text
    Row(
        Modifier.height(height).clip(TabletShapes.Row).background(if (filled) ItvColors.Solid else TabletColors.Pill).clickable(onClick = onClick).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint ?: ink, modifier = Modifier.size(19.dp))
        Text(title, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GuideClose(onClose: () -> Unit) {
    Box(Modifier.size(40.dp, 44.dp).clip(TabletShapes.Row).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Icon(ItvIcons.Close, LocalStrings.current.close, tint = ItvColors.TextDim, modifier = Modifier.size(20.dp))
    }
}

/** Uma escolha de um [GuideMenu]. */
internal class GuideOption(val title: String, val checked: Boolean = false, val danger: Boolean = false, val onClick: () -> Unit)

/** Um botão que abre uma lista de escolhas numa janela pequena, por baixo dele (ou por cima, quando não cabe). */
@Composable
internal fun GuideMenu(options: () -> List<GuideOption>, button: @Composable (open: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        button { open = true }
        if (!open) return@Box
        val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
        CoversWindow()
        Popup(remember(gap) { GuideMenuPlace(gap) }, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
            val list = remember { options() }
            // Abre com a escolha atual à vista (os dias podem ser muitos).
            val first = (list.indexOfFirst { it.checked } - 3).coerceAtLeast(0)
            val scroll = rememberScrollState(with(LocalDensity.current) { (OPTION_HEIGHT * first).roundToPx() })
            Column(
                Modifier.widthIn(min = 190.dp, max = 340.dp).width(IntrinsicSize.Max).heightIn(max = 400.dp)
                    .clip(MenuShape).background(PhoneColors.Reminder).border(1.dp, TabletColors.Raised, MenuShape).verticalScroll(scroll).padding(vertical = 6.dp),
            ) {
                list.forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().height(OPTION_HEIGHT).clickable { open = false; option.onClick() }.padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            option.title, color = if (option.danger) ItvColors.Error else ItvColors.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (option.checked) {
                            Spacer(Modifier.width(12.dp))
                            Icon(ItvIcons.Check, null, tint = LocalAccent.current.start, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Encostada ao fim do botão, por baixo; perto do fundo do ecrã, por cima. */
private class GuideMenuPlace(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Rtl) anchorBounds.left else anchorBounds.right - popupContentSize.width
        val below = anchorBounds.bottom + gap
        val y = if (below + popupContentSize.height <= windowSize.height) below else anchorBounds.top - gap - popupContentSize.height
        return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)), y.coerceAtLeast(0))
    }
}

/** Sem lembrete, a campainha é só o contorno; com ele, cheia (como no iPad). */
internal val BellOutline by lazy {
    ItvIcons.icon(
        "BellOutline",
        "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z" +
            "m-2 1H8v-6c0-2.48 1.51-4.5 4-4.5s4 2.02 4 4.5v6z",
    )
}

private val OPTION_HEIGHT = 46.dp
private val MenuShape = RoundedCornerShape(14.dp)
