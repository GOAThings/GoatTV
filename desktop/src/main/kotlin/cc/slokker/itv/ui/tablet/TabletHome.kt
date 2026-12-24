package cc.slokker.itv.ui.tablet

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.desktop.ui.ChannelsPage
import cc.slokker.itv.desktop.ui.HomePage
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.mobile.TabletPage

/** O início e os canais de um grupo: num computador são outras páginas (ver HomePage e ChannelsPage). */
@Composable
internal fun TabletHome(vm: AppViewModel, data: PlaylistContent, current: Channel, playing: Boolean, bottomSpace: Dp, onOpen: (TabletPage) -> Unit, menu: ChannelMenu) =
    HomePage(vm, data, current, playing, bottomSpace, onOpen, menu)

@Composable
internal fun TabletGroup(vm: AppViewModel, data: PlaylistContent, id: String, current: Channel, playing: Boolean, bottomSpace: Dp, menu: ChannelMenu) =
    ChannelsPage(vm, data, id, current, playing, bottomSpace, menu)
