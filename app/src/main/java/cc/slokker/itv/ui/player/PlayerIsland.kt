package cc.slokker.itv.ui.player

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.common.rememberEpg
import android.os.SystemClock
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Reminder
import cc.slokker.itv.data.at
import cc.slokker.itv.data.recording.RecordingInfo
import cc.slokker.itv.data.recording.RecordingPlan
import cc.slokker.itv.data.recording.ScheduledRecording
import cc.slokker.itv.playback.IdleWatch
import cc.slokker.itv.playback.Island
import cc.slokker.itv.playback.IslandKind
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatDuration
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.island.IslandButton
import cc.slokker.itv.ui.island.IslandCard
import cc.slokker.itv.ui.island.IslandColors
import cc.slokker.itv.ui.island.IslandEnd
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.island.IslandPart
import cc.slokker.itv.ui.island.IslandSmall
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.data.AppRelease
import cc.slokker.itv.ui.UpdateState
import kotlinx.coroutines.delay

/*
 * O que o leitor da TV diz na ilha dos avisos. Cada coisa tem o seu composable: o que muda de segundo a segundo (uma contagem, o que falta)
 * não refaz o ecrã do leitor.
 */

/** Uma coisa que dura enquanto [part] não for null; [kind] diz a importância dela. */
@Composable
private fun Lasting(island: IslandHost, key: String, part: IslandPart?, kind: IslandKind) {
    val shown = remember(key) { booleanArrayOf(false) }
    LaunchedEffect(key, part) {
        when {
            part == null -> island.finish(key)
            shown[0] -> island.update(part)
            else -> island.put(part, kind)
        }
        shown[0] = part != null
    }
    DisposableEffect(island, key) { onDispose { island.finish(key) } }
}

private const val CONNECTION = "connection"

/** O que se dizia da ligação, e de que canal. */
private class Connecting(val channel: String, val dropped: Boolean, val backup: Boolean, val part: IslandPart)

/**
 * A abrir o canal, a tentar outra fonte dele, ou a voltar a ligar depois de cair. Quando abre, o anel fecha-se; quando volta, fica o visto
 * um instante. Com um erro ([ChannelPlayback.failure]) sai: o cartão grande explica. [hidden]: por trás de outro ecrã (o guia).
 */
@Composable
internal fun ConnectionNotice(
    island: IslandHost, channel: Channel, playback: ChannelPlayback, connecting: Boolean, hidden: Boolean,
    /** É a [ZapNotice] que diz que o canal está a abrir. */
    told: Boolean = false,
) {
    val s = LocalStrings.current
    val dropped = playback.wasPlaying
    val backup = playback.onBackup?.takeIf { !dropped }
    val part = if (!connecting || hidden || told && !dropped && backup == null) null else when {
        dropped -> IslandPart(
            CONNECTION, s.reconnecting.bare(), if (playback.reconnects > 0) s.reconnectAttempt(channel.name, playback.reconnects) else channel.name, channel,
            end = if (playback.nextTryAt > 0 && playback.retryDelayMs > 0) IslandEnd.Countdown(playback.nextTryAt, playback.retryDelayMs, IslandColors.Amber) else IslandEnd.Turning(IslandColors.Amber),
        )
        backup != null -> IslandPart(
            CONNECTION, s.backupConnecting.bare(), s.backupConnectingTo(backup.label, backup.position, backup.total), channel, end = IslandEnd.Turning(IslandColors.Blue),
        )
        else -> IslandPart(CONNECTION, channel.name, s.tuning.bare(), channel, end = IslandEnd.Turning(Color.White))
    }
    val before = remember { arrayOfNulls<Connecting>(1) }
    val opened = !hidden && playback.failure == null
    LaunchedEffect(channel.key, part) {
        val was = before[0]
        if (part != null) {
            val same = was != null && was.channel == channel.key && was.dropped == dropped && was.backup == (backup != null)
            if (same) island.update(part) else island.put(part, if (dropped) IslandKind.RECONNECTING else IslandKind.TUNING)
            before[0] = Connecting(channel.key, dropped, backup != null, part)
            return@LaunchedEffect
        }
        before[0] = null
        when {
            was == null || !opened || was.channel != channel.key -> island.finish(CONNECTION)
            was.dropped -> island.finish(CONNECTION, Island.BACK_MS, IslandPart(CONNECTION, s.backOn, channel.name, channel, end = IslandEnd.Mark(ItvIcons.Check, IslandColors.Green)))
            else -> island.finish(CONNECTION, Island.OPENED_MS, was.part.copy(end = (was.part.end as? IslandEnd.Turning)?.copy(closed = true)))
        }
    }
    DisposableEffect(island) { onDispose { island.finish(CONNECTION) } }
}

