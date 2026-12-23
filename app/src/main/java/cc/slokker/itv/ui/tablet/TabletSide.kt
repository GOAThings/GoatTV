package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.data.SportsHub
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.UpdateState
import cc.slokker.itv.ui.common.Logo
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.TabletPage
import cc.slokker.itv.ui.mobile.rememberPlaylistChoices
import cc.slokker.itv.ui.theme.ItvColors

/**
 * O menu ao lado das páginas: as páginas, os grupos com quantos canais têm e, em baixo, a lista em uso (toca-se para mudar).
 * [compact]: só os ícones (no guia e ao alto); o de cima abre o menu inteiro ([onExpand]).
 */
@Composable
internal fun TabletSide(
    vm: AppViewModel, data: PlaylistContent, page: TabletPage, compact: Boolean, insets: FrameInsets,
    onOpen: (TabletPage) -> Unit, onLockedGroup: (String) -> Unit, onAddPlaylist: () -> Unit, onExpand: () -> Unit, modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val recordings by vm.activeRecordings.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    Row(
        modifier.fillMaxHeight().background(TabletColors.Side)
            // Come os toques: aberto por cima do vídeo, não passam para trás.
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(
            Modifier.weight(1f).fillMaxHeight()
                .padding(start = insets.start.dp + 13.dp, end = 13.dp, top = insets.top.dp + if (compact) 10.dp else 16.dp, bottom = insets.bottom.dp + 8.dp),
            horizontalAlignment = if (compact) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (compact) {
                Box(Modifier.size(50.dp, 46.dp).clip(ItemShape).clickable(onClick = onExpand).semantics { contentDescription = s.groups }, contentAlignment = Alignment.Center) {
                    Icon(TabletIcons.Side, null, tint = ItvColors.TextDim, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.height(9.dp))
            } else {
                Logo(Modifier.padding(start = 12.dp, bottom = 11.dp), size = 25)
            }
            @Composable
            fun item(target: TabletPage, title: String, icon: ImageVector, filled: ImageVector = icon, dot: Color? = null) {
                val on = page == target
                SideItem(title, if (on) filled else icon, on, compact, dot) { onOpen(target) }
            }
            item(TabletPage.Home, s.homeScreen, TabletIcons.HomeOutline, TabletIcons.Home)
            item(TabletPage.Guide, s.tvGuide, ItvIcons.Calendar)
            item(TabletPage.Favorites, s.favorites, ItvIcons.StarOutline, ItvIcons.Star)
            item(TabletPage.Recordings, s.recordings, ItvIcons.RecordSeries, dot = PhoneColors.LiveRed.takeIf { recordings.isNotEmpty() })
            item(TabletPage.Search, s.search, ItvIcons.Search)
            if (SportsHub.ENABLED) item(TabletPage.Sports, s.sportsHub, ItvIcons.Sports)
            // Há versão nova: as Definições dizem o que traz e instalam-na.
            item(TabletPage.Settings, s.settings, ItvIcons.Settings, dot = ItvColors.Sky.takeIf { update is UpdateState.Available })
            if (!compact) {
                PadCaption(s.groups, Modifier.padding(start = 13.dp, top = 13.dp, bottom = 1.dp))
                SideGroups(vm, data, page, Modifier.weight(1f), onOpen, onLockedGroup)
                SidePlaylist(vm, data, onAddPlaylist)
            }
        }
        Spacer(Modifier.width(1.dp).fillMaxHeight().background(TabletColors.Line))
    }
}

private val ItemShape = RoundedCornerShape(12.dp)

/** Uma página do menu. Um ponto ([dot]) diz que há lá alguma coisa: a gravar, ou uma versão nova. */
@Composable
private fun SideItem(title: String, icon: ImageVector, on: Boolean, compact: Boolean, dot: Color?, onClick: () -> Unit) {
    val ink = if (on) ItvColors.Text else ItvColors.TextDim
    Row(
        (if (compact) Modifier.size(50.dp, 48.dp) else Modifier.fillMaxWidth().height(44.dp)).clip(ItemShape)
            .background(if (on) TabletColors.Raised else Color.Transparent).clickable(onClick = onClick)
            .then(if (compact) Modifier.semantics { contentDescription = title } else Modifier.padding(horizontal = 12.dp)),
        horizontalArrangement = if (compact) Arrangement.Center else Arrangement.spacedBy(13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Icon(icon, null, tint = ink, modifier = Modifier.size(if (compact) 26.dp else 24.dp))
            if (dot != null) Box(Modifier.align(Alignment.TopEnd).offset(3.dp, (-3).dp).size(8.dp).clip(CircleShape).background(dot))
        }
        if (!compact) PadText(title, 16f, Modifier.weight(1f), weight = FontWeight.SemiBold, color = ink)
    }
}

/** Os grupos da lista aberta (os Favoritos já estão em cima, e os Recentes no início). Um bloqueado pede o PIN. */
@Composable
private fun SideGroups(vm: AppViewModel, data: PlaylistContent, page: TabletPage, modifier: Modifier, onOpen: (TabletPage) -> Unit, onLockedGroup: (String) -> Unit) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val s = LocalStrings.current
    val groups = remember(data, prefs, favorites, unlocked, s) { vm.groupsWithLocked().filter { it.id != SpecialCategory.RECENT && it.id != SpecialCategory.FAVORITES } }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        items(groups, key = { it.id }) { g ->
            val locked = remember(g.id, prefs, unlocked) { vm.isGroupLocked(g.id) }
            // Contam-se só os grupos à vista (há listas com centenas).
            val count = remember(g.id, data, prefs, favorites, unlocked) { if (locked) 0 else vm.channelsOf(g.id).size }
            val on = page == TabletPage.Group(g.id)
            Row(
                Modifier.fillMaxWidth().height(38.dp).clip(GroupShape).background(if (on) TabletColors.Raised else Color.Transparent)
                    .clickable { if (locked) onLockedGroup(g.id) else onOpen(TabletPage.Group(g.id)) }.padding(horizontal = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PadText(g.name.ifBlank { data.categoryName(g.id) }, 15f, Modifier.weight(1f), weight = FontWeight.SemiBold, color = if (on) ItvColors.Text else ItvColors.TextDim)
                if (locked) Icon(ItvIcons.Lock, null, tint = ItvColors.TextFaint, modifier = Modifier.size(14.dp)) else PadText("$count", 13f, color = ItvColors.TextFaint, digits = true)
            }
        }
    }
}

