package cc.slokker.itv.ui.player

import androidx.compose.ui.graphics.vector.ImageVector
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.Prefs.SideButtons
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.settings.SettingsCatalog

/**
 * Os botões laterais da coluna dos grupos (Definições → Aspeto → Botões laterais): o ícone e o nome de cada ação.
 * O que cada uma faz está no player (PlayerScreen.runSideButton).
 */
internal object SideActions {
    fun icon(action: String): ImageVector = when (action) {
        SideButtons.REFRESH_GUIDE -> ItvIcons.Refresh
        SideButtons.RELOAD_CHANNELS -> ItvIcons.Sync
        SideButtons.RECONNECT -> ItvIcons.Replay
        SideButtons.CONNECTION -> ItvIcons.Wifi
        SideButtons.ASPECT -> ItvIcons.Aspect
        SideButtons.AUDIO_LEVEL -> ItvIcons.Levels
        SideButtons.DEINTERLACE -> ItvIcons.Tune
        SideButtons.HLS_QUALITY -> ItvIcons.Quality
        SideButtons.SAVE_PICTURE -> ItvIcons.Camera
        SideButtons.NEXT_THEME -> ItvIcons.Palette
        SideButtons.LOCK_AGAIN -> ItvIcons.Lock
        Prefs.KeyAction.AUDIO -> ItvIcons.Audio
        Prefs.KeyAction.SUBTITLES -> ItvIcons.Subtitles
        Prefs.KeyAction.PREVIOUS -> ItvIcons.History
        Prefs.KeyAction.FAVORITE -> ItvIcons.Star
        Prefs.KeyAction.GUIDE -> ItvIcons.Guide
        Prefs.KeyAction.SEARCH -> ItvIcons.Search
        Prefs.KeyAction.RECORDINGS -> ItvIcons.Recordings
        Prefs.KeyAction.RECORD -> ItvIcons.Record
        Prefs.KeyAction.SLEEP -> ItvIcons.Sleep
        Prefs.KeyAction.SPORTS -> ItvIcons.Sports
        else -> if (SideButtons.groupOf(action) != null) ItvIcons.Channels else ItvIcons.Playlist
    }

    /**
     * O nome da ação; a de uma lista leva o nome dela ([playlists]: as da conta), a de um grupo o nome dele
     * ([groupName]: só se sabe com a lista dele aberta; senão "Lista: Abrir um grupo").
     */
    fun label(
        action: String,
        s: Strings,
        playlists: List<Playlist>,
        groupName: (playlistId: String, groupId: String) -> String? = { _, _ -> null },
    ): String = when (action) {
        SideButtons.REFRESH_GUIDE -> s.refreshEpg
        SideButtons.RELOAD_CHANNELS -> s.reloadChannels
        SideButtons.RECONNECT -> s.sideReconnect
        SideButtons.CONNECTION -> s.connection
        SideButtons.ASPECT -> s.aspect
        SideButtons.AUDIO_LEVEL -> s.audioLevel
        SideButtons.DEINTERLACE -> s.deinterlace
        SideButtons.HLS_QUALITY -> s.hlsQuality
        SideButtons.SAVE_PICTURE -> s.savePicture
        SideButtons.NEXT_THEME -> s.sideNextTheme
        SideButtons.LOCK_AGAIN -> s.sideLockAgain
        else -> SideButtons.playlistId(action)?.let { id -> playlists.firstOrNull { it.id == id }?.name ?: s.sideOpenPlaylist }
            ?: SideButtons.groupOf(action)?.let { (playlistId, groupId) ->
                groupName(playlistId, groupId)
                    ?: playlists.firstOrNull { it.id == playlistId }?.name?.let { "$it: ${s.sideOpenGroup}" }
                    ?: s.sideOpenGroup
            }
            ?: SettingsCatalog.keyActionLabel(action, s)
    }

    /** A explicação de uma ação que vai mudando de valor (Imagem e som), na escolha. */
    fun cycleHint(action: String, s: Strings): String? = when (action) {
        SideButtons.ASPECT -> listOf(s.aspectFit, s.aspectZoom, s.aspectFill).joinToString(" → ")
        SideButtons.AUDIO_LEVEL -> listOf(s.off, s.audioLevelLevel, s.audioLevelNight).joinToString(" → ")
        SideButtons.DEINTERLACE -> listOf(s.deinterlaceSmooth, s.deinterlaceNormal, s.off).joinToString(" → ")
        SideButtons.NEXT_THEME -> listOf(Prefs.PanelStyles.GLASS, Prefs.PanelStyles.SHADOW, Prefs.PanelStyles.SOLID).joinToString(" → ") { s.panelStyleName(it) }
        else -> null
    }

    /** O valor a seguir a [current] em [order] (volta ao início). */
    fun <T> next(order: List<T>, current: T): T = order[(order.indexOf(current) + 1).mod(order.size)]

    val ASPECTS = listOf(Prefs.Aspect.FIT, Prefs.Aspect.ZOOM, Prefs.Aspect.FILL)
    val AUDIO_LEVELS = listOf(Prefs.AudioLevel.OFF, Prefs.AudioLevel.LEVEL, Prefs.AudioLevel.NIGHT)
    val DEINTERLACES = listOf(Prefs.Deinterlace.SMOOTH, Prefs.Deinterlace.NORMAL, Prefs.Deinterlace.OFF)
    val THEMES = listOf(Prefs.PanelStyles.GLASS, Prefs.PanelStyles.SHADOW, Prefs.PanelStyles.SOLID)

    fun aspectName(v: String, s: Strings) = when (v) { Prefs.Aspect.ZOOM -> s.aspectZoom; Prefs.Aspect.FILL -> s.aspectFill; else -> s.aspectFit }
    fun audioLevelName(v: String, s: Strings) = when (v) { Prefs.AudioLevel.LEVEL -> s.audioLevelLevel; Prefs.AudioLevel.NIGHT -> s.audioLevelNight; else -> s.off }
    fun deinterlaceName(v: String, s: Strings) = when (v) { Prefs.Deinterlace.SMOOTH -> s.deinterlaceSmooth; Prefs.Deinterlace.NORMAL -> s.deinterlaceNormal; else -> s.off }

    /** As que abrem outra coisa no ecrã: o painel fecha primeiro. As outras (atualizar, mudar um valor) deixam-no aberto. */
    fun closesPanel(action: String) = action in setOf(
        Prefs.KeyAction.GUIDE, Prefs.KeyAction.SEARCH, Prefs.KeyAction.RECORDINGS, Prefs.KeyAction.SLEEP, Prefs.KeyAction.SPORTS,
        Prefs.KeyAction.AUDIO, Prefs.KeyAction.SUBTITLES, Prefs.KeyAction.PREVIOUS, SideButtons.CONNECTION, SideButtons.SAVE_PICTURE,
    ) || SideButtons.playlistId(action) != null
    // (Os de um grupo abrem a lista de canais nesse grupo: tratam do painel eles mesmos.)
}
