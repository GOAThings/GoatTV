package cc.slokker.itv.ui.tablet

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import cc.slokker.itv.data.Journal
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.i18n.capitals
import cc.slokker.itv.ui.mobile.BackupChannelsPage
import cc.slokker.itv.ui.mobile.CheckBackup
import cc.slokker.itv.ui.mobile.CountriesPage
import cc.slokker.itv.ui.mobile.FavoriteListsPage
import cc.slokker.itv.ui.mobile.LocalBarSpace
import cc.slokker.itv.ui.mobile.LocalMenuBack
import cc.slokker.itv.ui.mobile.LockedChannels
import cc.slokker.itv.ui.mobile.MenuAppearance
import cc.slokker.itv.ui.mobile.MenuChannels
import cc.slokker.itv.ui.mobile.MenuGuide
import cc.slokker.itv.ui.mobile.MenuPage
import cc.slokker.itv.ui.mobile.MenuPlayback
import cc.slokker.itv.ui.mobile.MenuRow
import cc.slokker.itv.ui.mobile.Note
import cc.slokker.itv.ui.mobile.PageHeader
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.Picking
import cc.slokker.itv.ui.mobile.PinRows
import cc.slokker.itv.ui.mobile.PlaylistEditRows
import cc.slokker.itv.ui.mobile.PlaylistNameRows
import cc.slokker.itv.ui.mobile.PlaylistUseRows
import cc.slokker.itv.ui.mobile.Section
import cc.slokker.itv.ui.mobile.ToggleRow
import cc.slokker.itv.ui.mobile.title
import cc.slokker.itv.ui.mobile.withoutLastLine
import cc.slokker.itv.ui.settings.Item
import cc.slokker.itv.ui.settings.Route
import cc.slokker.itv.ui.settings.settingItems
import cc.slokker.itv.ui.theme.ItvColors
import kotlinx.coroutines.CoroutineScope

internal fun SettingsPage.title(vm: AppViewModel, s: Strings): String = when (this) {
    is SettingsPage.Menu -> page.title(s)
    is SettingsPage.OfPlaylist -> vm.playlists.value.firstOrNull { it.id == id }?.name ?: s.playlists
    SettingsPage.Licences -> s.licenses
    SettingsPage.Groups -> s.manageGroups
    SettingsPage.Countries -> s.countries
    SettingsPage.ChannelGroups -> s.manageChannels
    is SettingsPage.Channels -> vm.content.value?.categoryName(group) ?: s.manageChannels
    is SettingsPage.Backup -> s.backupChannels
    SettingsPage.FavoriteLists -> s.favoriteLists
}

/**
 * A página à direita. [back]: o nome da página de onde se veio, para voltar a ela (null: não há para onde voltar).
 * [push] abre outra por cima, [sheet] uma janela ao meio. [scope] é o das Definições: apagar uma lista da conta demora, e mudar
 * de página não o interrompe a meio.
 */
@Composable
internal fun SettingsPageView(
    vm: AppViewModel, page: SettingsPage, back: String?, onBack: () -> Unit, push: (SettingsPage) -> Unit, sheet: (SettingsSheet) -> Unit, scope: CoroutineScope,
) {
    // As páginas do telemóvel que se abrem por cima de outra já trazem o título e o Voltar.
    CompositionLocalProvider(LocalMenuBack provides back) {
        when (page) {
            SettingsPage.Countries -> return@CompositionLocalProvider CountriesPage(vm, onBack)
            SettingsPage.FavoriteLists -> return@CompositionLocalProvider FavoriteListsPage(vm, onBack)
            is SettingsPage.Backup -> return@CompositionLocalProvider BackupChannelsPage(vm, page.playlist, onBack)
            else -> Unit
        }
        Column(Modifier.fillMaxSize()) {
            // O nome de uma lista pode mudar com a página aberta (editar, ou no site).
            val playlists by vm.playlists.collectAsStateWithLifecycle()
            val playlist = (page as? SettingsPage.OfPlaylist)?.let { p -> playlists.firstOrNull { it.id == p.id } }
            val title = playlist?.name ?: page.title(vm, LocalStrings.current)
            if (back != null) PageHeader(title, back, onBack) else PageTitle(title)
            when (page) {
                is SettingsPage.Menu -> MenuPageView(vm, page.page, push, sheet)
                is SettingsPage.OfPlaylist -> playlist?.let { PlaylistView(vm, it, push, sheet, scope) }
                SettingsPage.Licences -> Scrolling { Licences(vm) }
                SettingsPage.Groups -> GroupsView(vm) { push(SettingsPage.Countries) }
                SettingsPage.ChannelGroups -> ChannelGroupsView(vm) { push(SettingsPage.Channels(it)) }
                is SettingsPage.Channels -> ChannelsView(vm, page.group)
                SettingsPage.Countries, SettingsPage.FavoriteLists, is SettingsPage.Backup -> Unit
            }
        }
    }
}

