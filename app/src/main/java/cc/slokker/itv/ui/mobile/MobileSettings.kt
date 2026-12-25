package cc.slokker.itv.ui.mobile

import cc.slokker.itv.data.Journal
import cc.slokker.itv.data.FavoriteLists
import cc.slokker.itv.data.GroupCountries
import cc.slokker.itv.data.ProContent
import cc.slokker.itv.data.ProLineup
import cc.slokker.itv.data.api.DELETE_ACCOUNT_URL
import cc.slokker.itv.data.api.PRIVACY_URL
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.ChannelMatch
import cc.slokker.itv.ui.player.backupRowText
import cc.slokker.itv.ui.player.label
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.MainActivity
import cc.slokker.itv.BuildConfig
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistForm
import cc.slokker.itv.data.PlaylistType
import cc.slokker.itv.data.kind
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.ReportState
import cc.slokker.itv.ui.UpdateState
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.i18n.maskEmail
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import cc.slokker.itv.ui.settings.PhonePage
import cc.slokker.itv.ui.settings.backupSubtitle
import cc.slokker.itv.ui.settings.PhoneSection
import cc.slokker.itv.ui.settings.Setting
import cc.slokker.itv.ui.settings.SettingValues
import cc.slokker.itv.ui.settings.SettingsCatalog
import cc.slokker.itv.ui.settings.saveSetting
import cc.slokker.itv.ui.tablet.LookPicker
import cc.slokker.itv.ui.tablet.tabletColumn
import cc.slokker.itv.ui.theme.Looks

/** As páginas das Definições (o tablet tem mais algumas, ver SettingsPage). */
internal enum class MenuPage { Playback, Channels, Guide, Appearance, Parental, History }

/** O que o ecrã principal se lembra enquanto as Definições estão abertas: o "carregar outra vez" e o relatório a escrever. */
internal class MenuState {
    var confirmLogout by mutableStateOf(false)
    var reporting by mutableStateOf(false)
    var message by mutableStateOf("")
}

/** O que as linhas do ecrã principal abrem: no telemóvel no lugar dele, no tablet ao lado ou numa janela. */
internal class MenuActions(
    val page: (MenuPage) -> Unit,
    val playlist: (Playlist) -> Unit,
    val addPlaylist: () -> Unit,
    val pick: (Picking) -> Unit,
    val report: () -> Unit,
    /** Com PIN, a página do controlo parental e o terminar sessão pedem-no sempre (como na TV). */
    val parentalPin: () -> Unit,
    val logoutPin: () -> Unit,
)

/**
 * O ecrã principal ao lado das páginas (tablet). [open]: a página aberta (o nome dela, ou [MenuSide.playlist]); [row]
 * desenha uma linha, acesa se for a dela; [onLicences] abre as licenças, que no telemóvel não há.
 */
internal class MenuSide(
    val open: String,
    val onLicences: () -> Unit,
    val row: @Composable (title: String, value: String?, icon: ImageVector?, on: Boolean, onClick: () -> Unit) -> Unit,
) {
    companion object {
        const val LICENCES = "licences"
        fun playlist(id: String) = "list:$id"
    }
}

/** Definições do telemóvel: um ecrã curto com as categorias, e uma página para cada. */
@Composable
fun MobileMenu(vm: AppViewModel) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    // Modo TV Pro: os países sem tabela saem das listas em cache (ver AppViewModel.proLineupChoices).
    LaunchedEffect(Unit) { vm.scanProCountries() }
    val resets by vm.pinResets.collectAsStateWithLifecycle()
    var unlockedMenu by remember(resets) { mutableStateOf(!vm.settingsNeedPin()) }
    if (!unlockedMenu) {
        return PinDialog(s.enterPin, onClose = null, rejected = vm::pinRejected) { pin -> vm.unlockSettings(pin).also { if (it) unlockedMenu = true } }
    }
    var page by remember { mutableStateOf<MenuPage?>(null) }
    var choosingPin by remember { mutableStateOf(false) }
    // Com PIN, a página do controlo parental e o terminar sessão pedem-no sempre (como na TV).
    var parentalGate by remember { mutableStateOf(false) }
    var logoutGate by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    // A lista aberta (usar, recarregar, editar, remover) e a que se está a editar.
    var opened by remember { mutableStateOf<Playlist?>(null) }
    var editing by remember { mutableStateOf<Playlist?>(null) }
    val state = remember { MenuState() }
    val confirmPinOff = remember { mutableStateOf(false) }
    var managingGroups by remember { mutableStateOf(false) }
    var editingAgent by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Picking?>(null) }
    if (adding) return PlaylistFormPage(vm) { adding = false }
    editing?.let { p -> return PlaylistFormPage(vm, p) { editing = null; opened = null } }
    opened?.let { p -> return PlaylistPage(vm, p, onEdit = { editing = p }) { opened = null } }
    if (choosingPin) {
        return PinDialog(s.choosePin, onClose = { choosingPin = false }) { pin ->
            vm.setPin(pin)
            choosingPin = false
            true
        }
    }
    if (parentalGate) {
        return PinDialog(s.enterPin, onClose = { parentalGate = false }, rejected = vm::pinRejected) { pin ->
            vm.checkPin(pin).also { if (it) { parentalGate = false; page = MenuPage.Parental } }
        }
    }
    if (logoutGate) {
        return PinDialog(s.enterPin, onClose = { logoutGate = false }, rejected = vm::pinRejected) { pin ->
            vm.checkPin(pin).also { if (it) { logoutGate = false; vm.logoutThisTv() } }
        }
    }
    picking?.let { p -> return PickPage(p) { picking = null } }
    if (managingGroups) return GroupsPage(vm) { managingGroups = false }
    var managingFavoriteLists by remember { mutableStateOf(false) }
    if (managingFavoriteLists) return FavoriteListsPage(vm) { managingFavoriteLists = false }
    var pickingCountry by remember { mutableStateOf<Boolean?>(null) }
    val confirmEpgReset = remember { mutableStateOf(false) }
    pickingCountry?.let { logo -> return EpgCountriesPage(vm, logo) { pickingCountry = null } }
    if (editingAgent) {
        return UserAgentPage(prefs.userAgent, onSave = { vm.setPref(Prefs.Key.USER_AGENT, it.trim().ifEmpty { null }) }) { editingAgent = false }
    }
    val pick: (Picking) -> Unit = { picking = it }
    page?.let { BackHandler { page = null } }
    // (Cada página começa do princípio, e ao voltar as Definições estão onde ficaram.)
    val rootAt = rememberScrollState()
    val pageAt = key(page) { rememberScrollState() }
    Column(Modifier.fillMaxSize().verticalScroll(if (page == null) rootAt else pageAt).padding(bottom = LocalBarSpace.current), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (val open = page) {
            null -> {
                BringsMenu()
                Text(s.settings, color = ItvColors.Text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 6.dp))
                MenuRoot(
                    vm, state,
                    MenuActions(
                        page = { page = it }, playlist = { opened = it }, addPlaylist = { adding = true }, pick = pick,
                        report = { state.reporting = !state.reporting }, parentalPin = { parentalGate = true }, logoutPin = { logoutGate = true },
                    ),
                )
            }
            else -> {
                PageHeader(open.title(s), s.settings) { page = null }
                when (open) {
                    MenuPage.Playback -> MenuPlayback(vm, pick, onUserAgent = { editingAgent = true })
                    MenuPage.Channels -> MenuChannels(vm, pick, onLogoSource = { pickingCountry = true }, onFavoriteLists = { managingFavoriteLists = true }) {
                        MenuRow(s.visibleGroups, null, chevron = true) { managingGroups = true }
                    }
                    MenuPage.Guide -> MenuGuide(vm, pick, confirmEpgReset, onCountry = { pickingCountry = false })
                    MenuPage.Appearance -> MenuAppearance(vm, pick)
                    MenuPage.History -> MenuHistory()
                    MenuPage.Parental -> MenuParental(vm, confirmPinOff, onNewPin = { choosingPin = true })
                }
            }
        }
    }
}

