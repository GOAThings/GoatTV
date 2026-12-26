package cc.slokker.itv.ui.lists

import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.isOn
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.NoticeMark
import cc.slokker.itv.ui.common.dayLabel
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings

/**
 * O guia de um canal no lugar da lista: um programa por linha, com a imagem dele, e por baixo da imagem do canal o que ele é. Faz o mesmo que o painel dos
 * outros temas (ChannelEpgPanel): OK vê o que está a dar, marca um lembrete ou vê outra vez o que já deu; Menu grava. [open]: false enquanto se fecha.
 */
@Composable
internal fun BesideGuide(channel: Channel, open: Boolean, vm: AppViewModel, face: ListFace, type: ListType, actions: ListActions) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val version by vm.epgVersion.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val schedule by vm.recordingSchedule.collectAsStateWithLifecycle()
    val recordingNow by vm.activeRecordings.collectAsStateWithLifecycle()
    val now = rememberNow()
    val entries = remember(channel, version) { vm.guideEntries(channel) }
    // Sem guia completo deste canal: pede o EPG curto (Xtream).
    LaunchedEffect(channel.key) { if (entries.isEmpty()) vm.epgFor(channel) }
    val shown = remember(entries) {
        val from = System.currentTimeMillis() - PAST_SHOWN_MS
        entries.filter { it.endMs > from }
    }
    // Abre no que está a dar; ↑ mostra os que já acabaram.
    val state = remember(channel, shown.firstOrNull()?.startMs) { WheelState(shown.indexOfFirst { it.endMs > System.currentTimeMillis() }.coerceAtLeast(0)) }
    val rows = remember(shown, now / 60_000, reminders, schedule, recordingNow, s) {
        // Só com imagens (de algum deles) é que cada linha tem uma.
        val pictures = shown.any { it.info?.image != null }
        shown.map { e ->
            val on = e.isOn(now)
            WheelRow(
                e.startMs.toString(), e.title, formatTime(e.startMs),
                more = if (on) null else EpgInfoRules.line(e.info) ?: s.minutes(((e.endMs - e.startMs) / 60_000).toInt()),
                left = if (on) s.minutesLeft(e.minutesLeft(now)) else null, done = if (on) e.progress(now) else 0f,
                tile = if (!pictures) null else e.info?.image?.let { WheelTile.Picture(it, channel) } ?: WheelTile.Logo(channel),
                signs = listOfNotNull(sign(vm, channel, e, now)), faint = e.endMs <= now,
            )
        }.ifEmpty { listOf(WheelRow("none", s.watch, more = s.noGuideInfo)) }
    }

    fun act() {
        val e = shown.getOrNull(state.at) ?: return actions.guidePlay(channel)
        val t = System.currentTimeMillis()
        when {
            e.isOn(t) -> actions.guidePlay(channel)
            e.startMs > t -> vm.toggleReminder(channel, e)
            vm.canCatchup(channel, e) -> actions.guideCatchup(channel, e)
            else -> vm.showToast(s.noCatchup, NoticeMark.WARNING)
        }
    }

    val focus = remember { FocusRequester() }
    // Gravar um canal com PIN pede-o por cima disto: ao fechar, as teclas voltam para aqui.
    val pin by vm.channelPin.collectAsStateWithLifecycle()
    LaunchedEffect(channel, pin == null, open) { if (pin == null && open) focusWithRetry(focus) }
    val keys = remember { HeldKey() to HeldKey() }
    val back = if (LocalLayoutDirection.current == LayoutDirection.Rtl) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
    val lines = face.motion
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val e = event.nativeKeyEvent
                val down = e.action == KeyEvent.ACTION_DOWN
                when (e.keyCode) {
                    back -> {
                        if (down && e.repeatCount == 0) actions.closeGuide()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (down) state.step(if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1, rows.size, run = e.repeatCount > 0)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> keys.first.on(e, onHold = null) { act() }
                    // Menu (≡) ou a tecla de gravar: gravar → a série → desmarcar (como no guia).
                    KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_MEDIA_RECORD -> keys.second.on(e, onHold = null) {
                        shown.getOrNull(state.at)?.takeIf { it.endMs > System.currentTimeMillis() }?.let { vm.cycleRecording(channel, it) }
                    }
                    else -> false
                }
            }
            .focusRequester(focus)
            .focusable()
            .graphicsLayer {
                val t = face.clock.now
                alpha = lines.guideAlpha(t) * lines.alpha(t)
                translationX = lines.guideX(t) * type.unit * (if (face.state.rtl) -1 else 1)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    ) {
        Wheel(state, rows, type, prefs.showLogos, Modifier.align(Alignment.CenterStart))
        UnderPicture(lines, lines.wordsTop, { 1f }) {
            AtRest({ shown.getOrNull(state.at) }, rest = 60) { e ->
                val day = if (e.isOn(now)) null else dayLabel(s, e.startMs).takeIf { it != s.today }
                val hours = listOfNotNull(day, "${formatTime(e.startMs)} – ${formatTime(e.endMs)}").joinToString(", ")
                UnderWords(type, e.title, listOfNotNull(hours, e.info?.summary?.takeIf { it.isNotBlank() }).joinToString("  ·  "), lines = 4)
            }
        }
    }
}

/** O sinal de um programa: a gravar, com lembrete, ou que se pode ver outra vez. */
private fun sign(vm: AppViewModel, channel: Channel, e: EpgEntry, now: Long) = when {
    e.endMs <= now -> ItvIcons.History.takeIf { vm.canCatchup(channel, e) }
    else -> when (vm.recordMark(channel, e)) {
        AppViewModel.RecordMark.SERIES -> ItvIcons.RecordSeries
        AppViewModel.RecordMark.ONE -> ItvIcons.Record
        AppViewModel.RecordMark.NONE -> ItvIcons.Bell.takeIf { e.startMs > now && vm.hasReminder(channel, e) }
    }
}

/** Quanto do que já passou se mostra (para o catch-up). */
private const val PAST_SHOWN_MS = 6 * 3600_000L
