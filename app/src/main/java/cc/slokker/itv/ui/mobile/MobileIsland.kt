package cc.slokker.itv.ui.mobile

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.recording.RecordingState
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Reminder
import cc.slokker.itv.playback.IdleWatch
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.UpdateState
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.IslandColors
import cc.slokker.itv.ui.island.IslandFit
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.island.IslandLayer
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.morph.ChannelTrouble
import cc.slokker.itv.ui.morph.MiddleNotice
import cc.slokker.itv.ui.morph.PopupButton
import cc.slokker.itv.ui.morph.UpdateIsland
import cc.slokker.itv.ui.player.AiredNotice
import cc.slokker.itv.ui.player.ConnectionNotice
import cc.slokker.itv.ui.player.PlannedRecordingNotice
import cc.slokker.itv.ui.player.ReminderNotice
import cc.slokker.itv.ui.player.SleepNotice
import cc.slokker.itv.ui.player.SmallNotices
import cc.slokker.itv.ui.player.SwitchNotice
import cc.slokker.itv.ui.tablet.LocalDesktop

/** A ilha dos avisos no telemóvel, nos tablets e nos computadores: a mesma da TV, logo por baixo da barra do sistema, com botões para o dedo e o rato. */
@Composable
internal fun TouchIsland(host: IslandHost, logos: Boolean) {
    val density = LocalDensity.current
    val window = LocalConfiguration.current.screenWidthDp
    val narrow = window < NARROW
    // (Num computador os menus são mais pequenos do que num tablet: aqui o texto fica do tamanho do deles.)
    val size = if (LocalDesktop.current != null) 1.1f else if (narrow) 0.92f else 1f
    val above = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    CompositionLocalProvider(LocalDensity provides Density(density.density * size, density.fontScale)) {
        // Num telemóvel ao alto, uma linha deixa ver os botões nas pontas do vídeo.
        val line = if (narrow) (window - 2 * CORNER_BUTTON) / size else 560f
        IslandLayer(host, logos, fit = IslandFit(top = above / size + 8.dp, side = 12.dp, line = line.dp, touch = true))
    }
}

/**
 * O que se diz na ilha com o canal [current], além dos avisos curtos (AppViewModel.notices): a abrir ou a voltar a ligar, as perguntas das
 * gravações, os lembretes e o temporizador. [watching]: o canal está em grande; noutra página a ligação dele não interessa. [several]: com
 * outros ao lado, cada um diz no sítio dele que está a abrir. [trouble]: o que se pode fazer quando ele não abre. [onSwitched]: uma das
 * respostas mudou de canal.
 */
@Composable
internal fun MobileNotices(
    vm: AppViewModel, current: Channel, playback: MobilePlayback, watching: Boolean, several: Boolean, trouble: ChannelTrouble, sleepLeft: State<Int?>,
    reminder: Reminder?, reminderIn: Int?, onReminder: (Reminder, watch: Boolean) -> Unit, onSwitched: () -> Unit, onMinimize: (() -> Unit)? = null,
) {
    val island = LocalIsland.current ?: return
    val s = LocalStrings.current
    val prompt by vm.recordingPrompt.collectAsStateWithLifecycle()
    val plan by vm.recordingSchedule.collectAsStateWithLifecycle()
    val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
    val sleepAt by vm.sleepAt.collectAsStateWithLifecycle()
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val recording = recordings.firstOrNull()?.info
    val ts = playback.timeshift
    val opening = !playback.ready || playback.reconnects > 0
    ConnectionNotice(island, playback.shown.channel, playback.core, connecting = opening && playback.failure == null && !ts.shifted, hidden = !watching || several, trouble)
    SwitchNotice(island, vm, current, recording, onSwitched) { ts.behindMs }
    AiredNotice(island, vm, say = !watching)
    PlannedRecordingNotice(island, vm, prompt, plan.paddingBeforeMin, plan.paddingAfterMin, onSwitched)
    SleepNotice(island, sleepLeft, sleepAt) { vm.setSleepTimer(null) }
    StillWatching(vm, watching, onBack = onMinimize, onMinimize = onMinimize) { playback.core.onStart() }
    ReminderNotice(
        island, vm, reminder, rememberUpdatedState(reminderIn), onWatch = { onReminder(it, true) }, onDismiss = { reminder?.let { onReminder(it, false) } },
    )
    val running = playback.ready && playback.failure == null
    SmallNotices(
        island, recording, sleepAt, archive = catchup?.takeIf { running }?.let { if (it.recording != null) s.recordingsRecorded else s.catchupLabel },
        paused = !playback.playing, behind = if (catchup == null && ts.shifted && running) ({ ts.behindMs }) else null, hidden = !watching,
    )
    LaunchedEffect(current.key, watching, playback.playing) { island.stir() }
}