internal fun MenuPage.title(s: Strings): String = when (this) {
    MenuPage.Playback -> s.playback
    MenuPage.Channels -> s.manageChannels
    MenuPage.Guide -> s.guide
    MenuPage.Appearance -> s.settingsAppearance
    MenuPage.Parental -> s.parental
    MenuPage.History -> s.playbackHistory
}

/**
 * O que está no ecrã principal das Definições: a lista em uso, as outras, as categorias e a conta. No telemóvel é o ecrã
 * todo; no tablet fica à esquerda da página aberta ([side]).
 */
@Composable
internal fun MenuRoot(vm: AppViewModel, state: MenuState, actions: MenuActions, side: MenuSide? = null) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val proCountries by vm.proCountries.collectAsStateWithLifecycle()
    val email by vm.email.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val report by vm.report.collectAsStateWithLifecycle()
    val format by vm.streamFormat.collectAsStateWithLifecycle()
    val values = SettingValues(prefs, format)
    fun label(setting: Setting.Choice) = setting.label(s, values, phone = true)

    /** Uma linha: a do telemóvel, ou a do tablet (com [sideIcon]), acesa quando [page] é a página aberta. */
    @Composable
    fun Entry(
        title: String, value: String?, icon: ImageVector? = null, page: String? = null, chevron: Boolean = false, subtitle: String? = null, sideIcon: ImageVector? = icon,
        onClick: () -> Unit,
    ) {
        if (side == null) MenuRow(title, value, icon, chevron = chevron, subtitle = subtitle, onClick = onClick) else side.row(title, value, sideIcon, page == side.open, onClick)
    }

    // A lista em uso em destaque, como o canal atual nas Definições da TV; as outras por baixo.
    content?.let { c ->
        val type = c.playlist.type.kind.label
        PlaylistCard(
            c.playlist.name, "${if (c.pro != null) s.proMode else type} · ${s.groupChannels(c.channels.size)}",
            chevron = side == null || LocalDesktop.current != null, on = side?.open == MenuSide.playlist(c.playlist.id),
        ) { if (c.pro == null) actions.playlist(c.playlist) }
    }
    // Como na TV: cada lista abre-se (usar, recarregar, editar, remover) e há sempre "Adicionar lista".
    val others = playlists.filter { it.id != content?.playlist?.id }
    Section(s.playlists) {
        // Modo TV Pro: uma lista só, feita com todas estas (ver ProLineup).
        val proOptions = listOf<Pair<Any?, String>>(null to s.settingOff) + vm.proLineupChoices(proCountries).map { it to ProContent.lineupName(it) }
        Entry(s.proMode, prefs.proLineup?.let { ProContent.lineupName(it) } ?: s.settingOff, ItvIcons.Playlist, chevron = true, subtitle = s.proModeSub) {
            actions.pick(Picking(s.proMode, proOptions, prefs.proLineup) { v -> vm.setProLineup(v as String?) })
        }
        others.forEach { p -> Entry(p.name, p.type.kind.label, ItvIcons.Playlist, MenuSide.playlist(p.id), chevron = true) { actions.playlist(p) } }
        // Nos tablets o ícone já é um "+".
        Entry(if (side == null) s.addPlaylist else s.addPlaylist.trimStart('+', ' '), null, ItvIcons.Playlist, chevron = true, sideIcon = ItvIcons.Add) { actions.addPlaylist() }
    }
    Section(s.sectionWatching) {
        Entry(
            s.playback, label(SettingsCatalog.STREAM_FORMAT).substringBefore(" ") + ", " + label(SettingsCatalog.BUFFER).substringBefore(" ("), ItvIcons.PlayCircle,
            MenuPage.Playback.name, chevron = true,
        ) { actions.page(MenuPage.Playback) }
        Entry(s.manageChannels, label(SettingsCatalog.PHONE_STARTUP), ItvIcons.SwapVert, MenuPage.Channels.name, chevron = true) { actions.page(MenuPage.Channels) }
        Entry(s.guide, label(SettingsCatalog.EPG_REFRESH), ItvIcons.Calendar, MenuPage.Guide.name, chevron = true) { actions.page(MenuPage.Guide) }
    }
    Section(s.sectionInterface) {
        Entry(s.settingsAppearance, label(SettingsCatalog.LANGUAGE) + ", " + label(SettingsCatalog.ACCENT), ItvIcons.Palette, MenuPage.Appearance.name, chevron = true) {
            actions.page(MenuPage.Appearance)
        }
    }
    Section(s.sectionLibrary) {
        Entry(s.parental, if (prefs.pinHash == null) s.settingOff else s.settingOn, ItvIcons.Lock, MenuPage.Parental.name, chevron = true) {
            if (prefs.pinHash != null) actions.parentalPin() else actions.page(MenuPage.Parental)
        }
        Entry(s.playbackHistory, null, ItvIcons.History, MenuPage.History.name, chevron = true, subtitle = s.playbackHistorySub) { actions.page(MenuPage.History) }
        Entry(s.sendReport, when (val r = report) { ReportState.Sending -> "…"; is ReportState.Sent -> r.id; else -> null }, ItvIcons.Report, chevron = true) { actions.report() }
        if (state.reporting) {
            Field(s.sendReportSub, state.message, Modifier.padding(horizontal = 12.dp)) { state.message = it }
            MenuRow(s.sendReport, "→") { vm.sendReport(state.message); state.reporting = false; state.message = "" }
        }
        // Carregar outra vez para confirmar (como na TV).
        if (!local) Entry(if (state.confirmLogout) s.pressAgainToConfirm else s.logout, email?.let(::maskEmail), ItvIcons.Account) {
            when {
                !state.confirmLogout -> state.confirmLogout = true
                vm.logoutNeedsPin() -> { state.confirmLogout = false; actions.logoutPin() }
                else -> vm.logoutThisTv()
            }
        }
        // Sem conta: ligar a conta passa as definições deste telemóvel para lá e sincroniza tudo.
        else Entry(s.connectAccount, null, ItvIcons.Account, chevron = true, onClick = vm::connectAccount)
        when (val u = update) {
            is UpdateState.Available -> Entry(u.release.version, null, ItvIcons.Update) { vm.installUpdate() }
            is UpdateState.Downloading -> Entry(u.release.version, "${(u.progress * 100).toInt()}%", ItvIcons.Update) { }
            is UpdateState.Ready -> Entry(s.updateInstall, u.release.version, ItvIcons.Update) { vm.installUpdate() }
            is UpdateState.Installing -> Entry(s.installing, null, ItvIcons.Update) { }
            UpdateState.UpToDate -> Entry(s.upToDate, BuildConfig.VERSION_NAME, ItvIcons.Update) { vm.checkForUpdate(true) }
            else -> Entry(s.checkUpdates, BuildConfig.VERSION_NAME, ItvIcons.Update) { vm.checkForUpdate(true) }
        }
        // Abrem no browser: o site tem o seu próprio login.
        Entry(s.privacyPolicy, null, chevron = true, sideIcon = ItvIcons.Globe) { openWeb(context, PRIVACY_URL) }
        if (side != null) Entry(s.licenses, null, ItvIcons.Teletext, MenuSide.LICENCES) { side.onLicences() }
        if (!local) Entry(s.deleteAccount, null, chevron = true, sideIcon = ItvIcons.Delete) { openWeb(context, DELETE_ACCOUNT_URL) }
    }
    Text("GoatTV ${BuildConfig.VERSION_NAME}", color = ItvColors.TextFaint, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = TextAlign.Center)
}

