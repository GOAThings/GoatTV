package cc.slokker.itv.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.playback.HudButton
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.glass.GlassRow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.theme.ItvShapes

/** O que muda o nome, o ícone ou o valor dos botões do HUD. */
@Immutable
internal data class HudLook(
    val paused: Boolean,
    /** Este canal está a gravar: o botão pára. */
    val recording: Boolean,
    val favorite: Boolean,
    /** A proporção deste canal (Prefs.Aspect). */
    val aspect: String,
    val layout: DualLayout,
    /** Modo TV Pro: em vez do canal de reserva, as fontes. */
    val pro: Boolean,
    /** Quando o temporizador desliga, ou null. */
    val sleepAt: Long?,
) {
    fun label(button: HudButton, s: Strings): String = when (button) {
        HudButton.PAUSE -> if (paused) s.resume.replaceFirstChar { it.titlecase(s.locale) } else s.pauseLive
        HudButton.START_OVER -> s.startOver
        HudButton.GO_LIVE -> s.playerGoLive
        HudButton.CHANNELS -> s.searchChannels
        HudButton.GUIDE -> s.tvGuide
        HudButton.RECORD -> if (recording) s.stopRecording else s.record
        HudButton.AUDIO -> s.audio
        HudButton.SUBTITLES -> s.subtitles
        HudButton.MORE -> s.more
        HudButton.FAVORITE -> if (favorite) s.removeFavorite else s.addFavorite
        HudButton.SEARCH -> s.search
        HudButton.RECORDINGS -> s.recordings
        HudButton.SECOND_CHANNEL -> s.secondChannel
        HudButton.SWAP -> s.swapChannels
        HudButton.LAYOUT -> if (layout == DualLayout.PIP) s.splitScreen else s.pictureInPicture
        HudButton.ADD_CHANNEL -> s.addChannel
        HudButton.CHANGE_CHANNEL -> s.changeThisChannel
        HudButton.CLOSE_CHANNEL -> s.closeThisChannel
        HudButton.PICTURE_FIT -> s.aspect
        HudButton.BACKUP -> if (pro) s.proSources else s.backupChannel
        HudButton.GUIDE_CHANNEL -> s.epgGuideChannel
        HudButton.SLEEP -> s.sleepTimer
        HudButton.SAVE_PICTURE -> s.savePicture
        HudButton.SETTINGS -> s.settings
    }

    /** O que está escolhido, à direita da linha no "Mais". */
    fun value(button: HudButton, s: Strings): String? = when (button) {
        HudButton.PICTURE_FIT -> SideActions.aspectName(aspect, s)
        HudButton.SLEEP -> sleepAt?.let { s.minutes(minutesLeft(it, System.currentTimeMillis())) }
        else -> null
    }

    fun icon(button: HudButton): ImageVector = when (button) {
        HudButton.PAUSE -> if (paused) ItvIcons.Play else ItvIcons.Pause
        HudButton.START_OVER -> ItvIcons.Replay
        HudButton.GO_LIVE -> ItvIcons.ToLive
        HudButton.CHANNELS -> ItvIcons.Channels
        HudButton.GUIDE -> ItvIcons.Calendar
        HudButton.RECORD -> if (recording) ItvIcons.Stop else ItvIcons.RecordRing
        HudButton.AUDIO -> ItvIcons.Audio
        HudButton.SUBTITLES -> ItvIcons.Subtitles
        HudButton.MORE -> ItvIcons.More
        HudButton.FAVORITE -> if (favorite) ItvIcons.Star else ItvIcons.StarOutline
        HudButton.SEARCH -> ItvIcons.Search
        HudButton.RECORDINGS -> ItvIcons.Recordings
        HudButton.SECOND_CHANNEL, HudButton.ADD_CHANNEL, HudButton.CHANGE_CHANNEL -> ItvIcons.Pip
        HudButton.SWAP, HudButton.BACKUP -> ItvIcons.SwapPlaylist
        HudButton.LAYOUT -> if (layout == DualLayout.PIP) ItvIcons.Split else ItvIcons.Pip
        HudButton.CLOSE_CHANNEL -> ItvIcons.Close
        HudButton.PICTURE_FIT -> ItvIcons.Aspect
        HudButton.GUIDE_CHANNEL -> ItvIcons.Guide
        HudButton.SLEEP -> ItvIcons.Sleep
        HudButton.SAVE_PICTURE -> ItvIcons.Camera
        HudButton.SETTINGS -> ItvIcons.Settings
    }
}

/** O "Mais" do HUD: o que não está na barra, num painel como o do áudio e o das legendas. Voltar regressa ao HUD. */
@Composable
internal fun HudMorePanel(rows: List<HudButton>, look: HudLook, onAction: (HudButton) -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val focus = remember { HudButton.entries.associateWith { FocusRequester() } }
    val at = remember { arrayOf<HudButton?>(null) }
    // Ao abrir, a primeira linha; e outra vez se a linha com o foco desaparecer (fechar o último canal extra).
    LaunchedEffect(rows) { if (at[0] !in rows) focusWithRetry(focus.getValue(rows.first())) }
    Column(
        modifier
            .width(420.dp)
            .glass(ItvShapes.Panel)
            .padding(horizontal = 12.dp, vertical = 16.dp),
    ) {
        Text(s.more, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            for (row in rows) key(row) {
                GlassRow(
                    onClick = { onAction(row) },
                    modifier = Modifier.focusRequester(focus.getValue(row)).onFocusChanged { if (it.isFocused) at[0] = row },
                    leading = {
                        Icon(look.icon(row), contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(14.dp))
                    },
                    title = look.label(row, s),
                    trailing = look.value(row, s)?.let { value ->
                        { Text(value, style = MaterialTheme.typography.bodyMedium, color = LocalContentColor.current.copy(alpha = 0.75f)) }
                    },
                )
            }
        }
    }
}
