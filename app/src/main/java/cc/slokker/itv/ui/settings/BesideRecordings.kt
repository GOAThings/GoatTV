package cc.slokker.itv.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.recording.RecordingInfo
import cc.slokker.itv.data.recording.RecordingState
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.player.PanelScale
import cc.slokker.itv.ui.player.airedLine
import cc.slokker.itv.ui.player.recordingLine
import cc.slokker.itv.ui.player.scheduledLine
import cc.slokker.itv.ui.player.sizeLabel
import kotlinx.coroutines.delay

/**
 * As gravações no tema "ao lado da imagem": as que estão a gravar, as marcadas e as gravadas, uma por linha. Faz o mesmo que o painel dos outros temas
 * (RecordingsPanel): OK vê uma, e → (ou manter OK) dá para a parar, apagar ou desmarcar, com uma segunda vez para confirmar. [back]: Voltar sai primeiro das
 * escolhas de uma linha.
 */
@Composable
internal fun BesideRecordings(vm: AppViewModel, back: InnerBack, onPlay: (RecordingInfo) -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val recorded by vm.recordingList.collectAsStateWithLifecycle()
    val schedule by vm.recordingSchedule.collectAsStateWithLifecycle()
    val active by vm.activeRecordings.collectAsStateWithLifecycle()
    val running = active.map { it.info.id }.toSet()
    var confirm by remember { mutableStateOf<String?>(null) }
    var free by remember { mutableStateOf(vm.recordingFreeBytes()) }
    LaunchedEffect(recorded) { free = vm.recordingFreeBytes() }
    // A confirmação sai sozinha se não se carregar outra vez.
    LaunchedEffect(confirm) {
        if (confirm == null) return@LaunchedEffect
        delay(CONFIRM_MS)
        confirm = null
    }

    /** O que uma linha faz além de se ver, com o nome disso. */
    class Extra(val label: String, val act: () -> Unit)

    val extras = HashMap<String, Extra>()
    val about = HashMap<String, String>()
    fun again(key: String) {
        if (confirm == key) {
            confirm = null
            extras[key]?.act?.invoke()
        } else {
            confirm = key
        }
    }

    fun row(key: String, title: String, line: String, playlist: String?, channel: String?, extra: Extra, play: (() -> Unit)?, locked: Boolean = false): Item {
        extras[key] = extra
        about[key] = line
        val ch = vm.channelOf(playlist, channel)
        val options = listOfNotNull(play?.let { "watch" to s.watch }, "extra" to if (confirm == key) s.pressAgainToConfirm else extra.label)
        return Item.Nav(
            key, title, value = line, icon = ItvIcons.Recordings, logo = ch?.logo, showLogo = ch != null,
            choices = Item.Choices(options, null, direct = true) { if (it == "watch") play?.invoke() else again(key) },
            locked = locked,
        ) { play?.invoke() }
    }

    val airedNow by vm.airedNow.collectAsStateWithLifecycle()
    val items = schedule.aired.map { p ->
        row("a:" + p.id, p.title, airedLine(s, p, airedNow), p.playlistId, p.channelKey, Extra(s.cancelRecording) { vm.cancelAired(p.id) }, null)
    } + schedule.recordings.map { r ->
        row("s:" + r.id, r.title, scheduledLine(s, r), r.playlistId, r.channelKey, Extra(if (r.seriesId != null) s.cancelSeries else s.cancelRecording) { r.seriesId?.let(vm::cancelSeries) ?: vm.cancelScheduled(r.id) }, null)
    } + recorded.map { info ->
        val now = info.id in running
        row(
            "r:" + info.id, info.title, listOf(recordingLine(s, info, schedule), sizeLabel(info.bytes)).joinToString(" · "), info.playlistId, info.channelKey,
            Extra(if (now) s.stopRecording else s.recordingDelete) { if (now) vm.stopRecording(info.id) else vm.deleteRecording(info.id) },
            { onPlay(info) }.takeIf { info.state != RecordingState.FAILED }, vm.recordingLocked(info),
        )
    }
    CompositionLocalProvider(LocalInnerBack provides back) {
        PanelScale(prefs.textScale) {
            Box(Modifier.fillMaxSize()) {
                BesideItems(
                    items.ifEmpty { listOf(Item.Info(NONE, s.recordings, "", s.recordingsEmpty, ItvIcons.Recordings)) }, null, rememberBesideLook(prefs), root = true,
                    about = { key -> listOfNotNull(about[key], s.recordingsFree(sizeLabel(free)).takeIf { key != NONE }).joinToString("  ·  ").ifEmpty { null } },
                    onHold = { key -> if (key != NONE) again(key) },
                )
            }
        }
    }
}

private const val NONE = "none"
private const val CONFIRM_MS = 4_000L