/** O número que se está a escrever, com o canal que lhe corresponde e o que lá está a dar. */
@Composable
internal fun NumberNotice(island: IslandHost, number: String, vm: AppViewModel) {
    LaunchedEffect(number) {
        if (number.isEmpty()) {
            // Fica até o canal começar a abrir: a ilha passa de um para o outro sem fechar.
            island.finish(NUMBER, stay = 900)
            return@LaunchedEffect
        }
        val channel = number.toIntOrNull()?.let(vm::channelByNumber)
        val programme = channel?.let { vm.cachedEpg(it).at(System.currentTimeMillis())?.title }
        island.put(IslandPart(NUMBER, channel?.name ?: "—", programme, channel, digits = number), IslandKind.NUMBER)
    }
    DisposableEffect(island) { onDispose { island.finish(NUMBER) } }
}

private const val NUMBER = "number"

/** Mudar de canal a gravar, ou atrás do direto: só com resposta. */
@Composable
internal fun SwitchNotice(island: IslandHost, vm: AppViewModel, current: Channel, recording: RecordingInfo?, behind: () -> Long) {
    val s = LocalStrings.current
    val prompt by vm.switchPrompt.collectAsStateWithLifecycle()
    val part = prompt?.let { p ->
        remember(p, recording?.id, s) {
            val answer = { stop: Boolean -> vm.answerSwitch(stop) }
            if (p.live) IslandPart(
                "switch", s.behindSwitchTitle, "${current.name} · ${behindLabel(behind())}", current, end = IslandEnd.Mark(ItvIcons.Pause, IslandColors.Blue), hides = IslandSmall.BEHIND,
                card = IslandCard(s.behindSwitchText, buttons = listOf(IslandButton(s.behindSwitchGo) { answer(true) }, IslandButton(s.behindSwitchStay) { answer(false) }), onBack = { answer(false) }, modal = true),
            ) else IslandPart(
                "switch", recording?.title ?: p.title, s.recordingPill, recording?.let { vm.channelOf(it.playlistId, it.channelKey) } ?: current,
                end = IslandEnd.Mark(ItvIcons.RecordRing, IslandColors.Red), hides = IslandSmall.RECORDING,
                card = IslandCard(s.recordingSwitchText, buttons = listOf(IslandButton(s.recordingStopAndSwitch) { answer(true) }, IslandButton(s.recordingKeep) { answer(false) }), onBack = { answer(false) }, modal = true),
            )
        }
    }
    Lasting(island, "switch", part, IslandKind.QUESTION)
}

