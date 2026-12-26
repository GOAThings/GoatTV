package cc.slokker.itv.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.leftGoesBack
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.player.PanelScale
import cc.slokker.itv.ui.player.SecondPickerState

/** A escolha de mais um canal no tema "ao lado da imagem": a lista, o grupo e o canal, os mesmos passos dos outros temas (SecondChannelPicker). ← e Voltar recuam um. */
@Composable
internal fun BesideSecond(vm: AppViewModel, state: SecondPickerState, replacing: Int?, onPick: (PlaylistContent, Channel, String) -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val main by vm.content.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val content = state.content
    val group = state.group
    // De onde se vem ao recuar um passo.
    var fromPlaylist by remember { mutableStateOf<String?>(null) }
    var fromGroup by remember { mutableStateOf<String?>(null) }
    val allowed = playlists.filter { vm.secondAllowed(it, replacing) }

    val items: List<Item> = when {
        state.loading -> listOf(Item.Info("wait", s.loadingShort, "", icon = ItvIcons.Playlist))
        content == null -> (allowed + (playlists - allowed.toSet())).map { p ->
            if (p in allowed) {
                Item.Nav("p:" + p.id, p.name, value = s.currentPlaylist.takeIf { p.id == main?.playlist?.id }, icon = ItvIcons.Playlist) {
                    fromPlaylist = "p:" + p.id
                    fromGroup = null
                    state.open(vm, scope, p)
                }
            } else {
                Item.Info("p:" + p.id, p.name, s.secondOneConnection, icon = ItvIcons.Lock)
            }
        }
        group == null -> remember(content) {
            vm.groupsForSecond(content).map { g ->
                // (Sem símbolo, como os grupos na lista.)
                Item.Check("g:" + g.id, g.name, checked = false) {
                    fromGroup = "g:" + g.id
                    state.group = g
                }
            }
        }
        else -> remember(content, group, prefs) {
            vm.channelsForSecond(content, group.id).map { ch ->
                // (Um canal com PIN pede-o ao abrir.)
                val locked = prefs.isChannelLocked(content.playlist.id, ch.key)
                Item.Nav(
                    "c:" + ch.uid, if (prefs.showNumbers) "${ch.num}  ${ch.name}" else ch.name, value = group.name, logo = ch.logo,
                    showLogo = prefs.showLogos && !locked, icon = ItvIcons.Lock.takeIf { locked },
                ) { onPick(content, ch, group.id) }
            }.ifEmpty { listOf(Item.Info("none", s.noChannelsInGroup, "")) }
        }
    }
    val step = when {
        state.loading -> null
        group != null -> s.secondPickChannel
        content != null -> s.secondPickGroup
        allowed.isEmpty() -> s.secondNeedsOther
        else -> s.secondPickPlaylist
    }
    PanelScale(prefs.textScale) {
        Box(Modifier.fillMaxSize().leftGoesBack(enabled = content != null, mirrored = true) { state.back() }) {
            key(state.loading, content, group) {
                BesideItems(items, if (content == null) fromPlaylist else if (group == null) fromGroup else null, rememberBesideLook(prefs), root = content == null, about = { step })
            }
        }
    }
}