/** Reprodução. [tablet]: com o que o iPad tem a mais do que o telemóvel. */
@Composable
internal fun MenuPlayback(vm: AppViewModel, pick: (Picking) -> Unit, onUserAgent: () -> Unit, tablet: Boolean = false) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val format by vm.streamFormat.collectAsStateWithLifecycle()
    var recordingVolume by remember { mutableStateOf(vm.recordingVolume()) }
    val pipSupported = (LocalContext.current as? MainActivity)?.pipSupported == true
    CatalogSections(PhonePage.PLAYBACK, vm, SettingValues(prefs, format), pick, after = { section ->
        // Os ajustes da imagem não chegam a todo o vídeo: diz-se por baixo deles.
        if (section == PhoneSection.PICTURE) {
            Text(s.pictureSub, color = ItvColors.TextFaint, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp))
            // O aumento da imagem gasta mais energia, e a IA volta atrás sozinha.
            Text(s.upscaleSub, color = ItvColors.TextFaint, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
        }
    }) { setting ->
        when (setting) {
            // Só nos telemóveis com janela pequena.
            SettingsCatalog.PIP -> {
                if (pipSupported) ToggleRow(s.pictureInPicture, prefs.pipEnabled) { vm.setPref(Prefs.Key.PIP_ENABLED, it) }
                true
            }
            SettingsCatalog.USER_AGENT -> {
                MenuRow(s.userAgent, prefs.userAgent.ifBlank { s.userAgentDefault }, chevron = true, onClick = onUserAgent)
                true
            }
            // Põe os quatro ajustes da imagem no 0.
            SettingsCatalog.PICTURE_RESET -> {
                MenuRow(s.pictureReset, null) { vm.setPrefs(Prefs.Picture.KEYS.associateWith { 0 }) }
                true
            }
            // Esquece as fontes que falharam: os canais voltam a abrir primeiro pela lista principal.
            SettingsCatalog.FAILOVERS_CLEAR -> {
                MenuRow(s.failoversClear, null, subtitle = s.failoversClearSub) { vm.clearFailovers() }
                true
            }
            // Onde gravar (no aparelho ou num disco USB): é deste aparelho, não vai para a conta.
            SettingsCatalog.RECORD_STORAGE -> {
                val volumes = vm.recordingVolumes()
                MenuRow(s.recordingLocation, volumes.firstOrNull { it.first == recordingVolume }?.second, chevron = true) {
                    pick(Picking(s.recordingLocation, volumes, recordingVolume) { v -> (v as? String)?.let { vm.setRecordingVolume(it); recordingVolume = it } })
                }
                true
            }
            // No tablet, por cima do atraso ao mudar de canal (como no iPad), a imagem que fica enquanto se muda.
            SettingsCatalog.ZAP_DELAY -> {
                if (tablet) ToggleRow(s.freezeFrame, prefs.freezeFrame) { vm.setPref(Prefs.Key.FREEZE_FRAME, it) }
                false
            }
            else -> false
        }
    }
}

