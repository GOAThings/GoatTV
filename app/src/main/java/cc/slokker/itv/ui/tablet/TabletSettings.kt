package cc.slokker.itv.ui.tablet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.EpgCountriesPage
import cc.slokker.itv.ui.mobile.LocalBarSpace
import cc.slokker.itv.ui.mobile.MenuActions
import cc.slokker.itv.ui.mobile.MenuPage
import cc.slokker.itv.ui.mobile.MenuRoot
import cc.slokker.itv.ui.mobile.MenuSide
import cc.slokker.itv.ui.mobile.MenuState
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PinDialog
import cc.slokker.itv.ui.theme.ItvColors

/**
 * As Definições nos tablets: a lista em uso, as outras e as categorias à esquerda, e a página escolhida à direita, com o
 * que no telemóvel não há e a TV tem (MenuTab(pad: true) e PadSettings no iPad). [bottomSpace]: o que o mini-leitor tapa.
 *
 * As páginas são as do telemóvel (MobileSettings); o que nele enche o ecrã para escolher ou escrever abre-se aqui numa
 * janela ao meio. Trata das barras do sistema, de cima e de baixo, conforme o sítio da janela onde a põem.
 */
@Composable
internal fun TabletSettings(vm: AppViewModel, bottomSpace: Dp) {
    val s = LocalStrings.current
    // Com "Proteger as Definições", o PIN vem antes de qualquer página.
    val resets by vm.pinResets.collectAsStateWithLifecycle()
    var unlocked by remember(resets) { mutableStateOf(!vm.settingsNeedPin()) }
    if (!unlocked) {
        return PinDialog(s.enterPin, onClose = null, rejected = vm::pinRejected) { pin -> vm.unlockSettings(pin).also { if (it) unlocked = true } }
    }
    // Modo TV Pro: os países sem tabela saem das listas em cache (ver AppViewModel.proLineupChoices).
    LaunchedEffect(Unit) { vm.scanProCountries() }
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val state = remember { MenuState() }
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(SettingsStack()) }
    val stack = chosen.keeping(playlists.map { it.id })
    var sheet by remember { mutableStateOf<SettingsSheet?>(null) }
    val open: (SettingsPage) -> Unit = { chosen = stack.open(it) }
    val push: (SettingsPage) -> Unit = { chosen = stack.push(it) }

    // O fim de cada coluna fica acima do mini-leitor e da barra do sistema.
    val room = bottomSpace + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp
    CompositionLocalProvider(LocalBarSpace provides room) {
        BoxWithConstraints(Modifier.fillMaxSize().recalculateWindowInsets().background(TabletColors.Page).imePadding()) {
            val beside = maxWidth >= TWO_COLUMNS
            val side = (maxWidth * 0.38f).coerceIn(300.dp, 370.dp)
            val back = stack.back(beside)
            val left = rememberScrollState()
            BackHandler(back != null) { back?.let { chosen = it } }
            Row(Modifier.fillMaxSize()) {
                if (beside || !stack.chosen) {
                    Column(
                        (if (beside) Modifier.width(side) else Modifier.weight(1f)).fillMaxHeight()
                            .statusBarsPadding().verticalScroll(left).padding(bottom = room),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(s.settings, color = ItvColors.Text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp))
                        MenuRoot(
                            vm, state,
                            MenuActions(
                                page = { open(SettingsPage.Menu(it)) },
                                playlist = { open(SettingsPage.OfPlaylist(it.id)) },
                                addPlaylist = { sheet = SettingsSheet.PlaylistForm(null) },
                                pick = { sheet = SettingsSheet.Pick(it) },
                                report = { sheet = SettingsSheet.Report },
                                parentalPin = { sheet = SettingsSheet.ParentalPin },
                                logoutPin = { sheet = SettingsSheet.LogoutPin },
                            ),
                            MenuSide(if (beside) stack.root.key else "", onLicences = { open(SettingsPage.Licences) }) { title, value, icon, on, onClick -> SideRow(title, value, icon, on, onClick) },
                        )
                    }
                }
                if (beside) Box(Modifier.width(1.dp).fillMaxHeight().background(TabletColors.Line))
                if (beside || stack.chosen) {
                    // Cada página lembra-se de onde ia, para o Voltar a encontrar no mesmo sítio; escolhida outra vez, começa no princípio.
                    val holder = rememberSaveableStateHolder()
                    val keys = stack.pages.map { it.key }
                    var kept by remember { mutableStateOf(keys) }
                    LaunchedEffect(keys) {
                        (kept - keys.toSet()).forEach(holder::removeState)
                        kept = keys
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().statusBarsPadding()) {
                        holder.SaveableStateProvider(stack.top.key) {
                            val below = stack.pages.getOrNull(stack.pages.size - 2)
                            SettingsPageView(
                                vm, stack.top,
                                // De onde se veio; um nome comprido (de uma lista) não cabe ao lado do título.
                                back = if (back == null) null else (below?.title(vm, s) ?: s.settings).takeIf { it.length <= BACK_NAME } ?: s.backKeyName,
                                onBack = { back?.let { chosen = it } }, push = push, sheet = { sheet = it }, scope = scope,
                            )
                        }
                    }
                }
            }
        }
    }
    sheet?.let { SheetView(vm, it, open) { sheet = null } }
}

