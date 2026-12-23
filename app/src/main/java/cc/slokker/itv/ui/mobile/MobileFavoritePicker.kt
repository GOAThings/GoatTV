package cc.slokker.itv.ui.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.FavoriteLists
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings

/**
 * Telemóvel: "Juntar a…" — com várias listas de favoritos ligadas, a estrela pergunta para que lista vai o canal: os
 * Favoritos, uma das listas, ou uma lista nova. Uma folha em baixo, por cima de tudo.
 */
@Composable
internal fun MobileFavoritePicker(vm: AppViewModel, modifier: Modifier = Modifier) {
    val channel by vm.favoritePicker.collectAsStateWithLifecycle()
    val ch = channel ?: return
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val lists = remember(prefs) { vm.favoriteLists() }
    val inFavorites = remember(favorites, ch) { vm.isFavorite(ch) }
    val close = vm::closeFavoritePicker
    PhoneSheet(s.favoriteListAddTo(ch.name), close, modifier) {
        MenuRow(s.favorites, null, icon = ItvIcons.Star, checked = inFavorites) {
            vm.toggleMainFavorite(ch)
            close()
        }
        lists.forEach { l ->
            MenuRow(l.name, null, icon = ItvIcons.StarOutline, checked = ch.key in l.keys, subtitle = s.groupChannels(l.keys.size)) {
                vm.toggleInFavoriteList(ch, l.id)
                close()
            }
        }
        if (lists.size < FavoriteLists.MAX_LISTS) {
            MenuRow(s.favoriteListNew, null, icon = ItvIcons.Add, subtitle = s.favoriteListNewSub) {
                vm.addFavoriteList(ch)
                close()
            }
        }
    }
}