/** Uma gravação marcada noutro canal quase a começar: sem resposta, muda-se sozinho. */
@Composable
internal fun PlannedRecordingNotice(island: IslandHost, vm: AppViewModel, recording: ScheduledRecording?, beforeMin: Int, afterMin: Int) {
    val s = LocalStrings.current
    val left by produceState(0, recording?.id) {
        val from = recording?.let { RecordingPlan.window(it, beforeMin, afterMin).fromMs } ?: return@produceState
        while (true) {
            val ms = from - System.currentTimeMillis()
            value = ((ms + 999) / 1000).toInt().coerceAtLeast(0)
            delay(toNextSecond(ms))
        }
    }
    val part = recording?.let { r ->
        val end = remember(r.id) {
            val from = RecordingPlan.window(r, beforeMin, afterMin).fromMs
            IslandEnd.Countdown(SystemClock.elapsedRealtime() + from - System.currentTimeMillis(), RecordingPlan.PROMPT_LEAD_MS, IslandColors.Red)
        }
        val answer = { yes: Boolean -> vm.answerRecordingPrompt(r.id, switch = yes) }
        val buttons = remember(r.id, s) { listOf(IslandButton(s.recordingSwitchTo(r.channelName)) { answer(true) }, IslandButton(s.recordingSkip) { answer(false) }) }
        IslandPart(
            "planned", r.title, s.recordingSoon(r.channelName), vm.channelOf(r.playlistId, r.channelKey), ItvIcons.RecordRing, IslandColors.Red, end = end,
            card = remember(r.id, left, s) { IslandCard(s.recordingSwitchingIn(left), buttons = buttons, onBack = { answer(false) }) },
        )
    }
    Lasting(island, "planned", part, IslandKind.QUESTION)
}

/** O temporizador quase no fim ([at]: quando acaba): qualquer tecla desliga-o. */
@Composable
internal fun SleepNotice(island: IslandHost, seconds: State<Int?>, at: Long?) {
    val s = LocalStrings.current
    val left = seconds.value
    val part = left?.takeIf { at != null }?.let {
        val end = remember(at) { IslandEnd.Countdown(SystemClock.elapsedRealtime() + at!! - System.currentTimeMillis(), 60_000, IslandColors.Violet) }
        IslandPart("sleepSoon", s.sleepSoon(it), "OK · ${s.keepWatching.asLabel(s)}", icon = ItvIcons.Sleep, iconColor = IslandColors.Violet, end = end, hides = IslandSmall.SLEEP)
    }
    Lasting(island, "sleepSoon", part, IslandKind.QUESTION)
}

/** "Ainda estás a ver?": qualquer tecla responde (trata disso o MainActivity). */
@Composable
internal fun StillWatchingNotice(island: IslandHost, vm: AppViewModel) {
    val s = LocalStrings.current
    val phase by vm.idlePhase.collectAsStateWithLifecycle()
    val left by vm.idleSecondsLeft.collectAsStateWithLifecycle()
    val part = if (phase != IdleWatch.PROMPT) null else {
        val button = remember(s) { listOf(IslandButton(s.idleKeep) { vm.noteInput() }) }
        IslandPart(
            "idle", s.idlePromptTitle, icon = ItvIcons.Tv, iconColor = IslandColors.Blue,
            card = remember(left, s) { IslandCard(s.idlePromptSub(left), buttons = button, modal = true) },
        )
    }
    Lasting(island, "idle", part, IslandKind.QUESTION)
}

/** Um programa com lembrete vai começar; com a definição de mudar sozinho, conta até lá. */
@Composable
internal fun ReminderNotice(island: IslandHost, vm: AppViewModel, reminder: Reminder?, switchIn: State<Int?>, onWatch: (Reminder) -> Unit, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val left = switchIn.value
    val part = reminder?.let { r ->
        val buttons = remember(r, s) { listOf(IslandButton(s.watch) { onWatch(r) }, IslandButton(s.dismiss.asLabel(s), onDismiss)) }
        IslandPart(
            "due", r.title, "${s.startingNow} · ${r.channelName} · ${formatTime(r.startMs)}", vm.channelOf(r.playlistId, r.channelKey), ItvIcons.Bell, IslandColors.Blue,
            end = IslandEnd.Mark(ItvIcons.Bell, IslandColors.Blue).takeIf { vm.channelOf(r.playlistId, r.channelKey) != null },
            card = remember(r, left, s) { IslandCard(left?.let(s::recordingSwitchingIn), buttons = buttons, onBack = onDismiss) },
        )
    }
    Lasting(island, "due", part, IslandKind.REMINDER)
}