/** As janelas ao meio do ecrã. */
@Composable
private fun SheetView(vm: AppViewModel, sheet: SettingsSheet, open: (SettingsPage) -> Unit, onClose: () -> Unit) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    when (sheet) {
        is SettingsSheet.Pick -> SettingsPick(sheet.picking, onClose)
        SettingsSheet.UserAgent -> SettingsText(s.userAgent, s.userAgentSub, prefs.userAgent, s.save, onClose, hint = s.userAgentDefault) { text ->
            vm.setPref(Prefs.Key.USER_AGENT, text.trim().ifEmpty { null })
        }
        SettingsSheet.Report -> SettingsText(s.sendReport, s.sendReportSub, "", s.reportSend, onClose, hint = s.reportWhat, onSave = vm::sendReport)
        SettingsSheet.NewPin -> SettingsPin(s.choosePin, onClose) { pin ->
            vm.setPin(pin)
            onClose()
            true
        }
        SettingsSheet.ParentalPin -> SettingsPin(s.enterPin, onClose, vm::pinRejected) { pin ->
            vm.checkPin(pin).also { if (it) { onClose(); open(SettingsPage.Menu(MenuPage.Parental)) } }
        }
        SettingsSheet.LogoutPin -> SettingsPin(s.enterPin, onClose, vm::pinRejected) { pin ->
            vm.checkPin(pin).also { if (it) { onClose(); vm.logoutThisTv() } }
        }
        is SettingsSheet.PlaylistForm -> SettingsPlaylistForm(vm, sheet.editing, onClose)
        is SettingsSheet.ExtraGuide -> SettingsText(
            s.epgExtra, s.epgExtraSub, prefs.extraEpg[sheet.playlist.id].orEmpty(), s.save, onClose, hint = "https://", keyboard = KeyboardType.Uri,
        ) { vm.setExtraEpg(sheet.playlist.id, it) }
        is SettingsSheet.ListTest -> SettingsListTest(vm, sheet.playlist, onClose)
        is SettingsSheet.Countries -> SettingsWindow(onClose) { EpgCountriesPage(vm, sheet.logo, onClose) }
    }
}

/** Uma linha da coluna da esquerda: o nome inteiro primeiro, e o valor no espaço que sobrar (a coluna é estreita). */
@Composable
private fun SideRow(title: String, value: String?, icon: ImageVector?, on: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(if (on) TabletColors.Pill else Color.Transparent).clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(ItvColors.Ink.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = ItvColors.TextDim, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(14.dp))
            }
            Text(title, color = ItvColors.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                value.orEmpty(), color = ItvColors.TextFaint, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
        }
        Box(Modifier.padding(start = if (icon != null) 64.dp else 16.dp).fillMaxWidth().height(0.5.dp).background(PhoneColors.RowLine))
    }
}

/** A partir desta largura cabem a coluna da esquerda e a página. Abaixo dela (um tablet pequeno ao alto), uma de cada vez. */
private val TWO_COLUMNS = 640.dp
private const val BACK_NAME = 18