/**
 * "Ainda estás a ver?" e, sem resposta, parado até se dizer que sim ([onWatchAgain]). [onBack]: o Voltar, já com ele parado. Parado para gravar um
 * programa que já deu, só se diz no lugar do canal ([watching]), que se pode minimizar ([onMinimize]) para se andar pela app enquanto grava.
 */
@Composable
internal fun StillWatching(vm: AppViewModel, watching: Boolean = true, onBack: (() -> Unit)? = null, onMinimize: (() -> Unit)? = null, onWatchAgain: () -> Unit) {
    val s = LocalStrings.current
    val phase by vm.idlePhase.collectAsStateWithLifecycle()
    when (phase) {
        IdleWatch.PROMPT -> {
            val left by vm.idleSecondsLeft.collectAsStateWithLifecycle()
            MiddleNotice(
                "idle", s.idlePromptTitle, ItvIcons.Tv, IslandColors.Blue, listOf(PopupButton(s.idleKeep) { vm.noteInput() }), listOf(s.idlePromptSub(left)), shade = 0.4f, onBack = { vm.noteInput() },
            )
        }
        IdleWatch.STOPPED -> {
            val again = PopupButton(s.idleWatchAgain) {
                vm.idleWatchAgain()
                onWatchAgain()
            }
            val held by vm.airedHold.collectAsStateWithLifecycle()
            val hold = held
            if (hold == null) MiddleNotice("stopped", s.idleStoppedTitle, ItvIcons.Sleep, IslandColors.Violet, listOf(again), shade = 0.95f, onBack = onBack.takeIf { onMinimize == null })
            else if (watching) {
                // Parou-se para gravar um programa que já deu: quanto falta e, no fim, que já está.
                val schedule by vm.recordingSchedule.collectAsStateWithLifecycle()
                val list by vm.recordingList.collectAsStateWithLifecycle()
                val now by vm.airedNow.collectAsStateWithLifecycle()
                val left = now?.takeIf { it.id == hold } ?: schedule.aired.firstOrNull { it.id == hold }
                val saved = list.firstOrNull { it.id == hold }
                val title = left?.let { s.recordingNow(it.title) } ?: saved?.takeIf { it.state != RecordingState.FAILED }?.let { s.recordingSaved(it.title) } ?: s.recordingStoppedConnection
                val buttons = listOf(again) + listOfNotNull(onMinimize?.let { PopupButton(s.minimizePlayer, it) })
                key(left != null) {
                    if (left != null) MiddleNotice("airedHold", title, ItvIcons.Record, IslandColors.Red, buttons, listOf("${left.percent} %"), shade = 0.95f, onBack = onBack)
                    else MiddleNotice("airedSaved", title, ItvIcons.Check, IslandColors.Green, buttons, shade = 0.95f, onBack = onBack)
                }
            }
        }
    }
}

/** Uma versão nova (ver [UpdateIsland]). */
@Composable
internal fun MobileUpdateNotice(vm: AppViewModel) {
    val island = LocalIsland.current ?: return
    val notice by vm.updateNotice.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val shown = update is UpdateState.Available || update is UpdateState.Downloading || update is UpdateState.Ready || update is UpdateState.Installing
    // Falhou a descarregar: o erro fica nas Definições → Atualizar.
    LaunchedEffect(update) { if (update is UpdateState.Failed) vm.dismissUpdateNotice() }
    UpdateIsland(island, notice.takeIf { shown }, update, onLoad = { vm.installUpdate(ask = true) }, onInstall = { vm.installUpdate() }, onLater = { vm.dismissUpdateNotice() })
}

/** Até esta largura (dp) é um telemóvel ao alto; e quanto ocupa um botão numa ponta do vídeo. */
private const val NARROW = 600
private const val CORNER_BUTTON = 52
