package cc.slokker.itv.ui.player

import androidx.compose.runtime.derivedStateOf
import cc.slokker.itv.ui.morph.UpdateIsland
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import cc.slokker.itv.ui.morph.PopupTyping
import cc.slokker.itv.ui.morph.BehindFailure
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
import cc.slokker.itv.playback.Island
import cc.slokker.itv.playback.IslandKind
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatDuration
import cc.slokker.itv.ui.common.dayLabel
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
import cc.slokker.itv.ui.UpdateState
import cc.slokker.itv.ui.island.IslandSpring
import cc.slokker.itv.ui.morph.ChannelTrouble
import cc.slokker.itv.ui.morph.FAILED
import cc.slokker.itv.ui.morph.FailedCard
import cc.slokker.itv.ui.morph.ROUTE
import cc.slokker.itv.ui.morph.RouteShow
import cc.slokker.itv.ui.morph.failedPanel
import cc.slokker.itv.ui.morph.routePanel
import cc.slokker.itv.ui.player.engine.BackupOrigin
import kotlinx.coroutines.delay

/*
 * O que o leitor da TV diz na ilha dos avisos. Cada coisa tem o seu composable: o que muda de segundo a segundo (uma contagem, o que falta)
 * não refaz o ecrã do leitor.
 */

/** Uma coisa que dura enquanto [part] não for null; [kind] diz a importância dela. */
@Composable
internal fun Lasting(island: IslandHost, key: String, part: IslandPart?, kind: IslandKind) {
    val shown = remember(key) { arrayOfNulls<IslandKind>(1) }
    LaunchedEffect(key, part, kind) {
        when {
            part == null -> island.finish(key)
            shown[0] == kind -> island.update(part)
            else -> island.put(part, kind)
        }
        shown[0] = kind.takeIf { part != null }
    }
    DisposableEffect(island, key) { onDispose { island.finish(key) } }
}

internal const val CONNECTION = "connection"

/** O que se dizia da ligação, e de que canal. */
private class Connecting(val channel: String, val kind: IslandKind, val backup: Boolean, val part: IslandPart)

/**
 * A abrir o canal, a tentar outra fonte dele, ou a voltar a ligar depois de cair. Quando abre, o anel fecha-se; quando volta, fica o visto
 * um instante. Com um erro ([ChannelPlayback.failure]) a ilha desce para o meio da imagem e explica, e à procura de outra fonte mostra o caminho
 * ([trouble]: o que se pode fazer; null: sai, e é outro cartão que o diz). [hidden]: por trás de outro ecrã (o guia).
 */
@Composable
internal fun ConnectionNotice(
    island: IslandHost, channel: Channel, playback: ChannelPlayback, connecting: Boolean, hidden: Boolean, trouble: ChannelTrouble? = null,
    /** É a [ZapNotice] que diz que o canal está a abrir. */
    told: Boolean = false,
) {
    val s = LocalStrings.current
    val dropped = playback.wasPlaying
    val backup = playback.onBackup?.takeIf { !dropped }
    // (Logo a seguir a mudar, o player ainda tem o canal de antes: nem o erro dele nem a imagem dele são deste.)
    val mine = playback.request?.let { it.backup?.main ?: it }?.channel?.key == channel.key
    val failed = if (trouble == null || hidden || !mine) null else failedPart(island, channel, playback, trouble)
    if (trouble != null) SideEffect {
        trouble.failing = failed != null
        island.tellsSource = true
    }
    // O caminho de fonte em fonte; e se o canal já tinha estado a dar.
    val show = remember(channel.key) { RouteShow() }
    val played = remember(channel.key) { booleanArrayOf(false) }
    if (playback.ready && mine) played[0] = true
    val kind = if (failed != null) IslandKind.FAILED else if (dropped) IslandKind.RECONNECTING else IslandKind.TUNING
    val part = failed ?: if (!connecting || hidden || told && !dropped && backup == null) null else when {
        dropped -> IslandPart(
            CONNECTION, s.reconnecting.bare(), if (playback.reconnects > 0) s.reconnectAttempt(channel.name, playback.reconnects) else channel.name, channel,
            end = if (playback.nextTryAt > 0 && playback.retryDelayMs > 0) IslandEnd.Countdown(playback.nextTryAt, playback.retryDelayMs, IslandColors.Amber) else IslandEnd.Turning(IslandColors.Amber),
        )
        backup != null && trouble != null && !backup.quiet -> routePart(show, channel, backup, played[0])
        backup != null -> IslandPart(
            CONNECTION, s.backupConnecting.bare(), s.backupConnectingTo(backup.label, backup.position, backup.total), channel, end = IslandEnd.Turning(IslandColors.Blue),
        )
        else -> IslandPart(CONNECTION, channel.name, channel = channel, wait = s.connecting, waiting = true)
    }
    val before = remember { arrayOfNulls<Connecting>(1) }
    val opened = !hidden && playback.failure == null
    LaunchedEffect(channel.key, part) {
        val was = before[0]
        if (part != null) {
            val same = was != null && was.channel == channel.key && was.kind == kind && was.backup == (backup != null)
            if (same) island.update(part) else island.put(part, kind)
            before[0] = Connecting(channel.key, kind, backup != null, part)
            return@LaunchedEffect
        }
        before[0] = null
        val origin = playback.onBackup?.takeIf { trouble != null && !it.quiet }
        when {
            was == null || !opened || was.channel != channel.key -> island.finish(CONNECTION)
            // Abriu de outra fonte: vê-se qual no caminho, e depois numa linha, que leva à lista delas.
            origin != null -> {
                show.follow(origin, on = true, s)
                if (island.big?.form == ROUTE) delay(ON_MS)
                island.finish(
                    CONNECTION, SOURCE_MS,
                    IslandPart(
                        CONNECTION, s.sourceOn(channel.name), show.stops.getOrNull(show.at)?.label, channel, end = IslandEnd.Mark(ItvIcons.Check, IslandColors.Green),
                        spring = IslandSpring(0.48f, 0.82f), onClick = trouble?.onBackup,
                    ),
                )
            }
            was.kind != IslandKind.TUNING -> island.finish(CONNECTION, Island.BACK_MS, IslandPart(CONNECTION, s.backOn, channel.name, channel, end = IslandEnd.Mark(ItvIcons.Check, IslandColors.Green)))
            else -> island.finish(CONNECTION)
        }
    }
    DisposableEffect(island) { onDispose { island.finish(CONNECTION) } }
}

