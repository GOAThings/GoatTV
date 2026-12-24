package cc.slokker.itv.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.kind
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.morph.GrowSizes
import cc.slokker.itv.ui.morph.Picker
import cc.slokker.itv.ui.morph.PickerItem
import cc.slokker.itv.ui.theme.ItvColors

/** O nome da lista em uso, por baixo do cumprimento do início: as outras saem dele, e a última linha junta uma. */
@Composable
internal fun PlaylistPill(vm: AppViewModel, content: PlaylistContent, modifier: Modifier = Modifier, onAdd: () -> Unit) {
    val s = LocalStrings.current
    val choices = rememberPlaylistChoices(vm, content)
    Picker(
        // (O ícone já é um "+".)
        { choices.map { p -> PickerItem(p.id, p.name, on = p.current, icon = ItvIcons.Playlist, value = p.detail, act = p.onPick) } + PickerItem("add", s.addPlaylist.trimStart('+', ' '), icon = ItvIcons.Add, act = onAdd) },
        modifier.clip(CircleShape).background(PhoneColors.Tile), ItvColors.TextDim, sizes = GrowSizes.Phone,
    ) { ink ->
        Row(Modifier.height(32.dp).padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ItvIcons.Playlist, null, tint = ink, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(7.dp))
            Text(content.playlist.name, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(2.dp))
            Icon(ItvIcons.Chevron, s.playlists, tint = ink.copy(alpha = 0.6f), modifier = Modifier.size(18.dp).rotate(90f))
        }
    }
}

/** Uma das listas para onde se pode mudar; [onPick] passa a usá-la (nada, se já é a que está em uso). */
internal class PlaylistChoice(val id: String, val name: String, val detail: String, val current: Boolean, val onPick: () -> Unit)

/** As listas para onde se pode mudar sem ir às Definições (ver Picker). */
@Composable
internal fun rememberPlaylistChoices(vm: AppViewModel, content: PlaylistContent): List<PlaylistChoice> {
    val s = LocalStrings.current
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    return remember(content, playlists, s) {
        // Modo TV Pro: a que está em uso é a lista única, feita com todas (escolher outra sai dele).
        val pro = if (content.pro != null) listOf(PlaylistChoice(content.playlist.id, content.playlist.name, s.proMode, true) {}) else emptyList()
        pro + playlists.map { p ->
            val on = p.id == content.playlist.id
            PlaylistChoice(p.id, p.name, p.type.kind.label, on) { if (!on) vm.switchPlaylist(p, leavePro = true) }
        }
    }
}