/** Canais. [groups]: a linha dos grupos (no telemóvel mostram-se e escondem-se; no tablet também se arrumam, e os canais). */
@Composable
internal fun MenuChannels(vm: AppViewModel, pick: (Picking) -> Unit, onLogoSource: () -> Unit, onFavoriteLists: () -> Unit, groups: @Composable () -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val format by vm.streamFormat.collectAsStateWithLifecycle()
    CatalogSections(PhonePage.CHANNELS, vm, SettingValues(prefs, format), pick) { setting ->
        when (setting) {
            SettingsCatalog.LOGO_SOURCE -> {
                if (vm.epgPickerAvailable) MenuRow(s.logoSource, null, chevron = true, onClick = onLogoSource)
                true
            }
            SettingsCatalog.VISIBLE_GROUPS -> {
                groups()
                true
            }
            SettingsCatalog.FAVORITE_LISTS -> {
                MenuRow(s.favoriteLists, if (prefs.favoriteListsOn) s.on else s.off, chevron = true, subtitle = s.favoriteListsSub, onClick = onFavoriteLists)
                true
            }
            else -> false
        }
    }
}

/** Guia. Depois das definições, no mesmo cartão: o guia de um país, repor as escolhas e atualizar. */
@Composable
internal fun MenuGuide(vm: AppViewModel, pick: (Picking) -> Unit, confirmReset: MutableState<Boolean>, onCountry: () -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val format by vm.streamFormat.collectAsStateWithLifecycle()
    val epgMappings by vm.epgMappings.collectAsStateWithLifecycle()
    CatalogSections(PhonePage.GUIDE, vm, SettingValues(prefs, format), pick, after = { section ->
        if (section == PhoneSection.MAIN) {
            if (vm.epgPickerAvailable) MenuRow(s.epgCountryGuide, null, chevron = true, onClick = onCountry)
            if (vm.epgPickerAvailable && epgMappings.isNotEmpty()) {
                MenuRow(if (confirmReset.value) s.pressAgainToConfirm else s.epgResetAll, null) {
                    if (confirmReset.value) vm.resetEpgMappings()
                    confirmReset.value = !confirmReset.value
                }
            }
            MenuRow(s.refreshEpg, null, onClick = vm::refreshEpg)
        }
    }) { false }
}

@Composable
internal fun MenuAppearance(vm: AppViewModel, pick: (Picking) -> Unit) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val format by vm.streamFormat.collectAsStateWithLifecycle()
    val desktop = LocalDesktop.current
    // Num ecrã grande, as cores da app.
    if (Looks.on) LookPicker(vm)
    CatalogSections(PhonePage.APPEARANCE, vm, SettingValues(prefs, format), pick, after = { if (it == PhoneSection.MAIN) desktop?.AppearanceRows(pick) }) { false }
}

/** O diário do player neste aparelho (o mesmo que vai no relatório), da linha mais recente para a mais antiga. */
@Composable
private fun MenuHistory() {
    val s = LocalStrings.current
    val lines = remember { Journal.entries() }
    Section(null) {
        if (lines.isEmpty()) MenuRow(s.playbackHistoryEmpty, null) { }
        lines.forEach { (time, text) -> MenuRow(text, null, subtitle = time) { } }
    }
}

/** Controlo parental (já com o PIN dado): o PIN, os grupos e os canais que o pedem. */
@Composable
private fun MenuParental(vm: AppViewModel, confirmOff: MutableState<Boolean>, onNewPin: () -> Unit) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    Section(null) { PinRows(vm, confirmOff, onNewPin) }
    val groups = if (prefs.pinHash != null) vm.orderedGroups(includeHidden = true) else emptyList()
    if (groups.isNotEmpty()) {
        Section(LocalStrings.current.lockedGroups) {
            groups.forEach { g -> ToggleRow(g.name, vm.isGroupLockedSetting(g.id)) { vm.toggleGroupLock(g.id) } }
        }
    }
    LockedChannels(vm)
}

