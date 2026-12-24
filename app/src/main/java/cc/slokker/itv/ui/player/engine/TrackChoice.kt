@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import cc.slokker.itv.media.AudioRole
import cc.slokker.itv.playback.TrackMemory
import cc.slokker.itv.ui.player.GoatCoreMediaPlayer

// O que o leitor pergunta às faixas e aos erros de qualquer dos players (o Android e o Windows).

/**
 * Escolhe as faixas de [tracks] conforme [wish] (a língua preferida e, na TV, o surround; ver [TrackPick]).
 * Devolve os tipos (C.TRACK_TYPE_AUDIO/TEXT) que já se puderam decidir: um tipo sem faixas ainda fica por decidir.
 */
internal fun Player.chooseTracks(tracks: Tracks, wish: TrackWish): Set<Int> {
    val decided = HashSet<Int>()
    val textOff = C.TRACK_TYPE_TEXT in trackSelectionParameters.disabledTrackTypes
    for (type in listOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT)) {
        if (if (type == C.TRACK_TYPE_AUDIO) !wish.audio else !wish.text) continue
        val groups = tracks.groups.filter { it.type == type }
        if (groups.isEmpty()) continue
        decided += type
        val all = groups.flatMap { g -> (0 until g.length).map { g to it } }
        val infos = all.map { (g, i) -> g.getTrackFormat(i).trackInfo(g.isTrackSupported(i), g.isTrackSelected(i) && !(type == C.TRACK_TYPE_TEXT && textOff)) }
        // O que se escolheu à mão neste canal noutra vez ganha às línguas; se a faixa hoje não existe, valem elas.
        val memo = if (type == C.TRACK_TYPE_AUDIO) wish.audioMemo else wish.textMemo
        if (type == C.TRACK_TYPE_TEXT && memo == TrackMemory.OFF) {
            if (!textOff) trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build()
            continue
        }
        val remembered = TrackMemory.find(infos, memo)
        if (type == C.TRACK_TYPE_AUDIO && remembered == null && !TrackPick.settled(infos, wish.surround)) decided -= type
        val index = when {
            remembered != null -> remembered.takeIf { !infos[it].selected }
            type == C.TRACK_TYPE_AUDIO -> TrackPick.audio(infos, wish.audioLanguage, wish.surround)
            else -> TrackPick.text(infos, wish.textLanguage)?.takeIf { !infos[it].selected }
        } ?: continue
        val (group, i) = all[index]
        trackSelectionParameters = trackSelectionParameters.buildUpon()
            .apply { if (type == C.TRACK_TYPE_TEXT) setTrackTypeDisabled(type, false) }
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
            .build()
    }
    return decided
}

/**
 * A faixa como a escolha automática e a memória do canal a veem ([TrackPick], [TrackMemory]): além da língua e dos
 * canais, o formato e o que distingue duas faixas iguais (a página do teletexto, a audiodescrição, as legendas para
 * surdos).
 */
internal fun Format.trackInfo(supported: Boolean, selected: Boolean): TrackInfo {
    val codec = when (sampleMimeType) {
        MimeTypes.AUDIO_AAC, "audio/mp4a-latm" -> "aac"
        MimeTypes.AUDIO_AC3 -> "ac3"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "eac3"
        MimeTypes.AUDIO_MPEG_L2 -> "mp2"
        MimeTypes.AUDIO_MPEG -> "mp3"
        MimeTypes.APPLICATION_DVBSUBS -> "dvb"
        GoatCoreMediaPlayer.TELETEXT_MIME -> "teletext"
        MimeTypes.APPLICATION_CEA608, MimeTypes.APPLICATION_CEA708 -> "cc"
        MimeTypes.TEXT_VTT -> "webvtt"
        else -> null
    }
    // A página do teletexto vem na chave da faixa (ver GoatCorePlayer.teletextKey).
    val page = if (codec == "teletext") id?.removePrefix("goatcore:")?.toIntOrNull()?.let { (it and 0xFFF).toString(16) } else null
    // Os mesmos nomes que o AudioRole.detail dá (a audiodescrição, para quem ouve mal, só efeitos, o original).
    val role = when {
        roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0 -> AudioRole.detail(AudioRole.DESCRIPTION)
        roleFlags and (C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND or C.ROLE_FLAG_ENHANCED_DIALOG_INTELLIGIBILITY) != 0 -> AudioRole.detail(AudioRole.HEARING_IMPAIRED)
        roleFlags and C.ROLE_FLAG_SUPPLEMENTARY != 0 -> AudioRole.detail(AudioRole.CLEAN_EFFECTS)
        roleFlags and C.ROLE_FLAG_MAIN != 0 -> AudioRole.detail(AudioRole.ORIGINAL)
        else -> null
    }
    return TrackInfo(
        language, label, channelCount, supported, selected,
        forced = selectionFlags and C.SELECTION_FLAG_FORCED != 0,
        codec = codec,
        detail = listOfNotNull(page, role).joinToString(" ").ifEmpty { null },
    )
}

/** Erros de descodificação: o canal abre, mas este player não sabe descodificar o que lá vem. */
private val DECODER_ERRORS = setOf(
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
)

/** Erro de descodificação (o mesmo conjunto na TV, no telemóvel e no segundo canal). */
internal fun isDecoderError(code: Int): Boolean = code in DECODER_ERRORS

/** A proporção da imagem (com os píxeis não quadrados), ou null enquanto não se sabe o tamanho. */
internal fun VideoSize.aspectOrNull(): Float? = if (width > 0 && height > 0) width * pixelWidthHeightRatio / height else null

/** Tamanho da última imagem guardada ao mudar de canal (fica no ecrã até o canal novo mostrar a sua). */
internal const val FREEZE_WIDTH = 1280
internal const val FREEZE_HEIGHT = 720

/** O formato do vídeo a tocar (o ExoPlayer e o GoatCore dão-no). */
internal fun Player.videoFormat(): Format? = (this as? ExoPlayer)?.videoFormat ?: (this as? GoatCoreMediaPlayer)?.videoFormat
