package cc.slokker.itv.ui.morph

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.ChannelMatch
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.playback.SourceHistory
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.player.SideActions
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.player.engine.rememberChannelAspect
import cc.slokker.itv.ui.player.goatcore.HlsQualityControl
import cc.slokker.itv.ui.player.rememberStreamState
import cc.slokker.itv.ui.player.trackOptions
import cc.slokker.itv.ui.settings.Setting
import cc.slokker.itv.ui.settings.SettingValues
import cc.slokker.itv.ui.settings.SettingsCatalog
import cc.slokker.itv.ui.settings.saveSetting

/*
 * O que está nos menus do leitor, uma vez para todos os aparelhos: as faixas, o atraso do som, a qualidade, as fontes, a proporção e o
 * temporizador. Cada um só diz onde os abre: na barra ([BarMenu]) ou num menu que cresce ([GrowMenu]).
 */

/** O áudio de [heard] e, numa página dela, o atraso do som. */
@Composable
internal fun audioPage(vm: AppViewModel, heard: ChannelPlayback, at: String?): MorphPage {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val setting = SettingsCatalog.AUDIO_DELAY
    val delays = setting.options(s)
    val delay = setting.read(SettingValues(prefs, null))
    // (O nome da definição tem a explicação entre parêntesis: aqui não cabe.)
    val title = s.audioDelay.substringBefore('(').substringBefore('（').trim()
    if (at != null) return MorphPage(title, ItvIcons.Audio, delays.map { (value, label) -> MorphItem("delay$value", label, on = value == delay, after = After.SHOW) { vm.saveSetting(setting, value) } })
    val tracks = rememberStreamState(heard.player).tracks
    val options = trackOptions(tracks, C.TRACK_TYPE_AUDIO, heard.player, allowOff = false, heard::onManualTrack)
    return MorphPage(
        s.audio, ItvIcons.Audio,
        options.map { MorphItem(it.key, it.label, on = it.selected, after = After.SHOW, act = it.select) } +
            MorphItem("delay", title, value = delays.firstOrNull { it.first == delay && it.first != 0 }?.second, into = "delay"),
        note = s.noTracks.takeIf { options.isEmpty() },
    )
}

/** Automático (a definição) ou uma qualidade fixa, até se mudar de canal: só num HLS com mais de uma. null: não há o que escolher. */
@Composable
internal fun qualityPage(): MorphPage? {
    val s = LocalStrings.current
    val now = HlsQualityControl.now.collectAsStateWithLifecycle().value?.takeIf { it.options.isNotEmpty() } ?: return null
    return MorphPage(
        s.hlsQuality, ItvIcons.Tune,
        // Por baixo do Automático, a que está a dar.
        listOf(MorphItem("auto", s.auto, value = now.label.takeIf { now.selected < 0 }, on = now.selected < 0, after = After.SHOW) { HlsQualityControl.pin(-1) }) +
            now.options.map { o -> MorphItem("q${o.index}", o.label, on = now.selected == o.index, after = After.SHOW) { HlsQualityControl.pin(o.index) } },
    )
}

/** Modo TV Pro: o mesmo canal nas várias listas, da melhor para a pior; escolher uma abre-a já. */
@Composable
internal fun sourcesPage(vm: AppViewModel, channel: Channel, playback: ChannelPlayback): MorphPage {
    val s = LocalStrings.current
    val content by vm.content.collectAsStateWithLifecycle()
    val sources = remember(content, channel.key) { vm.proSources(channel) }
    val keys = remember(content, channel.key) { content?.pro?.resolve(channel.key).orEmpty().map { (m, c) -> SourceHistory.key(m.playlist.id, c.key) } }
    // (Uma fonte que passa a outra também muda o que está na reserva: é por isso que se volta a ver.)
    val playing = playback.onBackup.let { playback.request?.source }
    return MorphPage(
        s.proSources, ItvIcons.SwapPlaylist,
        sources.map { source ->
            MorphItem(
                "source${source.index}", listOfNotNull(qualityName(source.quality), source.playlistName).joinToString(" · "), value = s.proSourceDown.takeIf { source.down },
                on = keys.getOrNull(source.index) == playing, after = After.SHOW,
            ) { vm.playFrom(playback, channel, listOf(source.index.toString())) }
        },
        note = s.none,
    )
}

/** A proporção da imagem, só neste canal (fica na memória dele): a de todos é nas Definições, e escolher essa outra vez limpa a dele. */
@Composable
internal fun aspectPage(vm: AppViewModel, channel: Channel): MorphPage {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val list = vm.content.collectAsStateWithLifecycle().value?.playlist?.id
    val aspect = channelAspect(vm, channel)
    return MorphPage(
        s.aspect, ItvIcons.Aspect,
        listOf(Prefs.Aspect.FIT, Prefs.Aspect.ZOOM, Prefs.Aspect.FILL).map { value ->
            MorphItem(value, SideActions.aspectName(value, s), on = aspect == value, after = After.SHOW) { if (list != null) vm.channelMemory.setAspect(list, channel.key, value, prefs.aspect) }
        },
    )
}

