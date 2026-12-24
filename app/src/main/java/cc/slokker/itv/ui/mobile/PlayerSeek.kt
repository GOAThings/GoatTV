package cc.slokker.itv.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import cc.slokker.itv.data.Catchup
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.at
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatDuration
import cc.slokker.itv.ui.common.rememberEpg
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.player.Timeshift
import cc.slokker.itv.ui.player.behindLabel
import cc.slokker.itv.ui.theme.tabular
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Recuar, avançar e arrastar a barra no leitor do telemóvel e dos tablets: a pausa do direto (no disco), o catch-up do
 * programa a dar, ou um salto dentro do catch-up. As posições em direto contam-se desde o início do programa a dar (ou
 * desde agora, sem guia).
 */
@Stable
internal class PlayerSeek(private val vm: AppViewModel, private val scope: CoroutineScope) {
    // O canal a dar, o leitor e o EPG dele (postos por rememberPlayerSeek a cada composição).
    internal lateinit var playback: MobilePlayback
    internal lateinit var channel: Channel
    internal var epg: List<EpgEntry> = emptyList()

    /** Os toques em ±30 s que ainda não se pediram (somados), e o sítio de onde partiram. */
    var delta by mutableStateOf(0L)
        private set
    private var base = 0L
    private var job: Job? = null

    /** Onde o dedo tem a barra (0–1); null sem a arrastar. */
    var scrub by mutableStateOf<Float?>(null)

    private val ts: Timeshift get() = playback.timeshift

    /** Está-se atrás do direto (no catch-up, ou na pausa do direto): há para onde avançar. */
    val past: Boolean get() = vm.catchup.value != null || ts.shifted

    fun liveEntry(now: Long): EpgEntry? = vm.programmes(channel, epg).at(now)

    private fun liveBase(now: Long) = liveEntry(now)?.startMs ?: now

    /** Onde vai agora: no catch-up, ou desde o início do programa a dar (atrás do direto, na pausa do direto). */
    private fun position(): Long {
        vm.catchup.value?.let { return it.positionAt(playback.archiveStart, playback.player.currentPosition) }
        val now = System.currentTimeMillis()
        return now - (if (ts.available) ts.behindMs else 0L) - liveBase(now)
    }

    /** Em direto: quanto [target] fica atrás do direto, se for a pausa do direto (no disco) a lá chegar; senão null (catch-up). */
    private fun tsBehind(target: Long): Long? {
        if (vm.catchup.value != null || !ts.available) return null
        val now = System.currentTimeMillis()
        val behind = now - liveBase(now) - target
        val entry = liveEntry(now)
        // Mais atrás do que o disco guarda: o catch-up do programa, se houver.
        return if (behind <= ts.windowMs || entry == null || !vm.canCatchup(channel, entry)) behind.coerceIn(0L, ts.windowMs) else null
    }

    // Salta dentro do stream quando o player deixa; senão reabre-se nessa posição.
    private fun seeksInStream(cu: Catchup, target: Long) =
        target >= cu.positionAt(playback.archiveStart, 0) && playback.player.isCurrentMediaItemSeekable

    // Onde um salto vai mesmo parar: os últimos minutos ainda não estão no arquivo do servidor, e o servidor só abre
    // em minutos certos (a avançar vai para o seguinte, senão ficava no mesmo sítio; a recuar, para o início desse minuto).
    private fun landing(target: Long, position: Long): Long {
        val cu = vm.catchup.value
        if (cu == null) {
            val wanted = target.coerceAtMost(position - Catchup.MIN_AGE_MS - SEEK_MS).coerceAtLeast(0)
            val start = liveEntry(System.currentTimeMillis())?.startMs ?: return wanted
            return (wanted - (start + wanted) % 60_000).coerceAtLeast(0)
        }
        val wanted = target.coerceAtLeast(0)
        // Num ficheiro do disco salta-se para onde se pediu (não há minutos certos).
        if (cu.recording != null || seeksInStream(cu, wanted)) return wanted
        val extra = (cu.startMs + wanted) % 60_000
        return (if (wanted > position) wanted + (60_000 - extra) % 60_000 else wanted - extra).coerceAtLeast(0)
    }

    private fun goTo(target: Long, position: Long) {
        val cu = vm.catchup.value
        tsBehind(target)?.let {
            ts.seekBehind(playback.player, it)
            return
        }
        if (cu == null) {
            val entry = liveEntry(System.currentTimeMillis())
            if (entry != null && target < position - 5_000) vm.playCatchup(channel, entry, landing(target, position))
            return
        }
        if (seeksInStream(cu, target)) {
            playback.player.seekTo(target - cu.positionAt(playback.archiveStart, 0))
        } else {
            vm.seekCatchup(landing(target, position))
        }
    }

    /** Recua ou avança 30 s. Vários toques seguidos somam-se, e só depois se pede a posição nova: cada pedido reabre o stream. */
    fun step(forward: Boolean) {
        if (delta == 0L) base = position()
        delta += if (forward) SEEK_MS else -SEEK_MS
        val from = channel.key
        job?.cancel()
        job = scope.launch {
            delay(SEEK_DEBOUNCE_MS)
            val target = base + delta
            delta = 0
            // Entretanto mudou-se de canal: o salto era do outro.
            if (channel.key == from) goTo(target, base)
        }
    }

    /** Largou-se a barra em [target] (o vídeo ia em [position]). */
    fun drop(target: Long, position: Long) {
        scrub = null
        job?.cancel()
        delta = 0
        goTo(target, position)
    }

