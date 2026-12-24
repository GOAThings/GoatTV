package cc.slokker.itv.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.ChannelLogo
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.player.SecondPickerState
import cc.slokker.itv.ui.theme.ItvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A escolha do segundo canal no telemóvel (lista → grupo → canal), com linhas de toque: as da TV
 * só respondem ao comando. A lógica é a mesma da TV ([SecondPickerState]).
 *
 * [title]: nos tablets, o que se está a fazer (juntar um canal, ou mudar este). Lá há espaço para procurar na lista toda, e
 * com uma só lista possível abre-se já nela.
 */
@Composable
internal fun PhoneSecondPicker(
    vm: AppViewModel,
    state: SecondPickerState,
    /** O lugar cujo canal se vai mudar (larga a sua ligação), ou null para um canal novo. */
    replacing: Int?,
    onPick: (PlaylistContent, Channel, String) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
) {
    val s = LocalStrings.current
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val main by vm.content.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val content = state.content
    val group = state.group
    var query by remember(content) { mutableStateOf("") }
    val found by produceState<List<Channel>?>(null, content, query) {
        val text = query.trim()
        if (content == null || text.length < 2) {
            value = null
            return@produceState
        }
        // Fora da thread principal: numa lista grande são dezenas de milhares de nomes.
        value = withContext(Dispatchers.Default) { vm.channelsForSecond(content, SpecialCategory.ALL).asSequence().filter { it.name.contains(text, ignoreCase = true) }.take(MAX_FOUND).toList() }
    }
    if (title != null) LaunchedEffect(Unit) { playlists.filter { vm.secondAllowed(it, replacing) }.singleOrNull()?.let { state.open(vm, scope, it) } }
    Column(modifier.fillMaxWidth().clip(PhoneShapes.Card).background(PhoneColors.Sheet).padding(vertical = 16.dp)) {
        Text(
            group?.name ?: content?.playlist?.name ?: title ?: s.secondChannel,
            color = ItvColors.Text,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Text(
            when {
                group != null -> s.secondPickChannel
                content != null -> s.secondPickGroup
                else -> s.secondPickPlaylist
            },
            color = ItvColors.TextFaint,
            fontSize = 14.sp,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )
        if (title != null && content != null) Field(s.searchChannels, query, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) { query = it }
        when {
            state.loading -> Spinner(Modifier.align(Alignment.CenterHorizontally).padding(24.dp), ItvColors.Ink)

            content == null -> {
                val allowed = playlists.filter { vm.secondAllowed(it, replacing) }
                if (allowed.isEmpty()) Note(s.secondNeedsOther)
                LazyColumn(Modifier.withoutLastLine()) {
                    // As listas permitidas primeiro; as outras ficam no fim, sem toque.
                    items(allowed + (playlists - allowed.toSet()), key = { it.id }) { p ->
                        val ok = p in allowed
                        MenuRow(
                            title = p.name,
                            value = null,
                            chevron = ok,
                            subtitle = when {
                                !ok -> s.secondOneConnection
                                p.id == main?.playlist?.id -> s.currentPlaylist
                                else -> null
                            },
                            onClick = { if (ok) state.open(vm, scope, p) },
                        )
                    }
                }
            }

            found != null -> SecondChannels(content, found.orEmpty(), s.searchNoResults, prefs) { onPick(content, it, it.categoryId) }

            group == null -> {
                val groups = remember(content) { vm.groupsForSecond(content) }
                LazyColumn(Modifier.withoutLastLine()) {
                    items(groups, key = { it.id }) { g ->
                        MenuRow(title = g.name, value = null, chevron = true, onClick = { state.group = g })
                    }
                }
            }

            else -> {
                val channels = remember(content, group) { vm.channelsForSecond(content, group.id) }
                SecondChannels(content, channels, s.noChannelsInGroup, prefs) { onPick(content, it, group.id) }
            }
        }
    }
}

/** Os canais para escolher. */
@Composable
private fun SecondChannels(content: PlaylistContent, channels: List<Channel>, empty: String, prefs: Prefs, onPick: (Channel) -> Unit) {
    if (channels.isEmpty()) Note(empty)
    LazyColumn {
        items(channels, key = { it.uid }) { ch ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(ch) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (prefs.showLogos) {
                    ChannelLogo(ch, 34.dp)
                    Spacer(Modifier.width(12.dp))
                }
                Text(
                    if (prefs.showNumbers) "${ch.num}  ${ch.name}" else ch.name,
                    color = ItvColors.Text,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                // Canal com PIN: pede-o antes de abrir, como na lista dos canais.
                if (prefs.isChannelLocked(content.playlist.id, ch.key)) Icon(ItvIcons.Lock, null, tint = ItvColors.TextFaint, modifier = Modifier.size(15.dp))
            }
        }
    }
}

private const val MAX_FOUND = 200