/** "Este canal está sempre a parar": a causa, com os números, e o que experimentar. */
@Composable
internal fun NetHintNotice(island: IslandHost, monitor: NetMonitor, shown: Boolean, actions: @Composable () -> List<IslandButton>, onClose: () -> Unit) {
    val s = LocalStrings.current
    val part = if (!shown) null else {
        val st by monitor.state.collectAsStateWithLifecycle()
        val text = if (st.verdict == NetVerdict.SLOW && st.gettingKbps != null && st.needsKbps != null) {
            s.netHintSlow(st.stops, mbps(st.gettingKbps!!), mbps(st.needsKbps!!))
        } else {
            s.netHintGaps(st.stops)
        }
        val buttons = actions()
        IslandPart(
            "netHint", s.netHintTitle, icon = ItvIcons.Warning, iconColor = IslandColors.Amber,
            card = remember(text, buttons.map { it.label }) { IslandCard(text, buttons = buttons, onBack = onClose) },
        )
    }
    Lasting(island, "netHint", part, IslandKind.CARD)
}

/**
 * Há uma versão nova: até três novidades, e instala-se mantendo OK carregado ([hold], 0 a 1), sem tirar as teclas a ninguém; sai sozinho
 * ([hidesIn] segundos). A descarregar ou a instalar, diz isso.
 */
@Composable
internal fun UpdateNotice(island: IslandHost, release: AppRelease?, state: UpdateState, hold: () -> Float, hidesIn: State<Int>) {
    val s = LocalStrings.current
    val part = release?.let { r ->
        val points = remember(r) { releaseHighlights(r.notes) }
        val busy = when (state) {
            is UpdateState.Downloading -> s.downloading((state.progress * 100).toInt())
            is UpdateState.Installing -> s.installing
            else -> null
        }
        val button = remember(s) { listOf(IslandButton(s.updateHoldOk) {}) }
        IslandPart(
            "update", s.updateWhatsNew(r.version), if (busy == null) "${s.updateReadyLabel} · ${s.updateHidesIn(hidesIn.value)}" else s.updateReadyLabel,
            icon = ItvIcons.Update, iconColor = IslandColors.Blue, end = if (busy != null) IslandEnd.Turning(IslandColors.Blue) else null,
            card = remember(r, busy, s) { IslandCard(busy, points, if (busy == null) button else emptyList(), hold = hold) },
        )
    }
    Lasting(island, "update", part, IslandKind.UPDATE)
}

/**
 * As pequenas: a gravar (há quanto tempo), o temporizador (quanto falta), e onde se está quando não se está em direto. [hidden]: no guia de
 * ecrã inteiro ficavam em cima dos grupos.
 */
@Composable
internal fun SmallNotices(island: IslandHost, recording: RecordingInfo?, sleepAt: Long?, archive: String?, paused: Boolean, behind: (() -> Long)?, hidden: Boolean) {
    val s = LocalStrings.current
    SideEffect {
        island.small = if (hidden) emptyList() else listOfNotNull(
            archive?.let { label -> IslandSmall(IslandSmall.BEHIND, if (paused) ItvIcons.Pause else ItvIcons.History, Color.White, label) { label } }
                ?: behind?.let { ms -> IslandSmall(IslandSmall.BEHIND, if (paused) ItvIcons.Pause else ItvIcons.History, Color.White, null) { behindLabel(ms()) } },
            recording?.let { r -> IslandSmall(IslandSmall.RECORDING, null, RecDot, r.id) { formatDuration(System.currentTimeMillis() - r.fileStartMs) } },
            sleepAt?.let { at ->
                IslandSmall(IslandSmall.SLEEP, ItvIcons.Sleep, IslandColors.Violet, at) { s.minutes(((at - System.currentTimeMillis() + 59_999) / 60_000).toInt().coerceAtLeast(0)) }
            },
        )
    }
    DisposableEffect(island) { onDispose { island.small = emptyList() } }
}

private val RecDot = Color(0xFFFF453A)

/** "A sintonizar" sem as reticências: a ilha tem o anel. */
private fun String.bare() = trimEnd('…', '.')

/** Um texto das teclas ("ignorar") como o de um botão ("Ignorar"). */
private fun String.asLabel(s: Strings) = replaceFirstChar { if (it.isLowerCase()) it.titlecase(s.locale) else it.toString() }

