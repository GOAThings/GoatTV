package cc.slokker.itv.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import cc.slokker.itv.data.Channel
import cc.slokker.itv.playback.RadioRules

/** O que a sessão de media (as teclas de media, "OK Google, pausa", a notificação da rádio) pede ao leitor. */
internal interface SessionControls {
    /** A pausa guarda o sítio (a pausa do direto, o catch-up, uma gravação). Sem ela, a pausa pára o stream. */
    val canPause: Boolean
    fun play()
    fun pause()

    /** Sem pausa: pára o stream (liberta a ligação) e, ao continuar, volta ao direto. */
    fun stop()
    fun resume()

    /** Canal seguinte / anterior (o CH+ e o CH− do comando). */
    fun next()
    fun previous()

    /** Chegou um comando da sessão (pausa, seguinte…): conta como alguém a ver (ver AppViewModel.noteInput). */
    fun onCommand() {}
}

/** O que a sessão mostra: o canal, o programa a dar (o guia) e o logótipo. */
internal data class SessionInfo(val key: String, val title: String, val programme: String?, val logo: String?, val radio: Boolean)

/** É rádio? O que a lista diz até chegarem as faixas; depois, o stream (só som, sem vídeo: ver RadioRules). */
@Composable
internal fun rememberIsRadio(player: Player?, channel: Channel, group: String?): Boolean {
    val tracks = remember(player) { mutableStateOf(player?.currentTracks ?: Tracks.EMPTY) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(t: Tracks) {
                tracks.value = t
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    val hint = RadioRules.hint(channel.radio == true, channel.name, group)
    // As faixas leem-se dentro do derivedStateOf: as de cada canal novo (chegam com o primeiro frame) só recompõem
    // quem pergunta (o ecrã inteiro do player) se a resposta mudar.
    val radio = remember(tracks, hint) {
        derivedStateOf {
            val groups = tracks.value.groups
            RadioRules.isRadio(
                hint = hint,
                tracksKnown = groups.isNotEmpty(),
                hasVideo = groups.any { it.type == C.TRACK_TYPE_VIDEO },
                hasAudio = groups.any { it.type == C.TRACK_TYPE_AUDIO },
            )
        }
    }
    return radio.value
}
