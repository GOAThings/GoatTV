package cc.slokker.itv.ui.morph

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.explainPlaylistError
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A escolha de um canal nas páginas de um menu: a lista (podendo ser mais do que uma), o grupo e o canal, ou o nome dele escrito no campo do cimo.
 * É a mesma para juntar um canal aos que estão a dar e para mudar o de um deles ([slot]). [root]: a página onde começa; null, se é o menu todo.
 */
@Stable
internal class ChannelPages(private val vm: AppViewModel, val root: String?, private val slot: () -> Int?) {
    private val loaded = mutableStateMapOf<String, PlaylistContent>()
    private val failed = mutableStateMapOf<String, String>()
    private var query by mutableStateOf("")

    /** O menu fechou-se: da próxima vez não há nada escrito, e uma lista que não abriu volta a tentar. */
    fun reset() {
        loaded.clear()
        failed.clear()
        query = ""
    }

    /** A página [at], se for uma destas; a primeira chama-se [title]. À espera do clique ([alive] a false) não se descarrega nenhuma lista. */
    @Composable
    fun page(at: String?, title: String, icon: ImageVector?, alive: Boolean = true): MorphPage? {
        val playlists by vm.playlists.collectAsStateWithLifecycle()
        val steps = at?.split(CUT, limit = 3).orEmpty()
        val playlist = steps.getOrNull(1)?.let { id -> playlists.firstOrNull { it.id == id } }
        return when {
            at == root -> {
                val allowed = playlists.filter { vm.secondAllowed(it, slot()) }
                // Só podendo ser uma, é logo ela.
                allowed.singleOrNull()?.let { groups(it, title, icon, alive) } ?: lists(title, icon, allowed, playlists - allowed.toSet())
            }
            playlist == null -> null
            steps[0] == LIST -> groups(playlist, playlist.name, ItvIcons.Playlist, alive)
            else -> channels(playlist, steps[2])
        }
    }

    /** As listas permitidas primeiro; as outras ficam no fim, com a razão. */
    @Composable
    private fun lists(title: String, icon: ImageVector?, allowed: List<Playlist>, others: List<Playlist>): MorphPage {
        val s = LocalStrings.current
        val open = vm.content.collectAsStateWithLifecycle().value?.playlist?.id
        return MorphPage(
            title, icon,
            allowed.map { MorphItem(it.id, it.name, ItvIcons.Playlist, value = s.currentPlaylist.takeIf { _ -> it.id == open }, into = LIST + CUT + it.id) } +
                others.map { MorphItem(it.id, it.name, ItvIcons.Playlist, enabled = false) },
            note = if (allowed.isEmpty()) s.secondNeedsOther else s.secondOneConnection.takeIf { others.isNotEmpty() },
        )
    }

    /** O que há em [playlist]: a que está aberta já se sabe; outra vem da cache, ou descarrega-se. */
    @Composable
    private fun content(playlist: Playlist, alive: Boolean): PlaylistContent? {
        val s = LocalStrings.current
        val open by vm.content.collectAsStateWithLifecycle()
        val content = open?.takeIf { it.playlist.id == playlist.id } ?: loaded[playlist.id]
        if (content == null && alive) LaunchedEffect(playlist.id) {
            try {
                loaded[playlist.id] = vm.loadForSecond(playlist)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed[playlist.id] = explainPlaylistError(s, playlist.name, e).title
            }
        }
        return content
    }

    /** Os grupos de uma lista; ao procurar, os canais dela toda. */
    @Composable
    private fun groups(playlist: Playlist, title: String, icon: ImageVector?, alive: Boolean): MorphPage {
        val s = LocalStrings.current
        val content = content(playlist, alive)
        val groups = remember(content, alive) {
            content?.let(vm::groupsForSecond).orEmpty().map { MorphItem(it.id, it.name, into = GROUP + CUT + playlist.id + CUT + it.id) }
        }
        val found by produceState<List<Channel>?>(null, content, query) {
            val text = query.trim()
            // Fora da thread principal: numa lista grande são dezenas de milhares de nomes.
            value = if (content == null || text.length < 2) null else withContext(Dispatchers.Default) {
                vm.channelsForSecond(content, SpecialCategory.ALL).asSequence().filter { it.name.contains(text, ignoreCase = true) }.take(MAX_FOUND).toList()
            }
        }
        val hits = found
        return MorphPage(
            title, icon, if (content == null || hits == null) groups else rows(content, hits) { it.categoryId },
            note = if (content == null) failed[playlist.id] ?: s.loadingShort else s.searchNoResults.takeIf { hits?.isEmpty() == true },
            field = content?.let { PopupField(query, title) { query = it } },
        )
    }