/**
 * O canal não abre: primeiro a linha diz que não há resposta e, daí a um instante, desce para o meio da imagem (ver [failedPanel]). As
 * tentativas que a app faz sozinha não o tiram de lá: só quando o canal abre, ou quando se carrega em "Tentar de novo".
 */
@Composable
private fun failedPart(island: IslandHost, channel: Channel, playback: ChannelPlayback, trouble: ChannelTrouble): IslandPart? {
    val s = LocalStrings.current
    val card = remember(channel.key, playback.picks) { FailedCard() }
    val failure = playback.failure
    if (failure != null) card.failure = failure else if (playback.ready) card.failure = null
    if (card.failure == null) card.folded = false
    card.trying = failure == null
    val stuck = card.failure ?: return null
    var open by remember(card) { mutableStateOf(false) }
    LaunchedEffect(card) {
        delay(if (island.big?.key == CONNECTION) NO_ANSWER_MS else NO_ANSWER_MS + Island.OPEN_MS)
        open = true
    }
    val panel = remember(card, channel, trouble, playback) {
        failedPanel(card, channel, trouble) {
            card.failure = null
            playback.retry()
        }
    }
    val whole = IslandPart(CONNECTION, s.notOpening(channel.name), stuck.explained?.title, channel, panel = panel, spring = IslandSpring(0.56f, 0.80f))
    return if (open && !trouble.busy && !card.folded) whole else IslandPart(CONNECTION, channel.name, s.noAnswer, channel, end = IslandEnd.Mark(ItvIcons.Warning, FAILED), next = whole)
}

/** À procura de outra fonte: primeiro a linha diz o que aconteceu e, daí a um instante, alarga-se com o caminho (ver [routePanel]). */
@Composable
private fun routePart(show: RouteShow, channel: Channel, backup: BackupOrigin, played: Boolean): IslandPart {
    val s = LocalStrings.current
    SideEffect { show.follow(backup, on = false, s) }
    var open by remember(show) { mutableStateOf(false) }
    LaunchedEffect(show) {
        delay(STOPPED_MS)
        open = true
    }
    val panel = remember(show, channel) { routePanel(show, channel) }
    val way = IslandPart(CONNECTION, s.backupConnecting.bare(), show.stops.getOrNull(show.at)?.label, channel, panel = panel, spring = IslandSpring(0.50f, 0.76f))
    return if (open) way else IslandPart(CONNECTION, channel.name, if (played) s.pictureStopped else s.noAnswer, channel, end = IslandEnd.Mark(ItvIcons.Warning, FAILED), next = way)
}

/** Quanto se vê "sem resposta" antes de a ilha descer, e antes de mostrar o caminho. */
private const val NO_ANSWER_MS = 400L
private const val STOPPED_MS = 850L

/** Quanto se vê no caminho a fonte que abriu, e depois a linha que diz qual é. */
private const val ON_MS = 800L
private const val SOURCE_MS = 4_000L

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