/**
 * As teclas de um cartão da ilha: as setas escolhem (↑ ↓ só quando os botões não cabem numa linha), OK faz, Voltar fecha. Só conta o que
 * se carregou já com ele à vista: o OK de abrir um canal não responde ao lembrete que apareceu entretanto.
 */
internal class IslandKeys(private val island: IslandHost) {
    private var pressed: Pair<String, Int>? = null

    /** true: a tecla é do cartão. */
    fun onKey(down: Boolean, code: Int, ok: Boolean, repeat: Int, rtl: Boolean): Boolean {
        val part = island.big ?: return false
        val card = part.card ?: return false
        val back = code == AndroidKeyEvent.KEYCODE_BACK
        val dx = when (code) {
            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> -1
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> 1
            else -> 0
        } * if (rtl) -1 else 1
        val dy = when (code) {
            AndroidKeyEvent.KEYCODE_DPAD_UP -> -1
            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> 0
        }
        if (dx != 0 || dy != 0) {
            val to = island.next(dx, dy)
            if (to < 0) return dx != 0 || card.modal || island.stacked
            if (down) island.choice = to
            return true
        }
        if (!ok && !back) return card.modal
        if (down) {
            if (repeat == 0) pressed = part.key to code
            return true
        }
        val mine = pressed == part.key to code
        pressed = null
        if (!mine) return card.modal
        if (back) card.onBack() else card.buttons.getOrNull(island.choice)?.onClick?.invoke()
        return true
    }
}

/**
 * Com uma das listas novas, é a ilha que diz para que canal se mudou (e não o texto do canto): o canal e o que lá está a dar, logo que se muda,
 * também quando a gota da lista pousa nela. O anel só aparece se ele demorar mesmo a abrir. A linha sai ao fim do tempo de sempre ([stayMs]),
 * contado de quando ele abre. Sem guia, "a sintonizar" até lá. [token] muda cada vez que se quer dizer outra vez.
 */
@Composable
internal fun ZapNotice(
    island: IslandHost, vm: AppViewModel, channel: Channel, playback: ChannelPlayback, connecting: Boolean, shown: Boolean, token: Int, stayMs: Long,
) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val now = rememberNow()
    val programme = rememberEpg(channel, vm::cachedEpg, vm::epgFor).at(now)?.title
    // Uma fonte de reserva, ou o canal a voltar, já têm as palavras delas.
    val other = playback.onBackup != null
    val opening = connecting && !playback.wasPlaying && !other
    var ring by remember { mutableStateOf<IslandEnd.Turning?>(null) }
    LaunchedEffect(channel.key, token, opening) {
        if (opening) {
            ring = null
            delay(SLOW_MS)
            ring = IslandEnd.Turning(Color.White)
        } else ring?.let {
            ring = it.copy(closed = true)
            delay(RING_OUT_MS)
            ring = null
        }
    }
    val part = IslandPart(
        ZAP, channel.name, lead = channel.num.takeIf { prefs.showNumbers && it > 0 }?.toString(), sub = programme ?: s.tuning.bare().takeIf { opening }, channel = channel, end = ring,
    )
    val latest by rememberUpdatedState(part)
    val busy by rememberUpdatedState(opening)
    val stay by rememberUpdatedState(if (other) 0L else stayMs)
    LaunchedEffect(channel.key, token, shown) {
        if (!shown) return@LaunchedEffect island.finish(ZAP)
        island.atOnce()
        island.put(latest, IslandKind.TUNING)
        // (Logo a seguir a mudar, o player ainda não sabe que vai abrir outro.)
        snapshotFlow { busy }.collect { if (it) island.put(latest, IslandKind.TUNING) else island.finish(ZAP, stay) }
    }
    LaunchedEffect(part) { island.update(part) }
    DisposableEffect(island) { onDispose { island.finish(ZAP) } }
}

private const val ZAP = "zap"

/** Até aqui abrir um canal é normal, e o anel nem aparece; e quanto ele fica cheio depois de o canal abrir. */
private const val SLOW_MS = 900L
private const val RING_OUT_MS = 500L