    /** Para onde vão os toques em ±30 s: quanto fica atrás do direto, a posição no programa, ou o direto. */
    fun label(s: Strings): String {
        val target = base + delta
        val goesLive = vm.catchup.value?.let { target >= (System.currentTimeMillis() - it.startMs - Catchup.MIN_AGE_MS).coerceAtMost(it.durationMs) } == true
        val behind = tsBehind(target)
        return when {
            behind != null -> if (behind <= Timeshift.LIVE_SNAP_MS) s.playerGoLive else behindLabel(behind)
            goesLive -> s.playerGoLive
            else -> "→ ${formatDuration(landing(target, base))}"
        }
    }

    private companion object {
        const val SEEK_MS = 30_000L
        const val SEEK_DEBOUNCE_MS = 700L
    }
}

/** Os saltos no canal a dar ([channel]), com o EPG dele. */
@Composable
internal fun rememberPlayerSeek(vm: AppViewModel, channel: Channel, playback: MobilePlayback): PlayerSeek {
    val scope = rememberCoroutineScope()
    val epg = rememberEpg(channel, vm::cachedEpg, vm::epgFor)
    return remember(vm) { PlayerSeek(vm, scope) }.also {
        it.playback = playback
        it.channel = channel
        it.epg = epg
    }
}

/**
 * Pausa ou continua o canal. Não arrancou: tenta outra vez desde o primeiro formato (o OK da TV). Parado pela sessão de
 * media (sem pausa do direto): volta a abrir no direto. Na pausa do direto continua de onde parou (o disco continuou a
 * gravar).
 */
internal fun MobilePlayback.pauseOrResume(catchup: Catchup?) {
    when {
        failure != null -> core.retry()
        playing -> player.pause()
        player.playbackState == Player.STATE_IDLE -> core.onStart()
        catchup == null -> timeshift.resume(player)
        else -> player.play()
    }
}

/** Ao meio do vídeo: pausa e ±30 s, com o sítio para onde vão os toques por cima (sem mexer os botões). [entry]: o programa a dar. */
@Composable
internal fun PlayerTransport(
    vm: AppViewModel, seek: PlayerSeek, playback: MobilePlayback, channel: Channel, catchup: Catchup?, entry: EpgEntry?,
    onTouch: () -> Unit, modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val ts = playback.timeshift
    Box(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            // Em direto, recua-se para o catch-up do programa a dar; à frente do direto não há nada.
            val canSeek = catchup != null || ts.available || (entry != null && vm.canCatchup(channel, entry))
            if (canSeek) SeekButton(forward = false) { seek.step(forward = false); onTouch() }
            // A abrir, a pausa não faz nada: fica o indicador no lugar dela, sem mexer nos outros botões.
            if (playback.failure == null && (!playback.ready || playback.freeze != null)) {
                Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) { Spinner() }
            } else {
                ControlButton(if (playback.playing) ItvIcons.Pause else ItvIcons.Play, Modifier.size(60.dp).clip(CircleShape).background(PhoneColors.HudButton), tint = Color.White) {
                    playback.pauseOrResume(catchup)
                    onTouch()
                }
            }
            if (canSeek) SeekButton(forward = true, enabled = catchup != null || ts.shifted) { seek.step(forward = true); onTouch() }
        }
        if (seek.delta != 0L) {
            Text(
                seek.label(s), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                modifier = Modifier.align(Alignment.TopCenter).offset(y = (-30).dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

/**
 * Onde vai e quanto dura: o catch-up, ou o programa a dar ([entry]). Em direto, só se pode arrastar com a pausa do direto
 * ou com catch-up. Não mostra nada sem um programa.
 */
@Composable
internal fun SeekRow(
    vm: AppViewModel, seek: PlayerSeek, playback: MobilePlayback, channel: Channel, catchup: Catchup?, entry: EpgEntry?, now: Long,
    onTouch: () -> Unit, modifier: Modifier = Modifier,
) {
    val duration = catchup?.durationMs ?: entry?.let { it.endMs - it.startMs } ?: return
    if (duration <= 0) return
    val ts = playback.timeshift
    val position = when {
        catchup != null && playback.ready -> catchup.positionAt(playback.archiveStart, playback.player.currentPosition)
        catchup != null -> catchup.positionMs
        // Na pausa do direto, o ponto fica onde está o que se vê.
        else -> now - entry!!.startMs - (if (ts.available) ts.behindMs else 0L)
    }
    val fraction = seek.scrub ?: (position.toFloat() / duration).coerceIn(0f, 1f)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        // No catch-up conta onde vai; em direto, as horas já estão por cima.
        if (catchup != null) SeekTime(formatDuration((fraction * duration).toLong()), Modifier.padding(end = 8.dp))
        if (catchup == null && ts.shifted && seek.scrub == null) SeekTime(behindLabel(ts.behindMs), Modifier.padding(end = 8.dp))
        PlayerBar(
            fraction, seekable = catchup != null || ts.available || vm.canCatchup(channel, entry!!),
            onChange = { seek.scrub = it; onTouch() },
            onEnd = {
                val target = ((seek.scrub ?: fraction) * duration).toLong()
                onTouch()
                seek.drop(target, position)
            },
            modifier = Modifier.weight(1f),
        )
        if (catchup != null) SeekTime(formatDuration(duration), Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun SeekTime(text: String, modifier: Modifier) =
    Text(text, color = Color.White, fontSize = 11.sp, modifier = modifier, style = LocalTextStyle.current.tabular)
