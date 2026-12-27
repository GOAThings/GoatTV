package cc.slokker.itv.ui.player

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.recording.AiredProgramme
import cc.slokker.itv.data.recording.RecordingInfo
import cc.slokker.itv.data.recording.RecordingKeep
import cc.slokker.itv.data.recording.RecordingState
import cc.slokker.itv.data.recording.Schedule
import cc.slokker.itv.data.recording.ScheduledRecording
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.dayLabel
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.common.formatDuration
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.glass.GlassRow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.glass.SectionLabel
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.theme.GoatPalette
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvShapes
import kotlinx.coroutines.delay

/** "12,3 GB", "850 MB". */
internal fun sizeLabel(bytes: Long): String =
    if (bytes >= 1_000_000_000L) "%.1f GB".format(bytes / 1e9) else "${(bytes / 1_000_000L).coerceAtLeast(0)} MB"

/** A linha de baixo de uma gravação: canal, dia e hora, duração e, se for o caso, como acabou. */
internal fun recordingLine(s: Strings, info: RecordingInfo): String {
    val state = when {
        info.recording -> s.recBadge
        info.state == RecordingState.FAILED -> s.recordingStateFailed
        info.state == RecordingState.STOPPED -> s.recordingStateStopped
        else -> null
    }
    return listOfNotNull(info.channelName, "${dayLabel(s, info.fileStartMs)} ${formatTime(info.fileStartMs)}", formatDuration(info.durationMs), state).joinToString(" · ")
}

/** O mesmo e, nos últimos dias dela, quando se apaga sozinha ([schedule]: a definição, ver RecordingKeep). */
internal fun recordingLine(s: Strings, info: RecordingInfo, schedule: Schedule): String {
    val at = RecordingKeep.deletesAt(info, schedule.keepDays, schedule.keepSinceMs)?.takeIf { RecordingKeep.soon(it, System.currentTimeMillis()) }
    return listOfNotNull(recordingLine(s, info), at?.let { s.recordingDeletes(dayLabel(s, it)) }).joinToString(" · ")
}

/** A linha de baixo de uma marcada: canal, dia e hora (e "série"). */
internal fun scheduledLine(s: Strings, r: ScheduledRecording): String =
    listOfNotNull(r.channelName, "${dayLabel(s, r.startMs)} ${formatTime(r.startMs)} – ${formatTime(r.endMs)}", s.recordSeries.takeIf { r.seriesId != null }).joinToString(" · ")

/** A linha de baixo de um programa que já deu, por gravar: canal, dia e hora, quanto já tem e, sem ser [now] o que se está a copiar, porque espera. */
internal fun airedLine(s: Strings, p: AiredProgramme, now: AiredProgramme?): String {
    val live = now?.takeIf { it.id == p.id }
    val percent = (live ?: p).percent
    return listOfNotNull(
        p.channelName, "${dayLabel(s, p.startMs)} ${formatTime(p.startMs)} – ${formatTime(p.endMs)}", "$percent %".takeIf { live != null || percent > 0 }, s.recordingWaits.takeIf { live == null },
    ).joinToString(" · ")
}

/**
 * As gravações na TV: um painel de vidro à esquerda (como a pesquisa) com as que estão a gravar, as marcadas e as
 * gravadas, e o espaço livre. OK vê uma gravação; manter OK (ou Menu) pára, apaga ou desmarca, com uma segunda vez para
 * confirmar (como os outros "carregue outra vez" das Definições).
 */
