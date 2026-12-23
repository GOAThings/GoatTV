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

/** As listas numa folha em baixo: um toque passa a usar outra (sem ir às Definições), e a última linha junta uma. */
@Composable
internal fun PlaylistSheet(vm: AppViewModel, content: PlaylistContent, onAdd: () -> Unit, onClose: () -> Unit) {
    val s = LocalStrings.current
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    PhoneSheet(s.playlists, onClose) {
        // Modo TV Pro: a que está em uso é a lista única, feita com todas (escolher outra sai dele).
        if (content.pro != null) MenuRow(content.playlist.name, null, ItvIcons.Playlist, checked = true, subtitle = s.proMode, onClick = onClose)
        playlists.forEach { p ->
            val on = p.id == content.playlist.id
            MenuRow(p.name, null, ItvIcons.Playlist, checked = on, subtitle = p.type.kind.label) {
                onClose()
                if (!on) vm.switchPlaylist(p, leavePro = true)
            }
        }
        // O ícone já é um "+".
        MenuRow(s.addPlaylist.trimStart('+', ' '), null, ItvIcons.Add, onClick = onAdd)
    }
}
