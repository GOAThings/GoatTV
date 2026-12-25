package cc.slokker.itv.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.morph.ChannelSpot
import cc.slokker.itv.ui.morph.MorphHost
import cc.slokker.itv.ui.morph.MorphPage
import cc.slokker.itv.ui.morph.SpotMenu
import cc.slokker.itv.ui.morph.favoritePage

/** Na TV, com várias listas de favoritos: manter OK num canal (ou Menu) diz em quais está, numa forma que sai da linha dele. */
@Stable
internal class FavoriteGrow(private val vm: AppViewModel, host: MorphHost) : SpotMenu(host, TvGrow) {
    @Composable
    override fun page(spot: ChannelSpot, at: String?): MorphPage = favoritePage(vm, spot.channel)
}

/** null: só há os Favoritos de sempre, e a estrela muda-se logo. */
internal val LocalFavoriteGrow = staticCompositionLocalOf<FavoriteGrow?> { null }