/** Pôr, mudar ou tirar o PIN (carregando outra vez para confirmar), e se as Definições o pedem. */
@Composable
internal fun PinRows(vm: AppViewModel, confirmOff: MutableState<Boolean>, onNewPin: () -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    if (prefs.pinHash == null) return MenuRow(s.setPin, null, onClick = onNewPin)
    ToggleRow(s.protectSettings, prefs.settingsPin) { vm.setPref(Prefs.Key.SETTINGS_PIN, it) }
    MenuRow(s.changePin, null, onClick = onNewPin)
    MenuRow(if (confirmOff.value) s.pressAgainToConfirm else s.parentalOff, null) {
        if (confirmOff.value) {
            vm.setPin(null)
            vm.showToast(s.parentalOffToast)
        }
        confirmOff.value = !confirmOff.value
    }
}

/** Os canais com PIN (bloqueiam-se no botão do cadeado, por baixo do vídeo): desligar aqui. */
@Composable
internal fun LockedChannels(vm: AppViewModel) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    if (prefs.pinHash == null) return
    val locked = remember(prefs.lockedChannels) { vm.lockedChannels() }
    Section(s.lockedChannels) {
        if (locked.isEmpty()) MenuRow(s.lockedChannelsEmpty, null) { }
        locked.forEach { ch -> ToggleRow(ch.name, true) { vm.toggleChannelLock(ch) } }
    }
}

/** A lista em uso, no topo das Definições. No tablet, sem seta e com um contorno quando é a página aberta ([on]). */
@Composable
private fun PlaylistCard(name: String, detail: String, chevron: Boolean = true, on: Boolean = false, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Row(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(PhoneShapes.Card)
            .background(Brush.linearGradient(listOf(PhoneColors.HeroTop, PhoneColors.PlaylistCardBottom)))
            .then(if (on) Modifier.border(1.dp, ItvColors.Ink.copy(alpha = 0.3f), PhoneShapes.Card) else Modifier).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(accent.brush), contentAlignment = Alignment.Center) {
            Icon(ItvIcons.Playlist, null, tint = ItvColors.OnAccent, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = ItvColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = ItvColors.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (chevron) Icon(ItvIcons.Chevron, null, tint = ItvColors.TextDim, modifier = Modifier.size(20.dp))
    }
}

/** Uma lista: usá-la, recarregar os canais, editar e remover (como Listas → a lista, na TV). */
@Composable
private fun PlaylistPage(vm: AppViewModel, playlist: Playlist, onEdit: () -> Unit, onClose: () -> Unit) {
    val s = LocalStrings.current
    val content by vm.content.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val confirmDelete = remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Picking?>(null) }
    var reviewing by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    CheckBackup(vm, playlist.id)
    picking?.let { p -> return PickPage(p) { picking = null } }
    if (reviewing) return BackupChannelsPage(vm, playlist.id) { reviewing = false }
    if (testing) {
        val guide = if (playlist.id == content?.playlist?.id) content?.guideUrl else null
        LaunchedEffect(playlist.id) { vm.listProbe.clear(); vm.listProbe.start(playlist, guide) }
        BackHandler { testing = false }
        return SubPage(s.probeTestList, { testing = false }) { ListTestRows(vm) }
    }
    BackHandler(onBack = onClose)
    SubPage(playlist.name, onClose) {
        PlaylistUseRows(vm, playlist, { picking = it }, onReview = { reviewing = true }, onOpened = onClose)
        PlaylistNameRows(vm, playlist)
        MenuRow(s.probeTestList, null, chevron = true, subtitle = s.probeTestListSub) { testing = true }
        PlaylistEditRows(vm, playlist, confirmDelete, scope, onEdit, onRemoved = onClose)
    }
}

/** Conta quantos canais da lista [playlistId] a lista de reserva dela tem (o subtítulo da linha "Lista de reserva"). */
@Composable
internal fun CheckBackup(vm: AppViewModel, playlistId: String) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    LaunchedEffect(playlistId, prefs.backupPlaylist[playlistId], prefs.backupChannels, prefs.backupMode) { vm.checkBackupCoverage(playlistId) }
}

/** Usar a lista, recarregar os canais ([onOpened]: a lista vai abrir-se) e a lista de reserva dela ([onReview]: canal a canal). */
@Composable
internal fun PlaylistUseRows(vm: AppViewModel, playlist: Playlist, pick: (Picking) -> Unit, onReview: () -> Unit, onOpened: () -> Unit) {
    val s = LocalStrings.current
    val content by vm.content.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val coverage by vm.backupCoverage.collectAsStateWithLifecycle()
    val isCurrent = playlist.id == content?.playlist?.id
    val others = playlists.filter { it.id != playlist.id }
    val backup = vm.backupOf(playlist.id)
    val manual = vm.backupManual(playlist.id)
    if (!isCurrent) MenuRow(s.usePlaylist, null) { vm.switchPlaylist(playlist, leavePro = true); onOpened() }
    if (isCurrent) s.subscriptionOf(content?.account)?.let { MenuRow(s.subscription, it) {} }
    // Modo TV Pro: esta lista entra (ou não) na lista única.
    if (prefs.proLineup != null) ToggleRow(s.proUseList, playlist.id !in prefs.proSkip, s.proUseListSub) { vm.setProMember(playlist.id, it) }
    MenuRow(s.reloadChannels, null) {
        if (isCurrent) vm.reloadPlaylist() else vm.switchPlaylist(playlist)
        onOpened()
    }
    // A lista de reserva (como na TV): escolhe-se numa página própria; o subtítulo diz quantos canais ela tem.
    if (others.isNotEmpty()) {
        MenuRow(s.backupPlaylist, backup?.name ?: s.backupPlaylistNone, chevron = true, subtitle = backupSubtitle(s, backup, coverage[playlist.id])) {
            val options = listOf<Pair<Any?, String>>(null to s.backupPlaylistNone) + others.map { it.id to it.name }
            pick(Picking(s.backupPlaylist, options, backup?.id) { v -> vm.setBackupPlaylist(playlist.id, v as String?) })
        }
        if (backup != null) {
            MenuRow(s.backupMode, if (manual) s.backupModeManual else s.backupChannelAuto, chevron = true) {
                val options = listOf<Pair<Any?, String>>(false to s.backupChannelAuto, true to s.backupModeManual)
                pick(Picking(s.backupMode, options, manual) { v -> vm.setBackupManual(playlist.id, v == true) })
            }
            MenuRow(s.backupChannels, null, chevron = true, subtitle = s.backupChannelsSub, onClick = onReview)
        }
    }
}

