package cc.slokker.itv.desktop.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.ChannelMatch
import cc.slokker.itv.data.kind
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.BackupSection
import cc.slokker.itv.ui.mobile.LocalCorners
import cc.slokker.itv.ui.mobile.MenuRow
import cc.slokker.itv.ui.mobile.Note
import cc.slokker.itv.ui.mobile.Section
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.tablet.CoversWindow

/** Um cartão ao pé do sítio onde se carregou; carregar fora dele, ou o Esc, fecha-o. */
@Composable
internal fun ClickCard(parts: DesktopParts, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    CoversWindow()
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onClose)) {
        Column(
            parts.card(LocalCorners.current).clickable(remember { MutableInteractionSource() }, null) { }.verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
        )
    }
}

/**
 * O que dá no lugar de [channel] quando ele não abre: os canais de reserva, pela ordem; no Modo TV Pro, as fontes dele. Sem lista
 * de reserva ainda, começa-se por escolher uma. [playing]: quem o está a tocar, para experimentar já (null: não está a dar).
 */
@Composable
internal fun BackupPart(vm: AppViewModel, channel: Channel, playing: ChannelPlayback?, onAddPlaylist: () -> Unit, onTry: (List<String>) -> Unit) {
    val data = vm.content.collectAsStateWithLifecycle().value ?: return
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    if (data.pro != null) return ProSourcesPart(vm, channel, onTry.takeIf { playing != null })
    val id = data.playlist.id
    val backup = remember(prefs.backupPlaylist, playlists, id) { vm.backupOf(id) }
    var choosing by remember(id) { mutableStateOf(false) }
    if (backup == null || choosing) return ChoosePlaylist(vm, id, backup?.id, onAddPlaylist) { choosing = false }
    key(backup.id) { BackupSection(vm, channel, onTry = onTry.takeIf { playing != null }) }
    val s = LocalStrings.current
    Section(null) { MenuRow(s.backupPlaylist, backup.name, chevron = true) { choosing = true } }
}

/** A lista de reserva da lista [id]: uma das outras, ou juntar uma. */
@Composable
private fun ChoosePlaylist(vm: AppViewModel, id: String, chosen: String?, onAdd: () -> Unit, onDone: () -> Unit) {
    val s = LocalStrings.current
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    Section(s.backupPlaylist) {
        Note(s.backupPlaylistSub)
        playlists.filter { it.id != id }.forEach { p ->
            MenuRow(p.name, p.type.kind.label, icon = ItvIcons.Playlist, checked = p.id == chosen) {
                vm.setBackupPlaylist(id, p.id)
                onDone()
            }
        }
        if (chosen != null) {
            MenuRow(s.backupPlaylistNone, null) {
                vm.setBackupPlaylist(id, null)
                onDone()
            }
        }
        MenuRow(s.addPlaylist.trimStart('+', ' '), null, icon = ItvIcons.Add, onClick = onAdd)
    }
}

/** Modo TV Pro: o mesmo canal nas várias listas, da melhor para a pior; carregar numa abre-a já ([onPick]). */
@Composable
private fun ProSourcesPart(vm: AppViewModel, channel: Channel, onPick: ((List<String>) -> Unit)?) {
    val s = LocalStrings.current
    val content by vm.content.collectAsStateWithLifecycle()
    val sources = remember(content, channel.key) { vm.proSources(channel) }
    Section("${s.proSources} · ${channel.name}") {
        Note(s.proSourcesIntro)
        sources.forEach { source ->
            MenuRow(
                listOfNotNull(quality(source.quality), source.playlistName).joinToString(" · "), if (source.down) s.proSourceDown else null,
                subtitle = listOfNotNull(source.channelName, s.sourceHistory(source.history)).joinToString(" · "),
            ) { onPick?.invoke(listOf(source.index.toString())) }
        }
    }
}

private fun quality(q: Int): String? = when (q) {
    ChannelMatch.Quality.SD -> "SD"
    ChannelMatch.Quality.HD -> "HD"
    ChannelMatch.Quality.FHD -> "FHD"
    ChannelMatch.Quality.UHD -> "4K"
    ChannelMatch.Quality.Q8K -> "8K"
    else -> null
}