private val GroupShape = RoundedCornerShape(11.dp)

/** A lista em uso: tocar mostra as outras, e a última linha junta uma. */
@Composable
private fun SidePlaylist(vm: AppViewModel, data: PlaylistContent, onAdd: () -> Unit) {
    val s = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(ItemShape).background(Color.White.copy(alpha = 0.06f)).clickable { open = true }.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ItvIcons.Channels, s.playlists, tint = ItvColors.TextDim, modifier = Modifier.size(24.dp))
            PadText(data.playlist.name, 15f, Modifier.weight(1f), weight = FontWeight.SemiBold, color = ItvColors.TextDim)
            Icon(TabletIcons.Choices, null, tint = ItvColors.TextFaint, modifier = Modifier.size(18.dp))
        }
        if (open) {
            PadPopup({ open = false }, width = 280.dp) {
                val choices = rememberPlaylistChoices(vm, data)
                // Muitas listas deslizam; juntar uma fica sempre à vista.
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(choices, key = { it.id }) { p ->
                        PadMenuRow(p.name, checked = p.current) {
                            open = false
                            p.onPick()
                        }
                    }
                }
                PadMenuLine()
                // Aqui há um ícone ao lado: o texto vem sem o "+" com que começa.
                PadMenuRow(s.addPlaylist.trimStart('+', ' '), ItvIcons.Add) {
                    open = false
                    onAdd()
                }
            }
        }
    }
}