/** Juntar as versões do mesmo canal, e as regras dos nomes (que se mudam no site). */
@Composable
internal fun PlaylistNameRows(vm: AppViewModel, playlist: Playlist) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    ToggleRow(s.mergeVariants, playlist.id in prefs.mergeVariants, s.mergeVariantsSub) { vm.setMergeVariants(playlist.id, it) }
    prefs.nameRules[playlist.id]?.let { rules -> MenuRow(s.nameRules, "${rules.size}", subtitle = s.nameRulesSub) {} }
}

/** Editar a lista, e removê-la (carregando outra vez para confirmar). [scope]: onde corre o apagar, que pode ir à conta. */
@Composable
internal fun PlaylistEditRows(vm: AppViewModel, playlist: Playlist, confirmDelete: MutableState<Boolean>, scope: CoroutineScope, onEdit: () -> Unit, onRemoved: () -> Unit) {
    val s = LocalStrings.current
    val local by vm.local.collectAsStateWithLifecycle()
    MenuRow(s.edit, null, chevron = true, onClick = onEdit)
    MenuRow(
        if (confirmDelete.value) s.removePlaylistConfirm else s.removePlaylist,
        if (confirmDelete.value || local) null else s.removePlaylistAccountSub,
    ) {
        if (!confirmDelete.value) {
            confirmDelete.value = true
        } else {
            confirmDelete.value = false
            scope.launch {
                val error = vm.deletePlaylist(playlist)
                vm.showToast(error ?: s.playlistRemoved)
                if (error == null) onRemoved()
            }
        }
    }
}

/**
 * As linhas da página [page] do catálogo, cada secção no seu cartão. [custom] desenha as linhas que esta página faz
 * à sua maneira (devolve true quando a desenhou, ou a escondeu); [after] junta outras no fim do cartão de uma secção.
 */
@Composable
private fun CatalogSections(
    page: PhonePage,
    vm: AppViewModel,
    values: SettingValues,
    open: (Picking) -> Unit,
    after: @Composable (PhoneSection) -> Unit = {},
    custom: @Composable (Setting) -> Boolean,
) {
    val s = LocalStrings.current
    // Num computador há umas que não querem dizer nada.
    val desktop = LocalDesktop.current
    SettingsCatalog.phone(page).forEach { (section, all) ->
        val settings = if (desktop == null) all else all.filter(desktop::shows)
        Section(section.title?.invoke(s)) {
            settings.forEach { setting ->
                if (!custom(setting)) {
                    when (setting) {
                        // (Num computador cabem as explicações, como na TV.)
                        is Setting.Choice -> PickRow(setting.title(s), setting.phoneOptions(s), setting.read(values), open, subtitle = setting.subtitle?.takeIf { desktop?.explains(setting) == true }?.invoke(s)) {
                            vm.saveSetting(setting, it)
                        }
                        is Setting.Toggle -> ToggleRow(setting.title(s), setting.read(values.prefs), setting.subtitle?.takeIf { desktop?.explains(setting) == true }?.invoke(s)) { vm.setPref(setting.key, it) }
                        is Setting.Custom -> Unit
                    }
                }
            }
            after(section)
            desktop?.SectionRows(page, section, vm, open)
        }
    }
}

/** O valor numa fila: as explicações longas ficam para a lista de opções. */
private fun shortLabel(label: String) = if (label.length > 24) label.substringBefore(" (") else label

/** Uma escolha aberta numa página própria (no tablet, numa janela), com as opções todas à vista. */
internal class Picking(val title: String, val options: List<Pair<Any?, String>>, val selected: Any?, val onPick: (Any?) -> Unit)

@Composable
private fun PickRow(title: String, options: List<Pair<Any?, String>>, value: Any?, open: (Picking) -> Unit, subtitle: String? = null, onPick: (Any?) -> Unit) {
    MenuRow(title, options.firstOrNull { it.first == value }?.second?.let(::shortLabel), chevron = true, subtitle = subtitle) { open(Picking(title, options, value, onPick)) }
}

@Composable
private fun PickPage(picking: Picking, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    SubPage(picking.title, onClose) {
        picking.options.forEach { (value, label) ->
            MenuRow(label, null, checked = value == picking.selected) {
                picking.onPick(value)
                onClose()
            }
        }
    }
}

