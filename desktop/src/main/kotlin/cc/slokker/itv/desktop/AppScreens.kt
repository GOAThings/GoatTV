package cc.slokker.itv.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.ItvApp
import cc.slokker.itv.R
import cc.slokker.itv.desktop.ui.CAPTION_HEIGHT
import cc.slokker.itv.desktop.ui.NoticeCard
import cc.slokker.itv.desktop.ui.desktopText
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.Screen
import cc.slokker.itv.ui.activation.ActivationScreen
import cc.slokker.itv.ui.common.LocalChannelLogos
import cc.slokker.itv.ui.common.Toast
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.loading.GoatLoading
import cc.slokker.itv.ui.loading.LoadingScreen
import cc.slokker.itv.ui.mobile.Corners
import cc.slokker.itv.ui.mobile.MobileFavoritePicker
import cc.slokker.itv.ui.mobile.MobileLoadError
import cc.slokker.itv.ui.mobile.MobileMain
import cc.slokker.itv.ui.mobile.MobileMenu
import cc.slokker.itv.ui.mobile.MobileUpdateSheet
import cc.slokker.itv.ui.mobile.PinDialog
import cc.slokker.itv.ui.mobile.PlaylistFormPage
import cc.slokker.itv.ui.tablet.Backdrop
import cc.slokker.itv.ui.tablet.LocalTablet
import cc.slokker.itv.ui.tablet.PadButton
import cc.slokker.itv.ui.tablet.TabletWelcome
import cc.slokker.itv.ui.tablet.tabletColumn
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.theme.LocalOutlineBrush
import cc.slokker.itv.ui.theme.LocalPanelStyle
import cc.slokker.itv.ui.theme.LocalRail
import cc.slokker.itv.ui.theme.Looks
import cc.slokker.itv.ui.theme.outlineBrush
import cc.slokker.itv.ui.theme.railFor

/** Os ecrãs da app, os mesmos dos tablets (no Android, ver ItvRoot em MainActivity). [stage]: este computador mostra vídeo. */
@Composable
internal fun AppScreens(vm: AppViewModel, stage: Boolean) {
    val screen by vm.screen.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    val sourceNotice by vm.sourceNotice.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val strings by vm.strings.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val channelLogos by vm.channelLogos.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    val api = remember { vm.getApplication<ItvApp>().container.backend }

    // As cores escolhidas; enquanto as definições não chegam, ficam as da última vez (ver Looks.load). (O ecrã lê-se aqui, e não
    // só no SideEffect: é isso que o faz voltar a correr quando elas chegam.)
    val colours = prefs.appColors.takeIf { screen != Screen.Starting }
    SideEffect { colours?.let(Looks::use) }
    // As mudanças da conta (feitas no site ou noutra TV) chegam enquanto a app está aberta.
    LifecycleStartEffect(vm) {
        vm.onAppStart()
        vm.refreshConfig()
        vm.startLiveConfig()
        onStopOrDispose { vm.stopLiveConfig() }
    }
    CompositionLocalProvider(
        LocalStrings provides strings,
        LocalAccent provides Looks.accent(prefs.accent),
        LocalOutlineBrush provides outlineBrush(prefs.outlineColor, Looks.accent(prefs.accent)),
        LocalRail provides railFor(prefs),
        LocalPanelStyle provides prefs.panelLook,
        LocalChannelLogos provides channelLogos,
        LocalTablet provides true,
        LocalLayoutDirection provides if (strings.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        Box(Modifier.fillMaxSize()) {
            Backdrop(vm)
            // Terminar sessão nos ecrãs de erro: com PIN, pede-o primeiro.
            var logoutPin by remember { mutableStateOf(false) }
            val logout = { if (vm.logoutNeedsPin()) logoutPin = true else vm.logoutThisTv() }
            // O logo do carregamento apaga a luz antes de o ecrã seguinte se montar (ver GoatLoading).
            var shown by remember { mutableStateOf(screen) }
            val leaving = screen != shown && shown.loading() && !screen.loading()
            SideEffect { if (!leaving) shown = screen }
            val calmed = { shown = vm.screen.value }
            when (val s = if (leaving) shown else screen) {
                Screen.Starting -> GoatLoading("", leaving = leaving, onCalm = calmed)
                Screen.Welcome -> TabletWelcome(onAccount = vm::chooseAccount, onLocal = vm::chooseLocal)
                Screen.Activation -> ActivationScreen(
                    api, backLabel = if (local) strings.backKeyName else strings.useWithoutAccount, onBack = vm::leaveActivation, onApproved = vm::onActivated, phone = true,
                )
                is Screen.Loading -> if (s.error != null) {
                    MobileLoadError(
                        s.error, onRetry = vm::retry, onSettings = vm::openSettings.takeIf { playlists.isNotEmpty() }, onLogout = logout.takeIf { !local },
                        onAddPlaylist = vm::openAddPlaylist.takeIf { !local && playlists.isEmpty() },
                    )
                } else {
                    LoadingScreen(
                        state = s, canOpenSettings = playlists.isNotEmpty(), onRetry = vm::retry, onSettings = vm::openSettings, onLogout = logout.takeIf { !local },
                        onAddPlaylist = null, leaving = leaving, onCalm = calmed, covered = false, tv = false,
                    )
                }
                Screen.Player -> MobileMain(vm)
                Screen.Settings -> if (playlists.isEmpty()) {
                    PlaylistFormPage(vm, onDone = vm::closeSettings)
                } else {
                    Box(Modifier.fillMaxSize().padding(top = CAPTION_HEIGHT).tabletColumn(680.dp)) { MobileMenu(vm) }
                }
            }
            if (logoutPin && screen is Screen.Loading) {
                PinDialog(strings.enterPin, onClose = { logoutPin = false }, rejected = vm::pinRejected) { pin ->
                    vm.checkPin(pin).also {
                        if (it) {
                            logoutPin = false
                            vm.logoutThisTv()
                        }
                    }
                }
            }
            MobileUpdateSheet(vm, Modifier.fillMaxSize())
            MobileFavoritePicker(vm)
            Toast(
                toast ?: sourceNotice, onDismiss = {
                    vm.clearToast(it)
                    vm.clearSourceNotice(it)
                },
                Modifier.align(Alignment.TopCenter).padding(top = CAPTION_HEIGHT), Corners.player.pill,
            )
            if (Crashes.ask && screen != Screen.Starting && screen !is Screen.Loading) {
                NoticeCard(desktopText(R.string.closed_unexpectedly), desktopText(R.string.closed_unexpectedly_sub), Modifier.align(Alignment.BottomEnd)) {
                    PadButton(ItvIcons.Report, strings.sendReport, filled = true) {
                        Crashes.done()
                        vm.sendReport("App closed unexpectedly (sent from the prompt at launch)")
                    }
                    PadButton(ItvIcons.Close, desktopText(R.string.not_now)) { Crashes.done() }
                }
            }
            if (!stage) Toast("This PC cannot show video (no Direct3D 11)", onDismiss = {}, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** O "A iniciar" e o "A carregar" sem erro mostram o mesmo logo a mexer-se. */
private fun Screen.loading(): Boolean = this == Screen.Starting || this is Screen.Loading && error == null