    /** Os canais de um grupo. */
    @Composable
    private fun channels(playlist: Playlist, group: String): MorphPage {
        val s = LocalStrings.current
        val content = content(playlist, alive = true) ?: return MorphPage("", null, emptyList(), s.loadingShort)
        val name = remember(content, group) { vm.groupsForSecond(content).firstOrNull { it.id == group }?.name.orEmpty() }
        val channels = remember(content, group) { vm.channelsForSecond(content, group) }
        return MorphPage(name, null, rows(content, channels) { group }, note = s.noChannelsInGroup.takeIf { channels.isEmpty() })
    }

    @Composable
    private fun rows(content: PlaylistContent, channels: List<Channel>, group: (Channel) -> String): List<MorphItem> {
        val prefs by vm.prefs.collectAsStateWithLifecycle()
        return remember(content, channels, prefs) {
            Rows(channels) { ch ->
                MorphItem(
                    ch.uid.toString(), if (prefs.showNumbers) "${ch.num}  ${ch.name}" else ch.name, channel = ch.takeIf { prefs.showLogos },
                    // Um canal com PIN: pede-o antes de abrir, como na lista dos canais.
                    mark = ItvIcons.Lock.takeIf { prefs.isChannelLocked(content.playlist.id, ch.key) },
                ) { vm.openExtra(content, ch, group(ch), slot()) }
            }
        }
    }

    private companion object {
        const val LIST = "list"
        const val GROUP = "group"
        const val CUT = '\n'
        const val MAX_FOUND = 200
    }
}

/** As páginas para juntar um canal ou, com [engine], para mudar o desse extra. [root]: ver [ChannelPages]. */
@Composable
internal fun rememberChannelPages(vm: AppViewModel, root: String?, engine: Int?): ChannelPages {
    val extra by rememberUpdatedState(engine)
    return remember(vm, root) { ChannelPages(vm, root) { extra?.let { e -> vm.extras.value.indexOfFirst { it.engine == e }.takeIf { it >= 0 } } } }
}

/** Fechado o [menu], as páginas esquecem o que se procurou. */
@Composable
internal fun ChannelPages.ForgetsWith(menu: GrowMenu) {
    if (menu.alive) DisposableEffect(this, menu) { onDispose { reset() } }
}

/** O menu de um botão que é só isso: juntar um canal, ou mudar o do extra [engine]. [face]: o que está escrito nele. */
@Composable
internal fun rememberChannelMenu(
    vm: AppViewModel, engine: Int?, title: String, icon: ImageVector, anchor: MorphAnchor, sizes: GrowSizes = GrowSizes(), kind: GrowKind = GrowKind.BUTTON, face: @Composable () -> Unit,
): GrowMenu {
    val pages = rememberChannelPages(vm, null, engine)
    val own = remember { arrayOfNulls<GrowMenu>(1) }
    val menu = rememberGrowMenu(anchor, sizes, kind, face) { at -> pages.page(at, title, icon, alive = own[0]?.alive == true) ?: MorphPage(title, icon, emptyList()) }
    own[0] = menu
    pages.ForgetsWith(menu)
    return menu
}

/** O mesmo, com o botão: só o ícone. */
@Composable
internal fun ChannelPicker(
    vm: AppViewModel, engine: Int?, title: String, icon: ImageVector, sizes: GrowSizes = GrowSizes(), face: @Composable () -> Unit, button: @Composable (Modifier, open: () -> Unit) -> Unit,
) {
    val morph = LocalMorph.current
    val anchor = remember { MorphAnchor() }
    val menu = rememberChannelMenu(vm, engine, title, icon, anchor, sizes, GrowKind.ICON, face)
    button(Modifier.onPlaced { anchor.at = it }.focusRequester(anchor.focus)) { morph?.open(menu) }
}