@Composable
private fun GroupsPage(vm: AppViewModel, onClose: () -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    var countries by remember { mutableStateOf(false) }
    if (countries) {
        CountriesPage(vm) { countries = false }
        return
    }
    BackHandler(onBack = onClose)
    SubPage(s.visibleGroups, onClose) {
        // Com muitos países na lista (quando os grupos se percebem), primeiro os países.
        val counts = vm.groupCountryCounts()
        if (counts.count { it.first != GroupCountries.NONE } > 1) {
            val chosen = vm.groupCountries()
            MenuRow(s.countries, if (chosen.isEmpty()) s.countriesAll else s.countriesSome(chosen.size, counts.size), chevron = true) { countries = true }
        }
        ToggleRow(s.favoritesStar, prefs.showFavoritesGroup) { vm.setPref(Prefs.Key.SHOW_FAVORITES_GROUP, it) }
        ToggleRow(s.all, prefs.showAllGroup) { vm.setPref(Prefs.Key.SHOW_ALL_GROUP, it) }
        ToggleRow(s.recents, prefs.showRecentGroup) { vm.setPref(Prefs.Key.SHOW_RECENT_GROUP, it) }
        val id = content?.playlist?.id
        if (id != null) {
            vm.orderedGroups(includeHidden = true).forEach { g ->
                ToggleRow(g.name, !prefs.isHidden(id, g.id)) { visible -> vm.setGroupHidden(g.id, !visible) }
            }
        }
    }
}

/** O filtro de países da lista em uso: só os grupos dos países marcados ficam à vista (nenhum marcado = todos). */
@Composable
internal fun CountriesPage(vm: AppViewModel, onClose: () -> Unit) {
    val s = LocalStrings.current
    // Para redesenhar quando a escolha muda.
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    BackHandler(onBack = onClose)
    SubPage(s.countries, onClose) {
        val chosen = remember(prefs) { vm.groupCountries() }
        if (chosen.isNotEmpty()) MenuRow(s.countriesClear, null) { vm.clearGroupCountries() }
        vm.groupCountryCounts().forEach { (code, n) ->
            MenuRow(s.countryName(code), null, checked = code in chosen, subtitle = s.groupsCount(n)) { vm.setGroupCountry(code, code !in chosen) }
        }
    }
}

@Composable
private fun UserAgentPage(initial: String, onSave: (String) -> Unit, onClose: () -> Unit) {
    val s = LocalStrings.current
    var text by remember { mutableStateOf(initial) }
    BackHandler(onBack = onClose)
    SubPage(s.userAgent, onClose) {
        Field(s.userAgentSub, text, Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) { text = it }
        MenuRow(s.save, null) {
            onSave(text)
            onClose()
        }
    }
}

/** Várias listas de favoritos: ligar e, ligado, as listas da lista aberta (mudar o nome, apagar) e juntar uma. */
@Composable
internal fun FavoriteListsPage(vm: AppViewModel, onClose: () -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    // A lista aberta (o nome a escrever) e a que está à espera do segundo toque para apagar.
    var editing by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = { if (editing != null) editing = null else onClose() })
    SubPage(s.favoriteLists, onClose) {
        ToggleRow(s.favoriteLists, prefs.favoriteListsOn, s.favoriteListsSub) { vm.setPref(Prefs.Key.FAVORITE_LISTS_ON, it) }
        if (!prefs.favoriteListsOn || content == null) return@SubPage
        val lists = remember(prefs, content) { vm.favoriteLists() }
        lists.forEach { l ->
            val open = editing
            if (open?.first == l.id) {
                Field(s.favoriteListRename, open.second, Modifier.padding(horizontal = 12.dp).padding(vertical = 8.dp)) { editing = l.id to it }
                MenuRow(s.save, null) {
                    vm.renameFavoriteList(l.id, open.second)
                    editing = null
                }
                MenuRow(if (confirmDelete == l.id) s.pressAgainToConfirm else s.favoriteListDelete, null, subtitle = s.favoriteListDeleteSub) {
                    if (confirmDelete == l.id) {
                        vm.removeFavoriteList(l.id)
                        confirmDelete = null
                        editing = null
                    } else {
                        confirmDelete = l.id
                    }
                }
            } else {
                MenuRow(l.name, l.keys.size.toString(), chevron = true) {
                    confirmDelete = null
                    editing = l.id to l.name
                }
            }
        }
        if (lists.size < FavoriteLists.MAX_LISTS) MenuRow(s.favoriteListNew, null, subtitle = s.favoriteListNewSub) { vm.addFavoriteList() }
    }
}

/** De onde se veio, por cima do título de uma página aberta a partir de outra; null = as Definições (no telemóvel é sempre). */
internal val LocalMenuBack = compositionLocalOf<String?> { null }

@Composable
private fun SubPage(title: String, onClose: () -> Unit, rows: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalBarSpace.current), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PageHeader(title, LocalMenuBack.current ?: LocalStrings.current.settings, onClose)
        Section(null, rows)
    }
}

/** Nova lista ([editing] null) ou editar uma: neste aparelho (sem conta) ou na conta. */
@Composable
fun PlaylistFormPage(vm: AppViewModel, editing: Playlist? = null, onDone: () -> Unit) {
    val s = LocalStrings.current
    BackHandler(onBack = onDone)
    BringsMenu()
    // (Dentro das Definições o menu está por cima do fim dela.)
    val room = if (LocalPhoneMenu.current != null) LocalBarSpace.current else 0.dp
    Column(
        Modifier.fillMaxSize().background(ItvColors.Background).statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).tabletColumn(680.dp).padding(16.dp).padding(bottom = room),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(if (editing != null) s.edit else s.addPlaylist, color = ItvColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        PlaylistFormFields(vm, editing, onDone)
    }
}