@Composable
internal fun RecordingsPanel(vm: AppViewModel, width: Dp, onPlay: (RecordingInfo) -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val list by vm.recordingList.collectAsStateWithLifecycle()
    val schedule by vm.recordingSchedule.collectAsStateWithLifecycle()
    val active by vm.activeRecordings.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<String?>(null) }
    var free by remember { mutableStateOf(vm.recordingFreeBytes()) }
    LaunchedEffect(list) { free = vm.recordingFreeBytes() }
    val first = remember { FocusRequester() }
    val activeIds = active.map { it.info.id }.toSet()
    val recorded = list
    val scheduled = schedule.recordings
    val aired = schedule.aired
    val airedNow by vm.airedNow.collectAsStateWithLifecycle()
    val nothing = recorded.isEmpty() && scheduled.isEmpty() && aired.isEmpty()
    LaunchedEffect(nothing) { focusWithRetry(first) }

    fun longPress(key: String, action: () -> Unit) {
        if (confirm == key) {
            confirm = null
            action()
        } else {
            confirm = key
        }
    }

    Column(
        modifier
            .padding(start = 24.dp, top = 24.dp, bottom = 24.dp)
            .width(width)
            .fillMaxHeight()
            .glass(ItvShapes.Side.Panel)
            .padding(horizontal = 12.dp, vertical = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
            Text(s.recordings, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Text(s.recordingsFree(sizeLabel(free)), color = ItvColors.TextDim, style = MaterialTheme.typography.labelMedium)
        }
        if (nothing) {
            Text(s.recordingsEmpty, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp))
            // Algo com foco, para o Voltar e as teclas continuarem a funcionar aqui.
            GlassRow(onClick = {}, title = s.recordings, modifier = Modifier.focusRequester(first))
            return@Column
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            if (scheduled.isNotEmpty() || aired.isNotEmpty()) item(key = "h:s") { SectionLabel(s.recordingsScheduled) }
            items(aired, key = { "a:" + it.id }) { p ->
                val key = "a:" + p.id
                val cancel = { vm.cancelAired(p.id) }
                GlassRow(
                    onClick = { confirm = null },
                    onLongClick = { longPress(key, cancel) },
                    leading = { Icon(ItvIcons.Record, contentDescription = null, modifier = Modifier.padding(end = 10.dp).size(16.dp), tint = GoatPalette.Live) },
                    title = p.title,
                    subtitle = if (confirm == key) s.pressAgainToConfirm else airedLine(s, p, airedNow),
                    trailing = { Text(s.cancelRecording, color = LocalContentColor.current.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.then(if (p == aired.first()) Modifier.focusRequester(first) else Modifier).menuKey { longPress(key, cancel) },
                )
            }
            items(scheduled, key = { "s:" + it.id }) { r ->
                val key = "s:" + r.id
                val cancel = { r.seriesId?.let(vm::cancelSeries) ?: vm.cancelScheduled(r.id) }
                GlassRow(
                    onClick = { confirm = null },
                    onLongClick = { longPress(key, cancel) },
                    leading = { Icon(if (r.seriesId != null) ItvIcons.RecordSeries else ItvIcons.Record, contentDescription = null, modifier = Modifier.padding(end = 10.dp).size(16.dp), tint = GoatPalette.Live) },
                    title = r.title,
                    subtitle = if (confirm == key) s.pressAgainToConfirm else scheduledLine(s, r),
                    trailing = { Text(if (r.seriesId != null) s.cancelSeries else s.cancelRecording, color = LocalContentColor.current.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.then(if (aired.isEmpty() && r == scheduled.first()) Modifier.focusRequester(first) else Modifier).menuKey { longPress(key, cancel) },
                )
            }
            if (recorded.isNotEmpty()) item(key = "h:r") { SectionLabel(s.recordingsRecorded) }
            items(recorded, key = { "r:" + it.id }) { info ->
                val key = "r:" + info.id
                val running = info.id in activeIds
                GlassRow(
                    onClick = {
                        confirm = null
                        if (info.state != RecordingState.FAILED) onPlay(info)
                    },
                    onLongClick = { longPress(key) { if (running) vm.stopRecording(info.id) else vm.deleteRecording(info.id) } },
                    leading = if (running) {
                        { Box(Modifier.padding(end = 10.dp).size(10.dp).clip(CircleShape).background(GoatPalette.Live)) }
                    } else {
                        null
                    },
                    title = info.title,
                    subtitle = if (confirm == key) s.pressAgainToConfirm else recordingLine(s, info, schedule),
                    trailing = {
                        // De um canal com PIN: o cadeado, como na lista de canais.
                        if (vm.recordingLocked(info)) Icon(ItvIcons.Lock, null, modifier = Modifier.size(14.dp), tint = LocalContentColor.current.copy(alpha = 0.75f))
                        Text(if (running) s.stopRecording else sizeLabel(info.bytes), color = LocalContentColor.current.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
                    },
                    modifier = Modifier
                        .then(if (scheduled.isEmpty() && aired.isEmpty() && info == recorded.first()) Modifier.focusRequester(first) else Modifier)
                        .menuKey { longPress(key) { if (running) vm.stopRecording(info.id) else vm.deleteRecording(info.id) } },
                )
            }
        }
    }
    // A confirmação sai sozinha se não se carregar outra vez.
    LaunchedEffect(confirm) {
        if (confirm == null) return@LaunchedEffect
        delay(CONFIRM_MS)
        confirm = null
    }
}

/** A tecla Menu (≡) do comando faz o mesmo que manter OK. */
private fun Modifier.menuKey(action: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    val menu = e.key.nativeKeyCode == AndroidKeyEvent.KEYCODE_MENU
    if (menu && e.type == KeyEventType.KeyUp) action()
    menu
}

private const val CONFIRM_MS = 4_000L
