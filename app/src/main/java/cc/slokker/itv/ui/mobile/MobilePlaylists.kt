package cc.slokker.itv.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import cc.slokker.itv.ui.theme.ItvColors

/** O nome da lista em uso, por baixo do cumprimento do início: tocar mostra as outras (ver [PlaylistSheet]). */
@Composable
internal fun PlaylistPill(name: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(32.dp).clip(CircleShape).background(PhoneColors.Tile).clickable(onClick = onClick).padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ItvIcons.Playlist, null, tint = ItvColors.TextDim, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            name, color = ItvColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(2.dp))
        Icon(ItvIcons.Chevron, LocalStrings.current.playlists, tint = ItvColors.TextFaint, modifier = Modifier.size(18.dp).rotate(90f))
    }
}

/** Uma das listas para onde se pode mudar; [onPick] passa a usá-la (nada, se já é a que está em uso). */
internal class PlaylistChoice(val id: String, val name: String, val detail: String, val current: Boolean, val onPick: () -> Unit)

/** As listas para onde se pode mudar sem ir às Definições: a folha do telemóvel e o menu dos tablets. */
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

/** As listas numa folha em baixo: um toque passa a usar outra (sem ir às Definições), e a última linha junta uma. */
@Composable
internal fun PlaylistSheet(vm: AppViewModel, content: PlaylistContent, onAdd: () -> Unit, onClose: () -> Unit) {
    val s = LocalStrings.current
    PhoneSheet(s.playlists, onClose) {
        rememberPlaylistChoices(vm, content).forEach { p ->
            MenuRow(p.name, null, ItvIcons.Playlist, checked = p.current, subtitle = p.detail) {
                onClose()
                p.onPick()
            }
        }
        // O ícone já é um "+".
        MenuRow(s.addPlaylist.trimStart('+', ' '), null, ItvIcons.Add, onClick = onAdd)
    }
}