/** O título de uma página que não vem de outra, à altura do [PageHeader]. */
@Composable
private fun PageTitle(title: String) {
    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), contentAlignment = Alignment.Center) {
        Text(title, color = ItvColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp))
    }
}

/** As secções de uma página, a deslizar por baixo do título. */
@Composable
private fun Scrolling(rows: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 8.dp, bottom = LocalBarSpace.current),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) { rows() }
        LocalDesktop.current?.ScrollBar(this, scroll)
    }
}

/** As categorias do telemóvel, com o que o iPad tem a mais. */
@Composable
private fun MenuPageView(vm: AppViewModel, page: MenuPage, push: (SettingsPage) -> Unit, sheet: (SettingsSheet) -> Unit) {
    val s = LocalStrings.current
    val pick: (Picking) -> Unit = { sheet(SettingsSheet.Pick(it)) }
    val confirm = remember(page) { mutableStateOf(false) }
    when (page) {
        MenuPage.Playback -> Scrolling { MenuPlayback(vm, pick, onUserAgent = { sheet(SettingsSheet.UserAgent) }, tablet = true) }
        MenuPage.Channels -> Scrolling {
            MenuChannels(vm, pick, onLogoSource = { sheet(SettingsSheet.Countries(logo = true)) }, onFavoriteLists = { push(SettingsPage.FavoriteLists) }) {
                val prefs by vm.prefs.collectAsStateWithLifecycle()
                // Deslizar no vídeo, ou ↑ ↓ num teclado.
                ToggleRow(s.reverseUpDown, prefs.reverseZap, s.reverseUpDownSub) { vm.setPref(Prefs.Key.REVERSE_ZAP, it) }
                OrganizeRows(vm, push)
            }
        }
        MenuPage.Guide -> Scrolling { MenuGuide(vm, pick, confirm, onCountry = { sheet(SettingsSheet.Countries(logo = false)) }) }
        MenuPage.Appearance -> Scrolling { MenuAppearance(vm, pick) }
        MenuPage.History -> HistoryView()
        MenuPage.Parental -> ParentalView(vm) { sheet(SettingsSheet.NewPin) }
    }
}

/** Uma lista: o que no telemóvel é a página dela, e o que a TV deixa arrumar. */
@Composable
private fun PlaylistView(vm: AppViewModel, playlist: Playlist, push: (SettingsPage) -> Unit, sheet: (SettingsSheet) -> Unit, scope: CoroutineScope) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val confirmDelete = remember(playlist.id) { mutableStateOf(false) }
    CheckBackup(vm, playlist.id)
    Scrolling {
        Section(null) {
            PlaylistUseRows(vm, playlist, pick = { sheet(SettingsSheet.Pick(it)) }, onReview = { push(SettingsPage.Backup(playlist.id)) }, onOpened = { })
            MenuRow(s.probeTestList, null, chevron = true, subtitle = s.probeTestListSub) { sheet(SettingsSheet.ListTest(playlist)) }
        }
        Section(s.organize) {
            PlaylistNameRows(vm, playlist)
            // Precisa dos canais: só na lista em uso.
            if (playlist.id == content?.playlist?.id) OrganizeRows(vm, push) else Note(s.organizeUseFirst)
        }
        // Um guia XMLTV a mais, para os canais que o da lista não tem.
        Section(s.guide) {
            val extra = prefs.extraEpg[playlist.id]
            MenuRow(s.epgExtra, extra?.let { Uri.parse(it).host } ?: s.epgExtraNone, chevron = true, subtitle = s.epgExtraSub) { sheet(SettingsSheet.ExtraGuide(playlist)) }
            if (extra != null) MenuRow(s.epgExtraRemove, null) { vm.setExtraEpg(playlist.id, null) }
        }
        // Apagada, deixa de estar nas listas e a página fecha-se sozinha (ver SettingsStack.keeping).
        Section(null) { PlaylistEditRows(vm, playlist, confirmDelete, scope, onEdit = { sheet(SettingsSheet.PlaylistForm(playlist)) }, onRemoved = { }) }
    }
}

