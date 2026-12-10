package cc.slokker.itv.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import cc.slokker.itv.data.FavoriteLists
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.theme.ItvColors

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
    BackHandler(onBack = close)
    Box(modifier.fillMaxSize().background(PhoneColors.Scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close)) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .clip(PhoneShapes.Sheet).background(PhoneColors.Sheet)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
        ) {
            Text(
                s.favoriteListAddTo(ch.name),
                color = ItvColors.Text,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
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
}