@Composable
internal fun channelAspect(vm: AppViewModel, channel: Channel): String {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val list = vm.content.collectAsStateWithLifecycle().value?.playlist?.id ?: return prefs.aspect
    return rememberChannelAspect(vm, list, channel.key, prefs.aspect)
}

/** O temporizador para adormecer: no fim do que está a dar (com a hora), ou daqui a uns minutos. */
@Composable
internal fun sleepPage(vm: AppViewModel): MorphPage {
    val s = LocalStrings.current
    val at by vm.sleepAt.collectAsStateWithLifecycle()
    val until by vm.sleepUntil.collectAsStateWithLifecycle()
    val now = rememberNow()
    val end = remember(vm, now, at) { vm.sleepEnd() }
    return MorphPage(
        s.sleepTimer, ItvIcons.Sleep,
        listOfNotNull(
            MorphItem("off", s.off, on = at == null, after = After.SHOW) { vm.setSleepTimer(null) },
            end?.let { MorphItem("programme", s.sleepProgramme, value = formatTime(it.atMs), on = until == it.id, after = After.CLOSE) { vm.sleepAfter(it) } },
        ) + SLEEP_MINUTES.map { minutes -> MorphItem("sleep$minutes", s.minutes(minutes), after = After.CLOSE) { vm.setSleepTimer(minutes) } },
    )
}

/** As legendas de [heard], e o aspeto delas: ao lado da imagem, que mostra logo o que se escolhe. */
@Composable
internal fun subtitlesPage(vm: AppViewModel, heard: ChannelPlayback): RoomPage {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val tracks = rememberStreamState(heard.player).tracks
    val options = trackOptions(tracks, C.TRACK_TYPE_TEXT, heard.player, allowOff = true, heard::onManualTrack)
    val values = SettingValues(prefs, null)
    fun marks(setting: Setting.Choice, title: String, apart: Boolean, mark: (value: String, label: String) -> RoomMark): RoomRow {
        val choices = setting.options(s)
        return RoomRow.Marks(setting.key, title, choices.map { (value, label) -> mark(value as String, label) }, choices.indexOfFirst { it.first == setting.read(values) }, apart) { vm.saveSetting(setting, choices[it].first) }
    }
    return RoomPage(
        s.subtitles, ItvIcons.Subtitles,
        options.map { RoomRow.Pick(it.key, it.label, it.selected, act = it.select) } + listOf(
            marks(SettingsCatalog.SUBTITLE_SIZE, s.subtitleLookSize, apart = true) { value, label -> RoomMark(label, size = value) },
            marks(SettingsCatalog.SUBTITLE_STYLE, s.subtitleLookStyle, apart = false) { value, label -> RoomMark(label, style = value) },
            marks(SettingsCatalog.SUBTITLE_POSITION, s.subtitleLookPosition, apart = false) { value, label -> RoomMark(label, position = value) },
        ),
        note = s.noTracks.takeIf { options.isEmpty() }, sample = s.subtitles,
    )
}

/** O brilho, o contraste, as cores e a nitidez, também ao lado da imagem. */
@Composable
internal fun picturePage(vm: AppViewModel): RoomPage {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val values = SettingValues(prefs, null)
    val settings = listOf(SettingsCatalog.PICTURE_BRIGHTNESS, SettingsCatalog.PICTURE_CONTRAST, SettingsCatalog.PICTURE_SATURATION, SettingsCatalog.PICTURE_SHARPNESS)
    val scales = settings.map { setting ->
        val steps = setting.options(s).map { it.first as Int }
        RoomRow.Scale(setting.key, setting.title(s), steps.first(), steps.last(), setting.read(values) as Int, label = { SettingsCatalog.pictureLabel(it, s) }) { vm.saveSetting(setting, it) }
    }
    return RoomPage(
        s.pictureSection, ItvIcons.Palette,
        scales + RoomRow.Do("reset", s.pictureReset, enabled = scales.any { it.value != 0 }, apart = true) { vm.setPrefs(Prefs.Picture.KEYS.associateWith { 0 }) },
    )
}

/** Quanto falta para adormecer, ou "Desligado". */
@Composable
internal fun sleepLeft(vm: AppViewModel): String {
    val s = LocalStrings.current
    val at = vm.sleepAt.collectAsStateWithLifecycle().value ?: return s.off
    return s.minutes(minutesLeft(at, rememberNow()))
}

internal fun qualityName(quality: Int): String? = when (quality) {
    ChannelMatch.Quality.SD -> "SD"
    ChannelMatch.Quality.HD -> "HD"
    ChannelMatch.Quality.FHD -> "FHD"
    ChannelMatch.Quality.UHD -> "4K"
    ChannelMatch.Quality.Q8K -> "8K"
    else -> null
}

private val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90, 120)