/** Arrumar os grupos e os canais da lista em uso. */
@Composable
private fun OrganizeRows(vm: AppViewModel, push: (SettingsPage) -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val hidden = content?.let { prefs.hiddenGroupCount(it.playlist.id) } ?: 0
    MenuRow(s.manageGroups, null, chevron = true, subtitle = s.manageGroupsSub(hidden)) { push(SettingsPage.Groups) }
    MenuRow(s.manageChannels, null, chevron = true, subtitle = s.manageChannelsSub) { push(SettingsPage.ChannelGroups) }
}

/** Cada componente com a sua licença: a lista é a da TV, para haver uma só. */
@Composable
private fun Licences(vm: AppViewModel) {
    val items = settingItems(Route.Licenses, vm, null, null, { _, _, _ -> }, { _, _ -> }, { }, { }, { }, { })
    Section(null) { items.filterIsInstance<Item.Info>().forEach { MenuRow(it.title, null, subtitle = it.value) { } } }
}

/** O diário do player neste aparelho, da linha mais recente para a mais antiga (podem ser centenas: monta-se o que se vê). */
@Composable
private fun HistoryView() {
    val s = LocalStrings.current
    val lines = remember { Journal.entries() }
    if (lines.isEmpty()) return Note(s.playbackHistoryEmpty)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = LocalBarSpace.current)) {
        itemsIndexed(lines) { index, (time, text) ->
            Column(Modifier.settingsCard(index == 0, index == lines.lastIndex)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(text, color = ItvColors.Text, fontSize = 15.sp, lineHeight = 20.sp)
                    Text(time, color = ItvColors.TextFaint, fontSize = 13.sp)
                }
                if (index < lines.lastIndex) CardLine()
            }
        }
    }
}

/** O controlo parental: o PIN, os grupos que o pedem num cartão à parte (como no iPad), e os canais. */
@Composable
private fun ParentalView(vm: AppViewModel, onNewPin: () -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val confirmOff = remember { mutableStateOf(false) }
    val groups = remember(content, prefs.groupOrder, prefs.groupCountries) { vm.orderedGroups(includeHidden = true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = LocalBarSpace.current)) {
        item(key = "pin") { Section(null) { PinRows(vm, confirmOff, onNewPin) } }
        if (prefs.pinHash == null) return@LazyColumn
        if (groups.isNotEmpty()) item(key = "label") { CardLabel(s.lockedGroups) }
        itemsIndexed(groups, key = { _, g -> "g:" + g.id }) { index, g ->
            Box(Modifier.settingsCard(index == 0, index == groups.lastIndex)) {
                ToggleRow(groupName(s, g.id, g.name), prefs.isGroupMarkedLocked(content?.playlist?.id.orEmpty(), g.id)) { vm.toggleGroupLock(g.id) }
            }
        }
        item(key = "channels") { Box(Modifier.padding(top = 14.dp)) { LockedChannels(vm) } }
    }
}

/** "Outros" é o id do grupo dos canais sem grupo: o nome mostra-se na língua da app. */
internal fun groupName(s: Strings, id: String, name: String): String = if (id == PlaylistContent.OTHERS) s.others else name

// ---- Os cartões das listas compridas, montados linha a linha (o Section do telemóvel monta as linhas todas) ----

/** Um bocado do cartão de uma secção: os cantos redondos só na primeira linha e na última. */
internal fun Modifier.settingsCard(first: Boolean, last: Boolean): Modifier {
    val top = if (first) CARD_CORNER else 0.dp
    val bottom = if (last) CARD_CORNER else 0.dp
    return padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(PhoneColors.Section)
        .then(if (last) Modifier.withoutLastLine() else Modifier)
}

/** O título de uma secção, como o do Section. */
@Composable
internal fun CardLabel(title: String) = Text(
    title.capitals(), color = ItvColors.TextFaint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp,
    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 8.dp),
)

/** O traço entre duas linhas do mesmo cartão. */
@Composable
internal fun CardLine() = Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(PhoneColors.RowLine))

private val CARD_CORNER = 16.dp