/** Mudar de canal a gravar, ou atrás do direto: só com resposta. [onSwitch]: respondeu-se que sim. */
@Composable
internal fun SwitchNotice(island: IslandHost, vm: AppViewModel, current: Channel, recording: RecordingInfo?, onSwitch: () -> Unit = {}, behind: () -> Long) {
    val s = LocalStrings.current
    val prompt by vm.switchPrompt.collectAsStateWithLifecycle()
    val switched by rememberUpdatedState(onSwitch)
    val part = prompt?.let { p ->
        remember(p, recording?.id, s) {
            val answer = { stop: Boolean ->
                vm.answerSwitch(stop)
                if (stop) switched()
            }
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

/**
 * Gravar um programa que já deu com a única ligação ocupada pelo que se vê: já (o canal pára) ou quando ninguém estiver a ver. Voltar desiste.
 * [say]: já, noutra página: diz-se que está a gravar (com o canal à vista, vê-se no lugar dele).
 */
@Composable
internal fun AiredNotice(island: IslandHost, vm: AppViewModel, say: Boolean = false) {
    val s = LocalStrings.current
    val tells by rememberUpdatedState(say)
    val ask by vm.airedAsk.collectAsStateWithLifecycle()
    val part = ask?.let { p ->
        remember(p.id, s) {
            IslandPart(
                "aired", p.title, "${p.channelName} · ${dayLabel(s, p.startMs)} ${formatTime(p.startMs)}", vm.channelOf(p.playlistId, p.channelKey),
                end = IslandEnd.Mark(ItvIcons.RecordRing, IslandColors.Red),
                card = IslandCard(
                    s.recordingAiredAsk, buttons = listOf(IslandButton(s.recordingAiredNow) { vm.answerAired(true, tells) }, IslandButton(s.recordingAiredLater) { vm.answerAired(false) }),
                    onBack = { vm.cancelAired(p.id) }, modal = true,
                ),
            )
        }
    }
    Lasting(island, "aired", part, IslandKind.QUESTION)
}

/** Uma gravação marcada noutro canal quase a começar: sem resposta, muda-se sozinho. [onSwitch]: respondeu-se que sim. */
@Composable
internal fun PlannedRecordingNotice(island: IslandHost, vm: AppViewModel, recording: ScheduledRecording?, beforeMin: Int, afterMin: Int, onSwitch: () -> Unit = {}) {
    val s = LocalStrings.current
    val switched by rememberUpdatedState(onSwitch)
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
        val answer = { yes: Boolean ->
            vm.answerRecordingPrompt(r.id, switch = yes)
            if (yes) switched()
        }
        val buttons = remember(r.id, s) { listOf(IslandButton(s.recordingSwitchTo(r.channelName)) { answer(true) }, IslandButton(s.recordingSkip) { answer(false) }) }
        IslandPart(
            "planned", r.title, s.recordingSoon(r.channelName), vm.channelOf(r.playlistId, r.channelKey), ItvIcons.RecordRing, IslandColors.Red, end = end,
            card = remember(r.id, left, s) { IslandCard(s.recordingSwitchingIn(left), buttons = buttons, onBack = { answer(false) }) },
        )
    }
    Lasting(island, "planned", part, IslandKind.QUESTION)
}

/** O temporizador quase no fim ([at]: quando acaba): na TV qualquer tecla desliga-o; sem comando, um botão ([onKeep]). */
@Composable
internal fun SleepNotice(island: IslandHost, seconds: State<Int?>, at: Long?, onKeep: (() -> Unit)? = null) {
    val s = LocalStrings.current
    val left = seconds.value
    val part = left?.takeIf { at != null }?.let {
        val end = remember(at) { IslandEnd.Countdown(SystemClock.elapsedRealtime() + at!! - System.currentTimeMillis(), 60_000, IslandColors.Violet) }
        val keep = s.keepWatching.asLabel(s)
        val card = remember(at, keep, onKeep != null) { onKeep?.let { act -> IslandCard(buttons = listOf(IslandButton(keep, act))) } }
        IslandPart(
            "sleepSoon", s.sleepSoon(it), if (card == null) "OK · $keep" else null, icon = ItvIcons.Sleep, iconColor = IslandColors.Violet, end = end, card = card, hides = IslandSmall.SLEEP,
        )
    }
    Lasting(island, "sleepSoon", part, IslandKind.QUESTION)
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
 * Na TV, uma versão nova (ver [UpdateIsland]): a linha espera que o vídeo esteja livre ([free]); já a descarregar, ou pronta a instalar, fica.
 */
@Composable
internal fun TvUpdateNotice(island: IslandHost, vm: AppViewModel, free: () -> Boolean) {
    val notice by vm.updateNotice.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    if (notice == null) return
    // Falhou a descarregar: o erro fica nas Definições → Atualizar.
    LaunchedEffect(update) { if (update is UpdateState.Failed) vm.dismissUpdateNotice() }
    val latest by rememberUpdatedState(free)
    val clear by remember { derivedStateOf { latest() } }
    val shown = update is UpdateState.Downloading || update is UpdateState.Ready || update is UpdateState.Installing || update is UpdateState.Available && clear
    UpdateIsland(
        island, notice.takeIf { shown }, update, onLoad = { vm.installUpdate(ask = true) }, onInstall = { vm.installUpdate() }, onLater = { vm.dismissUpdateNotice() }, remote = true,
    )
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
    private val typing = PopupTyping()

    /** A tecla que se carregou com um painel aberto: larga-se já com ele fechado, e ainda é dele. */
    private var taken: Key? = null

    /** A linha em que se carregou no OK (a da versão nova, a que diz de onde vem a imagem): largado, ela abre-se. */
    private var line: String? = null
    private var down = false

    /**
     * As de um painel (o PIN, o canal que não abre, as reservas), antes de quem tiver o foco. O que não pede resposta só as tem sem mais nada aberto. true: a
     * tecla é dele.
     */
    fun onPanel(e: KeyEvent, rtl: Boolean): Boolean {
        if (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter) {
            val big = island.big
            val opens = big?.onClick?.takeIf { big.panel == null && big.card == null && island.free }
            if (e.type == KeyEventType.KeyDown) {
                // (Um OK que já vinha carregado não é para ela.)
                if (!down && opens != null) line = big?.key
                down = true
                if (line != null) return true
            } else {
                down = false
                if (line != null) {
                    if (line == big?.key) opens?.invoke()
                    line = null
                    return true
                }
            }
        }
        val panel = island.big?.panel?.takeIf { it.shade != null || island.free }
        val used = panel?.keys?.let { typing.onKey(it, panel.onBack, e, rtl) } == true
        if (e.type == KeyEventType.KeyDown) {
            if (used) taken = e.key else if (taken == e.key) taken = null
            return used
        }
        val mine = taken == e.key
        if (mine) taken = null
        return used || mine
    }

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
        if (back) card.onBack?.invoke() else card.buttons.getOrNull(island.choice)?.onClick?.invoke()
        return true
    }
}

/**
 * Com uma das listas novas, é a ilha que diz para que canal se mudou (e não o texto do canto): o canal e o que lá está a dar, logo que se muda,
 * também quando a gota da lista pousa nela. Se ele demorar mesmo a abrir, a segunda linha diz que está a ligar, sem a ilha mudar de tamanho. Ela sai
 * ao fim do tempo de sempre ([stayMs]), contado de quando o canal abre. [token] muda cada vez que se quer dizer outra vez.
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
    var slow by remember(channel.key, token) { mutableStateOf(false) }
    LaunchedEffect(channel.key, token, opening) {
        slow = false
        if (!opening) return@LaunchedEffect
        delay(SLOW_MS)
        slow = true
    }
    val part = IslandPart(
        ZAP, channel.name, lead = channel.num.takeIf { prefs.showNumbers && it > 0 }?.toString(), sub = programme ?: s.noGuideInfo, channel = channel, wait = s.connecting, waiting = slow,
    )
    val latest by rememberUpdatedState(part)
    val busy by rememberUpdatedState(opening)
    val stay by rememberUpdatedState(if (other) Island.HAND_MS else stayMs)
    // O que já se disse até ao fim: fechar o guia, ou escolher outro tema, não o diz outra vez.
    val told = remember { arrayOfNulls<Pair<String, Int>>(1) }
    LaunchedEffect(channel.key, token, shown) {
        if (!shown) return@LaunchedEffect island.finish(ZAP)
        val zap = channel.key to token
        if (told[0] != zap) {
            island.atOnce()
            island.put(latest, IslandKind.TUNING)
        }
        // (Logo a seguir a mudar, o player ainda não sabe que vai abrir outro.)
        snapshotFlow { busy }.collect {
            if (it) {
                island.put(latest, IslandKind.TUNING)
            } else {
                told[0] = zap
                island.finish(ZAP, stay)
            }
        }
    }
    LaunchedEffect(part) { island.update(part) }
    DisposableEffect(island) { onDispose { island.finish(ZAP) } }
}

private const val ZAP = "zap"

/** Até aqui abrir um canal é normal, e nem se diz que está a ligar. */
private const val SLOW_MS = 900L

/** Na TV, por trás de um canal que não abre (ver [BehindFailure]). Lê-se só aqui: o resto do ecrã não se refaz por isso. */
@Composable
internal fun BehindTrouble(vm: AppViewModel, channel: Channel, trouble: ChannelTrouble) = BehindFailure(vm, channel, trouble.failing, blurred = false)