/** Os campos de uma lista e o botão que a grava, uns por baixo dos outros numa coluna de quem os mostra. */
@Composable
internal fun PlaylistFormFields(vm: AppViewModel, editing: Playlist?, onDone: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val local by vm.local.collectAsStateWithLifecycle()
    var form by remember { mutableStateOf(editing?.let(PlaylistForm::from) ?: PlaylistForm()) }
    // Na conta, o tipo de uma lista não muda (como na TV: para outro tipo cria-se uma lista nova).
    val typeLocked = editing != null && !local
    var error by remember { mutableStateOf<String?>(null) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val types = listOf(PlaylistType.XTREAM to "Xtream", PlaylistType.M3U to "M3U") +
            if (vm.canAddStalker || form.type == PlaylistType.STALKER) listOf(PlaylistType.STALKER to "Stalker") else emptyList()
        types.filter { !typeLocked || it.first == form.type }.forEach { (type, label) ->
            val on = form.type == type
            Text(
                label, color = if (on) ItvColors.OnSolid else ItvColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(CircleShape).background(if (on) ItvColors.Solid else PhoneColors.Card).clickable(enabled = !typeLocked) { form = form.withType(type, vm.deviceMac) }.padding(horizontal = 18.dp, vertical = 9.dp),
            )
        }
    }
    Field(s.name, form.name) { form = form.copy(name = it) }
    if (form.type == PlaylistType.XTREAM) {
        Field(s.server, form.server, keyboard = KeyboardType.Uri) { form = form.copy(server = it) }
        Field(s.username, form.username) { form = form.copy(username = it) }
        Field(s.password, form.password, secret = true, keyboard = KeyboardType.Password) { form = form.copy(password = it) }
    } else if (form.type == PlaylistType.STALKER) {
        Field(s.portalUrl, form.server, keyboard = KeyboardType.Uri) { form = form.copy(server = it) }
        Field(s.macAddress, form.username) { form = form.copy(username = it) }
        Text(s.stalkerMacHint, color = ItvColors.TextDim, fontSize = 13.sp)
        Field("Serial", form.serial) { form = form.copy(serial = it) }
        Field("Device ID", form.deviceId) { form = form.copy(deviceId = it) }
        Field("Device ID 2", form.deviceId2) { form = form.copy(deviceId2 = it) }
        Field("Signature", form.signature) { form = form.copy(signature = it) }
    } else {
        Field(s.playlistUrl, form.url, keyboard = KeyboardType.Uri) { form = form.copy(url = it) }
    }
    Field(s.epgUrl, form.epgUrl, keyboard = KeyboardType.Uri) { form = form.copy(epgUrl = it) }
    error?.let { Text(it, color = ItvColors.Error, fontSize = 14.sp) }
    Text(
        s.save, color = ItvColors.OnAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(PhoneShapes.Card).background(LocalAccent.current.brush).clickable {
            val problem = form.problem()
            if (problem != null) {
                error = problem
            } else {
                scope.launch {
                    error = vm.savePlaylist(editing?.id, form)
                    if (error == null) onDone()
                }
            }
        }.padding(horizontal = 28.dp, vertical = 13.dp),
    )
}

/**
 * A lista "Canais de reserva" no telemóvel (como na TV, ver BackupChannelsPage): filtros, pesquisa pelo nome do canal e,
 * ao tocar, a escolha do canal da reserva (sem "Experimentar agora").
 */
@Composable
internal fun BackupChannelsPage(vm: AppViewModel, playlistId: String, onClose: () -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val coverage by vm.backupCoverage.collectAsStateWithLifecycle()
    LaunchedEffect(playlistId, prefs.backupChannels, prefs.backupMode) { vm.checkBackupCoverage(playlistId) }
    var filter by remember { mutableStateOf(ChannelMatch.Filter.ALL) }
    var query by remember { mutableStateOf("") }
    var opened by remember { mutableStateOf<Channel?>(null) }
    opened?.let { channel ->
        BackHandler { opened = null }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalBarSpace.current), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PageHeader(channel.name, s.backupChannels) { opened = null }
            BackupSection(vm, channel, playlistId)
        }
        return
    }
    BackHandler(onBack = onClose)
    val review = (coverage[playlistId] as? AppViewModel.BackupCoverage.Ready)?.review
    Column(Modifier.fillMaxSize().padding(bottom = LocalBarSpace.current)) {
        PageHeader(s.backupChannels, LocalMenuBack.current ?: s.settings, onClose)
        if (review == null) {
            Note(s.backupChecking)
            return@Column
        }
        val counts = remember(review) { ChannelMatch.Filter.entries.associateWith { f -> review.rows.count { with(ChannelMatch) { it.passes(f) } } } }
        val shown = remember(review, filter, query) {
            review.rows.filter { with(ChannelMatch) { it.passes(filter) } && vm.backupReviewMatches(review.main.channels[it.main].name, query) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChannelMatch.Filter.entries.forEach { f ->
                val on = f == filter
                Text(
                    "${f.label(s)} (${counts[f]})",
                    color = if (on) ItvColors.OnSolid else ItvColors.Text,
                    fontSize = 14.sp,
                    modifier = Modifier.clip(CircleShape).background(if (on) ItvColors.Solid else PhoneColors.Card).clickable { filter = f }.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
        Field(s.backupChannelSearch(review.main.playlist.name), query, Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp)) { query = it }
        LazyColumn {
            items(shown, key = { it.main }) { row ->
                val (title, subtitle) = backupRowText(s, review, row)
                MenuRow(title, null, chevron = true, subtitle = subtitle) { opened = review.main.channels[row.main] }
            }
        }
    }
}

private fun openWeb(context: android.content.Context, url: String) {
    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
}
